package com.pocketzero.presentation.navigation

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import com.pocketzero.presentation.theme.Durations
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.border
import com.pocketzero.presentation.theme.pressTransform
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.pocketzero.data.repositories.ActivityKind
import com.pocketzero.presentation.activity.ActivityScreen
import com.pocketzero.presentation.add.EntrySheet
import com.pocketzero.presentation.components.AppIcon
import com.pocketzero.presentation.components.ThinDivider
import com.pocketzero.presentation.detail.DetailScreen
import com.pocketzero.presentation.home.HomeScreen
import com.pocketzero.presentation.insights.InsightsScreen
import com.pocketzero.presentation.settings.AutomationScreen
import com.pocketzero.presentation.settings.DuplicatesScreen
import com.pocketzero.presentation.settings.IdentityScreen
import com.pocketzero.presentation.settings.PrivacyScreen
import com.pocketzero.presentation.settings.SettingsDestination
import com.pocketzero.presentation.settings.SettingsScreen
import com.pocketzero.presentation.settings.SimulatorScreen
import com.pocketzero.presentation.settings.SourcesScreen
import com.pocketzero.presentation.splits.ExpenseEditorScreen
import com.pocketzero.presentation.splits.FriendDetailScreen
import com.pocketzero.presentation.splits.GroupDetailScreen
import com.pocketzero.presentation.splits.GroupFormScreen
import com.pocketzero.presentation.splits.SettleUpScreen
import com.pocketzero.presentation.splits.SettlementHistoryScreen
import com.pocketzero.presentation.splits.SimplifyDebtsScreen
import com.pocketzero.presentation.splits.SplitExpenseDetailScreen
import com.pocketzero.presentation.splits.SplitsDashboardScreen
import com.pocketzero.presentation.splits.SplitsNav
import com.pocketzero.presentation.splits.SplitsViewModel
import androidx.compose.runtime.LaunchedEffect
import com.pocketzero.presentation.theme.Pz
import com.pocketzero.presentation.theme.Radii
import kotlinx.coroutines.launch

object Routes {
    const val HOME = "home"
    const val ACTIVITY = "activity?kind={kind}&category={category}&from={from}&to={to}"
    const val MERCHANT = "merchant/{key}"
    const val INSIGHTS = "insights"
    const val SETTINGS = "settings"
    const val TX = "tx/{id}"
    const val ACCOUNT = "account/{id}"
    const val SPLITS = "splits"
    const val GROUP = "splits/group/{id}"
    const val GROUP_NEW = "splits/group-new"
    const val GROUP_SETTINGS = "splits/group/{id}/settings"
    const val FRIEND = "splits/friend/{id}"
    const val SPLIT_EXPENSE = "splits/expense/{id}"
    const val EDITOR = "splits/editor?id={id}&groupId={groupId}&friendId={friendId}&txId={txId}"
    const val SETTLE = "splits/settle?groupId={groupId}&from={from}&to={to}&amount={amount}&txId={txId}&currency={currency}"
    const val HISTORY = "splits/history?groupId={groupId}"
    const val SIMPLIFY = "splits/simplify/{groupId}"
    fun editor(id: String? = null, groupId: String? = null, friendId: String? = null, txId: String? = null) =
        "splits/editor?" + listOfNotNull(id?.let { "id=$it" }, groupId?.let { "groupId=$it" }, friendId?.let { "friendId=$it" }, txId?.let { "txId=$it" }).joinToString("&")
    fun settle(groupId: String? = null, from: String? = null, to: String? = null, amount: Long? = null, txId: String? = null, currency: String? = null) =
        "splits/settle?" + listOfNotNull(groupId?.let { "groupId=$it" }, from?.let { "from=$it" }, to?.let { "to=$it" }, amount?.let { "amount=$it" }, txId?.let { "txId=$it" }, currency?.let { "currency=$it" }).joinToString("&")
    fun activity(kind: ActivityKind? = null) = if (kind == null) "activity" else "activity?kind=${kind.name}"
    /** Activity filtered to one category in one period (from Insights): dates as yyyy-MM-dd, inclusive. */
    fun activityFor(categoryId: String, from: java.time.LocalDate, to: java.time.LocalDate) =
        "activity?category=${android.net.Uri.encode(categoryId)}&from=$from&to=$to"
    fun merchant(key: String) = "merchant/${android.net.Uri.encode(key)}"
    fun tx(id: String) = "tx/$id"
    fun account(id: String) = "account/$id"
    fun settings(d: SettingsDestination) = "settings/${d.name.lowercase()}"
}

private data class Tab(val route: String, val navRoute: String, val label: String, val icon: String)

private val TABS = listOf(
    Tab(Routes.HOME, Routes.HOME, "Home", "home"),
    Tab(Routes.ACTIVITY, Routes.activity(), "Activity", "activity"),
    Tab(Routes.SPLITS, Routes.SPLITS, "Splits", "people"),
    Tab(Routes.INSIGHTS, Routes.INSIGHTS, "Insights", "insights"),
    Tab(Routes.SETTINGS, Routes.SETTINGS, "Settings", "settings"),
)

@Composable
fun MainNavigation() {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    val showBar = TABS.any { it.route == route }
    var adding by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val message: (String) -> Unit = { m -> scope.launch { snackbar.showSnackbar(m) } }
    val reduced = Pz.reducedMotion
    val splitsVm: SplitsViewModel = hiltViewModel()
    LaunchedEffect(Unit) { splitsVm.messages.collect { message(it) } }
    val splitsNav = remember(nav) {
        object : SplitsNav {
            override fun group(id: String) = nav.navigate("splits/group/$id")
            override fun newGroup() = nav.navigate(Routes.GROUP_NEW)
            override fun friend(id: String) = nav.navigate("splits/friend/$id")
            override fun addExpense(groupId: String?, friendId: String?, transactionId: String?) = nav.navigate(Routes.editor(groupId = groupId, friendId = friendId, txId = transactionId))
            override fun expense(id: String) = nav.navigate("splits/expense/$id")
            override fun settle(groupId: String?, from: String?, to: String?, amount: Long?, transactionId: String?, currency: String?) = nav.navigate(Routes.settle(groupId, from, to, amount, transactionId, currency))
            override fun groupSettings(id: String) = nav.navigate("splits/group/$id/settings")
            override fun history(groupId: String?) = nav.navigate("splits/history" + (groupId?.let { "?groupId=$it" } ?: ""))
            override fun simplify(groupId: String) = nav.navigate("splits/simplify/$groupId")
            override fun back() { nav.popBackStack() }
        }
    }

    Scaffold(
        containerColor = Pz.colors.background,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = { if (showBar) BottomBar(route, nav) },
        floatingActionButton = {
            if (route == Routes.HOME || route == Routes.ACTIVITY) AddButton { adding = true }
        },
    ) { padding ->
        NavHost(
            nav, startDestination = Routes.HOME,
            modifier = Modifier.fillMaxSize().padding(bottom = padding.calculateBottomPadding()),
            enterTransition = { fadeIn() }, exitTransition = { fadeOut() },
        ) {
            composable(Routes.HOME) {
                HomeScreen(
                    hiltViewModel(),
                    onOpenTransaction = { nav.navigate(Routes.tx(it)) },
                    onSeeAll = { nav.navigateTab(Routes.activity()) },
                    onOpenReview = { nav.navigate(Routes.activity(ActivityKind.PENDING)) { launchSingleTop = true } },
                    onOpenSettings = { nav.navigateTab(Routes.SETTINGS) },
                    onOpenAutomation = { nav.navigate(Routes.settings(SettingsDestination.AUTOMATION)) },
                    onOpenSms = { nav.navigate(Routes.settings(SettingsDestination.SMS)) },
                )
            }
            composable(
                Routes.ACTIVITY,
                arguments = listOf("kind", "category", "from", "to").map { n -> navArgument(n) { type = NavType.StringType; nullable = true; defaultValue = null } },
            ) { entry ->
                val kind = entry.arguments?.getString("kind")?.let { k -> ActivityKind.entries.firstOrNull { it.name == k } }
                val category = entry.arguments?.getString("category")
                fun date(k: String) = entry.arguments?.getString(k)?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }
                ActivityScreen(
                    hiltViewModel(), kind, initialCategory = category, initialFrom = date("from"), initialTo = date("to"), onOpenTransaction = { nav.navigate(Routes.tx(it)) },
                    onOpenSplitExpense = { nav.navigate("splits/expense/$it") }, onOpenPayments = { nav.navigate("splits/history") },
                )
            }
            composable(Routes.INSIGHTS) {
                InsightsScreen(
                    hiltViewModel(), onOpenTransaction = { nav.navigate(Routes.tx(it)) }, onOpenMerchant = { nav.navigate(Routes.merchant(it)) },
                    onOpenCategory = { cat, cycle -> nav.navigate(Routes.activityFor(cat, cycle.start, cycle.endInclusive)) },
                    onOpenRefunds = { nav.navigate(Routes.settings(SettingsDestination.REFUNDS)) },
                )
            }
            composable(Routes.MERCHANT, arguments = listOf(navArgument("key") { type = NavType.StringType })) {
                com.pocketzero.presentation.insights.MerchantScreen(hiltViewModel(), onBack = { nav.popBackStack() }, onOpenTransaction = { nav.navigate(Routes.tx(it)) })
            }
            composable(Routes.SETTINGS) {
                SettingsScreen(
                    hiltViewModel(),
                    onNavigate = { nav.navigate(Routes.settings(it)) },
                    onDataDeleted = { message("All local data deleted") },
                    onMessage = message,
                )
            }
            composable(
                Routes.TX, arguments = listOf(navArgument("id") { type = NavType.StringType }),
                // The detail lifts into place from the list (a short rise and fade); reversed on the way back.
                enterTransition = {
                    if (reduced) fadeIn(tween(Durations.STANDARD))
                    else fadeIn(tween(Durations.EMPHASIZED)) + slideInVertically(tween(Durations.EMPHASIZED, easing = FastOutSlowInEasing)) { it / 14 } +
                        scaleIn(tween(Durations.EMPHASIZED, easing = FastOutSlowInEasing), initialScale = 0.98f)
                },
                popExitTransition = {
                    if (reduced) fadeOut(tween(Durations.QUICK))
                    else fadeOut(tween(Durations.STANDARD)) + slideOutVertically(tween(Durations.STANDARD)) { it / 18 } + scaleOut(tween(Durations.STANDARD), targetScale = 0.98f)
                },
            ) {
                DetailScreen(
                    hiltViewModel(), onBack = { nav.popBackStack() }, onOpenTransaction = { nav.navigate(Routes.tx(it)) },
                    onSplit = { nav.navigate(Routes.editor(txId = it)) },
                    onOpenSplit = { id -> if (id.isEmpty()) nav.navigate("splits/history") else nav.navigate("splits/expense/$id") },
                    onSettle = { nav.navigate(Routes.settle(txId = it)) },
                    onOpenAccount = { nav.navigate(Routes.account(it)) },
                )
            }
            composable(Routes.SPLITS) { SplitsDashboardScreen(splitsVm, splitsNav) }
            composable(Routes.GROUP, arguments = listOf(navArgument("id") { type = NavType.StringType })) { e ->
                GroupDetailScreen(splitsVm, e.arguments!!.getString("id")!!, splitsNav)
            }
            composable(Routes.GROUP_NEW) {
                GroupFormScreen(splitsVm, null, splitsNav, onCreated = { id -> nav.navigate("splits/group/$id") { popUpTo(Routes.GROUP_NEW) { inclusive = true } } })
            }
            composable(Routes.GROUP_SETTINGS, arguments = listOf(navArgument("id") { type = NavType.StringType })) { e ->
                GroupFormScreen(splitsVm, e.arguments!!.getString("id")!!, splitsNav, onCreated = {})
            }
            composable(Routes.FRIEND, arguments = listOf(navArgument("id") { type = NavType.StringType })) { e ->
                FriendDetailScreen(splitsVm, e.arguments!!.getString("id")!!, splitsNav)
            }
            composable(Routes.SPLIT_EXPENSE, arguments = listOf(navArgument("id") { type = NavType.StringType })) { e ->
                val id = e.arguments!!.getString("id")!!
                SplitExpenseDetailScreen(splitsVm, id, splitsNav, onEdit = { nav.navigate(Routes.editor(id = id)) }, onOpenTransaction = { nav.navigate(Routes.tx(it)) })
            }
            composable(Routes.EDITOR, arguments = listOf("id", "groupId", "friendId", "txId").map { navArgument(it) { type = NavType.StringType; nullable = true; defaultValue = null } }) { e ->
                val a = e.arguments!!
                ExpenseEditorScreen(splitsVm, a.getString("id"), a.getString("groupId"), a.getString("friendId"), a.getString("txId"),
                    onDone = { message("Expense saved"); nav.popBackStack() }, onBack = { nav.popBackStack() })
            }
            composable(Routes.SETTLE, arguments = listOf("groupId", "from", "to", "amount", "txId", "currency").map { navArgument(it) { type = NavType.StringType; nullable = true; defaultValue = null } }) { e ->
                val a = e.arguments!!
                SettleUpScreen(splitsVm, a.getString("groupId"), a.getString("from"), a.getString("to"), a.getString("amount")?.toLongOrNull(), a.getString("txId"), a.getString("currency"),
                    onDone = { nav.popBackStack() }, onBack = { nav.popBackStack() })
            }
            composable(Routes.HISTORY, arguments = listOf(navArgument("groupId") { type = NavType.StringType; nullable = true; defaultValue = null })) { e ->
                SettlementHistoryScreen(splitsVm, e.arguments?.getString("groupId"), onBack = { nav.popBackStack() })
            }
            composable(Routes.SIMPLIFY, arguments = listOf(navArgument("groupId") { type = NavType.StringType })) { e ->
                SimplifyDebtsScreen(splitsVm, e.arguments!!.getString("groupId")!!, splitsNav)
            }
            composable(Routes.settings(SettingsDestination.AUTOMATION)) { AutomationScreen(hiltViewModel(), onBack = { nav.popBackStack() }) }
            composable(Routes.settings(SettingsDestination.SOURCES)) { SourcesScreen(hiltViewModel(), onBack = { nav.popBackStack() }) }
            composable(Routes.settings(SettingsDestination.DUPLICATES)) {
                DuplicatesScreen(hiltViewModel(), onBack = { nav.popBackStack() }, onOpenTransaction = { nav.navigate(Routes.tx(it)) })
            }
            composable(Routes.settings(SettingsDestination.IDENTITY)) { IdentityScreen(hiltViewModel(), onBack = { nav.popBackStack() }) }
            composable(Routes.settings(SettingsDestination.PRIVACY)) { PrivacyScreen(hiltViewModel(), onBack = { nav.popBackStack() }) }
            composable(Routes.settings(SettingsDestination.SIMULATOR)) { SimulatorScreen(hiltViewModel(), onBack = { nav.popBackStack() }) }
            composable(Routes.settings(SettingsDestination.SMS)) {
                com.pocketzero.presentation.settings.SmsScreen(hiltViewModel(), onBack = { nav.popBackStack() })
            }
            composable(Routes.settings(SettingsDestination.REFUNDS)) {
                com.pocketzero.presentation.review.RefundsReviewScreen(hiltViewModel(), onBack = { nav.popBackStack() }, onOpenTransaction = { nav.navigate(Routes.tx(it)) })
            }
            composable(Routes.settings(SettingsDestination.PENDING)) {
                com.pocketzero.presentation.review.PendingPaymentsScreen(hiltViewModel(), onBack = { nav.popBackStack() })
            }
            composable(Routes.settings(SettingsDestination.ACCOUNTS)) {
                com.pocketzero.presentation.accounts.AccountsScreen(hiltViewModel(), onBack = { nav.popBackStack() }, onOpen = { nav.navigate(Routes.account(it)) })
            }
            composable(Routes.ACCOUNT, arguments = listOf(navArgument("id") { type = NavType.StringType })) {
                com.pocketzero.presentation.accounts.AccountDetailScreen(hiltViewModel(), onBack = { nav.popBackStack() }, onOpenTransaction = { nav.navigate(Routes.tx(it)) })
            }
            composable(Routes.settings(SettingsDestination.CARD_BILLS)) {
                com.pocketzero.presentation.settings.CardBillsScreen(hiltViewModel(), onBack = { nav.popBackStack() })
            }
            composable(Routes.settings(SettingsDestination.STATEMENT_IMPORT)) {
                com.pocketzero.presentation.settings.StatementImportScreen(hiltViewModel(), onBack = { nav.popBackStack() })
            }
        }
    }
    if (adding) EntrySheet(editId = null, onDismiss = { adding = false })
}

private fun NavHostController.navigateTab(route: String) = navigate(route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

@Composable
private fun BottomBar(current: String?, nav: NavHostController) {
    val haptics = LocalHapticFeedback.current
    val m = com.pocketzero.presentation.theme.Pz.materials
    Column(Modifier.fillMaxWidth().background(Pz.colors.background)) {
        // Bevelled top edge: a shade line under a light line, as if the bar is a separate raised plate.
        Box(Modifier.fillMaxWidth().height(1.dp).background(m.edgeShade))
        Box(Modifier.fillMaxWidth().height(1.dp).background(m.edgeLight))
        val selectedIndex = TABS.indexOfFirst { it.route == current }.coerceAtLeast(0)
        val slide by androidx.compose.animation.core.animateFloatAsState(selectedIndex.toFloat(), com.pocketzero.presentation.theme.Tactile.spring(), label = "tab")
        val accent = Pz.colors.accent
        Box(Modifier.fillMaxWidth().navigationBarsPadding().height(64.dp)) {
        // Active-tab indicator: a short coral rule that glides to the selected tab.
        androidx.compose.foundation.Canvas(Modifier.matchParentSize()) {
            val w = size.width / TABS.size
            val cx = w * slide + w / 2
            drawLine(accent, androidx.compose.ui.geometry.Offset(cx - 9.dp.toPx(), 2.dp.toPx()), androidx.compose.ui.geometry.Offset(cx + 9.dp.toPx(), 2.dp.toPx()), 2.dp.toPx(), androidx.compose.ui.graphics.StrokeCap.Round)
        }
        Row(Modifier.fillMaxWidth().height(64.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            TABS.forEach { tab ->
                val selected = current == tab.route
                val color by animateColorAsState(if (selected) Pz.colors.primary else Pz.colors.tertiary, label = "tab")
                Column(
                    Modifier
                        .weight(1f)
                        .clickable(role = Role.Tab) {
                            if (!selected) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                nav.navigateTab(tab.navRoute)
                            }
                        }
                        .semantics { this.selected = selected; contentDescription = tab.label }
                        .padding(top = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    AppIcon(tab.icon, size = 22.dp, color = color)
                    Spacer(Modifier.height(4.dp))
                    Text(tab.label, style = Pz.type.bodySmall.copy(fontSize = Pz.type.label.fontSize), color = color)
                }
            }
        }
        }
    }
}

@Composable
private fun AddButton(onClick: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    Box(
        Modifier
            .size(56.dp)
            .clip(RoundedCornerShape(Radii.pill))
            .background(Pz.colors.primary)
            .clickable(role = Role.Button) { haptics.performHapticFeedback(HapticFeedbackType.LongPress); onClick() }
            .semantics { contentDescription = "Add transaction" },
        contentAlignment = Alignment.Center,
    ) { AppIcon("plus", size = 24.dp, color = Pz.colors.background) }
}
