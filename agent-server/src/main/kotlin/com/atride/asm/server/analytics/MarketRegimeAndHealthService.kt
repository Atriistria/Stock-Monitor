package com.atride.asm.server.analytics

import com.atride.asm.server.domain.AShareTradingCalendar
import com.atride.asm.server.domain.AnnouncementRiskLevel
import com.atride.asm.server.domain.DailyBar
import com.atride.asm.server.domain.DataQualityStatus
import com.atride.asm.server.domain.HealthAlertItem
import com.atride.asm.server.domain.HealthStatusLevel
import com.atride.asm.server.domain.IndexRegimeBrief
import com.atride.asm.server.domain.MarketRegimeLevel
import com.atride.asm.server.domain.MarketRegimeSnapshot
import com.atride.asm.server.domain.OrderSide
import com.atride.asm.server.domain.PaperFillRecord
import com.atride.asm.server.domain.PaperPortfolioRecord
import com.atride.asm.server.domain.PaperPositionRecord
import com.atride.asm.server.domain.PortfolioHealthReport
import com.atride.asm.server.domain.PortfolioPerformanceReview
import com.atride.asm.server.domain.PositionHealthItem
import com.atride.asm.server.domain.StockAnnouncementDigest
import com.atride.asm.server.domain.TechnicalIndicatorCalculator
import com.atride.asm.server.market.MarketDataGateway
import com.atride.asm.server.trading.AShareTradingRules
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 确定性市场环境识别引擎（0 Token，多指数交叉验证：沪深300 + 上证指数 + 创业板指）：
 * - 通过三大核心指数相对 MA20/MA60 结构、5/20 日动量、20 日日收益波动率与风格强弱，
 *   将当前 A 股市场划分为 多头进攻 / 震荡轮动 / 弱势防守 / 极端避险 四档，并给出建议总仓位上限。
 */
object MarketRegimeEngine {

    data class TrackedIndex(
        val secId: String,
        val name: String,
        val weight: Double
    )

    val TRACKED_INDICES: List<TrackedIndex> = listOf(
        TrackedIndex(secId = "1.000300", name = "沪深300", weight = 0.45),
        TrackedIndex(secId = "1.000001", name = "上证指数", weight = 0.30),
        TrackedIndex(secId = "0.399006", name = "创业板指", weight = 0.25)
    )

    fun evaluate(
        barsBySecId: Map<String, List<DailyBar>>,
        asOfDate: String? = null,
        computedAt: String = ""
    ): MarketRegimeSnapshot {
        val briefs = mutableListOf<IndexRegimeBrief>()
        var weightedScoreSum = 0.0
        var totalWeight = 0.0
        var hs300Volatility: Double? = null

        for (idx in TRACKED_INDICES) {
            val rawBars = barsBySecId[idx.secId].orEmpty()
            val filtered = if (!asOfDate.isNullOrBlank()) {
                rawBars.filter { it.date <= asOfDate }
            } else {
                rawBars
            }
            val last = filtered.lastOrNull() ?: continue
            val ind = TechnicalIndicatorCalculator.calculate(filtered, isForwardAdjusted = false)

            val aboveMa20 = ind?.ma20?.let { last.close >= it }
            val aboveMa60 = ind?.ma60?.let { last.close >= it }
            val ma20AboveMa60 = if (ind?.ma20 != null && ind.ma60 != null) ind.ma20 >= ind.ma60 else null

            briefs += IndexRegimeBrief(
                secId = idx.secId,
                name = idx.name,
                tradeDate = last.date,
                close = AShareTradingRules.round2(last.close),
                changeRatePct = AShareTradingRules.round2(last.changeRatePct ?: 0.0),
                return5dPct = ind?.return5dPct,
                return20dPct = ind?.return20dPct,
                ma20 = ind?.ma20,
                ma60 = ind?.ma60,
                aboveMa20 = aboveMa20,
                aboveMa60 = aboveMa60,
                ma20AboveMa60 = ma20AboveMa60
            )

            var score = 50.0
            when (aboveMa20) {
                true -> score += 10.0
                false -> score -= 10.0
                null -> Unit
            }
            when (aboveMa60) {
                true -> score += 8.0
                false -> score -= 8.0
                null -> Unit
            }
            when (ma20AboveMa60) {
                true -> score += 6.0
                false -> score -= 6.0
                null -> Unit
            }
            val ret20 = (ind?.return20dPct ?: 0.0).coerceIn(-18.0, 18.0)
            score += (ret20 / 18.0) * 14.0
            val ret5 = (ind?.return5dPct ?: 0.0).coerceIn(-10.0, 10.0)
            score += (ret5 / 10.0) * 10.0

            weightedScoreSum += score.coerceIn(0.0, 100.0) * idx.weight
            totalWeight += idx.weight

            if (idx.secId == "1.000300") {
                hs300Volatility = computeDailyVolatilityPct(filtered.takeLast(21))
            }
        }

        if (briefs.isEmpty() || totalWeight <= 0.0) {
            return MarketRegimeSnapshot(
                tradeDate = asOfDate.orEmpty(),
                regime = MarketRegimeLevel.UNKNOWN,
                regimeLabel = MarketRegimeLevel.UNKNOWN.uiLabel,
                trendScore = 50,
                suggestedMaxPositionPct = MarketRegimeLevel.UNKNOWN.defaultSuggestedMaxPositionPct,
                styleBias = "数据待刷新",
                summary = "指数行情暂不可用，请保守控制仓位并等待行情同步。",
                actionGuidance = "行情未就绪前不建议激进加仓，建议总仓位控制在 50% 以内。",
                indices = emptyList(),
                computedAt = computedAt
            )
        }

        val primary = briefs.firstOrNull { it.secId == "1.000300" } ?: briefs.first()
        val cyb = briefs.firstOrNull { it.secId == "0.399006" }
        val vol20 = hs300Volatility ?: computeDailyVolatilityPct(barsBySecId[primary.secId].orEmpty().takeLast(21))

        var composite = weightedScoreSum / totalWeight
        // 下跌趋势叠加高波动（恐慌杀跌）额外扣分
        if (vol20 != null && vol20 >= 2.0 && composite < 45.0) {
            composite -= 8.0
        }
        val finalScore = composite.roundToInt().coerceIn(0, 100)

        val isSharpSelloff = (primary.return5dPct ?: 0.0) <= -5.0 && (primary.return20dPct ?: 0.0) <= -8.0
        val regime = when {
            isSharpSelloff || finalScore <= 14 -> MarketRegimeLevel.EXTREME_RISK_OFF
            finalScore >= 66 && primary.aboveMa20 != false -> MarketRegimeLevel.BULL_OFFENSIVE
            finalScore >= 42 -> MarketRegimeLevel.RANGE_ROTATION
            else -> MarketRegimeLevel.WEAK_DEFENSIVE
        }

        val styleBias = when {
            regime == MarketRegimeLevel.EXTREME_RISK_OFF -> "全市场系统性承压"
            cyb?.return20dPct != null && primary.return20dPct != null -> {
                val diff = cyb.return20dPct - primary.return20dPct
                when {
                    diff >= 3.0 -> "成长/中小盘占优"
                    diff <= -3.0 -> "大盘蓝筹抗跌"
                    else -> "大盘与成长均衡"
                }
            }
            primary.aboveMa20 == true -> "核心权重偏强"
            else -> "存量结构分化"
        }

        val above20Count = briefs.count { it.aboveMa20 == true }
        val summary = when (regime) {
            MarketRegimeLevel.BULL_OFFENSIVE ->
                "三大指数中有 $above20Count/${briefs.size} 个站稳20日线（趋势分 $finalScore），$styleBias，多头趋势延续。"
            MarketRegimeLevel.RANGE_ROTATION ->
                "三大指数 $above20Count/${briefs.size} 个位于20日线上方（趋势分 $finalScore），$styleBias，以结构性轮动为主。"
            MarketRegimeLevel.WEAK_DEFENSIVE ->
                "指数整体承压于均线下方（趋势分 $finalScore，${primary.name} 20日 ${fmtSignedPct(primary.return20dPct)}），$styleBias，防守优先。"
            MarketRegimeLevel.EXTREME_RISK_OFF ->
                "市场出现系统性弱势或高波杀跌（趋势分 $finalScore，${primary.name} 5日 ${fmtSignedPct(primary.return5dPct)}），严格风控避险。"
            MarketRegimeLevel.UNKNOWN -> "市场环境待确认。"
        }

        val cap = regime.defaultSuggestedMaxPositionPct
        val guidance = when (regime) {
            MarketRegimeLevel.BULL_OFFENSIVE ->
                "建议总仓位上限 $cap%，顺势跟随主线强势股，放宽趋势持仓容忍度。"
            MarketRegimeLevel.RANGE_ROTATION ->
                "建议总仓位上限 $cap%，控仓高抛低吸，避免追高突破失败。"
            MarketRegimeLevel.WEAK_DEFENSIVE ->
                "建议总仓位上限 $cap%，严格提高买入门槛，优先清理破位或弱势持仓。"
            MarketRegimeLevel.EXTREME_RISK_OFF ->
                "建议总仓位上限 $cap%（空仓观望完全合法），严禁逆势抄底，优先保护本金。"
            MarketRegimeLevel.UNKNOWN ->
                "建议总仓位上限 $cap%，等待大盘方向明朗。"
        }

        return MarketRegimeSnapshot(
            tradeDate = primary.tradeDate,
            regime = regime,
            regimeLabel = regime.uiLabel,
            trendScore = finalScore,
            volatility20dPct = vol20,
            suggestedMaxPositionPct = cap,
            styleBias = styleBias,
            summary = summary,
            actionGuidance = guidance,
            indices = briefs,
            computedAt = computedAt
        )
    }

    private fun computeDailyVolatilityPct(bars: List<DailyBar>): Double? {
        if (bars.size < 6) return null
        val returns = mutableListOf<Double>()
        for (i in 1 until bars.size) {
            val prev = bars[i - 1].close
            val curr = bars[i].close
            if (prev > 0.0 && curr > 0.0) {
                returns += ((curr - prev) / prev) * 100.0
            }
        }
        if (returns.size < 5) return null
        val mean = returns.average()
        val variance = returns.sumOf { (it - mean) * (it - mean) } / returns.size
        return AShareTradingRules.round2(sqrt(variance))
    }

    private fun fmtSignedPct(v: Double?): String =
        if (v == null) "—" else String.format("%+.2f%%", v)
}

/**
 * 确定性持仓健康度诊断引擎（0 Token，基于真实账本、持仓盈亏、持有周期与市场环境）：
 * - 逐票诊断：止损线预警、单票超配、AI 看空未减仓、长期横盘僵尸仓、浮盈可移动止盈；
 * - 组合诊断：综合 0~100 健康分、大盘环境与仓位匹配度、集中度风险、最大回撤预警。
 */
object PortfolioHealthEngine {

    fun evaluate(
        portfolio: PaperPortfolioRecord,
        positions: List<PaperPositionRecord>,
        fills: List<PaperFillRecord>,
        review: PortfolioPerformanceReview,
        marketRegime: MarketRegimeSnapshot?,
        asOfDate: LocalDate = AShareTradingCalendar.nowShanghai().toLocalDate(),
        announcementDigestsBySymbol: Map<String, StockAnnouncementDigest> = emptyMap()
    ): PortfolioHealthReport {
        val openPositions = positions.filter { it.quantity > 0 }
        val totalAsset = portfolio.totalAsset.coerceAtLeast(1.0)
        val positionRatioPct = AShareTradingRules.round2((portfolio.positionMarketValue / totalAsset) * 100.0)
            .coerceIn(0.0, 100.0)
        val regimeSuggestedCap = marketRegime?.suggestedMaxPositionPct
            ?: (portfolio.riskConfig.maxTotalPositionRatio * 100.0).roundToInt().coerceIn(20, 95)

        val singleCapPct = (portfolio.riskConfig.maxSingleStockRatio * 100.0).coerceAtMost(35.0)
        val alerts = mutableListOf<HealthAlertItem>()

        // 计算每只持仓的持有交易日数（按该标的当前持仓段最早一笔买入成交估算）
        val earliestOpenBuyBySymbol = computeHoldingStartDateBySymbol(fills, openPositions)

        val positionHealths = openPositions.map { pos ->
            val weightPct = AShareTradingRules.round2(
                if (pos.weightRatio > 0.0) pos.weightRatio * 100.0
                else (pos.marketValue / totalAsset) * 100.0
            )
            val pnlPct = AShareTradingRules.round2(pos.unrealizedPnlPct)
            val holdingDays = earliestOpenBuyBySymbol[pos.symbol]?.let { startDate ->
                AShareTradingCalendar.tradingDaysBetween(startDate, asOfDate).coerceAtLeast(0)
            } ?: 0

            var score = 100
            val tags = mutableListOf<String>()
            val adviceParts = mutableListOf<String>()
            var severity = HealthStatusLevel.HEALTHY

            // 1. 止损与浮亏警戒
            when {
                pnlPct <= -8.0 -> {
                    score -= 35
                    severity = HealthStatusLevel.WARNING
                    tags += "触及止损线"
                    adviceParts += "浮亏 ${String.format("%.2f%%", pnlPct)} 已达警戒线，建议优先复核止损纪律"
                }
                pnlPct <= -4.0 -> {
                    score -= 15
                    if (severity == HealthStatusLevel.HEALTHY) severity = HealthStatusLevel.ATTENTION
                    tags += "回撤偏大"
                    adviceParts += "浮亏 ${String.format("%.2f%%", pnlPct)}，关注关键均线支撑"
                }
                pnlPct >= 10.0 -> {
                    score = (score + 5).coerceAtMost(100)
                    tags += "浮盈可移止盈"
                    adviceParts += "已有 ${String.format("+%.2f%%", pnlPct)} 浮盈，可上移保护止盈位"
                }
            }

            // 2. 单票集中度
            when {
                weightPct > singleCapPct + 1.0 -> {
                    score -= 20
                    severity = HealthStatusLevel.WARNING
                    tags += "单票超配"
                    adviceParts += "单票占比 ${String.format("%.1f%%", weightPct)} 超过建议上限 ${singleCapPct.roundToInt()}%"
                }
                weightPct >= 28.0 -> {
                    score -= 10
                    if (severity == HealthStatusLevel.HEALTHY) severity = HealthStatusLevel.ATTENTION
                    tags += "仓位集中"
                    adviceParts += "单票权重 ${String.format("%.1f%%", weightPct)} 偏重，注意波动风险"
                }
            }

            // 3. AI 最新信号已看空但仍持有
            if (pos.latestAiAction.equals("SELL", ignoreCase = true)) {
                score -= 25
                severity = HealthStatusLevel.WARNING
                tags += "AI已看空"
                adviceParts += "最新 AI 信号为卖出，建议核查是否应执行减仓/止损"
            }

            // 4. 长期横盘僵尸仓
            if (holdingDays >= 15 && pnlPct in -3.0..2.0) {
                score -= 12
                if (severity == HealthStatusLevel.HEALTHY) severity = HealthStatusLevel.ATTENTION
                tags += "横盘低效"
                adviceParts += "已持有 $holdingDays 个交易日仍窄幅滞涨，评估换股资金效率"
            }

            // 5. 行情质量
            if (pos.priceDataStatus != DataQualityStatus.NORMAL) {
                score -= 5
                tags += "估值待刷新"
            }

            // 6. 近 14 日公告排雷（致命硬雷 -30 分置顶预警，负面关注 -10 分提示）
            val annDigest = announcementDigestsBySymbol[pos.symbol]
            var annLevel: AnnouncementRiskLevel? = null
            var annTag: String? = null
            when (annDigest?.highestRisk14d) {
                AnnouncementRiskLevel.FATAL -> {
                    val tagLabel = annDigest.highestRiskTag14d?.takeIf { it.isNotBlank() } ?: "硬雷公告"
                    annLevel = AnnouncementRiskLevel.FATAL
                    annTag = tagLabel
                    score -= 30
                    severity = HealthStatusLevel.WARNING
                    tags.add(0, "公告:$tagLabel")
                    val firstAlert = annDigest.fatalAlerts14d.firstOrNull() ?: tagLabel
                    adviceParts.add(0, "近14日触发高危公告（$firstAlert），禁止加仓并优先评估止损退出")
                }
                AnnouncementRiskLevel.WARNING -> {
                    val tagLabel = annDigest.highestRiskTag14d?.takeIf { it.isNotBlank() } ?: "负面公告"
                    annLevel = AnnouncementRiskLevel.WARNING
                    annTag = tagLabel
                    score -= 10
                    if (severity == HealthStatusLevel.HEALTHY) severity = HealthStatusLevel.ATTENTION
                    tags.add(0, "公告:$tagLabel")
                    val firstWarn = annDigest.warningAlerts14d.firstOrNull() ?: tagLabel
                    adviceParts += "近14日存在负面公告（$firstWarn），注意事件波动"
                }
                else -> Unit
            }

            if (tags.isEmpty()) {
                tags += "结构健康"
            }
            val finalPosScore = score.coerceIn(0, 100)
            val resolvedSeverity = when {
                severity == HealthStatusLevel.WARNING || finalPosScore < 55 -> HealthStatusLevel.WARNING
                severity == HealthStatusLevel.ATTENTION || finalPosScore < 78 -> HealthStatusLevel.ATTENTION
                else -> HealthStatusLevel.HEALTHY
            }
            val advice = adviceParts.firstOrNull()
                ?: "仓位与盈亏结构正常（持有 $holdingDays 交易日），继续按既定纪律跟踪。"

            PositionHealthItem(
                symbol = pos.symbol,
                stockName = pos.stockName,
                status = resolvedSeverity,
                healthScore = finalPosScore,
                weightPct = weightPct,
                unrealizedPnlPct = pnlPct,
                holdingTradingDays = holdingDays,
                tags = tags.take(3),
                advice = advice,
                announcementRiskLevel = annLevel,
                announcementRiskTag = annTag
            )
        }.sortedWith(compareBy<PositionHealthItem> { it.healthScore }.thenByDescending { it.weightPct })

        // 空仓专项评估：结合市场环境区分“主动避险”与“牛市踏空”
        if (openPositions.isEmpty()) {
            val regime = marketRegime?.regime ?: MarketRegimeLevel.UNKNOWN
            val (emptyScore, emptyStatus, emptySummary) = when (regime) {
                MarketRegimeLevel.EXTREME_RISK_OFF, MarketRegimeLevel.WEAK_DEFENSIVE -> Triple(
                    95,
                    HealthStatusLevel.HEALTHY,
                    "当前大盘处于${regime.uiLabel}阶段，空仓现金保护本金非常健康。"
                )
                MarketRegimeLevel.BULL_OFFENSIVE -> Triple(
                    76,
                    HealthStatusLevel.ATTENTION,
                    "当前大盘处于多头进攻阶段，账户处于空仓状态，可关注回踩买点避免踏空。"
                )
                else -> Triple(
                    88,
                    HealthStatusLevel.HEALTHY,
                    "当前空仓观望，资金充裕（建议总仓位上限 $regimeSuggestedCap%），等待高确定性机会。"
                )
            }
            if (regime == MarketRegimeLevel.BULL_OFFENSIVE) {
                alerts += HealthAlertItem(
                    code = "BULL_CASH_DRAG",
                    severity = HealthStatusLevel.ATTENTION,
                    title = "多头环境空仓观望",
                    detail = "三大指数偏强（建议上限 $regimeSuggestedCap%），可结合 AI 选股择机分批建仓。"
                )
            }
            return PortfolioHealthReport(
                overallScore = emptyScore,
                status = emptyStatus,
                statusLabel = emptyStatus.uiLabel,
                positionRatioPct = 0.0,
                suggestedMaxPositionPct = regimeSuggestedCap,
                maxSingleWeightPct = 0.0,
                top3WeightPct = 0.0,
                openPositionCount = 0,
                warningPositionCount = 0,
                summary = emptySummary,
                alerts = alerts,
                positionHealths = emptyList()
            )
        }

        val sortedWeights = positionHealths.map { it.weightPct }.sortedDescending()
        val maxSingleWeightPct = sortedWeights.firstOrNull() ?: 0.0
        val top3WeightPct = AShareTradingRules.round2(sortedWeights.take(3).sum()).coerceAtMost(100.0)
        val warningPositions = positionHealths.filter { it.status == HealthStatusLevel.WARNING }

        var overallScore = 100

        // 组合级检查 0：持仓命中 14 日致命公告硬雷（置顶预警）
        positionHealths.filter { it.announcementRiskLevel == AnnouncementRiskLevel.FATAL }.forEach { fatalPos ->
            overallScore -= 15
            alerts += HealthAlertItem(
                code = "ANNOUNCEMENT_FATAL_${fatalPos.symbol}",
                severity = HealthStatusLevel.WARNING,
                title = "${fatalPos.stockName} 公告硬雷（${fatalPos.announcementRiskTag ?: "高危"}）",
                detail = fatalPos.advice,
                symbol = fatalPos.symbol
            )
        }

        // 组合级检查 1：总仓位 vs 市场环境建议上限
        if (positionRatioPct > regimeSuggestedCap + 8.0) {
            val over = AShareTradingRules.round2(positionRatioPct - regimeSuggestedCap)
            val isDefensiveRegime = marketRegime?.regime == MarketRegimeLevel.WEAK_DEFENSIVE ||
                marketRegime?.regime == MarketRegimeLevel.EXTREME_RISK_OFF
            overallScore -= if (isDefensiveRegime) 22 else 12
            alerts += HealthAlertItem(
                code = "REGIME_OVEREXPOSED",
                severity = if (isDefensiveRegime) HealthStatusLevel.WARNING else HealthStatusLevel.ATTENTION,
                title = if (isDefensiveRegime) "弱势环境仓位偏高" else "总仓位超出环境建议",
                detail = "当前总仓位 ${String.format("%.1f%%", positionRatioPct)}，高于${marketRegime?.regimeLabel ?: "当前"}建议上限 $regimeSuggestedCap%（超出 ${String.format("%.1f%%", over)}）。"
            )
        }

        // 组合级检查 2：单票过度集中
        if (maxSingleWeightPct > singleCapPct + 1.0) {
            val heaviest = positionHealths.maxByOrNull { it.weightPct }
            overallScore -= 15
            alerts += HealthAlertItem(
                code = "SINGLE_CONCENTRATION",
                severity = HealthStatusLevel.WARNING,
                title = "单票仓位过度集中",
                detail = "${heaviest?.stockName ?: ""} 占比 ${String.format("%.1f%%", maxSingleWeightPct)}，建议分散持仓以降低单一标的黑天鹅风险。",
                symbol = heaviest?.symbol
            )
        } else if (maxSingleWeightPct >= 28.0) {
            val heaviest = positionHealths.maxByOrNull { it.weightPct }
            overallScore -= 8
            alerts += HealthAlertItem(
                code = "SINGLE_WEIGHT_HIGH",
                severity = HealthStatusLevel.ATTENTION,
                title = "第一大重仓占比偏高",
                detail = "${heaviest?.stockName ?: ""} 占比 ${String.format("%.1f%%", maxSingleWeightPct)}，关注其波动对净值影响。",
                symbol = heaviest?.symbol
            )
        }

        // 组合级检查 3：预警持仓扣分与置顶提示
        if (warningPositions.isNotEmpty()) {
            overallScore -= (warningPositions.size * 12).coerceAtMost(36)
            warningPositions.take(2).forEach { wp ->
                alerts += HealthAlertItem(
                    code = "POSITION_WARNING_${wp.symbol}",
                    severity = HealthStatusLevel.WARNING,
                    title = "${wp.stockName} ${wp.tags.firstOrNull() ?: "风险预警"}",
                    detail = wp.advice,
                    symbol = wp.symbol
                )
            }
        }

        // 组合级检查 4：组合历史最大回撤
        if (review.maxDrawdownPct >= 12.0) {
            overallScore -= 15
            alerts += HealthAlertItem(
                code = "DRAWDOWN_ELEVATED",
                severity = HealthStatusLevel.WARNING,
                title = "账户回撤偏大",
                detail = "历史最大回撤 ${String.format("%.2f%%", review.maxDrawdownPct)}，建议控制新开仓频率并严守止损。"
            )
        } else if (review.maxDrawdownPct >= 7.0) {
            overallScore -= 7
            alerts += HealthAlertItem(
                code = "DRAWDOWN_WATCH",
                severity = HealthStatusLevel.ATTENTION,
                title = "关注净值回撤",
                detail = "历史最大回撤 ${String.format("%.2f%%", review.maxDrawdownPct)}，注意仓位节奏。"
            )
        }

        val finalOverall = overallScore.coerceIn(0, 100)
        val overallStatus = when {
            finalOverall >= 78 && warningPositions.isEmpty() -> HealthStatusLevel.HEALTHY
            finalOverall >= 55 -> HealthStatusLevel.ATTENTION
            else -> HealthStatusLevel.WARNING
        }

        val summary = when (overallStatus) {
            HealthStatusLevel.HEALTHY ->
                "持仓结构健康（${openPositions.size} 只，总仓 ${String.format("%.1f%%", positionRatioPct)} / 环境上限 $regimeSuggestedCap%），暂无显著风险项。"
            HealthStatusLevel.ATTENTION ->
                "组合存在 ${alerts.size} 项需关注信号（总仓 ${String.format("%.1f%%", positionRatioPct)}，预警持仓 ${warningPositions.size} 只），建议按提示微调仓位。"
            HealthStatusLevel.WARNING ->
                "组合健康度偏低（$finalOverall 分，预警持仓 ${warningPositions.size} 只），建议优先处置止损/超配风险，暂缓激进加仓。"
        }

        return PortfolioHealthReport(
            overallScore = finalOverall,
            status = overallStatus,
            statusLabel = overallStatus.uiLabel,
            positionRatioPct = positionRatioPct,
            suggestedMaxPositionPct = regimeSuggestedCap,
            maxSingleWeightPct = maxSingleWeightPct,
            top3WeightPct = top3WeightPct,
            openPositionCount = openPositions.size,
            warningPositionCount = warningPositions.size,
            summary = summary,
            alerts = alerts.take(5),
            positionHealths = positionHealths
        )
    }

    private fun computeHoldingStartDateBySymbol(
        fills: List<PaperFillRecord>,
        openPositions: List<PaperPositionRecord>
    ): Map<String, LocalDate> {
        val openSymbols = openPositions.map { it.symbol }.toSet()
        val result = mutableMapOf<String, LocalDate>()
        val fillsBySymbol = fills.filter { it.symbol in openSymbols }
            .groupBy { it.symbol }

        for ((symbol, symFills) in fillsBySymbol) {
            // 按时间正序重放，定位当前未清仓持仓段的起始买入日期
            val ordered = symFills.sortedWith(compareBy<PaperFillRecord> { it.tradeDate }.thenBy { it.filledAt })
            var runningQty = 0
            var segmentStartDate: String? = null
            for (fill in ordered) {
                if (fill.side == OrderSide.BUY) {
                    if (runningQty == 0) segmentStartDate = fill.tradeDate
                    runningQty += fill.filledQuantity
                } else {
                    runningQty = (runningQty - fill.filledQuantity).coerceAtLeast(0)
                    if (runningQty == 0) segmentStartDate = null
                }
            }
            val parsed = segmentStartDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            if (parsed != null) result[symbol] = parsed
        }
        return result
    }
}

/**
 * 服务端有状态缓存门面：
 * - 市场环境快照（3 大指数）自带 5 分钟内存缓存与并发拉取，保证看板与策略切换零额外卡顿；
 * - 持仓健康度纯本地计算（<1ms），实时准确。
 */
class MarketRegimeAndHealthService(
    private val marketGateway: MarketDataGateway,
    private val clockProvider: () -> ZonedDateTime = { AShareTradingCalendar.nowShanghai() },
    private val cacheTtlMs: Long = 5 * 60_000L
) {
    private data class CachedRegime(
        val snapshot: MarketRegimeSnapshot,
        val fetchedAtMs: Long
    )

    private val isoFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ssXXX")
    private val cache = ConcurrentHashMap<String, CachedRegime>()

    fun getCachedRegimeOrNull(tradeDate: String? = null): MarketRegimeSnapshot? {
        val key = tradeDate?.trim().orEmpty()
        val hit = cache[key] ?: return null
        return if (System.currentTimeMillis() - hit.fetchedAtMs <= cacheTtlMs) hit.snapshot else null
    }

    suspend fun getMarketRegime(
        asOfDate: String? = null,
        forceRefresh: Boolean = false
    ): MarketRegimeSnapshot {
        val key = asOfDate?.trim().orEmpty()
        val nowMs = System.currentTimeMillis()
        if (!forceRefresh) {
            val hit = cache[key]
            if (hit != null && nowMs - hit.fetchedAtMs <= cacheTtlMs) {
                return hit.snapshot
            }
        }

        val barsMap = coroutineScope {
            MarketRegimeEngine.TRACKED_INDICES.map { idx ->
                async {
                    val bars = withTimeoutOrNull(4_500L) {
                        runCatching { marketGateway.getBenchmarkBars(secId = idx.secId, limit = 90) }
                            .getOrDefault(emptyList())
                    }.orEmpty()
                    idx.secId to bars
                }
            }.awaitAll().toMap()
        }

        val nowIso = clockProvider().withZoneSameInstant(AShareTradingCalendar.ZONE_SHANGHAI).format(isoFmt)
        val evaluated = MarketRegimeEngine.evaluate(
            barsBySecId = barsMap,
            asOfDate = asOfDate?.trim()?.takeIf { it.isNotBlank() },
            computedAt = nowIso
        )
        if (evaluated.indices.isNotEmpty()) {
            cache[key] = CachedRegime(evaluated, System.currentTimeMillis())
        }
        return evaluated
    }

    fun evaluatePortfolioHealth(
        portfolio: PaperPortfolioRecord,
        positions: List<PaperPositionRecord>,
        fills: List<PaperFillRecord>,
        review: PortfolioPerformanceReview,
        marketRegime: MarketRegimeSnapshot?,
        announcementDigestsBySymbol: Map<String, StockAnnouncementDigest> = emptyMap()
    ): PortfolioHealthReport {
        val today = clockProvider().withZoneSameInstant(AShareTradingCalendar.ZONE_SHANGHAI).toLocalDate()
        return PortfolioHealthEngine.evaluate(
            portfolio = portfolio,
            positions = positions,
            fills = fills,
            review = review,
            marketRegime = marketRegime,
            asOfDate = today,
            announcementDigestsBySymbol = announcementDigestsBySymbol
        )
    }
}
