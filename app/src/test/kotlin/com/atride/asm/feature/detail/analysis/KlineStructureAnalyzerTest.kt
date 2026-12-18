package com.atride.asm.feature.detail.analysis

import com.atride.asm.core.model.CandleBar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KlineStructureAnalyzerTest {

    private fun buildBars(
        closes: List<Double>,
        volumes: List<Long> = List(closes.size) { 100_000L }
    ): List<CandleBar> = closes.mapIndexed { idx, close ->
        val open = if (idx == 0) close else closes[idx - 1]
        CandleBar(
            date = String.format("2026-11-%02d", (idx % 28) + 1),
            open = open,
            close = close,
            high = maxOf(open, close) * 1.006,
            low = minOf(open, close) * 0.994,
            volume = volumes[idx],
            turnover = volumes[idx] * close,
            amplitude = 1.2,
            changeRate = if (open > 0.0) (close - open) / open * 100.0 else 0.0,
            changeAmount = close - open,
            turnoverRate = 1.5
        )
    }

    @Test
    fun analyze_returnsNullWhenTooFewBars() {
        val bars = buildBars(listOf(72.0, 73.0, 74.0, 75.0, 74.5))
        assertNull(KlineStructureAnalyzer.analyze(bars))
    }

    @Test
    fun analyze_detectsReboundPullbackLikeByd71To78ThenPullback() {
        // 模拟比亚迪式走势：先震荡下行探底 71.34，再反弹拉升至 78.69，随后缩量回踩至 75.10
        val closes = listOf(
            75.8, 75.5, 75.2, 74.8, 74.3, 74.0, 73.6, 73.2, 72.9, 72.5,
            72.1, 71.8, 71.34, 71.9, 72.6, 73.4, 74.2, 75.1, 76.0, 76.9,
            77.8, 78.69, 77.6, 76.4, 75.1
        )
        val volumes = List(22) { 120_000L } + listOf(75_000L, 68_000L, 62_000L)
        val report = KlineStructureAnalyzer.analyze(buildBars(closes, volumes))

        assertNotNull(report)
        report!!
        assertEquals(KlineTrendStage.REBOUND_PULLBACK, report.stage)
        assertTrue(report.lowCameBeforeHigh)
        assertTrue("Expected wave span > 9%", report.waveSpanPct > 9.0)
        assertTrue("Expected pullback < -3%", report.pullbackFromHighPct < -3.0)
        assertTrue("Expected low-volume pullback read", report.volumePriceReadZh.contains("缩量回调"))
        assertTrue(report.bullishConditionZh.isNotBlank())
        assertTrue(report.bearishInvalidationZh.isNotBlank())

        val promptZh = KlineStructureAnalyzer.buildCoachAiPrompt("比亚迪", "002594", "日K", report, isChinese = true)
        val promptEn = KlineStructureAnalyzer.buildCoachAiPrompt("BYD", "002594", "Daily", report, isChinese = false)
        assertTrue(promptZh.contains("002594") && promptZh.contains("黄/蓝/紫/青"))
        assertTrue(promptEn.contains("002594") && promptEn.contains("support"))
    }

    @Test
    fun analyze_detectsBullTrendOnSteadyAdvance() {
        val closes = (0 until 30).map { 50.0 + it * 0.45 }
        val report = KlineStructureAnalyzer.analyze(buildBars(closes))

        assertNotNull(report)
        assertEquals(KlineTrendStage.BULL_TREND, report!!.stage)
        assertEquals(MaSlopeDirection.RISING, report.ma20Slope)
        assertTrue(report.maReadings.all { it.isPriceAbove })
    }

    @Test
    fun analyze_detectsBearDowntrendOnSteadyDecline() {
        val closes = (0 until 30).map { 90.0 - it * 0.55 }
        val report = KlineStructureAnalyzer.analyze(buildBars(closes))

        assertNotNull(report)
        assertEquals(KlineTrendStage.BEAR_DOWNTREND, report!!.stage)
        assertEquals(MaSlopeDirection.FALLING, report.ma20Slope)
        assertTrue(report.maReadings.all { !it.isPriceAbove })
    }
}
