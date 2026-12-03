package com.atride.asm.feature.analysis.model

import com.atride.asm.core.mvi.UiEffect

sealed interface AnalysisUiEffect : UiEffect {
    data class NavigateToCreateTask(val stockSymbol: String, val prompt: String) : AnalysisUiEffect
    data class ShowToast(val message: String) : AnalysisUiEffect
}
