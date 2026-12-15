package com.pocketzero.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketzero.presentation.theme.Elevation
import com.pocketzero.presentation.theme.Pz
import com.pocketzero.presentation.theme.Radii
import com.pocketzero.presentation.theme.pzSurface
import kotlin.math.max
import kotlin.random.Random

/** Thermal-paper ink and type. Paper stays warm off-white in both themes, like the real thing. */
object ReceiptInk {
    val ink = Color(0xFF1C1C1C)
    val faint = Color(0xFF6B6862)
    val mono = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, letterSpacing = 0.4.sp, color = ink)
    val monoBold = mono.copy(fontWeight = FontWeight.Bold)
    val small = mono.copy(fontSize = 11.sp, color = faint, letterSpacing = 0.8.sp)
}

/**
 * A strip of thermal paper: warm off-white with a fixed fine speckle, a soft shadow, a slightly darker lower edge and
 * a torn (zigzag) bottom. Everything is drawn in vectors; content is printed on top.
 */
@Composable
fun ThermalReceipt(modifier: Modifier = Modifier, tearDepth: Dp = 6.dp, content: @Composable ColumnScope.() -> Unit) {
    val m = Pz.materials
    Column(
        modifier
            .shadow(10.dp, RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp), ambientColor = Color.Black, spotColor = Color.Black, clip = false)
            .drawBehind {
                val tooth = 8.dp.toPx()
                val depth = tearDepth.toPx()
                val bottom = size.height
                val paper = Path().apply {
                    moveTo(0f, 0f)
                    lineTo(size.width, 0f)
                    lineTo(size.width, bottom - depth)
                    var x = size.width
                    var down = true
                    while (x > 0f) {
                        x = max(0f, x - tooth / 2)
                        lineTo(x, if (down) bottom else bottom - depth)
                        down = !down
                    }
                    close()
                }
                drawPath(paper, Brush.verticalGradient(listOf(m.paper, m.paper, m.paperShade.copy(alpha = 0.55f).compositeOver(m.paper))))
                // Fixed speckle: same pattern every frame, ~1 dot per 120 px².
                val rnd = Random(29)
                val dots = (size.width * size.height / (120f * density * density)).toInt().coerceAtMost(900)
                repeat(dots) {
                    val px = rnd.nextFloat() * size.width
                    val py = rnd.nextFloat() * (bottom - depth)
                    drawCircle(ReceiptInk.ink.copy(alpha = 0.025f + rnd.nextFloat() * 0.035f), 0.5f * density, Offset(px, py))
                }
                // Light catch along the top edge where the paper was cut.
                drawLine(Color.White.copy(alpha = 0.7f), Offset(0f, 0.5f), Offset(size.width, 0.5f), 1f)
            }
            .padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 16.dp + tearDepth),
        content = content,
    )
}

private fun Color.compositeOver(bg: Color): Color {
    val a = alpha
    return Color(red * a + bg.red * (1 - a), green * a + bg.green * (1 - a), blue * a + bg.blue * (1 - a), 1f)
}

/** A printed line: label left, value right. [reveal] (0..1) prints it (used for the settle-in). */
@Composable
fun ReceiptLine(label: String, value: String, bold: Boolean = false, reveal: Float = 1f, labelColor: Color = ReceiptInk.ink) {
    val style = if (bold) ReceiptInk.monoBold else ReceiptInk.mono
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp).graphicsLayer { alpha = reveal; translationY = (1 - reveal) * 4.dp.toPx() }, verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = style.copy(color = labelColor), modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.width(12.dp))
        Text(value, style = style, maxLines = 1)
    }
}

@Composable
fun ReceiptHeader(text: String) {
    Text(text.uppercase(), style = ReceiptInk.monoBold.copy(letterSpacing = 1.6.sp), modifier = Modifier.padding(bottom = 6.dp))
}

/** Dashed rule, as a thermal printer draws it. */
@Composable
fun ReceiptRule() {
    Canvas(Modifier.fillMaxWidth().height(13.dp)) {
        val y = size.height / 2
        drawLine(ReceiptInk.ink.copy(alpha = 0.45f), Offset(0f, y), Offset(size.width, y), 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())))
    }
}

/** A thin printed bar (thermal ink, so a dither-like grey rather than a coloured fill). */
@Composable
fun ReceiptBar(fraction: Float) {
    Canvas(Modifier.fillMaxWidth().height(5.dp).padding(vertical = 1.dp)) {
        drawRect(ReceiptInk.ink.copy(alpha = 0.08f), size = size)
        drawRect(ReceiptInk.ink.copy(alpha = 0.6f), size = size.copy(width = size.width * fraction.coerceIn(0f, 1f)))
    }
}

/** Tactile category container: a raised rounded square holding an outline icon, washed faintly in its colour. */
@Composable
fun CategoryChip(icon: String, modifier: Modifier = Modifier, size: Dp = 36.dp, tint: Color = Pz.colors.primary) {
    val shape = RoundedCornerShape(Radii.xs + 4.dp)
    Box(modifier.size(size).pzSurface(Elevation.Raised, shape).background(tint.copy(alpha = 0.09f), shape), contentAlignment = Alignment.Center) {
        AppIcon(icon, size = size * 0.48f, color = tint)
    }
}

