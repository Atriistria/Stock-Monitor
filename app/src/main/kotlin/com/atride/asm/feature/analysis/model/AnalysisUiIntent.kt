package com.atride.asm.feature.analysis.model

import com.atride.asm.core.model.StockSearchCandidate
import com.atride.asm.core.mvi.UiIntent
import com.atride.asm.data.ai.LlmProviderProfile

sealed interface AnalysisUiIntent : UiIntent {
    data class OpenWithSymbol(val symbol: String) : AnalysisUiIntent
    data object ClearActiveSymbol : AnalysisUiIntent
    data object ClearConversation : AnalysisUiIntent
    data object OpenStockSearch : AnalysisUiIntent
    data object CloseStockSearch : AnalysisUiIntent
    data class UpdateSearchKeyword(val keyword: String) : AnalysisUiIntent
    data class SelectSearchCandidate(val candidate: StockSearchCandidate) : AnalysisUiIntent
    data class UpdateInput(val text: String) : AnalysisUiIntent
    data class SubmitQuery(val text: String) : AnalysisUiIntent
    data class ClickQuickQuestion(val question: String) : AnalysisUiIntent
    data class CreateTaskFromFact(val stockSymbol: String, val fact: String) : AnalysisUiIntent
    data object OpenSettingsDialog : AnalysisUiIntent
    data object CloseSettingsDialog : AnalysisUiIntent
    data class UpsertLlmProfile(
        val profile: LlmProviderProfile,
        val makeDefault: Boolean = false
    ) : AnalysisUiIntent
    data class SetActiveLlmProfile(val profileId: String) : AnalysisUiIntent
    data class DeleteLlmProfile(val profileId: String) : AnalysisUiIntent
    data class UpdateAgentServerUrl(val agentServerBaseUrl: String) : AnalysisUiIntent
    data class TestLlmProfile(val profile: LlmProviderProfile) : AnalysisUiIntent
    data object ClearConnectionTestMessage : AnalysisUiIntent
}
