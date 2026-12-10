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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EmojiEmotions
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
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
import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.echo.loomi.ui.theme.InterFontFamily
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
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
              MsgFontScope {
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
}

// =====================================================================================
//  APP FONT  (one font for the whole chat: Inter from Type.kt, never the system font)
// =====================================================================================

private fun Typography.msgWithFont(f: FontFamily): Typography = copy(
    displayLarge = displayLarge.copy(fontFamily = f),
    displayMedium = displayMedium.copy(fontFamily = f),
    displaySmall = displaySmall.copy(fontFamily = f),
    headlineLarge = headlineLarge.copy(fontFamily = f),
    headlineMedium = headlineMedium.copy(fontFamily = f),
    headlineSmall = headlineSmall.copy(fontFamily = f),
    titleLarge = titleLarge.copy(fontFamily = f),
    titleMedium = titleMedium.copy(fontFamily = f),
    titleSmall = titleSmall.copy(fontFamily = f),
    bodyLarge = bodyLarge.copy(fontFamily = f),
    bodyMedium = bodyMedium.copy(fontFamily = f),
    bodySmall = bodySmall.copy(fontFamily = f),
    labelLarge = labelLarge.copy(fontFamily = f),
    labelMedium = labelMedium.copy(fontFamily = f),
    labelSmall = labelSmall.copy(fontFamily = f)
)

/** Every Text / dialog / sheet inside uses the app font. */
@Composable
private fun MsgFontScope(content: @Composable () -> Unit) {
    val base = MaterialTheme.typography
    val typo = remember(base) { base.msgWithFont(InterFontFamily) }
    MaterialTheme(
        colorScheme = MaterialTheme.colorScheme,
        shapes = MaterialTheme.shapes,
        typography = typo
    ) {
        ProvideTextStyle(TextStyle(fontFamily = InterFontFamily), content)
    }
}

// =====================================================================================
//  LOCAL MESSAGE STORE
//  Every message is saved on THIS phone (SQLite). The cloud copy is deleted after 24 hours,
//  the phone copy stays. Photos are stored as files (a database row can't hold a big photo).
// =====================================================================================

private const val MSG_MEDIA_MARK = "img:@file"

internal class MsgLocalStore private constructor(ctx: Context) :
    SQLiteOpenHelper(ctx.applicationContext, "loomi_chat_local.db", null, 1) {

    private val io = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val mediaDir = File(ctx.applicationContext.filesDir, "chat_media").apply { mkdirs() }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS messages(" +
                    "chat_id TEXT NOT NULL, id TEXT NOT NULL, sender TEXT, receiver TEXT, " +
                    "message TEXT, ts INTEGER, PRIMARY KEY(chat_id, id))"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_messages_chat_ts ON messages(chat_id, ts)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS extras(" +
                    "chat_id TEXT NOT NULL, id TEXT NOT NULL, json TEXT, PRIMARY KEY(chat_id, id))"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    private fun mediaFile(chatId: String, id: String): File =
        File(File(mediaDir, chatId).apply { mkdirs() }, id)

    // ---- messages ----

    fun upsert(chatId: String, m: ChatMessage) {
        try {
            var body = m.message
            if (body.startsWith("img:")) {
                mediaFile(chatId, m.id).writeText(body.substring(4))
                body = MSG_MEDIA_MARK
            }
            val cv = ContentValues().apply {
                put("chat_id", chatId)
                put("id", m.id)
                put("sender", m.senderId)
                put("receiver", m.receiverId)
                put("message", body)
                put("ts", m.timestamp)
            }
            writableDatabase.insertWithOnConflict("messages", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        } catch (_: Throwable) {
        }
    }

    /** Saves in the background. [onDone] runs after the message is safely on the phone. */
    fun upsertAsync(chatId: String, m: ChatMessage, onDone: (() -> Unit)? = null) {
        io.execute {
            upsert(chatId, m)
            onDone?.invoke()
        }
    }

    fun deleteAsync(chatId: String, id: String) {
        io.execute {
            try {
                writableDatabase.delete("messages", "chat_id=? AND id=?", arrayOf(chatId, id))
                mediaFile(chatId, id).delete()
            } catch (_: Throwable) {
            }
        }
    }

    private fun readMessages(chatId: String, sql: String, args: Array<String>): List<ChatMessage> {
        val out = ArrayList<ChatMessage>()
        try {
            readableDatabase.rawQuery(sql, args).use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0)
                    var body = c.getString(3) ?: ""
                    if (body == MSG_MEDIA_MARK) {
                        val f = mediaFile(chatId, id)
                        if (!f.exists()) continue
                        body = "img:" + f.readText()
                    }
                    out.add(
                        ChatMessage(
                            id = id,
                            senderId = c.getString(1) ?: "",
                            receiverId = c.getString(2) ?: "",
                            message = body,
                            timestamp = c.getLong(4)
                        )
                    )
                }
            }
        } catch (_: Throwable) {
        }
        return out
    }

    /** Newest [limit] messages of a chat, oldest first. */
    fun loadNewest(chatId: String, limit: Int): List<ChatMessage> =
        readMessages(
            chatId,
            "SELECT id, sender, receiver, message, ts FROM messages WHERE chat_id=? ORDER BY ts DESC LIMIT ?",
            arrayOf(chatId, limit.toString())
        ).reversed()

    /** [limit] messages older than [beforeTs], oldest first. */
    fun loadOlder(chatId: String, beforeTs: Long, limit: Int): List<ChatMessage> =
        readMessages(
            chatId,
            "SELECT id, sender, receiver, message, ts FROM messages WHERE chat_id=? AND ts<? ORDER BY ts DESC LIMIT ?",
            arrayOf(chatId, beforeTs.toString(), limit.toString())
        ).reversed()

    // ---- replies / reactions / edited flag ----

    fun upsertExtraAsync(chatId: String, id: String, e: MsgExtra) {
        io.execute {
            try {
                val o = org.json.JSONObject()
                o.put("replyToId", e.replyToId)
                o.put("replyText", e.replyText)
                o.put("replySender", e.replySender)
                o.put("edited", e.edited)
                o.put("pinnedAt", e.pinnedAt)
                val r = org.json.JSONObject()
                e.reactions.forEach { (k, v) -> r.put(k, v) }
                o.put("reactions", r)
                val cv = ContentValues().apply {
                    put("chat_id", chatId)
                    put("id", id)
                    put("json", o.toString())
                }
                writableDatabase.insertWithOnConflict("extras", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            } catch (_: Throwable) {
            }
        }
    }

    fun deleteExtraAsync(chatId: String, id: String) {
        io.execute {
            try {
                writableDatabase.delete("extras", "chat_id=? AND id=?", arrayOf(chatId, id))
            } catch (_: Throwable) {
            }
        }
    }

    fun loadExtras(chatId: String): Map<String, MsgExtra> {
        val out = HashMap<String, MsgExtra>()
        try {
            readableDatabase.rawQuery("SELECT id, json FROM extras WHERE chat_id=?", arrayOf(chatId)).use { c ->
                while (c.moveToNext()) {
                    try {
                        val o = org.json.JSONObject(c.getString(1) ?: continue)
                        val reacts = HashMap<String, String>()
                        val r = o.optJSONObject("reactions")
                        if (r != null) {
                            val keys = r.keys()
                            while (keys.hasNext()) {
                                val k = keys.next()
                                reacts[k] = r.optString(k)
                            }
                        }
                        out[c.getString(0)] = MsgExtra(
                            replyToId = o.optString("replyToId"),
                            replyText = o.optString("replyText"),
                            replySender = o.optString("replySender"),
                            reactions = reacts,
                            edited = o.optBoolean("edited"),
                            pinnedAt = o.optLong("pinnedAt")
                        )
                    } catch (_: Throwable) {
                    }
                }
            }
        } catch (_: Throwable) {
        }
        return out
    }

    companion object {
        @Volatile
        private var instance: MsgLocalStore? = null

        fun get(context: Context): MsgLocalStore =
            instance ?: synchronized(this) {
                instance ?: MsgLocalStore(context.applicationContext).also { instance = it }
            }
    }
}

private suspend fun Query.msgAwait(): DataSnapshot? = suspendCancellableCoroutine { cont ->
    val l = object : ValueEventListener {
        override fun onDataChange(snapshot: DataSnapshot) {
            if (cont.isActive) cont.resume(snapshot)
        }

        override fun onCancelled(error: DatabaseError) {
            if (cont.isActive) cont.resume(null)
        }
    }
    addListenerForSingleValueEvent(l)
    cont.invokeOnCancellation { removeEventListener(l) }
}

/**
 * Cloud auto-delete: every message older than 24 hours is first saved on this phone,
 * then removed from the cloud (together with its reply / reaction data).
 * Push ids are in time order, so the oldest messages come first and no database index is needed.
 */
private suspend fun msgPurgeExpiredFromCloud(
    database: DatabaseReference,
    chatId: String,
    store: MsgLocalStore
) {
    val chatRef = database.child("chats").child(chatId)
    repeat(20) {
        val snap = chatRef.orderByKey().limitToFirst(50).msgAwait() ?: return
        val cutoff = System.currentTimeMillis() - MSG_CLOUD_TTL_MS
        val expired = ArrayList<ChatMessage>()
        var foundLive = false
        for (child in snap.children) {
            if (child.key == "messageExtras") continue
            val m = child.getValue(ChatMessage::class.java) ?: continue
            if (m.id.isBlank()) continue
            if (m.timestamp in 1L until cutoff) expired.add(m) else foundLive = true
        }
        if (expired.isEmpty()) return
        withContext(Dispatchers.IO) { expired.forEach { store.upsert(chatId, it) } }   // saved on the phone first
        for (m in expired) {
            chatRef.child(m.id).removeValue()
            chatRef.child("messageExtras").child(m.id).removeValue()
        }
        if (foundLive) return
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
private const val MSG_CLOUD_TTL_MS = 24 * 3600 * 1000L   // cloud copy lives 24 hours, the phone copy stays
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

/**
 * Chat themes (Material 3 style colours, Instagram style bubbles).
 * The chosen theme is saved in the chat, so when ONE person changes it, the OTHER person gets it too.
 */
@Immutable
internal class MsgTheme(
    val id: String,
    val name: String,
    val accent: Color,          // buttons, highlights
    val sent: Color,            // your bubbles (solid colour, white text)
    val tint: Color,            // soft colour for the input bar
    val background: Color,      // wallpaper top
    val background2: Color,     // wallpaper bottom
    val onSent: Color = Color.White,
    val hearts: Boolean = false,
    val dynamic: Boolean = false
)

private fun msgMix(a: Color, b: Color, t: Float): Color = Color(
    red = a.red + (b.red - a.red) * t,
    green = a.green + (b.green - a.green) * t,
    blue = a.blue + (b.blue - a.blue) * t,
    alpha = 1f
)

private val MsgGoogleBlue = Color(0xFF4285F4)
private val MsgGoogleRed = Color(0xFFEA4335)
private val MsgGoogleYellow = Color(0xFFFBBC04)
private val MsgGoogleGreen = Color(0xFF34A853)

/**
 * One theme = 3 soft colours made from a Google colour:
 *   50% colour  (your bubble, buttons)   -> accent / sent
 *   light tint  (input bar, chips)       -> tint
 *   very light  (chat wallpaper)         -> background
 * Only light colours, text on them is dark.
 */
private fun msgGoogleTheme(id: String, name: String, base: Color, hearts: Boolean = false): MsgTheme {
    val half = msgMix(base, Color.White, 0.5f)
    return MsgTheme(
        id = id,
        name = name,
        accent = half,
        sent = half,
        tint = msgMix(base, Color.White, 0.78f),
        background = msgMix(base, Color.White, 0.94f),
        background2 = msgMix(base, Color.White, 0.87f),
        onSent = Color(0xFF1B1B1F),
        hearts = hearts
    )
}

// the ids are kept from the old themes, so chats that already saved a theme still open fine
private val MsgStaticThemes = listOf(
    msgGoogleTheme("loomi", "Blue", MsgGoogleBlue),
    msgGoogleTheme("sky", "Green", MsgGoogleGreen),
    msgGoogleTheme("love", "Red", MsgGoogleRed, hearts = true),
    msgGoogleTheme("sunset", "Yellow", MsgGoogleYellow),
    msgGoogleTheme("lavender", "Aqua", msgMix(MsgGoogleBlue, MsgGoogleGreen, 0.5f)),
    msgGoogleTheme("mint", "Peach", msgMix(MsgGoogleRed, MsgGoogleYellow, 0.5f))
)

@Composable
private fun rememberMsgThemes(): List<MsgTheme> = MsgStaticThemes

/** Every colour the chat screen needs for the chosen theme + light / dark mode. */
@Immutable
internal class MsgPalette(
    val accent: Color,
    val accentDeep: Color,     // darker accent for small text / icons on light surfaces
    val sent: Color,          // your bubble
    val onSent: Color,        // text on your bubble
    val received: Color,      // their bubble (soft, see-through)
    val onBubble: Color,      // text on their bubble
    val background: Color,    // wallpaper top
    val background2: Color,   // wallpaper bottom
    val bar: Color,           // input bar, small chips
    val surface: Color,       // menus and sheets
    val onBar: Color,
    val muted: Color,
    val hairline: Color,
    val card: Color,          // light card on the bar (reply preview, search field)
    val hearts: Boolean,
    val isDark: Boolean
)

private fun msgPalette(theme: MsgTheme, isDark: Boolean): MsgPalette {
    val textDark = Color(0xFF1B1B1F)
    if (!isDark) {
        return MsgPalette(
            accent = theme.accent,
            accentDeep = msgMix(theme.accent, Color.Black, 0.45f),
            sent = theme.sent,
            onSent = theme.onSent,
            received = Color.White.copy(alpha = 0.85f),
            onBubble = textDark,
            background = theme.background,
            background2 = theme.background2,
            bar = theme.tint.copy(alpha = 0.85f),
            surface = Color.White.copy(alpha = 0.96f),
            onBar = Color(0xFF1C1B1F),
            muted = Color.Black.copy(alpha = 0.45f),
            hairline = Color.Black.copy(alpha = 0.08f),
            card = Color.White.copy(alpha = 0.6f),
            hearts = theme.hearts,
            isDark = false
        )
    }
    // dark phone mode: the screen is dark, but the bubbles stay LIGHT (50% colour, dark text)
    val darkBase = Color(0xFF0B0B0D)
    return MsgPalette(
        accent = theme.accent,
        accentDeep = theme.accent,
        sent = theme.sent,
        onSent = theme.onSent,
        received = Color(0xFFE6E8EB),
        onBubble = textDark,
        background = theme.accent.copy(alpha = 0.07f).compositeOver(darkBase),
        background2 = theme.accent.copy(alpha = 0.14f).compositeOver(darkBase),
        bar = theme.accent.copy(alpha = 0.18f).compositeOver(Color(0xFF161618)),
        surface = Color(0xFF242427),
        onBar = Color.White,
        muted = Color.White.copy(alpha = 0.55f),
        hairline = Color.White.copy(alpha = 0.12f),
        card = Color.White.copy(alpha = 0.08f),
        hearts = theme.hearts,
        isDark = true
    )
}

private fun msgHeartPath(cx: Float, cy: Float, w: Float): Path {
    val h = w * 0.92f
    val x0 = cx - w / 2f
    val y0 = cy - h / 2f
    fun px(v: Float) = x0 + v * w
    fun py(v: Float) = y0 + v * h
    return Path().apply {
        moveTo(px(0.5f), py(1f))
        cubicTo(px(0.18f), py(0.78f), px(0f), py(0.58f), px(0f), py(0.33f))
        cubicTo(px(0f), py(0.12f), px(0.14f), py(0f), px(0.27f), py(0f))
        cubicTo(px(0.40f), py(0f), px(0.5f), py(0.10f), px(0.5f), py(0.28f))
        cubicTo(px(0.5f), py(0.10f), px(0.60f), py(0f), px(0.73f), py(0f))
        cubicTo(px(0.86f), py(0f), px(1f), py(0.12f), px(1f), py(0.33f))
        cubicTo(px(1f), py(0.58f), px(0.82f), py(0.78f), px(0.5f), py(1f))
        close()
    }
}

/** Chat wallpaper: soft gradient, plus big see-through hearts for the Love theme. */
private fun Modifier.msgWallpaper(p: MsgPalette): Modifier = this.drawWithCache {
    val brush = Brush.verticalGradient(listOf(p.background, p.background2))
    val hearts = ArrayList<Path>()
    if (p.hearts) {
        val w = size.width
        val h = size.height
        hearts.add(msgHeartPath(w * 0.20f, h * 0.20f, w * 0.62f))
        hearts.add(msgHeartPath(w * 0.88f, h * 0.14f, w * 0.38f))
        hearts.add(msgHeartPath(w * 0.08f, h * 0.52f, w * 0.50f))
        hearts.add(msgHeartPath(w * 0.92f, h * 0.56f, w * 0.55f))
        hearts.add(msgHeartPath(w * 0.30f, h * 0.88f, w * 0.60f))
        hearts.add(msgHeartPath(w * 0.78f, h * 0.92f, w * 0.34f))
    }
    val fill = Color.White.copy(alpha = if (p.isDark) 0.05f else 0.26f)
    val edge = Color.White.copy(alpha = if (p.isDark) 0.10f else 0.50f)
    val strokeWidth = 2.dp.toPx()
    onDrawBehind {
        drawRect(brush)
        for (path in hearts) {
            drawPath(path, fill)
            drawPath(path, edge, style = Stroke(width = strokeWidth))
        }
    }
}

private class MsgBoundsHolder {
    var rect: Rect = Rect.Zero
}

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
    // Messages live on this phone (SQLite). The cloud copy is deleted after 24 hours, the phone copy stays.
    val localStore = remember { MsgLocalStore.get(context) }
    val localExtras = remember(chatId) { HashMap<String, MsgExtra>() }
    val messagesList = remember { mutableStateListOf<ChatMessage>() }
    var localLoaded by remember { mutableStateOf(false) }
    var localHasMore by remember { mutableStateOf(true) }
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
    var actionBounds by remember { mutableStateOf(Rect.Zero) }
    var deleteTarget by remember { mutableStateOf<ChatMessage?>(null) }
    var showThemeSheet by remember { mutableStateOf(false) }
    var searchMode by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var searchPos by remember { mutableStateOf(0) }
    var unread by remember { mutableStateOf(0) }
    // chat theme: saved in the chat, so both people see the same one
    var themeId by remember { mutableStateOf(prefs.getString("themeid_$chatId", "loomi") ?: "loomi") }
    var isResumed by remember { mutableStateOf(true) }
    var userExists by remember { mutableStateOf(false) }
    var typingSent by remember { mutableStateOf(false) }

    val tappedMessage = remember { mutableStateOf<ChatMessage?>(null) }
    LaunchedEffect(tappedMessage.value) {
        if (tappedMessage.value != null) {
            delay(3000L)
            tappedMessage.value = null
        }
    }

    val listState = rememberLazyListState()
    val focusRequester = remember { FocusRequester() }
    val plainCache = remember { HashMap<String, String>() }
    val knownIds = remember { HashSet<String>() }
    val pendingAnimIds = remember { HashSet<String>() }

    val themes = rememberMsgThemes()
    val theme = themes.firstOrNull { it.id == themeId } ?: themes[0]
    val palette = remember(theme, isDark) { msgPalette(theme, isDark) }
    val avatar = rememberMsgAvatar(receiverImage)

    // ---- load what is saved on this phone, so old chats are always here (even offline) ----
    LaunchedEffect(chatId) {
        prefs.edit().remove("loomi_cache_$chatId").apply()   // old 24h cache, replaced by the phone database
        val savedMessages = withContext(Dispatchers.IO) { localStore.loadNewest(chatId, MSG_PAGE_SIZE * 2) }
        val savedExtras = withContext(Dispatchers.IO) { localStore.loadExtras(chatId) }
        savedMessages.forEach { knownIds.add(it.id) }
        val have = messagesList.map { it.id }.toHashSet()
        val merged = (messagesList.toList() + savedMessages.filter { it.id !in have }).sortedBy { it.timestamp }
        messagesList.clear()
        messagesList.addAll(merged)
        localExtras.putAll(savedExtras)
        val m = HashMap<String, MsgExtra>(localExtras)
        m.putAll(extras)
        extras = m
        localLoaded = true
    }

    // ---- cloud auto-delete: messages older than 24 hours are saved here, then removed from the cloud ----
    LaunchedEffect(chatId) {
        delay(3000)          // let the listeners deliver first
        while (true) {
            try {
                msgPurgeExpiredFromCloud(database, chatId, localStore)
            } catch (_: Exception) {
            }
            delay(15 * 60 * 1000L)
        }
    }

    val rows by remember {
        derivedStateOf { msgBuildRows(messagesList.toList(), hiddenIds.toSet(), currentUid, plainCache) }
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

    // ---- chat theme: when the other person changes it, it changes here too ----
    DisposableEffect(chatId) {
        val off = database.child("chats").child(chatId).child("messageExtras").child("__theme").listen { snap ->
            val remote = snap.getValue(String::class.java)
            if (!remote.isNullOrBlank() && remote != themeId) {
                themeId = remote
                prefs.edit().putString("themeid_$chatId", remote).apply()
            }
        }
        onDispose { off() }
    }

    // ---- reply / reaction / edit data ----
    DisposableEffect(chatId) {
        val off = database.child("chats").child(chatId).child("messageExtras").listen { snap ->
            val map = HashMap<String, MsgExtra>()
            for (child in snap.children) {
                val key = child.key ?: continue
                if (key == "__theme") continue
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
            // keep reply / reaction data on the phone, also after the cloud copy is auto-deleted
            val now = System.currentTimeMillis()
            for ((key, value) in map) {
                if (localExtras[key] != value) {
                    localExtras[key] = value
                    localStore.upsertExtraAsync(chatId, key, value)
                }
            }
            for (key in localExtras.keys.toList()) {
                if (key in map) continue
                val ts = messagesList.firstOrNull { it.id == key }?.timestamp
                // recent message without extras in the cloud = they were removed for everyone
                if (ts != null && now - ts < MSG_CLOUD_TTL_MS) {
                    localExtras.remove(key)
                    localStore.deleteExtraAsync(chatId, key)
                }
            }
            extras = HashMap(localExtras)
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
                // keep a copy on this phone; the cloud copy is deleted after 24 hours
                val expired = System.currentTimeMillis() - msg.timestamp > MSG_CLOUD_TTL_MS
                localStore.upsertAsync(chatId, msg) {
                    if (expired) {
                        val chatRef = database.child("chats").child(chatId)
                        chatRef.child(msg.id).removeValue()
                        chatRef.child("messageExtras").child(msg.id).removeValue()
                    }
                }
            }

            override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) {
                if (snapshot.key == "messageExtras") return
                val msg = snapshot.getValue(ChatMessage::class.java) ?: return
                val idx = messagesList.indexOfFirst { it.id == msg.id }
                if (idx >= 0 && messagesList[idx] != msg) messagesList[idx] = msg
                localStore.upsertAsync(chatId, msg)
            }

            override fun onChildRemoved(snapshot: DataSnapshot) {
                val key = snapshot.key ?: return
                val removed = snapshot.getValue(ChatMessage::class.java)
                // removed after 24 hours = the cloud auto-delete -> the message stays on this phone
                if (removed != null && System.currentTimeMillis() - removed.timestamp >= MSG_CLOUD_TTL_MS - 60_000L) return
                // otherwise somebody used "Delete for everyone"
                messagesList.removeAll { it.id == key }
                localStore.deleteAsync(chatId, key)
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
        database.child("users").child(currentUid).get().addOnSuccessListener { userExists = it.exists() }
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
            if (total > 0 && lastVisible >= total - 4 && loaded && !loadingMore) {
                if (hasMore) {
                    loadingMore = true
                    limit += MSG_PAGE_SIZE
                } else if (localHasMore) {
                    // the cloud has no more (auto-deleted after 24h) -> read older messages from the phone
                    loadingMore = true
                    val oldest = messagesList.firstOrNull()?.timestamp ?: Long.MAX_VALUE
                    val older = withContext(Dispatchers.IO) { localStore.loadOlder(chatId, oldest, MSG_PAGE_SIZE) }
                    val have = messagesList.map { it.id }.toHashSet()
                    val fresh = older.filter { it.id !in have }
                    fresh.forEach { knownIds.add(it.id) }
                    if (fresh.isNotEmpty()) messagesList.addAll(0, fresh)
                    if (older.size < MSG_PAGE_SIZE) localHasMore = false
                    loadingMore = false
                }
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

    fun hideForMe(id: String) {
        hiddenIds.add(id)
        prefs.edit().putStringSet("hidden_$chatId", hiddenIds.toSet()).apply()
    }

    fun deleteForEveryone(msg: ChatMessage) {
        database.child("chats").child(chatId).child(msg.id).removeValue()
        database.child("chats").child(chatId).child("messageExtras").child(msg.id).removeValue()
        messagesList.removeAll { it.id == msg.id }
        localStore.deleteAsync(chatId, msg.id)
        localExtras.remove(msg.id)
        localStore.deleteExtraAsync(chatId, msg.id)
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
    BackHandler(enabled = actionTarget != null) { actionTarget = null }

    // ---- UI ----
    Box(
        modifier = Modifier
            .fillMaxSize()
            .msgWallpaper(palette)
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
                    palette = palette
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
                    onProfileClick = { showThemeSheet = true },
                    onSearchClick = { searchMode = true },
                    avatar = avatar,
                    palette = palette
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                if (loaded && localLoaded && messagesList.isEmpty() && !isReceiverTyping) {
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
                            color = palette.muted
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
                                MsgTypingBubble(avatar = avatar, palette = palette)
                            }
                        }
                        items(
                            items = rows,
                            key = { it.key },
                            contentType = { msgRowType(it) }
                        ) { row ->
                            when (row) {
                                is MsgDateRow -> MsgDateChip(row.label, palette)
                                is MsgSystemRow -> MsgSystemChip(row.text, palette)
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
                                        palette = palette,
                                        highlight = searchMode && matches.getOrNull(searchPos) == msg.id,
                                        myUid = currentUid,
                                        onReply = {
                                            editing = null
                                            replyTo = it
                                        },
                                        onLongPress = { m, r ->
                                            actionTarget = m
                                            actionBounds = r
                                        },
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
                                .background(palette.surface)
                                .border(0.5.dp, palette.hairline, CircleShape)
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
                                tint = palette.onBar
                            )
                        }
                        if (unread > 0) {
                            Box(
                                modifier = Modifier
                                    .offset(x = 6.dp, y = (-6).dp)
                                    .defaultMinSize(minWidth = 18.dp, minHeight = 18.dp)
                                    .clip(CircleShape)
                                    .background(palette.accent)
                                    .padding(horizontal = 5.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (unread > 99) "99+" else unread.toString(),
                                    color = palette.onSent,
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
                palette = palette,
                focusRequester = focusRequester,
                onEmojiPicked = { input += it },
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

        // ---- message menu: overlay like Instagram (reactions on top, small menu below) ----
        actionTarget?.let { target ->
            val isMine = target.senderId == currentUid
            val isImg = target.message.startsWith("img:")
            val plain = if (isImg) "" else msgPlain(target, plainCache)
            MsgActionOverlay(
                palette = palette,
                bounds = actionBounds,
                isMine = isMine,
                timeText = formatMessageTime(target.timestamp),
                myReaction = extras[target.id]?.reactions?.get(currentUid),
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
                onEdit = {
                    replyTo = null
                    editing = target
                    input = plain
                    actionTarget = null
                },
                onCopy = {
                    clipboardManager.setText(AnnotatedString(plain))
                    Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                    actionTarget = null
                },
                onDelete = {
                    // your own message: choose (everyone / only you). Their message: only you.
                    if (isMine) deleteTarget = target else hideForMe(target.id)
                    actionTarget = null
                }
            )
        }

        deleteTarget?.let { target ->
            AlertDialog(
                onDismissRequest = { deleteTarget = null },
                title = { Text("Delete message?") },
                text = {
                    Column {
                        TextButton(onClick = {
                            deleteForEveryone(target)
                            deleteTarget = null
                        }) { Text("Delete for everyone", color = MsgRed) }
                        TextButton(onClick = {
                            hideForMe(target.id)
                            deleteTarget = null
                        }) { Text("Delete for you") }
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = { deleteTarget = null }) { Text("Cancel") }
                }
            )
        }

        if (showThemeSheet) {
            MsgThemeSheet(
                themes = themes,
                selectedId = theme.id,
                palette = palette,
                onSelect = { id ->
                    themeId = id
                    prefs.edit().putString("themeid_$chatId", id).apply()
                    // saved in the chat: the other person's screen changes too
                    database.child("chats").child(chatId).child("messageExtras").child("__theme").setValue(id)
                },
                onDismiss = { showThemeSheet = false }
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
    onSearchClick: (() -> Unit)? = null,
    avatar: MsgAvatar? = null,
    palette: MsgPalette? = null
) {
    val isDark = isSystemInDarkTheme()
    val pal = palette ?: remember(isDark) { msgPalette(MsgStaticThemes[0], isDark) }
    val avatarData = avatar ?: rememberMsgAvatar(receiverImage)
    val isOnline = status == "Online"
    val iconTint = pal.onBar.copy(alpha = 0.8f)

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = Color.Transparent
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

                // tap the profile area = chat theme sheet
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
                                .border(1.dp, pal.hairline, CircleShape)
                        )
                        if (isOnline) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .size(13.dp)
                                    .clip(CircleShape)
                                    .background(pal.background)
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
                            color = pal.onBar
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
                                        color = pal.accentDeep,
                                        fontWeight = FontWeight.Medium
                                    )
                                    MonoLoader(
                                        animation = MonoLoaderType.Pulse,
                                        color = pal.accentDeep,
                                        size = 16.dp,
                                        speed = 0.8f
                                    )
                                }
                                1 -> OnlineStatus()
                                2 -> Text(
                                    text = if (lastSeen > 0) "Last seen ${formatLastSeen(lastSeen)}" else "Offline",
                                    fontSize = 12.sp,
                                    color = pal.muted,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.height(16.dp)
                                )
                                else -> Spacer(Modifier.height(16.dp))
                            }
                        }
                    }
                }

                if (onSearchClick != null) {
                    IconButton(onClick = onSearchClick) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = "Search in chat",
                            tint = iconTint,
                            modifier = Modifier.size(23.dp)
                        )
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
    palette: MsgPalette
) {
    val textColor = palette.onBar
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    Surface(modifier = Modifier.fillMaxWidth(), color = Color.Transparent) {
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
                        .background(palette.card)
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = TextStyle(color = textColor, fontSize = 15.sp, fontFamily = InterFontFamily),
                        cursorBrush = SolidColor(palette.accent),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focus),
                        decorationBox = { inner ->
                            Box(contentAlignment = Alignment.CenterStart) {
                                if (query.isEmpty()) {
                                    Text("Search in chat", color = palette.muted, fontSize = 15.sp)
                                }
                                inner()
                            }
                        }
                    )
                }
                Text(
                    text = if (query.isBlank()) "" else if (count == 0) "0" else "${position + 1}/$count",
                    color = palette.muted,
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
        }
    }
}

// ------------------------------------------------------------------------------------
//  Small row types
// ------------------------------------------------------------------------------------

@Composable
private fun MsgDateChip(label: String, palette: MsgPalette) {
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
            color = palette.muted,
            modifier = Modifier
                .clip(CircleShape)
                .background(palette.bar)
                .padding(horizontal = 12.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun MsgSystemChip(text: String, palette: MsgPalette) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            fontSize = 11.sp,
            color = palette.muted,
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(palette.bar)
                .padding(horizontal = 12.dp, vertical = 5.dp)
        )
    }
}

@Composable
private fun MsgTypingBubble(avatar: MsgAvatar, palette: MsgPalette) {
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
                .background(palette.received)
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
                            .background(palette.onBubble.copy(alpha = 0.6f))
                    )
                }
            }
        }
    }
}

// ------------------------------------------------------------------------------------
//  Input bar
// ------------------------------------------------------------------------------------

private val MsgEmojiList = listOf(
    "😀", "😂", "🤣", "😊", "😍", "🥰", "😘", "😎",
    "🤩", "🥳", "😉", "😋", "😜", "🤗", "🤔", "😅",
    "😭", "😢", "🥺", "😡", "😱", "😴", "🙄", "😬",
    "🙏", "👍", "👎", "👏", "🙌", "💪", "🤝", "🫶",
    "❤️", "💔", "💖", "🧡", "💙", "💚", "🖤", "💯",
    "🔥", "✨", "🎉", "🎂", "🌹", "⭐", "🌙", "☀️",
    "🍕", "☕", "🎵", "📷", "✅", "❌", "👀", "👋"
)

/**
 * Input bar (your camera-circle style): camera, text field, gallery, emoji, send.
 * The reply / edit card sits inside the bar. The keyboard Enter key sends the message.
 */
@Composable
private fun ChatInputBar(
    text: String,
    onTextChange: (String) -> Unit,
    onSend: () -> Unit,
    onCameraClick: () -> Unit,
    onGalleryClick: () -> Unit,
    palette: MsgPalette,
    focusRequester: FocusRequester,
    modifier: Modifier = Modifier,
    contextTitle: String? = null,
    contextBody: String = "",
    contextIsEdit: Boolean = false,
    onClearContext: () -> Unit = {},
    onEmojiPicked: (String) -> Unit = {}
) {
    val shape = RoundedCornerShape(30.dp)
    val focusManager = LocalFocusManager.current
    var showEmoji by remember { mutableStateOf(false) }
    val hasText = text.isNotBlank()

    Column(modifier = modifier.animateContentSize(tween(180))) {
        Column(
            modifier = Modifier
                .padding(horizontal = 10.dp)
                .fillMaxWidth()
                .clip(shape)
                .background(palette.bar)
        ) {
            // reply / edit preview card
            if (contextTitle != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 10.dp, end = 10.dp, top = 10.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(palette.card)
                        .height(IntrinsicSize.Min),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .width(4.dp)
                            .fillMaxHeight()
                            .background(palette.accent)
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 12.dp, vertical = 9.dp)
                    ) {
                        Text(
                            text = contextTitle,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.onBar,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = contextBody,
                            fontSize = 14.sp,
                            color = palette.onBar.copy(alpha = 0.8f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = onClearContext, modifier = Modifier.size(40.dp)) {
                        Icon(
                            imageVector = if (contextIsEdit) Icons.Rounded.Edit else Icons.Rounded.Close,
                            contentDescription = "Cancel",
                            tint = palette.onBar,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // camera circle
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(palette.accent)
                        .clickable { onCameraClick() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(R.drawable.camera),
                        contentDescription = "Camera",
                        modifier = Modifier.size(24.dp),
                        tint = palette.onSent
                    )
                }

                Spacer(Modifier.width(10.dp))

                BasicTextField(
                    value = text,
                    onValueChange = onTextChange,
                    modifier = Modifier
                        .weight(1f)
                        .padding(vertical = 10.dp)
                        .focusRequester(focusRequester)
                        .onFocusChanged { if (it.isFocused) showEmoji = false },
                    textStyle = TextStyle(color = palette.onBar, fontSize = 16.sp, fontFamily = InterFontFamily),
                    cursorBrush = SolidColor(palette.accent),
                    maxLines = 5,
                    // keyboard Enter = send
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = ImeAction.Send
                    ),
                    keyboardActions = KeyboardActions(onSend = { onSend() }),
                    decorationBox = { inner ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (text.isEmpty()) {
                                Text(
                                    text = "Message…",
                                    color = palette.muted,
                                    fontSize = 16.sp
                                )
                            }
                            inner()
                        }
                    }
                )

                IconButton(onClick = onGalleryClick, modifier = Modifier.size(42.dp)) {
                    Icon(
                        painter = painterResource(R.drawable.image),
                        contentDescription = "Gallery",
                        tint = palette.onBar.copy(alpha = 0.85f),
                        modifier = Modifier.size(24.dp)
                    )
                }

                IconButton(
                    onClick = {
                        showEmoji = !showEmoji
                        if (showEmoji) focusManager.clearFocus()
                    },
                    modifier = Modifier.size(42.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.EmojiEmotions,
                        contentDescription = "Emoji",
                        tint = if (showEmoji) palette.accent else palette.onBar.copy(alpha = 0.85f),
                        modifier = Modifier.size(25.dp)
                    )
                }

                if (hasText) {
                    Spacer(Modifier.width(2.dp))
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(palette.accent)
                            .clickable { onSend() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.send),
                            contentDescription = "Send",
                            tint = palette.onSent,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }
            }
        }

        if (showEmoji) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(8),
                modifier = Modifier
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .fillMaxWidth()
                    .height(210.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(palette.bar),
                contentPadding = PaddingValues(8.dp)
            ) {
                items(count = MsgEmojiList.size) { i ->
                    val emoji = MsgEmojiList[i]
                    Box(
                        modifier = Modifier
                            .aspectRatio(1f)
                            .clickable { onEmojiPicked(emoji) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(text = emoji, fontSize = 24.sp)
                    }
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
    val isDark = isSystemInDarkTheme()
    ChatInputBar(
        text = text,
        onTextChange = onTextChange,
        onSend = onSend,
        onCameraClick = onCameraClick,
        onGalleryClick = onGalleryClick,
        palette = remember(isDark) { msgPalette(MsgStaticThemes[0], isDark) },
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
    palette: MsgPalette? = null,
    highlight: Boolean = false,
    myUid: String = "",
    onReply: (ChatMessage) -> Unit = {},
    onLongPress: (ChatMessage, Rect) -> Unit = { _, _ -> },
    onDoubleTap: () -> Unit = {},
    onReactionClick: (String) -> Unit = {},
    onQuoteClick: (String) -> Unit = {}
) {
    val isDark = isSystemInDarkTheme()
    val pal = palette ?: remember(isDark) { msgPalette(MsgStaticThemes[0], isDark) }
    val haptic = LocalHapticFeedback.current
    val isImage = msg.message.startsWith("img:")
    val maxBubbleWidth = minOf(300f, LocalConfiguration.current.screenWidthDp * 0.78f).dp
    val plain = plainText ?: if (isImage) "" else EncryptionUtils.decrypt(msg.message)
    val emojiOnly = !isImage && msgIsEmojiOnly(plain)

    val bubbleColor = if (isMe) pal.sent else pal.received
    val textColor = if (isMe) pal.onSent else pal.onBubble
    val mutedColor = pal.muted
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
    val boundsHolder = remember { MsgBoundsHolder() }   // where this message is on screen (for the menu)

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
            onLongPressState(msgState, boundsHolder.rect)
        }
    )
    // photos: single tap opens the picture right away (no double-tap wait), long press = menu
    val imageGestureModifier = Modifier.msgGestures(
        key = msg.id,
        onDoubleTap = null,
        onLongPress = {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onLongPressState(msgState, boundsHolder.rect)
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
                tint = pal.accentDeep,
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

                val hasReactions = extra != null && extra.reactions.isNotEmpty()
                Box(modifier = Modifier.padding(bottom = if (hasReactions) 12.dp else 0.dp)) {
                    Column(
                        horizontalAlignment = if (isMe) Alignment.End else Alignment.Start,
                        modifier = Modifier.onGloballyPositioned { boundsHolder.rect = it.boundsInRoot() }
                    ) {
                        if (isImage) {
                            if (hasQuote) {
                                MsgQuote(
                                    sender = extra!!.replySender,
                                    text = extra.replyText,
                                    pal = pal,
                                    isMe = isMe,
                                    modifier = Modifier.padding(bottom = 4.dp),
                                    onClick = { onQuoteClick(extra.replyToId) }
                                )
                            }
                            MsgImageBubble(
                                msg = msg,
                                highlight = highlight,
                                accent = pal.accent,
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
                                    .wrapContentWidth()
                                    .wrapContentHeight()
                                    .clip(bubbleShape)
                                    .background(bubbleColor)
                                    .then(if (highlight) Modifier.border(2.dp, pal.accent, bubbleShape) else Modifier)
                                    .then(gestureModifier)
                                    .padding(horizontal = 14.dp, vertical = 10.dp)
                            ) {
                                if (hasQuote) {
                                    MsgQuote(
                                        sender = extra!!.replySender,
                                        text = extra.replyText,
                                        pal = pal,
                                        isMe = isMe,
                                        modifier = Modifier.padding(bottom = 6.dp),
                                        onClick = { onQuoteClick(extra.replyToId) }
                                    )
                                }
                                SoftHeading(
                                    text = plain,
                                    fontSize = 15.sp,
                                    color = textColor,
                                    fontFamily = InterFontFamily,
                                    stagger = 0.025f
                                )
                            }
                        }
                    }

                    // small like bubble on the corner of the message
                    if (extra != null && hasReactions) {
                        MsgReactionPill(
                            reactions = extra.reactions,
                            myUid = myUid,
                            pal = pal,
                            onClick = onReactionClick,
                            modifier = Modifier
                                .align(if (isMe) Alignment.BottomStart else Alignment.BottomEnd)
                                .offset(x = if (isMe) (-4).dp else 4.dp, y = 12.dp)
                        )
                    }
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
    pal: MsgPalette,
    isMe: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    // card inside the bubble: lighter background, bar on the left, bold name
    val onColor = if (isMe) pal.onSent else pal.onBubble
    // bubbles are always light, so the quote card is a soft darker shade of the bubble
    val cardColor = if (isMe) Color.Black.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.06f)
    Row(
        modifier = modifier
            .widthIn(min = 150.dp)
            .height(IntrinsicSize.Min)
            .clip(RoundedCornerShape(12.dp))
            .background(cardColor)
            .clickable { onClick() }
    ) {
        Box(
            modifier = Modifier
                .width(4.dp)
                .fillMaxHeight()
                .background(if (isMe) pal.onSent.copy(alpha = 0.55f) else pal.accentDeep)
        )
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            Text(
                text = sender,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = onColor
            )
            Text(
                text = text,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = onColor.copy(alpha = 0.85f)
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

/** The small "like" bubble that sits on the corner of a message (double tap = heart). */
@Composable
private fun MsgReactionPill(
    reactions: Map<String, String>,
    myUid: String,
    pal: MsgPalette,
    modifier: Modifier = Modifier,
    onClick: (String) -> Unit
) {
    val top = remember(reactions) {
        reactions.values.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(3)
    }
    val mine = reactions.containsKey(myUid)
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(pal.surface)
            .border(1.dp, if (mine) pal.accent else pal.hairline, CircleShape)
            .clickable { onClick(reactions[myUid] ?: "❤️") }
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        top.forEach { entry -> Text(text = entry.key, fontSize = 12.sp) }
        if (reactions.size > 1) {
            Text(
                text = reactions.size.toString(),
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = pal.onBar.copy(alpha = 0.8f),
                modifier = Modifier.padding(start = 3.dp)
            )
        }
    }
}

// ------------------------------------------------------------------------------------
//  Sheets
// ------------------------------------------------------------------------------------

private class MsgAction(
    val icon: ImageVector,
    val label: String,
    val tint: Color,
    val onClick: () -> Unit
)

/**
 * Long press menu (Instagram style overlay): the message stays clear, the screen gets a soft wash,
 * emoji reactions sit above the message and a small menu (Reply, Edit, Copy, Delete) below it.
 */
@Composable
private fun MsgActionOverlay(
    palette: MsgPalette,
    bounds: Rect,
    isMine: Boolean,
    timeText: String,
    myReaction: String?,
    canCopy: Boolean,
    canEdit: Boolean,
    onDismiss: () -> Unit,
    onReact: (String) -> Unit,
    onReply: () -> Unit,
    onEdit: () -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit
) {
    val density = LocalDensity.current
    val topInset = WindowInsets.statusBars.getTop(density)
    val bottomInset = WindowInsets.navigationBars.getBottom(density)
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) { progress.animateTo(1f, spring(dampingRatio = 0.8f, stiffness = 500f)) }
    val wash = if (palette.isDark) Color.Black.copy(alpha = 0.5f) else Color.White.copy(alpha = 0.5f)
    val holeRadius = with(density) { 20.dp.toPx() }
    val cardShape = RoundedCornerShape(26.dp)
    val actions = buildList {
        add(MsgAction(Icons.AutoMirrored.Rounded.Reply, "Reply", palette.onBar, onReply))
        if (canEdit) add(MsgAction(Icons.Rounded.Edit, "Edit", palette.onBar, onEdit))
        if (canCopy) add(MsgAction(Icons.Rounded.ContentCopy, "Copy", palette.onBar, onCopy))
        add(MsgAction(Icons.Rounded.DeleteOutline, "Delete", MsgRed, onDelete))
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // soft wash over the chat, the pressed message stays clear. Tap = close.
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) { detectTapGestures { onDismiss() } }
        ) {
            val hole = Path().apply {
                addRoundRect(RoundRect(bounds, CornerRadius(holeRadius, holeRadius)))
            }
            clipPath(hole, clipOp = ClipOp.Difference) {
                drawRect(wash.copy(alpha = wash.alpha * progress.value))
            }
        }

        Layout(
            modifier = Modifier.fillMaxSize(),
            content = {
                // emoji reactions
                Row(
                    modifier = Modifier
                        .graphicsLayer {
                            alpha = progress.value
                            scaleX = 0.9f + 0.1f * progress.value
                            scaleY = 0.9f + 0.1f * progress.value
                        }
                        .clip(CircleShape)
                        .background(palette.surface)
                        .border(0.5.dp, palette.hairline, CircleShape)
                        .pointerInput(Unit) { detectTapGestures { } }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MsgQuickReactions.forEach { emoji ->
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(if (myReaction == emoji) palette.accent.copy(alpha = 0.25f) else Color.Transparent)
                                .clickable { onReact(emoji) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(text = emoji, fontSize = 24.sp)
                        }
                    }
                }

                // menu card
                Column(
                    modifier = Modifier
                        .graphicsLayer {
                            alpha = progress.value
                            scaleX = 0.9f + 0.1f * progress.value
                            scaleY = 0.9f + 0.1f * progress.value
                        }
                        .widthIn(min = 230.dp)
                        .clip(cardShape)
                        .background(palette.surface)
                        .border(0.5.dp, palette.hairline, cardShape)
                        .pointerInput(Unit) { detectTapGestures { } }
                        .padding(vertical = 8.dp)
                ) {
                    Text(
                        text = timeText,
                        fontSize = 13.sp,
                        color = palette.muted,
                        modifier = Modifier.padding(horizontal = 22.dp, vertical = 8.dp)
                    )
                    actions.forEach { action ->
                        MsgActionRow(action.icon, action.label, action.tint, action.onClick)
                    }
                }
            }
        ) { measurables, constraints ->
            val margin = 12.dp.roundToPx()
            val gap = 10.dp.roundToPx()
            val maxW = constraints.maxWidth
            val maxH = constraints.maxHeight
            val pill = measurables[0].measure(Constraints(maxWidth = (maxW - 2 * margin).coerceAtLeast(0)))
            val card = measurables[1].measure(
                Constraints(maxWidth = minOf((maxW - 2 * margin).coerceAtLeast(0), 260.dp.roundToPx()))
            )
            layout(maxW, maxH) {
                val minY = topInset + margin
                val maxBottom = maxH - bottomInset - margin
                val pillX = if (isMine) maxW - margin - pill.width else margin
                var pillY = bounds.top.toInt() - gap - pill.height
                if (pillY < minY) pillY = minY
                var cardY = bounds.bottom.toInt() + gap
                if (cardY < pillY + pill.height + gap) cardY = pillY + pill.height + gap
                if (cardY + card.height > maxBottom) cardY = maxBottom - card.height
                val cardX = if (isMine) maxW - margin - card.width else margin + 36.dp.roundToPx()
                pill.place(pillX.coerceAtLeast(margin), pillY)
                card.place(cardX.coerceIn(margin, (maxW - margin - card.width).coerceAtLeast(margin)), cardY)
            }
        }
    }
}

@Composable
private fun MsgActionRow(icon: ImageVector, label: String, tint: Color, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 22.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(18.dp))
        Text(text = label, color = tint, fontSize = 16.sp, fontWeight = FontWeight.Medium)
    }
}

/** Tap the top bar: only chat theme choices (saved in the chat, both people get the same theme). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MsgThemeSheet(
    themes: List<MsgTheme>,
    selectedId: String,
    palette: MsgPalette,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val cardShape = RoundedCornerShape(28.dp)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Color.Transparent,
        scrimColor = Color.Transparent,
        tonalElevation = 0.dp,
        dragHandle = {}
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 12.dp)
                .navigationBarsPadding()
                .padding(bottom = 12.dp)
                .fillMaxWidth()
                .clip(cardShape)
                .background(palette.surface)
                .border(0.5.dp, palette.hairline, cardShape)
                .padding(vertical = 18.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 22.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {

            }
            Spacer(Modifier.height(16.dp))
            LazyRow(
                contentPadding = PaddingValues(horizontal = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                items(themes, key = { it.id }) { t ->
                    val selected = t.id == selectedId
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { onSelect(t.id) }
                            .padding(4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(54.dp)
                                .clip(CircleShape)
                                .border(if (selected) 2.5.dp else 0.5.dp, if (selected) t.accent else palette.hairline, CircleShape)
                                .padding(4.dp)
                                .clip(CircleShape)
                        ) {
                            Row(modifier = Modifier.fillMaxSize()) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .background(t.accent)
                                )
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .background(t.tint)
                                )
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .background(t.background)
                                )
                            }
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = Color(0xFF1B1B1F),
                                    modifier = Modifier
                                        .align(Alignment.Center)
                                        .size(24.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = t.name,
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = palette.onBar.copy(alpha = if (selected) 1f else 0.7f)
                        )
                    }
                }
            }
        }
    }
}

fun formatMessageTime(timestamp: Long): String =
    java.text.DateFormat
        .getTimeInstance(java.text.DateFormat.SHORT, java.util.Locale.getDefault())
        .format(java.util.Date(timestamp))