package com.atride.asm.feature.watchlist.model

import androidx.compose.runtime.Immutable
import com.atride.asm.core.model.AnnouncementRiskLevel
import com.atride.asm.core.model.Stock
import com.atride.asm.core.model.StockDecision
import com.atride.asm.core.model.StockSearchCandidate
import com.atride.asm.core.mvi.UiState

@Immutable
data class AnnouncementRiskBadge(
    val level: AnnouncementRiskLevel,
    val tag: String
)

enum class WatchlistSortMode {
    DEFAULT,
    PRICE_DESC,
    PRICE_ASC,
    CHANGE_DESC,
    CHANGE_ASC,
    RISK_FIRST
}

enum class RadarSignalFilter(val label: String) {
    ALL("全部信号"),
    BUY("买入候选"),
    HOLD("持有"),
    SELL_OR_REDUCE("减仓/卖出"),
    WATCH("观望"),
    INSUFFICIENT_DATA("数据不足")
}

@Immutable
data class RadarSignalStats(
    val buyCount: Int = 0,
    val holdCount: Int = 0,
    val sellOrReduceCount: Int = 0,
    val watchCount: Int = 0,
    val insufficientCount: Int = 0
) {
    val totalWithDecision: Int
        get() = buyCount + holdCount + sellOrReduceCount + watchCount + insufficientCount
}

@Immutable
data class WatchlistUiState(
    val stocks: List<Stock> = emptyList(),
    val latestDecisions: Map<String, StockDecision> = emptyMap(),
    val announcementRisks: Map<String, AnnouncementRiskBadge> = emptyMap(),
    val pinnedSymbols: Set<String> = emptySet(),
    val sortMode: WatchlistSortMode = WatchlistSortMode.DEFAULT,
    val radarStats: RadarSignalStats = RadarSignalStats(),
    val selectedGroup: String = "全部",
    val availableGroups: List<String> = listOf("全部", "A股", "港美股", "重点监控"),
    val selectedSignalFilter: RadarSignalFilter = RadarSignalFilter.ALL,
    val selectedStock: Stock? = null,
    val isLoading: Boolean = false,
    val isRunningRadarAnalysis: Boolean = false,
    val radarProgressText: String? = null,
    val lastRadarRunMessage: String? = null,
    val isSearchDialogVisible: Boolean = false,
    val searchKeyword: String = "",
    val isSearching: Boolean = false,
    val searchResults: List<StockSearchCandidate> = emptyList(),
    val searchError: String? = null,
    val error: String? = null
) : UiState
