package com.pocketzero.presentation.review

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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.pocketzero.data.repositories.CategoryRepository
import com.pocketzero.data.repositories.TransactionRepository
import com.pocketzero.domain.ledger.RefundMatcher
import com.pocketzero.domain.models.Category
import com.pocketzero.domain.models.Transaction
import com.pocketzero.presentation.components.ScreenHeader
import com.pocketzero.presentation.components.SecondaryButton
import com.pocketzero.presentation.components.SectionLabel
import com.pocketzero.presentation.components.SettingsPanel
import com.pocketzero.presentation.components.ThinDivider
import com.pocketzero.presentation.components.TransactionRow
import com.pocketzero.presentation.components.title
import com.pocketzero.presentation.theme.Pz
import com.pocketzero.presentation.theme.Spacing
import com.pocketzero.utils.Formatters
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class RefundItem(val refund: Transaction, val suggestions: List<RefundMatcher.Candidate>)

data class RefundsReviewState(val loaded: Boolean = false, val items: List<RefundItem> = emptyList(), val categories: Map<String, Category> = emptyMap())

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class RefundsReviewViewModel @Inject constructor(private val repo: TransactionRepository, categories: CategoryRepository) : ViewModel() {
    val state: StateFlow<RefundsReviewState> = combine(
        repo.observeUnmatchedRefunds().mapLatest { refunds -> refunds.take(MAX).map { RefundItem(it, repo.refundSuggestions(it)) } },
        categories.categories,
    ) { items, cats -> RefundsReviewState(true, items, cats.associateBy { it.id }) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RefundsReviewState())

    fun link(refundId: String, purchaseId: String) = viewModelScope.launch { repo.linkRefund(refundId, purchaseId) }
    fun keepUnlinked(refundId: String) = viewModelScope.launch { repo.keepRefundUnlinked(refundId) }

    companion object { const val MAX = 50 }
}

@Composable
fun RefundsReviewScreen(viewModel: RefundsReviewViewModel, onBack: () -> Unit, onOpenTransaction: (String) -> Unit) {
    val s by viewModel.state.collectAsStateWithLifecycle()
    RefundsReviewContent(s, onBack, onOpenTransaction, viewModel::link, viewModel::keepUnlinked)
}

@Composable
fun RefundsReviewContent(
    s: RefundsReviewState,
    onBack: () -> Unit,
    onOpenTransaction: (String) -> Unit,
    onLink: (String, String) -> Unit,
    onKeep: (String) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Refunds to match", onBack = onBack)
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Text(
                    "A refund linked to its purchase reduces that purchase's spending, in the month you bought it. Unlinked, it " +
                        "reduces spending in the month it arrived. Suggestions are only suggestions: nothing is linked until you choose.",
                    style = Pz.type.bodySmall, color = Pz.colors.secondary, modifier = Modifier.padding(horizontal = Spacing.screen),
                )
            }
            if (s.loaded && s.items.isEmpty()) {
                item { Text("Every refund is linked or reviewed.", style = Pz.type.body, color = Pz.colors.secondary, modifier = Modifier.padding(Spacing.screen)) }
            }
            items(s.items, key = { it.refund.id }) { item -> RefundCard(item, s.categories, onOpenTransaction, onLink, onKeep) }
            item { Spacer(Modifier.height(96.dp)) }
        }
    }
}

@Composable
private fun RefundCard(
    item: RefundItem,
    categories: Map<String, Category>,
    onOpenTransaction: (String) -> Unit,
    onLink: (String, String) -> Unit,
    onKeep: (String) -> Unit,
) {
    val r = item.refund
    SettingsPanel("${r.title()} · ${Formatters.fullDate(r.occurredAt)}") {
        TransactionRow(r, categories, { onOpenTransaction(r.id) }, showDate = true)
        if (item.suggestions.isEmpty()) {
            Text(
                "No recorded purchase from the last six months matches. It may be for something bought before Pocket Zero, or not captured.",
                style = Pz.type.bodySmall, color = Pz.colors.secondary, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        } else {
            SectionLabel("Possible purchases", Modifier.padding(start = 16.dp, top = Spacing.sm))
            item.suggestions.forEach { c ->
                ThinDivider(Modifier.padding(start = 16.dp))
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "${c.purchase.title()} · ${Formatters.money(c.purchase.amountMinor, c.purchase.currency)}",
                            style = Pz.type.body, color = Pz.colors.primary,
                        )
                        Text(
                            Formatters.fullDate(c.purchase.occurredAt) + " · " + c.reasons.joinToString(", ") { RefundMatcher.label(it).lowercase() }
                                .replaceFirstChar { it.uppercase() },
                            style = Pz.type.bodySmall, color = Pz.colors.secondary,
                        )
                    }
                    Spacer(Modifier.width(Spacing.sm))
                    SecondaryButton("Link", { onLink(r.id, c.purchase.id) })
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.End) {
            SecondaryButton("Not from a purchase", { onKeep(r.id) })
        }
    }
}
