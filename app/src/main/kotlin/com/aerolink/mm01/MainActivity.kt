package com.aerolink.mm01

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

// AeroLink M01 Dark Aerospace Palette
private val BgRoot = Color(0xFF0B0F17)
private val BgCard = Color(0xFF131B29)
private val BgInput = Color(0xFF1A2436)
private val AccentPrimary = Color(0xFF00D4FF)
private val AccentSecondary = Color(0xFF2563EB)
private val TextPrimary = Color(0xFFF1F5F9)
private val TextMuted = Color(0xFF8B9BB4)
private val BorderDefault = Color(0xFF233044)
private val StatusConnected = Color(0xFF22C55E)
private val StatusStandby = Color(0xFF64748B)
private val StatusSending = Color(0xFFF59E0B)
private val StatusError = Color(0xFFEF4444)

private val AeroLinkColors = darkColorScheme(
    primary = AccentPrimary,
    onPrimary = BgRoot,
    secondary = AccentSecondary,
    onSecondary = TextPrimary,
    background = BgRoot,
    onBackground = TextPrimary,
    surface = BgCard,
    onSurface = TextPrimary,
    surfaceVariant = BgInput,
    onSurfaceVariant = TextMuted,
    outline = BorderDefault,
    error = StatusError
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val barColor = android.graphics.Color.parseColor("#0B0F17")
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(barColor),
            navigationBarStyle = SystemBarStyle.dark(barColor)
        )
        setContent {
            MaterialTheme(colorScheme = AeroLinkColors) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = BgRoot
                ) {
                    AeroDropScreen()
                }
            }
        }
    }
}

@Composable
fun AeroDropScreen() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("aerolink_prefs", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()

    var ip by remember { mutableStateOf(prefs.getString("ip", "") ?: "") }
    var port by remember { mutableStateOf(prefs.getString("port", "8765") ?: "8765") }
    var pin by remember { mutableStateOf(prefs.getString("pin", "1234") ?: "1234") }
    var activeMode by remember { mutableStateOf(prefs.getString("mode", "Select & Fling") ?: "Select & Fling") }

    var status by remember { mutableStateOf("Disconnected") }
    var logMsg by remember { mutableStateOf("No device connected — enter laptop IP:8765") }
    var laptopFiles by remember { mutableStateOf<List<String>>(emptyList()) }
    var isBusy by remember { mutableStateOf(false) }

    fun baseUrl(): String = "http://${ip.trim()}:${port.trim()}"

    fun savePrefs() {
        prefs.edit()
            .putString("ip", ip.trim())
            .putString("port", port.trim())
            .putString("pin", pin.trim())
            .putString("mode", activeMode)
            .apply()
    }

    suspend fun refreshFiles() {
        if (ip.isBlank()) return
        withContext(Dispatchers.IO) {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL("${baseUrl()}/files").openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    setRequestProperty("X-AeroLink-Pin", pin.trim())
                    connectTimeout = 3000
                    readTimeout = 4000
                }
                val code = conn.responseCode
                if (code == 200) {
                    val body = conn.inputStream.bufferedReader(Charsets.UTF_8).readText()
                    val arr = JSONArray(body)
                    val list = mutableListOf<String>()
                    for (i in 0 until arr.length()) list.add(arr.getString(i))
                    withContext(Dispatchers.Main) {
                        laptopFiles = list
                        status = "Connected"
                        logMsg = "Ready for next gesture."
                    }
                } else {
                    withContext(Dispatchers.Main) {
                        status = "Error"
                        logMsg = "Auth/HTTP error $code (check PIN)."
                    }
                }
            } catch (_: Exception) {
                withContext(Dispatchers.Main) {
                    status = "Disconnected"
                    logMsg = "No device connected — enter laptop IP:8765"
                }
            } finally {
                conn?.disconnect()
            }
        }
    }

    // Lightweight 2s heartbeat while an IP is set
    LaunchedEffect(ip, port, pin) {
        while (true) {
            if (ip.isNotBlank() && !isBusy) {
                withContext(Dispatchers.IO) {
                    var conn: HttpURLConnection? = null
                    try {
                        conn = (URL("${baseUrl()}/ping").openConnection() as HttpURLConnection).apply {
                            requestMethod = "GET"
                            setRequestProperty("X-AeroLink-Pin", pin.trim())
                            connectTimeout = 1500
                            readTimeout = 1500
                        }
                        val ok = conn.responseCode == 200
                        withContext(Dispatchers.Main) {
                            if (!isBusy) status = if (ok) "Connected" else "Disconnected"
                        }
                    } catch (_: Exception) {
                        withContext(Dispatchers.Main) {
                            if (!isBusy) status = "Disconnected"
                        }
                    } finally {
                        conn?.disconnect()
                    }
                }
            }
            delay(2000)
        }
    }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            savePrefs()
            scope.launch {
                isBusy = true
                status = "Sending"
                logMsg = "Sending file to AeroLink M01..."
                val result = uploadFileToLaptop(context, uri, "${baseUrl()}/upload", pin.trim())
                logMsg = result
                isBusy = false
                refreshFiles()
            }
        }
    }

    val badgeColor = when (status) {
        "Connected" -> StatusConnected
        "Sending" -> StatusSending
        "Error" -> StatusError
        else -> StatusStandby
    }

    val inputColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = AccentPrimary,
        unfocusedBorderColor = BorderDefault,
        focusedContainerColor = BgInput,
        unfocusedContainerColor = BgInput,
        focusedTextColor = TextPrimary,
        unfocusedTextColor = TextPrimary,
        focusedLabelColor = AccentPrimary,
        unfocusedLabelColor = TextMuted,
        cursorColor = AccentPrimary
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgRoot)
            .padding(WindowInsets.systemBars.asPaddingValues())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Header Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "AEROLINK M.M01",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                Text(
                    text = "AERODROP • HOST: AEROLINK M01",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextMuted,
                    letterSpacing = 0.8.sp
                )
            }

            // Status Pill Badge
            Box(
                modifier = Modifier
                    .background(badgeColor.copy(alpha = 0.16f), RoundedCornerShape(999.dp))
                    .border(1.dp, badgeColor.copy(alpha = 0.7f), RoundedCornerShape(999.dp))
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Text(
                    text = status.uppercase(),
                    color = badgeColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.8.sp
                )
            }
        }

        // Connection Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = BgCard),
            border = BorderStroke(
                1.dp,
                if (status == "Connected") AccentPrimary.copy(alpha = 0.45f) else BorderDefault
            )
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "CONNECTION",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextMuted,
                    letterSpacing = 0.8.sp
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = ip,
                        onValueChange = { ip = it },
                        label = { Text("Laptop IP", fontSize = 12.sp) },
                        singleLine = true,
                        shape = RoundedCornerShape(8.dp),
                        colors = inputColors,
                        textStyle = LocalTextStyle.current.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp
                        ),
                        modifier = Modifier.weight(1.6f)
                    )
                    OutlinedTextField(
                        value = port,
                        onValueChange = { port = it },
                        label = { Text("Port", fontSize = 12.sp) },
                        singleLine = true,
                        shape = RoundedCornerShape(8.dp),
                        colors = inputColors,
                        textStyle = LocalTextStyle.current.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp
                        ),
                        modifier = Modifier.weight(0.9f)
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = pin,
                        onValueChange = { pin = it },
                        label = { Text("PIN", fontSize = 12.sp) },
                        singleLine = true,
                        shape = RoundedCornerShape(8.dp),
                        colors = inputColors,
                        textStyle = LocalTextStyle.current.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            savePrefs()
                            scope.launch {
                                logMsg = "Connecting..."
                                refreshFiles()
                            }
                        },
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AccentSecondary,
                            contentColor = TextPrimary
                        ),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier
                            .height(52.dp)
                            .weight(1.2f)
                    ) {
                        Text(
                            text = "Connect",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        // AeroDrop Mode & Actions Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = BgCard),
            border = BorderStroke(1.dp, BorderDefault)
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "AERODROP MODE",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextMuted,
                    letterSpacing = 0.8.sp
                )

                // Capture vs Select & Fling toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("Capture", "Select & Fling").forEach { mode ->
                        val selected = activeMode == mode
                        OutlinedButton(
                            onClick = {
                                activeMode = mode
                                savePrefs()
                                logMsg = if (mode == "Capture") {
                                    "Capture mode ready — tap Take Screenshot."
                                } else {
                                    "Select & Fling ready — tap Send File."
                                }
                            },
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, if (selected) AccentPrimary else BorderDefault),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (selected) AccentPrimary.copy(alpha = 0.14f) else BgInput,
                                contentColor = if (selected) AccentPrimary else TextMuted
                            ),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(40.dp)
                        ) {
                            Text(
                                text = mode,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                // Action Buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { filePicker.launch(arrayOf("*/*")) },
                        enabled = ip.isNotBlank() && !isBusy,
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AccentPrimary,
                            contentColor = BgRoot,
                            disabledContainerColor = BgInput,
                            disabledContentColor = TextMuted
                        ),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                    ) {
                        Text(
                            text = "Send File",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Button(
                        onClick = {
                            savePrefs()
                            scope.launch {
                                isBusy = true
                                status = "Sending"
                                logMsg = "Triggering screenshot on AeroLink M01..."
                                val res = sendRemoteCommand(
                                    "${baseUrl()}/command",
                                    pin.trim(),
                                    "take_screenshot"
                                )
                                logMsg = res
                                isBusy = false
                                refreshFiles()
                            }
                        },
                        enabled = ip.isNotBlank() && !isBusy,
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BgInput,
                            contentColor = TextPrimary,
                            disabledContainerColor = BgInput,
                            disabledContentColor = TextMuted
                        ),
                        border = BorderStroke(
                            1.dp,
                            if (ip.isNotBlank() && !isBusy) AccentPrimary.copy(alpha = 0.5f) else BorderDefault
                        ),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                    ) {
                        Text(
                            text = "Take Screenshot",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                Text(
                    text = logMsg,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    color = TextMuted
                )
            }
        }

        // Received Files Card
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = BgCard),
            border = BorderStroke(1.dp, BorderDefault)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "RECEIVED FILES",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextMuted,
                        letterSpacing = 0.8.sp
                    )
                    TextButton(
                        onClick = { scope.launch { refreshFiles() } },
                        enabled = ip.isNotBlank() && !isBusy,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text("Refresh", fontSize = 12.sp, color = AccentPrimary)
                    }
                }

                if (laptopFiles.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No files received yet.",
                            color = TextMuted,
                            fontSize = 13.sp
                        )
                    }
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(laptopFiles) { filename ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(BgInput, RoundedCornerShape(8.dp))
                                    .border(1.dp, BorderDefault, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = filename,
                                    color = TextPrimary,
                                    fontSize = 13.sp,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = {
                                        scope.launch {
                                            isBusy = true
                                            status = "Sending"
                                            logMsg = "Downloading $filename..."
                                            val res = downloadFileFromLaptop(
                                                context,
                                                "${baseUrl()}/download/${Uri.encode(filename)}",
                                                filename,
                                                pin.trim()
                                            )
                                            logMsg = res
                                            status = "Connected"
                                            isBusy = false
                                        }
                                    },
                                    enabled = !isBusy
                                ) {
                                    Text(
                                        text = "Save",
                                        color = AccentPrimary,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun getFileName(context: Context, uri: Uri): String {
    var name = "aerodrop_${System.currentTimeMillis()}"
    context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (idx >= 0 && cursor.moveToFirst()) name = cursor.getString(idx)
    }
    return name.replace("\"", "_")
}

private suspend fun sendRemoteCommand(
    urlStr: String,
    pin: String,
    action: String
): String = withContext(Dispatchers.IO) {
    var conn: HttpURLConnection? = null
    try {
        val payload = JSONObject().apply {
            put("type", "command")
            put("target", "aerodrop")
            put("action", action)
        }.toString().toByteArray(Charsets.UTF_8)

        conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 3000
            readTimeout = 4000
            setRequestProperty("X-AeroLink-Pin", pin)
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        }
        conn.outputStream.use { it.write(payload) }
        val code = conn.responseCode
        if (code in 200..299) "Screenshot requested on laptop." else "Command failed (HTTP $code)"
    } catch (e: Exception) {
        "Command error: ${e.message}"
    } finally {
        conn?.disconnect()
    }
}

private suspend fun uploadFileToLaptop(
    context: Context,
    uri: Uri,
    urlStr: String,
    pin: String
): String = withContext(Dispatchers.IO) {
    var conn: HttpURLConnection? = null
    try {
        val filename = getFileName(context, uri)
        val boundary = "----AeroLinkBoundary${System.currentTimeMillis()}"
        conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 5000
            readTimeout = 30000
            setChunkedStreamingMode(8192)
            setRequestProperty("X-AeroLink-Pin", pin)
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        }

        DataOutputStream(conn.outputStream).use { out ->
            val header = "--$boundary\r\n" +
                "Content-Disposition: form-data; name=\"file\"; filename=\"$filename\"\r\n" +
                "Content-Type: application/octet-stream\r\n\r\n"
            out.write(header.toByteArray(Charsets.UTF_8))

            context.contentResolver.openInputStream(uri)?.use { input ->
                val buffer = ByteArray(8192)
                var read: Int
                while (input.read(buffer).also { read = it } != -1) {
                    out.write(buffer, 0, read)
                }
            }
            out.write("\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8))
            out.flush()
        }

        val code = conn.responseCode
        if (code in 200..299) "Sent: $filename" else "Upload failed (HTTP $code)"
    } catch (e: Exception) {
        "Upload error: ${e.message}"
    } finally {
        conn?.disconnect()
    }
}

private suspend fun downloadFileFromLaptop(
    context: Context,
    urlStr: String,
    filename: String,
    pin: String
): String = withContext(Dispatchers.IO) {
    var conn: HttpURLConnection? = null
    try {
        conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("X-AeroLink-Pin", pin)
            connectTimeout = 5000
            readTimeout = 15000
        }
        val code = conn.responseCode
        if (code != 200) {
            return@withContext "Download failed (HTTP $code)"
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, filename)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/AeroLink")
            }
            val destUri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return@withContext "Could not create file in Downloads."
            context.contentResolver.openOutputStream(destUri)?.use { out ->
                conn.inputStream.copyTo(out)
            }
        } else {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "AeroLink"
            )
            if (!dir.exists()) dir.mkdirs()
            FileOutputStream(File(dir, filename)).use { out ->
                conn.inputStream.copyTo(out)
            }
        }
        "Saved to Downloads/AeroLink/$filename"
    } catch (e: Exception) {
        "Download error: ${e.message}"
    } finally {
        conn?.disconnect()
    }
}
