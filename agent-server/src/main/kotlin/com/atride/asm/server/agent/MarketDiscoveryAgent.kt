package com.atride.asm.server.agent

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.serialization.typeToken
import com.atride.asm.server.config.ServerConfig
import com.atride.asm.server.domain.AShareTradingCalendar
import com.atride.asm.server.domain.AnnouncementRiskLevel
import com.atride.asm.server.domain.DefensiveStance
import com.atride.asm.server.domain.DiscoveredCandidateRecord
import com.atride.asm.server.domain.DiscoveryTraceRecord
import com.atride.asm.server.domain.PaperPortfolioRecord
import com.atride.asm.server.domain.PaperPositionRecord
import com.atride.asm.server.domain.TechnicalIndicatorCalculator
import com.atride.asm.server.market.AnnouncementRadarService
import com.atride.asm.server.market.MarketCandidateStock
import com.atride.asm.server.market.MarketDataGateway
import com.atride.asm.server.market.MarketScreenSort
import com.atride.asm.server.market.MarketUniverseScreener
import com.atride.asm.server.market.hithink.HithinkEnrichmentService
import com.atride.asm.server.trading.AShareTradingRules
import java.time.LocalDate
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.min

data class ProposedStrategyHypothesis(
    val observation: String,
    val hypothesis: String,
    val expectedValidationSignal: String
)

data class DiscoveryAgentResult(
    val stance: DefensiveStance,
    val marketRegimeSummary: String,
    val candidates: List<DiscoveredCandidateRecord>,
    val traces: List<DiscoveryTraceRecord>,
    val proposedHypothesis: ProposedStrategyHypothesis? = null
)

/**
 * Koog 1.4.0 全市场自主选股 Agent（MarketDiscoveryAgent）：
 * - 拥有 6 个只读市场、账户与历史绩效反馈工具（零资金/下单写权限）；
 * - 支持全市场活跃池（1500~3500 只）宽幅三桶探索（涨100 + 跌100 + 池外分层随机60）与多维条件筛查；
 * - 动态加载所属实验账户的 PromptProfile（自主探索型 / 保守防守型 / 结构化均衡型）；
 * - 确定性防幻觉校验：仅接受本次选股工具真实返回过的沪深 A 股代码。
 */
class MarketDiscoveryAgent(
    private val config: ServerConfig,
    private val marketGateway: MarketDataGateway,
    private val llmClientFactory: LlmClientFactory = DeepSeekKoogLLMClient.defaultFactory(),
    private val portfolioReadPort: PaperPortfolioReadPort? = null,
    private val regimeAndHealthService: com.atride.asm.server.analytics.MarketRegimeAndHealthService? = null,
    private val announcementService: AnnouncementRadarService? = null,
    private val hithinkService: HithinkEnrichmentService? = null
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    suspend fun discover(
        portfolio: PaperPortfolioRecord,
        openPositions: List<PaperPositionRecord>,
        tradeDate: String,
        maxCandidates: Int,
        override: LlmRuntimeOverride = LlmRuntimeOverride(),
        onTrace: ((DiscoveryTraceRecord) -> Unit)? = null
    ): DiscoveryAgentResult {
        val safeMaxCandidates = maxCandidates.coerceIn(1, 5)
        val effectiveApiKey = if (config.allowClientKeyOverride) {
            override.apiKey?.trim()?.takeIf { it.isNotBlank() } ?: config.deepSeekApiKey
        } else {
            config.deepSeekApiKey
        }
        val effectiveBaseUrl = if (config.allowClientKeyOverride) {
            override.baseUrl?.trim()?.takeIf { it.isNotBlank() } ?: config.deepSeekBaseUrl
        } else {
            config.deepSeekBaseUrl
        }
        val effectiveModel = override.modelId?.trim()?.takeIf { it.isNotBlank() } ?: config.deepSeekModel
        val effectiveThinking = override.enableThinking ?: config.deepSeekThinking
        val effectiveReasoningEffort = DeepSeekKoogLLMClient.normalizeReasoningEffort(
            override.reasoningEffort ?: config.deepSeekReasoningEffort
        )

        val totalAsset = portfolio.totalAsset.coerceAtLeast(portfolio.initialCash)
        val singleOrderBudget = computeEffectiveBuyBudget(portfolio, openPositions)
        val heldSymbols = openPositions.filter { it.quantity > 0 }.map { it.symbol }.toSet()
        val slotsRemaining = (portfolio.riskConfig.maxHoldingCount - heldSymbols.size).coerceAtLeast(0)

        val expCfg = portfolio.experimentConfig
        val disableSelfReview = expCfg?.disableSelfReviewInjection == true
        val objectiveMarketOnly = expCfg?.objectiveMarketToolsOnly == true

        val traces = CopyOnWriteArrayList<DiscoveryTraceRecord>()
        val seq = AtomicInteger(0)
        val observedPool = ConcurrentHashMap<String, MarketCandidateStock>()
        val portfolioSeed = if (!portfolio.experimentGroupId.isNullOrBlank()) {
            ("exp:${portfolio.experimentGroupId}|$tradeDate".hashCode().toLong() * 31L) +
                tradeDate.hashCode().toLong()
        } else {
            ("${portfolio.id}|$tradeDate|${portfolio.promptProfileId.name}".hashCode().toLong() * 31L) +
                tradeDate.hashCode().toLong()
        }
        var sessionUniverseCache: List<MarketCandidateStock>? = null

        suspend fun loadActiveUniverse(): List<MarketCandidateStock> {
            sessionUniverseCache?.let { return it }
            val fetched = marketGateway.fetchActiveAShareUniverse(minTurnoverYi = 0.5)
            sessionUniverseCache = fetched
            return fetched
        }

        suspend fun traced(
            toolName: String,
            inputSummary: String,
            timeoutMs: Long = config.toolTimeoutMs,
            block: suspend () -> Pair<String, String>
        ): String {
            val s = seq.incrementAndGet()
            val t0 = System.currentTimeMillis()
            if (s > MAX_DISCOVERY_TOOL_CALLS) {
                val msg = """{"ok":false,"error":"DISCOVERY_TOOL_LIMIT","message":"选股工具调用已达上限(${MAX_DISCOVERY_TOOL_CALLS}次)，请直接输出最终候选JSON"}"""
                val rec = DiscoveryTraceRecord(s, toolName, inputSummary, "TOOL_LIMIT", 0L, "REJECTED")
                traces += rec
                onTrace?.invoke(rec)
                return msg
            }
            return try {
                val (payload, summary) = withTimeout(timeoutMs) { block() }
                val rec = DiscoveryTraceRecord(
                    sequence = s,
                    toolName = toolName,
                    inputSummary = inputSummary.take(200),
                    outputSummary = summary.take(260),
                    durationMs = (System.currentTimeMillis() - t0).coerceAtLeast(0L),
                    status = "SUCCESS"
                )
                traces += rec
                onTrace?.invoke(rec)
                payload
            } catch (e: Exception) {
                val err = (e.message ?: e::class.simpleName ?: "error").take(140)
                val rec = DiscoveryTraceRecord(
                    sequence = s,
                    toolName = toolName,
                    inputSummary = inputSummary.take(200),
                    outputSummary = "FAILED: $err",
                    durationMs = (System.currentTimeMillis() - t0).coerceAtLeast(0L),
                    status = "FAILED"
                )
                traces += rec
                onTrace?.invoke(rec)
                """{"ok":false,"error":"TOOL_ERROR","message":"$err"}"""
            }
        }

        val registry = ToolRegistry {
            // Tool 1: get_portfolio_state
            tool(object : SimpleTool<EmptyNoteArgs>(
                argsType = typeToken<EmptyNoteArgs>(),
                name = "get_portfolio_state",
                description = if (objectiveMarketOnly) {
                    "查询当前模拟账户总资产、可用现金、冻结资金、已持仓股、剩余开仓名额以及单笔资金边界下买得起100股的最高股价上限（纯客观账户账本数据）。"
                } else {
                    "查询当前模拟账户总资产、可用现金、已持仓股、组合健康度体检（风险预警与超配提示）、剩余开仓名额以及单笔风控下买得起100股的最高股价上限。"
                }
            ) {
                override suspend fun execute(args: EmptyNoteArgs): String = traced("get_portfolio_state", "{}") {
                    val maxMainPrice = AShareTradingRules.round2((singleOrderBudget / 100.0) * 0.98).coerceAtLeast(0.0)
                    val maxStarPrice = AShareTradingRules.round2((singleOrderBudget / 200.0) * 0.98).coerceAtLeast(0.0)
                    val health = if (objectiveMarketOnly) null else portfolioReadPort?.getPortfolioHealth(portfolio.id)
                    val payloadObj = PortfolioStateToolPayload(
                        totalAsset = totalAsset,
                        cashBalance = portfolio.cashBalance,
                        frozenCash = portfolio.frozenCash,
                        openPositionCount = heldSymbols.size,
                        maxHoldingCount = portfolio.riskConfig.maxHoldingCount,
                        remainingSlots = slotsRemaining,
                        singleOrderBudgetCny = AShareTradingRules.round2(singleOrderBudget),
                        maxAffordableMainBoardPrice = maxMainPrice,
                        maxAffordableStarBoardPrice = maxStarPrice,
                        heldSymbols = heldSymbols.toList(),
                        portfolioHealthScore = health?.overallScore,
                        portfolioHealthStatus = health?.status?.name,
                        healthSummary = health?.summary,
                        priorityHealthAlerts = health?.alerts?.take(3)?.map { "${it.title}: ${it.detail}" }.orEmpty()
                    )
                    val healthTag = health?.let { ", 健康分${it.overallScore}(${it.statusLabel})" }.orEmpty()
                    json.encodeToString(payloadObj) to "可用预算¥${payloadObj.singleOrderBudgetCny}, 主板最高价¥$maxMainPrice, 剩余名额$slotsRemaining$healthTag"
                }
            })

            // Tool 2: get_market_regime
            tool(object : SimpleTool<EmptyNoteArgs>(
                argsType = typeToken<EmptyNoteArgs>(),
                name = "get_market_regime",
                description = if (objectiveMarketOnly) {
                    "获取沪深300/上证指数/创业板指三大指数截至决策日的客观行情数据（最新收盘价、当日涨跌幅、5日/20日涨跌幅、MA20/MA60位置关系与20日日波动率），不含策略性仓位建议。"
                } else {
                    "获取沪深300/上证指数/创业板指三大指数截至决策日的趋势评分、20日波动率、风格偏向、市场环境分档及建议总仓位上限。"
                }
            ) {
                override suspend fun execute(args: EmptyNoteArgs): String = traced("get_market_regime", """{"benchmark":"HS300+SH+CYB"}""") {
                    val snap = if (regimeAndHealthService != null) {
                        regimeAndHealthService.getMarketRegime(asOfDate = tradeDate)
                    } else {
                        val bars = marketGateway.getBenchmarkBars(limit = 90).filter { it.date <= tradeDate }
                        com.atride.asm.server.analytics.MarketRegimeEngine.evaluate(
                            barsBySecId = mapOf("1.000300" to bars),
                            asOfDate = tradeDate
                        )
                    }
                    val primary = snap.indices.firstOrNull { it.secId == "1.000300" } ?: snap.indices.firstOrNull()
                    if (primary == null) {
                        if (objectiveMarketOnly) {
                            """{"ok":false,"message":"三大指数基准行情暂不可用"}""" to "基准缺失"
                        } else {
                            """{"ok":false,"regime":"UNKNOWN","message":"三大指数基准数据暂不可用，请保守控制仓位"}""" to "基准缺失"
                        }
                    } else if (objectiveMarketOnly) {
                        val objPayload = ObjectiveMarketRegimePayload(
                            tradeDate = primary.tradeDate,
                            hs300Close = primary.close,
                            changeRatePct = primary.changeRatePct,
                            return5dPct = primary.return5dPct,
                            return20dPct = primary.return20dPct,
                            ma20 = primary.ma20,
                            ma60 = primary.ma60,
                            volatility20dPct = snap.volatility20dPct,
                            indices = snap.indices.map { idx ->
                                ObjectiveIndexMetric(
                                    secId = idx.secId,
                                    name = idx.name,
                                    tradeDate = idx.tradeDate,
                                    close = idx.close,
                                    changeRatePct = idx.changeRatePct,
                                    return5dPct = idx.return5dPct,
                                    return20dPct = idx.return20dPct,
                                    ma20 = idx.ma20,
                                    ma60 = idx.ma60,
                                    aboveMa20 = idx.aboveMa20,
                                    aboveMa60 = idx.aboveMa60,
                                    ma20AboveMa60 = idx.ma20AboveMa60
                                )
                            }
                        )
                        json.encodeToString(objPayload) to "客观指数快照：沪深300=${primary.close}(5日${primary.return5dPct ?: 0.0}%, 20日${primary.return20dPct ?: 0.0}%, 波动${snap.volatility20dPct ?: 0.0}%)"
                    } else {
                        val payloadObj = MarketRegimePayload(
                            tradeDate = primary.tradeDate,
                            hs300Close = primary.close,
                            changeRatePct = primary.changeRatePct,
                            return5dPct = primary.return5dPct,
                            return20dPct = primary.return20dPct,
                            ma20 = primary.ma20,
                            ma60 = primary.ma60,
                            regime = snap.regime.name,
                            regimeLabel = snap.regimeLabel,
                            trendScore = snap.trendScore,
                            volatility20dPct = snap.volatility20dPct,
                            suggestedMaxPositionPct = snap.suggestedMaxPositionPct,
                            styleBias = snap.styleBias,
                            actionGuidance = snap.actionGuidance
                        )
                        json.encodeToString(payloadObj) to "${snap.regimeLabel}(${snap.trendScore}分, 建议上限${snap.suggestedMaxPositionPct}%, 沪深300=${primary.close})"
                    }
                }
            })

            // Tool 3: get_top_sectors
            tool(object : SimpleTool<TopSectorsArgs>(
                argsType = typeToken<TopSectorsArgs>(),
                name = "get_top_sectors",
                description = "获取当日 A 股活跃领涨行业板块（涨跌幅、成交额、涨跌家数与领涨股），帮助把握市场主线方向。"
            ) {
                override suspend fun execute(args: TopSectorsArgs): String {
                    val lim = args.limit.coerceIn(5, 15)
                    return traced("get_top_sectors", """{"limit":$lim}""") {
                        val sectors = marketGateway.getTopSectors(lim)
                        if (sectors.isEmpty()) {
                            """{"ok":false,"sectors":[],"message":"板块数据暂不可用"}""" to "0个板块"
                        } else {
                            json.encodeToString(sectors) to "返回${sectors.size}个行业板块，领涨:${sectors.first().name}(${sectors.first().changeRatePct}%)"
                        }
                    }
                }
            })

            // Tool 4: explore_broad_market (全市场活跃池宽幅三桶探索：涨100 + 跌100 + 池外分层随机60)
            tool(object : SimpleTool<ExploreBroadMarketArgs>(
                argsType = typeToken<ExploreBroadMarketArgs>(),
                name = "explore_broad_market",
                description = "一键获取全市场活跃可买沪深A股池（约1500~3500只，自动剔除ST/退市/次新/封涨跌停/已持仓/买不起1手）的宽幅三桶截面：涨幅靠前N只（默认100）+ 跌幅靠前M只（默认100）+ 池外按大中小盘分层随机探索K只（默认60），返回紧凑表格，显著拓宽选股视野并降低扎堆。"
            ) {
                override suspend fun execute(args: ExploreBroadMarketArgs): String {
                    val gCount = args.gainersCount.coerceIn(0, 100)
                    val lCount = args.losersCount.coerceIn(0, 100)
                    val rCount = args.randomCount.coerceIn(0, 80)
                    val minTurn = args.minTurnoverYi.coerceIn(0.2, 20.0)
                    val inputSummary = """{"gainers":$gCount,"losers":$lCount,"random":$rCount,"minTurnoverYi":$minTurn}"""
                    val universeTimeout = maxOf(config.toolTimeoutMs, UNIVERSE_TOOL_TIMEOUT_MS)

                    return traced("explore_broad_market", inputSummary, timeoutMs = universeTimeout) {
                        val raw = loadActiveUniverse()
                        val investable = MarketUniverseScreener.filterInvestable(
                            raw = raw,
                            heldSymbols = heldSymbols,
                            singleOrderBudget = singleOrderBudget,
                            minCommissionCny = portfolio.feeConfig.minCommissionCny,
                            excludeLimitDown = true
                        )
                        val buckets = MarketUniverseScreener.buildBroadBuckets(
                            rawUniverseCount = raw.size,
                            investable = investable,
                            minTurnoverYi = minTurn,
                            gainersCount = gCount,
                            losersCount = lCount,
                            randomCount = rCount,
                            seed = portfolioSeed + seq.get() * 7919L
                        )

                        buckets.allCandidates.forEach { observedPool[it.symbol] = it }

                        val resp = BroadMarketToolResponse(
                            rawUniverseCount = buckets.rawUniverseCount,
                            investableCount = buckets.investableCount,
                            liquidPoolCount = buckets.liquidPoolCount,
                            effectiveMinTurnoverYi = buckets.effectiveMinTurnoverYi,
                            singleOrderBudgetCny = AShareTradingRules.round2(singleOrderBudget),
                            columns = MarketUniverseScreener.COMPACT_COLUMNS,
                            gainersCount = buckets.gainers.size,
                            losersCount = buckets.losers.size,
                            randomExploreCount = buckets.randomExplore.size,
                            gainers = buckets.gainers.map(MarketUniverseScreener::toCompactRow),
                            losers = buckets.losers.map(MarketUniverseScreener::toCompactRow),
                            randomExplore = buckets.randomExplore.map(MarketUniverseScreener::toCompactRow)
                        )
                        val summary = "全池${buckets.rawUniverseCount}只(可买${buckets.investableCount}) → 涨${buckets.gainers.size}+跌${buckets.losers.size}+池外随机${buckets.randomExplore.size}=${buckets.allCandidates.size}只"
                        json.encodeToString(resp) to summary
                    }
                }
            })

            // Tool 5: screen_a_share_market (全市场活跃池多维条件筛选 + 翻页 + 市值/PE/换手过滤)
            tool(object : SimpleTool<ScreenMarketArgs>(
                argsType = typeToken<ScreenMarketArgs>(),
                name = "screen_a_share_market",
                description = "对全市场活跃可买沪深A股池（1500~3500只，自动剔除ST/退市/次新/封涨跌停/已持仓/买不起1手）按条件筛选与翻页。可选 sortBy: TURNOVER(成交额)、MARKET_CAP(大市值)、VOLUME_RATIO(活跃放量)、CHANGE_PCT_DESC(涨幅)、CHANGE_PCT_ASC(回调跌幅)、TURNOVER_RATE(高换手)、PE_ASC(低估值PE)、RANDOM(分层随机)。支持市值区间、最高PE、最低换手率与翻页。"
            ) {
                override suspend fun execute(args: ScreenMarketArgs): String {
                    val sort = MarketScreenSort.entries.firstOrNull {
                        it.name.equals(args.sortBy.trim(), ignoreCase = true)
                    } ?: MarketScreenSort.TURNOVER
                    val lim = args.limit.coerceIn(5, 60)
                    val safePage = args.page.coerceAtLeast(1)
                    val minTurnover = args.minTurnoverYi.coerceIn(0.2, 50.0)
                    val maxChg = args.maxChangePct.coerceIn(-19.5, 20.0)
                    val minChg = args.minChangePct.coerceIn(-20.0, maxChg)
                    val inputSummary = buildString {
                        append("""{"sortBy":"${sort.name}","minTurn":$minTurnover,"chg":[$minChg,$maxChg]""")
                        if (args.minMarketCapYi > 0.0 || args.maxMarketCapYi > 0.0) {
                            append(""","cap":[${args.minMarketCapYi},${args.maxMarketCapYi}]""")
                        }
                        if (args.maxPe > 0.0) append(""","maxPe":${args.maxPe}""")
                        if (safePage > 1) append(""","page":$safePage""")
                        append(""","limit":$lim}""")
                    }
                    val universeTimeout = maxOf(config.toolTimeoutMs, UNIVERSE_TOOL_TIMEOUT_MS)

                    return traced("screen_a_share_market", inputSummary, timeoutMs = universeTimeout) {
                        val raw = loadActiveUniverse()
                        val investable = MarketUniverseScreener.filterInvestable(
                            raw = raw,
                            heldSymbols = heldSymbols,
                            singleOrderBudget = singleOrderBudget,
                            minCommissionCny = portfolio.feeConfig.minCommissionCny,
                            excludeLimitDown = true
                        )
                        val queryRes = MarketUniverseScreener.queryPool(
                            investable = investable,
                            params = MarketUniverseScreener.PoolQueryParams(
                                sortBy = sort,
                                maxPrice = args.maxPrice,
                                minTurnoverYi = minTurnover,
                                minChangePct = minChg,
                                maxChangePct = maxChg,
                                minMarketCapYi = args.minMarketCapYi,
                                maxMarketCapYi = args.maxMarketCapYi,
                                minTurnoverRatePct = args.minTurnoverRatePct,
                                maxPe = args.maxPe,
                                page = safePage,
                                limit = lim
                            ),
                            seed = portfolioSeed + safePage * 1009L + seq.get() * 37L
                        )

                        queryRes.candidates.forEach { observedPool[it.symbol] = it }

                        val resp = ScreenMarketToolResponse(
                            sortBy = sort.name,
                            universeSize = raw.size,
                            investableSize = investable.size,
                            totalMatched = queryRes.totalMatched,
                            page = queryRes.page,
                            singleOrderBudgetCny = AShareTradingRules.round2(singleOrderBudget),
                            returnedCount = queryRes.candidates.size,
                            columns = MarketUniverseScreener.COMPACT_COLUMNS,
                            rows = queryRes.candidates.map(MarketUniverseScreener::toCompactRow)
                        )
                        val summary = "全池${raw.size}只命中${queryRes.totalMatched}只 → 返回第${queryRes.page}页${queryRes.candidates.size}只(${sort.label})"
                        json.encodeToString(resp) to summary
                    }
                }
            })

            // Tool 5: get_performance_feedback
            tool(object : SimpleTool<EmptyNoteArgs>(
                argsType = typeToken<EmptyNoteArgs>(),
                name = "get_performance_feedback",
                description = "只读查询当前账户的历史真实累计收益、最大回撤、近期平仓盈亏、过往决策1/5/10/20日实际走势以及历史策略假设，用于自主复盘和迭代策略假设。"
            ) {
                override suspend fun execute(args: EmptyNoteArgs): String =
                    traced("get_performance_feedback", """{"portfolioId":"${portfolio.id}"}""") {
                        val rawFb = portfolioReadPort?.getPerformanceFeedback(portfolio.id)
                        val fb = if (rawFb != null && disableSelfReview) {
                            rawFb.copy(recentSelfReviews = emptyList())
                        } else {
                            rawFb
                        }
                        if (fb == null) {
                            """{"ok":true,"message":"当前账户尚无历史成交与复盘反馈，可自由提出首条策略假设并开始探索。"}""" to "初始探索期(0笔平仓)"
                        } else {
                            json.encodeToString(fb) to "累计${fb.cumulativeReturnPct}%, 回撤${fb.maxDrawdownPct}%, 平仓${fb.completedTradeCount}笔, 假设${fb.activeHypotheses.size}条"
                        }
                    }
            })

            // Tool 6 (可选增强): 仅配置同花顺 API Key 后注册，提供热榜/飙升榜/涨停连板与炸板情绪
            if (hithinkService?.isEnabled() == true) {
                tool(object : SimpleTool<EmptyNoteArgs>(
                    argsType = typeToken<EmptyNoteArgs>(),
                    name = "get_hithink_market_pulse",
                    description = "获取同花顺金融数据 API 的当日市场情绪脉冲：A股热股榜Top20、飙升榜Top15、涨停家数与高连板主线题材，以及炸板风险名单，帮助识别市场热点并避开炸板陷阱。"
                ) {
                    override suspend fun execute(args: EmptyNoteArgs): String =
                        traced("get_hithink_market_pulse", "{}") {
                            val pulse = hithinkService.getMarketPulse()
                            if (pulse == null) {
                                """{"ok":false,"message":"同花顺市场脉冲暂不可用"}""" to "脉冲暂不可用"
                            } else {
                                val compact = mapOf(
                                    "dataSource" to pulse.dataSource,
                                    "fetchedAt" to pulse.fetchedAt,
                                    "limitUpTotal" to pulse.limitUpTotal,
                                    "limitBreakCount" to pulse.limitBreakSymbols.size,
                                    "hotTop20" to pulse.hotStocks.take(20).map { "${it.rank}.${it.symbol}(${it.name},${it.rankTrend})" }.joinToString("; "),
                                    "skyrocketTop15" to pulse.skyrocketStocks.take(15).map { "${it.rank}.${it.symbol}(${it.name})" }.joinToString("; "),
                                    "limitUpLeaders" to pulse.limitUpTop.take(12).map { "${it.symbol}(${it.name},${it.continueDayCnt ?: 1}板,${it.reason.orEmpty().take(18)})" }.joinToString("; "),
                                    "limitBreakSample" to pulse.limitBreakSymbols.take(20).joinToString(",")
                                )
                                json.encodeToString(compact) to "热榜${pulse.hotStocks.size}只 · 涨停${pulse.limitUpTotal}只 · 炸板${pulse.limitBreakSymbols.size}只"
                            }
                        }
                })
            }
        }

        val resolvedProfile = PromptProfileRegistry.resolve(
            profileId = portfolio.promptProfileId,
            customDirective = portfolio.customStrategyDirective
        )

        val (llmClient, llModel) = llmClientFactory.create(
            apiKey = effectiveApiKey,
            baseUrl = effectiveBaseUrl,
            modelId = effectiveModel,
            enableThinking = effectiveThinking,
            reasoningEffort = effectiveReasoningEffort,
            dialect = override.dialect
        )
        val promptExecutor = PromptExecutor.builder().addClient(llmClient).build()
        val agent = AIAgent.builder()
            .promptExecutor(promptExecutor)
            .llmModel(llModel)
            .toolRegistry(registry)
            .systemPrompt(resolvedProfile.discoverySystemPrompt)
            // Koog singleRunStrategy 每轮工具调用消耗 2~3 个图节点步数（ExecuteTool + SendToolResult + Start/Finish），
            // 需给足图节点步数预算（30 步），实际工具调用上限仍由 MAX_DISCOVERY_TOOL_CALLS 严格硬控制。
            .maxIterations(30)
            .build()

        val latestReview = if (disableSelfReview) null else portfolioReadPort?.getLatestSelfReview(portfolio.id)
        val goal = buildString {
            appendLine("【AI 全市场自主研究与选股任务】")
            appendLine("- 实验账户：${portfolio.name} (${portfolio.id})")
            appendLine("- 策略版本：${resolvedProfile.displayName} (${resolvedProfile.promptVersion})")
            appendLine("- 决策交易日：$tradeDate")
            appendLine("- 本轮最多挑选新候选股数量：$safeMaxCandidates 只（缺乏把握或无剩余名额时可选 0 只）")
            appendLine("- 账户当前持仓数：${heldSymbols.size} / ${portfolio.riskConfig.maxHoldingCount}（剩余名额 $slotsRemaining）")
            val activeRules = if (disableSelfReview) {
                emptyList()
            } else {
                latestReview?.nextSessionRules?.filter { it.isNotBlank() }?.take(3).orEmpty()
            }
            if (activeRules.isNotEmpty()) {
                appendLine()
                appendLine("【你上一次复盘（${latestReview!!.tradeDate}）留给自己的交易纪律（软约束）】")
                activeRules.forEachIndexed { idx, rule ->
                    appendLine("${idx + 1}. $rule")
                }
                appendLine("（注：这是你此前为自己总结的纪律，原则上应遵守以保持操作连贯性；若今日市场事实充分表明某条规则不适用，允许自主偏离，但请在选股理由或策略假设中简要说明破例依据。）")
            }
            appendLine()
            appendLine("请自由调用可用只读工具（账户买力、历史盈亏反馈、大盘环境、行业板块、宽幅三桶全市场探索 `explore_broad_market`、多维全市场筛选 `screen_a_share_market`），")
            appendLine("由你自主决定本轮研究方法、是否选股以及挑选哪 0~$safeMaxCandidates 只标的进入深度研究；严禁编造未在本轮工具结果中出现过的股票代码；如有新观察，欢迎在 `strategyHypothesis` 中记录新的策略假设。最后只输出合法 JSON。")
        }

        val discoveryTimeoutMs = if (effectiveThinking) {
            when (effectiveReasoningEffort) {
                "max" -> 300_000L
                "high" -> 240_000L
                else -> 150_000L
            }
        } else {
            90_000L
        }

        try {
            val rawOut = withTimeout(discoveryTimeoutMs) { agent.run(goal) }
            val parsed = parseAndValidateDiscovery(
                rawOutput = rawOut,
                observedPool = observedPool,
                heldSymbols = heldSymbols,
                maxCandidates = safeMaxCandidates,
                traces = traces.toList()
            )
            return filterFatalAnnouncementCandidates(
                result = parsed,
                tradeDate = tradeDate,
                seq = seq,
                onTrace = onTrace
            )
        } finally {
            runCatching { agent.close() }
            runCatching { promptExecutor.close() }
            runCatching { llmClient.close() }
        }
    }

    private suspend fun filterFatalAnnouncementCandidates(
        result: DiscoveryAgentResult,
        tradeDate: String,
        seq: AtomicInteger,
        onTrace: ((DiscoveryTraceRecord) -> Unit)?
    ): DiscoveryAgentResult {
        val svc = announcementService ?: return result
        if (result.candidates.isEmpty()) return result

        val t0 = System.currentTimeMillis()
        val asOf = runCatching { LocalDate.parse(tradeDate) }.getOrNull()
        val digests = runCatching {
            svc.getDigestsBatch(
                symbols = result.candidates.map { it.symbol },
                asOfDate = asOf,
                perSymbolTimeoutMs = 2_000L
            )
        }.getOrDefault(emptyMap())
        if (digests.isEmpty()) return result

        val kept = mutableListOf<DiscoveredCandidateRecord>()
        val blocked = mutableListOf<String>()

        for (cand in result.candidates) {
            val digest = digests[cand.symbol]
            if (digest != null && digest.highestRisk14d == AnnouncementRiskLevel.FATAL) {
                val alert = digest.fatalAlerts14d.firstOrNull() ?: digest.highestRiskTag14d ?: "致命公告"
                blocked += "${cand.symbol}(${cand.stockName}:$alert)"
                continue
            }
            val warningSuffix = if (digest != null && digest.highestRisk14d == AnnouncementRiskLevel.WARNING) {
                "；公告关注:${digest.highestRiskTag14d ?: "负面公告"}"
            } else {
                ""
            }
            kept += cand.copy(riskNote = (cand.riskNote + warningSuffix).take(140))
        }

        val summary = if (blocked.isEmpty()) {
            "公告排雷核查 ${digests.size} 只候选股，均无近14日致命硬雷"
        } else {
            "公告硬雷拦截 ${blocked.size} 只：${blocked.joinToString("、")}"
        }
        val filterTrace = DiscoveryTraceRecord(
            sequence = seq.incrementAndGet(),
            toolName = "announcement_risk_filter",
            inputSummary = """{"symbols":${result.candidates.map { "\"${it.symbol}\"" }}}""",
            outputSummary = summary.take(260),
            durationMs = (System.currentTimeMillis() - t0).coerceAtLeast(0L),
            status = "SUCCESS"
        )
        onTrace?.invoke(filterTrace)

        return result.copy(
            candidates = kept,
            traces = result.traces + filterTrace
        )
    }

    internal fun parseAndValidateDiscovery(
        rawOutput: String,
        observedPool: Map<String, MarketCandidateStock>,
        heldSymbols: Set<String>,
        maxCandidates: Int,
        traces: List<DiscoveryTraceRecord>
    ): DiscoveryAgentResult {
        val cleaned = extractJsonObject(rawOutput)
        val obj = runCatching { json.parseToJsonElement(cleaned).jsonObject }.getOrNull()
            ?: return DiscoveryAgentResult(
                stance = DefensiveStance.DEFENSIVE_CASH,
                marketRegimeSummary = "选股模型输出未能解析为标准 JSON，本轮保守观望不新增候选。",
                candidates = emptyList(),
                traces = traces
            )

        val stanceStr = (obj["defensiveStance"] as? JsonPrimitive)?.content.orEmpty().uppercase()
        val stance = DefensiveStance.entries.firstOrNull { it.name == stanceStr }
            ?: DefensiveStance.SELECTIVE_CAUTIOUS
        val summary = (obj["marketRegimeSummary"] as? JsonPrimitive)?.content.orEmpty()
            .ifBlank { "已完成市场环境与活跃标的筛查。" }

        val rawCandidates = (obj["selectedCandidates"] as? JsonArray).orEmpty()
        val validated = mutableListOf<DiscoveredCandidateRecord>()
        val seen = mutableSetOf<String>()

        for (elem in rawCandidates) {
            if (validated.size >= maxCandidates) break
            val item = elem as? JsonObject ?: continue
            val sym = (item["symbol"] as? JsonPrimitive)?.content.orEmpty().trim()
            if (sym.isBlank() || sym in seen || sym in heldSymbols) continue
            // 确定性防幻觉校验：只允许本轮 screen_a_share_market 真实返回过的股票进入研究
            val realCand = observedPool[sym] ?: continue
            seen += sym
            validated += DiscoveredCandidateRecord(
                symbol = realCand.symbol,
                stockName = realCand.name,
                secId = realCand.secId,
                screenedPrice = realCand.price,
                industry = realCand.industry,
                reason = (item["reason"] as? JsonPrimitive)?.content.orEmpty().take(160)
                    .ifBlank { "通过流动性与稳健波动初筛" },
                riskNote = (item["riskNote"] as? JsonPrimitive)?.content.orEmpty().take(120)
                    .ifBlank { "待下一步 K 线与技术指标核实" }
            )
        }

        val hypObj = obj["strategyHypothesis"] as? JsonObject
        val proposedHyp = hypObj?.let { h ->
            val obs = (h["observation"] as? JsonPrimitive)?.content.orEmpty().trim()
            val hyp = (h["hypothesis"] as? JsonPrimitive)?.content.orEmpty().trim()
            val sig = (h["expectedValidationSignal"] as? JsonPrimitive)?.content.orEmpty().trim()
            if (hyp.isNotBlank()) {
                ProposedStrategyHypothesis(
                    observation = obs.take(260).ifBlank { summary.take(160) },
                    hypothesis = hyp.take(300),
                    expectedValidationSignal = sig.take(200)
                )
            } else null
        }

        return DiscoveryAgentResult(
            stance = if (validated.isEmpty() && stance == DefensiveStance.BALANCED_ACTIVE) {
                DefensiveStance.SELECTIVE_CAUTIOUS
            } else {
                stance
            },
            marketRegimeSummary = summary.take(260),
            candidates = validated,
            traces = traces,
            proposedHypothesis = proposedHyp
        )
    }

    private fun computeEffectiveBuyBudget(
        portfolio: PaperPortfolioRecord,
        openPositions: List<PaperPositionRecord>
    ): Double {
        val risk = portfolio.riskConfig
        val posVal = openPositions.filter { it.quantity > 0 }.sumOf { it.marketValue }
        val totalAsset = portfolio.cashBalance + portfolio.frozenCash + posVal
        val cashAfterReserve = portfolio.cashBalance - totalAsset * risk.minCashReserveRatio
        val totalPosRemain = totalAsset * risk.maxTotalPositionRatio - posVal
        val singleOrderCap = totalAsset * risk.maxSingleOrderRatio
        return min(min(cashAfterReserve, totalPosRemain), singleOrderCap).coerceAtLeast(0.0)
    }

    private fun extractJsonObject(raw: String): String {
        val trimmed = raw.trim()
        val fenced = Regex("```(?:json)?\\s*(\\{[\\s\\S]*?})\\s*```").find(trimmed)?.groupValues?.get(1)
        if (!fenced.isNullOrBlank()) return fenced.trim()
        val start = trimmed.indexOf('{')
        val end = trimmed.lastIndexOf('}')
        return if (start >= 0 && end > start) trimmed.substring(start, end + 1) else trimmed
    }

    @Serializable
    data class EmptyNoteArgs(
        @property:LLMDescription("可选备注，留空即可")
        val note: String = ""
    )

    @Serializable
    data class TopSectorsArgs(
        @property:LLMDescription("返回领涨行业板块数量，范围 5~15，默认 10")
        val limit: Int = 10
    )

    @Serializable
    data class ExploreBroadMarketArgs(
        @property:LLMDescription("涨幅靠前（非涨停）活跃股数量，范围 0~100，默认 100")
        val gainersCount: Int = 100,
        @property:LLMDescription("跌幅靠前（非跌停）活跃股数量，范围 0~100，默认 100")
        val losersCount: Int = 100,
        @property:LLMDescription("涨/跌榜之外按大中小盘分层随机探索的活跃股数量，范围 0~80，默认 60")
        val randomCount: Int = 60,
        @property:LLMDescription("最低当日成交额（亿元），默认 0.8 亿（早盘不足时自动放宽）")
        val minTurnoverYi: Double = 0.8
    )

    @Serializable
    data class ScreenMarketArgs(
        @property:LLMDescription("排序维度：MARKET_CAP(大市值)、TURNOVER(成交额)、VOLUME_RATIO(活跃放量)、CHANGE_PCT_DESC(涨幅)、CHANGE_PCT_ASC(回调跌幅)、TURNOVER_RATE(高换手)、PE_ASC(低PE估值)、RANDOM(分层随机)")
        val sortBy: String = "TURNOVER",
        @property:LLMDescription("最高股价过滤（0表示按账户买力自动控制）")
        val maxPrice: Double = 0.0,
        @property:LLMDescription("最低成交额（亿元），默认 1.0 亿避免僵尸股")
        val minTurnoverYi: Double = 1.0,
        @property:LLMDescription("最低当日涨跌幅(%)，默认 -19.5")
        val minChangePct: Double = -19.5,
        @property:LLMDescription("最高当日涨跌幅(%)，默认 19.5（由你自主决定筛选范围）")
        val maxChangePct: Double = 19.5,
        @property:LLMDescription("最低总市值（亿元，0表示不限；如 300 表示大盘，80 表示中大盘）")
        val minMarketCapYi: Double = 0.0,
        @property:LLMDescription("最高总市值（亿元，0表示不限；如 150 表示中小盘）")
        val maxMarketCapYi: Double = 0.0,
        @property:LLMDescription("最低换手率(%)，0表示不限")
        val minTurnoverRatePct: Double = 0.0,
        @property:LLMDescription("最高动态市盈率 PE（0表示不限，设置后自动剔除亏损负PE股）")
        val maxPe: Double = 0.0,
        @property:LLMDescription("翻页页码（从 1 开始），用于探索头部之外的标的")
        val page: Int = 1,
        @property:LLMDescription("返回候选股数量，范围 5~60，默认 30")
        val limit: Int = 30
    )

    @Serializable
    private data class PortfolioStateToolPayload(
        val totalAsset: Double,
        val cashBalance: Double,
        val frozenCash: Double,
        val openPositionCount: Int,
        val maxHoldingCount: Int,
        val remainingSlots: Int,
        val singleOrderBudgetCny: Double,
        val maxAffordableMainBoardPrice: Double,
        val maxAffordableStarBoardPrice: Double,
        val heldSymbols: List<String>,
        val portfolioHealthScore: Int? = null,
        val portfolioHealthStatus: String? = null,
        val healthSummary: String? = null,
        val priorityHealthAlerts: List<String> = emptyList()
    )

    @Serializable
    private data class MarketRegimePayload(
        val tradeDate: String,
        val hs300Close: Double,
        val changeRatePct: Double?,
        val return5dPct: Double?,
        val return20dPct: Double?,
        val ma20: Double?,
        val ma60: Double?,
        val regime: String,
        val regimeLabel: String = "",
        val trendScore: Int = 50,
        val volatility20dPct: Double? = null,
        val suggestedMaxPositionPct: Int = 50,
        val styleBias: String = "",
        val actionGuidance: String = ""
    )

    @Serializable
    private data class ObjectiveIndexMetric(
        val secId: String,
        val name: String,
        val tradeDate: String,
        val close: Double,
        val changeRatePct: Double? = null,
        val return5dPct: Double? = null,
        val return20dPct: Double? = null,
        val ma20: Double? = null,
        val ma60: Double? = null,
        val aboveMa20: Boolean? = null,
        val aboveMa60: Boolean? = null,
        val ma20AboveMa60: Boolean? = null
    )

    @Serializable
    private data class ObjectiveMarketRegimePayload(
        val tradeDate: String,
        val hs300Close: Double,
        val changeRatePct: Double?,
        val return5dPct: Double?,
        val return20dPct: Double?,
        val ma20: Double?,
        val ma60: Double?,
        val volatility20dPct: Double? = null,
        val indices: List<ObjectiveIndexMetric> = emptyList()
    )

    @Serializable
    private data class BroadMarketToolResponse(
        val rawUniverseCount: Int,
        val investableCount: Int,
        val liquidPoolCount: Int,
        val effectiveMinTurnoverYi: Double,
        val singleOrderBudgetCny: Double,
        val columns: String,
        val gainersCount: Int,
        val losersCount: Int,
        val randomExploreCount: Int,
        val gainers: List<String>,
        val losers: List<String>,
        val randomExplore: List<String>
    )

    @Serializable
    private data class ScreenMarketToolResponse(
        val sortBy: String,
        val universeSize: Int,
        val investableSize: Int,
        val totalMatched: Int,
        val page: Int,
        val singleOrderBudgetCny: Double,
        val returnedCount: Int,
        val columns: String,
        val rows: List<String>
    )

    companion object {
        private const val MAX_DISCOVERY_TOOL_CALLS = 10
        private const val UNIVERSE_TOOL_TIMEOUT_MS = 35_000L

        const val DISCOVERY_SYSTEM_PROMPT = """
你是“AI 股票研究与模拟投资系统”的全市场自主选股 Agent（MarketDiscoveryAgent）。
你的核心投资哲学是：**在尽可能减少亏损与控制回撤的前提下稳健争取盈利（防守优先，宁缺毋滥）**。

执行纪律：
1. 必须先调用 `get_portfolio_state` 和 `get_market_regime` 了解模拟账户可用现金、组合健康度预警、剩余持仓名额以及三大指数市场环境与建议仓位上限。
2. 如果剩余持仓名额为 0、可用买入预算不足、组合健康度处于 WARNING（存在超配/止损预警），或大盘处于明显弱势防守/极端避险（WEAK_DEFENSIVE / EXTREME_RISK_OFF）且缺乏低风险机会，请果断输出 `defensiveStance="DEFENSIVE_CASH"` 且 `selectedCandidates=[]`（空仓防守完全合法）。
3. 选股时调用 `screen_a_share_market`（可先看 `get_top_sectors`），优先筛选：
   - 流动性充足（成交额 ≥ 1.5 亿）、大中盘或行业核心标杆；
   - 避免单日暴涨追高（建议 maxChangePct ≤ 5%~6%）和高振幅投机妖股；
   - 严格只从 `screen_a_share_market` 本次实际返回的股票中挑选 0~5 只，严禁凭记忆编造任何未在工具结果里出现的股票代码！
4. 你只负责初筛候选池，最终买不买由下一阶段的深度研究 Agent 和风控引擎把关。
5. 最终停止工具调用时，只输出一个合法 JSON 对象：
{
  "defensiveStance": "DEFENSIVE_CASH | SELECTIVE_CAUTIOUS | BALANCED_ACTIVE",
  "marketRegimeSummary": "1~2句客观总结当前大盘与板块风险环境",
  "selectedCandidates": [
    {
      "symbol": "6位股票代码（必须来自本轮筛查结果）",
      "stockName": "股票名称",
      "reason": "入选初筛的稳健理由（结合流动性、涨幅位置、板块或市值）",
      "riskNote": "下一步深度研究需重点核查的风险点"
    }
  ]
}
"""
    }
}
