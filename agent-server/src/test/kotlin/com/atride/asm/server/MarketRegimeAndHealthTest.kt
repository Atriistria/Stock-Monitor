package com.atride.asm.server

import com.atride.asm.server.analytics.MarketRegimeAndHealthService
import com.atride.asm.server.analytics.MarketRegimeEngine
import com.atride.asm.server.analytics.PortfolioHealthEngine
import com.atride.asm.server.domain.AShareTradingCalendar
import com.atride.asm.server.domain.DailyBar
import com.atride.asm.server.domain.DataQualityStatus
import com.atride.asm.server.domain.HealthStatusLevel
import com.atride.asm.server.domain.MarketRegimeLevel
import com.atride.asm.server.domain.OrderSide
import com.atride.asm.server.domain.PaperFillRecord
import com.atride.asm.server.domain.PaperPortfolioRecord
import com.atride.asm.server.domain.PaperPositionRecord
import com.atride.asm.server.domain.PortfolioPerformanceReview
import com.atride.asm.server.market.MarketDataGateway
import com.atride.asm.server.market.StockQuoteDetail
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger

class MarketRegimeAndHealthTest {

    private fun buildTrendBars(
        startClose: Double,
        dailyPctChange: Double,
        count: Int = 75
    ): List<DailyBar> {
        var date = LocalDate.of(2026, 8, 1)
        var close = startClose
        val out = mutableListOf<DailyBar>()
        repeat(count) {
            while (!AShareTradingCalendar.isTradingDay(date)) {
                date = date.plusDays(1)
            }
            val nextClose = close * (1.0 + dailyPctChange / 100.0)
            out += DailyBar(
                date = date.toString(),
                open = close,
                high = maxOf(close, nextClose) * 1.005,
                low = minOf(close, nextClose) * 0.995,
                close = nextClose,
                volume = 1_000_000L,
                turnoverYi = 3000.0,
                amplitudePct = 1.5,
                changeRatePct = dailyPctChange,
                changeAmount = nextClose - close,
                turnoverRatePct = 1.0
            )
            close = nextClose
            date = date.plusDays(1)
        }
        return out
    }

    @Test
    fun marketRegime_classifiesBullWeakAndExtremeSelloffAccurately() {
        // 1. 多头进攻 + 创业板领涨
        val bull = MarketRegimeEngine.evaluate(
            barsBySecId = mapOf(
                "1.000300" to buildTrendBars(3600.0, 0.35),
                "1.000001" to buildTrendBars(3100.0, 0.30),
                "0.399006" to buildTrendBars(2000.0, 0.65)
            )
        )
        assertEquals(MarketRegimeLevel.BULL_OFFENSIVE, bull.regime)
        assertEquals(85, bull.suggestedMaxPositionPct)
        assertTrue(bull.trendScore >= 70)
        assertEquals("成长/中小盘占优", bull.styleBias)
        assertEquals(3, bull.indices.size)

        // 2. 弱势防守
        val weak = MarketRegimeEngine.evaluate(
            barsBySecId = mapOf(
                "1.000300" to buildTrendBars(4200.0, -0.25),
                "1.000001" to buildTrendBars(3400.0, -0.20),
                "0.399006" to buildTrendBars(2400.0, -0.35)
            )
        )
        assertEquals(MarketRegimeLevel.WEAK_DEFENSIVE, weak.regime)
        assertEquals(35, weak.suggestedMaxPositionPct)
        assertTrue(weak.trendScore in 15..41)

        // 3. 极端避险（连续急跌）
        val panic = MarketRegimeEngine.evaluate(
            barsBySecId = mapOf(
                "1.000300" to buildTrendBars(4200.0, -1.4),
                "1.000001" to buildTrendBars(3400.0, -1.2),
                "0.399006" to buildTrendBars(2400.0, -1.8)
            )
        )
        assertEquals(MarketRegimeLevel.EXTREME_RISK_OFF, panic.regime)
        assertEquals(15, panic.suggestedMaxPositionPct)
    }

    @Test
    fun portfolioHealth_flagsOverexposureStopLossConcentrationAndAiSell() {
        val weakRegime = MarketRegimeEngine.evaluate(
            barsBySecId = mapOf(
                "1.000300" to buildTrendBars(4200.0, -0.25)
            )
        )
        val pf = PaperPortfolioRecord(
            id = "pf-test",
            name = "测试组合",
            initialCash = 50_000.0,
            cashBalance = 10_000.0,
            positionMarketValue = 38_000.0,
            totalAsset = 48_000.0,
            createdAt = "2026-11-01",
            updatedAt = "2026-12-08"
        )
        val positions = listOf(
            PaperPositionRecord(
                id = "p1",
                portfolioId = pf.id,
                symbol = "300750",
                stockName = "宁德时代",
                secId = "0.300750",
                quantity = 100,
                availableQuantity = 100,
                averageCost = 220.0,
                totalCost = 22_000.0,
                marketPrice = 198.0,
                marketValue = 19_800.0,
                unrealizedPnl = -2_200.0,
                unrealizedPnlPct = -10.0,
                weightRatio = 19_800.0 / 48_000.0, // 41.25% -> 单票超配 + 触及止损线 + AI看空
                priceDataStatus = DataQualityStatus.NORMAL,
                lastPriceDate = "2026-12-08",
                latestAiAction = "SELL",
                latestAiDecisionDate = "2026-12-08",
                openedAt = "2026-11-20",
                updatedAt = "2026-12-08"
            ),
            PaperPositionRecord(
                id = "p2",
                portfolioId = pf.id,
                symbol = "600519",
                stockName = "贵州茅台",
                secId = "1.600519",
                quantity = 100,
                availableQuantity = 100,
                averageCost = 120.0,
                totalCost = 12_000.0,
                marketPrice = 121.2,
                marketValue = 12_120.0,
                unrealizedPnl = 120.0,
                unrealizedPnlPct = 1.0,
                weightRatio = 12_120.0 / 48_000.0, // 25.25% -> 非超配，但长期横盘低效
                priceDataStatus = DataQualityStatus.NORMAL,
                lastPriceDate = "2026-12-08",
                latestAiAction = "HOLD",
                latestAiDecisionDate = "2026-12-08",
                openedAt = "2026-11-10",
                updatedAt = "2026-12-08"
            )
        )
        val fills = listOf(
            PaperFillRecord(
                id = "f1",
                orderId = "o1",
                portfolioId = pf.id,
                decisionId = "d1",
                symbol = "600519",
                stockName = "贵州茅台",
                side = OrderSide.BUY,
                filledQuantity = 100,
                fillPrice = 180.0,
                grossAmount = 18_000.0,
                commission = 5.0,
                stampDuty = 0.0,
                transferFee = 0.2,
                totalFees = 5.2,
                netCashChange = -18_005.2,
                tradeDate = "2026-11-10",
                filledAt = "2026-11-10 09:35:00+08:00",
                marketDataSnapshotId = "snap-1",
                slippageRateUsed = 0.001
            )
        )
        val review = PortfolioPerformanceReview(
            portfolioId = pf.id,
            initialCash = 50_000.0,
            currentTotalAsset = 48_000.0,
            cumulativePnlCny = -2_000.0,
            cumulativeReturnPct = -4.0,
            dailyPnlCny = 0.0,
            dailyReturnPct = 0.0,
            maxDrawdownPct = 8.5,
            realizedPnlCny = 0.0,
            unrealizedPnlCny = -2_000.0,
            totalFeesCny = 5.2,
            totalFillCount = 1,
            completedTradeCount = 0,
            winningTradeCount = 0,
            losingTradeCount = 0
        )

        val health = PortfolioHealthEngine.evaluate(
            portfolio = pf,
            positions = positions,
            fills = fills,
            review = review,
            marketRegime = weakRegime,
            asOfDate = LocalDate.of(2026, 12, 8)
        )

        assertEquals(HealthStatusLevel.WARNING, health.status)
        assertTrue(health.overallScore < 55)
        assertTrue(health.alerts.any { it.code == "REGIME_OVEREXPOSED" })
        assertTrue(health.alerts.any { it.code == "SINGLE_CONCENTRATION" })
        assertEquals(1, health.warningPositionCount)

        val catl = health.positionHealths.first { it.symbol == "300750" }
        assertEquals(HealthStatusLevel.WARNING, catl.status)
        assertTrue(catl.tags.contains("触及止损线"))
        assertTrue(catl.tags.contains("AI已看空"))

        val moutai = health.positionHealths.first { it.symbol == "600519" }
        assertTrue(moutai.holdingTradingDays >= 15)
        assertTrue(moutai.tags.contains("横盘低效"))
    }

    @Test
    fun emptyPortfolioHealth_rewardsCashInWeakMarketAndNotesCashDragInBull() {
        val pf = PaperPortfolioRecord(
            id = "pf-empty",
            name = "空仓账户",
            initialCash = 50_000.0,
            cashBalance = 50_000.0,
            positionMarketValue = 0.0,
            totalAsset = 50_000.0,
            createdAt = "2026-12-01",
            updatedAt = "2026-12-08"
        )
        val emptyReview = PortfolioPerformanceReview(
            portfolioId = pf.id,
            initialCash = 50_000.0,
            currentTotalAsset = 50_000.0,
            cumulativePnlCny = 0.0,
            cumulativeReturnPct = 0.0,
            dailyPnlCny = 0.0,
            dailyReturnPct = 0.0,
            maxDrawdownPct = 0.0,
            realizedPnlCny = 0.0,
            unrealizedPnlCny = 0.0,
            totalFeesCny = 0.0,
            totalFillCount = 0,
            completedTradeCount = 0,
            winningTradeCount = 0,
            losingTradeCount = 0
        )
        val weakRegime = MarketRegimeEngine.evaluate(mapOf("1.000300" to buildTrendBars(4200.0, -0.3)))
        val bullRegime = MarketRegimeEngine.evaluate(mapOf("1.000300" to buildTrendBars(3600.0, 0.4)))

        val healthInWeak = PortfolioHealthEngine.evaluate(pf, emptyList(), emptyList(), emptyReview, weakRegime)
        assertEquals(HealthStatusLevel.HEALTHY, healthInWeak.status)
        assertTrue(healthInWeak.overallScore >= 90)

        val healthInBull = PortfolioHealthEngine.evaluate(pf, emptyList(), emptyList(), emptyReview, bullRegime)
        assertEquals(HealthStatusLevel.ATTENTION, healthInBull.status)
        assertTrue(healthInBull.alerts.any { it.code == "BULL_CASH_DRAG" })
    }

    @Test
    fun regimeService_cachesResultsWithinTtl() = runTest {
        val calls = AtomicInteger(0)
        val bars = buildTrendBars(3800.0, 0.3)
        val fakeGateway = object : MarketDataGateway {
            override suspend fun getStockQuote(symbol: String, secIdHint: String): StockQuoteDetail? = null
            override suspend fun getDailyBars(symbol: String, limit: Int, fqt: Int, secIdHint: String): List<DailyBar> = emptyList()
            override suspend fun getBenchmarkBars(secId: String, limit: Int): List<DailyBar> {
                calls.incrementAndGet()
                return bars
            }
        }
        val service = MarketRegimeAndHealthService(fakeGateway, cacheTtlMs = 60_000L)

        val first = service.getMarketRegime()
        val second = service.getMarketRegime()

        assertNotNull(first)
        assertEquals(first.regime, second.regime)
        assertEquals(3, calls.get()) // 3 indices fetched once, second call served 100% from cache
    }
}
