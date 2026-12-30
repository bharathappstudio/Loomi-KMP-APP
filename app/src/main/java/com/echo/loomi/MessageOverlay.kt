package com.echo.loomi

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.os.Build
import android.view.View
import android.view.ViewTreeObserver
import androidx.annotation.RequiresApi
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import kotlin.math.abs
import kotlinx.coroutines.launch

/** One message card on top of the screen. */
data class Banner(
    val key: String,          // sender + account
    val senderId: String,
    val name: String,
    val image: String,
    val text: String,
    val account: String?,      // set when the message is for your other account
    val isUpdate: Boolean = false, // new app version card
    val isNotice: Boolean = false  // Firebase console message
)

/**
 * In-app message cards. App open: a card with the system sound.
 * App closed: NotificationHelper shows the normal Android notification.
 */
object MessageOverlay {
    private const val TAG = "loomi_message_overlay"
    private const val MAX_CARDS = 3

    val banners = mutableStateListOf<Banner>()
    private var started = 0 // screens of this app that are visible
    private val handler = Handler(Looper.getMainLooper())
    private val seen = HashMap<String, Pair<String, Long>>()

    /** Call once in LoomiApplication.onCreate. It puts the card layer on every screen. */
    fun install(app: Application) {
        CallController.start(app)
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                attach(activity)
                if (activity !is EchoActivity) checkForUpdate(activity)
            }
            override fun onActivityCreated(activity: Activity, state: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {
                started++
                isAppInForeground = true
            }
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {
                started = (started - 1).coerceAtLeast(0)
                isAppInForeground = started > 0
            }
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }

    private fun attach(activity: Activity) {
        if (activity is CallActivity) return // the call card is there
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

            playSound(app)
        }
    }

    fun showUpdate(context: Context, tag: String, apkName: String) {
        val app = context.applicationContext
        handler.post {
            val banner = Banner(
                key = "update",
                senderId = "",
                name = "New version $tag",
                image = "",
                text = "$apkName  •  Tap to update",
                account = null,
                isUpdate = true
            )
            banners.removeAll { it.key == banner.key }
            banners.add(0, banner)
            while (banners.size > MAX_CARDS) banners.removeAt(banners.lastIndex)
            playSound(app)
        }
    }

    /** A Firebase console message. image is "" when there is none. */
    fun showNotice(context: Context, title: String, text: String, image: String) {
        val app = context.applicationContext
        handler.post {
            val banner = Banner(
                key = "notice|$title|$text",
                senderId = "",
                name = title.ifBlank { app.applicationInfo.loadLabel(app.packageManager).toString() },
                image = image,
                text = text,
                account = null,
                isNotice = true
            )
            banners.removeAll { it.key == banner.key }
            banners.add(0, banner)
            while (banners.size > MAX_CARDS) banners.removeAt(banners.lastIndex)
            playSound(app)
        }
    }

    fun dismiss(key: String) {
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
        if (banner.isUpdate) {
            context.startActivity(
                Intent(context, EchoActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }
            )
            return
        }
        if (banner.isNotice) {
            context.startActivity(
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
            )
            return
        }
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

private val Minimal = FontFamily.Default // the phone's normal font

@Composable
private fun OverlayCards() {
    if (MessageOverlay.banners.isEmpty() && currentCallStateGlobal.value == CallState.IDLE) return
    Column(
        modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        ActiveCallCard()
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
    val clover = cloverShape()
    val model: Any = remember(banner.image) {
        if (banner.image.startsWith("data:")) {
            try {
                Base64.decode(banner.image.substringAfter("base64,"), Base64.DEFAULT)
            } catch (e: IllegalArgumentException) {
                banner.image
            }
        } else banner.image
    }
    val glass = if (Build.VERSION.SDK_INT >= 31) {
        backdropBlur()
    } else {
        Modifier.background(Color(0xFFF2F2F7)) // old phones can't do this blur
    }
    // card color comes from the photo
    var tint by remember(model) { mutableStateOf(Color(0xFFF2F2F7)) }
    LaunchedEffect(model) {
        val request = ImageRequest.Builder(context)
            .data(model)
            .size(24)
            .allowHardware(false) // needed to read the pixels
            .build()
        val drawable = context.imageLoader.execute(request).drawable
        (drawable as? BitmapDrawable)?.bitmap?.let { tint = photoColor(it) }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(if (banner.account == null) 80.dp else 94.dp)
            .graphicsLayer {
                translationX = offset.value
                translationY = (enter.value - 1f) * size.height
                alpha = enter.value * (1f - (abs(offset.value) / size.width).coerceIn(0f, 1f))
            }
            .clip(shape)
            .then(glass)
            .background(tint.copy(alpha = 0.3f))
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
        Box(Modifier.matchParentSize().border(0.5.dp, Color.White.copy(alpha = 0.5f), shape))

        // front: sharp photo, name and message
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (banner.image.isNotBlank() && banner.image != "null") {
                AsyncImage(
                    model = model,
                    contentDescription = banner.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(50.dp).clip(clover).background(Color.Gray).border(1.dp, Color.White, clover)
                )
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = banner.name,
                        modifier = Modifier.weight(1f),
                        color = Color.Black,
                        fontSize = 15.sp,
                        letterSpacing = (-0.2).sp,
                        fontFamily = Minimal,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = banner.text,
                    color = Color.Black,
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
                        color = Color.Black.copy(alpha = 0.6f),
                        fontSize = 11.sp,
                        fontFamily = Minimal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            // button at the right, centered
            Text(
                text = if (banner.isUpdate) "Update" else "Open",
                color = Color.White,
                fontSize = 13.sp,
                fontFamily = Minimal,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(RoundedCornerShape(percent = 50))
                    .background(Color.Black)
                    .clickable { MessageOverlay.open(context, banner) }
                    .padding(horizontal = 14.dp, vertical = 7.dp)
            )
        }
    }
}

/** Blurs the screen behind the card. */
@RequiresApi(31)
@Composable
internal fun backdropBlur(): Modifier {
    val host = LocalView.current
    val node = remember {
        RenderNode("cardBlur").apply {
            setRenderEffect(RenderEffect.createBlurEffect(150f, 150f, Shader.TileMode.CLAMP))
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

/** Average color of the photo, made light for black text. */
internal fun photoColor(bitmap: Bitmap): Color {
    var r = 0f
    var g = 0f
    var b = 0f
    var total = 0f
    val hsv = FloatArray(3)
    for (x in 0 until bitmap.width) {
        for (y in 0 until bitmap.height) {
            val pixel = bitmap.getPixel(x, y)
            android.graphics.Color.colorToHSV(pixel, hsv)
            val weight = 0.1f + hsv[1] * hsv[2] // colorful pixels count more
            r += android.graphics.Color.red(pixel) * weight
            g += android.graphics.Color.green(pixel) * weight
            b += android.graphics.Color.blue(pixel) * weight
            total += weight
        }
    }
    if (total == 0f) return Color(0xFFF2F2F7)
    val average = Color(r / total / 255f, g / total / 255f, b / total / 255f)
    android.graphics.Color.colorToHSV(average.toArgb(), hsv)
    hsv[1] = hsv[1].coerceAtMost(0.3f) // soft color
    hsv[2] = 0.96f // light, for black text
    return Color(android.graphics.Color.HSVToColor(hsv))
}
