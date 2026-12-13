package com.pocketzero.presentation.theme

import android.graphics.Bitmap
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.random.Random

/**
 * Pocket Zero materials: dark tactile minimalism.
 *
 * Surfaces are lit from above. A raised surface has a matte two-tone fill, a light top edge and a dark bottom edge
 * (the bevel) and a soft native shadow; an inset well reverses the bevel. Everything is vector or a tiny procedural
 * grain tile: no raster backgrounds, no blur.
 */
enum class Elevation { Inset, Flat, Raised, Floating }

@Immutable
data class PzMaterials(
    val raisedTop: Color,
    val raisedBottom: Color,
    val floatingTop: Color,
    val floatingBottom: Color,
    val inset: Color,
    val edgeLight: Color,
    val edgeShade: Color,
    val smoked: Color,
    val grainAlpha: Float,
    val shadow: Color,
    val brushed: List<Color>,
    val paper: Color,
    val paperShade: Color,
    val engraveHighlight: Color,
)

val DarkMaterials = PzMaterials(
    raisedTop = Color(0xFF151515),
    raisedBottom = Color(0xFF0C0C0C),
    floatingTop = Color(0xFF1A1A1A),
    floatingBottom = Color(0xFF0E0E0E),
    inset = Color(0xFF070707),
    edgeLight = Color.White.copy(alpha = 0.09f),
    edgeShade = Color.Black.copy(alpha = 0.6f),
    smoked = Color.White.copy(alpha = 0.035f),
    grainAlpha = 0.035f,
    shadow = Color.Black,
    brushed = listOf(Color(0xFF2B2B2B), Color(0xFF3A3A3A), Color(0xFF262626), Color(0xFF353535), Color(0xFF2A2A2A)),
    paper = Color(0xFFEDEBE6),
    paperShade = Color(0xFFCFCBC3),
    engraveHighlight = Color.White.copy(alpha = 0.10f),
)

val LightMaterials = PzMaterials(
    raisedTop = Color(0xFFFFFFFF),
    raisedBottom = Color(0xFFF3F3F0),
    floatingTop = Color(0xFFFFFFFF),
    floatingBottom = Color(0xFFF0F0EC),
    inset = Color(0xFFE9E9E5),
    edgeLight = Color.White,
    edgeShade = Color.Black.copy(alpha = 0.08f),
    smoked = Color.Black.copy(alpha = 0.03f),
    grainAlpha = 0.03f,
    shadow = Color.Black.copy(alpha = 0.35f),
    brushed = listOf(Color(0xFFD8D8D5), Color(0xFFEAEAE7), Color(0xFFD2D2CF), Color(0xFFE4E4E1), Color(0xFFD9D9D6)),
    paper = Color(0xFFF7F5F0),
    paperShade = Color(0xFFDAD6CE),
    engraveHighlight = Color.White.copy(alpha = 0.9f),
)

val LocalPzMaterials = staticCompositionLocalOf { DarkMaterials }

object Tactile {
    /** One spring for every physical response: settles quickly, overshoot barely perceptible. */
    fun <T> spring() = spring<T>(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium)

    const val PRESSED_SCALE = 0.97f
    const val CARD_PRESSED_SCALE = 0.985f

    fun shadowFor(e: Elevation): Dp = when (e) {
        Elevation.Inset, Elevation.Flat -> 0.dp
        Elevation.Raised -> 8.dp
        Elevation.Floating -> 18.dp
    }
}

/** Tiny procedural grain tile (96 px), repeated. Generated once per process. */
private val grainBrushCache = HashMap<Int, ShaderBrush>()

private fun grainBrush(alpha: Float): ShaderBrush = grainBrushCache.getOrPut((alpha * 1000).toInt()) {
    val size = 96
    val rnd = Random(7)
    val pixels = IntArray(size * size) {
        val a = (rnd.nextFloat() * alpha * 255).toInt().coerceIn(0, 255)
        val white = rnd.nextBoolean()
        (a shl 24) or if (white) 0xFFFFFF else 0x000000
    }
    val bmp = Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    ShaderBrush(ImageShader(bmp.asImageBitmap(), TileMode.Repeated, TileMode.Repeated))
}

/**
 * Paints a material surface. [pressed] (0..1) sinks a raised surface towards the page: less shadow, flatter light.
 */
fun Modifier.pzSurface(
    elevation: Elevation,
    shape: Shape,
    grain: Boolean = false,
    pressed: Float = 0f,
): Modifier = composed {
    val m = LocalPzMaterials.current
    val base = when (elevation) {
        Elevation.Inset -> Modifier
            .background(m.inset, shape)
            .border(0.75.dp, Brush.verticalGradient(listOf(m.edgeShade, Color.Transparent, m.edgeLight.copy(alpha = m.edgeLight.alpha * 0.6f))), shape)
        Elevation.Flat -> Modifier
        Elevation.Raised, Elevation.Floating -> {
            val top = if (elevation == Elevation.Floating) m.floatingTop else m.raisedTop
            val bottom = if (elevation == Elevation.Floating) m.floatingBottom else m.raisedBottom
            val shadow = Tactile.shadowFor(elevation) * (1f - 0.75f * pressed)
            Modifier
                .shadow(shadow, shape, ambientColor = m.shadow, spotColor = m.shadow)
                .background(Brush.verticalGradient(listOf(lerpColor(top, bottom, 0.35f * pressed), bottom)), shape)
                .border(
                    0.75.dp,
                    Brush.verticalGradient(listOf(m.edgeLight.copy(alpha = m.edgeLight.alpha * (1f - 0.5f * pressed)), Color.Transparent, m.edgeShade)),
                    shape,
                )
        }
    }
    if (grain) base.background(grainBrush(m.grainAlpha), shape) else base
}

/** Smoked translucent surface (no blur): faint fill plus bevel. For overlays on other surfaces. */
fun Modifier.smoked(shape: Shape): Modifier = composed {
    val m = LocalPzMaterials.current
    background(m.smoked, shape).border(0.75.dp, Brush.verticalGradient(listOf(m.edgeLight, Color.Transparent)), shape)
}

/** Brushed metal: only for thin details (rails, tracks). */
@Composable
fun brushedBrush(): Brush = Brush.horizontalGradient(LocalPzMaterials.current.brushed)

/**
 * Tactile press: the element sinks (scale and 1dp travel) on a spring, with a light haptic tick on press.
 */
fun Modifier.tactileClickable(
    enabled: Boolean = true,
    role: Role = Role.Button,
    pressedScale: Float = Tactile.PRESSED_SCALE,
    haptic: Boolean = true,
    onClick: () -> Unit,
): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val isPressed by source.collectIsPressedAsState()
    val p by animateFloatAsState(if (isPressed && enabled) 1f else 0f, Tactile.spring(), label = "press")
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(isPressed) { if (isPressed && enabled && haptic) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    this
        .graphicsLayer {
            val s = 1f - (1f - pressedScale) * p
            scaleX = s; scaleY = s
            translationY = 1.dp.toPx() * p
        }
        .clickable(interactionSource = source, indication = null, enabled = enabled, role = role, onClick = onClick)
}

/** Same as [tactileClickable] but exposes the press amount for painting (pressed fills, shadows). */
@Composable
fun rememberPress(): Pair<MutableInteractionSource, Float> {
    val source = remember { MutableInteractionSource() }
    val isPressed by source.collectIsPressedAsState()
    val p by animateFloatAsState(if (isPressed) 1f else 0f, Tactile.spring(), label = "press")
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(isPressed) { if (isPressed) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    return source to p
}

/** Applies the press transform for a value from [rememberPress]. */
fun Modifier.pressTransform(p: Float, pressedScale: Float = Tactile.PRESSED_SCALE): Modifier = graphicsLayer {
    val s = 1f - (1f - pressedScale) * p
    scaleX = s; scaleY = s
    translationY = 1.dp.toPx() * p
}

private fun lerpColor(a: Color, b: Color, f: Float) = androidx.compose.ui.graphics.lerp(a, b, f)
