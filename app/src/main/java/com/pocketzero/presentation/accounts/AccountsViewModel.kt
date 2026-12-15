package com.pocketzero.presentation.accounts

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pocketzero.data.preferences.SettingsRepository
import com.pocketzero.data.repositories.AccountRepository
import com.pocketzero.data.repositories.CategoryRepository
import com.pocketzero.domain.accounts.Account
import com.pocketzero.domain.accounts.AccountActivities
import com.pocketzero.domain.accounts.AccountActivity
import com.pocketzero.domain.accounts.AccountKind
import com.pocketzero.domain.models.Category
import com.pocketzero.domain.models.Transaction
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

data class AccountRow(val account: Account, val entries: Int)

data class AccountsState(val loaded: Boolean = false, val rows: List<AccountRow> = emptyList(), val hidden: List<AccountRow> = emptyList())

@HiltViewModel
class AccountsViewModel @Inject constructor(private val repo: AccountRepository) : ViewModel() {
    val state: StateFlow<AccountsState> = combine(repo.observeAll(), repo.observeEntryCounts()) { accounts, counts ->
        val rows = accounts.map { AccountRow(it, counts[it.id] ?: 0) }
            .sortedWith(compareBy<AccountRow>({ it.account.kind.ordinal }, { -it.entries }))
        AccountsState(true, rows.filter { !it.account.hidden }, rows.filter { it.account.hidden })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AccountsState())
}

data class AccountDetailState(
    val loaded: Boolean = false,
    val account: Account? = null,
    val month: AccountActivity? = null,
    val entries: List<Transaction> = emptyList(),
    val categories: Map<String, Category> = emptyMap(),
)

@HiltViewModel
class AccountDetailViewModel @Inject constructor(
    handle: SavedStateHandle,
    private val repo: AccountRepository,
    categories: CategoryRepository,
    @Suppress("unused") settings: SettingsRepository,
) : ViewModel() {
    val id: String = checkNotNull(handle["id"])
    private val zone = ZoneId.systemDefault()

    val state: StateFlow<AccountDetailState> = combine(repo.observe(id), repo.observeEntries(id), categories.categories) { a, entries, cats ->
        val today = LocalDate.now(zone)
        AccountDetailState(
            loaded = true,
            account = a,
            month = a?.let { AccountActivities.of(it, entries, today.withDayOfMonth(1), today, zone) },
            entries = entries.take(100),
            categories = cats.associateBy { it.id },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AccountDetailState())

    fun rename(name: String) = viewModelScope.launch { repo.rename(id, name) }
    fun setKind(kind: AccountKind) = viewModelScope.launch { repo.setKind(id, kind) }
    fun setHidden(hidden: Boolean) = viewModelScope.launch { repo.setHidden(id, hidden) }
}
