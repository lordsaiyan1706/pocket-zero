package com.pocketzero.presentation.settings

import com.pocketzero.domain.categorization.Categorizer
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pocketzero.domain.parsers.SourceRegistry
import com.pocketzero.presentation.components.Chip
import com.pocketzero.presentation.components.IconAction
import com.pocketzero.presentation.components.PrimaryButton
import com.pocketzero.presentation.components.ScreenHeader
import com.pocketzero.presentation.components.SecondaryButton
import com.pocketzero.presentation.components.SectionLabel
import com.pocketzero.presentation.components.SettingRow
import com.pocketzero.presentation.components.ThinDivider
import com.pocketzero.presentation.components.ToggleRow
import com.pocketzero.presentation.theme.Pz
import com.pocketzero.presentation.theme.Radii
import com.pocketzero.presentation.theme.Spacing

private fun splitList(text: String): Set<String> = text.split(',', '\n').map { it.trim() }.filter { it.isNotEmpty() }.toSet()

@Composable
fun IdentityScreen(viewModel: SettingsViewModel, onBack: () -> Unit) {
    val s by viewModel.settings.collectAsStateWithLifecycle()
    val rules by viewModel.rules.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    var names by remember(s.selfNames) { mutableStateOf(s.selfNames.joinToString(", ")) }
    var vpas by remember(s.selfVpas) { mutableStateOf(s.selfVpas.joinToString(", ")) }
    var accounts by remember(s.selfAccounts) { mutableStateOf(s.selfAccounts.joinToString(", ")) }
    val catNames = categories.associate { it.id to it.name }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Accounts and rules", onBack = onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Spacing.screen)) {
            SectionLabel("Your identities")
            Spacer(Modifier.height(Spacing.sm))
            Text(
                "Money sent to yourself is a transfer, not spending. Tell Pocket Zero how your own accounts appear in notifications. Stored only on this phone.",
                style = Pz.type.bodySmall, color = Pz.colors.secondary,
            )
            Spacer(Modifier.height(Spacing.md))
            Text("Your name as banks show it", style = Pz.type.bodySmall, color = Pz.colors.secondary)
            InputField(names, { names = it }, "e.g. Priya Nair")
            Spacer(Modifier.height(Spacing.md))
            Text("Your UPI IDs", style = Pz.type.bodySmall, color = Pz.colors.secondary)
            InputField(vpas, { vpas = it }, "e.g. priya@okaxis, priya.n@ybl", KeyboardType.Email)
            Spacer(Modifier.height(Spacing.md))
            Text("Last 4 digits of your accounts and cards", style = Pz.type.bodySmall, color = Pz.colors.secondary)
            InputField(accounts, { accounts = it }, "e.g. 1234, 5678", KeyboardType.Number, mono = true)
            Spacer(Modifier.height(Spacing.md))
            PrimaryButton("Save", { viewModel.setSelfIdentity(splitList(names), splitList(vpas), splitList(accounts)) }, Modifier.fillMaxWidth())
            Spacer(Modifier.height(Spacing.xl))
            SectionLabel("Learned category rules")
            Spacer(Modifier.height(Spacing.sm))
            Text("Created when you change a category. New payments from these merchants follow them.", style = Pz.type.bodySmall, color = Pz.colors.secondary)
            Spacer(Modifier.height(Spacing.sm))
            if (rules.isEmpty()) Text("None yet.", style = Pz.type.bodySmall, color = Pz.colors.tertiary)
            rules.forEach { r ->
                // A rule learned for a payee's UPI ID reads as the name the user gave it, with the ID beneath.
                val upi = r.merchantPattern.removePrefix(Categorizer.VPA_PREFIX).takeIf { r.merchantPattern.startsWith(Categorizer.VPA_PREFIX) }
                val title = if (upi != null) r.displayName ?: upi else r.merchantPattern
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(title, style = Pz.type.body, color = Pz.colors.primary)
                        Text(listOfNotNull(upi?.let { "UPI $it" }, (catNames[r.categoryId] ?: r.categoryId)).joinToString(" · ").uppercase(), style = Pz.type.label, color = Pz.colors.secondary)
                    }
                    IconAction("close", "Remove rule for $title", { viewModel.deleteRule(r.id) }, color = Pz.colors.secondary)
                }
            }
            Spacer(Modifier.height(120.dp))
        }
    }
}

@Composable
fun PrivacyScreen(viewModel: SettingsViewModel, onBack: () -> Unit) {
    val s by viewModel.settings.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Privacy", onBack = onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            ToggleRow("Keep original notification text", s.storeRawText, viewModel::setStoreRaw, subtitle = "Lets you see what was read. Turning this off deletes stored text now.")
            if (s.storeRawText) {
                SettingRow("Keep it for", value = "${s.rawTextRetentionDays} days")
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Spacing.screen), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    listOf(7, 30, 90, 365).forEach { d -> Chip("$d days", s.rawTextRetentionDays == d, { viewModel.setRetention(d) }) }
                }
            }
            Spacer(Modifier.height(Spacing.lg))
            ThinDivider()
            Column(Modifier.padding(Spacing.screen), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                SectionLabel("Privacy policy")
                PolicyText()
            }
            Spacer(Modifier.height(120.dp))
        }
    }
}

@Composable
private fun PolicyText() {
    val points = listOf(
        "What Pocket Zero reads" to "With your permission, Pocket Zero reads notifications posted by the payment, banking and messaging apps you enable. It ignores all other apps. It does not request SMS, contacts, location or internet permissions for your data.",
        "Where your data lives" to "Everything is stored in a private database on this phone. There is no account, no server and no analytics. Notification content never leaves the device.",
        "What is stored" to "For each payment: amount, merchant, date, category, payment method, a masked account hint, a reference number and optionally the original notification text. For de-duplication, a one-way fingerprint of each processed notification is kept for 60 days.",
        "Your control" to "You can edit or delete any transaction, turn off storing original text, change how long it is kept, export your data (optionally encrypted) and delete everything at any time.",
        "Limits" to "Pocket Zero can only see payments that an app shows as a notification. It does not access your bank account, and it may miss payments when apps don't notify or notifications are turned off.",
        "Backups" to "Android cloud backup is disabled for this app. Exports are files you choose where to save; encrypted exports use AES-256 with a key derived from your password.",
    )
    points.forEach { (title, body) ->
        Column {
            Text(title, style = Pz.type.body, color = Pz.colors.primary)
            Text(body, style = Pz.type.bodySmall, color = Pz.colors.secondary)
        }
    }
}

data class SimPreset(val label: String, val pkg: String, val title: String, val text: String)

val SIM_PRESETS = listOf(
    SimPreset("GPay paid", "com.google.android.apps.nbu.paisa.user", "", "You paid ₹250 to Swiggy"),
    SimPreset("GPay received", "com.google.android.apps.nbu.paisa.user", "", "Rahul Sharma paid you ₹1,500"),
    SimPreset("PhonePe", "com.phonepe.app", "Payment successful", "Paid ₹120 to Blinkit"),
    SimPreset("Paytm wallet", "net.one97.paytm", "", "Paid Rs.75 from Paytm Wallet to Chai Point"),
    SimPreset("HDFC SMS", "com.google.android.apps.messaging", "AX-HDFCBK", "Sent Rs.250.00 From HDFC Bank A/C *1234 To SWIGGY On 10/12/26 Ref 412345678901 Not You? Call 18002586161"),
    SimPreset("ICICI SMS", "com.google.android.apps.messaging", "JD-ICICIB", "ICICI Bank Acct XX123 debited for Rs 450.00 on 10-Dec-26; STARBUCKS credited. UPI:412345678903."),
    SimPreset("Card spend", "com.google.android.apps.messaging", "AD-SBICRD", "Rs.1,299.00 spent on your SBI Credit Card ending 4321 at AMAZON on 10/12/26."),
    SimPreset("Refund", "in.amazon.mShop.android.shopping", "", "Refund of ₹1,299 for your order has been credited to your account."),
    SimPreset("Salary", "com.google.android.apps.messaging", "VM-HDFCBK", "INR 85,000.00 credited to A/c XX1234 by NEFT from ACME TECHNOLOGIES PVT LTD. Avl Bal INR 1,20,000.00"),
    SimPreset("ATM", "com.google.android.apps.messaging", "VM-HDFCBK", "Rs.5,000.00 withdrawn at ATM S1AW0123 from A/c XX1234. Avl Bal Rs 12,000"),
    SimPreset("Card bill", "com.dreamplug.androidapp", "", "Payment of ₹25,000 for your HDFC Bank credit card was successful"),
    SimPreset("OTP (ignored)", "com.google.android.apps.messaging", "VM-HDFCBK", "OTP for txn of Rs 500 at AMAZON is 123456. Do not share it."),
    SimPreset("Request (ignored)", "com.google.android.apps.nbu.paisa.user", "", "Rahul has requested ₹500 from you"),
    SimPreset("Failed (ignored)", "com.phonepe.app", "", "Payment of ₹450 to Starbucks failed."),
)

@Composable
fun SimulatorScreen(viewModel: AutomationViewModel, onBack: () -> Unit) {
    val result by viewModel.simResult.collectAsStateWithLifecycle()
    var pkg by remember { mutableStateOf(SIM_PRESETS.first().pkg) }
    var title by remember { mutableStateOf(SIM_PRESETS.first().title) }
    var text by remember { mutableStateOf(SIM_PRESETS.first().text) }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Simulator", onBack = onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Spacing.screen)) {
            Text(
                "Developer tool. Runs a notification through the real pipeline. \"Dry run\" changes nothing; \"Insert\" writes to your ledger exactly as a real notification would, including duplicate checks.",
                style = Pz.type.bodySmall, color = Pz.colors.secondary,
            )
            Spacer(Modifier.height(Spacing.md))
            SectionLabel("Presets")
            Spacer(Modifier.height(Spacing.sm))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                SIM_PRESETS.forEach { p -> Chip(p.label, p.text == text, { pkg = p.pkg; title = p.title; text = p.text }) }
            }
            Spacer(Modifier.height(Spacing.md))
            SectionLabel("Source app")
            Spacer(Modifier.height(Spacing.sm))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                SourceRegistry.known.take(12).forEach { a -> Chip(a.displayName, pkg == a.packageName, { pkg = a.packageName }) }
            }
            Spacer(Modifier.height(Spacing.md))
            SectionLabel("Title (SMS sender)")
            InputField(title, { title = it }, "Optional")
            Spacer(Modifier.height(Spacing.md))
            SectionLabel("Notification text")
            Spacer(Modifier.height(Spacing.sm))
            BasicTextField(
                text, { text = it },
                textStyle = Pz.type.mono.copy(color = Pz.colors.primary),
                cursorBrush = SolidColor(Pz.colors.accent),
                modifier = Modifier.fillMaxWidth().height(140.dp).border(0.75.dp, Pz.colors.divider, RoundedCornerShape(Radii.md)).padding(14.dp),
            )
            Spacer(Modifier.height(Spacing.md))
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                SecondaryButton("Dry run", { viewModel.simulate(pkg, title, text, persist = false) }, Modifier.weight(1f))
                PrimaryButton("Insert", { viewModel.simulate(pkg, title, text, persist = true) }, Modifier.weight(1f))
            }
            result?.let { r ->
                Spacer(Modifier.height(Spacing.md))
                Column(Modifier.fillMaxWidth().border(0.75.dp, Pz.colors.divider, RoundedCornerShape(Radii.md)).padding(Spacing.md)) { ResultSummary(r) }
            }
            Spacer(Modifier.height(120.dp))
        }
    }
}
