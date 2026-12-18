package com.atride.asm.feature.ledger.domain

import com.atride.asm.core.model.MarketType
import com.atride.asm.core.model.PersonalAccount
import com.atride.asm.core.model.PersonalFeeConfig
import com.atride.asm.core.model.PersonalLedgerSummary
import com.atride.asm.core.model.PersonalPosition
import com.atride.asm.core.model.PersonalTradeRecord
import com.atride.asm.core.model.PersonalTradeSide
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlin.math.roundToLong

data class LedgerMutationResult(
    val updatedAccount: PersonalAccount,
    val updatedPosition: PersonalPosition?,
    val removedSymbol: String?,
    val tradeRecord: PersonalTradeRecord
)

/**
 * 个人实盘账本纯函数账务引擎（移动加权平均成本法）：
 * - 买入：含手续费计入持仓总成本并重算加权均价，A 股当日买入冻结 T+1 可卖股数；
 * - 部分卖出：保持剩余股份均价不变，将卖出部分净盈亏单独计入已实现盈亏；
 * - 校准：直接覆写资金或持仓快照，生成审计记录以便随时对齐券商 App 真实数字。
 */
object PersonalLedgerCalculator {

    private val SHANGHAI_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")

    fun todayDateShanghai(): String = LocalDate.now(SHANGHAI_ZONE).toString()

    fun round2(value: Double): Double =
        if (!value.isFinite()) 0.0 else (value * 100.0).roundToLong() / 100.0

    fun round4(value: Double): Double =
        if (!value.isFinite()) 0.0 else (value * 10000.0).roundToLong() / 10000.0

    fun isLikelyEtf(symbol: String, marketType: MarketType): Boolean {
        if (marketType != MarketType.A_SHARE) return false
        val clean = symbol.trim()
        return clean.startsWith("51") || clean.startsWith("56") || clean.startsWith("58") ||
            clean.startsWith("15") || clean.startsWith("16")
    }

    fun calculateFee(
        side: PersonalTradeSide,
        amount: Double,
        feeConfig: PersonalFeeConfig,
        marketType: MarketType = MarketType.A_SHARE,
        symbol: String = ""
    ): Double {
        if (!amount.isFinite() || amount <= 0.0) return 0.0
        if (side != PersonalTradeSide.BUY && side != PersonalTradeSide.SELL) return 0.0

        val rawCommission = amount * feeConfig.commissionRate.coerceAtLeast(0.0)
        val commission = maxOf(rawCommission, feeConfig.minCommission.coerceAtLeast(0.0))
        val transferFee = if (marketType == MarketType.A_SHARE) {
            amount * feeConfig.transferFeeRate.coerceAtLeast(0.0)
        } else {
            0.0
        }
        val stampDuty = if (
            side == PersonalTradeSide.SELL &&
            marketType == MarketType.A_SHARE &&
            !isLikelyEtf(symbol, marketType)
        ) {
            amount * feeConfig.stampDutyRate.coerceAtLeast(0.0)
        } else {
            0.0
        }
        return round2(commission + transferFee + stampDuty)
    }

    /**
     * 若 A 股持仓上次买入日期早于今日，自动将可卖数量解锁为总持仓数量（T+1 自动解锁）。
     */
    fun unlockTPlusOneIfNeeded(
        position: PersonalPosition,
        todayDate: String = todayDateShanghai()
    ): PersonalPosition {
        if (position.marketType != MarketType.A_SHARE) {
            return if (position.availableQuantity != position.quantity) {
                position.copy(availableQuantity = position.quantity)
            } else {
                position
            }
        }
        if (position.availableQuantity < position.quantity &&
            position.lastBuyDate.isNotBlank() &&
            position.lastBuyDate < todayDate
        ) {
            return position.copy(availableQuantity = position.quantity)
        }
        return position
    }

    fun applyBuy(
        account: PersonalAccount,
        existingPosition: PersonalPosition?,
        symbol: String,
        secId: String,
        stockName: String,
        marketType: MarketType,
        buyQuantity: Int,
        buyPrice: Double,
        feeOverride: Double? = null,
        syncCash: Boolean = true,
        isInitialSnapshot: Boolean = false,
        tradeDate: String = todayDateShanghai(),
        nowEpochMs: Long = System.currentTimeMillis(),
        note: String = ""
    ): LedgerMutationResult {
        require(buyQuantity > 0) { "买入股数必须大于 0" }
        require(buyPrice.isFinite() && buyPrice > 0.0) { "买入价格必须大于 0" }

        val tradeAmount = buyQuantity * buyPrice
        val fee = when {
            isInitialSnapshot -> 0.0
            feeOverride != null -> round2(feeOverride.coerceAtLeast(0.0))
            else -> calculateFee(PersonalTradeSide.BUY, tradeAmount, account.feeConfig, marketType, symbol)
        }
        val totalOutlay = round2(tradeAmount + fee)

        val unlockedExisting = existingPosition?.let { unlockTPlusOneIfNeeded(it, tradeDate) }
        val oldQty = unlockedExisting?.quantity ?: 0
        val oldCostTotal = if (unlockedExisting != null) oldQty * unlockedExisting.averageCost else 0.0
        val newQty = oldQty + buyQuantity
        val newAvgCost = round4((oldCostTotal + totalOutlay) / newQty)

        val oldAvail = unlockedExisting?.availableQuantity ?: 0
        val today = todayDateShanghai()
        val isTPlusOneLocked = marketType == MarketType.A_SHARE && !isInitialSnapshot && tradeDate >= today
        val newAvail = if (isTPlusOneLocked) oldAvail else (oldAvail + buyQuantity).coerceAtMost(newQty)

        val nextPos = PersonalPosition(
            accountId = account.id,
            symbol = symbol.trim(),
            secId = secId.trim(),
            stockName = stockName.trim().ifBlank { symbol.trim() },
            marketType = marketType,
            quantity = newQty,
            availableQuantity = newAvail,
            averageCost = newAvgCost,
            lastBuyDate = if (isTPlusOneLocked) tradeDate else unlockedExisting?.lastBuyDate.orEmpty(),
            lastPrice = unlockedExisting?.lastPrice?.takeIf { it > 0.0 } ?: buyPrice,
            prevClose = unlockedExisting?.prevClose?.takeIf { it > 0.0 } ?: buyPrice,
            updatedAtEpochMs = nowEpochMs
        )

        val nextCash = if (syncCash && !isInitialSnapshot) {
            round2((account.cashBalance - totalOutlay).coerceAtLeast(0.0))
        } else {
            account.cashBalance
        }

        val nextAccount = account.copy(
            cashBalance = nextCash,
            updatedAtEpochMs = nowEpochMs
        )

        val record = PersonalTradeRecord(
            id = "pt_${UUID.randomUUID().toString().take(12)}",
            accountId = account.id,
            symbol = nextPos.symbol,
            stockName = nextPos.stockName,
            side = if (isInitialSnapshot) PersonalTradeSide.CALIBRATE else PersonalTradeSide.BUY,
            quantity = buyQuantity,
            price = round4(buyPrice),
            fee = fee,
            realizedPnl = 0.0,
            note = note.trim(),
            tradeDate = tradeDate,
            createdAtEpochMs = nowEpochMs
        )

        return LedgerMutationResult(
            updatedAccount = nextAccount,
            updatedPosition = nextPos,
            removedSymbol = null,
            tradeRecord = record
        )
    }

    fun applySell(
        account: PersonalAccount,
        existingPosition: PersonalPosition,
        sellQuantity: Int,
        sellPrice: Double,
        feeOverride: Double? = null,
        syncCash: Boolean = true,
        tradeDate: String = todayDateShanghai(),
        nowEpochMs: Long = System.currentTimeMillis(),
        note: String = ""
    ): LedgerMutationResult {
        require(sellQuantity > 0) { "卖出股数必须大于 0" }
        require(sellQuantity <= existingPosition.quantity) { "卖出股数不能超过当前持仓 ${existingPosition.quantity} 股" }
        require(sellPrice.isFinite() && sellPrice > 0.0) { "卖出价格必须大于 0" }

        val unlocked = unlockTPlusOneIfNeeded(existingPosition, tradeDate)
        val grossProceeds = sellQuantity * sellPrice
        val fee = feeOverride?.let { round2(it.coerceAtLeast(0.0)) }
            ?: calculateFee(PersonalTradeSide.SELL, grossProceeds, account.feeConfig, unlocked.marketType, unlocked.symbol)
        val netProceeds = round2(grossProceeds - fee)
        val realizedPnl = round2(netProceeds - sellQuantity * unlocked.averageCost)

        val remainingQty = unlocked.quantity - sellQuantity
        val nextPosition = if (remainingQty > 0) {
            unlocked.copy(
                quantity = remainingQty,
                availableQuantity = (unlocked.availableQuantity - sellQuantity).coerceIn(0, remainingQty),
                // 移动加权平均法：部分卖出后剩余持仓均价保持不变
                averageCost = unlocked.averageCost,
                updatedAtEpochMs = nowEpochMs
            )
        } else {
            null
        }

        val nextCash = if (syncCash) {
            round2(account.cashBalance + netProceeds)
        } else {
            account.cashBalance
        }

        val nextAccount = account.copy(
            cashBalance = nextCash,
            updatedAtEpochMs = nowEpochMs
        )

        val record = PersonalTradeRecord(
            id = "pt_${UUID.randomUUID().toString().take(12)}",
            accountId = account.id,
            symbol = unlocked.symbol,
            stockName = unlocked.stockName,
            side = PersonalTradeSide.SELL,
            quantity = sellQuantity,
            price = round4(sellPrice),
            fee = fee,
            realizedPnl = realizedPnl,
            note = note.trim(),
            tradeDate = tradeDate,
            createdAtEpochMs = nowEpochMs
        )

        return LedgerMutationResult(
            updatedAccount = nextAccount,
            updatedPosition = nextPosition,
            removedSymbol = if (nextPosition == null) unlocked.symbol else null,
            tradeRecord = record
        )
    }

    fun applyPositionCalibration(
        account: PersonalAccount,
        symbol: String,
        secId: String,
        stockName: String,
        marketType: MarketType,
        newQuantity: Int,
        newAvailableQuantity: Int,
        newAverageCost: Double,
        existingPrice: Double = newAverageCost,
        existingPrevClose: Double = newAverageCost,
        tradeDate: String = todayDateShanghai(),
        nowEpochMs: Long = System.currentTimeMillis(),
        note: String = ""
    ): LedgerMutationResult {
        require(newQuantity >= 0) { "持股数不能为负" }
        if (newQuantity > 0) {
            require(newAverageCost.isFinite() && newAverageCost > 0.0) { "成本价必须大于 0" }
        }

        val nextPosition = if (newQuantity > 0) {
            PersonalPosition(
                accountId = account.id,
                symbol = symbol.trim(),
                secId = secId.trim(),
                stockName = stockName.trim().ifBlank { symbol.trim() },
                marketType = marketType,
                quantity = newQuantity,
                availableQuantity = newAvailableQuantity.coerceIn(0, newQuantity),
                averageCost = round4(newAverageCost),
                lastBuyDate = "",
                lastPrice = existingPrice.takeIf { it > 0.0 } ?: newAverageCost,
                prevClose = existingPrevClose.takeIf { it > 0.0 } ?: newAverageCost,
                updatedAtEpochMs = nowEpochMs
            )
        } else {
            null
        }

        val nextAccount = account.copy(updatedAtEpochMs = nowEpochMs)
        val record = PersonalTradeRecord(
            id = "pt_${UUID.randomUUID().toString().take(12)}",
            accountId = account.id,
            symbol = symbol.trim(),
            stockName = stockName.trim().ifBlank { symbol.trim() },
            side = PersonalTradeSide.CALIBRATE,
            quantity = newQuantity,
            price = if (newQuantity > 0) round4(newAverageCost) else 0.0,
            fee = 0.0,
            realizedPnl = 0.0,
            note = note.trim().ifBlank { if (newQuantity == 0) "校准清仓" else "手动校准持仓" },
            tradeDate = tradeDate,
            createdAtEpochMs = nowEpochMs
        )

        return LedgerMutationResult(
            updatedAccount = nextAccount,
            updatedPosition = nextPosition,
            removedSymbol = if (nextPosition == null) symbol.trim() else null,
            tradeRecord = record
        )
    }

    fun applyCashCalibration(
        account: PersonalAccount,
        newCashBalance: Double,
        tradeDate: String = todayDateShanghai(),
        nowEpochMs: Long = System.currentTimeMillis(),
        note: String = ""
    ): LedgerMutationResult {
        val safeCash = round2(newCashBalance.coerceAtLeast(0.0))
        val nextAccount = account.copy(
            cashBalance = safeCash,
            updatedAtEpochMs = nowEpochMs
        )
        val record = PersonalTradeRecord(
            id = "pt_${UUID.randomUUID().toString().take(12)}",
            accountId = account.id,
            symbol = "CASH",
            stockName = "可用现金",
            side = PersonalTradeSide.CASH_ADJUST,
            quantity = 0,
            price = safeCash,
            fee = 0.0,
            realizedPnl = 0.0,
            note = note.trim().ifBlank { "校准可用现金" },
            tradeDate = tradeDate,
            createdAtEpochMs = nowEpochMs
        )
        return LedgerMutationResult(
            updatedAccount = nextAccount,
            updatedPosition = null,
            removedSymbol = null,
            tradeRecord = record
        )
    }

    fun summarize(
        account: PersonalAccount,
        positions: List<PersonalPosition>,
        totalRealizedPnl: Double = 0.0,
        todayDate: String = todayDateShanghai()
    ): PersonalLedgerSummary {
        val unlocked = positions
            .filter { it.quantity > 0 }
            .map { unlockTPlusOneIfNeeded(it, todayDate) }
            .sortedByDescending { it.marketValue }
        val posVal = round2(unlocked.sumOf { it.marketValue })
        val costVal = round2(unlocked.sumOf { it.costValue })
        val equity = round2(account.cashBalance + posVal)
        val unrealized = round2(unlocked.sumOf { it.unrealizedPnl })
        val unrealizedPct = if (costVal > 0.0) round2(unrealized / costVal * 100.0) else 0.0
        val todayPnl = round2(unlocked.sumOf { it.todayPnl })
        val exposurePct = if (equity > 0.0) round2((posVal / equity * 100.0).coerceIn(0.0, 100.0)) else 0.0

        return PersonalLedgerSummary(
            account = account,
            positions = unlocked,
            totalPositionValue = posVal,
            totalCostValue = costVal,
            totalEquity = equity,
            totalUnrealizedPnl = unrealized,
            totalUnrealizedPnlPct = unrealizedPct,
            todayPnl = todayPnl,
            totalRealizedPnl = round2(totalRealizedPnl),
            exposureRatioPct = exposurePct
        )
    }
}
