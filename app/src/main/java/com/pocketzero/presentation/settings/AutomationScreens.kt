package com.pocketzero.presentation.settings

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pocketzero.domain.engine.ProcessingResult
import com.pocketzero.domain.models.ProcessingStatus
import com.pocketzero.notification.NotificationAccess
import com.pocketzero.presentation.components.AnimatedCheck
import com.pocketzero.presentation.components.ProgressLine
import com.pocketzero.presentation.components.PrimaryButton
import com.pocketzero.presentation.components.PulseDot
import com.pocketzero.presentation.components.ScreenHeader
import com.pocketzero.presentation.components.SecondaryButton
import com.pocketzero.presentation.components.SectionLabel
import com.pocketzero.presentation.components.SettingRow
import com.pocketzero.presentation.components.ThinDivider
import com.pocketzero.presentation.components.ToggleRow
import com.pocketzero.presentation.components.title
import com.pocketzero.presentation.detail.DuplicateCard
import com.pocketzero.presentation.detail.typeLabel
import com.pocketzero.domain.parsers.SourceRegistry
import com.pocketzero.presentation.theme.Pz
import com.pocketzero.presentation.theme.Radii
import com.pocketzero.presentation.theme.Spacing
import com.pocketzero.utils.Formatters

fun statusText(s: ProcessingStatus) = when (s) {
    ProcessingStatus.RECORDED -> "Recorded"
    ProcessingStatus.MERGED_DUPLICATE -> "Duplicate merged"
    ProcessingStatus.HELD_PROBABLE_DUPLICATE -> "Held: possible duplicate"
    ProcessingStatus.SUGGESTED_LOW_CONFIDENCE -> "Suggested: low confidence"
    ProcessingStatus.IGNORED_NOT_TRANSACTION -> "Not a transaction"
    ProcessingStatus.IGNORED_FAILED -> "Failed payment, ignored"
    ProcessingStatus.IGNORED_PENDING -> "Pending or scheduled, ignored"
    ProcessingStatus.IGNORED_REQUEST -> "Payment request, ignored"
    ProcessingStatus.IGNORED_REPOST -> "Already seen"
    ProcessingStatus.IGNORED_SOURCE_DISABLED -> "Source disabled"
    ProcessingStatus.IGNORED_UNPARSEABLE -> "Couldn't read details"
}

/** Human-readable breakdown of what the pipeline extracted. */
@Composable
fun ResultSummary(r: ProcessingResult) {
    val c = r.candidate
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(statusText(r.status).uppercase(), style = Pz.type.label, color = Pz.colors.primary)
        if (c != null) {
            val rows = listOf(
                "Amount" to Formatters.money(c.amountMinor, c.currency),
                "Type" to typeLabel(c.type),
                "Merchant" to (c.merchant ?: "—"),
                "Method" to c.paymentMethod.label,
                "Reference" to (c.reference ?: "—"),
                "Account" to (c.accountHint?.let { "••$it" } ?: "—"),
                "Confidence" to "${(c.confidence * 100).toInt()}% · ${c.confidenceLevel.name.lowercase()}",
                "Parser" to (r.parserId ?: "—"),
            )
            rows.forEach { (k, v) ->
                Row { Text(k, style = Pz.type.bodySmall, color = Pz.colors.secondary, modifier = Modifier.width(96.dp)); Text(v, style = Pz.type.mono, color = Pz.colors.primary) }
            }
        }
        r.matchedExisting?.let { Text("Matches: ${it.title()} · ${Formatters.money(it.amountMinor, it.currency)}", style = Pz.type.bodySmall, color = Pz.colors.secondary) }
    }
}

@Composable
fun AutomationScreen(viewModel: AutomationViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val access by viewModel.access.collectAsStateWithLifecycle()
    val connected by viewModel.connected.collectAsStateWithLifecycle()
    val battery by viewModel.batteryUnrestricted.collectAsStateWithLifecycle()
    val canNotify by viewModel.canNotify.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val awaiting by viewModel.awaitingTest.collectAsStateWithLifecycle()
    val outcome by viewModel.testOutcome.collectAsStateWithLifecycle()
    val events by viewModel.recentEvents.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) { viewModel.refresh(); onPauseOrDispose { } }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> viewModel.refresh(); if (granted) viewModel.runTest() }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Automation", onBack = onBack)
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Column(Modifier.padding(horizontal = Spacing.screen)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PulseDot(if (access && settings.automationEnabled) Pz.colors.income else Pz.colors.accent, size = 8.dp)
                        Spacer(Modifier.width(Spacing.sm))
                        Text(
                            when { !access -> "NOT ACTIVE"; !settings.automationEnabled -> "PAUSED"; else -> "ACTIVE" },
                            style = Pz.type.label, color = Pz.colors.primary,
                        )
                    }
                    Spacer(Modifier.height(Spacing.sm))
                    Text(
                        "Pocket Zero reads notifications only from the sources you enable, on this device. Nothing is sent anywhere. " +
                            "It can only see payments that your apps actually notify you about.",
                        style = Pz.type.bodySmall, color = Pz.colors.secondary,
                    )
                }
                Spacer(Modifier.height(Spacing.md))
                ThinDivider()
                SettingRow("Notification access", value = if (access) "Granted" else "Off", onClick = {
                    runCatching { context.startActivity(NotificationAccess.settingsIntent(context)) }.onFailure { context.startActivity(NotificationAccess.fallbackSettingsIntent()) }
                })
                SettingRow("Listener", value = if (connected) "Connected" else if (access) "Waiting for system" else "—")
                ToggleRow("Automatic capture", settings.automationEnabled, viewModel::setAutomation, enabled = access)
                SettingRow(
                    "Battery optimisation",
                    subtitle = if (battery) "Unrestricted" else "Some phones stop background apps. If captures go missing, set Pocket Zero to Unrestricted.",
                    value = if (battery) "OK" else "Check",
                    onClick = { runCatching { context.startActivity(NotificationAccess.batterySettingsIntent()) } },
                )
                ThinDivider()
            }
            item {
                Column(Modifier.padding(Spacing.screen)) {
                    SectionLabel("Test detection")
                    Spacer(Modifier.height(Spacing.sm))
                    Text(
                        "Posts a sample payment notification on this phone and checks that it travels through the whole pipeline. Nothing is saved.",
                        style = Pz.type.bodySmall, color = Pz.colors.secondary,
                    )
                    Spacer(Modifier.height(Spacing.md))
                    when {
                        awaiting -> Row(verticalAlignment = Alignment.CenterVertically) { ProgressLine(); Spacer(Modifier.width(Spacing.md)); Text("Listening…", style = Pz.type.bodySmall, color = Pz.colors.secondary) }
                        else -> PrimaryButton(
                            "Run test",
                            {
                                if (!canNotify && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                                else viewModel.runTest()
                            },
                            Modifier.fillMaxWidth(), enabled = access,
                        )
                    }
                    if (!access) Text("Turn on notification access first.", style = Pz.type.bodySmall, color = Pz.colors.tertiary, modifier = Modifier.padding(top = Spacing.sm))
                    outcome?.let { o ->
                        Spacer(Modifier.height(Spacing.md))
                        Column(Modifier.fillMaxWidth().border(0.75.dp, Pz.colors.divider, RoundedCornerShape(Radii.md)).padding(Spacing.md)) {
                            val r = o.result
                            if (r == null) {
                                Text("NO NOTIFICATION RECEIVED", style = Pz.type.label, color = Pz.colors.expense)
                                Text(
                                    "The test notification didn't reach Pocket Zero. Toggle notification access off and on, then try again. Check that notifications for Pocket Zero aren't blocked.",
                                    style = Pz.type.bodySmall, color = Pz.colors.secondary,
                                )
                            } else {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    AnimatedCheck(Modifier.size(28.dp), color = Pz.colors.income, trigger = o.at)
                                    Spacer(Modifier.width(Spacing.sm))
                                    Text("DETECTION WORKS", style = Pz.type.label, color = Pz.colors.income)
                                }
                                Spacer(Modifier.height(Spacing.sm))
                                ResultSummary(r)
                            }
                        }
                    }
                }
                ThinDivider()
            }
            item { SectionLabel("Recently processed", Modifier.padding(start = Spacing.screen, top = Spacing.lg, bottom = Spacing.sm)) }
            if (events.isEmpty()) item { Text("Nothing processed yet.", style = Pz.type.bodySmall, color = Pz.colors.secondary, modifier = Modifier.padding(horizontal = Spacing.screen)) }
            items(events, key = { it.id }) { e ->
                Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = 8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(SourceRegistry.displayName(e.sourcePackage), style = Pz.type.body, color = Pz.colors.primary)
                        Text(statusText(e.status).uppercase(), style = Pz.type.label, color = Pz.colors.secondary)
                    }
                    Text(Formatters.ago(e.receivedAt), style = Pz.type.label, color = Pz.colors.tertiary)
                }
            }
            item { Spacer(Modifier.height(120.dp)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourcesScreen(viewModel: AutomationViewModel, onBack: () -> Unit) {
    val sources by viewModel.sources.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Sources", onBack = onBack)
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Text(
                    "Only notifications from enabled apps are read. Messaging apps are included because bank SMS arrive as their notifications; " +
                        "Pocket Zero never asks for SMS permission.",
                    style = Pz.type.bodySmall, color = Pz.colors.secondary, modifier = Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.sm),
                )
            }
            items(sources, key = { it.packageName }) { src ->
                ToggleRow(
                    src.name, src.enabled, { viewModel.setSource(src.packageName, it) },
                    subtitle = src.typeLabel + if (src.captured > 0) " · ${src.captured} captured" else "",
                )
            }
            item {
                Column(Modifier.padding(Spacing.screen)) {
                    SecondaryButton("Add another app", { adding = true }, Modifier.fillMaxWidth())
                }
            }
            item { Spacer(Modifier.height(120.dp)) }
        }
    }
    if (adding) {
        val candidates = remember { viewModel.installedCandidates() }
        ModalBottomSheet(onDismissRequest = { adding = false }, containerColor = Pz.colors.surface) {
            Column(Modifier.navigationBarsPadding()) {
                SectionLabel("Choose an app that sends payment notifications", Modifier.padding(horizontal = Spacing.screen))
                LazyColumn(Modifier.fillMaxWidth().height(480.dp)) {
                    items(candidates, key = { it.first }) { (pkg, label) ->
                        SettingRow(label, subtitle = pkg, onClick = { viewModel.addCustomSource(pkg); adding = false })
                    }
                }
            }
        }
    }
}

@Composable
fun DuplicatesScreen(viewModel: AutomationViewModel, onBack: () -> Unit, onOpenTransaction: (String) -> Unit) {
    val log by viewModel.duplicateLog.collectAsStateWithLifecycle()
    val pending = log.filter { it.event.resolution == com.pocketzero.domain.models.DuplicateResolution.PENDING }
    val handled = log - pending.toSet()
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Duplicate detection", onBack = onBack)
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            item {
                Text(
                    "The same payment often arrives from your UPI app, your bank's app and a bank SMS. Pocket Zero keeps one entry. " +
                        "Matching references merge automatically; uncertain matches wait for you.",
                    style = Pz.type.bodySmall, color = Pz.colors.secondary, modifier = Modifier.padding(horizontal = Spacing.screen),
                )
            }
            if (pending.isNotEmpty()) item { SectionLabel("Needs your decision", Modifier.padding(start = Spacing.screen, top = Spacing.md)) }
            items(pending, key = { "p" + it.event.id }) { d ->
                DuplicateCard(d, { viewModel.confirmDuplicate(d.event.id) }, { viewModel.keepBoth(d.event.id) }, { viewModel.confirmTransfer(d.event.id) }, Modifier.padding(horizontal = Spacing.screen))
            }
            item { SectionLabel("History", Modifier.padding(start = Spacing.screen, top = Spacing.md)) }
            if (handled.isEmpty()) item { Text("No duplicates yet.", style = Pz.type.bodySmall, color = Pz.colors.secondary, modifier = Modifier.padding(horizontal = Spacing.screen)) }
            items(handled, key = { "h" + it.event.id }) { d ->
                Column(Modifier.padding(horizontal = Spacing.screen)) {
                    DuplicateCard(d, {}, {}, {})
                    d.existing?.let { tx ->
                        Text(
                            "OPEN TRANSACTION  ›", style = Pz.type.label, color = Pz.colors.secondary,
                            modifier = Modifier.clickable { onOpenTransaction(tx.id) }.padding(vertical = 8.dp),
                        )
                    }
                }
            }
            item { Spacer(Modifier.height(120.dp)) }
        }
    }
}
