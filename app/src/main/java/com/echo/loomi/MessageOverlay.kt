package com.echo.loomi

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.DeviceFontFamilyName
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import kotlin.math.abs
import kotlinx.coroutines.launch

/** One message card on top of the screen. */
data class Banner(
    val key: String,          // sender + account
    val senderId: String,
    val name: String,
    val image: String,
    val text: String,
    val account: String?       // set when the message is for your other account
)

/**
 * In-app message cards. App open: a card with the system sound.
 * App closed: NotificationHelper shows the normal Android notification.
 */
object MessageOverlay {
    private const val TAG = "loomi_message_overlay"
    private const val SHOW_MS = 10_000L
    private const val MAX_CARDS = 3

    val banners = mutableStateListOf<Banner>()
    private val handler = Handler(Looper.getMainLooper())
    private val timers = HashMap<String, Runnable>()
    private val seen = HashMap<String, Pair<String, Long>>()

    /** Call once in LoomiApplication.onCreate. It puts the card layer on every screen. */
    fun install(app: Application) {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) = attach(activity)
            override fun onActivityCreated(activity: Activity, state: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }

    private fun attach(activity: Activity) {
        val root = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        if (root.findViewWithTag<ComposeView>(TAG) != null) return
        val view = ComposeView(activity).apply {
            tag = TAG
            elevation = 100f
            setContent { OverlayCards() }
        }
        // only as tall as the cards, so the rest of the screen still gets touches
        activity.addContentView(
            view,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            )
        )
    }

    fun show(
        context: Context,
        senderId: String,
        senderName: String,
        senderImage: String,
        messageText: String,
        account: String?
    ) {
        val plain = EncryptionUtils.decrypt(messageText)
        val banner = Banner(
            key = "$senderId|${account.orEmpty()}",
            senderId = senderId,
            name = senderName,
            image = senderImage,
            text = if (plain.startsWith("img:")) "Sent a photo" else plain,
            account = account
        )
        val app = context.applicationContext
        handler.post {
            // the same message can arrive twice (listener and push): show it once
            val now = SystemClock.elapsedRealtime()
            val last = seen[banner.key]
            if (last != null && last.first == banner.text && now - last.second < 3_000) return@post
            seen[banner.key] = banner.text to now
            banners.removeAll { it.key == banner.key }
            banners.add(0, banner)
            while (banners.size > MAX_CARDS) banners.removeAt(banners.lastIndex)

            timers.remove(banner.key)?.let { handler.removeCallbacks(it) }
            val timer = Runnable { dismiss(banner.key) }
            timers[banner.key] = timer
            handler.postDelayed(timer, SHOW_MS)

            playSound(app)
        }
    }

    fun dismiss(key: String) {
        timers.remove(key)?.let { handler.removeCallbacks(it) }
        banners.removeAll { it.key == key }
    }

    // the phone's own notification sound; silent mode stays silent
    private fun playSound(context: Context) {
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            RingtoneManager.getRingtone(context, uri)?.play()
        } catch (e: Exception) {
            // no sound available
        }
    }

    fun open(context: Context, banner: Banner) {
        dismiss(banner.key)
        // another account: open the home screen, so you can switch first
        val target = if (banner.account == null) MessageActivity::class.java else MainActivity::class.java
        context.startActivity(
            Intent(context, target).apply {
                putExtra("receiverUid", banner.senderId)
                putExtra("receiverName", banner.name)
                putExtra("receiverImage", banner.image)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
        )
    }
}

private val Minimal = FontFamily(
    Font(DeviceFontFamilyName("sans-serif-light"), FontWeight.Normal),
    Font(DeviceFontFamilyName("sans-serif-medium"), FontWeight.Medium)
)

@Composable
private fun OverlayCards() {
    if (MessageOverlay.banners.isEmpty()) return
    Column(
        modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        MessageOverlay.banners.forEach { banner ->
            key(banner.key) { MessageCard(banner) }
        }
    }
}

@Composable
private fun MessageCard(banner: Banner) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val offset = remember { Animatable(0f) }
    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) { enter.animateTo(1f) }

    val shape = RoundedCornerShape(percent = 10)
    val model: Any = remember(banner.image) {
        if (banner.image.startsWith("data:")) {
            try {
                Base64.decode(banner.image.substringAfter("base64,"), Base64.DEFAULT)
            } catch (e: IllegalArgumentException) {
                banner.image
            }
        } else banner.image
    }
    // a very small copy of the photo, stretched: blurred on every Android version
    val blurred = remember(model) {
        ImageRequest.Builder(context)
            .data(model)
            .size(16)
            .precision(Precision.EXACT)
            .memoryCachePolicy(CachePolicy.DISABLED)
            .build()
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(76.dp)
            .graphicsLayer {
                translationX = offset.value
                translationY = (enter.value - 1f) * size.height
                alpha = enter.value * (1f - (abs(offset.value) / size.width).coerceIn(0f, 1f))
            }
            .clip(shape)
            .background(Color(0xFF2A2A2E))
            .pointerInput(banner.key) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        scope.launch {
                            if (abs(offset.value) > size.width / 4) {
                                offset.animateTo(if (offset.value > 0) size.width.toFloat() else -size.width.toFloat())
                                MessageOverlay.dismiss(banner.key)
                            } else {
                                offset.animateTo(0f)
                            }
                        }
                    },
                    onDragCancel = { scope.launch { offset.animateTo(0f) } }
                ) { change, amount ->
                    change.consume()
                    scope.launch { offset.snapTo(offset.value + amount) }
                }
            }
            .clickable { MessageOverlay.open(context, banner) }
    ) {
        // back: blurred photo and a dark layer
        AsyncImage(
            model = blurred,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            filterQuality = FilterQuality.High,
            modifier = Modifier.matchParentSize().blur(18.dp)
        )
        Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.45f)))
        Box(Modifier.matchParentSize().border(1.dp, Color.White, shape))

        // front: sharp photo, name and message
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AsyncImage(
                model = model,
                contentDescription = banner.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(50.dp).autoShape(1, Color.White, 1.dp).background(Color.Gray)
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = banner.name,
                    color = Color.White,
                    fontSize = 15.sp,
                    fontFamily = Minimal,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = banner.text,
                    color = Color.White.copy(alpha = 0.9f),
                    fontSize = 13.sp,
                    fontFamily = Minimal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                banner.account?.let {
                    Text(
                        text = "To $it",
                        color = Color.White.copy(alpha = 0.7f),
                        fontSize = 10.sp,
                        fontFamily = Minimal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
