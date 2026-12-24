package com.echo.loomi

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.InfiniteTransition
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.StartOffsetType
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp

/*
 * ---------------------------------------------------------------------------------------
 *  MONO LOADERS  (Compose version of the Framer "Mono Loaders" component)
 *
 *  Put this file in:  app/src/main/java/com/echo/loomi/MonoLoaders.kt
 *
 *  HOW TO CALL
 *  -----------
 *  1) Simplest:
 *
 *       MonoLoader()                                   // Triad, grey, 40.dp
 *
 *  2) Choose the animation, color and size:
 *
 *       MonoLoader(
 *           animation = MonoLoaderType.Pulse,
 *           color = Color(0xFF81C995),
 *           size = 48.dp
 *       )
 *
 *  3) Show it only while something is loading (center of the screen):
 *
 *       if (isLoading) {
 *           Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
 *               MonoLoader(animation = MonoLoaderType.PixelGrid, color = MaterialTheme.colorScheme.primary)
 *           }
 *       }
 *
 *  4) Replace the profile LoadingIndicator in MainActivity (top-left circle):
 *
 *       if (loading) {
 *           MonoLoader(
 *               animation = MonoLoaderType.Triad,
 *               color = Color.Black,
 *               size = 30.dp,
 *               speed = 0.9f
 *           )
 *       }
 *
 *  All five styles:  Triad | Shift | Rhythm | Pulse | PixelGrid
 *
 *  PARAMETERS (same names as the Framer controls)
 *  ----------------------------------------------
 *   animation : which loader (MonoLoaderType)
 *   color     : color of the dots / bars / pixels
 *   size      : outer size of the loader
 *   speed     : seconds for ONE full cycle (same as Framer: smaller number = faster). min 0.2
 *   gap       : space between the dots / bars  (Shift, Rhythm, Pulse, PixelGrid)
 *   reverse   : Shift only, the wave runs right -> left
 * ---------------------------------------------------------------------------------------
 */

enum class MonoLoaderType { Triad, Shift, Rhythm, Pulse, PixelGrid }

// CSS "ease-in-out" = cubic-bezier(0.42, 0, 0.58, 1)
private val MonoEaseInOut = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)

@Composable
fun MonoLoader(
    modifier: Modifier = Modifier,
    animation: MonoLoaderType = MonoLoaderType.Triad,
    color: Color = Color(0xFF999999),
    size: Dp = 40.dp,
    speed: Float = 1f,
    gap: Dp = 6.dp,
    reverse: Boolean = false
) {
    val cycleMs = (speed.coerceAtLeast(0.2f) * 1000f).toInt()
    val transition = rememberInfiniteTransition(label = "mono_loader")

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        when (animation) {
            MonoLoaderType.Triad -> TriadLoader(transition, cycleMs, color, size)
            MonoLoaderType.Shift -> ShiftLoader(transition, cycleMs, color, size, gap, reverse)
            MonoLoaderType.Rhythm -> RhythmLoader(transition, cycleMs, color, size, gap)
            MonoLoaderType.Pulse -> PulseLoader(transition, cycleMs, color, size, gap)
            MonoLoaderType.PixelGrid -> PixelGridLoader(transition, cycleMs, color, size, gap)
        }
    }
}

/**
 * One looping value 0 -> 1 -> 0 (a full cycle takes [cycleMs]).
 * Every element gets its own start offset (index * cycleMs * delayFraction) so they ripple one after another.
 * The offset is "fast forwarded" so the loader looks alive from the very first frame.
 */
@Composable
private fun InfiniteTransition.phase(
    cycleMs: Int,
    delayFraction: Float,
    index: Int,
    label: String
): State<Float> {
    val half = (cycleMs / 2).coerceAtLeast(1)
    return animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = half, easing = MonoEaseInOut),
            repeatMode = RepeatMode.Reverse,
            initialStartOffset = StartOffset(
                offsetMillis = (index * cycleMs * delayFraction).toInt(),
                offsetType = StartOffsetType.FastForward
            )
        ),
        label = label
    )
}

/* TRIAD: three dots in a compact triangle, they breathe one after another */
@Composable
private fun TriadLoader(transition: InfiniteTransition, cycleMs: Int, color: Color, size: Dp) {
    val box = size * 0.5f
    val dot = size * 0.16f
    val spots = listOf(0.50f to 0.18f, 0.28f to 0.72f, 0.72f to 0.72f)
    val phases = List(3) { i -> transition.phase(cycleMs, 0.18f, i, "triad$i") }

    Box(modifier = Modifier.size(box)) {
        spots.forEachIndexed { i, (fx, fy) ->
            val v = phases[i]
            Box(
                modifier = Modifier
                    .offset(x = box * fx - dot / 2f, y = box * fy - dot / 2f)
                    .size(dot)
                    .graphicsLayer {
                        val p = v.value
                        alpha = lerp(0.4f, 1f, p)
                        val s = lerp(0.7f, 1f, p)
                        scaleX = s
                        scaleY = s
                    }
                    .background(color, CircleShape)
            )
        }
    }
}

/* SHIFT: three dots slide left / right while fading */
@Composable
private fun ShiftLoader(
    transition: InfiniteTransition,
    cycleMs: Int,
    color: Color,
    size: Dp,
    gap: Dp,
    reverse: Boolean
) {
    val dot = size * 0.16f
    val phases = List(3) { i ->
        transition.phase(cycleMs, 0.15f, if (reverse) 2 - i else i, "shift$i")
    }

    Row(
        horizontalArrangement = Arrangement.spacedBy(gap),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (i in 0 until 3) {
            val v = phases[i]
            Box(
                modifier = Modifier
                    .size(dot)
                    .graphicsLayer {
                        val p = v.value
                        translationX = lerp(-0.3f, 0.3f, p) * dot.toPx()
                        alpha = lerp(0.35f, 1f, p)
                    }
                    .background(color, CircleShape)
            )
        }
    }
}

/* RHYTHM: four bars that grow and shrink like an equalizer */
@Composable
private fun RhythmLoader(
    transition: InfiniteTransition,
    cycleMs: Int,
    color: Color,
    size: Dp,
    gap: Dp
) {
    val phases = List(4) { i -> transition.phase(cycleMs, 0.15f, i, "rhythm$i") }

    Row(
        modifier = Modifier.height(size * 0.65f),
        horizontalArrangement = Arrangement.spacedBy(gap),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (i in 0 until 4) {
            val v = phases[i]
            Box(
                modifier = Modifier
                    .width(size * 0.12f)
                    .height(size * 0.55f)
                    .graphicsLayer {
                        val p = v.value
                        scaleY = lerp(0.35f, 1f, p)
                        alpha = lerp(0.35f, 1f, p)
                    }
                    .background(color, RoundedCornerShape(size * 0.06f))
            )
        }
    }
}

/* PULSE: three dots that pulse (scale + fade) */
@Composable
private fun PulseLoader(
    transition: InfiniteTransition,
    cycleMs: Int,
    color: Color,
    size: Dp,
    gap: Dp
) {
    val dot = size * 0.16f
    val phases = List(3) { i -> transition.phase(cycleMs, 0.2f, i, "pulse$i") }

    Row(
        horizontalArrangement = Arrangement.spacedBy(gap),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (i in 0 until 3) {
            val v = phases[i]
            Box(
                modifier = Modifier
                    .size(dot)
                    .graphicsLayer {
                        val p = v.value
                        val s = lerp(0.65f, 1f, p)
                        scaleX = s
                        scaleY = s
                        alpha = lerp(0.3f, 1f, p)
                    }
                    .background(color, CircleShape)
            )
        }
    }
}

/* PIXEL GRID: 3 x 3 squares that light up in a wave */
@Composable
private fun PixelGridLoader(
    transition: InfiniteTransition,
    cycleMs: Int,
    color: Color,
    size: Dp,
    gap: Dp
) {
    val grid = size * 0.72f
    val cellGap = gap * 0.5f
    val cell = ((grid.value - cellGap.value * 2f) / 3f).coerceAtLeast(1f).dp
    val phases = List(9) { i -> transition.phase(cycleMs, 0.1f, i, "pixel$i") }

    Column(verticalArrangement = Arrangement.spacedBy(cellGap)) {
        for (r in 0 until 3) {
            Row(horizontalArrangement = Arrangement.spacedBy(cellGap)) {
                for (c in 0 until 3) {
                    val v = phases[r * 3 + c]
                    Box(
                        modifier = Modifier
                            .size(cell)
                            .graphicsLayer {
                                val p = v.value
                                alpha = lerp(0.2f, 1f, p)
                                val s = lerp(0.7f, 1f, p)
                                scaleX = s
                                scaleY = s
                            }
                            .background(color, RoundedCornerShape(size * 0.04f))
                    )
                }
            }
        }
    }
}