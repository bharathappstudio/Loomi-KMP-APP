package com.echo.loomi

import android.content.Context
import android.util.Log
import com.twilio.audioswitch.AudioDevice
import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import io.livekit.android.AudioOptions
import io.livekit.android.LiveKit
import io.livekit.android.LiveKitOverrides
import io.livekit.android.audio.AudioSwitchHandler
import io.livekit.android.events.RoomEvent
import io.livekit.android.events.collect
import io.livekit.android.renderer.TextureViewRenderer
import io.livekit.android.room.track.LocalVideoTrack
import io.livekit.android.room.track.Track
import io.livekit.android.room.track.VideoTrack
import io.livekit.android.room.Room
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

class LiveKitManager(
    private val context: Context,
    private val listener: LiveKitCallListener
) {
    companion object {
        private const val TAG = "LiveKitManager"

        // same Supabase project as SupabaseProfileSync
        private val TOKEN_URL = "${BuildConfig.SUPABASE_URL}/functions/v1/livekit-token"
    }

    private var scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var room: Room? = null
    private var connectJob: Job? = null

    // ear speaker comes before loudspeaker; a headset or Bluetooth comes first
    private val audio = AudioSwitchHandler(context.applicationContext).apply {
        preferredDeviceList = listOf(
            AudioDevice.BluetoothHeadset::class.java,
            AudioDevice.WiredHeadset::class.java,
            AudioDevice.Earpiece::class.java,
            AudioDevice.Speakerphone::class.java
        )
    }

    // participantIdentity and participantName are kept for CallActivity; the server uses the login uid
    fun connect(roomName: String, participantIdentity: String, participantName: String = participantIdentity, video: Boolean = false) {
        if (connectJob?.isActive == true || room != null) return

        // video calls start on the loudspeaker, audio calls on the ear speaker
        if (video) {
            audio.preferredDeviceList = listOf(
                AudioDevice.BluetoothHeadset::class.java,
                AudioDevice.WiredHeadset::class.java,
                AudioDevice.Speakerphone::class.java,
                AudioDevice.Earpiece::class.java
            )
        }

        connectJob = scope.launch {
            try {
                // 1. get a token from the Supabase function
                val data = withContext(Dispatchers.IO) { fetchToken(roomName) }

                // 2. join the room and turn on the microphone
                val newRoom = LiveKit.create(
                    context.applicationContext,
                    overrides = LiveKitOverrides(audioOptions = AudioOptions(audioHandler = audio))
                )
                room = newRoom
                launch(start = CoroutineStart.UNDISPATCHED) { watch(newRoom) }
                newRoom.connect(data.getString("url"), data.getString("token"))
                newRoom.localParticipant.setMicrophoneEnabled(true)
                if (video) {
                    newRoom.localParticipant.setCameraEnabled(true)
                    val camera = newRoom.localParticipant.getTrackPublication(Track.Source.CAMERA)
                    listener.onLocalVideo(camera?.track as? VideoTrack)
                }
                listener.onConnected()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Call connection failed", e)
                listener.onError(e.message ?: "Call connection failed")
            }
        }
    }

    private fun fetchToken(roomName: String): JSONObject {
        val user = FirebaseAuth.getInstance().currentUser ?: throw IllegalStateException("Not signed in")
        val idToken = Tasks.await(user.getIdToken(false), 20, TimeUnit.SECONDS).token
        val connection = (URL(TOKEN_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 15_000
            readTimeout = 15_000
            setRequestProperty("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
            setRequestProperty("Authorization", "Bearer $idToken")
            setRequestProperty("Content-Type", "application/json")
        }
        try {
            val body = JSONObject().put("room", roomName).toString()
            connection.outputStream.use { it.write(body.toByteArray()) }
            if (connection.responseCode != 200) {
                val error = connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                throw IllegalStateException("Token HTTP ${connection.responseCode} $error")
            }
            return JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        } finally {
            connection.disconnect()
        }
    }

    private suspend fun watch(current: Room) {
        current.events.collect { event ->
            when (event) {
                is RoomEvent.TrackSubscribed -> {
                    val track = event.track
                    if (track is VideoTrack) listener.onRemoteVideo(track) else listener.onRemoteAudioReceived()
                }
                is RoomEvent.TrackUnsubscribed -> if (event.track is VideoTrack) listener.onRemoteVideo(null)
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

    /** true = loudspeaker, false = ear speaker (or headset). */
    fun setLoudspeaker(on: Boolean) {
        val speaker = audio.availableAudioDevices.firstOrNull { it is AudioDevice.Speakerphone }
        val headset = audio.availableAudioDevices.firstOrNull {
            it is AudioDevice.BluetoothHeadset || it is AudioDevice.WiredHeadset
        }
        val ear = headset ?: audio.availableAudioDevices.firstOrNull { it is AudioDevice.Earpiece }
        audio.selectDevice(if (on) speaker else ear)
    }

    fun initRenderer(view: TextureViewRenderer) {
        room?.initVideoRenderer(view)
    }

    fun switchCamera() {
        val camera = room?.localParticipant?.getTrackPublication(Track.Source.CAMERA)?.track
        (camera as? LocalVideoTrack)?.switchCamera()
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
        fun onLocalVideo(track: VideoTrack?) {}
        fun onRemoteVideo(track: VideoTrack?) {}
        fun onParticipantLeft()
        fun onError(message: String)
    }
}

fun generateRoomName(uid1: String, uid2: String): String {
    val sorted = listOf(uid1, uid2).sorted()
    return "loomi-call-${sorted[0].take(8)}-${sorted[1].take(8)}"
}
