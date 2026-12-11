package com.pocketzero.presentation.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pocketzero.presentation.theme.Pz

/**
 * A 5x7 dot-matrix font drawn on Canvas. No font files are bundled; every glyph is defined here.
 * Each glyph is 7 rows of 5 bits.
 */
object DotFont {
    const val W = 5
    const val H = 7

    private fun g(vararg rows: String): IntArray = rows.map { r -> r.fold(0) { acc, c -> (acc shl 1) or if (c == '#') 1 else 0 } }.toIntArray()

    val glyphs: Map<Char, IntArray> = mapOf(
        '0' to g(".###.", "#...#", "#..##", "#.#.#", "##..#", "#...#", ".###."),
        '1' to g("..#..", ".##..", "..#..", "..#..", "..#..", "..#..", ".###."),
        '2' to g(".###.", "#...#", "....#", "...#.", "..#..", ".#...", "#####"),
        '3' to g("####.", "....#", "....#", ".###.", "....#", "....#", "####."),
        '4' to g("...#.", "..##.", ".#.#.", "#..#.", "#####", "...#.", "...#."),
        '5' to g("#####", "#....", "####.", "....#", "....#", "#...#", ".###."),
        '6' to g("..##.", ".#...", "#....", "####.", "#...#", "#...#", ".###."),
        '7' to g("#####", "....#", "...#.", "..#..", ".#...", ".#...", ".#..."),
        '8' to g(".###.", "#...#", "#...#", ".###.", "#...#", "#...#", ".###."),
        '9' to g(".###.", "#...#", "#...#", ".####", "....#", "...#.", ".##.."),
        'A' to g(".###.", "#...#", "#...#", "#####", "#...#", "#...#", "#...#"),
        'B' to g("####.", "#...#", "#...#", "####.", "#...#", "#...#", "####."),
        'C' to g(".###.", "#...#", "#....", "#....", "#....", "#...#", ".###."),
        'D' to g("####.", "#...#", "#...#", "#...#", "#...#", "#...#", "####."),
        'E' to g("#####", "#....", "#....", "####.", "#....", "#....", "#####"),
        'F' to g("#####", "#....", "#....", "####.", "#....", "#....", "#...."),
        'G' to g(".###.", "#...#", "#....", "#.###", "#...#", "#...#", ".####"),
        'H' to g("#...#", "#...#", "#...#", "#####", "#...#", "#...#", "#...#"),
        'I' to g(".###.", "..#..", "..#..", "..#..", "..#..", "..#..", ".###."),
        'J' to g("..###", "...#.", "...#.", "...#.", "...#.", "#..#.", ".##.."),
        'K' to g("#...#", "#..#.", "#.#..", "##...", "#.#..", "#..#.", "#...#"),
        'L' to g("#....", "#....", "#....", "#....", "#....", "#....", "#####"),
        'M' to g("#...#", "##.##", "#.#.#", "#.#.#", "#...#", "#...#", "#...#"),
        'N' to g("#...#", "#...#", "##..#", "#.#.#", "#..##", "#...#", "#...#"),
        'O' to g(".###.", "#...#", "#...#", "#...#", "#...#", "#...#", ".###."),
        'P' to g("####.", "#...#", "#...#", "####.", "#....", "#....", "#...."),
        'Q' to g(".###.", "#...#", "#...#", "#...#", "#.#.#", "#..#.", ".##.#"),
        'R' to g("####.", "#...#", "#...#", "####.", "#.#..", "#..#.", "#...#"),
        'S' to g(".####", "#....", "#....", ".###.", "....#", "....#", "####."),
        'T' to g("#####", "..#..", "..#..", "..#..", "..#..", "..#..", "..#.."),
        'U' to g("#...#", "#...#", "#...#", "#...#", "#...#", "#...#", ".###."),
        'V' to g("#...#", "#...#", "#...#", "#...#", "#...#", ".#.#.", "..#.."),
        'W' to g("#...#", "#...#", "#...#", "#.#.#", "#.#.#", "#.#.#", ".#.#."),
        'X' to g("#...#", "#...#", ".#.#.", "..#..", ".#.#.", "#...#", "#...#"),
        'Y' to g("#...#", "#...#", ".#.#.", "..#..", "..#..", "..#..", "..#.."),
        'Z' to g("#####", "....#", "...#.", "..#..", ".#...", "#....", "#####"),
        '₹' to g("#####", "..#..", "#####", "..#..", "###..", "..##.", "...##"),
        '$' to g("..#..", ".####", "#.#..", ".###.", "..#.#", "####.", "..#.."),
        '€' to g("..###", ".#...", "####.", ".#...", "####.", ".#...", "..###"),
        '£' to g("..##.", ".#..#", ".#...", "###..", ".#...", ".#..#", "#.##."),
        ',' to g(".....", ".....", ".....", ".....", ".....", "..#..", ".#..."),
        '.' to g(".....", ".....", ".....", ".....", ".....", ".....", "..#.."),
        '-' to g(".....", ".....", ".....", ".###.", ".....", ".....", "....."),
        '+' to g(".....", "..#..", "..#..", "#####", "..#..", "..#..", "....."),
        '%' to g("##...", "##..#", "...#.", "..#..", ".#...", "#..##", "...##"),
        ':' to g(".....", "..#..", ".....", ".....", ".....", "..#..", "....."),
        '/' to g("....#", "....#", "...#.", "..#..", ".#...", "#....", "#...."),
        ' ' to g(".....", ".....", ".....", ".....", ".....", ".....", "....."),
    )

    /** Narrow glyphs for punctuation so numbers keep tight, natural spacing. */
    fun width(c: Char): Int = when (c) {
        ',', '.', ':' -> 2
        ' ' -> 3
        else -> W
    }

    fun columnOffset(c: Char): Int = when (c) {
        ',', '.', ':' -> 1
        else -> 0
    }

    fun glyph(c: Char): IntArray = glyphs[c.uppercaseChar()] ?: glyphs[' ']!!
}

/**
 * Renders text as a grid of dots. [reveal] (0..1) lights dots progressively for the entry animation.
 */
@Composable
fun DotMatrixText(
    text: String,
    modifier: Modifier = Modifier,
    dot: Dp = 4.dp,
    gap: Dp = 1.5.dp,
    color: Color = Pz.colors.primary,
    offColor: Color? = null,
    reveal: Float = 1f,
) {
    val density = LocalDensity.current
    val pitchPx = with(density) { (dot + gap).toPx() }
    val dotPx = with(density) { dot.toPx() }
    val columns = text.sumOf { DotFont.width(it) + 1 } - 1
    val widthDp = with(density) { (columns.coerceAtLeast(1) * pitchPx).toDp() }
    val heightDp = with(density) { (DotFont.H * pitchPx).toDp() }
    Canvas(
        modifier
            .size(widthDp, heightDp)
            .semantics { contentDescription = text },
    ) {
        var col = 0
        val radius = dotPx / 2f
        val totalDots = columns * DotFont.H
        text.forEach { ch ->
            val glyph = DotFont.glyph(ch)
            val w = DotFont.width(ch)
            val off = DotFont.columnOffset(ch)
            for (row in 0 until DotFont.H) {
                for (x in 0 until w) {
                    val bit = (glyph[row] shr (DotFont.W - 1 - (x + off))) and 1
                    val cx = (col + x) * pitchPx + radius
                    val cy = row * pitchPx + radius
                    val order = ((col + x) * DotFont.H + row).toFloat() / totalDots.coerceAtLeast(1)
                    if (bit == 1 && order <= reveal) {
                        drawCircle(color, radius, Offset(cx, cy))
                    } else if (offColor != null) {
                        drawCircle(offColor, radius, Offset(cx, cy))
                    }
                }
            }
            col += w + 1
        }
    }
}

/** Animated "scanning" dot row used while notifications are being processed. */
@Composable
fun DotScanner(modifier: Modifier = Modifier, dots: Int = 12, active: Boolean = true, color: Color = Pz.colors.primary, dim: Color = Pz.colors.dotOff) {
    val transition = rememberInfiniteTransition(label = "scan")
    val pos by transition.animateFloat(0f, dots.toFloat(), infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart), label = "pos")
    Canvas(modifier.size(width = (dots * 8).dp, height = 4.dp)) {
        val pitch = size.width / dots
        val r = size.height / 2
        for (i in 0 until dots) {
            val dist = kotlin.math.abs(i - pos)
            val alpha = if (active) (1f - dist / 3f).coerceIn(0f, 1f) else 0f
            drawCircle(dim, r, Offset(i * pitch + r, r))
            if (alpha > 0f) drawCircle(color.copy(alpha = alpha), r, Offset(i * pitch + r, r))
        }
    }
}

/** Small pulsing dot: the "listening" indicator. */
@Composable
fun PulseDot(color: Color, modifier: Modifier = Modifier, size: Dp = 8.dp, pulsing: Boolean = true) {
    val transition = rememberInfiniteTransition(label = "pulse")
    val alpha by transition.animateFloat(0.25f, 1f, infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "a")
    Canvas(modifier.size(size)) { drawCircle(color.copy(alpha = if (pulsing) alpha else 1f)) }
}

/** Dot-matrix loading animation: a 3x3 grid lighting in sequence. */
@Composable
fun DotLoader(modifier: Modifier = Modifier, color: Color = Pz.colors.primary) {
    val transition = rememberInfiniteTransition(label = "loader")
    val t by transition.animateFloat(0f, 9f, infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "t")
    val order = intArrayOf(0, 1, 2, 5, 8, 7, 6, 3, 4)
    Canvas(modifier.size(22.dp)) {
        val pitch = size.width / 3
        val r = pitch * 0.32f
        for (i in 0 until 9) {
            val idx = order.indexOf(i)
            val d = ((t - idx + 9) % 9)
            val a = (1f - d / 4f).coerceIn(0.12f, 1f)
            drawCircle(color.copy(alpha = a), r, Offset((i % 3) * pitch + pitch / 2, (i / 3) * pitch + pitch / 2))
        }
    }
}

/** Reveal animation progress for a dot-matrix value that should "boot up" once. */
@Composable
fun rememberReveal(key: Any?, durationMs: Int = 700): Float {
    val anim = remember(key) { Animatable(0f) }
    LaunchedEffect(key) { anim.animateTo(1f, tween(durationMs, easing = LinearEasing)) }
    return anim.value
}
