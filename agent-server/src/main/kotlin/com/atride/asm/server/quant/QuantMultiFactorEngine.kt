package com.atride.asm.server.quant

import com.atride.asm.server.domain.AShareTradingCalendar
import com.atride.asm.server.domain.AnnouncementRiskLevel
import com.atride.asm.server.domain.DailyBar
import com.atride.asm.server.domain.DecisionAction
import com.atride.asm.server.domain.DefensiveStance
import com.atride.asm.server.domain.MarketRegimeLevel
import com.atride.asm.server.domain.PaperPositionRecord
import com.atride.asm.server.domain.QuantStrategyConfig
import com.atride.asm.server.market.MarketCandidateStock
import com.atride.asm.server.market.MarketUniverseScreener
import com.atride.asm.server.market.hithink.HithinkHotStockItem
import com.atride.asm.server.trading.AShareTradingRules
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * 纯规则确定性量化多因子引擎（零 IO、零 LLM Token、100% 可复现）：
 * - 大盘环境仓位状态机（根据多头/震荡/弱势/极端避险动态调节目标仓位与持股数）；
 * - 适配 5 万元小资金的流动性/可买手数预筛与低换手轮动缓冲带；
 * - 严格基于前复权（fqt=1）日 K 计算趋势、动量、低波与量价因子，杜绝除权日假信号；
 * - 严格基于原始未复权现价对照持仓成本执行止损与移动止盈；
 * - 缺失指标保留 null 并按可用因子动态重归权，绝不补零；配了同花顺 Key 后自动纳入估值、财报质量与情绪护栏。
 */
object QuantMultiFactorEngine {

    const val MODEL_ID_BASE = "quant-multifactor-v1"
    const val MODEL_ID_HITHINK = "quant-multifactor-v1+hithink"
    const val PROMPT_VERSION = "QUANT_MF_V1_2026_12"
    const val STRATEGY_VERSION = "STRATEGY_QUANT_MF_V1"

    const val MIN_BUY_SCORE = 58.0
    const val MIN_ROTATION_BUY_SCORE = 65.0

    fun resolveRegimeBudget(regime: MarketRegimeLevel): QuantRegimeBudget = when (regime) {
        MarketRegimeLevel.BULL_OFFENSIVE -> QuantRegimeBudget(
            regime = regime,
            stance = DefensiveStance.BALANCED_ACTIVE,
            targetTotalExposure = 0.85,
            targetHoldingCount = 4,
            singlePositionRatio = 0.21
        )
        MarketRegimeLevel.RANGE_ROTATION -> QuantRegimeBudget(
            regime = regime,
            stance = DefensiveStance.BALANCED_ACTIVE,
            targetTotalExposure = 0.60,
            targetHoldingCount = 3,
            singlePositionRatio = 0.20
        )
        MarketRegimeLevel.UNKNOWN -> QuantRegimeBudget(
            regime = regime,
            stance = DefensiveStance.SELECTIVE_CAUTIOUS,
            targetTotalExposure = 0.50,
            targetHoldingCount = 3,
            singlePositionRatio = 0.17
        )
        MarketRegimeLevel.WEAK_DEFENSIVE -> QuantRegimeBudget(
            regime = regime,
            stance = DefensiveStance.SELECTIVE_CAUTIOUS,
            targetTotalExposure = 0.25,
            targetHoldingCount = 2,
            singlePositionRatio = 0.14
        )
        MarketRegimeLevel.EXTREME_RISK_OFF -> QuantRegimeBudget(
            regime = regime,
            stance = DefensiveStance.DEFENSIVE_CASH,
            targetTotalExposure = 0.0,
            targetHoldingCount = 0,
            singlePositionRatio = 0.0
        )
    }

    /**
     * 从全市场活跃池预筛 48 只多风格高流动可买候选，控制远端/缓存读取量同时保证风格多样性。
     */
    fun preselectCandidates(
        universe: List<MarketCandidateStock>,
        heldSymbols: Set<String>,
        singleSlotBudget: Double,
        minCommissionCny: Double,
        limitBreakSymbols: Set<String> = emptySet(),
        hotBySymbol: Map<String, HithinkHotStockItem> = emptyMap(),
        maxPoolSize: Int = 48
    ): List<MarketCandidateStock> {
        val investable = MarketUniverseScreener.filterInvestable(
            raw = universe,
            heldSymbols = heldSymbols,
            // 严格与实际单票下单预算对齐（预留 2% 滑点与佣金余量，严禁 1.15 倍虚高放行导致下单时 REJECTED_RISK）
            singleOrderBudget = (singleSlotBudget * 0.98).coerceAtLeast(0.0),
            minCommissionCny = minCommissionCny,
            excludeLimitDown = true
        )

        val baseFiltered = investable.filter { cand ->
            val capOk = cand.marketCapYi == null || cand.marketCapYi >= 30.0
            val chgOk = cand.changeRatePct in -5.5..6.5
            val notLimitBreak = cand.symbol !in limitBreakSymbols
            capOk && chgOk && notLimitBreak
        }

        val liquidPool = when {
            baseFiltered.count { it.turnoverYi >= 1.5 } >= maxPoolSize ->
                baseFiltered.filter { it.turnoverYi >= 1.5 }
            baseFiltered.count { it.turnoverYi >= 0.8 } >= (maxPoolSize / 2) ->
                baseFiltered.filter { it.turnoverYi >= 0.8 }
            else -> baseFiltered
        }

        if (liquidPool.size <= maxPoolSize) return liquidPool

        val picked = LinkedHashMap<String, MarketCandidateStock>(maxPoolSize * 2)

        // 桶 1：流动性充足 + 温和正向动量（18 只）
        liquidPool
            .filter { it.changeRatePct in 0.2..5.5 }
            .sortedWith(compareByDescending<MarketCandidateStock> { it.turnoverYi }.thenByDescending { it.changeRatePct })
            .take(18)
            .forEach { picked.putIfAbsent(it.symbol, it) }

        // 桶 2：低估值稳健质量（12 只）
        liquidPool
            .filter { (it.peDynamic ?: -1.0) in 4.0..35.0 }
            .sortedWith(compareBy<MarketCandidateStock> { it.peDynamic ?: Double.MAX_VALUE }.thenByDescending { it.turnoverYi })
            .take(12)
            .forEach { picked.putIfAbsent(it.symbol, it) }

        // 桶 3：健康换手回踩低吸（12 只）
        liquidPool
            .filter { it.changeRatePct in -3.5..1.5 && (it.turnoverRatePct ?: 2.0) in 1.0..9.0 }
            .sortedByDescending { it.turnoverYi }
            .take(12)
            .forEach { picked.putIfAbsent(it.symbol, it) }

        // 桶 4：同花顺温和上升热度股（最多 6 只，避开前 5 过热抱团）
        if (hotBySymbol.isNotEmpty()) {
            liquidPool
                .mapNotNull { cand -> hotBySymbol[cand.symbol]?.let { cand to it } }
                .filter { (_, hot) -> hot.rank in 8..80 && hot.rankTrend != "down" }
                .sortedBy { (_, hot) -> hot.rank }
                .take(6)
                .forEach { (cand, _) -> picked.putIfAbsent(cand.symbol, cand) }
        }

        // 若不足 maxPoolSize，用成交额靠前者补齐
        if (picked.size < maxPoolSize) {
            liquidPool
                .sortedByDescending { it.turnoverYi }
                .forEach { cand ->
                    if (picked.size < maxPoolSize) picked.putIfAbsent(cand.symbol, cand)
                }
        }

        return picked.values.take(maxPoolSize)
    }

    /**
     * 对候选池 + 当前持仓做横截面百分位多因子打分（支持按大盘市场环境自适应切换防御/进攻权重）。
     */
    fun scoreCandidates(
        inputs: List<QuantFactorInput>,
        hithinkEnabled: Boolean,
        regime: MarketRegimeLevel = MarketRegimeLevel.RANGE_ROTATION
    ): List<QuantScoredCandidate> {
        if (inputs.isEmpty()) return emptyList()

        data class RawRow(
            val input: QuantFactorInput,
            val trendRaw: Double?,
            val momentumRaw: Double?,
            val lowVolRaw: Double?,
            val volumePriceRaw: Double?,
            val valuationRaw: Double?,
            val qualityRaw: Double?,
            val sentimentRaw: Double?,
            val ma5: Double?,
            val ma10: Double?,
            val ma20: Double?,
            val ma60: Double?,
            val ret5: Double?,
            val ret20: Double?,
            val vol20: Double?,
            val dd20: Double?,
            val volRatio: Double?
        )

        val rawRows = inputs.mapNotNull { input ->
            val bars = input.barsQfq
            if (bars.size < 25) return@mapNotNull null

            val closes = bars.map { it.close }
            val volumes = bars.map { it.volume.toDouble() }
            val lastClose = closes.last()
            if (lastClose <= 0.0) return@mapNotNull null

            val ma5 = sma(closes, 5)
            val ma10 = sma(closes, 10)
            val ma20 = sma(closes, 20)
            val ma60 = sma(closes, 60)
            val ma20Prev10 = if (closes.size >= 30) sma(closes.dropLast(10), 20) else null

            val ret3 = periodReturnPct(closes, 3)
            val ret5 = periodReturnPct(closes, 5)
            val ret20 = periodReturnPct(closes, 20)
            val vol20 = realizedVolPct(closes, 20)
            val dd20 = maxDrawdownPct(closes.takeLast(20))

            val avgVol5 = sma(volumes, 5)
            val avgVol20 = sma(volumes, 20)
            val volRatio = if (avgVol5 != null && avgVol20 != null && avgVol20 > 0.0) avgVol5 / avgVol20 else null

            // 1. 趋势结构原始分
            val trendRaw = if (ma20 != null && ma20 > 0.0) {
                var t = 0.0
                val distMa20 = (lastClose - ma20) / ma20
                t += if (lastClose > ma20) 1.2 else -1.2
                if (ma5 != null && ma5 > ma20) t += 0.6 else t -= 0.4
                if (ma60 != null && ma60 > 0.0) {
                    t += if (ma20 > ma60) 1.0 else -0.8
                    t += ((ma20 - ma60) / ma60).coerceIn(-0.15, 0.20) * 4.0
                }
                if (ma20Prev10 != null && ma20Prev10 > 0.0) {
                    t += ((ma20 - ma20Prev10) / ma20Prev10).coerceIn(-0.10, 0.15) * 6.0
                }
                // 乖离惩罚：远离 MA20 超过 12% 减分，防止追高
                if (distMa20 > 0.12) {
                    t -= (distMa20 - 0.12) * 10.0
                }
                t
            } else null

            // 2. 中期动量原始分（20日收益扣除近3日短期脉冲过热）
            val momentumRaw = ret20?.let { r20 ->
                val shortSpikePenalty = max(0.0, (ret3 ?: 0.0) - 4.0) * 0.65
                r20 - shortSpikePenalty
            }

            // 3. 低波抗跌原始分（波动与回撤越小越好）
            val lowVolRaw = if (vol20 != null && dd20 != null) {
                -vol20 - 0.45 * dd20
            } else null

            // 4. 量价配合原始分
            val volumePriceRaw = volRatio?.let { vr ->
                // 温和放量 1.0..2.2 最优，过度放量 >3.0 扣分
                val vrScore = when {
                    vr in 1.0..2.2 -> 1.5 - abs(vr - 1.45) * 0.6
                    vr in 0.7..1.0 -> 0.5
                    vr > 2.2 -> (1.0 - (vr - 2.2) * 0.8).coerceAtLeast(-2.0)
                    else -> -0.5
                }
                val turnScore = input.turnoverRatePct?.let { tr ->
                    when {
                        tr in 1.5..8.0 -> 1.0
                        tr in 0.8..1.5 || tr in 8.0..14.0 -> 0.2
                        tr > 18.0 -> -1.5
                        else -> -0.3
                    }
                } ?: 0.0
                vrScore + turnScore
            }

            // 5. 估值原始分：仅“真实缺失(null)”时保留 null 重归权；
            //    若已明确观测到亏损(PE<=0)或超高估值(PE>80)，必须给予明确低分而非置 null 免费把权重分给动量！
            val pe = input.hithinkValuation?.peTtm ?: input.peDynamic
            val pb = input.hithinkValuation?.pbMrq ?: input.pb
            val pcf = input.hithinkValuation?.pcfTtm
            val valParts = mutableListOf<Double>()
            if (pe != null) {
                valParts += when {
                    pe <= 0.0 -> -0.50
                    pe < 3.0 -> 0.15
                    pe <= 80.0 -> (1.0 / pe) * 20.0
                    else -> (1.0 / pe.coerceAtMost(300.0)) * 20.0
                }
            }
            if (pb != null) {
                valParts += when {
                    pb <= 0.0 -> -0.50
                    pb < 0.3 -> 0.15
                    pb <= 15.0 -> (1.0 / pb) * 2.0
                    else -> (1.0 / pb.coerceAtMost(50.0)) * 2.0
                }
            }
            if (pcf != null) {
                valParts += when {
                    pcf <= 0.0 -> -0.30
                    pcf < 2.0 -> 0.15
                    pcf <= 60.0 -> (1.0 / pcf) * 15.0
                    else -> (1.0 / pcf.coerceAtMost(200.0)) * 15.0
                }
            }
            val valuationRaw = if (valParts.isNotEmpty()) valParts.average() else null

            // 6. 同花顺财务质量原始分（可选，缺失为 null）
            val qualityRaw = input.hithinkFinancial?.let { fin ->
                val qParts = mutableListOf<Double>()
                (fin.roeDeductPct ?: fin.roeWeightedPct)?.let { roe ->
                    qParts += roe.coerceIn(-20.0, 40.0) * 0.12
                }
                fin.netProfitYoyPct?.let { np ->
                    qParts += np.coerceIn(-50.0, 120.0) * 0.03
                }
                fin.grossMarginPct?.let { gm ->
                    qParts += gm.coerceIn(0.0, 90.0) * 0.04
                }
                fin.debtRatioPct?.let { dr ->
                    if (dr > 75.0) qParts += -((dr - 75.0) * 0.08) else qParts += 0.4
                }
                if (qParts.isNotEmpty()) qParts.sum() else null
            }

            // 7. 同花顺情绪护栏原始分（可选）
            val sentimentRaw = if (hithinkEnabled) {
                var s = 0.0
                if (input.isLimitBreakToday) {
                    s -= 3.0
                }
                input.hithinkHotItem?.let { hot ->
                    when {
                        hot.rank <= 5 && (ret5 ?: 0.0) > 15.0 -> s -= 2.0
                        hot.rank in 10..80 && hot.rankTrend == "up" -> s += 1.5
                        hot.rank in 6..80 -> s += 0.6
                    }
                }
                s
            } else null

            RawRow(
                input = input,
                trendRaw = trendRaw,
                momentumRaw = momentumRaw,
                lowVolRaw = lowVolRaw,
                volumePriceRaw = volumePriceRaw,
                valuationRaw = valuationRaw,
                qualityRaw = qualityRaw,
                sentimentRaw = sentimentRaw,
                ma5 = ma5,
                ma10 = ma10,
                ma20 = ma20,
                ma60 = ma60,
                ret5 = ret5,
                ret20 = ret20,
                vol20 = vol20,
                dd20 = dd20,
                volRatio = volRatio
            )
        }

        if (rawRows.isEmpty()) return emptyList()

        val trendPct = percentileRankMap(rawRows.map { it.input.symbol to it.trendRaw })
        val momPct = percentileRankMap(rawRows.map { it.input.symbol to it.momentumRaw })
        val lowVolPct = percentileRankMap(rawRows.map { it.input.symbol to it.lowVolRaw })
        val vpPct = percentileRankMap(rawRows.map { it.input.symbol to it.volumePriceRaw })
        val valPct = percentileRankMap(rawRows.map { it.input.symbol to it.valuationRaw })
        val qualPct = percentileRankMap(rawRows.map { it.input.symbol to it.qualityRaw })
        val sentPct = percentileRankMap(rawRows.map { it.input.symbol to it.sentimentRaw })

        val scoredUnsorted = rawRows.map { row ->
            val sym = row.input.symbol
            val sTrend = trendPct[sym]
            val sMom = momPct[sym]
            val sLowVol = lowVolPct[sym]
            val sVp = vpPct[sym]
            val sVal = valPct[sym]
            val sQual = qualPct[sym]
            val sSent = sentPct[sym]

            val useEnhancedWeights = hithinkEnabled && (sQual != null || sSent != null || row.input.hithinkValuation != null)
            val isDefensiveRegime = regime == MarketRegimeLevel.WEAK_DEFENSIVE ||
                regime == MarketRegimeLevel.EXTREME_RISK_OFF
            val weighted = when {
                useEnhancedWeights && isDefensiveRegime -> listOf(
                    sLowVol to 0.24,
                    sVal to 0.22,
                    sQual to 0.16,
                    sTrend to 0.16,
                    sMom to 0.10,
                    sVp to 0.08,
                    sSent to 0.04
                )
                useEnhancedWeights -> listOf(
                    sTrend to 0.22,
                    sMom to 0.18,
                    sLowVol to 0.14,
                    sVp to 0.12,
                    sVal to 0.14,
                    sQual to 0.12,
                    sSent to 0.08
                )
                isDefensiveRegime -> listOf(
                    sLowVol to 0.30,
                    sVal to 0.26,
                    sTrend to 0.20,
                    sMom to 0.12,
                    sVp to 0.12
                )
                else -> listOf(
                    sTrend to 0.28,
                    sMom to 0.24,
                    sLowVol to 0.18,
                    sVp to 0.15,
                    sVal to 0.15
                )
            }

            var sumW = 0.0
            var sumScore = 0.0
            for ((sc, w) in weighted) {
                if (sc != null) {
                    sumW += w
                    sumScore += sc * w
                }
            }
            var total = if (sumW > 0.0) sumScore / sumW else 50.0

            // 公告负面关注扣分（致命硬雷会在下单层直接拦截）
            if (row.input.announcementRiskLevel == AnnouncementRiskLevel.WARNING) {
                total = (total - 8.0).coerceAtLeast(0.0)
            } else if (row.input.announcementRiskLevel == AnnouncementRiskLevel.FATAL) {
                total = 0.0
            }
            if (row.input.isLimitBreakToday) {
                total = (total - 12.0).coerceAtLeast(0.0)
            }

            val breakdown = QuantFactorBreakdown(
                trendScore = sTrend?.let(::r1),
                momentumScore = sMom?.let(::r1),
                lowVolScore = sLowVol?.let(::r1),
                volumePriceScore = sVp?.let(::r1),
                valuationScore = sVal?.let(::r1),
                qualityScore = sQual?.let(::r1),
                sentimentScore = sSent?.let(::r1),
                ma5 = row.ma5?.let(::r2),
                ma10 = row.ma10?.let(::r2),
                ma20 = row.ma20?.let(::r2),
                ma60 = row.ma60?.let(::r2),
                return5dPct = row.ret5?.let(::r2),
                return20dPct = row.ret20?.let(::r2),
                vol20dPct = row.vol20?.let(::r2),
                maxDrawdown20dPct = row.dd20?.let(::r2),
                volRatio5To20 = row.volRatio?.let(::r2)
            )

            val supporting = buildList {
                sTrend?.let { if (it >= 60.0) add("趋势分 ${r1(it)}（Close=${r2(row.input.barsQfq.last().close)}, MA20=${row.ma20?.let(::r2) ?: "--"}）") }
                sMom?.let { if (it >= 60.0) add("20日动量分 ${r1(it)}（20日涨跌 ${row.ret20?.let(::fmtSigned) ?: "--"}%）") }
                sLowVol?.let { if (it >= 60.0) add("低波抗跌分 ${r1(it)}（20日回撤 ${row.dd20?.let(::r1) ?: "--"}%）") }
                sVal?.let {
                    if (it >= 55.0) {
                        val peVal = row.input.hithinkValuation?.peTtm ?: row.input.peDynamic
                        val pbVal = row.input.hithinkValuation?.pbMrq ?: row.input.pb
                        add("估值分 ${r1(it)}（PE=${peVal?.let(::r1) ?: "--"}, PB=${pbVal?.let(::r2) ?: "--"}）")
                    }
                }
                row.input.hithinkFinancial?.let { fin ->
                    val roe = fin.roeDeductPct ?: fin.roeWeightedPct
                    add("同花顺季报(${fin.report})：ROE=${roe?.let(::r1) ?: "--"}%，净利同比=${fin.netProfitYoyPct?.let(::fmtSigned) ?: "--"}%")
                }
                row.input.hithinkHotItem?.let { hot ->
                    if (hot.rank in 8..80) add("同花顺热榜第 ${hot.rank} 名（趋势 ${hot.rankTrend}）")
                }
            }.ifEmpty {
                listOf("横截面多因子综合得分 ${r1(total)}（有效因子覆盖 ${r1(sumW * 100)}%）")
            }

            val risks = buildList {
                if (row.input.isLimitBreakToday) add("当日命中同花顺炸板池，短线分歧较大")
                if (row.input.announcementRiskLevel == AnnouncementRiskLevel.WARNING ||
                    row.input.announcementRiskLevel == AnnouncementRiskLevel.FATAL
                ) {
                    add("近期公告风控预警：${row.input.announcementRiskNote ?: row.input.announcementRiskLevel.name}")
                }
                if (row.vol20 != null && row.vol20 > 4.2) add("20日日波动率偏高（${r2(row.vol20)}%）")
                if (row.ret5 != null && row.ret5 > 12.0) add("近5日累计涨幅较大（+${r1(row.ret5)}%），存在短期获利回吐风险")
                if (sVal == null) add("估值指标缺失或为负值，按可用因子动态重归权")
            }.ifEmpty {
                listOf("量化模型仅基于历史量价与公开数据统计，无法预判突发基本面黑天鹅")
            }

            QuantScoredCandidate(
                input = row.input,
                totalScore = r1(total),
                rank = 0,
                poolSize = rawRows.size,
                breakdown = breakdown,
                usedHithinkFactors = useEnhancedWeights,
                supportingNotes = supporting,
                riskNotes = risks
            )
        }

        return scoredUnsorted
            .sortedWith(compareByDescending<QuantScoredCandidate> { it.totalScore }.thenBy { it.input.symbol })
            .mapIndexed { idx, item -> item.copy(rank = idx + 1) }
    }

    /**
     * 生成完整调仓与持仓巡检计划（严格遵循低换手、T+1、硬止损、移动止盈和分差缓冲带）。
     */
    fun buildCyclePlan(
        positions: List<PaperPositionRecord>,
        scoredPool: List<QuantScoredCandidate>,
        regimeBudget: QuantRegimeBudget,
        quantConfig: QuantStrategyConfig,
        tradeDate: LocalDate,
        holdingsOnly: Boolean,
        totalAsset: Double
    ): List<QuantDecisionPlanItem> {
        val cfg = quantConfig.normalized()
        val scoredBySymbol = scoredPool.associateBy { it.input.symbol }
        val poolSize = scoredPool.size
        val plans = mutableListOf<QuantDecisionPlanItem>()
        val survivingHoldings = mutableListOf<Pair<PaperPositionRecord, QuantScoredCandidate?>>()

        // 1. 逐只检查已有持仓风控与退出纪律（10:00 早盘 & 14:30 尾盘均执行）
        for (pos in positions.filter { it.quantity > 0 }) {
            val scored = scoredBySymbol[pos.symbol]
            val currentPrice = scored?.input?.rawPrice?.takeIf { it > 0.0 } ?: pos.marketPrice
            val unrealizedPct = if (pos.averageCost > 0.0) {
                ((currentPrice - pos.averageCost) / pos.averageCost) * 100.0
            } else {
                pos.unrealizedPnlPct
            }
            val holdingDays = computeHoldingTradingDays(pos.lastBuyTradeDate, tradeDate)

            val peakPrice = computeHoldingPeakRawPrice(pos, scored?.input?.barsRaw.orEmpty(), currentPrice)
            val peakGainPct = if (pos.averageCost > 0.0) ((peakPrice - pos.averageCost) / pos.averageCost) * 100.0 else 0.0
            val drawdownFromPeakPct = if (peakPrice > 0.0) ((peakPrice - currentPrice) / peakPrice) * 100.0 else 0.0

            val exitReason: QuantExitReason? = when {
                scored?.input?.announcementRiskLevel == AnnouncementRiskLevel.FATAL ->
                    QuantExitReason.FATAL_ANNOUNCEMENT
                unrealizedPct <= -cfg.stopLossPct ->
                    QuantExitReason.HARD_STOP_LOSS
                peakGainPct >= cfg.trailingTriggerPct && drawdownFromPeakPct >= cfg.trailingDrawdownPct ->
                    QuantExitReason.TRAILING_STOP_PROFIT
                cfg.enableTrendExit && holdingDays >= 3 && isTrendBroken(scored) ->
                    QuantExitReason.TREND_BREAKDOWN
                regimeBudget.regime == MarketRegimeLevel.EXTREME_RISK_OFF && holdingDays >= 1 && unrealizedPct < 3.0 ->
                    QuantExitReason.REGIME_DERISK
                else -> null
            }

            if (exitReason != null) {
                val exitDetail = when (exitReason) {
                    QuantExitReason.FATAL_ANNOUNCEMENT -> "命中近14日公告致命硬雷，无条件风控清仓"
                    QuantExitReason.HARD_STOP_LOSS -> "当前浮亏 ${fmtSigned(unrealizedPct)}% 触及硬止损线(-${r1(cfg.stopLossPct)}%)"
                    QuantExitReason.TRAILING_STOP_PROFIT -> "持仓曾盈利 +${r1(peakGainPct)}% 后从高点回撤 ${r1(drawdownFromPeakPct)}%（门槛 ${r1(cfg.trailingDrawdownPct)}%）"
                    QuantExitReason.TREND_BREAKDOWN -> "持仓满 ${holdingDays} 个交易日且跌破 MA20 趋势线并 MA5<MA20"
                    QuantExitReason.REGIME_DERISK -> "大盘处于极端避险阶段，主动压缩风险敞口"
                    QuantExitReason.RANK_ROTATION -> "综合排名落后触发轮动"
                }
                plans += QuantDecisionPlanItem(
                    symbol = pos.symbol,
                    stockName = pos.stockName,
                    secId = pos.secId,
                    referencePrice = currentPrice,
                    action = DecisionAction.SELL,
                    suggestedPositionRatio = 0.0,
                    totalScore = scored?.totalScore,
                    rank = scored?.rank,
                    poolSize = poolSize,
                    exitReason = exitReason,
                    summary = "【${exitReason.uiLabel}】$exitDetail",
                    supportingEvidence = listOf(exitDetail, "持仓成本 ¥${r2(pos.averageCost)}，最新价 ¥${r2(currentPrice)}，持股 $holdingDays 交易日"),
                    contradictingEvidence = scored?.supportingNotes.orEmpty(),
                    invalidationConditions = listOf("已触发量化风控退出条件，严格按规则执行卖出"),
                    usedHithink = scored?.usedHithinkFactors == true
                )
            } else {
                survivingHoldings += (pos to scored)
            }
        }

        // 2. 早盘风控模式或大盘极端避险：全部剩余持仓维持 HOLD，不新开仓
        if (holdingsOnly || regimeBudget.targetHoldingCount <= 0) {
            for ((pos, scored) in survivingHoldings) {
                plans += buildHoldItem(pos, scored, poolSize, cfg, regimeBudget, tradeDate)
            }
            return plans
        }

        val heldSet = positions.map { it.symbol }.toSet()
        val isDefensiveRegime = regimeBudget.regime == MarketRegimeLevel.WEAK_DEFENSIVE ||
            regimeBudget.regime == MarketRegimeLevel.EXTREME_RISK_OFF
        val eligibleNewCandidates = scoredPool.filter { cand ->
            val vol20 = cand.breakdown.vol20dPct
            val ret5 = cand.breakdown.return5dPct
            val lowVolScore = cand.breakdown.lowVolScore
            val highVolOrSpikeBlocked = if (isDefensiveRegime) {
                (vol20 != null && vol20 > 4.5) ||
                    (lowVolScore != null && lowVolScore < 25.0) ||
                    (ret5 != null && ret5 > 12.0)
            } else {
                (vol20 != null && vol20 > 6.5) ||
                    (ret5 != null && ret5 > 18.0)
            }
            cand.input.symbol !in heldSet &&
                cand.input.announcementRiskLevel != AnnouncementRiskLevel.FATAL &&
                !cand.input.isLimitBreakToday &&
                !highVolOrSpikeBlocked
        }

        // 3. 低换手轮动替换（最多置换 1 只，需同时满足：满仓/超目标 && 持仓 >= minHoldTradingDays && 分差 >= rotationScoreGap）
        val rotatedOutSymbols = mutableSetOf<String>()
        val rotatedInCandidates = mutableListOf<QuantScoredCandidate>()

        if (survivingHoldings.size >= regimeBudget.targetHoldingCount && eligibleNewCandidates.isNotEmpty()) {
            val bestNew = eligibleNewCandidates.first()
            val weakestRotatable = survivingHoldings
                .filter { (pos, _) -> computeHoldingTradingDays(pos.lastBuyTradeDate, tradeDate) >= cfg.minHoldTradingDays }
                .minByOrNull { (_, sc) -> sc?.totalScore ?: 45.0 }

            if (weakestRotatable != null && bestNew.totalScore >= MIN_ROTATION_BUY_SCORE) {
                val (weakPos, weakScore) = weakestRotatable
                val weakVal = weakScore?.totalScore ?: 45.0
                val gap = bestNew.totalScore - weakVal
                if (gap >= cfg.rotationScoreGap) {
                    rotatedOutSymbols += weakPos.symbol
                    rotatedInCandidates += bestNew
                    val curPrice = weakScore?.input?.rawPrice?.takeIf { it > 0.0 } ?: weakPos.marketPrice
                    plans += QuantDecisionPlanItem(
                        symbol = weakPos.symbol,
                        stockName = weakPos.stockName,
                        secId = weakPos.secId,
                        referencePrice = curPrice,
                        action = DecisionAction.SELL,
                        suggestedPositionRatio = 0.0,
                        totalScore = weakVal,
                        rank = weakScore?.rank,
                        poolSize = poolSize,
                        exitReason = QuantExitReason.RANK_ROTATION,
                        summary = "【低分轮动换仓】综合 ${r1(weakVal)}分，落后新候选 ${bestNew.input.stockName}(${r1(bestNew.totalScore)}分) ${r1(gap)}分（门槛 ${r1(cfg.rotationScoreGap)}分）",
                        supportingEvidence = listOf(
                            "已持有满 ${computeHoldingTradingDays(weakPos.lastBuyTradeDate, tradeDate)} 交易日（>=${cfg.minHoldTradingDays}日防磨损门槛）",
                            "新候选得分 ${r1(bestNew.totalScore)} 显著优于当前持仓 ${r1(weakVal)}"
                        ),
                        contradictingEvidence = weakScore?.supportingNotes.orEmpty(),
                        invalidationConditions = listOf("完成低分置换后释放资金用于高分标的"),
                        usedHithink = weakScore?.usedHithinkFactors == true
                    )
                }
            }
        }

        // 4. 其余未触发退出与轮动的持仓保持 HOLD
        for ((pos, scored) in survivingHoldings) {
            if (pos.symbol !in rotatedOutSymbols) {
                plans += buildHoldItem(pos, scored, poolSize, cfg, regimeBudget, tradeDate)
            }
        }

        // 5. 空位补仓（按目标持股数与剩余仓位预算择优建仓）
        val activeAfterExits = survivingHoldings.count { it.first.symbol !in rotatedOutSymbols }
        val openSlots = (regimeBudget.targetHoldingCount - activeAfterExits).coerceAtLeast(0)
        val currentExposure = if (totalAsset > 0.0) {
            survivingHoldings
                .filter { it.first.symbol !in rotatedOutSymbols }
                .sumOf { it.first.marketValue } / totalAsset
        } else 0.0
        val remainingExposureRoom = (regimeBudget.targetTotalExposure - currentExposure).coerceAtLeast(0.0)

        if (openSlots > 0 && remainingExposureRoom >= 0.08) {
            // 按单槽实际可用预算先过滤买不起 1 个交易单位的高价股，避免占位后被风控 REJECTED_RISK 浪费名额
            val maxSlotRatio = minOf(
                regimeBudget.singlePositionRatio,
                remainingExposureRoom / openSlots.coerceAtLeast(1)
            ).coerceIn(0.10, 0.30)
            val estSlotBudgetCny = totalAsset * maxSlotRatio * 0.995

            fun isAffordableForSlot(cand: QuantScoredCandidate): Boolean {
                if (totalAsset <= 0.0 || cand.input.rawPrice <= 0.0) return false
                val estFill = AShareTradingRules.round2(cand.input.rawPrice * 1.001)
                val maxShares = AShareTradingRules.computeMaxAffordableBuyShares(
                    allowedTotalBudgetCny = estSlotBudgetCny,
                    estimatedFillPrice = estFill,
                    symbol = cand.input.symbol,
                    feeConfig = com.atride.asm.server.domain.FeeAndSlippageConfig()
                )
                return maxShares > 0
            }

            val pickedBuys = LinkedHashMap<String, QuantScoredCandidate>()
            rotatedInCandidates
                .filter(::isAffordableForSlot)
                .forEach { pickedBuys[it.input.symbol] = it }
            for (cand in eligibleNewCandidates) {
                if (pickedBuys.size >= openSlots) break
                if (cand.totalScore < MIN_BUY_SCORE) break
                if (!isAffordableForSlot(cand)) continue
                pickedBuys.putIfAbsent(cand.input.symbol, cand)
            }

            val buyList = pickedBuys.values.toList()
            val perSlotRatio = if (buyList.isNotEmpty()) {
                minOf(regimeBudget.singlePositionRatio, remainingExposureRoom / buyList.size)
                    .coerceIn(0.10, 0.30)
            } else 0.0

            for (cand in buyList) {
                plans += QuantDecisionPlanItem(
                    symbol = cand.input.symbol,
                    stockName = cand.input.stockName,
                    secId = cand.input.secId,
                    referencePrice = cand.input.rawPrice,
                    action = DecisionAction.BUY,
                    suggestedPositionRatio = AShareTradingRules.round2(perSlotRatio),
                    totalScore = cand.totalScore,
                    rank = cand.rank,
                    poolSize = poolSize,
                    summary = formatScorecardSummary(cand, regimeBudget, "触发建仓"),
                    supportingEvidence = cand.supportingNotes,
                    contradictingEvidence = cand.riskNotes,
                    invalidationConditions = listOf(
                        "硬止损：相对建仓成本浮亏达到 -${r1(cfg.stopLossPct)}%",
                        "移动止盈：盈利达到 +${r1(cfg.trailingTriggerPct)}% 后回撤 >= ${r1(cfg.trailingDrawdownPct)}%",
                        if (cfg.enableTrendExit) "趋势退出：持满3日后跌破MA20趋势线" else "轮动退出：持满${cfg.minHoldTradingDays}日且落后新候选>=${r1(cfg.rotationScoreGap)}分"
                    ),
                    usedHithink = cand.usedHithinkFactors
                )
            }
        }

        return plans
    }

    private fun buildHoldItem(
        pos: PaperPositionRecord,
        scored: QuantScoredCandidate?,
        poolSize: Int,
        cfg: QuantStrategyConfig,
        regimeBudget: QuantRegimeBudget,
        tradeDate: LocalDate
    ): QuantDecisionPlanItem {
        val curPrice = scored?.input?.rawPrice?.takeIf { it > 0.0 } ?: pos.marketPrice
        val days = computeHoldingTradingDays(pos.lastBuyTradeDate, tradeDate)
        val summary = if (scored != null) {
            formatScorecardSummary(scored, regimeBudget, "持仓第${days}日继续持有")
        } else {
            "量化持仓巡检（第${days}日）：未触发止损(-${r1(cfg.stopLossPct)}%)与止盈规则，继续持有"
        }
        return QuantDecisionPlanItem(
            symbol = pos.symbol,
            stockName = pos.stockName,
            secId = pos.secId,
            referencePrice = curPrice,
            action = DecisionAction.HOLD,
            suggestedPositionRatio = pos.weightRatio,
            totalScore = scored?.totalScore,
            rank = scored?.rank,
            poolSize = poolSize,
            summary = summary,
            supportingEvidence = scored?.supportingNotes ?: listOf("当前价 ¥${r2(curPrice)}，成本 ¥${r2(pos.averageCost)}，风控正常"),
            contradictingEvidence = scored?.riskNotes.orEmpty(),
            invalidationConditions = listOf(
                "硬止损 -${r1(cfg.stopLossPct)}%",
                "盈利 +${r1(cfg.trailingTriggerPct)}% 后回撤 ${r1(cfg.trailingDrawdownPct)}% 移动止盈"
            ),
            usedHithink = scored?.usedHithinkFactors == true
        )
    }

    fun formatScorecardSummary(
        cand: QuantScoredCandidate,
        regimeBudget: QuantRegimeBudget,
        actionSuffix: String
    ): String {
        val b = cand.breakdown
        val parts = buildList {
            b.trendScore?.let { add("趋势${it.toInt()}") }
            b.momentumScore?.let { add("动量${it.toInt()}") }
            b.lowVolScore?.let { add("低波${it.toInt()}") }
            b.volumePriceScore?.let { add("量价${it.toInt()}") }
            b.valuationScore?.let { add("估值${it.toInt()}") }
            b.qualityScore?.let { add("财报${it.toInt()}") }
            b.sentimentScore?.let { add("情绪${it.toInt()}") }
        }.joinToString("·")
        val targetPct = (regimeBudget.targetTotalExposure * 100).toInt()
        return "综合 ${r1(cand.totalScore)}分(#${cand.rank}/${cand.poolSize})｜$parts｜${regimeBudget.regime.uiLabel}(目标${targetPct}%)，$actionSuffix"
    }

    private fun isTrendBroken(scored: QuantScoredCandidate?): Boolean {
        val b = scored?.breakdown ?: return false
        val closeQfq = scored.input.barsQfq.lastOrNull()?.close ?: return false
        val ma20 = b.ma20 ?: return false
        val ma5 = b.ma5 ?: return false
        return closeQfq < ma20 * 0.97 && ma5 < ma20
    }

    internal fun computeHoldingTradingDays(lastBuyTradeDate: String, currentDate: LocalDate): Int {
        val buyDate = runCatching { LocalDate.parse(lastBuyTradeDate.trim()) }.getOrNull() ?: return 0
        if (!buyDate.isBefore(currentDate)) return 0
        var count = 0
        var d = buyDate.plusDays(1)
        while (!d.isAfter(currentDate) && count < 60) {
            if (AShareTradingCalendar.isTradingDay(d)) count++
            d = d.plusDays(1)
        }
        return count
    }

    private fun computeHoldingPeakRawPrice(
        pos: PaperPositionRecord,
        barsRaw: List<DailyBar>,
        currentPrice: Double
    ): Double {
        val buyDate = pos.lastBuyTradeDate.trim()
        val maxBarHigh = if (buyDate.isNotBlank()) {
            barsRaw.filter { it.date >= buyDate }.maxOfOrNull { it.high }
        } else null
        return listOfNotNull(maxBarHigh, currentPrice, pos.averageCost).maxOrNull() ?: currentPrice
    }

    internal fun percentileRankMap(pairs: List<Pair<String, Double?>>): Map<String, Double> {
        val valid = pairs.mapNotNull { (sym, v) -> if (v != null && !v.isNaN() && !v.isInfinite()) sym to v else null }
        if (valid.isEmpty()) return emptyMap()
        if (valid.size == 1) return mapOf(valid.first().first to 60.0)
        val sorted = valid.sortedWith(compareBy<Pair<String, Double>> { it.second }.thenBy { it.first })
        val n = sorted.size
        val out = HashMap<String, Double>(n * 2)
        var i = 0
        while (i < n) {
            var j = i + 1
            while (j < n && abs(sorted[j].second - sorted[i].second) <= 1e-12) {
                j++
            }
            val avgRank = (i + (j - 1)) / 2.0
            val pct = (avgRank / (n - 1).toDouble()) * 100.0
            for (k in i until j) {
                out[sorted[k].first] = pct
            }
            i = j
        }
        return out
    }

    private fun sma(values: List<Double>, period: Int): Double? {
        if (values.size < period || period <= 0) return null
        return values.takeLast(period).average()
    }

    private fun periodReturnPct(closes: List<Double>, lookback: Int): Double? {
        if (closes.size <= lookback) return null
        val prev = closes[closes.size - 1 - lookback]
        val curr = closes.last()
        if (prev <= 0.0) return null
        return ((curr - prev) / prev) * 100.0
    }

    private fun realizedVolPct(closes: List<Double>, period: Int): Double? {
        if (closes.size <= period) return null
        val tail = closes.takeLast(period + 1)
        val rets = mutableListOf<Double>()
        for (i in 1 until tail.size) {
            if (tail[i - 1] > 0.0) {
                rets += ((tail[i] - tail[i - 1]) / tail[i - 1]) * 100.0
            }
        }
        if (rets.size < 5) return null
        val mean = rets.average()
        val variance = rets.sumOf { (it - mean) * (it - mean) } / (rets.size - 1)
        return sqrt(variance.coerceAtLeast(0.0))
    }

    private fun maxDrawdownPct(closes: List<Double>): Double? {
        if (closes.size < 2) return null
        var peak = closes.first()
        var maxDd = 0.0
        for (c in closes) {
            if (c > peak) peak = c
            if (peak > 0.0) {
                val dd = ((peak - c) / peak) * 100.0
                if (dd > maxDd) maxDd = dd
            }
        }
        return maxDd
    }

    private fun r1(v: Double): Double = kotlin.math.round(v * 10.0) / 10.0
    private fun r2(v: Double): Double = AShareTradingRules.round2(v)
    private fun fmtSigned(v: Double): String = String.format(Locale.US, "%+.1f", v)
}
