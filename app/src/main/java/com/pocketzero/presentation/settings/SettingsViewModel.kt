package com.pocketzero.presentation.settings

import android.app.Application
import android.net.Uri
import androidx.biometric.BiometricManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pocketzero.data.backup.BackupCrypto
import com.pocketzero.data.backup.BackupManager
import com.pocketzero.data.preferences.AppSettings
import com.pocketzero.data.preferences.SettingsRepository
import com.pocketzero.data.repositories.CategoryRepository
import com.pocketzero.data.repositories.DataMaintenance
import com.pocketzero.domain.models.ApprovalMode
import com.pocketzero.domain.models.Category
import com.pocketzero.domain.models.MerchantRule
import com.pocketzero.notification.NotificationAccess
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val app: Application,
    private val repo: SettingsRepository,
    private val backup: BackupManager,
    private val maintenance: DataMaintenance,
    categoryRepo: CategoryRepository,
    private val transactions: com.pocketzero.data.repositories.TransactionRepository,
    pending: com.pocketzero.data.repositories.PendingRepository,
) : AndroidViewModel(app) {
    val openPending: StateFlow<Int> = pending.observeOpenCount().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val unmatchedRefunds: StateFlow<Int> = transactions.observeUnmatchedRefunds().map { it.size }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    /** Larger recent payees, as quick picks for a card bill rule: name and total over the last 90 days. */
    val cardBillSuggestions: StateFlow<List<Pair<String, Long>>> = transactions
        .observeSince(System.currentTimeMillis() - 90L * 24 * 60 * 60 * 1000)
        .map { txs ->
            txs.filter { it.type == com.pocketzero.domain.models.TransactionType.EXPENSE && it.amountMinor >= 2_000_00 && it.merchant != null }
                .groupBy { it.merchant!! }
                .map { (name, list) -> name to list.sumOf { it.amountMinor } }
                .sortedByDescending { it.second }
                .take(8)
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Adds a card bill rule and converts matching past payments; reports how many changed. */
    fun addCardBillRule(text: String, onDone: (String) -> Unit) = launch {
        val rule = com.pocketzero.domain.classification.CardBillRules.clean(text)
        if (rule == null) { onDone("Enter at least 3 letters or digits."); return@launch }
        if (settings.value.cardBillPayees.any { it.equals(rule, ignoreCase = true) }) { onDone("That rule already exists."); return@launch }
        repo.addCardBillPayee(rule)
        val n = transactions.applyCardBillRule(rule)
        onDone(if (n == 0) "Added. No past payments matched; future ones will." else "Added. $n past ${if (n == 1) "payment is" else "payments are"} now card bills.")
    }

    /** How many past card bills only this rule explains (they could be changed back when it's removed). */
    fun cardBillRuleImpact(rule: String, onResult: (List<String>) -> Unit) = launch {
        onResult(transactions.cardBillsOnlyFrom(rule, settings.value.cardBillPayees - rule).map { it.id })
    }

    fun removeCardBillRule(rule: String, revertIds: List<String>) = launch {
        repo.removeCardBillPayee(rule)
        if (revertIds.isNotEmpty()) transactions.revertCardBills(revertIds)
    }
    /** Income payers from the last six months: choices for "my salary". */
    val incomeSources: StateFlow<List<com.pocketzero.domain.insights.Cycles.IncomeSource>> = transactions
        .observeSince(java.time.YearMonth.now().minusMonths(6).atDay(1).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli())
        .map { com.pocketzero.domain.insights.Cycles.incomeSources(it, java.time.ZoneId.systemDefault()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun setCountCardBills(v: Boolean) = launch { repo.setCountCardBills(v) }
    fun setCycle(mode: com.pocketzero.domain.insights.CycleMode, day: Int, salarySource: String? = null) = launch { repo.setCycle(mode, day, salarySource) }
    val settings: StateFlow<AppSettings> = repo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())
    val rules: StateFlow<List<MerchantRule>> = categoryRepo.userRules.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val categories: StateFlow<List<Category>> = categoryRepo.categories.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    private val categoryRepository = categoryRepo

    private val _access = MutableStateFlow(NotificationAccess.isGranted(app))
    val access: StateFlow<Boolean> = _access.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private var versionTaps = 0

    fun refresh() { _access.value = NotificationAccess.isGranted(app) }
    fun consumeMessage() { _message.value = null }

    val biometricAvailable: Boolean
        get() = BiometricManager.from(app).canAuthenticate(
            BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL,
        ) == BiometricManager.BIOMETRIC_SUCCESS

    fun setAutomation(v: Boolean) = launch { repo.setAutomationEnabled(v) }
    fun setAutoCategorize(v: Boolean) = launch { repo.setAutoCategorize(v) }
    fun setApprovalMode(v: ApprovalMode) = launch { repo.setApprovalMode(v) }
    fun setDuplicateWindow(v: Int) = launch { repo.setDuplicateWindow(v) }
    fun setCurrency(v: String) = launch { repo.setCurrency(v) }
    fun setBudget(minor: Long?) = launch { repo.setMonthlyBudget(minor) }
    fun setStartingBalance(minor: Long?) = launch { repo.setStartingBalance(minor) }
    fun setCountCash(v: Boolean) = launch { repo.setCountCash(v) }
    fun setCountInvestments(v: Boolean) = launch { repo.setCountInvestments(v) }
    fun setBiometric(v: Boolean) = launch { repo.setBiometricLock(v) }
    fun setSelfIdentity(names: Set<String>, vpas: Set<String>, accounts: Set<String>) = launch { repo.setSelfIdentity(names, vpas, accounts) }
    fun deleteRule(id: String) = launch { categoryRepository.deleteRule(id) }

    fun setStoreRaw(v: Boolean) = launch {
        repo.setStoreRawText(v)
        if (!v) maintenance.clearRawTextNow()
    }

    fun setRetention(days: Int) = launch {
        repo.setRetentionDays(days)
        maintenance.applyRetention()
    }

    fun tapVersion() {
        if (settings.value.developerMode) return
        versionTaps++
        if (versionTaps >= 7) launch {
            repo.setDeveloperMode(true)
            _message.value = "Developer tools enabled"
        }
    }

    fun disableDeveloper() = launch { repo.setDeveloperMode(false) }

    fun setStatementImport(v: Boolean) = launch { repo.setStatementImport(v) }

    fun export(uri: Uri, password: String?, csv: Boolean) = launch {
        runCatching {
            val bytes = if (csv) backup.exportCsv() else backup.exportJson(password?.takeIf { it.isNotEmpty() }?.toCharArray())
            withContext(Dispatchers.IO) { app.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) } ?: error("Cannot write file") }
        }.onSuccess { _message.value = if (csv) "CSV exported" else if (password.isNullOrEmpty()) "Backup exported" else "Encrypted backup exported" }
            .onFailure { _message.value = "Export failed" }
    }

    /** Returns true when the file is encrypted and a password is needed. */
    suspend fun inspectImport(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            app.contentResolver.openInputStream(uri)?.use { input ->
                // InputStream.readNBytes needs API 33; read the header manually.
                val header = ByteArray(16)
                var read = 0
                while (read < header.size) {
                    val n = input.read(header, read, header.size - read)
                    if (n < 0) break
                    read += n
                }
                BackupCrypto.isEncrypted(header.copyOf(read))
            } ?: false
        }.getOrDefault(false)
    }

    fun import(uri: Uri, password: String?) = launch {
        runCatching {
            val bytes = withContext(Dispatchers.IO) { app.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("Cannot read file") }
            backup.import(bytes, password?.toCharArray())
        }.onSuccess { _message.value = "Restored ${it.transactions} transactions" }
            .onFailure { e ->
                _message.value = when (e) {
                    is BackupCrypto.WrongPasswordException -> "Wrong password"
                    is IllegalArgumentException -> e.message ?: "Not a Pocket Zero backup"
                    else -> "Import failed"
                }
            }
    }

    fun deleteEverything(onDone: () -> Unit) = launch {
        maintenance.deleteEverything()
        onDone()
    }

    private fun launch(block: suspend () -> Unit) = viewModelScope.launch { block() }
}
