package com.atride.asm.core.navigation

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.vector.ImageVector
import com.atride.asm.R
import com.atride.asm.ui.theme.AppIcons
import kotlinx.serialization.Serializable

/**
 * 类型安全路由：每个目的地都是可序列化类型，参数随路由一起传递。
 */
@Serializable
sealed interface AppRoute {

    @Serializable
    data object Monitor : AppRoute

    @Serializable
    data object Watchlist : AppRoute

    @Serializable
    data object Simulation : AppRoute

    @Serializable
    data class Analysis(
        val symbol: String? = null,
        val prompt: String? = null
    ) : AppRoute

    @Serializable
    data object Profile : AppRoute

    @Serializable
    data object Settings : AppRoute

    @Serializable
    data object Glossary : AppRoute

    @Serializable
    data class PersonalLedger(val openImport: Boolean = false) : AppRoute

    /**
     * 监控任务页（已收拢为二级入口，可从「我的」「设置」或个股/盯盘/AI 的“创建监控”跳转进入）。
     */
    @Serializable
    data class Tasks(
        val prompt: String? = null,
        val symbol: String? = null
    ) : AppRoute

    @Serializable
    data class StockDetail(
        val symbol: String,
        val portfolioId: String? = null
    ) : AppRoute
}

enum class TopLevelDestination(
    @StringRes val titleRes: Int,
    val icon: ImageVector,
    val route: AppRoute
) {
    MONITOR(R.string.nav_monitor, AppIcons.ShowChart, AppRoute.Monitor),
    WATCHLIST(R.string.nav_watchlist, AppIcons.Star, AppRoute.Watchlist),
    SIMULATION(R.string.nav_simulation, AppIcons.AccountBalanceWallet, AppRoute.Simulation),
    ANALYSIS(R.string.nav_analysis, AppIcons.AutoAwesome, AppRoute.Analysis()),
    PROFILE(R.string.nav_profile, AppIcons.Person, AppRoute.Profile)
}
