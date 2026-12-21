package com.atride.asm.feature.profile.model

import com.atride.asm.core.mvi.UiIntent
import com.atride.asm.data.ai.LlmProviderProfile

sealed interface ProfileUiIntent : UiIntent {
    data object Refresh : ProfileUiIntent
    data class SelectLedgerTab(val tab: ProfileLedgerTab) : ProfileUiIntent
    data object OpenModelsDialog : ProfileUiIntent
    data object CloseModelsDialog : ProfileUiIntent
    data object OpenServerDialog : ProfileUiIntent
    data object CloseServerDialog : ProfileUiIntent
    data class SelectActiveProfile(val profileId: String) : ProfileUiIntent
    data class UpsertProfile(val profile: LlmProviderProfile, val makeDefault: Boolean) : ProfileUiIntent
    data class DeleteProfile(val profileId: String) : ProfileUiIntent
    data class TestProfile(val profile: LlmProviderProfile) : ProfileUiIntent
    data object ClearProfileTestMessage : ProfileUiIntent
    data class UpdateAgentServerUrl(val url: String) : ProfileUiIntent
    data class TestAgentServer(val url: String) : ProfileUiIntent
    data class SaveHithinkApiKey(val apiKey: String) : ProfileUiIntent
    data object ClearHithinkApiKey : ProfileUiIntent
    data class TestHithinkApiKey(val apiKey: String) : ProfileUiIntent
}
