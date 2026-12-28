package com.echo.loomi

import android.app.Activity
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.os.Build
import android.view.View
import android.view.ViewTreeObserver
import androidx.annotation.RequiresApi
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalView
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
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
    Font(DeviceFontFamilyName("sans-serif"), FontWeight.Normal),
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

    val shape = RoundedCornerShape(24.dp) // Apple style corners
    val model: Any = remember(banner.image) {
        if (banner.image.startsWith("data:")) {
            try {
                Base64.decode(banner.image.substringAfter("base64,"), Base64.DEFAULT)
            } catch (e: IllegalArgumentException) {
                banner.image
            }
        } else if (banner.image.isEmpty()) {
            R.drawable.logo
        } else if (banner.image.startsWith("http")) {
            banner.image
        } else {
            "file:///android_asset/${banner.image}"
        }
    }

    // light colour taken from the profile photo
    var photoColor by remember(banner.image) { mutableStateOf(DefaultTint) }
    LaunchedEffect(model) { photoColor = profileTint(context, model) }
    val tint by animateColorAsState(photoColor, tween(400), label = "card_tint")
    val glass = if (Build.VERSION.SDK_INT >= 31) {
        backdropBlur()
    } else {
        Modifier.background(Color.White) // old phones can't do this blur
    }
    val ink = Color(0xFF111114)
    val softInk = ink.copy(alpha = 0.7f)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(if (banner.account == null) 82.dp else 96.dp)
            .graphicsLayer {
                translationX = offset.value
                translationY = (enter.value - 1f) * size.height
                alpha = enter.value * (1f - (abs(offset.value) / size.width).coerceIn(0f, 1f))
            }
            .clip(shape)
            .then(glass)
            // 50% profile colour over the blur
            .background(tint.copy(alpha = COLOR_AMOUNT))
            // soft white layer, so dark text stays readable on dark screens
            .background(Color.White.copy(alpha = 0.25f))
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
        Box(Modifier.matchParentSize().border(0.5.dp, Color.White.copy(alpha = 0.7f), shape))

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
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = banner.name,
                        modifier = Modifier.weight(1f),
                        color = ink,
                        fontSize = 15.sp,
                        letterSpacing = (-0.2).sp,
                        fontFamily = Minimal,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "now",
                        color = softInk,
                        fontSize = 13.sp,
                        fontFamily = Minimal
                    )
                }
                Text(
                    text = banner.text,
                    color = ink,
                    fontSize = 15.sp,
                    lineHeight = 19.sp,
                    letterSpacing = (-0.2).sp,
                    fontFamily = Minimal,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                banner.account?.let {
                    Text(
                        text = "To $it",
                        color = softInk,
                        fontSize = 11.sp,
                        fontFamily = Minimal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

private const val COLOR_AMOUNT = 0.5f   // 0f = only blur, 1f = only colour
private val DefaultTint = Color(0xFFD9DCE3)

/** Reads the profile photo and returns a light, soft version of its main colour. */
private suspend fun profileTint(context: Context, model: Any): Color = withContext(Dispatchers.IO) {
    try {
        val request = ImageRequest.Builder(context)
            .data(model)
            .size(32)
            .allowHardware(false) // needed to read pixels
            .build()
        val result = context.imageLoader.execute(request) as? SuccessResult
            ?: return@withContext DefaultTint
        val bitmap = result.drawable.toBitmap(32, 32)

        var red = 0f
        var green = 0f
        var blue = 0f
        var total = 0f
        val hsl = FloatArray(3)
        for (x in 0 until bitmap.width) {
            for (y in 0 until bitmap.height) {
                val pixel = bitmap.getPixel(x, y)
                if (android.graphics.Color.alpha(pixel) < 128) continue
                ColorUtils.colorToHSL(pixel, hsl)
                // colourful pixels count more than grey, black or white ones
                val weight = 0.05f + hsl[1] * (1f - abs(hsl[2] - 0.5f) * 2f)
                red += android.graphics.Color.red(pixel) * weight
                green += android.graphics.Color.green(pixel) * weight
                blue += android.graphics.Color.blue(pixel) * weight
                total += weight
            }
        }
        if (total == 0f) return@withContext DefaultTint

        val average = Color(
            (red / total).toInt(), (green / total).toInt(), (blue / total).toInt()
        )
        ColorUtils.colorToHSL(average.toArgb(), hsl)
        hsl[1] = (hsl[1] * 1.3f).coerceAtMost(0.75f)
        hsl[2] = 0.82f // always light
        Color(ColorUtils.HSLToColor(hsl))
    } catch (e: Exception) {
        DefaultTint
    }
}

/** Blurs the screen behind the card. */
@RequiresApi(31)
@Composable
private fun backdropBlur(): Modifier {
    val host = LocalView.current
    val node = remember {
        RenderNode("cardBlur").apply {
            setRenderEffect(RenderEffect.createBlurEffect(100f, 100f, Shader.TileMode.CLAMP))
        }
    }
    var coords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var frame by remember { mutableStateOf(0) }

    // redraw every frame, so the blur follows scrolling
    LaunchedEffect(Unit) {
        while (true) {
            withFrameNanos { }
            frame++
        }
    }

    DisposableEffect(host) {
        val listener = ViewTreeObserver.OnPreDrawListener {
            val overlay = host.parent as? View
            val root = overlay?.parent as? ViewGroup
            val card = coords
            if (root != null && card != null && card.isAttached) {
                val rootAt = IntArray(2).also { root.getLocationInWindow(it) }
                val position = card.positionInWindow() // moves with the card
                val x = position.x - rootAt[0]
                val y = position.y - rootAt[1]

                node.setPosition(0, 0, card.size.width, card.size.height)
                val canvas = node.beginRecording()
                try {
                    canvas.save()
                    canvas.translate(-position.x, -position.y)
                    root.rootView.background?.draw(canvas)
                    canvas.restore()

                    for (i in 0 until root.childCount) {
                        val child = root.getChildAt(i)
                        if (child === overlay || child.visibility != View.VISIBLE) continue
                        canvas.save()
                        canvas.translate(
                            child.left + child.translationX - x,
                            child.top + child.translationY - y
                        )
                        child.draw(canvas)
                        canvas.restore()
                    }
                } finally {
                    node.endRecording()
                }
            }
            true
        }
        host.viewTreeObserver.addOnPreDrawListener(listener)
        onDispose { host.viewTreeObserver.removeOnPreDrawListener(listener) }
    }

    return Modifier
        .onGloballyPositioned { coords = it }
        .drawBehind {
            frame // reading this makes it redraw
            drawIntoCanvas {
                val canvas = it.nativeCanvas
                if (canvas.isHardwareAccelerated && node.hasDisplayList()) {
                    canvas.drawRenderNode(node)
                }
            }
        }
}
