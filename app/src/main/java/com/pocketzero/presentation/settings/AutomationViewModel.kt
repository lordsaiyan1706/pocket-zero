package com.pocketzero.presentation.settings

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pocketzero.data.database.PocketZeroDatabase
import com.pocketzero.data.database.toDomain
import com.pocketzero.data.preferences.AppSettings
import com.pocketzero.data.preferences.SettingsRepository
import com.pocketzero.data.repositories.DuplicateLogItem
import com.pocketzero.data.repositories.DuplicateRepository
import com.pocketzero.data.repositories.TransactionRepository
import com.pocketzero.domain.engine.ProcessingResult
import com.pocketzero.domain.models.NotificationEvent
import com.pocketzero.domain.models.RawNotification
import com.pocketzero.domain.parsers.SourceRegistry
import com.pocketzero.notification.AutomationState
import com.pocketzero.notification.NotificationAccess
import com.pocketzero.notification.TestOutcome
import com.pocketzero.notification.processors.NotificationIngestor
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SourceItem(val packageName: String, val name: String, val typeLabel: String, val enabled: Boolean, val captured: Int, val custom: Boolean)

@HiltViewModel
class AutomationViewModel @Inject constructor(
    private val app: Application,
    private val settingsRepo: SettingsRepository,
    private val state: AutomationState,
    private val ingestor: NotificationIngestor,
    db: PocketZeroDatabase,
    transactions: TransactionRepository,
    duplicates: DuplicateRepository,
) : AndroidViewModel(app) {
    private val dupRepo = duplicates
    val settings: StateFlow<AppSettings> = settingsRepo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())
    val connected = state.listenerConnected
    val awaitingTest = state.awaitingTest
    val testOutcome: StateFlow<TestOutcome?> = state.testOutcome

    private val _access = MutableStateFlow(NotificationAccess.isGranted(app))
    val access: StateFlow<Boolean> = _access.asStateFlow()
    private val _battery = MutableStateFlow(NotificationAccess.isIgnoringBatteryOptimizations(app))
    val batteryUnrestricted: StateFlow<Boolean> = _battery.asStateFlow()
    private val _canNotify = MutableStateFlow(NotificationAccess.canPostNotifications(app))
    val canNotify: StateFlow<Boolean> = _canNotify.asStateFlow()

    val recentEvents: StateFlow<List<NotificationEvent>> = db.notificationEventDao().observeRecent(30)
        .map { l -> l.map { it.toDomain() } }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val duplicateLog: StateFlow<List<DuplicateLogItem>> = duplicates.observeLog().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val sources: StateFlow<List<SourceItem>> = kotlinx.coroutines.flow.combine(settingsRepo.settings, transactions.observeSourceCounts()) { s, counts ->
        val byPkg = counts.associate { it.sourcePackage to it.count }
        val known = SourceRegistry.known.map {
            SourceItem(it.packageName, it.displayName, it.type.label, s.isSourceEnabled(it.packageName), byPkg[it.packageName] ?: 0, false)
        }
        val custom = s.customSources.map { pkg -> SourceItem(pkg, appLabel(pkg), "Added by you", s.isSourceEnabled(pkg), byPkg[pkg] ?: 0, true) }
        known + custom
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun refresh() {
        _access.value = NotificationAccess.isGranted(app)
        _battery.value = NotificationAccess.isIgnoringBatteryOptimizations(app)
        _canNotify.value = NotificationAccess.canPostNotifications(app)
        NotificationAccess.requestRebind(app)
    }

    fun setAutomation(v: Boolean) = viewModelScope.launch { settingsRepo.setAutomationEnabled(v) }
    fun setSource(pkg: String, enabled: Boolean) = viewModelScope.launch { settingsRepo.setSourceEnabled(pkg, enabled) }
    fun addCustomSource(pkg: String) = viewModelScope.launch { if (pkg.isNotBlank()) settingsRepo.addCustomSource(pkg.trim()) }
    fun removeCustomSource(pkg: String) = viewModelScope.launch { settingsRepo.removeCustomSource(pkg) }

    fun confirmDuplicate(id: String) = viewModelScope.launch { dupRepo.confirmDuplicate(id) }
    fun keepBoth(id: String) = viewModelScope.launch { dupRepo.keepBoth(id) }
    fun confirmTransfer(id: String) = viewModelScope.launch { dupRepo.confirmSelfTransfer(id) }

    /** Installed apps the user could add as a source (launcher apps only, no QUERY_ALL_PACKAGES needed). */
    fun installedCandidates(): List<Pair<String, String>> {
        val pm = app.packageManager
        val intent = android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_LAUNCHER)
        val existing = sources.value.map { it.packageName }.toSet()
        return runCatching {
            pm.queryIntentActivities(intent, 0).map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
                .distinctBy { it.first }
                .filter { it.first !in existing && it.first != app.packageName }
                .sortedBy { it.second.lowercase() }
        }.getOrDefault(emptyList())
    }

    private fun appLabel(pkg: String): String = runCatching {
        app.packageManager.getApplicationLabel(app.packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    fun runTest() {
        if (!_access.value) return
        state.startTest()
        val ok = NotificationAccess.postTestNotification(app, "Payment of Rs. 450.00 successful to Starbucks via UPI. UPI Ref 412345678901")
        if (!ok) {
            state.cancelTest()
            return
        }
        viewModelScope.launch {
            delay(8_000)
            if (state.awaitingTest.value) state.finishTest(System.currentTimeMillis(), null)
        }
    }

    // ---- Developer simulator ----
    private val _simResult = MutableStateFlow<ProcessingResult?>(null)
    val simResult: StateFlow<ProcessingResult?> = _simResult.asStateFlow()

    fun simulate(pkg: String, title: String, text: String, persist: Boolean) = viewModelScope.launch {
        val n = RawNotification(packageName = pkg, title = title.ifBlank { null }, text = text, postedAt = System.currentTimeMillis(), key = "sim|" + System.nanoTime())
        _simResult.value = ingestor.simulate(n, persist)
    }
}
