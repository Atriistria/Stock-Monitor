package com.atride.asm.core.model

import androidx.compose.runtime.Immutable
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * 持仓来源账户类型：
 * - [PERSONAL_LIVE]：个人实盘账本（优先展示）；
 * - [PAPER_SIMULATION]：AI / 量化模拟交易账户。
 */
enum class HoldingAccountType {
    PERSONAL_LIVE,
    PAPER_SIMULATION
}

/**
 * K 线买卖打点方向（对标富途 / 同花顺 / 东方财富 B / S / T 规范）：
 * - [BUY] -> K 线下方标注大写 `B`；
 * - [SELL] -> K 线上方标注大写 `S`；
 * - [BOTH] -> 同周期既有买又有卖（日内做 T 或周/月 K 同周期买卖），标注大写 `T`。
 */
enum class TradeMarkerSide(val badgeLetter: String) {
    BUY("B"),
    SELL("S"),
    BOTH("T")
}

/**
 * 单笔历史成交记录（统一抽象个人实盘账本与模拟交易成交，用于 K 线 B/S/T 买卖点打点与浮窗复盘）。
 */
@Immutable
data class StockTradeMark(
    val id: String,
    val accountId: String,
    val accountName: String,
    val accountType: HoldingAccountType,
    val symbol: String,
    val side: TradeMarkerSide,
    val tradeDate: String, // YYYY-MM-DD
    val fillPrice: Double,
    val quantity: Int,
    val realizedPnl: Double = 0.0
) {
    val isLive: Boolean
        get() = accountType == HoldingAccountType.PERSONAL_LIVE
}

/**
 * 聚合到某一根 K 线上的买卖点标记（同根 K 线多笔买卖自动合并，避免画布文字重叠）。
 */
@Immutable
data class CandleTradeMarker(
    val candleIndex: Int,
    val candleDate: String,
    val kind: TradeMarkerSide,
    val buyCount: Int,
    val buyQuantity: Int,
    val buyAvgPrice: Double?,
    val sellCount: Int,
    val sellQuantity: Int,
    val sellAvgPrice: Double?,
    val realizedPnl: Double,
    val trades: List<StockTradeMark>
)

enum class TradeCandleMatchMode {
    DAILY,
    WEEKLY,
    MONTHLY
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

fun PaperFill.toStockTradeMark(
    accountId: String,
    accountName: String
): StockTradeMark? {
    val cleanDate = tradeDate.trim().take(10)
    if (cleanDate.length < 10 || filledQuantity <= 0 || !fillPrice.isFinite() || fillPrice <= 0.0) return null
    return StockTradeMark(
        id = id,
        accountId = accountId,
        accountName = accountName,
        accountType = HoldingAccountType.PAPER_SIMULATION,
        symbol = symbol,
        side = if (side == OrderSide.BUY) TradeMarkerSide.BUY else TradeMarkerSide.SELL,
        tradeDate = cleanDate,
        fillPrice = fillPrice,
        quantity = filledQuantity,
        realizedPnl = realizedPnlDelta
    )
}

/**
 * 按入口上下文排序同一标的的多个持仓叠加项：
 * 1. 若用户从某个指定账户（如某模拟策略账户或个人实盘账户）点击进入且该账户持有此票，置顶优先；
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

/**
 * 为已清仓（无持仓成本条）但存在历史买卖记录的标的挑选默认展示账户：
 * 显式入口账户优先 -> 个人实盘优先 -> 最近成交日期最新者优先。
 */
fun selectDefaultTradeAccountId(
    marks: List<StockTradeMark>,
    preferredAccountId: String?
): String? {
    if (marks.isEmpty()) return null
    val pref = preferredAccountId?.trim()?.takeIf { it.isNotBlank() }
    if (pref != null && marks.any { it.accountId == pref }) return pref
    return marks
        .groupBy { it.accountId }
        .values
        .sortedWith(
            compareBy<List<StockTradeMark>> { if (it.first().isLive) 0 else 1 }
                .thenByDescending { list -> list.maxOf { it.tradeDate } }
        )
        .firstOrNull()
        ?.firstOrNull()
        ?.accountId
}

/**
 * 将历史成交记录按日 K / 周 K / 月 K 精确对齐并聚合到对应蜡烛索引，返回 `Map<candleIndex, CandleTradeMarker>`。
 */
fun aggregateTradeMarkersForCandles(
    candles: List<CandleBar>,
    trades: List<StockTradeMark>,
    mode: TradeCandleMatchMode = TradeCandleMatchMode.DAILY
): Map<Int, CandleTradeMarker> {
    if (candles.isEmpty() || trades.isEmpty()) return emptyMap()

    val normalizedDates = candles.map { it.date.trim().take(10) }
    val indexByDate = HashMap<String, Int>(candles.size * 2)
    val indexByMonth = HashMap<String, Int>(candles.size * 2)
    normalizedDates.forEachIndexed { idx, d ->
        if (d.length >= 10) indexByDate[d] = idx
        if (d.length >= 7) indexByMonth[d.take(7)] = idx
    }

    val grouped = LinkedHashMap<Int, MutableList<StockTradeMark>>()
    for (trade in trades) {
        if (trade.quantity <= 0 || !trade.fillPrice.isFinite() || trade.fillPrice <= 0.0) continue
        val tDate = trade.tradeDate.trim().take(10)
        if (tDate.length < 10) continue

        val matchedIdx: Int? = when (mode) {
            TradeCandleMatchMode.DAILY -> indexByDate[tDate]
            TradeCandleMatchMode.MONTHLY -> indexByMonth[tDate.take(7)]
            TradeCandleMatchMode.WEEKLY -> {
                val exact = indexByDate[tDate]
                if (exact != null) {
                    exact
                } else {
                    // 周 K 日期通常为该周最后一个交易日，匹配首个 candleDate >= tDate 且位于同周窗口内的蜡烛
                    var found: Int? = null
                    for (i in normalizedDates.indices) {
                        val cDate = normalizedDates[i]
                        if (cDate < tDate) continue
                        val prevDate = if (i > 0) normalizedDates[i - 1] else null
                        val inWindow = if (prevDate != null) {
                            tDate > prevDate && daysBetweenSafe(tDate, cDate) in 0..7
                        } else {
                            daysBetweenSafe(tDate, cDate) in 0..6
                        }
                        if (inWindow) found = i
                        break
                    }
                    found
                }
            }
        }

        if (matchedIdx != null && matchedIdx in candles.indices) {
            grouped.getOrPut(matchedIdx) { mutableListOf() }.add(trade)
        }
    }

    if (grouped.isEmpty()) return emptyMap()

    val result = LinkedHashMap<Int, CandleTradeMarker>(grouped.size * 2)
    for ((idx, list) in grouped) {
        val buys = list.filter { it.side == TradeMarkerSide.BUY }
        val sells = list.filter { it.side == TradeMarkerSide.SELL }
        val buyQty = buys.sumOf { it.quantity }
        val sellQty = sells.sumOf { it.quantity }
        val buyAvg = if (buyQty > 0) buys.sumOf { it.fillPrice * it.quantity } / buyQty else null
        val sellAvg = if (sellQty > 0) sells.sumOf { it.fillPrice * it.quantity } / sellQty else null
        val kind = when {
            buys.isNotEmpty() && sells.isNotEmpty() -> TradeMarkerSide.BOTH
            buys.isNotEmpty() -> TradeMarkerSide.BUY
            else -> TradeMarkerSide.SELL
        }
        result[idx] = CandleTradeMarker(
            candleIndex = idx,
            candleDate = normalizedDates[idx],
            kind = kind,
            buyCount = buys.size,
            buyQuantity = buyQty,
            buyAvgPrice = buyAvg,
            sellCount = sells.size,
            sellQuantity = sellQty,
            sellAvgPrice = sellAvg,
            realizedPnl = sells.sumOf { it.realizedPnl },
            trades = list
        )
    }
    return result
}

private fun daysBetweenSafe(fromDateStr: String, toDateStr: String): Long {
    val d1 = runCatching { LocalDate.parse(fromDateStr) }.getOrNull() ?: return -1L
    val d2 = runCatching { LocalDate.parse(toDateStr) }.getOrNull() ?: return -1L
    return ChronoUnit.DAYS.between(d1, d2)
}
