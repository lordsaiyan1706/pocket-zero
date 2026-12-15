package com.pocketzero.presentation.detail

import androidx.compose.foundation.layout.width
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pocketzero.domain.models.ReviewStatus
import com.pocketzero.domain.models.TimeSource
import com.pocketzero.domain.models.Transaction
import com.pocketzero.domain.models.TransactionType
import com.pocketzero.domain.parsers.SourceRegistry
import com.pocketzero.presentation.add.EntrySheet
import com.pocketzero.presentation.components.CategoryVisuals
import com.pocketzero.presentation.components.Chip
import com.pocketzero.presentation.components.Spinner
import com.pocketzero.presentation.components.HeroFigure
import com.pocketzero.presentation.components.IconAction
import com.pocketzero.presentation.components.PrimaryButton
import com.pocketzero.presentation.components.ScreenHeader
import com.pocketzero.presentation.components.SecondaryButton
import com.pocketzero.presentation.components.SectionLabel
import com.pocketzero.presentation.components.SettingRow
import com.pocketzero.presentation.components.ThinDivider
import com.pocketzero.presentation.components.ToggleRow
import com.pocketzero.presentation.components.TransactionRow
import com.pocketzero.presentation.components.isMoneyIn
import com.pocketzero.presentation.components.isNeutral
import com.pocketzero.presentation.components.title
import com.pocketzero.presentation.theme.Pz
import com.pocketzero.presentation.theme.Radii
import com.pocketzero.presentation.theme.Spacing
import com.pocketzero.utils.Formatters

fun typeLabel(t: TransactionType) = when (t) {
    TransactionType.EXPENSE -> "Expense"
    TransactionType.INCOME -> "Income"
    TransactionType.REFUND -> "Refund"
    TransactionType.TRANSFER -> "Transfer"
    TransactionType.CASH_WITHDRAWAL -> "Cash withdrawal"
    TransactionType.CREDIT_CARD_PAYMENT -> "Card bill payment"
    TransactionType.REVERSAL -> "Reversal"
    TransactionType.INVESTMENT -> "Investment"
    TransactionType.INVESTMENT_RETURN -> "Investment proceeds"
    TransactionType.LOAN_DISBURSEMENT -> "Loan received"
    TransactionType.INCOME_REVERSAL -> "Income reversed"
    TransactionType.UNKNOWN -> "Unclassified"
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DetailScreen(
    viewModel: DetailViewModel,
    onBack: () -> Unit,
    onOpenTransaction: (String) -> Unit,
    onSplit: (String) -> Unit = {},
    onOpenSplit: (String) -> Unit = {},
    onSettle: (String) -> Unit = {},
    onOpenAccount: (String) -> Unit = {},
) {
    val s by viewModel.state.collectAsStateWithLifecycle()
    val accounts by viewModel.accountsOf.collectAsStateWithLifecycle()
    val pendingOf by viewModel.pendingOf.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()
    var editing by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var pickCategory by remember { mutableStateOf(false) }
    var pickType by remember { mutableStateOf(false) }
    var pickRefund by remember { mutableStateOf(false) }
    var showOriginal by remember { mutableStateOf(false) }

    val tx = s.tx
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Transaction", onBack = onBack) {
            if (tx != null) {
                IconAction("edit", "Edit", { editing = true })
                IconAction("trash", "Delete", { confirmDelete = true })
            }
        }
        if (tx == null) {
            if (s.loaded) Text("This transaction no longer exists.", style = Pz.type.body, color = Pz.colors.secondary, modifier = Modifier.padding(Spacing.screen))
            else Spinner(Modifier.padding(Spacing.screen))
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize()) {
            item { Hero(tx, s, onCategory = { pickCategory = true }) }
            item { PrintedSummary(tx) }
            if (tx.reviewStatus != ReviewStatus.CONFIRMED) item { ReviewBlock(tx, onApprove = viewModel::approve, onDelete = { confirmDelete = true }) }
            item {
                Spacer(Modifier.height(Spacing.lg))
                ThinDivider()
                SettingRow("Type", value = typeLabel(tx.type), onClick = { pickType = true })
                SettingRow("Category", value = CategoryVisuals.name(tx.categoryId, s.categories), onClick = { pickCategory = true })
                WhyThis(tx, CategoryVisuals.name(tx.categoryId, s.categories))
                SettingRow(
                    "Source",
                    subtitle = when {
                        tx.isManual -> "Added manually"
                        tx.sourceType == com.pocketzero.domain.models.SourceType.STATEMENT -> "Imported from a bank statement"
                        else -> "Detected automatically · ${(tx.confidence * 100).toInt()}% confidence"
                    },
                    value = if (tx.isManual) "Manual" else SourceRegistry.displayName(tx.sourcePackage) + (tx.sourceSender?.let { " · $it" } ?: ""),
                )
                accounts.first?.let { a ->
                    SettingRow(
                        "Account", icon = com.pocketzero.presentation.accounts.kindIcon(a.kind), value = a.displayName,
                        subtitle = accounts.second?.let { o -> (if (tx.type == TransactionType.CREDIT_CARD_PAYMENT) "Paid to " else "Other side: ") + o.displayName },
                        onClick = { onOpenAccount(a.id) },
                    )
                }
                pendingOf?.let { p -> PendingLine(p) }
                ToggleRow("Recurring", tx.isRecurring, viewModel::setRecurring, subtitle = "Subscriptions, rent, bills")
                ThinDivider()
            }
            item {
                val split = s.split
                val settlement = s.settlement
                if (split != null) {
                    SettingRow(
                        "Split" + (split.groupName?.let { " in $it" } ?: " with friends"), icon = "split",
                        subtitle = "${split.people} people · your share ${Formatters.money(split.myShareMinor, tx.currency)} counts as your spending",
                        onClick = { onOpenSplit(split.expenseId) },
                    )
                    ThinDivider()
                } else if (settlement != null) {
                    SettingRow("Recorded as a settlement", icon = "swap", subtitle = settlement.description + " · not counted as spending", onClick = { onOpenSplit("") })
                    ThinDivider()
                }
            }
            item {
                Column(Modifier.padding(Spacing.screen), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    if (s.split == null && s.settlement == null && (tx.type == TransactionType.EXPENSE || tx.type == TransactionType.UNKNOWN)) {
                        PrimaryButton("Split expense", { onSplit(tx.id) }, Modifier.fillMaxWidth())
                    }
                    if (s.split == null && s.settlement == null && tx.type != TransactionType.REFUND && tx.type != TransactionType.REVERSAL) {
                        SecondaryButton("Record as settlement", { onSettle(tx.id) }, Modifier.fillMaxWidth())
                    }
                    if (tx.type != TransactionType.TRANSFER) SecondaryButton("Mark as transfer", viewModel::markTransfer, Modifier.fillMaxWidth())
                    if (tx.isMoneyIn() || tx.type == TransactionType.REFUND) {
                        SecondaryButton(
                            if (tx.linkedTransactionId == null) "Link to original expense" else "Change linked expense",
                            { viewModel.loadRefundCandidates(); pickRefund = true }, Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
            tx.notes?.let { notes ->
                item {
                    Column(Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.sm)) {
                        SectionLabel("Notes")
                        Spacer(Modifier.height(6.dp))
                        Text(notes, style = Pz.type.body, color = Pz.colors.primary)
                    }
                }
            }
            s.linkedOriginal?.let { o ->
                item { SectionLabel("Refund of", Modifier.padding(start = Spacing.screen, top = Spacing.lg)) }
                item { TransactionRow(o, s.categories, { onOpenTransaction(o.id) }, showDate = true) }
            }
            if (s.refunds.isNotEmpty()) {
                item { SectionLabel("Refunds", Modifier.padding(start = Spacing.screen, top = Spacing.lg)) }
                items(s.refunds, key = { "r" + it.id }) { r -> TransactionRow(r, s.categories, { onOpenTransaction(r.id) }, showDate = true) }
            }
            if (s.duplicates.isNotEmpty()) {
                item { SectionLabel("Duplicate detection", Modifier.padding(start = Spacing.screen, top = Spacing.lg, bottom = Spacing.sm)) }
                items(s.duplicates, key = { "d" + it.event.id }) { d ->
                    DuplicateCard(
                        d,
                        onMerge = { viewModel.confirmDuplicate(d.event.id, onDeleted = onBack) },
                        onKeepBoth = { viewModel.keepBoth(d.event.id) },
                        onTransfer = { viewModel.confirmSelfTransfer(d.event.id) },
                        modifier = Modifier.padding(horizontal = Spacing.screen, vertical = 4.dp),
                    )
                }
            }
            tx.originalText?.let { text ->
                item {
                    Column(Modifier.padding(Spacing.screen)) {
                        Text(
                            if (showOriginal) "HIDE ORIGINAL NOTIFICATION" else "SHOW ORIGINAL NOTIFICATION",
                            style = Pz.type.label, color = Pz.colors.secondary, modifier = Modifier.clickable { showOriginal = !showOriginal }.padding(vertical = 8.dp),
                        )
                        AnimatedVisibility(showOriginal) {
                            Text(
                                text, style = Pz.type.mono, color = Pz.colors.secondary,
                                modifier = Modifier.fillMaxWidth().border(0.75.dp, Pz.colors.divider, RoundedCornerShape(Radii.md)).padding(Spacing.md),
                            )
                        }
                    }
                }
            }
            if (history.isNotEmpty()) {
                item { SectionLabel("Changes", Modifier.padding(start = Spacing.screen, top = Spacing.lg, bottom = Spacing.sm)) }
                items(history.take(20), key = { "h" + it.field + it.changedAt + it.newValue }) { e ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = 4.dp)) {
                        Text(
                            com.pocketzero.domain.ledger.Explanations.change(
                                e, { CategoryVisuals.name(it, s.categories) }, { Formatters.money(it, tx.currency) }, { Formatters.fullDate(it) },
                            ),
                            style = Pz.type.bodySmall, color = Pz.colors.secondary, modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(Spacing.sm))
                        Text(Formatters.fullDate(e.changedAt), style = Pz.type.bodySmall, color = Pz.colors.tertiary)
                    }
                }
            }
            if (s.sameMerchant.isNotEmpty()) {
                item { SectionLabel("More from ${tx.title()}", Modifier.padding(start = Spacing.screen, top = Spacing.lg)) }
                items(s.sameMerchant.take(8), key = { "m" + it.id }) { m -> TransactionRow(m, s.categories, { onOpenTransaction(m.id) }, showDate = true) }
            }
            item { Spacer(Modifier.height(96.dp)) }
        }
    }

    if (editing) EntrySheet(editId = viewModel.id, onDismiss = { editing = false })

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = Pz.colors.surface,
            title = { Text("Delete transaction?", style = Pz.type.title, color = Pz.colors.primary) },
            text = { Text("It will be removed from your ledger and totals. This can't be undone.", style = Pz.type.body, color = Pz.colors.secondary) },
            confirmButton = { TextButton({ confirmDelete = false; viewModel.delete(onBack) }) { Text("DELETE", style = Pz.type.label, color = Pz.colors.expense) } },
            dismissButton = { TextButton({ confirmDelete = false }) { Text("CANCEL", style = Pz.type.label, color = Pz.colors.primary) } },
        )
    }

    if (pickCategory && tx != null) {
        ModalBottomSheet(onDismissRequest = { pickCategory = false }, containerColor = Pz.colors.surface) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = Spacing.screen).navigationBarsPadding()) {
                SectionLabel("Category")
                Text("Future payments to this merchant will use your choice.", style = Pz.type.bodySmall, color = Pz.colors.secondary, modifier = Modifier.padding(vertical = Spacing.sm))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    s.categories.values.sortedBy { it.sortOrder }.forEach { c ->
                        Chip(c.name, c.id == tx.categoryId, { viewModel.setCategory(c.id); pickCategory = false })
                    }
                }
                Spacer(Modifier.height(Spacing.lg))
            }
        }
    }

    if (pickType && tx != null) {
        ModalBottomSheet(onDismissRequest = { pickType = false }, containerColor = Pz.colors.surface) {
            Column(Modifier.padding(horizontal = Spacing.screen).navigationBarsPadding()) {
                SectionLabel("What kind of transaction is this?")
                Spacer(Modifier.height(Spacing.md))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    TransactionType.entries.filter { it != TransactionType.UNKNOWN }.forEach { t ->
                        Chip(typeLabel(t), tx.type == t, { viewModel.setType(t); pickType = false })
                    }
                }
                Spacer(Modifier.height(Spacing.md))
                Text("Transfers and card bill payments are left out of spending.", style = Pz.type.bodySmall, color = Pz.colors.secondary)
                Spacer(Modifier.height(Spacing.lg))
            }
        }
    }

    if (pickRefund && tx != null) {
        val candidates by viewModel.refundCandidates.collectAsStateWithLifecycle()
        ModalBottomSheet(onDismissRequest = { pickRefund = false }, containerColor = Pz.colors.surface) {
            Column(Modifier.navigationBarsPadding()) {
                SectionLabel("Which expense was refunded?", Modifier.padding(horizontal = Spacing.screen))
                Spacer(Modifier.height(Spacing.sm))
                if (candidates.isEmpty()) Text("No expenses of at least this amount in the last 6 months.", style = Pz.type.bodySmall, color = Pz.colors.secondary, modifier = Modifier.padding(Spacing.screen))
                LazyColumn(Modifier.fillMaxWidth().height(420.dp)) {
                    items(candidates, key = { it.id }) { c ->
                        TransactionRow(c, s.categories, { viewModel.linkRefund(c.id); pickRefund = false }, showDate = true)
                    }
                }
                if (tx.linkedTransactionId != null) SecondaryButton("Remove link", { viewModel.linkRefund(null); pickRefund = false }, Modifier.fillMaxWidth().padding(Spacing.screen))
            }
        }
    }
}

/** "Why this category?" and how the entry counts, from what was stored when it was decided. */
@Composable
internal fun WhyThis(tx: Transaction, categoryName: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.screen).padding(bottom = Spacing.sm), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(com.pocketzero.domain.ledger.Explanations.category(tx, categoryName), style = Pz.type.bodySmall, color = Pz.colors.secondary)
        Text(com.pocketzero.domain.ledger.Explanations.counting(tx), style = Pz.type.bodySmall, color = Pz.colors.tertiary)
    }
}

@Composable
private fun Hero(tx: Transaction, s: DetailState, onCategory: () -> Unit) {
    Column(Modifier.padding(horizontal = Spacing.screen).padding(top = Spacing.md)) {
        SectionLabel(typeLabel(tx.type) + if (tx.isNeutral()) " · not counted as spending" else "")
        Spacer(Modifier.height(Spacing.md))
        val sign = when { tx.isNeutral() -> ""; tx.isMoneyIn() -> "+"; else -> "-" }
        HeroFigure(
            sign + Formatters.money(tx.amountMinor, tx.currency), maxSize = 48.sp,
            color = if (tx.isMoneyIn()) Pz.colors.income else Pz.colors.primary,
        )
        Spacer(Modifier.height(Spacing.md))
        androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            com.pocketzero.presentation.components.TransactionMark(
                tx.merchant, CategoryVisuals.icon(tx.categoryId, s.categories), com.pocketzero.presentation.theme.CategoryColors.of(tx.categoryId),
                paymentApp = tx.paymentApp.takeUnless { tx.isManual }, size = 40.dp,
            )
            Spacer(Modifier.width(Spacing.md))
            Text(tx.title(), style = Pz.type.display, color = Pz.colors.primary)
        }
        Spacer(Modifier.height(4.dp))
        val time = if (tx.timeSource == TimeSource.PARSED_DATE_ONLY) Formatters.fullDate(tx.occurredAt) else Formatters.fullDate(tx.occurredAt) + " · " + Formatters.time(tx.occurredAt)
        Text(time, style = Pz.type.mono, color = Pz.colors.secondary)
        Spacer(Modifier.height(Spacing.sm))
        Text(
            CategoryVisuals.name(tx.categoryId, s.categories).uppercase() + "  ›",
            style = Pz.type.label, color = Pz.colors.primary, modifier = Modifier.clickable(onClick = onCategory).padding(vertical = 6.dp),
        )
    }
}

/** The transaction printed as a thermal receipt: the facts that were captured, read-only. */
@Composable
internal fun PrintedSummary(tx: Transaction) {
    val settle = com.pocketzero.presentation.components.rememberSettle(tx.id)
    val lines = buildList {
        add("Date" to Formatters.fullDate(tx.occurredAt))
        if (tx.timeSource != TimeSource.PARSED_DATE_ONLY) add("Time" to Formatters.time(tx.occurredAt))
        add("Paid via" to tx.paymentMethod.label)
        tx.paymentApp?.let { add("Paid with" to com.pocketzero.domain.categorization.PaymentApps.displayName(it)) }
        tx.counterpartyVpa?.let { add("UPI ID" to it) }
        tx.accountHint?.let { add("Account" to "XXXX $it") }
        tx.reference?.let { add("Ref" to it) }
        add("Source" to if (tx.isManual) "Added manually" else SourceRegistry.displayName(tx.sourcePackage))
    }
    fun reveal(i: Int) = (settle * (lines.size + 2) - i).coerceIn(0f, 1f)
    com.pocketzero.presentation.components.ThermalReceipt(Modifier.padding(horizontal = Spacing.screen).padding(top = Spacing.lg).fillMaxWidth()) {
        com.pocketzero.presentation.components.ReceiptHeader(tx.title())
        lines.forEachIndexed { i, (k, v) ->
            com.pocketzero.presentation.components.ReceiptLine(k.uppercase(), v, reveal = reveal(i), labelColor = com.pocketzero.presentation.components.ReceiptInk.faint)
        }
        com.pocketzero.presentation.components.ReceiptRule()
        val sign = when { tx.isNeutral() -> ""; tx.isMoneyIn() -> "+"; else -> "-" }
        com.pocketzero.presentation.components.ReceiptLine("TOTAL", sign + Formatters.money(tx.amountMinor, tx.currency), bold = true, reveal = reveal(lines.size))
    }
}

@Composable
private fun ReviewBlock(tx: Transaction, onApprove: () -> Unit, onDelete: () -> Unit) {
    Column(Modifier.padding(horizontal = Spacing.screen).padding(top = Spacing.lg).fillMaxWidth().border(0.75.dp, Pz.colors.accent.copy(alpha = 0.6f), RoundedCornerShape(Radii.md)).padding(Spacing.md)) {
        SectionLabel(if (tx.reviewStatus == ReviewStatus.SUGGESTED) "Suggested · not in totals yet" else "Please check", color = Pz.colors.accent)
        Spacer(Modifier.height(6.dp))
        Text(
            if (tx.reviewStatus == ReviewStatus.SUGGESTED) "We weren't sure enough to add this automatically. Confirm it to include it in your totals."
            else "This was captured with medium confidence. It's already counted; confirm or fix the details.",
            style = Pz.type.bodySmall, color = Pz.colors.secondary,
        )
        Spacer(Modifier.height(Spacing.md))
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            PrimaryButton("Looks right", onApprove, Modifier.weight(1f))
            SecondaryButton("Not a payment", onDelete, Modifier.weight(1f))
        }
    }
}

/** Where the entry came from when a pending or scheduled message reported it first. */
@Composable
internal fun PendingLine(p: com.pocketzero.domain.ledger.PendingPayment) {
    val first = if (p.scheduledFor != null) "Scheduled for ${Formatters.fullDate(p.scheduledFor)}" else
        "Reported pending ${Formatters.fullDate(p.observedAt)}, ${Formatters.time(p.observedAt)}"
    val then = when (p.state) {
        com.pocketzero.domain.ledger.PendingState.ADDED -> "you added it before a message confirmed it"
        else -> "then confirmed"
    }
    SettingRow("Was pending", icon = "history", subtitle = "$first · $then")
}
