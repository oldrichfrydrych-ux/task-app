package cz.olda.tasks.ui.nav

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import androidx.lifecycle.viewmodel.compose.viewModel
import cz.olda.tasks.ui.AppViewModelProvider
import cz.olda.tasks.ui.theme.AppMotion
import cz.olda.tasks.ui.theme.LocalAnimationsEnabled
import cz.olda.tasks.ui.Destination
import cz.olda.tasks.ui.focus.FocusScreen
import cz.olda.tasks.ui.focus.FocusViewModel
import cz.olda.tasks.ui.focus.RunningChipHost
import cz.olda.tasks.ui.inbox.InboxScreen
import cz.olda.tasks.ui.lists.ListDetailScreen
import cz.olda.tasks.ui.lists.ListsScreen
import cz.olda.tasks.ui.search.SearchScreen
import cz.olda.tasks.ui.settings.SettingsScreen
import cz.olda.tasks.ui.settings.ThemeEditorScreen
import cz.olda.tasks.ui.task.TaskDetailScreen
import cz.olda.tasks.ui.stats.StatsScreen
import cz.olda.tasks.ui.today.TodayScreen
import cz.olda.tasks.ui.upcoming.UpcomingScreen

object Routes {
    const val LIST = "list/{listId}"
    const val TASK = "task/{taskId}"
    const val SEARCH = "search"
    const val SETTINGS = "settings"
    const val THEME_EDITOR = "theme-editor"
    const val STATS = "stats"

    fun list(id: Long) = "list/$id"
    fun task(id: Long) = "task/$id"
}

/**
 * Goes to a top-level tab the way the bottom bar does: back to the graph start first, so tabs never
 * pile up on the back stack, and each tab keeps the state it was left in.
 */
fun NavController.openTab(destination: Destination) {
    navigate(destination.route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/**
 * The five top-level routes plus list, task and search. The graph always starts on
 * Today: a start that followed the restored tab would break popping to the start.
 */
@Composable
fun AppNavHost(
    navController: NavHostController,
    modifier: Modifier = Modifier,
) {
    val animate = LocalAnimationsEnabled.current
    // In bar order, which is also the order the eye expects them to move in.
    val tabs = remember { Destination.entries.map { it.route } }

    // The task a Focus button on task detail asked to start on. The Focus tab is a plain route, so
    // this travels beside the navigation rather than in it; it is cleared when the tab is left, so
    // a later visit from the bar opens on nothing.
    var focusTaskId by remember { mutableStateOf<Long?>(null) }

    val betweenTabs: AnimatedContentTransitionScope<NavBackStackEntry>.() -> Boolean = {
        initialState.destination.route in tabs && targetState.destination.route in tabs
    }

    /** +1 moving along the bar to the right, -1 to the left. */
    val tabDirection: AnimatedContentTransitionScope<NavBackStackEntry>.() -> Int = {
        val from = tabs.indexOf(initialState.destination.route)
        val to = tabs.indexOf(targetState.destination.route)
        if (to >= from) 1 else -1
    }

    NavHost(
        navController = navController,
        startDestination = Destination.Today.route,
        modifier = modifier,
        enterTransition = {
            when {
                !animate -> EnterTransition.None
                betweenTabs() -> slideInHorizontally(AppMotion.spatialOffset()) { tabDirection() * it / TabTravel } +
                    fadeIn(AppMotion.effects())
                else -> slideInHorizontally(AppMotion.spatialOffset()) { it } + fadeIn(AppMotion.effects())
            }
        },
        exitTransition = {
            when {
                !animate -> ExitTransition.None
                betweenTabs() -> slideOutHorizontally(AppMotion.spatialOffset()) { -tabDirection() * it / TabTravel } +
                    fadeOut(AppMotion.effects())
                // The screen being left steps back a quarter rather than leaving entirely,
                // so it reads as staying behind the one that arrives.
                else -> slideOutHorizontally(AppMotion.spatialOffset()) { -it / 4 } + fadeOut(AppMotion.effects())
            }
        },
        popEnterTransition = {
            when {
                !animate -> EnterTransition.None
                betweenTabs() -> slideInHorizontally(AppMotion.spatialOffset()) { tabDirection() * it / TabTravel } +
                    fadeIn(AppMotion.effects())
                else -> slideInHorizontally(AppMotion.spatialOffset()) { -it / 4 } + fadeIn(AppMotion.effects())
            }
        },
        popExitTransition = {
            when {
                !animate -> ExitTransition.None
                betweenTabs() -> slideOutHorizontally(AppMotion.spatialOffset()) { -tabDirection() * it / TabTravel } +
                    fadeOut(AppMotion.effects())
                else -> slideOutHorizontally(AppMotion.spatialOffset()) { it } + fadeOut(AppMotion.effects())
            }
        },
    ) {
        composable(Destination.Today.route) {
            // The chip belongs to the focus screen's state, not Today's, so it has its own ViewModel and
            // Today is only handed the slot it sits in.
            val focus: FocusViewModel = viewModel(factory = AppViewModelProvider.Factory)
            TodayScreen(
                viewModel = viewModel(factory = AppViewModelProvider.Factory),
                onOpenTask = { navController.navigate(Routes.task(it)) },
                focusChip = {
                    RunningChipHost(focus, onClick = { navController.openTab(Destination.Focus) })
                },
            )
        }
        composable(Destination.Upcoming.route) {
            UpcomingScreen(
                viewModel = viewModel(factory = AppViewModelProvider.Factory),
                onOpenTask = { navController.navigate(Routes.task(it)) },
            )
        }
        composable(Destination.Inbox.route) {
            InboxScreen(
                viewModel = viewModel(factory = AppViewModelProvider.Factory),
                onOpenTask = { navController.navigate(Routes.task(it)) },
            )
        }
        composable(Destination.Lists.route) {
            ListsScreen(
                viewModel = viewModel(factory = AppViewModelProvider.Factory),
                onOpenList = { navController.navigate(Routes.list(it)) },
                onOpenSearch = { navController.navigate(Routes.SEARCH) },
                onOpenSettings = { navController.navigate(Routes.SETTINGS) },
            )
        }
        // Opened from the tab, the chip on Today, or a task's Focus button. A task that no longer
        // exists is handled by the ViewModel: the start face names nothing and a start writes no task.
        composable(Destination.Focus.route) {
            val focus: FocusViewModel = viewModel(factory = AppViewModelProvider.Factory)
            // Handed over once, and never handed back. The ViewModel belongs to the Focus entry and
            // outlives a tab switch; this composable does not. Clearing the task in an `onDispose`
            // ran on every tab switch, and the return trip then called `openFor(null)` - so a glance
            // at Today left the start face no longer naming the task his Focus button had asked for.
            // Cleared as it is consumed instead, which still leaves a later visit from the bar
            // opening on nothing: Back out of Focus pops the entry and the ViewModel with it.
            LaunchedEffect(focusTaskId) {
                focusTaskId?.let { asked ->
                    focus.openFor(asked)
                    focusTaskId = null
                }
            }
            FocusScreen(viewModel = focus)
        }
        composable(
            Routes.LIST,
            arguments = listOf(navArgument("listId") { type = NavType.LongType }),
        ) {
            ListDetailScreen(
                viewModel = viewModel(factory = AppViewModelProvider.Factory),
                onOpenTask = { navController.navigate(Routes.task(it)) },
                onBack = { navController.popBackStack() },
            )
        }
        composable(
            Routes.TASK,
            arguments = listOf(navArgument("taskId") { type = NavType.LongType }),
        ) {
            TaskDetailScreen(
                viewModel = viewModel(factory = AppViewModelProvider.Factory),
                onBack = { navController.popBackStack() },
                onOpenTask = { navController.navigate(Routes.task(it)) },
                onFocus = {
                    focusTaskId = it
                    navController.openTab(Destination.Focus)
                },
            )
        }
        // Reachable since 1 December, from the foot of the Lists screen. It was written in Phase 1
        // with the comment "deliberately unreachable — the picker stores nothing yet", which was
        // true then and stopped being true on 30 November, when theming gave Settings six themes,
        // a custom theme editor and the priority colours. Nobody went back to the comment, so Olda
        // had a settings screen he could not open — he said so, which is how this was found.
        composable(Routes.SETTINGS) {
            SettingsScreen(
                viewModel = viewModel(factory = AppViewModelProvider.Factory),
                onOpenStats = { navController.navigate(Routes.STATS) },
                onEditCustomTheme = { navController.navigate(Routes.THEME_EDITOR) },
                onBack = { navController.popBackStack() },
            )
        }
        composable(Routes.THEME_EDITOR) {
            ThemeEditorScreen(
                viewModel = viewModel(factory = AppViewModelProvider.Factory),
                onBack = { navController.popBackStack() },
            )
        }
        // Behind Settings, as Olda asked on 8 December: somewhere to go once in a while, not a tab.
        composable(Routes.STATS) {
            StatsScreen(
                viewModel = viewModel(factory = AppViewModelProvider.Factory),
                onBack = { navController.popBackStack() },
            )
        }
        composable(Routes.SEARCH) {
            SearchScreen(
                viewModel = viewModel(factory = AppViewModelProvider.Factory),
                onOpenTask = { navController.navigate(Routes.task(it)) },
                onBack = { navController.popBackStack() },
            )
        }
    }
}

/**
 * How far a tab's content travels, as a fraction of the screen's width.
 *
 * Opening a task throws the new screen the whole way in and steps the old one back a
 * quarter: that is a push, and it means "deeper". Moving along the bar is sideways, not
 * downwards, so both screens slide the same short distance instead. Keep the two different
 * or the app stops telling depth from direction, which is most of what its motion is for.
 */
private const val TabTravel = 5
