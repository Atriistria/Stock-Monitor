package com.atride.asm.core.indicator

import com.atride.asm.core.calendar.AShareTradingCalendar
import com.atride.asm.core.model.CandleBar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class TechnicalIndicatorCalculatorTest {

    private fun generateBars(count: Int, startPrice: Double = 100.0): List<CandleBar> {
        var date = LocalDate.of(2026, 6, 1)
        val result = mutableListOf<CandleBar>()
        for (i in 0 until count) {
            while (!AShareTradingCalendar.isTradingDay(date)) {
                date = date.plusDays(1)
            }
            val close = startPrice + i * 0.5
            result += CandleBar(
                date = date.toString(),
                open = close - 0.3,
                high = close + 0.8,
                low = close - 0.9,
                close = close,
                volume = 10_000L + i * 100L,
                turnover = 1.5,
                amplitude = 1.7,
                changeRate = 0.5,
                changeAmount = 0.5,
                turnoverRate = 1.2
            )
            date = date.plusDays(1)
        }
        return result
    }

    @Test
    fun calculate_computesFullIndicatorsWhenHistorySufficient() {
        val bars = generateBars(80)
        val snap = TechnicalIndicatorCalculator.calculate(bars)

        assertNotNull(snap)
        snap!!
        assertEquals(TechnicalIndicatorCalculator.INDICATOR_VERSION, snap.indicatorVersion)
        assertEquals(80, snap.barCount)
        assertNotNull(snap.ma5)
        assertNotNull(snap.ma10)
        assertNotNull(snap.ma20)
        assertNotNull(snap.ma60)
        assertNotNull(snap.rsi14)
        assertTrue(snap.rsi14!! in 0.0..100.0)
        assertNotNull(snap.macdDif)
        assertNotNull(snap.macdDea)
        assertNotNull(snap.macdHist)
        assertNotNull(snap.atr14)
        assertTrue(snap.atr14!! > 0.0)
        assertNotNull(snap.return5dPct)
        assertNotNull(snap.return20dPct)
        assertNotNull(snap.return60dPct)
        assertNotNull(snap.positionIn20dRangePct)
        assertNotNull(snap.positionIn60dRangePct)
        // 单调递增序列应满足 MA5 > MA20 > MA60
        assertTrue(snap.ma5!! > snap.ma20!!)
        assertTrue(snap.ma20!! > snap.ma60!!)
    }

    @Test
    fun calculate_keepsUnavailableLongIndicatorsNullInsteadOfZero() {
        val bars = generateBars(10)
        val snap = TechnicalIndicatorCalculator.calculate(bars)

        assertNotNull(snap)
        snap!!
        assertNotNull(snap.ma5)
        assertNotNull(snap.ma10)
        assertNull(snap.ma20)
        assertNull(snap.ma60)
        assertNull(snap.rsi14)
        assertNull(snap.macdDif)
        assertNull(snap.atr14)
    }

    @Test
    fun calculate_rejectsDuplicateDatesOrNonPositivePrice() {
        val valid = generateBars(5)
        val duplicateDate = valid + valid.last()
        assertNull(TechnicalIndicatorCalculator.calculate(duplicateDate))

        val badPrice = valid.dropLast(1) + valid.last().copy(close = 0.0)
        assertNull(TechnicalIndicatorCalculator.calculate(badPrice))
    }

    @Test
    fun tradingCalendar_enforcesShanghaiPostCloseGate() {
        val tradeDay = LocalDate.of(2026, 12, 2) // Wednesday
        val middayShanghai = ZonedDateTime.of(2026, 12, 2, 14, 30, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI)
        val afterCloseShanghai = ZonedDateTime.of(2026, 12, 2, 15, 10, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI)

        assertFalse(AShareTradingCalendar.isDailyDataClosed(tradeDay, middayShanghai))
        assertEquals(LocalDate.of(2026, 12, 1), AShareTradingCalendar.latestClosedTradingDate(middayShanghai))

        assertTrue(AShareTradingCalendar.isDailyDataClosed(tradeDay, afterCloseShanghai))
        assertEquals(tradeDay, AShareTradingCalendar.latestClosedTradingDate(afterCloseShanghai))

        // 即使传入 UTC 时区，也统一转换到 Asia/Shanghai 判定
        val utcBeforeClose = ZonedDateTime.of(2026, 12, 2, 6, 30, 0, 0, ZoneId.of("UTC")) // 14:30 +08:00
        assertFalse(AShareTradingCalendar.isDailyDataClosed(tradeDay, utcBeforeClose))
    }

    @Test
    fun parity_80BarsGoldenValuesMatchAgentServerExactly() {
        var date = LocalDate.of(2026, 6, 1)
        val bars = mutableListOf<CandleBar>()
        for (i in 0 until 80) {
            while (!AShareTradingCalendar.isTradingDay(date)) {
                date = date.plusDays(1)
            }
            val wave = when (i % 4) {
                0 -> 0.0
                1 -> 1.2
                2 -> -0.6
                else -> 0.8
            }
            val close = 100.0 + i * 0.4 + wave
            bars += CandleBar(
                date = date.toString(),
                open = close - 0.3,
                high = close + 1.1,
                low = close - 0.9,
                close = close,
                volume = 10_000L + (i % 7) * 500L,
                turnover = 1.5,
                amplitude = 2.0,
                changeRate = 0.5,
                changeAmount = 0.5,
                turnoverRate = 1.2
            )
            date = date.plusDays(1)
        }

        val snap = TechnicalIndicatorCalculator.calculate(bars)
        assertNotNull(snap)
        snap!!
        assertEquals("IND_V1_2026_12", snap.indicatorVersion)
        assertEquals("2026-09-21", snap.dataAsOfDate)
        assertEquals(80, snap.barCount)
        assertEquals(131.24, snap.ma5!!, 0.0001)
        assertEquals(130.1, snap.ma10!!, 0.0001)
        assertEquals(128.15, snap.ma20!!, 0.0001)
        assertEquals(120.15, snap.ma60!!, 0.0001)
        assertEquals(66.25, snap.rsi14!!, 0.0001)
        assertEquals(2.7968, snap.macdDif!!, 0.0001)
        assertEquals(2.7842, snap.macdDea!!, 0.0001)
        assertEquals(0.0253, snap.macdHist!!, 0.0001)
        assertEquals(2.4963, snap.atr14!!, 0.0001)
        assertEquals(1.89, snap.atr14Percent!!, 0.0001)
        assertEquals(2.64, snap.return5dPct!!, 0.0001)
        assertEquals(6.43, snap.return20dPct!!, 0.0001)
        assertEquals(22.14, snap.return60dPct!!, 0.0001)
        assertEquals(0.96, snap.volumeVsAvg20!!, 0.0001)
        assertEquals(89.42, snap.positionIn20dRangePct!!, 0.0001)
        assertEquals(95.83, snap.positionIn60dRangePct!!, 0.0001)
    }

    @Test
    fun tradingCalendar_2027HolidaysMatchServerParity() {
        assertFalse(AShareTradingCalendar.isTradingDay(LocalDate.of(2027, 1, 1)))
        assertEquals(LocalDate.of(2027, 1, 4), AShareTradingCalendar.nextTradingDay(LocalDate.of(2026, 12, 31)))

        assertFalse(AShareTradingCalendar.isTradingDay(LocalDate.of(2027, 1, 31)))
        assertFalse(AShareTradingCalendar.isTradingDay(LocalDate.of(2027, 2, 5)))
        assertFalse(AShareTradingCalendar.isTradingDay(LocalDate.of(2027, 2, 12)))
        assertFalse(AShareTradingCalendar.isTradingDay(LocalDate.of(2027, 2, 14)))
        assertTrue(AShareTradingCalendar.isTradingDay(LocalDate.of(2027, 2, 15)))
        assertEquals(LocalDate.of(2027, 2, 15), AShareTradingCalendar.nextTradingDay(LocalDate.of(2027, 2, 4)))

        assertFalse(AShareTradingCalendar.isTradingDay(LocalDate.of(2027, 4, 5)))
        assertFalse(AShareTradingCalendar.isTradingDay(LocalDate.of(2027, 5, 3)))
        assertFalse(AShareTradingCalendar.isTradingDay(LocalDate.of(2027, 5, 5)))
        assertFalse(AShareTradingCalendar.isTradingDay(LocalDate.of(2027, 5, 8)))
        assertTrue(AShareTradingCalendar.isTradingDay(LocalDate.of(2027, 5, 6)))
        assertFalse(AShareTradingCalendar.isTradingDay(LocalDate.of(2027, 6, 9)))
        assertFalse(AShareTradingCalendar.isTradingDay(LocalDate.of(2027, 9, 15)))
        assertFalse(AShareTradingCalendar.isTradingDay(LocalDate.of(2027, 10, 1)))
        assertFalse(AShareTradingCalendar.isTradingDay(LocalDate.of(2027, 10, 7)))
        assertTrue(AShareTradingCalendar.isTradingDay(LocalDate.of(2027, 10, 8)))
        assertFalse(AShareTradingCalendar.isTradingDay(LocalDate.of(2027, 10, 9)))
    }

    @Test
    fun formatWireTimeLabel_extractsHourMinuteInsteadOfMinuteSecond() {
        assertEquals("15:40", com.atride.asm.feature.monitor.ui.formatWireTimeLabel("15:40:15"))
        assertEquals("09:35", com.atride.asm.feature.monitor.ui.formatWireTimeLabel("2026-12-07 09:35:02"))
        assertEquals("14:52", com.atride.asm.feature.monitor.ui.formatWireTimeLabel("14:52"))
        assertEquals("05:00", com.atride.asm.feature.monitor.ui.formatWireTimeLabel("盘后 05:00"))
        assertEquals("最新", com.atride.asm.feature.monitor.ui.formatWireTimeLabel("", isChinese = true))
        assertEquals("Live", com.atride.asm.feature.monitor.ui.formatWireTimeLabel("", isChinese = false))
        assertEquals("待刷新", com.atride.asm.feature.monitor.ui.formatWireTimeLabel("待刷新"))
    }
}
