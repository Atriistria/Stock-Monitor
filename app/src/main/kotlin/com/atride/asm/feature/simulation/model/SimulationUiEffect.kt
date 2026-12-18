package com.atride.asm.feature.simulation.model

import com.atride.asm.core.mvi.UiEffect

sealed interface SimulationUiEffect : UiEffect {
    data class ShowToast(val message: String) : SimulationUiEffect
    data class NavigateToDetail(
        val symbol: String,
        val portfolioId: String? = null
    ) : SimulationUiEffect
}
