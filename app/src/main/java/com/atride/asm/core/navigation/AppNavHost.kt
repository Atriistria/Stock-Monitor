package com.atride.asm.core.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.atride.asm.feature.analysis.ui.AnalysisScreen
import com.atride.asm.feature.detail.ui.StockDetailScreen
import com.atride.asm.feature.monitor.ui.MonitorScreen
import com.atride.asm.feature.simulation.ui.SimulationScreen
import com.atride.asm.feature.tasks.ui.TasksScreen
import com.atride.asm.feature.watchlist.ui.WatchlistScreen

@Composable
fun AppNavHost(
    navController: NavHostController,
    modifier: Modifier = Modifier
) {
    // 顶层 4 个一级 Tab 取消默认 700ms 交叉淡入淡出动画，避免切换瞬间双屏同帧组合与绘制导致的掉帧卡顿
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
                    navController.navigate(AppRoute.StockDetail(symbol))
                },
                onNavigateToCreateTask = { symbol ->
                    navController.navigate(AppRoute.Tasks(symbol = symbol))
                }
            )
        }

        composable<AppRoute.Watchlist> {
            WatchlistScreen(
                onNavigateToDetail = { symbol ->
                    navController.navigate(AppRoute.StockDetail(symbol))
                }
            )
        }

        composable<AppRoute.Simulation> {
            SimulationScreen(
                onNavigateToDetail = { symbol ->
                    navController.navigate(AppRoute.StockDetail(symbol))
                }
            )
        }

        composable<AppRoute.Tasks> { backStackEntry ->
            val route = backStackEntry.toRoute<AppRoute.Tasks>()
            TasksScreen(
                initialPrompt = route.prompt.orEmpty(),
                initialSymbol = route.symbol.orEmpty()
            )
        }

        composable<AppRoute.Analysis> { backStackEntry ->
            val route = backStackEntry.toRoute<AppRoute.Analysis>()
            AnalysisScreen(
                initialSymbol = route.symbol.orEmpty(),
                onNavigateToCreateTask = { symbol, prompt ->
                    navController.navigate(AppRoute.Tasks(prompt = prompt, symbol = symbol))
                }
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
                onBack = { navController.popBackStack() },
                onAskAi = { symbol ->
                    navController.navigate(AppRoute.Analysis(symbol))
                },
                onCreateTask = { symbol ->
                    navController.navigate(AppRoute.Tasks(symbol = symbol))
                }
            )
        }
    }
}
