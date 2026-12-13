package com.pocketzero.presentation.splits

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pocketzero.data.preferences.SettingsRepository
import com.pocketzero.data.repositories.CategoryRepository
import com.pocketzero.data.repositories.SplitValidationException
import com.pocketzero.data.repositories.SplitsRepository
import com.pocketzero.data.repositories.SplitsSnapshot
import com.pocketzero.domain.models.Category
import com.pocketzero.domain.splits.GroupKind
import com.pocketzero.domain.splits.Person
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Shared state and actions for the Splits screens. Calculations live in the domain layer and [SplitsUi]. */
@HiltViewModel
class SplitsViewModel @Inject constructor(
    private val repo: SplitsRepository,
    settings: SettingsRepository,
    categories: CategoryRepository,
) : ViewModel() {
    val snapshot: StateFlow<SplitsSnapshot?> = repo.snapshot.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val currency: StateFlow<String> = settings.settings.map { it.currency }.stateIn(viewModelScope, SharingStarted.Eagerly, "INR")
    val categories: StateFlow<Map<String, Category>> = categories.categories.map { l -> l.associateBy { it.id } }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages

    init { viewModelScope.launch { repo.ensureMe() } }

    private fun act(success: String? = null, onDone: () -> Unit = {}, block: suspend () -> Unit) = viewModelScope.launch {
        try {
            block()
            success?.let { _messages.emit(it) }
            onDone()
        } catch (e: SplitValidationException) {
            _messages.emit(e.message ?: "Couldn't save")
        }
    }

    fun createGroup(name: String, kind: GroupKind, icon: String, description: String?, members: List<String>, groupCurrency: String, onCreated: (String) -> Unit) =
        viewModelScope.launch {
            try {
                onCreated(repo.createGroup(name, kind, icon, description, groupCurrency, members))
            } catch (e: SplitValidationException) {
                _messages.emit(e.message ?: "Couldn't create group")
            }
        }

    fun updateGroup(id: String, name: String, kind: GroupKind, icon: String, description: String?, simplify: Boolean, groupCurrency: String, onDone: () -> Unit) =
        act("Group updated", onDone) { repo.updateGroup(id, name, kind, icon, description, simplify, groupCurrency) }

    fun setArchived(id: String, archived: Boolean) = act(if (archived) "Group archived" else "Group restored") { repo.setArchived(id, archived) }
    fun deleteGroup(id: String, onDone: () -> Unit) = act("Group deleted", onDone) { repo.deleteGroup(id) }
    fun addMember(groupId: String, personId: String) = act { repo.addMember(groupId, personId) }
    fun removeMember(groupId: String, personId: String) = act("Member removed") { repo.removeMember(groupId, personId) }

    fun addPerson(name: String, phone: String?, email: String?, then: (Person) -> Unit = {}) = viewModelScope.launch {
        try { then(repo.addPerson(name, phone, email)) } catch (e: SplitValidationException) { _messages.emit(e.message ?: "Couldn't add") }
    }

    fun updatePerson(id: String, name: String, phone: String?, email: String?) = act("Saved") { repo.updatePerson(id, name, phone, email) }
    fun deleteExpense(id: String, onDone: () -> Unit) = act("Expense deleted", onDone) { repo.deleteExpense(id) }
    fun undoSettlement(id: String) = act("Payment undone") { repo.undoSettlement(id) }
}
