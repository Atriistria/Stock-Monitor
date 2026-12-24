package com.atride.asm.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class PositionOverlayModelsTest {

    private fun overlay(
        id: String,
        name: String,
        type: HoldingAccountType,
        qty: Int = 500,
        cost: Double = 20.0
    ) = StockHoldingOverlay(
        accountId = id,
        accountName = name,
        accountType = type,
        symbol = "600519",
        quantity = qty,
        availableQuantity = qty,
        averageCost = cost,
        marketPrice = 22.0,
        unrealizedPnl = (22.0 - cost) * qty,
        unrealizedPnlPct = ((22.0 - cost) / cost) * 100.0
    )

    @Test
    fun orderHoldingOverlays_prioritizesLiveAccountWhenNoPreferredContext() {
        val paperA = overlay("pf_a", "自主探索型", HoldingAccountType.PAPER_SIMULATION, qty = 800)
        val paperB = overlay("pf_b", "结构化均衡型", HoldingAccountType.PAPER_SIMULATION, qty = 300)
        val live = overlay("live_main", "个人实盘", HoldingAccountType.PERSONAL_LIVE, qty = 200)

        val ordered = orderHoldingOverlays(
            overlays = listOf(paperB, paperA, live),
            preferredAccountId = null
        )

        assertEquals(listOf("live_main", "pf_a", "pf_b"), ordered.map { it.accountId })
    }

    @Test
    fun orderHoldingOverlays_prioritizesExplicitPreferredPortfolioWhenClickedFromSimulation() {
        val paperA = overlay("pf_a", "自主探索型", HoldingAccountType.PAPER_SIMULATION, qty = 800)
        val paperB = overlay("pf_b", "结构化均衡型", HoldingAccountType.PAPER_SIMULATION, qty = 300)
        val live = overlay("live_main", "个人实盘", HoldingAccountType.PERSONAL_LIVE, qty = 200)

        val ordered = orderHoldingOverlays(
            overlays = listOf(paperA, live, paperB),
            preferredAccountId = "pf_b"
        )

        assertEquals(listOf("pf_b", "live_main", "pf_a"), ordered.map { it.accountId })
    }

    @Test
    fun orderHoldingOverlays_filtersZeroQtyInvalidCostAndDuplicates() {
        val valid = overlay("pf_a", "自主探索型", HoldingAccountType.PAPER_SIMULATION, qty = 500, cost = 25.0)
        val duplicate = overlay("pf_a", "自主探索型", HoldingAccountType.PAPER_SIMULATION, qty = 500, cost = 25.0)
        val zeroQty = overlay("pf_zero", "空仓", HoldingAccountType.PAPER_SIMULATION, qty = 0, cost = 25.0)
        val badCost = overlay("pf_bad", "异常成本", HoldingAccountType.PAPER_SIMULATION, qty = 200, cost = 0.0)

        val ordered = orderHoldingOverlays(
            overlays = listOf(zeroQty, badCost, valid, duplicate),
            preferredAccountId = null
        )

        assertEquals(1, ordered.size)
        assertEquals("pf_a", ordered.first().accountId)
    }

    private fun bar(
        date: String,
        open: Double,
        high: Double,
        low: Double,
        close: Double,
        volume: Long
    ) = CandleBar(
        date = date,
        open = open,
        high = high,
        low = low,
        close = close,
        volume = volume,
        turnover = 0.0,
        amplitude = 0.0,
        changeRate = 0.0,
        changeAmount = 0.0,
        turnoverRate = 0.0
    )

    @Test
    fun aggregateTradeMarkers_mergesSameDayBuySellIntoT_andComputesWeightedAvg() {
        val candles = listOf(
            bar("2026-12-16", 70.0, 72.0, 69.5, 71.5, 1000L),
            bar("2026-12-17", 71.5, 75.0, 71.0, 74.5, 1200L),
            bar("2026-12-18", 74.5, 79.0, 74.0, 78.6, 1500L)
        )
        val trades = listOf(
            StockTradeMark("t1", "live", "我的实盘", HoldingAccountType.PERSONAL_LIVE, "002594", TradeMarkerSide.BUY, "2026-12-16", 71.0, 100),
            StockTradeMark("t2", "live", "我的实盘", HoldingAccountType.PERSONAL_LIVE, "002594", TradeMarkerSide.BUY, "2026-12-16", 72.0, 300),
            StockTradeMark("t3", "live", "我的实盘", HoldingAccountType.PERSONAL_LIVE, "002594", TradeMarkerSide.BUY, "2026-12-17", 73.0, 100),
            StockTradeMark("t4", "live", "我的实盘", HoldingAccountType.PERSONAL_LIVE, "002594", TradeMarkerSide.SELL, "2026-12-17", 74.8, 100, realizedPnl = 170.0),
            StockTradeMark("t5", "live", "我的实盘", HoldingAccountType.PERSONAL_LIVE, "002594", TradeMarkerSide.SELL, "2026-12-18", 78.6, 400, realizedPnl = 2700.0)
        )

        val map = aggregateTradeMarkersForCandles(candles, trades, TradeCandleMatchMode.DAILY)
        assertEquals(3, map.size)

        val day0 = map[0]!!
        assertEquals(TradeMarkerSide.BUY, day0.kind)
        assertEquals("B", day0.kind.badgeLetter)
        assertEquals(400, day0.buyQuantity)
        assertEquals(71.75, day0.buyAvgPrice!!, 1e-6)

        val day1 = map[1]!!
        assertEquals(TradeMarkerSide.BOTH, day1.kind)
        assertEquals("T", day1.kind.badgeLetter)
        assertEquals(100, day1.buyQuantity)
        assertEquals(100, day1.sellQuantity)

        val day2 = map[2]!!
        assertEquals(TradeMarkerSide.SELL, day2.kind)
        assertEquals("S", day2.kind.badgeLetter)
        assertEquals(2700.0, day2.realizedPnl, 1e-6)
    }

    @Test
    fun aggregateTradeMarkers_mapsWeeklyAndMonthlyPeriodsAccurately() {
        val weekly = listOf(
            bar("2026-12-11", 70.0, 72.0, 69.0, 71.0, 5000L),
            bar("2026-12-18", 71.0, 79.0, 70.5, 78.5, 8000L)
        )
        val trades = listOf(
            StockTradeMark("w1", "pf1", "量化", HoldingAccountType.PAPER_SIMULATION, "002594", TradeMarkerSide.BUY, "2026-12-15", 71.34, 200),
            StockTradeMark("w2", "pf1", "量化", HoldingAccountType.PAPER_SIMULATION, "002594", TradeMarkerSide.SELL, "2026-12-18", 78.69, 200, realizedPnl = 1460.0)
        )
        val weekMap = aggregateTradeMarkersForCandles(weekly, trades, TradeCandleMatchMode.WEEKLY)
        assertEquals(1, weekMap.size)
        assertEquals(TradeMarkerSide.BOTH, weekMap[1]!!.kind)

        val monthly = listOf(
            bar("2026-11-30", 65.0, 70.0, 64.0, 69.0, 20000L),
            bar("2026-12-24", 69.0, 79.0, 68.5, 77.0, 25000L)
        )
        val monthMap = aggregateTradeMarkersForCandles(monthly, trades, TradeCandleMatchMode.MONTHLY)
        assertEquals(1, monthMap.size)
        assertEquals(TradeMarkerSide.BOTH, monthMap[1]!!.kind)
    }
}
