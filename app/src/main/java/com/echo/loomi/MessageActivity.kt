package com.echo.loomi

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import android.util.Base64
import android.util.LruCache
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import coil.compose.AsyncImage
import com.echo.loomi.ui.theme.LoomiTheme
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.*
import java.io.ByteArrayOutputStream
import java.util.Calendar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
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

/*
 * =====================================================================================
 *  LOOMI CHAT  -  modern messaging UI (WhatsApp / Instagram / iMessage style)
 *
 *  Features
 *   - Light pastel bubbles (your green + amber), grouped messages, soft tail corners
 *   - Profile picture next to received messages (fixed: same image source as the top bar)
 *   - Date separators (Today / Yesterday / date), time under each group
 *   - Sent / Seen status, typing bubble, online + last seen in the top bar
 *   - Swipe right to reply, quoted replies (tap the quote to jump to the message)
 *   - Emoji reactions (double tap = heart, long press = 6 emojis), reaction chips
 *   - Long press menu: Reply, Copy, Pin (max 3), Edit (15 min), Hide for me, Delete for everyone
 *   - Pinned message banner, search in chat, chat themes (tap the name in the top bar)
 *   - Big emoji messages, scroll-to-bottom button with unread counter
 *
 *  Speed
 *   - reverseLayout list: opens already at the newest message, no scrolling animation
 *   - loads the newest 40 messages first, older ones load when you scroll up
 *   - incremental Firebase updates (only the changed message is parsed)
 *   - images decoded on a background thread, down-sampled and cached
 *   - messages animate only when they are NEW (sent / received while the chat is open)
 * =====================================================================================
 */

private const val MSG_GROUP_GAP_MS = 5 * 60 * 1000L
private const val MSG_EDIT_WINDOW_MS = 15 * 60 * 1000L
private const val MSG_PAGE_SIZE = 40
private const val MSG_DARK_BLACK = 0.5f   // dark mode: bubble colours with 50% black on top
private val MsgQuickReactions = listOf("❤️", "😂", "😮", "😢", "🙏", "👍")
private val MsgGreen = Color(0xFF34C759)
private val MsgRed = Color(0xFFFF3B30)

// ------------------------------------------------------------------------------------
//  Data
// ------------------------------------------------------------------------------------

@Immutable
internal class MsgAvatar(val bitmap: ImageBitmap?, val model: Any?)

/** Extra data of one message, stored in chats/<chatId>/messageExtras/<messageId>. */
@Immutable
internal data class MsgExtra(
    val replyToId: String = "",
    val replyText: String = "",
    val replySender: String = "",
    val reactions: Map<String, String> = emptyMap(),   // userId -> emoji
    val edited: Boolean = false,
    val pinnedAt: Long = 0L
)

@Immutable
internal class MsgTheme(
    val name: String,
    val sent: Color,
    val received: Color,
    val bgLight: Color,
    val bgDark: Color,
    val accent: Color
)

private val MsgThemes = listOf(
    MsgTheme("Loomi", Color(0xFFC8E6C9), Color(0xFFFFECB3), Color(0xFFF5F5F7), Color(0xFF000000), Color(0xFF66BB6A)),
    MsgTheme("Sky", Color(0xFFBBDEFB), Color(0xFFF3E5F5), Color(0xFFF1F7FD), Color(0xFF000000), Color(0xFF42A5F5)),
    MsgTheme("Blush", Color(0xFFF8BBD0), Color(0xFFFFF3E0), Color(0xFFFDF3F6), Color(0xFF000000), Color(0xFFEC5A91)),
    MsgTheme("Mint", Color(0xFFB2DFDB), Color(0xFFFFF9C4), Color(0xFFF1F8F6), Color(0xFF000000), Color(0xFF26A69A)),
    MsgTheme("Lavender", Color(0xFFD1C4E9), Color(0xFFDCEDC8), Color(0xFFF6F3FB), Color(0xFF000000), Color(0xFF7E57C2)),
    MsgTheme("Sunset", Color(0xFFFFCCBC), Color(0xFFF0F4C3), Color(0xFFFFF6F1), Color(0xFF000000), Color(0xFFFF7043))
)

internal sealed class MsgRow {
    abstract val key: String
}

internal data class MsgDateRow(val day: Long, val label: String) : MsgRow() {
    override val key: String get() = "date_$day"
}

internal data class MsgSystemRow(val msg: ChatMessage, val text: String) : MsgRow() {
    override val key: String get() = msg.id
}

internal data class MsgChatRow(
    val msg: ChatMessage,
    val plain: String,
    val isMe: Boolean,
    val first: Boolean,      // first bubble of a group (top)
    val last: Boolean,       // last bubble of a group (bottom): avatar + time are shown here
    val showStatus: Boolean  // newest message you sent: shows Sent / Seen
) : MsgRow() {
    override val key: String get() = msg.id
}

private fun msgRowType(row: MsgRow): Int = when (row) {
    is MsgDateRow -> 0
    is MsgSystemRow -> 1
    is MsgChatRow -> if (row.msg.message.startsWith("img:")) 2 else 3
}

// ------------------------------------------------------------------------------------
//  Helpers
// ------------------------------------------------------------------------------------

private fun DatabaseReference.listen(onValue: (DataSnapshot) -> Unit): () -> Unit {
    val l = object : ValueEventListener {
        override fun onDataChange(snapshot: DataSnapshot) {
            onValue(snapshot)
        }

        override fun onCancelled(error: DatabaseError) {}
    }
    addValueEventListener(l)
    return { removeEventListener(l) }
}

private fun msgDayStart(ts: Long): Long {
    val c = Calendar.getInstance()
    c.timeInMillis = ts
    c.set(Calendar.HOUR_OF_DAY, 0)
    c.set(Calendar.MINUTE, 0)
    c.set(Calendar.SECOND, 0)
    c.set(Calendar.MILLISECOND, 0)
    return c.timeInMillis
}

private fun msgDateLabel(dayStart: Long, todayStart: Long): String {
    val diffDays = Math.round((todayStart - dayStart) / 86_400_000.0)
    return when {
        diffDays <= 0L -> "Today"
        diffDays == 1L -> "Yesterday"
        else -> {
            val a = Calendar.getInstance()
            a.timeInMillis = dayStart
            val b = Calendar.getInstance()
            b.timeInMillis = todayStart
            val pattern = if (a.get(Calendar.YEAR) == b.get(Calendar.YEAR)) "EEE, d MMM" else "d MMM yyyy"
            java.text.SimpleDateFormat(pattern, java.util.Locale.getDefault()).format(java.util.Date(dayStart))
        }
    }
}

private fun msgPlain(msg: ChatMessage, cache: HashMap<String, String>): String {
    if (msg.message.startsWith("img:")) return ""
    return cache.getOrPut(msg.message) {
        try {
            EncryptionUtils.decrypt(msg.message)
        } catch (_: Exception) {
            msg.message
        }
    }
}

private fun msgPreview(msg: ChatMessage, cache: HashMap<String, String>): String =
    if (msg.message.startsWith("img:")) "Photo" else msgPlain(msg, cache)

/** Builds the list rows (newest first, because the list uses reverseLayout). */
private fun msgBuildRows(
    messages: List<ChatMessage>,
    hidden: Set<String>,
    currentUid: String,
    cache: HashMap<String, String>
): List<MsgRow> {
    val visible = messages.filter { it.id !in hidden }
    val days = LongArray(visible.size) { msgDayStart(visible[it].timestamp) }
    val todayStart = msgDayStart(System.currentTimeMillis())
    var newestMineId: String? = null
    for (i in visible.indices.reversed()) {
        if (visible[i].senderId == currentUid) {
            newestMineId = visible[i].id
            break
        }
    }
    val out = ArrayList<MsgRow>(visible.size + 8)
    for (i in visible.indices) {
        val m = visible[i]
        val hasPrev = i > 0
        val hasNext = i < visible.lastIndex
        if (!hasPrev || days[i - 1] != days[i]) {
            out.add(MsgDateRow(days[i], msgDateLabel(days[i], todayStart)))
        }
        if (m.senderId == "system") {
            out.add(MsgSystemRow(m, m.message))
            continue
        }
        val first = !hasPrev ||
            visible[i - 1].senderId == "system" ||
            visible[i - 1].senderId != m.senderId ||
            days[i - 1] != days[i] ||
            m.timestamp - visible[i - 1].timestamp > MSG_GROUP_GAP_MS
        val last = !hasNext ||
            visible[i + 1].senderId == "system" ||
            visible[i + 1].senderId != m.senderId ||
            days[i + 1] != days[i] ||
            visible[i + 1].timestamp - m.timestamp > MSG_GROUP_GAP_MS
        out.add(
            MsgChatRow(
                msg = m,
                plain = msgPlain(m, cache),
                isMe = m.senderId == currentUid,
                first = first,
                last = last,
                showStatus = m.id == newestMineId
            )
        )
    }
    out.reverse()
    return out
}

private fun msgIsEmojiOnly(s: String): Boolean {
    val t = s.trim()
    if (t.isEmpty() || t.codePointCount(0, t.length) > 8) return false
    var i = 0
    var hasEmoji = false
    while (i < t.length) {
        val cp = t.codePointAt(i)
        i += Character.charCount(cp)
        when {
            cp >= 0x1F000 || cp in 0x2600..0x27BF || cp in 0x2B00..0x2BFF -> hasEmoji = true
            cp == 0x200D || cp == 0xFE0F || Character.isWhitespace(cp) -> {}
            else -> return false
        }
    }
    return hasEmoji
}

private fun msgBubbleColor(base: Color, isDark: Boolean): Color =
    if (isDark) Color.Black.copy(alpha = MSG_DARK_BLACK).compositeOver(base) else base

// ---- avatar ----

private fun msgQuickAvatar(img: String): MsgAvatar = when {
    img.startsWith("data:image") -> MsgAvatar(null, R.drawable.logo)   // until the picture is decoded
    img.startsWith("http") -> MsgAvatar(null, img)
    img.isNotEmpty() -> MsgAvatar(null, "file:///android_asset/$img")
    else -> MsgAvatar(null, R.drawable.logo)
}

private fun msgDecodeAvatar(img: String): MsgAvatar = try {
    val bytes = Base64.decode(img.substringAfter("base64,"), Base64.DEFAULT)
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= 200 && bounds.outHeight / (sample * 2) >= 200) sample *= 2
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    if (bmp != null) MsgAvatar(bmp.asImageBitmap(), null) else MsgAvatar(null, R.drawable.logo)
} catch (_: Throwable) {
    MsgAvatar(null, R.drawable.logo)
}

/** One decoded profile picture shared by the top bar and every bubble (decoded once, off the main thread). */
@Composable
private fun rememberMsgAvatar(receiverImage: String): MsgAvatar {
    val state = produceState(initialValue = msgQuickAvatar(receiverImage), receiverImage) {
        if (receiverImage.startsWith("data:image")) {
            value = withContext(Dispatchers.Default) { msgDecodeAvatar(receiverImage) }
        }
    }
    return state.value
}

@Composable
private fun MsgAvatarImage(avatar: MsgAvatar, modifier: Modifier = Modifier) {
    val bmp = avatar.bitmap
    if (bmp != null) {
        Image(
            bitmap = bmp,
            contentDescription = null,
            modifier = modifier,
            contentScale = ContentScale.Crop
        )
    } else {
        AsyncImage(
            model = avatar.model,
            contentDescription = null,
            modifier = modifier,
            contentScale = ContentScale.Crop,
            error = painterResource(R.drawable.logo)
        )
    }
}

// ---- chat images ----

private object MsgImageCache : LruCache<String, Bitmap>(((Runtime.getRuntime().maxMemory() / 1024) / 8).toInt()) {
    override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
}

private fun msgDecodeBubbleImage(base64: String, targetPx: Int): Bitmap? = try {
    val bytes = Base64.decode(base64, Base64.DEFAULT)
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= targetPx) sample *= 2
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
} catch (_: Throwable) {
    null
}

private fun Modifier.msgGestures(
    key: Any,
    onDoubleTap: (() -> Unit)?,
    onLongPress: () -> Unit,
    onTap: (() -> Unit)? = null
): Modifier = this.pointerInput(key) {
    val tapLambda: ((Offset) -> Unit)? = if (onTap != null) ({ _: Offset -> onTap() }) else null
    val doubleLambda: ((Offset) -> Unit)? = if (onDoubleTap != null) ({ _: Offset -> onDoubleTap() }) else null
    detectTapGestures(
        onDoubleTap = doubleLambda,
        onLongPress = { onLongPress() },
        onTap = tapLambda
    )
}

// ------------------------------------------------------------------------------------
//  Screen
// ------------------------------------------------------------------------------------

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
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val clipboardManager = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("loomi_chat_prefs", Context.MODE_PRIVATE) }

    // ---- state ----
    val messagesList = remember { mutableStateListOf<ChatMessage>() }
    val hiddenIds = remember {
        mutableStateListOf<String>().also { it.addAll(prefs.getStringSet("hidden_$chatId", emptySet()) ?: emptySet()) }
    }
    var loaded by remember { mutableStateOf(false) }
    var limit by remember { mutableStateOf(MSG_PAGE_SIZE) }
    var hasMore by remember { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var extras by remember { mutableStateOf<Map<String, MsgExtra>>(emptyMap()) }

    var receiverStatus by remember { mutableStateOf("") }          // "" = not loaded yet
    var receiverLastSeen by remember { mutableStateOf(0L) }
    var receiverLastRead by remember { mutableStateOf(0L) }
    var isReceiverTyping by remember { mutableStateOf(false) }

    var input by remember { mutableStateOf("") }
    var replyTo by remember { mutableStateOf<ChatMessage?>(null) }
    var editing by remember { mutableStateOf<ChatMessage?>(null) }
    var actionTarget by remember { mutableStateOf<ChatMessage?>(null) }
    var deleteTarget by remember { mutableStateOf<ChatMessage?>(null) }
    var showProfileSheet by remember { mutableStateOf(false) }
    var searchMode by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var searchPos by remember { mutableStateOf(0) }
    var unread by remember { mutableStateOf(0) }
    var pinCursor by remember { mutableStateOf(0) }
    var themeIndex by remember {
        mutableStateOf(prefs.getInt("theme_$chatId", 0).coerceIn(0, MsgThemes.lastIndex))
    }
    var isResumed by remember { mutableStateOf(true) }
    var userExists by remember { mutableStateOf(false) }
    var typingSent by remember { mutableStateOf(false) }

    val listState = rememberLazyListState()
    val focusRequester = remember { FocusRequester() }
    val plainCache = remember { HashMap<String, String>() }
    val knownIds = remember { HashSet<String>() }
    val pendingAnimIds = remember { HashSet<String>() }

    val theme = MsgThemes[themeIndex]
    val avatar = rememberMsgAvatar(receiverImage)

    val rows by remember {
        derivedStateOf { msgBuildRows(messagesList.toList(), hiddenIds.toSet(), currentUid, plainCache) }
    }
    val pinned by remember {
        derivedStateOf {
            val byId = messagesList.associateBy { it.id }
            extras.entries
                .filter { it.value.pinnedAt > 0L && byId.containsKey(it.key) && it.key !in hiddenIds }
                .sortedBy { it.value.pinnedAt }
                .map { it.key }
        }
    }
    val matches by remember {
        derivedStateOf {
            val q = query.trim()
            if (!searchMode || q.isEmpty()) {
                emptyList<String>()
            } else {
                rows.filterIsInstance<MsgChatRow>()
                    .filter { it.plain.contains(q, ignoreCase = true) }
                    .map { it.msg.id }
            }
        }
    }
    val atBottom by remember { derivedStateOf { listState.firstVisibleItemIndex <= 1 } }
    val newestTs by remember { derivedStateOf { messagesList.lastOrNull()?.timestamp ?: 0L } }
    val newestIncomingTs by remember {
        derivedStateOf { messagesList.lastOrNull { it.senderId == receiverUid }?.timestamp ?: 0L }
    }

    // ---- lifecycle (read receipts only while the screen is open) ----
    DisposableEffect(context) {
        val lifecycle = (context as? ComponentActivity)?.lifecycle
        val observer = object : LifecycleEventObserver {
            override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
                if (event == Lifecycle.Event.ON_RESUME) isResumed = true
                if (event == Lifecycle.Event.ON_PAUSE) isResumed = false
            }
        }
        lifecycle?.addObserver(observer)
        onDispose { lifecycle?.removeObserver(observer) }
    }

    // ---- receiver presence ----
    DisposableEffect(receiverUid) {
        val off = database.child("users").child(receiverUid).child("status").listen {
            receiverStatus = it.getValue(String::class.java) ?: "Offline"
        }
        onDispose { off() }
    }
    DisposableEffect(receiverUid) {
        val off = database.child("users").child(receiverUid).child("lastSeen").listen {
            receiverLastSeen = it.getValue(Long::class.java) ?: 0L
        }
        onDispose { off() }
    }
    DisposableEffect(receiverUid) {
        val off = database.child("users").child(receiverUid).child("typingWith").listen {
            isReceiverTyping = it.getValue(String::class.java) == currentUid
        }
        onDispose { off() }
    }
    DisposableEffect(receiverUid, chatId) {
        val off = database.child("users").child(receiverUid).child("lastRead").child(chatId).listen {
            receiverLastRead = it.getValue(Long::class.java) ?: 0L
        }
        onDispose { off() }
    }

    // I have read everything the other person sent up to this time
    LaunchedEffect(isResumed, newestIncomingTs) {
        if (isResumed && newestIncomingTs > 0L) {
            database.child("users").child(currentUid).child("lastRead").child(chatId).setValue(newestIncomingTs)
        }
    }

    // ---- reply / reaction / pin / edit data ----
    DisposableEffect(chatId) {
        val off = database.child("chats").child(chatId).child("messageExtras").listen { snap ->
            val map = HashMap<String, MsgExtra>()
            for (child in snap.children) {
                val key = child.key ?: continue
                val reacts = HashMap<String, String>()
                for (r in child.child("reactions").children) {
                    val uid = r.key ?: continue
                    val emoji = r.getValue(String::class.java)
                    if (!emoji.isNullOrBlank()) reacts[uid] = emoji
                }
                map[key] = MsgExtra(
                    replyToId = child.child("replyToId").getValue(String::class.java) ?: "",
                    replyText = child.child("replyText").getValue(String::class.java) ?: "",
                    replySender = child.child("replySender").getValue(String::class.java) ?: "",
                    reactions = reacts,
                    edited = child.child("edited").getValue(Boolean::class.java) ?: false,
                    pinnedAt = child.child("pinnedAt").getValue(Long::class.java) ?: 0L
                )
            }
            extras = map
        }
        onDispose { off() }
    }

    // ---- messages (newest page first, only changed messages are parsed) ----
    DisposableEffect(chatId, limit) {
        val messagesQuery = database.child("chats").child(chatId).orderByKey().limitToLast(limit + 1)
        var initialDone = false

        val childListener = object : ChildEventListener {
            override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) {
                if (snapshot.key == "messageExtras") return
                val msg = snapshot.getValue(ChatMessage::class.java) ?: return
                val isNew = knownIds.add(msg.id)
                val existing = messagesList.indexOfFirst { it.id == msg.id }
                if (existing >= 0) {
                    if (messagesList[existing] != msg) messagesList[existing] = msg
                } else {
                    val at = if (previousChildName == null) {
                        0
                    } else {
                        val p = messagesList.indexOfFirst { it.id == previousChildName }
                        if (p >= 0) p + 1 else messagesList.size
                    }
                    messagesList.add(at, msg)
                    // only messages that arrive after the first load animate
                    if (isNew && initialDone && !msg.message.startsWith("img:")) pendingAnimIds.add(msg.id)
                }
            }

            override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) {
                if (snapshot.key == "messageExtras") return
                val msg = snapshot.getValue(ChatMessage::class.java) ?: return
                val idx = messagesList.indexOfFirst { it.id == msg.id }
                if (idx >= 0 && messagesList[idx] != msg) messagesList[idx] = msg
            }

            override fun onChildRemoved(snapshot: DataSnapshot) {
                val key = snapshot.key ?: return
                messagesList.removeAll { it.id == key }
            }

            override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onCancelled(error: DatabaseError) {}
        }

        // fires once, after all existing messages of this page were delivered
        val initialListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                initialDone = true
                loaded = true
                loadingMore = false
                hasMore = snapshot.children.count { it.key != "messageExtras" } >= limit
            }

            override fun onCancelled(error: DatabaseError) {}
        }

        messagesQuery.addChildEventListener(childListener)
        messagesQuery.addListenerForSingleValueEvent(initialListener)
        onDispose {
            messagesQuery.removeEventListener(childListener)
            messagesQuery.removeEventListener(initialListener)
        }
    }

    // ---- typing indicator (only writes when the state changes) ----
    LaunchedEffect(currentUid) {
        database.child("users").child(currentUid).child("name").get().addOnSuccessListener { userExists = it.exists() }
    }
    LaunchedEffect(input) {
        val typingRef = database.child("users").child(currentUid).child("typingWith")
        if (input.isNotEmpty()) {
            if (userExists && !typingSent) {
                typingRef.setValue(receiverUid)
                typingSent = true
            }
            delay(2500)
            typingRef.removeValue()
            typingSent = false
        } else if (typingSent) {
            typingRef.removeValue()
            typingSent = false
        }
    }
    DisposableEffect(currentUid) {
        onDispose { database.child("users").child(currentUid).child("typingWith").removeValue() }
    }

    // ---- scrolling ----
    var lastNewestTs by remember { mutableStateOf(0L) }
    LaunchedEffect(loaded, newestTs) {
        if (!loaded || newestTs == 0L) return@LaunchedEffect
        if (lastNewestTs == 0L) {
            lastNewestTs = newestTs      // first load: the list already starts at the newest message
            return@LaunchedEffect
        }
        if (newestTs <= lastNewestTs) return@LaunchedEffect
        lastNewestTs = newestTs
        val mine = messagesList.lastOrNull()?.senderId == currentUid
        if (mine || listState.firstVisibleItemIndex <= 1) {
            listState.animateScrollToItem(0)
        } else {
            unread++
        }
    }
    LaunchedEffect(atBottom) { if (atBottom) unread = 0 }
    LaunchedEffect(isReceiverTyping) {
        if (isReceiverTyping && listState.firstVisibleItemIndex <= 1) listState.animateScrollToItem(0)
    }
    // reaching the top of the loaded messages -> load older ones
    LaunchedEffect(listState) {
        snapshotFlow {
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            lastVisible to info.totalItemsCount
        }.distinctUntilChanged().collect { (lastVisible, total) ->
            if (total > 0 && lastVisible >= total - 4 && hasMore && loaded && !loadingMore) {
                loadingMore = true
                limit += MSG_PAGE_SIZE
            }
        }
    }

    // ---- actions ----
    fun jumpTo(msgId: String) {
        val idx = rows.indexOfFirst { it.key == msgId }
        if (idx < 0) {
            Toast.makeText(context, "Scroll up to load older messages", Toast.LENGTH_SHORT).show()
            return
        }
        scope.launch { listState.animateScrollToItem(idx + if (isReceiverTyping) 1 else 0) }
    }

    fun toggleReaction(msgId: String, emoji: String) {
        val ref = database.child("chats").child(chatId).child("messageExtras")
            .child(msgId).child("reactions").child(currentUid)
        if (extras[msgId]?.reactions?.get(currentUid) == emoji) ref.removeValue() else ref.setValue(emoji)
    }

    fun sendPayload(payload: String) {
        val msgId = database.child("chats").child(chatId).push().key ?: return
        val quoted = replyTo
        if (quoted != null) {
            // write the reply data first, so the quote is there the moment the message shows up
            database.child("chats").child(chatId).child("messageExtras").child(msgId).updateChildren(
                mapOf(
                    "replyToId" to quoted.id,
                    "replyText" to msgPreview(quoted, plainCache),
                    "replySender" to if (quoted.senderId == currentUid) "You" else receiverName
                )
            )
        }
        val message = ChatMessage(
            id = msgId,
            senderId = currentUid,
            receiverId = receiverUid,
            message = payload,
            timestamp = System.currentTimeMillis()
        )
        database.child("chats").child(chatId).child(msgId).setValue(message)
        replyTo = null
    }

    fun sendText() {
        val text = input.trim()
        if (text.isEmpty()) return
        val ed = editing
        if (ed != null) {
            database.child("chats").child(chatId).child(ed.id).child("message").setValue(EncryptionUtils.encrypt(text))
            database.child("chats").child(chatId).child("messageExtras").child(ed.id).child("edited").setValue(true)
            editing = null
            input = ""
            return
        }
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        sendPayload(EncryptionUtils.encrypt(text))
        input = ""
    }

    fun togglePin(msg: ChatMessage) {
        val ref = database.child("chats").child(chatId).child("messageExtras").child(msg.id).child("pinnedAt")
        if ((extras[msg.id]?.pinnedAt ?: 0L) > 0L) {
            ref.removeValue()
        } else if (pinned.size >= 3) {
            Toast.makeText(context, "You can pin up to 3 messages", Toast.LENGTH_SHORT).show()
        } else {
            ref.setValue(System.currentTimeMillis())
        }
    }

    fun hideForMe(id: String) {
        hiddenIds.add(id)
        prefs.edit().putStringSet("hidden_$chatId", hiddenIds.toSet()).apply()
    }

    fun deleteForEveryone(msg: ChatMessage) {
        database.child("chats").child(chatId).child(msg.id).removeValue()
        database.child("chats").child(chatId).child("messageExtras").child(msg.id).removeValue()
    }

    suspend fun encodeAndSendImage(bitmap: Bitmap) {
        val base64Image = withContext(Dispatchers.Default) {
            val maxDim = 2000
            val scale = minOf(1f, maxDim / maxOf(bitmap.width, bitmap.height).toFloat())
            val w = (bitmap.width * scale).toInt().coerceAtLeast(1)
            val h = (bitmap.height * scale).toInt().coerceAtLeast(1)
            val rescaled = if (scale < 1f) Bitmap.createScaledBitmap(bitmap, w, h, true) else bitmap
            val outputStream = ByteArrayOutputStream()
            rescaled.compress(Bitmap.CompressFormat.JPEG, 90, outputStream)
            Base64.encodeToString(outputStream.toByteArray(), Base64.NO_WRAP)
        }
        sendPayload("img:$base64Image")
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicturePreview()
    ) { bitmap ->
        if (bitmap != null) scope.launch { encodeAndSendImage(bitmap) }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        uri?.let {
            scope.launch {
                val bitmap = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(it)?.use { stream -> BitmapFactory.decodeStream(stream) }
                }
                if (bitmap != null) encodeAndSendImage(bitmap)
            }
        }
    }

    // search: jump to the current match
    LaunchedEffect(query, searchPos, searchMode) {
        if (searchMode && query.isNotBlank()) {
            matches.getOrNull(searchPos)?.let { jumpTo(it) }
        }
    }
    LaunchedEffect(replyTo, editing) {
        if (replyTo != null || editing != null) runCatching { focusRequester.requestFocus() }
    }
    BackHandler(enabled = searchMode) {
        searchMode = false
        query = ""
    }

    // ---- UI ----
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (isDark) theme.bgDark else theme.bgLight)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
        ) {
            if (searchMode) {
                MsgSearchBar(
                    query = query,
                    onQueryChange = {
                        query = it
                        searchPos = 0
                    },
                    count = matches.size,
                    position = searchPos,
                    onOlder = { if (searchPos < matches.lastIndex) searchPos++ },
                    onNewer = { if (searchPos > 0) searchPos-- },
                    onClose = {
                        searchMode = false
                        query = ""
                    },
                    accent = theme.accent
                )
            } else {
                MessageTopBar(
                    receiverName = receiverName,
                    receiverImage = receiverImage,
                    isTyping = isReceiverTyping,
                    status = receiverStatus,
                    lastSeen = receiverLastSeen,
                    onBack = onBack,
                    onCallClick = { startCall(context, receiverUid, receiverName, receiverImage) },
                    onProfileClick = { showProfileSheet = true },
                    avatar = avatar,
                    accent = theme.accent
                )
            }

            AnimatedVisibility(
                visible = pinned.isNotEmpty() && !searchMode,
                enter = fadeIn(tween(150)) + expandVertically(tween(180)),
                exit = fadeOut(tween(120)) + shrinkVertically(tween(150))
            ) {
                val pinId = pinned.getOrNull(pinCursor % pinned.size.coerceAtLeast(1))
                val pinMsg = if (pinId != null) messagesList.firstOrNull { it.id == pinId } else null
                if (pinMsg != null) {
                    MsgPinnedBanner(
                        text = msgPreview(pinMsg, plainCache),
                        index = pinCursor % pinned.size.coerceAtLeast(1),
                        total = pinned.size,
                        accent = theme.accent,
                        isDark = isDark,
                        onClick = {
                            jumpTo(pinMsg.id)
                            pinCursor++
                        }
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                if (loaded && messagesList.isEmpty() && !isReceiverTyping) {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.msg),
                            contentDescription = "No messages",
                            modifier = Modifier.size(220.dp),
                            contentScale = ContentScale.Fit
                        )
                        Text(
                            text = "Say hi to $receiverName 👋",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (isDark) Color.White.copy(alpha = 0.6f) else Color.Black.copy(alpha = 0.5f)
                        )
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        reverseLayout = true,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        if (isReceiverTyping) {
                            item(key = "typing_bubble", contentType = 4) {
                                MsgTypingBubble(avatar = avatar, isDark = isDark, theme = theme)
                            }
                        }
                        items(
                            items = rows,
                            key = { it.key },
                            contentType = { msgRowType(it) }
                        ) { row ->
                            when (row) {
                                is MsgDateRow -> MsgDateChip(row.label, isDark)
                                is MsgSystemRow -> MsgSystemChip(row.text, isDark)
                                is MsgChatRow -> {
                                    val msg = row.msg
                                    val animate = remember(msg.id) { pendingAnimIds.remove(msg.id) }
                                    ChatBubble(
                                        msg = msg,
                                        isMe = row.isMe,
                                        onImageClick = onImageClick,
                                        animate = animate,
                                        plainText = row.plain,
                                        extra = extras[msg.id],
                                        firstInGroup = row.first,
                                        lastInGroup = row.last,
                                        showStatus = row.showStatus,
                                        isSeen = row.isMe && receiverLastRead >= msg.timestamp,
                                        avatar = avatar,
                                        theme = theme,
                                        highlight = searchMode && matches.getOrNull(searchPos) == msg.id,
                                        myUid = currentUid,
                                        onReply = {
                                            editing = null
                                            replyTo = it
                                        },
                                        onLongPress = { actionTarget = it },
                                        onDoubleTap = { toggleReaction(msg.id, "❤️") },
                                        onReactionClick = { emoji -> toggleReaction(msg.id, emoji) },
                                        onQuoteClick = { id -> jumpTo(id) }
                                    )
                                }
                            }
                        }
                    }
                }

                // jump to the newest message
                val jumpButtonProgress by animateFloatAsState(
                    targetValue = if (atBottom) 0f else 1f,
                    animationSpec = tween(160),
                    label = "jumpButton"
                )
                if (jumpButtonProgress > 0.01f) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(14.dp)
                            .graphicsLayer {
                                alpha = jumpButtonProgress
                                scaleX = 0.6f + 0.4f * jumpButtonProgress
                                scaleY = 0.6f + 0.4f * jumpButtonProgress
                            },
                        contentAlignment = Alignment.TopEnd
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(if (isDark) Color(0xFF2C2C2E) else Color.White)
                                .border(0.5.dp, if (isDark) Color.White.copy(0.14f) else Color.Black.copy(0.08f), CircleShape)
                                .clickable {
                                    scope.launch {
                                        if (listState.firstVisibleItemIndex > 30) listState.scrollToItem(0)
                                        else listState.animateScrollToItem(0)
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = "Newest message",
                                tint = if (isDark) Color.White else Color.Black.copy(alpha = 0.75f)
                            )
                        }
                        if (unread > 0) {
                            Box(
                                modifier = Modifier
                                    .offset(x = 6.dp, y = (-6).dp)
                                    .defaultMinSize(minWidth = 18.dp, minHeight = 18.dp)
                                    .clip(CircleShape)
                                    .background(theme.accent)
                                    .padding(horizontal = 5.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (unread > 99) "99+" else unread.toString(),
                                    color = Color.White,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            // reply / edit preview + input
            val rt = replyTo
            val ed = editing
            val contextTitle: String? = when {
                ed != null -> "Edit message"
                rt != null -> if (rt.senderId == currentUid) "Replying to yourself" else "Replying to $receiverName"
                else -> null
            }
            val contextBody = when {
                ed != null -> msgPreview(ed, plainCache)
                rt != null -> msgPreview(rt, plainCache)
                else -> ""
            }
            ChatInputBar(
                text = input,
                onTextChange = { input = it },
                onSend = { sendText() },
                onCameraClick = { cameraLauncher.launch(null) },
                onGalleryClick = { galleryLauncher.launch("image/*") },
                accent = theme.accent,
                focusRequester = focusRequester,
                contextTitle = contextTitle,
                contextBody = contextBody,
                contextIsEdit = ed != null,
                onClearContext = {
                    if (editing != null) {
                        editing = null
                        input = ""
                    } else {
                        replyTo = null
                    }
                },
                modifier = Modifier
                    .navigationBarsPadding()
                    .padding(top = 4.dp, bottom = 8.dp)
            )
        }

        // ---- message menu ----
        actionTarget?.let { target ->
            val isMine = target.senderId == currentUid
            val isImg = target.message.startsWith("img:")
            val plain = if (isImg) "" else msgPlain(target, plainCache)
            MsgActionSheet(
                isDark = isDark,
                accent = theme.accent,
                myReaction = extras[target.id]?.reactions?.get(currentUid),
                isPinned = (extras[target.id]?.pinnedAt ?: 0L) > 0L,
                isMine = isMine,
                canCopy = !isImg,
                canEdit = isMine && !isImg && System.currentTimeMillis() - target.timestamp <= MSG_EDIT_WINDOW_MS,
                onDismiss = { actionTarget = null },
                onReact = {
                    toggleReaction(target.id, it)
                    actionTarget = null
                },
                onReply = {
                    editing = null
                    replyTo = target
                    actionTarget = null
                },
                onCopy = {
                    clipboardManager.setText(AnnotatedString(plain))
                    Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                    actionTarget = null
                },
                onPin = {
                    togglePin(target)
                    actionTarget = null
                },
                onEdit = {
                    replyTo = null
                    editing = target
                    input = plain
                    actionTarget = null
                },
                onHide = {
                    hideForMe(target.id)
                    actionTarget = null
                },
                onDelete = {
                    deleteTarget = target
                    actionTarget = null
                }
            )
        }

        deleteTarget?.let { target ->
            AlertDialog(
                onDismissRequest = { deleteTarget = null },
                title = { Text("Delete message?") },
                text = { Text("This removes the message for everyone in this chat.") },
                confirmButton = {
                    TextButton(onClick = {
                        deleteForEveryone(target)
                        deleteTarget = null
                    }) { Text("Delete", color = MsgRed) }
                },
                dismissButton = {
                    TextButton(onClick = { deleteTarget = null }) { Text("Cancel") }
                }
            )
        }

        if (showProfileSheet) {
            MsgProfileSheet(
                name = receiverName,
                avatar = avatar,
                status = receiverStatus,
                lastSeen = receiverLastSeen,
                isDark = isDark,
                themeIndex = themeIndex,
                onThemeSelected = {
                    themeIndex = it
                    prefs.edit().putInt("theme_$chatId", it).apply()
                },
                onSearch = {
                    showProfileSheet = false
                    searchMode = true
                },
                onDismiss = { showProfileSheet = false }
            )
        }
    }
}

// ------------------------------------------------------------------------------------
//  Top bar
// ------------------------------------------------------------------------------------

@Composable
internal fun MessageTopBar(
    receiverName: String,
    receiverImage: String,
    isTyping: Boolean = false,
    status: String = "",
    lastSeen: Long = 0L,
    onBack: () -> Unit,
    onCallClick: () -> Unit,
    onVideoClick: () -> Unit = {},
    onProfileClick: () -> Unit = {},
    avatar: MsgAvatar? = null,
    accent: Color = Color(0xFF66BB6A)
) {
    val isDark = isSystemInDarkTheme()
    val topBarColor = if (isDark) Color(0xFF1C1C1E) else Color(0xFFF5F5F7)
    val avatarData = avatar ?: rememberMsgAvatar(receiverImage)
    val isOnline = status == "Online"
    val iconTint = if (isDark) Color.White.copy(alpha = 0.85f) else Color.Black.copy(alpha = 0.7f)

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = topBarColor
    ) {
        Column {
            Row(
                modifier = Modifier
                    .statusBarsPadding()
                    .fillMaxWidth()
                    .height(64.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.arrow_left),
                        contentDescription = "Back",
                        tint = iconTint
                    )
                }

                // profile area: picture + name + status (tap = chat info)
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onProfileClick() }
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.size(44.dp)) {
                        MsgAvatarImage(
                            avatar = avatarData,
                            modifier = Modifier
                                .align(Alignment.Center)
                                .size(42.dp)
                                .clip(CircleShape)
                                .border(
                                    1.dp,
                                    if (isDark) Color.White.copy(0.2f) else Color.Black.copy(alpha = 0.05f),
                                    CircleShape
                                )
                        )
                        if (isOnline) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .size(13.dp)
                                    .clip(CircleShape)
                                    .background(topBarColor)
                                    .padding(2.dp)
                                    .clip(CircleShape)
                                    .background(MsgGreen)
                            )
                        }
                    }

                    Spacer(Modifier.width(10.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = receiverName,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = if (isDark) Color.White else Color.Black.copy(alpha = 0.78f)
                        )
                        val statusKey = when {
                            isTyping -> 0
                            isOnline -> 1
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
                                0 -> Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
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
                                    color = if (isDark) Color.White.copy(alpha = 0.6f) else Color.Black.copy(alpha = 0.5f),
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.height(16.dp)
                                )
                                else -> Spacer(Modifier.height(16.dp))
                            }
                        }
                    }
                }

                IconButton(onClick = onCallClick) {
                    Icon(
                        painter = painterResource(R.drawable.call),
                        contentDescription = "Call",
                        tint = iconTint,
                        modifier = Modifier.size(22.dp)
                    )
                }
                IconButton(onClick = onVideoClick) {
                    Icon(
                        painter = painterResource(R.drawable.video),
                        contentDescription = "Video Call",
                        tint = iconTint,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(if (isDark) Color.White.copy(alpha = 0.1f) else Color.Black.copy(alpha = 0.08f))
            )
        }
    }
}

@Composable
private fun OnlineStatus() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        OnlinePulseDot(MsgGreen)
        SoftHeading(
            text = "Online",
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = MsgGreen,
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

@Composable
private fun MsgSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    count: Int,
    position: Int,
    onOlder: () -> Unit,
    onNewer: () -> Unit,
    onClose: () -> Unit,
    accent: Color
) {
    val isDark = isSystemInDarkTheme()
    val barColor = if (isDark) Color(0xFF1C1C1E) else Color(0xFFF5F5F7)
    val textColor = if (isDark) Color.White else Color.Black
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    Surface(modifier = Modifier.fillMaxWidth(), color = barColor) {
        Column {
            Row(
                modifier = Modifier
                    .statusBarsPadding()
                    .fillMaxWidth()
                    .height(64.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close search", tint = textColor.copy(alpha = 0.75f))
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                        .clip(RoundedCornerShape(21.dp))
                        .background(if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.05f))
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = TextStyle(color = textColor, fontSize = 15.sp),
                        cursorBrush = SolidColor(accent),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focus),
                        decorationBox = { inner ->
                            Box(contentAlignment = Alignment.CenterStart) {
                                if (query.isEmpty()) {
                                    Text("Search in chat", color = textColor.copy(alpha = 0.4f), fontSize = 15.sp)
                                }
                                inner()
                            }
                        }
                    )
                }
                Text(
                    text = if (query.isBlank()) "" else if (count == 0) "0" else "${position + 1}/$count",
                    color = textColor.copy(alpha = 0.6f),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 6.dp)
                )
                IconButton(onClick = onOlder, enabled = count > 0) {
                    Icon(
                        Icons.Rounded.KeyboardArrowUp,
                        contentDescription = "Older match",
                        tint = textColor.copy(alpha = if (count > 0) 0.8f else 0.25f)
                    )
                }
                IconButton(onClick = onNewer, enabled = count > 0) {
                    Icon(
                        Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Newer match",
                        tint = textColor.copy(alpha = if (count > 0) 0.8f else 0.25f)
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(if (isDark) Color.White.copy(alpha = 0.1f) else Color.Black.copy(alpha = 0.08f))
            )
        }
    }
}

@Composable
private fun MsgPinnedBanner(
    text: String,
    index: Int,
    total: Int,
    accent: Color,
    isDark: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (isDark) Color(0xFF1C1C1E) else Color.White)
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(30.dp)
                .clip(CircleShape)
                .background(accent)
        )
        Spacer(Modifier.width(10.dp))
        Icon(
            imageVector = Icons.Rounded.PushPin,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Pinned message",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = accent
            )
            Text(
                text = text,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (isDark) Color.White.copy(alpha = 0.75f) else Color.Black.copy(alpha = 0.65f)
            )
        }
        if (total > 1) {
            Text(
                text = "${index + 1}/$total",
                fontSize = 11.sp,
                color = if (isDark) Color.White.copy(alpha = 0.5f) else Color.Black.copy(alpha = 0.4f)
            )
        }
    }
}

// ------------------------------------------------------------------------------------
//  Small row types
// ------------------------------------------------------------------------------------

@Composable
private fun MsgDateChip(label: String, isDark: Boolean) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (isDark) Color.White.copy(alpha = 0.7f) else Color.Black.copy(alpha = 0.5f),
            modifier = Modifier
                .clip(CircleShape)
                .background(if (isDark) Color.White.copy(alpha = 0.1f) else Color.Black.copy(alpha = 0.06f))
                .padding(horizontal = 12.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun MsgSystemChip(text: String, isDark: Boolean) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            fontSize = 11.sp,
            color = if (isDark) Color.White.copy(alpha = 0.65f) else Color.Black.copy(alpha = 0.55f),
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.05f))
                .padding(horizontal = 12.dp, vertical = 5.dp)
        )
    }
}

@Composable
private fun MsgTypingBubble(avatar: MsgAvatar, isDark: Boolean, theme: MsgTheme) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp),
        horizontalArrangement = Arrangement.Start,
        verticalAlignment = Alignment.Bottom
    ) {
        MsgAvatarImage(
            avatar = avatar,
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
        )
        Spacer(Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 5.dp, bottomEnd = 20.dp))
                .background(msgBubbleColor(theme.received, isDark))
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            val transition = rememberInfiniteTransition(label = "typingDots")
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                repeat(3) { i ->
                    val phase by transition.animateFloat(
                        initialValue = 0f,
                        targetValue = 1f,
                        animationSpec = infiniteRepeatable(
                            animation = tween(450, easing = FastOutSlowInEasing),
                            repeatMode = RepeatMode.Reverse,
                            initialStartOffset = StartOffset(i * 150)
                        ),
                        label = "dot$i"
                    )
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .graphicsLayer {
                                alpha = 0.35f + 0.65f * phase
                                translationY = -3.dp.toPx() * phase
                            }
                            .clip(CircleShape)
                            .background(if (isDark) Color.White else Color.Black.copy(alpha = 0.55f))
                    )
                }
            }
        }
    }
}

// ------------------------------------------------------------------------------------
//  Input bar
// ------------------------------------------------------------------------------------

@Composable
private fun ChatInputBar(
    text: String,
    onTextChange: (String) -> Unit,
    onSend: () -> Unit,
    onCameraClick: () -> Unit,
    onGalleryClick: () -> Unit,
    accent: Color,
    focusRequester: FocusRequester,
    modifier: Modifier = Modifier,
    contextTitle: String? = null,
    contextBody: String = "",
    contextIsEdit: Boolean = false,
    onClearContext: () -> Unit = {}
) {
    val isDark = isSystemInDarkTheme()
    val barBg = if (isDark) Color(0xFF1C1C1E) else Color.White
    val textColor = if (isDark) Color.White else Color.Black
    val shape = RoundedCornerShape(26.dp)

    // keep the last text while the banner animates out
    val shownTitle = remember { mutableStateOf("") }
    val shownBody = remember { mutableStateOf("") }
    if (contextTitle != null) {
        shownTitle.value = contextTitle
        shownBody.value = contextBody
    }

    Column(
        modifier = modifier
            .padding(horizontal = 10.dp)
            .fillMaxWidth()
            .clip(shape)
            .background(barBg)
            .border(0.5.dp, if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.08f), shape)
    ) {
        AnimatedVisibility(
            visible = contextTitle != null,
            enter = fadeIn(tween(150)) + expandVertically(tween(180)),
            exit = fadeOut(tween(120)) + shrinkVertically(tween(150))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 6.dp, top = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(32.dp)
                        .clip(CircleShape)
                        .background(accent)
                )
                Spacer(Modifier.width(10.dp))
                Icon(
                    imageVector = if (contextIsEdit) Icons.Rounded.Edit else Icons.AutoMirrored.Rounded.Reply,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = shownTitle.value,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = textColor.copy(alpha = 0.9f)
                    )
                    Text(
                        text = shownBody.value,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = textColor.copy(alpha = 0.6f)
                    )
                }
                IconButton(onClick = onClearContext, modifier = Modifier.size(36.dp)) {
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = "Cancel",
                        tint = textColor.copy(alpha = 0.7f),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 7.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(accent)
                    .clickable { onCameraClick() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(R.drawable.camera),
                    contentDescription = "Camera",
                    modifier = Modifier.size(21.dp),
                    tint = Color.White
                )
            }

            Spacer(Modifier.width(8.dp))

            BasicTextField(
                value = text,
                onValueChange = onTextChange,
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 9.dp)
                    .focusRequester(focusRequester),
                textStyle = TextStyle(color = textColor, fontSize = 15.sp),
                cursorBrush = SolidColor(accent),
                maxLines = 5,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (text.isEmpty()) {
                            Text(
                                text = "Message…",
                                color = textColor.copy(alpha = 0.4f),
                                fontSize = 15.sp
                            )
                        }
                        inner()
                    }
                }
            )

            IconButton(onClick = onGalleryClick, modifier = Modifier.size(40.dp)) {
                Icon(
                    painter = painterResource(R.drawable.image),
                    contentDescription = "Gallery",
                    tint = textColor.copy(alpha = 0.85f),
                    modifier = Modifier.size(23.dp)
                )
            }

            AnimatedVisibility(
                visible = text.isNotBlank(),
                enter = scaleIn(tween(140)) + fadeIn(tween(140)),
                exit = scaleOut(tween(100)) + fadeOut(tween(100))
            ) {
                Box(
                    modifier = Modifier
                        .padding(start = 4.dp)
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(if (isDark) Color.White else Color.Black)
                        .clickable { onSend() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(R.drawable.send),
                        contentDescription = "Send",
                        modifier = Modifier.size(21.dp),
                        tint = if (isDark) Color.Black else Color.White
                    )
                }
            }
        }
    }
}

/** Kept so older code that calls this name still works. */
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
    ChatInputBar(
        text = text,
        onTextChange = onTextChange,
        onSend = onSend,
        onCameraClick = onCameraClick,
        onGalleryClick = onGalleryClick,
        accent = Color(0xFF66BB6A),
        focusRequester = remember { FocusRequester() },
        modifier = modifier
    )
}

// ------------------------------------------------------------------------------------
//  Bubble
// ------------------------------------------------------------------------------------

@Composable
internal fun ChatBubble(
    msg: ChatMessage,
    isMe: Boolean,
    onImageClick: (String) -> Unit,
    animate: Boolean = false,
    plainText: String? = null,
    extra: MsgExtra? = null,
    firstInGroup: Boolean = true,
    lastInGroup: Boolean = true,
    showStatus: Boolean = false,
    isSeen: Boolean = false,
    avatar: MsgAvatar? = null,
    theme: MsgTheme = MsgThemes[0],
    highlight: Boolean = false,
    myUid: String = "",
    onReply: (ChatMessage) -> Unit = {},
    onLongPress: (ChatMessage) -> Unit = {},
    onDoubleTap: () -> Unit = {},
    onReactionClick: (String) -> Unit = {},
    onQuoteClick: (String) -> Unit = {}
) {
    val isDark = isSystemInDarkTheme()
    val haptic = LocalHapticFeedback.current
    val isImage = msg.message.startsWith("img:")
    val maxBubbleWidth = minOf(300f, LocalConfiguration.current.screenWidthDp * 0.78f).dp
    val plain = plainText ?: if (isImage) "" else EncryptionUtils.decrypt(msg.message)
    val emojiOnly = !isImage && msgIsEmojiOnly(plain)

    val bubbleColor = msgBubbleColor(if (isMe) theme.sent else theme.received, isDark)
    val textColor = if (isDark) Color.White else Color.Black.copy(alpha = 0.7f)
    val mutedColor = if (isDark) Color.White.copy(alpha = 0.5f) else Color.Black.copy(alpha = 0.4f)
    val big = 20.dp
    val small = 5.dp
    val bubbleShape = if (isMe) {
        RoundedCornerShape(topStart = big, topEnd = if (firstInGroup) big else small, bottomStart = big, bottomEnd = small)
    } else {
        RoundedCornerShape(topStart = if (firstInGroup) big else small, topEnd = big, bottomStart = small, bottomEnd = big)
    }

    // latest values for the long-living gesture blocks
    val msgState by rememberUpdatedState(msg)
    val onReplyState by rememberUpdatedState(onReply)
    val onLongPressState by rememberUpdatedState(onLongPress)
    val onDoubleTapState by rememberUpdatedState(onDoubleTap)
    val onImageClickState by rememberUpdatedState(onImageClick)

    // swipe right to reply
    var dragTarget by remember(msg.id) { mutableStateOf(0f) }
    var dragging by remember(msg.id) { mutableStateOf(false) }
    val dragX by animateFloatAsState(
        targetValue = dragTarget,
        animationSpec = if (dragging) snap<Float>() else spring<Float>(dampingRatio = 0.7f, stiffness = 500f),
        label = "swipeReply"
    )

    // pop-in for new messages only
    val enter = remember(msg.id) { Animatable(if (animate) 0f else 1f) }
    if (animate) {
        LaunchedEffect(msg.id) { enter.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = 420f)) }
    }

    val gestureModifier = Modifier.msgGestures(
        key = msg.id,
        onDoubleTap = { onDoubleTapState() },
        onLongPress = {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onLongPressState(msgState)
        }
    )
    // photos: single tap opens the picture right away (no double-tap wait), long press = menu
    val imageGestureModifier = Modifier.msgGestures(
        key = msg.id,
        onDoubleTap = null,
        onLongPress = {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onLongPressState(msgState)
        },
        onTap = { onImageClickState(msgState.message.substring(4)) }
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = if (firstInGroup) 8.dp else 2.dp),
        horizontalArrangement = if (isMe) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Bottom
    ) {
        if (!isMe) {
            if (lastInGroup && avatar != null) {
                MsgAvatarImage(
                    avatar = avatar,
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                )
            } else {
                Spacer(Modifier.width(30.dp))
            }
            Spacer(Modifier.width(8.dp))
        }

        Box(contentAlignment = Alignment.CenterStart) {
            // reply icon shown behind the bubble while swiping
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.Reply,
                contentDescription = null,
                tint = theme.accent,
                modifier = Modifier
                    .padding(start = 2.dp)
                    .size(22.dp)
                    .graphicsLayer {
                        val p = (dragX / 120f).coerceIn(0f, 1f)
                        alpha = p
                        scaleX = 0.6f + 0.4f * p
                        scaleY = 0.6f + 0.4f * p
                    }
            )

            Column(
                horizontalAlignment = if (isMe) Alignment.End else Alignment.Start,
                modifier = Modifier
                    .widthIn(max = maxBubbleWidth)
                    .graphicsLayer {
                        val e = enter.value
                        transformOrigin = TransformOrigin(if (isMe) 1f else 0f, 1f)
                        translationX = dragX * 0.55f
                        translationY = (1f - e) * 14.dp.toPx()
                        val s = 0.9f + 0.1f * e
                        scaleX = s
                        scaleY = s
                        alpha = e.coerceIn(0f, 1f)
                    }
                    .pointerInput(msg.id) {
                        val threshold = 56.dp.toPx()
                        var triggered = false
                        detectHorizontalDragGestures(
                            onDragStart = {
                                dragging = true
                                triggered = false
                            },
                            onDragEnd = {
                                dragging = false
                                dragTarget = 0f
                            },
                            onDragCancel = {
                                dragging = false
                                dragTarget = 0f
                            },
                            onHorizontalDrag = { change, amount ->
                                if (dragTarget > 0f || amount > 0f) {
                                    change.consume()
                                    dragTarget = (dragTarget + amount).coerceIn(0f, 160f)
                                    if (!triggered && dragTarget > threshold) {
                                        triggered = true
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onReplyState(msgState)
                                    }
                                }
                            }
                        )
                    }
            ) {
                val hasQuote = extra != null && extra.replyText.isNotBlank()

                if (isImage) {
                    if (hasQuote) {
                        MsgQuote(
                            sender = extra!!.replySender,
                            text = extra.replyText,
                            isDark = isDark,
                            accent = theme.accent,
                            modifier = Modifier.padding(bottom = 4.dp),
                            onClick = { onQuoteClick(extra.replyToId) }
                        )
                    }
                    MsgImageBubble(
                        msg = msg,
                        highlight = highlight,
                        accent = theme.accent,
                        modifier = imageGestureModifier
                    )
                } else if (emojiOnly) {
                    Text(
                        text = plain.trim(),
                        fontSize = 40.sp,
                        modifier = gestureModifier.padding(horizontal = 4.dp)
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .widthIn(max = maxBubbleWidth)
                            .clip(bubbleShape)
                            .background(bubbleColor)
                            .then(if (highlight) Modifier.border(2.dp, theme.accent, bubbleShape) else Modifier)
                            .then(gestureModifier)
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        if (hasQuote) {
                            MsgQuote(
                                sender = extra!!.replySender,
                                text = extra.replyText,
                                isDark = isDark,
                                accent = theme.accent,
                                modifier = Modifier.padding(bottom = 6.dp),
                                onClick = { onQuoteClick(extra.replyToId) }
                            )
                        }
                        // animate = true only for a message just sent / received. Old messages = plain text.
                        SoftHeading(
                            text = plain,
                            fontSize = 12.sp,
                            color = textColor,
                            fontFamily = FontFamily.Monospace,
                            wordSpacing = 0.57f,
                            stagger = 0.03f,
                            maxTotalStagger = 0.9f,
                            animate = animate
                        )
                    }
                }

                if (extra != null && extra.reactions.isNotEmpty()) {
                    MsgReactionChips(
                        reactions = extra.reactions,
                        myUid = myUid,
                        isDark = isDark,
                        accent = theme.accent,
                        onClick = onReactionClick
                    )
                }

                val edited = extra?.edited == true
                if (lastInGroup || edited) {
                    Row(
                        modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (lastInGroup) {
                            Text(
                                text = formatMessageTime(msg.timestamp),
                                fontSize = 10.sp,
                                color = mutedColor
                            )
                        }
                        if (edited) {
                            Text(text = "edited", fontSize = 10.sp, color = mutedColor)
                        }
                        if (isMe && showStatus) {
                            Icon(
                                imageVector = if (isSeen) Icons.Rounded.DoneAll else Icons.Rounded.Done,
                                contentDescription = null,
                                tint = if (isSeen) theme.accent else mutedColor,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = if (isSeen) "Seen" else "Sent",
                                fontSize = 10.sp,
                                color = if (isSeen) theme.accent else mutedColor
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MsgQuote(
    sender: String,
    text: String,
    isDark: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.06f))
            .clickable { onClick() }
            .padding(horizontal = 9.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(30.dp)
                .clip(CircleShape)
                .background(accent)
        )
        Spacer(Modifier.width(7.dp))
        Column {
            Text(
                text = sender,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = if (isDark) Color.White else Color.Black.copy(alpha = 0.7f)
            )
            Text(
                text = text,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (isDark) Color.White.copy(alpha = 0.75f) else Color.Black.copy(alpha = 0.65f)
            )
        }
    }
}

@Composable
private fun MsgImageBubble(
    msg: ChatMessage,
    highlight: Boolean,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(18.dp)
    var bmp by remember(msg.id) { mutableStateOf<Bitmap?>(MsgImageCache.get(msg.id)) }
    if (bmp == null) {
        LaunchedEffect(msg.id) {
            val decoded = withContext(Dispatchers.Default) {
                msgDecodeBubbleImage(msg.message.substring(4), 640)
            }
            if (decoded != null) {
                MsgImageCache.put(msg.id, decoded)
                bmp = decoded
            }
        }
    }
    val current = bmp
    val ratio = if (current != null) (current.width.toFloat() / current.height.toFloat()).coerceIn(0.6f, 1.6f) else 1f

    Box(
        modifier = modifier
            .width(220.dp)
            .aspectRatio(ratio)
            .clip(shape)
            .background(Color.Black.copy(alpha = 0.06f))
            .then(if (highlight) Modifier.border(2.dp, accent, shape) else Modifier)
    ) {
        if (current != null) {
            Image(
                bitmap = current.asImageBitmap(),
                contentDescription = "Image message",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        }
    }
}

@Composable
private fun MsgReactionChips(
    reactions: Map<String, String>,
    myUid: String,
    isDark: Boolean,
    accent: Color,
    onClick: (String) -> Unit
) {
    val grouped = remember(reactions) {
        reactions.values.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }
    }
    Row(
        modifier = Modifier.padding(top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        grouped.forEach { (emoji, count) ->
            val mine = reactions[myUid] == emoji
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (isDark) Color(0xFF2C2C2E) else Color.White)
                    .border(
                        if (mine) 1.5.dp else 0.5.dp,
                        if (mine) accent else if (isDark) Color.White.copy(alpha = 0.15f) else Color.Black.copy(alpha = 0.1f),
                        CircleShape
                    )
                    .clickable { onClick(emoji) }
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text = emoji, fontSize = 13.sp)
                if (count > 1) {
                    Spacer(Modifier.width(3.dp))
                    Text(
                        text = count.toString(),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isDark) Color.White.copy(alpha = 0.8f) else Color.Black.copy(alpha = 0.65f)
                    )
                }
            }
        }
    }
}

// ------------------------------------------------------------------------------------
//  Sheets
// ------------------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MsgActionSheet(
    isDark: Boolean,
    accent: Color,
    myReaction: String?,
    isPinned: Boolean,
    isMine: Boolean,
    canCopy: Boolean,
    canEdit: Boolean,
    onDismiss: () -> Unit,
    onReact: (String) -> Unit,
    onReply: () -> Unit,
    onCopy: () -> Unit,
    onPin: () -> Unit,
    onEdit: () -> Unit,
    onHide: () -> Unit,
    onDelete: () -> Unit
) {
    val textColor = if (isDark) Color.White else Color.Black
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = if (isDark) Color(0xFF1C1C1E) else Color.White
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                MsgQuickReactions.forEach { emoji ->
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(
                                if (myReaction == emoji) accent.copy(alpha = 0.25f)
                                else if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.05f)
                            )
                            .clickable { onReact(emoji) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(text = emoji, fontSize = 24.sp)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            MsgActionRow(Icons.AutoMirrored.Rounded.Reply, "Reply", textColor, onReply)
            if (canCopy) MsgActionRow(Icons.Rounded.ContentCopy, "Copy", textColor, onCopy)
            MsgActionRow(Icons.Rounded.PushPin, if (isPinned) "Unpin" else "Pin", textColor, onPin)
            if (canEdit) MsgActionRow(Icons.Rounded.Edit, "Edit", textColor, onEdit)
            MsgActionRow(Icons.Rounded.VisibilityOff, "Hide for me", textColor, onHide)
            if (isMine) MsgActionRow(Icons.Rounded.DeleteOutline, "Delete for everyone", MsgRed, onDelete)
            Spacer(Modifier.height(18.dp))
        }
    }
}

@Composable
private fun MsgActionRow(icon: ImageVector, label: String, tint: Color, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Text(text = label, color = tint, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MsgProfileSheet(
    name: String,
    avatar: MsgAvatar,
    status: String,
    lastSeen: Long,
    isDark: Boolean,
    themeIndex: Int,
    onThemeSelected: (Int) -> Unit,
    onSearch: () -> Unit,
    onDismiss: () -> Unit
) {
    val textColor = if (isDark) Color.White else Color.Black
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = if (isDark) Color(0xFF1C1C1E) else Color.White
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            MsgAvatarImage(
                avatar = avatar,
                modifier = Modifier
                    .size(88.dp)
                    .clip(CircleShape)
            )
            Spacer(Modifier.height(12.dp))
            Text(text = name, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = textColor)
            Spacer(Modifier.height(2.dp))
            Text(
                text = when {
                    status == "Online" -> "Online"
                    lastSeen > 0 -> "Last seen ${formatLastSeen(lastSeen)}"
                    else -> "Offline"
                },
                fontSize = 13.sp,
                color = if (status == "Online") MsgGreen else textColor.copy(alpha = 0.55f)
            )
            Spacer(Modifier.height(16.dp))

            MsgActionRow(Icons.Rounded.Search, "Search in chat", textColor, onSearch)

            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Palette,
                    contentDescription = null,
                    tint = textColor,
                    modifier = Modifier
                        .padding(start = 12.dp)
                        .size(22.dp)
                )
                Spacer(Modifier.width(16.dp))
                Text(text = "Chat theme", color = textColor, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                MsgThemes.forEachIndexed { i, t ->
                    val selected = i == themeIndex
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .border(if (selected) 2.5.dp else 0.5.dp, if (selected) t.accent else textColor.copy(alpha = 0.15f), CircleShape)
                            .padding(4.dp)
                            .clip(CircleShape)
                            .clickable { onThemeSelected(i) }
                    ) {
                        Row(modifier = Modifier.fillMaxSize()) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .background(t.sent)
                            )
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .background(t.received)
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = MsgThemes[themeIndex].name,
                fontSize = 12.sp,
                color = textColor.copy(alpha = 0.5f)
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

fun formatMessageTime(timestamp: Long): String =
    java.text.DateFormat
        .getTimeInstance(java.text.DateFormat.SHORT, java.util.Locale.getDefault())
        .format(java.util.Date(timestamp))
