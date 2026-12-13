package com.pocketzero.presentation.splits

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pocketzero.data.preferences.SettingsRepository
import com.pocketzero.data.repositories.SplitValidationException
import com.pocketzero.data.repositories.SplitsRepository
import com.pocketzero.data.repositories.TransactionRepository
import com.pocketzero.domain.models.Money
import com.pocketzero.domain.models.Transaction
import com.pocketzero.domain.models.TransactionType
import com.pocketzero.domain.splits.BalanceCalculator
import com.pocketzero.domain.splits.Settlement
import com.pocketzero.domain.splits.SettlementMethod
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

data class SettleState(
    val loaded: Boolean = false,
    val groupId: String? = null,
    val from: String? = null,
    val to: String? = null,
    val amountText: String = "",
    val currency: String = "INR",
    val method: SettlementMethod = SettlementMethod.UPI,
    val date: LocalDate = LocalDate.now(),
    val note: String = "",
    /** What [from] currently owes [to] in this scope; used to explain partial and full payments. */
    val outstanding: Long = 0,
    val linked: Transaction? = null,
    val candidates: List<Transaction> = emptyList(),
    val error: String? = null,
    val saved: Boolean = false,
) {
    val amountMinor: Long get() = Money.toMinor(amountText.ifEmpty { "0" }) ?: 0
    val canSave get() = from != null && to != null && from != to && amountMinor > 0
}

@HiltViewModel
class SettleUpViewModel @Inject constructor(
    private val splits: SplitsRepository,
    private val transactions: TransactionRepository,
    private val settings: SettingsRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(SettleState())
    val state: StateFlow<SettleState> = _state.asStateFlow()
    private val zone = ZoneId.systemDefault()
    private var started = false
    private var me: String? = null

    /** Currencies offered as quick choices outside groups: ones already in use, plus the main one. */
    val quickCurrencies = MutableStateFlow<List<String>>(emptyList())

    fun start(groupId: String?, from: String?, to: String?, amount: Long?, txId: String?, currency: String? = null) {
        if (started) return
        started = true
        viewModelScope.launch {
            me = splits.ensureMe().id
            val tx = txId?.let { transactions.get(it) }
            // A detected debit means you paid someone; a credit means someone paid you.
            val (f, t) = when {
                from != null || to != null -> from to to
                tx?.type == TransactionType.INCOME -> null to me
                else -> me to null
            }
            val snap = splits.snapshot.first()
            val main = settings.current().currency
            quickCurrencies.value = (listOf(main) + SplitsUi.currencies(snap)).distinct()
            // In a group the group's currency applies; otherwise the one asked for, the payment's, or the main one.
            val cur = groupId?.let { snap.groupsById[it]?.currency } ?: currency ?: tx?.currency ?: main
            _state.value = SettleState(
                loaded = true, groupId = groupId, from = f, to = t, currency = cur,
                amountText = (amount ?: tx?.amountMinor)?.let { Money.toDecimal(it).stripTrailingZeros().toPlainString() } ?: "",
                linked = tx, method = if (tx != null) SettlementMethod.UPI else SettlementMethod.CASH,
                date = tx?.let { Instant.ofEpochMilli(it.occurredAt).atZone(zone).toLocalDate() } ?: LocalDate.now(zone),
            )
            recompute(prefillAmount = amount == null && tx == null)
        }
    }

    private suspend fun recompute(prefillAmount: Boolean = false) {
        val s = _state.value
        val snap = splits.snapshot.first()
        val f = s.from
        val t = s.to
        val outstanding = if (f != null && t != null) {
            val ex = snap.expenses.filter { (s.groupId == null || it.groupId == s.groupId) && it.currency == s.currency }
            val st = snap.settlements.filter { (s.groupId == null || it.groupId == s.groupId) && it.currency == s.currency }
            BalanceCalculator.between(BalanceCalculator.pairwise(ex, st), t, f).let { if (it > 0) it else 0 }
                .let { pair -> if (pair > 0 || s.groupId == null) pair else simplifiedOwed(snap, s.groupId, f, t) }
        } else 0L
        _state.update {
            it.copy(
                outstanding = outstanding,
                amountText = if (prefillAmount && outstanding > 0) Money.toDecimal(outstanding).stripTrailingZeros().toPlainString() else it.amountText,
            )
        }
        refreshCandidates()
    }

    /** In simplified groups the suggested payer/payee may not have a direct pairwise debt. */
    private fun simplifiedOwed(snap: com.pocketzero.data.repositories.SplitsSnapshot, groupId: String, from: String, to: String): Long =
        SplitsUi.suggestedTransfers(snap, groupId).firstOrNull { it.fromPersonId == from && it.toPersonId == to }?.amountMinor ?: 0

    fun setFrom(id: String) = viewModelScope.launch { _state.update { it.copy(from = id) }; recompute(prefillAmount = true) }
    fun setTo(id: String) = viewModelScope.launch { _state.update { it.copy(to = id) }; recompute(prefillAmount = true) }
    fun swap() = viewModelScope.launch { _state.update { it.copy(from = it.to, to = it.from) }; recompute(prefillAmount = true) }
    fun setAmount(t: String) = viewModelScope.launch { _state.update { it.copy(amountText = t.filter { c -> c.isDigit() || c == '.' }.take(12), error = null) }; refreshCandidates() }
    /** Only outside groups; a group's payments are always in its currency. */
    fun setCurrency(c: String) = viewModelScope.launch {
        if (_state.value.groupId != null) return@launch
        _state.update { it.copy(currency = c, linked = it.linked?.takeIf { tx -> tx.currency == c }) }
        recompute(prefillAmount = true)
    }

    fun setMethod(m: SettlementMethod) = _state.update { it.copy(method = m) }
    fun setNote(n: String) = _state.update { it.copy(note = n.take(120)) }
    fun setDate(d: LocalDate) = viewModelScope.launch { _state.update { it.copy(date = d) }; refreshCandidates() }
    fun link(tx: Transaction?) = _state.update { it.copy(linked = tx, method = if (tx != null && it.method == SettlementMethod.CASH) SettlementMethod.UPI else it.method) }

    /** Detected payments that could be this settlement: same amount, right direction, within a week. */
    private suspend fun refreshCandidates() {
        val s = _state.value
        if (s.linked != null || s.amountMinor <= 0 || (s.from != me && s.to != me)) {
            _state.update { it.copy(candidates = emptyList()) }
            return
        }
        val wantType = if (s.from == me) TransactionType.EXPENSE else TransactionType.INCOME
        val at = s.date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        val found = transactions.paymentsNear(s.amountMinor, s.currency, at, days = 7)
            .filter { it.type == wantType || it.type == TransactionType.TRANSFER }
            .filter { splits.settlementForTransaction(it.id) == null && splits.expenseForTransaction(it.id) == null }
        _state.update { it.copy(candidates = found) }
    }

    fun save() {
        val s = _state.value
        if (!s.canSave) { _state.update { it.copy(error = "Choose who paid whom and an amount") }; return }
        viewModelScope.launch {
            try {
                val at = s.linked?.occurredAt ?: s.date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
                val parts = if (s.groupId != null) listOf<Pair<String?, Long>>(s.groupId to s.amountMinor) else {
                    // A payment between friends clears their debts group by group, so group balances stay right too.
                    val snap = splits.snapshot.first()
                    // Only scopes in this payment's currency can absorb it.
                    val scopes = (snap.expenses.filter { it.currency == s.currency }.map { it.groupId } + snap.settlements.filter { it.currency == s.currency }.map { it.groupId }).distinct()
                    val owed = scopes.associateWith { gid ->
                        val pairs = BalanceCalculator.pairwise(snap.expenses.filter { it.groupId == gid && it.currency == s.currency }, snap.settlements.filter { it.groupId == gid && it.currency == s.currency })
                        BalanceCalculator.between(pairs, s.to!!, s.from!!)
                    }
                    com.pocketzero.domain.splits.SettlementAllocator.allocate(s.amountMinor, owed)
                }
                splits.recordSettlements(parts.mapIndexed { i, (gid, amt) ->
                    Settlement("", gid, s.from!!, s.to!!, amt, s.currency, s.method, at, s.note, if (i == 0) s.linked?.id else null)
                })
                _state.update { it.copy(saved = true) }
            } catch (e: SplitValidationException) {
                _state.update { it.copy(error = e.message) }
            }
        }
    }

}
