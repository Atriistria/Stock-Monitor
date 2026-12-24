package com.atride.asm.server.analytics

import com.atride.asm.server.domain.AShareTradingCalendar
import com.atride.asm.server.domain.DataQualityStatus
import com.atride.asm.server.domain.DecisionAction
import com.atride.asm.server.domain.DecisionEvaluationRecord
import com.atride.asm.server.domain.DecisionEvaluationStatus
import com.atride.asm.server.domain.DecisionValidationStatus
import com.atride.asm.server.domain.OrderSide
import com.atride.asm.server.domain.PaperFillRecord
import com.atride.asm.server.domain.PaperPortfolioRecord
import com.atride.asm.server.domain.PaperPositionRecord
import com.atride.asm.server.domain.PortfolioDailySnapshotRecord
import com.atride.asm.server.domain.PortfolioPerformanceReview
import com.atride.asm.server.domain.RefreshValuationResponse
import com.atride.asm.server.domain.StockDecisionRecord
import com.atride.asm.server.domain.VersionPerformanceGroup
import com.atride.asm.server.market.MarketDataGateway
import com.atride.asm.server.storage.AgentRepository
import com.atride.asm.server.storage.MarketBarCacheStore
import com.atride.asm.server.storage.PaperTradingRepository
import com.atride.asm.server.trading.AShareTradingRules
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlin.math.abs

/**
 * 确定性模拟账户估值、每日净值快照、绩效统计与 1/5/10/20 交易日决策评估服务：
 * - 全部图表与收益数据来自真实模拟账户与东方财富真实日线，绝不伪造数据；
 * - 沪深 300 基准与账户快照严格同区间对齐，缺失时诚实标记「基准暂不可用」；
 * - 交易样本 < 20 笔时输出明确风险提示，绩效按 (modelId, promptVersion, strategyVersion) 分组隔离。
 */
class PortfolioAnalyticsService(
    private val agentRepo: AgentRepository,
    private val paperRepo: PaperTradingRepository,
    private val marketGateway: MarketDataGateway,
    private val barCacheStore: MarketBarCacheStore? = null,
    private val clockProvider: () -> ZonedDateTime = { AShareTradingCalendar.nowShanghai() }
) {
    private val isoFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ssXXX")
    private val horizons = listOf(1, 5, 10, 20)

    private fun nowIso(): String =
        clockProvider().withZoneSameInstant(AShareTradingCalendar.ZONE_SHANGHAI).format(isoFmt)

    private fun resolveDefaultValuationDate(nowSh: ZonedDateTime): LocalDate {
        val today = nowSh.toLocalDate()
        return if (AShareTradingCalendar.isTradingDay(today) &&
            !nowSh.toLocalTime().isBefore(AShareTradingCalendar.MARKET_OPEN_AM)
        ) {
            today
        } else {
            AShareTradingCalendar.latestClosedTradingDate(nowSh)
        }
    }

    suspend fun refreshValuationAndSnapshot(
        portfolioId: String,
        tradeDate: LocalDate? = null
    ): RefreshValuationResponse {
        val nowSh = clockProvider().withZoneSameInstant(AShareTradingCalendar.ZONE_SHANGHAI)
        val resolvedDate = tradeDate ?: resolveDefaultValuationDate(nowSh)
        val tradeDateStr = resolvedDate.toString()
        val now = nowSh.format(isoFmt)
        val isLiveIntradayMark = tradeDate == null &&
            resolvedDate == nowSh.toLocalDate() &&
            AShareTradingCalendar.isTradingDay(resolvedDate) &&
            !nowSh.toLocalTime().isBefore(AShareTradingCalendar.MARKET_OPEN_AM) &&
            nowSh.toLocalTime().isBefore(AShareTradingCalendar.POST_CLOSE_CONFIRM_TIME)

        val positions = paperRepo.listPositions(portfolioId, includeZero = false)
        val latestDecisions = agentRepo.listLatestDecisionsBySymbol()

        // 1. 事务外并发拉取各持仓最新原始未复权价格（盘中优先用实时现价，盘后/历史用 fqt=0 收盘价）与沪深 300 基准
        val priceMap = mutableMapOf<String, Pair<Double, String>>()
        val delayedNotes = mutableListOf<String>()
        var snapshotQuality = DataQualityStatus.NORMAL
        if (isLiveIntradayMark) {
            delayedNotes += "盘中实时估值（${AShareTradingCalendar.currentSession(nowSh).uiLabel}，15:05 收盘后将自动更新为收盘净值）"
        }

        val (positionResults, benchBars) = coroutineScope {
            val sem = Semaphore(6)
            val benchDeferred = async {
                withTimeoutOrNull(8_000L) {
                    runCatching { marketGateway.getBenchmarkBars(limit = 160) }
                        .getOrDefault(emptyList())
                        .filter { it.date <= tradeDateStr }
                }.orEmpty()
            }
            val posDeferreds = positions.map { pos ->
                async {
                    sem.withPermit {
                        if (isLiveIntradayMark) {
                            val liveQuote = withTimeoutOrNull(6_000L) {
                                runCatching { marketGateway.getStockQuote(pos.symbol, pos.secId) }.getOrNull()
                            }
                            if (liveQuote != null && liveQuote.currentPrice > 0.0) {
                                return@withPermit Triple(pos.symbol, liveQuote.currentPrice to tradeDateStr, null as String?)
                            }
                        }
                        val cacheStore = barCacheStore
                        val bars = withTimeoutOrNull(6_000L) {
                            runCatching {
                                if (!isLiveIntradayMark &&
                                    cacheStore != null &&
                                    AShareTradingCalendar.isDailyDataClosed(resolvedDate, nowSh)
                                ) {
                                    cacheStore.getClosedDailyBars(
                                        symbol = pos.symbol,
                                        targetClosedDate = tradeDateStr,
                                        limit = 10,
                                        fqt = 0,
                                        secIdHint = pos.secId,
                                        gateway = marketGateway
                                    ).bars
                                } else {
                                    marketGateway.getDailyBars(pos.symbol, limit = 10, fqt = 0, secIdHint = pos.secId)
                                }
                            }
                                .getOrDefault(emptyList())
                                .filter { it.date <= tradeDateStr }
                        }.orEmpty()
                        val latestBar = bars.lastOrNull()
                        if (latestBar != null && latestBar.close > 0.0) {
                            val note = if (latestBar.date < tradeDateStr) {
                                "${pos.symbol} 使用 ${latestBar.date} 收盘价（${tradeDateStr} 暂无数据）"
                            } else {
                                null
                            }
                            Triple(pos.symbol, latestBar.close to latestBar.date, note)
                        } else {
                            Triple(pos.symbol, null, "${pos.symbol} 缺失 ${tradeDateStr} 行情")
                        }
                    }
                }
            }
            posDeferreds.awaitAll() to benchDeferred.await()
        }

        for ((sym, pricePair, note) in positionResults) {
            if (pricePair != null) {
                priceMap[sym] = pricePair
                if (note != null) {
                    if (snapshotQuality == DataQualityStatus.NORMAL) snapshotQuality = DataQualityStatus.DELAYED
                    delayedNotes += note
                }
            } else {
                snapshotQuality = DataQualityStatus.MISSING
                if (note != null) delayedNotes += note
            }
        }

        val benchTodayClose = benchBars.lastOrNull { it.date == tradeDateStr }?.close
            ?: benchBars.lastOrNull()?.close

        // 2. 原子更新持仓市值与账户总资产
        val updatedPortfolio = paperRepo.runAtomicTransaction { tx ->
            val pf = tx.getPortfolio(portfolioId)
                ?: throw IllegalArgumentException("未找到模拟账户 $portfolioId")
            val currentPositions = tx.listPositions(portfolioId, includeZero = false)
            val revalued = currentPositions.map { pos ->
                val priceInfo = priceMap[pos.symbol]
                val latestDec = latestDecisions[pos.symbol]
                val newPrice = priceInfo?.first ?: pos.marketPrice
                val priceDate = priceInfo?.second ?: pos.lastPriceDate
                val priceQuality = when {
                    priceInfo == null -> DataQualityStatus.MISSING
                    priceInfo.second < tradeDateStr -> DataQualityStatus.DELAYED
                    else -> DataQualityStatus.NORMAL
                }
                val newMarketVal = AShareTradingRules.round2(pos.quantity * newPrice)
                val newUnrealized = AShareTradingRules.round2(newMarketVal - pos.totalCost)
                val newUnrealizedPct = if (pos.totalCost > 0.0) {
                    AShareTradingRules.round2(newUnrealized / pos.totalCost * 100.0)
                } else {
                    0.0
                }
                pos.copy(
                    marketPrice = newPrice,
                    marketValue = newMarketVal,
                    unrealizedPnl = newUnrealized,
                    unrealizedPnlPct = newUnrealizedPct,
                    priceDataStatus = priceQuality,
                    lastPriceDate = priceDate,
                    latestAiAction = latestDec?.action?.name ?: pos.latestAiAction,
                    latestAiDecisionDate = latestDec?.decisionDate ?: pos.latestAiDecisionDate,
                    updatedAt = now
                )
            }
            val totalPosVal = AShareTradingRules.round2(revalued.sumOf { it.marketValue })
            val totalUnrealized = AShareTradingRules.round2(revalued.sumOf { it.unrealizedPnl })
            val totalAsset = AShareTradingRules.round2(pf.cashBalance + pf.frozenCash + totalPosVal)

            for (pos in revalued) {
                val weight = if (totalAsset > 0.0) AShareTradingRules.round2(pos.marketValue / totalAsset * 10000.0) / 10000.0 else 0.0
                tx.savePosition(pos.copy(weightRatio = weight))
            }

            val nextPf = pf.copy(
                positionMarketValue = totalPosVal,
                unrealizedPnl = totalUnrealized,
                totalAsset = totalAsset,
                updatedAt = now
            )
            tx.savePortfolio(nextPf)
            nextPf
        }

        // 3. 计算并幂等保存当日 PortfolioDailySnapshot
        val history = paperRepo.listDailySnapshots(portfolioId)
        val priorSnapshots = history.filter { it.tradeDate < tradeDateStr }
        val prevSnapshot = priorSnapshots.lastOrNull()
        val prevAsset = prevSnapshot?.totalAsset ?: updatedPortfolio.initialCash
        val dailyPnl = AShareTradingRules.round2(updatedPortfolio.totalAsset - prevAsset)
        val dailyReturnPct = if (prevAsset > 0.0) AShareTradingRules.round2(dailyPnl / prevAsset * 100.0) else 0.0
        val cumulativePnl = AShareTradingRules.round2(updatedPortfolio.totalAsset - updatedPortfolio.initialCash)
        val cumulativeReturnPct = if (updatedPortfolio.initialCash > 0.0) {
            AShareTradingRules.round2(cumulativePnl / updatedPortfolio.initialCash * 100.0)
        } else {
            0.0
        }

        // 与首日快照严格同起点对齐沪深 300 基准收益
        val firstBenchBase = priorSnapshots.firstOrNull { it.benchmarkValue != null }?.benchmarkValue ?: benchTodayClose
        val benchReturnPct = if (benchTodayClose != null && firstBenchBase != null && firstBenchBase > 0.0) {
            AShareTradingRules.round2((benchTodayClose - firstBenchBase) / firstBenchBase * 100.0)
        } else {
            null
        }

        // 净值历史峰谷最大回撤（截至当日）
        val peakAsset = maxOf(
            updatedPortfolio.initialCash,
            priorSnapshots.maxOfOrNull { it.totalAsset } ?: updatedPortfolio.initialCash,
            updatedPortfolio.totalAsset
        )
        val drawdownPct = if (peakAsset > 0.0) {
            AShareTradingRules.round2(((updatedPortfolio.totalAsset - peakAsset) / peakAsset) * 100.0)
        } else {
            0.0
        }

        val snapshot = PortfolioDailySnapshotRecord(
            id = "snap_pf_${portfolioId.takeLast(6)}_$tradeDateStr",
            portfolioId = portfolioId,
            tradeDate = tradeDateStr,
            cashBalance = updatedPortfolio.cashBalance,
            frozenCash = updatedPortfolio.frozenCash,
            positionMarketValue = updatedPortfolio.positionMarketValue,
            totalAsset = updatedPortfolio.totalAsset,
            dailyPnl = dailyPnl,
            dailyReturnPct = dailyReturnPct,
            cumulativePnl = cumulativePnl,
            cumulativeReturnPct = cumulativeReturnPct,
            benchmarkValue = benchTodayClose,
            benchmarkReturnPct = benchReturnPct,
            drawdownPct = drawdownPct,
            dataStatus = snapshotQuality,
            dataStatusNote = delayedNotes.takeIf { it.isNotEmpty() }?.joinToString("；"),
            createdAt = now
        )
        paperRepo.saveDailySnapshot(snapshot)

        // 4. 同步更新 1/5/10/20 交易日决策表现评估（严格基于已收盘交易日）
        val evalAsOfDate = if (isLiveIntradayMark) {
            AShareTradingCalendar.latestClosedTradingDate(nowSh)
        } else {
            resolvedDate
        }
        val updatedEvals = refreshDecisionEvaluations(evalAsOfDate, portfolioId = portfolioId)

        return RefreshValuationResponse(
            portfolioId = portfolioId,
            tradeDate = tradeDateStr,
            snapshot = snapshot,
            updatedEvaluationsCount = updatedEvals
        )
    }

    /**
     * 评估近期已通过校验的 AI 决策在后续 1 / 5 / 10 / 20 个交易日的真实行情表现（严格仅使用决策日之后行情）。
     */
    suspend fun refreshDecisionEvaluations(
        asOfDate: LocalDate = AShareTradingCalendar.latestClosedTradingDate(clockProvider()),
        portfolioId: String? = null
    ): Int {
        val asOfStr = asOfDate.toString()
        val now = nowIso()
        val sourceDecisions = if (!portfolioId.isNullOrBlank()) {
            val pfOwned = agentRepo.listDecisionsForPortfolio(portfolioId, limit = 300)
            val isShadow = paperRepo.getPortfolio(portfolioId)?.isExperimentShadow == true
            if (isShadow) {
                pfOwned
            } else {
                // 非影子生产刷新时同时兼容历史/自选单股独立决策（portfolioId == null 且非实验影子），
                // 评估记录仍严格保留各自 dec.portfolioId，绝不串写到其他账户。
                val standaloneNullPf = agentRepo.listRecentDecisions(limit = 300)
                    .filter { it.portfolioId == null && it.experimentGroupId == null }
                (pfOwned + standaloneNullPf).distinctBy { it.id }
            }
        } else {
            agentRepo.listRecentDecisions(limit = 300)
        }
        val decisions = sourceDecisions
            .filter {
                it.validationStatus == DecisionValidationStatus.VALID &&
                    it.referencePrice > 0.0 &&
                    AShareTradingRules.isSupportedAShare(it.symbol)
            }

        if (decisions.isEmpty()) return 0

        // 预先读取已落库评估，跳过已完成 EVALUATED 以及尚未到期的标的，避免无谓的数十次串行拉取导致超时
        val existingEvals = paperRepo.listDecisionEvaluations(limit = 500)
            .associateBy { "${it.decisionId}|${it.horizonTradingDays}" }

        val bySymbol = decisions.groupBy { it.symbol }
        val symbolsNeedingBars = bySymbol.filter { (_, symbolDecisions) ->
            symbolDecisions.any { dec ->
                val parsedDecDate = runCatching { LocalDate.parse(dec.decisionDate) }.getOrNull() ?: return@any false
                if (dec.decisionDate >= asOfStr) return@any false
                horizons.any { h ->
                    val existing = existingEvals["${dec.id}|$h"]
                    if (existing?.evaluationStatus == DecisionEvaluationStatus.EVALUATED) return@any false
                    val targetDate = AShareTradingCalendar.addTradingDays(parsedDecDate, h).toString()
                    targetDate <= asOfStr
                }
            }
        }.keys

        val evalNow = clockProvider()
        val evalCacheStore = barCacheStore
        val barsBySymbol = coroutineScope {
            val sem = Semaphore(6)
            symbolsNeedingBars.map { sym ->
                async {
                    sem.withPermit {
                        val bars = withTimeoutOrNull(6_000L) {
                            runCatching {
                                if (evalCacheStore != null && AShareTradingCalendar.isDailyDataClosed(asOfDate, evalNow)) {
                                    evalCacheStore.getClosedDailyBars(
                                        symbol = sym,
                                        targetClosedDate = asOfStr,
                                        limit = 120,
                                        fqt = 0,
                                        gateway = marketGateway
                                    ).bars
                                } else {
                                    marketGateway.getDailyBars(sym, limit = 120, fqt = 0)
                                }
                            }
                                .getOrDefault(emptyList())
                                .filter { it.date <= asOfStr }
                                .sortedBy { it.date }
                        }.orEmpty()
                        sym to bars
                    }
                }
            }.awaitAll().toMap()
        }

        var updatedCount = 0

        for ((symbol, symbolDecisions) in bySymbol) {
            val rawBars = barsBySymbol[symbol].orEmpty()

            for (dec in symbolDecisions) {
                val parsedDecDate = runCatching { LocalDate.parse(dec.decisionDate) }.getOrNull() ?: continue
                val postBars = rawBars.filter { it.date > dec.decisionDate }

                for (h in horizons) {
                    val existing = existingEvals["${dec.id}|$h"]
                    if (existing?.evaluationStatus == DecisionEvaluationStatus.EVALUATED) continue

                    val targetDate = AShareTradingCalendar.addTradingDays(parsedDecDate, h).toString()
                    val evalId = "eval_${dec.id.takeLast(12)}_${h}d"

                    if (postBars.size < h) {
                        val status = if (asOfStr > targetDate && symbol in symbolsNeedingBars && rawBars.isEmpty()) {
                            DecisionEvaluationStatus.DATA_MISSING
                        } else {
                            DecisionEvaluationStatus.PENDING
                        }
                        if (existing != null && existing.evaluationStatus == status) continue
                        paperRepo.saveDecisionEvaluation(
                            DecisionEvaluationRecord(
                                id = evalId,
                                decisionId = dec.id,
                                portfolioId = dec.portfolioId,
                                symbol = dec.symbol,
                                stockName = dec.stockName,
                                decisionDate = dec.decisionDate,
                                decisionAction = dec.action,
                                modelId = dec.modelId,
                                promptVersion = dec.promptVersion,
                                strategyVersion = dec.strategyVersion,
                                horizonTradingDays = h,
                                targetDate = targetDate,
                                referencePrice = dec.referencePrice,
                                evaluationStatus = status,
                                dataAsOf = rawBars.lastOrNull()?.date?.let { "$it 15:00:00+08:00" },
                                evaluatedAt = now
                            )
                        )
                        continue
                    }

                    val window = postBars.take(h)
                    val endBar = window.last()
                    val ref = dec.referencePrice
                    val rawReturnPct = AShareTradingRules.round2((endBar.close - ref) / ref * 100.0)
                    val maxHigh = window.maxOf { it.high }
                    val minLow = window.minOf { it.low }

                    val (mfePct, maePct) = when (dec.action) {
                        DecisionAction.SELL, DecisionAction.REDUCE -> {
                            // 卖出后价格下跌属于有利波动，价格继续上涨属于不利波动
                            val fav = AShareTradingRules.round2((ref - minLow) / ref * 100.0)
                            val adv = AShareTradingRules.round2((ref - maxHigh) / ref * 100.0)
                            fav to adv
                        }
                        else -> {
                            // BUY / WATCH / HOLD：MFE 记录后续最大潜在涨幅（WATCH 亦透明记录错失机会），MAE 记录最大潜在回撤
                            val fav = AShareTradingRules.round2((maxHigh - ref) / ref * 100.0)
                            val adv = AShareTradingRules.round2((minLow - ref) / ref * 100.0)
                            fav to adv
                        }
                    }

                    paperRepo.saveDecisionEvaluation(
                        DecisionEvaluationRecord(
                            id = evalId,
                            decisionId = dec.id,
                            portfolioId = dec.portfolioId,
                            symbol = dec.symbol,
                            stockName = dec.stockName,
                            decisionDate = dec.decisionDate,
                            decisionAction = dec.action,
                            modelId = dec.modelId,
                            promptVersion = dec.promptVersion,
                            strategyVersion = dec.strategyVersion,
                            horizonTradingDays = h,
                            targetDate = endBar.date,
                            referencePrice = ref,
                            evaluatedPrice = endBar.close,
                            returnRatePct = rawReturnPct,
                            maxFavorableExcursionPct = mfePct,
                            maxAdverseExcursionPct = maePct,
                            evaluationStatus = DecisionEvaluationStatus.EVALUATED,
                            dataAsOf = "${endBar.date} 15:00:00+08:00",
                            evaluatedAt = now
                        )
                    )
                    updatedCount++
                }
            }
        }
        return updatedCount
    }

    /**
     * 计算完整模拟账户绩效复盘与按版本分组的表现统计（纯函数可单独单元测试）。
     */
    fun buildPerformanceReview(
        portfolio: PaperPortfolioRecord,
        positions: List<PaperPositionRecord>,
        fills: List<PaperFillRecord>,
        snapshots: List<PortfolioDailySnapshotRecord>,
        decisions: List<StockDecisionRecord>,
        evaluations: List<DecisionEvaluationRecord>
    ): PortfolioPerformanceReview {
        val initialCash = portfolio.initialCash
        val currentAsset = portfolio.totalAsset
        val cumulativePnl = AShareTradingRules.round2(currentAsset - initialCash)
        val cumulativeReturnPct = if (initialCash > 0.0) {
            AShareTradingRules.round2(cumulativePnl / initialCash * 100.0)
        } else {
            0.0
        }

        val orderedSnaps = snapshots.sortedBy { it.tradeDate }
        val lastSnap = orderedSnaps.lastOrNull()
        val dailyPnl = lastSnap?.dailyPnl ?: 0.0
        val dailyReturnPct = lastSnap?.dailyReturnPct ?: 0.0

        fun periodReturn(lookbackTradingDays: Int): Double? {
            if (orderedSnaps.size < 2) return null
            val latest = orderedSnaps.last()
            val baseIdx = (orderedSnaps.size - 1 - lookbackTradingDays).coerceAtLeast(0)
            val base = orderedSnaps[baseIdx]
            if (base.totalAsset <= 0.0) return null
            return AShareTradingRules.round2((latest.totalAsset - base.totalAsset) / base.totalAsset * 100.0)
        }

        val maxDrawdownPct = computeMaxDrawdownPct(
            buildList {
                add(initialCash)
                addAll(orderedSnaps.map { it.totalAsset })
                if (orderedSnaps.isEmpty()) add(currentAsset)
            }
        )

        val benchSeries = orderedSnaps.mapNotNull { it.benchmarkValue }.filter { it > 0.0 }
        val benchAvailable = benchSeries.isNotEmpty()
        val benchReturnPct = orderedSnaps.lastOrNull { it.benchmarkReturnPct != null }?.benchmarkReturnPct
        val excessReturnPct = benchReturnPct?.let { AShareTradingRules.round2(cumulativeReturnPct - it) }
        val benchMaxDrawdown = if (benchSeries.size >= 2) computeMaxDrawdownPct(benchSeries) else null

        // 已平仓/卖出成交统计（每笔卖出成交为一次已实现盈亏结算样本）
        val sellFills = fills.filter { it.side == OrderSide.SELL }
        val completedCount = sellFills.size
        val winFills = sellFills.filter { it.realizedPnlDelta > 0.005 }
        val lossFills = sellFills.filter { it.realizedPnlDelta < -0.005 }
        val flatCount = (completedCount - winFills.size - lossFills.size).coerceAtLeast(0)

        val winRatePct = if (completedCount > 0) {
            AShareTradingRules.round2(winFills.size.toDouble() / completedCount * 100.0)
        } else {
            null
        }
        val avgWin = if (winFills.isNotEmpty()) {
            AShareTradingRules.round2(winFills.map { it.realizedPnlDelta }.average())
        } else {
            null
        }
        val avgLoss = if (lossFills.isNotEmpty()) {
            AShareTradingRules.round2(lossFills.map { it.realizedPnlDelta }.average())
        } else {
            null
        }
        val profitLossRatio = if (avgWin != null && avgLoss != null && abs(avgLoss) > 0.001) {
            AShareTradingRules.round2(avgWin / abs(avgLoss))
        } else {
            null
        }
        val holdingDaysList = sellFills.mapNotNull { it.holdingTradingDays }
        val avgHoldingDays = if (holdingDaysList.isNotEmpty()) {
            AShareTradingRules.round2(holdingDaysList.average())
        } else {
            null
        }

        val totalTradedNotional = fills.sumOf { it.grossAmount }
        val avgAsset = if (orderedSnaps.isNotEmpty()) orderedSnaps.map { it.totalAsset }.average() else initialCash
        val turnoverRatePct = if (avgAsset > 0.0 && totalTradedNotional > 0.0) {
            AShareTradingRules.round2((totalTradedNotional / avgAsset) * 100.0)
        } else {
            0.0
        }

        val isLowSample = completedCount < 20
        val sampleWarning = if (isLowSample) {
            "样本较少（已完成交易 $completedCount 笔 < 20 笔），统计结果不稳定，不代表策略长期有效性"
        } else {
            "已完成交易 $completedCount 笔（仍受日线 OHLC 模拟局限，不构成实盘收益承诺）"
        }

        // 按 (modelId, promptVersion, strategyVersion) 分组统计，绝不混合不同版本成绩
        val versionGroups = buildVersionGroups(decisions, evaluations, sellFills)

        return PortfolioPerformanceReview(
            portfolioId = portfolio.id,
            initialCash = initialCash,
            currentTotalAsset = currentAsset,
            cumulativePnlCny = cumulativePnl,
            cumulativeReturnPct = cumulativeReturnPct,
            dailyPnlCny = dailyPnl,
            dailyReturnPct = dailyReturnPct,
            return1wPct = periodReturn(5),
            return1mPct = periodReturn(20),
            return3mPct = periodReturn(60),
            maxDrawdownPct = maxDrawdownPct,
            benchmarkReturnPct = benchReturnPct,
            excessReturnPct = excessReturnPct,
            benchmarkMaxDrawdownPct = benchMaxDrawdown,
            benchmarkAvailable = benchAvailable,
            realizedPnlCny = portfolio.realizedPnl,
            unrealizedPnlCny = positions.sumOf { it.unrealizedPnl }.let { AShareTradingRules.round2(it) },
            totalFeesCny = portfolio.totalFeesPaid,
            totalFillCount = fills.size,
            completedTradeCount = completedCount,
            winningTradeCount = winFills.size,
            losingTradeCount = lossFills.size,
            flatTradeCount = flatCount,
            winRatePct = winRatePct,
            avgWinCny = avgWin,
            avgLossCny = avgLoss,
            profitLossRatio = profitLossRatio,
            avgHoldingTradingDays = avgHoldingDays,
            turnoverRatePct = turnoverRatePct,
            isSampleSizeLow = isLowSample,
            sampleSizeWarning = sampleWarning,
            versionGroups = versionGroups
        )
    }

    private fun buildVersionGroups(
        decisions: List<StockDecisionRecord>,
        evaluations: List<DecisionEvaluationRecord>,
        sellFills: List<PaperFillRecord>
    ): List<VersionPerformanceGroup> {
        val validDecisions = decisions.filter { it.validationStatus == DecisionValidationStatus.VALID }
        val keys = buildSet {
            validDecisions.forEach { add(Triple(it.modelId, it.promptVersion, it.strategyVersion)) }
            sellFills.forEach {
                if (it.modelId.isNotBlank()) add(Triple(it.modelId, it.promptVersion, it.strategyVersion))
            }
        }
        return keys.map { (model, prompt, strat) ->
            val vKey = "$model | $prompt | $strat"
            val decCount = validDecisions.count {
                it.modelId == model && it.promptVersion == prompt && it.strategyVersion == strat
            }
            val evals5 = evaluations.filter {
                it.modelId == model && it.promptVersion == prompt && it.strategyVersion == strat &&
                    it.horizonTradingDays == 5 && it.evaluationStatus == DecisionEvaluationStatus.EVALUATED &&
                    it.returnRatePct != null
            }
            val evals20 = evaluations.filter {
                it.modelId == model && it.promptVersion == prompt && it.strategyVersion == strat &&
                    it.horizonTradingDays == 20 && it.evaluationStatus == DecisionEvaluationStatus.EVALUATED &&
                    it.returnRatePct != null
            }
            val vSells = sellFills.filter {
                it.modelId == model && it.promptVersion == prompt && it.strategyVersion == strat
            }
            VersionPerformanceGroup(
                versionKey = vKey,
                modelId = model,
                promptVersion = prompt,
                strategyVersion = strat,
                decisionCount = decCount,
                evaluated5dCount = evals5.size,
                avg5dReturnPct = evals5.takeIf { it.isNotEmpty() }?.mapNotNull { it.returnRatePct }?.average()
                    ?.let { AShareTradingRules.round2(it) },
                evaluated20dCount = evals20.size,
                avg20dReturnPct = evals20.takeIf { it.isNotEmpty() }?.mapNotNull { it.returnRatePct }?.average()
                    ?.let { AShareTradingRules.round2(it) },
                completedSellTrades = vSells.size,
                winTrades = vSells.count { it.realizedPnlDelta > 0.005 },
                realizedPnlCny = AShareTradingRules.round2(vSells.sumOf { it.realizedPnlDelta })
            )
        }.sortedByDescending { it.decisionCount }
    }

    companion object {
        /**
         * 净值历史峰谷最大回撤（返回负数百分比或 0.0，例如 -12.35 表示最大回撤 12.35%）。
         */
        fun computeMaxDrawdownPct(equitySeries: List<Double>): Double {
            if (equitySeries.size < 2) return 0.0
            var peak = equitySeries.first()
            var maxDd = 0.0
            for (v in equitySeries) {
                if (v > peak) peak = v
                if (peak > 0.0) {
                    val dd = ((v - peak) / peak) * 100.0
                    if (dd < maxDd) maxDd = dd
                }
            }
            return AShareTradingRules.round2(maxDd)
        }
    }
}
