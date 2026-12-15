package com.pocketzero.presentation.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pocketzero.BuildConfig
import com.pocketzero.domain.models.ApprovalMode
import com.pocketzero.domain.models.Money
import com.pocketzero.notification.NotificationAccess
import com.pocketzero.presentation.components.ScreenHeader
import com.pocketzero.presentation.components.SectionLabel
import com.pocketzero.presentation.components.SettingRow
import com.pocketzero.presentation.components.SettingsPanel
import com.pocketzero.presentation.components.ThinDivider
import com.pocketzero.presentation.components.ToggleRow
import com.pocketzero.presentation.theme.Pz
import com.pocketzero.presentation.theme.Spacing
import com.pocketzero.utils.Formatters
import com.pocketzero.domain.insights.CycleMode
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter

enum class SettingsDestination { AUTOMATION, SOURCES, DUPLICATES, IDENTITY, PRIVACY, SIMULATOR, STATEMENT_IMPORT, CARD_BILLS, SMS, ACCOUNTS, REFUNDS, PENDING }

fun approvalLabel(m: ApprovalMode) = when (m) {
    ApprovalMode.STRICT -> "Careful"
    ApprovalMode.BALANCED -> "Balanced"
    ApprovalMode.RELAXED -> "Hands-off"
}

@Composable
fun SettingsScreen(viewModel: SettingsViewModel, onNavigate: (SettingsDestination) -> Unit, onDataDeleted: () -> Unit, onMessage: (String) -> Unit) {
    val s by viewModel.settings.collectAsStateWithLifecycle()
    val incomeSources by viewModel.incomeSources.collectAsStateWithLifecycle()
    val access by viewModel.access.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val unmatchedRefunds by viewModel.unmatchedRefunds.collectAsStateWithLifecycle()
    val openPending by viewModel.openPending.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(Unit) { viewModel.refresh(); onPauseOrDispose { } }
    LaunchedEffect(message) { message?.let { onMessage(it); viewModel.consumeMessage() } }

    var dialog by remember { mutableStateOf<String?>(null) }
    var exportPassword by remember { mutableStateOf("") }
    var importUri by remember { mutableStateOf<Uri?>(null) }
    var importPassword by remember { mutableStateOf("") }

    val stamp = LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE)
    val exportJson = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) viewModel.export(uri, exportPassword, csv = false)
        exportPassword = ""
    }
    val exportCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) viewModel.export(uri, null, csv = true)
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            if (viewModel.inspectImport(uri)) { importUri = uri; dialog = "import_password" } else viewModel.import(uri, null)
        }
    }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Settings")
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            SettingsPanel("Automation") {
                SettingRow(
                    "Notification access", icon = "bell",
                    subtitle = if (access) "Granted. Pocket Zero can read payment notifications." else "Off. Automatic capture can't work.",
                    value = if (access) "ON" else "OFF",
                    onClick = { runCatching { context.startActivity(NotificationAccess.settingsIntent(context)) }.onFailure { context.startActivity(NotificationAccess.fallbackSettingsIntent()) } },
                )
                ToggleRow("Automatic capture", s.automationEnabled, viewModel::setAutomation, subtitle = "Record payments from notifications", icon = "spark", enabled = access)
                SettingRow("Status and test", icon = "flask", subtitle = "Check detection works end to end", onClick = { onNavigate(SettingsDestination.AUTOMATION) })
                SettingRow("Notification sources", icon = "activity", value = "${s.enabledSources.size}", onClick = { onNavigate(SettingsDestination.SOURCES) })
                SettingRow(
                    "Bank SMS", icon = "sms",
                    subtitle = s.smsScannedUpTo?.let { "Scanned up to ${Formatters.fullDate(it)}" } ?: "Build your history from past SMS",
                    value = if (s.smsLive) "ON" else "OFF",
                    onClick = { onNavigate(SettingsDestination.SMS) },
                )
                SettingRow(
                    "Refunds to match", icon = "arrow_in",
                    subtitle = "Link refunds to the purchases they return",
                    value = if (unmatchedRefunds > 0) "$unmatchedRefunds" else null,
                    onClick = { onNavigate(SettingsDestination.REFUNDS) },
                )
                SettingRow(
                    "Pending payments", icon = "history",
                    subtitle = "Pending or scheduled, not yet confirmed",
                    value = if (openPending > 0) "$openPending" else null,
                    onClick = { onNavigate(SettingsDestination.PENDING) },
                )
                SettingRow("Duplicate detection", icon = "link", subtitle = "History and items to review", onClick = { onNavigate(SettingsDestination.DUPLICATES) })
            }
            SettingsPanel("Processing") {
                ToggleRow("Automatic categories", s.autoCategorize, viewModel::setAutoCategorize, subtitle = "Uses merchant names, offline")
                SettingRow("Automatic approval", value = approvalLabel(s.approvalMode), onClick = { dialog = "approval" })
                SettingRow("Duplicate time window", value = "${s.duplicateWindowMinutes} min", onClick = { dialog = "window" })
                ToggleRow("Count cash withdrawals as spending", s.countCashAsSpending, viewModel::setCountCash)
                ToggleRow(
                    "Count investments as spending", s.countInvestments, viewModel::setCountInvestments,
                    subtitle = "SIPs and funds are kept apart from spending unless this is on",
                )
                SettingRow(
                    "Credit card bills", icon = "card",
                    subtitle = if (s.cardBillPayees.isEmpty()) "How bills are counted, and your payee rules" else "${s.cardBillPayees.size} payee ${if (s.cardBillPayees.size == 1) "rule" else "rules"}",
                    value = if (s.countCardBills) "Counted" else "Not counted",
                    onClick = { onNavigate(SettingsDestination.CARD_BILLS) },
                )
                SettingRow("Your accounts and learned rules", subtitle = "Recognise self-transfers; manage category rules", onClick = { onNavigate(SettingsDestination.IDENTITY) })
            }
            SettingsPanel("Money") {
                SettingRow("Accounts", icon = "bank", subtitle = "Banks, cards and wallets in your messages", onClick = { onNavigate(SettingsDestination.ACCOUNTS) })
                SettingRow("Currency", value = s.currency, onClick = { dialog = "currency" })
                SettingRow("Month starts", value = cycleLabel(s, incomeSources), onClick = { dialog = "cycle" })
                SettingRow("Monthly budget", value = s.monthlyBudgetMinor?.let { Formatters.money(it, s.currency, false) } ?: "Not set", onClick = { dialog = "budget" })
                SettingRow("Starting balance", value = s.startingBalanceMinor?.let { Formatters.money(it, s.currency, false) } ?: "Not set", onClick = { dialog = "balance" })
            }
            SettingsPanel("Your data") {
                SettingRow("Export backup", icon = "download", subtitle = "Optionally encrypted with a password", onClick = { dialog = "export" })
                SettingRow("Export CSV", icon = "download", subtitle = "For spreadsheets. Not encrypted.", onClick = { exportCsv.launch("pocketzero-$stamp.csv") })
                SettingRow("Import or restore", icon = "upload", onClick = { importLauncher.launch(arrayOf("*/*")) })
                if (s.statementImport && (s.developerMode || BuildConfig.DEBUG)) {
                    SettingRow("Import bank statement", icon = "upload", subtitle = "CSV or Excel from net banking", onClick = { onNavigate(SettingsDestination.STATEMENT_IMPORT) })
                }
                SettingRow("Delete all local data", icon = "trash", onClick = { dialog = "delete" })
            }
            SettingsPanel("Privacy") {
                ToggleRow(
                    "App lock", s.biometricLock, viewModel::setBiometric, icon = "lock",
                    subtitle = if (viewModel.biometricAvailable) "Fingerprint, face or screen lock" else "Set up a screen lock on your device first",
                    enabled = viewModel.biometricAvailable || s.biometricLock,
                )
                SettingRow("Privacy and retention", icon = "shield", subtitle = "What is stored and for how long", onClick = { onNavigate(SettingsDestination.PRIVACY) })
            }
            SettingsPanel("About") {
                SettingRow("Version", value = BuildConfig.VERSION_NAME, onClick = viewModel::tapVersion)
                if (s.developerMode || BuildConfig.DEBUG) {
                    SettingRow("Notification simulator", icon = "flask", subtitle = "Developer tool. Test formats without paying.", onClick = { onNavigate(SettingsDestination.SIMULATOR) })
                    ToggleRow(
                        "Bank statement import", s.statementImport, viewModel::setStatementImport, icon = "upload",
                        subtitle = "Developer option. Adds \"Import bank statement\" under Your data.",
                    )
                    if (s.developerMode) SettingRow("Hide developer tools", onClick = viewModel::disableDeveloper)
            }
            }
            Spacer(Modifier.height(120.dp))
        }
    }

    when (dialog) {
        "approval" -> ChoiceDialog(
            "Automatic approval",
            ApprovalMode.entries.map { it to approvalLabel(it) }, s.approvalMode, viewModel::setApprovalMode, { dialog = null },
            footer = "Careful: only high-confidence captures count automatically.\nBalanced: medium-confidence captures count but are flagged.\nHands-off: medium confidence counts without a flag.\nLow-confidence captures always wait for you.",
        )
        "window" -> ChoiceDialog(
            "Duplicate time window", listOf(5, 10, 15, 30, 60).map { it to "$it min" }, s.duplicateWindowMinutes, viewModel::setDuplicateWindow, { dialog = null },
            footer = "How far apart two notifications from different apps can be and still describe the same payment. Matching references are always merged, whatever the gap.",
        )
        "currency" -> ChoiceDialog("Currency", Formatters.supportedCurrencies.map { it to it }, s.currency, viewModel::setCurrency, { dialog = null },
            footer = "Totals include only this currency. Other currencies stay in your history.")
        "cycle" -> ChoiceDialog(
            "Month starts",
            listOf(CycleMode.CALENDAR to "On the 1st", CycleMode.FIXED_DAY to "On a day I choose", CycleMode.SALARY to "When my salary arrives"),
            s.cycleMode,
            { mode ->
                when (mode) {
                    CycleMode.CALENDAR -> viewModel.setCycle(CycleMode.CALENDAR, 1)
                    CycleMode.FIXED_DAY -> dialog = "cycleDay"
                    CycleMode.SALARY -> dialog = "salary"
                }
            },
            { if (dialog == "cycle") dialog = null },
            footer = "Home, your budget and Insights use this \"month\". For example, starting on the 28th gives 28 Nov – 27 Dec.",
        )
        "cycleDay" -> ChoiceDialog(
            "Start on day", (1..31).map { it to it.toString() }, if (s.cycleMode == CycleMode.FIXED_DAY) s.cycleStartDay else 1,
            { viewModel.setCycle(CycleMode.FIXED_DAY, it) }, { dialog = null },
            footer = "29, 30 and 31 start on the last day in shorter months.",
        )
        "salary" -> if (incomeSources.isEmpty()) {
            PzDialog("When my salary arrives", { dialog = null }) {
                Text(
                    "No income recorded yet. Once your salary credit is captured (or added by hand), choose it here. Until then, use a fixed day.",
                    style = Pz.type.body, color = Pz.colors.secondary,
                )
            }
        } else ChoiceDialog(
            "Which income is your salary?",
            incomeSources.map { src -> src.key to "${src.name} · ${Formatters.money(src.typicalMinor, s.currency, decimals = false)} · ${src.count}×" },
            s.salarySource ?: "",
            { key -> incomeSources.firstOrNull { it.key == key }?.let { viewModel.setCycle(CycleMode.SALARY, it.typicalDay, it.key) } },
            { dialog = null },
            footer = "Each month starts on the day this income is credited, even when it comes early or late. Before it's seen, the month starts on its usual day.",
        )
        "budget" -> AmountDialog(
            "Monthly budget", s.monthlyBudgetMinor?.let { Money.toDecimal(it).toPlainString() } ?: "",
            "Shown as remaining budget on Home.", { t -> viewModel.setBudget(Formatters.parseAmount(t)) },
            onClear = if (s.monthlyBudgetMinor != null) ({ viewModel.setBudget(null) }) else null, onDismiss = { dialog = null },
        )
        "balance" -> AmountDialog(
            "Starting balance", s.startingBalanceMinor?.let { Money.toDecimal(it).toPlainString() } ?: "",
            "Your balance today. Home shows an estimate that adds recorded income and subtracts recorded spending from now on. It can drift if some payments aren't captured.",
            { t -> Money.toMinor(t)?.let(viewModel::setStartingBalance) },
            onClear = if (s.startingBalanceMinor != null) ({ viewModel.setStartingBalance(null) }) else null, onDismiss = { dialog = null },
        )
        "export" -> PzDialog("Export backup", { dialog = null }, confirmText = "Choose file", onConfirm = {
            dialog = null
            exportJson.launch("pocketzero-$stamp.pzbackup")
        }) {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                Text("Includes transactions, categories and learned rules. Original notification text is never exported.", style = Pz.type.bodySmall, color = Pz.colors.secondary)
                InputField(exportPassword, { exportPassword = it }, "Password (optional, recommended)", KeyboardType.Password, password = true)
                Text("If you forget the password the backup can't be opened.", style = Pz.type.bodySmall, color = Pz.colors.tertiary)
            }
        }
        "import_password" -> PzDialog("Encrypted backup", { dialog = null; importPassword = "" }, confirmText = "Restore", onConfirm = {
            importUri?.let { viewModel.import(it, importPassword) }
            importPassword = ""
            dialog = null
        }, confirmEnabled = importPassword.isNotEmpty()) {
            InputField(importPassword, { importPassword = it }, "Password", KeyboardType.Password, password = true)
        }
        "delete" -> PzDialog("Delete everything?", { dialog = null }, confirmText = "Delete", destructive = true, onConfirm = {
            dialog = null
            viewModel.deleteEverything(onDataDeleted)
        }) {
            Text("All transactions, logs, learned rules and settings on this device will be erased. Export a backup first if you want to keep them.", style = Pz.type.body, color = Pz.colors.secondary)
        }
    }
}




private fun ordinal(n: Int) = n.toString() + when {
    n % 100 in 11..13 -> "th"
    n % 10 == 1 -> "st"
    n % 10 == 2 -> "nd"
    n % 10 == 3 -> "rd"
    else -> "th"
}

/** "1st", "28th" or "Salary (Acme)". */
private fun cycleLabel(s: com.pocketzero.data.preferences.AppSettings, sources: List<com.pocketzero.domain.insights.Cycles.IncomeSource>): String = when (s.cycleMode) {
    CycleMode.CALENDAR -> "1st"
    CycleMode.FIXED_DAY -> ordinal(s.cycleStartDay)
    CycleMode.SALARY -> "Salary" + (sources.firstOrNull { it.key == s.salarySource }?.let { " (${it.name.take(16)})" } ?: "")
}
