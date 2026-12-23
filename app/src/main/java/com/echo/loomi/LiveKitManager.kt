package com.echo.loomi

import android.content.Context
import android.media.AudioManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class LiveKitManager(
    private val context: Context,
    private val listener: LiveKitCallListener
) {
    companion object {
        private const val TAG = "LiveKitManager"
    }

    private var scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    fun connect(roomName: String, participantIdentity: String, participantName: String = participantIdentity) {
        scope.launch {
            withContext(Dispatchers.Main) {
                listener.onError("LiveKit access requires a short-lived token from the trusted backend")
            }
        }
    }

    fun setMicEnabled(enabled: Boolean) {
        scope.launch {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            audioManager.isMicrophoneMute = !enabled
        }
    }

    fun disconnect() {
        scope.launch {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            audioManager.mode = AudioManager.MODE_NORMAL
        }
    }

    fun destroy() {
        scope.cancel()
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    }

    interface LiveKitCallListener {
        fun onConnected()
        fun onDisconnected()
        fun onRemoteAudioReceived()
        fun onParticipantLeft()
        fun onError(message: String)
    }
}

fun generateRoomName(uid1: String, uid2: String): String {
    val sorted = listOf(uid1, uid2).sorted()
    return "loomi-call-${sorted[0].take(8)}-${sorted[1].take(8)}"
}
