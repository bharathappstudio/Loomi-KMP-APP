package com.echo.loomi

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

private const val GITHUB_TAGS_API =
    "https://api.github.com/repos/bharathappstudio/Loomi-KMP-APP/tags"

private const val APK_FILE_NAME = "app-release.apk"

private var lastUpdateCheck = 0L
private var shownTag = ""

/** Shows the in-app card when a newer tag is on GitHub. */
fun checkForUpdate(context: Context) {
    val now = SystemClock.elapsedRealtime()
    if (lastUpdateCheck != 0L && now - lastUpdateCheck < 10 * 60_000) return // every 10 minutes at most
    lastUpdateCheck = now
    val app = context.applicationContext
    CoroutineScope(Dispatchers.Main).launch {
        try {
            val tag = fetchLatestTagOnly() ?: return@launch
            if (tag != shownTag && isNewerVersion(tag, getCurrentVersionName(app))) {
                shownTag = tag
                MessageOverlay.showUpdate(app, tag, APK_FILE_NAME)
            }
        } catch (e: Exception) {
            lastUpdateCheck = 0L // no internet: try again next time
        }
    }
}

class EchoActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        setContent {
            HelloWorld()
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)
@Composable
fun HelloWorld() {
    val context = LocalContext.current
    val downloadManager = remember {
        context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
    }

    val currentVersion = remember { getCurrentVersionName(context) }

    var downloadId by rememberSaveable { mutableLongStateOf(-1L) }
    var progress by rememberSaveable { mutableFloatStateOf(0f) }
    var isDownloading by rememberSaveable { mutableStateOf(false) }
    var askedPermission by rememberSaveable { mutableStateOf(false) }
    var permissionReturns by remember { mutableIntStateOf(0) }
    var latestTag by rememberSaveable { mutableStateOf("") }
    var speed by remember { mutableFloatStateOf(0f) }

    val backgroundGreen = Color(0xFF66BB6A)
    val white = Color(0xFFFFFFFF)

    suspend fun checkTagAndStartDownload(force: Boolean = false) {
        try {
            val tag = fetchLatestTagOnly() ?: return
            latestTag = tag

            // force = phone was shaken: download again even if already latest
            if (!force && !isNewerVersion(latest = tag, current = currentVersion)) return

            progress = 0f
            speed = 0f
            downloadId = startDownload(context, downloadManager, tag)
            isDownloading = true
        } catch (e: Exception) {
            isDownloading = false
            Toast.makeText(context, "Tag check failed: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        askedPermission = true
        permissionReturns++
    }

    LaunchedEffect(askedPermission, permissionReturns) {
        if (downloadId != -1L) return@LaunchedEffect
        if (canInstall(context)) {
            checkTagAndStartDownload()
        } else if (!askedPermission) {
            askedPermission = true
            permissionLauncher.launch(
                Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    "package:${context.packageName}".toUri()
                )
            )
        }
    }

    // shake the phone to download the latest version again
    val scope = rememberCoroutineScope()
    DisposableEffect(Unit) {
        val sensors = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        var lastShake = 0L
        var busy = false
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val (x, y, z) = event.values
                val force = kotlin.math.sqrt(x * x + y * y + z * z) / SensorManager.GRAVITY_EARTH
                val now = SystemClock.elapsedRealtime()
                if (force < 2.3f || now - lastShake < 2_000) return
                lastShake = now
                if (busy || isDownloading) return
                if (canInstall(context)) {
                    busy = true
                    scope.launch {
                        checkTagAndStartDownload(force = true)
                        busy = false
                    }
                } else {
                    permissionLauncher.launch(
                        Intent(
                            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            "package:${context.packageName}".toUri()
                        )
                    )
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        sensors.registerListener(
            listener,
            sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER),
            SensorManager.SENSOR_DELAY_UI
        )
        onDispose { sensors.unregisterListener(listener) }
    }

    LaunchedEffect(downloadId) {
        if (downloadId == -1L || !isDownloading) return@LaunchedEffect

        var lastBytes = -1L
        var lastTime = 0L
        while (isDownloading) {
            val query = DownloadManager.Query().setFilterById(downloadId)
            var found = false
            var status = 0
            var downloaded = 0L
            var total = 0L
            downloadManager.query(query)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    found = true
                    status = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                    downloaded = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                    total = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                }
            }

            if (total > 0) progress = (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)

            val now = SystemClock.elapsedRealtime()
            if (lastBytes >= 0 && now > lastTime) {
                val current = (downloaded - lastBytes).coerceAtLeast(0L) * 1000f / (now - lastTime)
                speed = if (speed == 0f) current else speed * 0.6f + current * 0.4f
            }
            lastBytes = downloaded
            lastTime = now

            if (status == DownloadManager.STATUS_SUCCESSFUL) {
                isDownloading = false
                installApk(context)
            } else if (!found || status == DownloadManager.STATUS_FAILED) {
                isDownloading = false
                downloadId = -1L
                Toast.makeText(context, "Download Failed", Toast.LENGTH_SHORT).show()
            }
            delay(500)
        }
    }

    val animatedProgress by animateFloatAsState(targetValue = progress, label = "wave")

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(backgroundGreen)
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        // Center indicator only (no centered text)
        Box(
            modifier = Modifier
                .weight(30f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            LoadingIndicator(color = white)
        }

        // Bottom download progress UI
        AnimatedVisibility(visible = isDownloading) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "$latestTag  •  ${(progress * 100).toInt()}%  •  ${formatSpeed(speed)}",
                    color = white,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    fontFamily = FontFamily.Monospace,
                )
                Spacer(modifier = Modifier.height(12.dp))
                LinearWavyProgressIndicator(
                    progress = { animatedProgress },
                    modifier = Modifier.fillMaxWidth().height(12.dp),
                    color = white,
                    trackColor = white.copy(alpha = 0.3f)
                )
            }
        }

        // Footer
        Text(
            text = "UI Was Developing By Bharath",
            fontSize = 12.sp,
            color = white,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp, bottom = 32.dp)
        )
    }
}

// --- LOGIC FUNCTIONS ---

private suspend fun fetchLatestTagOnly(): String? = withContext(Dispatchers.IO) {
    val connection = (URL(GITHUB_TAGS_API).openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        setRequestProperty("Accept", "application/vnd.github+json")
        setRequestProperty("User-Agent", "Loomi-Updater")
        connectTimeout = 15_000
        readTimeout = 15_000
    }

    try {
        if (connection.responseCode !in 200..299) {
            throw IllegalStateException("GitHub Tags API HTTP ${connection.responseCode}")
        }
        val body = connection.inputStream.bufferedReader().use { it.readText() }
        val tags = JSONArray(body)
        if (tags.length() == 0) return@withContext null
        tags.optJSONObject(0)?.optString("name")?.takeIf { it.isNotBlank() }
    } finally {
        connection.disconnect()
    }
}

private fun getCurrentVersionName(context: Context): String =
    try {
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.PackageInfoFlags.of(0)
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0)
        }
        info.versionName.orEmpty()
    } catch (_: Exception) {
        ""
    }

private fun isNewerVersion(latest: String, current: String): Boolean {
    val latestParts = latest.removePrefix("v").removePrefix("V")
        .split("-", "+").first().split(".")
        .map { it.toIntOrNull() ?: 0 }
    val currentParts = current.removePrefix("v").removePrefix("V")
        .split("-", "+").first().split(".")
        .map { it.toIntOrNull() ?: 0 }

    val maxLen = maxOf(latestParts.size, currentParts.size)
    for (i in 0 until maxLen) {
        val l = latestParts.getOrElse(i) { 0 }
        val c = currentParts.getOrElse(i) { 0 }
        if (l != c) return l > c
    }
    return false
}

private fun canInstall(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

private fun formatSpeed(bytesPerSecond: Float): String =
    if (bytesPerSecond >= 1024 * 1024) String.format(Locale.US, "%.1f MB/s", bytesPerSecond / (1024 * 1024))
    else String.format(Locale.US, "%.0f KB/s", bytesPerSecond / 1024)

private fun startDownload(context: Context, manager: DownloadManager, tag: String): Long {
    val url = "https://github.com/bharathappstudio/Loomi-KMP-APP/releases/download/$tag/$APK_FILE_NAME"
    val file = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "update.apk")
    if (file.exists()) file.delete()

    val request = DownloadManager.Request(Uri.parse(url))
        .setTitle("Echo Update ($tag)")
        .setDescription("Downloading $APK_FILE_NAME...")
        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
        .setDestinationUri(Uri.fromFile(file))
        .setAllowedOverMetered(true)
        .setAllowedOverRoaming(true)

    return manager.enqueue(request)
}

private fun installApk(context: Context) {
    try {
        val file = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "update.apk")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (e: Exception) {
        Toast.makeText(context, "Auto-Install failed: ${e.message}", Toast.LENGTH_SHORT).show()
    }
}
