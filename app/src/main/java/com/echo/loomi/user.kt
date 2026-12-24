package com.echo.loomi

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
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
import kotlinx.coroutines.Dispatchers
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

class EchoActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // transparent system bars with white icons on the green screen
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

    // States (saveable: rotating the phone does not restart the download)
    var downloadId by rememberSaveable { mutableLongStateOf(-1L) }
    var progress by rememberSaveable { mutableFloatStateOf(0f) }
    var isDownloading by rememberSaveable { mutableStateOf(false) }
    var askedPermission by rememberSaveable { mutableStateOf(false) }
    var latestTag by rememberSaveable { mutableStateOf("") }
    var statusMessage by rememberSaveable { mutableStateOf("Checking latest tag...") }
    var speed by remember { mutableFloatStateOf(0f) } // bytes per second

    val backgroundGreen = Color(0xFF66BB6A)
    val white = Color(0xFFFFFFFF)

    suspend fun checkTagAndStartDownload() {
        try {
            statusMessage = "Checking latest tag..."
            val tag = fetchLatestTagOnly()
            if (tag == null) {
                isDownloading = false
                statusMessage = "No tag found"
                return
            }

            latestTag = tag

            if (!isNewerVersion(latest = tag, current = currentVersion)) {
                isDownloading = false
                statusMessage = "Up to date • Latest tag: $tag"
                return
            }

            statusMessage = "New tag found: $tag"
            progress = 0f
            downloadId = startDownload(context, downloadManager, tag)
            isDownloading = true
        } catch (e: Exception) {
            isDownloading = false
            statusMessage = "Tag check failed"
            Toast.makeText(context, "Tag check failed: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    // starts the download check when the user comes back from the permission screen
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        askedPermission = true
    }

    // AUTO-START TRIGGER
    LaunchedEffect(askedPermission) {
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

    // REAL-TIME PROGRESS + SPEED POLLING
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
                speed = if (speed == 0f) current else speed * 0.6f + current * 0.4f // smooth
            }
            lastBytes = downloaded
            lastTime = now

            if (status == DownloadManager.STATUS_SUCCESSFUL) {
                isDownloading = false
                statusMessage = "Ready to install • Tag: $latestTag"
                installApk(context)
            } else if (!found || status == DownloadManager.STATUS_FAILED) {
                // failed, or cancelled from the notification
                isDownloading = false
                downloadId = -1L
                statusMessage = "Download failed • Tag: $latestTag"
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
            // keeps the content clear of the status bar, navigation bar and notch
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        // Main Content Area (Centers LoadingIndicator + auto-updated tag/version text)
        Box(
            modifier = Modifier
                .weight(30f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(horizontal = 24.dp)
            ) {
                LoadingIndicator(color = white)
                Spacer(modifier = Modifier.height(18.dp))
                Text(
                    text = if (latestTag.isNotBlank()) "Latest Tag: $latestTag" else "Latest Tag: ...",
                    color = white,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Installed: ${currentVersion.ifBlank { "unknown" }}",
                    color = white.copy(alpha = 0.9f),
                    fontSize = 13.sp,
                    fontFamily = FontFamily.Monospace,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = statusMessage,
                    color = white.copy(alpha = 0.95f),
                    fontSize = 13.sp,
                    fontFamily = FontFamily.Monospace,
                    textAlign = TextAlign.Center
                )
            }
        }

        // BOTTOM UPDATE UI (Automatically appears during download)
        AnimatedVisibility(visible = isDownloading) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Updating Echo ($latestTag): ${(progress * 100).toInt()}%  •  ${formatSpeed(speed)}",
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

        // Your Original Footer
        Text(
            text = "UI Was Developing By Bharath",
            fontSize = 12.sp,
            color = white,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 24.dp, bottom = 32.dp)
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
