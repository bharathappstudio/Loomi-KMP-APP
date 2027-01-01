package com.echo.loomi

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.ToneGenerator
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** What the CALLER hears while the other phone is ringing. */
object CallerTune {
    private const val TAG = "CallerTune"
    private const val SONG = "Right Now (Na Na Na) Akon"

    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(Dispatchers.Main)
    private var player: MediaPlayer? = null
    private var tone: ToneGenerator? = null
    private var session = 0 // changes on stop, so a late download never plays

    fun start(context: Context) {
        val app = context.applicationContext
        handler.post {
            release()
            val mine = ++session
            Log.d(TAG, "Start")

            // Media volume at zero means no sound at all: tell the user
            val audio = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            if (audio.getStreamVolume(AudioManager.STREAM_MUSIC) == 0) {
                Toast.makeText(app, "Turn up media volume to hear the caller tune", Toast.LENGTH_LONG).show()
            }

            // 1. Full song from res/raw/callertune.mp3, if you added one
            val raw = app.resources.getIdentifier("callertune", "raw", app.packageName)
            if (raw != 0) {
                play(app, Uri.parse("android.resource://${app.packageName}/$raw"), mine)
                return@post
            }

            // 2. Otherwise the same iTunes search as Story (30 second preview)
            beep() // normal ringing while the song loads
            scope.launch {
                val songs = searchMusic(SONG).filter { it.previewUrl.isNotBlank() } // Story's search
                val song = songs.firstOrNull { it.artistName.contains("Akon") } ?: songs.firstOrNull()
                Log.d(TAG, "Found ${songs.size} songs, using ${song?.trackName}")
                if (mine == session && song != null) play(app, Uri.parse(song.previewUrl), mine)
            }
        }
    }

    fun stop() {
        handler.post {
            session++
            release()
        }
    }

    private fun play(context: Context, uri: Uri, mine: Int) {
        try {
            player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                setDataSource(context, uri)
                isLooping = true
                setOnPreparedListener {
                    if (mine == session) {
                        tone?.release()
                        tone = null
                        it.start()
                        Log.d(TAG, "Song playing")
                    }
                }
                setOnErrorListener { _, what, _ ->
                    Log.e(TAG, "Cannot play song: $what")
                    if (mine == session) beep()
                    true
                }
                prepareAsync()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Cannot play song", e)
            beep()
        }
    }

    private fun beep() {
        if (tone != null) return
        tone = try {
            ToneGenerator(AudioManager.STREAM_MUSIC, 70).also {
                it.startTone(ToneGenerator.TONE_SUP_RINGTONE)
            }
        } catch (e: RuntimeException) {
            null
        }
    }

    private fun release() {
        player?.release()
        player = null
        tone?.release()
        tone = null
    }
}
