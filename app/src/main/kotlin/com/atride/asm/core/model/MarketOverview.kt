package com.atride.asm.core.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

@Serializable
enum class MarketRankType(val label: String, val fid: String) {
    TOP_GAINERS("涨幅榜", "f3"),
    TOP_TURNOVER("成交额", "f6"),
    VOLUME_RATIO("量比异动", "f10"),
    TURNOVER_RATE("高换手", "f8")
}

@Immutable
@Serializable
data class MarketIndex(
    val name: String,
    val code: String,
    val current: Double,
    val changeAmount: Double,
    val changeRate: Double
)

@Immutable
@Serializable
data class MarketOverview(
    val marketType: MarketType = MarketType.A_SHARE,
    val connectionStatus: String = "连接中",
    val isMarketOpen: Boolean = true,
    val sessionLabel: String = "",
    val lastUpdateTime: String = "",
    val indices: List<MarketIndex> = emptyList(),
    val upCount: Int = 0,
    val downCount: Int = 0,
    val flatCount: Int = 0,
    val totalTurnover: String = "—"
)
