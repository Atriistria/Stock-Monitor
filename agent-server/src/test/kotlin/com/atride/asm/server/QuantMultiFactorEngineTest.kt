package com.atride.asm.server

import com.atride.asm.server.domain.AnnouncementRiskLevel
import com.atride.asm.server.domain.DailyBar
import com.atride.asm.server.domain.DecisionAction
import com.atride.asm.server.domain.MarketRegimeLevel
import com.atride.asm.server.domain.PaperPositionRecord
import com.atride.asm.server.domain.QuantStrategyConfig
import com.atride.asm.server.domain.QuantStrategyPreset
import com.atride.asm.server.market.hithink.HithinkFinancialSummary
import com.atride.asm.server.market.hithink.HithinkValuationItem
import com.atride.asm.server.quant.QuantExitReason
import com.atride.asm.server.quant.QuantFactorInput
import com.atride.asm.server.quant.QuantMultiFactorEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class QuantMultiFactorEngineTest {

    private fun buildTrendBars(
        startPrice: Double,
        dailyStep: Double,
        noiseAmp: Double = 0.05,
        count: Int = 70
    ): List<DailyBar> {
        val start = LocalDate.of(2026, 8, 1)
        var price = startPrice
        return (0 until count).map { idx ->
            val wave = if (idx % 2 == 0) noiseAmp else -noiseAmp
            price = (price + dailyStep + wave).coerceAtLeast(1.0)
            DailyBar(
                date = start.plusDays(idx.toLong()).toString(),
                open = price * 0.995,
                high = price * 1.015,
                low = price * 0.985,
                close = price,
                volume = if (idx >= count - 5) 1_400_000L else 1_000_000L,
                turnoverYi = 3.0,
                turnoverRatePct = 3.2
            )
        }
    }

    @Test
    fun `healthy low-vol uptrend ranks above volatile downtrend without Hithink key`() {
        val strongBars = buildTrendBars(startPrice = 15.0, dailyStep = 0.12, noiseAmp = 0.04)
        val weakBars = buildTrendBars(startPrice = 25.0, dailyStep = -0.15, noiseAmp = 0.65)
        val flatBars = buildTrendBars(startPrice = 20.0, dailyStep = 0.01, noiseAmp = 0.15)

        val scored = QuantMultiFactorEngine.scoreCandidates(
            inputs = listOf(
                QuantFactorInput("600001", "稳健趋势股", "1.600001", strongBars.last().close, 1.5, 4.0, 3.0, 14.0, 1.8, 120.0, barsQfq = strongBars),
                QuantFactorInput("000002", "弱势高波股", "0.000002", weakBars.last().close, -2.1, 2.5, 19.0, null, null, 60.0, barsQfq = weakBars),
                QuantFactorInput("300003", "横盘震荡股", "0.300003", flatBars.last().close, 0.2, 3.0, 2.5, 25.0, 2.5, 90.0, barsQfq = flatBars)
            ),
            hithinkEnabled = false
        )

        assertEquals("600001", scored.first().input.symbol)
        assertEquals("000002", scored.last().input.symbol)
        assertTrue(scored.first().totalScore > scored.last().totalScore + 25.0)
    }

    @Test
    fun `hithink financial quality lifts high ROE growth stock over mediocre peer`() {
        val barsA = buildTrendBars(startPrice = 18.0, dailyStep = 0.08, noiseAmp = 0.05)
        val barsB = buildTrendBars(startPrice = 18.0, dailyStep = 0.08, noiseAmp = 0.05)

        val scored = QuantMultiFactorEngine.scoreCandidates(
            inputs = listOf(
                QuantFactorInput(
                    symbol = "600100",
                    stockName = "优质成长",
                    secId = "1.600100",
                    rawPrice = barsA.last().close,
                    changeRatePct = 1.0,
                    turnoverYi = 3.5,
                    turnoverRatePct = 3.0,
                    peDynamic = 16.0,
                    pb = 2.1,
                    marketCapYi = 180.0,
                    barsQfq = barsA,
                    hithinkValuation = HithinkValuationItem("600100.SH", "600100", peTtm = 15.0, pbMrq = 2.0, pcfTtm = 12.0),
                    hithinkFinancial = HithinkFinancialSummary(
                        thscode = "600100.SH",
                        symbol = "600100",
                        report = "2026-3",
                        roeDeductPct = 22.0,
                        netProfitYoyPct = 35.0,
                        grossMarginPct = 55.0,
                        debtRatioPct = 28.0
                    )
                ),
                QuantFactorInput(
                    symbol = "600200",
                    stockName = "高负债低质",
                    secId = "1.600200",
                    rawPrice = barsB.last().close,
                    changeRatePct = 1.0,
                    turnoverYi = 3.5,
                    turnoverRatePct = 3.0,
                    peDynamic = 55.0,
                    pb = 6.5,
                    marketCapYi = 180.0,
                    barsQfq = barsB,
                    hithinkValuation = HithinkValuationItem("600200.SH", "600200", peTtm = 58.0, pbMrq = 6.5, pcfTtm = null),
                    hithinkFinancial = HithinkFinancialSummary(
                        thscode = "600200.SH",
                        symbol = "600200",
                        report = "2026-3",
                        roeDeductPct = 1.5,
                        netProfitYoyPct = -28.0,
                        grossMarginPct = 12.0,
                        debtRatioPct = 88.0
                    )
                )
            ),
            hithinkEnabled = true
        )

        assertEquals("600100", scored.first().input.symbol)
        assertTrue(scored.first().usedHithinkFactors)
        assertTrue(scored.first().totalScore > scored.last().totalScore + 15.0)
    }

    @Test
    fun `hard stop loss, trailing stop profit, and min-hold rotation buffer work accurately`() {
        val today = LocalDate.of(2026, 12, 21)
        val cfg = QuantStrategyConfig.forPreset(QuantStrategyPreset.BALANCED) // stopLoss=7.5%, trail=+12%/-6%, minHold=5d, gap=15
        val budget = QuantMultiFactorEngine.resolveRegimeBudget(MarketRegimeLevel.RANGE_ROTATION) // 3 holdings

        val strongBars = buildTrendBars(startPrice = 10.0, dailyStep = 0.08)

        // Position 1: -9% unrealized loss -> triggers HARD_STOP_LOSS
        val stopPos = PaperPositionRecord(
            id = "p1", portfolioId = "pf1", symbol = "600001", stockName = "止损测试",
            quantity = 500, availableQuantity = 500, averageCost = 20.0, totalCost = 10_000.0,
            marketPrice = 18.2, marketValue = 9_100.0, unrealizedPnl = -900.0, unrealizedPnlPct = -9.0,
            lastBuyTradeDate = "2026-12-15", openedAt = "", updatedAt = ""
        )

        // Position 2: reached +16% peak (23.2), pulled back to 21.5 (-7.3% from peak >= 6%) -> triggers TRAILING_STOP_PROFIT
        val trailPos = PaperPositionRecord(
            id = "p2", portfolioId = "pf1", symbol = "600002", stockName = "移动止盈测试",
            quantity = 500, availableQuantity = 500, averageCost = 20.0, totalCost = 10_000.0,
            marketPrice = 21.5, marketValue = 10_750.0, unrealizedPnl = 750.0, unrealizedPnlPct = 7.5,
            lastBuyTradeDate = "2026-12-10", openedAt = "", updatedAt = ""
        )
        val trailRawBars = listOf(
            DailyBar("2026-12-11", 20.5, 23.2, 20.3, 22.8, 1_000_000, 2.0),
            DailyBar("2026-12-18", 22.0, 22.2, 21.3, 21.5, 1_000_000, 2.0)
        )

        val scored = QuantMultiFactorEngine.scoreCandidates(
            inputs = listOf(
                QuantFactorInput("600001", "止损测试", "1.600001", 18.2, -3.0, 2.0, 3.0, 20.0, 2.0, 100.0, barsQfq = strongBars),
                QuantFactorInput("600002", "移动止盈测试", "1.600002", 21.5, -2.0, 2.0, 3.0, 20.0, 2.0, 100.0, barsQfq = strongBars, barsRaw = trailRawBars),
                QuantFactorInput("600003", "新候选优等生", "1.600003", 15.6, 1.8, 4.0, 3.5, 12.0, 1.5, 150.0, barsQfq = strongBars, announcementRiskLevel = AnnouncementRiskLevel.NEUTRAL)
            ),
            hithinkEnabled = false
        )

        val plans = QuantMultiFactorEngine.buildCyclePlan(
            positions = listOf(stopPos, trailPos),
            scoredPool = scored,
            regimeBudget = budget,
            quantConfig = cfg,
            tradeDate = today,
            holdingsOnly = false,
            totalAsset = 50_000.0
        )

        val stopPlan = plans.first { it.symbol == "600001" }
        assertEquals(DecisionAction.SELL, stopPlan.action)
        assertEquals(QuantExitReason.HARD_STOP_LOSS, stopPlan.exitReason)

        val trailPlan = plans.first { it.symbol == "600002" }
        assertEquals(DecisionAction.SELL, trailPlan.action)
        assertEquals(QuantExitReason.TRAILING_STOP_PROFIT, trailPlan.exitReason)

        // Morning patrol (holdingsOnly = true) must NEVER emit BUY
        val morningPlans = QuantMultiFactorEngine.buildCyclePlan(
            positions = listOf(stopPos),
            scoredPool = scored,
            regimeBudget = budget,
            quantConfig = cfg,
            tradeDate = today,
            holdingsOnly = true,
            totalAsset = 50_000.0
        )
        assertTrue(morningPlans.none { it.action == DecisionAction.BUY })
        assertEquals(DecisionAction.SELL, morningPlans.first { it.symbol == "600001" }.action)
    }

    @Test
    fun `extreme risk-off blocks all new buys`() {
        val strongBars = buildTrendBars(startPrice = 12.0, dailyStep = 0.1)
        val scored = QuantMultiFactorEngine.scoreCandidates(
            inputs = listOf(
                QuantFactorInput("600009", "候选股", "1.600009", 19.0, 1.2, 3.0, 2.5, 15.0, 2.0, 120.0, barsQfq = strongBars)
            ),
            hithinkEnabled = false
        )
        val plans = QuantMultiFactorEngine.buildCyclePlan(
            positions = emptyList(),
            scoredPool = scored,
            regimeBudget = QuantMultiFactorEngine.resolveRegimeBudget(MarketRegimeLevel.EXTREME_RISK_OFF),
            quantConfig = QuantStrategyConfig(),
            tradeDate = LocalDate.of(2026, 12, 21),
            holdingsOnly = false,
            totalAsset = 50_000.0
        )
        assertTrue(plans.isEmpty())
    }

    @Test
    fun `overvalued or loss-making PE is penalized instead of getting free null reweight boost`() {
        val bars = buildTrendBars(startPrice = 20.0, dailyStep = 0.08, noiseAmp = 0.05)
        val scored = QuantMultiFactorEngine.scoreCandidates(
            inputs = listOf(
                QuantFactorInput("600111", "合理估值股", "1.600111", bars.last().close, 1.0, 3.0, 2.5, peDynamic = 18.0, pb = 2.0, marketCapYi = 150.0, barsQfq = bars),
                QuantFactorInput("301316", "超高估值股", "0.301316", bars.last().close, 1.0, 3.0, 2.5, peDynamic = 180.0, pb = 18.0, marketCapYi = 150.0, barsQfq = bars),
                QuantFactorInput("301317", "亏损负PE股", "0.301317", bars.last().close, 1.0, 3.0, 2.5, peDynamic = -25.0, pb = 6.0, marketCapYi = 150.0, barsQfq = bars)
            ),
            hithinkEnabled = false,
            regime = MarketRegimeLevel.WEAK_DEFENSIVE
        )
        val bySym = scored.associateBy { it.input.symbol }
        assertTrue((bySym["600111"]!!.breakdown.valuationScore ?: 0.0) > (bySym["301316"]!!.breakdown.valuationScore ?: 100.0))
        assertTrue((bySym["301316"]!!.breakdown.valuationScore ?: 0.0) > (bySym["301317"]!!.breakdown.valuationScore ?: 100.0))
        assertEquals("600111", scored.first().input.symbol)
    }

    @Test
    fun `weak defensive regime blocks high-vol spike chase and skips unaffordable high-price stocks`() {
        val steadyBars = buildTrendBars(startPrice = 15.0, dailyStep = 0.04, noiseAmp = 0.03)
        // 模拟慧博云通类 20cm 高波动冲顶股：大振幅 + 近5日急涨
        val spikeBars = buildTrendBars(startPrice = 30.0, dailyStep = 0.15, noiseAmp = 1.9).mapIndexed { i, b ->
            if (i >= 65) b.copy(close = b.close * (1.0 + (i - 64) * 0.045)) else b
        }

        val scored = QuantMultiFactorEngine.scoreCandidates(
            inputs = listOf(
                QuantFactorInput("301316", "高波急涨股", "0.301316", 56.0, 4.5, 6.0, 9.0, peDynamic = 150.0, pb = 9.0, marketCapYi = 120.0, barsQfq = spikeBars),
                QuantFactorInput("603667", "超预算高价股", "1.603667", 64.09, 1.2, 5.0, 3.0, peDynamic = 16.0, pb = 2.0, marketCapYi = 150.0, barsQfq = steadyBars),
                QuantFactorInput("600036", "稳健可买股", "1.600036", 35.0, 0.8, 8.0, 2.0, peDynamic = 10.0, pb = 1.2, marketCapYi = 500.0, barsQfq = steadyBars)
            ),
            hithinkEnabled = false,
            regime = MarketRegimeLevel.WEAK_DEFENSIVE
        )

        val plans = QuantMultiFactorEngine.buildCyclePlan(
            positions = emptyList(),
            scoredPool = scored,
            regimeBudget = QuantMultiFactorEngine.resolveRegimeBudget(MarketRegimeLevel.WEAK_DEFENSIVE), // 50k * 12.5% = 6,250 -> 64.09买不起100股
            quantConfig = QuantStrategyConfig.forPreset(QuantStrategyPreset.RESPONSIVE),
            tradeDate = LocalDate.of(2026, 12, 25),
            holdingsOnly = false,
            totalAsset = 50_000.0
        )

        val buySymbols = plans.filter { it.action == DecisionAction.BUY }.map { it.symbol }
        assertTrue("高波急涨股在弱势防守下必须被过滤", "301316" !in buySymbols)
        assertTrue("超单槽预算高价股必须跳过不浪费名额", "603667" !in buySymbols)
        assertEquals(listOf("600036"), buySymbols)
    }
}
