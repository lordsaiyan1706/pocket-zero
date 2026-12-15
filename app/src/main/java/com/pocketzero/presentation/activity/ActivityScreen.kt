package com.pocketzero.presentation.activity

import com.pocketzero.domain.categorization.PaymentApps
import com.pocketzero.data.repositories.MethodFilter
import androidx.compose.foundation.background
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemContentType
import androidx.paging.compose.itemKey
import com.pocketzero.data.repositories.ActivityKind
import com.pocketzero.domain.parsers.SourceRegistry
import com.pocketzero.presentation.components.Chip
import com.pocketzero.presentation.components.Spinner
import com.pocketzero.presentation.components.EmptyState
import com.pocketzero.presentation.components.IconAction
import com.pocketzero.presentation.components.AppIcon
import com.pocketzero.presentation.components.PrimaryButton
import com.pocketzero.presentation.components.ScreenHeader
import com.pocketzero.presentation.components.SecondaryButton
import com.pocketzero.presentation.components.SectionLabel
import com.pocketzero.presentation.components.TransactionRow
import com.pocketzero.presentation.components.SheetPart
import com.pocketzero.presentation.theme.Pz
import com.pocketzero.presentation.theme.Radii
import com.pocketzero.presentation.theme.Spacing
import com.pocketzero.utils.Formatters

@Composable
fun ActivityScreen(
    viewModel: ActivityViewModel,
    initialKind: ActivityKind?,
    initialCategory: String? = null,
    initialFrom: java.time.LocalDate? = null,
    initialTo: java.time.LocalDate? = null,
    onOpenTransaction: (String) -> Unit,
    onOpenSplitExpense: (String) -> Unit = {},
    onOpenPayments: () -> Unit = {},
) {
    LaunchedEffect(initialKind) { viewModel.setInitialKind(initialKind) }
    LaunchedEffect(initialCategory, initialFrom, initialTo) { viewModel.setInitialFilter(initialCategory, initialFrom, initialTo) }
    val controls by viewModel.controls.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val items = viewModel.items.collectAsLazyPagingItems()
    var showFilters by rememberSaveable { mutableStateOf(false) }
    val catMap = remember(categories) { categories.associateBy { it.id } }
    val badges by viewModel.badges.collectAsStateWithLifecycle()
    val splitsSnap by viewModel.splitsSnapshot.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Activity") {
            Box {
                IconAction("filter", "Filters", { showFilters = true })
                if (controls.filter.activeCount > 0) {
                    Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(6.dp).background(Pz.colors.accent, RoundedCornerShape(3.dp)))
                }
            }
        }
        SearchField(controls.filter.query, viewModel::setQuery)
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Spacing.screen, vertical = Spacing.md),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            ActivityKind.entries.forEach { k -> Chip(k.label, controls.filter.kind == k, { viewModel.setKind(k) }) }
        }
        if (controls.filter.kind == ActivityKind.SHARED) {
            SharedActivity(splitsSnap, catMap, controls.filter.query, onOpenSplitExpense, onOpenPayments)
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(items.itemCount, key = items.itemKey { if (it is ActivityItem.Row) it.tx.id else "h-${(it as ActivityItem.Header).date}" }, contentType = items.itemContentType { it::class }) { i ->
                when (val item = items[i]) {
                    is ActivityItem.Header -> Text(
                        Formatters.relativeDay(item.date.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()).uppercase(),
                        style = Pz.type.label, color = Pz.colors.secondary,
                        modifier = Modifier.padding(start = Spacing.screen, top = Spacing.lg, bottom = Spacing.sm),
                    )
                    is ActivityItem.Row -> {
                        // Each day's entries form one ledger sheet under its date.
                        val prevIsRow = i > 0 && items.peek(i - 1) is ActivityItem.Row
                        val nextIsRow = i + 1 < items.itemCount && items.peek(i + 1) is ActivityItem.Row
                        val part = when {
                            !prevIsRow && !nextIsRow -> SheetPart.SINGLE
                            !prevIsRow -> SheetPart.FIRST
                            !nextIsRow -> SheetPart.LAST
                            else -> SheetPart.MIDDLE
                        }
                        TransactionRow(item.tx, catMap, onClick = { onOpenTransaction(item.tx.id) }, modifier = Modifier.animateItem(), badge = badges[item.tx.id], sheet = part)
                    }
                    null -> Spacer(Modifier.height(64.dp))
                }
            }
            if (items.loadState.refresh is LoadState.Loading && items.itemCount == 0) {
                item { Box(Modifier.fillMaxWidth().padding(Spacing.xl), contentAlignment = Alignment.Center) { Spinner() } }
            } else if (items.loadState.refresh is LoadState.NotLoading && items.itemCount == 0) {
                item {
                    EmptyState(
                        if (controls.filter.kind == ActivityKind.PENDING) "All clear" else "No transactions",
                        if (controls.filter.kind == ActivityKind.PENDING) "Nothing needs reviewing." else "Try a different search or filter.",
                    )
                }
            }
            item { Spacer(Modifier.height(120.dp)) }
        }
    }
    if (showFilters) FilterSheet(viewModel, controls, onDismiss = { showFilters = false })
}

@Composable
private fun SearchField(value: String, onChange: (String) -> Unit) {
    Row(
        Modifier.padding(horizontal = Spacing.screen).fillMaxWidth().border(0.75.dp, Pz.colors.divider, RoundedCornerShape(Radii.pill)).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon("search", size = 14.dp, color = Pz.colors.secondary)
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text("Search merchant, note or reference", style = Pz.type.body, color = Pz.colors.tertiary)
            BasicTextField(
                value, onChange, singleLine = true,
                textStyle = Pz.type.body.copy(color = Pz.colors.primary),
                cursorBrush = SolidColor(Pz.colors.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (value.isNotEmpty()) IconAction("close", "Clear search", { onChange("") }, Modifier.size(24.dp), color = Pz.colors.secondary)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun FilterSheet(vm: ActivityViewModel, controls: ActivityControls, onDismiss: () -> Unit) {
    val categories by vm.categories.collectAsStateWithLifecycle()
    val sources by vm.sources.collectAsStateWithLifecycle()
    val apps by vm.paymentApps.collectAsStateWithLifecycle()
    var min by remember { mutableStateOf(controls.minAmountText) }
    var max by remember { mutableStateOf(controls.maxAmountText) }
    ModalBottomSheet(onDismissRequest = { vm.setAmountRange(min, max); onDismiss() }, containerColor = Pz.colors.surface, shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = Spacing.screen).navigationBarsPadding()) {
            SectionLabel("Date")
            Spacer(Modifier.height(Spacing.sm))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                DatePreset.entries.forEach { p -> Chip(p.label, controls.datePreset == p, { vm.setDatePreset(p) }) }
            }
            Spacer(Modifier.height(Spacing.lg))
            SectionLabel("Category")
            Spacer(Modifier.height(Spacing.sm))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                categories.forEach { c -> Chip(c.name, c.id in controls.filter.categoryIds, { vm.toggleCategory(c.id) }) }
            }
            Spacer(Modifier.height(Spacing.lg))
            SectionLabel("Payment method")
            Spacer(Modifier.height(Spacing.sm))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                MethodFilter.entries.forEach { m -> Chip(m.label, m in controls.filter.methods, { vm.toggleMethod(m) }) }
            }
            if (apps.isNotEmpty()) {
                Spacer(Modifier.height(Spacing.lg))
                SectionLabel("Paid with")
                Spacer(Modifier.height(Spacing.sm))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    apps.forEach { p -> Chip(PaymentApps.displayName(p), p in controls.filter.paymentApps, { vm.togglePaymentApp(p) }) }
                }
            }
            Spacer(Modifier.height(Spacing.lg))
            SectionLabel("Source")
            Spacer(Modifier.height(Spacing.sm))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Chip("Manual", controls.filter.manualOnly, vm::toggleManual)
                sources.forEach { p -> Chip(SourceRegistry.displayName(p), p in controls.filter.sources, { vm.toggleSource(p) }) }
            }
            Spacer(Modifier.height(Spacing.lg))
            SectionLabel("Amount")
            Spacer(Modifier.height(Spacing.sm))
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                AmountBox(min, { min = it }, "Min", Modifier.weight(1f))
                AmountBox(max, { max = it }, "Max", Modifier.weight(1f))
            }
            Spacer(Modifier.height(Spacing.lg))
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                SecondaryButton("Clear", { min = ""; max = ""; vm.clearFilters() }, Modifier.weight(1f))
                PrimaryButton("Apply", { vm.setAmountRange(min, max); onDismiss() }, Modifier.weight(1f))
            }
            Spacer(Modifier.height(Spacing.lg))
        }
    }
}

@Composable
private fun AmountBox(value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier) {
    Box(modifier.border(0.75.dp, Pz.colors.divider, RoundedCornerShape(Radii.md)).padding(14.dp)) {
        if (value.isEmpty()) Text(hint, style = Pz.type.mono, color = Pz.colors.tertiary)
        BasicTextField(
            value, { v -> onChange(v.filter { it.isDigit() || it == '.' }.take(12)) }, singleLine = true,
            textStyle = Pz.type.mono.copy(color = Pz.colors.primary),
            cursorBrush = SolidColor(Pz.colors.accent),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}


/** Group expenses and settlements, newest first. Personal transactions stay in the other tabs. */
@Composable
private fun SharedActivity(
    snap: com.pocketzero.data.repositories.SplitsSnapshot?,
    cats: Map<String, com.pocketzero.domain.models.Category>,
    query: String,
    onOpenExpense: (String) -> Unit,
    onOpenPayments: () -> Unit,
) {
    if (snap == null) return
    val q = query.trim().lowercase()
    val expenses = snap.expenses.filter { q.isEmpty() || it.title.lowercase().contains(q) }
    val payments = snap.settlements.filter { q.isEmpty() || snap.name(it.fromPersonId).lowercase().contains(q) || snap.name(it.toPersonId).lowercase().contains(q) }
    val rows: List<Pair<Long, @Composable () -> Unit>> =
        expenses.map { e ->
            e.occurredAt to @Composable {
                val net = com.pocketzero.presentation.splits.SplitsUi.myNetIn(e, snap.me?.id)
                Row(Modifier.fillMaxWidth().clickable { onOpenExpense(e.id) }.padding(horizontal = Spacing.screen, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    com.pocketzero.presentation.components.IconTile(com.pocketzero.presentation.components.CategoryVisuals.icon(e.categoryId, cats), tint = com.pocketzero.presentation.theme.CategoryColors.of(e.categoryId))
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(e.title, style = Pz.type.body, color = Pz.colors.primary)
                        Text(listOf(e.groupId?.let { snap.groupsById[it]?.name } ?: "Friends", "Split (${e.shares.size})", Formatters.relativeDay(e.occurredAt)).joinToString(" · "), style = Pz.type.bodySmall, color = Pz.colors.secondary)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(Formatters.money(e.amountMinor, e.currency), style = Pz.type.mono, color = Pz.colors.primary)
                        com.pocketzero.presentation.components.BalanceLine(net, e.currency, oweLabel = "you borrowed", owedLabel = "you lent")
                    }
                }
            }
        } + payments.map { p ->
            p.occurredAt to @Composable {
                Row(Modifier.fillMaxWidth().clickable(onClick = onOpenPayments).padding(horizontal = Spacing.screen, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    com.pocketzero.presentation.components.IconTile("swap")
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text("${snap.name(p.fromPersonId)} paid ${snap.name(p.toPersonId)}", style = Pz.type.body, color = Pz.colors.primary)
                        Text(listOfNotNull("Settlement", p.method.label, p.groupId?.let { snap.groupsById[it]?.name }, Formatters.relativeDay(p.occurredAt)).joinToString(" · "), style = Pz.type.bodySmall, color = Pz.colors.secondary)
                    }
                    Text(Formatters.money(p.amountMinor, p.currency), style = Pz.type.mono, color = Pz.colors.secondary)
                }
            }
        }
    LazyColumn(Modifier.fillMaxSize()) {
        if (rows.isEmpty()) item { EmptyState("Nothing shared yet", "Group expenses and settlements from Splits appear here.") }
        rows.sortedByDescending { it.first }.forEach { (_, content) -> item { content() } }
        item { Spacer(Modifier.height(120.dp)) }
    }
}
