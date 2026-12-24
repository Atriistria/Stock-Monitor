package com.atride.asm.server.agent

import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.serialization.typeToken
import com.atride.asm.server.domain.AShareTradingCalendar
import com.atride.asm.server.domain.AgentToolTraceRecord
import com.atride.asm.server.domain.AgentVersions
import com.atride.asm.server.domain.AnnouncementRiskLevel
import com.atride.asm.server.domain.BenchmarkContextData
import com.atride.asm.server.domain.DailyBar
import com.atride.asm.server.domain.DataQualityStatus
import com.atride.asm.server.domain.MarketSnapshotData
import com.atride.asm.server.domain.StockAnnouncementDigest
import com.atride.asm.server.domain.TechnicalIndicatorCalculator
import com.atride.asm.server.domain.TechnicalIndicatorSnapshot
import com.atride.asm.server.domain.ToolTraceStatus
import com.atride.asm.server.market.AnnouncementRadarService
import com.atride.asm.server.market.MarketDataGateway
import com.atride.asm.server.market.hithink.HithinkEnrichmentService
import com.atride.asm.server.storage.AgentRepository
import com.atride.asm.server.trading.AShareTradingRules
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

class ToolBudgetExceededException(
    val maxCalls: Int
) : RuntimeException("工具调用次数超过单次任务上限（最多 $maxCalls 次）")

/**
 * 单次 AnalysisRun 作用域内的工具执行上下文：
 * - 统一执行参数边界保护、超时控制、工具预算硬计数；
 * - 实时落库 [AgentToolTraceRecord]（脱敏、只保存摘要，不存超大数组）；
 * - 冻结记录 Agent 实际观测到的原始行情、指标、基准与 K 线区间，供后置确定性校验与快照持久化使用（防止事后数据回填）。
 */
class ToolExecutionContext(
    val runId: String,
    val targetSymbol: String,
    val targetStockName: String,
    val secIdHint: String,
    val targetTradeDate: String,
    val maxToolCalls: Int,
    val toolTimeoutMs: Long,
    private val repository: AgentRepository,
    val targetPortfolioId: String? = null,
    val clockProvider: () -> ZonedDateTime = { AShareTradingCalendar.nowShanghai() },
    val objectiveMarketToolsOnly: Boolean = false,
    val disableSelfReviewInjection: Boolean = false,
    val isExperimentShadow: Boolean = false
) {
    private val seqCounter = AtomicInteger(0)
    private val traceRecords = CopyOnWriteArrayList<AgentToolTraceRecord>()
    private val sourcesUsed = CopyOnWriteArrayList<String>()

    @Volatile
    var observedMarketSnapshot: MarketSnapshotData? = null
        private set

    @Volatile
    var observedIndicators: TechnicalIndicatorSnapshot? = null
        private set

    @Volatile
    var observedBenchmark: BenchmarkContextData? = null
        private set

    @Volatile
    var observedBarsRange: String? = null
        private set

    @Volatile
    var observedAnnouncements: StockAnnouncementDigest? = null
        private set

    @Volatile
    var observedHithinkFundamentals: Boolean = false
        private set

    @Volatile
    var budgetExceeded: Boolean = false
        private set

    private val isoFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ssXXX")
    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    val toolCallCount: Int get() = seqCounter.get()
    val traces: List<AgentToolTraceRecord> get() = traceRecords.toList()
    val dataSourcesUsed: List<String> get() = sourcesUsed.distinct()

    fun recordObservedMarket(data: MarketSnapshotData) {
        observedMarketSnapshot = data
        sourcesUsed += "market-snapshot-raw"
    }

    fun recordObservedBars(rangeSummary: String, adjustment: String) {
        observedBarsRange = "$rangeSummary ($adjustment)"
        sourcesUsed += "daily-bars-${adjustment.lowercase()}"
    }

    fun recordObservedIndicators(ind: TechnicalIndicatorSnapshot) {
        observedIndicators = ind
        sourcesUsed += "technical-indicators-${ind.indicatorVersion}"
    }

    fun recordObservedBenchmark(bench: BenchmarkContextData) {
        observedBenchmark = bench
        sourcesUsed += "benchmark-hs300"
    }

    fun recordObservedAnnouncements(digest: StockAnnouncementDigest) {
        observedAnnouncements = digest
        sourcesUsed += "announcements-${digest.sourceUsed.ifBlank { "cninfo" }}"
    }

    fun recordObservedHithinkFundamentals() {
        observedHithinkFundamentals = true
        sourcesUsed += "hithink-financial-api"
    }

    fun recordSourceUsed(tag: String) {
        sourcesUsed += tag
    }

    data class ToolOutcome(
        val payloadJson: String,
        val outputSummaryJson: String,
        val status: ToolTraceStatus = ToolTraceStatus.SUCCESS,
        val errorCode: String? = null,
        val dataAsOf: String? = null,
        val dataSource: String? = null
    )

    suspend fun executeTraced(
        toolName: String,
        inputSummaryJson: String,
        block: suspend () -> ToolOutcome
    ): String {
        val seq = seqCounter.incrementAndGet()
        val traceId = "trace_${runId.takeLast(8)}_${seq}_${UUID.randomUUID().toString().take(4)}"
        val startedAt = AShareTradingCalendar.nowShanghai()
        val startMs = System.currentTimeMillis()

        if (seq > maxToolCalls) {
            budgetExceeded = true
            val rejectedTrace = AgentToolTraceRecord(
                id = traceId,
                analysisRunId = runId,
                sequence = seq,
                toolName = toolName,
                inputSummaryJson = inputSummaryJson,
                outputSummaryJson = """{"error":"TOOL_BUDGET_EXCEEDED","maxToolCalls":$maxToolCalls}""",
                status = ToolTraceStatus.REJECTED,
                startedAt = startedAt.format(isoFmt),
                completedAt = AShareTradingCalendar.nowShanghai().format(isoFmt),
                durationMs = 0L,
                errorCode = "TOOL_BUDGET_EXCEEDED"
            )
            traceRecords += rejectedTrace
            repository.appendToolTrace(rejectedTrace)
            throw ToolBudgetExceededException(maxToolCalls)
        }

        val outcome = try {
            withTimeout(toolTimeoutMs) { block() }
        } catch (e: TimeoutCancellationException) {
            ToolOutcome(
                payloadJson = """{"ok":false,"error":"TOOL_TIMEOUT","message":"工具 $toolName 执行超过 ${toolTimeoutMs}ms 超时"}""",
                outputSummaryJson = """{"error":"TOOL_TIMEOUT"}""",
                status = ToolTraceStatus.TIMEOUT,
                errorCode = "TOOL_TIMEOUT"
            )
        } catch (e: ToolBudgetExceededException) {
            throw e
        } catch (e: Exception) {
            val msg = (e.message ?: e::class.simpleName ?: "unknown error").take(180)
            ToolOutcome(
                payloadJson = json.encodeToString(ToolErrorPayload(error = "TOOL_ERROR", message = msg)),
                outputSummaryJson = json.encodeToString(ToolErrorPayload(error = "TOOL_ERROR", message = msg)),
                status = ToolTraceStatus.FAILED,
                errorCode = "TOOL_ERROR"
            )
        }

        val durationMs = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)
        val trace = AgentToolTraceRecord(
            id = traceId,
            analysisRunId = runId,
            sequence = seq,
            toolName = toolName,
            inputSummaryJson = inputSummaryJson.take(300),
            outputSummaryJson = outcome.outputSummaryJson.take(400),
            status = outcome.status,
            startedAt = startedAt.format(isoFmt),
            completedAt = AShareTradingCalendar.nowShanghai().format(isoFmt),
            durationMs = durationMs,
            errorCode = outcome.errorCode,
            dataAsOf = outcome.dataAsOf,
            dataSource = outcome.dataSource
        )
        traceRecords += trace
        repository.appendToolTrace(trace)
        return outcome.payloadJson
    }

    @Serializable
    private data class ToolErrorPayload(
        val ok: Boolean = false,
        val error: String,
        val message: String
    )
}

@Serializable
data class ClosedFillFeedbackItem(
    val symbol: String,
    val stockName: String,
    val tradeDate: String,
    val realizedPnlDelta: Double,
    val holdingTradingDays: Int? = null
)

@Serializable
data class EvaluatedDecisionFeedbackItem(
    val symbol: String,
    val decisionDate: String,
    val action: String,
    val horizonTradingDays: Int,
    val returnRatePct: Double,
    val mfePct: Double? = null,
    val maePct: Double? = null
)

@Serializable
data class HypothesisFeedbackItem(
    val tradeDate: String,
    val observation: String,
    val hypothesis: String,
    val expectedValidationSignal: String
)

@Serializable
data class SelfReviewMemoryItem(
    val tradeDate: String,
    val selfScore: Int,
    val headline: String,
    val mistakesAndBlindSpots: List<String> = emptyList(),
    val nextSessionRules: List<String> = emptyList()
)

@Serializable
data class PerformanceFeedbackSnapshot(
    val portfolioId: String,
    val promptProfileId: String,
    val cumulativeReturnPct: Double,
    val maxDrawdownPct: Double,
    val realizedPnlCny: Double,
    val unrealizedPnlCny: Double,
    val completedTradeCount: Int,
    val winRatePct: Double? = null,
    val recentClosedFills: List<ClosedFillFeedbackItem> = emptyList(),
    val recentEvaluations: List<EvaluatedDecisionFeedbackItem> = emptyList(),
    val activeHypotheses: List<HypothesisFeedbackItem> = emptyList(),
    val recentSelfReviews: List<SelfReviewMemoryItem> = emptyList()
)

/**
 * 模拟账户只读查询端口（严格隔离写入能力，Agent 绝不能通过工具修改现金、持仓或订单）。
 */
interface PaperPortfolioReadPort {
    fun getActivePortfolio(): com.atride.asm.server.domain.PaperPortfolioRecord?
    fun getPortfolioById(portfolioId: String): com.atride.asm.server.domain.PaperPortfolioRecord? =
        getActivePortfolio()?.takeIf { it.id == portfolioId } ?: getActivePortfolio()
    fun getPositionForSymbol(portfolioId: String, symbol: String): com.atride.asm.server.domain.PaperPositionRecord?
    fun listActiveOrdersForSymbol(portfolioId: String, symbol: String): List<com.atride.asm.server.domain.PaperOrderRecord> = emptyList()
    fun countActivePositions(portfolioId: String): Int
    fun getPerformanceFeedback(portfolioId: String): PerformanceFeedbackSnapshot? = null
    fun getLatestSelfReview(portfolioId: String): SelfReviewMemoryItem? =
        getPerformanceFeedback(portfolioId)?.recentSelfReviews?.firstOrNull()
    fun getPortfolioHealth(portfolioId: String): com.atride.asm.server.domain.PortfolioHealthReport? = null
}

/**
 * 注册 10 个只读业务工具（零账户写入/下单/修改权限，无可靠源的工具绝不注册）。
 */
object StockResearchToolFactory {

    val REGISTERED_TOOL_NAMES = listOf(
        "get_market_snapshot",
        "get_daily_bars",
        "get_technical_indicators",
        "get_benchmark_context",
        "get_decision_history",
        "get_strategy_config",
        "get_paper_position",
        "get_portfolio_summary",
        "get_performance_feedback",
        "get_announcements"
    )

    fun createToolRegistry(
        context: ToolExecutionContext,
        marketGateway: MarketDataGateway,
        repository: AgentRepository,
        portfolioReadPort: PaperPortfolioReadPort? = null,
        announcementService: AnnouncementRadarService? = null,
        hithinkService: HithinkEnrichmentService? = null
    ): ToolRegistry = ToolRegistry {
        tool(GetMarketSnapshotTool(context, marketGateway))
        tool(GetDailyBarsTool(context, marketGateway))
        tool(GetTechnicalIndicatorsTool(context, marketGateway))
        tool(GetBenchmarkContextTool(context, marketGateway))
        tool(GetDecisionHistoryTool(context, repository))
        tool(
            GetStrategyConfigTool(
                ctx = context,
                portfolioReadPort = portfolioReadPort,
                hasAnnouncementTool = announcementService != null,
                hasHithinkFundamentalsTool = hithinkService?.isEnabled() == true
            )
        )
        tool(GetPaperPositionTool(context, portfolioReadPort))
        tool(GetPortfolioSummaryTool(context, portfolioReadPort))
        tool(GetPerformanceFeedbackTool(context, portfolioReadPort))
        tool(GetAnnouncementsTool(context, announcementService))
        if (hithinkService?.isEnabled() == true) {
            tool(GetHithinkFundamentalsTool(context, hithinkService))
        }
    }

    private fun validateSymbolMatchesTask(requested: String, expected: String): String? {
        val clean = requested.trim()
        if (clean.isBlank()) return "股票代码不能为空"
        if (!clean.equals(expected, ignoreCase = true)) {
            return "越界参数拒绝：当前任务仅允许查询标的 $expected，不允许查询 $clean"
        }
        return null
    }

    private fun validateNotFutureDate(requestedDate: String?, maxAllowedDate: String): String? {
        if (requestedDate.isNullOrBlank()) return null
        val parsed = runCatching { LocalDate.parse(requestedDate.trim()) }.getOrNull()
            ?: return "日期格式非法（应为 YYYY-MM-DD）：$requestedDate"
        val maxDate = LocalDate.parse(maxAllowedDate)
        if (parsed.isAfter(maxDate)) {
            return "禁止未来数据泄漏：请求日期 $requestedDate 晚于当前决策日 $maxAllowedDate"
        }
        return null
    }

    // -------------------------------------------------------------------------
    // Tool 1: get_market_snapshot (原始未复权收盘价 + 涨跌停 + 交易状态)
    // -------------------------------------------------------------------------

    @Serializable
    data class MarketSnapshotArgs(
        @property:LLMDescription("6位A股股票代码，例如 600519")
        val symbol: String,
        @property:LLMDescription("目标交易日期，格式 YYYY-MM-DD，不能晚于本次任务决策日")
        val tradeDate: String = ""
    )

    class GetMarketSnapshotTool(
        private val ctx: ToolExecutionContext,
        private val gateway: MarketDataGateway
    ) : SimpleTool<MarketSnapshotArgs>(
        argsType = typeToken<MarketSnapshotArgs>(),
        name = "get_market_snapshot",
        description = "获取指定A股截至交易日收盘的原始未复权OHLC价格、昨收、成交量额、涨跌停价、交易状态与数据质量。必须优先调用此工具核实参考价。"
    ) {
        override suspend fun execute(args: MarketSnapshotArgs): String {
            val effectiveDate = args.tradeDate.trim().ifBlank { ctx.targetTradeDate }
            val inputSummary = """{"symbol":"${args.symbol.trim()}","tradeDate":"$effectiveDate"}"""
            return ctx.executeTraced("get_market_snapshot", inputSummary) {
                validateSymbolMatchesTask(args.symbol, ctx.targetSymbol)?.let { err ->
                    return@executeTraced ToolExecutionContext.ToolOutcome(
                        payloadJson = """{"ok":false,"error":"INVALID_ARGS","message":"$err"}""",
                        outputSummaryJson = """{"error":"INVALID_ARGS","message":"$err"}""",
                        status = ToolTraceStatus.REJECTED,
                        errorCode = "INVALID_ARGS"
                    )
                }
                validateNotFutureDate(effectiveDate, ctx.targetTradeDate)?.let { err ->
                    return@executeTraced ToolExecutionContext.ToolOutcome(
                        payloadJson = """{"ok":false,"error":"FUTURE_DATE_REJECTED","message":"$err"}""",
                        outputSummaryJson = """{"error":"FUTURE_DATE_REJECTED"}""",
                        status = ToolTraceStatus.REJECTED,
                        errorCode = "FUTURE_DATE_REJECTED"
                    )
                }

                val rawBars = gateway.getDailyBars(ctx.targetSymbol, limit = 10, fqt = 0, secIdHint = ctx.secIdHint)
                    .filter { it.date <= effectiveDate }
                val quote = gateway.getStockQuote(ctx.targetSymbol, secIdHint = ctx.secIdHint)
                val latest = rawBars.lastOrNull()
                val prev = if (rawBars.size >= 2) rawBars[rawBars.size - 2] else null
                val nowSh = ctx.clockProvider().withZoneSameInstant(AShareTradingCalendar.ZONE_SHANGHAI)
                val fetchedAt = nowSh.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ssXXX"))

                if (latest == null || latest.close <= 0.0 || latest.open <= 0.0 || latest.high < latest.low) {
                    val emptyPayload = """{"ok":false,"dataQuality":"MISSING","message":"未获取到 $effectiveDate 及之前的有效原始未复权日线，无法形成交易判断，请输出 INSUFFICIENT_DATA"}"""
                    return@executeTraced ToolExecutionContext.ToolOutcome(
                        payloadJson = emptyPayload,
                        outputSummaryJson = """{"dataQuality":"MISSING"}""",
                        status = ToolTraceStatus.SUCCESS,
                        dataAsOf = "$effectiveDate 15:00:00+08:00",
                        dataSource = "东方财富公开行情"
                    )
                }

                val session = AShareTradingCalendar.currentSession(nowSh)
                val isIntradayOrLunch = session == AShareTradingCalendar.MarketSession.CONTINUOUS_AM ||
                    session == AShareTradingCalendar.MarketSession.LUNCH_BREAK ||
                    session == AShareTradingCalendar.MarketSession.CONTINUOUS_PM
                val latestClosedDateStr = AShareTradingCalendar.latestClosedTradingDate(nowSh).toString()
                val showLiveQuote = isIntradayOrLunch &&
                    effectiveDate == latestClosedDateStr &&
                    quote != null &&
                    quote.currentPrice > 0.0

                val livePrice = if (showLiveQuote) quote.currentPrice else null
                val liveOpen = if (showLiveQuote) quote.openPrice else null
                val liveChangePct = if (showLiveQuote && latest.close > 0.0) {
                    AShareTradingRules.round2((quote.currentPrice - latest.close) / latest.close * 100.0)
                } else {
                    null
                }

                val warnings = mutableListOf<String>()
                if (latest.date != effectiveDate) {
                    warnings += "最新原始日K日期为 ${latest.date}，落后于目标日 $effectiveDate（可能停牌或延迟）"
                }
                val isSuspended = (quote?.tradingStatusCode == 4) || latest.volume <= 0L
                if (isSuspended) {
                    warnings += "标的停牌或当日零成交，不可形成有效交易建议"
                }
                if (livePrice != null) {
                    val sign = if ((liveChangePct ?: 0.0) >= 0.0) "+" else ""
                    warnings += "当前处于${session.uiLabel}，实时最新价 ¥${AShareTradingRules.formatPrice(livePrice)}（较上日收盘 ${sign}${liveChangePct ?: 0.0}%）；若决定交易，盘中将按实时现价±滑点成交，严禁按已过早盘开盘价成交。"
                }
                val quality = when {
                    isSuspended -> DataQualityStatus.ABNORMAL
                    latest.date != effectiveDate -> DataQualityStatus.DELAYED
                    else -> DataQualityStatus.NORMAL
                }

                val snapshot = MarketSnapshotData(
                    symbol = ctx.targetSymbol,
                    name = quote?.name?.takeIf { it.isNotBlank() } ?: ctx.targetStockName.ifBlank { ctx.targetSymbol },
                    exchange = quote?.exchange ?: if (ctx.targetSymbol.startsWith("6")) "SSE" else "SZSE",
                    tradeDate = latest.date,
                    open = latest.open,
                    high = latest.high,
                    low = latest.low,
                    close = latest.close,
                    previousClose = prev?.close ?: quote?.preClose,
                    volume = latest.volume,
                    turnoverYi = latest.turnoverYi,
                    changeRatePct = latest.changeRatePct,
                    upperLimit = quote?.upperLimit,
                    lowerLimit = quote?.lowerLimit,
                    tradingStatusCode = quote?.tradingStatusCode ?: 0,
                    isSuspended = isSuspended,
                    isRawUnadjusted = true,
                    dataAsOf = if (livePrice != null) fetchedAt else "${latest.date} 15:00:00+08:00",
                    fetchedAt = fetchedAt,
                    dataQuality = quality,
                    warnings = warnings,
                    liveIntradayPrice = livePrice,
                    liveIntradayOpen = liveOpen,
                    liveIntradayChangePct = liveChangePct,
                    liveQuoteTime = if (livePrice != null) fetchedAt else null,
                    liveSessionLabel = if (livePrice != null) session.uiLabel else null
                )
                ctx.recordObservedMarket(snapshot)

                val payload = ctx.json.encodeToString(snapshot)
                val summary = if (livePrice != null) {
                    """{"tradeDate":"${snapshot.tradeDate}","rawClose":${snapshot.close},"livePrice":$livePrice,"liveChangePct":$liveChangePct,"session":"${session.name}","quality":"${snapshot.dataQuality}"}"""
                } else {
                    """{"tradeDate":"${snapshot.tradeDate}","rawClose":${snapshot.close},"changePct":${snapshot.changeRatePct},"volume":${snapshot.volume},"quality":"${snapshot.dataQuality}"}"""
                }
                ToolExecutionContext.ToolOutcome(
                    payloadJson = payload,
                    outputSummaryJson = summary,
                    status = ToolTraceStatus.SUCCESS,
                    dataAsOf = snapshot.dataAsOf,
                    dataSource = snapshot.dataSource
                )
            }
        }
    }

    // -------------------------------------------------------------------------
    // Tool 2: get_daily_bars (区间日 K 线摘要 + 最近最多 30 根明细，防撑爆上下文)
    // -------------------------------------------------------------------------

    @Serializable
    data class DailyBarsArgs(
        @property:LLMDescription("6位A股股票代码")
        val symbol: String,
        @property:LLMDescription("查询最近交易日根数，范围 5~260，默认 60")
        val days: Int = 60,
        @property:LLMDescription("复权方式：FORWARD_ADJUSTED（前复权，推荐用于趋势形态）或 RAW（原始未复权）")
        val adjustment: String = "FORWARD_ADJUSTED"
    )

    @Serializable
    data class DailyBarsToolResponse(
        val symbol: String,
        val adjustment: String,
        val dataAsOf: String,
        val dataSource: String = "东方财富公开行情",
        val totalBarsReturned: Int,
        val startDate: String,
        val endDate: String,
        val periodHigh: Double,
        val periodLow: Double,
        val periodReturnPct: Double,
        val recentBars: List<DailyBar>
    )

    class GetDailyBarsTool(
        private val ctx: ToolExecutionContext,
        private val gateway: MarketDataGateway
    ) : SimpleTool<DailyBarsArgs>(
        argsType = typeToken<DailyBarsArgs>(),
        name = "get_daily_bars",
        description = "按需查询指定A股最近5~260个交易日的日K线区间高低点、区间涨跌幅及最近最多30根日K明细。可选前复权(FORWARD_ADJUSTED)或原始未复权(RAW)。"
    ) {
        override suspend fun execute(args: DailyBarsArgs): String {
            val safeDays = args.days.coerceIn(5, 260)
            val adjMode = if (args.adjustment.equals("RAW", ignoreCase = true)) "RAW" else "FORWARD_ADJUSTED"
            val inputSummary = """{"symbol":"${args.symbol.trim()}","days":$safeDays,"adjustment":"$adjMode"}"""
            return ctx.executeTraced("get_daily_bars", inputSummary) {
                validateSymbolMatchesTask(args.symbol, ctx.targetSymbol)?.let { err ->
                    return@executeTraced ToolExecutionContext.ToolOutcome(
                        payloadJson = """{"ok":false,"error":"INVALID_ARGS","message":"$err"}""",
                        outputSummaryJson = """{"error":"INVALID_ARGS"}""",
                        status = ToolTraceStatus.REJECTED,
                        errorCode = "INVALID_ARGS"
                    )
                }

                val fqt = if (adjMode == "RAW") 0 else 1
                val bars = gateway.getDailyBars(ctx.targetSymbol, limit = safeDays + 10, fqt = fqt, secIdHint = ctx.secIdHint)
                    .filter { it.date <= ctx.targetTradeDate }
                    .takeLast(safeDays)

                if (bars.isEmpty()) {
                    return@executeTraced ToolExecutionContext.ToolOutcome(
                        payloadJson = """{"ok":false,"dataQuality":"MISSING","message":"未获取到日K线数据"}""",
                        outputSummaryJson = """{"barCount":0}""",
                        status = ToolTraceStatus.SUCCESS,
                        dataAsOf = "${ctx.targetTradeDate} 15:00:00+08:00",
                        dataSource = "东方财富公开行情"
                    )
                }

                val first = bars.first()
                val last = bars.last()
                val periodHigh = bars.maxOf { it.high }
                val periodLow = bars.minOf { it.low }
                val retPct = if (first.close > 0.0) ((last.close - first.close) / first.close * 100.0) else 0.0
                val roundedRet = kotlin.math.round(retPct * 100.0) / 100.0
                val rangeStr = "${first.date}..${last.date} (${bars.size} bars)"
                ctx.recordObservedBars(rangeStr, adjMode)

                val resp = DailyBarsToolResponse(
                    symbol = ctx.targetSymbol,
                    adjustment = adjMode,
                    dataAsOf = "${last.date} 15:00:00+08:00",
                    totalBarsReturned = bars.size,
                    startDate = first.date,
                    endDate = last.date,
                    periodHigh = periodHigh,
                    periodLow = periodLow,
                    periodReturnPct = roundedRet,
                    recentBars = bars.takeLast(20)
                )
                ToolExecutionContext.ToolOutcome(
                    payloadJson = ctx.json.encodeToString(resp),
                    outputSummaryJson = """{"range":"$rangeStr","high":$periodHigh,"low":$periodLow,"returnPct":$roundedRet}""",
                    status = ToolTraceStatus.SUCCESS,
                    dataAsOf = resp.dataAsOf,
                    dataSource = resp.dataSource
                )
            }
        }
    }

    // -------------------------------------------------------------------------
    // Tool 3: get_technical_indicators (本地确定性指标引擎计算)
    // -------------------------------------------------------------------------

    @Serializable
    data class IndicatorsArgs(
        @property:LLMDescription("6位A股股票代码")
        val symbol: String,
        @property:LLMDescription("目标交易日期，格式 YYYY-MM-DD")
        val tradeDate: String = ""
    )

    class GetTechnicalIndicatorsTool(
        private val ctx: ToolExecutionContext,
        private val gateway: MarketDataGateway
    ) : SimpleTool<IndicatorsArgs>(
        argsType = typeToken<IndicatorsArgs>(),
        name = "get_technical_indicators",
        description = "获取由本地确定性算法计算的前复权技术指标快照（MA5/10/20/60、Wilder RSI14、MACD(12,26,9)、ATR14、5/20/60日涨跌幅、量比及20/60日区间分位）。"
    ) {
        override suspend fun execute(args: IndicatorsArgs): String {
            val effectiveDate = args.tradeDate.trim().ifBlank { ctx.targetTradeDate }
            val inputSummary = """{"symbol":"${args.symbol.trim()}","tradeDate":"$effectiveDate"}"""
            return ctx.executeTraced("get_technical_indicators", inputSummary) {
                validateSymbolMatchesTask(args.symbol, ctx.targetSymbol)?.let { err ->
                    return@executeTraced ToolExecutionContext.ToolOutcome(
                        payloadJson = """{"ok":false,"error":"INVALID_ARGS","message":"$err"}""",
                        outputSummaryJson = """{"error":"INVALID_ARGS"}""",
                        status = ToolTraceStatus.REJECTED,
                        errorCode = "INVALID_ARGS"
                    )
                }
                validateNotFutureDate(effectiveDate, ctx.targetTradeDate)?.let { err ->
                    return@executeTraced ToolExecutionContext.ToolOutcome(
                        payloadJson = """{"ok":false,"error":"FUTURE_DATE_REJECTED","message":"$err"}""",
                        outputSummaryJson = """{"error":"FUTURE_DATE_REJECTED"}""",
                        status = ToolTraceStatus.REJECTED,
                        errorCode = "FUTURE_DATE_REJECTED"
                    )
                }

                val adjBars = gateway.getDailyBars(ctx.targetSymbol, limit = 260, fqt = 1, secIdHint = ctx.secIdHint)
                    .filter { it.date <= effectiveDate }
                val snapshot = TechnicalIndicatorCalculator.calculate(adjBars, isForwardAdjusted = true)
                    ?: return@executeTraced ToolExecutionContext.ToolOutcome(
                        payloadJson = """{"ok":false,"dataQuality":"MISSING","message":"前复权K线不足或存在异常，无法计算技术指标"}""",
                        outputSummaryJson = """{"error":"INDICATOR_UNAVAILABLE"}""",
                        status = ToolTraceStatus.SUCCESS,
                        dataAsOf = "$effectiveDate 15:00:00+08:00",
                        dataSource = "本地指标引擎(${TechnicalIndicatorCalculator.INDICATOR_VERSION})"
                    )

                ctx.recordObservedIndicators(snapshot)
                val summary = """{"barCount":${snapshot.barCount},"ma5":${snapshot.ma5},"ma20":${snapshot.ma20},"ma60":${snapshot.ma60},"rsi14":${snapshot.rsi14},"macdHist":${snapshot.macdHist},"pos20d":${snapshot.positionIn20dRangePct}}"""
                ToolExecutionContext.ToolOutcome(
                    payloadJson = ctx.json.encodeToString(snapshot),
                    outputSummaryJson = summary,
                    status = ToolTraceStatus.SUCCESS,
                    dataAsOf = "${snapshot.dataAsOfDate} 15:00:00+08:00",
                    dataSource = "本地指标引擎(${snapshot.indicatorVersion})"
                )
            }
        }
    }

    // -------------------------------------------------------------------------
    // Tool 4: get_benchmark_context (沪深 300 基准市场环境)
    // -------------------------------------------------------------------------

    @Serializable
    data class BenchmarkArgs(
        @property:LLMDescription("目标交易日期，格式 YYYY-MM-DD")
        val tradeDate: String = ""
    )

    class GetBenchmarkContextTool(
        private val ctx: ToolExecutionContext,
        private val gateway: MarketDataGateway
    ) : SimpleTool<BenchmarkArgs>(
        argsType = typeToken<BenchmarkArgs>(),
        name = "get_benchmark_context",
        description = "获取沪深300指数截至指定交易日的收盘价、日涨跌幅、近5/20日涨跌幅及MA20/MA60趋势，用于判断大盘市场环境。"
    ) {
        override suspend fun execute(args: BenchmarkArgs): String {
            val effectiveDate = args.tradeDate.trim().ifBlank { ctx.targetTradeDate }
            val inputSummary = """{"tradeDate":"$effectiveDate","benchmark":"1.000300"}"""
            return ctx.executeTraced("get_benchmark_context", inputSummary) {
                validateNotFutureDate(effectiveDate, ctx.targetTradeDate)?.let { err ->
                    return@executeTraced ToolExecutionContext.ToolOutcome(
                        payloadJson = """{"ok":false,"error":"FUTURE_DATE_REJECTED","message":"$err"}""",
                        outputSummaryJson = """{"error":"FUTURE_DATE_REJECTED"}""",
                        status = ToolTraceStatus.REJECTED,
                        errorCode = "FUTURE_DATE_REJECTED"
                    )
                }

                val benchBars = gateway.getBenchmarkBars(limit = 90).filter { it.date <= effectiveDate }
                val ind = TechnicalIndicatorCalculator.calculate(benchBars, isForwardAdjusted = false)
                val last = benchBars.lastOrNull()
                if (last == null || ind == null) {
                    return@executeTraced ToolExecutionContext.ToolOutcome(
                        payloadJson = """{"ok":false,"dataQuality":"MISSING","message":"沪深300基准数据暂不可用"}""",
                        outputSummaryJson = """{"benchmark":"MISSING"}""",
                        status = ToolTraceStatus.SUCCESS,
                        dataAsOf = "$effectiveDate 15:00:00+08:00",
                        dataSource = "东方财富公开行情"
                    )
                }

                val bench = if (ctx.objectiveMarketToolsOnly) {
                    BenchmarkContextData(
                        tradeDate = last.date,
                        close = last.close,
                        changeRatePct = last.changeRatePct,
                        return5dPct = ind.return5dPct,
                        return20dPct = ind.return20dPct,
                        ma20 = ind.ma20,
                        ma60 = ind.ma60,
                        dataAsOf = "${last.date} 15:00:00+08:00"
                    )
                } else {
                    val regimeEval = com.atride.asm.server.analytics.MarketRegimeEngine.evaluate(
                        barsBySecId = mapOf("1.000300" to benchBars),
                        asOfDate = effectiveDate
                    )
                    BenchmarkContextData(
                        tradeDate = last.date,
                        close = last.close,
                        changeRatePct = last.changeRatePct,
                        return5dPct = ind.return5dPct,
                        return20dPct = ind.return20dPct,
                        ma20 = ind.ma20,
                        ma60 = ind.ma60,
                        dataAsOf = "${last.date} 15:00:00+08:00",
                        regime = regimeEval.regime.name,
                        regimeLabel = regimeEval.regimeLabel,
                        trendScore = regimeEval.trendScore,
                        suggestedMaxPositionPct = regimeEval.suggestedMaxPositionPct,
                        regimeGuidance = regimeEval.actionGuidance
                    )
                }
                ctx.recordObservedBenchmark(bench)
                val summary = if (ctx.objectiveMarketToolsOnly) {
                    """{"tradeDate":"${bench.tradeDate}","close":${bench.close},"ret5d":${bench.return5dPct},"ret20d":${bench.return20dPct},"ma20":${bench.ma20},"ma60":${bench.ma60}}"""
                } else {
                    """{"tradeDate":"${bench.tradeDate}","close":${bench.close},"ret5d":${bench.return5dPct},"ret20d":${bench.return20dPct},"regime":"${bench.regime}","trendScore":${bench.trendScore}}"""
                }
                ToolExecutionContext.ToolOutcome(
                    payloadJson = ctx.json.encodeToString(bench),
                    outputSummaryJson = summary,
                    status = ToolTraceStatus.SUCCESS,
                    dataAsOf = bench.dataAsOf,
                    dataSource = bench.dataSource
                )
            }
        }
    }

    // -------------------------------------------------------------------------
    // Tool 5: get_decision_history (服务端 SSOT 历史决策只读查询)
    // -------------------------------------------------------------------------

    @Serializable
    data class DecisionHistoryArgs(
        @property:LLMDescription("6位A股股票代码")
        val symbol: String,
        @property:LLMDescription("返回历史决策条数，范围 1~10，默认 5")
        val limit: Int = 5
    )

    @Serializable
    data class DecisionHistoryItem(
        val decisionDate: String,
        val action: String,
        val referencePrice: Double,
        val summary: String,
        val validationStatus: String,
        val modelId: String,
        val promptVersion: String
    )

    @Serializable
    data class DecisionHistoryPayload(
        val symbol: String,
        val count: Int,
        val history: List<DecisionHistoryItem>
    )

    class GetDecisionHistoryTool(
        private val ctx: ToolExecutionContext,
        private val repository: AgentRepository
    ) : SimpleTool<DecisionHistoryArgs>(
        argsType = typeToken<DecisionHistoryArgs>(),
        name = "get_decision_history",
        description = "查询该股票过往已保存的AI决策记录摘要（日期、动作、参考价、结论与版本），用于参考观点延续性，最多返回10条。"
    ) {
        override suspend fun execute(args: DecisionHistoryArgs): String {
            val safeLimit = args.limit.coerceIn(1, 10)
            val inputSummary = """{"symbol":"${args.symbol.trim()}","limit":$safeLimit}"""
            return ctx.executeTraced("get_decision_history", inputSummary) {
                validateSymbolMatchesTask(args.symbol, ctx.targetSymbol)?.let { err ->
                    return@executeTraced ToolExecutionContext.ToolOutcome(
                        payloadJson = """{"ok":false,"error":"INVALID_ARGS","message":"$err"}""",
                        outputSummaryJson = """{"error":"INVALID_ARGS"}""",
                        status = ToolTraceStatus.REJECTED,
                        errorCode = "INVALID_ARGS"
                    )
                }

                val rows = if (ctx.isExperimentShadow && !ctx.targetPortfolioId.isNullOrBlank()) {
                    repository.listDecisionsForPortfolio(ctx.targetPortfolioId, limit = 100)
                        .filter { it.symbol == ctx.targetSymbol && it.decisionDate <= ctx.targetTradeDate }
                        .take(safeLimit)
                } else {
                    repository.listDecisionsForSymbol(ctx.targetSymbol, safeLimit)
                        .filter { it.decisionDate <= ctx.targetTradeDate }
                }
                ctx.recordSourceUsed("decision-history-sqlite")

                val payload = DecisionHistoryPayload(
                    symbol = ctx.targetSymbol,
                    count = rows.size,
                    history = rows.map {
                        DecisionHistoryItem(
                            decisionDate = it.decisionDate,
                            action = it.action.name,
                            referencePrice = it.referencePrice,
                            summary = it.summary.take(120),
                            validationStatus = it.validationStatus.name,
                            modelId = it.modelId,
                            promptVersion = it.promptVersion
                        )
                    }
                )
                ToolExecutionContext.ToolOutcome(
                    payloadJson = ctx.json.encodeToString(payload),
                    outputSummaryJson = """{"historyCount":${rows.size}}""",
                    status = ToolTraceStatus.SUCCESS,
                    dataAsOf = "${ctx.targetTradeDate} 15:00:00+08:00",
                    dataSource = "Server SQLite SSOT"
                )
            }
        }
    }

    // -------------------------------------------------------------------------
    // Tool 6: get_strategy_config (当前研究策略与风控边界只读说明)
    // -------------------------------------------------------------------------

    @Serializable
    data class EmptyArgs(
        @property:LLMDescription("可选备注，留空即可")
        val note: String = ""
    )

    @Serializable
    data class StrategyConfigPayload(
        val strategyVersion: String = AgentVersions.STRATEGY_VERSION,
        val analysisScope: String = AgentVersions.PHASE1_ANALYSIS_SCOPE,
        val tradingRuleVersion: String = AgentVersions.TRADING_RULE_VERSION,
        val holdingHorizonTradingDays: String = "5-20",
        val maxSingleStockPositionRatio: Double = 0.20,
        val maxTotalPositionRatio: Double = 0.90,
        val minCashReserveRatio: Double = 0.10,
        val leverageAllowed: Boolean = false,
        val unavailableSources: List<String> = AgentVersions.PHASE1_UNAVAILABLE_SOURCES,
        val note: String = "当前阶段仅为纯技术面分析(TECHNICAL_ONLY)，无基本面/公告/新闻源；空仓观望(WATCH)完全合法。"
    )

    class GetStrategyConfigTool(
        private val ctx: ToolExecutionContext,
        private val portfolioReadPort: PaperPortfolioReadPort? = null,
        private val hasAnnouncementTool: Boolean = true,
        private val hasHithinkFundamentalsTool: Boolean = false
    ) : SimpleTool<EmptyArgs>(
        argsType = typeToken<EmptyArgs>(),
        name = "get_strategy_config",
        description = "查询当前实验账户的策略版本、资金风控边界（单股/总仓/最低现金）及实际可用数据源范围。"
    ) {
        override suspend fun execute(args: EmptyArgs): String {
            return ctx.executeTraced("get_strategy_config", "{}") {
                ctx.recordSourceUsed("strategy-config")
                val pf = resolvePortfolio(portfolioReadPort, ctx.targetPortfolioId)
                val risk = pf?.riskConfig
                val scope = when {
                    hasAnnouncementTool && hasHithinkFundamentalsTool -> AgentVersions.PHASE2_ANALYSIS_SCOPE_FULL
                    hasHithinkFundamentalsTool -> AgentVersions.PHASE2_ANALYSIS_SCOPE_WITH_FUNDAMENTALS
                    hasAnnouncementTool -> AgentVersions.PHASE2_ANALYSIS_SCOPE_WITH_ANNOUNCEMENTS
                    else -> AgentVersions.PHASE1_ANALYSIS_SCOPE
                }
                val unavailable = buildList {
                    if (!hasHithinkFundamentalsTool) add("fundamentals")
                    if (!hasAnnouncementTool) add("announcements")
                    add("news")
                }
                val scopeText = when (scope) {
                    AgentVersions.PHASE2_ANALYSIS_SCOPE_FULL ->
                        "当前已接入日K技术面、公司公告排雷及同花顺估值/季报基本面数据，未接入实时新闻资讯。"
                    AgentVersions.PHASE2_ANALYSIS_SCOPE_WITH_FUNDAMENTALS ->
                        "当前已接入日K技术面及同花顺估值/季报基本面数据，未接入公司公告与实时新闻资讯。"
                    AgentVersions.PHASE2_ANALYSIS_SCOPE_WITH_ANNOUNCEMENTS ->
                        "当前已接入日K技术面与近30日公司公告排雷，未接入财务基本面与实时新闻资讯。"
                    else ->
                        "当前阶段为纯技术面分析(TECHNICAL_ONLY)，未接入基本面、公告与新闻源。"
                }
                val noteText = if (ctx.objectiveMarketToolsOnly) {
                    scopeText
                } else {
                    "${scopeText}空仓观望(WATCH)完全合法。"
                }
                val cfg = StrategyConfigPayload(
                    analysisScope = scope,
                    maxSingleStockPositionRatio = risk?.maxSingleStockRatio ?: 0.20,
                    maxTotalPositionRatio = risk?.maxTotalPositionRatio ?: 0.90,
                    minCashReserveRatio = risk?.minCashReserveRatio ?: 0.10,
                    unavailableSources = unavailable,
                    note = noteText
                )
                ToolExecutionContext.ToolOutcome(
                    payloadJson = ctx.json.encodeToString(cfg),
                    outputSummaryJson = """{"strategyVersion":"${cfg.strategyVersion}","scope":"${cfg.analysisScope}"}""",
                    status = ToolTraceStatus.SUCCESS,
                    dataSource = "Server Strategy Config"
                )
            }
        }
    }

    private fun resolvePortfolio(
        port: PaperPortfolioReadPort?,
        portfolioId: String?
    ): com.atride.asm.server.domain.PaperPortfolioRecord? {
        if (port == null) return null
        return if (!portfolioId.isNullOrBlank()) port.getPortfolioById(portfolioId) else port.getActivePortfolio()
    }

    // -------------------------------------------------------------------------
    // Tool 7: get_paper_position (当前模拟账户该标的持仓与 T+1 可卖数量，严格只读)
    // -------------------------------------------------------------------------

    @Serializable
    data class PaperPositionArgs(
        @property:LLMDescription("6位A股股票代码")
        val symbol: String
    )

    @Serializable
    data class PaperPositionPayload(
        val symbol: String,
        val held: Boolean,
        val quantity: Int = 0,
        val availableQuantity: Int = 0,
        val averageCost: Double = 0.0,
        val marketValue: Double = 0.0,
        val unrealizedPnl: Double = 0.0,
        val unrealizedPnlPct: Double = 0.0,
        val weightRatio: Double = 0.0,
        val activePendingOrders: List<String> = emptyList(),
        val note: String = ""
    )

    class GetPaperPositionTool(
        private val ctx: ToolExecutionContext,
        private val portfolioReadPort: PaperPortfolioReadPort?
    ) : SimpleTool<PaperPositionArgs>(
        argsType = typeToken<PaperPositionArgs>(),
        name = "get_paper_position",
        description = "只读查询模拟账户当前是否持有该股票、总持仓股数、T+1可卖数量、持仓均价、浮动盈亏以及当前未成交挂单。决定 BUY/HOLD/REDUCE/SELL/WATCH 或撤销旧挂单前可调用核实。"
    ) {
        override suspend fun execute(args: PaperPositionArgs): String {
            val inputSummary = """{"symbol":"${args.symbol.trim()}"}"""
            return ctx.executeTraced("get_paper_position", inputSummary) {
                validateSymbolMatchesTask(args.symbol, ctx.targetSymbol)?.let { err ->
                    return@executeTraced ToolExecutionContext.ToolOutcome(
                        payloadJson = """{"ok":false,"error":"INVALID_ARGS","message":"$err"}""",
                        outputSummaryJson = """{"error":"INVALID_ARGS"}""",
                        status = ToolTraceStatus.REJECTED,
                        errorCode = "INVALID_ARGS"
                    )
                }

                val pf = resolvePortfolio(portfolioReadPort, ctx.targetPortfolioId)
                val pos = if (pf != null && portfolioReadPort != null) {
                    portfolioReadPort.getPositionForSymbol(pf.id, ctx.targetSymbol)
                } else null
                val openOrders = if (pf != null && portfolioReadPort != null) {
                    portfolioReadPort.listActiveOrdersForSymbol(pf.id, ctx.targetSymbol)
                } else emptyList()
                val orderSummaries = openOrders.map { o ->
                    val limPart = o.limitPrice?.let { "限价¥${AShareTradingRules.formatPrice(it)} " } ?: ""
                    "${o.side.name} ${o.orderType.name} ${limPart}剩余${o.remainingQuantity}/${o.requestedQuantity}股 (生效${o.effectiveTradeDate}, 冻结¥${AShareTradingRules.formatPrice(o.frozenCashAmount)})"
                }
                val orderHint = if (orderSummaries.isNotEmpty()) {
                    "当前存在 ${orderSummaries.size} 笔未成交挂单：若你改口 WATCH/SELL 将自动撤销未成交买单并释放冻结资金，若改口 HOLD/BUY 将自动撤销未成交卖单。"
                } else {
                    ""
                }
                ctx.recordSourceUsed("paper-position-readonly")

                val payload = if (pos == null || pos.quantity <= 0) {
                    PaperPositionPayload(
                        symbol = ctx.targetSymbol,
                        held = false,
                        activePendingOrders = orderSummaries,
                        note = ("当前模拟账户未持有该股票；无持仓时不得对未持有仓位生成卖出动作。" + if (orderHint.isNotBlank()) " $orderHint" else "").trim()
                    )
                } else {
                    PaperPositionPayload(
                        symbol = pos.symbol,
                        held = true,
                        quantity = pos.quantity,
                        availableQuantity = pos.availableQuantity,
                        averageCost = pos.averageCost,
                        marketValue = pos.marketValue,
                        unrealizedPnl = pos.unrealizedPnl,
                        unrealizedPnlPct = pos.unrealizedPnlPct,
                        weightRatio = pos.weightRatio,
                        activePendingOrders = orderSummaries,
                        note = ("仅只读参考，具体成交和T+1风控由模拟交易引擎确定性执行。" + if (orderHint.isNotBlank()) " $orderHint" else "").trim()
                    )
                }
                ToolExecutionContext.ToolOutcome(
                    payloadJson = ctx.json.encodeToString(payload),
                    outputSummaryJson = """{"held":${payload.held},"qty":${payload.quantity},"avail":${payload.availableQuantity}}""",
                    status = ToolTraceStatus.SUCCESS,
                    dataSource = "Server PaperPortfolio SSOT (ReadOnly)"
                )
            }
        }
    }

    // -------------------------------------------------------------------------
    // Tool 8: get_portfolio_summary (模拟账户现金、总资产与风控配置，严格只读)
    // -------------------------------------------------------------------------

    @Serializable
    data class PortfolioSummaryPayload(
        val portfolioId: String = "",
        val mode: String = "AUTO_SIMULATION",
        val initialCash: Double = 50_000.0,
        val cashBalance: Double = 50_000.0,
        val frozenCash: Double = 0.0,
        val positionMarketValue: Double = 0.0,
        val totalAsset: Double = 50_000.0,
        val openPositionCount: Int = 0,
        val maxHoldingCount: Int = 50,
        val maxSingleStockRatio: Double = 1.0,
        val maxTotalPositionRatio: Double = 1.0,
        val minCashReserveRatio: Double = 0.0,
        val targetSymbol: String = "",
        val targetMinLotShares: Int = 100,
        val targetMinLotCostCny: Double? = null,
        val targetMinLotRatioPct: Double? = null,
        val maxCashAffordableShares: Int? = null,
        val portfolioHealthScore: Int? = null,
        val portfolioHealthStatus: String? = null,
        val portfolioHealthSummary: String? = null,
        val priorityHealthAlerts: List<String> = emptyList(),
        val warningSymbols: List<String> = emptyList(),
        val note: String = "1x 虚拟现金账户（严禁杠杆与透支）；仓位大小与股数完全由你自主决定，只需满足可用现金与最小申报手数。"
    )

    class GetPortfolioSummaryTool(
        private val ctx: ToolExecutionContext,
        private val portfolioReadPort: PaperPortfolioReadPort?
    ) : SimpleTool<EmptyArgs>(
        argsType = typeToken<EmptyArgs>(),
        name = "get_portfolio_summary",
        description = "只读查询当前模拟账户的可用现金、冻结资金、持仓市值、总资产、目标股票最小1手所需金额及最大可买股数。"
    ) {
        override suspend fun execute(args: EmptyArgs): String {
            return ctx.executeTraced("get_portfolio_summary", "{}") {
                val pf = resolvePortfolio(portfolioReadPort, ctx.targetPortfolioId)
                ctx.recordSourceUsed("paper-portfolio-readonly")
                val board = AShareTradingRules.classifyBoard(ctx.targetSymbol)
                val obsPrice = ctx.observedMarketSnapshot?.let { it.liveIntradayPrice ?: it.close }?.takeIf { it > 0.0 }
                val payload = if (pf == null || portfolioReadPort == null) {
                    PortfolioSummaryPayload(
                        targetSymbol = ctx.targetSymbol,
                        targetMinLotShares = board.minBuyUnit,
                        note = "尚未初始化模拟账户（默认虚拟本金 50,000 CNY）"
                    )
                } else {
                    val estPrice = obsPrice?.let { AShareTradingRules.round2(it * (1.0 + pf.feeConfig.slippageRate)) }
                    val minLotCost = estPrice?.let { px ->
                        val gross = AShareTradingRules.round2(board.minBuyUnit * px)
                        val fee = AShareTradingRules.calculateFees(com.atride.asm.server.domain.OrderSide.BUY, gross, pf.feeConfig).totalFees
                        AShareTradingRules.round2(gross + fee)
                    }
                    val minLotRatioPct = if (minLotCost != null && pf.totalAsset > 0.0) {
                        AShareTradingRules.round2(minLotCost / pf.totalAsset * 100.0)
                    } else null
                    val maxAffordable = estPrice?.let { px ->
                        val cashBudget = (pf.cashBalance - pf.totalAsset * pf.riskConfig.minCashReserveRatio).coerceAtLeast(0.0)
                        val singleCap = pf.totalAsset * pf.riskConfig.maxSingleStockRatio
                        val effectiveBudget = minOf(cashBudget, singleCap, pf.totalAsset * pf.riskConfig.maxSingleOrderRatio)
                        AShareTradingRules.computeMaxAffordableBuyShares(effectiveBudget, px, ctx.targetSymbol, pf.feeConfig)
                    }
                    val dynamicNote = if (minLotCost != null && minLotRatioPct != null) {
                        "标的 ${ctx.targetSymbol} 最小买 1 手（${board.minBuyUnit} 股）约需 ¥${AShareTradingRules.formatPrice(minLotCost)}（占总资产 ${minLotRatioPct}%），按当前可用现金最多可买 ${maxAffordable ?: 0} 股；请自主决定合理股数（requestedShares）或仓位比例（suggestedMaxPositionRatio >= ${AShareTradingRules.round2(minLotRatioPct / 100.0)}）。"
                    } else {
                        "1x 虚拟现金账户（严禁杠杆与透支）；仓位大小与股数完全由你自主决定。"
                    }
                    val health = if (ctx.objectiveMarketToolsOnly) null else portfolioReadPort.getPortfolioHealth(pf.id)
                    PortfolioSummaryPayload(
                        portfolioId = pf.id,
                        mode = pf.mode.name,
                        initialCash = pf.initialCash,
                        cashBalance = pf.cashBalance,
                        frozenCash = pf.frozenCash,
                        positionMarketValue = pf.positionMarketValue,
                        totalAsset = pf.totalAsset,
                        openPositionCount = portfolioReadPort.countActivePositions(pf.id),
                        maxHoldingCount = pf.riskConfig.maxHoldingCount,
                        maxSingleStockRatio = pf.riskConfig.maxSingleStockRatio,
                        maxTotalPositionRatio = pf.riskConfig.maxTotalPositionRatio,
                        minCashReserveRatio = pf.riskConfig.minCashReserveRatio,
                        targetSymbol = ctx.targetSymbol,
                        targetMinLotShares = board.minBuyUnit,
                        targetMinLotCostCny = minLotCost,
                        targetMinLotRatioPct = minLotRatioPct,
                        maxCashAffordableShares = maxAffordable,
                        portfolioHealthScore = health?.overallScore,
                        portfolioHealthStatus = health?.status?.name,
                        portfolioHealthSummary = health?.summary,
                        priorityHealthAlerts = health?.alerts?.take(3)?.map { "${it.title}：${it.detail}" }.orEmpty(),
                        warningSymbols = health?.positionHealths
                            ?.filter { it.status == com.atride.asm.server.domain.HealthStatusLevel.WARNING }
                            ?.map { it.symbol }
                            .orEmpty(),
                        note = dynamicNote
                    )
                }
                ToolExecutionContext.ToolOutcome(
                    payloadJson = ctx.json.encodeToString(payload),
                    outputSummaryJson = """{"totalAsset":${payload.totalAsset},"cash":${payload.cashBalance},"openPositions":${payload.openPositionCount}}""",
                    status = ToolTraceStatus.SUCCESS,
                    dataSource = "Server PaperPortfolio SSOT (ReadOnly)"
                )
            }
        }
    }

    // -------------------------------------------------------------------------
    // Tool 9: get_performance_feedback (历史真实盈亏、决策评估与策略假设反馈，严格只读)
    // -------------------------------------------------------------------------

    class GetPerformanceFeedbackTool(
        private val ctx: ToolExecutionContext,
        private val portfolioReadPort: PaperPortfolioReadPort?
    ) : SimpleTool<EmptyArgs>(
        argsType = typeToken<EmptyArgs>(),
        name = "get_performance_feedback",
        description = "只读查询当前模拟账户的历史真实累计收益、最大回撤、近期平仓盈亏、过往AI决策后续1/5/10/20日实际走势以及你此前提出的策略假设，用于自我复盘和迭代。"
    ) {
        override suspend fun execute(args: EmptyArgs): String {
            return ctx.executeTraced("get_performance_feedback", "{}") {
                val pf = resolvePortfolio(portfolioReadPort, ctx.targetPortfolioId)
                val fb = if (pf != null) portfolioReadPort?.getPerformanceFeedback(pf.id) else null
                ctx.recordSourceUsed("performance-feedback-readonly")
                if (fb == null) {
                    ToolExecutionContext.ToolOutcome(
                        payloadJson = """{"ok":true,"message":"当前账户尚无历史成交与复盘反馈，属于初始探索期。"}""",
                        outputSummaryJson = """{"trades":0,"hypotheses":0}""",
                        status = ToolTraceStatus.SUCCESS,
                        dataSource = "Server Analytics SSOT (ReadOnly)"
                    )
                } else {
                    ToolExecutionContext.ToolOutcome(
                        payloadJson = ctx.json.encodeToString(fb),
                        outputSummaryJson = """{"retPct":${fb.cumulativeReturnPct},"ddPct":${fb.maxDrawdownPct},"trades":${fb.completedTradeCount},"hypotheses":${fb.activeHypotheses.size}}""",
                        status = ToolTraceStatus.SUCCESS,
                        dataSource = "Server Analytics SSOT (ReadOnly)"
                    )
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // Tool 10: get_announcements (近30日 A 股公告排雷与财报窗口摘要，严格只读 + 抗未来泄漏)
    // -------------------------------------------------------------------------

    @Serializable
    data class AnnouncementsArgs(
        @property:LLMDescription("6位A股股票代码，例如 600519")
        val symbol: String,
        @property:LLMDescription("回溯自然日天数，范围 7~60，默认 30")
        val lookbackDays: Int = 30
    )

    @Serializable
    private data class AnnouncementToolBriefItem(
        val publishDate: String,
        val riskLevel: String,
        val riskTag: String,
        val title: String
    )

    @Serializable
    private data class AnnouncementToolPayload(
        val ok: Boolean = true,
        val symbol: String,
        val asOfDate: String,
        val lookbackDays: Int,
        val highestRisk14d: String,
        val highestRiskTag14d: String? = null,
        val buyHardBlockedByFatalRisk: Boolean = false,
        val fatalAlerts14d: List<String> = emptyList(),
        val warningAlerts14d: List<String> = emptyList(),
        val positiveHighlights14d: List<String> = emptyList(),
        val earningsWindowLabel: String = "",
        val earningsWindowSummary: String = "",
        val recentAnnouncements: List<AnnouncementToolBriefItem> = emptyList(),
        val sourceUsed: String = ""
    )

    class GetAnnouncementsTool(
        private val ctx: ToolExecutionContext,
        private val announcementService: AnnouncementRadarService?
    ) : SimpleTool<AnnouncementsArgs>(
        argsType = typeToken<AnnouncementsArgs>(),
        name = "get_announcements",
        description = "获取指定A股截至决策日近30日的官方公告标题、风险分级（致命硬雷/负面关注/利好催化）及财报披露窗口提醒。建议在决定 BUY 或评估持仓风险前调用以排查立案调查、退市风险、大额减持与业绩预亏。"
    ) {
        override suspend fun execute(args: AnnouncementsArgs): String {
            val safeLookback = args.lookbackDays.coerceIn(7, 60)
            val inputSummary = """{"symbol":"${args.symbol.trim()}","lookbackDays":$safeLookback,"asOf":"${ctx.targetTradeDate}"}"""
            return ctx.executeTraced("get_announcements", inputSummary) {
                validateSymbolMatchesTask(args.symbol, ctx.targetSymbol)?.let { err ->
                    return@executeTraced ToolExecutionContext.ToolOutcome(
                        payloadJson = """{"ok":false,"error":"INVALID_ARGS","message":"$err"}""",
                        outputSummaryJson = """{"error":"INVALID_ARGS"}""",
                        status = ToolTraceStatus.REJECTED,
                        errorCode = "INVALID_ARGS"
                    )
                }
                val asOf = runCatching { LocalDate.parse(ctx.targetTradeDate) }.getOrNull()
                val digest = announcementService?.getDigest(
                    symbol = ctx.targetSymbol,
                    asOfDate = asOf,
                    lookbackDays = safeLookback
                )
                if (digest == null) {
                    return@executeTraced ToolExecutionContext.ToolOutcome(
                        payloadJson = """{"ok":false,"message":"公告数据源暂不可用或当前标的暂不支持公告查询，请诚实保持纯技术面视角"}""",
                        outputSummaryJson = """{"available":false}""",
                        status = ToolTraceStatus.SUCCESS,
                        dataSource = "AnnouncementRadar (Unavailable)"
                    )
                }

                ctx.recordObservedAnnouncements(digest)
                val payload = AnnouncementToolPayload(
                    symbol = digest.symbol,
                    asOfDate = digest.tradeDate,
                    lookbackDays = digest.lookbackDays,
                    highestRisk14d = digest.highestRisk14d.name,
                    highestRiskTag14d = digest.highestRiskTag14d,
                    buyHardBlockedByFatalRisk = digest.highestRisk14d == AnnouncementRiskLevel.FATAL,
                    fatalAlerts14d = digest.fatalAlerts14d,
                    warningAlerts14d = digest.warningAlerts14d,
                    positiveHighlights14d = digest.positiveHighlights14d,
                    earningsWindowLabel = digest.earningsWindow?.label.orEmpty(),
                    earningsWindowSummary = digest.earningsWindow?.summary.orEmpty(),
                    recentAnnouncements = digest.items.take(12).map { item ->
                        AnnouncementToolBriefItem(
                            publishDate = item.publishDate,
                            riskLevel = item.riskLevel.name,
                            riskTag = item.riskTag,
                            title = item.title
                        )
                    },
                    sourceUsed = digest.sourceUsed
                )
                ToolExecutionContext.ToolOutcome(
                    payloadJson = ctx.json.encodeToString(payload),
                    outputSummaryJson = """{"count":${digest.items.size},"risk14d":"${digest.highestRisk14d.name}","fatals":${digest.fatalAlerts14d.size},"warnings":${digest.warningAlerts14d.size}}""",
                    status = ToolTraceStatus.SUCCESS,
                    dataAsOf = "${digest.tradeDate} 23:59:59+08:00",
                    dataSource = digest.sourceUsed.ifBlank { "巨潮资讯/东方财富公告" }
                )
            }
        }
    }

    // -------------------------------------------------------------------------
    // Tool 11 (可选增强): get_hithink_fundamentals（仅配置同花顺 API Key 后注册）
    // -------------------------------------------------------------------------

    @Serializable
    data class HithinkFundamentalsArgs(
        @property:LLMDescription("6位A股股票代码，例如 600519")
        val symbol: String
    )

    class GetHithinkFundamentalsTool(
        private val ctx: ToolExecutionContext,
        private val hithinkService: HithinkEnrichmentService
    ) : SimpleTool<HithinkFundamentalsArgs>(
        argsType = typeToken<HithinkFundamentalsArgs>(),
        name = "get_hithink_fundamentals",
        description = "通过同花顺金融数据 API 获取目标 A 股的最新标准估值（PE_TTM/PB_MRQ/PS_TTM/PCF_TTM）、最新季报核心财务指标（ROE/净利润同比/营收同比/毛利率/资产负债率）、近期个股异动原因与官方公告列表。空值代表未披露，不补零。"
    ) {
        override suspend fun execute(args: HithinkFundamentalsArgs): String {
            val inputSummary = """{"symbol":"${args.symbol.trim()}"}"""
            return ctx.executeTraced("get_hithink_fundamentals", inputSummary) {
                validateSymbolMatchesTask(args.symbol, ctx.targetSymbol)?.let { err ->
                    return@executeTraced ToolExecutionContext.ToolOutcome(
                        payloadJson = """{"ok":false,"error":"INVALID_ARGS","message":"$err"}""",
                        outputSummaryJson = """{"error":"INVALID_ARGS"}""",
                        status = ToolTraceStatus.REJECTED,
                        errorCode = "INVALID_ARGS"
                    )
                }
                val asOf = runCatching { LocalDate.parse(ctx.targetTradeDate) }.getOrElse { LocalDate.now() }
                val data = hithinkService.getStockFundamentals(ctx.targetSymbol, asOfDate = asOf)
                if (data == null) {
                    return@executeTraced ToolExecutionContext.ToolOutcome(
                        payloadJson = """{"ok":false,"message":"同花顺基本面数据暂不可用或当日额度已耗尽"}""",
                        outputSummaryJson = """{"available":false}""",
                        status = ToolTraceStatus.SUCCESS,
                        dataSource = "同花顺金融数据 API (Unavailable)"
                    )
                }
                if (data.valuation != null || data.financial != null) {
                    ctx.recordObservedHithinkFundamentals()
                } else {
                    ctx.recordSourceUsed("hithink-financial-api")
                }
                val pe = data.valuation?.peTtm?.toString() ?: "null"
                val roe = (data.financial?.roeDeductPct ?: data.financial?.roeWeightedPct)?.toString() ?: "null"
                ToolExecutionContext.ToolOutcome(
                    payloadJson = ctx.json.encodeToString(data),
                    outputSummaryJson = """{"peTtm":$pe,"roe":$roe,"report":"${data.financial?.report.orEmpty()}","anomalies":${data.anomalies.size},"notices":${data.recentNotices.size}}""",
                    status = ToolTraceStatus.SUCCESS,
                    dataAsOf = ctx.targetTradeDate,
                    dataSource = "同花顺金融数据 API"
                )
            }
        }
    }
}
