package com.pocketzero.presentation.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pocketzero.presentation.theme.Pz

/** Pixel-grid iconography (7x7). Drawn as rounded squares, matching the dot-matrix language. */
object PixelIcons {
    private val icons: Map<String, List<String>> = mapOf(
        "home" to listOf("...#...", "..###..", ".#####.", "#######", ".#...#.", ".#.#.#.", ".#.#.#."),
        "activity" to listOf("#######", ".......", "#####..", ".......", "######.", ".......", "####..."),
        "insights" to listOf("......#", "......#", "....#.#", "....#.#", "..#.#.#", "..#.#.#", "#.#.#.#"),
        "settings" to listOf("..#.#..", ".#####.", "##...##", ".#...#.", "##...##", ".#####.", "..#.#.."),
        "plus" to listOf("...#...", "...#...", "...#...", "#######", "...#...", "...#...", "...#..."),
        "search" to listOf(".###...", "#...#..", "#...#..", "#...#..", ".####..", "....##.", ".....##"),
        "filter" to listOf("#######", ".#####.", "..###..", "...#...", "...#...", "...#...", "...#..."),
        "check" to listOf(".......", "......#", ".....#.", "#...#..", ".#.#...", "..#....", "......."),
        "back" to listOf("...#...", "..#....", ".#.....", "#######", ".#.....", "..#....", "...#..."),
        "close" to listOf("#.....#", ".#...#.", "..#.#..", "...#...", "..#.#..", ".#...#.", "#.....#"),
        "chevron" to listOf("..#....", "...#...", "....#..", ".....#.", "....#..", "...#...", "..#...."),
        "trash" to listOf("..###..", "#######", ".#...#.", ".#.#.#.", ".#.#.#.", ".#...#.", "..###.."),
        "edit" to listOf(".....##", "....###", "...###.", "..###..", ".###...", "##.....", "###...."),
        "lock" to listOf("..###..", ".#...#.", ".#...#.", "#######", "###.###", "###.###", "#######"),
        "bell" to listOf("...#...", "..###..", ".#####.", ".#####.", ".#####.", "#######", "...#..."),
        "repeat" to listOf(".#####.", "#.....#", "#...###", "#....#.", ".#.....", "###...#", ".#####."),
        "link" to listOf("....##.", "...#..#", "..#..#.", ".#.##..", "#..#...", "#..#...", ".##...."),
        "swap" to listOf("..#....", ".######", "..#....", ".......", "....#..", "######.", "....#.."),
        "arrow_in" to listOf("...#...", "...#...", "...#...", "#..#..#", ".#.#.#.", "..###..", "...#..."),
        "arrow_out" to listOf("...#...", "..###..", ".#.#.#.", "#..#..#", "...#...", "...#...", "...#..."),
        "food" to listOf("#.#.#..", "#.#.#.#", "#####.#", "..#..##", "..#...#", "..#...#", "..#...#"),
        "basket" to listOf("..#.#..", ".#...#.", "#######", "#.#.#.#", "#.#.#.#", ".#.#.#.", ".#####."),
        "bag" to listOf("..###..", ".#...#.", "#######", "#.....#", "#.....#", "#.....#", "#######"),
        "car" to listOf(".......", "..###..", ".#...#.", "#######", "#######", ".#...#.", "......."),
        "fuel" to listOf("####...", "#..#.#.", "#..#..#", "####..#", "####..#", "####.#.", "####..."),
        "play" to listOf("#......", "###....", "#####..", "#######", "#####..", "###....", "#......"),
        "bolt" to listOf("....##.", "...##..", "..##...", ".######", "...##..", "..##...", ".##...."),
        "health" to listOf("..###..", "..#.#..", "###.###", "#.....#", "###.###", "..#.#..", "..###.."),
        "plane" to listOf("...#...", "..###..", ".#####.", "#######", "...#...", "..###..", ".#.#.#."),
        "book" to listOf("###.###", "#..#..#", "#..#..#", "#..#..#", "#..#..#", "###.###", "...#..."),
        "spark" to listOf("...#...", "...#...", "..###..", "#######", "..###..", "...#...", "...#..."),
        "cash" to listOf("#######", "#.....#", "#..#..#", "#.###.#", "#..#..#", "#.....#", "#######"),
        "dot" to listOf(".......", "..###..", ".#####.", ".#####.", ".#####.", "..###..", "......."),
        "shield" to listOf("#######", "#.....#", "#.....#", "#.....#", ".#...#.", "..#.#..", "...#..."),
        "download" to listOf("...#...", "...#...", "#..#..#", ".#.#.#.", "..###..", "...#...", "#######"),
        "upload" to listOf("...#...", "..###..", ".#.#.#.", "#..#..#", "...#...", "...#...", "#######"),
        "flask" to listOf("..###..", "..#.#..", "..#.#..", ".#...#.", "#.....#", "#.###.#", "#######"),
        "warning" to listOf("...#...", "..#.#..", "..#.#..", ".#.#.#.", ".#...#.", "#..#..#", "#######"),
    )

    fun has(name: String) = icons.containsKey(name)
    fun pattern(name: String): List<String> = icons[name] ?: icons.getValue("dot")
}

@Composable
fun PixelIcon(name: String, modifier: Modifier = Modifier, size: Dp = 18.dp, color: Color = Pz.colors.primary) {
    val pattern = PixelIcons.pattern(name)
    Canvas(modifier.size(size)) {
        val cell = this.size.width / 7f
        val gap = cell * 0.18f
        pattern.forEachIndexed { y, row ->
            row.forEachIndexed { x, c ->
                if (c == '#') {
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(x * cell + gap / 2, y * cell + gap / 2),
                        size = Size(cell - gap, cell - gap),
                        cornerRadius = CornerRadius(cell * 0.3f),
                    )
                }
            }
        }
    }
}
