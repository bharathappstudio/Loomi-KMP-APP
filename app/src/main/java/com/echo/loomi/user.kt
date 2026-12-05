package com.echo.loomi

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.util.Base64
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.echo.loomi.ui.theme.LoomiTheme
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.delay
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

private const val UPDATE_PREFS = "loomi_apple_update_prefs"
private const val KEY_PENDING_REINSTALL = "pending_reinstall_after_uninstall"
private const val STAGED_APK_NAME = "Loomi_Update_Staged.apk"

class EchoActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }

        setContent {
            LoomiTheme {
                HelloWorld()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)
@Composable
fun HelloWorld() {
    val context = LocalContext.current
    val downloadManager = remember { context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager }
    val prefs = remember { context.getSharedPreferences(UPDATE_PREFS, Context.MODE_PRIVATE) }

    // States
    var downloadId by remember { mutableLongStateOf(-1L) }
    var progress by remember { mutableFloatStateOf(0f) }
    var isDownloading by remember { mutableStateOf(false) }
    var isReadyToInstall by remember { mutableStateOf(false) }
    var showAppleUpdateDialog by remember { mutableStateOf(false) }
    var estimatedTime by remember { mutableStateOf("0s") }
    var lastDownloadedBytes by remember { mutableLongStateOf(0L) }
    var lastTimestamp by remember { mutableLongStateOf(0L) }
    val downloadLogs = remember { mutableStateListOf<String>() }
    var showSos by remember { mutableStateOf(true) }

    val white = Color(0xFFFFFFFF)
    val lightGreenBubble = Color(0xFFE8F5E9).copy(alpha = 0.8f)
    val black = Color(0xCC000000)

    // Shake Detector Logic
    val sensorManager = remember { context.getSystemService(Context.SENSOR_SERVICE) as SensorManager }
    val shakeThreshold = 12f
    var lastShakeTimestamp by remember { mutableLongStateOf(0L) }

    DisposableEffect(Unit) {
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent?) {
                if (event == null) return
                val x = event.values[0]
                val y = event.values[1]
                val z = event.values[2]
                val acceleration = Math.sqrt((x * x + y * y + z * z).toDouble()).toFloat() - SensorManager.GRAVITY_EARTH

                if (acceleration > shakeThreshold) {
                    val currentTime = System.currentTimeMillis()
                    if (currentTime - lastShakeTimestamp > 1000) {
                        lastShakeTimestamp = currentTime

                        // Protocol: Always Force Restart on Shake
                        if (downloadId != -1L) {
                            downloadManager.remove(downloadId)
                            downloadLogs.add("[${getCurrentTime()}] > Interrupt: Force restarting by gesture")
                        }

                        if (checkInstallPermission(context)) {
                            isDownloading = true
                            isReadyToInstall = false
                            showSos = false
                            downloadLogs.add("[${getCurrentTime()}] > Action: Shake detected - Starting update")
                            downloadId = startDownload(context, downloadManager)
                        }
                    }
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        sensorManager.registerListener(
            listener,
            sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER),
            SensorManager.SENSOR_DELAY_UI
        )
        onDispose { sensorManager.unregisterListener(listener) }
    }

    // Stop download logic (keep staged APK if user is uninstalling to reinstall)
    DisposableEffect(downloadId, isReadyToInstall) {
        onDispose {
            if (downloadId != -1L && isDownloading) {
                downloadLogs.add("[${getCurrentTime()}] > Interrupt: Download Cancelled")
                if (!isReadyToInstall) {
                    deleteDownloadedApk(context)
                    downloadLogs.add("[${getCurrentTime()}] > Cleanup: Package Deleted")
                }
            }
        }
    }

    // --- Profile Image & Colors (from MainActivity) ---
    val currentUser = FirebaseAuth.getInstance().currentUser
    var currentUserImage by remember { mutableStateOf("") }
    var isLoadingProfile by remember { mutableStateOf(true) }

    val googleColors = listOf(
        Color(0xFF8AB4F8), Color(0xFFF28B82), Color(0xFFFDD663),
        Color(0xFF81C995), Color(0xFF669DF6)
    )
    var colorIndex1 by remember { mutableIntStateOf(0) }
    var colorIndex2 by remember { mutableIntStateOf(1) }
    var colorIndex3 by remember { mutableIntStateOf(2) }

    LaunchedEffect(Unit) {
        val database = FirebaseDatabase.getInstance("https://echo-loomi-app-default-rtdb.firebaseio.com/").reference
        val uid = currentUser?.uid ?: return@LaunchedEffect
        database.child("users").child(uid).child("imageName")
            .addValueEventListener(object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    currentUserImage = snapshot.getValue(String::class.java) ?: ""
                    isLoadingProfile = false
                }

                override fun onCancelled(error: DatabaseError) {}
            })
    }

    LaunchedEffect(Unit) {
        while (true) {
            delay(1500)
            colorIndex1 = (colorIndex1 + 1) % googleColors.size
            colorIndex2 = (colorIndex2 + 1) % googleColors.size
            colorIndex3 = (colorIndex3 + 1) % googleColors.size
        }
    }

    val c1 by animateColorAsState(googleColors[colorIndex1], tween(600), label = "c1")
    val c2 by animateColorAsState(googleColors[colorIndex2], tween(600), label = "c2")
    val c3 by animateColorAsState(googleColors[colorIndex3], tween(600), label = "c3")

    // Bubble Animation Logic
    val transition = rememberInfiniteTransition(label = "bubbles")
    val up1 by transition.animateFloat(-180f, 180f, infiniteRepeatable(tween(7000, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "")
    val up2 by transition.animateFloat(180f, -180f, infiniteRepeatable(tween(9000, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "")
    val side1 by transition.animateFloat(-70f, 70f, infiniteRepeatable(tween(8000, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "")
    val side2 by transition.animateFloat(70f, -70f, infiniteRepeatable(tween(10000, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "")

    // AUTO-START TRIGGER + RESUME STAGED APK AFTER UNINSTALL
    LaunchedEffect(Unit) {
        val androidVersion = Build.VERSION.RELEASE
        val deviceName = Build.MODEL
        val appVersion = "1.0"

        downloadLogs.add("System: Loomi Express v$appVersion")
        downloadLogs.add("Device: $deviceName (Android $androidVersion)")

        val stagedApk = getStagedApkFile()
        val pendingReinstall = prefs.getBoolean(KEY_PENDING_REINSTALL, false)

        if (pendingReinstall && stagedApk.exists() && isValidApk(context, stagedApk)) {
            prefs.edit().putBoolean(KEY_PENDING_REINSTALL, false).apply()
            progress = 1f
            isReadyToInstall = true
            downloadLogs.add("[${getCurrentTime()}] > Resuming: Installing staged APK")
            if (checkInstallPermission(context)) {
                installApkFile(context, stagedApk, downloadLogs, deleteAfterLaunch = false)
            }
            return@LaunchedEffect
        }

        prefs.edit().putBoolean(KEY_PENDING_REINSTALL, false).apply()
        deleteDownloadedApk(context)
        downloadLogs.add("Environment: Initializing clean environment")

        if (!isDownloading && downloadId == -1L) {
            val hasPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.packageManager.canRequestPackageInstalls()
            } else true

            if (hasPermission) {
                isDownloading = true
                isReadyToInstall = false
                showSos = false
                downloadLogs.add("[${getCurrentTime()}] > System: Initializing auto-update")
                downloadId = startDownload(context, downloadManager)
            } else {
                downloadLogs.add("Warning: Install permission required")
                downloadLogs.add("Action: SHAKE PHONE TO START UPDATE")
            }
        }
    }

    // REAL-TIME PROGRESS POLLING
    LaunchedEffect(downloadId) {
        if (downloadId != -1L) {
            var isRunning = true
            while (isRunning) {
                val query = DownloadManager.Query().setFilterById(downloadId)
                val cursor = try {
                    downloadManager.query(query)
                } catch (e: Exception) {
                    null
                }
                if (cursor != null && cursor.moveToFirst()) {
                    @SuppressLint("Range")
                    val downloaded = cursor.getLong(cursor.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                    @SuppressLint("Range")
                    val total = cursor.getLong(cursor.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                    @SuppressLint("Range")
                    val status = cursor.getInt(cursor.getColumnIndex(DownloadManager.COLUMN_STATUS))

                    if (total > 0) {
                        progress = downloaded.toFloat() / total.toFloat()

                        val currentTime = System.currentTimeMillis()
                        if (lastTimestamp != 0L) {
                            val timeDiff = (currentTime - lastTimestamp) / 1000f
                            val bytesDiff = downloaded - lastDownloadedBytes
                            if (bytesDiff > 0 && timeDiff > 0) {
                                val speed = bytesDiff / timeDiff
                                val remainingSeconds = ((total - downloaded) / speed).toLong().coerceAtLeast(0L)
                                estimatedTime = "${remainingSeconds}s"

                                val logMessage = "[${getCurrentTime()}] > IO: ${(progress * 100).toInt()}% • Pkg: $downloaded/$total • ETA: $estimatedTime"
                                if (downloadLogs.size > 200) downloadLogs.removeAt(5)
                                downloadLogs.add(logMessage)
                            }
                        }
                        lastDownloadedBytes = downloaded
                        lastTimestamp = currentTime
                    }

                    if (status == DownloadManager.STATUS_SUCCESSFUL) {
                        isRunning = false
                        isDownloading = false
                        progress = 1f
                        estimatedTime = "0s"
                        downloadLogs.add("[${getCurrentTime()}] > Success: Download completed")

                        val downloadedFile = getPrivateApkFile(context)
                        if (isValidApk(context, downloadedFile)) {
                            stageApkForReinstall(downloadedFile)
                            isReadyToInstall = true
                            showAppleUpdateDialog = true
                        } else {
                            downloadLogs.add("[${getCurrentTime()}] > Error: Downloaded file is not a valid APK")
                            deleteDownloadedApk(context)
                            Toast.makeText(context, "Invalid APK package downloaded", Toast.LENGTH_SHORT).show()
                        }
                    } else if (status == DownloadManager.STATUS_FAILED) {
                        isRunning = false
                        isDownloading = false
                        isReadyToInstall = false
                        downloadId = -1L
                        downloadLogs.add("[${getCurrentTime()}] > Error: Download failed")
                        deleteDownloadedApk(context)
                        Toast.makeText(context, "Download Failed", Toast.LENGTH_SHORT).show()
                    }
                }
                cursor?.close()
                delay(1000)
            }
        }
    }

    val animatedProgress by animateFloatAsState(targetValue = progress, label = "wave")

    if (showAppleUpdateDialog) {
        AppleUpdateInstallDialog(
            onDismiss = { showAppleUpdateDialog = false },
            onUninstallAndReinstall = {
                showAppleUpdateDialog = false
                if (checkInstallPermission(context)) {
                    val staged = getStagedApkFile()
                    if (staged.exists() || stageApkForReinstall(getPrivateApkFile(context))) {
                        prefs.edit().putBoolean(KEY_PENDING_REINSTALL, true).apply()
                        downloadLogs.add("[${getCurrentTime()}] > Apple Update: Uninstalling existing app to reinstall")
                        requestUninstallApp(context, downloadLogs)
                    } else {
                        Toast.makeText(context, "Unable to stage APK for reinstall", Toast.LENGTH_SHORT).show()
                    }
                }
            },
            onInstallDirectly = {
                showAppleUpdateDialog = false
                if (checkInstallPermission(context)) {
                    installApk(context, downloadLogs)
                }
            }
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(white)
    ) {
        // --- FULL SCREEN BUBBLES ---
        Box(Modifier.size(35.dp).offset(x = 50.dp + side1.dp, y = 150.dp + up1.dp).background(lightGreenBubble, CircleShape))
        Box(Modifier.size(25.dp).offset(x = 220.dp + side2.dp, y = 300.dp + up2.dp).background(lightGreenBubble, CircleShape))
        Box(Modifier.size(45.dp).offset(x = 320.dp + side1.dp, y = 500.dp + up1.dp).background(lightGreenBubble, CircleShape))
        Box(Modifier.size(20.dp).offset(x = 100.dp + side2.dp, y = 650.dp + up2.dp).background(lightGreenBubble, CircleShape))
        Box(Modifier.size(30.dp).offset(x = 280.dp + side1.dp, y = 800.dp + up1.dp).background(lightGreenBubble, CircleShape))
        Box(Modifier.size(40.dp).offset(x = 140.dp + side2.dp, y = 450.dp + up2.dp).background(lightGreenBubble, CircleShape))

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            // --- TOP BAR (Same as MainActivity) ---
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                // Profile (Left)
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .align(Alignment.CenterStart)
                        .clip(CircleShape)
                        .background(Color(0xFFFFECB3).copy(alpha = 0.5f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    AnimatedContent(
                        targetState = isLoadingProfile,
                        transitionSpec = {
                            (fadeIn(tween(600)) + scaleIn(initialScale = 0.8f))
                                .togetherWith(fadeOut(tween(600)))
                        },
                        label = "profile_transition"
                    ) { loading ->
                        if (loading) {
                            LoadingIndicator(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                                    .drawWithContent {
                                        drawContent()
                                        drawRect(
                                            brush = Brush.linearGradient(listOf(c1, c2, c3)),
                                            blendMode = BlendMode.SrcAtop
                                        )
                                    },
                                color = Color.White
                            )
                        } else {
                            val profileRequest = remember(currentUserImage) {
                                val data: Any = if (currentUserImage.startsWith("data:image")) {
                                    try {
                                        val base64Data = currentUserImage.substringAfter("base64,")
                                        Base64.decode(base64Data, Base64.DEFAULT)
                                    } catch (e: Exception) {
                                        currentUserImage
                                    }
                                } else if (currentUserImage.startsWith("http")) {
                                    currentUserImage
                                } else if (currentUserImage.isNotEmpty()) {
                                    "file:///android_asset/$currentUserImage"
                                } else {
                                    R.drawable.logo
                                }
                                ImageRequest.Builder(context).data(data).crossfade(true).size(120, 120).build()
                            }
                            AsyncImage(
                                model = profileRequest,
                                contentDescription = "Profile",
                                modifier = Modifier.fillMaxSize().clip(CircleShape),
                                contentScale = ContentScale.Crop,
                                error = painterResource(R.drawable.logo)
                            )
                        }
                    }
                }

                // Logo (Center)
                Image(
                    painter = painterResource(id = R.drawable.logo),
                    contentDescription = "Logo",
                    modifier = Modifier.height(30.dp).align(Alignment.Center),
                    contentScale = ContentScale.Fit,
                    colorFilter = ColorFilter.tint(black)
                )

                // Settings (Right)
                IconButton(
                    onClick = { context.startActivity(Intent(context, Setting::class.java)) },
                    modifier = Modifier.size(35.dp).align(Alignment.CenterEnd).clip(CircleShape).background(Color(0xFFFFECB3).copy(alpha = 0.5f), CircleShape)
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.setting_4),
                        contentDescription = "Settings",
                        modifier = Modifier.size(20.dp),
                        tint = Color.Black
                    )
                }
            }

            // Main Content Area (Only P.Grid Animation)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                MonoLoader(
                    animation = MonoLoaderType.PixelGrid,
                    color = Color.Black,
                    size = 90.dp,
                    speed = 0.8f
                )
            }

            // BOTTOM AREA (Includes Update UI and Footer)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Professional Update Card (Bubble Style)
                AnimatedVisibility(visible = isDownloading || isReadyToInstall) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 8.dp),
                        shape = RoundedCornerShape(24.dp),
                        color = Color(0xFFFFECB3).copy(alpha = 0.4f),
                        border = BorderStroke(1.5.dp, Color(0xFFFFF8E1))
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = if (isReadyToInstall) Icons.Rounded.RestartAlt else Icons.Rounded.CloudDownload,
                                    contentDescription = null,
                                    tint = black,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = if (isReadyToInstall) "Ready to Install / Reinstall" else "Updating Loomi Express",
                                    color = black,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace
                                )
                            }

                            Spacer(modifier = Modifier.height(16.dp))

                            LinearWavyProgressIndicator(
                                progress = { animatedProgress },
                                modifier = Modifier.fillMaxWidth().height(10.dp),
                                color = black,
                                trackColor = black.copy(alpha = 0.1f)
                            )

                            Spacer(modifier = Modifier.height(10.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "${(progress * 100).toInt()}%",
                                    color = black.copy(alpha = 0.7f),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace
                                )
                                Text(
                                    text = if (isReadyToInstall) "Tap Options" else estimatedTime,
                                    color = black.copy(alpha = 0.7f),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace
                                )
                            }

                            if (isReadyToInstall) {
                                Spacer(modifier = Modifier.height(12.dp))
                                Button(
                                    onClick = { showAppleUpdateDialog = true },
                                    shape = RoundedCornerShape(16.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color.Black,
                                        contentColor = Color.White
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "Install / Uninstall & Reinstall",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                            }
                        }
                    }
                }

                // Modern Footer
                Text(
                    text = "Crafted with ♥ by Bharath",
                    fontSize = 13.sp,
                    color = black.copy(alpha = 0.5f),
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp)
                )
            }
        }
    }
}

@Composable
private fun AppleUpdateInstallDialog(
    onDismiss: () -> Unit,
    onUninstallAndReinstall: () -> Unit,
    onInstallDirectly: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFFF9F9FB),
        shape = RoundedCornerShape(28.dp),
        icon = {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFE8F5E9)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.SystemUpdate,
                    contentDescription = null,
                    tint = Color.Black,
                    modifier = Modifier.size(26.dp)
                )
            }
        },
        title = {
            Text(
                text = "Software Update Ready",
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                color = Color.Black,
                textAlign = TextAlign.Center
            )
        },
        text = {
            Text(
                text = "If Android blocks installation because the app already exists or has a signature conflict, uninstall the current version first and reinstall the downloaded update.",
                fontSize = 14.sp,
                color = Color.Black.copy(alpha = 0.72f),
                textAlign = TextAlign.Center
            )
        },
        confirmButton = {
            Button(
                onClick = onUninstallAndReinstall,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color.Black,
                    contentColor = Color.White
                )
            ) {
                Text("Uninstall & Reinstall", fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onInstallDirectly) {
                Text("Install Now", color = Color.Black.copy(alpha = 0.75f))
            }
        }
    )
}

private fun getCurrentTime(): String {
    val sdf = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault())
    return sdf.format(java.util.Date())
}

// --- LOGIC FUNCTIONS ---

private fun getPrivateApkFile(context: Context): File {
    return File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "update.apk")
}

private fun getStagedApkFile(): File {
    val publicDownloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
    return File(publicDownloads, STAGED_APK_NAME)
}

private fun isValidApk(context: Context, file: File): Boolean {
    if (!file.exists() || file.length() <= 0L) return false
    val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        context.packageManager.getPackageArchiveInfo(
            file.absolutePath,
            PackageManager.PackageInfoFlags.of(0L)
        )
    } else {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageArchiveInfo(file.absolutePath, 0)
    }
    return pkgInfo != null && !pkgInfo.packageName.isNullOrBlank()
}

private fun stageApkForReinstall(sourceFile: File): Boolean {
    if (!sourceFile.exists() || sourceFile.length() <= 0L) return false
    return try {
        val destFile = getStagedApkFile()
        destFile.parentFile?.mkdirs()
        FileInputStream(sourceFile).use { input ->
            FileOutputStream(destFile).use { output ->
                input.copyTo(output)
            }
        }
        destFile.exists() && destFile.length() > 0L
    } catch (e: Exception) {
        e.printStackTrace()
        false
    }
}

private fun checkInstallPermission(context: Context): Boolean {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        if (!context.packageManager.canRequestPackageInstalls()) {
            val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = "package:${context.packageName}".toUri()
            }
            context.startActivity(intent)
            return false
        }
    }
    return true
}

private fun startDownload(context: Context, manager: DownloadManager): Long {
    val url = "https://github.com/bharathappstudio/Loomi/releases/download/KMP/app-release.apk"
    val file = getPrivateApkFile(context)

    // Clean up before starting
    if (file.exists()) file.delete()
    val staged = getStagedApkFile()
    if (staged.exists()) staged.delete()

    val request = DownloadManager.Request(Uri.parse(url))
        .setTitle("Loomi Update")
        .setDescription("Downloading new version...")
        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
        .setDestinationUri(Uri.fromFile(file))
        .setAllowedOverMetered(true)
        .setAllowedOverRoaming(true)

    return manager.enqueue(request)
}

@Suppress("DEPRECATION")
private fun requestUninstallApp(context: Context, downloadLogs: MutableList<String>) {
    try {
        val intent = Intent(Intent.ACTION_DELETE).apply {
            data = "package:${context.packageName}".toUri()
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (e: Exception) {
        downloadLogs.add("[${getCurrentTime()}] > Error: Uninstall prompt failed: ${e.message}")
        Toast.makeText(context, "Unable to open uninstall prompt: ${e.message}", Toast.LENGTH_SHORT).show()
    }
}

private fun installApk(context: Context, downloadLogs: MutableList<String>) {
    val stagedFile = getStagedApkFile()
    val privateFile = getPrivateApkFile(context)
    val targetFile = when {
        isValidApk(context, stagedFile) -> stagedFile
        isValidApk(context, privateFile) -> privateFile
        else -> null
    }

    if (targetFile == null) {
        downloadLogs.add("[${getCurrentTime()}] > Error: Valid APK package not found")
        Toast.makeText(context, "APK missing or invalid", Toast.LENGTH_SHORT).show()
        return
    }

    installApkFile(context, targetFile, downloadLogs, deleteAfterLaunch = false)
}

private fun installApkFile(
    context: Context,
    file: File,
    downloadLogs: MutableList<String>,
    deleteAfterLaunch: Boolean
) {
    try {
        downloadLogs.add("[${getCurrentTime()}] > System: Launching package installer")
        val uri = if (targetFileNeedsFileProvider(file)) {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        } else {
            Uri.fromFile(file)
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        if (deleteAfterLaunch && file.exists()) {
            file.delete()
        }
    } catch (e: Exception) {
        downloadLogs.add("[${getCurrentTime()}] > Error: Launch failed: ${e.message}")
        Toast.makeText(context, "Installation failed: ${e.message}", Toast.LENGTH_SHORT).show()
    }
}

private fun targetFileNeedsFileProvider(file: File): Boolean {
    return Build.VERSION.SDK_INT >= Build.VERSION_CODES.N || file.absolutePath.contains("/Android/data/")
}

private fun deleteDownloadedApk(context: Context) {
    try {
        val privateFile = getPrivateApkFile(context)
        if (privateFile.exists()) {
            privateFile.delete()
        }
        val stagedFile = getStagedApkFile()
        if (stagedFile.exists()) {
            stagedFile.delete()
        }
    } catch (e: Exception) {
        e.printStackTrace()
    }
}
