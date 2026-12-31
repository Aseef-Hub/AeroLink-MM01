package com.aerolink.mm01

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.view.View
import android.view.WindowManager
import android.webkit.MimeTypeMap
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.*
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.Executors
import kotlin.math.hypot
import kotlin.math.sqrt
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress


// Futuristic Palette
private val BgRoot = Color(0xFF02060D)
private val SurfaceGlass = Color(0xCC08101E)
private val SurfaceHi = Color(0xE60E1C34)
private val BorderDim = Color(0x2800F0FF)
private val Cyan = Color(0xFF00F0FF)
private val Violet = Color(0xFF8B5CF6)
private val Gold = Color(0xFFFFD166)
private val OkGreen = Color(0xFF10B981)
private val Danger = Color(0xFFF43F5E)
private val TextMain = Color(0xFFF0F9FF)
private val TextMuted = Color(0xFF6E8AA8)

data class UserProfile(
    val id: String,
    val name: String,
    val mode: String = "file", // "file" or "screenshot"
    val autoDiscover: Boolean = true,
    val autoReconnect: Boolean = true,
    val keepAwake: Boolean = true,
    val bgReceive: Boolean = true,
    val overwritePrompt: Boolean = false,
    val haptics: Boolean = true,
    val ecoMode: Boolean = false,
    val glow: Int = 60,
    val chunkKb: Int = 64,
    val hostIp: String = "",
    val port: Int = 8080,
    val transfers: Int = 0
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("mode", mode)
        put("autoDiscover", autoDiscover)
        put("autoReconnect", autoReconnect)
        put("keepAwake", keepAwake)
        put("bgReceive", bgReceive)
        put("overwritePrompt", overwritePrompt)
        put("haptics", haptics)
        put("ecoMode", ecoMode)
        put("glow", glow)
        put("chunkKb", chunkKb)
        put("hostIp", hostIp)
        put("port", port)
        put("transfers", transfers)
    }

    companion object {
        fun fromJson(o: JSONObject): UserProfile = UserProfile(
            id = o.optString("id", UUID.randomUUID().toString()),
            name = o.optString("name", "Profile 1"),
            mode = o.optString("mode", "file"),
            autoDiscover = o.optBoolean("autoDiscover", true),
            autoReconnect = o.optBoolean("autoReconnect", true),
            keepAwake = o.optBoolean("keepAwake", true),
            bgReceive = o.optBoolean("bgReceive", true),
            overwritePrompt = o.optBoolean("overwritePrompt", false),
            haptics = o.optBoolean("haptics", true),
            ecoMode = o.optBoolean("ecoMode", false),
            glow = o.optInt("glow", 60),
            chunkKb = o.optInt("chunkKb", 64),
            hostIp = o.optString("hostIp", ""),
            port = o.optInt("port", 8080),
            transfers = o.optInt("transfers", 0)
        )
    }
}

data class VaultFile(
    val file: File,
    val name: String,
    val sizeBytes: Long,
    val isPending: Boolean,
    val tag: String
)

private object ProfileStore {
    private const val PREF = "aerolink_mm01_v2"
    private const val KEY_PROFILES = "profiles_json"
    private const val KEY_ACTIVE = "active_idx"

    fun load(context: Context): Pair<List<UserProfile>, Int> {
        val sp = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val raw = sp.getString(KEY_PROFILES, null)
        val active = sp.getInt(KEY_ACTIVE, 0)
        if (raw.isNullOrBlank()) {
            val def = listOf(UserProfile(id = "default", name = "Profile 1"))
            save(context, def, 0)
            return def to 0
        }
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<UserProfile>()
            for (i in 0 until arr.length()) list.add(UserProfile.fromJson(arr.getJSONObject(i)))
            if (list.isEmpty()) listOf(UserProfile(id = "default", name = "Profile 1")) to 0
            else list to active.coerceIn(0, list.lastIndex)
        } catch (_: Exception) {
            listOf(UserProfile(id = "default", name = "Profile 1")) to 0
        }
    }

    fun save(context: Context, profiles: List<UserProfile>, activeIdx: Int) {
        val arr = JSONArray()
        profiles.forEach { arr.put(it.toJson()) }
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString(KEY_PROFILES, arr.toString())
            .putInt(KEY_ACTIVE, activeIdx.coerceIn(0, (profiles.size - 1).coerceAtLeast(0)))
            .apply()
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bar = android.graphics.Color.parseColor("#02060D")
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(bar),
            navigationBarStyle = SystemBarStyle.dark(bar)
        )
        File(filesDir, "AeroDropVault").apply { if (!exists()) mkdirs() }

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Cyan,
                    background = BgRoot,
                    surface = SurfaceGlass,
                    onBackground = TextMain,
                    onSurface = TextMain
                )
            ) {
                Surface(modifier = Modifier.fillMaxSize(), color = BgRoot) {
                    AeroLinkApp(this)
                }
            }
        }
    }
}

@Composable
fun AeroLinkApp(activity: ComponentActivity) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()

    val vaultDir = remember { File(context.filesDir, "AeroDropVault").apply { if (!exists()) mkdirs() } }
    val pendingSet = remember { mutableStateListOf<String>() }

    var loaded by remember { mutableStateOf(ProfileStore.load(context)) }
    var profiles by remember { mutableStateOf(loaded.first) }
    var activeIdx by remember { mutableStateOf(loaded.second) }
    val prof = profiles.getOrElse(activeIdx) { profiles.first() }

    var page by remember { mutableStateOf("home") }
    var connected by remember { mutableStateOf(false) }
    var isActive by remember { mutableStateOf(false) }
    var isScanning by remember { mutableStateOf(false) }
    var discoveredIp by remember { mutableStateOf(prof.hostIp) }
    var statusMsg by remember { mutableStateOf("Standby — tap Connect Nearby Host") }
    var handStatus by remember { mutableStateOf("Hand: Idle") }
    var vaultFiles by remember { mutableStateOf<List<VaultFile>>(emptyList()) }
    var search by remember { mutableStateOf("") }
    var filterTag by remember { mutableStateOf("All") }
    var showWaveFlash by remember { mutableStateOf(false) }
    var newProfileName by remember { mutableStateOf("") }

    fun updateProfile(transform: (UserProfile) -> UserProfile) {
        val next = profiles.toMutableList()
        next[activeIdx] = transform(next[activeIdx])
        profiles = next
        ProfileStore.save(context, next, activeIdx)
    }

    fun vibrate() {
        if (!prof.haptics) return
        try {
            val v = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                v?.vibrate(VibrationEffect.createOneShot(45, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                v?.vibrate(45)
            }
        } catch (_: Exception) {}
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            isActive = true
            vibrate()
            statusMsg = "Camera & hand tracker ACTIVE (1st hand locked)"
        } else {
            isActive = false
            statusMsg = "Camera permission denied — enable it in App Settings"
        }
    }

    fun toggleCoreWithCamera() {
        if (isActive) {
            isActive = false
            handStatus = "Hand: Idle"
            statusMsg = "Camera & gesture core paused"
            return
        }
        val hasCam = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (hasCam) {
            isActive = true
            vibrate()
            statusMsg = "Camera & hand tracker ACTIVE (1st hand locked)"
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    fun reloadVault() {
        val files = vaultDir.listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() } ?: emptyList()
        vaultFiles = files.map { f ->
            val ext = f.extension.lowercase(Locale.US)
            val tag = if (ext in setOf("png", "jpg", "jpeg", "webp", "gif", "bmp")) "Images" else "Docs"
            VaultFile(f, f.name, f.length(), pendingSet.contains(f.name), tag)
        }
    }

    LaunchedEffect(Unit) { reloadVault() }

    LaunchedEffect(prof.keepAwake) {
        if (prof.keepAwake) activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    // Background raw TCP receiver bound explicitly to 0.0.0.0:port
    DisposableEffect(prof.bgReceive, prof.port) {
        var running = true
        var server: ServerSocket? = null
        val job = if (prof.bgReceive) {
            scope.launch(Dispatchers.IO) {
                try {
                    server = ServerSocket().apply {
                        reuseAddress = true
                        bind(InetSocketAddress(prof.port))
                    }
                    while (running) {
                        val client = try { server?.accept() } catch (_: Exception) { break } ?: break
                        launch(Dispatchers.IO) {
                            receiveTcpFile(
                                client = client,
                                vaultDir = vaultDir,
                                overwrite = prof.overwritePrompt,
                                onSaved = { savedName ->
                                    withContext(Dispatchers.Main) {
                                        pendingSet.add(savedName)
                                        reloadVault()
                                        vibrate()
                                        statusMsg = "Incoming ready: $savedName — Throw to confirm & open"
                                    }
                                },
                                onError = { msg ->
                                    withContext(Dispatchers.Main) {
                                        statusMsg = "RX issue: $msg"
                                    }
                                }
                            )
                        }
                    }
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        statusMsg = "Receiver error on :${prof.port}: ${e.message}"
                    }
                }
            }
        } else null
        onDispose {
            running = false
            try { server?.close() } catch (_: Exception) {}
            job?.cancel()
        }
    }

    fun triggerScreenCaptureAndSend() {
        scope.launch {
            val target = discoveredIp.ifBlank { prof.hostIp }
            if (target.isBlank()) {
                statusMsg = "Connect a nearby host first."
                return@launch
            }
            // 1. Capture FIRST while screen is 100% clean (no effect overlay)
            showWaveFlash = false
            val bmp = try {
                captureViewBitmap(view)
            } catch (e: Exception) {
                statusMsg = "Capture error: ${e.message}"
                return@launch
            }
            // 2. THEN fire the big futuristic 3D shockwave + laser scan effect
            vibrate()
            showWaveFlash = true
            launch {
                delay(700)
                showWaveFlash = false
            }
            val res = withContext(Dispatchers.IO) {
                try {
                    val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                    val outFile = File(vaultDir, "aerodrop_shot_$stamp.png")
                    FileOutputStream(outFile).buffered().use {
                        bmp.compress(Bitmap.CompressFormat.PNG, 90, it)
                    }
                    bmp.recycle()
                    val ok = sendTcpFile(
                        target,
                        prof.port,
                        outFile.name,
                        outFile.length(),
                        FileInputStream(outFile),
                        prof.chunkKb * 1024
                    )
                    if (ok) "Captured & sent ${outFile.name}" else "Send failed to $target:${prof.port}"
                } catch (e: Exception) {
                    bmp.recycle()
                    "Send error: ${e.message}"
                }
            }
            if (res.startsWith("Captured")) {
                updateProfile { it.copy(transfers = it.transfers + 1) }
                reloadVault()
            }
            statusMsg = res
        }
    }

    fun confirmAndOpenLatest() {
        val target = vaultFiles.firstOrNull { it.isPending } ?: vaultFiles.firstOrNull()
        if (target == null) {
            statusMsg = "No received files to open."
            return
        }
        pendingSet.remove(target.name)
        reloadVault()
        vibrate()
        openVaultFile(context, target.file)
        statusMsg = "Confirmed & opened ${target.name}"
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            val target = discoveredIp.ifBlank { prof.hostIp }
            if (target.isBlank()) {
                statusMsg = "No host connected. Tap Connect Nearby Host first."
                return@rememberLauncherForActivityResult
            }
            scope.launch {
                statusMsg = "Streaming file over TCP :${prof.port}..."
                val res = withContext(Dispatchers.IO) {
                    val (name, size) = queryFileMeta(context, uri)
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        val ok = sendTcpFile(target, prof.port, name, size, input, prof.chunkKb * 1024)
                        if (ok) "Streamed: $name" else "Failed sending to $target:${prof.port}"
                    } ?: "Could not read selected file."
                }
                if (res.startsWith("Streamed")) {
                    vibrate()
                    updateProfile { it.copy(transfers = it.transfers + 1) }
                }
                statusMsg = res
            }
        }
    }

    fun handleGrabGesture() {
        if (prof.mode == "screenshot") {
            triggerScreenCaptureAndSend()
        } else {
            vibrate()
            statusMsg = "Grab detected — choose file to send"
            filePicker.launch(arrayOf("*/*"))
        }
    }

    // Accelerometer listener (works simultaneously with MediaPipe hand tracker when active)
    DisposableEffect(isActive, prof.mode, discoveredIp) {
        if (!isActive) return@DisposableEffect onDispose {}
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val accel = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        var lastTrigger = 0L
        val listener = object : SensorEventListener {
            override fun onSensorChanged(ev: SensorEvent?) {
                val e = ev ?: return
                val now = System.currentTimeMillis()
                if (now - lastTrigger < 1400L) return
                val g = sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2])
                if (g > 18.5f) {
                    lastTrigger = now
                    if (prof.mode == "screenshot") {
                        triggerScreenCaptureAndSend()
                    } else {
                        confirmAndOpenLatest()
                    }
                }
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        if (accel != null) sm.registerListener(listener, accel, SensorManager.SENSOR_DELAY_UI)
        onDispose { sm.unregisterListener(listener) }
    }

    fun scanAndConnect() {
        if (isScanning) return
        isScanning = true
        statusMsg = "Scanning Wi-Fi for AeroDrop host (:${prof.port})..."
        scope.launch {
            val found = withContext(Dispatchers.IO) {
                if (prof.hostIp.isNotBlank() && isPortOpen(prof.hostIp, prof.port, 450)) {
                    prof.hostIp
                } else {
                    discoverHostOnWifi(context, prof.port)
                }
            }
            isScanning = false
                if (found != null) {
                    discoveredIp = found
                    connected = true
                    vibrate()
                    statusMsg = "Linked to $found:${prof.port} (raw TCP)"
                    // Tell the laptop our phone IP so laptop -> phone transfers unlock immediately
                    launch(Dispatchers.IO) {
                        sendHelloToLaptop(found, 8081, prof.port)
                    }
                } else {
                    connected = false
                    statusMsg = "No host found on port ${prof.port}. Set fallback IP in Settings if needed."
                }

                connected = false
                statusMsg = "No host found on port ${prof.port}. Set fallback IP in Settings if needed."
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(BgRoot)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(WindowInsets.systemBars.asPaddingValues())
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AeroLinkLogo(modifier = Modifier.size(44.dp))
                    Column {
                        Text("AEROLINK", fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 2.sp, color = Cyan)
                        Text("M.M01 // AERODROP", fontSize = 9.sp, fontFamily = FontFamily.Monospace, color = TextMuted, letterSpacing = 1.sp)
                    }
                }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0x14FFFFFF))
                        .border(1.dp, Gold.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                        .clickable { page = "profile" }
                        .padding(start = 4.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(Brush.linearGradient(listOf(Gold, Color(0xFFFF8800)))),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(prof.name.take(1).uppercase(), color = BgRoot, fontSize = 11.sp, fontWeight = FontWeight.Black)
                    }
                    Text(prof.name, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = TextMain)
                }
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (page) {
                    "home" -> HomePage(
                        prof = prof,
                        connected = connected,
                        isActive = isActive,
                        isScanning = isScanning,
                        statusMsg = statusMsg,
                        handStatus = handStatus,
                        onToggleCore = { toggleCoreWithCamera() },
                        onScanConnect = {
                            if (connected) {
                                connected = false
                                isActive = false
                                handStatus = "Hand: Idle"
                                statusMsg = "Disconnected"
                            } else {
                                scanAndConnect()
                            }
                        },
                        onModeChange = { m -> updateProfile { it.copy(mode = m) } },
                        onPrimaryAction = {
                            if (prof.mode == "screenshot") triggerScreenCaptureAndSend()
                            else filePicker.launch(arrayOf("*/*"))
                        },
                        onHandStatus = { handStatus = it },
                        onGrab = { handleGrabGesture() },
                        onThrow = { confirmAndOpenLatest() }
                    )
                    "vault" -> VaultPage(
                        files = vaultFiles,
                        search = search,
                        filterTag = filterTag,
                        onSearch = { search = it },
                        onFilter = { filterTag = it },
                        onSend = { filePicker.launch(arrayOf("*/*")) },
                        onSave = { vf ->
                            val msg = exportToDownloads(context, vf.file)
                            pendingSet.remove(vf.name)
                            reloadVault()
                            statusMsg = msg
                        },
                        onOpen = { vf ->
                            pendingSet.remove(vf.name)
                            reloadVault()
                            openVaultFile(context, vf.file)
                        },
                        onDelete = { vf ->
                            vf.file.delete()
                            pendingSet.remove(vf.name)
                            reloadVault()
                        }
                    )
                    "settings" -> SettingsPage(
                        prof = prof,
                        onUpdate = { updateProfile(it) },
                        onClearCache = {
                            context.cacheDir.deleteRecursively()
                            statusMsg = "Cache cleared"
                        }
                    )
                    "profile" -> ProfilePage(
                        profiles = profiles,
                        activeIdx = activeIdx,
                        newName = newProfileName,
                        onNewName = { newProfileName = it },
                        onSelect = { idx ->
                            activeIdx = idx
                            discoveredIp = profiles[idx].hostIp
                            ProfileStore.save(context, profiles, idx)
                            vibrate()
                        },
                        onAdd = {
                            if (profiles.size < 5 && newProfileName.isNotBlank()) {
                                val next = profiles + UserProfile(id = UUID.randomUUID().toString(), name = newProfileName.trim())
                                profiles = next
                                activeIdx = next.lastIndex
                                newProfileName = ""
                                ProfileStore.save(context, next, activeIdx)
                            }
                        },
                        onDelete = { idx ->
                            if (profiles.size > 1) {
                                val next = profiles.toMutableList().apply { removeAt(idx) }
                                profiles = next
                                activeIdx = 0
                                ProfileStore.save(context, next, 0)
                            }
                        }
                    )
                }
            }

            // 4-Tab Dock (Gestures section removed & merged into AeroDrop)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color(0xE0060D1A))
                    .border(1.dp, Cyan.copy(alpha = 0.28f), RoundedCornerShape(22.dp))
                    .padding(6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                listOf(
                    "home" to "AeroDrop",
                    "vault" to "Vault",
                    "settings" to "Settings",
                    "profile" to "Profile"
                ).forEach { (id, label) ->
                    val sel = page == id
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (sel) Cyan.copy(alpha = 0.14f) else Color.Transparent)
                            .border(
                                width = 1.dp,
                                color = if (sel) Cyan.copy(alpha = 0.4f) else Color.Transparent,
                                shape = RoundedCornerShape(16.dp)
                            )
                            .clickable { page = id }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (sel) Cyan else TextMuted
                        )
                    }
                }
            }
        }

        if (showWaveFlash) {
            AeroShot3DEffect()
        }
    }
}

@Composable
private fun AeroShot3DEffect() {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 680, easing = FastOutSlowInEasing)
        )
    }
    val p = progress.value
    val fade = (1f - p).coerceIn(0f, 1f)

    Box(modifier = Modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cx = w / 2f
            val cy = h / 2f
            val maxR = hypot(w, h) * 0.65f

            // Ambient cyan-violet energy wash
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Cyan.copy(alpha = 0.28f * fade),
                        Violet.copy(alpha = 0.18f * fade),
                        Color.Transparent
                    ),
                    center = Offset(cx, cy),
                    radius = (maxR * (0.4f + p * 0.8f)).coerceAtLeast(1f)
                )
            )

            // 3D expanding shockwave rings
            for (i in 0..2) {
                val rp = ((p - i * 0.14f) / 0.72f).coerceIn(0f, 1f)
                if (rp > 0f) {
                    val ra = (1f - rp) * 0.9f
                    drawCircle(
                        color = if (i % 2 == 0) Cyan.copy(alpha = ra) else Violet.copy(alpha = ra * 0.85f),
                        radius = maxR * rp,
                        center = Offset(cx, cy),
                        style = Stroke(width = (16f - i * 4f) * (1f - rp * 0.5f))
                    )
                }
            }

            // Sweeping horizontal laser scanline
            val scanY = h * p
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.Transparent,
                        Cyan.copy(alpha = 0.75f * fade),
                        Color.White.copy(alpha = 0.9f * fade),
                        Violet.copy(alpha = 0.45f * fade),
                        Color.Transparent
                    ),
                    startY = (scanY - 90f).coerceAtLeast(0f),
                    endY = (scanY + 90f).coerceAtMost(h)
                ),
                topLeft = Offset(0f, (scanY - 90f).coerceAtLeast(0f)),
                size = Size(w, 180f)
            )

            // Glowing HUD border frame pulsing inward
            val inset = 22f + p * 38f
            val strokeW = 10f * fade
            drawRoundRect(
                color = Cyan.copy(alpha = 0.85f * fade),
                topLeft = Offset(inset, inset),
                size = Size(w - inset * 2f, h - inset * 2f),
                cornerRadius = CornerRadius(36f, 36f),
                style = Stroke(width = strokeW)
            )
        }
    }
}

@Composable
fun AeroLinkLogo(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val brightCyan = Color(0xFF00D8FF)
        val electricBlue = Color(0xFF1E5CFF)
        val wingWhite = Color(0xFFEAF6FF)

        val aLeft = Path().apply {
            moveTo(w * 0.50f, h * 0.10f)
            lineTo(w * 0.42f, h * 0.28f)
            lineTo(w * 0.24f, h * 0.88f)
            lineTo(w * 0.33f, h * 0.82f)
            lineTo(w * 0.48f, h * 0.36f)
            lineTo(w * 0.50f, h * 0.26f)
            close()
        }
        val aRight = Path().apply {
            moveTo(w * 0.50f, h * 0.10f)
            lineTo(w * 0.58f, h * 0.28f)
            lineTo(w * 0.76f, h * 0.88f)
            lineTo(w * 0.65f, h * 0.80f)
            lineTo(w * 0.52f, h * 0.36f)
            lineTo(w * 0.50f, h * 0.26f)
            close()
        }
        drawPath(aLeft, color = wingWhite)
        drawPath(aRight, color = electricBlue)

        val lWingTop = Path().apply {
            moveTo(w * 0.04f, h * 0.18f)
            lineTo(w * 0.45f, h * 0.46f)
            lineTo(w * 0.56f, h * 0.62f)
            lineTo(w * 0.49f, h * 0.64f)
            lineTo(w * 0.38f, h * 0.49f)
            lineTo(w * 0.10f, h * 0.28f)
            close()
        }
        val lWingMid = Path().apply {
            moveTo(w * 0.13f, h * 0.36f)
            lineTo(w * 0.33f, h * 0.49f)
            lineTo(w * 0.29f, h * 0.55f)
            lineTo(w * 0.17f, h * 0.46f)
            close()
        }
        val lWingLow = Path().apply {
            moveTo(w * 0.19f, h * 0.50f)
            lineTo(w * 0.30f, h * 0.57f)
            lineTo(w * 0.27f, h * 0.63f)
            lineTo(w * 0.22f, h * 0.58f)
            close()
        }
        drawPath(lWingTop, color = brightCyan)
        drawPath(lWingMid, color = electricBlue)
        drawPath(lWingLow, color = electricBlue)

        val rWingTop = Path().apply {
            moveTo(w * 0.96f, h * 0.18f)
            lineTo(w * 0.55f, h * 0.46f)
            lineTo(w * 0.44f, h * 0.60f)
            lineTo(w * 0.52f, h * 0.62f)
            lineTo(w * 0.62f, h * 0.49f)
            lineTo(w * 0.90f, h * 0.28f)
            close()
        }
        val rWingMid = Path().apply {
            moveTo(w * 0.87f, h * 0.36f)
            lineTo(w * 0.64f, h * 0.52f)
            lineTo(w * 0.58f, h * 0.67f)
            lineTo(w * 0.44f, h * 0.72f)
            lineTo(w * 0.48f, h * 0.79f)
            lineTo(w * 0.64f, h * 0.72f)
            lineTo(w * 0.71f, h * 0.56f)
            lineTo(w * 0.83f, h * 0.46f)
            close()
        }
        drawPath(rWingTop, color = brightCyan)
        drawPath(rWingMid, color = electricBlue)
    }
}

/**
 * Single-hand MediaPipe HandLandmarker + CameraX preview.
 * Binds Preview FIRST so the camera always opens even if the model fails,
 * and displays any real error directly in handStatus.
 */
@Composable
private fun LiveHandGestureCamera(
    onStatus: (String) -> Unit,
    onGrab: () -> Unit,
    onThrow: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val mainExec = remember { ContextCompat.getMainExecutor(context) }
    val analysisExec = remember { Executors.newSingleThreadExecutor() }

    val latestStatus by rememberUpdatedState(onStatus)
    val latestGrab by rememberUpdatedState(onGrab)
    val latestThrow by rememberUpdatedState(onThrow)

    val landmarker = remember {
        try {
            val baseOptions = BaseOptions.builder()
                .setModelAssetPath("hand_landmarker.task")
                .build()
            val options = HandLandmarker.HandLandmarkerOptions.builder()
                .setBaseOptions(baseOptions)
                .setRunningMode(RunningMode.IMAGE)
                .setNumHands(1) // Lock strictly to 1st hand; disable 2nd/3rd hands
                .setMinHandDetectionConfidence(0.55f)
                .setMinHandPresenceConfidence(0.55f)
                .setMinTrackingConfidence(0.5f)
                .build()
            HandLandmarker.createFromOptions(context, options)
        } catch (e: Exception) {
            latestStatus("Model error: ${e.message}")
            null
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            try { landmarker?.close() } catch (_: Exception) {}
            analysisExec.shutdown()
        }
    }

    AndroidView(
        modifier = modifier
            .fillMaxWidth()
            .height(190.dp)
            .clip(RoundedCornerShape(14.dp))
            .border(1.dp, Cyan.copy(alpha = 0.5f), RoundedCornerShape(14.dp)),
        factory = { ctx ->
            val previewView = PreviewView(ctx).apply {
                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            }
            val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
            var lastInferMs = 0L
            var lastState = "NONE" // NONE, OPEN, FIST
            var lastActionMs = 0L

            cameraProviderFuture.addListener({
                try {
                    val provider = cameraProviderFuture.get()
                    val preview = Preview.Builder().build().also {
                        it.setSurfaceProvider(previewView.surfaceProvider)
                    }
                    val selector = if (provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) {
                        CameraSelector.DEFAULT_FRONT_CAMERA
                    } else {
                        CameraSelector.DEFAULT_BACK_CAMERA
                    }

                    // Bind Preview first so camera always opens
                    provider.unbindAll()
                    if (landmarker == null) {
                        provider.bindToLifecycle(lifecycleOwner, selector, preview)
                        latestStatus("Camera ON (check hand_landmarker.task in assets)")
                        return@addListener
                    }

                    val analysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                        .build()

                    analysis.setAnalyzer(analysisExec) { imageProxy ->
                        val now = System.currentTimeMillis()
                        if (now - lastInferMs < 180L) {
                            imageProxy.close()
                            return@setAnalyzer
                        }
                        lastInferMs = now
                        try {
                            val bmp = imageProxyToBitmap(imageProxy)
                            val mpImage = BitmapImageBuilder(bmp).build()
                            val result: HandLandmarkerResult = landmarker.detect(mpImage)
                            bmp.recycle()

                            val landmarks = result.landmarks().firstOrNull()
                            if (landmarks == null) {
                                lastState = "NONE"
                                mainExec.execute { latestStatus("Hand: Waiting (1st hand only)") }
                            } else {
                                val wrist = landmarks[0]
                                val tipIndices = intArrayOf(8, 12, 16, 20)
                                val pipIndices = intArrayOf(6, 10, 14, 18)
                                var extended = 0
                                for (i in 0..3) {
                                    val tip = landmarks[tipIndices[i]]
                                    val pip = landmarks[pipIndices[i]]
                                    val tipDist = hypot(tip.x() - wrist.x(), tip.y() - wrist.y())
                                    val pipDist = hypot(pip.x() - wrist.x(), pip.y() - wrist.y())
                                    if (tipDist > pipDist * 1.12f) extended++
                                }
                                val curState = when {
                                    extended >= 3 -> "OPEN"
                                    extended <= 1 -> "FIST"
                                    else -> lastState
                                }
                                if (now - lastActionMs > 1200L) {
                                    if (lastState == "OPEN" && curState == "FIST") {
                                        lastActionMs = now
                                        mainExec.execute {
                                            latestStatus("Hand: GRAB detected")
                                            latestGrab()
                                        }
                                    } else if (lastState == "FIST" && curState == "OPEN") {
                                        lastActionMs = now
                                        mainExec.execute {
                                            latestStatus("Hand: THROW detected")
                                            latestThrow()
                                        }
                                    } else {
                                        mainExec.execute { latestStatus("Hand locked: $curState") }
                                    }
                                }
                                lastState = curState
                            }
                        } catch (e: Exception) {
                            mainExec.execute { latestStatus("Frame error: ${e.message}") }
                        } finally {
                            imageProxy.close()
                        }
                    }

                    try {
                        provider.bindToLifecycle(lifecycleOwner, selector, preview, analysis)
                        latestStatus("Camera & hand tracker ON")
                    } catch (e: Exception) {
                        provider.unbindAll()
                        provider.bindToLifecycle(lifecycleOwner, selector, preview)
                        latestStatus("Camera ON (preview only: ${e.message})")
                    }
                } catch (e: Exception) {
                    latestStatus("Camera error: ${e.message}")
                }
            }, mainExec)
            previewView
        }
    )
}

private fun imageProxyToBitmap(imageProxy: ImageProxy): Bitmap {
    val bmp = Bitmap.createBitmap(imageProxy.width, imageProxy.height, Bitmap.Config.ARGB_8888)
    bmp.copyPixelsFromBuffer(imageProxy.planes[0].buffer)
    val rot = imageProxy.imageInfo.rotationDegrees
    return if (rot != 0) {
        val matrix = Matrix().apply { postRotate(rot.toFloat()) }
        val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, matrix, true)
        bmp.recycle()
        rotated
    } else {
        bmp
    }
}

@Composable
private fun HomePage(
    prof: UserProfile,
    connected: Boolean,
    isActive: Boolean,
    isScanning: Boolean,
    statusMsg: String,
    handStatus: String,
    onToggleCore: () -> Unit,
    onScanConnect: () -> Unit,
    onModeChange: (String) -> Unit,
    onPrimaryAction: () -> Unit,
    onHandStatus: (String) -> Unit,
    onGrab: () -> Unit,
    onThrow: () -> Unit
) {
    val inf = rememberInfiniteTransition(label = "radar")
    val rot by inf.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(if (prof.ecoMode) 18000 else 9000, easing = LinearEasing)),
        label = "spin"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("AeroDrop", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = TextMain)
                Text("Zero-cloud TCP stream • Port ${prof.port}", fontSize = 11.sp, color = TextMuted)
            }
            StatusPill(text = if (connected) "ONLINE" else "STANDBY", color = if (connected) OkGreen else Cyan)
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceGlass),
            border = BorderStroke(1.dp, Cyan.copy(alpha = 0.35f))
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (isActive) {
                    LiveHandGestureCamera(
                        onStatus = onHandStatus,
                        onGrab = onGrab,
                        onThrow = onThrow
                    )
                    Text(handStatus, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = Cyan)
                }

                Box(modifier = Modifier.size(136.dp), contentAlignment = Alignment.Center) {
                    Canvas(modifier = Modifier.fillMaxSize().rotate(rot)) {
                        val r = size.minDimension / 2f
                        drawCircle(Cyan.copy(alpha = 0.25f), r, style = Stroke(2f))
                        drawCircle(Violet.copy(alpha = 0.5f), r * 0.78f, style = Stroke(3f))
                    }
                    Box(
                        modifier = Modifier
                            .size(74.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.radialGradient(
                                    if (isActive) listOf(Color(0xFF7EFFD4), OkGreen, Color(0xFF04201C))
                                    else listOf(Color(0xFF7EF9FF), Color(0xFF0099CC), Color(0xFF071936))
                                )
                            )
                            .border(1.5.dp, Color.White.copy(alpha = 0.4f), CircleShape)
                            .clickable { onToggleCore() },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (isActive) "ACTIVE" else "SYNC",
                            color = BgRoot,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 1.sp
                        )
                    }
                }

                Text(
                    text = if (isScanning) "Scanning Wi-Fi..." else if (connected) "Host PC Linked" else "Ready to Discover Host",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextMain
                )
                Text(
                    text = statusMsg,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = TextMuted
                )

                Button(
                    onClick = onScanConnect,
                    modifier = Modifier.fillMaxWidth().height(46.dp),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (connected) Danger else Cyan,
                        contentColor = if (connected) Color.White else BgRoot
                    )
                ) {
                    Text(
                        text = if (connected) "DISCONNECT HOST" else "CONNECT NEARBY HOST",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 1.sp
                    )
                }
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BentoTile("PROTOCOL", "TCP", Modifier.weight(1f))
            BentoTile("PORT", "${prof.port}", Modifier.weight(1f))
            BentoTile("CHUNK", "${prof.chunkKb}KB", Modifier.weight(1f))
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceGlass),
            border = BorderStroke(1.dp, BorderDim)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("AERODROP MODE", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = Cyan, letterSpacing = 1.2.sp)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("screenshot" to "Capture", "file" to "Select & Fling").forEach { (id, label) ->
                        val sel = prof.mode == id
                        OutlinedButton(
                            onClick = { onModeChange(id) },
                            modifier = Modifier.weight(1f).height(42.dp),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, if (sel) Cyan else BorderDim),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (sel) Cyan.copy(alpha = 0.16f) else SurfaceHi,
                                contentColor = if (sel) Cyan else TextMuted
                            ),
                            contentPadding = PaddingValues(horizontal = 6.dp)
                        ) {
                            Text(label, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Text(
                    text = if (prof.mode == "screenshot") "Grab (Open→Fist): sends screenshot • Throw (Fist→Open): confirms & opens"
                    else "Grab (Open→Fist): opens file picker • Throw (Fist→Open): confirms & opens",
                    fontSize = 10.5.sp,
                    color = TextMuted
                )
                Button(
                    onClick = onPrimaryAction,
                    modifier = Modifier.fillMaxWidth().height(46.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, Cyan.copy(alpha = 0.45f)),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Violet.copy(alpha = 0.25f),
                        contentColor = TextMain
                    )
                ) {
                    Text(
                        text = if (prof.mode == "screenshot") "CAPTURE & SEND SCREENSHOT" else "STREAM FILE TO HOST",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun VaultPage(
    files: List<VaultFile>,
    search: String,
    filterTag: String,
    onSearch: (String) -> Unit,
    onFilter: (String) -> Unit,
    onSend: () -> Unit,
    onSave: (VaultFile) -> Unit,
    onOpen: (VaultFile) -> Unit,
    onDelete: (VaultFile) -> Unit
) {
    val shown = files.filter {
        (filterTag == "All" || it.tag == filterTag) &&
            it.name.contains(search, ignoreCase = true)
    }
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("Vault", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = TextMain)
                Text("App-private sandbox • ${files.size} items (no cap)", fontSize = 11.sp, color = TextMuted)
            }
            TextButton(onClick = onSend) { Text("+ Send", color = Cyan, fontWeight = FontWeight.Bold) }
        }
        OutlinedTextField(
            value = search,
            onValueChange = onSearch,
            placeholder = { Text("Search vault files...", color = TextMuted, fontSize = 12.sp) },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("All", "Images", "Docs").forEach { tag ->
                val sel = filterTag == tag
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (sel) Cyan.copy(alpha = 0.16f) else SurfaceGlass)
                        .border(1.dp, if (sel) Cyan else BorderDim, RoundedCornerShape(999.dp))
                        .clickable { onFilter(tag) }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(tag, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (sel) Cyan else TextMuted)
                }
            }
        }
        if (shown.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Private Vault is empty.", color = TextMuted, fontSize = 13.sp)
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(shown, key = { it.file.absolutePath }) { vf ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(SurfaceGlass)
                            .border(1.dp, if (vf.isPending) Gold.copy(alpha = 0.55f) else BorderDim, RoundedCornerShape(12.dp))
                            .clickable { onOpen(vf) }
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(vf.name, color = TextMain, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${(vf.sizeBytes / 1024).coerceAtLeast(1)} KB" + if (vf.isPending) " • PENDING" else "",
                                color = if (vf.isPending) Gold else TextMuted,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        TextButton(onClick = { onSave(vf) }, contentPadding = PaddingValues(6.dp)) {
                            Text("Save", color = Cyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        TextButton(onClick = { onDelete(vf) }, contentPadding = PaddingValues(6.dp)) {
                            Text("×", color = Danger, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsPage(
    prof: UserProfile,
    onUpdate: ((UserProfile) -> UserProfile) -> Unit,
    onClearCache: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Settings", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = TextMain)
        Text("Per-profile settings for ${prof.name}", fontSize = 11.sp, color = TextMuted)

        Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = SurfaceGlass), border = BorderStroke(1.dp, BorderDim)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("NETWORK & DISCOVERY", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = Cyan, letterSpacing = 1.2.sp)
                SettingSwitch("Auto-Discover Host", "Scan Wi-Fi for port ${prof.port}", prof.autoDiscover) { v -> onUpdate { it.copy(autoDiscover = v) } }
                SettingSwitch("Auto-Reconnect", "Restore link on app resume", prof.autoReconnect) { v -> onUpdate { it.copy(autoReconnect = v) } }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = prof.hostIp,
                        onValueChange = { v -> onUpdate { it.copy(hostIp = v.trim()) } },
                        label = { Text("Fallback IP", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1.7f)
                    )
                    OutlinedTextField(
                        value = prof.port.toString(),
                        onValueChange = { v -> v.toIntOrNull()?.let { p -> onUpdate { it.copy(port = p) } } },
                        label = { Text("Port", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(0.9f)
                    )
                }
            }
        }

        Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = SurfaceGlass), border = BorderStroke(1.dp, BorderDim)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("TRANSFER & HUD", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = Cyan, letterSpacing = 1.2.sp)
                SettingSwitch("Background Receive", "TCP listener on :${prof.port}", prof.bgReceive) { v -> onUpdate { it.copy(bgReceive = v) } }
                SettingSwitch("Overwrite Prompt", "Rename duplicates automatically when off", prof.overwritePrompt) { v -> onUpdate { it.copy(overwritePrompt = v) } }
                SettingSwitch("Keep Screen Awake", "Stay on during transfers", prof.keepAwake) { v -> onUpdate { it.copy(keepAwake = v) } }
                SettingSwitch("Haptic Feedback", "Vibrate on link & drop", prof.haptics) { v -> onUpdate { it.copy(haptics = v) } }
                SettingSwitch("Battery Saver", "Slower radar animation", prof.ecoMode) { v -> onUpdate { it.copy(ecoMode = v) } }
                Text("Buffer Chunk: ${prof.chunkKb} KB", fontSize = 11.sp, color = TextMain)
                Slider(value = prof.chunkKb.toFloat(), onValueChange = { v -> onUpdate { it.copy(chunkKb = v.toInt()) } }, valueRange = 16f..256f)
                OutlinedButton(onClick = onClearCache, modifier = Modifier.fillMaxWidth()) { Text("Clear Temp Cache", color = Cyan) }
            }
        }
    }
}

@Composable
private fun ProfilePage(
    profiles: List<UserProfile>,
    activeIdx: Int,
    newName: String,
    onNewName: (String) -> Unit,
    onSelect: (Int) -> Unit,
    onAdd: () -> Unit,
    onDelete: (Int) -> Unit
) {
    val active = profiles[activeIdx]
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Profile", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = TextMain)
        Text("${profiles.size} / 5 local profiles • Isolated settings", fontSize = 11.sp, color = TextMuted)

        Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = SurfaceGlass), border = BorderStroke(1.dp, Gold.copy(alpha = 0.45f))) {
            Column(modifier = Modifier.fillMaxWidth().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    modifier = Modifier.size(56.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Gold, Color(0xFFFF8800)))),
                    contentAlignment = Alignment.Center
                ) {
                    Text(active.name.take(1).uppercase(), color = BgRoot, fontSize = 22.sp, fontWeight = FontWeight.Black)
                }
                Text(active.name, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = TextMain)
                Text("${active.transfers} transfers • Port ${active.port}", fontSize = 11.sp, color = Gold)
            }
        }

        Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = SurfaceGlass), border = BorderStroke(1.dp, BorderDim)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("SWITCH PROFILE", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = Cyan, letterSpacing = 1.2.sp)
                profiles.forEachIndexed { idx, p ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (idx == activeIdx) Cyan.copy(alpha = 0.12f) else SurfaceHi)
                            .clickable { onSelect(idx) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(p.name + if (idx == activeIdx) " (ACTIVE)" else "", color = TextMain, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        if (profiles.size > 1) {
                            TextButton(onClick = { onDelete(idx) }, contentPadding = PaddingValues(4.dp)) { Text("Del", color = Danger, fontSize = 11.sp) }
                        }
                    }
                }
                if (profiles.size < 5) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = newName,
                            onValueChange = onNewName,
                            placeholder = { Text("New profile name...", fontSize = 12.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(onClick = onAdd, colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = BgRoot)) {
                            Text("Add", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BentoTile(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(SurfaceGlass)
            .border(1.dp, BorderDim, RoundedCornerShape(14.dp))
            .padding(10.dp)
    ) {
        Text(label, fontSize = 9.sp, fontWeight = FontWeight.Bold, color = TextMuted, letterSpacing = 0.8.sp)
        Text(value, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, fontFamily = FontFamily.Monospace, color = TextMain)
    }
}

@Composable
private fun StatusPill(text: String, color: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(color.copy(alpha = 0.14f))
            .border(1.dp, color.copy(alpha = 0.6f), RoundedCornerShape(999.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(text, fontSize = 9.5.sp, fontWeight = FontWeight.ExtraBold, color = color, letterSpacing = 0.8.sp)
    }
}

@Composable
private fun SettingSwitch(title: String, sub: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = TextMain)
            Text(sub, fontSize = 10.5.sp, color = TextMuted)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

// ==================== NETWORK & FILE HELPERS ====================

private fun getLocalIpv4(): String? {
    return try {
        val ifaces = NetworkInterface.getNetworkInterfaces()
        while (ifaces.hasMoreElements()) {
            val iface = ifaces.nextElement()
            if (!iface.isUp || iface.isLoopback) continue
            val addrs = iface.inetAddresses
            while (addrs.hasMoreElements()) {
                val addr = addrs.nextElement()
                if (addr is Inet4Address && !addr.isLoopbackAddress) {
                    val ip = addr.hostAddress ?: continue
                    if (ip.startsWith("192.168.") || ip.startsWith("10.") || ip.startsWith("172.")) {
                        return ip
                    }
                }
            }
        }
        null
    } catch (_: Exception) {
        null
    }
}

private fun isPortOpen(ip: String, port: Int, timeoutMs: Int): Boolean = try {
    Socket().use { s ->
        s.connect(InetSocketAddress(ip, port), timeoutMs)
        true
    }
} catch (_: Exception) {
    false
}

private suspend fun discoverHostOnWifi(context: Context, port: Int): String? {
    return coroutineScope {
        val myIp = getLocalIpv4() ?: run {
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                ?: return@coroutineScope null
            @Suppress("DEPRECATION")
            val ipInt = wm.connectionInfo?.ipAddress ?: 0
            if (ipInt == 0) return@coroutineScope null
            "${ipInt and 0xFF}.${(ipInt shr 8) and 0xFF}.${(ipInt shr 16) and 0xFF}.${(ipInt shr 24) and 0xFF}"
        }
        val prefix = myIp.substringBeforeLast(".")
        val myLast = myIp.substringAfterLast(".").toIntOrNull() ?: -1

        val found = java.util.concurrent.atomic.AtomicReference<String?>(null)
        val batches = (1..254).filter { it != myLast }.chunked(32)
        for (batch in batches) {
            if (found.get() != null) break
            batch.map { host ->
                async(Dispatchers.IO) {
                    val candidate = "$prefix.$host"
                    if (found.get() == null && isPortOpen(candidate, port, 160)) {
                        found.compareAndSet(null, candidate)
                    }
                }
            }.awaitAll()
        }
        found.get()
    }
}

private fun sendTcpFile(
    ip: String,
    port: Int,
    filename: String,
    filesize: Long,
    input: InputStream,
    chunkSize: Int
): Boolean = try {
    val safeName = filename.replace("|", "_").replace("\n", "_")
    Socket().use { s ->
        s.connect(InetSocketAddress(ip, port), 4000)
        s.soTimeout = 30000
        val out = BufferedOutputStream(s.getOutputStream())
        out.write("$safeName|$filesize\n".toByteArray(Charsets.UTF_8))
        val buf = ByteArray(chunkSize.coerceIn(16384, 262144))
        var read: Int
        while (input.read(buf).also { read = it } != -1) {
            out.write(buf, 0, read)
        }
        out.flush()
    }
    true
} catch (_: Exception) {
    false
}

private suspend fun receiveTcpFile(
    client: Socket,
    vaultDir: File,
    overwrite: Boolean,
    onSaved: suspend (String) -> Unit,
    onError: suspend (String) -> Unit
) {
    var dest: File? = null
    try {
        client.use { s ->
            s.soTimeout = 30000
            val input = s.getInputStream()
            val header = ByteArrayOutputStream()
            while (header.size() < 512) {
                val b = input.read()
                if (b == -1 || b == '\n'.code) break
                header.write(b)
            }
            val line = header.toString("UTF-8").trim()
            if (line.isBlank()) {
                onError("Empty header from ${s.inetAddress?.hostAddress}")
                return
            }
            val rawName = line.substringBefore("|").substringAfterLast("/").substringAfterLast("\\").trim()
            val baseName = if (rawName.isNotBlank()) rawName else "drop_${System.currentTimeMillis()}.bin"
            val targetFile = if (overwrite || !File(vaultDir, baseName).exists()) {
                File(vaultDir, baseName)
            } else {
                File(vaultDir, "${System.currentTimeMillis()}_$baseName")
            }
            dest = targetFile
            var totalBytes = 0L
            BufferedOutputStream(FileOutputStream(targetFile), 65536).use { out ->
                val buf = ByteArray(65536)
                var read: Int
                while (input.read(buf).also { read = it } != -1) {
                    out.write(buf, 0, read)
                    totalBytes += read
                }
                out.flush()
            }
            if (totalBytes == 0L) {
                targetFile.delete()
                onError("0 bytes received for $baseName")
                return
            }
            onSaved(targetFile.name)
        }
    } catch (e: Exception) {
        dest?.let { if (it.exists() && it.length() == 0L) it.delete() }
        onError(e.message ?: "Socket receive error")
    }
}

private fun queryFileMeta(context: Context, uri: Uri): Pair<String, Long> {
    var name = "aerodrop_${System.currentTimeMillis()}"
    var size = 0L
    context.contentResolver.query(uri, null, null, null, null)?.use { c ->
        val nIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        val sIdx = c.getColumnIndex(OpenableColumns.SIZE)
        if (c.moveToFirst()) {
            if (nIdx >= 0) name = c.getString(nIdx) ?: name
            if (sIdx >= 0) size = c.getLong(sIdx)
        }
    }
    return name to size
}

private fun captureViewBitmap(view: View): Bitmap {
    val bmp = Bitmap.createBitmap(view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bmp)
    view.draw(canvas)
    return bmp
}

private fun exportToDownloads(context: Context, file: File): String {
    return try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, file.name)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/AeroLink")
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return "Export failed"
            context.contentResolver.openOutputStream(uri)?.use { out -> FileInputStream(file).copyTo(out) }
        } else {
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "AeroLink")
            if (!dir.exists()) dir.mkdirs()
            FileInputStream(file).use { inp -> FileOutputStream(File(dir, file.name)).use { inp.copyTo(it) } }
        }
        "Saved ${file.name} to Downloads/AeroLink"
    } catch (e: Exception) {
        "Export error: ${e.message}"
    }
}

private fun openVaultFile(context: Context, file: File) {
    try {
        val ext = file.extension.lowercase(Locale.US)
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Open ${file.name}"))
    } catch (_: Exception) {}
}



private fun sendHelloToLaptop(hostIp: String, udpPort: Int, tcpPort: Int) {
    try {
        val msg = "AEROLINK_HELLO|MOBILE|$tcpPort".toByteArray(Charsets.UTF_8)
        DatagramSocket().use { ds ->
            val packet = DatagramPacket(msg, msg.size, InetAddress.getByName(hostIp), udpPort)
            ds.send(packet)
        }
    } catch (_: Exception) {}
}
