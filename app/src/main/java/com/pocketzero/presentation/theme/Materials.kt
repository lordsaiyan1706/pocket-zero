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
    /** Full hairline around raised surfaces (light theme: white cards need a visible edge on the off-white page). */
    val outline: Color,
    /** Multiplies every surface shadow; the light theme keeps shadows restrained. */
    val shadowScale: Float,
)

val DarkMaterials = PzMaterials(
    raisedTop = Color(0xFF151515),
    raisedBottom = Color(0xFF0C0C0C),
    floatingTop = Color(0xFF1A1A1A),
    floatingBottom = Color(0xFF0E0E0E),
    inset = Color(0xFF080808),
    edgeLight = Color.White.copy(alpha = 0.09f),
    edgeShade = Color.Black.copy(alpha = 0.6f),
    smoked = Color.White.copy(alpha = 0.035f),
    grainAlpha = 0.035f,
    shadow = Color.Black,
    brushed = listOf(Color(0xFF2B2B2B), Color(0xFF3A3A3A), Color(0xFF262626), Color(0xFF353535), Color(0xFF2A2A2A)),
    paper = Color(0xFFEDEBE6),
    paperShade = Color(0xFFCFCBC3),
    engraveHighlight = Color.White.copy(alpha = 0.10f),
    outline = Color.Transparent,
    shadowScale = 1f,
)

val LightMaterials = PzMaterials(
    // White cards on a warm off-white page: a hairline outline and a short shadow, almost no gradient.
    raisedTop = Color(0xFFFFFFFF),
    raisedBottom = Color(0xFFFBFBF9),
    floatingTop = Color(0xFFFFFFFF),
    floatingBottom = Color(0xFFF9F9F7),
    inset = Color(0xFFEAEAE6),
    edgeLight = Color.White,
    edgeShade = Color.Black.copy(alpha = 0.10f),
    // Overlays read as white paper in light mode (a grey film on the off-white page looked muddy).
    smoked = Color.White.copy(alpha = 0.75f),
    grainAlpha = 0.02f,
    shadow = Color.Black.copy(alpha = 0.30f),
    // Metallic silver: dark enough to read against white cards and light tracks.
    brushed = listOf(Color(0xFFBEBEB9), Color(0xFFD7D7D2), Color(0xFFB9B9B4), Color(0xFFD0D0CB), Color(0xFFC3C3BE)),
    paper = Color(0xFFF7F5F0),
    paperShade = Color(0xFFDAD6CE),
    engraveHighlight = Color.White.copy(alpha = 0.9f),
    outline = Color(0xFFE2E2DE),
    shadowScale = 0.5f,
)

val LocalPzMaterials = staticCompositionLocalOf { DarkMaterials }

/**
 * Colours for interactive controls and data graphics. Every button, switch, segment, chip, bar and track reads these,
 * so the two themes differ only here: dark keeps white/silver keys on graphite, light uses black keys on white.
 */
@Immutable
data class PzControls(
    /** Primary button fill, top to bottom, at rest and fully pressed (pressed is darker on top: it reads as sunk). */
    val keyFill: List<Color>,
    val keyFillPressed: List<Color>,
    /** Selected segment and selected chip. */
    val selectedFill: Brush,
    /** Bevel around keys and selected controls, top to bottom. */
    val keyEdge: List<Color>,
    /** Text and icons on a key or selected control. */
    val keyContent: Color,
    val disabledFill: Color,
    val disabledContent: Color,
    /** Extra hairline for secondary buttons and unselected chips (transparent in dark, where the bevel suffices). */
    val secondaryBorder: Color,
    val switchTrackOn: Color,
    val switchTrackOff: Color,
    val switchTrackDisabled: Color,
    val switchThumbOn: List<Color>,
    val switchThumbOff: List<Color>,
    val switchThumbDisabled: List<Color>,
    /** Alpha for a whole disabled switch (dark dims it; light uses explicit disabled colours). */
    val switchDisabledAlpha: Float,
    /** Chart bars: the active/selected bar, the other bars, and the empty groove behind them. Left-to-right stops. */
    val barActive: List<Color>,
    val barInactive: List<Color>,
    val barSpecular: Color,
    val chartTrack: Color,
    /** Progress indicators: fill and empty track. */
    val progressFill: Color,
    val progressTrack: Color,
)

/** Light brushed silver for selected controls in dark mode: fine horizontal banding with a bright centre. */
val SilverBrush = Brush.horizontalGradient(listOf(Color(0xFFDCDCDC), Color(0xFFF4F4F4), Color(0xFFE2E2E2), Color(0xFFF7F7F7), Color(0xFFD8D8D8)))

val DarkControls = PzControls(
    keyFill = listOf(Color.White, Color(0xFFE6E6E6)),
    keyFillPressed = listOf(lerpColor(Color.White, Color(0xFFE2E2E2), 0.6f), Color(0xFFD4D4D4)),
    selectedFill = SilverBrush,
    keyEdge = listOf(Color.White, Color.Black.copy(alpha = 0.18f)),
    keyContent = Color(0xFF0A0A0A),
    disabledFill = DarkPz.surfaceRaised,
    disabledContent = DarkPz.tertiary,
    secondaryBorder = Color.Transparent,
    switchTrackOn = DarkPz.primary.copy(alpha = 0.9f),
    switchTrackOff = Color.Transparent,
    switchTrackDisabled = Color.Transparent,
    switchThumbOn = listOf(Color(0xFF111111), Color(0xFF050505)),
    switchThumbOff = listOf(Color(0xFF3A3A3A), Color(0xFF242424)),
    switchThumbDisabled = listOf(Color(0xFF3A3A3A), Color(0xFF242424)),
    switchDisabledAlpha = 0.4f,
    barActive = listOf(Color(0xFF9E9E9E), Color.White, Color(0xFFE2E2E2), Color(0xFF8C8C8C)),
    barInactive = listOf(Color(0xFF2B2B2B), lerpColor(Color(0xFF3A3A3A), Color.White, 0.25f), Color(0xFF353535), Color(0xFF262626)),
    barSpecular = Color.White.copy(alpha = 0.35f),
    chartTrack = DarkMaterials.inset,
    progressFill = DarkPz.primary,
    progressTrack = DarkMaterials.inset,
)

val LightControls = PzControls(
    keyFill = listOf(Color(0xFF2A2A2A), Color(0xFF0A0A0A)),
    keyFillPressed = listOf(Color(0xFF000000), Color(0xFF161616)),
    selectedFill = Brush.verticalGradient(listOf(Color(0xFF262626), Color(0xFF080808))),
    keyEdge = listOf(Color.White.copy(alpha = 0.16f), Color.Black.copy(alpha = 0.5f)),
    keyContent = Color.White,
    disabledFill = Color(0xFFE3E3DF),
    disabledContent = Color(0xFF8C8C88),
    secondaryBorder = Color(0xFFD6D6D1),
    switchTrackOn = Color(0xFF0A0A0A),
    switchTrackOff = Color(0xFFC2C2BD),
    switchTrackDisabled = Color(0xFFE0E0DC),
    switchThumbOn = listOf(Color.White, Color(0xFFF1F1EE)),
    switchThumbOff = listOf(Color.White, Color(0xFFF1F1EE)),
    switchThumbDisabled = listOf(Color(0xFFF7F7F5), Color(0xFFF0F0ED)),
    switchDisabledAlpha = 1f,
    // Active bar: near-black cylinder. Others: silver-grey #D5D5D0 with a soft turned-metal highlight.
    barActive = listOf(Color(0xFF050505), Color(0xFF3A3A3A), Color(0xFF1A1A1A), Color(0xFF050505)),
    barInactive = listOf(Color(0xFFBDBDB8), Color(0xFFD5D5D0), Color(0xFFCBCBC6), Color(0xFFB6B6B1)),
    barSpecular = Color.White.copy(alpha = 0.22f),
    chartTrack = Color(0xFFF0F0EC),
    progressFill = Color(0xFF050505),
    progressTrack = Color(0xFFE4E4E0),
)

val LocalPzControls = staticCompositionLocalOf { DarkControls }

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
            val shadow = Tactile.shadowFor(elevation) * m.shadowScale * (1f - 0.75f * pressed)
            Modifier
                .shadow(shadow, shape, ambientColor = m.shadow, spotColor = m.shadow)
                .background(Brush.verticalGradient(listOf(lerpColor(top, bottom, 0.35f * pressed), bottom)), shape)
                .then(if (m.outline.alpha > 0f) Modifier.border(0.75.dp, m.outline, shape) else Modifier)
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
        .then(if (m.outline.alpha > 0f) Modifier.border(0.75.dp, m.outline, shape) else Modifier)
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
