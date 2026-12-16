package com.atride.asm.feature.analysis

import androidx.lifecycle.viewModelScope
import com.atride.asm.core.mvi.BaseViewModel
import com.atride.asm.core.network.ApiResult
import com.atride.asm.core.network.SecIdResolver
import com.atride.asm.data.ai.AiAnalysisService
import com.atride.asm.data.ai.AiConfigStore
import com.atride.asm.data.ai.AiProviderConfig
import com.atride.asm.data.ai.LlmProviderProfile
import com.atride.asm.data.repository.AnalysisRepository
import com.atride.asm.data.repository.PaperTradingRepository
import com.atride.asm.data.repository.WatchlistRepository
import com.atride.asm.feature.analysis.model.AnalysisUiEffect
import com.atride.asm.feature.analysis.model.AnalysisUiIntent
import com.atride.asm.feature.analysis.model.AnalysisUiState
import com.atride.asm.ui.i18n.trRuntime
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

class AnalysisViewModel(
    private val analysisRepository: AnalysisRepository,
    private val aiConfigStore: AiConfigStore,
    private val aiAnalysisService: AiAnalysisService,
    private val watchlistRepository: WatchlistRepository? = null,
    private val paperTradingRepository: PaperTradingRepository? = null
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
                sendEffect(AnalysisUiEffect.ShowToast(trRuntime("已清空对话记录", "Conversation cleared")))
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
                    AnalysisUiEffect.ShowToast(
                        trRuntime(
                            "已切换分析标的：${intent.candidate.name} (${intent.candidate.symbol})",
                            "Switched context: ${intent.candidate.name} (${intent.candidate.symbol})"
                        )
                    )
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
                        prompt = trRuntime("基于事实【${intent.fact}】创建持续监控", "Create alert from fact: ${intent.fact}")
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
                refreshBoundPortfoliosBestEffort()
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
            AnalysisUiIntent.ClearConnectionTestMessage -> {
                setState {
                    copy(
                        connectionTestMessage = null,
                        connectionTestSuccess = null
                    )
                }
            }
            is AnalysisUiIntent.UpsertLlmProfile -> {
                val updated = aiConfigStore.upsertProfile(intent.profile, makeDefault = intent.makeDefault)
                syncProfilesToServerBestEffort(updated)
                val saved = updated.profiles.firstOrNull { it.id == intent.profile.id }
                    ?: updated.profiles.lastOrNull()
                val label = saved?.let { "${it.name}（${it.displayModelTag}）" } ?: intent.profile.name
                sendEffect(AnalysisUiEffect.ShowToast(trRuntime("模型方案已保存：$label", "Profile saved: $label")))
            }
            is AnalysisUiIntent.SetActiveLlmProfile -> {
                val updated = aiConfigStore.setActiveProfile(intent.profileId)
                syncProfilesToServerBestEffort(updated)
                sendEffect(
                    AnalysisUiEffect.ShowToast(
                        trRuntime(
                            "已切换全局默认模型：${updated.activeProfileName}（${updated.displayModeLabel}）",
                            "Default model switched: ${updated.activeProfileName} (${updated.normalizedModel})"
                        )
                    )
                )
            }
            is AnalysisUiIntent.DeleteLlmProfile -> {
                val affectedNames = currentState.boundPortfolioNamesByProfileId[intent.profileId].orEmpty()
                val updated = aiConfigStore.deleteProfile(intent.profileId)
                val serverFallbackIds = deleteAndSyncProfileOnServer(intent.profileId, updated)
                refreshBoundPortfoliosBestEffort()
                val msg = when {
                    affectedNames.isNotEmpty() ->
                        trRuntime(
                            "已删除方案，${affectedNames.joinToString("、")} 已自动回退至全局默认模型",
                            "Profile deleted; ${affectedNames.joinToString(", ")} fell back to global default"
                        )
                    serverFallbackIds.isNotEmpty() ->
                        trRuntime(
                            "已删除方案，${serverFallbackIds.size} 个模拟账户已自动回退至全局默认模型",
                            "Profile deleted; ${serverFallbackIds.size} portfolio(s) fell back to global default"
                        )
                    else -> trRuntime("已删除模型方案", "Profile deleted")
                }
                sendEffect(AnalysisUiEffect.ShowToast(msg))
            }
            is AnalysisUiIntent.UpdateAgentServerUrl -> {
                val updated = aiConfigStore.updateAgentServerUrl(intent.agentServerBaseUrl)
                syncProfilesToServerBestEffort(updated)
                sendEffect(AnalysisUiEffect.ShowToast(trRuntime("Agent 后端地址已保存并同步方案", "Agent server URL saved and synced")))
            }
            is AnalysisUiIntent.TestLlmProfile -> {
                testProfileConnection(intent.profile)
            }
        }
    }

    private suspend fun testProfileConnection(profile: LlmProviderProfile) {
        setState {
            copy(
                isTestingConnection = true,
                connectionTestMessage = trRuntime(
                    "正在测试 ${profile.dialect.shortLabel}（${profile.normalizedModel}）...",
                    "Testing ${profile.dialect.shortLabel} (${profile.normalizedModel})…"
                ),
                connectionTestSuccess = null
            )
        }
        val effectiveKey = profile.apiKey.trim().ifBlank {
            currentState.aiConfig.profiles.firstOrNull { it.id == profile.id }?.apiKey.orEmpty()
        }
        val result = aiAnalysisService.testConnection(
            AiProviderConfig(
                apiKey = effectiveKey,
                baseUrl = profile.normalizedBaseUrl,
                model = profile.normalizedModel,
                enableThinking = false,
                reasoningEffort = profile.normalizedReasoningEffort,
                dialect = profile.dialect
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
                        connectionTestMessage = trRuntime(
                            "测试失败：${err.message ?: "请检查网络或 API Key"}",
                            "Test failed: ${err.message ?: "Check network or API Key"}"
                        ),
                        connectionTestSuccess = false
                    )
                }
            }
        )
    }

    suspend fun fetchAvailableModels(
        apiKey: String,
        baseUrl: String,
        dialect: com.atride.asm.data.ai.LlmProviderDialect
    ): Result<List<String>> = aiAnalysisService.fetchAvailableModels(apiKey, baseUrl, dialect)

    private fun refreshBoundPortfoliosBestEffort() {
        val repo = paperTradingRepository ?: return
        viewModelScope.launch {
            val res = runCatching { repo.loadDashboard() }.getOrNull()
            if (res is ApiResult.Success) {
                val map = res.data.allActivePortfolios
                    .filter { !it.llmProfileId.isNullOrBlank() }
                    .groupBy { it.llmProfileId!! }
                    .mapValues { (_, list) -> list.map { it.name } }
                setState { copy(boundPortfolioNamesByProfileId = map) }
            }
        }
    }

    private fun syncProfilesToServerBestEffort(config: AiProviderConfig) {
        val repo = paperTradingRepository ?: return
        viewModelScope.launch {
            runCatching { repo.syncLlmProfiles(config.profiles, config.activeProfileId) }
        }
    }

    private suspend fun deleteAndSyncProfileOnServer(
        deletedId: String,
        updated: AiProviderConfig
    ): List<String> {
        val repo = paperTradingRepository ?: return emptyList()
        val delRes = runCatching { repo.deleteLlmProfileOnServer(deletedId) }.getOrNull()
        val syncRes = runCatching { repo.syncLlmProfiles(updated.profiles, updated.activeProfileId) }.getOrNull()
        val fromDel = (delRes as? ApiResult.Success)?.data.orEmpty()
        val fromSync = (syncRes as? ApiResult.Success)?.data.orEmpty()
        return (fromDel + fromSync).distinct()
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
