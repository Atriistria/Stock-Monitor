package com.atride.asm.core.navigation

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppNavigationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var navController: NavHostController

    @Composable
    private fun TestNavGraph() {
        navController = rememberNavController()
        NavHost(
            navController = navController,
            startDestination = AppRoute.Monitor
        ) {
            composable<AppRoute.Monitor> { Text("Monitor") }
            composable<AppRoute.Watchlist> { Text("Watchlist") }
            composable<AppRoute.Simulation> { Text("Simulation") }
            composable<AppRoute.Tasks> { entry ->
                val route = entry.toRoute<AppRoute.Tasks>()
                Text("Tasks:${route.symbol.orEmpty()}:${route.prompt.orEmpty()}")
            }
            composable<AppRoute.Analysis> { entry ->
                val route = entry.toRoute<AppRoute.Analysis>()
                Text("Analysis:${route.symbol.orEmpty()}")
            }
            composable<AppRoute.StockDetail> { entry ->
                val route = entry.toRoute<AppRoute.StockDetail>()
                Text("Detail:${route.symbol}")
            }
        }
    }

    @Test
    fun monitorDetailAskAiThenTapMonitorTabReturnsToMonitorImmediately() {
        composeRule.setContent { TestNavGraph() }

        // 1. 盯盘 -> 股票详情
        composeRule.runOnIdle {
            navController.navigate(AppRoute.StockDetail("600519")) {
                launchSingleTop = true
            }
        }
        composeRule.onNodeWithText("Detail:600519").assertExists()

        // 2. 股票详情 -> 问 AI 异动
        composeRule.runOnIdle {
            navController.navigateToTopLevelWithArgs(AppRoute.Analysis("600519"))
        }
        composeRule.onNodeWithText("Analysis:600519").assertExists()

        // 3. 点底部「盯盘」Tab 应立即返回盯盘页（不再卡在 AI / 详情页）
        composeRule.runOnIdle {
            navController.navigateToTopLevel(TopLevelDestination.MONITOR)
        }
        composeRule.onNodeWithText("Monitor").assertExists()
        assertTrue(navController.currentDestination?.hasRoute<AppRoute.Monitor>() == true)

        // 4. 再点底部「AI」Tab 应恢复刚才的 600519 上下文
        composeRule.runOnIdle {
            navController.navigateToTopLevel(TopLevelDestination.ANALYSIS)
        }
        composeRule.onNodeWithText("Analysis:600519").assertExists()
    }

    @Test
    fun monitorDetailAskAiThenSwitchOtherTabsThenTapMonitorReturnsToMonitor() {
        composeRule.setContent { TestNavGraph() }

        composeRule.runOnIdle {
            navController.navigate(AppRoute.StockDetail("600519")) {
                launchSingleTop = true
            }
        }
        composeRule.runOnIdle {
            navController.navigateToTopLevelWithArgs(AppRoute.Analysis("600519"))
        }
        composeRule.runOnIdle {
            navController.navigateToTopLevel(TopLevelDestination.WATCHLIST)
        }
        composeRule.onNodeWithText("Watchlist").assertExists()

        // 从自选切回盯盘，应直接显示盯盘而不是恢复旧的详情/AI 栈
        composeRule.runOnIdle {
            navController.navigateToTopLevel(TopLevelDestination.MONITOR)
        }
        composeRule.onNodeWithText("Monitor").assertExists()
        assertTrue(navController.currentDestination?.hasRoute<AppRoute.Monitor>() == true)
    }

    @Test
    fun watchlistDetailAskAiSavesCleanWatchlistWithoutStaleDetail() {
        composeRule.setContent { TestNavGraph() }

        composeRule.runOnIdle {
            navController.navigateToTopLevel(TopLevelDestination.WATCHLIST)
        }
        composeRule.runOnIdle {
            navController.navigate(AppRoute.StockDetail("002594")) {
                launchSingleTop = true
            }
        }
        composeRule.runOnIdle {
            navController.navigateToTopLevelWithArgs(AppRoute.Analysis("002594"))
        }
        composeRule.onNodeWithText("Analysis:002594").assertExists()

        // 切回自选 Tab 应恢复干净的自选列表页，而不是卡在旧详情页
        composeRule.runOnIdle {
            navController.navigateToTopLevel(TopLevelDestination.WATCHLIST)
        }
        composeRule.onNodeWithText("Watchlist").assertExists()
        assertTrue(navController.currentDestination?.hasRoute<AppRoute.Watchlist>() == true)
    }

    @Test
    fun repeatedAskAiWithDifferentSymbolsDeliversLatestSymbolAndPreservesItAcrossTabs() {
        composeRule.setContent { TestNavGraph() }

        composeRule.runOnIdle {
            navController.navigate(AppRoute.StockDetail("600519"))
        }
        composeRule.runOnIdle {
            navController.navigateToTopLevelWithArgs(AppRoute.Analysis("600519"))
        }
        composeRule.runOnIdle {
            navController.navigateToTopLevel(TopLevelDestination.MONITOR)
        }

        // 第二次从另一只股票跳转「问 AI 异动」
        composeRule.runOnIdle {
            navController.navigate(AppRoute.StockDetail("300750"))
        }
        composeRule.runOnIdle {
            navController.navigateToTopLevelWithArgs(AppRoute.Analysis("300750"))
        }
        composeRule.onNodeWithText("Analysis:300750").assertExists()

        // 切走再切回 AI，应恢复 300750 而非旧的 600519
        composeRule.runOnIdle {
            navController.navigateToTopLevel(TopLevelDestination.MONITOR)
        }
        composeRule.runOnIdle {
            navController.navigateToTopLevel(TopLevelDestination.ANALYSIS)
        }
        composeRule.onNodeWithText("Analysis:300750").assertExists()
        val route = navController.currentBackStackEntry?.toRoute<AppRoute.Analysis>()
        assertEquals("300750", route?.symbol)
    }
}
