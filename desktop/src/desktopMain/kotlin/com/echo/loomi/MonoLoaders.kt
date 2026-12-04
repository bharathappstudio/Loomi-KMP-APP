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

enum class MonoLoaderType { Triad, Shift, Rhythm, Pulse, PixelGrid }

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
