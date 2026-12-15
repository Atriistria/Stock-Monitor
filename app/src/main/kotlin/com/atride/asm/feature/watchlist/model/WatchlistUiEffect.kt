package com.atride.asm.feature.watchlist.model

import com.atride.asm.core.mvi.UiEffect

sealed interface WatchlistUiEffect : UiEffect {
    data class NavigateToDetail(val symbol: String) : WatchlistUiEffect
    data class NavigateToAskAi(val symbol: String) : WatchlistUiEffect
    data class NavigateToCreateTask(val symbol: String) : WatchlistUiEffect
    data class ShowToast(val message: String) : WatchlistUiEffect
}
