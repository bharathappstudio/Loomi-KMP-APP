package com.echo.loomi

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlin.math.PI
import kotlin.math.sin

/**
 * The "tring tring" the CALLER hears. Starts on the ear speaker.
 *
 * It is played as real call audio (USAGE_VOICE_COMMUNICATION). Android can drop
 * call mode after a few seconds if no call audio is playing.
 * Call these from the main thread only.
 */
object CallerTune {
    private const val TAG = "CallerTune"
    private const val RATE = 8000

    private var audio: AudioManager? = null
    private var track: AudioTrack? = null
    private var isLoud = false
    private val handler = Handler(Looper.getMainLooper())
    private val stopLater = Runnable { stop() }

    fun start(context: Context) {
        stop() // ends a "call cut" beep that is still playing
        audio = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audio?.mode = AudioManager.MODE_IN_COMMUNICATION
        isLoud = false
        route()
        ring()
    }

    fun setLoudspeaker(on: Boolean) {
        if (audio == null) return
        isLoud = on
        route()
        ring()
    }

    /** "beep beep beep" for 2 seconds when a call is cut. */
    fun playEnd(context: Context) {
        stop()
        val manager = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (manager.mode == AudioManager.MODE_IN_CALL || manager.mode == AudioManager.MODE_RINGTONE) {
            return // do not disturb a normal phone call
        }
        audio = manager
        manager.mode = AudioManager.MODE_IN_COMMUNICATION
        isLoud = false
        route()
        play(beepSamples(), repeat = false)
        handler.postDelayed(stopLater, 2100)
    }

    fun stop() {
        handler.removeCallbacks(stopLater)
        val manager = audio ?: return
        release()
        if (Build.VERSION.SDK_INT >= 31) {
            manager.clearCommunicationDevice()
        } else {
            @Suppress("DEPRECATION")
            manager.isSpeakerphoneOn = false
        }
        manager.mode = AudioManager.MODE_NORMAL
        audio = null
    }

    private val wantedType: Int
        get() = if (isLoud) AudioDeviceInfo.TYPE_BUILTIN_SPEAKER else AudioDeviceInfo.TYPE_BUILTIN_EARPIECE

    private fun route() {
        val manager = audio ?: return
        if (Build.VERSION.SDK_INT >= 31) {
            val device = manager.availableCommunicationDevices.firstOrNull { it.type == wantedType }
            val ok = device != null && manager.setCommunicationDevice(device)
            Log.d(TAG, "Route loud=$isLoud ok=$ok")
        } else {
            @Suppress("DEPRECATION")
            manager.isSpeakerphoneOn = isLoud
        }
    }

    private fun ring() = play(ringSamples(), repeat = true)

    private fun play(samples: ShortArray, repeat: Boolean) {
        release()
        try {
            val newTrack = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(samples.size * 2)
                .build()
            track = newTrack
            newTrack.write(samples, 0, samples.size)
            if (repeat) newTrack.setLoopPoints(0, samples.size, -1) // until stopped
            audio?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                ?.firstOrNull { it.type == wantedType }
                ?.let { newTrack.setPreferredDevice(it) }
            newTrack.play()
        } catch (e: Exception) {
            Log.e(TAG, "Cannot play ringing tone", e)
        }
    }

    // Indian ringing pattern: 0.4s on, 0.2s off, 0.4s on, 2s off
    private fun ringSamples() = ShortArray(RATE * 3) { i ->
        val t = i.toDouble() / RATE
        if (t < 0.4 || (t >= 0.6 && t < 1.0)) {
            val wave = sin(2 * PI * 400 * t) * (0.6 + 0.4 * sin(2 * PI * 25 * t))
            (wave * 12000).toInt().toShort()
        } else {
            0
        }
    }

    // 2 seconds: 0.3s beep, 0.2s silence
    private fun beepSamples() = ShortArray(RATE * 2) { i ->
        if (i % (RATE / 2) < RATE * 3 / 10) {
            (sin(2 * PI * 425 * i / RATE) * 12000).toInt().toShort()
        } else {
            0
        }
    }

    private fun release() {
        try {
            track?.stop()
        } catch (e: IllegalStateException) {
            Log.e(TAG, "Stop failed", e)
        }
        track?.release()
        track = null
    }
}
