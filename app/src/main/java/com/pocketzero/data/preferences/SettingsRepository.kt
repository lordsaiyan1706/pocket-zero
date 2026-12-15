package com.pocketzero.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.pocketzero.domain.models.ApprovalMode
import com.pocketzero.domain.models.EngineSettings
import com.pocketzero.domain.models.SelfIdentity
import com.pocketzero.domain.parsers.SourceRegistry
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

data class AppSettings(
    val onboardingComplete: Boolean = false,
    val automationEnabled: Boolean = true,
    val autoCategorize: Boolean = true,
    val approvalMode: ApprovalMode = ApprovalMode.BALANCED,
    val duplicateWindowMinutes: Int = 15,
    val currency: String = "INR",
    val monthlyBudgetMinor: Long? = null,
    /** When the user's "month" starts: calendar month, a fixed day, or the day the salary arrives. */
    val cycleMode: com.pocketzero.domain.insights.CycleMode = com.pocketzero.domain.insights.CycleMode.CALENDAR,
    /** Start day for FIXED_DAY cycles; also the fallback day for SALARY cycles before a salary is seen. */
    val cycleStartDay: Int = 1,
    /** Merchant key of the income that counts as salary (SALARY cycles). */
    val salarySource: String? = null,
    val startingBalanceMinor: Long? = null,
    val startingBalanceAt: Long? = null,
    val enabledSources: Set<String> = SourceRegistry.defaultEnabled,
    val customSources: Set<String> = emptySet(),
    val storeRawText: Boolean = true,
    val rawTextRetentionDays: Int = 30,
    val biometricLock: Boolean = false,
    val countCashAsSpending: Boolean = true,
    /** Count credit card bill payments as spending (card purchases are then left out). */
    val countCardBills: Boolean = false,
    /** Count SIPs and other investments as spending. Off by default: investing isn't consuming. */
    val countInvestments: Boolean = false,
    val selfNames: Set<String> = emptySet(),
    val selfVpas: Set<String> = emptySet(),
    val selfAccounts: Set<String> = emptySet(),
    /** Card bill payee rules added by the user. */
    val cardBillPayees: Set<String> = emptySet(),
    val developerMode: Boolean = false,
    /** Insights: purchases at or below this amount count as small purchases. */
    val smallPurchaseMinor: Long = 200_00,
    /** Recurring payments the user said aren't recurring ("merchantKey|currency"). */
    val dismissedRecurring: Set<String> = emptySet(),
    /** Category ids counted as essential spending; null means the defaults. */
    val essentialCategories: Set<String>? = null,
    /** Savings the user entered for the emergency-fund estimate; Pocket Zero never reads bank balances. */
    val savingsBalanceMinor: Long? = null,
    /** Insights: show the playful "spending personality" card. */
    val showPersonality: Boolean = true,
    /** Read new bank SMS as they arrive (needs RECEIVE_SMS). */
    val smsLive: Boolean = false,
    /** The SMS inbox has been scanned up to this date (epoch ms); the next scan starts after it. */
    val smsScannedUpTo: Long? = null,
    /** The Home card suggesting an SMS history scan was dismissed. */
    val smsPromptDismissed: Boolean = false,
    /** Developer option: show "Import bank statement" in Your data. */
    val statementImport: Boolean = false,
    /** The first-launch identity animation has played (it never plays again). */
    val bootAnimationSeen: Boolean = false,
) {
    fun engineSettings() = EngineSettings(
        approvalMode = approvalMode,
        duplicateWindowMinutes = duplicateWindowMinutes,
        autoCategorize = autoCategorize,
        storeOriginalText = storeRawText,
        selfIdentity = SelfIdentity(selfNames, selfVpas.map { it.lowercase() }.toSet(), selfAccounts, cardBillPayees),
        defaultCurrency = currency,
    )

    fun isSourceEnabled(packageName: String) = packageName in enabledSources
}

@Singleton
class SettingsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private object Keys {
        val onboarding = booleanPreferencesKey("onboarding_complete")
        val automation = booleanPreferencesKey("automation_enabled")
        val autoCategorize = booleanPreferencesKey("auto_categorize")
        val approval = stringPreferencesKey("approval_mode")
        val dupWindow = intPreferencesKey("duplicate_window_minutes")
        val currency = stringPreferencesKey("currency")
        val budget = longPreferencesKey("monthly_budget_minor")
        val cycleMode = stringPreferencesKey("cycle_mode")
        val cycleStartDay = intPreferencesKey("cycle_start_day")
        val salarySource = stringPreferencesKey("salary_source")
        val startingBalance = longPreferencesKey("starting_balance_minor")
        val startingBalanceAt = longPreferencesKey("starting_balance_at")
        val enabledSources = stringSetPreferencesKey("enabled_sources")
        val customSources = stringSetPreferencesKey("custom_sources")
        val storeRaw = booleanPreferencesKey("store_raw_text")
        val retention = intPreferencesKey("raw_text_retention_days")
        val biometric = booleanPreferencesKey("biometric_lock")
        val countCash = booleanPreferencesKey("count_cash_as_spending")
        val selfNames = stringSetPreferencesKey("self_names")
        val selfVpas = stringSetPreferencesKey("self_vpas")
        val selfAccounts = stringSetPreferencesKey("self_accounts")
        val cardBillPayees = stringSetPreferencesKey("card_bill_payees")
        val developer = booleanPreferencesKey("developer_mode")
        val statementImport = booleanPreferencesKey("statement_import")
        val smsLive = booleanPreferencesKey("sms_live")
        val smsScannedUpTo = longPreferencesKey("sms_scanned_up_to")
        val smsPromptDismissed = booleanPreferencesKey("sms_prompt_dismissed")
        val smallPurchase = longPreferencesKey("small_purchase_minor")
        val dismissedRecurring = stringSetPreferencesKey("dismissed_recurring")
        val essential = stringSetPreferencesKey("essential_categories")
        val savingsBalance = longPreferencesKey("savings_balance_minor")
        val showPersonality = booleanPreferencesKey("show_personality")
        val countCardBills = booleanPreferencesKey("count_card_bills")
        val countInvestments = booleanPreferencesKey("count_investments")
        val detectorVersion = intPreferencesKey("detector_rules_version")
        val enrichmentVersion = intPreferencesKey("enrichment_version")
        val bootSeen = booleanPreferencesKey("boot_animation_seen")
    }

    val settings: Flow<AppSettings> = context.dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { p ->
            val d = AppSettings()
            AppSettings(
                onboardingComplete = p[Keys.onboarding] ?: d.onboardingComplete,
                automationEnabled = p[Keys.automation] ?: d.automationEnabled,
                autoCategorize = p[Keys.autoCategorize] ?: d.autoCategorize,
                approvalMode = p[Keys.approval]?.let { v -> ApprovalMode.entries.firstOrNull { it.name == v } } ?: d.approvalMode,
                duplicateWindowMinutes = p[Keys.dupWindow] ?: d.duplicateWindowMinutes,
                currency = p[Keys.currency] ?: d.currency,
                monthlyBudgetMinor = p[Keys.budget],
                cycleMode = p[Keys.cycleMode]?.let { v -> com.pocketzero.domain.insights.CycleMode.entries.firstOrNull { it.name == v } } ?: d.cycleMode,
                cycleStartDay = p[Keys.cycleStartDay] ?: d.cycleStartDay,
                salarySource = p[Keys.salarySource],
                startingBalanceMinor = p[Keys.startingBalance],
                startingBalanceAt = p[Keys.startingBalanceAt],
                enabledSources = p[Keys.enabledSources] ?: d.enabledSources,
                customSources = p[Keys.customSources] ?: d.customSources,
                storeRawText = p[Keys.storeRaw] ?: d.storeRawText,
                rawTextRetentionDays = p[Keys.retention] ?: d.rawTextRetentionDays,
                biometricLock = p[Keys.biometric] ?: d.biometricLock,
                countCashAsSpending = p[Keys.countCash] ?: d.countCashAsSpending,
                selfNames = p[Keys.selfNames] ?: d.selfNames,
                selfVpas = p[Keys.selfVpas] ?: d.selfVpas,
                selfAccounts = p[Keys.selfAccounts] ?: d.selfAccounts,
                cardBillPayees = p[Keys.cardBillPayees] ?: d.cardBillPayees,
                developerMode = p[Keys.developer] ?: d.developerMode,
                statementImport = p[Keys.statementImport] ?: d.statementImport,
                smsLive = p[Keys.smsLive] ?: d.smsLive,
                smsScannedUpTo = p[Keys.smsScannedUpTo],
                smsPromptDismissed = p[Keys.smsPromptDismissed] ?: d.smsPromptDismissed,
                smallPurchaseMinor = p[Keys.smallPurchase] ?: d.smallPurchaseMinor,
                dismissedRecurring = p[Keys.dismissedRecurring] ?: d.dismissedRecurring,
                essentialCategories = p[Keys.essential],
                savingsBalanceMinor = p[Keys.savingsBalance],
                showPersonality = p[Keys.showPersonality] ?: d.showPersonality,
                countCardBills = p[Keys.countCardBills] ?: d.countCardBills,
                countInvestments = p[Keys.countInvestments] ?: d.countInvestments,
                bootAnimationSeen = p[Keys.bootSeen] ?: d.bootAnimationSeen,
            )
        }

    suspend fun current(): AppSettings = settings.first()

    private suspend fun edit(block: (MutablePreferences) -> Unit) {
        context.dataStore.edit { block(it) }
    }

    suspend fun setOnboardingComplete(v: Boolean) = edit { it[Keys.onboarding] = v }
    suspend fun setAutomationEnabled(v: Boolean) = edit { it[Keys.automation] = v }
    suspend fun setAutoCategorize(v: Boolean) = edit { it[Keys.autoCategorize] = v }
    suspend fun setApprovalMode(v: ApprovalMode) = edit { it[Keys.approval] = v.name }
    suspend fun setDuplicateWindow(minutes: Int) = edit { it[Keys.dupWindow] = minutes.coerceIn(2, 180) }
    suspend fun setCurrency(code: String) = edit { it[Keys.currency] = code }
    /** Sets how cycles start. [salarySource] is kept only for SALARY mode. */
    suspend fun setCycle(mode: com.pocketzero.domain.insights.CycleMode, startDay: Int, salarySource: String? = null) = edit {
        it[Keys.cycleMode] = mode.name
        it[Keys.cycleStartDay] = startDay.coerceIn(1, 31)
        if (mode == com.pocketzero.domain.insights.CycleMode.SALARY && salarySource != null) it[Keys.salarySource] = salarySource else it.remove(Keys.salarySource)
    }

    suspend fun setMonthlyBudget(minor: Long?) = edit { if (minor == null || minor <= 0) it.remove(Keys.budget) else it[Keys.budget] = minor }
    suspend fun setStartingBalance(minor: Long?, at: Long = System.currentTimeMillis()) = edit {
        if (minor == null) {
            it.remove(Keys.startingBalance); it.remove(Keys.startingBalanceAt)
        } else {
            it[Keys.startingBalance] = minor; it[Keys.startingBalanceAt] = at
        }
    }
    suspend fun setSourceEnabled(pkg: String, enabled: Boolean) = edit {
        val current = it[Keys.enabledSources] ?: SourceRegistry.defaultEnabled
        it[Keys.enabledSources] = if (enabled) current + pkg else current - pkg
    }
    suspend fun addCustomSource(pkg: String) = edit {
        it[Keys.customSources] = (it[Keys.customSources] ?: emptySet()) + pkg
        it[Keys.enabledSources] = (it[Keys.enabledSources] ?: SourceRegistry.defaultEnabled) + pkg
    }
    suspend fun removeCustomSource(pkg: String) = edit {
        it[Keys.customSources] = (it[Keys.customSources] ?: emptySet()) - pkg
        it[Keys.enabledSources] = (it[Keys.enabledSources] ?: SourceRegistry.defaultEnabled) - pkg
    }
    suspend fun setStoreRawText(v: Boolean) = edit { it[Keys.storeRaw] = v }
    suspend fun setRetentionDays(days: Int) = edit { it[Keys.retention] = days.coerceIn(1, 365) }
    suspend fun setBiometricLock(v: Boolean) = edit { it[Keys.biometric] = v }
    suspend fun setCountCash(v: Boolean) = edit { it[Keys.countCash] = v }
    suspend fun setSelfIdentity(names: Set<String>, vpas: Set<String>, accounts: Set<String>) = edit {
        it[Keys.selfNames] = names.map { n -> n.trim() }.filter { n -> n.isNotEmpty() }.toSet()
        it[Keys.selfVpas] = vpas.map { v -> v.trim().lowercase() }.filter { v -> v.isNotEmpty() }.toSet()
        it[Keys.selfAccounts] = accounts.map { a -> a.filter(Char::isDigit).takeLast(4) }.filter { a -> a.length >= 3 }.toSet()
    }
    suspend fun addCardBillPayee(rule: String) = edit { it[Keys.cardBillPayees] = (it[Keys.cardBillPayees] ?: emptySet()) + rule }
    suspend fun removeCardBillPayee(rule: String) = edit { it[Keys.cardBillPayees] = (it[Keys.cardBillPayees] ?: emptySet()) - rule }
    suspend fun setDeveloperMode(v: Boolean) = edit { it[Keys.developer] = v }
    suspend fun setStatementImport(v: Boolean) = edit { it[Keys.statementImport] = v }
    suspend fun setSmsLive(v: Boolean) = edit { it[Keys.smsLive] = v }
    suspend fun setSmsScannedUpTo(v: Long) = edit { it[Keys.smsScannedUpTo] = maxOf(v, it[Keys.smsScannedUpTo] ?: 0L) }
    suspend fun setSmsPromptDismissed(v: Boolean) = edit { it[Keys.smsPromptDismissed] = v }
    suspend fun setSmallPurchaseMinor(v: Long) = edit { it[Keys.smallPurchase] = v }
    suspend fun dismissRecurring(key: String) = edit { it[Keys.dismissedRecurring] = (it[Keys.dismissedRecurring] ?: emptySet()) + key }
    suspend fun restoreDismissedRecurring() = edit { it.remove(Keys.dismissedRecurring) }
    suspend fun setEssentialCategories(ids: Set<String>) = edit { it[Keys.essential] = ids }
    suspend fun setCountCardBills(v: Boolean) = edit { it[Keys.countCardBills] = v }
    suspend fun setCountInvestments(v: Boolean) = edit { it[Keys.countInvestments] = v }
    suspend fun setShowPersonality(v: Boolean) = edit { it[Keys.showPersonality] = v }
    suspend fun setSavingsBalance(minor: Long?) = edit { if (minor == null || minor < 0) it.remove(Keys.savingsBalance) else it[Keys.savingsBalance] = minor }
    suspend fun setBootAnimationSeen() = edit { it[Keys.bootSeen] = true }

    suspend fun detectorRulesVersion(): Int = context.dataStore.data.first()[Keys.detectorVersion] ?: 1
    suspend fun setDetectorRulesVersion(v: Int) = edit { it[Keys.detectorVersion] = v }
    suspend fun enrichmentVersion(): Int = context.dataStore.data.first()[Keys.enrichmentVersion] ?: 0
    suspend fun setEnrichmentVersion(v: Int) = edit { it[Keys.enrichmentVersion] = v }

    suspend fun clear() = context.dataStore.edit { it.clear() }
}

/** The one place settings become accounting rules: every screen builds its totals from this. */
fun AppSettings.spendingRules() = com.pocketzero.domain.insights.SpendingRules(currency, countCashAsSpending, countCardBills, countInvestments)
