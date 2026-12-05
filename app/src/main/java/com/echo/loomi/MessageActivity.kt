package com.echo.loomi

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import android.os.Bundle
import android.util.Base64
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.core.view.WindowCompat
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.echo.loomi.ui.theme.LoomiTheme
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.*
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MessageActivity : ComponentActivity() {
    private lateinit var sosManager: SOSManager
    private var showSOSOverlay = mutableStateOf(false)

    private val screenCaptureCallback = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        Activity.ScreenCaptureCallback {
            notifyScreenshot()
        }
    } else {
        null
    }

    private fun notifyScreenshot() {
        val receiverUid = intent.getStringExtra("receiverUid") ?: ""
        val auth = FirebaseAuth.getInstance()
        val currentUid = auth.currentUser?.uid ?: return
        val database = FirebaseDatabase.getInstance("https://echo-loomi-app-default-rtdb.firebaseio.com/").reference

        val chatId = if (currentUid < receiverUid) "${currentUid}_$receiverUid" else "${receiverUid}_$currentUid"
        val msgId = database.child("chats").child(chatId).push().key ?: ""

        val systemMsg = ChatMessage(
            id = msgId,
            senderId = "system",
            receiverId = receiverUid,
            message = "📷 You took a screenshot",
            timestamp = System.currentTimeMillis()
        )
        database.child("chats").child(chatId).child(msgId).setValue(systemMsg)

        Toast.makeText(this, "Notification sent to friend", Toast.LENGTH_SHORT).show()
    }

    override fun onStart() {
        super.onStart()
        sosManager.start()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            screenCaptureCallback?.let { registerScreenCaptureCallback(mainExecutor, it) }
        }
    }

    override fun onStop() {
        super.onStop()
        sosManager.stop()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            screenCaptureCallback?.let { unregisterScreenCaptureCallback(it) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        sosManager = SOSManager(this) {
            showSOSOverlay.value = true
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.setFlags(
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        )
        enableEdgeToEdge()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }

        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT

        val receiverUid = intent.getStringExtra("receiverUid") ?: ""
        val receiverName = intent.getStringExtra("receiverName") ?: ""
        val receiverImage = intent.getStringExtra("receiverImage") ?: ""

        if (receiverUid.isEmpty()) {
            finish()
            return
        }

        setContent {
            LoomiTheme {
                val sosActive = showSOSOverlay.value
                val selectedImage = remember { mutableStateOf<String?>(null) }

                LaunchedEffect(selectedImage.value) {
                    if (selectedImage.value != null) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    }
                }

                val blurValue by animateDpAsState(
                    targetValue = if (sosActive || isCallActiveGlobal.value) globalUserBlur.value.dp
                    else if (selectedImage.value != null) (globalUserBlur.value * 0.7f).dp
                    else 0.dp,
                    animationSpec = tween(300, easing = FastOutSlowInEasing),
                    label = "sos_blur"
                )

                Box(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .blur(blurValue)
                    ) {
                        MessageScreen(
                            receiverUid = receiverUid,
                            receiverName = receiverName,
                            receiverImage = receiverImage,
                            onBack = { finish() },
                            onImageClick = { base64 -> selectedImage.value = base64 }
                        )
                    }

                    if (sosActive) {
                        SOSOverlay(
                            onTimeout = {
                                sosManager.uploadSOSData()
                                showSOSOverlay.value = false
                            }
                        )
                    }

                    CallOverlay()

                    AnimatedVisibility(
                        visible = selectedImage.value != null,
                        enter = fadeIn(tween(240)) + scaleIn(tween(300, easing = FastOutSlowInEasing), initialScale = 0.85f),
                        exit = fadeOut(tween(220)) + scaleOut(tween(240), targetScale = 0.85f)
                    ) {
                        selectedImage.value?.let { base64 ->
                            var bitmap by remember(base64) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
                            LaunchedEffect(base64) {
                                bitmap = withContext(Dispatchers.Default) {
                                    try {
                                        val imageBytes = Base64.decode(base64, Base64.DEFAULT)
                                        BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size)?.asImageBitmap()
                                    } catch (_: Exception) {
                                        null
                                    }
                                }
                            }

                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clickable { selectedImage.value = null },
                                contentAlignment = Alignment.Center
                            ) {
                                bitmap?.let { bmp ->
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize(0.9f)
                                            .wrapContentSize(Alignment.Center)
                                            .aspectRatio(bmp.width.toFloat() / bmp.height.toFloat())
                                            .clip(RoundedCornerShape(24.dp))
                                            .border(
                                                2.dp,
                                                Color.White.copy(alpha = 1f),
                                                RoundedCornerShape(24.dp)
                                            )
                                    ) {
                                        Image(
                                            bitmap = bmp,
                                            contentDescription = "Full Screen Image",
                                            modifier = Modifier.fillMaxSize(),
                                            contentScale = ContentScale.Fit
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun parseMarkdown(text: String): AnnotatedString {
    return buildAnnotatedString {
        val parts = text.split("**")
        parts.forEachIndexed { index, part ->
            if (index % 2 == 1) {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(part) }
            } else {
                append(part)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessageScreen(
    receiverUid: String,
    receiverName: String,
    receiverImage: String,
    onBack: () -> Unit,
    onImageClick: (String) -> Unit
) {
    val isDark = isSystemInDarkTheme()
    val auth = FirebaseAuth.getInstance()
    val currentUid = auth.currentUser?.uid ?: return
    val database = FirebaseDatabase.getInstance("https://echo-loomi-app-default-rtdb.firebaseio.com/").reference

    val chatId = if (currentUid < receiverUid) "${currentUid}_$receiverUid" else "${receiverUid}_$currentUid"
    val messagesList = remember { mutableStateListOf<ChatMessage>() }
    val hiddenIds = remember { mutableStateListOf<String>() }
    var receiverStatus by remember { mutableStateOf("") }
    var receiverLastSeen by remember { mutableStateOf(0L) }
    var isReceiverTyping by remember { mutableStateOf(false) }
    var input by remember { mutableStateOf("") }
    var replyTo by remember { mutableStateOf<ChatMessage?>(null) }
    var activeActionMessage by remember { mutableStateOf<ChatMessage?>(null) }
    val replyPreviews = remember { mutableStateMapOf<String, Pair<String, String>>() }
    val likedByMe = remember { mutableStateMapOf<String, Boolean>() }
    val listState = rememberLazyListState()
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    DisposableEffect(receiverUid) {
        val statusRef = database.child("users").child(receiverUid).child("status")
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                receiverStatus = snapshot.getValue(String::class.java) ?: "Offline"
            }
            override fun onCancelled(error: DatabaseError) {}
        }
        statusRef.addValueEventListener(listener)
        onDispose { statusRef.removeEventListener(listener) }
    }

    DisposableEffect(receiverUid) {
        val lastSeenRef = database.child("users").child(receiverUid).child("lastSeen")
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                receiverLastSeen = snapshot.getValue(Long::class.java) ?: 0L
            }
            override fun onCancelled(error: DatabaseError) {}
        }
        lastSeenRef.addValueEventListener(listener)
        onDispose { lastSeenRef.removeEventListener(listener) }
    }

    DisposableEffect(receiverUid) {
        val typingRef = database.child("users").child(receiverUid).child("typingWith")
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val typingWith = snapshot.getValue(String::class.java)
                isReceiverTyping = typingWith == currentUid
            }
            override fun onCancelled(error: DatabaseError) {}
        }
        typingRef.addValueEventListener(listener)
        onDispose { typingRef.removeEventListener(listener) }
    }

    DisposableEffect(chatId, currentUid) {
        val extrasRef = database.child("chats").child(chatId).child("messageExtras")
        val extrasListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                replyPreviews.clear()
                likedByMe.clear()
                for (child in snapshot.children) {
                    val replyText = child.child("replyText").getValue(String::class.java)
                    val replySender = child.child("replySender").getValue(String::class.java)
                    if (!replyText.isNullOrBlank()) {
                        replyPreviews[child.key ?: ""] = (replySender ?: "Reply") to replyText
                    }
                    val liked = child.child("reactions").child(currentUid).getValue(String::class.java)
                    likedByMe[child.key ?: ""] = !liked.isNullOrBlank()
                }
            }
            override fun onCancelled(error: DatabaseError) {}
        }
        extrasRef.addValueEventListener(extrasListener)
        onDispose { extrasRef.removeEventListener(extrasListener) }
    }

    LaunchedEffect(input) {
        if (input.isNotEmpty()) {
            database.child("users").child(currentUid).child("name").get().addOnSuccessListener { s ->
                if (s.exists()) {
                    database.child("users").child(currentUid).child("typingWith").setValue(receiverUid)
                }
            }
            delay(3000)
            database.child("users").child(currentUid).child("typingWith").removeValue()
        } else {
            database.child("users").child(currentUid).child("typingWith").removeValue()
        }
    }

    suspend fun encodeAndSendImage(bitmap: Bitmap) {
        val base64Image = withContext(Dispatchers.Default) {
            val maxDim = 2000
            val ratio = bitmap.width.toFloat() / bitmap.height.toFloat()
            val finalWidth = if (bitmap.width > bitmap.height) maxDim else (maxDim * ratio).toInt()
            val finalHeight = if (bitmap.width > bitmap.height) (maxDim / ratio).toInt() else maxDim
            val rescaledBitmap = Bitmap.createScaledBitmap(bitmap, finalWidth, finalHeight, true)

            val outputStream = ByteArrayOutputStream()
            rescaledBitmap.compress(Bitmap.CompressFormat.JPEG, 90, outputStream)
            Base64.encodeToString(outputStream.toByteArray(), Base64.NO_WRAP)
        }
        val msgId = database.child("chats").child(chatId).push().key ?: ""
        val message = ChatMessage(
            id = msgId,
            senderId = currentUid,
            receiverId = receiverUid,
            message = "img:$base64Image",
            timestamp = System.currentTimeMillis()
        )
        database.child("chats").child(chatId).child(msgId).setValue(message)
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicturePreview()
    ) { bitmap ->
        if (bitmap != null) {
            scope.launch { encodeAndSendImage(bitmap) }
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        uri?.let {
            scope.launch {
                val bitmap = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(it)?.use { stream ->
                        BitmapFactory.decodeStream(stream)
                    }
                }
                if (bitmap != null) encodeAndSendImage(bitmap)
            }
        }
    }

    val knownIds = remember { HashSet<String>() }
    val pendingAnimIds = remember { HashSet<String>() }

    DisposableEffect(chatId) {
        val messagesRef = database.child("chats").child(chatId)
        var isFirstSnapshot = true
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val fresh = ArrayList<ChatMessage>()
                for (msgSnapshot in snapshot.children) {
                    if (msgSnapshot.key == "messageExtras") continue
                    val msg = msgSnapshot.getValue(ChatMessage::class.java)
                    if (msg != null && msg.id !in hiddenIds) fresh.add(msg)
                }
                for (msg in fresh) {
                    val isNew = knownIds.add(msg.id)
                    if (isNew && !isFirstSnapshot && !msg.message.startsWith("img:")) {
                        pendingAnimIds.add(msg.id)
                    }
                }
                isFirstSnapshot = false
                messagesList.clear()
                messagesList.addAll(fresh)
            }
            override fun onCancelled(error: DatabaseError) {}
        }
        messagesRef.addValueEventListener(listener)
        onDispose { messagesRef.removeEventListener(listener) }
    }

    var firstScrollDone by remember { mutableStateOf(false) }
    LaunchedEffect(messagesList.size, isReceiverTyping) {
        val totalItems = messagesList.size + if (isReceiverTyping) 1 else 0
        if (totalItems > 0) {
            if (!firstScrollDone) {
                listState.scrollToItem(totalItems - 1)
                firstScrollDone = true
            } else {
                listState.animateScrollToItem(totalItems - 1)
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        val bgColor = if (isDark) Color(0xFF000000) else Color(0xFFF5F5F7)
        Box(modifier = Modifier.fillMaxSize().background(bgColor))

        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
        ) {
            MessageTopBar(
                receiverName = receiverName,
                receiverImage = receiverImage,
                isTyping = isReceiverTyping,
                status = receiverStatus,
                lastSeen = receiverLastSeen,
                onBack = onBack,
                onCallClick = {
                    startCall(context, receiverUid, receiverName, receiverImage)
                }
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                if (messagesList.isEmpty() && !isReceiverTyping) {
                    Image(
                        painter = painterResource(id = R.drawable.msg),
                        contentDescription = "No messages",
                        modifier = Modifier.size(250.dp),
                        contentScale = ContentScale.Fit
                    )
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(messagesList, key = { it.id }) { msg ->
                            val isMe = msg.senderId == currentUid
                            val animate = remember(msg.id) { pendingAnimIds.remove(msg.id) }
                            val replyPreview = replyPreviews[msg.id]
                            ChatBubble(
                                msg = msg,
                                isMe = isMe,
                                onImageClick = onImageClick,
                                animate = animate,
                                replyPreview = replyPreview,
                                isLiked = likedByMe[msg.id] == true,
                                avatarUrl = receiverImage,
                                onReply = { replyTo = it },
                                onLongPress = { activeActionMessage = it },
                                onDoubleTap = {
                                    val reactionRef = database.child("chats").child(chatId)
                                        .child("messageExtras").child(msg.id).child("reactions").child(currentUid)
                                    if (likedByMe[msg.id] == true) reactionRef.removeValue()
                                    else reactionRef.setValue("❤️")
                                }
                            )
                        }

                        if (isReceiverTyping) {
                            item(key = "typing_bubble") {
                                TypingBubble(avatarUrl = receiverImage, isDark = isDark)
                            }
                        }
                    }
                }
            }

            Column {
                AnimatedVisibility(
                    visible = replyTo != null,
                    enter = fadeIn(tween(150)) + slideInVertically(tween(180)) { it / 2 },
                    exit = fadeOut(tween(120)) + slideOutVertically(tween(150)) { it / 2 }
                ) {
                    replyTo?.let { quoted ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(if (isDark) Color(0xFF1C1C1E) else Color(0xFFFFFFFF))
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                Modifier
                                    .width(3.dp)
                                    .height(34.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF5856D6))
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = if (quoted.senderId == currentUid) "Replying to yourself" else "Replying to $receiverName",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isDark) Color.White else Color.Black
                                )
                                Text(
                                    text = if (quoted.message.startsWith("img:")) "Photo" else EncryptionUtils.decrypt(quoted.message),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontSize = 12.sp,
                                    color = if (isDark) Color.White.copy(alpha = .65f) else Color.Black.copy(alpha = .6f)
                                )
                            }
                            IconButton(onClick = { replyTo = null }) {
                                Text("×", fontSize = 22.sp, color = if (isDark) Color.White else Color.Black)
                            }
                        }
                    }
                }

                FloatingBottomNavBar(
                    text = input,
                    onTextChange = { input = it },
                    onSend = {
                        if (input.trim().isNotEmpty()) {
                            val msgId = database.child("chats").child(chatId).push().key ?: ""
                            val encryptedMessage = EncryptionUtils.encrypt(input)
                            val message = ChatMessage(
                                id = msgId,
                                senderId = currentUid,
                                receiverId = receiverUid,
                                message = encryptedMessage,
                                timestamp = System.currentTimeMillis()
                            )
                            database.child("chats").child(chatId).child(msgId).setValue(message)

                            replyTo?.let { quoted ->
                                database.child("chats").child(chatId).child("messageExtras").child(msgId).updateChildren(
                                    mapOf(
                                        "replyToId" to quoted.id,
                                        "replyText" to (if (quoted.message.startsWith("img:")) "Photo" else EncryptionUtils.decrypt(quoted.message)),
                                        "replySender" to if (quoted.senderId == currentUid) "You" else receiverName
                                    )
                                )
                            }
                            replyTo = null
                            input = ""
                        }
                    },
                    onCameraClick = { cameraLauncher.launch(null) },
                    onGalleryClick = { galleryLauncher.launch("image/*") },
                    modifier = Modifier
                        .navigationBarsPadding()
                        .padding(bottom = 8.dp)
                )
            }
        }

        activeActionMessage?.let { targetMsg ->
            ModalBottomSheet(
                onDismissRequest = { activeActionMessage = null },
                containerColor = if (isDark) Color(0xFF1C1C1E) else Color.White
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    ListItem(
                        headlineContent = { Text("Reply") },
                        leadingContent = { Icon(Icons.AutoMirrored.Rounded.Reply, contentDescription = null) },
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                replyTo = targetMsg
                                activeActionMessage = null
                            }
                    )
                    ListItem(
                        headlineContent = { Text(if (likedByMe[targetMsg.id] == true) "Remove Heart" else "React ❤️") },
                        leadingContent = { Icon(Icons.Rounded.Favorite, contentDescription = null, tint = Color(0xFFFF2D55)) },
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                val reactionRef = database.child("chats").child(chatId)
                                    .child("messageExtras").child(targetMsg.id).child("reactions").child(currentUid)
                                if (likedByMe[targetMsg.id] == true) reactionRef.removeValue()
                                else reactionRef.setValue("❤️")
                                activeActionMessage = null
                            }
                    )
                    if (!targetMsg.message.startsWith("img:")) {
                        ListItem(
                            headlineContent = { Text("Copy Message") },
                            leadingContent = { Icon(Icons.Rounded.ContentCopy, contentDescription = null) },
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    clipboardManager.setText(AnnotatedString(EncryptionUtils.decrypt(targetMsg.message)))
                                    activeActionMessage = null
                                }
                        )
                    }
                    ListItem(
                        headlineContent = { Text("Hide for me", color = Color(0xFFFF3B30)) },
                        leadingContent = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = Color(0xFFFF3B30)) },
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                hiddenIds.add(targetMsg.id)
                                messagesList.removeAll { it.id == targetMsg.id }
                                activeActionMessage = null
                            }
                    )
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }
}

@Composable
private fun TypingBubble(avatarUrl: String, isDark: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 5.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.Start,
        verticalAlignment = Alignment.Bottom
    ) {
        if (avatarUrl.isNotBlank()) {
            AsyncImage(
                model = avatarUrl,
                contentDescription = "Typing sender",
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape),
                contentScale = ContentScale.Crop,
                error = painterResource(R.drawable.logo)
            )
            Spacer(Modifier.width(8.dp))
        }
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomStart = 8.dp, bottomEnd = 22.dp))
                .background(if (isDark) BubbleReceivedDark else BubbleReceivedLight)
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            MonoLoader(
                animation = MonoLoaderType.Pulse,
                color = if (isDark) Color.White else Color.Black.copy(alpha = 0.65f),
                size = 18.dp,
                speed = 1.0f
            )
        }
    }
}

@Composable
fun MessageTopBar(
    receiverName: String,
    receiverImage: String,
    isTyping: Boolean = false,
    status: String = "",
    lastSeen: Long = 0L,
    onBack: () -> Unit,
    onCallClick: () -> Unit
) {
    val isDark = isSystemInDarkTheme()
    val topBarColor = if (isDark) Color(0xFF1C1C1E) else Color(0xFFF5F5F7)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = topBarColor,
    ) {
        Column {
            Row(
                modifier = Modifier
                    .statusBarsPadding()
                    .fillMaxWidth()
                    .height(64.dp)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.arrow_left),
                        contentDescription = "Back",
                        tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                    )
                }

                Spacer(Modifier.width(4.dp))

                val receiverImageModel = remember(receiverImage) {
                    if (receiverImage.startsWith("data:image")) {
                        try {
                            val base64Data = receiverImage.substringAfter("base64,")
                            Base64.decode(base64Data, Base64.DEFAULT)
                        } catch (_: Exception) {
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

                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(receiverImageModel)
                        .crossfade(true)
                        .build(),
                    contentDescription = null,
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .border(1.dp, if (isDark) Color.White.copy(0.2f) else Color.Black.copy(alpha = 0.05f), CircleShape),
                    contentScale = ContentScale.Crop,
                    error = painterResource(R.drawable.logo)
                )

                Spacer(Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = receiverName,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isDark) Color.White else Color.Black.copy(alpha = 0.75f),
                            letterSpacing = 0.5.sp
                        )
                    }
                    val statusKey = when {
                        isTyping -> 0
                        status == "Online" -> 1
                        status.isEmpty() -> 3
                        else -> 2
                    }
                    AnimatedContent(
                        targetState = statusKey,
                        transitionSpec = {
                            (fadeIn(tween(220, delayMillis = 60)) + slideInVertically(tween(260)) { it / 2 }) togetherWith
                                (fadeOut(tween(120)) + slideOutVertically(tween(200)) { -it / 2 })
                        },
                        label = "chatStatus"
                    ) { state ->
                        when (state) {
                            0 -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "typing",
                                    fontSize = 12.sp,
                                    color = Color(0xFF5856D6),
                                    fontWeight = FontWeight.Medium
                                )
                                MonoLoader(
                                    animation = MonoLoaderType.Pulse,
                                    color = Color(0xFF5856D6),
                                    size = 16.dp,
                                    speed = 0.8f
                                )
                            }
                            1 -> OnlineStatus()
                            2 -> Text(
                                text = if (lastSeen > 0) "Last seen ${formatLastSeen(lastSeen)}" else "Offline",
                                fontSize = 12.sp,
                                color = if (isDark) Color.White else Color.Black.copy(alpha = 0.5f),
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.height(16.dp)
                            )
                            else -> Spacer(Modifier.height(16.dp))
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onCallClick) {
                        Icon(
                            painter = painterResource(R.drawable.call),
                            contentDescription = "Call",
                            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    IconButton(onClick = { /* Video Call Action */ }) {
                        Icon(
                            painter = painterResource(R.drawable.video),
                            contentDescription = "Video Call",
                            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f))
            )
        }
    }
}

@Composable
private fun OnlineStatus() {
    val green = Color(0xFF34C759)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        OnlinePulseDot(green)
        SoftHeading(
            text = "Online",
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = green,
            rise = 6.dp,
            duration = 0.6f,
            stagger = 0.04f,
            startDelay = 0.05f
        )
    }
}

@Composable
private fun OnlinePulseDot(color: Color) {
    val transition = rememberInfiniteTransition(label = "onlinePulse")
    val ring by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1600, easing = FastOutSlowInEasing), RepeatMode.Restart),
        label = "ring"
    )
    Box(modifier = Modifier.size(16.dp), contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .graphicsLayer {
                    val sc = 1f + 1.2f * ring
                    scaleX = sc
                    scaleY = sc
                    alpha = (1f - ring) * 0.55f
                }
                .background(color, CircleShape)
        )
        Box(
            modifier = Modifier
                .size(7.dp)
                .background(color, CircleShape)
        )
    }
}

/**
 * Live blur-only floating input bar: uses real live blur on Android 12+ (`RenderEffect.createBlurEffect`)
 * and Compose `blur` fallback below Android 12, with zero background color fill.
 */
@SuppressLint("RestrictedApi")
@Composable
fun FloatingBottomNavBar(
    text: String,
    onTextChange: (String) -> Unit,
    onSend: () -> Unit,
    onCameraClick: () -> Unit,
    onGalleryClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val focusRequester = remember { FocusRequester() }
    val isDark = isSystemInDarkTheme()
    val pillShape = RoundedCornerShape(28.dp)

    Box(
        modifier = modifier
            .padding(horizontal = 12.dp)
            .height(56.dp)
            .clip(pillShape)
            .border(
                width = 1.dp,
                color = if (isDark) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.10f),
                shape = pillShape
            )
    ) {
        // Pure live-blur glass layer (no color tint fill)
        Box(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer {
                    clip = true
                    shape = pillShape
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        renderEffect = RenderEffect.createBlurEffect(
                            28f,
                            28f,
                            Shader.TileMode.CLAMP
                        )
                    }
                }
                .then(
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                        Modifier.blur(20.dp)
                    } else {
                        Modifier
                    }
                )
        )

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF66BB6A))
                    .clickable { onCameraClick() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(R.drawable.camera),
                    contentDescription = "Camera",
                    modifier = Modifier.size(22.dp),
                    tint = Color.White
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            TextField(
                value = text,
                onValueChange = onTextChange,
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focusRequester),
                placeholder = {
                    Text(
                        "Message...",
                        color = if (isDark) Color.White.copy(alpha = 0.55f) else Color.Black.copy(alpha = 0.55f),
                        style = MaterialTheme.typography.bodyLarge
                    )
                },
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    cursorColor = if (isDark) Color.White else Color.Black,
                    focusedTextColor = if (isDark) Color.White else Color.Black,
                    unfocusedTextColor = if (isDark) Color.White else Color.Black
                ),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onSend() })
            )

            val tint = if (isDark) Color.White.copy(alpha = 0.9f) else Color.Black.copy(alpha = 0.9f)

            IconButton(onClick = onGalleryClick) {
                Icon(
                    painter = painterResource(R.drawable.image),
                    contentDescription = "Gallery",
                    tint = tint,
                    modifier = Modifier.size(24.dp)
                )
            }

            if (text.isNotBlank()) {
                Spacer(modifier = Modifier.width(4.dp))
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(Color.Black)
                        .clickable { onSend() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(R.drawable.send),
                        contentDescription = "Send",
                        modifier = Modifier.size(22.dp),
                        tint = Color.White
                    )
                }
            }
        }
    }
}

private const val BUBBLE_DARK_BLACK = 0.5f
private val BubbleSentLight = Color(0xFFC8E6C9)
private val BubbleReceivedLight = Color(0xFFFFECB3)
private val BubbleSentDark = Color.Black.copy(alpha = BUBBLE_DARK_BLACK).compositeOver(BubbleSentLight)
private val BubbleReceivedDark = Color.Black.copy(alpha = BUBBLE_DARK_BLACK).compositeOver(BubbleReceivedLight)

@Composable
fun ChatBubble(
    msg: ChatMessage,
    isMe: Boolean,
    onImageClick: (String) -> Unit,
    animate: Boolean = false,
    replyPreview: Pair<String, String>? = null,
    isLiked: Boolean = false,
    avatarUrl: String = "",
    onReply: (ChatMessage) -> Unit = {},
    onLongPress: (ChatMessage) -> Unit = {},
    onDoubleTap: () -> Unit = {}
) {
    val isDark = isSystemInDarkTheme()
    val isImage = msg.message.startsWith("img:")
    val maxBubbleWidth = minOf(300f, LocalConfiguration.current.screenWidthDp * 0.78f).dp
    val bubbleColor = when {
        isMe && isDark -> BubbleSentDark
        isMe -> BubbleSentLight
        isDark -> BubbleReceivedDark
        else -> BubbleReceivedLight
    }
    val bubbleShape = RoundedCornerShape(
        topStart = 22.dp, topEnd = 22.dp,
        bottomStart = if (isMe) 22.dp else 8.dp,
        bottomEnd = if (isMe) 5.dp else 22.dp
    )
    var dragX by remember(msg.id) { mutableStateOf(0f) }
    var replyTriggered by remember(msg.id) { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 5.dp, vertical = 3.dp),
        horizontalArrangement = if (isMe) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Bottom
    ) {
        if (!isMe && avatarUrl.isNotBlank()) {
            AsyncImage(
                model = avatarUrl,
                contentDescription = "Sender profile",
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape),
                contentScale = ContentScale.Crop,
                error = painterResource(R.drawable.logo)
            )
            Spacer(Modifier.width(8.dp))
        }

        Box(contentAlignment = Alignment.CenterStart) {
            // Drag-to-reply cue revealed smoothly while swiping right
            if (dragX > 6f) {
                val progress = (dragX / 60f).coerceIn(0f, 1f)
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Reply,
                    contentDescription = "Reply",
                    tint = if (replyTriggered) Color(0xFF5856D6) else Color.Gray,
                    modifier = Modifier
                        .padding(start = 4.dp)
                        .graphicsLayer {
                            alpha = progress
                            scaleX = 0.7f + 0.3f * progress
                            scaleY = 0.7f + 0.3f * progress
                        }
                )
            }

            Column(
                horizontalAlignment = if (isMe) Alignment.End else Alignment.Start,
                modifier = Modifier
                    .widthIn(max = maxBubbleWidth)
                    .graphicsLayer { translationX = dragX.coerceIn(0f, 72f) }
                    .pointerInput(msg.id) {
                        detectDragGestures(
                            onDragEnd = {
                                if (dragX > 55f && !replyTriggered) onReply(msg)
                                dragX = 0f
                                replyTriggered = false
                            },
                            onDragCancel = {
                                dragX = 0f
                                replyTriggered = false
                            },
                            onDrag = { change, amount ->
                                if (amount.x > 0) {
                                    dragX = (dragX + amount.x).coerceIn(0f, 90f)
                                    if (dragX > 55f && !replyTriggered) {
                                        replyTriggered = true
                                        onReply(msg)
                                    }
                                    change.consume()
                                }
                            }
                        )
                    }
            ) {
                replyPreview?.let { (sender, quotedText) ->
                    Row(
                        modifier = Modifier
                            .padding(bottom = 5.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isDark) Color.White.copy(alpha = .10f) else Color.Black.copy(alpha = .07f))
                            .padding(horizontal = 9.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier
                                .width(3.dp)
                                .height(30.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFEC5A91))
                        )
                        Spacer(Modifier.width(7.dp))
                        Column {
                            Text(
                                sender,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isDark) Color.White else Color.Black.copy(alpha = .7f)
                            )
                            Text(
                                quotedText,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = if (isDark) Color.White.copy(alpha = .75f) else Color.Black.copy(alpha = .65f)
                            )
                        }
                    }
                }

                val bubbleModifier = if (isImage) {
                    Modifier
                        .widthIn(max = 180.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .border(1.dp, Color.White.copy(alpha = 1f), RoundedCornerShape(20.dp))
                        .clickable { onImageClick(msg.message.substring(4)) }
                } else {
                    Modifier
                        .widthIn(max = maxBubbleWidth)
                        .clip(bubbleShape)
                        .background(bubbleColor)
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                }

                Box(
                    modifier = bubbleModifier.pointerInput(msg.id) {
                        detectTapGestures(
                            onDoubleTap = { onDoubleTap() },
                            onLongPress = { onLongPress(msg) }
                        )
                    }
                ) {
                    if (isImage) {
                        var bitmap by remember(msg.id) { mutableStateOf<Bitmap?>(null) }
                        LaunchedEffect(msg.id) {
                            bitmap = withContext(Dispatchers.Default) {
                                try {
                                    val bytes = Base64.decode(msg.message.substring(4), Base64.DEFAULT)
                                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                                } catch (_: Exception) {
                                    null
                                }
                            }
                        }
                        bitmap?.let { bmp ->
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "Image message",
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 240.dp),
                                contentScale = ContentScale.FillWidth
                            )
                        }
                    } else {
                        val decryptedMessage = remember(msg.message) { EncryptionUtils.decrypt(msg.message) }
                        SoftHeading(
                            text = decryptedMessage,
                            fontSize = 12.sp,
                            color = if (isDark) Color.White else Color.Black.copy(alpha = 0.7f),
                            fontFamily = FontFamily.Monospace,
                            wordSpacing = 0.57f,
                            stagger = 0.03f,
                            maxTotalStagger = 0.9f,
                            animate = animate
                        )
                    }
                }

                if (isLiked) {
                    Text(
                        "❤️",
                        fontSize = 15.sp,
                        modifier = Modifier
                            .padding(start = if (isMe) 0.dp else 8.dp, top = 3.dp)
                            .clip(CircleShape)
                            .background(if (isDark) Color(0xFF29242A) else Color.White)
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
            }
        }
    }
}

fun formatMessageTime(timestamp: Long): String {
    val date = java.util.Date(timestamp)
    val sdf = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
    return sdf.format(date)
}
