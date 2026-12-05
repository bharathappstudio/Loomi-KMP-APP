package com.echo.loomi

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/*
 * ---------------------------------------------------------------------------------------
 *  SOFT HEADING  (Compose version of the Framer "Soft Heading" text animation)
 *  A heading that fades and rises in, letter by letter or word by word.
 *
 *  Put this file in:  app/src/main/java/com/echo/loomi/SoftHeading.kt
 *
 *  HOW TO CALL
 *  -----------
 *  1) Simplest (starts when the screen opens):
 *
 *       SoftHeading(
 *           text = "Make every heading",
 *           muted = "feel considered",          // grey part after the headline (optional)
 *           fontSize = 40.sp,
 *           modifier = Modifier.padding(24.dp)
 *       )
 *
 *  2) Word by word, with blur (smooth "coming into focus"):
 *
 *       SoftHeading(
 *           text = "Welcome to Loomi",
 *           split = SoftSplit.Word,
 *           stagger = 0.06f,
 *           blur = 8.dp
 *       )
 *
 *  3) Inside a LazyColumn, start only when it scrolls into view:
 *
 *       SoftHeading(
 *           text = "Your stories",
 *           trigger = SoftTrigger.View
 *       )
 *
 *  4) Your own colors / alignment / font:
 *
 *       SoftHeading(
 *           text = "Hello",
 *           color = Color.White,
 *           mutedColor = Color.White.copy(alpha = 0.5f),
 *           align = SoftAlign.Center,
 *           fontSize = 32.sp,
 *           fontFamily = myFontFamily
 *       )
 *
 *  Line breaks (\n) in text are kept.
 *
 *  PARAMETERS (same names as the Framer controls)
 *  ----------------------------------------------
 *   text / muted : main headline and the grey part that follows it
 *   split        : Letter or Word
 *   trigger      : Load (on screen start) or View (when scrolled into view)
 *   rise         : how far every piece travels up while fading in
 *   blur         : optional, pieces come into focus (works on Android 12+)
 *   duration     : seconds one piece takes
 *   stagger      : seconds between pieces (try 0.06 with Word)
 *   startDelay   : seconds before the first piece starts
 *   animate      : false = show the text instantly as plain text (no animation, very cheap).
 *                  Use it for old chat messages, so ONLY new messages animate.
 *   wordSpacing  : gap between words in em (0.28 normal fonts, about 0.57 for Monospace)
 *   maxTotalStagger : upper limit (seconds) for the whole letter-by-letter delay, so a long
 *                  message never animates for many seconds (default = no limit)
 *
 *  Width: with align = Left the heading is only as wide as its text (chat bubbles fit the
 *  message). Center / Right use the full available width so they can align.
 * ---------------------------------------------------------------------------------------
 */

enum class SoftSplit { Letter, Word }
enum class SoftTrigger { Load, View }
enum class SoftAlign { Left, Center, Right }

// Same easing as the Framer component: cubic-bezier(.16, 1, .3, 1)
private val SoftEase = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

private val SoftWhitespace = Regex("\\s+")
private val SoftNewline = Regex("\r?\n")

private class SoftWord(
    val glyphs: List<String>,   // letters of the word (one entry when split = Word)
    val text: String,
    val muted: Boolean,
    val first: Int              // position of its first piece in the whole sequence
)

private class SoftLayoutData(val lines: List<List<SoftWord>>, val count: Int)

/** Splits a word into letters (emoji and other surrogate pairs stay in one piece). */
private fun toGlyphs(word: String): List<String> {
    val out = ArrayList<String>(word.length)
    var i = 0
    while (i < word.length) {
        val cp = word.codePointAt(i)
        val len = Character.charCount(cp)
        out.add(word.substring(i, i + len))
        i += len
    }
    return out
}

private fun softWords(s: String): List<String> =
    s.split(SoftWhitespace).filter { it.isNotEmpty() }

/** The muted text is attached to the end of the last main line, extra muted lines follow below. */
private fun buildSoftLayout(main: String, muted: String, letters: Boolean): SoftLayoutData {
    val raw = ArrayList<List<Pair<String, Boolean>>>()
    val mainLines = if (main.isNotEmpty()) main.split(SoftNewline) else emptyList()
    val mutedLines = if (muted.isNotEmpty()) muted.split(SoftNewline) else emptyList()

    if (mainLines.isNotEmpty()) {
        mainLines.forEachIndexed { idx, line ->
            val seg = ArrayList<Pair<String, Boolean>>()
            softWords(line).forEach { seg.add(it to false) }
            if (idx == mainLines.lastIndex && mutedLines.isNotEmpty()) {
                softWords(mutedLines[0]).forEach { seg.add(it to true) }
                raw.add(seg)
                for (k in 1 until mutedLines.size) {
                    raw.add(softWords(mutedLines[k]).map { it to true })
                }
            } else {
                raw.add(seg)
            }
        }
    } else {
        mutedLines.forEach { line -> raw.add(softWords(line).map { it to true }) }
    }

    var counter = 0
    val lines = raw.map { line ->
        line.map { (w, isMuted) ->
            val glyphs = if (letters) toGlyphs(w) else listOf(w)
            val word = SoftWord(glyphs, w, isMuted, counter)
            counter += glyphs.size
            word
        }
    }
    return SoftLayoutData(lines, counter)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SoftHeading(
    text: String,
    modifier: Modifier = Modifier,
    muted: String = "",
    split: SoftSplit = SoftSplit.Letter,
    trigger: SoftTrigger = SoftTrigger.Load,
    rise: Dp = 24.dp,
    blur: Dp = 0.dp,
    duration: Float = 0.9f,
    stagger: Float = 0.018f,
    startDelay: Float = 0.1f,
    color: Color = MaterialTheme.colorScheme.onBackground,
    mutedColor: Color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f),
    align: SoftAlign = SoftAlign.Left,
    fontSize: TextUnit = 56.sp,
    fontWeight: FontWeight = FontWeight.SemiBold,
    fontFamily: FontFamily? = null,
    animate: Boolean = true,
    maxTotalStagger: Float = Float.POSITIVE_INFINITY,
    wordSpacing: Float = 0.28f
) {
    val mainText = text.trim()
    val mutedText = muted.trim()
    if (mainText.isEmpty() && mutedText.isEmpty()) return

    // No animation wanted (old messages, scrolling back) -> one plain Text, no per-letter pieces
    if (!animate) {
        SoftStaticText(
            mainText = mainText,
            mutedText = mutedText,
            color = color,
            mutedColor = mutedColor,
            align = align,
            fontSize = fontSize,
            fontWeight = fontWeight,
            fontFamily = fontFamily,
            modifier = modifier
        )
        return
    }

    val layoutData = remember(mainText, mutedText, split) {
        buildSoftLayout(mainText, mutedText, split == SoftSplit.Letter)
    }

    // "Load" starts right away, "View" waits until at least 40% of the heading is on screen
    var inView by remember { mutableStateOf(trigger == SoftTrigger.Load) }
    val screenHeightPx = with(LocalDensity.current) {
        LocalConfiguration.current.screenHeightDp.dp.toPx()
    }

    // ONE clock drives every letter, each piece just looks at its own slice of time
    val clock = remember { Animatable(0f) }
    val safeDuration = duration.coerceAtLeast(0.05f)
    // long texts speed up so the whole animation never drags on
    val gaps = (layoutData.count - 1).coerceAtLeast(0)
    val effStagger = if (gaps > 0) minOf(stagger, maxTotalStagger / gaps) else stagger
    val total = startDelay + gaps * effStagger + safeDuration

    LaunchedEffect(inView, layoutData, total) {
        clock.snapTo(0f)
        if (inView) {
            clock.animateTo(
                total,
                tween((total * 1000f).toInt().coerceAtLeast(1), easing = LinearEasing)
            )
        }
    }

    val spaceWidth = with(LocalDensity.current) { fontSize.toDp() * wordSpacing }
    val lineAlignment = when (align) {
        SoftAlign.Left -> Alignment.Start
        SoftAlign.Center -> Alignment.CenterHorizontally
        SoftAlign.Right -> Alignment.End
    }
    val style = TextStyle(
        fontSize = fontSize,
        fontWeight = fontWeight,
        fontFamily = fontFamily,
        lineHeight = fontSize * 1.05f,
        letterSpacing = (-0.03f).em
    )
    val fullText = "$mainText $mutedText".trim()

    Column(
        modifier = modifier
            .clearAndSetSemantics { contentDescription = fullText }   // screen readers read it as one sentence
            .onGloballyPositioned { coords ->
                if (!inView) {
                    val b = coords.boundsInWindow()
                    val h = b.height
                    if (h > 0f) {
                        val visible = minOf(b.bottom, screenHeightPx) - maxOf(b.top, 0f)
                        if (visible / h >= 0.4f) inView = true
                    }
                }
            },
        horizontalAlignment = when (align) {
            SoftAlign.Left -> Alignment.Start
            SoftAlign.Center -> Alignment.CenterHorizontally
            SoftAlign.Right -> Alignment.End
        }
    ) {
        layoutData.lines.forEach { line ->
            FlowRow(
                // Left = only as wide as the text (bubble fits the message); Center/Right need full width
                modifier = if (align == SoftAlign.Left) Modifier else Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spaceWidth, lineAlignment)
            ) {
                line.forEach { word ->
                    val pieceColor = if (word.muted) mutedColor else color
                    if (split == SoftSplit.Letter) {
                        // letters of one word stay together, the line breaks only between words
                        Row {
                            word.glyphs.forEachIndexed { c, glyph ->
                                SoftPiece(
                                    glyph = glyph,
                                    index = word.first + c,
                                    clock = clock,
                                    style = style,
                                    color = pieceColor,
                                    rise = rise,
                                    blur = blur,
                                    startDelay = startDelay,
                                    stagger = effStagger,
                                    duration = safeDuration
                                )
                            }
                        }
                    } else {
                        SoftPiece(
                            glyph = word.text,
                            index = word.first,
                            clock = clock,
                            style = style,
                            color = pieceColor,
                            rise = rise,
                            blur = blur,
                            startDelay = startDelay,
                            stagger = effStagger,
                            duration = safeDuration
                        )
                    }
                }
            }
        }
    }
}

/** Same look as the animated heading, but drawn instantly as ONE Text. */
@Composable
private fun SoftStaticText(
    mainText: String,
    mutedText: String,
    color: Color,
    mutedColor: Color,
    align: SoftAlign,
    fontSize: TextUnit,
    fontWeight: FontWeight,
    fontFamily: FontFamily?,
    modifier: Modifier = Modifier
) {
    val annotated = remember(mainText, mutedText, mutedColor) {
        fun clean(s: String) = s.split(SoftNewline).joinToString("\n") { softWords(it).joinToString(" ") }
        buildAnnotatedString {
            append(clean(mainText))
            if (mutedText.isNotEmpty()) {
                if (mainText.isNotEmpty()) append(" ")
                withStyle(SpanStyle(color = mutedColor)) { append(clean(mutedText)) }
            }
        }
    }
    Text(
        text = annotated,
        modifier = modifier,
        color = color,
        style = TextStyle(
            fontSize = fontSize,
            fontWeight = fontWeight,
            fontFamily = fontFamily,
            lineHeight = fontSize * 1.05f,
            letterSpacing = (-0.03f).em,
            textAlign = when (align) {
                SoftAlign.Left -> TextAlign.Start
                SoftAlign.Center -> TextAlign.Center
                SoftAlign.Right -> TextAlign.End
            }
        )
    )
}

@Composable
private fun SoftPiece(
    glyph: String,
    index: Int,
    clock: Animatable<Float, AnimationVector1D>,
    style: TextStyle,
    color: Color,
    rise: Dp,
    blur: Dp,
    startDelay: Float,
    stagger: Float,
    duration: Float
) {
    Text(
        text = glyph,
        style = style,
        color = color,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier.graphicsLayer {
            // progress of THIS piece (0 = waiting, 1 = done), read in the layer phase = no recomposition
            val local = ((clock.value - startDelay - index * stagger) / duration).coerceIn(0f, 1f)
            val e = SoftEase.transform(local)
            alpha = e
            translationY = (1f - e) * rise.toPx()
            if (blur > 0.dp && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val r = (1f - e) * blur.toPx()
                renderEffect = if (r > 0.5f) BlurEffect(r, r, TileMode.Decal) else null
            }
        }
    )
}
