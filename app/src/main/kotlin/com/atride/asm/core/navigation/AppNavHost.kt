package com.atride.asm.core.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.atride.asm.feature.analysis.ui.AnalysisScreen
import com.atride.asm.feature.detail.ui.StockDetailScreen
import com.atride.asm.feature.glossary.ui.GlossaryScreen
import com.atride.asm.feature.ledger.ui.PersonalLedgerScreen
import com.atride.asm.feature.monitor.ui.MonitorScreen
import com.atride.asm.feature.profile.ui.ProfileScreen
import com.atride.asm.feature.profile.ui.SettingsScreen
import com.atride.asm.feature.simulation.ui.SimulationScreen
import com.atride.asm.feature.tasks.ui.TasksScreen
import com.atride.asm.feature.watchlist.ui.WatchlistScreen

/**
 * 顶层 5 个一级 Tab 切换：
 * - 始终以 startDestination（Monitor）为根，保持回退栈扁平；
 * - 切换一级 Tab 时先清理可能挂在栈顶的二级页（StockDetail / Settings / Tasks），保证任何 Tab 点击都能立即响应。
 */
fun NavHostController.navigateToTopLevel(destination: TopLevelDestination) {
    val startDestinationId = graph.findStartDestination().id
    navigate(destination.route) {
        popUpTo(startDestinationId) {
            saveState = true
        }
        launchSingleTop = true
        restoreState = destination != TopLevelDestination.MONITOR
    }
}

/**
 * 跨 Tab 携带上下文参数跳转到目标一级 Tab（如个股详情 -> 问 AI 异动）：
 */
inline fun <reified T : AppRoute> NavHostController.navigateToTopLevelWithArgs(route: T) {
    popBackStack<AppRoute.StockDetail>(inclusive = true)
    popBackStack<AppRoute.Settings>(inclusive = true)
    popBackStack<AppRoute.Glossary>(inclusive = true)
    popBackStack<AppRoute.PersonalLedger>(inclusive = true)
    popBackStack<AppRoute.Tasks>(inclusive = true)
    clearBackStack<T>()

    val startDestinationId = graph.findStartDestination().id
    val isAlreadyOnTarget = currentBackStackEntry?.destination?.hasRoute<T>() == true
    navigate(route) {
        popUpTo(startDestinationId) {
            saveState = !isAlreadyOnTarget
        }
        launchSingleTop = true
        restoreState = false
    }
}

private fun NavHostController.navigateToStockDetail(
    symbol: String,
    portfolioId: String? = null
) {
    navigate(AppRoute.StockDetail(symbol = symbol, portfolioId = portfolioId)) {
        launchSingleTop = true
    }
}

private fun NavHostController.navigateToTasks(symbol: String? = null, prompt: String? = null) {
    navigate(AppRoute.Tasks(prompt = prompt, symbol = symbol)) {
        launchSingleTop = true
    }
}

private fun NavHostController.navigateToSettings() {
    navigate(AppRoute.Settings) {
        launchSingleTop = true
    }
}

private fun NavHostController.navigateToGlossary() {
    navigate(AppRoute.Glossary) {
        launchSingleTop = true
    }
}

private fun NavHostController.navigateToPersonalLedger(openImport: Boolean = false) {
    navigate(AppRoute.PersonalLedger(openImport = openImport)) {
        launchSingleTop = true
    }
}

@Composable
fun AppNavHost(
    navController: NavHostController,
    modifier: Modifier = Modifier
) {
    NavHost(
        navController = navController,
        startDestination = AppRoute.Monitor,
        enterTransition = { EnterTransition.None },
        exitTransition = { ExitTransition.None },
        popEnterTransition = { EnterTransition.None },
        popExitTransition = { ExitTransition.None },
        modifier = modifier
    ) {
        composable<AppRoute.Monitor> {
            MonitorScreen(
                onNavigateToDetail = { symbol ->
                    navController.navigateToStockDetail(symbol)
                },
                onNavigateToCreateTask = { symbol ->
                    navController.navigateToTasks(symbol = symbol)
                }
            )
        }

        composable<AppRoute.Watchlist> {
            WatchlistScreen(
                onNavigateToDetail = { symbol ->
                    navController.navigateToStockDetail(symbol)
                },
                onNavigateToAskAi = { symbol ->
                    navController.navigateToTopLevelWithArgs(AppRoute.Analysis(symbol = symbol))
                },
                onNavigateToCreateTask = { symbol ->
                    navController.navigateToTasks(symbol = symbol)
                }
            )
        }

        composable<AppRoute.Simulation> {
            SimulationScreen(
                onNavigateToDetail = { symbol, portfolioId ->
                    navController.navigateToStockDetail(symbol = symbol, portfolioId = portfolioId)
                }
            )
        }

        composable<AppRoute.Analysis> { backStackEntry ->
            val route = backStackEntry.toRoute<AppRoute.Analysis>()
            AnalysisScreen(
                initialSymbol = route.symbol.orEmpty(),
                initialPrompt = route.prompt.orEmpty(),
                onNavigateToCreateTask = { symbol, prompt ->
                    navController.navigateToTasks(symbol = symbol, prompt = prompt)
                }
            )
        }

        composable<AppRoute.Profile> {
            ProfileScreen(
                onNavigateToSettings = { navController.navigateToSettings() },
                onNavigateToTasks = { navController.navigateToTasks() },
                onNavigateToGlossary = { navController.navigateToGlossary() },
                onNavigateToPersonalLedger = { openImport ->
                    navController.navigateToPersonalLedger(openImport = openImport)
                },
                onNavigateToSimulation = { navController.navigateToTopLevel(TopLevelDestination.SIMULATION) },
                onNavigateToWatchlist = { navController.navigateToTopLevel(TopLevelDestination.WATCHLIST) }
            )
        }

        composable<AppRoute.PersonalLedger>(
            enterTransition = { fadeIn(animationSpec = tween(180)) },
            exitTransition = { fadeOut(animationSpec = tween(150)) },
            popEnterTransition = { fadeIn(animationSpec = tween(150)) },
            popExitTransition = { fadeOut(animationSpec = tween(150)) }
        ) { backStackEntry ->
            val route = backStackEntry.toRoute<AppRoute.PersonalLedger>()
            PersonalLedgerScreen(
                openImportOnLaunch = route.openImport,
                onBack = { navController.popBackStack<AppRoute.PersonalLedger>(inclusive = true) },
                onNavigateToStockDetail = { symbol, accountId ->
                    navController.navigateToStockDetail(symbol = symbol, portfolioId = accountId)
                }
            )
        }

        composable<AppRoute.Glossary>(
            enterTransition = { fadeIn(animationSpec = tween(180)) },
            exitTransition = { fadeOut(animationSpec = tween(150)) },
            popEnterTransition = { fadeIn(animationSpec = tween(150)) },
            popExitTransition = { fadeOut(animationSpec = tween(150)) }
        ) {
            GlossaryScreen(
                onBack = { navController.popBackStack<AppRoute.Glossary>(inclusive = true) },
                onAskAi = { prompt ->
                    navController.navigateToTopLevelWithArgs(AppRoute.Analysis(prompt = prompt))
                }
            )
        }

        composable<AppRoute.Settings>(
            enterTransition = { fadeIn(animationSpec = tween(180)) },
            exitTransition = { fadeOut(animationSpec = tween(150)) },
            popEnterTransition = { fadeIn(animationSpec = tween(150)) },
            popExitTransition = { fadeOut(animationSpec = tween(150)) }
        ) {
            SettingsScreen(
                onBack = { navController.popBackStack<AppRoute.Settings>(inclusive = true) },
                onNavigateToTasks = { navController.navigateToTasks() }
            )
        }

        composable<AppRoute.Tasks>(
            enterTransition = { fadeIn(animationSpec = tween(180)) },
            exitTransition = { fadeOut(animationSpec = tween(150)) },
            popEnterTransition = { fadeIn(animationSpec = tween(150)) },
            popExitTransition = { fadeOut(animationSpec = tween(150)) }
        ) { backStackEntry ->
            val route = backStackEntry.toRoute<AppRoute.Tasks>()
            TasksScreen(
                initialPrompt = route.prompt.orEmpty(),
                initialSymbol = route.symbol.orEmpty(),
                onBack = { navController.popBackStack<AppRoute.Tasks>(inclusive = true) }
            )
        }

        composable<AppRoute.StockDetail>(
            enterTransition = { fadeIn(animationSpec = tween(180)) },
            exitTransition = { fadeOut(animationSpec = tween(150)) },
            popEnterTransition = { fadeIn(animationSpec = tween(150)) },
            popExitTransition = { fadeOut(animationSpec = tween(150)) }
        ) { backStackEntry ->
            val route = backStackEntry.toRoute<AppRoute.StockDetail>()
            StockDetailScreen(
                symbol = route.symbol,
                portfolioId = route.portfolioId,
                onBack = {
                    navController.popBackStack<AppRoute.StockDetail>(inclusive = true)
                },
                onAskAi = { symbol ->
                    navController.navigateToTopLevelWithArgs(AppRoute.Analysis(symbol = symbol))
                },
                onAskAiWithPrompt = { symbol, prompt ->
                    navController.navigateToTopLevelWithArgs(
                        AppRoute.Analysis(symbol = symbol, prompt = prompt)
                    )
                },
                onCreateTask = { symbol ->
                    navController.navigateToTasks(symbol = symbol)
                }
            )
        }
    }
}
