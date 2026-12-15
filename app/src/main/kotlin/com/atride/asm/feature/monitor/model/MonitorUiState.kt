package com.atride.asm.feature.monitor.model

import androidx.compose.runtime.Immutable
import com.atride.asm.core.model.MarketEvent
import com.atride.asm.core.model.MarketOverview
import com.atride.asm.core.model.MarketRankType
import com.atride.asm.core.model.MarketType
import com.atride.asm.core.model.Stock
import com.atride.asm.core.model.StockSearchCandidate
import com.atride.asm.core.mvi.UiState

enum class MonitorFeedTab(val label: String) {
    EVENTS("AI 盯盘发现"),
    RANKING("全市场实时榜")
}

@Immutable
data class MonitorUiState(
    val selectedMarket: MarketType = MarketType.A_SHARE,
    val marketOverview: MarketOverview? = null,
    val events: List<MarketEvent> = emptyList(),
    val activeFeedTab: MonitorFeedTab = MonitorFeedTab.EVENTS,
    val selectedRankType: MarketRankType = MarketRankType.TOP_GAINERS,
    val rankingStocks: List<Stock> = emptyList(),
    val isRankingLoading: Boolean = false,
    val rankingError: String? = null,
    val isSearchDialogVisible: Boolean = false,
    val searchKeyword: String = "",
    val isSearching: Boolean = false,
    val searchResults: List<StockSearchCandidate> = emptyList(),
    val searchError: String? = null,
    val watchedSymbols: Set<String> = emptySet(),
    val isLoading: Boolean = false,
    val error: String? = null
) : UiState
