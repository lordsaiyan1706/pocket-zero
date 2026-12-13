package com.pocketzero.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pocketzero.data.preferences.AppSettings
import com.pocketzero.data.preferences.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class MainViewModel @Inject constructor(private val settingsRepo: SettingsRepository) : ViewModel() {
    /** Null until DataStore has been read, so the wrong first screen is never flashed. */
    val settings: StateFlow<AppSettings?> = settingsRepo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun markBootSeen() = viewModelScope.launch { settingsRepo.setBootAnimationSeen() }

    private val _unlocked = MutableStateFlow(false)
    val unlocked: StateFlow<Boolean> = _unlocked.asStateFlow()
    private var backgroundedAt: Long? = null

    fun onUnlocked() { _unlocked.value = true }

    fun onBackground(now: Long = System.currentTimeMillis()) { backgroundedAt = now }

    /** Re-lock after 30 seconds in the background. */
    fun onForeground(now: Long = System.currentTimeMillis()) {
        val since = backgroundedAt ?: return
        if (now - since > RELOCK_AFTER_MS) _unlocked.value = false
        backgroundedAt = null
    }

    companion object { const val RELOCK_AFTER_MS = 30_000L }
}
