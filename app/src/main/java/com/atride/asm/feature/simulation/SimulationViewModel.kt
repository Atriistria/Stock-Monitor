package com.atride.asm.feature.simulation

import androidx.lifecycle.viewModelScope
import com.atride.asm.core.model.AnalysisTriggerType
import com.atride.asm.core.model.PortfolioMode
import com.atride.asm.core.mvi.BaseViewModel
import com.atride.asm.core.network.ApiResult
import com.atride.asm.data.repository.DecisionRepository
import com.atride.asm.data.repository.PaperTradingRepository
import com.atride.asm.data.repository.WatchlistRepository
import com.atride.asm.feature.simulation.model.SimulationUiEffect
import com.atride.asm.feature.simulation.model.SimulationUiIntent
import com.atride.asm.feature.simulation.model.SimulationUiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class SimulationViewModel(
    private val paperTradingRepository: PaperTradingRepository,
    private val watchlistRepository: WatchlistRepository,
    private val decisionRepository: DecisionRepository
) : BaseViewModel<SimulationUiState, SimulationUiIntent, SimulationUiEffect>(SimulationUiState()) {

    init {
        viewModelScope.launch {
            syncWatchlistSilently()
            loadDashboard(showSpinner = true)
        }
    }

    override suspend fun handleIntent(intent: SimulationUiIntent) {
        when (intent) {
            SimulationUiIntent.Refresh -> {
                syncWatchlistSilently()
                loadDashboard(showSpinner = true, portfolioId = currentState.selectedPortfolioId)
            }
            is SimulationUiIntent.SelectPortfolio -> {
                setState { copy(selectedPortfolioId = intent.portfolioId) }
                loadDashboard(showSpinner = true, portfolioId = intent.portfolioId)
            }
            is SimulationUiIntent.SelectSubTab -> setState { copy(selectedSubTab = intent.tab) }
            is SimulationUiIntent.SelectEquityRange -> setState { copy(selectedRange = intent.range) }
            is SimulationUiIntent.SelectOrdersSection -> setState { copy(ordersSectionMode = intent.mode) }
            is SimulationUiIntent.SwitchPortfolioMode -> switchMode(intent.mode)
            SimulationUiIntent.SettlePendingOrders -> settleOrders()
            SimulationUiIntent.RefreshValuationAndEval -> refreshValuation()
            is SimulationUiIntent.RunAutonomousDiscovery -> runAutonomousDiscovery(intent.maxCandidates)
            is SimulationUiIntent.RunArenaAllPortfolios -> runArenaAllPortfolios(intent.maxCandidates)
            SimulationUiIntent.RunWatchlistBatch -> runWatchlistBatch()
            SimulationUiIntent.OpenCreatePortfolioDialog -> setState { copy(isCreatePortfolioDialogVisible = true) }
            SimulationUiIntent.CloseCreatePortfolioDialog -> setState { copy(isCreatePortfolioDialogVisible = false) }
            is SimulationUiIntent.CreateExperimentPortfolio -> createExperimentPortfolio(intent)
            SimulationUiIntent.OpenSettingsDialog -> setState { copy(isSettingsDialogVisible = true) }
            SimulationUiIntent.CloseSettingsDialog -> setState { copy(isSettingsDialogVisible = false) }
            is SimulationUiIntent.SavePortfolioSettings -> saveSettings(intent)
            SimulationUiIntent.OpenResetDialog -> setState { copy(isResetDialogVisible = true) }
            SimulationUiIntent.CloseResetDialog -> setState { copy(isResetDialogVisible = false) }
            is SimulationUiIntent.ConfirmResetPortfolio -> resetPortfolio(intent.initialCash, intent.name)
            is SimulationUiIntent.OpenOrderDetail -> openOrderDetail(intent.orderId)
            SimulationUiIntent.CloseOrderDetail -> setState { copy(selectedOrderDetail = null) }
            is SimulationUiIntent.CancelPendingOrder -> cancelOrder(intent.orderId)
            is SimulationUiIntent.OpenStockDetail -> sendEffect(SimulationUiEffect.NavigateToDetail(intent.symbol))
        }
    }

    private suspend fun syncWatchlistSilently() {
        val stocks = runCatching { watchlistRepository.getWatchlist().first() }.getOrDefault(emptyList())
        if (stocks.isNotEmpty()) {
            paperTradingRepository.syncWatchlist(stocks)
        }
    }

    private suspend fun loadDashboard(
        showSpinner: Boolean,
        portfolioId: String? = currentState.selectedPortfolioId
    ) {
        if (showSpinner) setState { copy(isLoading = true, errorMessage = null) }
        when (val res = paperTradingRepository.loadDashboard(portfolioId)) {
            is ApiResult.Success -> setState {
                copy(
                    isLoading = false,
                    dashboard = res.data,
                    selectedPortfolioId = res.data.portfolio.id,
                    errorMessage = null
                )
            }
            is ApiResult.Error -> {
                val hint = if (res.message.contains("404")) {
                    "检测到 Termux 中运行的仍是旧版 agent-server（HTTP 404）。请先 Ctrl+C 停止旧服务，再覆盖新版 agent-server-all.jar 并重启。"
                } else {
                    "无法连接 Agent 模拟服务（${res.message}）。请确认 Termux 已运行 sh ~/agent-server/start-termux.sh。"
                }
                setState {
                    copy(
                        isLoading = false,
                        errorMessage = hint
                    )
                }
            }
            ApiResult.Loading -> Unit
        }
    }

    private suspend fun switchMode(mode: PortfolioMode) {
        val pfId = currentState.dashboard?.portfolio?.id ?: return
        setState { copy(isActionRunning = true, actionStatusText = "切换模式中...") }
        when (val res = paperTradingRepository.updateConfig(portfolioId = pfId, mode = mode)) {
            is ApiResult.Success -> {
                setState { copy(isActionRunning = false, actionStatusText = null) }
                sendEffect(SimulationUiEffect.ShowToast("已切换为「${mode.uiLabel}」模式（不影响历史成交）"))
                loadDashboard(showSpinner = false)
            }
            is ApiResult.Error -> {
                setState { copy(isActionRunning = false, actionStatusText = null) }
                sendEffect(SimulationUiEffect.ShowToast("切换失败：${res.message}"))
            }
            ApiResult.Loading -> Unit
        }
    }

    private suspend fun createExperimentPortfolio(intent: SimulationUiIntent.CreateExperimentPortfolio) {
        setState { copy(isActionRunning = true, actionStatusText = "创建新策略对照实验账户...") }
        when (
            val res = paperTradingRepository.createPortfolio(
                name = intent.name,
                initialCash = intent.initialCash,
                promptProfileId = intent.promptProfileId,
                customStrategyDirective = intent.customDirective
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
                sendEffect(SimulationUiEffect.ShowToast("已创建对照账户「${res.data.name}」（¥${String.format("%.0f", res.data.initialCash)}）"))
                loadDashboard(showSpinner = false, portfolioId = res.data.id)
            }
            is ApiResult.Error -> {
                setState { copy(isActionRunning = false, actionStatusText = null) }
                sendEffect(SimulationUiEffect.ShowToast("创建失败：${res.message}"))
            }
            ApiResult.Loading -> Unit
        }
    }

    private suspend fun saveSettings(intent: SimulationUiIntent.SavePortfolioSettings) {
        val pfId = currentState.dashboard?.portfolio?.id ?: return
        setState { copy(isActionRunning = true, actionStatusText = "保存策略与风控配置...") }
        when (
            val res = paperTradingRepository.updateConfig(
                portfolioId = pfId,
                name = intent.name,
                mode = intent.mode,
                promptProfileId = intent.promptProfileId,
                customStrategyDirective = intent.customDirective,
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
                sendEffect(SimulationUiEffect.ShowToast("模拟账户配置已更新（仅对后续新订单生效）"))
                loadDashboard(showSpinner = false)
            }
            is ApiResult.Error -> {
                setState { copy(isActionRunning = false, actionStatusText = null) }
                sendEffect(SimulationUiEffect.ShowToast("保存失败：${res.message}"))
            }
            ApiResult.Loading -> Unit
        }
    }

    private suspend fun resetPortfolio(initialCash: Double, name: String) {
        val pfId = currentState.dashboard?.portfolio?.id ?: return
        setState { copy(isActionRunning = true, actionStatusText = "归档旧账户并初始化新账户...") }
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
                sendEffect(SimulationUiEffect.ShowToast("已重置模拟账户，新初始本金 ¥${String.format("%.2f", res.data.initialCash)}"))
                loadDashboard(showSpinner = false, portfolioId = res.data.id)
            }
            is ApiResult.Error -> {
                setState { copy(isActionRunning = false, actionStatusText = null) }
                sendEffect(SimulationUiEffect.ShowToast("重置失败：${res.message}"))
            }
            ApiResult.Loading -> Unit
        }
    }

    private suspend fun settleOrders() {
        val pfId = currentState.dashboard?.portfolio?.id ?: return
        if (currentState.isActionRunning) return
        setState { copy(isActionRunning = true, actionStatusText = "按真实交易时段行情撮合待执行委托...") }
        when (val res = paperTradingRepository.settlePendingOrders(pfId)) {
            is ApiResult.Success -> {
                val r = res.data
                setState { copy(isActionRunning = false, actionStatusText = null) }
                val summary = if (r.checkedPendingCount == 0) {
                    "当前暂无待执行模拟委托"
                } else {
                    val firstHint = r.details.firstOrNull()?.takeIf { r.filledCount == 0 && r.expiredCount == 0 }
                    if (firstHint != null) {
                        "撮合检查：$firstHint"
                    } else {
                        "撮合完成：成交 ${r.filledCount} 笔，过期/拒绝 ${r.expiredCount} 笔，待执行 ${r.stillPendingCount} 笔"
                    }
                }
                sendEffect(SimulationUiEffect.ShowToast(summary))
                loadDashboard(showSpinner = false)
            }
            is ApiResult.Error -> {
                setState { copy(isActionRunning = false, actionStatusText = null) }
                sendEffect(SimulationUiEffect.ShowToast("撮合失败：${res.message}"))
            }
            ApiResult.Loading -> Unit
        }
    }

    private suspend fun refreshValuation() {
        val pfId = currentState.dashboard?.portfolio?.id ?: return
        if (currentState.isActionRunning) return
        setState { copy(isActionRunning = true, actionStatusText = "拉取收盘价、沪深300快照与决策评估...") }
        when (val res = paperTradingRepository.refreshValuation(pfId)) {
            is ApiResult.Success -> {
                setState { copy(isActionRunning = false, actionStatusText = null) }
                sendEffect(
                    SimulationUiEffect.ShowToast(
                        "已更新 ${res.data.tradeDate} 估值快照与 ${res.data.updatedEvaluationsCount} 条决策评估"
                    )
                )
                loadDashboard(showSpinner = false)
            }
            is ApiResult.Error -> {
                setState { copy(isActionRunning = false, actionStatusText = null) }
                sendEffect(SimulationUiEffect.ShowToast("刷新估值失败：${res.message}"))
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
                actionStatusText = "AI 正在自主研究大盘、历史盈亏反馈与全市场活跃 A 股..."
            )
        }
        val started = paperTradingRepository.startAutonomousCycle(portfolioId = pfId, maxCandidates = maxCandidates)
        var latest = when (started) {
            is ApiResult.Success -> started.data
            is ApiResult.Error -> {
                setState { copy(isActionRunning = false, actionStatusText = null) }
                sendEffect(SimulationUiEffect.ShowToast("启动 AI 自主研究失败：${started.message}"))
                return
            }
            ApiResult.Loading -> return
        }
        setState {
            copy(
                activeAutonomousCycle = latest,
                actionStatusText = latest.summaryMessage ?: "AI 自主研究中..."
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
                            actionStatusText = latest.summaryMessage ?: "${latest.status.uiLabel}..."
                        )
                    }
                }
                is ApiResult.Error -> {
                    setState { copy(isActionRunning = false, actionStatusText = null) }
                    sendEffect(SimulationUiEffect.ShowToast("查询进度中断：${polled.message}"))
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
                latest.summaryMessage ?: latest.errorMessage ?: "AI 自主研究与持仓巡检已完成"
            )
        )
        loadDashboard(showSpinner = false, portfolioId = pfId)
    }

    private suspend fun runArenaAllPortfolios(maxCandidates: Int) {
        if (currentState.isActionRunning) return
        setState {
            copy(
                isActionRunning = true,
                actionStatusText = "正在为全部对照实验账户同步启动今日行情研究..."
            )
        }
        val started = when (val res = paperTradingRepository.runArenaAllPortfolios(maxCandidates)) {
            is ApiResult.Success -> res.data
            is ApiResult.Error -> {
                setState { copy(isActionRunning = false, actionStatusText = null) }
                sendEffect(SimulationUiEffect.ShowToast("全策略对照启动失败：${res.message}"))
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
            setState { copy(actionStatusText = "多策略同场对照运行中（已完成 $done / ${cycleIds.size} 个实验账户）...") }
            if (done >= cycleIds.size) return@repeat
            delay(1_800L)
        }

        decisionRepository.syncLatestFromServer()
        setState { copy(isActionRunning = false, actionStatusText = null) }
        sendEffect(SimulationUiEffect.ShowToast("全部 ${cycleIds.size} 个实验账户已完成 ${started.tradeDate} 独立决策，请在「复盘」查看横向对照榜"))
        loadDashboard(showSpinner = false, portfolioId = currentState.selectedPortfolioId)
    }

    private suspend fun runWatchlistBatch() {
        if (currentState.isActionRunning) return
        val stocks = runCatching { watchlistRepository.getWatchlist().first() }.getOrDefault(emptyList())
        if (stocks.isEmpty()) {
            sendEffect(SimulationUiEffect.ShowToast("自选股列表为空，请先在「自选」页添加 A 股"))
            return
        }
        setState { copy(isActionRunning = true, actionStatusText = "提交全自选 Agent 并发分析...") }
        val summary = decisionRepository.analyzeWatchlistViaAgent(
            stocks = stocks,
            triggerType = AnalysisTriggerType.DAILY_AUTO,
            onProgress = { completed, total, current ->
                setState { copy(actionStatusText = "全自选并发研究 ($completed/$total) · $current") }
            }
        )
        setState { copy(isActionRunning = false, actionStatusText = null) }
        val msg = buildString {
            append("${summary.decisionDate} 批量完成：")
            if (summary.validCount > 0) append("新决策 ${summary.validCount} ")
            if (summary.idempotentSkippedCount > 0) append("复用 ${summary.idempotentSkippedCount} ")
            if (summary.failedCount > 0) append("失败 ${summary.failedCount} ")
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
                sendEffect(SimulationUiEffect.ShowToast("读取委托轨迹失败：${res.message}"))
            }
            ApiResult.Loading -> Unit
        }
    }

    private suspend fun cancelOrder(orderId: String) {
        val pfId = currentState.dashboard?.portfolio?.id ?: return
        setState { copy(isActionRunning = true, actionStatusText = "撤销委托并解冻资金...") }
        when (val res = paperTradingRepository.cancelOrder(pfId, orderId)) {
            is ApiResult.Success -> {
                setState {
                    copy(
                        isActionRunning = false,
                        actionStatusText = null,
                        selectedOrderDetail = null
                    )
                }
                sendEffect(SimulationUiEffect.ShowToast("已撤销 ${res.data.stockName} 模拟委托并释放冻结资金"))
                loadDashboard(showSpinner = false)
            }
            is ApiResult.Error -> {
                setState { copy(isActionRunning = false, actionStatusText = null) }
                sendEffect(SimulationUiEffect.ShowToast("撤单失败：${res.message}"))
            }
            ApiResult.Loading -> Unit
        }
    }
}
