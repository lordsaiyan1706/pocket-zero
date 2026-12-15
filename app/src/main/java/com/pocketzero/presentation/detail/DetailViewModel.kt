package com.pocketzero.presentation.detail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pocketzero.data.repositories.CategoryRepository
import com.pocketzero.data.repositories.DuplicateLogItem
import com.pocketzero.data.repositories.DuplicateRepository
import com.pocketzero.data.repositories.TransactionRepository
import com.pocketzero.domain.models.Category
import com.pocketzero.domain.models.Transaction
import com.pocketzero.domain.models.TransactionType
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SplitLinkInfo(val expenseId: String, val groupName: String?, val people: Int, val myShareMinor: Long)
data class SettlementLinkInfo(val settlementId: String, val description: String)

data class DetailState(
    val loaded: Boolean = false,
    val tx: Transaction? = null,
    val linkedOriginal: Transaction? = null,
    val refunds: List<Transaction> = emptyList(),
    val duplicates: List<DuplicateLogItem> = emptyList(),
    val sameMerchant: List<Transaction> = emptyList(),
    val categories: Map<String, Category> = emptyMap(),
    val split: SplitLinkInfo? = null,
    val settlement: SettlementLinkInfo? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class DetailViewModel @Inject constructor(
    handle: SavedStateHandle,
    private val repo: TransactionRepository,
    private val dupRepo: DuplicateRepository,
    categories: CategoryRepository,
    splits: com.pocketzero.data.repositories.SplitsRepository,
    accounts: com.pocketzero.data.repositories.AccountRepository,
    pending: com.pocketzero.data.repositories.PendingRepository,
) : ViewModel() {
    val id: String = checkNotNull(handle["id"])

    val refundCandidates = MutableStateFlow<List<Transaction>>(emptyList())

    private val txFlow = repo.observe(id)
    /** The entry's account and, for card bills and transfers, the other account. */
    val accountsOf = combine(txFlow, accounts.observeAll()) { t, all ->
        all.firstOrNull { it.id == t?.accountId } to all.firstOrNull { it.id == t?.counterAccountId }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null to null)
    /** The pending message this entry settled, if one came first. */
    val pendingOf = pending.observeForTransaction(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val history = repo.observeHistory(id).stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5_000), emptyList())

    val state: StateFlow<DetailState> = combine(
        txFlow,
        txFlow.flatMapLatest { t -> t?.linkedTransactionId?.let { repo.observe(it) } ?: flowOf(null) },
        repo.observeLinkedTo(id),
        dupRepo.observeForTransaction(id),
        combine(
            txFlow.flatMapLatest { t -> t?.merchantKey?.let { repo.observeSameMerchant(it, id) } ?: flowOf(emptyList()) },
            categories.categories,
            splits.snapshot,
        ) { a, b, c -> Triple(a, b, c) },
    ) { tx, original, refunds, dups, rest ->
        val snap = rest.third
        val split = snap.expenses.firstOrNull { it.sourceTransactionId == id }?.let { e ->
            SplitLinkInfo(e.id, e.groupId?.let { snap.groupsById[it]?.name }, e.shares.size, e.shares.filter { it.personId == snap.me?.id }.sumOf { it.amountMinor })
        }
        val settlement = snap.settlements.firstOrNull { it.linkedTransactionId == id }?.let { st ->
            SettlementLinkInfo(st.id, "${snap.name(st.fromPersonId)} paid ${snap.name(st.toPersonId)}" + (st.groupId?.let { g -> " · ${snap.groupsById[g]?.name}" } ?: ""))
        }
        DetailState(true, tx, original, refunds, dups, rest.first, rest.second.associateBy { it.id }, split, settlement)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DetailState())

    fun setCategory(categoryId: String) = viewModelScope.launch { repo.changeCategory(id, categoryId) }
    fun setRecurring(v: Boolean) = viewModelScope.launch { repo.setRecurring(id, v) }
    fun markTransfer() = viewModelScope.launch { repo.markAsTransfer(id) }
    fun setType(t: TransactionType) = viewModelScope.launch { repo.setType(id, t) }
    fun approve() = viewModelScope.launch { repo.approve(id) }
    fun delete(onDone: () -> Unit) = viewModelScope.launch { repo.delete(id); onDone() }

    fun loadRefundCandidates() = viewModelScope.launch {
        val tx = repo.get(id) ?: return@launch
        refundCandidates.value = repo.refundCandidates(tx)
    }

    fun linkRefund(originalId: String?) = viewModelScope.launch { repo.linkRefund(id, originalId) }

    fun confirmDuplicate(eventId: String, onDeleted: () -> Unit) = viewModelScope.launch {
        val item = state.value.duplicates.firstOrNull { it.event.id == eventId }
        dupRepo.confirmDuplicate(eventId)
        if (item?.event?.incomingTransactionId == id) onDeleted()
    }

    fun keepBoth(eventId: String) = viewModelScope.launch { dupRepo.keepBoth(eventId) }
    fun confirmSelfTransfer(eventId: String) = viewModelScope.launch { dupRepo.confirmSelfTransfer(eventId) }
}
