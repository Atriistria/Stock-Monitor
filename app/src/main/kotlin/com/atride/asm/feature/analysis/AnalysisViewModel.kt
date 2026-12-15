package com.atride.asm.feature.analysis

import androidx.lifecycle.viewModelScope
import com.atride.asm.core.mvi.BaseViewModel
import com.atride.asm.core.network.ApiResult
import com.atride.asm.core.network.SecIdResolver
import com.atride.asm.data.ai.AiAnalysisService
import com.atride.asm.data.ai.AiConfigStore
import com.atride.asm.data.ai.AiProviderConfig
import com.atride.asm.data.repository.AnalysisRepository
import com.atride.asm.data.repository.WatchlistRepository
import com.atride.asm.feature.analysis.model.AnalysisUiEffect
import com.atride.asm.feature.analysis.model.AnalysisUiIntent
import com.atride.asm.feature.analysis.model.AnalysisUiState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

class AnalysisViewModel(
    private val analysisRepository: AnalysisRepository,
    private val aiConfigStore: AiConfigStore,
    private val aiAnalysisService: AiAnalysisService,
    private val watchlistRepository: WatchlistRepository? = null
) : BaseViewModel<AnalysisUiState, AnalysisUiIntent, AnalysisUiEffect>(AnalysisUiState()) {

    private var searchJob: Job? = null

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
            AnalysisUiIntent.ClearConversation -> {
                if (currentState.isAnalyzing) return
                analysisRepository.clearMessages()
                sendEffect(AnalysisUiEffect.ShowToast("已清空对话记录"))
            }
            AnalysisUiIntent.OpenStockSearch -> {
                setState {
                    copy(
                        isStockSearchOpen = true,
                        searchKeyword = "",
                        searchResults = emptyList(),
                        searchError = null
                    )
                }
            }
            AnalysisUiIntent.CloseStockSearch -> {
                searchJob?.cancel()
                setState {
                    copy(
                        isStockSearchOpen = false,
                        isSearching = false,
                        searchError = null
                    )
                }
            }
            is AnalysisUiIntent.UpdateSearchKeyword -> {
                setState { copy(searchKeyword = intent.keyword, searchError = null) }
                triggerStockSearch(intent.keyword)
            }
            is AnalysisUiIntent.SelectSearchCandidate -> {
                searchJob?.cancel()
                SecIdResolver.cache(intent.candidate.symbol, intent.candidate.secId)
                setState {
                    copy(
                        activeSymbol = intent.candidate.symbol,
                        isStockSearchOpen = false,
                        isSearching = false,
                        searchError = null
                    )
                }
                sendEffect(
                    AnalysisUiEffect.ShowToast("已切换分析标的：${intent.candidate.name} (${intent.candidate.symbol})")
                )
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
                val normalizedEffort = AiProviderConfig.normalizeReasoningEffort(intent.reasoningEffort)
                aiConfigStore.saveConfig(
                    apiKey = intent.apiKey,
                    baseUrl = intent.baseUrl,
                    model = intent.model,
                    enableThinking = intent.enableThinking,
                    reasoningEffort = normalizedEffort,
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
                    val modeTag = if (intent.enableThinking) " · 思考($normalizedEffort)" else " · 非思考"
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
                        enableThinking = intent.enableThinking,
                        reasoningEffort = intent.reasoningEffort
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

    private fun triggerStockSearch(keyword: String) {
        val repo = watchlistRepository ?: return
        searchJob?.cancel()
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) {
            setState { copy(isSearching = false, searchResults = emptyList(), searchError = null) }
            return
        }
        searchJob = viewModelScope.launch {
            delay(320)
            setState { copy(isSearching = true, searchError = null) }
            when (val res = repo.searchStocks(trimmed)) {
                is ApiResult.Success -> setState {
                    copy(isSearching = false, searchResults = res.data, searchError = null)
                }
                is ApiResult.Error -> setState {
                    copy(isSearching = false, searchResults = emptyList(), searchError = res.message)
                }
                ApiResult.Loading -> Unit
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
