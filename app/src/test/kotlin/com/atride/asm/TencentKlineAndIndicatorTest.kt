package com.atride.asm

import com.atride.asm.core.model.CandleBar
import com.atride.asm.core.network.aggregateBarsByPeriod
import com.atride.asm.core.network.candidateTencentCodes
import com.atride.asm.core.network.parseSinaKlinePayload
import com.atride.asm.core.network.parseTencentFiveDayPayload
import com.atride.asm.core.network.parseTencentKlinePayload
import com.atride.asm.core.network.parseTencentMinutePayload
import com.atride.asm.core.network.secIdToTencentCode
import com.atride.asm.ui.chart.computeKlineIndicators
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TencentKlineAndIndicatorTest {

    @Test
    fun candidateTencentCodes_mapsAShareHkUsAndIndex() {
        assertEquals("sh000300", secIdToTencentCode("1.000300"))
        assertEquals("sh600519", candidateTencentCodes("600519", "1.600519").first())
        assertEquals("sz300750", candidateTencentCodes("300750", "0.300750").first())
        assertEquals("bj920000", candidateTencentCodes("920000").first())
        assertEquals("hk00700", candidateTencentCodes("00700").first())
        assertTrue(candidateTencentCodes("AAPL").contains("usAAPL.OQ"))
    }

    @Test
    fun parseTencentKlinePayload_parsesRealJsonAndComputesReturns() {
        val sample = """
            {
              "code": 0,
              "data": {
                "sh600519": {
                  "qfqday": [
                    ["2026-12-01","1464.330","1481.060","1486.430","1450.100","38560.000"],
                    ["2026-12-02","1470.580","1481.780","1494.740","1462.000","39828.000"],
                    ["2026-12-03","1477.02","1485.00","1485.00","1466.00","29834"]
                  ],
                  "prec": "1465.500"
                }
              }
            }
        """.trimIndent()

        val bars = parseTencentKlinePayload(sample, "sh600519", "day", "qfq")
        assertEquals(3, bars.size)
        assertEquals("2026-12-01", bars[0].date)
        assertEquals(1481.06, bars[0].close, 1e-4)
        assertEquals(1485.00, bars[2].close, 1e-4)
        assertEquals(29834L, bars[2].volume)
        assertEquals(1485.00 - 1481.78, bars[2].changeAmount, 1e-4)
        assertTrue(bars[2].changeRate > 0.21 && bars[2].changeRate < 0.23)
        assertTrue(bars[2].amplitude > 1.27 && bars[2].amplitude < 1.29)
    }

    @Test
    fun parseTencentMinutePayload_computesMinuteDeltaAndAvgPrice() {
        val sample = """
            {
              "code": 0,
              "data": {
                "sh600519": {
                  "data": {
                    "date": "20261203",
                    "data": [
                      "0930 1477.02 163 24075426.00",
                      "0931 1478.42 836 123563827.02"
                    ]
                  },
                  "qt": {
                    "sh600519": ["1","贵州茅台","600519","1485.00","1481.78"]
                  }
                }
              }
            }
        """.trimIndent()

        val series = parseTencentMinutePayload(sample, "sh600519")
        assertNotNull(series)
        assertEquals(1481.78, series!!.preClose, 1e-4)
        assertEquals(2, series.points.size)
        assertEquals(163L, series.points[0].volume)
        assertEquals(836L - 163L, series.points[1].volume)
        assertTrue(series.points[1].avgPrice in 1477.0..1479.0)
    }

    @Test
    fun computeKlineIndicators_producesValidMacdKdjRsiVolMa() {
        val candles = (1..80).map { i ->
            val base = 100.0 + i * 0.5 + kotlin.math.sin(i * 0.4) * 3.0
            CandleBar(
                date = String.format("2026-01-%02d", (i % 28) + 1),
                open = base - 0.5,
                high = base + 1.8,
                low = base - 1.6,
                close = base + 0.6,
                volume = 10_000L + i * 250L,
                turnover = Double.NaN,
                amplitude = 3.2,
                changeRate = 0.6,
                changeAmount = 0.6,
                turnoverRate = Double.NaN
            )
        }
        val ind = computeKlineIndicators(candles)
        val last = candles.lastIndex
        assertFalse(ind.volMa5[last].isNaN())
        assertFalse(ind.volMa10[last].isNaN())
        assertFalse(ind.macdDif[last].isNaN())
        assertFalse(ind.macdDea[last].isNaN())
        assertFalse(ind.macdHist[last].isNaN())
        assertTrue(ind.kdjK[last] in 0.0..100.0)
        assertTrue(ind.kdjD[last] in 0.0..100.0)
        assertTrue(ind.rsi6[last] in 0.0..100.0)
        assertTrue(ind.rsi12[last] in 0.0..100.0)
        assertTrue(ind.rsi24[last] in 0.0..100.0)
    }

    @Test
    fun parseSinaKlineAndAggregateWeeklyMonthly_preservesOhlcvAndLots() {
        val raw = """
            [
              {"day":"2026-11-26","open":"48.00","high":"49.50","low":"47.80","close":"49.20","volume":"1000000"},
              {"day":"2026-11-27","open":"49.20","high":"50.00","low":"48.90","close":"49.80","volume":"1500000"},
              {"day":"2026-11-30","open":"49.80","high":"51.00","low":"49.50","close":"50.50","volume":"2000000"},
              {"day":"2026-12-01","open":"50.60","high":"52.20","low":"50.10","close":"51.80","volume":"2500000"}
            ]
        """.trimIndent()
        val daily = parseSinaKlinePayload(raw)
        assertEquals(4, daily.size)
        assertEquals(10_000L, daily[0].volume) // 1,000,000 股 -> 10,000 手

        val weekly = aggregateBarsByPeriod(daily, isMonthly = false)
        assertEquals(2, weekly.size)
        assertEquals("2026-11-27", weekly[0].date)
        assertEquals(48.00, weekly[0].open, 1e-4)
        assertEquals(50.00, weekly[0].high, 1e-4)
        assertEquals(47.80, weekly[0].low, 1e-4)
        assertEquals(49.80, weekly[0].close, 1e-4)
        assertEquals(25_000L, weekly[0].volume)

        val monthly = aggregateBarsByPeriod(daily, isMonthly = true)
        assertEquals(2, monthly.size)
        assertEquals("2026-11-30", monthly[0].date)
        assertEquals("2026-12-01", monthly[1].date)
        assertEquals(45_000L, monthly[0].volume)
    }

    @Test
    fun parseTencentFiveDayPayload_sortsChronologicallyAndResetsDailyVolume() {
        val raw = """
            {
              "code": 0,
              "data": {
                "sh601088": {
                  "data": [
                    {
                      "date": "20261204",
                      "prec": "49.53",
                      "data": [
                        "0930 49.49 1000 4949000.00",
                        "0931 49.60 2500 12389000.00"
                      ]
                    },
                    {
                      "date": "20261203",
                      "prec": "49.70",
                      "data": [
                        "0930 49.75 900 4477500.00",
                        "0931 49.53 2000 9925800.00"
                      ]
                    }
                  ]
                }
              }
            }
        """.trimIndent()
        val series = parseTencentFiveDayPayload(raw, "sh601088")
        assertNotNull(series)
        assertEquals(49.70, series!!.preClose, 1e-4)
        assertEquals(4, series.points.size)
        assertEquals("2026-12-03 09:30", series.points[0].time)
        assertEquals("2026-12-04 09:30", series.points[2].time)
        assertEquals(1000L, series.points[2].volume) // 次日首分钟累计量重置
        assertEquals(1500L, series.points[3].volume)
    }

    @Test
    fun parseTencentBatchQuotesAndSinaQuote_parseAShareAndHkFieldsAccurately() {
        val tencentRaw = """
            v_sz002193="51~ST如意~002193~2.83~2.57~2.83~5146~0~5146~2.83~172431~2.82~26~2.81~4~2.80~241~2.78~2~0.00~0~0.00~0~0.00~0~0.00~0~0.00~0~~20261225093106~0.26~10.12~2.83~2.83~2.83/5146/1456318~5146~146~0.20~-1.85~~2.83~2.83~0.00~7.41~7.41~5.04~2.83~2.31~7.30";
            v_hk00700="100~腾讯控股~00700~359.000~360.600~356.800~10113183.0~0~0~359.000~0~0~0~0~0~0~0~0~0~359.200~0~0~0~0~0~0~0~0~0~0~2026/12/24 11:59:59~-1.600~-0.44~361.600~355.800~359.000/10113183/3621857086.63~0~3621857086.630~0~13.11~~0~0~1.61~0~0~0~1.48~633.700~333.000";
        """.trimIndent()
        val parsed = com.atride.asm.core.network.parseTencentBatchQuotesPayload(tencentRaw)
        assertEquals(2, parsed.size)

        val aStock = parsed[0]
        assertEquals("002193", aStock.symbol)
        assertEquals("ST如意", aStock.name)
        assertEquals("0.002193", aStock.secId)
        assertEquals(2.83, aStock.currentPrice, 1e-4)
        assertEquals(2.57, aStock.preClose, 1e-4)
        assertEquals(10.12, aStock.changeRate, 1e-4)
        assertEquals(5146L, aStock.volume)
        assertEquals(2.83, aStock.upperLimit, 1e-4)
        assertEquals(2.31, aStock.lowerLimit, 1e-4)
        assertEquals(7.30, aStock.volumeRatio, 1e-4)

        val hkStock = parsed[1]
        assertEquals("00700", hkStock.symbol)
        assertEquals("116.00700", hkStock.secId)
        assertEquals(359.0, hkStock.currentPrice, 1e-4)
        assertEquals(36.2185, hkStock.turnover, 1e-3)
        assertTrue(hkStock.upperLimit.isNaN()) // 港股不把 52 周高点误当涨停价

        val sinaRaw = """var hq_str_sz002193="ST如意,2.830,2.570,2.830,2.830,2.830,2.830,0.000,514600,1456318.000,17243100,2.830,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,2026-12-25,09:31:06,00";"""
        val sinaStock = com.atride.asm.core.network.parseSinaStockQuoteLine(sinaRaw, "sz002193")
        assertNotNull(sinaStock)
        assertEquals("002193", sinaStock!!.symbol)
        assertEquals("ST如意", sinaStock.name)
        assertEquals(2.83, sinaStock.currentPrice, 1e-4)
        assertEquals(5146L, sinaStock.volume)
    }
}
