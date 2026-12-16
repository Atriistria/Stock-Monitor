package com.atride.asm.feature.profile.model

import com.atride.asm.core.mvi.UiEffect

sealed interface ProfileUiEffect : UiEffect {
    data class ShowToast(val message: String) : ProfileUiEffect
}
