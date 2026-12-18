package com.atride.asm.core.model

import androidx.compose.runtime.Immutable

/**
 * 持仓来源账户类型：
 * - [PERSONAL_LIVE]：个人实盘账本（已预留，接入本地个人持仓后自动优先展示）；
 * - [PAPER_SIMULATION]：AI / 策略模拟交易账户。
 */
enum class HoldingAccountType {
    PERSONAL_LIVE,
    PAPER_SIMULATION
}

/**
 * 个股详情页统一的「持仓成本叠加」数据模型：
 * 屏蔽个人实盘账本与多模拟策略账户的底层来源差异，供顶部持仓条、K 线与分时图成本虚线统一消费。
 */
@Immutable
data class StockHoldingOverlay(
    val accountId: String,
    val accountName: String,
    val accountType: HoldingAccountType,
    val symbol: String,
    val quantity: Int,
    val availableQuantity: Int,
    val averageCost: Double,
    val marketPrice: Double,
    val unrealizedPnl: Double,
    val unrealizedPnlPct: Double
) {
    val isLive: Boolean
        get() = accountType == HoldingAccountType.PERSONAL_LIVE
}

fun PaperPosition.toHoldingOverlay(
    accountId: String,
    accountName: String
): StockHoldingOverlay = StockHoldingOverlay(
    accountId = accountId,
    accountName = accountName,
    accountType = HoldingAccountType.PAPER_SIMULATION,
    symbol = symbol,
    quantity = quantity,
    availableQuantity = availableQuantity,
    averageCost = averageCost,
    marketPrice = marketPrice,
    unrealizedPnl = unrealizedPnl,
    unrealizedPnlPct = unrealizedPnlPct
)

/**
 * 按入口上下文排序同一标的的多个持仓叠加项：
 * 1. 若用户从某个指定账户（如某模拟策略账户或未来个人实盘账户）点击进入且该账户持有此票，置顶优先；
 * 2. 否则个人实盘持仓（[HoldingAccountType.PERSONAL_LIVE]）优先于模拟账户，再按持仓数量降序。
 */
fun orderHoldingOverlays(
    overlays: List<StockHoldingOverlay>,
    preferredAccountId: String?
): List<StockHoldingOverlay> {
    val distinct = overlays
        .filter { it.quantity > 0 && it.averageCost.isFinite() && it.averageCost > 0.0 }
        .distinctBy { "${it.accountType.name}:${it.accountId}" }
    if (distinct.size <= 1) return distinct

    val pref = preferredAccountId?.trim()?.takeIf { it.isNotBlank() }
    return distinct.sortedWith(
        compareByDescending<StockHoldingOverlay> { pref != null && it.accountId == pref }
            .thenBy { if (it.isLive) 0 else 1 }
            .thenByDescending { it.quantity }
    )
}
