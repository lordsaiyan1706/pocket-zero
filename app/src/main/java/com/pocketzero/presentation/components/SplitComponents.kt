package com.pocketzero.presentation.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketzero.presentation.theme.Pz
import com.pocketzero.presentation.theme.Elevation
import com.pocketzero.presentation.theme.Tactile
import com.pocketzero.presentation.theme.pzSurface
import com.pocketzero.presentation.theme.tactileClickable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import com.pocketzero.presentation.theme.Radii
import com.pocketzero.utils.Formatters
import kotlin.math.abs

/** Initials in a quiet circle. */
@Composable
fun Avatar(initials: String, modifier: Modifier = Modifier, size: Dp = 36.dp, highlighted: Boolean = false) {
    Box(
        modifier.size(size).background(if (highlighted) Pz.colors.primary else Pz.colors.surfaceRaised, RoundedCornerShape(Radii.pill)),
        contentAlignment = Alignment.Center,
    ) {
        Text(initials, style = Pz.type.label.copy(fontSize = (size.value * 0.32f).sp, letterSpacing = 0.5.sp), color = if (highlighted) Pz.colors.background else Pz.colors.primary)
    }
}

/** Round icon stamp: a small raised disc. */
@Composable
fun IconTile(icon: String, modifier: Modifier = Modifier, size: Dp = 40.dp, tint: Color = Pz.colors.primary) {
    Box(modifier.size(size).pzSurface(Elevation.Raised, RoundedCornerShape(Radii.pill)), contentAlignment = Alignment.Center) {
        AppIcon(icon, size = size * 0.48f, color = tint)
    }
}

/** Segmented control: an inset track with a raised thumb that glides on the shared spring. */
@Composable
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val pos by animateFloatAsState(selected.toFloat(), Tactile.spring(), label = "seg")
    val shape = RoundedCornerShape(Radii.pill)
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxWidth().pzSurface(Elevation.Inset, shape).padding(3.dp)) {
        val segW = maxWidth / options.size
        Box(
            Modifier.width(segW).height(36.dp)
                .graphicsLayer { translationX = segW.toPx() * pos }
                .shadow((4 * Pz.materials.shadowScale).dp, shape, ambientColor = Color.Black, spotColor = Color.Black)
                .background(Pz.controls.selectedFill, shape)
                .border(0.75.dp, androidx.compose.ui.graphics.Brush.verticalGradient(Pz.controls.keyEdge), shape),
        )
        Row(Modifier.fillMaxWidth().height(36.dp)) {
            options.forEachIndexed { i, label ->
                val fg by animateColorAsState(if (i == selected) Pz.controls.keyContent else Pz.colors.secondary, label = "segfg")
                Box(
                    Modifier.weight(1f).fillMaxHeight().tactileClickable(role = Role.Tab, pressedScale = 0.97f) { onSelect(i) },
                    contentAlignment = Alignment.Center,
                ) { Text(label, style = Pz.type.bodySmall, color = fg) }
            }
        }
    }
}

/**
 * "You owe ₹820" (red) / "You are owed ₹680" (green) / "Settled up" (grey).
 * [net] is from your point of view: positive means others owe you.
 */
@Composable
fun BalanceLine(net: Long, currency: String, modifier: Modifier = Modifier, style: TextStyle = Pz.type.bodySmall, oweLabel: String = "You owe", owedLabel: String = "You are owed") {
    val text = when {
        net > 0 -> "$owedLabel ${Formatters.money(net, currency, decimals = net % 100 != 0L)}"
        net < 0 -> "$oweLabel ${Formatters.money(abs(net), currency, decimals = net % 100 != 0L)}"
        else -> "Settled up"
    }
    Text(text, style = style, color = balanceColor(net), modifier = modifier)
}

@Composable
fun balanceColor(net: Long): Color = when {
    net > 0 -> Pz.colors.income
    net < 0 -> Pz.colors.expense
    else -> Pz.colors.tertiary
}

/** Balance in an inset pill: the colour carries the meaning, the recess makes it read as an instrument. */
@Composable
fun BalancePill(net: Long, currency: String, modifier: Modifier = Modifier) {
    Box(modifier.pzSurface(Elevation.Inset, RoundedCornerShape(Radii.pill)).padding(horizontal = 10.dp, vertical = 5.dp)) {
        BalanceLine(net, currency, style = Pz.type.bodySmall.copy(fontSize = 12.sp))
    }
}
