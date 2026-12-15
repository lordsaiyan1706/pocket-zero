package com.pocketzero.presentation.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.pocketzero.domain.categorization.CategoryIds

/**
 * One colour per category, used for its icon everywhere it appears. Muted, ink-like hues (no neon): a deeper tone on
 * the warm off-white light theme and a lighter one on graphite, so each category reads as the same colour in both.
 * Transfers and Others stay neutral; Income uses the theme's income colour. The accent coral is never used, so
 * it keeps meaning "attention".
 */
object CategoryColors {
    private class Tone(val light: Long, val dark: Long)

    private val tones: Map<String, Tone> = mapOf(
        CategoryIds.FOOD to Tone(0xFFA8641C, 0xFFE0A35C),          // ochre
        CategoryIds.GROCERIES to Tone(0xFF5B7A2C, 0xFFA6C46E),     // olive
        CategoryIds.SHOPPING to Tone(0xFF8A3F72, 0xFFD38FC0),      // plum
        CategoryIds.TRANSPORT to Tone(0xFF3C5E8E, 0xFF8FB0DC),     // slate blue
        CategoryIds.FUEL to Tone(0xFF8E4A2E, 0xFFD5937A),          // rust
        CategoryIds.ENTERTAINMENT to Tone(0xFF664FA0, 0xFFAD9AE0), // violet
        CategoryIds.BILLS to Tone(0xFF85701A, 0xFFD6BE62),         // mustard
        CategoryIds.HEALTHCARE to Tone(0xFF2B7A74, 0xFF7CC6BE),    // teal
        CategoryIds.TRAVEL to Tone(0xFF2E6F95, 0xFF80BCE0),        // cerulean
        CategoryIds.EDUCATION to Tone(0xFF46529A, 0xFF9AA5E2),     // indigo
        CategoryIds.RENT to Tone(0xFF77583B, 0xFFC5A283),          // walnut
        CategoryIds.SUBSCRIPTIONS to Tone(0xFF8C3450, 0xFFD98AA0), // wine
        CategoryIds.PERSONAL_CARE to Tone(0xFF4F7C68, 0xFF9CC6B3), // sage
        CategoryIds.CASH to Tone(0xFF5E6A57, 0xFFAAB6A4),          // banknote grey-green
        CategoryIds.CARD_BILL to Tone(0xFF55606E, 0xFFA5AFBC),     // steel
        CategoryIds.INVESTMENTS to Tone(0xFF2F6B4F, 0xFF86C2A2),   // bottle green
        CategoryIds.LOANS to Tone(0xFF6B4A6E, 0xFFB79BBB),         // mauve
    )

    /** Hues for categories the user created, picked by id so each keeps its colour. */
    private val custom: List<Tone> = tones.values.toList()

    fun of(categoryId: String, dark: Boolean, income: Color, neutral: Color): Color = when (categoryId) {
        CategoryIds.INCOME -> income
        CategoryIds.TRANSFERS, CategoryIds.OTHERS -> neutral
        else -> {
            val tone = tones[categoryId] ?: custom[Math.floorMod(categoryId.hashCode(), custom.size)]
            Color(if (dark) tone.dark else tone.light)
        }
    }

    @Composable
    fun of(categoryId: String): Color = of(categoryId, Pz.colors.isDark, Pz.colors.income, Pz.colors.secondary)
}
