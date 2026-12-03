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
import com.atride.asm.data.repository.WatchlistRepository
import com.atride.asm.feature.detail.model.ChartPeriod
import com.atride.asm.feature.detail.model.StockDetailUiEffect
import com.atride.asm.feature.detail.model.StockDetailUiIntent
import com.atride.asm.feature.detail.model.StockDetailUiState
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

class StockDetailViewModel(
    private val marketRepository: MarketRepository,
    private val watchlistRepository: WatchlistRepository,
    private val decisionRepository: DecisionRepository
) : BaseViewModel<StockDetailUiState, StockDetailUiIntent, StockDetailUiEffect>(StockDetailUiState()) {

    private var stockJob: Job? = null
    private var watchJob: Job? = null
    private var chartJob: Job? = null
    private var decisionJob: Job? = null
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
                    rerunReason = intent.reason.trim().ifBlank { "用户手动重新分析" }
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
                                    res.run.errorMessage ?: res.run.status.uiLabel
                                } else {
                                    null
                                }
                            )
                        }
                        val toast = when {
                            res.run.wasIdempotentHit ->
                                "服务端当日已有正式决策，已同步展示（共 ${res.run.toolCallCount} 次工具调用）"
                            res.run.status != AgentRunStatus.COMPLETED ->
                                "Agent 任务状态：${res.run.status.uiLabel}（${res.run.errorMessage.orEmpty()}）"
                            res.decision?.validationStatus == DecisionValidationStatus.VALID ->
                                "Agent 完成（${res.run.iterationCount}轮 / ${res.run.toolCallCount}次工具）：${res.decision.action.uiLabel}"
                            else ->
                                res.decision?.errorMessage ?: "校验未通过"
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
            setState { copy(isLoading = false, error = "缺少股票代码") }
            return
        }
        if (boundSymbol == symbol && currentState.stock != null) return

        boundSymbol = symbol
        stockJob?.cancel()
        watchJob?.cancel()
        decisionJob?.cancel()
        setState {
            copy(
                symbol = symbol,
                isLoading = true,
                error = null,
                trendSeries = null,
                candles = emptyList(),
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
                        error = if (stock == null) "未获取到 $symbol 的行情数据" else null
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
                sendEffect(StockDetailUiEffect.ShowToast("已移出自选"))
            } else {
                watchlistRepository.addStock(stock)
                sendEffect(StockDetailUiEffect.ShowToast("已加入自选"))
            }
        }
    }
}
