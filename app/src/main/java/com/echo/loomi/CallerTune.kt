package com.echo.loomi

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log

/**
 * The "tring... tring..." the CALLER hears.
 * Always starts and stays on the ear speaker.
 * Only moves to loudspeaker when the user taps the icon.
 * Call these from the main thread only.
 */
object CallerTune {
    private const val TAG = "CallerTune"

    private var audio: AudioManager? = null
    private var tone: ToneGenerator? = null
    private var isLoud = false
    private val handler = Handler(Looper.getMainLooper())

    // Re-assert earpiece every 800ms while ringing (prevents Android auto-switch after ~3s)
    private val forceEarRunnable = object : Runnable {
        override fun run() {
            if (audio != null && !isLoud) {
                route(false)
                handler.postDelayed(this, 800)
            }
        }
    }

    fun start(context: Context) {
        if (audio != null) return // already ringing
        audio = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audio?.mode = AudioManager.MODE_IN_COMMUNICATION
        isLoud = false
        route(loud = false)   // force earpiece immediately
        ring()
        // Keep forcing earpiece so system cannot auto-switch after 2-3 seconds
        handler.removeCallbacks(forceEarRunnable)
        handler.postDelayed(forceEarRunnable, 400)
    }

    fun setLoudspeaker(on: Boolean) {
        if (audio == null) return
        if (isLoud == on) return
        isLoud = on
        handler.removeCallbacks(forceEarRunnable)
        route(on)
        ring() // restart so the sound moves to the new speaker
        if (!on) {
            // if user switched back to ear, start forcing again
            handler.postDelayed(forceEarRunnable, 400)
        }
    }

    fun stop() {
        val manager = audio ?: return
        handler.removeCallbacks(forceEarRunnable)
        release()
        isLoud = false
        route(loud = false)
        manager.mode = AudioManager.MODE_NORMAL
        audio = null
    }

    @Suppress("DEPRECATION")
    private fun route(loud: Boolean) {
        val manager = audio ?: return
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                if (loud) {
                    manager.availableCommunicationDevices
                        .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                        ?.let { manager.setCommunicationDevice(it) }
                } else {
                    // Prefer explicit earpiece
                    val earpiece = manager.availableCommunicationDevices
                        .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }
                    if (earpiece != null) {
                        manager.setCommunicationDevice(earpiece)
                    } else {
                        manager.clearCommunicationDevice()
                    }
                }
            } else {
                // Older Android: force speakerphone off/on
                manager.isSpeakerphoneOn = loud
            }
        } catch (e: Exception) {
            Log.e(TAG, "route failed", e)
        }
    }

    private fun ring() {
        release()
        try {
            // STREAM_VOICE_CALL respects earpiece/speaker routing
            tone = ToneGenerator(AudioManager.STREAM_VOICE_CALL, 85).also {
                it.startTone(ToneGenerator.TONE_SUP_RINGTONE)
            }
        } catch (e: RuntimeException) {
            Log.e(TAG, "Cannot play ringing tone", e)
        }
    }

    private fun release() {
        try {
            tone?.stopTone()
            tone?.release()
        } catch (_: Exception) {}
        tone = null
    }
}
