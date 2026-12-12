package com.echo.loomi

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.sin

/*
 * ---------------------------------------------------------------------------------------
 *  MODERN TEXT  (modern text animations, same style as MonoLoaders.kt)
 *
 *  Put this file in:  app/src/main/java/com/echo/loomi/ModernText.kt
 *  (the Reveal style uses your SoftHeading.kt, which is already in the project)
 *
 *  FIVE STYLES
 *  -----------
 *   Reveal     words come into focus one after another (blur + soft rise + fade).
 *              Best for chat messages. Plays once, when the message appears.
 *   Typewriter letters are typed one by one. Plays once.
 *   Shimmer    a soft light sweeps over the text, loops. Best for "typing…", "loading…".
 *   Wave       letters move up and down like a wave, loops. Short text only (one line).
 *   Gradient   Google colours flow through the text, loops. Titles, short labels.
 *
 *  HOW TO CALL
 *  -----------
 *   ModernText("Hello there")                                    // Reveal, plays once
 *
 *   ModernText(
 *       text = "typing",
 *       animation = ModernTextType.Shimmer,
 *       color = Color(0xFF34A853),
 *       fontSize = 12.sp
 *   )
 *
 *   // old messages, scrolling back: no animation, plain text
 *   ModernText(text = message, animate = false)
 *
 *  PARAMETERS
 *  ----------
 *   animation : which style (ModernTextType)
 *   color     : text colour (Gradient ignores it and uses [gradient])
 *   speed     : 1f = normal. Bigger = slower, smaller = faster (min 0.3)
 *   animate   : false = plain text, no animation at all
 *   gradient  : colours for the Gradient style (first and last should be the same colour)
 * ---------------------------------------------------------------------------------------
 */

enum class ModernTextType { Reveal, Typewriter, Shimmer, Wave, Gradient }

private val ModernTextGoogleColors = listOf(
    Color(0xFF4285F4), // blue
    Color(0xFFEA4335), // red
    Color(0xFFFBBC04), // yellow
    Color(0xFF34A853), // green
    Color(0xFF4285F4)  // blue again, so the loop has no jump
)

@Composable
fun ModernText(
    text: String,
    modifier: Modifier = Modifier,
    animation: ModernTextType = ModernTextType.Reveal,
    color: Color = LocalContentColor.current,
    fontSize: TextUnit = 15.sp,
    fontWeight: FontWeight = FontWeight.Medium,
    fontFamily: FontFamily? = null,
    speed: Float = 1f,
    animate: Boolean = true,
    gradient: List<Color> = ModernTextGoogleColors
) {
    if (text.isEmpty()) return
    val sp = speed.coerceAtLeast(0.3f)
    val style = TextStyle(
        color = color,
        fontSize = fontSize,
        fontWeight = fontWeight,
        fontFamily = fontFamily
    )

    // Reveal uses SoftHeading, which also draws plain text when animate = false
    if (animation == ModernTextType.Reveal) {
        SoftHeading(
            text = text,
            modifier = modifier,
            split = SoftSplit.Word,
            rise = 8.dp,
            blur = 6.dp,                   // words come into focus (Android 12+)
            duration = 0.55f * sp,
            stagger = 0.05f,
            startDelay = 0.02f,
            maxTotalStagger = 0.6f,        // long messages never take long
            color = color,
            fontSize = fontSize,
            fontWeight = fontWeight,
            fontFamily = fontFamily,
            animate = animate
        )
        return
    }

    if (!animate) {
        Text(text = text, modifier = modifier, style = style)
        return
    }

    when (animation) {
        ModernTextType.Typewriter -> TypewriterText(text, modifier, style, sp)
        ModernTextType.Shimmer -> ShimmerText(text, modifier, style, sp)
        ModernTextType.Wave -> WaveText(text, modifier, style, sp)
        ModernTextType.Gradient -> GradientText(text, modifier, style, sp, gradient)
        ModernTextType.Reveal -> Unit
    }
}

/* TYPEWRITER: the letters are typed one by one. The size is fixed from the start, so nothing jumps. */
@Composable
private fun TypewriterText(text: String, modifier: Modifier, style: TextStyle, speed: Float) {
    val total = text.length
    val progress = remember(text) { Animatable(0f) }
    LaunchedEffect(text) {
        progress.snapTo(0f)
        progress.animateTo(
            targetValue = total.toFloat(),
            animationSpec = tween(
                durationMillis = (total * 24 * speed).toInt().coerceIn(250, 2200),
                easing = LinearEasing
            )
        )
    }
    // only changes when a new letter appears, so it does not redraw every frame
    val shown by remember(text) { derivedStateOf { progress.value.toInt().coerceIn(0, total) } }
    val annotated = remember(text, shown) {
        buildAnnotatedString {
            append(text.substring(0, shown))
            withStyle(SpanStyle(color = Color.Transparent)) { append(text.substring(shown)) }
        }
    }
    Text(text = annotated, modifier = modifier, style = style)
}

/* SHIMMER: a soft band of light sweeps over the text again and again */
@Composable
private fun ShimmerText(text: String, modifier: Modifier, style: TextStyle, speed: Float) {
    val transition = rememberInfiniteTransition(label = "text_shimmer")
    val sweep by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween((1400 * speed).toInt(), easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "sweep"
    )
    val base = style.color
    Text(
        text = text,
        style = style.copy(color = base.copy(alpha = 0.5f)),
        modifier = modifier
            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
            .drawWithContent {
                drawContent()
                val w = size.width.coerceAtLeast(1f)
                val band = w * 0.5f
                val start = -band + (w + band) * sweep
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(Color.Transparent, base, Color.Transparent),
                        start = Offset(start, 0f),
                        end = Offset(start + band, 0f)
                    ),
                    blendMode = BlendMode.SrcAtop   // light only lands on the letters
                )
            }
    )
}

/* WAVE: every letter moves up and down a little, one after another. One line, short text. */
@Composable
private fun WaveText(text: String, modifier: Modifier, style: TextStyle, speed: Float) {
    val transition = rememberInfiniteTransition(label = "text_wave")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween((1200 * speed).toInt(), easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "phase"
    )
    Row(modifier = modifier) {
        text.forEachIndexed { i, ch ->
            Text(
                text = ch.toString(),
                style = style,
                modifier = Modifier.graphicsLayer {
                    val s = sin(phase - i * 0.55f)
                    translationY = -s * 3.dp.toPx()
                    alpha = 0.6f + 0.4f * ((s + 1f) / 2f)
                }
            )
        }
    }
}

/* GRADIENT: colours flow through the letters */
@Composable
private fun GradientText(
    text: String,
    modifier: Modifier,
    style: TextStyle,
    speed: Float,
    colors: List<Color>
) {
    val transition = rememberInfiniteTransition(label = "text_gradient")
    val flow by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween((2600 * speed).toInt(), easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "flow"
    )
    Text(
        text = text,
        style = style.copy(color = Color.Black),   // only the shape of the letters is used
        modifier = modifier
            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
            .drawWithContent {
                drawContent()
                val w = size.width.coerceAtLeast(1f)
                val shift = w * flow
                drawRect(
                    brush = Brush.linearGradient(
                        colors = colors,
                        start = Offset(shift, 0f),
                        end = Offset(shift + w, 0f),
                        tileMode = TileMode.Repeated
                    ),
                    blendMode = BlendMode.SrcIn      // colours only on the letters
                )
            }
    )
}
