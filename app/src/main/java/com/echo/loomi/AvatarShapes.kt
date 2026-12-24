package com.echo.loomi

import android.os.Build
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
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

private const val COUNT = 6
private const val CYCLE_MS = 8000L          // change once every 8 seconds
private const val MORPH_MS = 2200L          // duration of the morph + spin
private const val ROTATION_TURNS = 0.5f     // M3 Expressive subtle spin per morph

private val MAX_BLUR = 10.dp                // subtle mid-morph blur (Android 12+)

private var startIndex by mutableIntStateOf(Random.nextInt(COUNT))
private var now by mutableLongStateOf(SystemClock.uptimeMillis())

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private val shapes: List<androidx.graphics.shapes.RoundedPolygon> by lazy {
    listOf(
        MaterialShapes.Cookie4Sided,
        MaterialShapes.Clover8Leaf,
        MaterialShapes.Bun,
        MaterialShapes.Arrow,
        MaterialShapes.Clover4Leaf,
        MaterialShapes.Pentagon
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private val morphs: List<Morph> by lazy {
    List(COUNT) { i -> Morph(shapes[i], shapes[(i + 1) % COUNT]) }
}

// Quintic smootherstep (0 -> 1) for M3-like deceleration
private fun smootherStep(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return x * x * x * (x * (x * 6f - 15f) + 10f)
}

private fun morphProgress(cycleTimeMs: Long): Float {
    val elapsedInCycle = cycleTimeMs % CYCLE_MS
    val morphStart = CYCLE_MS - MORPH_MS
    if (elapsedInCycle < morphStart) return 0f
    val raw = (elapsedInCycle - morphStart).toFloat() / MORPH_MS.toFloat()
    return smootherStep(raw)
}

// 0 -> 1 -> 0 envelope for subtle scale/blur during the morph window
private fun morphPulse(progress: Float): Float {
    if (progress <= 0f || progress >= 1f) return 0f
    val s = sin(progress * PI.toFloat())
    return s * s
}

private class MorphShape(
    private val morph: Morph,
    private val progress: Float,
    private val rotationTurns: Float = ROTATION_TURNS
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density
    ): Outline {
        val angle = progress * rotationTurns * 2f * PI.toFloat()
        val cosA = cos(angle)
        val sinA = sin(angle)

        fun rotX(px: Float, py: Float): Float {
            val dx = px - 0.5f
            val dy = py - 0.5f
            return (0.5f + dx * cosA - dy * sinA) * size.width
        }

        fun rotY(px: Float, py: Float): Float {
            val dx = px - 0.5f
            val dy = py - 0.5f
            return (0.5f + dx * sinA + dy * cosA) * size.height
        }

        val path = Path()
        val cubics = morph.asCubics(progress)
        cubics.forEachIndexed { i, c ->
            if (i == 0) {
                path.moveTo(rotX(c.anchor0X, c.anchor0Y), rotY(c.anchor0X, c.anchor0Y).let {
                    rotY(c.anchor0X, c.anchor0Y)
                })
                // Fix: use anchor0Y for Y
                path.reset()
                path.moveTo(rotX(c.anchor0X, c.anchor0Y), rotY(c.anchor0X, c.anchor0Y))
            }
            path.cubicTo(
                rotX(c.control0X, c.control0Y), rotY(c.control0X, c.control0Y),
                rotX(c.control1X, c.control1Y), rotY(c.control1X, c.control1Y),
                rotX(c.anchor1X, c.anchor1Y), rotY(c.anchor1X, c.anchor1Y)
            )
        }
        path.close()
        return Outline.Generic(path)
    }
}

private fun currentShape(slot: Int, currentTimeMs: Long): Shape {
    val cycleCount = currentTimeMs / CYCLE_MS
    val progress = morphProgress(currentTimeMs)
    val morphIndex = ((startIndex + slot + cycleCount) % COUNT).toInt()
    return MorphShape(morphs[morphIndex], progress)
}

/** Clips to a shape that morphs smoothly once every 8 seconds. */
fun Modifier.autoShape(
    slot: Int,
    ring: Color = Color.Transparent,
    ringWidth: Dp = 2.dp
): Modifier = this
    .graphicsLayer {
        val t = now
        val progress = morphProgress(t)
        val pulse = morphPulse(progress)

        shape = currentShape(slot, t)
        clip = true

        val scale = 1f - 0.05f * pulse
        scaleX = scale
        scaleY = scale

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val radius = pulse * MAX_BLUR.toPx()
            renderEffect = if (radius > 0.5f) {
                BlurEffect(radius, radius, TileMode.Clamp)
            } else {
                null
            }
        }
    }
    .drawWithContent {
        drawContent()
        if (ring != Color.Transparent) {
            val outline = currentShape(slot, now).createOutline(size, layoutDirection, this)
            drawOutline(outline, ring, style = Stroke(ringWidth.toPx() * 2f))
        }
    }

/** Fixed 8-leaf clover, for chat users. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun cloverShape(): Shape = MaterialShapes.Clover8Leaf.toShape()

/** Call once per screen: picks a new start shape on open and drives the 8-second clock. */
@Composable
fun RerollAvatarShapeOnOpen() {
    val owner = LocalLifecycleOwner.current

    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) {
                startIndex = (startIndex + 1 + Random.nextInt(COUNT - 1)) % COUNT
                now = SystemClock.uptimeMillis()
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val current = SystemClock.uptimeMillis()
                now = current

                val elapsed = current % CYCLE_MS
                val morphStart = CYCLE_MS - MORPH_MS

                if (elapsed >= morphStart) {
                    withFrameNanos { }
                } else {
                    delay(morphStart - elapsed)
                }
            }
        }
    }
}
