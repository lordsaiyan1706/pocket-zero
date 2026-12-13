package com.pocketzero.presentation.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketzero.presentation.theme.Pz

/**
 * Large serif figure, the visual centrepiece of a screen. The size steps down for long values so the
 * figure always fits on one line without a separate autosize pass.
 */
@Composable
fun HeroFigure(text: String, modifier: Modifier = Modifier, color: Color = Pz.colors.primary, maxSize: TextUnit = 56.sp, engraved: Boolean = false) {
    val size = when {
        text.length <= 9 -> maxSize
        text.length <= 12 -> maxSize * 0.85f
        text.length <= 15 -> maxSize * 0.72f
        else -> maxSize * 0.6f
    }
    // Engraved: printed ink (slightly warm off-white) with a faint light catch along the lower edge, like letterpress.
    val style = if (engraved) Pz.type.hero.copy(
        fontSize = size, lineHeight = size * 1.1f,
        shadow = androidx.compose.ui.graphics.Shadow(Pz.materials.engraveHighlight, androidx.compose.ui.geometry.Offset(0f, 2.5f), 0f),
    ) else Pz.type.hero.copy(fontSize = size, lineHeight = size * 1.1f)
    val ink = if (engraved && color == Pz.colors.primary && Pz.colors.isDark) Color(0xFFF3F1EC) else color
    Text(text, style = style, color = ink, maxLines = 1, overflow = TextOverflow.Clip, modifier = modifier)
}

/** The app wordmark: set in the serif display face. */
@Composable
fun Wordmark(modifier: Modifier = Modifier, style: TextStyle = Pz.type.title) {
    Text("Pocket Zero", style = style.copy(fontFamily = Pz.type.hero.fontFamily, fontWeight = Pz.type.hero.fontWeight), color = Pz.colors.primary, modifier = modifier)
}

/** Thin indeterminate line shown while notifications are being processed. */
@Composable
fun ProgressLine(modifier: Modifier = Modifier, width: Dp = 72.dp, color: Color = Pz.colors.primary, track: Color = Pz.colors.divider) {
    val t = rememberInfiniteTransition(label = "line")
    val p by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1200, easing = LinearEasing), RepeatMode.Restart), label = "p")
    Canvas(modifier.width(width).height(2.dp)) {
        val y = size.height / 2
        drawLine(track, Offset(0f, y), Offset(size.width, y), size.height, StrokeCap.Round)
        val seg = size.width * 0.3f
        val start = (size.width + seg) * p - seg
        drawLine(color, Offset(start.coerceAtLeast(0f), y), Offset((start + seg).coerceAtMost(size.width), y), size.height, StrokeCap.Round)
    }
}

@Composable
fun Spinner(modifier: Modifier = Modifier, color: Color = Pz.colors.primary) {
    CircularProgressIndicator(modifier.size(20.dp), color = color, strokeWidth = 1.5.dp, trackColor = Color.Transparent)
}

/** Small status dot; optionally breathing. */
@Composable
fun PulseDot(color: Color, modifier: Modifier = Modifier, size: Dp = 8.dp, pulsing: Boolean = true) {
    val transition = rememberInfiniteTransition(label = "pulse")
    val alpha by transition.animateFloat(0.3f, 1f, infiniteRepeatable(tween(1000, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "a")
    Canvas(modifier.size(size)) { drawCircle(color.copy(alpha = if (pulsing) alpha else 1f)) }
}
