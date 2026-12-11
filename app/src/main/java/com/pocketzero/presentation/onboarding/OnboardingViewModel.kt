package com.pocketzero.presentation.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pocketzero.data.preferences.SettingsRepository
import com.pocketzero.domain.models.Money
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class OnboardingViewModel @Inject constructor(private val settings: SettingsRepository) : ViewModel() {
    private val _currency = MutableStateFlow("INR")
    val currency = _currency.asStateFlow()
    private val _balance = MutableStateFlow("")
    val balance = _balance.asStateFlow()

    fun setCurrency(c: String) { _currency.value = c }
    fun setBalance(t: String) { _balance.value = t.filter { it.isDigit() || it == '.' }.take(14) }

    fun finish(automationOn: Boolean) = viewModelScope.launch {
        settings.setCurrency(_currency.value)
        Money.toMinor(_balance.value)?.let { settings.setStartingBalance(it) }
        settings.setAutomationEnabled(automationOn)
        settings.setOnboardingComplete(true)
    }
}
