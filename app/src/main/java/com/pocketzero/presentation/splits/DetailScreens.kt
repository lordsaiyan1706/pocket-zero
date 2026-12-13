package com.pocketzero.presentation.splits

import android.content.Intent
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pocketzero.domain.splits.SplitMethod
import com.pocketzero.presentation.components.Avatar
import com.pocketzero.presentation.components.BalanceLine
import com.pocketzero.presentation.components.HeroFigure
import com.pocketzero.presentation.components.IconAction
import com.pocketzero.presentation.components.PrimaryButton
import com.pocketzero.presentation.components.ScreenHeader
import com.pocketzero.presentation.components.SecondaryButton
import com.pocketzero.presentation.components.SectionLabel
import com.pocketzero.presentation.components.SettingRow
import com.pocketzero.presentation.components.ThinDivider
import com.pocketzero.presentation.components.balanceColor
import com.pocketzero.presentation.settings.PzDialog
import com.pocketzero.presentation.theme.Pz
import com.pocketzero.presentation.theme.Spacing
import com.pocketzero.utils.Formatters
import androidx.compose.ui.unit.sp

@Composable
fun SplitExpenseDetailScreen(vm: SplitsViewModel, expenseId: String, nav: SplitsNav, onEdit: () -> Unit, onOpenTransaction: (String) -> Unit) {
    val snap by vm.snapshot.collectAsStateWithLifecycle()
    val cats by vm.categories.collectAsStateWithLifecycle()
    var confirmDelete by remember { mutableStateOf(false) }
    val sn = snap ?: return
    val e = sn.expenses.firstOrNull { it.id == expenseId }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Expense", onBack = nav::back) {
            if (e != null) {
                IconAction("edit", "Edit", onEdit)
                IconAction("trash", "Delete", { confirmDelete = true })
            }
        }
        if (e == null) { Text("This expense was deleted.", style = Pz.type.body, color = Pz.colors.secondary, modifier = Modifier.padding(Spacing.screen)); return@Column }
        LazyColumn {
            item {
                Column(Modifier.padding(horizontal = Spacing.screen)) {
                    SectionLabel(listOfNotNull(e.groupId?.let { sn.groupsById[it]?.name }, cats[e.categoryId]?.name).joinToString(" · "))
                    Spacer(Modifier.height(Spacing.sm))
                    HeroFigure(Formatters.money(e.amountMinor, e.currency), maxSize = 44.sp)
                    Text(e.title, style = Pz.type.display, color = Pz.colors.primary)
                    Text(Formatters.fullDate(e.occurredAt), style = Pz.type.mono, color = Pz.colors.secondary)
                    Spacer(Modifier.height(4.dp))
                    BalanceLine(SplitsUi.myNetIn(e, sn.me?.id), e.currency, oweLabel = "You borrowed", owedLabel = "You lent")
                }
            }
            item { SectionLabel("Paid by", Modifier.padding(start = Spacing.screen, top = Spacing.lg, bottom = 4.dp)) }
            items(e.payers, key = { "p" + it.personId }) { a -> PersonAmount(sn.peopleById[a.personId]?.initials ?: "?", sn.name(a.personId), Formatters.money(a.amountMinor, e.currency)) }
            item {
                SectionLabel("Split ${e.method.label.lowercase()}", Modifier.padding(start = Spacing.screen, top = Spacing.lg, bottom = 4.dp))
            }
            items(e.shares, key = { "s" + it.personId }) { a ->
                val detail = when (e.method) {
                    SplitMethod.PERCENT -> a.input?.let { " · ${it / 100.0}%" }
                    SplitMethod.SHARES -> a.input?.let { " · $it share${if (it == 1L) "" else "s"}" }
                    else -> null
                }.orEmpty()
                PersonAmount(sn.peopleById[a.personId]?.initials ?: "?", sn.name(a.personId) + detail, Formatters.money(a.amountMinor, e.currency))
            }
            item {
                Spacer(Modifier.height(Spacing.md))
                ThinDivider()
                e.notes?.let { SettingRow("Notes", subtitle = it) }
                e.sourceTransactionId?.let { id -> SettingRow("Split from a recorded payment", icon = "link", subtitle = "Only your share counts in your spending", onClick = { onOpenTransaction(id) }) }
                e.receiptPath?.let { path ->
                    Column(Modifier.padding(Spacing.screen)) {
                        SectionLabel("Receipt")
                        Spacer(Modifier.height(Spacing.sm))
                        ReceiptThumb(path, Modifier.fillMaxWidth().height(260.dp))
                    }
                }
                Spacer(Modifier.height(120.dp))
            }
        }
    }
    if (confirmDelete && e != null) {
        PzDialog("Delete this expense?", { confirmDelete = false }, confirmText = "Delete", destructive = true, onConfirm = { confirmDelete = false; vm.deleteExpense(e.id, nav::back) }) {
            Text("Balances are recalculated without it. Any linked payment stays in your records and counts in full again.", style = Pz.type.body, color = Pz.colors.secondary)
        }
    }
}

@Composable
private fun PersonAmount(initials: String, name: String, amount: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(initials, size = 32.dp)
        Spacer(Modifier.width(12.dp))
        Text(name, style = Pz.type.body, color = Pz.colors.primary, modifier = Modifier.weight(1f))
        Text(amount, style = Pz.type.mono, color = Pz.colors.primary)
    }
}

@Composable
fun FriendDetailScreen(vm: SplitsViewModel, friendId: String, nav: SplitsNav) {
    val snap by vm.snapshot.collectAsStateWithLifecycle()
    val currency by vm.currency.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var editing by remember { mutableStateOf(false) }
    val sn = snap ?: return
    val p = sn.peopleById[friendId]
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("", onBack = nav::back) { if (p != null) IconAction("edit", "Edit", { editing = true }) }
        if (p == null) return@Column
        val nets = SplitsUi.friendRows(sn).firstOrNull { it.person.id == friendId }?.nets.orEmpty()
        // Balances are per currency; the largest one leads, the rest are listed beneath it.
        val ordered = nets.entries.sortedByDescending { kotlin.math.abs(it.value) }
        val leadCurrency = ordered.firstOrNull()?.key ?: currency
        val net = nets[leadCurrency] ?: 0L
        val perGroup = SplitsUi.friendGroups(sn, friendId)
        val shared = SplitsUi.sharedWith(sn, friendId)
        LazyColumn {
            item {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Avatar(p.initials, size = 64.dp)
                    Spacer(Modifier.height(Spacing.sm))
                    Text(p.name, style = Pz.type.display, color = Pz.colors.primary)
                    listOfNotNull(p.phone, p.email).takeIf { it.isNotEmpty() }?.let { Text(it.joinToString(" · "), style = Pz.type.bodySmall, color = Pz.colors.secondary) }
                    Spacer(Modifier.height(Spacing.sm))
                    if (ordered.isEmpty()) BalanceLine(0, currency, style = Pz.type.body)
                    ordered.forEach { (cur, n) -> BalanceLine(n, cur, style = Pz.type.body, oweLabel = "You owe ${p.name}", owedLabel = "${p.name} owes you") }
                    Spacer(Modifier.height(Spacing.md))
                    val me = sn.me?.id
                    fun settle(cur: String, n: Long) =
                        if (n < 0) nav.settle(null, me, friendId, -n, currency = cur) else if (n > 0) nav.settle(null, friendId, me, n, currency = cur) else nav.settle(null, me, friendId, currency = cur)
                    Row(Modifier.padding(horizontal = Spacing.screen), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        PrimaryButton(if (ordered.size > 1) "Settle $leadCurrency" else "Settle up", { settle(leadCurrency, net) }, Modifier.weight(1f))
                        SecondaryButton("Add expense", { nav.addExpense(friendId = friendId) }, Modifier.weight(1f))
                    }
                    ordered.drop(1).forEach { (cur, n) ->
                        SecondaryButton("Settle $cur", { settle(cur, n) }, Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = 4.dp))
                    }
                    SecondaryButton("Remind", {
                        val owes = ordered.filter { it.value > 0 }.joinToString(" and ") { Formatters.money(it.value, it.key) }
                        val iOwe = ordered.filter { it.value < 0 }.joinToString(" and ") { Formatters.money(-it.value, it.key) }
                        val text = when {
                            owes.isNotEmpty() -> "Hi ${p.name}, a quick reminder: you owe me $owes (from Pocket Zero)."
                            iOwe.isNotEmpty() -> "Hi ${p.name}, here's where we stand: I owe you $iOwe."
                            else -> "Hi ${p.name}, we're settled up."
                        }
                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Share"))
                    }, Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = Spacing.sm), color = Pz.colors.secondary)
                }
            }
            if (perGroup.isNotEmpty()) {
                item { SectionLabel("By group", Modifier.padding(start = Spacing.screen, top = Spacing.lg, bottom = 4.dp)) }
                items(perGroup, key = { "g" + it.groupId + it.currency }) { b ->
                    Row(Modifier.fillMaxWidth().clickable(enabled = b.groupId != null) { b.groupId?.let(nav::group) }.padding(horizontal = Spacing.screen, vertical = 10.dp)) {
                        Text(b.groupId?.let { sn.groupsById[it]?.name } ?: "Outside groups", style = Pz.type.body, color = Pz.colors.primary, modifier = Modifier.weight(1f))
                        Text(Formatters.money(kotlin.math.abs(b.net), b.currency), style = Pz.type.mono, color = balanceColor(b.net))
                    }
                }
            }
            item { SectionLabel("Shared expenses", Modifier.padding(start = Spacing.screen, top = Spacing.lg, bottom = 4.dp)) }
            if (shared.isEmpty()) item { Text("Nothing shared yet.", style = Pz.type.bodySmall, color = Pz.colors.secondary, modifier = Modifier.padding(horizontal = Spacing.screen)) }
            items(shared, key = { "e" + it.id }) { e ->
                Row(Modifier.fillMaxWidth().clickable { nav.expense(e.id) }.padding(horizontal = Spacing.screen, vertical = 10.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(e.title, style = Pz.type.body, color = Pz.colors.primary)
                        Text(listOfNotNull(Formatters.day(e.occurredAt), e.groupId?.let { sn.groupsById[it]?.name }).joinToString(" · "), style = Pz.type.bodySmall, color = Pz.colors.secondary)
                    }
                    Text(Formatters.money(e.amountMinor, e.currency), style = Pz.type.mono, color = Pz.colors.primary)
                }
            }
            item { SettingRow("Payment history", icon = "history", onClick = { nav.history(null) }); Spacer(Modifier.height(120.dp)) }
        }
    }
    if (editing && p != null) PersonDialog("Edit ${p.name}", { editing = false }, p.name, p.phone.orEmpty(), p.email.orEmpty()) { n, ph, em -> vm.updatePerson(p.id, n, ph, em); editing = false }
}
