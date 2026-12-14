package com.pocketzero.presentation.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pocketzero.presentation.components.Chip
import com.pocketzero.presentation.components.PrimaryButton
import com.pocketzero.presentation.components.ScreenHeader
import com.pocketzero.presentation.components.SectionLabel
import com.pocketzero.presentation.components.SettingsPanel
import com.pocketzero.presentation.components.ThinDivider
import com.pocketzero.presentation.components.ToggleRow
import com.pocketzero.presentation.theme.Pz
import com.pocketzero.presentation.theme.Spacing
import com.pocketzero.utils.Formatters

/** How credit card bills are counted, and the user's card bill payee rules. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CardBillsScreen(viewModel: SettingsViewModel, onBack: () -> Unit) {
    val s by viewModel.settings.collectAsStateWithLifecycle()
    val suggestions by viewModel.cardBillSuggestions.collectAsStateWithLifecycle()
    var text by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<String?>(null) }
    var removing by remember { mutableStateOf<Pair<String, List<String>>?>(null) }
    val c = Pz.colors

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Credit card bills", onBack = onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Text(
                "Paying a card bill isn't new spending: it pays for card purchases made earlier. Pocket Zero normally counts " +
                    "those purchases one by one and leaves the bill out, so nothing counts twice.",
                style = Pz.type.bodySmall, color = c.secondary, modifier = Modifier.padding(horizontal = Spacing.screen),
            )

            SettingsPanel("Counting") {
                ToggleRow(
                    "Count card bills as spending", s.countCardBills, viewModel::setCountCardBills,
                    subtitle = "Turn on if your card purchases aren't captured. Bills then count under \"Credit card bill\", and card purchases and card refunds are left out.",
                )
            }

            SettingsPanel("Your card bill rules") {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text(
                        "Payments whose payee name, UPI ID or bank description contains this text are card bills: past payments now, and new ones as they're captured or imported.",
                        style = Pz.type.bodySmall, color = c.secondary,
                    )
                    Spacer(Modifier.height(Spacing.sm))
                    InputField(text, { text = it; result = null }, "e.g. AU SMALL FINANCE or nkcc@hdfcbank")
                    Spacer(Modifier.height(Spacing.sm))
                    PrimaryButton("Add rule", { viewModel.addCardBillRule(text) { msg -> result = msg; if (msg.startsWith("Added")) text = "" } }, Modifier.fillMaxWidth(), enabled = text.isNotBlank())
                    result?.let { Text(it, style = Pz.type.bodySmall, color = if (it.startsWith("Added")) c.income else c.expense, modifier = Modifier.padding(top = Spacing.sm)) }
                    if (suggestions.isNotEmpty()) {
                        Spacer(Modifier.height(Spacing.md))
                        Text("Recent larger payees (tap to fill in)", style = Pz.type.bodySmall, color = c.tertiary)
                        Spacer(Modifier.height(Spacing.sm))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            suggestions.forEach { (name, total) ->
                                Chip("${name.take(22)} · ${Formatters.compact(total, s.currency)}", false, { text = name; result = null })
                            }
                        }
                    }
                }
                if (s.cardBillPayees.isNotEmpty()) {
                    ThinDivider()
                    s.cardBillPayees.sorted().forEach { rule ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(rule, style = Pz.type.body, color = c.primary, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("Remove", style = Pz.type.bodySmall, color = c.secondary,
                                modifier = Modifier.clickable { viewModel.cardBillRuleImpact(rule) { ids -> removing = rule to ids } }.padding(start = Spacing.md))
                        }
                    }
                }
            }

            SettingsPanel("Built in") {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        "Payments to CRED",
                        "Alerts mentioning a credit card bill, dues or payment, or a payment received towards your card",
                        "Statement lines mentioning \"credit card\", \"CC payment\", \"card bill\" or \"payment on CRED\"",
                    ).forEach { Text("· $it", style = Pz.type.bodySmall, color = c.secondary) }
                    Text("You can also change any single payment's type from its details.", style = Pz.type.bodySmall, color = c.tertiary)
                }
            }
            Spacer(Modifier.height(120.dp))
        }
    }

    removing?.let { (rule, ids) ->
        PzDialog(
            "Remove \"$rule\"?", { removing = null },
            confirmText = if (ids.isEmpty()) "Remove" else "Remove and change back",
            onConfirm = { viewModel.removeCardBillRule(rule, ids); removing = null },
        ) {
            Column {
                Text(
                    if (ids.isEmpty()) "New payments won't be treated as card bills by this rule."
                    else "${ids.size} past ${if (ids.size == 1) "payment was" else "payments were"} made card bills only by this rule. They'll go back to ordinary expenses.",
                    style = Pz.type.body, color = c.secondary,
                )
                if (ids.isNotEmpty()) {
                    Text(
                        "Keep them as card bills instead", style = Pz.type.body, color = c.primary,
                        modifier = Modifier.clickable { viewModel.removeCardBillRule(rule, emptyList()); removing = null }.padding(top = Spacing.md),
                    )
                }
            }
        }
    }
}
