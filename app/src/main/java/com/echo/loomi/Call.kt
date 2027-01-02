package com.echo.loomi

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.firebase.database.DatabaseReference
import android.graphics.drawable.BitmapDrawable
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.util.Base64
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import io.livekit.android.renderer.TextureViewRenderer
import io.livekit.android.room.track.VideoTrack
import kotlinx.coroutines.delay
import java.util.Locale

enum class CallState {
    IDLE, INCOMING, OUTGOING, ONGOING, ENDED
}

data class CallData(
    val callerId: String = "",
    val receiverId: String = "",
    val callerName: String = "",
    val callerImage: String = "",
    val status: String = "ringing", // ringing, accepted, declined, ended
    val timestamp: Long = System.currentTimeMillis(),
    val sdp: String? = null,
    val type: String? = null, // offer, answer
    val iceCandidates: Map<String, Map<String, Any>>? = null,
    val heldBy: String? = null // uid of the person who put the call on hold
)

/** Call UI as a small card at the top, same style as the message card. */
@Composable
fun CallBottomSheet(
    receiverName: String,
    receiverImage: String,
    callState: CallState,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
    onEnd: () -> Unit,
    onDismiss: () -> Unit = {},
    solid: Boolean = false // lock screen: nothing behind to blur
) {
    val context = LocalContext.current
    val imageModel: Any = remember(receiverImage) {
        if (receiverImage.startsWith("data:image")) {
            try {
                Base64.decode(receiverImage.substringAfter("base64,"), Base64.DEFAULT)
            } catch (e: Exception) {
                receiverImage
            }
        } else if (receiverImage.startsWith("http")) {
            receiverImage
        } else if (receiverImage.isNotEmpty()) {
            "file:///android_asset/$receiverImage"
        } else {
            R.drawable.logo
        }
    }

    // light card color from the photo
    var tint by remember(imageModel) { mutableStateOf(Color(0xFFF2F2F7)) }
    LaunchedEffect(imageModel) {
        val request = ImageRequest.Builder(context)
            .data(imageModel)
            .size(24)
            .allowHardware(false)
            .build()
        val drawable = context.imageLoader.execute(request).drawable
        (drawable as? BitmapDrawable)?.bitmap?.let { tint = photoColor(it) }
    }

    val seconds = CallController.seconds.longValue
    val glass = if (!solid && Build.VERSION.SDK_INT >= 31) backdropBlur() else Modifier.background(Color(0xFFF2F2F7))
    val clover = cloverShape()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .then(glass)
            .background(tint.copy(alpha = if (solid) 0.96f else 0.3f))
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(
                model = imageModel,
                contentDescription = receiverName,
                contentScale = ContentScale.Crop,
                error = painterResource(R.drawable.logo),
                modifier = Modifier.size(52.dp).clip(clover)
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = receiverName,
                        modifier = Modifier.weight(1f, fill = false),
                        color = Color.Black,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        painter = painterResource(R.drawable.hd),
                        contentDescription = "HD",
                        tint = Color.Black.copy(alpha = 0.6f),
                        modifier = Modifier.size(18.dp)
                    )
                }
                Text(
                    text = when (callState) {
                        CallState.INCOMING -> if (CallController.isVideo.value) "Incoming video call..." else "Incoming call..."
                        CallState.OUTGOING -> "Calling..."
                        CallState.ONGOING -> when {
                            CallController.onHold.value -> "On hold"
                            CallController.remoteHold.value -> "$receiverName put you on hold"
                            else -> String.format(Locale.getDefault(), "%02d:%02d", seconds / 60, seconds % 60)
                        }
                        CallState.ENDED -> "Call ended"
                        CallState.IDLE -> ""
                    },
                    color = Color.Black.copy(alpha = 0.6f),
                    fontSize = 14.sp
                )
            }
            if (callState != CallState.ONGOING) {
                Spacer(Modifier.width(8.dp))
                CallButtons(callState, onAccept, onDecline, onEnd)
            }
        }
        if (callState == CallState.ONGOING) {
            Spacer(Modifier.height(12.dp))
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                CallButtons(callState, onAccept, onDecline, onEnd)
            }
        }
        if (callState == CallState.ONGOING && CallController.isVideo.value && !CallController.onHold.value) {
            Spacer(Modifier.height(12.dp))
            VideoCallView()
        }
    }
}

@Composable
private fun CallButtons(
    callState: CallState,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
    onEnd: () -> Unit
) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (callState == CallState.OUTGOING || callState == CallState.ONGOING) {
            // one volume icon: grey = ear speaker, green = loudspeaker
            val loud = CallController.loudspeaker.value
            CallButton(
                if (loud) "Use ear speaker" else "Use loudspeaker",
                if (loud) Color(0xFF34C759) else Color(0xFF8E8E93),
                icon = R.drawable.volume
            ) { CallController.toggleLoudspeaker() }
        }
        if (callState == CallState.ONGOING) {
            val held = CallController.onHold.value
            CallButton(
                if (held) "Resume call" else "Hold call",
                if (held) Color(0xFFFF9500) else Color(0xFF8E8E93),
                icon = R.drawable.hold
            ) { CallController.toggleHold() }
        }
        if (callState == CallState.ONGOING && CallController.isVideo.value && !CallController.onHold.value) {
            CallButton("Switch camera", Color(0xFF5856D6)) { CallController.switchCamera() }
        }
        if (callState == CallState.INCOMING) {
            CallButton("Decline", Color(0xFFFF3B30), icon = R.drawable.call, turn = 135f, onClick = onDecline)
            CallButton("Answer", Color(0xFF34C759), icon = R.drawable.call, onClick = onAccept)
        } else {
            CallButton("End", Color(0xFFFF3B30), icon = R.drawable.call, turn = 135f, onClick = onEnd)
        }
    }
}

/** Small round button. heart.xml is the temporary icon where none is given. */
@Composable
private fun CallButton(label: String, color: Color, icon: Int = R.drawable.heart, turn: Float = 0f, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(color)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = label,
            tint = Color.White,
            modifier = Modifier.size(20.dp).rotate(turn)
        )
    }
}

val outgoingCallReceiverUid = mutableStateOf<String?>(null)
val currentCallPartnerName = mutableStateOf("")
val currentCallPartnerImage = mutableStateOf("")
val isCallActiveGlobal = mutableStateOf(false)
val globalUserBlur = mutableStateOf(20f)
val currentCallStateGlobal = mutableStateOf(CallState.IDLE)
val activeCallDataGlobal = mutableStateOf<CallData?>(null)
var isAppInForeground = false

/** The only thing that rings for a call, so it can never ring twice. */
object CallRinger {
    private var player: MediaPlayer? = null
    private val handler = Handler(Looper.getMainLooper())
    private val timeout = Runnable { stop() }

    fun start(context: Context) {
        val app = context.applicationContext
        handler.post {
            if (player != null) return@post // already ringing
            val audio = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            if (audio.ringerMode != AudioManager.RINGER_MODE_NORMAL) return@post // silent phone
            try {
                player = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    setDataSource(app, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE))
                    isLooping = true
                    prepare()
                    start()
                }
                handler.postDelayed(timeout, 60_000) // 60s auto stop
            } catch (e: Exception) {
                Log.e("CallRinger", "Cannot ring: ${e.message}")
                player = null
            }
        }
    }

    fun stop() {
        handler.post {
            handler.removeCallbacks(timeout)
            player?.release()
            player = null
        }
    }
}

/** Runs the whole call. The card is drawn by MessageOverlay on the current screen. */
object CallController {
    private const val TAG = "CallController"
    private const val MIC_REQUEST = 77
    private const val RING_TIMEOUT_MS = 60_000L   // 60 seconds auto cut

    val seconds = mutableLongStateOf(0L)
    val loudspeaker = mutableStateOf(false)       // always start false = earpiece
    val isVideo = mutableStateOf(false)
    val frontCamera = mutableStateOf(true)
    val onHold = mutableStateOf(false)            // I put the call on hold
    val remoteHold = mutableStateOf(false)        // the other person did
    private var autoHold = false                  // hold caused by a phone call
    val localVideo = mutableStateOf<VideoTrack?>(null)
    val remoteVideo = mutableStateOf<VideoTrack?>(null)

    fun initRenderer(view: TextureViewRenderer) {
        liveKit?.initRenderer(view)
    }

    fun switchCamera() {
        liveKit?.switchCamera()
        frontCamera.value = !frontCamera.value
    }

    fun toggleLoudspeaker() {
        loudspeaker.value = !loudspeaker.value
        if (currentCallStateGlobal.value == CallState.OUTGOING) {
            CallerTune.setLoudspeaker(loudspeaker.value) // only when user taps
        } else {
            liveKit?.setLoudspeaker(loudspeaker.value)
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var app: Context? = null
    private var myUid: String? = null
    private var partnerUid: String? = null
    private var incoming: Pair<DatabaseReference, ValueEventListener>? = null
    private var outgoing: Pair<DatabaseReference, ValueEventListener>? = null
    private var liveKit: LiveKitManager? = null
    private var proximity: ProximitySensorManager? = null

    private fun calls() =
        FirebaseDatabase.getInstance("https://echo-loomi-app-default-rtdb.firebaseio.com/").reference.child("calls")

    /** Start proximity sensor for the whole call (ringing + ongoing). Only for audio. */
    private fun startProximity(context: Context) {
        if (isVideo.value) return
        if (proximity != null) return
        proximity = ProximitySensorManager(context).also { it.start() }
    }

    private val tick = object : Runnable {
        override fun run() {
            seconds.longValue++
            checkPhoneCall()
            handler.postDelayed(this, 1000)
        }
    }

    fun toggleHold() {
        autoHold = false
        setHold(!onHold.value)
    }

    // A normal phone call rings or is active: hold, then resume when it ends
    private fun checkPhoneCall() {
        val audio = app?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val busy = audio.mode == AudioManager.MODE_RINGTONE || audio.mode == AudioManager.MODE_IN_CALL
        if (busy && !onHold.value) {
            autoHold = true
            setHold(true)
        } else if (!busy && onHold.value && autoHold) {
            autoHold = false
            setHold(false)
        }
    }

    // Hold leaves the audio room, so neither side hears anything. Resume joins again.
    private fun setHold(hold: Boolean) {
        if (currentCallStateGlobal.value != CallState.ONGOING || onHold.value == hold) return
        onHold.value = hold
        val node = outgoingCallReceiverUid.value ?: myUid ?: return
        calls().child(node).child("heldBy").setValue(if (hold) myUid else null)
        if (hold) {
            liveKit?.destroy()
            liveKit = null
            localVideo.value = null
            remoteVideo.value = null
        } else {
            connectRoom()
        }
    }

    // nobody answered → auto hang up after 60s
    private val timeout = Runnable { hangUp() }

    /** Called once from MessageOverlay.install. */
    fun start(context: Context) {
        if (app != null) return
        app = context.applicationContext
        FirebaseAuth.getInstance().addAuthStateListener { auth ->
            val uid = auth.currentUser?.uid
            if (uid == myUid) return@addAuthStateListener
            finish()
            incoming?.let { it.first.removeEventListener(it.second) }
            incoming = null
            myUid = uid
            if (uid != null) listenIncoming(uid)
        }
    }

    private fun listen(ref: DatabaseReference, onCall: (CallData?) -> Unit): Pair<DatabaseReference, ValueEventListener> {
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) = onCall(snapshot.getValue(CallData::class.java))
            override fun onCancelled(error: DatabaseError) {
                Log.e(TAG, "Database error: ${error.message}")
            }
        }
        ref.addValueEventListener(listener)
        return ref to listener
    }

    private fun listenIncoming(uid: String) {
        incoming = listen(calls().child(uid)) { data ->
            if (outgoingCallReceiverUid.value != null) return@listen // already calling someone
            val state = currentCallStateGlobal.value
            remoteHold.value = data?.heldBy != null && data.heldBy != uid
            when {
                data?.status == "ringing" && data.callerId.isNotEmpty() && data.callerId != uid -> {
                    if (state != CallState.IDLE) return@listen
                    partnerUid = data.callerId
                    isVideo.value = data.type == "video"
                    activeCallDataGlobal.value = data
                    currentCallPartnerName.value = EncryptionUtils.decrypt(data.callerName)
                    currentCallPartnerImage.value = EncryptionUtils.decrypt(data.callerImage)
                    show(CallState.INCOMING)
                    app?.let { 
                        CallRinger.start(it)
                        startProximity(it)   // proximity for full call (incoming ringing too)
                    }
                    handler.postDelayed(timeout, RING_TIMEOUT_MS) // 60s
                }
                data?.status == "accepted" -> if (state == CallState.INCOMING) talk()
                data == null || data.status == "declined" || data.status == "ended" ->
                    if (state != CallState.IDLE) finish()
            }
        }
    }

    fun call(context: Context, receiverUid: String, data: CallData) {
        start(context)
        if (currentCallStateGlobal.value != CallState.IDLE) return
        val video = data.type == "video"
        // allow mic (and camera), then tap the call button again
        if (!askPermissions(context, video)) return
        isVideo.value = video
        partnerUid = receiverUid
        outgoingCallReceiverUid.value = receiverUid
        loudspeaker.value = false          // always start on earpiece
        show(CallState.OUTGOING)
        startProximity(context)            // proximity for full call (outgoing ringing too)
        handler.postDelayed(timeout, RING_TIMEOUT_MS) // 60s
        val ref = calls().child(receiverUid)
        ref.setValue(data)
        CallerTune.start(context) // starts on ear speaker only
        outgoing = listen(ref) { current ->
            remoteHold.value = current?.heldBy != null && current.heldBy != myUid
            when (current?.status) {
                "ringing" -> Unit
                "accepted" -> if (currentCallStateGlobal.value == CallState.OUTGOING) talk()
                else -> finish()
            }
        }
    }

    fun answer(context: Context) {
        // allow mic (and camera) first, then tap Answer again
        if (!askPermissions(context, isVideo.value)) return
        val uid = myUid ?: return
        calls().child(uid).child("status").setValue("accepted")
        talk()
    }

    /** Decline and End. */
    fun hangUp() {
        val node = outgoingCallReceiverUid.value ?: myUid
        finish()
        node?.let { calls().child(it).removeValue() }
    }

    private fun askPermissions(context: Context, video: Boolean): Boolean {
        val needed = if (video) {
            listOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
        } else {
            listOf(Manifest.permission.RECORD_AUDIO)
        }
        val missing = needed.filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) return true
        (context as? Activity)?.let {
            ActivityCompat.requestPermissions(it, missing.toTypedArray(), MIC_REQUEST)
        }
        return false
    }

    private fun show(state: CallState) {
        currentCallStateGlobal.value = state
        isCallActiveGlobal.value = true
        seconds.longValue = 0L
    }

    private fun talk() {
        val context = app ?: return
        if (myUid == null || partnerUid == null) return
        handler.removeCallbacks(timeout)
        CallRinger.stop()
        CallerTune.stop()
        NotificationHelper.cancelCallNotification(context)
        show(CallState.ONGOING)
        handler.postDelayed(tick, 1000)
        // proximity already started during ringing; keep it for whole call
        startProximity(context)
        connectRoom()
    }

    private fun connectRoom() {
        val context = app ?: return
        val me = myUid ?: return
        val partner = partnerUid ?: return
        liveKit = LiveKitManager(context, object : LiveKitManager.LiveKitCallListener {
            override fun onConnected() {
                handler.post { liveKit?.setLoudspeaker(loudspeaker.value) }
            }
            override fun onDisconnected() {}
            override fun onRemoteAudioReceived() {}
            override fun onLocalVideo(track: VideoTrack?) {
                localVideo.value = track
            }
            override fun onRemoteVideo(track: VideoTrack?) {
                remoteVideo.value = track
            }
            override fun onParticipantLeft() {}
            override fun onError(message: String) {
                Log.e(TAG, "LiveKit error: $message")
                Toast.makeText(context, "Call failed: $message", Toast.LENGTH_LONG).show()
            }
        }).also {
            it.connect(generateRoomName(me, partner), me, video = isVideo.value)
            it.setLoudspeaker(loudspeaker.value)
        }
    }

    private fun finish() {
        val wasOnCall = currentCallStateGlobal.value == CallState.OUTGOING ||
            currentCallStateGlobal.value == CallState.ONGOING
        onHold.value = false
        remoteHold.value = false
        autoHold = false
        handler.removeCallbacks(timeout)
        handler.removeCallbacks(tick)
        CallRinger.stop()
        CallerTune.stop()
        loudspeaker.value = false
        localVideo.value = null
        remoteVideo.value = null
        isVideo.value = false
        frontCamera.value = true
        proximity?.stop()
        proximity = null
        liveKit?.destroy()
        liveKit = null
        outgoing?.let { it.first.removeEventListener(it.second) }
        outgoing = null
        outgoingCallReceiverUid.value = null
        partnerUid = null
        activeCallDataGlobal.value = null
        currentCallStateGlobal.value = CallState.IDLE
        isCallActiveGlobal.value = false
        app?.let { NotificationHelper.cancelCallNotification(it) }
        if (wasOnCall) app?.let { CallerTune.playEnd(it) } // 2 second "call cut" beep
    }
}

/** The card for the current call, or nothing. */
@Composable
fun ActiveCallCard(solid: Boolean = false) {
    val state = currentCallStateGlobal.value
    if (state == CallState.IDLE) return
    val context = LocalContext.current
    CallBottomSheet(
        receiverName = currentCallPartnerName.value,
        receiverImage = currentCallPartnerImage.value,
        callState = state,
        onAccept = { CallController.answer(context) },
        onDecline = { CallController.hangUp() },
        onEnd = { CallController.hangUp() },
        solid = solid
    )
}

// kept so old code that calls CallOverlay() still builds
@Composable
fun CallOverlay() {}

fun startCall(
    context: android.content.Context,
    receiverUid: String,
    receiverName: String,
    receiverImage: String,
    video: Boolean = false
) {
    val auth = FirebaseAuth.getInstance()
    val currentUid = auth.currentUser?.uid ?: return
    currentCallPartnerName.value = receiverName
    currentCallPartnerImage.value = receiverImage

    CallController.call(
        context,
        receiverUid,
        CallData(
            callerId = currentUid,
            receiverId = receiverUid,
            callerName = EncryptionUtils.encrypt(auth.currentUser?.displayName ?: "User"),
            callerImage = EncryptionUtils.encrypt(auth.currentUser?.photoUrl?.toString() ?: ""),
            status = "ringing",
            type = if (video) "video" else "audio"
        )
    )
}

fun endCall(receiverUid: String) {
    val database = FirebaseDatabase.getInstance("https://echo-loomi-app-default-rtdb.firebaseio.com/").reference
    database.child("calls").child(receiverUid).removeValue()
}
