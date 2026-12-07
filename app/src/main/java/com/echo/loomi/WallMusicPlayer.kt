package com.echo.loomi

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.util.Log
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

/*
 * ---------------------------------------------------------------------------------------
 *  WALL MUSIC PLAYER  (Compose version of the Framer "Wall Music Player")
 *
 *  A small wall-mounted record player:
 *    - the vinyl turns while the music plays (album art on the record)
 *    - PULL THE CORD down (or just tap it) to play / pause
 *    - title, artist, progress bar and time
 *  The audio engine (MediaPlayer) is built in, you only give it a url.
 *
 *  Put this file in:  app/src/main/java/com/echo/loomi/WallMusicPlayer.kt
 *
 *  HOW TO CALL
 *  -----------
 *     WallMusicPlayer(
 *         title = "Quiet Horizon",
 *         artist = "Minimalist Soundscapes",
 *         albumArt = "https://example.com/cover.jpg",   // url, Bitmap, or null
 *         audioUrl = "https://example.com/song.mp3",
 *         autoPlay = true,
 *         loop = true
 *     )
 *
 *  Make it smaller on small screens:   scale = 0.8f
 * ---------------------------------------------------------------------------------------
 */

@Composable
fun WallMusicPlayer(
    title: String,
    artist: String,
    albumArt: Any?,
    audioUrl: String?,
    modifier: Modifier = Modifier,
    autoPlay: Boolean = false,
    loop: Boolean = false,
    accentColor: Color = Color(0xFFC82A2B),
    bodyColor: Color = Color(0xFFF5F4F0),
    titleColor: Color = Color(0xFF1A1A1A),
    progressBgColor: Color = Color.Black.copy(alpha = 0.08f),
    buttonColor: Color = Color(0xFF555555),
    enableShadow: Boolean = true,
    scale: Float = 1f
) {
    // ------------------------------------------------------------------ audio engine
    val player = remember { MediaPlayer() }
    var prepared by remember { mutableStateOf(false) }
    var isPlaying by remember { mutableStateOf(false) }
    var durationMs by remember { mutableIntStateOf(0) }
    var positionMs by remember { mutableIntStateOf(0) }
    val currentLoop by rememberUpdatedState(loop)

    DisposableEffect(player) {
        onDispose {
            try {
                player.release()
            } catch (e: Exception) {
                Log.e("WallMusicPlayer", "release failed", e)
            }
        }
    }

    LaunchedEffect(audioUrl) {
        prepared = false
        isPlaying = false
        positionMs = 0
        durationMs = 0
        val url = audioUrl
        if (url.isNullOrEmpty()) return@LaunchedEffect
        try {
            withContext(Dispatchers.IO) {
                player.reset()
                player.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .build()
                )
                player.setDataSource(url)
                player.isLooping = loop
                player.setOnCompletionListener {
                    if (!currentLoop) {
                        isPlaying = false
                        positionMs = 0
                    }
                }
                player.prepare()
            }
            durationMs = player.duration.coerceAtLeast(0)
            prepared = true
            if (autoPlay) {
                player.start()
                isPlaying = true
            }
        } catch (e: Exception) {
            Log.e("WallMusicPlayer", "Could not play audio", e)
        }
    }

    val togglePlay: () -> Unit = {
        if (prepared) {
            try {
                if (isPlaying) {
                    player.pause()
                    isPlaying = false
                } else {
                    player.start()
                    isPlaying = true
                }
            } catch (e: Exception) {
                Log.e("WallMusicPlayer", "toggle failed", e)
            }
        }
    }
    val onToggle by rememberUpdatedState(togglePlay)

    // progress: updated every frame while playing (only the bar + the seconds text react to it)
    LaunchedEffect(isPlaying) {
        while (isPlaying) {
            try {
                positionMs = player.currentPosition
                if (durationMs <= 0) durationMs = player.duration.coerceAtLeast(0)
            } catch (e: Exception) {
                // player already released
            }
            withFrameNanos { }
        }
    }

    // ------------------------------------------------------------------ vinyl rotation (5 s per turn)
    val rotation = remember { Animatable(0f) }
    LaunchedEffect(isPlaying) {
        if (isPlaying) {
            while (true) {
                rotation.snapTo(rotation.value % 360f)
                rotation.animateTo(rotation.value + 360f, tween(5000, easing = LinearEasing))
            }
        }
    }

    // ------------------------------------------------------------------ pull cord
    val scope = rememberCoroutineScope()
    val cordY = remember { Animatable(0f) }
    val cordMaxPx = with(LocalDensity.current) { 40.dp.toPx() }
    val cordInteraction = remember { MutableInteractionSource() }
    val cordPressed by cordInteraction.collectIsPressedAsState()
    val buttonScale by animateFloatAsState(if (cordPressed) 0.95f else 1f, label = "cord_press")
    val buttonTint by animateColorAsState(
        if (isPlaying) accentColor else buttonColor,
        tween(200),
        label = "cord_color"
    )
    val ledColor by animateColorAsState(
        if (isPlaying) accentColor else Color(0xFFCCCCCC),
        tween(300),
        label = "led_color"
    )

    val positionSec by remember { derivedStateOf { (positionMs / 1000f).roundToInt() } }

    val cardShape = RoundedCornerShape(28.dp)
    val softShadow = Color.Black.copy(alpha = 0.10f)

    Column(
        modifier = modifier.wallLayoutScale(scale),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // ============================================================== BODY CARD
        Box(
            modifier = Modifier
                .zIndex(2f)
                .size(280.dp)
                .then(
                    if (enableShadow) {
                        Modifier.shadow(
                            elevation = 14.dp,
                            shape = cardShape,
                            ambientColor = softShadow,
                            spotColor = Color.Black.copy(alpha = 0.14f)
                        )
                    } else Modifier
                )
                .clip(cardShape)
                .background(bodyColor)
                .border(1.dp, Color.Black.copy(alpha = 0.06f), cardShape)
        ) {
            // 3 x 3 dot grid, top left
            Canvas(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .offset(x = 20.dp, y = 18.dp)
                    .size(20.dp)
            ) {
                for (r in 0 until 3) {
                    for (c in 0 until 3) {
                        drawCircle(
                            color = Color(0xFF1A1A1A).copy(alpha = 0.25f),
                            radius = 2.dp.toPx(),
                            center = Offset((c * 8 + 2).dp.toPx(), (r * 8 + 2).dp.toPx())
                        )
                    }
                }
            }

            // LED, top right (glows while playing)
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 20.dp, end = 20.dp)
                    .size(6.dp)
                    .drawBehind {
                        if (isPlaying && enableShadow) {
                            drawCircle(
                                color = ledColor.copy(alpha = 0.35f),
                                radius = size.minDimension * 1.4f
                            )
                        }
                        drawCircle(color = ledColor)
                    }
            )

            // record-player recess
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(208.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFE1DED4).copy(alpha = 0.6f)),
                contentAlignment = Alignment.Center
            ) {
                // inner shadow along the top edge
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0f to Color.Black.copy(alpha = 0.12f),
                                0.22f to Color.Black.copy(alpha = 0f)
                            )
                        )
                )

                // ---- the vinyl (turns while playing)
                Box(
                    modifier = Modifier
                        .size(196.dp)
                        .graphicsLayer { rotationZ = rotation.value }
                        .then(
                            if (enableShadow) {
                                Modifier.shadow(
                                    elevation = 4.dp,
                                    shape = CircleShape,
                                    ambientColor = softShadow,
                                    spotColor = softShadow
                                )
                            } else Modifier
                        )
                        .clip(CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    // album art
                    Box(modifier = Modifier.fillMaxSize().background(Color(0xFFD8D6CD)))
                    AsyncImage(
                        model = albumArt,
                        contentDescription = null,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { alpha = 0.92f },
                        contentScale = ContentScale.Crop
                    )

                    // grooves
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val step = 4.dp.toPx()
                        val maxRadius = size.minDimension / 2f
                        var r = 3.dp.toPx()
                        while (r < maxRadius) {
                            drawCircle(
                                color = Color.Black.copy(alpha = 0.05f),
                                radius = r,
                                style = Stroke(width = 1.dp.toPx())
                            )
                            r += step
                        }
                    }

                    // rainbow shine (conic gradient, screen blend)
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        rotate(-45f) {
                            drawRect(
                                brush = Brush.sweepGradient(
                                    0.00f to Color.White.copy(alpha = 0.30f),
                                    0.15f to Color(1f, 0.706f, 0.706f, 0.15f),
                                    0.30f to Color(0.706f, 1f, 1f, 0.15f),
                                    0.45f to Color.White.copy(alpha = 0f),
                                    0.60f to Color.White.copy(alpha = 0.20f),
                                    0.75f to Color(1f, 1f, 0.706f, 0.15f),
                                    1.00f to Color(1f, 1f, 0.706f, 0f)
                                ),
                                blendMode = BlendMode.Screen
                            )
                        }
                    }

                    // centre label
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.25f))
                            .border(1.dp, Color.White.copy(alpha = 0.4f), CircleShape)
                    )

                    // spindle hub
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .then(
                                if (enableShadow) {
                                    Modifier.shadow(
                                        elevation = 3.dp,
                                        shape = CircleShape,
                                        ambientColor = softShadow,
                                        spotColor = Color.Black.copy(alpha = 0.18f)
                                    )
                                } else Modifier
                            )
                            .clip(CircleShape)
                            .background(bodyColor)
                            .border(1.dp, Color.Black.copy(alpha = 0.12f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(16.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF1A1A1A))
                        )
                    }
                }

                // glass glare over the recess (does not turn)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.linearGradient(
                                0.0f to Color.White.copy(alpha = 0.40f),
                                0.4f to Color.White.copy(alpha = 0.05f),
                                0.6f to Color.White.copy(alpha = 0f),
                                1.0f to Color.White.copy(alpha = 0.15f)
                            )
                        )
                )
            }
        }

        // ============================================================== PULL CORD
        Box(
            modifier = Modifier
                .zIndex(0f)
                .offset(y = (-4).dp)
                .width(44.dp)
                .height(110.dp)
        ) {
            // the string (gets longer while you pull)
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawLine(
                    color = Color(0xFF888888),
                    start = Offset(size.width / 2f, 0f),
                    end = Offset(size.width / 2f, 55.dp.toPx() + cordY.value),
                    strokeWidth = 2.dp.toPx()
                )
            }

            // touch zone (stays still, so dragging is stable). Tap = toggle, pull down = toggle.
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = 41.dp)
                    .size(width = 44.dp, height = 48.dp)
                    .clickable(interactionSource = cordInteraction, indication = null) { onToggle() }
                    .pointerInput(cordMaxPx) {
                        var raw = 0f
                        detectVerticalDragGestures(
                            onDragStart = { raw = 0f },
                            onDragEnd = {
                                val pulled = raw > 20.dp.toPx()
                                raw = 0f
                                scope.launch {
                                    cordY.animateTo(0f, spring(dampingRatio = 0.625f, stiffness = 400f))
                                }
                                if (pulled) onToggle()
                            },
                            onDragCancel = {
                                raw = 0f
                                scope.launch {
                                    cordY.animateTo(0f, spring(dampingRatio = 0.625f, stiffness = 400f))
                                }
                            },
                            onVerticalDrag = { change, dragAmount ->
                                change.consume()
                                raw += dragAmount
                                val shown = when {
                                    raw < 0f -> raw * 0.1f
                                    raw > cordMaxPx -> cordMaxPx + (raw - cordMaxPx) * 0.1f
                                    else -> raw
                                }
                                scope.launch { cordY.snapTo(shown) }
                            }
                        )
                    }
            )

            // the pull handle
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = 53.dp)
                    .offset { IntOffset(0, cordY.value.roundToInt()) }
                    .size(width = 16.dp, height = 24.dp)
                    .graphicsLayer {
                        scaleX = buttonScale
                        scaleY = buttonScale
                    }
                    .then(
                        if (enableShadow) {
                            Modifier.shadow(
                                elevation = 4.dp,
                                shape = RoundedCornerShape(8.dp),
                                ambientColor = softShadow,
                                spotColor = Color.Black.copy(alpha = 0.20f)
                            )
                        } else Modifier
                    )
                    .clip(RoundedCornerShape(8.dp))
                    .background(buttonTint)
            )
        }

        // ============================================================== TEXT + PROGRESS
        Column(
            modifier = Modifier
                .padding(top = 8.dp)
                .width(260.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = title,
                color = titleColor,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.3f).sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                text = artist,
                color = Color(0xFF666666),
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp)
            )

            Spacer(modifier = Modifier.height(12.dp))

            // progress bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(progressBgColor)
                    .drawBehind {
                        val fraction = if (durationMs > 0) {
                            (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                        } else 0f
                        drawRect(
                            color = accentColor,
                            size = Size(size.width * fraction, size.height)
                        )
                    }
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val timeStyle = TextStyle(
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color(0xFF888888),
                    fontFeatureSettings = "tnum"
                )
                Text(text = wallFormatTime(positionSec), style = timeStyle)
                Text(
                    text = if (durationMs > 0) wallFormatTime((durationMs / 1000f).roundToInt()) else "--:--",
                    style = timeStyle
                )
            }
        }
    }
}

private fun wallFormatTime(totalSeconds: Int): String {
    if (totalSeconds < 0) return "00:00"
    return String.format(Locale.US, "%02d:%02d", totalSeconds / 60, totalSeconds % 60)
}

/**
 * Draws the content at its natural size, then shrinks it (layout AND drawing) by [scale].
 * Used to fit the player on small screens.
 */
private fun Modifier.wallLayoutScale(scale: Float): Modifier =
    if (scale >= 0.999f) {
        this
    } else {
        this.layout { measurable, _ ->
            val placeable = measurable.measure(Constraints())
            val w = (placeable.width * scale).roundToInt()
            val h = (placeable.height * scale).roundToInt()
            layout(w, h) {
                placeable.placeWithLayer(0, 0) {
                    scaleX = scale
                    scaleY = scale
                    transformOrigin = TransformOrigin(0f, 0f)
                }
            }
        }
    }
