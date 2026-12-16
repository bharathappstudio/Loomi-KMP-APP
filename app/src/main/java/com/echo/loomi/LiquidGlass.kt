package com.echo.loomi

// =====================================================================================
//  LIQUID GLASS  (Compose port of the "GlassSurface" idea: blur + edge refraction +
//  chromatic aberration + light rim)
//
//  How it works
//  ------------
//  1. Put   Modifier.liquidBackdropSource(backdrop)   on the content that scrolls BEHIND
//     the glass (your list, your wallpaper ...). It is drawn normally AND recorded.
//  2. Put   Modifier.liquidGlass(shape, style, backdrop)   on any glass element that sits
//     ABOVE that content (nav bar, input bar, buttons ...). It cuts the recorded picture
//     out under itself, blurs it, bends it at the edges (refraction), splits the colours
//     a little (chromatic aberration) and draws the light rim on top.
//
//  RULES
//  -----
//  * The glass element must be a SIBLING above the source, never a child inside it.
//    (If you do it by mistake it is detected and simply drawn as plain frosted glass.)
//  * backdrop = null  ->  "frosted" glass: tint + rim + sheen, no background sampling.
//    Use it for things that sit on a flat colour, on a camera view, or inside a list.
//
//  Android versions
//  ----------------
//  * 13+  (API 33) : blur + refraction + chromatic aberration   (AGSL shader)
//  * 12   (API 31) : blur + rim light
//  * older         : frosted tint + rim light
// =====================================================================================

import android.annotation.SuppressLint
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import androidx.compose.ui.graphics.RenderEffect as ComposeRenderEffect

// -------------------------------------------------------------------------------------
//  Style
// -------------------------------------------------------------------------------------

@Immutable
data class LiquidGlassStyle(
    /** blur of the picture behind the glass */
    val blur: Dp = 10.dp,
    /** how far the glass edge bends the picture behind it (0 = no refraction) */
    val refraction: Dp = 10.dp,
    /** width of the bending rim, measured from the edge inwards */
    val bevel: Dp = 14.dp,
    /** chromatic aberration: 0 = off, 0.35 = nice, 1 = very strong */
    val aberration: Float = 0.35f,
    /** colour boost of the picture behind the glass (1 = unchanged) */
    val saturation: Float = 1.5f,
    /** colour laid over the glass (also tints it) */
    val tint: Color = Color.White.copy(alpha = 0.12f),
    /** colour used instead of [tint] when there is nothing to look through (frosted mode), so text stays readable */
    val frostTint: Color = Color.White.copy(alpha = 0.34f),
    /** the two lit corners of the rim */
    val rimLight: Color = Color.White.copy(alpha = 0.70f),
    /** the dim part of the rim */
    val rimShade: Color = Color.White.copy(alpha = 0.08f),
    val rimWidth: Dp = 1.dp,
    /** soft white light on the upper half (0 = none) */
    val sheen: Float = 0.14f,
    /** faint rainbow line just inside the rim (0 = none) */
    val prism: Float = 0.20f,
    val shadow: Dp = 0.dp,
    val shadowColor: Color = Color.Black.copy(alpha = 0.30f),
    /** colour for text and icons that sit on this glass */
    val onGlass: Color = Color.White
) {
    /** smaller bending for small buttons */
    fun compact() = copy(blur = 6.dp, refraction = 6.dp, bevel = 10.dp)
}

fun liquidGlassStyle(isDark: Boolean, accent: Color? = null): LiquidGlassStyle {
    val base = if (isDark) {
        LiquidGlassStyle(
            tint = Color(0xFF16161B).copy(alpha = 0.30f),
            frostTint = Color(0xFF202026).copy(alpha = 0.72f),
            rimLight = Color.White.copy(alpha = 0.62f),
            rimShade = Color.White.copy(alpha = 0.07f),
            sheen = 0.12f,
            shadow = 0.dp,
            onGlass = Color.White
        )
    } else {
        LiquidGlassStyle(
            tint = Color(0xFFF1F4FA).copy(alpha = 0.40f),
            frostTint = Color(0xFFF7F9FD).copy(alpha = 0.78f),
            rimLight = Color.White.copy(alpha = 0.95f),
            rimShade = Color.Black.copy(alpha = 0.13f),
            sheen = 0.30f,
            prism = 0.16f,
            shadow = 5.dp,
            shadowColor = Color(0xFF1B2540).copy(alpha = 0.22f),
            onGlass = Color(0xFF15151A)
        )
    }
    if (accent == null) return base
    return base.copy(
        tint = lerp(base.tint, accent.copy(alpha = base.tint.alpha + 0.12f), 0.45f),
        frostTint = lerp(base.frostTint, accent.copy(alpha = base.frostTint.alpha), 0.25f)
    )
}

@Composable
fun rememberLiquidGlassStyle(
    isDark: Boolean = isSystemInDarkTheme(),
    accent: Color? = null
): LiquidGlassStyle = remember(isDark, accent) { liquidGlassStyle(isDark, accent) }

// -------------------------------------------------------------------------------------
//  Backdrop (the picture that the glass looks through)
// -------------------------------------------------------------------------------------

@Stable
class LiquidBackdrop internal constructor(internal val layer: GraphicsLayer) {
    internal var coordinates: LayoutCoordinates? = null
    internal var recording: Boolean = false
    internal var lastPos: Offset = Offset.Unspecified
    internal var tick by mutableIntStateOf(0)
}

@Composable
fun rememberLiquidBackdrop(): LiquidBackdrop {
    val layer = rememberGraphicsLayer()
    return remember(layer) { LiquidBackdrop(layer) }
}

/** Mark the content that scrolls behind the glass. Glass must NOT be inside this content. */
fun Modifier.liquidBackdropSource(backdrop: LiquidBackdrop): Modifier = this
    .onGloballyPositioned { c ->
        backdrop.coordinates = c
        val p = c.positionInRoot()
        if (p != backdrop.lastPos) {
            backdrop.lastPos = p
            backdrop.tick++
        }
    }
    .drawWithContent {
        backdrop.recording = true
        try {
            backdrop.layer.record { this@drawWithContent.drawContent() }
        } finally {
            backdrop.recording = false
        }
        drawLayer(backdrop.layer)
    }

// -------------------------------------------------------------------------------------
//  AGSL shader (Android 13+): edge refraction + chromatic aberration + saturation
// -------------------------------------------------------------------------------------

private const val LIQUID_GLASS_AGSL = """
uniform shader content;
uniform float2 size;        // glass size in px
uniform float2 origin;      // where the glass starts inside the (bigger) recorded layer
uniform float radius;       // corner radius in px
uniform float bevel;        // width of the bending rim in px
uniform float refraction;   // how far the rim bends the picture in px
uniform float aberration;   // colour split
uniform float saturation;

float sdRoundRect(float2 p, float2 halfSize, float r) {
    float2 q = abs(p) - halfSize + float2(r, r);
    return min(max(q.x, q.y), 0.0) + length(max(q, float2(0.0, 0.0))) - r;
}

half4 main(float2 fragCoord) {
    float2 halfSize = size * 0.5;
    float2 p = fragCoord - origin - halfSize;
    float r = min(radius, min(halfSize.x, halfSize.y));
    float d = sdRoundRect(p, halfSize, r);

    // outward normal = gradient of the distance field
    float2 ex = float2(1.0, 0.0);
    float2 ey = float2(0.0, 1.0);
    float2 n = float2(
        sdRoundRect(p + ex, halfSize, r) - sdRoundRect(p - ex, halfSize, r),
        sdRoundRect(p + ey, halfSize, r) - sdRoundRect(p - ey, halfSize, r));
    float nl = length(n);
    n = nl > 0.0001 ? n / nl : float2(0.0, 0.0);

    // 1 on the very edge, 0 deep inside; cubic = thin, strong rim
    float depth = clamp(-d / bevel, 0.0, 1.0);
    float rim = 1.0 - depth;
    rim = rim * rim * rim;
    float2 shift = n * rim * refraction;

    float2 offR = shift * (1.0 + aberration);
    float2 offG = shift;
    float2 offB = shift * (1.0 - aberration);

    half4 cR = content.eval(fragCoord + offR);
    half4 cG = content.eval(fragCoord + offG);
    half4 cB = content.eval(fragCoord + offB);

    float3 rgb = float3(cR.r, cG.g, cB.b);
    float lum = dot(rgb, float3(0.2126, 0.7152, 0.0722));
    rgb = mix(float3(lum, lum, lum), rgb, saturation);
    return half4(half3(rgb), cG.a);
}
"""

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class RefractionShader {
    private val shader = RuntimeShader(LIQUID_GLASS_AGSL)

    fun build(
        size: Size,
        origin: Float,
        radius: Float,
        bevel: Float,
        refraction: Float,
        aberration: Float,
        saturation: Float,
        blur: Float
    ): RenderEffect {
        shader.setFloatUniform("size", size.width, size.height)
        shader.setFloatUniform("origin", origin, origin)
        shader.setFloatUniform("radius", radius)
        shader.setFloatUniform("bevel", max(bevel, 1f))
        shader.setFloatUniform("refraction", refraction)
        shader.setFloatUniform("aberration", aberration)
        shader.setFloatUniform("saturation", saturation)
        val bend = RenderEffect.createRuntimeShaderEffect(shader, "content")
        if (blur <= 0.5f) return bend
        // blur first (inner), then bend the blurred picture (outer)
        val soften = RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP)
        return RenderEffect.createChainEffect(bend, soften)
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun createRefractionShader(): Any? = try {
    RefractionShader()
} catch (_: Throwable) {
    null // this phone rejected the shader -> blur only
}

@SuppressLint("NewApi")
@RequiresApi(Build.VERSION_CODES.S)
private fun glassRenderEffect(
    shader: Any?,
    size: Size,
    bleed: Float,
    radius: Float,
    bevel: Float,
    refraction: Float,
    aberration: Float,
    saturation: Float,
    blur: Float
): ComposeRenderEffect {
    val effect: RenderEffect? = when {
        shader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
            (shader as RefractionShader).build(size, bleed, radius, bevel, refraction, aberration, saturation, blur)
        blur > 0.5f -> RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP)
        else -> null
    }
    return (effect ?: RenderEffect.createOffsetEffect(0f, 0f)).asComposeRenderEffect()
}

// -------------------------------------------------------------------------------------
//  The glass modifier
// -------------------------------------------------------------------------------------

private class GlassNode {
    var coordinates: LayoutCoordinates? = null
    var lastPos: Offset = Offset.Unspecified
        var shader: Any? = null
    var shaderTried: Boolean = false
}

private val NoPress: () -> Float = { 0f }

private fun Outline.asPath(): Path = when (this) {
    is Outline.Rectangle -> Path().apply { addRect(rect) }
    is Outline.Rounded -> Path().apply { addRoundRect(roundRect) }
    is Outline.Generic -> path
}

/**
 * Turns the element into liquid glass.
 *
 * @param backdrop the picture behind (see [liquidBackdropSource]); null = frosted glass.
 * @param pressProgress 0..1, lights the glass up while it is pressed (read while drawing, so
 *        animating it does not recompose anything).
 */
@SuppressLint("NewApi")
@Composable
fun Modifier.liquidGlass(
    shape: Shape,
    style: LiquidGlassStyle,
    backdrop: LiquidBackdrop? = null,
    pressProgress: () -> Float = NoPress
): Modifier {
    val glassLayer = rememberGraphicsLayer()
    val node = remember { GlassNode() }
    var tick by remember { mutableIntStateOf(0) }
    val canBlur = backdrop != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val canBend = canBlur && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && style.refraction > 0.dp

    return this
        .then(
            if (style.shadow > 0.dp) {
                Modifier.shadow(
                    elevation = style.shadow,
                    shape = shape,
                    clip = false,
                    ambientColor = style.shadowColor,
                    spotColor = style.shadowColor
                )
            } else Modifier
        )
        .onGloballyPositioned { c ->
            node.coordinates = c
            val p = c.positionInRoot()
            if (p != node.lastPos) {
                node.lastPos = p
                tick++
            }
        }
        .drawWithCache {
            val w = size.width
            val h = size.height
            val outline = shape.createOutline(size, layoutDirection, this)
            val path = outline.asPath()
            val radiusPx = when (outline) {
                is Outline.Rounded -> min(outline.roundRect.topLeftCornerRadius.x, min(w, h) / 2f)
                else -> 0f
            }
            val blurPx = style.blur.toPx()
            val bendPx = if (canBend) style.refraction.toPx() else 0f
            val bleed = ceil(bendPx * (1f + style.aberration) + blurPx * 2f + 2f)
            val layerSize = IntSize(ceil(w + bleed * 2f).toInt(), ceil(h + bleed * 2f).toInt())
            val sw = style.rimWidth.toPx()

            if (canBlur && w > 0f && h > 0f) {
                                if (canBend && !node.shaderTried) {
                    node.shaderTried = true
                    node.shader = createRefractionShader()
                }
                val bevelPx = style.bevel.toPx()
                fun effectWith(sh: Any?) = glassRenderEffect(
                    shader = sh,
                    size = size,
                    bleed = bleed,
                    radius = radiusPx,
                    bevel = bevelPx,
                    refraction = bendPx,
                    aberration = style.aberration,
                    saturation = style.saturation,
                    blur = blurPx
                )
                glassLayer.renderEffect = try {
                    effectWith(if (canBend) node.shader else null)
                } catch (_: Throwable) {
                    node.shader = null
                    effectWith(null)
                }
            }

            val rimBrush = Brush.linearGradient(
                colors = listOf(
                    style.rimLight,
                    style.rimShade,
                    style.rimLight.copy(alpha = style.rimLight.alpha * 0.55f)
                ),
                start = Offset.Zero,
                end = Offset(w, h)
            )
            val prismAlpha = style.prism
            val prismBrush = Brush.sweepGradient(
                colors = listOf(
                    Color(0xFFFF5A5A).copy(alpha = prismAlpha),
                    Color(0xFFFFD25A).copy(alpha = prismAlpha),
                    Color(0xFF5AFF9B).copy(alpha = prismAlpha),
                    Color(0xFF5AB4FF).copy(alpha = prismAlpha),
                    Color(0xFFB45AFF).copy(alpha = prismAlpha),
                    Color(0xFFFF5A5A).copy(alpha = prismAlpha)
                ),
                center = Offset(w / 2f, h / 2f)
            )
            val rimOutline = shape.createOutline(Size(max(1f, w - sw), max(1f, h - sw)), layoutDirection, this)
            val prismInset = sw * 1.5f
            val prismOutline = shape.createOutline(
                Size(max(1f, w - prismInset * 2f), max(1f, h - prismInset * 2f)),
                layoutDirection,
                this
            )

            onDrawWithContent {
                // read so the glass redraws when it (or the backdrop) moves
                @Suppress("UNUSED_VARIABLE")
                val watch = tick + (backdrop?.tick ?: 0)
                val press = pressProgress().coerceIn(0f, 1f)

                // 1) the picture behind: cut out, blurred, bent
                var sampled = false
                if (canBlur && backdrop != null && !backdrop.recording && w > 0f && h > 0f) {
                    val hostC = backdrop.coordinates
                    val me = node.coordinates
                    if (hostC != null && me != null && hostC.isAttached && me.isAttached) {
                        val o = hostC.localPositionOf(me, Offset.Zero)
                        glassLayer.record(size = layerSize) {
                            translate(left = bleed - o.x, top = bleed - o.y) {
                                drawLayer(backdrop.layer)
                            }
                        }
                        clipPath(path) {
                            translate(left = -bleed, top = -bleed) { drawLayer(glassLayer) }
                        }
                        sampled = true
                    }
                }

                // 2) tint (stronger when there is nothing behind to look through)
                drawOutline(outline, if (sampled) style.tint else style.frostTint)
                if (press > 0f) drawOutline(outline, Color.White.copy(alpha = 0.18f * press))

                // 3) the content (icons, text ...)
                drawContent()

                // 4) light on top: sheen, rim, rainbow edge
                val sheenAlpha = style.sheen + 0.10f * press
                if (sheenAlpha > 0f) {
                    drawOutline(
                        outline,
                        Brush.verticalGradient(
                            0f to Color.White.copy(alpha = sheenAlpha),
                            0.55f to Color.Transparent,
                            startY = 0f,
                            endY = h
                        )
                    )
                }
                translate(left = sw / 2f, top = sw / 2f) {
                    drawOutline(rimOutline, rimBrush, style = Stroke(width = sw))
                }
                if (prismAlpha > 0f && w > prismInset * 4f && h > prismInset * 4f) {
                    translate(left = prismInset, top = prismInset) {
                        drawOutline(prismOutline, prismBrush, style = Stroke(width = sw))
                    }
                }
            }
        }
}

// -------------------------------------------------------------------------------------
//  Ready-made pieces
// -------------------------------------------------------------------------------------

/** A glass panel (menus, cards, bars). */
@Composable
fun LiquidGlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(28.dp),
    style: LiquidGlassStyle = rememberLiquidGlassStyle(),
    backdrop: LiquidBackdrop? = null,
    contentAlignment: Alignment = Alignment.Center,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier.liquidGlass(shape, style, backdrop),
        contentAlignment = contentAlignment,
        content = content
    )
}

/**
 * A glass button: springs smaller and lights up while pressed.
 * Give it a size with the modifier, e.g. Modifier.size(44.dp).
 */
@Composable
fun LiquidGlassButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = CircleShape,
    style: LiquidGlassStyle = rememberLiquidGlassStyle().compact(),
    backdrop: LiquidBackdrop? = null,
    enabled: Boolean = true,
    haptic: Boolean = true,
    content: @Composable BoxScope.() -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val isPressed by interaction.collectIsPressedAsState()
    val press = animateFloatAsState(
        targetValue = if (isPressed) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 500f),
        label = "liquidGlassPress"
    )
    val feedback = LocalHapticFeedback.current

    Box(
        modifier = modifier
            .graphicsLayer {
                val s = 1f - 0.10f * press.value
                scaleX = s
                scaleY = s
                alpha = if (enabled) 1f else 0.45f
            }
            .liquidGlass(shape, style, backdrop) { press.value }
            .clip(shape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled
            ) {
                if (haptic) feedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            },
        contentAlignment = Alignment.Center,
        content = content
    )
}
