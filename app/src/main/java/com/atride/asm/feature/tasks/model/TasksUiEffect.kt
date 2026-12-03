package com.atride.asm.feature.tasks.model

import com.atride.asm.core.mvi.UiEffect

sealed interface TasksUiEffect : UiEffect {
    data class ShowToast(val message: String) : TasksUiEffect
}
