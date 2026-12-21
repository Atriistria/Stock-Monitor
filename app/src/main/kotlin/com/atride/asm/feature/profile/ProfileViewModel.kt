package com.atride.asm.feature.profile

import androidx.lifecycle.viewModelScope
import com.atride.asm.core.model.TaskStatus
import com.atride.asm.core.mvi.BaseViewModel
import com.atride.asm.core.network.AgentServerApiClient
import com.atride.asm.core.network.ApiResult
import com.atride.asm.data.ai.AiAnalysisService
import com.atride.asm.data.ai.AiConfigStore
import com.atride.asm.data.ai.AiProviderConfig
import com.atride.asm.data.ai.LlmProviderDialect
import com.atride.asm.data.ai.LlmProviderProfile
import com.atride.asm.data.repository.MonitorTaskRepository
import com.atride.asm.data.repository.PaperTradingRepository
import com.atride.asm.data.repository.PersonalLedgerRepository
import com.atride.asm.data.repository.WatchlistRepository
import com.atride.asm.feature.profile.model.AggregatedPaperSummary
import com.atride.asm.feature.profile.model.ProfileUiEffect
import com.atride.asm.feature.profile.model.ProfileUiIntent
import com.atride.asm.feature.profile.model.ProfileUiState
import kotlinx.coroutines.launch

class ProfileViewModel(
    private val aiConfigStore: AiConfigStore,
    private val aiAnalysisService: AiAnalysisService,
    private val watchlistRepository: WatchlistRepository,
    private val monitorTaskRepository: MonitorTaskRepository,
    private val paperTradingRepository: PaperTradingRepository,
    private val agentServerApiClient: AgentServerApiClient,
    private val personalLedgerRepository: PersonalLedgerRepository? = null
) : BaseViewModel<ProfileUiState, ProfileUiIntent, ProfileUiEffect>(ProfileUiState()) {

    init {
        observeLocalSources()
        refreshRemoteTelemetry()
    }

    private fun observeLocalSources() {
        viewModelScope.launch {
            aiConfigStore.config.collect { config ->
                setState { copy(aiConfig = config) }
            }
        }
        viewModelScope.launch {
            watchlistRepository.getWatchlist().collect { stocks ->
                setState { copy(watchlistCount = stocks.size) }
            }
        }
        viewModelScope.launch {
            monitorTaskRepository.getTasks().collect { tasks ->
                val running = tasks.count { it.status == TaskStatus.RUNNING }
                setState { copy(runningTaskCount = running, totalTaskCount = tasks.size) }
            }
        }
        personalLedgerRepository?.let { ledgerRepo ->
            viewModelScope.launch {
                ledgerRepo.observeLedgerSummary().collect { summary ->
                    setState { copy(personalLedgerSummary = summary) }
                }
            }
            viewModelScope.launch {
                ledgerRepo.refreshLiveQuotes()
            }
        }
    }

    override suspend fun handleIntent(intent: ProfileUiIntent) {
        when (intent) {
            ProfileUiIntent.Refresh -> {
                refreshRemoteTelemetry()
                personalLedgerRepository?.let { ledgerRepo ->
                    viewModelScope.launch { ledgerRepo.refreshLiveQuotes() }
                }
            }
            is ProfileUiIntent.SelectLedgerTab -> setState { copy(selectedLedgerTab = intent.tab) }
            ProfileUiIntent.OpenModelsDialog -> {
                setState {
                    copy(
                        isModelsDialogVisible = true,
                        profileTestMessage = null,
                        profileTestSuccess = null
                    )
                }
                refreshRemoteTelemetry()
            }
            ProfileUiIntent.CloseModelsDialog -> setState { copy(isModelsDialogVisible = false) }
            ProfileUiIntent.OpenServerDialog -> {
                setState {
                    copy(
                        isServerDialogVisible = true,
                        serverTestMessage = null,
                        serverTestSuccess = null,
                        hithinkTestMessage = null,
                        hithinkTestSuccess = null
                    )
                }
                refreshHithinkStatus()
            }
            ProfileUiIntent.CloseServerDialog -> setState { copy(isServerDialogVisible = false) }
            is ProfileUiIntent.SelectActiveProfile -> selectActiveProfile(intent.profileId)
            is ProfileUiIntent.UpsertProfile -> upsertProfile(intent.profile, intent.makeDefault)
            is ProfileUiIntent.DeleteProfile -> deleteProfile(intent.profileId)
            is ProfileUiIntent.TestProfile -> testProfile(intent.profile)
            ProfileUiIntent.ClearProfileTestMessage -> setState {
                copy(profileTestMessage = null, profileTestSuccess = null)
            }
            is ProfileUiIntent.UpdateAgentServerUrl -> updateAgentServerUrl(intent.url)
            is ProfileUiIntent.TestAgentServer -> testAgentServer(intent.url)
            is ProfileUiIntent.SaveHithinkApiKey -> saveHithinkApiKey(intent.apiKey)
            ProfileUiIntent.ClearHithinkApiKey -> clearHithinkApiKey()
            is ProfileUiIntent.TestHithinkApiKey -> testHithinkApiKey(intent.apiKey)
        }
    }

    suspend fun fetchAvailableModels(
        apiKey: String,
        baseUrl: String,
        dialect: LlmProviderDialect
    ): Result<List<String>> = aiAnalysisService.fetchAvailableModels(
        apiKey = apiKey,
        baseUrl = baseUrl,
        dialect = dialect
    )

    private fun refreshRemoteTelemetry() {
        viewModelScope.launch {
            setState { copy(isCheckingServer = true) }
            when (val health = agentServerApiClient.checkHealth()) {
                is ApiResult.Success -> {
                    setState {
                        copy(
                            isServerOnline = true,
                            isCheckingServer = false,
                            serverRuntimeLabel = health.data.runtime.ifBlank { "Koog Agent" },
                            serverToolCount = health.data.registeredTools.size
                        )
                    }
                    loadPaperSummary()
                    refreshHithinkStatus()
                }
                is ApiResult.Error -> {
                    setState {
                        copy(
                            isServerOnline = false,
                            isCheckingServer = false
                        )
                    }
                }
                is ApiResult.Loading -> Unit
            }
        }
    }

    private suspend fun loadPaperSummary() {
        when (val res = paperTradingRepository.loadDashboard()) {
            is ApiResult.Success -> {
                val dashboard = res.data
                val arena = dashboard.arenaComparison
                val summary = if (arena.isNotEmpty()) {
                    val totalEquity = arena.sumOf { it.totalAsset }
                    val totalInitial = arena.sumOf { it.initialCash }
                    val totalCash = arena.sumOf { it.cashBalance }
                    val totalPosVal = (totalEquity - totalCash).coerceAtLeast(0.0)
                    val totalPnl = totalEquity - totalInitial
                    val returnPct = if (totalInitial > 0.0) (totalPnl / totalInitial) * 100.0 else 0.0
                    val exposurePct = if (totalEquity > 0.0) (totalPosVal / totalEquity) * 100.0 else 0.0
                    val openCount = arena.sumOf { it.openPositionCount }
                    AggregatedPaperSummary(
                        portfolioCount = arena.size,
                        totalEquity = totalEquity,
                        totalInitialCash = totalInitial,
                        totalCashBalance = totalCash,
                        totalPositionValue = totalPosVal,
                        totalPnl = totalPnl,
                        totalReturnPct = returnPct,
                        exposureRatioPct = exposurePct,
                        openPositionCount = openCount
                    )
                } else {
                    val rev = dashboard.review
                    val cash = dashboard.portfolio.cashBalance
                    val equity = rev.currentTotalAsset
                    val posVal = (equity - cash).coerceAtLeast(0.0)
                    AggregatedPaperSummary(
                        portfolioCount = 1,
                        totalEquity = equity,
                        totalInitialCash = rev.initialCash,
                        totalCashBalance = cash,
                        totalPositionValue = posVal,
                        totalPnl = rev.cumulativePnlCny,
                        totalReturnPct = rev.cumulativeReturnPct,
                        exposureRatioPct = if (equity > 0.0) (posVal / equity) * 100.0 else 0.0,
                        openPositionCount = dashboard.positions.size
                    )
                }
                val boundMap = dashboard.allActivePortfolios
                    .filter { !it.llmProfileId.isNullOrBlank() }
                    .groupBy { it.llmProfileId!! }
                    .mapValues { (_, list) -> list.map { it.name } }
                setState {
                    copy(
                        paperSummary = summary,
                        boundPortfolioNamesByProfileId = boundMap
                    )
                }
            }
            is ApiResult.Error, is ApiResult.Loading -> Unit
        }
    }

    private fun selectActiveProfile(profileId: String) {
        viewModelScope.launch {
            val updated = aiConfigStore.setActiveProfile(profileId)
            paperTradingRepository.syncLlmProfiles(updated.profiles, updated.activeProfileId)
        }
    }

    private fun upsertProfile(profile: LlmProviderProfile, makeDefault: Boolean) {
        viewModelScope.launch {
            val updated = aiConfigStore.upsertProfile(profile, makeDefault = makeDefault)
            paperTradingRepository.syncLlmProfiles(updated.profiles, updated.activeProfileId)
        }
    }

    private fun deleteProfile(profileId: String) {
        viewModelScope.launch {
            val updated = aiConfigStore.deleteProfile(profileId)
            paperTradingRepository.deleteLlmProfileOnServer(profileId)
            paperTradingRepository.syncLlmProfiles(updated.profiles, updated.activeProfileId)
            refreshRemoteTelemetry()
        }
    }

    private fun testProfile(profile: LlmProviderProfile) {
        viewModelScope.launch {
            setState {
                copy(
                    isTestingProfile = true,
                    profileTestMessage = "${profile.name} (${profile.normalizedModel})",
                    profileTestSuccess = null
                )
            }
            val result = aiAnalysisService.testConnection(
                AiProviderConfig(
                    apiKey = profile.apiKey,
                    baseUrl = profile.normalizedBaseUrl,
                    model = profile.normalizedModel,
                    enableThinking = profile.enableThinking,
                    reasoningEffort = profile.normalizedReasoningEffort,
                    dialect = profile.dialect,
                    activeProfileId = profile.id,
                    activeProfileName = profile.name
                )
            )
            result.fold(
                onSuccess = { msg ->
                    setState {
                        copy(
                            isTestingProfile = false,
                            profileTestMessage = msg,
                            profileTestSuccess = true
                        )
                    }
                },
                onFailure = { err ->
                    setState {
                        copy(
                            isTestingProfile = false,
                            profileTestMessage = err.message ?: "Connection failed",
                            profileTestSuccess = false
                        )
                    }
                }
            )
        }
    }

    private fun updateAgentServerUrl(url: String) {
        viewModelScope.launch {
            aiConfigStore.updateAgentServerUrl(url)
            setState { copy(isServerDialogVisible = false) }
            refreshRemoteTelemetry()
        }
    }

    private fun testAgentServer(url: String) {
        viewModelScope.launch {
            setState {
                copy(
                    isCheckingServer = true,
                    serverTestMessage = null,
                    serverTestSuccess = null
                )
            }
            aiConfigStore.updateAgentServerUrl(url)
            when (val res = agentServerApiClient.checkHealth()) {
                is ApiResult.Success -> {
                    val runtime = res.data.runtime.ifBlank { "Koog Agent" }
                    val tools = res.data.registeredTools.size
                    setState {
                        copy(
                            isServerOnline = true,
                            isCheckingServer = false,
                            serverRuntimeLabel = runtime,
                            serverToolCount = tools,
                            serverTestMessage = "$runtime · $tools tools",
                            serverTestSuccess = true
                        )
                    }
                    loadPaperSummary()
                    refreshHithinkStatus()
                }
                is ApiResult.Error -> {
                    setState {
                        copy(
                            isServerOnline = false,
                            isCheckingServer = false,
                            serverTestMessage = res.message,
                            serverTestSuccess = false
                        )
                    }
                }
                is ApiResult.Loading -> Unit
            }
        }
    }

    private fun refreshHithinkStatus() {
        viewModelScope.launch {
            when (val res = agentServerApiClient.getHithinkStatus()) {
                is ApiResult.Success -> setState { copy(hithinkStatus = res.data) }
                is ApiResult.Error, is ApiResult.Loading -> Unit
            }
        }
    }

    private fun saveHithinkApiKey(apiKey: String) {
        val clean = apiKey.trim()
        if (clean.isBlank()) return
        viewModelScope.launch {
            setState { copy(isTestingHithink = true, hithinkTestMessage = null, hithinkTestSuccess = null) }
            when (val res = agentServerApiClient.updateHithinkApiKey(apiKey = clean, clearKey = false)) {
                is ApiResult.Success -> {
                    setState {
                        copy(
                            hithinkStatus = res.data,
                            isTestingHithink = false,
                            hithinkTestMessage = "已保存（${res.data.maskedKey}），量化与 AI 投研将自动启用增强",
                            hithinkTestSuccess = true
                        )
                    }
                }
                is ApiResult.Error -> {
                    setState {
                        copy(
                            isTestingHithink = false,
                            hithinkTestMessage = res.message,
                            hithinkTestSuccess = false
                        )
                    }
                }
                is ApiResult.Loading -> Unit
            }
        }
    }

    private fun clearHithinkApiKey() {
        viewModelScope.launch {
            setState { copy(isTestingHithink = true, hithinkTestMessage = null, hithinkTestSuccess = null) }
            when (val res = agentServerApiClient.updateHithinkApiKey(apiKey = "", clearKey = true)) {
                is ApiResult.Success -> {
                    setState {
                        copy(
                            hithinkStatus = res.data,
                            isTestingHithink = false,
                            hithinkTestMessage = "已清除同花顺 Key，已切回免费基础数据源",
                            hithinkTestSuccess = true
                        )
                    }
                }
                is ApiResult.Error -> {
                    setState {
                        copy(
                            isTestingHithink = false,
                            hithinkTestMessage = res.message,
                            hithinkTestSuccess = false
                        )
                    }
                }
                is ApiResult.Loading -> Unit
            }
        }
    }

    private fun testHithinkApiKey(apiKey: String) {
        viewModelScope.launch {
            setState { copy(isTestingHithink = true, hithinkTestMessage = null, hithinkTestSuccess = null) }
            when (val res = agentServerApiClient.testHithinkApiKey(apiKey)) {
                is ApiResult.Success -> {
                    setState {
                        copy(
                            isTestingHithink = false,
                            hithinkTestMessage = res.data.message,
                            hithinkTestSuccess = res.data.ok
                        )
                    }
                    refreshHithinkStatus()
                }
                is ApiResult.Error -> {
                    setState {
                        copy(
                            isTestingHithink = false,
                            hithinkTestMessage = res.message,
                            hithinkTestSuccess = false
                        )
                    }
                }
                is ApiResult.Loading -> Unit
            }
        }
    }
}
