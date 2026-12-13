package com.pocketzero.presentation.splits

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pocketzero.data.repositories.SplitsSnapshot
import com.pocketzero.presentation.components.AppIcon
import com.pocketzero.presentation.components.Avatar
import com.pocketzero.presentation.components.BalanceLine
import com.pocketzero.presentation.components.BalancePill
import androidx.compose.foundation.layout.offset
import com.pocketzero.presentation.components.IconAction
import com.pocketzero.presentation.components.IconTile
import com.pocketzero.presentation.components.PrimaryButton
import com.pocketzero.presentation.components.SecondaryButton
import com.pocketzero.presentation.components.SectionLabel
import com.pocketzero.presentation.components.Segmented
import com.pocketzero.presentation.components.SettingRow
import com.pocketzero.presentation.components.Spinner
import com.pocketzero.presentation.components.ThinDivider
import com.pocketzero.presentation.components.animatedMinor
import com.pocketzero.presentation.theme.Pz
import com.pocketzero.presentation.theme.Radii
import com.pocketzero.presentation.theme.Spacing
import com.pocketzero.presentation.theme.Elevation
import com.pocketzero.presentation.theme.Tactile
import com.pocketzero.presentation.theme.pzSurface
import com.pocketzero.presentation.theme.tactileClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import com.pocketzero.utils.Formatters

interface SplitsNav {
    fun group(id: String)
    fun newGroup()
    fun friend(id: String)
    fun addExpense(groupId: String? = null, friendId: String? = null, transactionId: String? = null)
    fun expense(id: String)
    fun settle(groupId: String? = null, from: String? = null, to: String? = null, amount: Long? = null, transactionId: String? = null, currency: String? = null)
    fun groupSettings(id: String)
    fun history(groupId: String?)
    fun simplify(groupId: String)
    fun back()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SplitsDashboardScreen(vm: SplitsViewModel, nav: SplitsNav) {
    val snap by vm.snapshot.collectAsStateWithLifecycle()
    val currency by vm.currency.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(0) }
    var quick by remember { mutableStateOf(false) }
    var addFriend by remember { mutableStateOf(false) }
    var showArchived by rememberSaveable { mutableStateOf(false) }

    val s = snap
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = Spacing.screen, end = Spacing.sm, top = Spacing.md), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text("Splits", style = Pz.type.display, color = Pz.colors.primary)
                Text("Shared expenses, made simple.", style = Pz.type.bodySmall, color = Pz.colors.secondary)
            }
            IconAction("plus", "New", { quick = true })
        }
        if (s == null) {
            Box(Modifier.fillMaxWidth().padding(Spacing.xl), contentAlignment = Alignment.Center) { Spinner() }
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize()) {
            item { Summary(SplitsUi.overview(s), currency) }
            item {
                Row(Modifier.padding(horizontal = Spacing.screen).padding(top = Spacing.md), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    QuickAction("plus", "Add expense", Modifier.weight(1f)) { nav.addExpense() }
                    QuickAction("people", "New group", Modifier.weight(1f)) { nav.newGroup() }
                    QuickAction("swap", "Settle up", Modifier.weight(1f)) { nav.settle() }
                }
            }
            item {
                Segmented(listOf("Groups", "Friends"), tab, { tab = it }, Modifier.padding(horizontal = Spacing.screen).padding(top = Spacing.lg, bottom = Spacing.sm))
            }
            if (tab == 0) groupList(s, currency, showArchived, { showArchived = !showArchived }, nav)
            else friendList(s, currency, nav) { addFriend = true }
            item { Spacer(Modifier.height(120.dp)) }
        }
    }

    if (quick) {
        ModalBottomSheet(onDismissRequest = { quick = false }, containerColor = Pz.colors.surface) {
            Column(Modifier.navigationBarsPadding().padding(bottom = Spacing.md)) {
                SettingRow("Add expense", icon = "plus", subtitle = "Split a bill with a group or friends", onClick = { quick = false; nav.addExpense() })
                SettingRow("Create group", icon = "people", subtitle = "Trips, flatmates, office lunches", onClick = { quick = false; nav.newGroup() })
                SettingRow("Add friend", icon = "person_add", onClick = { quick = false; addFriend = true })
                SettingRow("Settle up", icon = "swap", subtitle = "Record a payment", onClick = { quick = false; nav.settle() })
            }
        }
    }
    if (addFriend) PersonDialog(title = "Add friend", onDismiss = { addFriend = false }) { name, phone, email ->
        vm.addPerson(name, phone, email) { addFriend = false }
    }
}

/** Totals in your main currency; other currencies (e.g. a trip abroad) are listed beneath, never added in. */
@Composable
private fun Summary(byCurrency: Map<String, Overview>, primary: String) {
    val lead = if (byCurrency.containsKey(primary) || byCurrency.isEmpty()) primary else byCurrency.keys.first()
    val o = byCurrency[lead] ?: Overview(0, 0)
    val others = byCurrency.filterKeys { it != lead }
    val owe = animatedMinor(o.youOwe)
    val owed = animatedMinor(o.youAreOwed)
    Column(Modifier.padding(horizontal = Spacing.screen).padding(top = Spacing.lg).fillMaxWidth().pzSurface(Elevation.Floating, RoundedCornerShape(18.dp), grain = true)) {
        Row(Modifier.fillMaxWidth().padding(Spacing.md)) {
            Column(Modifier.weight(1f)) {
                Text("You owe", style = Pz.type.bodySmall, color = Pz.colors.secondary)
                Text(Formatters.money(owe, lead), style = Pz.type.monoLarge, color = if (o.youOwe > 0) Pz.colors.expense else Pz.colors.primary)
            }
            Box(Modifier.width(2.dp).height(44.dp).background(Brush.horizontalGradient(listOf(Pz.materials.edgeShade, Pz.materials.edgeLight))))
            Column(Modifier.weight(1f).padding(start = Spacing.md)) {
                Text("You are owed", style = Pz.type.bodySmall, color = Pz.colors.secondary)
                Text(Formatters.money(owed, lead), style = Pz.type.monoLarge, color = if (o.youAreOwed > 0) Pz.colors.income else Pz.colors.primary)
            }
        }
        ThinDivider()
        Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.md, vertical = 10.dp)) {
            Text("Net balance", style = Pz.type.bodySmall, color = Pz.colors.secondary, modifier = Modifier.weight(1f))
            BalanceLine(o.net, lead, oweLabel = "You owe", owedLabel = "You get back")
        }
        others.forEach { (cur, ov) ->
            ThinDivider()
            Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.md, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(cur, style = Pz.type.label, color = Pz.colors.secondary, modifier = Modifier.width(44.dp))
                Text(
                    listOfNotNull(
                        ov.youAreOwed.takeIf { it > 0 }?.let { "owed ${Formatters.money(it, cur)}" },
                        ov.youOwe.takeIf { it > 0 }?.let { "you owe ${Formatters.money(it, cur)}" },
                    ).joinToString(" · "),
                    style = Pz.type.bodySmall, color = Pz.colors.secondary, modifier = Modifier.weight(1f),
                )
                BalanceLine(ov.net, cur, oweLabel = "Net", owedLabel = "Net +")
            }
        }
    }
}

@Composable
private fun QuickAction(icon: String, label: String, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.tactileClickable(onClick = onClick).pzSurface(Elevation.Raised, RoundedCornerShape(14.dp)).padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AppIcon(icon, size = 20.dp)
        Spacer(Modifier.height(6.dp))
        Text(label, style = Pz.type.bodySmall, color = Pz.colors.primary)
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.groupList(s: SplitsSnapshot, currency: String, showArchived: Boolean, toggleArchived: () -> Unit, nav: SplitsNav) {
    val rows = SplitsUi.groupRows(s, includeArchived = true)
    val active = rows.filter { !it.group.archived }
    val archived = rows.filter { it.group.archived }
    if (active.isEmpty()) {
        item {
            EmptySplits("No groups yet", "Make one for a trip, your flat or the office lunch crew. Everyone's share is worked out for you.", "Create a group", nav::newGroup)
        }
    }
    items(active, key = { "g" + it.group.id }) { r -> GroupListRow(r) { nav.group(r.group.id) } }
    if (archived.isNotEmpty()) {
        item {
            Text(
                if (showArchived) "Hide archived (${archived.size})" else "Show archived (${archived.size})",
                style = Pz.type.bodySmall, color = Pz.colors.secondary,
                modifier = Modifier.clickable(onClick = toggleArchived).padding(horizontal = Spacing.screen, vertical = Spacing.md),
            )
        }
        if (showArchived) items(archived, key = { "a" + it.group.id }) { r -> GroupListRow(r) { nav.group(r.group.id) } }
    }
}

/** A compact membership card: raised and grained, with a brushed edge strip and an embossed emblem. */
@Composable
fun GroupListRow(r: GroupRow, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    val strip = Pz.materials.brushed
    Box(Modifier.padding(horizontal = Spacing.screen, vertical = 7.dp)) {
    // A second plate peeking beneath: the group reads as a small stack of ledgers.
    Box(Modifier.matchParentSize().padding(horizontal = 10.dp).offset(y = 6.dp).pzSurface(Elevation.Raised, shape))
    Row(
        Modifier
            .fillMaxWidth()
            .tactileClickable(pressedScale = Tactile.CARD_PRESSED_SCALE, onClick = onClick)
            .pzSurface(Elevation.Raised, shape, grain = true)
            .drawBehind {
                // Brushed strip on the leading edge, like the stripe on a membership card.
                drawRect(
                    Brush.verticalGradient(strip),
                    topLeft = androidx.compose.ui.geometry.Offset(0f, 14.dp.toPx()),
                    size = androidx.compose.ui.geometry.Size(3.dp.toPx(), size.height - 28.dp.toPx()),
                )
            }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Emblem(r.group.icon)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(r.group.name, style = Pz.type.title.copy(fontFamily = Pz.type.hero.fontFamily, fontWeight = androidx.compose.ui.text.font.FontWeight.Normal),
                color = if (r.group.archived) Pz.colors.secondary else Pz.colors.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${r.memberCount} MEMBERS · ${Formatters.money(r.totalMinor, r.group.currency, decimals = false)}", style = Pz.type.label.copy(fontSize = 10.sp), color = Pz.colors.secondary)
        }
        BalancePill(r.myNet, r.group.currency)
    }
    }
}

/** Embossed emblem: an inset disc with the group's icon, lit from above. */
@Composable
fun Emblem(icon: String, size: androidx.compose.ui.unit.Dp = 40.dp) {
    Box(Modifier.size(size).pzSurface(Elevation.Inset, RoundedCornerShape(50)), contentAlignment = Alignment.Center) {
        AppIcon(icon, size = size * 0.46f)
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.friendList(s: SplitsSnapshot, currency: String, nav: SplitsNav, onAdd: () -> Unit) {
    val rows = SplitsUi.friendRows(s)
    if (rows.isEmpty()) {
        item { EmptySplits("No friends yet", "Add the people you share costs with. They don't need the app.", "Add a friend", onAdd) }
        return
    }
    items(rows, key = { "f" + it.person.id }) { r ->
        Row(Modifier.fillMaxWidth().clickable { nav.friend(r.person.id) }.padding(horizontal = Spacing.screen, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(r.person.initials)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(r.person.name, style = Pz.type.body, color = Pz.colors.primary)
                Text(if (r.groupNames.isEmpty()) "No shared groups" else r.groupNames.joinToString(", "), style = Pz.type.bodySmall, color = Pz.colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            // One line per currency; balances in different currencies are never combined.
            Column(horizontalAlignment = Alignment.End) {
                if (r.settled) BalanceLine(0, currency)
                r.nets.entries.sortedByDescending { kotlin.math.abs(it.value) }.forEach { (cur, n) -> BalanceLine(n, cur, oweLabel = "You owe", owedLabel = "Owes you") }
            }
        }
    }
    item { SecondaryButton("Add friend", onAdd, Modifier.fillMaxWidth().padding(Spacing.screen)) }
}

@Composable
fun EmptySplits(title: String, body: String, action: String, onAction: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = Spacing.xl), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = Pz.type.display, color = Pz.colors.primary)
        Spacer(Modifier.height(Spacing.sm))
        Text(body, style = Pz.type.bodySmall, color = Pz.colors.secondary, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Spacer(Modifier.height(Spacing.lg))
        PrimaryButton(action, onAction)
    }
}

/** Add or edit a person: name required, phone and email optional (for invites). */
@Composable
fun PersonDialog(title: String, onDismiss: () -> Unit, initialName: String = "", initialPhone: String = "", initialEmail: String = "", onSave: (String, String?, String?) -> Unit) {
    var name by remember { mutableStateOf(initialName) }
    var phone by remember { mutableStateOf(initialPhone) }
    var email by remember { mutableStateOf(initialEmail) }
    com.pocketzero.presentation.settings.PzDialog(title, onDismiss, confirmText = "Save", onConfirm = { onSave(name, phone, email) }, confirmEnabled = name.isNotBlank()) {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            com.pocketzero.presentation.settings.InputField(name, { name = it.take(40) }, "Name")
            com.pocketzero.presentation.settings.InputField(phone, { phone = it.take(20) }, "Phone (optional)", androidx.compose.ui.text.input.KeyboardType.Phone)
            com.pocketzero.presentation.settings.InputField(email, { email = it.take(60) }, "Email (optional)", androidx.compose.ui.text.input.KeyboardType.Email)
        }
    }
}
