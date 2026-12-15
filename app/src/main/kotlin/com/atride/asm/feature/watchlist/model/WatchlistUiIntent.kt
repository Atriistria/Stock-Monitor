package com.atride.asm.feature.watchlist.model

import com.atride.asm.core.model.Stock
import com.atride.asm.core.model.StockSearchCandidate
import com.atride.asm.core.mvi.UiIntent

sealed interface WatchlistUiIntent : UiIntent {
    data class SelectGroup(val group: String) : WatchlistUiIntent
    data class SelectSignalFilter(val filter: RadarSignalFilter) : WatchlistUiIntent
    data object CyclePriceSort : WatchlistUiIntent
    data object CycleChangeSort : WatchlistUiIntent
    data object ToggleRiskSort : WatchlistUiIntent
    data class TogglePin(val symbol: String) : WatchlistUiIntent
    data class AskAi(val symbol: String) : WatchlistUiIntent
    data class CreateTask(val symbol: String) : WatchlistUiIntent
    data class SelectStock(val stock: Stock) : WatchlistUiIntent
    data class RemoveStock(val symbol: String) : WatchlistUiIntent
    data object Refresh : WatchlistUiIntent
    data object RunDailyRadarAnalysis : WatchlistUiIntent
    data class StockClicked(val symbol: String) : WatchlistUiIntent
    data object OpenSearchDialog : WatchlistUiIntent
    data object CloseSearchDialog : WatchlistUiIntent
    data class UpdateSearchKeyword(val keyword: String) : WatchlistUiIntent
    data class OpenSearchCandidateDetail(val candidate: StockSearchCandidate) : WatchlistUiIntent
    data class AddSearchCandidate(val candidate: StockSearchCandidate) : WatchlistUiIntent
}
