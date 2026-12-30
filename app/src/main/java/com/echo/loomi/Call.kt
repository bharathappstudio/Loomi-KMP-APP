package com.echo.loomi

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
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
    val iceCandidates: Map<String, Map<String, Any>>? = null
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
    onDismiss: () -> Unit = {}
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
    val glass = if (Build.VERSION.SDK_INT >= 31) backdropBlur() else Modifier.background(Color(0xFFF2F2F7))
    val clover = cloverShape()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .then(glass)
            .background(tint.copy(alpha = 0.3f))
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
                Text(
                    text = receiverName,
                    color = Color.Black,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = when (callState) {
                        CallState.INCOMING -> "Incoming call..."
                        CallState.OUTGOING -> "Calling..."
                        CallState.ONGOING -> String.format(Locale.getDefault(), "%02d:%02d", seconds / 60, seconds % 60)
                        CallState.ENDED -> "Call ended"
                        CallState.IDLE -> ""
                    },
                    color = Color.Black.copy(alpha = 0.6f),
                    fontSize = 14.sp
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (callState == CallState.INCOMING) {
                CallButton("Decline", Color(0xFFFF3B30), Modifier.weight(1f), onDecline)
                CallButton("Answer", Color(0xFF34C759), Modifier.weight(1f), onAccept)
            } else if (callState == CallState.OUTGOING || callState == CallState.ONGOING) {
                CallButton("End", Color(0xFFFF3B30), Modifier.weight(1f), onEnd)
            }
        }
    }
}

@Composable
private fun CallButton(label: String, color: Color, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(percent = 50))
            .background(color)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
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

/** Runs the whole call. The card is drawn by MessageOverlay on the current screen. */
object CallController {
    private const val TAG = "CallController"
    private const val MIC_REQUEST = 77
    val seconds = mutableLongStateOf(0L)

    private val handler = Handler(Looper.getMainLooper())
    private var app: Context? = null
    private var myUid: String? = null
    private var partnerUid: String? = null
    private var incoming: Pair<DatabaseReference, ValueEventListener>? = null
    private var outgoing: Pair<DatabaseReference, ValueEventListener>? = null
    private var liveKit: LiveKitManager? = null
    private var ringtone: MediaPlayer? = null
    private var proximity: ProximitySensorManager? = null

    private fun calls() =
        FirebaseDatabase.getInstance("https://echo-loomi-app-default-rtdb.firebaseio.com/").reference.child("calls")

    private val tick = object : Runnable {
        override fun run() {
            seconds.longValue++
            handler.postDelayed(this, 1000)
        }
    }

    // nobody answered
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
            when {
                data?.status == "ringing" && data.callerId.isNotEmpty() && data.callerId != uid -> {
                    if (state != CallState.IDLE) return@listen
                    partnerUid = data.callerId
                    activeCallDataGlobal.value = data
                    currentCallPartnerName.value = EncryptionUtils.decrypt(data.callerName)
                    currentCallPartnerImage.value = EncryptionUtils.decrypt(data.callerImage)
                    show(CallState.INCOMING)
                    startRinging()
                    handler.postDelayed(timeout, 40_000)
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
        askMicrophone(context)
        partnerUid = receiverUid
        outgoingCallReceiverUid.value = receiverUid
        show(CallState.OUTGOING)
        handler.postDelayed(timeout, 90_000)
        val ref = calls().child(receiverUid)
        ref.setValue(data)
        outgoing = listen(ref) { current ->
            when (current?.status) {
                "ringing" -> Unit
                "accepted" -> if (currentCallStateGlobal.value == CallState.OUTGOING) talk()
                else -> finish()
            }
        }
    }

    fun answer(context: Context) {
        // allow the microphone first, then tap Answer again
        if (!askMicrophone(context)) return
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

    private fun askMicrophone(context: Context): Boolean {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        ) return true
        (context as? Activity)?.let {
            ActivityCompat.requestPermissions(it, arrayOf(Manifest.permission.RECORD_AUDIO), MIC_REQUEST)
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
        val me = myUid ?: return
        val partner = partnerUid ?: return
        handler.removeCallbacks(timeout)
        stopRinging()
        NotificationHelper.cancelCallNotification(context)
        show(CallState.ONGOING)
        handler.postDelayed(tick, 1000)
        proximity = ProximitySensorManager(context).also { it.start() }
        liveKit = LiveKitManager(context, object : LiveKitManager.LiveKitCallListener {
            override fun onConnected() {}
            override fun onDisconnected() {}
            override fun onRemoteAudioReceived() {}
            override fun onParticipantLeft() {}
            override fun onError(message: String) {
                Log.e(TAG, "LiveKit error: $message")
                Toast.makeText(context, "Call failed: $message", Toast.LENGTH_LONG).show()
            }
        }).also { it.connect(generateRoomName(me, partner), me) }
    }

    private fun startRinging() {
        val context = app ?: return
        ringtone = try {
            MediaPlayer.create(context, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE))?.apply {
                isLooping = true
                start()
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun stopRinging() {
        ringtone?.release()
        ringtone = null
    }

    private fun finish() {
        handler.removeCallbacks(timeout)
        handler.removeCallbacks(tick)
        stopRinging()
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
    }
}

/** The card for the current call, or nothing. */
@Composable
fun ActiveCallCard() {
    val state = currentCallStateGlobal.value
    if (state == CallState.IDLE) return
    val context = LocalContext.current
    CallBottomSheet(
        receiverName = currentCallPartnerName.value,
        receiverImage = currentCallPartnerImage.value,
        callState = state,
        onAccept = { CallController.answer(context) },
        onDecline = { CallController.hangUp() },
        onEnd = { CallController.hangUp() }
    )
}

// kept so old code that calls CallOverlay() still builds
@Composable
fun CallOverlay() {}

fun startCall(context: android.content.Context, receiverUid: String, receiverName: String, receiverImage: String) {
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
            status = "ringing"
        )
    )
}

fun endCall(receiverUid: String) {
    val database = FirebaseDatabase.getInstance("https://echo-loomi-app-default-rtdb.firebaseio.com/").reference
    database.child("calls").child(receiverUid).removeValue()
}
