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
import org.json.JSONObject
import java.net.URL
import java.net.URLEncoder
import kotlin.concurrent.thread

/** What the CALLER hears while the other phone is ringing. */
object CallerTune {
    private const val TAG = "CallerTune"
    private const val SONG = "Right Now (Na Na Na) Akon"

    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var tone: ToneGenerator? = null
    private var session = 0 // changes on stop, so a late download never plays

    fun start(context: Context) {
        val app = context.applicationContext
        handler.post {
            release()
            val mine = ++session

            // 1. Full song from res/raw/callertune.mp3, if you added one
            val raw = app.resources.getIdentifier("callertune", "raw", app.packageName)
            if (raw != 0) {
                play(app, Uri.parse("android.resource://${app.packageName}/$raw"), mine)
                return@post
            }

            // 2. Otherwise the same iTunes search as Story (30 second preview)
            beep() // normal ringing while the song loads
            thread {
                val url = findPreview()
                handler.post {
                    if (mine == session && url != null) play(app, Uri.parse(url), mine)
                }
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

    private fun findPreview(): String? = try {
        val query = URLEncoder.encode(SONG, "UTF-8")
        val text = URL("https://itunes.apple.com/search?term=$query&media=music&limit=10").readText()
        val results = JSONObject(text).getJSONArray("results")
        (0 until results.length())
            .map { results.getJSONObject(it) }
            .firstOrNull {
                it.optString("trackName").startsWith("Right Now") &&
                    it.optString("artistName").contains("Akon")
            }
            ?.optString("previewUrl")
            ?.takeIf { it.isNotBlank() }
    } catch (e: Exception) {
        Log.e(TAG, "Song search failed", e)
        null
    }

    private fun release() {
        player?.release()
        player = null
        tone?.release()
        tone = null
    }
}
