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
}
