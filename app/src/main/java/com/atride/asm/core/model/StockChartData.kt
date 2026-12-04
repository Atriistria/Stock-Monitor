package com.atride.asm.core.model

import androidx.compose.runtime.Immutable
import com.atride.asm.core.rule.QuoteSnapshot
import kotlinx.serialization.Serializable

/**
 * 分时/5日线单个分钟采样点。
 */
@Immutable
@Serializable
data class TrendPoint(
    val time: String,
    val price: Double,
    val avgPrice: Double,
    val volume: Long
)

/**
 * 分时或 5 日走势序列，附带昨收基准价用于绘制零轴虚线和计算涨跌幅边界。
 */
@Immutable
@Serializable
data class TrendSeries(
    val preClose: Double,
    val points: List<TrendPoint>
)

/**
 * 单根 K 线（OHLC + 成交量 + 衍生指标 + MA 均线）。
 */
@Immutable
@Serializable
data class CandleBar(
    val date: String,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volume: Long,
    val turnover: Double,
    val amplitude: Double,
    val changeRate: Double,
    val changeAmount: Double,
    val turnoverRate: Double,
    val ma5: Double = Double.NaN,
    val ma10: Double = Double.NaN,
    val ma20: Double = Double.NaN,
    val ma60: Double = Double.NaN
)

/**
 * 股票模糊搜索候选项。
 */
@Immutable
@Serializable
data class StockSearchCandidate(
    val symbol: String,
    val name: String,
    val secId: String,
    val market: MarketType,
    val securityTypeName: String
)

/**
 * 为按时间升序排列的 K 线列表补充 MA5 / MA10 / MA20 移动平均线。
 * 不足周期根数时填 Double.NaN，画布绘制时会自动跳过。
 */
fun List<CandleBar>.withMovingAverages(): List<CandleBar> {
    if (isEmpty()) return emptyList()
    val prefixSum = DoubleArray(size + 1)
    for (i in indices) {
        prefixSum[i + 1] = prefixSum[i] + this[i].close
    }

    fun maAt(index: Int, period: Int): Double {
        if (index + 1 < period) return Double.NaN
        return (prefixSum[index + 1] - prefixSum[index + 1 - period]) / period
    }

    return mapIndexed { index, bar ->
        bar.copy(
            ma5 = maAt(index, 5),
            ma10 = maAt(index, 10),
            ma20 = maAt(index, 20),
            ma60 = maAt(index, 60)
        )
    }
}

/**
 * 结合实时报价 [stock] 与按时间升序排列的日 K [dailyCandles]，构造供 [com.atride.asm.core.rule.RuleEngine]
 * 求值的真实 [QuoteSnapshot]。
 *
 * 历史基准取最近一个完整交易日之前的最多 20 根日 K（排除最后一根可能是当前正在进行的交易日），
 * 用于计算区间最高价 `periodHigh` 与当日相对历史均量倍数 `volumeVsAverage`。
 */
fun buildQuoteSnapshot(stock: Stock, dailyCandles: List<CandleBar>): QuoteSnapshot {
    val historical = when {
        dailyCandles.size > 1 -> dailyCandles.dropLast(1).takeLast(20)
        else -> dailyCandles
    }

    val periodHigh = if (historical.isNotEmpty()) {
        historical.maxOf { it.high }
    } else {
        Double.NaN
    }

    val avgVolume = if (historical.isNotEmpty()) {
        historical.map { it.volume.toDouble() }.average()
    } else {
        Double.NaN
    }

    val volumeVsAverage = if (!avgVolume.isNaN() && avgVolume > 0.0 && stock.volume > 0L) {
        stock.volume.toDouble() / avgVolume
    } else {
        Double.NaN
    }

    return QuoteSnapshot(
        symbol = stock.symbol,
        lastPrice = stock.currentPrice,
        changeRate = stock.changeRate,
        volumeRatio = stock.volumeRatio,
        volumeVsAverage = volumeVsAverage,
        turnoverRate = stock.turnoverRate,
        amplitude = stock.amplitude,
        periodHigh = periodHigh
    )
}
