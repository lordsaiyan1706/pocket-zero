package com.pocketzero.presentation.splits

import android.content.Intent
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pocketzero.data.repositories.SplitsSnapshot
import com.pocketzero.domain.models.Category
import com.pocketzero.domain.splits.GroupKind
import com.pocketzero.domain.splits.Person
import com.pocketzero.domain.splits.SplitGroup
import com.pocketzero.presentation.components.AppIcon
import com.pocketzero.presentation.components.Avatar
import com.pocketzero.presentation.components.BalanceLine
import com.pocketzero.presentation.components.CategoryVisuals
import com.pocketzero.presentation.components.Chip
import com.pocketzero.presentation.components.IconAction
import com.pocketzero.presentation.components.IconTile
import com.pocketzero.presentation.components.PrimaryButton
import com.pocketzero.presentation.components.ScreenHeader
import com.pocketzero.presentation.components.SecondaryButton
import com.pocketzero.presentation.components.SectionLabel
import com.pocketzero.presentation.components.Segmented
import com.pocketzero.presentation.components.SettingRow
import com.pocketzero.presentation.components.Spinner
import com.pocketzero.presentation.components.ThinDivider
import com.pocketzero.presentation.components.ToggleRow
import com.pocketzero.presentation.components.balanceColor
import com.pocketzero.presentation.settings.InputField
import com.pocketzero.presentation.settings.PzDialog
import com.pocketzero.presentation.theme.Pz
import com.pocketzero.presentation.theme.Radii
import com.pocketzero.presentation.theme.Spacing
import com.pocketzero.presentation.components.BalanceMeter
import com.pocketzero.presentation.components.rememberSettle
import androidx.compose.ui.graphics.graphicsLayer
import com.pocketzero.presentation.theme.Elevation
import com.pocketzero.presentation.theme.brushedBrush
import com.pocketzero.presentation.theme.pzSurface
import com.pocketzero.presentation.theme.tactileClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.unit.sp
import com.pocketzero.utils.Formatters
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

val GROUP_ICONS = listOf("plane", "beach", "rent", "heart", "people", "work", "food", "party", "car", "sports", "bag", "dot")

private val monthHeader = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)

@Composable
fun GroupDetailScreen(vm: SplitsViewModel, groupId: String, nav: SplitsNav) {
    val snap by vm.snapshot.collectAsStateWithLifecycle()
    val cats by vm.categories.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(0) }
    val s = snap
    val g = s?.groupsById?.get(groupId)
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("", onBack = nav::back) { if (g != null) IconAction("more", "Group settings", { nav.groupSettings(groupId) }) }
        if (s == null) { Box(Modifier.fillMaxWidth().padding(Spacing.xl), contentAlignment = Alignment.Center) { Spinner() }; return@Column }
        if (g == null) { Text("This group no longer exists.", style = Pz.type.body, color = Pz.colors.secondary, modifier = Modifier.padding(Spacing.screen)); return@Column }
        val members = s.activeMembers(groupId)
        val total = s.groupExpenses(groupId).sumOf { it.amountMinor }
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    MembershipCard(g, members.size, total, s.groupNets(groupId)[s.me?.id] ?: 0)
                    Spacer(Modifier.height(Spacing.lg))
                    Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.screen), horizontalArrangement = Arrangement.SpaceEvenly) {
                        RoundAction("plus", "Add") { nav.addExpense(groupId = groupId) }
                        RoundAction("swap", "Settle up") { nav.settle(groupId = groupId) }
                        RoundAction("people", "Members") { tab = 2 }
                        RoundAction("info", "Details") { nav.groupSettings(groupId) }
                    }
                }
            }
            item { Segmented(listOf("Expenses", "Balances", "Members"), tab, { tab = it }, Modifier.padding(horizontal = Spacing.screen).padding(top = Spacing.lg, bottom = Spacing.sm)) }
            when (tab) {
                0 -> expensesTab(s, g, cats, nav)
                1 -> balancesTab(s, g, nav)
                else -> item { MembersTab(vm, s, g) }
            }
            item { Spacer(Modifier.height(120.dp)) }
        }
    }
}

/** The group as a premium physical card (credit-card proportions): name, members, total, your balance, emblem. */
@Composable
private fun MembershipCard(g: SplitGroup, members: Int, total: Long, myNet: Long) {
    val shape = RoundedCornerShape(Radii.object_)
    // Opening a group: the card rises into place while the plates beneath settle (instant with reduced motion).
    val p = rememberSettle(g.id)
    Box(Modifier.padding(horizontal = Spacing.screen).fillMaxWidth().aspectRatio(1.75f)) {
    Box(Modifier.matchParentSize().padding(horizontal = 22.dp).graphicsLayer { translationY = (10 + 8 * (1 - p)).dp.toPx(); alpha = p }.pzSurface(Elevation.Raised, shape))
    Box(Modifier.matchParentSize().padding(horizontal = 11.dp).graphicsLayer { translationY = (5 + 4 * (1 - p)).dp.toPx(); alpha = p }.pzSurface(Elevation.Raised, shape))
    Column(
        Modifier.matchParentSize()
            .graphicsLayer { translationY = (1 - p) * 18.dp.toPx(); val sc = 0.97f + 0.03f * p; scaleX = sc; scaleY = sc }
            .pzSurface(Elevation.Floating, shape, grain = true)
            .padding(20.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(g.kind.label.uppercase() + " · " + g.currency + if (g.archived) " · ARCHIVED" else "", style = Pz.type.label.copy(fontSize = 10.sp), color = Pz.colors.secondary)
                Spacer(Modifier.height(4.dp))
                Text(g.name, style = Pz.type.display, color = Pz.colors.primary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Emblem(g.icon, 44.dp)
        }
        Spacer(Modifier.weight(1f))
        // Brushed rule, like the foil line on a card.
        Box(Modifier.fillMaxWidth().height(1.5.dp).background(brushedBrush()))
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text("$members MEMBERS", style = Pz.type.label.copy(fontSize = 10.sp), color = Pz.colors.secondary)
                Text(Formatters.money(total, g.currency, false) + " total", style = Pz.type.mono, color = Pz.colors.primary)
            }
            BalanceLine(myNet, g.currency, style = Pz.type.body)
        }
    }
    }
}

@Composable
private fun RoundAction(icon: String, label: String, onClick: () -> Unit) {
    Column(Modifier.tactileClickable(onClick = onClick).padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(46.dp).pzSurface(Elevation.Raised, RoundedCornerShape(Radii.pill)), contentAlignment = Alignment.Center) { AppIcon(icon, size = 20.dp) }
        Spacer(Modifier.height(4.dp))
        Text(label, style = Pz.type.bodySmall, color = Pz.colors.primary)
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.expensesTab(s: SplitsSnapshot, g: SplitGroup, cats: Map<String, Category>, nav: SplitsNav) {
    val items = SplitsUi.groupItems(s, g.id)
    if (items.isEmpty()) {
        item { EmptySplits("No expenses yet", "Add the first one. Pocket Zero works out everyone's share.", "Add expense") { nav.addExpense(groupId = g.id) } }
        return
    }
    val zone = ZoneId.systemDefault()
    var lastMonth: String? = null
    items.forEach { item ->
        val month = monthHeader.format(Instant.ofEpochMilli(item.at).atZone(zone)).uppercase(Locale.ENGLISH)
        if (month != lastMonth) {
            lastMonth = month
            item(key = "m$month") { SectionLabel(month, Modifier.padding(start = Spacing.screen, top = Spacing.md, bottom = 4.dp)) }
        }
        when (item) {
            is GroupItem.Expense -> item(key = "e" + item.expense.id) {
                val e = item.expense
                val payers = e.payers.joinToString(", ") { s.name(it.personId) }
                Row(Modifier.fillMaxWidth().clickable { nav.expense(e.id) }.padding(horizontal = Spacing.screen, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconTile(CategoryVisuals.icon(e.categoryId, cats), size = 36.dp, tint = com.pocketzero.presentation.theme.CategoryColors.of(e.categoryId))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(e.title, style = Pz.type.body, color = Pz.colors.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("Paid by $payers · ${Formatters.day(e.occurredAt)}", style = Pz.type.bodySmall, color = Pz.colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(Formatters.money(e.amountMinor, e.currency, decimals = e.amountMinor % 100 != 0L), style = Pz.type.mono, color = Pz.colors.primary)
                        val net = item.myNet
                        Text(
                            when { net > 0 -> "you lent ${Formatters.money(net, e.currency)}"; net < 0 -> "you borrowed ${Formatters.money(-net, e.currency)}"; else -> "not involved" },
                            style = Pz.type.bodySmall.copy(fontSize = Pz.type.label.fontSize), color = balanceColor(net),
                        )
                    }
                }
            }
            is GroupItem.Payment -> item(key = "p" + item.settlement.id) {
                val p = item.settlement
                Row(Modifier.fillMaxWidth().clickable { nav.history(g.id) }.padding(horizontal = Spacing.screen, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconTile("swap", size = 36.dp)
                    Spacer(Modifier.width(12.dp))
                    Text("${s.name(p.fromPersonId)} paid ${s.name(p.toPersonId)} · ${p.method.label}", style = Pz.type.bodySmall, color = Pz.colors.secondary, modifier = Modifier.weight(1f))
                    Text(Formatters.money(p.amountMinor, p.currency), style = Pz.type.mono, color = Pz.colors.secondary)
                }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.balancesTab(s: SplitsSnapshot, g: SplitGroup, nav: SplitsNav) {
    val nets = s.groupNets(g.id)
    val me = s.me?.id
    item { SectionLabel("Group balances", Modifier.padding(start = Spacing.screen, top = Spacing.sm, bottom = 4.dp)) }
    val people = (s.activeMembers(g.id).map { it.id } + nets.filter { it.value != 0L }.keys).distinct()
    val maxAbs = nets.values.maxOfOrNull { kotlin.math.abs(it) } ?: 0L
    items(people, key = { "b$it" }) { id ->
        val net = nets[id] ?: 0
        val name = s.name(id)
        val who = if (id == me) "You" else name
        Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(s.peopleById[id]?.initials ?: "?", highlighted = id == me)
            Spacer(Modifier.width(12.dp))
            Text(
                when { net > 0 -> if (id == me) "You are owed" else "$who is owed"; net < 0 -> if (id == me) "You owe" else "$who owes"; else -> "$who is settled up" },
                style = Pz.type.body, color = Pz.colors.primary, modifier = Modifier.weight(1f),
            )
            BalanceMeter(net, maxAbs, Modifier.padding(end = 12.dp))
            Text(if (net != 0L) Formatters.money(abs(net), g.currency) else "—", style = Pz.type.mono, color = balanceColor(net), modifier = Modifier.width(96.dp), textAlign = TextAlign.End)
        }
    }
    val transfers = SplitsUi.suggestedTransfers(s, g.id)
    item {
        SectionLabel(if (g.simplifyDebts) "Suggested payments (simplified)" else "Who pays whom", Modifier.padding(start = Spacing.screen, top = Spacing.lg, bottom = 4.dp))
        if (transfers.isEmpty()) Text("Everyone is settled up.", style = Pz.type.bodySmall, color = Pz.colors.secondary, modifier = Modifier.padding(horizontal = Spacing.screen))
    }
    items(transfers, key = { "t" + it.fromPersonId + it.toPersonId }) { t ->
        Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${s.name(t.fromPersonId)} → ${s.name(t.toPersonId)}", style = Pz.type.body, color = Pz.colors.primary, modifier = Modifier.weight(1f))
            Text(Formatters.money(t.amountMinor, g.currency), style = Pz.type.mono, color = Pz.colors.primary)
            Spacer(Modifier.width(Spacing.sm))
            Text("Settle", style = Pz.type.bodySmall, color = Pz.colors.primary,
                modifier = Modifier.border(0.75.dp, Pz.colors.tertiary, RoundedCornerShape(Radii.pill)).clickable { nav.settle(g.id, t.fromPersonId, t.toPersonId, t.amountMinor) }.padding(horizontal = 12.dp, vertical = 6.dp))
        }
    }
    item {
        Spacer(Modifier.height(Spacing.md))
        ThinDivider()
        SettingRow("Simplify debts", icon = "split", subtitle = "See how fewer payments settle everyone", onClick = { nav.simplify(g.id) })
        SettingRow("Payment history", icon = "history", subtitle = "Settlements recorded in this group", onClick = { nav.history(g.id) })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MembersTab(vm: SplitsViewModel, s: SplitsSnapshot, g: SplitGroup) {
    val context = LocalContext.current
    var adding by remember { mutableStateOf(false) }
    var newPerson by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<Person?>(null) }
    val nets = s.groupNets(g.id)
    val members = s.activeMembers(g.id)
    Column {
        members.forEach { p ->
            Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(p.initials, highlighted = p.isMe)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (p.isMe) "You" else p.name, style = Pz.type.body, color = Pz.colors.primary)
                    Text(listOfNotNull(p.phone, p.email).joinToString(" · ").ifEmpty { if (p.isMe) "Group member" else "No contact details" }, style = Pz.type.bodySmall, color = Pz.colors.secondary)
                }
                BalanceLine(nets[p.id] ?: 0, g.currency, oweLabel = "owes", owedLabel = "gets")
                if (!p.isMe) IconAction("close", "Remove ${p.name}", { removing = p }, color = Pz.colors.tertiary)
            }
        }
        Column(Modifier.padding(Spacing.screen), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            SecondaryButton("Add member", { adding = true }, Modifier.fillMaxWidth())
            SecondaryButton("Invite", {
                val text = "I've added you to \"${g.name}\" on Pocket Zero, where I keep track of our shared expenses. I'll share balances with you from there."
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Invite"))
            }, Modifier.fillMaxWidth(), color = Pz.colors.secondary)
            Text("Pocket Zero keeps splits on this phone. Invites are a message; friends don't need the app.", style = Pz.type.bodySmall, color = Pz.colors.tertiary)
        }
    }
    if (adding) {
        val candidates = s.friends().filter { f -> members.none { it.id == f.id } }
        ModalBottomSheet(onDismissRequest = { adding = false }, containerColor = Pz.colors.surface) {
            Column(Modifier.navigationBarsPadding()) {
                SectionLabel("Add to ${g.name}", Modifier.padding(horizontal = Spacing.screen))
                SettingRow("New person", icon = "person_add", onClick = { adding = false; newPerson = true })
                candidates.forEach { f -> SettingRow(f.name, onClick = { vm.addMember(g.id, f.id); adding = false }) }
                Spacer(Modifier.height(Spacing.md))
            }
        }
    }
    if (newPerson) PersonDialog("New person", { newPerson = false }) { n, ph, em -> vm.addPerson(n, ph, em) { p -> vm.addMember(g.id, p.id); newPerson = false } }
    removing?.let { p ->
        PzDialog("Remove ${p.name}?", { removing = null }, confirmText = "Remove", destructive = true, onConfirm = { vm.removeMember(g.id, p.id); removing = null }) {
            Text("Past expenses keep their name. Someone with an open balance has to settle up first.", style = Pz.type.body, color = Pz.colors.secondary)
        }
    }
}

/** Create a group (groupId == null) or edit its settings. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GroupFormScreen(vm: SplitsViewModel, groupId: String?, nav: SplitsNav, onCreated: (String) -> Unit) {
    val snap by vm.snapshot.collectAsStateWithLifecycle()
    val s = snap ?: return
    val existing = groupId?.let { s.groupsById[it] }
    var name by rememberSaveable { mutableStateOf(existing?.name ?: "") }
    var kind by rememberSaveable { mutableStateOf(existing?.kind ?: GroupKind.TRIP) }
    var icon by rememberSaveable { mutableStateOf(existing?.icon ?: GroupKind.TRIP.icon) }
    var description by rememberSaveable { mutableStateOf(existing?.description ?: "") }
    var simplify by rememberSaveable { mutableStateOf(existing?.simplifyDebts ?: true) }
    val mainCurrency by vm.currency.collectAsStateWithLifecycle()
    var groupCurrency by rememberSaveable { mutableStateOf(existing?.currency ?: mainCurrency) }
    // Currency can change only while the group has nothing recorded in it.
    val currencyLocked = existing != null && (s.groupExpenses(existing.id).isNotEmpty() || s.groupSettlements(existing.id).isNotEmpty())
    val selected = remember { mutableStateListOf<String>() }
    var newPerson by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(if (existing == null) "Create group" else "Group settings", onBack = nav::back)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Spacing.screen)) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                GROUP_ICONS.forEach { ic ->
                    Box(
                        Modifier.size(48.dp).border(if (ic == icon) 1.5.dp else 0.75.dp, if (ic == icon) Pz.colors.primary else Pz.colors.divider, RoundedCornerShape(Radii.pill)).clickable { icon = ic },
                        contentAlignment = Alignment.Center,
                    ) { AppIcon(ic, size = 22.dp, color = if (ic == icon) Pz.colors.primary else Pz.colors.secondary) }
                }
            }
            Spacer(Modifier.height(Spacing.lg))
            Text("Group name", style = Pz.type.bodySmall, color = Pz.colors.secondary)
            InputField(name, { name = it.take(40) }, "e.g. Goa Trip")
            Spacer(Modifier.height(Spacing.md))
            Text("Type", style = Pz.type.bodySmall, color = Pz.colors.secondary)
            Spacer(Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                GroupKind.entries.forEach { k -> Chip(k.label, k == kind, { if (icon == kind.icon) icon = k.icon; kind = k }) }
            }
            Spacer(Modifier.height(Spacing.md))
            Text("Currency", style = Pz.type.bodySmall, color = Pz.colors.secondary)
            Spacer(Modifier.height(6.dp))
            if (currencyLocked) {
                Text("${Formatters.symbol(groupCurrency).trim()} $groupCurrency · ${Formatters.currencyName(groupCurrency)}", style = Pz.type.body, color = Pz.colors.primary)
                Text("Fixed once the group has expenses or payments.", style = Pz.type.bodySmall, color = Pz.colors.tertiary)
            } else {
                CurrencyChoice(groupCurrency, (listOf(mainCurrency) + SplitsUi.currencies(s)).distinct(), { groupCurrency = it })
                Text("All expenses and settlements in this group use it. Handy for trips abroad.", style = Pz.type.bodySmall, color = Pz.colors.tertiary, modifier = Modifier.padding(top = 6.dp))
            }
            Spacer(Modifier.height(Spacing.md))
            Text("Description (optional)", style = Pz.type.bodySmall, color = Pz.colors.secondary)
            InputField(description, { description = it.take(80) }, "e.g. Trip to Goa · Dec 2026")
            if (existing == null) {
                Spacer(Modifier.height(Spacing.lg))
                Text("Add members", style = Pz.type.bodySmall, color = Pz.colors.secondary)
                Spacer(Modifier.height(6.dp))
                s.friends().forEach { f ->
                    Row(Modifier.fillMaxWidth().clickable { if (f.id in selected) selected.remove(f.id) else selected.add(f.id) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(f.initials, size = 32.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(f.name, style = Pz.type.body, color = Pz.colors.primary, modifier = Modifier.weight(1f))
                        AppIcon(if (f.id in selected) "check" else "plus", size = 20.dp, color = if (f.id in selected) Pz.colors.primary else Pz.colors.tertiary)
                    }
                }
                Row(Modifier.fillMaxWidth().clickable { newPerson = true }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    AppIcon("person_add", size = 20.dp, color = Pz.colors.secondary)
                    Spacer(Modifier.width(12.dp))
                    Text("Add someone new", style = Pz.type.body, color = Pz.colors.primary)
                }
            } else {
                Spacer(Modifier.height(Spacing.lg))
                ThinDivider()
                ToggleRow("Simplify debts", simplify, { simplify = it }, subtitle = "Suggest the fewest payments to settle everyone")
                SettingRow(if (existing.archived) "Restore group" else "Archive group", icon = "archive",
                    subtitle = if (existing.archived) "Show it with your active groups again" else "Hide it but keep its history", onClick = { vm.setArchived(existing.id, !existing.archived); nav.back() })
                SettingRow("Delete group", icon = "trash", subtitle = "Only possible once everyone is settled up", onClick = { confirmDelete = true })
            }
            Spacer(Modifier.height(Spacing.lg))
        }
        PrimaryButton(
            if (existing == null) "Create group" else "Save",
            {
                if (existing == null) vm.createGroup(name, kind, icon, description, selected.toList(), groupCurrency, onCreated)
                else vm.updateGroup(existing.id, name, kind, icon, description, simplify, groupCurrency, nav::back)
            },
            Modifier.fillMaxWidth().padding(Spacing.screen).navigationBarsPadding(), enabled = name.isNotBlank(),
        )
    }
    if (newPerson) PersonDialog("New person", { newPerson = false }) { n, ph, em -> vm.addPerson(n, ph, em) { p -> selected.add(p.id); newPerson = false } }
    if (confirmDelete && existing != null) {
        PzDialog("Delete ${existing.name}?", { confirmDelete = false }, confirmText = "Delete", destructive = true, onConfirm = { confirmDelete = false; vm.deleteGroup(existing.id) { nav.back(); nav.back() } }) {
            Text("The group disappears from Splits. Its expenses stay in your records but are hidden.", style = Pz.type.body, color = Pz.colors.secondary)
        }
    }
}
