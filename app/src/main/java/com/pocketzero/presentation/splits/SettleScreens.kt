package com.pocketzero.presentation.splits

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pocketzero.data.repositories.SplitsSnapshot
import com.pocketzero.domain.splits.DebtSimplifier
import com.pocketzero.domain.splits.BalanceCalculator
import com.pocketzero.domain.splits.SettlementMethod
import com.pocketzero.presentation.components.AnimatedCheck
import com.pocketzero.presentation.components.AppIcon
import com.pocketzero.presentation.components.Avatar
import com.pocketzero.presentation.components.Chip
import com.pocketzero.presentation.components.PrimaryButton
import com.pocketzero.presentation.components.ScreenHeader
import com.pocketzero.presentation.components.SectionLabel
import com.pocketzero.presentation.components.SettingRow
import com.pocketzero.presentation.components.Spinner
import com.pocketzero.presentation.components.ThinDivider
import com.pocketzero.presentation.components.title
import com.pocketzero.presentation.settings.InputField
import com.pocketzero.presentation.settings.PzDialog
import com.pocketzero.presentation.theme.Pz
import com.pocketzero.presentation.theme.Radii
import com.pocketzero.presentation.theme.Spacing
import com.pocketzero.utils.Formatters

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettleUpScreen(splitsVm: SplitsViewModel, groupId: String?, from: String?, to: String?, amount: Long?, txId: String?, currency: String?, onDone: () -> Unit, onBack: () -> Unit) {
    val vm: SettleUpViewModel = hiltViewModel()
    LaunchedEffect(Unit) { vm.start(groupId, from, to, amount, txId, currency) }
    val quickCurrencies by vm.quickCurrencies.collectAsStateWithLifecycle()
    val s by vm.state.collectAsStateWithLifecycle()
    val snap by splitsVm.snapshot.collectAsStateWithLifecycle()
    val haptics = LocalHapticFeedback.current
    var picking by remember { mutableStateOf<String?>(null) } // "from" or "to"
    LaunchedEffect(s.saved) {
        if (s.saved) { haptics.performHapticFeedback(HapticFeedbackType.LongPress); kotlinx.coroutines.delay(900); onDone() }
    }
    val sn = snap
    if (!s.loaded || sn == null) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Spinner() }; return }
    if (s.saved) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            AnimatedCheck(Modifier.size(72.dp), color = Pz.colors.income)
            Spacer(Modifier.height(Spacing.md))
            Text("Payment recorded", style = Pz.type.display, color = Pz.colors.primary)
        }
        return
    }
    val people = s.groupId?.let { sn.activeMembers(it) } ?: sn.people
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Settle up", onBack = onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Spacing.screen), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(Spacing.lg))
            Row(verticalAlignment = Alignment.CenterVertically) {
                PersonPick(sn, s.from) { picking = "from" }
                Box(Modifier.padding(horizontal = Spacing.lg).clickable(onClick = vm::swap).padding(8.dp)) { AppIcon("arrow_right", size = 22.dp) }
                PersonPick(sn, s.to) { picking = "to" }
            }
            Spacer(Modifier.height(Spacing.lg))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(Formatters.symbol(s.currency).trim(), style = Pz.type.hero.copy(fontSize = 48.sp), color = Pz.colors.primary)
                BasicTextField(
                    s.amountText, vm::setAmount, singleLine = true,
                    textStyle = Pz.type.hero.copy(fontSize = 48.sp, color = Pz.colors.primary),
                    cursorBrush = SolidColor(Pz.colors.accent), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.width(220.dp),
                )
            }
            val fromName = s.from?.let { sn.name(it) } ?: "Someone"
            val toName = s.to?.let { sn.name(it) } ?: "someone"
            val scope = s.groupId?.let { " for ${sn.groupsById[it]?.name}" } ?: ""
            Text("$fromName paid $toName$scope.", style = Pz.type.body, color = Pz.colors.secondary, textAlign = TextAlign.Center)
            if (s.outstanding > 0) {
                val rest = s.outstanding - s.amountMinor
                Text(
                    when {
                        rest > 0 -> "Partial payment: ${Formatters.money(rest, s.currency)} will still be owed."
                        rest == 0L -> "This settles the full ${Formatters.money(s.outstanding, s.currency)}."
                        else -> "That's ${Formatters.money(-rest, s.currency)} more than owed; the difference will be owed back."
                    },
                    style = Pz.type.bodySmall, color = Pz.colors.tertiary, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp),
                )
            }
            Spacer(Modifier.height(Spacing.lg))
            if (s.groupId == null) {
                CurrencyChoice(s.currency, quickCurrencies, vm::setCurrency)
                Spacer(Modifier.height(Spacing.md))
            } else {
                Text("In ${s.currency}, the group's currency", style = Pz.type.bodySmall, color = Pz.colors.tertiary)
                Spacer(Modifier.height(Spacing.md))
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                SettlementMethod.entries.forEach { m -> Chip(m.label, s.method == m, { vm.setMethod(m) }) }
            }
            Spacer(Modifier.height(Spacing.md))
            InputField(s.note, vm::setNote, "Note (optional)")
            Spacer(Modifier.height(Spacing.md))
            s.linked?.let { tx ->
                Row(Modifier.fillMaxWidth().border(0.75.dp, Pz.colors.divider, RoundedCornerShape(Radii.md)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    AppIcon("link", size = 18.dp, color = Pz.colors.secondary)
                    Spacer(Modifier.width(10.dp))
                    Text("Linked to ${tx.title()} · ${Formatters.day(tx.occurredAt)}. It won't count as spending or income.", style = Pz.type.bodySmall, color = Pz.colors.secondary, modifier = Modifier.weight(1f))
                    if (txId == null) Text("Unlink", style = Pz.type.bodySmall, color = Pz.colors.primary, modifier = Modifier.clickable { vm.link(null) })
                }
            }
            AnimatedVisibility(s.linked == null && s.candidates.isNotEmpty()) {
                Column {
                    Text("Was it one of these recorded payments? Linking keeps it out of your spending.", style = Pz.type.bodySmall, color = Pz.colors.secondary)
                    Spacer(Modifier.height(6.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        s.candidates.take(3).forEach { tx -> Chip("${tx.title()} · ${Formatters.day(tx.occurredAt)}", false, { vm.link(tx) }) }
                    }
                }
            }
            s.error?.let { Text(it, style = Pz.type.bodySmall, color = Pz.colors.expense, modifier = Modifier.padding(top = Spacing.sm)) }
            Spacer(Modifier.height(Spacing.lg))
        }
        PrimaryButton("Record payment", vm::save, Modifier.fillMaxWidth().padding(Spacing.screen).navigationBarsPadding(), enabled = s.canSave)
    }
    picking?.let { which ->
        ModalBottomSheet(onDismissRequest = { picking = null }, containerColor = Pz.colors.surface) {
            Column(Modifier.navigationBarsPadding().verticalScroll(rememberScrollState())) {
                SectionLabel(if (which == "from") "Who paid?" else "Who received it?", Modifier.padding(horizontal = Spacing.screen))
                people.forEach { p ->
                    Row(Modifier.fillMaxWidth().clickable { if (which == "from") vm.setFrom(p.id) else vm.setTo(p.id); picking = null }.padding(horizontal = Spacing.screen, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(p.initials, size = 32.dp, highlighted = p.isMe)
                        Spacer(Modifier.width(12.dp))
                        Text(if (p.isMe) "You" else p.name, style = Pz.type.body, color = Pz.colors.primary)
                    }
                }
                Spacer(Modifier.height(Spacing.md))
            }
        }
    }
}

@Composable
private fun PersonPick(sn: SplitsSnapshot, id: String?, onClick: () -> Unit) {
    Column(Modifier.clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        if (id == null) Box(Modifier.size(64.dp).border(0.75.dp, Pz.colors.tertiary, RoundedCornerShape(Radii.pill)), contentAlignment = Alignment.Center) { AppIcon("plus", size = 22.dp, color = Pz.colors.secondary) }
        else Avatar(sn.peopleById[id]?.initials ?: "?", size = 64.dp, highlighted = sn.peopleById[id]?.isMe == true)
        Spacer(Modifier.height(6.dp))
        Text(id?.let { sn.name(it) } ?: "Choose", style = Pz.type.bodySmall, color = Pz.colors.secondary)
    }
}

/** Settlement history for a group (or everything), with undo. */
@Composable
fun SettlementHistoryScreen(vm: SplitsViewModel, groupId: String?, onBack: () -> Unit) {
    val snap by vm.snapshot.collectAsStateWithLifecycle()
    var undo by remember { mutableStateOf<String?>(null) }
    val sn = snap ?: return
    val list = sn.settlements.filter { groupId == null || it.groupId == groupId }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Payments", onBack = onBack)
        if (list.isEmpty()) Text("No payments recorded yet.", style = Pz.type.body, color = Pz.colors.secondary, modifier = Modifier.padding(Spacing.screen))
        LazyColumn {
            items(list, key = { it.id }) { p ->
                Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${sn.name(p.fromPersonId)} paid ${sn.name(p.toPersonId)}", style = Pz.type.body, color = Pz.colors.primary)
                        val meta = listOfNotNull(Formatters.fullDate(p.occurredAt), p.method.label, p.groupId?.let { sn.groupsById[it]?.name }, p.note, if (p.linkedTransactionId != null) "linked payment" else null)
                        Text(meta.joinToString(" · "), style = Pz.type.bodySmall, color = Pz.colors.secondary)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(Formatters.money(p.amountMinor, p.currency), style = Pz.type.mono, color = Pz.colors.primary)
                        Text("Undo", style = Pz.type.bodySmall, color = Pz.colors.secondary, modifier = Modifier.clickable { undo = p.id }.padding(top = 4.dp))
                    }
                }
                ThinDivider(Modifier.padding(horizontal = Spacing.screen))
            }
        }
    }
    undo?.let { id ->
        PzDialog("Undo this payment?", { undo = null }, confirmText = "Undo", destructive = true, onConfirm = { vm.undoSettlement(id); undo = null }) {
            Text("Balances go back to what they were before it. Expenses are not affected.", style = Pz.type.body, color = Pz.colors.secondary)
        }
    }
}

/** Explains debt simplification for one group and lets you settle each suggested payment. */
@Composable
fun SimplifyDebtsScreen(vm: SplitsViewModel, groupId: String, nav: SplitsNav) {
    val snap by vm.snapshot.collectAsStateWithLifecycle()
    val sn = snap ?: return
    val g = sn.groupsById[groupId] ?: return
    val nets = sn.groupNets(groupId)
    val simplified = DebtSimplifier.simplify(nets)
    val direct = DebtSimplifier.unsimplified(BalanceCalculator.pairwise(sn.groupExpenses(groupId), sn.groupSettlements(groupId)))
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Simplify debts", onBack = nav::back)
        LazyColumn {
            item {
                Column(Modifier.padding(horizontal = Spacing.screen)) {
                    Text(
                        if (simplified.isEmpty()) "Everyone in ${g.name} is settled up."
                        else "${simplified.size} payment${if (simplified.size == 1) "" else "s"} settle everyone, instead of ${direct.size}.",
                        style = Pz.type.display.copy(fontSize = 24.sp), color = Pz.colors.primary,
                    )
                    Spacer(Modifier.height(Spacing.sm))
                    Text(
                        "Simplifying changes who pays whom, never how much anyone owes or is owed in total. " +
                            "It matches the people who owe the most with the people who are owed the most.",
                        style = Pz.type.bodySmall, color = Pz.colors.secondary,
                    )
                }
            }
            item { SectionLabel("Suggested payments", Modifier.padding(start = Spacing.screen, top = Spacing.lg, bottom = 4.dp)) }
            items(simplified, key = { "s" + it.fromPersonId + it.toPersonId }) { t ->
                SettingRow("${sn.name(t.fromPersonId)} → ${sn.name(t.toPersonId)}", value = Formatters.money(t.amountMinor, g.currency),
                    onClick = { nav.settle(groupId, t.fromPersonId, t.toPersonId, t.amountMinor) })
            }
            if (direct.size > simplified.size) {
                item { SectionLabel("Without simplifying", Modifier.padding(start = Spacing.screen, top = Spacing.lg, bottom = 4.dp)) }
                items(direct, key = { "d" + it.fromPersonId + it.toPersonId }) { t ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = 8.dp)) {
                        Text("${sn.name(t.fromPersonId)} → ${sn.name(t.toPersonId)}", style = Pz.type.bodySmall, color = Pz.colors.tertiary, modifier = Modifier.weight(1f))
                        Text(Formatters.money(t.amountMinor, g.currency), style = Pz.type.bodySmall, color = Pz.colors.tertiary)
                    }
                }
            }
            item { Spacer(Modifier.height(120.dp)) }
        }
    }
}
