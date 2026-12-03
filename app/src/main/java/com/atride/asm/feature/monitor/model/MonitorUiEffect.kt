package com.atride.asm.feature.monitor.model

import com.atride.asm.core.mvi.UiEffect

sealed interface MonitorUiEffect : UiEffect {
    data class NavigateToStockDetail(val symbol: String) : MonitorUiEffect
    data class NavigateToCreateTask(val symbol: String) : MonitorUiEffect
    data class ShowToast(val message: String) : MonitorUiEffect
}
