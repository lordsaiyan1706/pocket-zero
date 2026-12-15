package com.pocketzero.presentation.settings

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pocketzero.data.preferences.SettingsRepository
import com.pocketzero.sms.SmsScanner
import com.pocketzero.sms.SmsScanner.Kind
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class SmsStage { INTRO, SCANNING, REVIEW, IMPORTING, DONE }

data class SmsUiState(
    val stage: SmsStage = SmsStage.INTRO,
    /** How far back a first scan reads; null = the whole inbox. */
    val months: Int? = 6,
    val canRead: Boolean = false,
    val canReceive: Boolean = false,
    val permissionDenied: Boolean = false,
    val progress: SmsScanner.Progress? = null,
    val result: SmsScanner.ScanResult? = null,
    /** SMS ids chosen for import. */
    val selected: Set<Long> = emptySet(),
    val importProgress: Pair<Int, Int>? = null,
    val imported: SmsScanner.ImportResult? = null,
    /** True when the next scan should read from an earlier period rather than continue from the last scan. */
    val rescan: Boolean = false,
) {
    fun count(kind: Kind) = result?.found?.count { it.kind == kind } ?: 0
}

@HiltViewModel
class SmsViewModel @Inject constructor(
    private val app: Application,
    private val scanner: SmsScanner,
    private val settings: SettingsRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(SmsUiState())
    val state: StateFlow<SmsUiState> = _state.asStateFlow()
    val appSettings = settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    private var job: Job? = null

    init { refreshPermissions() }

    fun refreshPermissions() = _state.update {
        it.copy(canRead = granted(Manifest.permission.READ_SMS), canReceive = granted(Manifest.permission.RECEIVE_SMS))
    }

    private fun granted(p: String) = ContextCompat.checkSelfPermission(app, p) == PackageManager.PERMISSION_GRANTED

    fun setMonths(m: Int?) = _state.update { it.copy(months = m, rescan = true) }

    /** After the permission dialog. Starts the scan when reading is allowed. */
    fun onPermissionResult(wantLive: Boolean) {
        refreshPermissions()
        val s = _state.value
        viewModelScope.launch { if (wantLive && s.canReceive) settings.setSmsLive(true) }
        if (s.canRead) scan() else _state.update { it.copy(permissionDenied = true) }
    }

    fun setLive(on: Boolean) = viewModelScope.launch { settings.setSmsLive(on && _state.value.canReceive) }

    fun scan() {
        job?.cancel()
        job = viewModelScope.launch {
            val st = _state.value
            val upTo = settings.current().smsScannedUpTo
            val after = if (upTo != null && !st.rescan) upTo
            else st.months?.let { System.currentTimeMillis() - it * 31L * 24 * 60 * 60 * 1000 } ?: 0L
            _state.update { it.copy(stage = SmsStage.SCANNING, progress = null, result = null, permissionDenied = false) }
            val result = scanner.scan(after) { p -> _state.update { it.copy(progress = p) } }
            _state.update {
                it.copy(
                    stage = SmsStage.REVIEW, result = result,
                    selected = result.found.filter { f -> f.kind == Kind.NEW || f.kind == Kind.LOW_CONFIDENCE }.map { f -> f.sms.id }.toSet(),
                )
            }
        }
    }

    fun cancel() { job?.cancel(); _state.update { it.copy(stage = SmsStage.INTRO, progress = null) } }

    fun toggle(id: Long) = _state.update { s ->
        val f = s.result?.found?.firstOrNull { it.sms.id == id } ?: return@update s
        if (f.kind == Kind.ALREADY_RECORDED) s else s.copy(selected = if (id in s.selected) s.selected - id else s.selected + id)
    }

    fun import() {
        val s = _state.value
        val result = s.result ?: return
        job = viewModelScope.launch {
            val chosen = result.found.filter { it.sms.id in s.selected && it.kind != Kind.ALREADY_RECORDED }
            _state.update { it.copy(stage = SmsStage.IMPORTING, importProgress = 0 to chosen.size) }
            val done = scanner.import(chosen, result.latestDate) { i, n -> _state.update { it.copy(importProgress = i to n) } }
            _state.update { it.copy(stage = SmsStage.DONE, imported = done, rescan = false) }
        }
    }

    fun reset() = _state.update { SmsUiState(months = it.months, canRead = it.canRead, canReceive = it.canReceive) }
}
