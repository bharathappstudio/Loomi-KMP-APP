package com.echo.loomi

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.IBinder
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.compose.runtime.snapshotFlow
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.media.app.NotificationCompat.MediaStyle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * Play/pause/next/previous notification for MusicPlayer (Shorts.kt), with the
 * same 8-leaf clover album-art crop used everywhere else in the app. Started
 * and stopped by MusicHost whenever MusicPlayer.visible changes.
 */
class MusicNotificationService : Service() {

    companion object {
        private const val NOTIFICATION_ID = 4004
        const val ACTION_PLAY_PAUSE = "com.echo.loomi.music.PLAY_PAUSE"
        const val ACTION_NEXT = "com.echo.loomi.music.NEXT"
        const val ACTION_PREVIOUS = "com.echo.loomi.music.PREVIOUS"
        const val ACTION_STOP = "com.echo.loomi.music.STOP"

        fun start(context: Context) {
            val intent = Intent(context, MusicNotificationService::class.java)
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, MusicNotificationService::class.java))
        }
    }

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var mediaSession: MediaSessionCompat? = null
    private var artJob: Job? = null
    private var lastArtUrl: String? = null
    private var lastArt: Bitmap? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        NotificationHelper.createNotificationChannel(this)

        mediaSession = MediaSessionCompat(this, "LoomiMusic").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() = MusicPlayer.playPause()
                override fun onPause() = MusicPlayer.playPause()
                override fun onSkipToNext() = MusicPlayer.next()
                override fun onSkipToPrevious() = MusicPlayer.previous()
                override fun onStop() = MusicPlayer.stop()
                override fun onSeekTo(pos: Long) {
                    MusicPlayer.seekTo(pos.toInt())
                    refresh()
                }
            })
            isActive = true
        }

        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            buildNotification(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        )

        // Mirror MusicPlayer's own state into the notification + lock screen controls.
        scope.launch {
            snapshotFlow {
                listOf(MusicPlayer.current, MusicPlayer.playing, MusicPlayer.visible, MusicPlayer.durationMs)
            }
                .collect {
                    val track = MusicPlayer.current
                    if (!MusicPlayer.visible) {
                        stopSelf()
                        return@collect
                    }
                    if (track != null && track.image != lastArtUrl) {
                        loadArt(track.image)
                    } else {
                        refresh()
                    }
                }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY_PAUSE -> MusicPlayer.playPause()
            ACTION_NEXT -> MusicPlayer.next()
            ACTION_PREVIOUS -> MusicPlayer.previous()
            ACTION_STOP -> MusicPlayer.stop()
        }
        return START_NOT_STICKY
    }

    // app swiped away from recent apps: stop the song
    override fun onTaskRemoved(rootIntent: Intent?) {
        MusicPlayer.stop()
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        artJob?.cancel()
        scope.cancel()
        mediaSession?.isActive = false
        mediaSession?.release()
        super.onDestroy()
    }

    private fun loadArt(url: String) {
        artJob?.cancel()
        lastArtUrl = url
        lastArt = null
        refresh() // show the song name now, the image follows
        artJob = scope.launch {
            lastArt = withContext(Dispatchers.IO) { downloadCloverArt(url) }
            refresh()
        }
    }

    private fun refresh() {
        updatePlaybackState()
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        manager?.notify(NOTIFICATION_ID, buildNotification())
    }

    private fun updatePlaybackState() {
        val track = MusicPlayer.current
        val state = if (MusicPlayer.playing) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED

        mediaSession?.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY_PAUSE or
                        PlaybackStateCompat.ACTION_PLAY or
                        PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                        PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackStateCompat.ACTION_STOP or
                        PlaybackStateCompat.ACTION_SEEK_TO
                )
                .setState(state, MusicPlayer.positionMs.toLong(), if (MusicPlayer.playing) 1f else 0f)
                .build()
        )
        mediaSession?.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, track?.song ?: "")
                .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, MusicPlayer.durationMs.toLong())
                .putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, lastArt)
                .build()
        )
    }

    private fun pendingServiceIntent(action: String): PendingIntent {
        val intent = Intent(this, MusicNotificationService::class.java).setAction(action)
        return PendingIntent.getService(
            this, action.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildNotification(): Notification {
        val track = MusicPlayer.current
        val playing = MusicPlayer.playing

        val openApp = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val playPauseAction = NotificationCompat.Action(
            if (playing) R.drawable.ic_notif_pause else R.drawable.ic_notif_play,
            if (playing) "Pause" else "Play",
            pendingServiceIntent(ACTION_PLAY_PAUSE)
        )
        val nextAction = NotificationCompat.Action(
            R.drawable.ic_notif_next, "Next", pendingServiceIntent(ACTION_NEXT)
        )
        val previousAction = NotificationCompat.Action(
            R.drawable.ic_notif_previous, "Previous", pendingServiceIntent(ACTION_PREVIOUS)
        )

        return NotificationCompat.Builder(this, NotificationHelper.MUSIC_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notif_blank)
            .setContentTitle(track?.song ?: "Loomi Music")
            .setContentText(MusicPlayer.message.ifEmpty { null })
            .setLargeIcon(lastArt)
            .setOngoing(playing)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp)
            .setDeleteIntent(pendingServiceIntent(ACTION_STOP))
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(previousAction)
            .addAction(playPauseAction)
            .addAction(nextAction)
            .setStyle(
                MediaStyle()
                    .setMediaSession(mediaSession?.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
            .build()
    }

    private fun downloadCloverArt(url: String): Bitmap? {
        if (url.isEmpty()) return null
        return try {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = 8_000
            connection.readTimeout = 8_000
            val bytes = connection.inputStream.use { it.readBytes() }
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
            NotificationHelper.cloverBitmap(bitmap)
        } catch (e: Exception) {
            null
        }
    }
}
