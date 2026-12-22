package com.echo.loomi

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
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
import kotlinx.coroutines.delay
import java.io.File
import java.util.Locale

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
    val downloadManager = remember { context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager }

    // States (saveable: rotating the phone does not restart the download)
    var downloadId by rememberSaveable { mutableLongStateOf(-1L) }
    var progress by rememberSaveable { mutableFloatStateOf(0f) }
    var isDownloading by rememberSaveable { mutableStateOf(false) }
    var askedPermission by rememberSaveable { mutableStateOf(false) }
    var speed by remember { mutableFloatStateOf(0f) } // bytes per second

    val backgroundGreen = Color(0xFF66BB6A)
    val white = Color(0xFFFFFFFF)

    fun beginDownload() {
        try {
            progress = 0f
            downloadId = startDownload(context, downloadManager)
            isDownloading = true
        } catch (e: Exception) {
            Toast.makeText(context, "Download Failed", Toast.LENGTH_SHORT).show()
        }
    }

    // starts the download when the user comes back from the permission screen
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (canInstall(context)) beginDownload()
    }

    // AUTO-START TRIGGER
    LaunchedEffect(Unit) {
        if (downloadId == -1L) {
            if (canInstall(context)) {
                beginDownload()
            } else if (!askedPermission) {
                askedPermission = true
                permissionLauncher.launch(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri())
                )
            }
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
                installApk(context)
            } else if (!found || status == DownloadManager.STATUS_FAILED) {
                // failed, or cancelled from the notification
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
            // keeps the content clear of the status bar, navigation bar and notch
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        // Main Content Area (Centers your original LoadingIndicator)
        Box(
            modifier = Modifier
                .weight(30f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            LoadingIndicator(color = white)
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
                    text = "Updating Echo: ${(progress * 100).toInt()}%  •  ${formatSpeed(speed)}",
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

private fun canInstall(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

private fun formatSpeed(bytesPerSecond: Float): String =
    if (bytesPerSecond >= 1024 * 1024) String.format(Locale.US, "%.1f MB/s", bytesPerSecond / (1024 * 1024))
    else String.format(Locale.US, "%.0f KB/s", bytesPerSecond / 1024)

private fun startDownload(context: Context, manager: DownloadManager): Long {
    val url = "https://github.com/bharathappstudio/Loomi-KMP-APP/releases/download/latest/app-release.apk"
    val file = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "update.apk")
    if (file.exists()) file.delete()

    val request = DownloadManager.Request(Uri.parse(url))
        .setTitle("Echo Update")
        .setDescription("Downloading new version...")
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
