package com.pocketzero.presentation.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketzero.presentation.theme.Durations
import com.pocketzero.presentation.theme.Elevation
import com.pocketzero.presentation.theme.Pz
import com.pocketzero.presentation.theme.Radii
import com.pocketzero.presentation.theme.pzSurface
import com.pocketzero.utils.Formatters
import kotlin.math.abs
import kotlin.math.min

/** 0→1 once per [key], over [Durations.DATA]; immediately 1 with reduced motion. For charts settling in. */
@Composable
fun rememberSettle(key: Any?, delayMs: Int = 0): Float {
    val reduced = Pz.reducedMotion
    val a = remember(key) { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(key) { if (!reduced) a.animateTo(1f, tween(Durations.DATA, delayMs, FastOutSlowInEasing)) }
    return a.value
}

/**
 * The spending counter: tabular serif digits that roll to their new value like an odometer, cascading from the
 * rightmost digit. Engraved ink with a faint lower light catch. Text size steps down for long values.
 */
@Composable
fun RollingFigure(minor: Long, currency: String, modifier: Modifier = Modifier, maxSize: TextUnit = 56.sp, color: Color = Pz.colors.primary) {
    val reduced = Pz.reducedMotion
    val text = Formatters.money(minor, currency)
    var shown by remember { mutableStateOf(text) }
    var previous by remember { mutableStateOf(text) }
    val roll = remember { Animatable(1f) }
    LaunchedEffect(text) {
        if (text == shown) return@LaunchedEffect
        previous = shown
        shown = text
        if (reduced) { roll.snapTo(1f); return@LaunchedEffect }
        roll.snapTo(0f)
        roll.animateTo(1f, tween(Durations.DATA + 200, easing = FastOutSlowInEasing))
    }
    val size = when {
        text.length <= 9 -> maxSize
        text.length <= 12 -> maxSize * 0.85f
        text.length <= 15 -> maxSize * 0.72f
        else -> maxSize * 0.6f
    }
    val style = Pz.type.hero.copy(
        fontSize = size, lineHeight = size * 1.12f,
        shadow = Shadow(Pz.materials.engraveHighlight, Offset(0f, 2.5f), 0f),
    )
    // Align old and new strings from the right so digits keep their place value.
    val width = maxOf(shown.length, previous.length)
    val now = shown.padStart(width)
    val before = previous.padStart(width)
    Row(modifier.clearAndSetSemantics { contentDescription = text }) {
        for (i in 0 until width) {
            val n = now[i]
            val b = before[i]
            if (n == ' ') continue
            if (n == b || !n.isDigit() || roll.value >= 1f) {
                Text(n.toString(), style = style, color = color)
            } else {
                // Rightmost digits move first; each column rolls the old digit up and the new one in from below.
                val fromRight = width - 1 - i
                val local = ((roll.value - fromRight * 0.035f) / 0.75f).coerceIn(0f, 1f)
                val e = FastOutSlowInEasing.transform(local)
                Box(Modifier.clipToBounds()) {
                    Text(n.toString(), style = style, color = color, modifier = Modifier.graphicsLayer { translationY = (1f - e) * size.toPx() * 0.9f; alpha = e })
                    if (b.isDigit() && e < 1f) {
                        Text(b.toString(), style = style, color = color, modifier = Modifier.graphicsLayer { translationY = -e * size.toPx() * 0.9f; alpha = 1f - e })
                    }
                }
            }
        }
    }
}

enum class Flow { IN, OUT, NONE }

/** A recessed metric: inset tray, a small raised direction stamp, label and value on one line each. */
@Composable
fun MetricChip(label: String, value: String, flow: Flow, modifier: Modifier = Modifier, valueColor: Color = Pz.colors.primary) {
    Row(modifier.pzSurface(Elevation.Inset, RoundedCornerShape(Radii.card)).padding(horizontal = 12.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        if (flow != Flow.NONE) {
            Box(Modifier.size(28.dp).pzSurface(Elevation.Raised, RoundedCornerShape(Radii.pill)), contentAlignment = Alignment.Center) {
                AppIcon(if (flow == Flow.IN) "arrow_in" else "arrow_out", size = 14.dp, color = if (flow == Flow.IN) Pz.colors.income else Pz.colors.expense)
            }
            Spacer(Modifier.width(10.dp))
        }
        Column {
            Text(label, style = Pz.type.bodySmall.copy(fontSize = 12.sp), color = Pz.colors.secondary, maxLines = 1)
            Text(value, style = Pz.type.mono.copy(fontSize = 16.sp), color = valueColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

enum class SheetPart { FIRST, MIDDLE, LAST, SINGLE }

/**
 * Groups consecutive ledger rows into one subtly raised sheet (charcoal, lit top edge, rounded ends) instead of a
 * card per row. Apply to each row with its position.
 */
fun Modifier.ledgerSheet(part: SheetPart, horizontalMargin: Dp = 12.dp): Modifier = composed {
    val fill = if (Pz.colors.isDark) Pz.colors.surface else Color.White
    val light = Pz.materials.edgeLight.let { if (Pz.colors.isDark) it.copy(alpha = 0.07f) else it }
    val shade = Pz.materials.edgeShade
    this
    .padding(horizontal = horizontalMargin)
    .drawBehind {
        val r = Radii.card.toPx()
        val top = part == SheetPart.FIRST || part == SheetPart.SINGLE
        val bottom = part == SheetPart.LAST || part == SheetPart.SINGLE
        val path = androidx.compose.ui.graphics.Path().apply {
            addRoundRect(
                androidx.compose.ui.geometry.RoundRect(
                    0f, 0f, size.width, size.height,
                    topLeftCornerRadius = if (top) CornerRadius(r) else CornerRadius.Zero,
                    topRightCornerRadius = if (top) CornerRadius(r) else CornerRadius.Zero,
                    bottomLeftCornerRadius = if (bottom) CornerRadius(r) else CornerRadius.Zero,
                    bottomRightCornerRadius = if (bottom) CornerRadius(r) else CornerRadius.Zero,
                ),
            )
        }
        drawPath(path, fill)
        if (top) drawLine(light, Offset(r, 0.5f), Offset(size.width - r, 0.5f), 1f)
        if (bottom) drawLine(shade, Offset(r, size.height - 0.5f), Offset(size.width - r, size.height - 0.5f), 1f)
    }
}

/** Centred debt meter: green fill to the right when owed to you, red to the left when you owe. */
@Composable
fun BalanceMeter(net: Long, maxAbs: Long, modifier: Modifier = Modifier, width: Dp = 64.dp) {
    val settle = rememberSettle(net)
    val inset = Pz.materials.inset
    val shade = Pz.materials.edgeShade
    val pos = Pz.colors.income
    val neg = Pz.colors.expense
    val axis = Pz.colors.tertiary
    Canvas(modifier.size(width, 8.dp)) {
        val h = 4.dp.toPx()
        val top = (size.height - h) / 2
        drawRoundRect(inset, Offset(0f, top), Size(size.width, h), CornerRadius(h / 2))
        drawLine(shade, Offset(h / 2, top + 0.5f), Offset(size.width - h / 2, top + 0.5f), 1f)
        val cx = size.width / 2
        val f = if (maxAbs <= 0) 0f else min(1f, abs(net).toFloat() / maxAbs) * settle
        val len = cx * f
        if (net > 0) drawRoundRect(pos, Offset(cx, top), Size(len, h), CornerRadius(h / 2))
        if (net < 0) drawRoundRect(neg, Offset(cx - len, top), Size(len, h), CornerRadius(h / 2))
        drawLine(axis, Offset(cx, 0f), Offset(cx, size.height), 1f)
    }
}

/** Bar fill in brushed metal (or a colour for highlights), with a lit top edge. */
fun brushedFill(highlight: Color?, brushed: Brush): Brush = highlight?.let { Brush.verticalGradient(listOf(it, it.copy(alpha = 0.75f))) } ?: brushed

