package com.pocketzero.presentation.splits

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.pocketzero.presentation.components.AppIcon
import com.pocketzero.presentation.components.Chip
import com.pocketzero.presentation.components.SectionLabel
import com.pocketzero.presentation.components.SettingRow
import com.pocketzero.presentation.theme.Pz
import com.pocketzero.presentation.theme.Spacing
import com.pocketzero.utils.Formatters

/**
 * Currency choice: quick chips for the currencies you already use (plus your main one), and "Other…" for the full
 * travel list. Selecting a chip never converts amounts; it only labels them.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun CurrencyChoice(selected: String, quick: List<String>, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    var full by remember { mutableStateOf(false) }
    val chips = (quick + selected).distinct()
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        chips.forEach { c -> Chip("${Formatters.symbol(c).trim()} $c", c == selected, { onSelect(c) }) }
        Chip("Other…", false, { full = true })
    }
    if (full) {
        ModalBottomSheet(onDismissRequest = { full = false }, containerColor = Pz.colors.surface) {
            Column(Modifier.navigationBarsPadding()) {
                SectionLabel("Currency", Modifier.padding(horizontal = Spacing.screen))
                LazyColumn(Modifier.padding(bottom = Spacing.md)) {
                    items(Formatters.travelCurrencies, key = { it }) { c ->
                        SettingRow(
                            "${Formatters.symbol(c).trim()}  $c", subtitle = Formatters.currencyName(c),
                            onClick = { onSelect(c); full = false },
                            trailing = { if (c == selected) AppIcon("check", size = 18.dp, color = Pz.colors.primary) },
                        )
                    }
                }
            }
        }
    }
}
