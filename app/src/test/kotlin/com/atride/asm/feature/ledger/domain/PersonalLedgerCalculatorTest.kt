package com.atride.asm.feature.ledger.domain

import com.atride.asm.core.model.MarketType
import com.atride.asm.core.model.PersonalAccount
import com.atride.asm.core.model.PersonalFeeConfig
import com.atride.asm.core.model.PersonalTradeSide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonalLedgerCalculatorTest {

    private val stdAccount = PersonalAccount(
        id = "personal_main",
        name = "我的实盘",
        cashBalance = 50_000.0,
        feeConfig = PersonalFeeConfig(
            commissionRate = 0.00025,
            minCommission = 5.0,
            stampDutyRate = 0.0005,
            transferFeeRate = 0.00001
        )
    )

    @Test
    fun calculateFee_handlesMinFiveYuan_exemptFive_etf_andSellStampDuty() {
        // 小额买单触发最低 5 元佣金 + 过户费 0.1 元
        val smallBuyFee = PersonalLedgerCalculator.calculateFee(
            side = PersonalTradeSide.BUY,
            amount = 10_000.0,
            feeConfig = stdAccount.feeConfig,
            marketType = MarketType.A_SHARE,
            symbol = "002594"
        )
        assertEquals(5.10, smallBuyFee, 0.001)

        // 卖单增加 0.05% 印花税（10000 * 0.0005 = 5.0）
        val smallSellFee = PersonalLedgerCalculator.calculateFee(
            side = PersonalTradeSide.SELL,
            amount = 10_000.0,
            feeConfig = stdAccount.feeConfig,
            marketType = MarketType.A_SHARE,
            symbol = "002594"
        )
        assertEquals(10.10, smallSellFee, 0.001)

        // ETF 卖出免印花税
        val etfSellFee = PersonalLedgerCalculator.calculateFee(
            side = PersonalTradeSide.SELL,
            amount = 10_000.0,
            feeConfig = stdAccount.feeConfig,
            marketType = MarketType.A_SHARE,
            symbol = "510300"
        )
        assertEquals(5.10, etfSellFee, 0.001)

        // 万1免五账户
        val exemptFee = PersonalLedgerCalculator.calculateFee(
            side = PersonalTradeSide.BUY,
            amount = 10_000.0,
            feeConfig = PersonalFeeConfig(commissionRate = 0.0001, minCommission = 0.0, stampDutyRate = 0.0005, transferFeeRate = 0.00001),
            marketType = MarketType.A_SHARE,
            symbol = "002594"
        )
        assertEquals(1.10, exemptFee, 0.001)
    }

    @Test
    fun buyAddAndPartialSell_keepsMovingWeightedAvgCostAndTracksRealizedPnl() {
        // 1. 首次建仓买入 200 股 @ 70.00（前日成交，可卖已解锁）
        val buy1 = PersonalLedgerCalculator.applyBuy(
            account = stdAccount,
            existingPosition = null,
            symbol = "002594",
            secId = "0.002594",
            stockName = "比亚迪",
            marketType = MarketType.A_SHARE,
            buyQuantity = 200,
            buyPrice = 70.0,
            feeOverride = 5.0,
            syncCash = true,
            tradeDate = "2026-12-16"
        )
        assertEquals(35_995.0, buy1.updatedAccount.cashBalance, 0.01)
        val pos1 = buy1.updatedPosition!!
        assertEquals(200, pos1.quantity)
        assertEquals(200, pos1.availableQuantity) // 非当日买入不锁 T+1
        assertEquals(70.025, pos1.averageCost, 0.0005)

        // 2. 加仓买入 200 股 @ 80.00（含费用 5 元）
        val buy2 = PersonalLedgerCalculator.applyBuy(
            account = buy1.updatedAccount,
            existingPosition = pos1,
            symbol = "002594",
            secId = "0.002594",
            stockName = "比亚迪",
            marketType = MarketType.A_SHARE,
            buyQuantity = 200,
            buyPrice = 80.0,
            feeOverride = 5.0,
            syncCash = true,
            tradeDate = "2026-12-17"
        )
        val pos2 = buy2.updatedPosition!!
        assertEquals(400, pos2.quantity)
        // (14005 + 16005) / 400 = 75.025
        assertEquals(75.025, pos2.averageCost, 0.0005)

        // 3. 部分卖出 200 股 @ 85.00（扣费 15 元）-> 移动加权平均法：剩余均价保持 75.025 不变！
        val sell1 = PersonalLedgerCalculator.applySell(
            account = buy2.updatedAccount,
            existingPosition = pos2,
            sellQuantity = 200,
            sellPrice = 85.0,
            feeOverride = 15.0,
            syncCash = true,
            tradeDate = "2026-12-18"
        )
        val posAfterSell = sell1.updatedPosition!!
        assertEquals(200, posAfterSell.quantity)
        assertEquals(75.025, posAfterSell.averageCost, 0.0005)
        // 净收入 = 17000 - 15 = 16985；卖出成本 = 200 * 75.025 = 15005；已实现盈亏 = +1980.00
        assertEquals(1980.0, sell1.tradeRecord.realizedPnl, 0.01)

        // 4. 清仓剩余 200 股 -> position 变为 null
        val sellAll = PersonalLedgerCalculator.applySell(
            account = sell1.updatedAccount,
            existingPosition = posAfterSell,
            sellQuantity = 200,
            sellPrice = 82.0,
            feeOverride = 14.0,
            syncCash = true,
            tradeDate = "2026-12-18"
        )
        assertNull(sellAll.updatedPosition)
        assertEquals("002594", sellAll.removedSymbol)
        assertTrue(sellAll.updatedAccount.cashBalance > 50_000.0)
    }

    @Test
    fun tPlusOneLockAndNextDayAutoUnlock_worksForAShares() {
        val today = PersonalLedgerCalculator.todayDateShanghai()
        val buyToday = PersonalLedgerCalculator.applyBuy(
            account = stdAccount,
            existingPosition = null,
            symbol = "300750",
            secId = "0.300750",
            stockName = "宁德时代",
            marketType = MarketType.A_SHARE,
            buyQuantity = 100,
            buyPrice = 200.0,
            feeOverride = 5.0,
            tradeDate = today
        )
        val lockedPos = buyToday.updatedPosition!!
        assertEquals(100, lockedPos.quantity)
        assertEquals(0, lockedPos.availableQuantity)

        // 次日自动解锁为全部可卖
        val unlocked = PersonalLedgerCalculator.unlockTPlusOneIfNeeded(lockedPos, todayDate = "2099-01-01")
        assertEquals(100, unlocked.availableQuantity)
    }

    @Test
    fun calibrationAndSummarize_overridesCleanlyAndComputesExposure() {
        val cashCal = PersonalLedgerCalculator.applyCashCalibration(stdAccount, 20_000.0, note = "对齐券商")
        val posCal = PersonalLedgerCalculator.applyPositionCalibration(
            account = cashCal.updatedAccount,
            symbol = "002594",
            secId = "0.002594",
            stockName = "比亚迪",
            marketType = MarketType.A_SHARE,
            newQuantity = 400,
            newAvailableQuantity = 400,
            newAverageCost = 72.0,
            existingPrice = 75.0,
            existingPrevClose = 74.0
        )
        val summary = PersonalLedgerCalculator.summarize(
            account = posCal.updatedAccount,
            positions = listOfNotNull(posCal.updatedPosition),
            totalRealizedPnl = 1200.0
        )
        assertEquals(30_000.0, summary.totalPositionValue, 0.01)
        assertEquals(50_000.0, summary.totalEquity, 0.01)
        assertEquals(60.0, summary.exposureRatioPct, 0.01)
        assertEquals(1_200.0, summary.totalUnrealizedPnl, 0.01)
        assertEquals(400.0, summary.todayPnl, 0.01)
        assertEquals(1_200.0, summary.totalRealizedPnl, 0.01)
    }
}
