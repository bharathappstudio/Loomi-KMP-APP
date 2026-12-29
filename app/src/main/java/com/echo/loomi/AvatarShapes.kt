package com.echo.loomi

import android.os.SystemClock
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.toShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

private const val COUNT = 7
private const val CYCLE_MS = 5000L   // change every 5 seconds
private const val MORPH_MS = 1500L   // length of the change animation

private val MAX_BLUR = 14.dp      // raise for more blur

private var startIndex by mutableIntStateOf(Random.nextInt(COUNT))
private var now by mutableLongStateOf(SystemClock.uptimeMillis())

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private val morphs: List<Morph> by lazy {
    val shapes = listOf(
        MaterialShapes.Cookie4Sided, MaterialShapes.Clover8Leaf, MaterialShapes.Bun,
        MaterialShapes.Arrow, MaterialShapes.Clover4Leaf, MaterialShapes.Pentagon,
        MaterialShapes.Ghostish
    )
    List(COUNT) { Morph(shapes[it], shapes[(it + 1) % COUNT]) }
}

// 0 -> 1 with a very soft start and end
private fun morphProgress(): Float {
    val t = ((now % CYCLE_MS - (CYCLE_MS - MORPH_MS)).toFloat() / MORPH_MS).coerceIn(0f, 1f)
    return t * t * t * (t * (t * 6f - 15f) + 10f)
}

// 0 -> 1 -> 0 during a change, used for blur and size
private fun morphPulse(): Float {
    val s = sin(morphProgress() * PI.toFloat())
    return s * s
}

private class MorphShape(private val morph: Morph, private val progress: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        // the outline spins one full turn while it changes; the photo stays upright
        val angle = progress * 2f * PI.toFloat()
        val cosA = cos(angle)
        val sinA = sin(angle)
        fun x(px: Float, py: Float) = (0.5f + (px - 0.5f) * cosA - (py - 0.5f) * sinA) * size.width
        fun y(px: Float, py: Float) = (0.5f + (px - 0.5f) * sinA + (py - 0.5f) * cosA) * size.height

        val path = Path()
        morph.asCubics(progress).forEachIndexed { i, c ->
            if (i == 0) path.moveTo(x(c.anchor0X, c.anchor0Y), y(c.anchor0X, c.anchor0Y))
            path.cubicTo(
                x(c.control0X, c.control0Y), y(c.control0X, c.control0Y),
                x(c.control1X, c.control1Y), y(c.control1X, c.control1Y),
                x(c.anchor1X, c.anchor1Y), y(c.anchor1X, c.anchor1Y)
            )
        }
        path.close()
        return Outline.Generic(path)
    }
}

private fun currentShape(slot: Int): Shape {
    val index = ((startIndex + slot + now / CYCLE_MS) % COUNT).toInt()
    return MorphShape(morphs[index], morphProgress())
}

/** Clips to a shape that morphs every 5 seconds. Different slots show different shapes. */
fun Modifier.autoShape(slot: Int, ring: Color = Color.Transparent, ringWidth: Dp = 2.dp): Modifier =
    this
        .graphicsLayer {
            shape = currentShape(slot)
            clip = true
            // blur is strongest in the middle of the change (Android 12 and newer)
            val pulse = morphPulse()
            scaleX = 1f - 0.08f * pulse   // small "breathe" in and out
            scaleY = 1f - 0.08f * pulse
            val radius = pulse * MAX_BLUR.toPx()
            renderEffect = if (radius > 0.5f) BlurEffect(radius, radius, TileMode.Clamp) else null
        }
        .drawWithContent {
            drawContent()
            if (ring != Color.Transparent) {
                // drawn double width because the outer half is clipped off
                val outline = currentShape(slot).createOutline(size, layoutDirection, this)
                drawOutline(outline, ring, style = Stroke(ringWidth.toPx() * 2))
            }
        }

/** Fixed 8-leaf clover, for chat users. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun cloverShape(): Shape = MaterialShapes.Clover8Leaf.toShape()

/** Fixed Ghost-ish, for the message card photo. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ghostShape(): Shape = MaterialShapes.Ghostish.toShape()

/** Call once per screen: new start shape on each open, and runs the 5 second timer. */
@Composable
fun RerollAvatarShapeOnOpen() {
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) {
                startIndex = (startIndex + 1 + Random.nextInt(COUNT - 1)) % COUNT
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(Unit) {
        while (true) {
            now = SystemClock.uptimeMillis()
            val wait = CYCLE_MS - MORPH_MS - now % CYCLE_MS
            if (wait > 0) delay(wait) else withFrameNanos { }
        }
    }
}
