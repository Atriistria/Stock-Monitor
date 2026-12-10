package com.atride.asm.core.navigation

import androidx.compose.ui.graphics.vector.ImageVector
import com.atride.asm.ui.theme.AppIcons
import kotlinx.serialization.Serializable

/**
 * 类型安全路由：每个目的地都是可序列化类型，参数随路由一起传递。
 *
 * 之前用字符串 route（"stock_detail/{symbol}"）并在跳转时丢弃参数，
 * 导致"从某只股票创建监控"的场景带不上股票代码。
 */
@Serializable
sealed interface AppRoute {

    @Serializable
    data object Monitor : AppRoute

    @Serializable
    data object Watchlist : AppRoute

    @Serializable
    data object Simulation : AppRoute

    /**
     * 监控任务页。可选参数用于从事件流 / AI 分析带入新建任务的上下文。
     */
    @Serializable
    data class Tasks(
        val prompt: String? = null,
        val symbol: String? = null
    ) : AppRoute

    @Serializable
    data class Analysis(
        val symbol: String? = null,
        val prompt: String? = null
    ) : AppRoute

    @Serializable
    data class StockDetail(val symbol: String) : AppRoute
}

enum class TopLevelDestination(
    val title: String,
    val icon: ImageVector,
    val route: AppRoute
) {
    MONITOR("盯盘", AppIcons.ShowChart, AppRoute.Monitor),
    WATCHLIST("自选", AppIcons.Star, AppRoute.Watchlist),
    SIMULATION("模拟", AppIcons.AccountBalanceWallet, AppRoute.Simulation),
    TASKS("监控", AppIcons.NotificationsActive, AppRoute.Tasks()),
    ANALYSIS("AI", AppIcons.AutoAwesome, AppRoute.Analysis())
}
