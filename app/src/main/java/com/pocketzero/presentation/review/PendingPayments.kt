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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.pocketzero.data.repositories.PendingRepository
import com.pocketzero.domain.ledger.PendingMatcher
import com.pocketzero.domain.ledger.PendingPayment
import com.pocketzero.domain.models.Direction
import com.pocketzero.domain.parsers.SourceRegistry
import com.pocketzero.presentation.components.ScreenHeader
import com.pocketzero.presentation.components.SecondaryButton
import com.pocketzero.presentation.components.SettingsPanel
import com.pocketzero.presentation.theme.Pz
import com.pocketzero.presentation.theme.Spacing
import com.pocketzero.utils.Formatters
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class PendingPaymentsState(val loaded: Boolean = false, val items: List<PendingPayment> = emptyList(), val now: Long = 0L)

@HiltViewModel
class PendingPaymentsViewModel @Inject constructor(private val repo: PendingRepository) : ViewModel() {
    val state: StateFlow<PendingPaymentsState> = repo.observeOpen()
        .map { PendingPaymentsState(true, it, System.currentTimeMillis()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PendingPaymentsState())

    fun add(id: String) = viewModelScope.launch { repo.add(id) }
    fun dismiss(id: String) = viewModelScope.launch { repo.dismiss(id) }
}

@Composable
fun PendingPaymentsScreen(viewModel: PendingPaymentsViewModel, onBack: () -> Unit) {
    val s by viewModel.state.collectAsStateWithLifecycle()
    PendingPaymentsContent(s, onBack, viewModel::add, viewModel::dismiss)
}

@Composable
fun PendingPaymentsContent(s: PendingPaymentsState, onBack: () -> Unit, onAdd: (String) -> Unit, onDismiss: (String) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Pending payments", onBack = onBack)
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Text(
                    "Payments a message called pending or scheduled. They aren't counted until a message confirms them, and are " +
                        "closed if one says they failed. If no confirmation comes, tell Pocket Zero whether it went through.",
                    style = Pz.type.bodySmall, color = Pz.colors.secondary, modifier = Modifier.padding(horizontal = Spacing.screen),
                )
            }
            if (s.loaded && s.items.isEmpty()) {
                item { Text("Nothing is waiting.", style = Pz.type.body, color = Pz.colors.secondary, modifier = Modifier.padding(Spacing.screen)) }
            }
            items(s.items, key = { it.id }) { p -> PendingCard(p, s.now, onAdd, onDismiss) }
            item { Spacer(Modifier.height(96.dp)) }
        }
    }
}

private const val DAY = 86_400_000L

@Composable
private fun PendingCard(p: PendingPayment, now: Long, onAdd: (String) -> Unit, onDismiss: (String) -> Unit) {
    val c = Pz.colors
    val credit = p.direction == Direction.CREDIT
    val name = p.merchant ?: if (credit) "Money in" else "Payment"
    val source = p.sourceSender ?: SourceRegistry.displayName(p.sourcePackage)
    SettingsPanel("${name.uppercase()} · ${Formatters.fullDate(p.observedAt)}") {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(name, style = Pz.type.body, color = c.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    buildString {
                        append(if (p.scheduledFor != null) "Scheduled for ${Formatters.fullDate(p.scheduledFor)}" else "Pending since ${Formatters.time(p.observedAt)}")
                        append(" · ").append(source)
                        p.accountHint?.let { append(" ··").append(it.takeLast(4)) }
                    },
                    style = Pz.type.bodySmall, color = c.secondary, maxLines = 2,
                )
            }
            Spacer(Modifier.width(Spacing.sm))
            Text(
                (if (credit) "+" else "") + Formatters.money(p.amountMinor, p.currency),
                style = Pz.type.mono, color = c.tertiary,
            )
        }
        val waited = ((now - p.dueAt) / DAY).toInt()
        Text(
            when {
                PendingMatcher.isStale(p, now) -> "No message has confirmed it in $waited days. Not counted until you say it went through."
                p.dueAt > now -> "Not due yet. Not counted until a message confirms it."
                else -> "Waiting for a message to confirm it. Not counted yet."
            },
            style = Pz.type.bodySmall, color = if (PendingMatcher.isStale(p, now)) c.accent else c.secondary,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(Spacing.sm, Alignment.End)) {
            SecondaryButton("Didn't go through", { onDismiss(p.id) })
            SecondaryButton("It went through", { onAdd(p.id) })
        }
    }
}
