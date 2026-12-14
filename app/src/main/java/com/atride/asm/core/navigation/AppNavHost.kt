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
import com.atride.asm.feature.monitor.ui.MonitorScreen
import com.atride.asm.feature.simulation.ui.SimulationScreen
import com.atride.asm.feature.tasks.ui.TasksScreen
import com.atride.asm.feature.watchlist.ui.WatchlistScreen

/**
 * 底部导航栏一级 Tab 切换：
 * - 始终以 startDestination（Monitor）为根，保持回退栈扁平；
 * - Monitor 常驻栈底，切回 Monitor 时显式关闭 restoreState，避免误恢复此前挂在其上的旧子栈。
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
 * 跨 Tab 携带上下文参数跳转到目标一级 Tab（如个股详情 -> 问 AI 异动 / 创建监控、盯盘或 AI 页 -> 创建监控）：
 * 1. 若栈顶存在二级详情页 StockDetail，先将其出栈，防止详情页滞留回退栈或被保存进来源 Tab 的 savedState；
 * 2. 清理目标 Tab 旧的 savedState（clearBackStack<T>()），确保新参数一定送达新实例，且后续切走再切回不会恢复旧实例；
 * 3. 通过 popUpTo(startDestination) 扁平切换到目标 Tab（栈结构保持 [Monitor, TargetTab]），
 *    保证底部 5 个 Tab（尤其是起始 Tab 盯盘）均可立即正常切换。
 */
inline fun <reified T : AppRoute> NavHostController.navigateToTopLevelWithArgs(route: T) {
    popBackStack<AppRoute.StockDetail>(inclusive = true)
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

private fun NavHostController.navigateToStockDetail(symbol: String) {
    navigate(AppRoute.StockDetail(symbol)) {
        launchSingleTop = true
    }
}

@Composable
fun AppNavHost(
    navController: NavHostController,
    modifier: Modifier = Modifier
) {
    // 顶层 5 个一级 Tab 取消默认 700ms 交叉淡入淡出动画，避免切换瞬间双屏同帧组合与绘制导致的掉帧卡顿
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
                    navController.navigateToTopLevelWithArgs(AppRoute.Tasks(symbol = symbol))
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
                    navController.navigateToTopLevelWithArgs(AppRoute.Tasks(symbol = symbol))
                }
            )
        }

        composable<AppRoute.Simulation> {
            SimulationScreen(
                onNavigateToDetail = { symbol ->
                    navController.navigateToStockDetail(symbol)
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
                initialPrompt = route.prompt.orEmpty(),
                onNavigateToCreateTask = { symbol, prompt ->
                    navController.navigateToTopLevelWithArgs(
                        AppRoute.Tasks(prompt = prompt, symbol = symbol)
                    )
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
                    navController.navigateToTopLevelWithArgs(AppRoute.Tasks(symbol = symbol))
                }
            )
        }
    }
}
