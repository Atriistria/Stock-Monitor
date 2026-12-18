package com.atride.asm.core.model

import androidx.compose.runtime.Immutable

const val DEFAULT_PERSONAL_ACCOUNT_ID = "personal_main"

enum class PersonalTradeSide {
    BUY,
    SELL,
    CALIBRATE,
    CASH_ADJUST
}

enum class LedgerImportMode {
    /** 全量对齐：用识别列表替换当前实盘持仓（适合完整持仓截图） */
    REPLACE_ALL,
    /** 增量合并：仅新增或更新识别到的标的，保留其他已有持仓（适合多张长图分批导入） */
    MERGE_UPDATE
}

@Immutable
data class PersonalFeeConfig(
    val commissionRate: Double = 0.00025,
    val minCommission: Double = 5.0,
    val stampDutyRate: Double = 0.0005,
    val transferFeeRate: Double = 0.00001
)

@Immutable
data class PersonalAccount(
    val id: String = DEFAULT_PERSONAL_ACCOUNT_ID,
    val name: String = "我的实盘",
    val cashBalance: Double = 0.0,
    val initialCapital: Double = 0.0,
    val feeConfig: PersonalFeeConfig = PersonalFeeConfig(),
    val updatedAtEpochMs: Long = 0L
)

@Immutable
data class PersonalPosition(
    val accountId: String = DEFAULT_PERSONAL_ACCOUNT_ID,
    val symbol: String,
    val secId: String,
    val stockName: String,
    val marketType: MarketType = MarketType.A_SHARE,
    val quantity: Int,
    val availableQuantity: Int,
    val averageCost: Double,
    val lastBuyDate: String = "",
    val lastPrice: Double = averageCost,
    val prevClose: Double = averageCost,
    val updatedAtEpochMs: Long = 0L
) {
    val effectivePrice: Double
        get() = if (lastPrice.isFinite() && lastPrice > 0.0) lastPrice else averageCost

    val effectivePrevClose: Double
        get() = if (prevClose.isFinite() && prevClose > 0.0) prevClose else effectivePrice

    val costValue: Double
        get() = quantity * averageCost

    val marketValue: Double
        get() = quantity * effectivePrice

    val unrealizedPnl: Double
        get() = (effectivePrice - averageCost) * quantity

    val unrealizedPnlPct: Double
        get() = if (averageCost > 0.0) (effectivePrice - averageCost) / averageCost * 100.0 else 0.0

    val todayPnl: Double
        get() = (effectivePrice - effectivePrevClose) * quantity

    val todayChangePct: Double
        get() = if (effectivePrevClose > 0.0) (effectivePrice - effectivePrevClose) / effectivePrevClose * 100.0 else 0.0
}

@Immutable
data class PersonalTradeRecord(
    val id: String,
    val accountId: String = DEFAULT_PERSONAL_ACCOUNT_ID,
    val symbol: String,
    val stockName: String,
    val side: PersonalTradeSide,
    val quantity: Int,
    val price: Double,
    val fee: Double,
    val realizedPnl: Double,
    val note: String = "",
    val tradeDate: String,
    val createdAtEpochMs: Long
)

@Immutable
data class PersonalLedgerSummary(
    val account: PersonalAccount = PersonalAccount(),
    val positions: List<PersonalPosition> = emptyList(),
    val totalPositionValue: Double = 0.0,
    val totalCostValue: Double = 0.0,
    val totalEquity: Double = 0.0,
    val totalUnrealizedPnl: Double = 0.0,
    val totalUnrealizedPnlPct: Double = 0.0,
    val todayPnl: Double = 0.0,
    val totalRealizedPnl: Double = 0.0,
    val exposureRatioPct: Double = 0.0
) {
    val hasConfiguredLedger: Boolean
        get() = positions.isNotEmpty() || account.cashBalance > 0.0 || account.updatedAtEpochMs > 0L
}

fun PersonalPosition.toLiveHoldingOverlay(accountName: String): StockHoldingOverlay = StockHoldingOverlay(
    accountId = accountId,
    accountName = accountName,
    accountType = HoldingAccountType.PERSONAL_LIVE,
    symbol = symbol,
    quantity = quantity,
    availableQuantity = availableQuantity,
    averageCost = averageCost,
    marketPrice = effectivePrice,
    unrealizedPnl = unrealizedPnl,
    unrealizedPnlPct = unrealizedPnlPct
)
