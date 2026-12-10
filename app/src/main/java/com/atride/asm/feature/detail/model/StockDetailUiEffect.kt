package com.atride.asm.feature.detail.model

import com.atride.asm.core.mvi.UiEffect

sealed interface StockDetailUiEffect : UiEffect {
    data class NavigateToCreateTask(val symbol: String) : StockDetailUiEffect
    data class NavigateToAnalysis(val symbol: String) : StockDetailUiEffect
    data class NavigateToAnalysisWithPrompt(val symbol: String, val prompt: String) : StockDetailUiEffect
    data class ShowToast(val message: String) : StockDetailUiEffect
}
