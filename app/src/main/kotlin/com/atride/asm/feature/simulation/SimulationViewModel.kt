package com.atride.asm.feature.simulation

import androidx.lifecycle.viewModelScope
import com.atride.asm.core.model.AnalysisTriggerType
import com.atride.asm.core.model.PaperPortfolio
import com.atride.asm.core.model.PortfolioDashboard
import com.atride.asm.core.model.PortfolioMode
import com.atride.asm.core.mvi.BaseViewModel
import com.atride.asm.core.network.ApiResult
import com.atride.asm.data.ai.AiAnalysisService
import com.atride.asm.data.ai.AiConfigStore
import com.atride.asm.data.ai.AiProviderConfig
import com.atride.asm.data.ai.LlmProviderProfile
import com.atride.asm.data.repository.DecisionRepository
import com.atride.asm.data.repository.PaperTradingRepository
import com.atride.asm.data.repository.WatchlistRepository
import com.atride.asm.feature.simulation.model.FillPnlFilter
import com.atride.asm.feature.simulation.model.SimulationUiEffect
import com.atride.asm.feature.simulation.model.SimulationUiIntent
import com.atride.asm.feature.simulation.model.SimulationUiState
import com.atride.asm.ui.i18n.trRuntime
import com.atride.asm.feature.simulation.model.TradeSideFilter
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

class SimulationViewModel(
    private val paperTradingRepository: PaperTradingRepository,
    private val watchlistRepository: WatchlistRepository,
    private val decisionRepository: DecisionRepository,
    private val aiConfigStore: AiConfigStore? = null,
    private val aiAnalysisService: AiAnalysisService? = null
) : BaseViewModel<SimulationUiState, SimulationUiIntent, SimulationUiEffect>(SimulationUiState()) {

    private data class CachedDashboard(
        val dashboard: PortfolioDashboard,
        val fetchedAtMs: Long
    )

    private val dashboardCache = LinkedHashMap<String, CachedDashboard>()
    private var dashboardRequestJob: Job? = null
    private var prefetchJob: Job? = null

    init {
        aiConfigStore?.config?.onEach { cfg ->
            setState {
                copy(
                    availableLlmProfiles = cfg.profiles,
                    defaultLlmModelLabel = "${cfg.activeProfileName} (${cfg.displayModeLabel})"
                )
            }
        }?.launchIn(viewModelScope)

        viewModelScope.launch {
            syncLlmProfilesSilently()
            syncWatchlistSilently()
            loadDashboard(showSpinner = true, triggerPrefetch = true)
        }
    }

    override suspend fun handleIntent(intent: SimulationUiIntent) {
        when (intent) {
            SimulationUiIntent.Refresh -> {
                invalidateCache()
                syncLlmProfilesSilently()
                syncWatchlistSilently()
                loadDashboard(
                    showSpinner = true,
                    portfolioId = currentState.selectedPortfolioId,
                    triggerPrefetch = true
                )
            }
            is SimulationUiIntent.SelectPortfolio -> selectPortfolio(intent.portfolioId)
            is SimulationUiIntent.SelectSubTab -> setState { copy(selectedSubTab = intent.tab) }
            is SimulationUiIntent.SelectEquityRange -> setState { copy(selectedRange = intent.range) }
            is SimulationUiIntent.SelectOrdersSection -> setState { copy(ordersSectionMode = intent.mode) }
            is SimulationUiIntent.SelectOrderSideFilter -> setState { copy(orderSideFilter = intent.filter) }
            is SimulationUiIntent.SelectOrderStatusFilter -> setState { copy(orderStatusFilter = intent.filter) }
            is SimulationUiIntent.SelectFillSideFilter -> setState {
                copy(
                    fillSideFilter = intent.filter,
                    fillPnlFilter = if (intent.filter == TradeSideFilter.BUY) FillPnlFilter.ALL else fillPnlFilter
                )
            }
            is SimulationUiIntent.SelectFillPnlFilter -> setState {
                copy(
                    fillPnlFilter = intent.filter,
                    fillSideFilter = if (intent.filter != FillPnlFilter.ALL && fillSideFilter == TradeSideFilter.BUY) {
                        TradeSideFilter.ALL
                    } else {
                        fillSideFilter
                    }
                )
            }
            SimulationUiIntent.TriggerManualSelfReview -> triggerManualSelfReview()
            is SimulationUiIntent.SwitchPortfolioMode -> switchMode(intent.mode)
            SimulationUiIntent.SettlePendingOrders -> settleOrders()
            SimulationUiIntent.RefreshValuationAndEval -> refreshValuation()
            is SimulationUiIntent.RunAutonomousDiscovery -> runAutonomousDiscovery(intent.maxCandidates)
            is SimulationUiIntent.RunArenaAllPortfolios -> runArenaAllPortfolios(intent.maxCandidates)
            SimulationUiIntent.RunWatchlistBatch -> runWatchlistBatch()
            SimulationUiIntent.OpenCreatePortfolioDialog -> setState {
                copy(
                    isCreatePortfolioDialogVisible = true,
                    lastQuickCreatedProfileId = null,
                    quickLlmTestMessage = null,
                    quickLlmTestSuccess = null
                )
            }
            SimulationUiIntent.CloseCreatePortfolioDialog -> setState { copy(isCreatePortfolioDialogVisible = false) }
            is SimulationUiIntent.CreateExperimentPortfolio -> createExperimentPortfolio(intent)
            SimulationUiIntent.OpenSettingsDialog -> setState {
                copy(
                    isSettingsDialogVisible = true,
                    lastQuickCreatedProfileId = null,
                    quickLlmTestMessage = null,
                    quickLlmTestSuccess = null
                )
            }
            SimulationUiIntent.CloseSettingsDialog -> setState { copy(isSettingsDialogVisible = false) }
            is SimulationUiIntent.SavePortfolioSettings -> saveSettings(intent)
            SimulationUiIntent.OpenResetDialog -> setState { copy(isResetDialogVisible = true) }
            SimulationUiIntent.CloseResetDialog -> setState { copy(isResetDialogVisible = false) }
            is SimulationUiIntent.ConfirmResetPortfolio -> resetPortfolio(intent.initialCash, intent.name)
            is SimulationUiIntent.OpenOrderDetail -> openOrderDetail(intent.orderId)
            SimulationUiIntent.CloseOrderDetail -> setState { copy(selectedOrderDetail = null) }
            is SimulationUiIntent.CancelPendingOrder -> cancelOrder(intent.orderId)
            is SimulationUiIntent.OpenStockDetail -> sendEffect(
                SimulationUiEffect.NavigateToDetail(
                    symbol = intent.symbol,
                    portfolioId = currentState.dashboard?.portfolio?.id ?: currentState.selectedPortfolioId
                )
            )
            is SimulationUiIntent.QuickAddLlmProfile -> quickAddLlmProfile(intent.profile, intent.makeDefault)
            is SimulationUiIntent.TestQuickLlmProfile -> testQuickLlmProfile(intent.profile)
            SimulationUiIntent.ClearQuickLlmTestState -> setState {
                copy(isTestingQuickLlm = false, quickLlmTestMessage = null, quickLlmTestSuccess = null)
            }
        }
    }

    suspend fun fetchAvailableModels(
        apiKey: String,
        baseUrl: String,
        dialect: com.atride.asm.data.ai.LlmProviderDialect
    ): Result<List<String>> = aiAnalysisService?.fetchAvailableModels(apiKey, baseUrl, dialect)
        ?: Result.failure(IllegalStateException(trRuntime("在线拉取服务未初始化", "Model fetcher service not initialized")))

    private suspend fun quickAddLlmProfile(profile: LlmProviderProfile, makeDefault: Boolean) {
        val store = aiConfigStore ?: return
        val updated = store.upsertProfile(profile, makeDefault = makeDefault)
        runCatching { paperTradingRepository.syncLlmProfiles(updated.profiles, updated.activeProfileId) }
        val saved = updated.profiles.firstOrNull { it.id == profile.id } ?: updated.profiles.lastOrNull()
        setState {
            copy(
                availableLlmProfiles = updated.profiles,
                defaultLlmModelLabel = "${updated.activeProfileName} (${updated.displayModeLabel})",
                lastQuickCreatedProfileId = saved?.id,
                isTestingQuickLlm = false,
                quickLlmTestMessage = null,
                quickLlmTestSuccess = null
            )
        }
        sendEffect(
            SimulationUiEffect.ShowToast(
                trRuntime(
                    "已新增模型方案「${saved?.name ?: profile.name}」，已自动选中",
                    "Added model profile \"${saved?.name ?: profile.name}\" and selected it"
                )
            )
        )
    }

    private suspend fun testQuickLlmProfile(profile: LlmProviderProfile) {
        val svc = aiAnalysisService ?: return
        setState {
            copy(
                isTestingQuickLlm = true,
                quickLlmTestMessage = trRuntime(
                    "正在测试 ${profile.dialect.shortLabel}（${profile.normalizedModel}）...",
                    "Testing ${profile.dialect.shortLabel} (${profile.normalizedModel})…"
                ),
                quickLlmTestSuccess = null
            )
        }
        val res = svc.testConnection(
            AiProviderConfig(
                apiKey = profile.apiKey.trim(),
                baseUrl = profile.normalizedBaseUrl,
                model = profile.normalizedModel,
                enableThinking = false,
                reasoningEffort = profile.normalizedReasoningEffort,
                dialect = profile.dialect
            )
        )
        res.fold(
            onSuccess = { msg ->
                setState {
                    copy(
                        isTestingQuickLlm = false,
                        quickLlmTestMessage = msg,
                        quickLlmTestSuccess = true
                    )
                }
            },
            onFailure = { err ->
                setState {
                    copy(
                        isTestingQuickLlm = false,
                        quickLlmTestMessage = trRuntime(
                            "测试失败：${err.message ?: "请检查网络或 API Key"}",
                            "Test failed: ${err.message ?: "Check network or API Key"}"
                        ),
                        quickLlmTestSuccess = false
                    )
                }
            }
        )
    }

    private suspend fun syncLlmProfilesSilently() {
        val store = aiConfigStore ?: return
        val cfg = runCatching { store.currentConfig() }.getOrNull() ?: return
        if (cfg.profiles.isNotEmpty()) {
            runCatching { paperTradingRepository.syncLlmProfiles(cfg.profiles, cfg.activeProfileId) }
        }
    }

    private suspend fun syncWatchlistSilently() {
        val stocks = runCatching { watchlistRepository.getWatchlist().first() }.getOrDefault(emptyList())
        if (stocks.isNotEmpty()) {
            paperTradingRepository.syncWatchlist(stocks)
        }
    }

    private fun invalidateCache() {
        prefetchJob?.cancel()
        dashboardCache.clear()
    }

    private fun selectPortfolio(portfolioId: String) {
        val current = currentState
        if (current.selectedPortfolioId == portfolioId && current.dashboard?.portfolio?.id == portfolioId) {
            return
        }

        dashboardRequestJob?.cancel()
        val cached = dashboardCache[portfolioId]
        val nowMs = System.currentTimeMillis()
        if (cached != null) {
            // 命中内存缓存：0ms 立即切换，零闪烁、零卡顿
            setState {
                copy(
                    selectedPortfolioId = portfolioId,
                    dashboard = cached.dashboard,
                    isLoading = false,
                    isSwitchingPortfolio = false,
                    errorMessage = null
                )
            }
            if (nowMs - cached.fetchedAtMs >= CACHE_REVALIDATE_MS) {
                dashboardRequestJob = viewModelScope.launch {
                    fetchAndApplyDashboard(
                        portfolioId = portfolioId,
                        showSpinner = false,
                        isSwitch = false,
                        triggerPrefetch = false
                    )
                }
            }
            return
        }

        // 未命中缓存：先乐观高亮选中项 + 极细顶部进度条，同时取消旧请求防止连点竞态回跳
        setState {
            copy(
                selectedPortfolioId = portfolioId,
                isSwitchingPortfolio = true,
                errorMessage = null
            )
        }
        dashboardRequestJob = viewModelScope.launch {
            fetchAndApplyDashboard(
                portfolioId = portfolioId,
                showSpinner = false,
                isSwitch = true,
                triggerPrefetch = false
            )
        }
    }

    private suspend fun loadDashboard(
        showSpinner: Boolean,
        portfolioId: String? = currentState.selectedPortfolioId,
        triggerPrefetch: Boolean = true,
        clearCache: Boolean = true
    ) {
        if (clearCache) invalidateCache()
        dashboardRequestJob?.cancel()
        fetchAndApplyDashboard(
            portfolioId = portfolioId,
            showSpinner = showSpinner,
            isSwitch = false,
            triggerPrefetch = triggerPrefetch
        )
    }

    private suspend fun fetchAndApplyDashboard(
        portfolioId: String?,
        showSpinner: Boolean,
        isSwitch: Boolean,
        triggerPrefetch: Boolean
    ) {
        if (showSpinner) setState { copy(isLoading = true, errorMessage = null) }
        when (val res = paperTradingRepository.loadDashboard(portfolioId)) {
            is ApiResult.Success -> {
                val data = res.data
                val nowMs = System.currentTimeMillis()
                dashboardCache[data.portfolio.id] = CachedDashboard(data, nowMs)
                // 防止用户快速切走后旧请求覆写当前选中的策略
                val requestedId = portfolioId?.takeIf { it.isNotBlank() }
                val activeSelection = currentState.selectedPortfolioId
                if (requestedId == null || activeSelection == null || activeSelection == requestedId) {
                    setState {
                        copy(
                            isLoading = false,
                            isSwitchingPortfolio = false,
                            dashboard = data,
                            selectedPortfolioId = data.portfolio.id,
                            errorMessage = null
                        )
                    }
                } else if (isSwitch) {
                    setState { copy(isSwitchingPortfolio = false) }
                }
                if (triggerPrefetch) {
                    prefetchOtherPortfolios(
                        allActive = data.allActivePortfolios,
                        excludeId = data.portfolio.id
                    )
                }
            }
            is ApiResult.Error -> {
                val hint = if (res.message.contains("404")) {
                    trRuntime(
                        "检测到 Termux 中运行的仍是旧版 agent-server（HTTP 404）。请先 Ctrl+C 停止旧服务，再覆盖新版 agent-server-all.jar 并重启。",
                        "Outdated agent-server detected (HTTP 404). Please restart Termux with the latest agent-server-all.jar."
                    )
                } else {
                    trRuntime(
                        "无法连接 Agent 模拟服务（${res.message}）。请确认 Termux 已运行 sh ~/agent-server/start-termux.sh。",
                        "Cannot connect to Agent Server (${res.message}). Verify the server is running."
                    )
                }
                val hasExistingDashboard = currentState.dashboard != null
                setState {
                    copy(
                        isLoading = false,
                        isSwitchingPortfolio = false,
                        selectedPortfolioId = if (isSwitch && hasExistingDashboard) dashboard?.portfolio?.id else selectedPortfolioId,
                        errorMessage = if (hasExistingDashboard) null else hint
                    )
                }
                if (isSwitch && hasExistingDashboard) {
                    sendEffect(SimulationUiEffect.ShowToast(trRuntime("切换策略失败：${res.message}", "Failed to switch portfolio: ${res.message}")))
                }
            }
            ApiResult.Loading -> Unit
        }
    }

    /**
     * 首屏加载后静默预热其余对照策略看板到内存缓存，
     * 这样进入「复盘」切换任意策略时可实现 0ms 瞬切。
     */
    private fun prefetchOtherPortfolios(allActive: List<PaperPortfolio>, excludeId: String) {
        val candidates = allActive
            .asSequence()
            .map { it.id }
            .filter { it != excludeId }
            .take(MAX_PREFETCH_PORTFOLIOS)
            .toList()
        if (candidates.isEmpty()) return

        prefetchJob?.cancel()
        prefetchJob = viewModelScope.launch {
            delay(250L)
            for (pfId in candidates) {
                val existing = dashboardCache[pfId]
                if (existing != null && System.currentTimeMillis() - existing.fetchedAtMs < CACHE_REVALIDATE_MS) {
                    continue
                }
                val res = paperTradingRepository.loadDashboard(pfId)
                if (res is ApiResult.Success) {
                    dashboardCache[res.data.portfolio.id] = CachedDashboard(res.data, System.currentTimeMillis())
                }
            }
        }
    }

    private companion object {
        const val CACHE_REVALIDATE_MS = 20_000L
        const val MAX_PREFETCH_PORTFOLIOS = 6
    }

    private suspend fun switchMode(mode: PortfolioMode) {
        val pfId = currentState.dashboard?.portfolio?.id ?: return
        setState { copy(isActionRunning = true, actionStatusText = trRuntime("切换模式中...", "Switching mode…")) }
        when (val res = paperTradingRepository.updateConfig(portfolioId = pfId, mode = mode)) {
            is ApiResult.Success -> {
                setState { copy(isActionRunning = false, actionStatusText = null) }
                sendEffect(SimulationUiEffect.ShowToast(trRuntime("已切换为「${mode.uiLabel}」模式（不影响历史成交）", "Switched to ${mode.name} mode")))
                loadDashboard(showSpinner = false)
            }
            is ApiResult.Error -> {
                setState { copy(isActionRunning = false, actionStatusText = null) }
                sendEffect(SimulationUiEffect.ShowToast(trRuntime("切换失败：${res.message}", "Switch failed: ${res.message}")))
            }
            ApiResult.Loading -> Unit
        }
    }

    private suspend fun createExperimentPortfolio(intent: SimulationUiIntent.CreateExperimentPortfolio) {
        setState { copy(isActionRunning = true, actionStatusText = trRuntime("创建新对照实验账户...", "Creating Arena portfolio…")) }
        syncLlmProfilesSilently()
        when (
            val res = paperTradingRepository.createPortfolio(
                name = intent.name,
                initialCash = intent.initialCash,
                promptProfileId = intent.promptProfileId,
                customStrategyDirective = intent.customDirective,
                llmProfileId = intent.llmProfileId,
                quantConfig = intent.quantConfig
            )
        ) {
            is ApiResult.Success -> {
                setState {
                    copy(
                        isActionRunning = false,
                        actionStatusText = null,
                        isCreatePortfolioDialogVisible = false,
                        selectedPortfolioId = res.data.id
                    )
                }
                sendEffect(
                    SimulationUiEffect.ShowToast(
                        trRuntime(
                            "已创建对照账户「${res.data.name}」（¥${String.format("%.0f", res.data.initialCash)}）",
                            "Created portfolio \"${res.data.name}\" (¥${String.format("%.0f", res.data.initialCash)})"
                        )
                    )
                )
                loadDashboard(showSpinner = false, portfolioId = res.data.id)
            }
            is ApiResult.Error -> {
                setState { copy(isActionRunning = false, actionStatusText = null) }
                sendEffect(SimulationUiEffect.ShowToast(trRuntime("创建失败：${res.message}", "Create failed: ${res.message}")))
            }
            ApiResult.Loading -> Unit
        }
    }

    private suspend fun saveSettings(intent: SimulationUiIntent.SavePortfolioSettings) {
        val pfId = currentState.dashboard?.portfolio?.id ?: return
        setState { copy(isActionRunning = true, actionStatusText = trRuntime("保存策略、模型与风控配置...", "Saving strategy, model & risk settings…")) }
        syncLlmProfilesSilently()
        when (
            val res = paperTradingRepository.updateConfig(
                portfolioId = pfId,
                name = intent.name,
                mode = intent.mode,
                promptProfileId = intent.promptProfileId,
                customStrategyDirective = intent.customDirective,
                llmProfileId = intent.llmProfileId,
                clearLlmProfileBinding = intent.llmProfileId == null,
                quantConfig = intent.quantConfig,
                riskConfig = intent.riskConfig,
                feeConfig = intent.feeConfig
            )
        ) {
            is ApiResult.Success -> {
                setState {
                    copy(
                        isActionRunning = false,
                        actionStatusText = null,
                        isSettingsDialogVisible = false
                    )
                }
                sendEffect(SimulationUiEffect.ShowToast(trRuntime("模拟账户配置已更新（仅对后续新订单生效）", "Portfolio settings updated (applies to new orders)")))
                loadDashboard(showSpinner = false)
            }
            is ApiResult.Error -> {
                setState { copy(isActionRunning = false, actionStatusText = null) }
                sendEffect(SimulationUiEffect.ShowToast(trRuntime("保存失败：${res.message}", "Save failed: ${res.message}")))
            }
            ApiResult.Loading -> Unit
        }
    }

    private suspend fun resetPortfolio(initialCash: Double, name: String) {
        val pfId = currentState.dashboard?.portfolio?.id ?: return
        setState { copy(isActionRunning = true, actionStatusText = trRuntime("归档旧账户并初始化新账户...", "Archiving and resetting portfolio…")) }
        when (val res = paperTradingRepository.resetPortfolio(pfId, initialCash, name.takeIf { it.isNotBlank() })) {
            is ApiResult.Success -> {
                setState {
                    copy(
                        isActionRunning = false,
                        actionStatusText = null,
                        isResetDialogVisible = false,
                        selectedPortfolioId = res.data.id
                    )
                }
                sendEffect(
                    SimulationUiEffect.ShowToast(
                        trRuntime(
                            "已重置模拟账户，新初始本金 ¥${String.format("%.2f", res.data.initialCash)}",
                            "Portfolio reset with initial capital ¥${String.format("%.2f", res.data.initialCash)}"
                        )
                    )
                )
                loadDashboard(showSpinner = false, portfolioId = res.data.id)
            }
            is ApiResult.Error -> {
                setState { copy(isActionRunning = false, actionStatusText = null) }
                sendEffect(SimulationUiEffect.ShowToast(trRuntime("重置失败：${res.message}", "Reset failed: ${res.message}")))
            }
            ApiResult.Loading -> Unit
        }
    }

    private suspend fun settleOrders() {
        val pfId = currentState.dashboard?.portfolio?.id ?: return
        if (currentState.isActionRunning) return
        setState { copy(isActionRunning = true, actionStatusText = trRuntime("按真实交易时段行情撮合待执行委托...", "Matching pending orders against live quotes…")) }
        when (val res = paperTradingRepository.settlePendingOrders(pfId)) {
            is ApiResult.Success -> {
                val r = res.data
                setState { copy(isActionRunning = false, actionStatusText = null) }
                val summary = if (r.checkedPendingCount == 0) {
                    trRuntime("当前暂无待执行模拟委托", "No pending orders to settle")
                } else {
                    val firstHint = r.details.firstOrNull()?.takeIf { r.filledCount == 0 && r.expiredCount == 0 }
                    if (firstHint != null) {
                        trRuntime("撮合检查：$firstHint", "Settlement check: $firstHint")
                    } else {
                        trRuntime(
                            "撮合完成：成交 ${r.filledCount} 笔，过期/拒绝 ${r.expiredCount} 笔，待执行 ${r.stillPendingCount} 笔",
                            "Settled: ${r.filledCount} filled, ${r.expiredCount} expired/rejected, ${r.stillPendingCount} pending"
                        )
                    }
                }
                sendEffect(SimulationUiEffect.ShowToast(summary))
                loadDashboard(showSpinner = false)
            }
            is ApiResult.Error -> {
                setState { copy(isActionRunning = false, actionStatusText = null) }
                sendEffect(SimulationUiEffect.ShowToast(trRuntime("撮合失败：${res.message}", "Settlement failed: ${res.message}")))
            }
            ApiResult.Loading -> Unit
        }
    }

    private suspend fun refreshValuation() {
        val pfId = currentState.dashboard?.portfolio?.id ?: return
        if (currentState.isActionRunning) return
        setState { copy(isActionRunning = true, actionStatusText = trRuntime("拉取收盘价、沪深300快照与决策评估...", "Updating valuation, CSI 300 benchmark & evaluations…")) }
        when (val res = paperTradingRepository.refreshValuation(pfId)) {
            is ApiResult.Success -> {
                setState { copy(isActionRunning = false, actionStatusText = null) }
                sendEffect(
                    SimulationUiEffect.ShowToast(
                        trRuntime(
                            "已更新 ${res.data.tradeDate} 估值快照与 ${res.data.updatedEvaluationsCount} 条决策评估",
                            "Updated ${res.data.tradeDate} valuation & ${res.data.updatedEvaluationsCount} evaluation(s)"
                        )
                    )
                )
                loadDashboard(showSpinner = false)
            }
            is ApiResult.Error -> {
                setState { copy(isActionRunning = false, actionStatusText = null) }
                sendEffect(SimulationUiEffect.ShowToast(trRuntime("刷新估值失败：${res.message}", "Valuation refresh failed: ${res.message}")))
            }
            ApiResult.Loading -> Unit
        }
    }

    private suspend fun runAutonomousDiscovery(maxCandidates: Int) {
        if (currentState.isActionRunning) return
        val pfId = currentState.dashboard?.portfolio?.id ?: currentState.selectedPortfolioId
        setState {
            copy(
                isActionRunning = true,
                actionStatusText = trRuntime("AI 正在自主研究大盘、历史盈亏反馈与全市场活跃 A 股...", "AI is researching market regime, history & active stocks…")
            )
        }
        val started = paperTradingRepository.startAutonomousCycle(portfolioId = pfId, maxCandidates = maxCandidates)
        var latest = when (started) {
            is ApiResult.Success -> started.data
            is ApiResult.Error -> {
                setState { copy(isActionRunning = false, actionStatusText = null) }
                sendEffect(SimulationUiEffect.ShowToast(trRuntime("启动 AI 自主研究失败：${started.message}", "Failed to start autonomous cycle: ${started.message}")))
                return
            }
            ApiResult.Loading -> return
        }
        setState {
            copy(
                activeAutonomousCycle = latest,
                actionStatusText = latest.summaryMessage ?: trRuntime("AI 自主研究中...", "Autonomous research running…")
            )
        }

        val maxPolls = 180
        repeat(maxPolls) {
            if (latest.isTerminal) return@repeat
            delay(1_500L)
            when (val polled = paperTradingRepository.getAutonomousCycle(latest.id)) {
                is ApiResult.Success -> {
                    latest = polled.data
                    setState {
                        copy(
                            activeAutonomousCycle = latest,
                            actionStatusText = latest.summaryMessage ?: trRuntime("${latest.status.uiLabel}...", "${latest.status.name}...")
                        )
                    }
                }
                is ApiResult.Error -> {
                    setState { copy(isActionRunning = false, actionStatusText = null) }
                    sendEffect(SimulationUiEffect.ShowToast(trRuntime("查询进度中断：${polled.message}", "Polling interrupted: ${polled.message}")))
                    return
                }
                ApiResult.Loading -> Unit
            }
        }

        decisionRepository.syncLatestFromServer()
        setState {
            copy(
                isActionRunning = false,
                actionStatusText = null,
                activeAutonomousCycle = null
            )
        }
        sendEffect(
            SimulationUiEffect.ShowToast(
                latest.summaryMessage ?: latest.errorMessage ?: trRuntime("AI 自主研究与持仓巡检已完成", "Autonomous research & portfolio check completed")
            )
        )
        loadDashboard(showSpinner = false, portfolioId = pfId)
    }

    private suspend fun runArenaAllPortfolios(maxCandidates: Int) {
        if (currentState.isActionRunning) return
        setState {
            copy(
                isActionRunning = true,
                actionStatusText = trRuntime("正在同步多模型方案并为全部对照账户启动今日研究...", "Syncing model profiles and launching Arena run for all portfolios…")
            )
        }
        syncLlmProfilesSilently()
        val started = when (val res = paperTradingRepository.runArenaAllPortfolios(maxCandidates)) {
            is ApiResult.Success -> res.data
            is ApiResult.Error -> {
                setState { copy(isActionRunning = false, actionStatusText = null) }
                sendEffect(SimulationUiEffect.ShowToast(trRuntime("全策略对照启动失败：${res.message}", "Arena run failed to start: ${res.message}")))
                return
            }
            ApiResult.Loading -> return
        }

        val cycleIds = started.startedCycles.map { it.id }
        val maxPolls = 200
        repeat(maxPolls) {
            var done = 0
            for (cid in cycleIds) {
                val r = paperTradingRepository.getAutonomousCycle(cid)
                if (r is ApiResult.Success && r.data.isTerminal) done++
            }
            setState {
                copy(
                    actionStatusText = trRuntime(
                        "多策略同场对照运行中（已完成 $done / ${cycleIds.size} 个实验账户）...",
                        "Arena running ($done / ${cycleIds.size} portfolios completed)…"
                    )
                )
            }
            if (done >= cycleIds.size) return@repeat
            delay(1_800L)
        }

        decisionRepository.syncLatestFromServer()
        setState { copy(isActionRunning = false, actionStatusText = null) }
        sendEffect(
            SimulationUiEffect.ShowToast(
                trRuntime(
                    "全部 ${cycleIds.size} 个实验账户已完成 ${started.tradeDate} 独立决策，请在「复盘」查看横向对照榜",
                    "All ${cycleIds.size} portfolios completed ${started.tradeDate} Arena run. Check Review tab."
                )
            )
        )
        loadDashboard(showSpinner = false, portfolioId = currentState.selectedPortfolioId)
    }

    private suspend fun runWatchlistBatch() {
        if (currentState.isActionRunning) return
        val stocks = runCatching { watchlistRepository.getWatchlist().first() }.getOrDefault(emptyList())
        if (stocks.isEmpty()) {
            sendEffect(SimulationUiEffect.ShowToast(trRuntime("自选股列表为空，请先在「自选」页添加 A 股", "Watchlist is empty. Add stocks first.")))
            return
        }
        setState { copy(isActionRunning = true, actionStatusText = trRuntime("提交全自选 Agent 并发分析...", "Submitting watchlist batch analysis…")) }
        val summary = decisionRepository.analyzeWatchlistViaAgent(
            stocks = stocks,
            triggerType = AnalysisTriggerType.DAILY_AUTO,
            onProgress = { completed, total, current ->
                setState { copy(actionStatusText = trRuntime("全自选并发研究 ($completed/$total) · $current", "Watchlist batch ($completed/$total) · $current")) }
            }
        )
        setState { copy(isActionRunning = false, actionStatusText = null) }
        val msg = buildString {
            append(trRuntime("${summary.decisionDate} 批量完成：", "${summary.decisionDate} batch done: "))
            if (summary.validCount > 0) append(trRuntime("新决策 ${summary.validCount} ", "new ${summary.validCount} "))
            if (summary.idempotentSkippedCount > 0) append(trRuntime("复用 ${summary.idempotentSkippedCount} ", "cached ${summary.idempotentSkippedCount} "))
            if (summary.failedCount > 0) append(trRuntime("失败 ${summary.failedCount} ", "failed ${summary.failedCount} "))
            if (summary.firstError != null && summary.failedCount > 0) append("· ${summary.firstError}")
        }.trim()
        sendEffect(SimulationUiEffect.ShowToast(msg))
        loadDashboard(showSpinner = false)
    }

    private suspend fun openOrderDetail(orderId: String) {
        val pfId = currentState.dashboard?.portfolio?.id ?: return
        setState { copy(isLoadingOrderDetail = true) }
        when (val res = paperTradingRepository.getOrderDetail(pfId, orderId)) {
            is ApiResult.Success -> setState {
                copy(isLoadingOrderDetail = false, selectedOrderDetail = res.data)
            }
            is ApiResult.Error -> {
                setState { copy(isLoadingOrderDetail = false) }
                sendEffect(SimulationUiEffect.ShowToast(trRuntime("读取委托轨迹失败：${res.message}", "Failed to load order audit: ${res.message}")))
            }
            ApiResult.Loading -> Unit
        }
    }

    private suspend fun cancelOrder(orderId: String) {
        val pfId = currentState.dashboard?.portfolio?.id ?: return
        setState { copy(isActionRunning = true, actionStatusText = trRuntime("撤销委托并解冻资金...", "Cancelling order & releasing cash…")) }
        when (val res = paperTradingRepository.cancelOrder(pfId, orderId)) {
            is ApiResult.Success -> {
                setState {
                    copy(
                        isActionRunning = false,
                        actionStatusText = null,
                        selectedOrderDetail = null
                    )
                }
                sendEffect(
                    SimulationUiEffect.ShowToast(
                        trRuntime(
                            "已撤销 ${res.data.stockName} 模拟委托并释放冻结资金",
                            "Cancelled ${res.data.stockName} order & released frozen cash"
                        )
                    )
                )
                loadDashboard(showSpinner = false)
            }
            is ApiResult.Error -> {
                setState { copy(isActionRunning = false, actionStatusText = null) }
                sendEffect(SimulationUiEffect.ShowToast(trRuntime("撤单失败：${res.message}", "Cancel failed: ${res.message}")))
            }
            ApiResult.Loading -> Unit
        }
    }

    private suspend fun triggerManualSelfReview() {
        if (currentState.isActionRunning) return
        val pfId = currentState.dashboard?.portfolio?.id ?: return
        setState {
            copy(
                isActionRunning = true,
                actionStatusText = trRuntime("AI 正在对照真实账本生成即时复盘报告...", "Generating instant AI self-review from ledger…")
            )
        }
        when (val res = paperTradingRepository.triggerManualSelfReview(pfId)) {
            is ApiResult.Success -> {
                setState { copy(isActionRunning = false, actionStatusText = null) }
                sendEffect(
                    SimulationUiEffect.ShowToast(
                        trRuntime(
                            "已完成 ${res.data.tradeDate} 即时复盘（自评 ${res.data.selfScore} 分）",
                            "Completed ${res.data.tradeDate} self-review (Score ${res.data.selfScore})"
                        )
                    )
                )
                loadDashboard(showSpinner = false, portfolioId = pfId)
            }
            is ApiResult.Error -> {
                android.util.Log.w("SimulationViewModel", "triggerManualSelfReview failed: ${res.message}")
                setState { copy(isActionRunning = false, actionStatusText = null) }
                sendEffect(SimulationUiEffect.ShowToast(trRuntime("立即复盘失败：${res.message}", "Self-review failed: ${res.message}")))
            }
            ApiResult.Loading -> Unit
        }
    }
}
