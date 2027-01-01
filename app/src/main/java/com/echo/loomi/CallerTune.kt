package com.echo.loomi

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.util.Log

/**
 * The "tring... tring..." the CALLER hears.
 * Always starts on the ear speaker.
 * Only moves to loudspeaker when the user taps the icon.
 * Call these from the main thread only.
 */
object CallerTune {
    private const val TAG = "CallerTune"

    private var audio: AudioManager? = null
    private var tone: ToneGenerator? = null
    private var isLoud = false   // track the real state

    fun start(context: Context) {
        if (audio != null) return // already ringing
        audio = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audio?.mode = AudioManager.MODE_IN_COMMUNICATION
        isLoud = false
        route(loud = false)   // force earpiece
        ring()
    }

    fun setLoudspeaker(on: Boolean) {
        if (audio == null) return
        if (isLoud == on) return   // already in the correct mode
        isLoud = on
        route(on)
        ring() // restart so the sound moves to the new speaker
    }

    fun stop() {
        val manager = audio ?: return // never started: leave the phone's audio alone
        release()
        isLoud = false
        route(loud = false)
        manager.mode = AudioManager.MODE_NORMAL
        audio = null
    }

    @Suppress("DEPRECATION")
    private fun route(loud: Boolean) {
        val manager = audio ?: return
        if (Build.VERSION.SDK_INT >= 31) {
            if (loud) {
                // Force built-in loudspeaker
                manager.availableCommunicationDevices
                    .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                    ?.let { manager.setCommunicationDevice(it) }
            } else {
                // Force built-in earpiece (not just clear)
                val earpiece = manager.availableCommunicationDevices
                    .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }
                if (earpiece != null) {
                    manager.setCommunicationDevice(earpiece)
                } else {
                    manager.clearCommunicationDevice()
                }
            }
        } else {
            manager.isSpeakerphoneOn = loud
        }
    }

    private fun ring() {
        release()
        try {
            tone = ToneGenerator(AudioManager.STREAM_VOICE_CALL, 90).also {
                it.startTone(ToneGenerator.TONE_SUP_RINGTONE)
            }
        } catch (e: RuntimeException) {
            Log.e(TAG, "Cannot play ringing tone", e)
        }
    }

    private fun release() {
        tone?.stopTone()
        tone?.release()
        tone = null
    }
}
