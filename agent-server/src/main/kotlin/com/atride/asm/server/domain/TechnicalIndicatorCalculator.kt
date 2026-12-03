package com.atride.asm.server.domain

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToLong

@Serializable
data class DailyBar(
    val date: String,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volume: Long,
    val turnoverYi: Double,
    val amplitudePct: Double? = null,
    val changeRatePct: Double? = null,
    val changeAmount: Double? = null,
    val turnoverRatePct: Double? = null
)

/**
 * 本地确定性技术指标快照（与 Android 端 TechnicalIndicatorCalculator 保持 100% 数值一致，经双端 Parity 测试验证）。
 */
@Serializable
data class TechnicalIndicatorSnapshot(
    val indicatorVersion: String = TechnicalIndicatorCalculator.INDICATOR_VERSION,
    val dataAsOfDate: String,
    val barCount: Int,
    val isForwardAdjusted: Boolean = true,
    val ma5: Double? = null,
    val ma10: Double? = null,
    val ma20: Double? = null,
    val ma60: Double? = null,
    val rsi14: Double? = null,
    val macdDif: Double? = null,
    val macdDea: Double? = null,
    val macdHist: Double? = null,
    val atr14: Double? = null,
    val atr14Percent: Double? = null,
    val return5dPct: Double? = null,
    val return20dPct: Double? = null,
    val return60dPct: Double? = null,
    val avgVolume5: Double? = null,
    val avgVolume20: Double? = null,
    val volumeVsAvg20: Double? = null,
    val high20: Double? = null,
    val low20: Double? = null,
    val positionIn20dRangePct: Double? = null,
    val high60: Double? = null,
    val low60: Double? = null,
    val positionIn60dRangePct: Double? = null,
    val parametersNote: String = "MA(5,10,20,60) / RSI(14,Wilder) / MACD(12,26,9) / ATR(14,Wilder)"
)

object TechnicalIndicatorCalculator {

    const val INDICATOR_VERSION = "IND_V1_2026_12"

    fun calculate(bars: List<DailyBar>, isForwardAdjusted: Boolean = true): TechnicalIndicatorSnapshot? {
        if (bars.isEmpty()) return null
        for (i in bars.indices) {
            val b = bars[i]
            if (b.close <= 0.0 || b.open <= 0.0 || b.high <= 0.0 || b.low <= 0.0) return null
            if (b.high < b.low) return null
            if (i > 0 && b.date <= bars[i - 1].date) return null
        }

        val closes = bars.map { it.close }
        val last = bars.last()
        val n = bars.size

        val ma5 = sma(closes, 5)?.round4()
        val ma10 = sma(closes, 10)?.round4()
        val ma20 = sma(closes, 20)?.round4()
        val ma60 = sma(closes, 60)?.round4()

        val rsi14 = calculateWilderRsi(closes, 14)?.round2()
        val macd = calculateMacd(closes, fast = 12, slow = 26, signal = 9)
        val atr14 = calculateWilderAtr(bars, 14)?.round4()
        val atr14Pct = if (atr14 != null && last.close > 0.0) {
            (atr14 / last.close * 100.0).round2()
        } else {
            null
        }

        val ret5 = returnPct(closes, 5)?.round2()
        val ret20 = returnPct(closes, 20)?.round2()
        val ret60 = returnPct(closes, 60)?.round2()

        val avgVol5 = if (n >= 5) bars.takeLast(5).map { it.volume.toDouble() }.average().round2() else null
        val avgVol20 = if (n >= 20) bars.takeLast(20).map { it.volume.toDouble() }.average().round2() else null
        val volVsAvg20 = if (avgVol20 != null && avgVol20 > 0.0 && last.volume > 0L) {
            (last.volume.toDouble() / avgVol20).round2()
        } else {
            null
        }

        val (high20, low20, pos20) = rangeStats(bars, 20, last.close)
        val (high60, low60, pos60) = rangeStats(bars, 60, last.close)

        return TechnicalIndicatorSnapshot(
            indicatorVersion = INDICATOR_VERSION,
            dataAsOfDate = last.date,
            barCount = n,
            isForwardAdjusted = isForwardAdjusted,
            ma5 = ma5,
            ma10 = ma10,
            ma20 = ma20,
            ma60 = ma60,
            rsi14 = rsi14,
            macdDif = macd?.first?.round4(),
            macdDea = macd?.second?.round4(),
            macdHist = macd?.third?.round4(),
            atr14 = atr14,
            atr14Percent = atr14Pct,
            return5dPct = ret5,
            return20dPct = ret20,
            return60dPct = ret60,
            avgVolume5 = avgVol5,
            avgVolume20 = avgVol20,
            volumeVsAvg20 = volVsAvg20,
            high20 = high20?.round4(),
            low20 = low20?.round4(),
            positionIn20dRangePct = pos20?.round2(),
            high60 = high60?.round4(),
            low60 = low60?.round4(),
            positionIn60dRangePct = pos60?.round2()
        )
    }

    private fun sma(values: List<Double>, period: Int): Double? {
        if (values.size < period) return null
        return values.takeLast(period).average()
    }

    private fun returnPct(closes: List<Double>, lookback: Int): Double? {
        if (closes.size <= lookback) return null
        val prev = closes[closes.size - 1 - lookback]
        if (prev <= 0.0) return null
        return (closes.last() - prev) / prev * 100.0
    }

    private fun calculateWilderRsi(closes: List<Double>, period: Int): Double? {
        if (closes.size <= period) return null
        var gainSum = 0.0
        var lossSum = 0.0
        for (i in 1..period) {
            val diff = closes[i] - closes[i - 1]
            if (diff >= 0) gainSum += diff else lossSum += -diff
        }
        var avgGain = gainSum / period
        var avgLoss = lossSum / period

        for (i in (period + 1) until closes.size) {
            val diff = closes[i] - closes[i - 1]
            val gain = if (diff > 0) diff else 0.0
            val loss = if (diff < 0) -diff else 0.0
            avgGain = (avgGain * (period - 1) + gain) / period
            avgLoss = (avgLoss * (period - 1) + loss) / period
        }

        if (avgLoss == 0.0) {
            return if (avgGain == 0.0) 50.0 else 100.0
        }
        val rs = avgGain / avgLoss
        return 100.0 - (100.0 / (1.0 + rs))
    }

    private fun calculateMacd(
        closes: List<Double>,
        fast: Int,
        slow: Int,
        signal: Int
    ): Triple<Double, Double, Double>? {
        if (closes.size < slow + signal) return null
        val kFast = 2.0 / (fast + 1)
        val kSlow = 2.0 / (slow + 1)
        val kSignal = 2.0 / (signal + 1)

        var emaFast = closes[0]
        var emaSlow = closes[0]
        var dea = 0.0
        var dif = 0.0

        for (i in 1 until closes.size) {
            val c = closes[i]
            emaFast = c * kFast + emaFast * (1.0 - kFast)
            emaSlow = c * kSlow + emaSlow * (1.0 - kSlow)
            dif = emaFast - emaSlow
            dea = dif * kSignal + dea * (1.0 - kSignal)
        }
        val hist = 2.0 * (dif - dea)
        return Triple(dif, dea, hist)
    }

    private fun calculateWilderAtr(bars: List<DailyBar>, period: Int): Double? {
        if (bars.size <= period) return null
        val trs = DoubleArray(bars.size - 1)
        for (i in 1 until bars.size) {
            val cur = bars[i]
            val prevClose = bars[i - 1].close
            val hl = cur.high - cur.low
            val hc = abs(cur.high - prevClose)
            val lc = abs(cur.low - prevClose)
            trs[i - 1] = max(hl, max(hc, lc))
        }
        var atr = trs.take(period).average()
        for (i in period until trs.size) {
            atr = (atr * (period - 1) + trs[i]) / period
        }
        return atr
    }

    private fun rangeStats(
        bars: List<DailyBar>,
        window: Int,
        currentClose: Double
    ): Triple<Double?, Double?, Double?> {
        if (bars.size < window) return Triple(null, null, null)
        val slice = bars.takeLast(window)
        val high = slice.maxOf { it.high }
        val low = slice.minOf { it.low }
        val pos = if (high > low) {
            ((currentClose - low) / (high - low) * 100.0).coerceIn(0.0, 100.0)
        } else {
            50.0
        }
        return Triple(high, low, pos)
    }

    private fun Double.round2(): Double = (this * 100.0).roundToLong() / 100.0
    private fun Double.round4(): Double = (this * 10000.0).roundToLong() / 10000.0
}
