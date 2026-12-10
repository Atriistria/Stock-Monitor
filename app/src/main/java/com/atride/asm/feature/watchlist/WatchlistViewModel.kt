package com.atride.asm.feature.watchlist

import androidx.lifecycle.viewModelScope
import com.atride.asm.core.model.AnalysisTriggerType
import com.atride.asm.core.model.AnnouncementRiskLevel
import com.atride.asm.core.model.DecisionAction
import com.atride.asm.core.model.MarketType
import com.atride.asm.core.model.Stock
import com.atride.asm.core.model.StockDecision
import com.atride.asm.core.mvi.BaseViewModel
import com.atride.asm.core.network.ApiResult
import com.atride.asm.core.network.SecIdResolver
import com.atride.asm.core.rule.AnnouncementRiskClassifier
import com.atride.asm.data.repository.DecisionRepository
import com.atride.asm.data.repository.MarketRepository
import com.atride.asm.data.repository.WatchlistRepository
import com.atride.asm.feature.watchlist.model.AnnouncementRiskBadge
import com.atride.asm.feature.watchlist.model.RadarSignalFilter
import com.atride.asm.feature.watchlist.model.RadarSignalStats
import com.atride.asm.feature.watchlist.model.WatchlistUiEffect
import com.atride.asm.feature.watchlist.model.WatchlistUiIntent
import com.atride.asm.feature.watchlist.model.WatchlistUiState
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

class WatchlistViewModel(
    private val watchlistRepository: WatchlistRepository,
    private val decisionRepository: DecisionRepository,
    private val marketRepository: MarketRepository
) : BaseViewModel<WatchlistUiState, WatchlistUiIntent, WatchlistUiEffect>(WatchlistUiState()) {

    private var allStocks: List<Stock> = emptyList()
    private var latestDecisionMap: Map<String, StockDecision> = emptyMap()
    private var searchJob: Job? = null
    private var announcementScanJob: Job? = null
    private val announcementScanSemaphore = Semaphore(3)

    init {
        observeWatchlistAndDecisions()
        viewModelScope.launch { decisionRepository.syncLatestFromServer() }
    }

    override suspend fun handleIntent(intent: WatchlistUiIntent) {
        when (intent) {
            is WatchlistUiIntent.SelectGroup -> {
                setState {
                    val filtered = applyFilters(allStocks, latestDecisionMap, intent.group, selectedSignalFilter)
                    copy(
                        selectedGroup = intent.group,
                        stocks = filtered,
                        selectedStock = filtered.firstOrNull { it.symbol == selectedStock?.symbol }
                            ?: filtered.firstOrNull()
                    )
                }
            }
            is WatchlistUiIntent.SelectSignalFilter -> {
                setState {
                    val filtered = applyFilters(allStocks, latestDecisionMap, selectedGroup, intent.filter)
                    copy(
                        selectedSignalFilter = intent.filter,
                        stocks = filtered,
                        selectedStock = filtered.firstOrNull { it.symbol == selectedStock?.symbol }
                            ?: filtered.firstOrNull()
                    )
                }
            }
            is WatchlistUiIntent.SelectStock -> {
                setState { copy(selectedStock = intent.stock) }
            }
            is WatchlistUiIntent.RemoveStock -> {
                watchlistRepository.removeStock(intent.symbol)
                sendEffect(WatchlistUiEffect.ShowToast("已移出自选"))
            }
            is WatchlistUiIntent.Refresh -> {
                setState { copy(isLoading = true) }
                when (val res = watchlistRepository.refreshQuotes()) {
                    is ApiResult.Error -> sendEffect(WatchlistUiEffect.ShowToast("刷新失败：${res.message}"))
                    else -> Unit
                }
                decisionRepository.syncWatchlistToServer(allStocks)
                decisionRepository.syncLatestFromServer()
                scanWatchlistAnnouncementRisks(allStocks, forceRefresh = true)
                setState { copy(isLoading = false) }
            }
            WatchlistUiIntent.RunDailyRadarAnalysis -> runRadarAnalysis()
            is WatchlistUiIntent.StockClicked -> {
                sendEffect(WatchlistUiEffect.NavigateToDetail(intent.symbol))
            }
            WatchlistUiIntent.OpenSearchDialog -> {
                setState {
                    copy(
                        isSearchDialogVisible = true,
                        searchKeyword = "",
                        searchResults = emptyList(),
                        searchError = null
                    )
                }
            }
            WatchlistUiIntent.CloseSearchDialog -> {
                searchJob?.cancel()
                setState {
                    copy(
                        isSearchDialogVisible = false,
                        isSearching = false,
                        searchError = null
                    )
                }
            }
            is WatchlistUiIntent.UpdateSearchKeyword -> {
                setState { copy(searchKeyword = intent.keyword, searchError = null) }
                triggerSearch(intent.keyword)
            }
            is WatchlistUiIntent.OpenSearchCandidateDetail -> {
                SecIdResolver.cache(intent.candidate.symbol, intent.candidate.secId)
                searchJob?.cancel()
                setState { copy(isSearchDialogVisible = false, isSearching = false) }
                sendEffect(WatchlistUiEffect.NavigateToDetail(intent.candidate.symbol))
            }
            is WatchlistUiIntent.AddSearchCandidate -> {
                when (val res = watchlistRepository.addStockFromCandidate(intent.candidate)) {
                    is ApiResult.Success -> {
                        sendEffect(WatchlistUiEffect.ShowToast("已添加 ${intent.candidate.name}（${intent.candidate.symbol}）"))
                    }
                    is ApiResult.Error -> {
                        sendEffect(WatchlistUiEffect.ShowToast("添加失败：${res.message}"))
                    }
                    ApiResult.Loading -> Unit
                }
            }
        }
    }

    private fun runRadarAnalysis() {
        if (currentState.isRunningRadarAnalysis) return
        val targets = allStocks
        if (targets.isEmpty()) {
            sendEffect(WatchlistUiEffect.ShowToast("自选股列表为空"))
            return
        }
        viewModelScope.launch {
            setState {
                copy(
                    isRunningRadarAnalysis = true,
                    radarProgressText = "准备拉取收盘行情与指标...",
                    lastRadarRunMessage = null
                )
            }
            val summary = decisionRepository.analyzeWatchlistViaAgent(
                stocks = targets,
                triggerType = AnalysisTriggerType.DAILY_AUTO,
                onProgress = { completed, total, name ->
                    setState {
                        copy(radarProgressText = "Agent 服务端分析中 ($completed/$total) · $name")
                    }
                }
            )
            val msg = buildString {
                append("决策日 ${summary.decisionDate}：")
                if (summary.validCount > 0) append("新生成 ${summary.validCount} 只 ")
                if (summary.idempotentSkippedCount > 0) append("复用已有 ${summary.idempotentSkippedCount} 只 ")
                if (summary.blockedOrInsufficientCount > 0) append("数据不足 ${summary.blockedOrInsufficientCount} 只 ")
                if (summary.failedCount > 0) append("失败 ${summary.failedCount} 只 ")
                if (summary.nonAShareSkippedCount > 0) append("（跳过非A股 ${summary.nonAShareSkippedCount} 只）")
                if (summary.firstError != null && (summary.failedCount > 0 || summary.blockedOrInsufficientCount > 0 || summary.totalProcessed == 0)) {
                    append("· ${summary.firstError}")
                }
            }.trim()
            setState {
                copy(
                    isRunningRadarAnalysis = false,
                    radarProgressText = null,
                    lastRadarRunMessage = msg
                )
            }
            sendEffect(WatchlistUiEffect.ShowToast(msg))
        }
    }

    private fun triggerSearch(keyword: String) {
        searchJob?.cancel()
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) {
            setState { copy(isSearching = false, searchResults = emptyList(), searchError = null) }
            return
        }
        searchJob = viewModelScope.launch {
            delay(320)
            setState { copy(isSearching = true, searchError = null) }
            when (val result = watchlistRepository.searchStocks(trimmed)) {
                is ApiResult.Success -> setState {
                    copy(isSearching = false, searchResults = result.data, searchError = null)
                }
                is ApiResult.Error -> setState {
                    copy(isSearching = false, searchResults = emptyList(), searchError = result.message)
                }
                ApiResult.Loading -> Unit
            }
        }
    }

    private fun observeWatchlistAndDecisions() {
        combine(
            watchlistRepository.getWatchlist(),
            decisionRepository.observeLatestDecisionsBySymbol()
        ) { stocks, decisionMap ->
            stocks to decisionMap
        }.onEach { (stocks, decisionMap) ->
            val watchlistChanged = stocks.map { it.symbol } != allStocks.map { it.symbol }
            allStocks = stocks
            latestDecisionMap = decisionMap
            if (watchlistChanged && stocks.isNotEmpty()) {
                viewModelScope.launch { decisionRepository.syncWatchlistToServer(stocks) }
                scanWatchlistAnnouncementRisks(stocks, forceRefresh = false)
            }
            val stats = computeStats(stocks, decisionMap)
            setState {
                val filtered = applyFilters(stocks, decisionMap, selectedGroup, selectedSignalFilter)
                copy(
                    stocks = filtered,
                    latestDecisions = decisionMap,
                    radarStats = stats,
                    selectedStock = filtered.firstOrNull { it.symbol == selectedStock?.symbol }
                        ?: filtered.firstOrNull()
                )
            }
        }.launchIn(viewModelScope)
    }

    /**
     * 后台静默扫描自选 A 股近 14 日公告风险（复用 30 分钟本地缓存，仅在命中 FATAL / WARNING 时挂轻量角标）。
     */
    private fun scanWatchlistAnnouncementRisks(stocks: List<Stock>, forceRefresh: Boolean) {
        val aShares = stocks
            .filter { it.market == MarketType.A_SHARE && AnnouncementRiskClassifier.isSupportedAShare(it.symbol) }
            .map { it.symbol }
            .distinct()
        if (aShares.isEmpty()) return

        announcementScanJob?.cancel()
        announcementScanJob = viewModelScope.launch {
            val found = coroutineScope {
                aShares.map { sym ->
                    async {
                        announcementScanSemaphore.withPermit {
                            val res = marketRepository.getStockAnnouncements(
                                symbol = sym,
                                lookbackDays = 30,
                                forceRefresh = forceRefresh
                            )
                            if (res is ApiResult.Success) {
                                val d = res.data
                                if (d.highestRisk14d == AnnouncementRiskLevel.FATAL ||
                                    d.highestRisk14d == AnnouncementRiskLevel.WARNING
                                ) {
                                    val tag = d.highestRiskTag14d?.takeIf { it.isNotBlank() }
                                        ?: d.highestRisk14d.uiLabel
                                    sym to AnnouncementRiskBadge(level = d.highestRisk14d, tag = tag)
                                } else {
                                    null
                                }
                            } else {
                                null
                            }
                        }
                    }
                }.awaitAll().filterNotNull().toMap()
            }
            setState { copy(announcementRisks = found) }
        }
    }

    /**
     * 统计只计算每只当前自选股的最新一条有效决策，不重复计数同一天内的手动重跑。
     */
    private fun computeStats(
        stocks: List<Stock>,
        decisions: Map<String, StockDecision>
    ): RadarSignalStats {
        var buy = 0
        var hold = 0
        var sellOrReduce = 0
        var watch = 0
        var insufficient = 0

        for (stock in stocks) {
            val dec = decisions[stock.symbol] ?: continue
            when (dec.action) {
                DecisionAction.BUY -> buy++
                DecisionAction.HOLD -> hold++
                DecisionAction.REDUCE, DecisionAction.SELL -> sellOrReduce++
                DecisionAction.WATCH -> watch++
                DecisionAction.INSUFFICIENT_DATA -> insufficient++
            }
        }
        return RadarSignalStats(
            buyCount = buy,
            holdCount = hold,
            sellOrReduceCount = sellOrReduce,
            watchCount = watch,
            insufficientCount = insufficient
        )
    }

    private fun applyFilters(
        list: List<Stock>,
        decisions: Map<String, StockDecision>,
        group: String,
        signalFilter: RadarSignalFilter
    ): List<Stock> {
        val byGroup = when (group) {
            "A股" -> list.filter { it.market == MarketType.A_SHARE }
            "港美股" -> list.filter { it.market == MarketType.HK_SHARE || it.market == MarketType.US_SHARE }
            "重点监控" -> list.filter { it.isMonitored || it.hasNewAiEvent }
            else -> list
        }
        return when (signalFilter) {
            RadarSignalFilter.ALL -> byGroup
            RadarSignalFilter.BUY -> byGroup.filter { decisions[it.symbol]?.action == DecisionAction.BUY }
            RadarSignalFilter.HOLD -> byGroup.filter { decisions[it.symbol]?.action == DecisionAction.HOLD }
            RadarSignalFilter.SELL_OR_REDUCE -> byGroup.filter {
                val act = decisions[it.symbol]?.action
                act == DecisionAction.SELL || act == DecisionAction.REDUCE
            }
            RadarSignalFilter.WATCH -> byGroup.filter { decisions[it.symbol]?.action == DecisionAction.WATCH }
            RadarSignalFilter.INSUFFICIENT_DATA -> byGroup.filter {
                decisions[it.symbol]?.action == DecisionAction.INSUFFICIENT_DATA
            }
        }
    }
}
