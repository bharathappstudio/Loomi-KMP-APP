package com.echo.loomi

import android.content.Context
import android.util.Log
import com.google.android.gms.tasks.Tasks
import com.google.firebase.functions.FirebaseFunctions
import io.livekit.android.LiveKit
import io.livekit.android.events.RoomEvent
import io.livekit.android.events.collect
import io.livekit.android.room.Room
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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

    private var scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var room: Room? = null
    private var connectJob: Job? = null

    // participantIdentity and participantName are kept for CallActivity; the server uses the login uid
    fun connect(roomName: String, participantIdentity: String, participantName: String = participantIdentity) {
        if (connectJob?.isActive == true || room != null) return

        connectJob = scope.launch {
            try {
                // 1. get a token from the Cloud Function
                val data = withContext(Dispatchers.IO) {
                    val call = FirebaseFunctions.getInstance("us-central1")
                        .getHttpsCallable("livekitToken")
                        .call(hashMapOf("room" to roomName))
                    Tasks.await(call, 20, TimeUnit.SECONDS).data as? Map<*, *>
                        ?: error("LiveKit token response was invalid")
                }
                val url = data["url"] as? String ?: error("LiveKit server URL was missing")
                val token = data["token"] as? String ?: error("LiveKit access token was missing")

                // 2. join the room and turn on the microphone
                val newRoom = LiveKit.create(context.applicationContext)
                room = newRoom
                launch { watch(newRoom) }
                newRoom.connect(url, token)
                newRoom.localParticipant.setMicrophoneEnabled(true)
                listener.onConnected()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Call connection failed", e)
                listener.onError(e.message ?: "Call connection failed")
            }
        }
    }

    private suspend fun watch(current: Room) {
        current.events.collect { event ->
            when (event) {
                is RoomEvent.TrackSubscribed -> listener.onRemoteAudioReceived()
                is RoomEvent.ParticipantDisconnected -> listener.onParticipantLeft()
                is RoomEvent.Disconnected -> listener.onDisconnected()
                else -> Unit
            }
        }
    }

    fun setMicEnabled(enabled: Boolean) {
        val current = room ?: return
        scope.launch { current.localParticipant.setMicrophoneEnabled(enabled) }
    }

    fun disconnect() {
        connectJob?.cancel()
        connectJob = null
        room?.let {
            it.disconnect()
            it.release()
        }
        room = null
    }

    fun destroy() {
        disconnect()
        scope.cancel()
        scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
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
