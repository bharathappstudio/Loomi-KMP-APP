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
import kotlin.math.sin
import kotlin.random.Random

private const val COUNT = 6
private const val CYCLE_MS = 5000L   // change every 5 seconds
private const val MORPH_MS = 800L    // length of the change animation

private val MAX_BLUR = 8.dp       // raise for more blur

private var startIndex by mutableIntStateOf(Random.nextInt(COUNT))
private var now by mutableLongStateOf(SystemClock.uptimeMillis())

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private val morphs: List<Morph> by lazy {
    val shapes = listOf(
        MaterialShapes.Cookie4Sided, MaterialShapes.Clover8Leaf, MaterialShapes.Bun,
        MaterialShapes.Arrow, MaterialShapes.Clover4Leaf, MaterialShapes.Sunny
    )
    List(COUNT) { Morph(shapes[it], shapes[(it + 1) % COUNT]) }
}

private fun morphProgress(): Float =
    ((now % CYCLE_MS - (CYCLE_MS - MORPH_MS)).toFloat() / MORPH_MS).coerceIn(0f, 1f)

private class MorphShape(private val morph: Morph, private val progress: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val path = Path()
        val w = size.width
        val h = size.height
        morph.asCubics(progress).forEachIndexed { i, c ->
            if (i == 0) path.moveTo(c.anchor0X * w, c.anchor0Y * h)
            path.cubicTo(
                c.control0X * w, c.control0Y * h,
                c.control1X * w, c.control1Y * h,
                c.anchor1X * w, c.anchor1Y * h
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
            val radius = sin(morphProgress() * PI.toFloat()) * MAX_BLUR.toPx()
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
