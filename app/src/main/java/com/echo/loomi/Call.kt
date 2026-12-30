package com.echo.loomi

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

    var seconds by remember { mutableLongStateOf(0L) }
    if (callState == CallState.ONGOING) {
        LaunchedEffect(Unit) {
            while (true) {
                delay(1000)
                seconds++
            }
        }
    }

    val clover = cloverShape()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(tint.copy(alpha = 0.96f))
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

private var globalRingtonePlayer: MediaPlayer? = null

@Composable
fun CallOverlay() {
    val auth = FirebaseAuth.getInstance()
    val currentUid = auth.currentUser?.uid ?: return
    val database = FirebaseDatabase.getInstance("https://echo-loomi-app-default-rtdb.firebaseio.com/").reference
    val context = LocalContext.current

    var showCallSheet by remember { isCallActiveGlobal }
    var currentCallState by remember { currentCallStateGlobal }
    var activeCallData by remember { activeCallDataGlobal }

    // Ringtone Management (Singleton-like approach to prevent double playing)
    DisposableEffect(Unit) {
        if (globalRingtonePlayer == null) {
            globalRingtonePlayer = try {
                MediaPlayer.create(context, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)).apply {
                    isLooping = true
                }
            } catch (e: Exception) {
                null
            }
        }
        onDispose {
            // We don't release here because other activities might still need it
        }
    }

    LaunchedEffect(currentCallState) {
        if (currentCallState == CallState.INCOMING) {
            if (globalRingtonePlayer?.isPlaying == false) {
                globalRingtonePlayer?.start()
            }
            // 90s Ringing Timeout
            delay(90000)
            if (currentCallState == CallState.INCOMING) {
                endCall(currentUid)
            }
        } else if (currentCallState == CallState.OUTGOING) {
            // Outgoing also times out after 90s if not answered
            delay(90000)
            if (currentCallState == CallState.OUTGOING) {
                outgoingCallReceiverUid.value?.let { endCall(it) }
            }
        } else {
            if (globalRingtonePlayer?.isPlaying == true) {
                globalRingtonePlayer?.pause()
                globalRingtonePlayer?.seekTo(0)
            }
        }
    }

    // Listen for incoming calls
    DisposableEffect(currentUid) {
        val incomingCallRef = database.child("calls").child(currentUid)
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val callData = snapshot.getValue(CallData::class.java)
                if (callData != null) {
                    activeCallData = callData
                    when (callData.status) {
                        "ringing" -> {
                            currentCallState = CallState.INCOMING
                            showCallSheet = true
                            // Launch CallActivity for incoming call full-screen experience
                            val intent = android.content.Intent(context, CallActivity::class.java).apply {
                                putExtra("receiverUid", callData.callerId)
                                putExtra("receiverName", callData.callerName)
                                putExtra("receiverImage", callData.callerImage)
                                putExtra("isIncoming", true)
                                flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP
                            }
                            try {
                                context.startActivity(intent)
                            } catch (e: Exception) {
                                Log.e("CallOverlay", "Failed to launch CallActivity: ${e.message}")
                            }
                        }
                        "accepted" -> {
                            currentCallState = CallState.ONGOING
                            showCallSheet = true
                        }
                        "declined", "ended" -> {
                            showCallSheet = false
                            currentCallState = CallState.IDLE
                            activeCallData = null
                        }
                    }
                } else if (currentCallState == CallState.INCOMING || currentCallState == CallState.ONGOING) {
                    if (outgoingCallReceiverUid.value == null) {
                        showCallSheet = false
                        currentCallState = CallState.IDLE
                        activeCallData = null
                    }
                }
            }
            override fun onCancelled(error: DatabaseError) {}
        }
        incomingCallRef.addValueEventListener(listener)
        onDispose { incomingCallRef.removeEventListener(listener) }
    }

    // Listen for outgoing calls
    val outgoingUid = outgoingCallReceiverUid.value
    DisposableEffect(outgoingUid) {
        if (outgoingUid == null) return@DisposableEffect onDispose {}
        
        val outgoingCallRef = database.child("calls").child(outgoingUid)
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val callData = snapshot.getValue(CallData::class.java)
                if (callData != null) {
                    activeCallData = callData
                    when (callData.status) {
                        "ringing" -> {
                            currentCallState = CallState.OUTGOING
                            showCallSheet = true
                        }
                        "accepted" -> {
                            currentCallState = CallState.ONGOING
                            showCallSheet = true
                        }
                        "declined", "ended" -> {
                            showCallSheet = false
                            currentCallState = CallState.IDLE
                            activeCallData = null
                            outgoingCallReceiverUid.value = null
                        }
                    }
                } else {
                    showCallSheet = false
                    currentCallState = CallState.IDLE
                    activeCallData = null
                    outgoingCallReceiverUid.value = null
                }
            }
            override fun onCancelled(error: DatabaseError) {}
        }
        outgoingCallRef.addValueEventListener(listener)
        onDispose { outgoingCallRef.removeEventListener(listener) }
    }
}

fun startCall(context: android.content.Context, receiverUid: String, receiverName: String, receiverImage: String) {
    val auth = FirebaseAuth.getInstance()
    val currentUid = auth.currentUser?.uid ?: return
    val database = FirebaseDatabase.getInstance("https://echo-loomi-app-default-rtdb.firebaseio.com/").reference

    // Update global state for CallOverlay
    currentCallPartnerName.value = receiverName
    currentCallPartnerImage.value = receiverImage
    outgoingCallReceiverUid.value = receiverUid

    // Encrypt metadata for privacy
    val encryptedName = EncryptionUtils.encrypt(auth.currentUser?.displayName ?: "User")
    val encryptedImage = EncryptionUtils.encrypt(auth.currentUser?.photoUrl?.toString() ?: "")

    val callData = CallData(
        callerId = currentUid,
        receiverId = receiverUid,
        callerName = encryptedName,
        callerImage = encryptedImage,
        status = "ringing"
    )

    database.child("calls").child(receiverUid).setValue(callData)

    // Launch CallActivity for outgoing call
    val intent = android.content.Intent(context, CallActivity::class.java).apply {
        putExtra("receiverUid", receiverUid)
        putExtra("receiverName", receiverName)
        putExtra("receiverImage", receiverImage)
        putExtra("isIncoming", false)
        flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK
    }
    try {
        context.startActivity(intent)
    } catch (e: Exception) {
        Log.e("CallOverlay", "Failed to launch CallActivity on startCall: ${e.message}")
    }
}

fun endCall(receiverUid: String) {
    val database = FirebaseDatabase.getInstance("https://echo-loomi-app-default-rtdb.firebaseio.com/").reference
    database.child("calls").child(receiverUid).removeValue()
}
