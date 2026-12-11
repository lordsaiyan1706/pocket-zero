package com.pocketzero.presentation.navigation

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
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
import com.pocketzero.presentation.components.PixelIcon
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
import com.pocketzero.presentation.theme.Pz
import com.pocketzero.presentation.theme.Radii
import kotlinx.coroutines.launch

object Routes {
    const val HOME = "home"
    const val ACTIVITY = "activity?kind={kind}"
    const val INSIGHTS = "insights"
    const val SETTINGS = "settings"
    const val TX = "tx/{id}"
    fun activity(kind: ActivityKind? = null) = if (kind == null) "activity" else "activity?kind=${kind.name}"
    fun tx(id: String) = "tx/$id"
    fun settings(d: SettingsDestination) = "settings/${d.name.lowercase()}"
}

private data class Tab(val route: String, val navRoute: String, val label: String, val icon: String)

private val TABS = listOf(
    Tab(Routes.HOME, Routes.HOME, "Home", "home"),
    Tab(Routes.ACTIVITY, Routes.activity(), "Activity", "activity"),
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
                )
            }
            composable(Routes.ACTIVITY, arguments = listOf(navArgument("kind") { type = NavType.StringType; nullable = true; defaultValue = null })) { entry ->
                val kind = entry.arguments?.getString("kind")?.let { k -> ActivityKind.entries.firstOrNull { it.name == k } }
                ActivityScreen(hiltViewModel(), kind, onOpenTransaction = { nav.navigate(Routes.tx(it)) })
            }
            composable(Routes.INSIGHTS) { InsightsScreen(hiltViewModel()) }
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
                enterTransition = { slideInHorizontally { it / 4 } + fadeIn() }, popExitTransition = { slideOutHorizontally { it / 4 } + fadeOut() },
            ) {
                DetailScreen(hiltViewModel(), onBack = { nav.popBackStack() }, onOpenTransaction = { nav.navigate(Routes.tx(it)) })
            }
            composable(Routes.settings(SettingsDestination.AUTOMATION)) { AutomationScreen(hiltViewModel(), onBack = { nav.popBackStack() }) }
            composable(Routes.settings(SettingsDestination.SOURCES)) { SourcesScreen(hiltViewModel(), onBack = { nav.popBackStack() }) }
            composable(Routes.settings(SettingsDestination.DUPLICATES)) {
                DuplicatesScreen(hiltViewModel(), onBack = { nav.popBackStack() }, onOpenTransaction = { nav.navigate(Routes.tx(it)) })
            }
            composable(Routes.settings(SettingsDestination.IDENTITY)) { IdentityScreen(hiltViewModel(), onBack = { nav.popBackStack() }) }
            composable(Routes.settings(SettingsDestination.PRIVACY)) { PrivacyScreen(hiltViewModel(), onBack = { nav.popBackStack() }) }
            composable(Routes.settings(SettingsDestination.SIMULATOR)) { SimulatorScreen(hiltViewModel(), onBack = { nav.popBackStack() }) }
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
    Column(Modifier.fillMaxWidth().background(Pz.colors.background)) {
        ThinDivider()
        Row(Modifier.fillMaxWidth().navigationBarsPadding().height(64.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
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
                    PixelIcon(tab.icon, size = 18.dp, color = color)
                    Spacer(Modifier.height(6.dp))
                    Text(tab.label.uppercase(), style = Pz.type.label.copy(letterSpacing = Pz.type.label.letterSpacing * 0.6f), color = color)
                    Spacer(Modifier.height(4.dp))
                    Box(Modifier.size(3.dp).clip(RoundedCornerShape(Radii.pill)).background(if (selected) Pz.colors.accent else Pz.colors.background))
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
    ) { PixelIcon("plus", size = 16.dp, color = Pz.colors.background) }
}
