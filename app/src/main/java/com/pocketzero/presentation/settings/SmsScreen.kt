package com.pocketzero.presentation.settings

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pocketzero.sms.SmsScanner
import com.pocketzero.sms.SmsScanner.Kind
import com.pocketzero.presentation.components.AmountText
import com.pocketzero.presentation.components.AnimatedCheck
import com.pocketzero.presentation.components.Chip
import com.pocketzero.presentation.components.MonoBar
import com.pocketzero.presentation.components.PrimaryButton
import com.pocketzero.presentation.components.ScreenHeader
import com.pocketzero.presentation.components.SecondaryButton
import com.pocketzero.presentation.components.SectionLabel
import com.pocketzero.presentation.components.SettingsPanel
import com.pocketzero.presentation.components.ToggleRow
import com.pocketzero.presentation.components.title
import com.pocketzero.presentation.theme.Elevation
import com.pocketzero.presentation.theme.Pz
import com.pocketzero.presentation.theme.Radii
import com.pocketzero.presentation.theme.Spacing
import com.pocketzero.presentation.theme.pzSurface
import com.pocketzero.utils.Formatters
import java.text.NumberFormat
import java.util.Locale

private fun n(v: Int) = NumberFormat.getIntegerInstance(Locale("en", "IN")).format(v)

/** Bank SMS: disclosure and permission, history scan, review, import, and the live SMS switch. */
@Composable
fun SmsScreen(viewModel: SmsViewModel, onBack: () -> Unit) {
    val s by viewModel.state.collectAsStateWithLifecycle()
    val settings by viewModel.appSettings.collectAsStateWithLifecycle()
    var wantLive by remember { mutableStateOf(true) }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { viewModel.onPermissionResult(wantLive) }
    LifecycleResumeEffect(Unit) { viewModel.refreshPermissions(); onPauseOrDispose { } }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Bank SMS", onBack = onBack)
        AnimatedContent(s.stage, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "sms") { stage ->
            when (stage) {
                SmsStage.INTRO -> Intro(
                    s, settings?.smsScannedUpTo, settings?.smsLive == true, wantLive, { wantLive = it }, viewModel,
                    onAllow = {
                        val asks = buildList { add(Manifest.permission.READ_SMS); if (wantLive) add(Manifest.permission.RECEIVE_SMS) }
                        permissions.launch(asks.toTypedArray())
                    },
                )
                SmsStage.SCANNING -> Scanning(s.progress, viewModel::cancel)
                SmsStage.REVIEW -> Review(s, viewModel)
                SmsStage.IMPORTING -> Importing(s.importProgress)
                SmsStage.DONE -> Done(s.imported, onBack, viewModel::reset)
            }
        }
    }
}

@Composable
private fun Intro(
    s: SmsUiState, scannedUpTo: Long?, liveOn: Boolean, wantLive: Boolean, setWantLive: (Boolean) -> Unit, vm: SmsViewModel, onAllow: () -> Unit,
) {
    val c = Pz.colors
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        // Prominent disclosure: what is read, why, where it goes, and how to stop it. Shown before any permission prompt.
        Column(Modifier.padding(horizontal = 12.dp).fillMaxWidth().pzSurface(Elevation.Raised, RoundedCornerShape(Radii.panel)).padding(Spacing.md)) {
            Text("Build your history from bank SMS", style = Pz.type.title, color = c.primary)
            Spacer(Modifier.height(Spacing.sm))
            listOf(
                "Pocket Zero reads SMS from banks, card issuers and payment apps to record payments, refunds and income automatically.",
                "Messages from people's phone numbers are skipped. OTPs, offers and balance alerts are ignored and not kept.",
                "Everything happens on this phone. SMS are never uploaded or shared, and Pocket Zero has no internet access.",
                "You review what's found before anything is added, and can turn SMS off here or in Android settings at any time.",
            ).forEach { line ->
                Row(Modifier.padding(vertical = 3.dp)) {
                    Text("•", style = Pz.type.body, color = c.accent)
                    Spacer(Modifier.width(Spacing.sm))
                    Text(line, style = Pz.type.body, color = c.secondary)
                }
            }
        }

        if (scannedUpTo != null && !s.rescan) {
            Text(
                "Scanned up to ${Formatters.fullDate(scannedUpTo)}. A new scan reads only messages after that.",
                style = Pz.type.bodySmall, color = c.secondary, modifier = Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.md),
            )
        } else {
            SectionLabel("How far back", Modifier.padding(start = Spacing.screen, top = Spacing.lg, bottom = Spacing.sm))
            Row(Modifier.padding(horizontal = Spacing.screen), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(3 to "3 months", 6 to "6 months", 12 to "1 year", null to "Everything").forEach { (m, label) ->
                    Chip(label, s.months == m, { vm.setMonths(m) })
                }
            }
        }
        if (scannedUpTo != null && !s.rescan) {
            Text(
                "Scan an earlier period", style = Pz.type.bodySmall, color = c.primary,
                modifier = Modifier.clickable { vm.setMonths(s.months) }.padding(horizontal = Spacing.screen, vertical = 4.dp),
            )
        }

        SettingsPanel("New messages") {
            ToggleRow(
                "Read new bank SMS as they arrive", if (s.canReceive) liveOn else wantLive,
                { on -> if (s.canReceive) vm.setLive(on) else setWantLive(on) },
                subtitle = "Works alongside notifications. A message seen both ways is recorded once.",
            )
        }

        Column(Modifier.padding(Spacing.screen)) {
            if (s.permissionDenied && !s.canRead) {
                Text(
                    "SMS permission wasn't given, so nothing was read. You can allow it in Android settings.",
                    style = Pz.type.bodySmall, color = c.expense,
                )
                Spacer(Modifier.height(Spacing.sm))
                SecondaryButton("Open Android settings", {
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                }, Modifier.fillMaxWidth())
                Spacer(Modifier.height(Spacing.sm))
            }
            val needsAsk = !s.canRead || (wantLive && !s.canReceive && !liveOn)
            PrimaryButton(
                when {
                    needsAsk -> "Allow and scan"
                    scannedUpTo != null && !s.rescan -> "Scan new messages"
                    else -> "Scan SMS"
                },
                { if (needsAsk) onAllow() else vm.scan() }, Modifier.fillMaxWidth(),
            )
        }
        Spacer(Modifier.height(80.dp))
    }
}

@Composable
private fun Scanning(p: SmsScanner.Progress?, onCancel: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(Spacing.screen), verticalArrangement = Arrangement.Center) {
        Text("Reading your SMS…", style = Pz.type.display, color = Pz.colors.primary)
        Spacer(Modifier.height(Spacing.md))
        val fraction = if (p == null || p.total == 0) 0f else p.read.toFloat() / p.total
        MonoBar(fraction, height = 6.dp)
        Spacer(Modifier.height(Spacing.sm))
        Text(
            if (p == null) "Starting…" else "${n(p.read)} of ${n(p.total)} messages · ${n(p.found)} transactions found",
            style = Pz.type.bodySmall, color = Pz.colors.secondary,
        )
        Spacer(Modifier.height(Spacing.xl))
        SecondaryButton("Cancel", onCancel, Modifier.fillMaxWidth())
    }
}

@Composable
private fun Review(s: SmsUiState, vm: SmsViewModel) {
    val r = s.result ?: return
    val c = Pz.colors
    val items = remember(r) { r.found.sortedByDescending { it.sms.date } }
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f)) {
            item {
                Column(Modifier.padding(horizontal = 12.dp).fillMaxWidth().pzSurface(Elevation.Raised, RoundedCornerShape(Radii.panel)).padding(Spacing.md)) {
                    Text("${n(r.found.size)} transactions in ${n(r.read)} messages", style = Pz.type.title, color = c.primary)
                    Spacer(Modifier.height(4.dp))
                    val parts = buildList {
                        add("${n(s.count(Kind.NEW) + s.count(Kind.LOW_CONFIDENCE))} new")
                        if (s.count(Kind.ALREADY_RECORDED) > 0) add("${n(s.count(Kind.ALREADY_RECORDED))} already recorded")
                        if (s.count(Kind.POSSIBLE_DUPLICATE) > 0) add("${n(s.count(Kind.POSSIBLE_DUPLICATE))} to check")
                    }
                    Text(parts.joinToString(" · "), style = Pz.type.body, color = c.primary)
                    Text(
                        "${n(r.skippedNonTransactions + r.skippedPersonal)} other messages skipped: personal, OTPs, offers and balance alerts.",
                        style = Pz.type.bodySmall, color = c.secondary,
                    )
                    if (s.count(Kind.POSSIBLE_DUPLICATE) > 0) {
                        Text("Ones to check are unticked; if imported they wait in Review instead of counting.", style = Pz.type.bodySmall, color = c.tertiary)
                    }
                }
                Spacer(Modifier.height(Spacing.sm))
            }
            if (items.isEmpty()) {
                item { Text("No new transactions found.", style = Pz.type.body, color = c.secondary, modifier = Modifier.padding(Spacing.screen)) }
            }
            items(items, key = { it.sms.id }) { f -> FoundRow(f, f.sms.id in s.selected) { vm.toggle(f.sms.id) } }
            item { Spacer(Modifier.height(Spacing.lg)) }
        }
        Column(Modifier.fillMaxWidth().padding(Spacing.screen).navigationBarsPadding()) {
            val count = s.selected.size
            PrimaryButton(
                if (count == 0) "Finish" else if (count == 1) "Import 1 transaction" else "Import ${n(count)} transactions",
                vm::import, Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun FoundRow(f: SmsScanner.Found, checked: Boolean, onToggle: () -> Unit) {
    val c = Pz.colors
    val tx = f.result.transaction ?: f.result.matchedExisting ?: return
    val enabled = f.kind != Kind.ALREADY_RECORDED
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onToggle).padding(start = 8.dp, end = Spacing.screen, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = checked && enabled, onCheckedChange = { onToggle() }, enabled = enabled,
            colors = CheckboxDefaults.colors(checkedColor = c.primary, uncheckedColor = c.tertiary, checkmarkColor = c.background),
        )
        Column(Modifier.weight(1f)) {
            Text(tx.title(), style = Pz.type.body, color = if (enabled) c.primary else c.tertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sender = com.pocketzero.domain.models.Reporter.normalizeSmsSender(f.sms.address) ?: f.sms.address
            val method = tx.paymentMethod.takeIf { it != com.pocketzero.domain.models.PaymentMethod.UNKNOWN }?.let { " · ${it.label}" }.orEmpty()
            Text("${Formatters.fullDate(f.sms.date)} · $sender$method", style = Pz.type.bodySmall, color = c.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            when (f.kind) {
                Kind.ALREADY_RECORDED -> Text("Already recorded", style = Pz.type.bodySmall, color = c.tertiary)
                Kind.POSSIBLE_DUPLICATE -> Text("Possibly already recorded: ${f.result.matchedExisting?.title() ?: "check"}", style = Pz.type.bodySmall, color = c.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Kind.LOW_CONFIDENCE -> Text("Unclear message: added as a suggestion to confirm", style = Pz.type.bodySmall, color = c.secondary)
                Kind.NEW -> Unit
            }
        }
        Spacer(Modifier.width(Spacing.sm))
        AmountText(tx)
    }
}

@Composable
private fun Importing(p: Pair<Int, Int>?) {
    Column(Modifier.fillMaxSize().padding(Spacing.screen), verticalArrangement = Arrangement.Center) {
        Text("Adding transactions…", style = Pz.type.display, color = Pz.colors.primary)
        Spacer(Modifier.height(Spacing.md))
        MonoBar(if (p == null || p.second == 0) 1f else p.first.toFloat() / p.second, height = 6.dp)
        p?.let { Text("${n(it.first)} of ${n(it.second)}", style = Pz.type.bodySmall, color = Pz.colors.secondary, modifier = Modifier.padding(top = Spacing.sm)) }
    }
}

@Composable
private fun Done(r: SmsScanner.ImportResult?, onDone: () -> Unit, onAgain: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(Spacing.screen), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        AnimatedCheck(Modifier.size(56.dp))
        Spacer(Modifier.height(Spacing.md))
        Text(if (r == null || r.recorded == 1) "1 transaction added" else "${n(r.recorded)} transactions added", style = Pz.type.display, color = Pz.colors.primary)
        r?.let {
            val more = buildList {
                if (it.merged > 0) add("${n(it.merged)} matched existing entries")
                if (it.heldForReview > 0) add("${n(it.heldForReview)} waiting in Review")
            }
            if (more.isNotEmpty()) Text(more.joinToString(" · "), style = Pz.type.bodySmall, color = Pz.colors.secondary, modifier = Modifier.padding(top = Spacing.sm))
        }
        Spacer(Modifier.height(Spacing.xl))
        PrimaryButton("Done", onDone, Modifier.fillMaxWidth())
        Spacer(Modifier.height(Spacing.sm))
        SecondaryButton("Back to Bank SMS", onAgain, Modifier.fillMaxWidth())
    }
}
