package com.pocketzero.presentation.accounts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pocketzero.domain.accounts.Account
import com.pocketzero.domain.accounts.AccountActivity
import com.pocketzero.domain.accounts.AccountKind
import com.pocketzero.domain.accounts.BalanceKind
import com.pocketzero.presentation.components.Chip
import com.pocketzero.presentation.components.IconTile
import com.pocketzero.presentation.components.ScreenHeader
import com.pocketzero.presentation.components.SectionLabel
import com.pocketzero.presentation.components.SettingRow
import com.pocketzero.presentation.components.SettingsPanel
import com.pocketzero.presentation.components.ThinDivider
import com.pocketzero.presentation.components.ToggleRow
import com.pocketzero.presentation.components.TransactionRow
import com.pocketzero.presentation.settings.InputField
import com.pocketzero.presentation.theme.Pz
import com.pocketzero.presentation.theme.Spacing
import com.pocketzero.utils.Formatters

fun kindIcon(kind: AccountKind) = when (kind) {
    AccountKind.BANK -> "bank"
    AccountKind.CARD -> "card"
    AccountKind.WALLET -> "wallet"
    AccountKind.CASH -> "cash"
}

private fun kindPlural(kind: AccountKind) = when (kind) {
    AccountKind.BANK -> "Bank accounts"
    AccountKind.CARD -> "Credit cards"
    AccountKind.WALLET -> "Wallets"
    AccountKind.CASH -> "Cash"
}

fun balanceLabel(kind: BalanceKind?) = when (kind) {
    BalanceKind.AVAILABLE_BALANCE, null -> "Balance"
    BalanceKind.AVAILABLE_LIMIT -> "Available limit"
    BalanceKind.OUTSTANDING -> "Outstanding"
}

/** "Balance ₹20,000 · as of 12 Dec": only what a message reported, with its date. */
fun reportedLine(a: Account): String? {
    val amount = a.reportedBalanceMinor ?: return null
    val at = a.balanceReportedAt ?: return null
    return "${balanceLabel(a.reportedBalanceKind)} ${Formatters.money(amount, a.currency)} · as of ${Formatters.fullDate(at)}"
}

@Composable
fun AccountsScreen(viewModel: AccountsViewModel, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val s by viewModel.state.collectAsStateWithLifecycle()
    AccountsContent(s, onBack, onOpen)
}

@Composable
fun AccountsContent(s: AccountsState, onBack: () -> Unit, onOpen: (String) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Accounts", onBack = onBack)
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Text(
                    "Accounts and cards found in your messages, by their masked numbers. Balances appear only when a message " +
                        "reported one, with its date; Pocket Zero doesn't estimate them.",
                    style = Pz.type.bodySmall, color = Pz.colors.secondary, modifier = Modifier.padding(horizontal = Spacing.screen),
                )
            }
            if (s.loaded && s.rows.isEmpty()) {
                item {
                    Text(
                        "No accounts yet. They appear as messages that name an account (\"A/c XX1234\") arrive.",
                        style = Pz.type.body, color = Pz.colors.secondary, modifier = Modifier.padding(Spacing.screen),
                    )
                }
            }
            s.rows.groupBy { it.account.kind }.forEach { (kind, rows) ->
                item {
                    SettingsPanel(kindPlural(kind)) {
                        rows.forEachIndexed { i, r ->
                            if (i > 0) ThinDivider(Modifier.padding(start = 16.dp))
                            AccountRowView(r, onClick = { onOpen(r.account.id) })
                        }
                    }
                }
            }
            if (s.hidden.isNotEmpty()) {
                item {
                    SettingsPanel("Hidden") {
                        s.hidden.forEach { r -> AccountRowView(r, onClick = { onOpen(r.account.id) }) }
                    }
                }
            }
            item { Spacer(Modifier.height(96.dp)) }
        }
    }
}

@Composable
private fun AccountRowView(r: AccountRow, onClick: () -> Unit) {
    SettingRow(
        r.account.displayName,
        icon = kindIcon(r.account.kind),
        subtitle = reportedLine(r.account) ?: "No balance reported",
        value = "${r.entries}",
        onClick = onClick,
    )
}

@Composable
fun AccountDetailScreen(viewModel: AccountDetailViewModel, onBack: () -> Unit, onOpenTransaction: (String) -> Unit) {
    val s by viewModel.state.collectAsStateWithLifecycle()
    AccountDetailContent(s, onBack, onOpenTransaction, viewModel::rename, viewModel::setKind, viewModel::setHidden)
}

@Composable
fun AccountDetailContent(
    s: AccountDetailState,
    onBack: () -> Unit,
    onOpenTransaction: (String) -> Unit,
    onRename: (String) -> Unit,
    onKind: (AccountKind) -> Unit,
    onHidden: (Boolean) -> Unit,
) {
    var renaming by remember { mutableStateOf(false) }
    val a = s.account
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(a?.displayName ?: "Account", onBack = onBack)
        if (a == null) {
            if (s.loaded) Text("This account no longer exists.", style = Pz.type.body, color = Pz.colors.secondary, modifier = Modifier.padding(Spacing.screen))
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize()) {
            item { Summary(a, s.month) }
            item {
                SettingsPanel("Details") {
                    SettingRow("Name", value = a.displayName, onClick = { renaming = true })
                    SettingRow("Institution", value = a.institution ?: "Not identified")
                    a.suffix?.let { SettingRow("Number", value = "••$it") }
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                        Text("Kind", style = Pz.type.body, color = Pz.colors.primary)
                        Spacer(Modifier.height(Spacing.sm))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AccountKind.entries.forEach { k -> Chip(Account.kindLabel(k), a.kind == k, { onKind(k) }) }
                        }
                    }
                    ToggleRow(
                        "Hide this account", a.hidden, onHidden,
                        subtitle = "For numbers that aren't yours. Its entries stay in your ledger.",
                    )
                }
            }
            if (s.entries.isNotEmpty()) {
                item { SectionLabel("Entries", Modifier.padding(start = Spacing.screen, top = Spacing.lg, bottom = Spacing.sm)) }
                items(s.entries, key = { it.id }) { t -> TransactionRow(t, s.categories, { onOpenTransaction(t.id) }, showDate = true) }
            }
            item { Spacer(Modifier.height(96.dp)) }
        }
    }
    if (renaming) {
        var text by remember { mutableStateOf(a?.name ?: "") }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text("Name this account", style = Pz.type.title, color = Pz.colors.primary) },
            text = { InputField(text, { text = it }, a?.defaultName ?: "") },
            confirmButton = { TextButton({ onRename(text); renaming = false }) { Text("SAVE", style = Pz.type.label, color = Pz.colors.primary) } },
            dismissButton = { TextButton({ renaming = false }) { Text("CANCEL", style = Pz.type.label, color = Pz.colors.secondary) } },
        )
    }
}

@Composable
private fun Summary(a: Account, month: AccountActivity?) {
    Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = Spacing.md)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(kindIcon(a.kind))
            Spacer(Modifier.width(Spacing.md))
            Column {
                val amount = a.reportedBalanceMinor
                if (amount != null && a.balanceReportedAt != null) {
                    Text(balanceLabel(a.reportedBalanceKind).uppercase(), style = Pz.type.label, color = Pz.colors.secondary)
                    Text(Formatters.money(amount, a.currency), style = Pz.type.monoLarge, color = Pz.colors.primary)
                    Text("Reported in a message on ${Formatters.fullDate(a.balanceReportedAt)}", style = Pz.type.bodySmall, color = Pz.colors.tertiary)
                } else {
                    Text("No balance reported yet", style = Pz.type.body, color = Pz.colors.secondary)
                    Text("Shown when a message includes one", style = Pz.type.bodySmall, color = Pz.colors.tertiary)
                }
            }
        }
        if (month != null && month.entries > 0) {
            Spacer(Modifier.height(Spacing.md))
            SectionLabel("This month")
            Spacer(Modifier.height(6.dp))
            val line = if (a.kind == AccountKind.CARD) {
                listOfNotNull(
                    "Charged ${Formatters.money(month.moneyOutMinor, a.currency)}",
                    month.cardRefundsMinor.takeIf { it > 0 }?.let { "refunded ${Formatters.money(it, a.currency)}" },
                    month.cardPaymentsMinor.takeIf { it > 0 }?.let { "paid ${Formatters.money(it, a.currency)}" },
                ).joinToString(" · ")
            } else {
                "In ${Formatters.money(month.moneyInMinor, a.currency)} · out ${Formatters.money(month.moneyOutMinor, a.currency)}"
            }
            Text(line, style = Pz.type.body, color = Pz.colors.primary)
            Text("From ${month.entries} recorded ${if (month.entries == 1) "entry" else "entries"}; anything not captured isn't included.", style = Pz.type.bodySmall, color = Pz.colors.tertiary)
        }
    }
}
