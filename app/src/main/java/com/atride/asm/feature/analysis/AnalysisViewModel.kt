package com.atride.asm.feature.analysis

import androidx.lifecycle.viewModelScope
import com.atride.asm.core.mvi.BaseViewModel
import com.atride.asm.data.ai.AiAnalysisService
import com.atride.asm.data.ai.AiConfigStore
import com.atride.asm.data.ai.AiProviderConfig
import com.atride.asm.data.repository.AnalysisRepository
import com.atride.asm.feature.analysis.model.AnalysisUiEffect
import com.atride.asm.feature.analysis.model.AnalysisUiIntent
import com.atride.asm.feature.analysis.model.AnalysisUiState
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach

class AnalysisViewModel(
    private val analysisRepository: AnalysisRepository,
    private val aiConfigStore: AiConfigStore,
    private val aiAnalysisService: AiAnalysisService
) : BaseViewModel<AnalysisUiState, AnalysisUiIntent, AnalysisUiEffect>(AnalysisUiState()) {

    init {
        observeMessages()
        observeAiConfig()
    }

    override suspend fun handleIntent(intent: AnalysisUiIntent) {
        when (intent) {
            is AnalysisUiIntent.OpenWithSymbol -> {
                if (intent.symbol.isNotBlank()) {
                    setState { copy(activeSymbol = intent.symbol) }
                }
            }
            AnalysisUiIntent.ClearActiveSymbol -> {
                setState { copy(activeSymbol = null) }
            }
            is AnalysisUiIntent.UpdateInput -> {
                setState { copy(inputQuery = intent.text) }
            }
            is AnalysisUiIntent.SubmitQuery -> {
                if (intent.text.isBlank() || currentState.isAnalyzing) return
                setState { copy(inputQuery = "", isAnalyzing = true) }
                try {
                    analysisRepository.sendMessage(intent.text.trim(), currentState.activeSymbol)
                } finally {
                    setState { copy(isAnalyzing = false) }
                }
            }
            is AnalysisUiIntent.ClickQuickQuestion -> {
                if (currentState.isAnalyzing) return
                setState { copy(isAnalyzing = true) }
                try {
                    analysisRepository.sendMessage(intent.question, currentState.activeSymbol)
                } finally {
                    setState { copy(isAnalyzing = false) }
                }
            }
            is AnalysisUiIntent.CreateTaskFromFact -> {
                sendEffect(
                    AnalysisUiEffect.NavigateToCreateTask(
                        stockSymbol = intent.stockSymbol,
                        prompt = "基于事实【${intent.fact}】创建持续监控"
                    )
                )
            }
            AnalysisUiIntent.OpenSettingsDialog -> {
                setState {
                    copy(
                        isSettingsDialogOpen = true,
                        connectionTestMessage = null,
                        connectionTestSuccess = null
                    )
                }
            }
            AnalysisUiIntent.CloseSettingsDialog -> {
                setState {
                    copy(
                        isSettingsDialogOpen = false,
                        isTestingConnection = false,
                        connectionTestMessage = null,
                        connectionTestSuccess = null
                    )
                }
            }
            is AnalysisUiIntent.SaveAiConfig -> {
                aiConfigStore.saveConfig(
                    apiKey = intent.apiKey,
                    baseUrl = intent.baseUrl,
                    model = intent.model,
                    enableThinking = intent.enableThinking,
                    agentServerBaseUrl = intent.agentServerBaseUrl
                )
                setState {
                    copy(
                        isSettingsDialogOpen = false,
                        isTestingConnection = false,
                        connectionTestMessage = null,
                        connectionTestSuccess = null
                    )
                }
                val savedModel = intent.model.trim().ifBlank { AiProviderConfig.DEFAULT_MODEL }
                val toast = if (intent.apiKey.isNotBlank() || currentState.aiConfig.isFromLocalProperties) {
                    val modeTag = if (intent.enableThinking) " · 深度思考" else ""
                    "模型配置已保存（$savedModel$modeTag）"
                } else {
                    "已清空自定义 API Key"
                }
                sendEffect(AnalysisUiEffect.ShowToast(toast))
            }
            is AnalysisUiIntent.TestAiConnection -> {
                setState {
                    copy(
                        isTestingConnection = true,
                        connectionTestMessage = "正在测试接口连通性...",
                        connectionTestSuccess = null
                    )
                }
                val effectiveKey = intent.apiKey.trim().ifBlank {
                    currentState.aiConfig.apiKey
                }
                val result = aiAnalysisService.testConnection(
                    AiProviderConfig(
                        apiKey = effectiveKey,
                        baseUrl = intent.baseUrl,
                        model = intent.model,
                        enableThinking = intent.enableThinking
                    )
                )
                result.fold(
                    onSuccess = { msg ->
                        setState {
                            copy(
                                isTestingConnection = false,
                                connectionTestMessage = msg,
                                connectionTestSuccess = true
                            )
                        }
                    },
                    onFailure = { err ->
                        setState {
                            copy(
                                isTestingConnection = false,
                                connectionTestMessage = "测试失败：${err.message ?: "请检查网络或 API Key"}",
                                connectionTestSuccess = false
                            )
                        }
                    }
                )
            }
        }
    }

    private fun observeMessages() {
        analysisRepository.getMessages()
            .onEach { messages ->
                setState { copy(messages = messages) }
            }
            .launchIn(viewModelScope)
    }

    private fun observeAiConfig() {
        aiConfigStore.config
            .onEach { config ->
                setState { copy(aiConfig = config) }
            }
            .launchIn(viewModelScope)
    }
}
