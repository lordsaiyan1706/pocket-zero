package com.pocketzero.presentation

import androidx.compose.ui.graphics.Color
import com.google.common.truth.Truth.assertThat
import com.pocketzero.domain.categorization.CategoryIds
import com.pocketzero.domain.categorization.DefaultCategories
import com.pocketzero.domain.categorization.MerchantResolver
import com.pocketzero.presentation.components.Marks
import com.pocketzero.presentation.theme.CategoryColors
import org.junit.Test

class MarksAndColoursTest {
    private val income = Color(0xFF2E9E5B)
    private val neutral = Color.Gray
    private val accent = Color(0xFFE5484D)

    @Test fun `every spending category has its own colour in both themes, never the accent`() {
        val ids = DefaultCategories.all.map { it.id } - setOf(CategoryIds.INCOME, CategoryIds.TRANSFERS, CategoryIds.OTHERS)
        for (dark in listOf(true, false)) {
            val colours = ids.map { CategoryColors.of(it, dark, income, neutral) }
            assertThat(colours.toSet()).hasSize(ids.size)
            assertThat(colours).doesNotContain(accent)
            assertThat(colours).doesNotContain(neutral)
        }
        // The same category is a lighter tone on graphite than on off-white.
        val lightFood = CategoryColors.of(CategoryIds.FOOD, false, income, neutral)
        val darkFood = CategoryColors.of(CategoryIds.FOOD, true, income, neutral)
        assertThat(darkFood.red + darkFood.green + darkFood.blue).isGreaterThan(lightFood.red + lightFood.green + lightFood.blue)
    }

    @Test fun `income and neutral categories follow the theme, custom categories keep a stable colour`() {
        assertThat(CategoryColors.of(CategoryIds.INCOME, true, income, neutral)).isEqualTo(income)
        assertThat(CategoryColors.of(CategoryIds.TRANSFERS, false, income, neutral)).isEqualTo(neutral)
        assertThat(CategoryColors.of("custom-pets", true, income, neutral)).isEqualTo(CategoryColors.of("custom-pets", true, income, neutral))
    }

    @Test fun `marks only for recognised names, never guessed`() {
        assertThat(Marks.brand("Swiggy")).isNotNull()
        assertThat(Marks.brand("Ramesh Stores")).isNull()
        assertThat(Marks.brand(null)).isNull()
        // The resolver's brand name is what gets a mark.
        assertThat(Marks.brand(MerchantResolver.resolve("BUNDL TECHNOLOGIES", null))).isNotNull()
        assertThat(Marks.app("com.phonepe.app")).isNotNull()
        assertThat(Marks.app("com.snapwork.hdfc")).isNull() // a bank app is not a payment app
    }
}
