package com.pocketzero.presentation.splits

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pocketzero.data.preferences.SettingsRepository
import com.pocketzero.data.repositories.SplitValidationException
import com.pocketzero.data.repositories.SplitsRepository
import com.pocketzero.data.repositories.SplitsSnapshot
import com.pocketzero.data.repositories.TransactionRepository
import com.pocketzero.domain.categorization.CategoryIds
import com.pocketzero.domain.models.Money
import com.pocketzero.domain.models.Transaction
import com.pocketzero.domain.models.TransactionType
import com.pocketzero.domain.splits.Allocation
import com.pocketzero.domain.splits.SplitCalculator
import com.pocketzero.domain.splits.SplitExpense
import com.pocketzero.domain.splits.SplitMethod
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import javax.inject.Inject

data class EditorState(
    val loaded: Boolean = false,
    val editingId: String? = null,
    val groupId: String? = null,
    val amountText: String = "",
    val title: String = "",
    val categoryId: String = CategoryIds.OTHERS,
    val date: LocalDate = LocalDate.now(),
    val notes: String = "",
    val receiptPath: String? = null,
    val currency: String = "INR",
    /** Linked personal payment, if this expense was split from one. */
    val source: Transaction? = null,
    /** Selected payer when one person paid; null means several people paid (see [payerAmounts]). */
    val singlePayer: String? = null,
    val payerAmounts: Map<String, String> = emptyMap(),
    /** People the expense is split between, in display order. */
    val participants: List<String> = emptyList(),
    /** Everyone who can be chosen: group members, or you plus the friends you picked. */
    val people: List<String> = emptyList(),
    val method: SplitMethod = SplitMethod.EQUAL,
    val inputs: Map<String, String> = emptyMap(),
    val linkCandidates: List<Transaction> = emptyList(),
    val error: String? = null,
    val saved: Boolean = false,
) {
    val amountMinor: Long get() = Money.toMinor(amountText.ifEmpty { "0" }) ?: 0

    fun numericInputs(): Map<String, Long> = participants.associateWith { id ->
        val raw = inputs[id].orEmpty()
        when (method) {
            SplitMethod.EQUAL -> 1L
            SplitMethod.EXACT, SplitMethod.PERCENT -> Money.toMinor(raw.ifEmpty { "0" }) ?: -1L
            SplitMethod.SHARES -> raw.toLongOrNull() ?: 0L
        }
    }

    val split: SplitCalculator.Result get() = SplitCalculator.split(amountMinor, participants, method, numericInputs(), com.pocketzero.utils.Formatters.splitUnit(currency))

    /** The currency is set by the group, or by the payment this was split from; otherwise it's the user's choice. */
    val currencyLocked: Boolean get() = groupId != null || source != null

    val payers: List<Allocation>
        get() = singlePayer?.let { listOf(Allocation(it, amountMinor)) }
            ?: payerAmounts.mapNotNull { (id, t) -> Money.toMinor(t.ifEmpty { "0" })?.takeIf { it > 0 }?.let { Allocation(id, it) } }

    val payersValid: Boolean get() = payers.isNotEmpty() && payers.sumOf { it.amountMinor } == amountMinor

    /** Human hint for the split row, e.g. "Equally (5 people)". */
    val splitSummary: String
        get() = "${method.label} (${participants.size} ${if (participants.size == 1) "person" else "people"})"

    val canSave: Boolean get() = title.isNotBlank() && amountMinor > 0 && split.isValid && payersValid && participants.isNotEmpty()
}

@HiltViewModel
class ExpenseEditorViewModel @Inject constructor(
    private val app: Application,
    private val splits: SplitsRepository,
    private val transactions: TransactionRepository,
    private val settings: SettingsRepository,
) : AndroidViewModel(app) {
    private val _state = MutableStateFlow(EditorState())
    val state: StateFlow<EditorState> = _state.asStateFlow()
    private val zone = ZoneId.systemDefault()
    private var started = false
    lateinit var snapshot: SplitsSnapshot
        private set

    fun start(editId: String?, groupId: String?, friendId: String?, txId: String?) {
        if (started) return
        started = true
        viewModelScope.launch {
            val me = splits.ensureMe()
            snapshot = splits.snapshot.first { it.me != null }
            val currency = settings.current().currency
            if (editId != null) {
                val e = splits.expense(editId) ?: return@launch
                val people = peopleFor(e.groupId, (e.payers + e.shares).map { it.personId })
                _state.value = EditorState(
                    loaded = true, editingId = e.id, groupId = e.groupId, amountText = plain(e.amountMinor), title = e.title, categoryId = e.categoryId,
                    date = Instant.ofEpochMilli(e.occurredAt).atZone(zone).toLocalDate(), notes = e.notes.orEmpty(), receiptPath = e.receiptPath,
                    currency = e.currency, source = e.sourceTransactionId?.let { transactions.get(it) },
                    singlePayer = e.payers.singleOrNull()?.personId, payerAmounts = e.payers.associate { it.personId to plain(it.amountMinor) },
                    participants = e.shares.map { it.personId }, people = people, method = e.method,
                    inputs = e.shares.associate { a ->
                        a.personId to when (e.method) {
                            SplitMethod.EQUAL -> ""
                            SplitMethod.EXACT -> plain(a.amountMinor)
                            SplitMethod.PERCENT -> plain(a.input ?: 0)
                            SplitMethod.SHARES -> (a.input ?: 1).toString()
                        }
                    },
                )
                return@launch
            }
            val tx = txId?.let { transactions.get(it) }
            // A split payment keeps its currency, so only groups in that currency can hold it.
            val initialGroup = groupId?.takeIf { snapshot.groupsById[it]?.let { g -> tx == null || g.currency == tx.currency } == true }
            val people = peopleFor(initialGroup, listOfNotNull(me.id, friendId))
            _state.value = EditorState(
                loaded = true, groupId = initialGroup, currency = tx?.currency ?: initialGroup?.let { snapshot.groupsById[it]?.currency } ?: currency,
                amountText = tx?.let { plain(it.amountMinor) } ?: "", title = tx?.merchant ?: "",
                categoryId = tx?.categoryId?.takeIf { it != CategoryIds.TRANSFERS && it != CategoryIds.INCOME } ?: CategoryIds.OTHERS,
                date = tx?.let { Instant.ofEpochMilli(it.occurredAt).atZone(zone).toLocalDate() } ?: LocalDate.now(zone),
                source = tx, singlePayer = me.id, participants = people, people = people,
            )
        }
    }

    private fun plain(minor: Long) = Money.toDecimal(minor).stripTrailingZeros().toPlainString()

    private fun peopleFor(groupId: String?, extra: List<String>): List<String> {
        val base = groupId?.let { snapshot.activeMembers(it).map { p -> p.id } } ?: emptyList()
        val me = snapshot.me?.id
        return (listOfNotNull(me) + base + extra).distinct()
    }

    fun setAmount(t: String) = _state.update {
        val decimals = com.pocketzero.utils.Formatters.hasDecimals(it.currency)
        it.copy(amountText = t.filter { c -> c.isDigit() || (decimals && c == '.') }.take(12), error = null)
    }.also { refreshLinks() }

    /** Outside groups only, and not for a split payment (it keeps the payment's currency). */
    fun setCurrency(c: String) = _state.update { s ->
        if (s.currencyLocked) s else s.copy(
            currency = c,
            amountText = if (com.pocketzero.utils.Formatters.hasDecimals(c)) s.amountText else s.amountText.substringBefore('.'),
        )
    }.also { refreshLinks() }
    fun setTitle(t: String) = _state.update { it.copy(title = t.take(60), error = null) }
    fun setCategory(id: String) = _state.update { it.copy(categoryId = id) }
    fun setDate(d: LocalDate) = _state.update { it.copy(date = d) }.also { refreshLinks() }
    fun setNotes(n: String) = _state.update { it.copy(notes = n.take(300)) }

    fun setGroup(groupId: String?) = _state.update { s ->
        val people = peopleFor(groupId, if (groupId == null) s.participants else emptyList())
        val groupCurrency = groupId?.let { snapshot.groupsById[it]?.currency }
        s.copy(
            groupId = groupId, people = people, participants = people, singlePayer = s.singlePayer?.takeIf { it in people } ?: snapshot.me?.id, payerAmounts = emptyMap(),
            currency = s.source?.currency ?: groupCurrency ?: s.currency,
        )
    }

    /** Outside a group: add a friend to the people this expense can involve. */
    fun addFriend(id: String) = _state.update { s -> if (id in s.people) s else s.copy(people = s.people + id, participants = s.participants + id) }

    fun setSinglePayer(id: String) = _state.update { it.copy(singlePayer = id, payerAmounts = emptyMap()) }.also { refreshLinks() }
    /** Adds a friend from "Paid by": they join the expense and become the payer (or get a row to fill in when several paid). */
    fun addPayer(id: String) {
        addFriend(id)
        if (_state.value.singlePayer != null) setSinglePayer(id)
    }

    /** Back from "several people paid" to one payer: whoever was down for the most, else you. */
    fun useSinglePayer() {
        val s = _state.value
        setSinglePayer(s.payers.maxByOrNull { it.amountMinor }?.personId ?: snapshot.me?.id ?: s.people.first())
    }

    fun useMultiplePayers() = _state.update { s -> s.copy(singlePayer = null, payerAmounts = s.people.associateWith { id -> if (id == s.singlePayer) s.amountText else "" }) }
    fun setPayerAmount(id: String, t: String) = _state.update { it.copy(payerAmounts = it.payerAmounts + (id to t.filter { c -> c.isDigit() || c == '.' }.take(12))) }

    fun toggleParticipant(id: String) = _state.update { s ->
        val next = if (id in s.participants) s.participants - id else s.people.filter { it in s.participants || it == id }
        s.copy(participants = next)
    }

    fun setMethod(m: SplitMethod) = _state.update { s ->
        val defaults = when (m) {
            SplitMethod.EQUAL -> emptyMap()
            SplitMethod.SHARES -> s.participants.associateWith { "1" }
            SplitMethod.PERCENT -> SplitCalculator.byWeights(10_000, s.participants.associateWith { 1L }).associate { it.personId to plain(it.amountMinor) }
            SplitMethod.EXACT -> (SplitCalculator.split(s.amountMinor.coerceAtLeast(1), s.participants.ifEmpty { listOfNotNull(snapshot.me?.id) }, SplitMethod.EQUAL, unit = com.pocketzero.utils.Formatters.splitUnit(s.currency)).allocations ?: emptyList())
                .associate { it.personId to plain(it.amountMinor) }
        }
        s.copy(method = m, inputs = defaults)
    }

    fun setInput(id: String, t: String) = _state.update {
        val clean = if (it.method == SplitMethod.SHARES) t.filter(Char::isDigit).take(3) else t.filter { c -> c.isDigit() || c == '.' }.take(12)
        it.copy(inputs = it.inputs + (id to clean))
    }

    fun linkTo(tx: Transaction?) = _state.update { it.copy(source = tx, linkCandidates = if (tx != null) emptyList() else it.linkCandidates) }

    /** When you paid, offer to link a detected payment of the same amount so it isn't counted twice. */
    private fun refreshLinks() = viewModelScope.launch {
        val s = _state.value
        val me = snapshot.me?.id
        if (s.source != null || s.amountMinor <= 0 || s.payers.none { it.personId == me }) {
            _state.update { it.copy(linkCandidates = emptyList()) }
            return@launch
        }
        val at = s.date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        val candidates = transactions.paymentsNear(s.amountMinor, s.currency, at)
            .filter { it.type == TransactionType.EXPENSE && splits.expenseForTransaction(it.id) == null && it.id != s.source?.id }
        _state.update { it.copy(linkCandidates = candidates) }
    }

    fun attachReceipt(uri: Uri) = viewModelScope.launch {
        val path = withContext(Dispatchers.IO) {
            runCatching {
                val dir = File(app.filesDir, "receipts").apply { mkdirs() }
                val file = File(dir, "${UUID.randomUUID()}.jpg")
                app.contentResolver.openInputStream(uri)?.use { input -> file.outputStream().use { input.copyTo(it) } }
                file.absolutePath
            }.getOrNull()
        }
        if (path != null) _state.update { it.copy(receiptPath = path) }
    }

    fun removeReceipt() = _state.update { it.copy(receiptPath = null) }

    fun save() {
        val s = _state.value
        val split = s.split
        if (!s.canSave) {
            _state.update { it.copy(error = split.error?.message ?: if (!s.payersValid) "What people paid must add up to the total" else "Add a description and amount") }
            return
        }
        val at = if (s.source != null && Instant.ofEpochMilli(s.source.occurredAt).atZone(zone).toLocalDate() == s.date) s.source.occurredAt
        else s.date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        viewModelScope.launch {
            try {
                splits.saveExpense(
                    SplitExpense(
                        id = s.editingId ?: "", groupId = s.groupId, title = s.title, amountMinor = s.amountMinor, currency = s.currency,
                        categoryId = s.categoryId, occurredAt = at, method = s.method, payers = s.payers, shares = split.allocations!!,
                        notes = s.notes, receiptPath = s.receiptPath, sourceTransactionId = s.source?.id,
                    ),
                )
                _state.update { it.copy(saved = true) }
            } catch (e: SplitValidationException) {
                _state.update { it.copy(error = e.message) }
            }
        }
    }

}
