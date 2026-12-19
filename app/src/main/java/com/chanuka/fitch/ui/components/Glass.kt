package com.chanuka.fitch.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.State
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.chanuka.fitch.ui.theme.LocalReduceMotion
import com.chanuka.fitch.ui.theme.LocalTallyColors
import com.chanuka.fitch.ui.theme.TallyColors
import kotlin.math.pow
import kotlin.math.sin

/**
 * The design's frosted glass: a white gradient fill, a thin bright edge and a soft warm shadow.
 * [strong] is a little more solid, for bars and pop-ups.
 */
fun Modifier.glass(shape: Shape, strong: Boolean = false, edge: Dp = 1.dp, elevation: Dp = 14.dp): Modifier = composed {
    val c = LocalTallyColors.current
    // At night a stronger card stays dark: a little more white turns it grey.
    val top = if (strong) c.cardTop.copy(alpha = (c.cardTop.alpha + if (c.isDark) 0.05f else 0.2f).coerceAtMost(0.96f)) else c.cardTop
    val bottom = if (strong) c.cardBottom.copy(alpha = (c.cardBottom.alpha + if (c.isDark) 0.06f else 0.35f).coerceAtMost(0.92f)) else c.cardBottom
    this
        .shadow(if (c.isDark) 0.dp else elevation, shape, clip = false, ambientColor = c.shadow, spotColor = c.shadow)
        .background(Brush.linearGradient(listOf(top, bottom), start = Offset.Zero, end = Offset.Infinite), shape)
        .border(edge, Brush.verticalGradient(listOf(c.cardEdge, c.cardEdge.copy(alpha = c.cardEdge.alpha * 0.55f))), shape)
}

/**
 * Page behind every screen, in the style of a calm assistant home screen: clean off-white, with soft
 * glows in Tally's own warm orange that rise from the bottom and slowly drift and fade into each other.
 * Only colour moves, no shapes. On Android 13 and newer one GPU shader draws it (with a fine grain so
 * the gradient never shows bands); older phones get the same look from plain radial gradients.
 * Time is read only while drawing, so the glow never redraws anything else. It stops when Tally is
 * in the background, and stays still when the phone asks for less motion.
 */
@Composable
fun GlassBackground(modifier: Modifier = Modifier) {
    val c = LocalTallyColors.current
    val reduce = LocalReduceMotion.current
    val seconds = remember { androidx.compose.runtime.mutableFloatStateOf(17f) }
    if (!reduce) {
        androidx.compose.runtime.LaunchedEffect(Unit) {
            // An "infinite animation" frame loop: tests and tools that pause endless animations can pause it too.
            val start = androidx.compose.animation.core.withInfiniteAnimationFrameNanos { it }
            while (true) androidx.compose.animation.core.withInfiniteAnimationFrameNanos { now -> seconds.floatValue = 17f + (now - start) / 1_000_000_000f }
        }
    }
    val warm = if (c.isDark) Color(0xFFB85A33) else Color(0xFFF2A27E)
    val peach = if (c.isDark) Color(0xFF8E3F22) else Color(0xFFF7C7AE)
    val amber = if (c.isDark) Color(0xFF9A5A2A) else Color(0xFFF5D3B8)
    val strength = if (c.isDark) 0.55f else 0.85f
    Spacer(
        modifier
            .fillMaxSize()
            .background(c.page)
            .drawWithCache {
                val w = size.width; val h = size.height
                // If the GPU shader can't be made on this phone, the gradient version is used instead.
                val shader = if (android.os.Build.VERSION.SDK_INT >= 33) runCatching { GlowShader.create(c.page, warm, peach, amber, strength) }.getOrNull() else null
                val brush = shader?.let { androidx.compose.ui.graphics.ShaderBrush(it) }
                onDrawBehind {
                    val t = seconds.floatValue
                    if (shader != null && brush != null && android.os.Build.VERSION.SDK_INT >= 33) {
                        GlowShader.update(shader, w, h, t)
                        drawRect(brush)
                    } else {
                        // Same three glows, from gradients: cheap on any phone.
                        fun glow(color: Color, cx: Float, cy: Float, r: Float, a: Float) =
                            drawCircle(Brush.radialGradient(listOf(color.copy(alpha = a), color.copy(alpha = 0f)), Offset(cx, cy), r), r, Offset(cx, cy))
                        val wave = { speed: Float, phase: Float -> kotlin.math.sin(t * speed + phase) }
                        glow(warm, w * (0.25f + 0.10f * wave(0.11f, 0f)), h * (1.02f + 0.03f * wave(0.07f, 1f)), w * 0.95f, 0.55f * strength)
                        glow(peach, w * (0.80f + 0.10f * wave(0.09f, 2f)), h * (0.98f + 0.04f * wave(0.06f, 3f)), w * 0.85f, 0.50f * strength)
                        glow(amber, w * (0.50f + 0.15f * wave(0.05f, 4f)), h * (0.90f + 0.05f * wave(0.08f, 5f)), w * 0.70f, (0.30f + 0.12f * wave(0.13f, 0.5f)) * strength)
                    }
                }
            },
    )
}

/** The glow as a GPU shader (Android 13+). Kept apart so older phones never load it. */
@androidx.annotation.RequiresApi(33)
internal object GlowShader {
    private const val SRC = """
        uniform float2 size;
        uniform float time;
        layout(color) uniform half4 base;
        layout(color) uniform half4 warm;
        layout(color) uniform half4 peach;
        layout(color) uniform half4 amber;
        uniform float strength;

        float blob(float2 p, float2 c, float r) {
            float d = length((p - c) / r);
            return exp(-d * d * 2.2);
        }
        float hash(float2 p) { return fract(sin(dot(p, float2(12.9898, 78.233))) * 43758.5453); }

        half4 main(float2 xy) {
            float2 uv = xy / size;
            float2 p = float2(uv.x * (size.x / size.y), uv.y);
            float ar = size.x / size.y;
            float t = time;
            // Three warm glows that rise from the bottom and slowly drift, breathe and blend.
            float2 c1 = float2(ar * (0.25 + 0.12 * sin(t * 0.110)),        1.05 + 0.05 * sin(t * 0.070 + 1.0));
            float2 c2 = float2(ar * (0.80 + 0.12 * sin(t * 0.090 + 2.0)),  1.00 + 0.06 * sin(t * 0.060 + 3.0));
            float2 c3 = float2(ar * (0.50 + 0.18 * sin(t * 0.050 + 4.0)),  0.92 + 0.06 * sin(t * 0.080 + 5.0));
            float b1 = blob(p, c1, 0.55 + 0.04 * sin(t * 0.13));
            float b2 = blob(p, c2, 0.50 + 0.04 * sin(t * 0.11 + 1.7));
            float b3 = blob(p, c3, 0.42 + 0.05 * sin(t * 0.17 + 0.6)) * (0.75 + 0.25 * sin(t * 0.21 + 2.4));
            // A gentle wash fading up from the very bottom keeps the glow anchored there.
            float wash = smoothstep(0.55, 1.05, uv.y) * 0.35;
            half3 col = base.rgb;
            col = mix(col, warm.rgb,  half(clamp(b1 * 0.70 * strength, 0.0, 1.0)));
            col = mix(col, peach.rgb, half(clamp(b2 * 0.65 * strength, 0.0, 1.0)));
            col = mix(col, amber.rgb, half(clamp(b3 * 0.55 * strength, 0.0, 1.0)));
            col = mix(col, peach.rgb, half(wash * strength));
            // A grain of one shade hides any banding in the soft gradient.
            col += half((hash(xy + fract(t)) - 0.5) / 255.0);
            return half4(col, 1.0);
        }
    """

    fun create(base: Color, warm: Color, peach: Color, amber: Color, strength: Float): android.graphics.RuntimeShader =
        android.graphics.RuntimeShader(SRC).apply {
            setColorUniform("base", base.toArgb())
            setColorUniform("warm", warm.toArgb())
            setColorUniform("peach", peach.toArgb())
            setColorUniform("amber", amber.toArgb())
            setFloatUniform("strength", strength)
        }

    fun update(shader: android.graphics.RuntimeShader, w: Float, h: Float, t: Float) {
        shader.setFloatUniform("size", w, h)
        shader.setFloatUniform("time", t)
    }
}

/** Stops of the ribbon's colour, from the design. */
private fun waveBrushColors(c: TallyColors): List<Pair<Float, Color>> {
    val end = if (c.isDark) c.page.copy(alpha = 0f) else Color.White
    return listOf(
        0f to end.copy(alpha = 0f), 0.25f to c.waveA, 0.43f to c.waveB,
        0.54f to (if (c.isDark) Color(0xFFC07850) else Color(0xFFF2AD87)), 0.67f to c.waveC,
        0.8f to (if (c.isDark) Color(0xFF6E4330) else Color(0xFFF8D5BE)), 1f to end,
    )
}

/** The design's 150 thin curves on a 360 x 200 grid, stretched to [area]. */
private fun DrawScope.drawSilk(area: Size, stops: Array<Pair<Float, Color>>, alpha: Float = 1f) {
    val sx = area.width / 360f; val sy = area.height / 200f
    val brush = Brush.linearGradient(*stops, start = Offset(0f, area.height), end = Offset(area.width, 0f))
    val stroke = Stroke(width = 2.7f * ((sx + sy) / 2f))
    val p = Path()
    for (i in 0 until 150) {
        val t = i / 149f
        p.reset()
        p.moveTo((54 + t * 106) * sx, 242 * sy)
        p.cubicTo((128 + t * 68) * sx, (32 + 185 * t) * sy, (330 - 95 * t) * sx, (257 - 282 * t) * sy, (413 - 102 * t) * sx, -42 * sy)
        drawPath(p, brush, alpha = alpha * (0.16f + 0.35f * sin(t * 10.0).pow(2.0).toFloat()), style = stroke)
    }
}

/**
 * The silk ribbon from the design, drawn once into a picture for its size.
 * It sways very slowly by moving that picture only, unless the phone asks for less motion.
 */
@Composable
fun SilkWave(modifier: Modifier = Modifier, animate: Boolean = true) {
    val c = LocalTallyColors.current
    val reduce = LocalReduceMotion.current
    val stops = remember(c) { waveBrushColors(c).toTypedArray() }
    val sway: State<Float>? = if (animate && !reduce) {
        rememberInfiniteTransition(label = "silk")
            .animateFloat(0f, 1f, infiniteRepeatable(tween(14_000, easing = LinearEasing), RepeatMode.Reverse), label = "sway")
    } else null
    Spacer(
        modifier
            // Read only while drawing the layer: the sway never recomposes or repaints the curves.
            .graphicsLayer {
                val v = sway?.value ?: 0.5f
                translationX = (v - 0.5f) * 18f; rotationZ = (v - 0.5f) * 2f
            }
            .drawWithCache {
                val bw = size.width.toInt().coerceAtLeast(1); val bh = size.height.toInt().coerceAtLeast(1)
                val picture = ImageBitmap(bw, bh)
                CanvasDrawScope().draw(this, layoutDirection, androidx.compose.ui.graphics.Canvas(picture), size) { drawSilk(size, stops) }
                onDrawBehind { drawImage(picture) }
            },
    )
}
