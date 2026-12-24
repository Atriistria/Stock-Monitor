package com.atride.asm.server.analytics

import com.atride.asm.server.agent.PromptProfileRegistry
import com.atride.asm.server.domain.AShareTradingCalendar
import com.atride.asm.server.domain.DailyBar
import com.atride.asm.server.domain.DecisionAction
import com.atride.asm.server.domain.DecisionValidationStatus
import com.atride.asm.server.domain.ExperimentArmMetrics
import com.atride.asm.server.domain.ExperimentCohortReportResponse
import com.atride.asm.server.domain.ExperimentCohortSummary
import com.atride.asm.server.domain.ExperimentArmPortfolioRef
import com.atride.asm.server.domain.ExperimentArmType
import com.atride.asm.server.domain.ExperimentExecutionPolicy
import com.atride.asm.server.domain.FeeAndSlippageConfig
import com.atride.asm.server.domain.OrderCancelReason
import com.atride.asm.server.domain.OrderSide
import com.atride.asm.server.domain.OrderType
import com.atride.asm.server.domain.PaperFillRecord
import com.atride.asm.server.domain.PaperOrderRecord
import com.atride.asm.server.domain.PaperOrderStatus
import com.atride.asm.server.domain.PaperPortfolioRecord
import com.atride.asm.server.domain.PaperRiskConfig
import com.atride.asm.server.domain.PostFillExcursionStats
import com.atride.asm.server.domain.PromptProfileId
import com.atride.asm.server.domain.UnfilledOrderTouchSummary
import com.atride.asm.server.market.MarketDataGateway
import com.atride.asm.server.storage.AgentRepository
import com.atride.asm.server.storage.MarketBarCacheStore
import com.atride.asm.server.storage.PaperTradingRepository
import com.atride.asm.server.trading.AShareTradingRules
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.abs

/**
 * 16 项全链路实验评估服务（服务于在线并行影子实验组与离线固定池 A/B/C 回放）：
 * - 统一评估扣费后净收益、最大回撤、相对沪深300与纯现金双基准超额收益、执行转化与成交质量；
 * - 对未成交限价买单做严格时间窗口（不提前穿越创建时刻之前）的原始未复权（fqt=0）OHLC 触价审计；
 * - 计算 BUY 决策到成交时间差、撤单原因分布、成交后 MFE/MAE、费用占收益比例及 Thinking 档位分布。
 */
class ExperimentMetricsService(
    private val agentRepo: AgentRepository,
    private val paperRepo: PaperTradingRepository,
    private val marketGateway: MarketDataGateway,
    private val barCacheStore: MarketBarCacheStore? = null,
    private val clockProvider: () -> ZonedDateTime = { AShareTradingCalendar.nowShanghai() }
) {
    private val isoFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ssXXX")

    fun listCohortSummaries(activeOnly: Boolean = false): List<ExperimentCohortSummary> {
        val groupIds = paperRepo.listExperimentGroupIds(activeOnly = activeOnly)
        return groupIds.mapNotNull { groupId ->
            val members = paperRepo.listExperimentPortfolios(groupId = groupId, activeOnly = activeOnly)
            if (members.isEmpty()) return@mapNotNull null
            val first = members.first()
            val cleanedGroupName = first.name.replace(Regex("^\\[[^\\]]+]\\s*"), "").ifBlank { groupId }
            ExperimentCohortSummary(
                groupId = groupId,
                groupName = cleanedGroupName,
                basePromptProfileId = first.promptProfileId,
                createdAt = first.createdAt,
                initialCash = first.initialCash,
                riskConfig = first.riskConfig,
                feeConfig = first.feeConfig,
                arms = members.map { pf ->
                    val armType = pf.experimentConfig?.armType ?: ExperimentArmType.A_CLEAN
                    ExperimentArmPortfolioRef(
                        portfolioId = pf.id,
                        name = pf.name,
                        armType = armType,
                        executionPolicy = pf.experimentConfig?.executionPolicy ?: ExperimentExecutionPolicy.LEGACY_CLEAN,
                        maxBuyLimitDiscountPct = pf.experimentConfig?.maxBuyLimitDiscountPct
                    )
                }
            )
        }
    }

    suspend fun buildCohortReport(
        groupId: String,
        includePaused: Boolean = true,
        includeARawReference: Boolean = true,
        asOfDate: LocalDate? = null,
        scopeNoteOverride: String? = null
    ): ExperimentCohortReportResponse {
        val nowSh = clockProvider().withZoneSameInstant(AShareTradingCalendar.ZONE_SHANGHAI)
        val resolvedAsOf = asOfDate ?: nowSh.toLocalDate()
        val members = paperRepo.listExperimentPortfolios(groupId = groupId, activeOnly = !includePaused)
        require(members.isNotEmpty()) { "未找到实验组 $groupId 对应的影子实验账户" }

        val rawBarsCache = mutableMapOf<String, List<DailyBar>>()
        val hs300Bars = withTimeoutOrNull(8_000L) {
            runCatching { marketGateway.getBenchmarkBars(limit = 160) }.getOrDefault(emptyList())
        }.orEmpty()

        val armMetrics = members.map { pf ->
            buildArmMetricsInternal(
                portfolio = pf,
                asOfDate = resolvedAsOf,
                nowSh = nowSh,
                rawBarsCache = rawBarsCache,
                hs300Bars = hs300Bars
            )
        }

        val aRawRefs = if (includeARawReference) {
            paperRepo.listActivePortfolios(includeExperiments = false).map { prodPf ->
                buildArmMetricsInternal(
                    portfolio = prodPf,
                    asOfDate = resolvedAsOf,
                    nowSh = nowSh,
                    rawBarsCache = rawBarsCache,
                    hs300Bars = hs300Bars,
                    armCodeOverride = "A_RAW",
                    armLabelOverride = "A_RAW 生产对照(${prodPf.promptProfileId.displayName})"
                )
            }
        } else {
            emptyList()
        }

        val first = members.first()
        val groupName = first.name.replace(Regex("^\\[[^\\]]+]\\s*"), "").ifBlank { groupId }

        // 组级沪深300基准区间收益与最大回撤（优先取成员快照中首个与最末交易日对齐区间）
        val allSnapDates = members.flatMap { paperRepo.listDailySnapshots(it.id) }.map { it.tradeDate }.distinct().sorted()
        val (cohortHs300Ret, cohortHs300Dd) = computeBenchmarkStats(hs300Bars, allSnapDates.firstOrNull(), allSnapDates.lastOrNull())

        val cashArm = armMetrics.firstOrNull { it.armCode == ExperimentArmType.CASH_BENCHMARK.shortCode }

        return ExperimentCohortReportResponse(
            groupId = groupId,
            groupName = groupName,
            generatedAt = nowSh.format(isoFmt),
            scopeNote = scopeNoteOverride
                ?: "在线并行独立影子账户对照（同组共用同一 10 分钟全市场快照与组级随机种子，不混入现有生产策略与生产看板）。",
            riskConfig = first.riskConfig,
            feeConfig = first.feeConfig,
            hs300BenchmarkReturnPct = cohortHs300Ret ?: armMetrics.firstNotNullOfOrNull { it.hs300BenchmarkReturnPct },
            hs300BenchmarkMaxDrawdownPct = cohortHs300Dd,
            cashBenchmarkReturnPct = cashArm?.cumulativeReturnPct ?: 0.0,
            cashBenchmarkMaxDrawdownPct = cashArm?.maxDrawdownPct ?: 0.0,
            arms = armMetrics,
            aRawProductionReferences = aRawRefs
        )
    }

    suspend fun buildArmMetrics(
        portfolio: PaperPortfolioRecord,
        asOfDate: LocalDate? = null
    ): ExperimentArmMetrics {
        val nowSh = clockProvider().withZoneSameInstant(AShareTradingCalendar.ZONE_SHANGHAI)
        val resolvedAsOf = asOfDate ?: nowSh.toLocalDate()
        val hs300Bars = withTimeoutOrNull(8_000L) {
            runCatching { marketGateway.getBenchmarkBars(limit = 160) }.getOrDefault(emptyList())
        }.orEmpty()
        return buildArmMetricsInternal(
            portfolio = portfolio,
            asOfDate = resolvedAsOf,
            nowSh = nowSh,
            rawBarsCache = mutableMapOf(),
            hs300Bars = hs300Bars
        )
    }

    private suspend fun buildArmMetricsInternal(
        portfolio: PaperPortfolioRecord,
        asOfDate: LocalDate,
        nowSh: ZonedDateTime,
        rawBarsCache: MutableMap<String, List<DailyBar>>,
        hs300Bars: List<DailyBar>,
        armCodeOverride: String? = null,
        armLabelOverride: String? = null
    ): ExperimentArmMetrics {
        val resolvedProfile = PromptProfileRegistry.resolve(portfolio.promptProfileId, portfolio.customStrategyDirective)
        val expCfg = portfolio.experimentConfig
        val armCode = armCodeOverride ?: expCfg?.armType?.shortCode ?: "A_RAW"
        val armLabel = armLabelOverride ?: expCfg?.armType?.displayName ?: "生产策略(${portfolio.promptProfileId.displayName})"
        val execPolicyName = expCfg?.executionPolicy?.name ?: "LEGACY_PRODUCTION"

        val decisions = agentRepo.listDecisionsForPortfolio(portfolio.id, limit = 1000)
        val validDecisions = decisions.filter { it.validationStatus == DecisionValidationStatus.VALID }
        val decisionById = decisions.associateBy { it.id }

        val orders = paperRepo.listOrders(portfolio.id, limit = 1000)
        val orderById = orders.associateBy { it.id }
        val fills = paperRepo.listFills(portfolio.id, limit = 1000)
        val positions = paperRepo.listPositions(portfolio.id, includeZero = false)
        val snapshots = paperRepo.listDailySnapshots(portfolio.id)

        // 1. BUY 建议数量
        val validBuyDecisions = validDecisions.filter { it.action == DecisionAction.BUY }
        val validBuyCount = validBuyDecisions.size

        // 2. BUY 到订单转化率
        val buyOrders = orders.filter { it.side == OrderSide.BUY }
        val rejectedStatuses = setOf(
            PaperOrderStatus.REJECTED_RISK,
            PaperOrderStatus.REJECTED_DATA,
            PaperOrderStatus.REJECTED_EXECUTION
        )
        val rejectedBuyOrders = buyOrders.filter { it.status in rejectedStatuses }
        val approvedBuyOrders = buyOrders.filter { it.status !in rejectedStatuses }

        val buyToOrderConv = ratioPct(buyOrders.size, validBuyCount)
        val buyToApprovedRate = ratioPct(approvedBuyOrders.size, validBuyCount)

        // 3. 订单成交率
        val buyFilledFull = approvedBuyOrders.count { it.status == PaperOrderStatus.FILLED }
        val buyFilledPartial = approvedBuyOrders.count { it.filledQuantity > 0 && it.status != PaperOrderStatus.FILLED }
        val buyExpired = approvedBuyOrders.count { it.status == PaperOrderStatus.EXPIRED }
        val buyCancelled = approvedBuyOrders.count { it.status == PaperOrderStatus.CANCELLED }
        val buyPending = approvedBuyOrders.count {
            it.status == PaperOrderStatus.PENDING || it.status == PaperOrderStatus.PARTIALLY_FILLED
        }
        val approvedBuyFillRate = ratioPct(approvedBuyOrders.count { it.filledQuantity > 0 }, approvedBuyOrders.size)

        val approvedLimitBuys = approvedBuyOrders.filter { it.orderType == OrderType.LIMIT }
        val approvedMarketBuys = approvedBuyOrders.filter {
            it.orderType == OrderType.LIVE_INTRADAY || it.orderType == OrderType.NEXT_SESSION_OPEN
        }
        val approvedLimitFillRate = ratioPct(approvedLimitBuys.count { it.filledQuantity > 0 }, approvedLimitBuys.size)
        val approvedMarketFillRate = ratioPct(approvedMarketBuys.count { it.filledQuantity > 0 }, approvedMarketBuys.size)

        // 4. 平均限价偏离（区分 AI 原限价与护栏调整后的有效限价）
        val aiLimitDevs = buyOrders.mapNotNull { ord ->
            val aiLim = ord.aiRequestedLimitPrice ?: if (ord.orderType == OrderType.LIMIT) ord.limitPrice else null
            if (aiLim != null && aiLim > 0.0 && ord.referencePrice > 0.0) {
                (aiLim - ord.referencePrice) / ord.referencePrice * 100.0
            } else null
        }
        val effLimitDevs = buyOrders.filter { it.orderType == OrderType.LIMIT }.mapNotNull { ord ->
            val lim = ord.limitPrice
            if (lim != null && lim > 0.0 && ord.referencePrice > 0.0) {
                (lim - ord.referencePrice) / ord.referencePrice * 100.0
            } else null
        }
        val guardrailClampedCount = buyOrders.count { ord ->
            ord.aiRequestedLimitPrice != null &&
                ord.limitPrice != null &&
                abs(ord.limitPrice - ord.aiRequestedLimitPrice) > 1e-4
        }

        // 5. 平均持仓时间（已平仓 + 当前在持）
        val sellFills = fills.filter { it.side == OrderSide.SELL }
        val closedHoldingDays = sellFills.mapNotNull { it.holdingTradingDays?.toDouble() }
        val openHoldingDays = positions.mapNotNull { pos ->
            val openDateStr = pos.lastBuyTradeDate.ifBlank { pos.openedAt.take(10) }
            val openDate = runCatching { LocalDate.parse(openDateStr) }.getOrNull() ?: return@mapNotNull null
            countTradingDaysInclusive(openDate, asOfDate).toDouble()
        }

        // 6. 现金占比（当前 & 日均）
        val currentCashRatio = if (portfolio.totalAsset > 0.0) {
            AShareTradingRules.round2(((portfolio.cashBalance + portfolio.frozenCash) / portfolio.totalAsset * 100.0).coerceIn(0.0, 100.0))
        } else {
            100.0
        }
        val dailyCashRatios = snapshots.mapNotNull { s ->
            if (s.totalAsset > 0.0) {
                ((s.cashBalance + s.frozenCash) / s.totalAsset * 100.0).coerceIn(0.0, 100.0)
            } else null
        }

        // 7-9. 收益、最大回撤与双基准超额收益
        val netPnl = AShareTradingRules.round2(portfolio.totalAsset - portfolio.initialCash)
        val totalFees = AShareTradingRules.round2(portfolio.totalFeesPaid)
        val grossPnlBeforeFees = AShareTradingRules.round2(netPnl + totalFees)
        val cumReturnPct = if (portfolio.initialCash > 0.0) {
            AShareTradingRules.round2(netPnl / portfolio.initialCash * 100.0)
        } else 0.0
        val maxDdPct = PortfolioAnalyticsService.computeMaxDrawdownPct(
            buildList {
                add(portfolio.initialCash)
                addAll(snapshots.map { it.totalAsset })
            }
        )
        val hs300Ret = snapshots.lastOrNull { it.benchmarkReturnPct != null }?.benchmarkReturnPct
            ?: computeBenchmarkStats(hs300Bars, snapshots.firstOrNull()?.tradeDate, snapshots.lastOrNull()?.tradeDate).first
        val excessVsHs300 = hs300Ret?.let { AShareTradingRules.round2(cumReturnPct - it) }
        val excessVsCash = AShareTradingRules.round2(cumReturnPct)

        // 预加载所需标的的原始未复权 fqt=0 日线（服务于 10.未成交触价审计 与 13-14.成交后 MFE/MAE）
        val unfilledLimitBuys = approvedLimitBuys.filter { it.filledQuantity == 0 && it.limitPrice != null && it.limitPrice > 0.0 }
        val buyFills = fills.filter { it.side == OrderSide.BUY && it.fillPrice > 0.0 }
        val symbolsNeeded = (unfilledLimitBuys.map { it.symbol } + buyFills.map { it.symbol }).distinct()
        val closedDateStr = AShareTradingCalendar.latestClosedTradingDate(nowSh).toString()
        for (sym in symbolsNeeded) {
            if (sym in rawBarsCache) continue
            val bars = loadRawDailyBars(sym, closedDateStr, asOfDate.toString())
            rawBarsCache[sym] = bars
        }

        // 10. 未成交限价单后续价格触及情况
        val touchSummary = computeUnfilledTouchSummary(unfilledLimitBuys, rawBarsCache)

        // 11. BUY 决策与实际成交之间的时间差
        val lagHoursList = mutableListOf<Double>()
        val lagTradingDaysList = mutableListOf<Double>()
        for (fill in buyFills) {
            val dec = decisionById[fill.decisionId]
            val ord = orderById[fill.orderId]
            val startIso = dec?.generatedAt?.takeIf { it.isNotBlank() } ?: ord?.createdAt
            val startZdt = startIso?.let(::parseZdtOrNull)
            val endZdt = parseZdtOrNull(fill.filledAt)
            if (startZdt != null && endZdt != null) {
                val hrs = (Duration.between(startZdt, endZdt).toMinutes().coerceAtLeast(0L)) / 60.0
                lagHoursList += hrs
            }
            val startDateStr = dec?.decisionDate?.takeIf { it.isNotBlank() } ?: ord?.decisionDate
            val startDate = startDateStr?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            val fillDate = runCatching { LocalDate.parse(fill.tradeDate) }.getOrNull()
            if (startDate != null && fillDate != null) {
                lagTradingDaysList += countTradingDaysGap(startDate, fillDate).toDouble()
            }
        }

        // 12. 撤单原因分布
        val cancelDist = linkedMapOf<String, Int>()
        orders.filter { it.status == PaperOrderStatus.CANCELLED }.forEach { ord ->
            val key = inferCancelReason(ord).name
            cancelDist[key] = (cancelDist[key] ?: 0) + 1
        }

        // 13-14. 成交后 MFE / MAE
        val excursionStats = computePostFillExcursions(
            buyFills = buyFills,
            sellFills = sellFills,
            asOfDateStr = asOfDate.toString(),
            rawBarsCache = rawBarsCache
        )

        // 15. 费用占收益比例
        val feeToInitialCash = if (portfolio.initialCash > 0.0) {
            AShareTradingRules.round2(totalFees / portfolio.initialCash * 100.0)
        } else 0.0
        val feeToGrossProfit = if (grossPnlBeforeFees > 0.0) {
            AShareTradingRules.round2(totalFees / grossPnlBeforeFees * 100.0)
        } else null
        val feeToAbsNetPnl = if (abs(netPnl) > 1e-6) {
            AShareTradingRules.round2(totalFees / abs(netPnl) * 100.0)
        } else null

        // 16. 胜率、盈亏比与 Thinking 档位分布
        val winFills = sellFills.filter { it.realizedPnlDelta > 0.0 }
        val loseFills = sellFills.filter { it.realizedPnlDelta < 0.0 }
        val winRate = ratioPct(winFills.size, sellFills.size)
        val plRatio = if (winFills.isNotEmpty() && loseFills.isNotEmpty()) {
            val avgWin = winFills.map { it.realizedPnlDelta }.average()
            val avgLoss = abs(loseFills.map { it.realizedPnlDelta }.average())
            if (avgLoss > 1e-6) AShareTradingRules.round2(avgWin / avgLoss) else null
        } else null

        val thinkingBreakdown = linkedMapOf<String, Int>()
        validDecisions.forEach { d ->
            val mdl = d.resolvedModelId?.takeIf { it.isNotBlank() } ?: d.modelId.ifBlank { "unknown" }
            val tFlag = d.enableThinking?.toString() ?: "legacy"
            val effort = d.reasoningEffort ?: "none"
            val key = "$mdl|thinking=$tFlag|effort=$effort"
            thinkingBreakdown[key] = (thinkingBreakdown[key] ?: 0) + 1
        }

        return ExperimentArmMetrics(
            portfolioId = portfolio.id,
            portfolioName = portfolio.name,
            armCode = armCode,
            armLabel = armLabel,
            promptProfileId = portfolio.promptProfileId,
            promptVersion = resolvedProfile.promptVersion,
            executionPolicy = execPolicyName,
            maxBuyLimitDiscountPct = expCfg?.maxBuyLimitDiscountPct,
            validBuyDecisionCount = validBuyCount,
            totalValidDecisionCount = validDecisions.size,
            buyOrderCreatedCount = buyOrders.size,
            buyOrderApprovedCount = approvedBuyOrders.size,
            buyOrderRejectedRiskCount = rejectedBuyOrders.size,
            buyToOrderConversionRatePct = buyToOrderConv,
            buyToApprovedOrderRatePct = buyToApprovedRate,
            buyFilledFullCount = buyFilledFull,
            buyFilledPartialCount = buyFilledPartial,
            buyExpiredCount = buyExpired,
            buyCancelledCount = buyCancelled,
            buyPendingCount = buyPending,
            approvedBuyFillRatePct = approvedBuyFillRate,
            approvedLimitBuyCount = approvedLimitBuys.size,
            approvedLimitBuyFillRatePct = approvedLimitFillRate,
            approvedMarketBuyCount = approvedMarketBuys.size,
            approvedMarketBuyFillRatePct = approvedMarketFillRate,
            limitBuyOrderCount = aiLimitDevs.size,
            avgAiLimitDeviationPct = avgOrNull(aiLimitDevs),
            medianAiLimitDeviationPct = medianOrNull(aiLimitDevs),
            avgEffectiveLimitDeviationPct = avgOrNull(effLimitDevs),
            guardrailClampedOrderCount = guardrailClampedCount,
            closedTradeCount = sellFills.size,
            avgHoldingTradingDays = avgOrNull(closedHoldingDays),
            medianHoldingTradingDays = medianOrNull(closedHoldingDays),
            openPositionCount = positions.size,
            avgOpenHoldingTradingDays = avgOrNull(openHoldingDays),
            currentCashRatioPct = currentCashRatio,
            avgDailyCashRatioPct = avgOrNull(dailyCashRatios),
            snapshotDaysCount = snapshots.size,
            initialCash = portfolio.initialCash,
            endTotalAsset = portfolio.totalAsset,
            netPnlCny = netPnl,
            grossPnlBeforeFeesCny = grossPnlBeforeFees,
            cumulativeReturnPct = cumReturnPct,
            maxDrawdownPct = maxDdPct,
            hs300BenchmarkReturnPct = hs300Ret,
            excessReturnVsHs300Pct = excessVsHs300,
            cashBenchmarkReturnPct = 0.0,
            excessReturnVsCashPct = excessVsCash,
            unfilledOrderTouch = touchSummary,
            avgBuyDecisionToFillHours = avgOrNull(lagHoursList),
            medianBuyDecisionToFillHours = medianOrNull(lagHoursList),
            avgBuyDecisionToFillTradingDays = avgOrNull(lagTradingDaysList),
            cancelReasonDistribution = cancelDist,
            postFillExcursion = excursionStats,
            totalFeesCny = totalFees,
            feeToInitialCashPct = feeToInitialCash,
            feeToGrossProfitPct = feeToGrossProfit,
            feeToAbsNetPnlPct = feeToAbsNetPnl,
            winRatePct = winRate,
            profitLossRatio = plRatio,
            thinkingProfileBreakdown = thinkingBreakdown
        )
    }

    private suspend fun loadRawDailyBars(
        symbol: String,
        latestClosedDateStr: String,
        asOfDateStr: String
    ): List<DailyBar> {
        val targetDate = minOf(latestClosedDateStr, asOfDateStr)
        val cache = barCacheStore
        return withTimeoutOrNull(6_000L) {
            runCatching {
                if (cache != null) {
                    cache.getClosedDailyBars(
                        symbol = symbol,
                        targetClosedDate = targetDate,
                        limit = 120,
                        fqt = 0,
                        gateway = marketGateway
                    ).bars
                } else {
                    marketGateway.getDailyBars(symbol = symbol, limit = 120, fqt = 0)
                }
            }.getOrDefault(emptyList())
        }.orEmpty().sortedBy { it.date }
    }

    private fun computeUnfilledTouchSummary(
        unfilledOrders: List<PaperOrderRecord>,
        rawBarsCache: Map<String, List<DailyBar>>
    ): UnfilledOrderTouchSummary {
        var strictlyCrossed = 0
        var strictlyCrossedEarlyCancel = 0
        var exactTouchBlocked = 0
        var missedWithin1 = 0
        var missedOver1 = 0
        var crossedAfter5d = 0
        var noData = 0

        for (ord in unfilledOrders) {
            val lim = ord.limitPrice ?: continue
            val bars = rawBarsCache[ord.symbol].orEmpty()
            if (bars.isEmpty()) {
                noData++
                continue
            }
            val startDateStr = computeStrictWindowStartDate(ord)
            val windowBars = bars.filter { it.date >= startDateStr && it.date <= ord.expireDate }
            val postBars = bars.filter { it.date > ord.expireDate }.take(5)

            if (windowBars.isEmpty()) {
                noData++
            } else {
                val minLow = windowBars.minOf { it.low }
                when {
                    minLow < lim - 1e-6 -> {
                        strictlyCrossed++
                        val reasonCode = inferCancelReason(ord)
                        if (ord.status == PaperOrderStatus.CANCELLED &&
                            reasonCode == OrderCancelReason.SAME_INTENT_REDUNDANT_LEGACY
                        ) {
                            strictlyCrossedEarlyCancel++
                        }
                    }
                    abs(minLow - lim) <= 0.005 -> exactTouchBlocked++
                    (minLow - lim) / lim * 100.0 <= 1.0 -> missedWithin1++
                    else -> missedOver1++
                }
            }

            if (postBars.any { it.low < lim - 1e-6 }) {
                crossedAfter5d++
            }
        }

        return UnfilledOrderTouchSummary(
            totalUnfilledBuyOrders = unfilledOrders.size,
            strictlyCrossedInWindow = strictlyCrossed,
            strictlyCrossedDueToEarlyCancel = strictlyCrossedEarlyCancel,
            exactTouchBlockedInWindow = exactTouchBlocked,
            missedWithin1PctInWindow = missedWithin1,
            missedOver1PctInWindow = missedOver1,
            crossedAfterExpiry5d = crossedAfter5d,
            noMarketDataCount = noData
        )
    }

    private fun computeStrictWindowStartDate(ord: PaperOrderRecord): String {
        val createdZdt = parseZdtOrNull(ord.createdAt)
        val effDate = runCatching { LocalDate.parse(ord.effectiveTradeDate) }.getOrNull()
        if (createdZdt == null || effDate == null) return ord.effectiveTradeDate
        val createdSh = createdZdt.withZoneSameInstant(AShareTradingCalendar.ZONE_SHANGHAI)
        val createdDate = createdSh.toLocalDate()
        return if (effDate.isAfter(createdDate)) {
            effDate.toString()
        } else if (effDate == createdDate && !createdSh.toLocalTime().isAfter(LocalTime.of(9, 30))) {
            effDate.toString()
        } else {
            // 盘中创建的限价单：用日线低点审计时，为杜绝“将早盘创建前的低点误算为创建后触及”，从下一交易日起算
            AShareTradingCalendar.nextTradingDay(createdDate).toString()
        }
    }

    private fun computePostFillExcursions(
        buyFills: List<PaperFillRecord>,
        sellFills: List<PaperFillRecord>,
        asOfDateStr: String,
        rawBarsCache: Map<String, List<DailyBar>>
    ): PostFillExcursionStats {
        if (buyFills.isEmpty()) return PostFillExcursionStats()

        val sellsBySymbol = sellFills.groupBy { it.symbol }
            .mapValues { (_, list) -> list.sortedBy { it.tradeDate } }

        val holdMfe = mutableListOf<Double>()
        val holdMae = mutableListOf<Double>()
        val mfeByH = mutableMapOf(1 to mutableListOf<Double>(), 5 to mutableListOf<Double>(), 10 to mutableListOf<Double>(), 20 to mutableListOf<Double>())
        val maeByH = mutableMapOf(1 to mutableListOf<Double>(), 5 to mutableListOf<Double>(), 10 to mutableListOf<Double>(), 20 to mutableListOf<Double>())

        for (fill in buyFills) {
            val bars = rawBarsCache[fill.symbol].orEmpty()
            if (bars.isEmpty() || fill.fillPrice <= 0.0) continue

            val exitDate = sellsBySymbol[fill.symbol]
                ?.firstOrNull { it.tradeDate > fill.tradeDate }
                ?.tradeDate
                ?: asOfDateStr

            val futureBars = bars.filter { it.date > fill.tradeDate && it.date <= asOfDateStr }
            val holdBars = futureBars.filter { it.date <= exitDate }
                .ifEmpty { bars.filter { it.date == fill.tradeDate } }

            if (holdBars.isNotEmpty()) {
                val maxHigh = holdBars.maxOf { it.high }
                val minLow = holdBars.minOf { it.low }
                holdMfe += ((maxHigh - fill.fillPrice) / fill.fillPrice * 100.0).coerceAtLeast(0.0)
                holdMae += ((minLow - fill.fillPrice) / fill.fillPrice * 100.0).coerceAtMost(0.0)
            }

            for (h in listOf(1, 5, 10, 20)) {
                if (futureBars.size >= h) {
                    val sub = futureBars.take(h)
                    val maxHigh = sub.maxOf { it.high }
                    val minLow = sub.minOf { it.low }
                    mfeByH[h]!! += ((maxHigh - fill.fillPrice) / fill.fillPrice * 100.0).coerceAtLeast(0.0)
                    maeByH[h]!! += ((minLow - fill.fillPrice) / fill.fillPrice * 100.0).coerceAtMost(0.0)
                }
            }
        }

        return PostFillExcursionStats(
            sampleCount = holdMfe.size,
            holdingWindowAvgMfePct = avgOrNull(holdMfe),
            holdingWindowMedianMfePct = medianOrNull(holdMfe),
            holdingWindowAvgMaePct = avgOrNull(holdMae),
            holdingWindowMedianMaePct = medianOrNull(holdMae),
            mfe1dAvgPct = avgOrNull(mfeByH[1]!!),
            mae1dAvgPct = avgOrNull(maeByH[1]!!),
            mfe5dAvgPct = avgOrNull(mfeByH[5]!!),
            mae5dAvgPct = avgOrNull(maeByH[5]!!),
            mfe10dAvgPct = avgOrNull(mfeByH[10]!!),
            mae10dAvgPct = avgOrNull(maeByH[10]!!),
            mfe20dAvgPct = avgOrNull(mfeByH[20]!!),
            mae20dAvgPct = avgOrNull(maeByH[20]!!)
        )
    }

    private fun computeBenchmarkStats(
        hs300Bars: List<DailyBar>,
        startDate: String?,
        endDate: String?
    ): Pair<Double?, Double?> {
        if (hs300Bars.isEmpty() || startDate.isNullOrBlank() || endDate.isNullOrBlank()) return null to null
        val slice = hs300Bars.filter { it.date in startDate..endDate }
        if (slice.size < 2) return null to null
        val firstClose = slice.first().close
        val lastClose = slice.last().close
        if (firstClose <= 0.0) return null to null
        val ret = AShareTradingRules.round2((lastClose - firstClose) / firstClose * 100.0)
        val dd = PortfolioAnalyticsService.computeMaxDrawdownPct(slice.map { it.close })
        return ret to dd
    }

    private fun inferCancelReason(ord: PaperOrderRecord): OrderCancelReason {
        ord.cancelReasonCode?.let { return it }
        val r = ord.rejectReason.orEmpty()
        return when {
            r.contains("调整买入方案") -> OrderCancelReason.SAME_INTENT_REDUNDANT_LEGACY
            r.contains("转为 WATCH") || r.contains("转为 HOLD") -> OrderCancelReason.VIEW_FLIPPED_WATCH
            r.contains("转为 SELL") || r.contains("转为 REDUCE") -> OrderCancelReason.VIEW_FLIPPED_SELL_REDUCE
            r.contains("失效") || r.contains("公告") -> OrderCancelReason.CONDITION_INVALIDATED
            r.contains("替换") || r.contains("调整卖出方案") -> OrderCancelReason.EXPLICIT_PRICE_REPLACE
            r.contains("手动") -> OrderCancelReason.USER_MANUAL
            r.contains("重置") -> OrderCancelReason.PORTFOLIO_RESET
            else -> OrderCancelReason.OTHER
        }
    }

    private fun parseZdtOrNull(raw: String?): ZonedDateTime? {
        if (raw.isNullOrBlank()) return null
        return runCatching { ZonedDateTime.parse(raw, isoFmt) }
            .recoverCatching { ZonedDateTime.parse(raw) }
            .getOrNull()
    }

    private fun countTradingDaysGap(fromDate: LocalDate, toDate: LocalDate): Int {
        if (!toDate.isAfter(fromDate)) return 0
        var d = fromDate.plusDays(1)
        var count = 0
        while (!d.isAfter(toDate)) {
            if (AShareTradingCalendar.isTradingDay(d)) count++
            d = d.plusDays(1)
        }
        return count
    }

    private fun countTradingDaysInclusive(fromDate: LocalDate, toDate: LocalDate): Int {
        if (toDate.isBefore(fromDate)) return 0
        return countTradingDaysGap(fromDate, toDate) + 1
    }

    private fun ratioPct(numerator: Int, denominator: Int): Double? =
        if (denominator <= 0) null else AShareTradingRules.round2(numerator.toDouble() / denominator * 100.0)

    private fun avgOrNull(values: List<Double>): Double? =
        if (values.isEmpty()) null else AShareTradingRules.round2(values.average())

    private fun medianOrNull(values: List<Double>): Double? {
        if (values.isEmpty()) return null
        val sorted = values.sorted()
        val mid = sorted.size / 2
        val med = if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2.0
        return AShareTradingRules.round2(med)
    }
}
