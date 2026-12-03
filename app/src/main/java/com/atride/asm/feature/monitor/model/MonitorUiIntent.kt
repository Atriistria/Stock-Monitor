package com.atride.asm.feature.monitor.model

import com.atride.asm.core.model.MarketRankType
import com.atride.asm.core.model.MarketType
import com.atride.asm.core.model.Stock
import com.atride.asm.core.model.StockSearchCandidate
import com.atride.asm.core.mvi.UiIntent

sealed interface MonitorUiIntent : UiIntent {
    data class SelectMarket(val marketType: MarketType) : MonitorUiIntent
    data class SelectFeedTab(val tab: MonitorFeedTab) : MonitorUiIntent
    data class SelectRankType(val rankType: MarketRankType) : MonitorUiIntent
    data object Refresh : MonitorUiIntent
    data class EventClicked(val eventId: String) : MonitorUiIntent
    data class StockClicked(val stock: Stock) : MonitorUiIntent
    data class CreateTaskFromEvent(val stockSymbol: String) : MonitorUiIntent
    data object OpenSearchDialog : MonitorUiIntent
    data object CloseSearchDialog : MonitorUiIntent
    data class UpdateSearchKeyword(val keyword: String) : MonitorUiIntent
    data class OpenSearchCandidateDetail(val candidate: StockSearchCandidate) : MonitorUiIntent
    data class AddSearchCandidate(val candidate: StockSearchCandidate) : MonitorUiIntent
}
