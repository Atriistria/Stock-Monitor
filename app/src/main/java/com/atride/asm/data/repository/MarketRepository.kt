package com.atride.asm.data.repository

import com.atride.asm.core.model.AnnouncementDocumentContent
import com.atride.asm.core.model.CandleBar
import com.atride.asm.core.model.EventType
import com.atride.asm.core.model.MarketEvent
import com.atride.asm.core.model.MarketOverview
import com.atride.asm.core.model.MarketRankType
import com.atride.asm.core.model.MarketType
import com.atride.asm.core.model.Stock
import com.atride.asm.core.model.StockAnnouncementDigest
import com.atride.asm.core.model.StockAnnouncementItem
import com.atride.asm.core.model.TaskStatus
import java.io.File
import com.atride.asm.core.model.TrendSeries
import com.atride.asm.core.model.buildQuoteSnapshot
import com.atride.asm.core.network.ApiResult
import com.atride.asm.core.network.SecIdResolver
import com.atride.asm.core.network.StockApiService
import com.atride.asm.core.rule.RuleEngine
import com.atride.asm.data.local.db.MarketEventDao
import com.atride.asm.data.local.db.toDomain
import com.atride.asm.data.local.db.toEntity
import com.atride.asm.feature.detail.model.ChartPeriod
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

interface MarketRepository {
    fun getMarketOverview(marketType: MarketType): Flow<MarketOverview>
    fun getMarketEvents(): Flow<List<MarketEvent>>
    fun getStockDetail(symbol: String): Flow<Stock?>
    suspend fun getMarketRanking(
        marketType: MarketType,
        rankType: MarketRankType,
        pageSize: Int = 20
    ): ApiResult<List<Stock>>
    suspend fun getTrendSeries(symbol: String, ndays: Int): ApiResult<TrendSeries>
    suspend fun getKlineSeries(symbol: String, period: ChartPeriod): ApiResult<List<CandleBar>>
    suspend fun getStockAnnouncements(
        symbol: String,
        lookbackDays: Int = 30,
        forceRefresh: Boolean = false
    ): ApiResult<StockAnnouncementDigest> = ApiResult.Success(
        StockAnnouncementDigest(symbol = symbol, sourceUsed = "UNSUPPORTED_MARKET")
    )
    suspend fun loadAnnouncementDocument(
        item: StockAnnouncementItem,
        cacheDir: File
    ): ApiResult<AnnouncementDocumentContent> = ApiResult.Error(UnsupportedOperationException("不支持读取公告文档"))
    suspend fun refreshMarketOverview(marketType: MarketType)
    suspend fun refreshEvents()
}

class MarketRepositoryImpl(
    private val apiService: StockApiService,
    private val watchlistRepository: WatchlistRepository,
    private val taskRepository: MonitorTaskRepository,
    private val marketEventDao: MarketEventDao
) : MarketRepository {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val overviewFlows = MarketType.entries.associateWith { type ->
        MutableStateFlow(MarketOverview(marketType = type, connectionStatus = "正在接入东方财富行情..."))
    }

    init {
        scope.launch {
            refreshMarketOverview(MarketType.A_SHARE)
            // 错开冷启动首帧渲染与 WatchlistRepository 初始化拉取高峰
            delay(200)
            refreshEvents()
        }
    }

    override fun getMarketOverview(marketType: MarketType): Flow<MarketOverview> {
        val flow = overviewFlows.getValue(marketType)
        if (flow.value.indices.isEmpty()) {
            scope.launch { refreshMarketOverview(marketType) }
        }
        return flow.asStateFlow()
    }

    override fun getMarketEvents(): Flow<List<MarketEvent>> =
        marketEventDao.observeRecent(100).map { list -> list.map { it.toDomain() } }

    override fun getStockDetail(symbol: String): Flow<Stock?> = flow {
        val cached = watchlistRepository.findStock(symbol)
        if (cached != null) emit(cached)

        val secIdHint = cached?.secId.orEmpty()
        when (val result = apiService.getStockQuote(symbol, secIdHint)) {
            is ApiResult.Success -> emit(result.data)
            is ApiResult.Error -> if (cached == null) emit(null)
            ApiResult.Loading -> Unit
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun getMarketRanking(
        marketType: MarketType,
        rankType: MarketRankType,
        pageSize: Int
    ): ApiResult<List<Stock>> = withContext(Dispatchers.IO) {
        apiService.getMarketRanking(marketType = marketType, rankType = rankType, pageSize = pageSize)
    }

    override suspend fun getTrendSeries(symbol: String, ndays: Int): ApiResult<TrendSeries> =
        withContext(Dispatchers.IO) {
            val secIdHint = watchlistRepository.findStock(symbol)?.secId.orEmpty()
            apiService.getIntradayTrends(symbol, ndays = ndays, secIdHint = secIdHint)
        }

    override suspend fun getKlineSeries(symbol: String, period: ChartPeriod): ApiResult<List<CandleBar>> =
        withContext(Dispatchers.IO) {
            val klt = when (period) {
                ChartPeriod.DAILY -> 101
                ChartPeriod.WEEKLY -> 102
                ChartPeriod.MONTHLY -> 103
                ChartPeriod.TIMELINE, ChartPeriod.FIVE_DAY -> 101
            }
            val secIdHint = watchlistRepository.findStock(symbol)?.secId.orEmpty()
            apiService.getKlines(symbol, klt = klt, limit = 260, secIdHint = secIdHint)
        }

    override suspend fun getStockAnnouncements(
        symbol: String,
        lookbackDays: Int,
        forceRefresh: Boolean
    ): ApiResult<StockAnnouncementDigest> = withContext(Dispatchers.IO) {
        apiService.getStockAnnouncements(
            symbol = symbol,
            lookbackDays = lookbackDays,
            forceRefresh = forceRefresh
        )
    }

    override suspend fun loadAnnouncementDocument(
        item: StockAnnouncementItem,
        cacheDir: File
    ): ApiResult<AnnouncementDocumentContent> = withContext(Dispatchers.IO) {
        apiService.loadAnnouncementDocument(item = item, cacheDir = cacheDir)
    }

    override suspend fun refreshMarketOverview(marketType: MarketType) = withContext(Dispatchers.IO) {
        val targetFlow = overviewFlows.getValue(marketType)
        when (val result = apiService.getMarketOverview(marketType)) {
            is ApiResult.Success -> targetFlow.value = result.data
            is ApiResult.Error -> targetFlow.update { old ->
                old.copy(connectionStatus = "行情连接异常（${result.message.take(24)}）")
            }
            ApiResult.Loading -> Unit
        }
    }

    override suspend fun refreshEvents() = withContext(Dispatchers.IO) {
        val refreshedResult = watchlistRepository.refreshQuotes()
        val stocks = when (refreshedResult) {
            is ApiResult.Success -> refreshedResult.data
            else -> watchlistRepository.getWatchlist().first()
        }
        if (stocks.isEmpty()) return@withContext

        val stockMap = stocks.associateBy { it.symbol }
        val dailyKlinesBySymbol = mutableMapOf<String, List<CandleBar>>()

        val activeTasks = taskRepository.getTasks().first()
            .filter { it.status == TaskStatus.RUNNING || it.status == TaskStatus.TRIGGERED }

        val neededSymbols = (activeTasks.map { it.stockSymbol } + stocks.take(4).map { it.symbol }).distinct()
        for (symbol in neededSymbols) {
            val secId = stockMap[symbol]?.secId.orEmpty().ifBlank { SecIdResolver.resolve(symbol) }
            val klineRes = apiService.getKlines(symbol, klt = 101, limit = 25, secIdHint = secId)
            if (klineRes is ApiResult.Success) {
                dailyKlinesBySymbol[symbol] = klineRes.data
            }
        }

        val generated = mutableListOf<MarketEvent>()

        for (task in activeTasks) {
            val stock = stockMap[task.stockSymbol] ?: continue
            val rule = task.rule ?: continue
            val snapshot = buildQuoteSnapshot(stock, dailyKlinesBySymbol[stock.symbol].orEmpty())
            val evaluation = RuleEngine.evaluate(rule, snapshot)
            if (evaluation.matched) {
                val matchedDetails = evaluation.results
                    .filter { it.matched }
                    .joinToString("；") { RuleEngine.explain(it.condition, it.actual) }
                generated += MarketEvent(
                    id = "rule_${task.id}_${stock.symbol}",
                    stockSymbol = stock.symbol,
                    stockName = stock.name,
                    market = stock.market,
                    eventType = EventType.RULE_TRIGGER,
                    timestamp = stock.dataTime.ifBlank { "最新" },
                    factSummary = "监控规则【${task.title}】已触发：$matchedDetails。",
                    aiExplanation = "最新价 ${fmt(stock.currentPrice)}（${fmtSignedPct(stock.changeRate)}），成交额 ${fmt(stock.turnover)} 亿元。规则条件已由本地引擎基于实时行情校验命中，建议结合详情页 K 线位置确认。",
                    dataSourceTime = stock.dataTime.ifBlank { "最新盘口" },
                    analysisGeneratedTime = "实时评估"
                )
            }
        }

        for (stock in stocks) {
            val isAnomaly = abs(stock.changeRate) >= 2.0 ||
                (!stock.volumeRatio.isNaN() && stock.volumeRatio >= 1.5) ||
                (!stock.amplitude.isNaN() && stock.amplitude >= 3.5)
            if (!isAnomaly) continue
            if (generated.any { it.stockSymbol == stock.symbol && it.eventType == EventType.RULE_TRIGGER }) continue

            val metricsText = buildList {
                add("涨跌幅 ${fmtSignedPct(stock.changeRate)}")
                if (!stock.amplitude.isNaN()) add("振幅 ${fmt(stock.amplitude)}%")
                if (!stock.volumeRatio.isNaN()) add("量比 ${fmt(stock.volumeRatio)}")
                if (!stock.turnoverRate.isNaN()) add("换手率 ${fmt(stock.turnoverRate)}%")
            }.joinToString("，")

            generated += MarketEvent(
                id = "anomaly_${stock.symbol}",
                stockSymbol = stock.symbol,
                stockName = stock.name,
                market = stock.market,
                eventType = EventType.MARKET_ANOMALY,
                timestamp = stock.dataTime.ifBlank { "最新" },
                factSummary = "盘面波动触发异动阈值：最新价 ${fmt(stock.currentPrice)}，$metricsText。",
                aiExplanation = "当前价格区间 [${fmt(stock.lowPrice)} - ${fmt(stock.highPrice)}]，成交额 ${fmt(stock.turnover)} 亿元。点击查看详情页分时均价线与近 20 日结构。",
                dataSourceTime = stock.dataTime.ifBlank { "实时快照" },
                analysisGeneratedTime = "东方财富实盘扫描"
            )
        }

        if (generated.isEmpty()) {
            stocks.sortedByDescending { abs(it.changeRate) }.take(3).forEach { stock ->
                generated += MarketEvent(
                    id = "obs_${stock.symbol}",
                    stockSymbol = stock.symbol,
                    stockName = stock.name,
                    market = stock.market,
                    eventType = EventType.AI_INSIGHT,
                    timestamp = stock.dataTime.ifBlank { "最新" },
                    factSummary = "最新报价 ${fmt(stock.currentPrice)}（${fmtSignedPct(stock.changeRate)}），成交额 ${fmt(stock.turnover)} 亿元。",
                    aiExplanation = "当前暂未触发异常阈值或告警规则，系统持续跟踪 ${stock.name} 量价与振幅变化（日内最高 ${fmt(stock.highPrice)} / 最低 ${fmt(stock.lowPrice)}）。",
                    dataSourceTime = stock.dataTime.ifBlank { "最新盘口" },
                    analysisGeneratedTime = "实时行情同步"
                )
            }
        }

        if (generated.isNotEmpty()) {
            val baseTime = System.currentTimeMillis()
            val entities = generated.mapIndexed { index, event ->
                event.toEntity(createdAt = baseTime - index)
            }
            marketEventDao.upsertAll(entities)
            marketEventDao.trimToLimit(100)
        }
    }

    private fun fmt(v: Double): String = if (v.isNaN()) "—" else String.format("%.2f", v)
    private fun fmtSignedPct(v: Double): String = if (v.isNaN()) "—" else String.format("%+.2f%%", v)
}
