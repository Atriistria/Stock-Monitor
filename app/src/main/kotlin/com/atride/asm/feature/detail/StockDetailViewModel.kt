package com.atride.asm.feature.detail

import androidx.lifecycle.viewModelScope
import com.atride.asm.core.model.AgentRunStatus
import com.atride.asm.core.model.AnalysisTriggerType
import com.atride.asm.core.model.DecisionValidationStatus
import com.atride.asm.core.mvi.BaseViewModel
import com.atride.asm.core.network.ApiResult
import com.atride.asm.data.repository.AgentRunExecutionResult
import com.atride.asm.data.repository.DecisionRepository
import com.atride.asm.data.repository.MarketRepository
import com.atride.asm.data.repository.PaperTradingRepository
import com.atride.asm.data.repository.WatchlistRepository
import com.atride.asm.feature.detail.model.ChartPeriod
import com.atride.asm.feature.detail.model.StockDetailUiEffect
import com.atride.asm.feature.detail.model.StockDetailUiIntent
import com.atride.asm.feature.detail.model.StockDetailUiState
import com.atride.asm.ui.i18n.trRuntime
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

class StockDetailViewModel(
    private val marketRepository: MarketRepository,
    private val watchlistRepository: WatchlistRepository,
    private val decisionRepository: DecisionRepository,
    private val paperTradingRepository: PaperTradingRepository? = null
) : BaseViewModel<StockDetailUiState, StockDetailUiIntent, StockDetailUiEffect>(StockDetailUiState()) {

    private var stockJob: Job? = null
    private var watchJob: Job? = null
    private var chartJob: Job? = null
    private var decisionJob: Job? = null
    private var announcementJob: Job? = null
    private var announcementDocJob: Job? = null
    private var heldPositionJob: Job? = null
    private var boundSymbol: String? = null

    override suspend fun handleIntent(intent: StockDetailUiIntent) {
        when (intent) {
            is StockDetailUiIntent.Load -> bind(intent.symbol)
            is StockDetailUiIntent.SelectPeriod -> {
                if (currentState.selectedPeriod == intent.period && hasChartData(intent.period)) return
                setState { copy(selectedPeriod = intent.period) }
                if (currentState.symbol.isNotBlank()) {
                    loadChart(currentState.symbol, intent.period)
                }
            }
            is StockDetailUiIntent.SelectBottomSection -> {
                setState { copy(selectedBottomSection = intent.section) }
                if (intent.section == com.atride.asm.feature.detail.model.DetailBottomSection.ANNOUNCEMENTS &&
                    currentState.announcementsDigest == null &&
                    !currentState.isAnnouncementsLoading &&
                    currentState.symbol.isNotBlank()
                ) {
                    loadAnnouncements(currentState.symbol, forceRefresh = false)
                }
            }
            StockDetailUiIntent.RefreshAnnouncements -> {
                if (currentState.symbol.isNotBlank()) {
                    loadAnnouncements(currentState.symbol, forceRefresh = true)
                }
            }
            is StockDetailUiIntent.OpenAnnouncementDocument -> {
                openAnnouncementDocument(intent.item, intent.cacheDir)
            }
            StockDetailUiIntent.CloseAnnouncementDocument -> {
                announcementDocJob?.cancel()
                setState {
                    copy(
                        viewingAnnouncement = null,
                        viewingAnnouncementContent = null,
                        isViewingAnnouncementLoading = false,
                        viewingAnnouncementError = null
                    )
                }
            }
            is StockDetailUiIntent.AskAiAboutAnnouncement -> {
                announcementDocJob?.cancel()
                setState {
                    copy(
                        viewingAnnouncement = null,
                        viewingAnnouncementContent = null,
                        isViewingAnnouncementLoading = false,
                        viewingAnnouncementError = null
                    )
                }
                val sym = currentState.symbol.ifBlank { intent.item.symbol }
                val name = currentState.stock?.name?.takeIf { it.isNotBlank() } ?: sym
                val prompt = trRuntime(
                    "请帮我解读 $name($sym) ${intent.item.publishDate} 发布的公告《${intent.item.title}》，分析是利好还是利空、对短期走势与持仓风险有何影响？",
                    "Please analyze the filing \"${intent.item.title}\" published on ${intent.item.publishDate} by $name ($sym). Is it bullish or bearish, and what are the short-term price & position risks?"
                )
                sendEffect(StockDetailUiEffect.NavigateToAnalysisWithPrompt(sym, prompt))
            }
            StockDetailUiIntent.ToggleWatch -> toggleWatch()
            StockDetailUiIntent.CreateTask ->
                sendEffect(StockDetailUiEffect.NavigateToCreateTask(currentState.symbol))
            StockDetailUiIntent.AskAi ->
                sendEffect(StockDetailUiEffect.NavigateToAnalysis(currentState.symbol))
            StockDetailUiIntent.Retry -> {
                boundSymbol = null
                bind(currentState.symbol)
            }
            StockDetailUiIntent.RetryChart -> {
                if (currentState.symbol.isNotBlank()) {
                    loadChart(currentState.symbol, currentState.selectedPeriod)
                }
            }
            StockDetailUiIntent.GenerateDailyDecision -> {
                runDecision(triggerType = AnalysisTriggerType.DAILY_AUTO, rerunReason = null)
            }
            StockDetailUiIntent.OpenRerunDialog -> {
                setState { copy(isRerunDialogVisible = true) }
            }
            StockDetailUiIntent.CloseRerunDialog -> {
                setState { copy(isRerunDialogVisible = false) }
            }
            is StockDetailUiIntent.ConfirmManualRerun -> {
                setState { copy(isRerunDialogVisible = false) }
                runDecision(
                    triggerType = AnalysisTriggerType.USER_MANUAL,
                    rerunReason = intent.reason.trim().ifBlank { trRuntime("用户手动重新分析", "Manual re-evaluation") }
                )
            }
            is StockDetailUiIntent.OpenFullAnalysis -> {
                setState { copy(inspectingDecision = intent.decision, isHistoryDialogVisible = false) }
            }
            StockDetailUiIntent.CloseFullAnalysis -> {
                setState { copy(inspectingDecision = null) }
            }
            StockDetailUiIntent.OpenHistoryDialog -> {
                setState { copy(isHistoryDialogVisible = true) }
            }
            StockDetailUiIntent.CloseHistoryDialog -> {
                setState { copy(isHistoryDialogVisible = false) }
            }
        }
    }

    private fun runDecision(
        triggerType: AnalysisTriggerType,
        rerunReason: String?
    ) {
        if (currentState.isGeneratingDecision) return
        val stock = currentState.stock ?: return
        viewModelScope.launch {
            setState { copy(isGeneratingDecision = true, agentError = null) }
            try {
                val res = decisionRepository.runAgentForStockAsync(
                    stock = stock,
                    triggerType = triggerType,
                    rerunReason = rerunReason,
                    onRunUpdate = { liveRun ->
                        setState { copy(activeAgentRun = liveRun) }
                    }
                )
                when (res) {
                    is AgentRunExecutionResult.ConnectionError -> {
                        setState { copy(agentError = res.message) }
                        sendEffect(StockDetailUiEffect.ShowToast(res.message))
                    }
                    is AgentRunExecutionResult.Finished -> {
                        setState {
                            copy(
                                activeAgentRun = res.run,
                                agentError = if (res.run.status != AgentRunStatus.COMPLETED) {
                                    res.run.errorMessage ?: trRuntime(res.run.status.uiLabel, res.run.status.name)
                                } else {
                                    null
                                }
                            )
                        }
                        val toast = when {
                            res.run.wasIdempotentHit ->
                                trRuntime(
                                    "服务端当日已有正式决策，已同步展示（共 ${res.run.toolCallCount} 次工具调用）",
                                    "Synced today's existing decision (${res.run.toolCallCount} tool calls)"
                                )
                            res.run.status != AgentRunStatus.COMPLETED ->
                                trRuntime(
                                    "Agent 任务状态：${res.run.status.uiLabel}（${res.run.errorMessage.orEmpty()}）",
                                    "Agent status: ${res.run.status.name} (${res.run.errorMessage.orEmpty()})"
                                )
                            res.decision?.validationStatus == DecisionValidationStatus.VALID ->
                                trRuntime(
                                    "Agent 完成（${res.run.iterationCount}轮 / ${res.run.toolCallCount}次工具）：${res.decision.action.uiLabel}",
                                    "Agent completed (${res.run.iterationCount} steps / ${res.run.toolCallCount} tools): ${res.decision.action.name}"
                                )
                            else ->
                                res.decision?.errorMessage ?: trRuntime("校验未通过", "Validation failed")
                        }
                        sendEffect(StockDetailUiEffect.ShowToast(toast))
                    }
                }
            } finally {
                setState { copy(isGeneratingDecision = false) }
            }
        }
    }

    private fun hasChartData(period: ChartPeriod): Boolean = when (period) {
        ChartPeriod.TIMELINE, ChartPeriod.FIVE_DAY -> currentState.trendSeries != null
        ChartPeriod.DAILY, ChartPeriod.WEEKLY, ChartPeriod.MONTHLY -> currentState.candles.isNotEmpty()
    }

    private fun bind(symbol: String) {
        if (symbol.isBlank()) {
            setState { copy(isLoading = false, error = trRuntime("缺少股票代码", "Missing stock symbol")) }
            return
        }
        if (boundSymbol == symbol && currentState.stock != null) return

        boundSymbol = symbol
        stockJob?.cancel()
        watchJob?.cancel()
        decisionJob?.cancel()
        announcementJob?.cancel()
        heldPositionJob?.cancel()
        setState {
            copy(
                symbol = symbol,
                isLoading = true,
                error = null,
                heldPosition = null,
                selectedBottomSection = com.atride.asm.feature.detail.model.DetailBottomSection.AI_DECISION,
                trendSeries = null,
                candles = emptyList(),
                announcementsDigest = null,
                isAnnouncementsLoading = false,
                announcementsError = null,
                latestDecision = null,
                decisionHistory = emptyList(),
                activeAgentRun = null,
                agentError = null
            )
        }

        stockJob = marketRepository.getStockDetail(symbol)
            .onEach { stock ->
                setState {
                    copy(
                        stock = stock,
                        isLoading = false,
                        error = if (stock == null) trRuntime("未获取到 $symbol 的行情数据", "Quote unavailable for $symbol") else null
                    )
                }
            }
            .launchIn(viewModelScope)

        watchJob = watchlistRepository.isWatched(symbol)
            .onEach { watched -> setState { copy(isWatched = watched) } }
            .launchIn(viewModelScope)

        decisionJob = decisionRepository.observeDecisionsForStock(symbol)
            .onEach { history ->
                val latest = history.firstOrNull { it.isLatestForDate } ?: history.firstOrNull()
                setState {
                    copy(
                        latestDecision = latest,
                        decisionHistory = history
                    )
                }
            }
            .launchIn(viewModelScope)

        // 从 Server SQLite SSOT 同步历史正式决策与最近一次 Agent 执行轨迹
        viewModelScope.launch {
            val synced = decisionRepository.syncSymbolFromServer(symbol)
            if (synced is ApiResult.Success && synced.data != null) {
                setState { copy(activeAgentRun = synced.data) }
            }
        }

        loadChart(symbol, currentState.selectedPeriod)
        loadAnnouncements(symbol, forceRefresh = false)
        loadHeldPositionSilently(symbol)
    }

    /**
     * 静默查询当前活跃模拟账户是否持有该标的；若后端未启动则静默忽略，不影响行情与 K 线主流程。
     */
    private fun loadHeldPositionSilently(symbol: String) {
        val repo = paperTradingRepository ?: return
        heldPositionJob?.cancel()
        heldPositionJob = viewModelScope.launch {
            val res = runCatching { repo.loadDashboard(null) }.getOrNull()
            if (res is ApiResult.Success) {
                val matched = res.data.positions.firstOrNull { it.symbol == symbol && it.quantity > 0 }
                if (currentState.symbol == symbol) {
                    setState { copy(heldPosition = matched) }
                }
            }
        }
    }

    private fun loadAnnouncements(symbol: String, forceRefresh: Boolean) {
        announcementJob?.cancel()
        announcementJob = viewModelScope.launch {
            setState { copy(isAnnouncementsLoading = true, announcementsError = null) }
            when (val result = marketRepository.getStockAnnouncements(symbol, lookbackDays = 30, forceRefresh = forceRefresh)) {
                is ApiResult.Success -> setState {
                    copy(
                        isAnnouncementsLoading = false,
                        announcementsDigest = result.data,
                        announcementsError = null
                    )
                }
                is ApiResult.Error -> setState {
                    copy(
                        isAnnouncementsLoading = false,
                        announcementsError = result.message
                    )
                }
                ApiResult.Loading -> Unit
            }
        }
    }

    private fun openAnnouncementDocument(
        item: com.atride.asm.core.model.StockAnnouncementItem,
        cacheDir: java.io.File
    ) {
        announcementDocJob?.cancel()
        setState {
            copy(
                viewingAnnouncement = item,
                viewingAnnouncementContent = null,
                isViewingAnnouncementLoading = true,
                viewingAnnouncementError = null
            )
        }
        announcementDocJob = viewModelScope.launch {
            when (val res = marketRepository.loadAnnouncementDocument(item, cacheDir)) {
                is ApiResult.Success -> setState {
                    copy(
                        viewingAnnouncementContent = res.data,
                        isViewingAnnouncementLoading = false,
                        viewingAnnouncementError = null
                    )
                }
                is ApiResult.Error -> setState {
                    copy(
                        viewingAnnouncementContent = null,
                        isViewingAnnouncementLoading = false,
                        viewingAnnouncementError = res.message
                    )
                }
                ApiResult.Loading -> Unit
            }
        }
    }

    private fun loadChart(symbol: String, period: ChartPeriod) {
        chartJob?.cancel()
        chartJob = viewModelScope.launch {
            setState { copy(isChartLoading = true, chartError = null) }
            when (period) {
                ChartPeriod.TIMELINE, ChartPeriod.FIVE_DAY -> {
                    val ndays = if (period == ChartPeriod.FIVE_DAY) 5 else 1
                    when (val result = marketRepository.getTrendSeries(symbol, ndays)) {
                        is ApiResult.Success -> setState {
                            copy(isChartLoading = false, trendSeries = result.data, chartError = null)
                        }
                        is ApiResult.Error -> setState {
                            copy(isChartLoading = false, trendSeries = null, chartError = result.message)
                        }
                        ApiResult.Loading -> Unit
                    }
                }
                ChartPeriod.DAILY, ChartPeriod.WEEKLY, ChartPeriod.MONTHLY -> {
                    when (val result = marketRepository.getKlineSeries(symbol, period)) {
                        is ApiResult.Success -> setState {
                            copy(isChartLoading = false, candles = result.data, chartError = null)
                        }
                        is ApiResult.Error -> setState {
                            copy(isChartLoading = false, candles = emptyList(), chartError = result.message)
                        }
                        ApiResult.Loading -> Unit
                    }
                }
            }
        }
    }

    private fun toggleWatch() {
        val stock = currentState.stock ?: return
        viewModelScope.launch {
            if (currentState.isWatched) {
                watchlistRepository.removeStock(stock.symbol)
                sendEffect(StockDetailUiEffect.ShowToast(trRuntime("已移出自选", "Removed from watchlist")))
            } else {
                watchlistRepository.addStock(stock)
                sendEffect(StockDetailUiEffect.ShowToast(trRuntime("已加入自选", "Added to watchlist")))
            }
        }
    }
}
