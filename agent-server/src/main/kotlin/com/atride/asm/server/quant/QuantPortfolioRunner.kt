package com.atride.asm.server.quant

import com.atride.asm.server.analytics.MarketRegimeAndHealthService
import com.atride.asm.server.domain.AShareTradingCalendar
import com.atride.asm.server.domain.AgentVersions
import com.atride.asm.server.domain.AnalysisRunRecord
import com.atride.asm.server.domain.AnalysisRunStatus
import com.atride.asm.server.domain.AnnouncementRiskLevel
import com.atride.asm.server.domain.AutonomousCycleRecord
import com.atride.asm.server.domain.AutonomousCycleStatus
import com.atride.asm.server.domain.ConfidenceLabel
import com.atride.asm.server.domain.DataQualityStatus
import com.atride.asm.server.domain.DataSufficiency
import com.atride.asm.server.domain.DecisionAction
import com.atride.asm.server.domain.DecisionEntryPlan
import com.atride.asm.server.domain.DecisionInputSnapshotRecord
import com.atride.asm.server.domain.DecisionValidationStatus
import com.atride.asm.server.domain.DiscoveredCandidateRecord
import com.atride.asm.server.domain.DiscoveryTraceRecord
import com.atride.asm.server.domain.EntryPlanType
import com.atride.asm.server.domain.MarketRegimeLevel
import com.atride.asm.server.domain.PaperOrderStatus
import com.atride.asm.server.domain.PaperPortfolioRecord
import com.atride.asm.server.domain.StockDecisionRecord
import com.atride.asm.server.domain.TechnicalIndicatorCalculator
import com.atride.asm.server.market.AnnouncementRadarService
import com.atride.asm.server.market.MarketDataGateway
import com.atride.asm.server.market.hithink.HithinkEnrichmentService
import com.atride.asm.server.storage.AgentRepository
import com.atride.asm.server.storage.MarketBarCacheStore
import com.atride.asm.server.storage.PaperTradingRepository
import com.atride.asm.server.trading.AShareTradingRules
import com.atride.asm.server.trading.PaperTradingEngine
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID

/**
 * 量化多因子模拟账户编排执行器（零 LLM Token 消耗，完整复用 H2 缓存、同花顺可选增强与 PaperTradingEngine 撮合）：
 * - 10:00 早盘仅巡检持仓硬止损/移动止盈/公告硬雷，不开新仓；
 * - 14:30 尾盘或手动运行：全市场预筛 48 只活跃股 -> H2 增量日 K 缓存 -> 同花顺批量估值/财报/情绪增强（可选）
 *   -> 纯数学横截面多因子打分 -> 公告硬雷过滤 -> 产出标准 StockDecisionRecord 交由 PaperTradingEngine 自动风控与撮合。
 */
class QuantPortfolioRunner(
    private val marketGateway: MarketDataGateway,
    private val barCacheStore: MarketBarCacheStore,
    private val agentRepo: AgentRepository,
    private val paperRepo: PaperTradingRepository,
    private val paperTradingEngine: PaperTradingEngine,
    private val regimeService: MarketRegimeAndHealthService,
    private val announcementService: AnnouncementRadarService? = null,
    private val hithinkService: HithinkEnrichmentService? = null,
    private val clockProvider: () -> ZonedDateTime = { AShareTradingCalendar.nowShanghai() }
) {
    private val isoFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ssXXX")
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }
    private val barFetchSemaphore = Semaphore(4)

    private fun nowSh(): ZonedDateTime = clockProvider().withZoneSameInstant(AShareTradingCalendar.ZONE_SHANGHAI)
    private fun nowIso(): String = nowSh().format(isoFmt)

    suspend fun runCycle(
        initialCycle: AutonomousCycleRecord,
        portfolio: PaperPortfolioRecord,
        holdingsOnly: Boolean
    ) {
        val traces = mutableListOf<DiscoveryTraceRecord>()
        var seq = 0
        fun trace(tool: String, input: String, output: String, durationMs: Long = 0L, status: String = "SUCCESS") {
            traces += DiscoveryTraceRecord(++seq, tool, input.take(180), output.take(240), durationMs, status)
        }

        try {
            val now = nowSh()
            val todayDate = now.toLocalDate()
            val closedDateStr = initialCycle.tradeDate
            val openPositions = paperRepo.listPositions(portfolio.id, includeZero = false)
            val holdingSymbols = openPositions.map { it.symbol }
            val heldSet = holdingSymbols.toSet()

            // 1. 大盘环境状态机
            val tRegime = System.currentTimeMillis()
            val regimeSnap = runCatching { regimeService.getMarketRegime(asOfDate = closedDateStr) }.getOrNull()
            val regimeLevel = regimeSnap?.regime ?: MarketRegimeLevel.UNKNOWN
            val regimeBudget = QuantMultiFactorEngine.resolveRegimeBudget(regimeLevel)
            val regimeSummary = "【量化多因子 · ${portfolio.quantConfig.preset.displayName}】大盘${regimeLevel.uiLabel}" +
                "（趋势分 ${regimeSnap?.trendScore ?: 50}），目标仓位 ${(regimeBudget.targetTotalExposure * 100).toInt()}%（最多 ${regimeBudget.targetHoldingCount} 只）"
            trace("quant_market_regime", "asOf=$closedDateStr", regimeSummary, System.currentTimeMillis() - tRegime)

            // 2. 可选同花顺市场脉冲（热榜 + 炸板池）
            val hithinkActive = hithinkService?.isEnabled() == true
            val hithinkPulse = if (hithinkActive) {
                val t0 = System.currentTimeMillis()
                val p = runCatching { hithinkService?.getMarketPulse() }.getOrNull()
                if (p != null) {
                    trace(
                        "hithink_market_pulse",
                        "hot+skyrocket+limitPool",
                        "热榜${p.hotStocks.size}只 · 涨停${p.limitUpTotal}只 · 炸板过滤${p.limitBreakSymbols.size}只（同花顺金融数据 API）",
                        System.currentTimeMillis() - t0
                    )
                }
                p
            } else null

            val hotBySymbol = hithinkPulse?.hotStocks?.associateBy { it.symbol }.orEmpty()
            val limitBreakSymbols = hithinkPulse?.limitBreakSymbols.orEmpty()

            // 3. 候选股预筛（早盘风控或空头避险仅检查持仓，不拉新候选）
            val preselected = if (holdingsOnly || regimeBudget.targetHoldingCount <= 0) {
                emptyList()
            } else {
                val t0 = System.currentTimeMillis()
                val universe = marketGateway.fetchActiveAShareUniverse(minTurnoverYi = 0.8)
                val totalAsset = portfolio.totalAsset.coerceAtLeast(portfolio.initialCash)
                val perSlotRatio = minOf(
                    regimeBudget.singlePositionRatio,
                    regimeBudget.targetTotalExposure / regimeBudget.targetHoldingCount.coerceAtLeast(1)
                ).coerceIn(0.10, 0.30)
                val slotBudget = totalAsset * perSlotRatio
                val picked = QuantMultiFactorEngine.preselectCandidates(
                    universe = universe,
                    heldSymbols = heldSet,
                    singleSlotBudget = slotBudget,
                    minCommissionCny = portfolio.feeConfig.minCommissionCny,
                    limitBreakSymbols = limitBreakSymbols,
                    hotBySymbol = hotBySymbol,
                    maxPoolSize = 48
                )
                trace(
                    "quant_preselect_universe",
                    "universe=${universe.size}, slotBudget=¥${AShareTradingRules.round2(slotBudget)}",
                    "筛选 ${picked.size} 只高流动可买候选（过滤ST/涨跌停/炸板/超预算高价股）",
                    System.currentTimeMillis() - t0
                )
                picked
            }

            if (openPositions.isEmpty() && preselected.isEmpty()) {
                val emptyMsg = if (holdingsOnly) {
                    "量化早盘持仓风控：当前空仓，无需止损检查，等待 14:30 尾盘主力打分。"
                } else {
                    "量化多因子（${regimeLevel.uiLabel}）：当前无持仓且未新开仓，保持现金防守。"
                }
                paperRepo.saveAutonomousCycle(
                    initialCycle.copy(
                        status = AutonomousCycleStatus.COMPLETED,
                        defensiveStance = regimeBudget.stance,
                        marketRegimeSummary = regimeSummary,
                        holdingSymbolsChecked = holdingSymbols,
                        discoveryTraces = traces,
                        modelId = if (hithinkActive) QuantMultiFactorEngine.MODEL_ID_HITHINK else QuantMultiFactorEngine.MODEL_ID_BASE,
                        completedAt = nowIso(),
                        summaryMessage = emptyMsg
                    )
                )
                return
            }

            // 4. 批量拉取同花顺估值（仅 1 次 GET，覆盖全部持仓 + 48 只候选）
            val allSymbols = (holdingSymbols + preselected.map { it.symbol }).distinct()
            val valuationsBySymbol = if (hithinkActive && allSymbols.isNotEmpty()) {
                val t0 = System.currentTimeMillis()
                val vals = runCatching { hithinkService?.getValuationsBatch(allSymbols).orEmpty() }.getOrDefault(emptyMap())
                if (vals.isNotEmpty()) {
                    trace("hithink_valuations_batch", "count=${allSymbols.size}", "批量获取 ${vals.size} 只标准估值(PE_TTM/PB/PCF)", System.currentTimeMillis() - t0)
                }
                vals
            } else emptyMap()

            // 5. 并发拉取 H2 缓存日 K（fqt=1 用于因子计算；持仓额外读 fqt=0 + 实时报价用于止损/移动止盈）
            val tBars = System.currentTimeMillis()
            var cacheHits = 0
            val candidateBySymbol = preselected.associateBy { it.symbol }
            val positionBySymbol = openPositions.associateBy { it.symbol }

            val baseInputs = coroutineScope {
                allSymbols.map { sym ->
                    async {
                        barFetchSemaphore.withPermit {
                            val cand = candidateBySymbol[sym]
                            val pos = positionBySymbol[sym]
                            val secId = cand?.secId?.ifBlank { pos?.secId.orEmpty() } ?: pos?.secId.orEmpty()

                            val qfqStats = barCacheStore.getClosedDailyBars(
                                symbol = sym,
                                targetClosedDate = closedDateStr,
                                limit = 90,
                                fqt = 1,
                                secIdHint = secId,
                                gateway = marketGateway
                            )
                            if (qfqStats.cacheHit) synchronized(this@QuantPortfolioRunner) { cacheHits++ }

                            val rawBars = if (pos != null) {
                                barCacheStore.getClosedDailyBars(
                                    symbol = sym,
                                    targetClosedDate = closedDateStr,
                                    limit = 60,
                                    fqt = 0,
                                    secIdHint = secId,
                                    gateway = marketGateway
                                ).bars
                            } else emptyList()

                            val liveQuote = if (pos != null || cand == null) {
                                runCatching { marketGateway.getStockQuote(sym, secId) }.getOrNull()
                            } else null

                            val rawPrice = liveQuote?.currentPrice?.takeIf { it > 0.0 }
                                ?: cand?.price?.takeIf { it > 0.0 }
                                ?: pos?.marketPrice?.takeIf { it > 0.0 }
                                ?: rawBars.lastOrNull()?.close
                                ?: qfqStats.bars.lastOrNull()?.close
                                ?: 0.0

                            if (rawPrice <= 0.0 || qfqStats.bars.size < 25) return@withPermit null

                            QuantFactorInput(
                                symbol = sym,
                                stockName = cand?.name ?: pos?.stockName ?: liveQuote?.name ?: sym,
                                secId = secId.ifBlank { liveQuote?.secId.orEmpty() },
                                rawPrice = rawPrice,
                                changeRatePct = cand?.changeRatePct ?: 0.0,
                                turnoverYi = cand?.turnoverYi ?: (qfqStats.bars.lastOrNull()?.turnoverYi ?: 0.0),
                                turnoverRatePct = cand?.turnoverRatePct ?: qfqStats.bars.lastOrNull()?.turnoverRatePct,
                                peDynamic = cand?.peDynamic,
                                pb = cand?.pb,
                                marketCapYi = cand?.marketCapYi,
                                industry = cand?.industry.orEmpty(),
                                barsQfq = qfqStats.bars,
                                barsRaw = rawBars,
                                hithinkValuation = valuationsBySymbol[sym],
                                hithinkHotItem = hotBySymbol[sym],
                                isLimitBreakToday = sym in limitBreakSymbols
                            )
                        }
                    }
                }.awaitAll().filterNotNull()
            }
            trace(
                "quant_bar_cache_load",
                "symbols=${allSymbols.size}",
                "加载 ${baseInputs.size} 只 90日复权K线（H2本地命中 $cacheHits/${allSymbols.size}）",
                System.currentTimeMillis() - tBars
            )

            // 6. 首轮快评 -> 对持仓 + Top 15 候选补充同花顺季报（7天H2缓存）与巨潮公告排雷，再做终评
            val preliminary = QuantMultiFactorEngine.scoreCandidates(
                inputs = baseInputs,
                hithinkEnabled = hithinkActive,
                regime = regimeLevel
            )
            val finalistSymbols = (holdingSymbols + preliminary.take(15).map { it.input.symbol }).distinct().toSet()

            val financialsBySymbol = if (hithinkActive && finalistSymbols.isNotEmpty()) {
                val tFin = System.currentTimeMillis()
                val map = LinkedHashMap<String, com.atride.asm.server.market.hithink.HithinkFinancialSummary>()
                for (sym in finalistSymbols) {
                    val fin = runCatching { hithinkService?.getLatestFinancialSummary(sym, todayDate) }.getOrNull()
                    if (fin != null) map[sym] = fin
                }
                if (map.isNotEmpty()) {
                    trace("hithink_financials_top", "finalists=${finalistSymbols.size}", "获取 ${map.size} 只最新季报指标(ROE/增速/毛利/负债)", System.currentTimeMillis() - tFin)
                }
                map
            } else emptyMap()

            val annSvc = announcementService
            val announcementBySymbol = if (annSvc != null && finalistSymbols.isNotEmpty()) {
                val tAnn = System.currentTimeMillis()
                val digests = runCatching {
                    annSvc.getDigestsBatch(finalistSymbols.toList(), perSymbolTimeoutMs = 2_000L)
                }.getOrDefault(emptyMap())
                val fatalCnt = digests.values.count { it.highestRisk14d == AnnouncementRiskLevel.FATAL }
                trace("quant_announcement_radar", "checked=${digests.size}", "公告硬雷核查完成（命中致命硬雷 $fatalCnt 只）", System.currentTimeMillis() - tAnn)
                digests
            } else emptyMap()

            val enrichedInputs = baseInputs.map { item ->
                val fin = financialsBySymbol[item.symbol]
                val ann = announcementBySymbol[item.symbol]
                val riskLevel = ann?.highestRisk14d ?: AnnouncementRiskLevel.NEUTRAL
                val riskNote = ann?.fatalAlerts14d?.firstOrNull() ?: ann?.highestRiskTag14d
                item.copy(
                    hithinkFinancial = fin,
                    announcementRiskLevel = riskLevel,
                    announcementRiskNote = riskNote
                )
            }

            val finalScored = QuantMultiFactorEngine.scoreCandidates(
                inputs = enrichedInputs,
                hithinkEnabled = hithinkActive,
                regime = regimeLevel
            )
            val topPreview = finalScored.take(3).joinToString(" / ") { "${it.input.stockName}(${it.totalScore})" }
            trace("quant_multifactor_score", "pool=${finalScored.size}, enhanced=$hithinkActive", "终评完成 Top3: $topPreview")

            // 7. 生成调仓计划并逐只持久化 AnalysisRun + StockDecision + 自动风控撮合
            val plans = QuantMultiFactorEngine.buildCyclePlan(
                positions = openPositions,
                scoredPool = finalScored,
                regimeBudget = regimeBudget,
                quantConfig = portfolio.quantConfig,
                tradeDate = todayDate,
                holdingsOnly = holdingsOnly,
                totalAsset = portfolio.totalAsset.coerceAtLeast(portfolio.initialCash)
            )

            val activeModelId = if (hithinkActive && (valuationsBySymbol.isNotEmpty() || financialsBySymbol.isNotEmpty())) {
                QuantMultiFactorEngine.MODEL_ID_HITHINK
            } else {
                QuantMultiFactorEngine.MODEL_ID_BASE
            }

            val runIds = mutableListOf<String>()
            val candidateRecords = mutableListOf<DiscoveredCandidateRecord>()
            var ordersCreated = 0
            var ordersRejected = 0

            for (item in plans) {
                val (runId, decision) = persistQuantDecision(
                    portfolio = portfolio,
                    plan = item,
                    tradeDate = closedDateStr,
                    modelId = activeModelId,
                    triggerType = initialCycle.triggerType
                )
                runIds += runId

                val order = if (item.action == DecisionAction.BUY || item.action == DecisionAction.SELL) {
                    paperTradingEngine.onDecisionGeneratedAndAutoExecute(decision, portfolio.id)
                } else null

                if (order != null) {
                    when (order.status) {
                        PaperOrderStatus.PENDING, PaperOrderStatus.PARTIALLY_FILLED, PaperOrderStatus.FILLED -> ordersCreated++
                        PaperOrderStatus.REJECTED_RISK, PaperOrderStatus.REJECTED_DATA, PaperOrderStatus.REJECTED_EXECUTION -> ordersRejected++
                        else -> Unit
                    }
                }

                if (item.symbol !in heldSet || item.action == DecisionAction.SELL) {
                    candidateRecords += DiscoveredCandidateRecord(
                        symbol = item.symbol,
                        stockName = item.stockName,
                        secId = item.secId,
                        screenedPrice = item.referencePrice,
                        reason = item.summary,
                        riskNote = item.contradictingEvidence.firstOrNull().orEmpty(),
                        researchRunId = runId,
                        finalAction = item.action.name,
                        orderStatus = order?.status?.name,
                        orderNote = order?.rejectReason
                    )
                }
            }

            val buyCnt = plans.count { it.action == DecisionAction.BUY }
            val sellCnt = plans.count { it.action == DecisionAction.SELL }
            val holdCnt = plans.count { it.action == DecisionAction.HOLD }
            val modeTag = if (activeModelId == QuantMultiFactorEngine.MODEL_ID_HITHINK) "同花顺增强" else "基础量价"
            val summaryMsg = if (holdingsOnly) {
                "量化早盘风控（$modeTag · 0 Token）：巡检 ${openPositions.size} 只持仓 → 卖出 $sellCnt / 持有 $holdCnt，创建委托 $ordersCreated 笔。"
            } else {
                "量化多因子调仓（$modeTag · ${portfolio.quantConfig.preset.displayName} · 0 Token）：扫描 ${finalScored.size} 只 → 买入 $buyCnt / 卖出 $sellCnt / 持有 $holdCnt，委托 $ordersCreated 笔（拒绝 $ordersRejected）。"
            }

            paperRepo.saveAutonomousCycle(
                initialCycle.copy(
                    status = AutonomousCycleStatus.COMPLETED,
                    defensiveStance = regimeBudget.stance,
                    marketRegimeSummary = regimeSummary,
                    holdingSymbolsChecked = holdingSymbols,
                    candidates = candidateRecords,
                    discoveryTraces = traces,
                    researchRunIds = runIds,
                    ordersCreatedCount = ordersCreated,
                    ordersRejectedCount = ordersRejected,
                    modelId = activeModelId,
                    promptVersion = QuantMultiFactorEngine.PROMPT_VERSION,
                    strategyVersion = QuantMultiFactorEngine.STRATEGY_VERSION,
                    completedAt = nowIso(),
                    summaryMessage = summaryMsg
                )
            )
        } catch (e: Exception) {
            paperRepo.saveAutonomousCycle(
                initialCycle.copy(
                    status = AutonomousCycleStatus.FAILED,
                    discoveryTraces = traces,
                    completedAt = nowIso(),
                    errorMessage = e.message?.take(300) ?: e::class.simpleName,
                    summaryMessage = "量化多因子运行失败：${e.message?.take(160)}"
                )
            )
        }
    }

    /**
     * 固定股票池历史日期无未来泄漏回放（供 Arena 历史回放对照直接调用，仅读取 date <= tradeDate）。
     */
    suspend fun evaluatePoolForHistoricalReplay(
        portfolio: PaperPortfolioRecord,
        symbols: List<String>,
        tradeDate: LocalDate
    ): Int {
        val dateStr = tradeDate.toString()
        val positions = paperRepo.listPositions(portfolio.id, includeZero = false)
        val regimeSnap = runCatching { regimeService.getMarketRegime(asOfDate = dateStr) }.getOrNull()
        val regimeBudget = QuantMultiFactorEngine.resolveRegimeBudget(regimeSnap?.regime ?: MarketRegimeLevel.UNKNOWN)

        val inputs = symbols.mapNotNull { sym ->
            val qfqBars = barCacheStore.getClosedDailyBars(
                symbol = sym,
                targetClosedDate = dateStr,
                limit = 140,
                fqt = 1,
                gateway = marketGateway
            ).bars
            val rawBars = barCacheStore.getClosedDailyBars(
                symbol = sym,
                targetClosedDate = dateStr,
                limit = 140,
                fqt = 0,
                gateway = marketGateway
            ).bars
            val rawClose = rawBars.lastOrNull()?.close ?: qfqBars.lastOrNull()?.close ?: return@mapNotNull null
            if (qfqBars.size < 25) return@mapNotNull null
            QuantFactorInput(
                symbol = sym,
                stockName = sym,
                secId = "",
                rawPrice = rawClose,
                changeRatePct = qfqBars.lastOrNull()?.changeRatePct ?: 0.0,
                turnoverYi = qfqBars.lastOrNull()?.turnoverYi ?: 1.0,
                turnoverRatePct = qfqBars.lastOrNull()?.turnoverRatePct,
                peDynamic = null,
                pb = null,
                marketCapYi = null,
                barsQfq = qfqBars,
                barsRaw = rawBars
            )
        }
        val scored = QuantMultiFactorEngine.scoreCandidates(
            inputs = inputs,
            hithinkEnabled = false,
            regime = regimeBudget.regime
        )
        val plans = QuantMultiFactorEngine.buildCyclePlan(
            positions = positions,
            scoredPool = scored,
            regimeBudget = regimeBudget,
            quantConfig = portfolio.quantConfig,
            tradeDate = tradeDate,
            holdingsOnly = false,
            totalAsset = portfolio.totalAsset.coerceAtLeast(portfolio.initialCash)
        )
        var count = 0
        for (plan in plans) {
            val (_, decision) = persistQuantDecision(
                portfolio = portfolio,
                plan = plan,
                tradeDate = dateStr,
                modelId = QuantMultiFactorEngine.MODEL_ID_BASE,
                triggerType = com.atride.asm.server.domain.AnalysisTriggerType.USER_MANUAL
            )
            paperTradingEngine.onDecisionGenerated(decision, portfolio.id)
            count++
        }
        return count
    }

    private fun persistQuantDecision(
        portfolio: PaperPortfolioRecord,
        plan: QuantDecisionPlanItem,
        tradeDate: String,
        modelId: String,
        triggerType: com.atride.asm.server.domain.AnalysisTriggerType
    ): Pair<String, StockDecisionRecord> {
        val now = nowSh()
        val nowStr = now.format(isoFmt)
        val runId = "qrun_${plan.symbol}_${tradeDate}_${UUID.randomUUID().toString().take(6)}"
        val snapshotId = "qsnap_${plan.symbol}_${UUID.randomUUID().toString().take(8)}"
        val decisionId = "qdec_${plan.symbol}_${UUID.randomUUID().toString().take(8)}"

        val sources = buildList {
            add("market-universe")
            add("daily-bars-qfq-cache")
            if (announcementService != null) add("announcements-cninfo")
            if (plan.usedHithink) add("hithink-financial-api")
        }
        val missing = if (plan.usedHithink) {
            listOf("盘中逐笔资金流与机构研报")
        } else {
            listOf("财务基本面数据（可配置同花顺 API Key 增强）", "盘中逐笔资金流")
        }

        val run = AnalysisRunRecord(
            id = runId,
            symbol = plan.symbol,
            stockName = plan.stockName,
            tradeDate = tradeDate,
            portfolioId = portfolio.id,
            triggerType = triggerType,
            status = AnalysisRunStatus.COMPLETED,
            agentId = "quant-multifactor-engine-v1",
            modelId = modelId,
            promptVersion = QuantMultiFactorEngine.PROMPT_VERSION,
            toolSchemaVersion = "QUANT_SCHEMA_V1",
            strategyVersion = QuantMultiFactorEngine.STRATEGY_VERSION,
            startedAt = nowStr,
            completedAt = nowStr,
            durationMs = 1L,
            iterationCount = 1,
            toolCallCount = 0,
            inputTokens = 0,
            outputTokens = 0,
            totalTokens = 0,
            costEstimateCny = 0.0,
            costEstimateUsd = 0.0,
            resultDecisionId = decisionId,
            idempotencyKey = "quant:${portfolio.id}:${plan.symbol}:$tradeDate:${UUID.randomUUID().toString().take(6)}"
        )
        agentRepo.saveRun(run)

        val snapshot = DecisionInputSnapshotRecord(
            id = snapshotId,
            analysisRunId = runId,
            symbol = plan.symbol,
            tradeDate = tradeDate,
            dataAsOf = tradeDate,
            fetchedAt = nowStr,
            dataSourcesUsed = sources,
            unavailableSources = if (plan.usedHithink) listOf("capital-flow", "research-reports") else listOf("fundamentals", "news"),
            createdAt = nowStr
        )
        agentRepo.saveInputSnapshot(snapshot)

        val entryPlan = when (plan.action) {
            DecisionAction.BUY -> DecisionEntryPlan(
                type = EntryPlanType.NEXT_SESSION_OPEN,
                conditions = listOf("量化多因子排名前列触发建仓（目标仓位 ${(plan.suggestedPositionRatio * 100).toInt()}%）")
            )
            DecisionAction.SELL -> DecisionEntryPlan(
                type = EntryPlanType.NEXT_SESSION_OPEN,
                conditions = listOf(plan.exitReason?.uiLabel ?: "量化规则触发退出")
            )
            else -> DecisionEntryPlan(type = EntryPlanType.NONE)
        }

        val decision = StockDecisionRecord(
            id = decisionId,
            analysisRunId = runId,
            portfolioId = portfolio.id,
            symbol = plan.symbol,
            stockName = plan.stockName,
            decisionDate = tradeDate,
            generatedAt = nowStr,
            generatedEpochMs = now.toInstant().toEpochMilli(),
            dataAsOf = tradeDate,
            action = plan.action,
            summary = plan.summary,
            referencePrice = plan.referencePrice,
            horizonMinDays = portfolio.quantConfig.minHoldTradingDays,
            horizonMaxDays = 20,
            entryPlan = entryPlan,
            invalidationConditions = plan.invalidationConditions,
            riskFactors = plan.contradictingEvidence,
            suggestedMaxPositionRatio = plan.suggestedPositionRatio,
            supportingEvidence = plan.supportingEvidence,
            contradictingEvidence = plan.contradictingEvidence,
            dataSufficiency = if (plan.usedHithink) DataSufficiency.HIGH else DataSufficiency.MEDIUM,
            missingData = missing,
            limitations = listOf("确定性量化规则信号（0 Token），仅供模拟实验对照，不构成投资建议"),
            dataStatus = DataQualityStatus.NORMAL,
            confidenceLabel = when {
                (plan.totalScore ?: 0.0) >= 75.0 -> ConfidenceLabel.HIGH
                (plan.totalScore ?: 0.0) >= 58.0 -> ConfidenceLabel.MEDIUM
                else -> ConfidenceLabel.LOW
            },
            confidenceExplanation = "由横截面多因子百分位加权计算得出（非主观概率）",
            modelId = modelId,
            promptVersion = QuantMultiFactorEngine.PROMPT_VERSION,
            indicatorVersion = TechnicalIndicatorCalculator.INDICATOR_VERSION,
            toolSchemaVersion = "QUANT_SCHEMA_V1",
            strategyVersion = QuantMultiFactorEngine.STRATEGY_VERSION,
            tradingRuleVersion = AgentVersions.TRADING_RULE_VERSION,
            inputSnapshotId = snapshotId,
            rawOutputJson = json.encodeToString(mapOf("summary" to plan.summary, "score" to (plan.totalScore?.toString() ?: ""))),
            validationStatus = DecisionValidationStatus.VALID,
            triggerType = triggerType,
            dataSourcesUsed = sources,
            unavailableSources = if (plan.usedHithink) listOf("capital-flow") else listOf("fundamentals", "news"),
            analysisScope = if (plan.usedHithink) "QUANT_MULTIFACTOR_HITHINK" else "QUANT_MULTIFACTOR_TECHNICAL"
        )
        agentRepo.saveDecisionAsLatestForDate(decision)
        return runId to decision
    }
}
