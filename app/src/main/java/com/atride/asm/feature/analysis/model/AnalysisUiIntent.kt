package com.atride.asm.feature.analysis.model

import com.atride.asm.core.mvi.UiIntent

sealed interface AnalysisUiIntent : UiIntent {
    data class OpenWithSymbol(val symbol: String) : AnalysisUiIntent
    data object ClearActiveSymbol : AnalysisUiIntent
    data class UpdateInput(val text: String) : AnalysisUiIntent
    data class SubmitQuery(val text: String) : AnalysisUiIntent
    data class ClickQuickQuestion(val question: String) : AnalysisUiIntent
    data class CreateTaskFromFact(val stockSymbol: String, val fact: String) : AnalysisUiIntent
    data object OpenSettingsDialog : AnalysisUiIntent
    data object CloseSettingsDialog : AnalysisUiIntent
    data class SaveAiConfig(
        val apiKey: String,
        val baseUrl: String,
        val model: String,
        val enableThinking: Boolean,
        val agentServerBaseUrl: String
    ) : AnalysisUiIntent
    data class TestAiConnection(
        val apiKey: String,
        val baseUrl: String,
        val model: String,
        val enableThinking: Boolean
    ) : AnalysisUiIntent
}
