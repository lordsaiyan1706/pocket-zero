package com.pocketzero.presentation.onboarding

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pocketzero.notification.NotificationAccess
import com.pocketzero.presentation.components.AnimatedCheck
import com.pocketzero.presentation.components.Chip
import com.pocketzero.presentation.components.DotMatrixText
import com.pocketzero.presentation.components.DotScanner
import com.pocketzero.presentation.components.PrimaryButton
import com.pocketzero.presentation.components.PulseDot
import com.pocketzero.presentation.components.SecondaryButton
import com.pocketzero.presentation.components.SectionLabel
import com.pocketzero.presentation.components.ToggleRow
import com.pocketzero.presentation.components.rememberReveal
import com.pocketzero.presentation.settings.AutomationViewModel
import com.pocketzero.presentation.settings.InputField
import com.pocketzero.presentation.settings.ResultSummary
import com.pocketzero.presentation.theme.Pz
import com.pocketzero.presentation.theme.Radii
import com.pocketzero.presentation.theme.Spacing
import com.pocketzero.utils.Formatters
import kotlinx.coroutines.launch

private data class Intro(val glyph: String, val line1: String, val line2: String, val body: String)

private val INTROS = listOf(
    Intro("₹", "Your money.", "Automatically accounted for.", "Payments you make are recorded from the notifications your apps already send. No typing every coffee."),
    Intro("+", "Every payment.", "Captured intelligently.", "UPI, cards, wallets and bank alerts are read on your phone, sorted into categories and kept in one quiet ledger."),
    Intro("1", "No duplicates.", "Just your actual spending.", "When your UPI app, your bank and an SMS all report the same payment, you see it once."),
)

private enum class Step { ACCESS, SOURCES, CURRENCY, BALANCE, CONFIRM }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OnboardingScreen(vm: OnboardingViewModel, automation: AutomationViewModel) {
    var stage by rememberSaveable { mutableIntStateOf(-1) } // -1 = intro pager, then Step ordinal
    BackHandler(enabled = stage >= 0) { stage -= 1 }
    Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        AnimatedContent(stage, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "onboarding") { s ->
            if (s < 0) IntroPager(onDone = { stage = 0 })
            else when (Step.entries[s]) {
                Step.ACCESS -> AccessStep(automation, onNext = { stage = 1 })
                Step.SOURCES -> SourcesStep(automation, onNext = { stage = 2 })
                Step.CURRENCY -> CurrencyStep(vm, onNext = { stage = 3 })
                Step.BALANCE -> BalanceStep(vm, onNext = { stage = 4 })
                Step.CONFIRM -> ConfirmStep(automation, onFinish = { on -> vm.finish(on) })
            }
        }
    }
}

@Composable
internal fun IntroPager(onDone: () -> Unit) {
    val pager = rememberPagerState { INTROS.size }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(Spacing.screen), verticalAlignment = Alignment.CenterVertically) {
            DotMatrixText("PZ", dot = 3.dp, gap = 1.dp)
            Spacer(Modifier.weight(1f))
            Text("SKIP", style = Pz.type.label, color = Pz.colors.secondary, modifier = Modifier.clickable(onClick = onDone).padding(12.dp))
        }
        HorizontalPager(pager, Modifier.weight(1f)) { page ->
            val intro = INTROS[page]
            val reveal = rememberReveal(page, 900)
            Column(Modifier.fillMaxSize().padding(horizontal = Spacing.screen), verticalArrangement = Arrangement.Center) {
                DotMatrixText(intro.glyph, dot = 14.dp, gap = 4.dp, reveal = reveal, offColor = Pz.colors.dotOff)
                Spacer(Modifier.height(Spacing.xxl))
                Text(intro.line1, style = Pz.type.display, color = Pz.colors.primary)
                Text(intro.line2, style = Pz.type.display, color = Pz.colors.secondary)
                Spacer(Modifier.height(Spacing.lg))
                Text(intro.body, style = Pz.type.body, color = Pz.colors.secondary)
            }
        }
        Row(Modifier.fillMaxWidth().padding(Spacing.screen), verticalAlignment = Alignment.CenterVertically) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(INTROS.size) { i ->
                    PulseDot(if (i == pager.currentPage) Pz.colors.primary else Pz.colors.tertiary, size = 6.dp, pulsing = false)
                }
            }
            Spacer(Modifier.weight(1f))
            PrimaryButton(if (pager.currentPage == INTROS.lastIndex) "Set up" else "Next", {
                if (pager.currentPage == INTROS.lastIndex) onDone() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) }
            })
        }
    }
}

@Composable
private fun StepFrame(index: Int, title: String, body: String, content: @Composable () -> Unit, actions: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Spacing.screen)) {
            Spacer(Modifier.height(Spacing.xl))
            SectionLabel("Step ${index + 1} of ${Step.entries.size}")
            Spacer(Modifier.height(Spacing.md))
            Text(title, style = Pz.type.display, color = Pz.colors.primary)
            Spacer(Modifier.height(Spacing.md))
            Text(body, style = Pz.type.body, color = Pz.colors.secondary)
            Spacer(Modifier.height(Spacing.lg))
            content()
        }
        Column(Modifier.fillMaxWidth().padding(Spacing.screen), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) { actions() }
    }
}

@Composable
private fun AccessStep(automation: AutomationViewModel, onNext: () -> Unit) {
    val context = LocalContext.current
    val access by automation.access.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) { automation.refresh(); onPauseOrDispose { } }
    StepFrame(
        0, "Allow notification access",
        "Pocket Zero records payments by reading the notifications your payment, bank and messaging apps post. Android asks you to confirm this in Settings.",
        content = {
            val points = listOf(
                "Only apps you choose in the next step are read. Everything else is ignored.",
                "Reading happens on this phone. Nothing is uploaded; there is no account.",
                "It only sees payments that apps actually notify you about. It can't access your bank account.",
                "You can turn it off at any time in Android Settings.",
            )
            points.forEach { p ->
                Row(Modifier.padding(vertical = 6.dp)) {
                    Text("•", style = Pz.type.body, color = Pz.colors.accent)
                    Spacer(Modifier.width(Spacing.sm))
                    Text(p, style = Pz.type.body, color = Pz.colors.primary)
                }
            }
            Spacer(Modifier.height(Spacing.lg))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (access) AnimatedCheck(Modifier.size(28.dp), color = Pz.colors.income) else PulseDot(Pz.colors.accent, size = 8.dp)
                Spacer(Modifier.width(Spacing.sm))
                Text(if (access) "ACCESS GRANTED" else "NOT GRANTED YET", style = Pz.type.label, color = if (access) Pz.colors.income else Pz.colors.secondary)
            }
        },
        actions = {
            if (access) PrimaryButton("Continue", onNext, Modifier.fillMaxWidth())
            else {
                PrimaryButton("Open Settings", {
                    runCatching { context.startActivity(NotificationAccess.settingsIntent(context)) }
                        .onFailure { context.startActivity(NotificationAccess.fallbackSettingsIntent()) }
                }, Modifier.fillMaxWidth())
                SecondaryButton("Skip, I'll add payments manually", onNext, Modifier.fillMaxWidth(), color = Pz.colors.secondary)
            }
        },
    )
}

@Composable
private fun SourcesStep(automation: AutomationViewModel, onNext: () -> Unit) {
    val sources by automation.sources.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f)) {
            item {
                Column(Modifier.padding(horizontal = Spacing.screen)) {
                    Spacer(Modifier.height(Spacing.xl))
                    SectionLabel("Step 2 of ${Step.entries.size}")
                    Spacer(Modifier.height(Spacing.md))
                    Text("Choose your sources", style = Pz.type.display, color = Pz.colors.primary)
                    Spacer(Modifier.height(Spacing.md))
                    Text(
                        "Notifications from these apps are checked for payments. Messaging apps carry your bank SMS; no SMS permission is needed. You can change this later.",
                        style = Pz.type.body, color = Pz.colors.secondary,
                    )
                    Spacer(Modifier.height(Spacing.md))
                }
            }
            items(sources, key = { it.packageName }) { s -> ToggleRow(s.name, s.enabled, { automation.setSource(s.packageName, it) }, subtitle = s.typeLabel) }
        }
        PrimaryButton("Continue", onNext, Modifier.fillMaxWidth().padding(Spacing.screen))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CurrencyStep(vm: OnboardingViewModel, onNext: () -> Unit) {
    val currency by vm.currency.collectAsStateWithLifecycle()
    StepFrame(2, "Your currency", "Totals are shown in this currency. Payments in other currencies are kept but not added to totals.", content = {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Formatters.supportedCurrencies.forEach { c -> Chip("${Formatters.symbol(c).trim()}  $c", c == currency, { vm.setCurrency(c) }) }
        }
    }, actions = { PrimaryButton("Continue", onNext, Modifier.fillMaxWidth()) })
}

@Composable
private fun BalanceStep(vm: OnboardingViewModel, onNext: () -> Unit) {
    val balance by vm.balance.collectAsStateWithLifecycle()
    val currency by vm.currency.collectAsStateWithLifecycle()
    StepFrame(3, "Starting balance", "Optional. If you add your current balance, Home shows an estimate that follows your recorded income and spending.", content = {
        InputField(balance, vm::setBalance, "${Formatters.symbol(currency)}0.00", KeyboardType.Decimal, mono = true)
    }, actions = {
        PrimaryButton(if (balance.isEmpty()) "Skip" else "Continue", onNext, Modifier.fillMaxWidth())
    })
}

@Composable
private fun ConfirmStep(automation: AutomationViewModel, onFinish: (Boolean) -> Unit) {
    val access by automation.access.collectAsStateWithLifecycle()
    val awaiting by automation.awaitingTest.collectAsStateWithLifecycle()
    val outcome by automation.testOutcome.collectAsStateWithLifecycle()
    val canNotify by automation.canNotify.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) { automation.refresh(); onPauseOrDispose { } }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> automation.refresh(); if (granted) automation.runTest() }
    StepFrame(
        4, if (access) "Ready when you are" else "Manual mode",
        if (access) "Automation turns on when you start. Run a quick test to see a sample payment notification being detected. Nothing is saved."
        else "Notification access is off, so payments won't be captured automatically. You can turn it on later in Settings.",
        content = {
            if (access) {
                Column(Modifier.fillMaxWidth().border(0.75.dp, Pz.colors.divider, RoundedCornerShape(Radii.md)).padding(Spacing.md)) {
                    SectionLabel("Detection test")
                    Spacer(Modifier.height(Spacing.sm))
                    Text(
                        "To post the test, Android may ask whether Pocket Zero can show notifications. It is used only for this test.",
                        style = Pz.type.bodySmall, color = Pz.colors.secondary,
                    )
                    Spacer(Modifier.height(Spacing.md))
                    when {
                        awaiting -> Row(verticalAlignment = Alignment.CenterVertically) { DotScanner(); Spacer(Modifier.width(Spacing.md)); Text("Listening…", style = Pz.type.bodySmall, color = Pz.colors.secondary) }
                        else -> SecondaryButton("Run test", {
                            if (!canNotify && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) permission.launch(Manifest.permission.POST_NOTIFICATIONS) else automation.runTest()
                        }, Modifier.fillMaxWidth())
                    }
                    outcome?.let { o ->
                        Spacer(Modifier.height(Spacing.md))
                        if (o.result == null) {
                            Text("The test notification didn't arrive. Try toggling notification access off and on.", style = Pz.type.bodySmall, color = Pz.colors.expense)
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                AnimatedCheck(Modifier.size(28.dp), color = Pz.colors.income, trigger = o.at)
                                Spacer(Modifier.width(Spacing.sm))
                                Text("DETECTION WORKS", style = Pz.type.label, color = Pz.colors.income)
                            }
                            Spacer(Modifier.height(Spacing.sm))
                            ResultSummary(o.result)
                        }
                    }
                }
            }
        },
        actions = { PrimaryButton(if (access) "Start automation" else "Start", { onFinish(access) }, Modifier.fillMaxWidth()) },
    )
}
