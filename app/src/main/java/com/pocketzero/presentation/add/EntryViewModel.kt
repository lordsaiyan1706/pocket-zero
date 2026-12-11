package com.pocketzero.presentation.add

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pocketzero.data.preferences.SettingsRepository
import com.pocketzero.data.repositories.CategoryRepository
import com.pocketzero.data.repositories.ManualEntry
import com.pocketzero.data.repositories.TransactionEdit
import com.pocketzero.data.repositories.TransactionRepository
import com.pocketzero.domain.categorization.CategoryIds
import com.pocketzero.domain.models.Category
import com.pocketzero.domain.models.Money
import com.pocketzero.domain.models.PaymentMethod
import com.pocketzero.domain.models.TransactionType
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import javax.inject.Inject

data class EntryState(
    val editingId: String? = null,
    val amountText: String = "",
    val type: TransactionType = TransactionType.EXPENSE,
    val merchant: String = "",
    val categoryId: String = CategoryIds.OTHERS,
    val categoryChosenByUser: Boolean = false,
    val date: LocalDate = LocalDate.now(),
    val time: LocalTime = LocalTime.now().withSecond(0).withNano(0),
    val method: PaymentMethod = PaymentMethod.UPI,
    val notes: String = "",
    val currency: String = "INR",
    val suggestions: List<String> = emptyList(),
    val saved: Boolean = false,
    val error: String? = null,
) {
    val amountMinor: Long? get() = Money.toMinor(amountText.ifEmpty { "0" })?.takeIf { it > 0 }
    val canSave: Boolean get() = amountMinor != null
}

@HiltViewModel
class EntryViewModel @Inject constructor(
    private val transactions: TransactionRepository,
    private val settings: SettingsRepository,
    categories: CategoryRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(EntryState())
    val state: StateFlow<EntryState> = _state.asStateFlow()
    val categories: StateFlow<List<Category>> = categories.categories.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private var suggestJob: Job? = null
    private val zone = ZoneId.systemDefault()

    fun start(editId: String?) {
        viewModelScope.launch {
            val currency = settings.current().currency
            if (editId == null) {
                _state.value = EntryState(currency = currency)
                return@launch
            }
            val tx = transactions.get(editId) ?: return@launch
            val dt = Instant.ofEpochMilli(tx.occurredAt).atZone(zone)
            _state.value = EntryState(
                editingId = tx.id,
                amountText = Money.toDecimal(tx.amountMinor).stripTrailingZeros().toPlainString(),
                type = tx.type,
                merchant = tx.merchant.orEmpty(),
                categoryId = tx.categoryId,
                categoryChosenByUser = true,
                date = dt.toLocalDate(),
                time = dt.toLocalTime().withSecond(0).withNano(0),
                method = tx.paymentMethod,
                notes = tx.notes.orEmpty(),
                currency = tx.currency,
            )
        }
    }

    fun key(k: String) = _state.update { s ->
        val t = s.amountText
        val next = when (k) {
            "⌫" -> t.dropLast(1)
            "." -> if ('.' in t) t else if (t.isEmpty()) "0." else "$t."
            else -> {
                val decimals = t.substringAfter('.', "")
                when {
                    '.' in t && decimals.length >= 2 -> t
                    t.substringBefore('.').length >= 10 && '.' !in t -> t
                    t == "0" -> k
                    else -> t + k
                }
            }
        }
        s.copy(amountText = next, error = null)
    }

    fun setType(type: TransactionType) = _state.update { s ->
        val category = if (s.categoryChosenByUser) s.categoryId else when (type) {
            TransactionType.INCOME -> CategoryIds.INCOME
            TransactionType.TRANSFER -> CategoryIds.TRANSFERS
            else -> if (s.categoryId == CategoryIds.INCOME || s.categoryId == CategoryIds.TRANSFERS) CategoryIds.OTHERS else s.categoryId
        }
        s.copy(type = type, categoryId = category)
    }

    fun setMerchant(text: String) {
        _state.update { it.copy(merchant = text) }
        suggestJob?.cancel()
        suggestJob = viewModelScope.launch {
            delay(150)
            val suggestions = transactions.merchantSuggestions(text).filter { !it.equals(text, true) }
            val suggested = if (text.length >= 2) transactions.suggestCategory(text) else null
            _state.update { s ->
                s.copy(
                    suggestions = suggestions,
                    categoryId = if (!s.categoryChosenByUser && suggested != null && s.type == TransactionType.EXPENSE) suggested else s.categoryId,
                )
            }
        }
    }

    fun pickSuggestion(name: String) {
        setMerchant(name)
        _state.update { it.copy(suggestions = emptyList()) }
    }

    fun setCategory(id: String) = _state.update { it.copy(categoryId = id, categoryChosenByUser = true) }
    fun setDate(d: LocalDate) = _state.update { it.copy(date = d) }
    fun setTime(t: LocalTime) = _state.update { it.copy(time = t) }
    fun setMethod(m: PaymentMethod) = _state.update { it.copy(method = m) }
    fun setNotes(n: String) = _state.update { it.copy(notes = n.take(500)) }

    fun save() {
        val s = _state.value
        val amount = s.amountMinor ?: run { _state.update { it.copy(error = "Enter an amount") }; return }
        val at = LocalDateTime.of(s.date, s.time).atZone(zone).toInstant().toEpochMilli()
        viewModelScope.launch {
            if (s.editingId == null) {
                transactions.addManual(ManualEntry(amount, s.currency, s.type, s.merchant, s.categoryId, at, s.method, s.notes))
            } else {
                transactions.edit(s.editingId, TransactionEdit(amount, s.merchant, s.categoryId, s.type, at, s.method, s.notes))
            }
            _state.update { it.copy(saved = true) }
        }
    }
}
