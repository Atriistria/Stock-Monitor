package com.atride.asm.server

import com.atride.asm.server.domain.AShareTradingCalendar
import com.atride.asm.server.domain.DailyBar
import com.atride.asm.server.domain.TechnicalIndicatorCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * 与 Android 端 TechnicalIndicatorCalculatorTest 使用完全一致的输入样本与黄金数值断言，
 * 确保 Server 与 Android 两端移植算法 100% 数值等价、零漂移。
 */
class DomainParityTest {

    private fun buildParityDataset(count: Int): List<DailyBar> {
        var date = LocalDate.of(2026, 6, 1)
        val result = mutableListOf<DailyBar>()
        for (i in 0 until count) {
            while (!AShareTradingCalendar.isTradingDay(date)) {
                date = date.plusDays(1)
            }
            // 带轻微锯齿波动的确定性序列，可同时验证 RSI、MACD、ATR、MA 与区间分位
            val wave = when (i % 4) {
                0 -> 0.0
                1 -> 1.2
                2 -> -0.6
                else -> 0.8
            }
            val close = 100.0 + i * 0.4 + wave
            result += DailyBar(
                date = date.toString(),
                open = close - 0.3,
                high = close + 1.1,
                low = close - 0.9,
                close = close,
                volume = 10_000L + (i % 7) * 500L,
                turnoverYi = 1.5,
                amplitudePct = 2.0,
                changeRatePct = 0.5,
                changeAmount = 0.5,
                turnoverRatePct = 1.2
            )
            date = date.plusDays(1)
        }
        return result
    }

    @Test
    fun parity_80BarsGoldenValuesMatchAndroidExactly() {
        val snap = TechnicalIndicatorCalculator.calculate(buildParityDataset(80))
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
    fun parity_shortSeriesKeepsLongIndicatorsNull() {
        val snap = TechnicalIndicatorCalculator.calculate(buildParityDataset(10))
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
    fun parity_tradingCalendarShanghaiCloseGate() {
        val tradeDay = LocalDate.of(2026, 12, 2)
        val midday = ZonedDateTime.of(2026, 12, 2, 14, 30, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI)
        val afterClose = ZonedDateTime.of(2026, 12, 2, 15, 10, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI)
        val utcBeforeClose = ZonedDateTime.of(2026, 12, 2, 6, 30, 0, 0, ZoneId.of("UTC"))

        assertFalse(AShareTradingCalendar.isDailyDataClosed(tradeDay, midday))
        assertFalse(AShareTradingCalendar.isDailyDataClosed(tradeDay, utcBeforeClose))
        assertEquals(LocalDate.of(2026, 12, 1), AShareTradingCalendar.latestClosedTradingDate(midday))
        assertTrue(AShareTradingCalendar.isDailyDataClosed(tradeDay, afterClose))
        assertEquals(tradeDay, AShareTradingCalendar.latestClosedTradingDate(afterClose))
    }

    @Test
    fun parity_2027HolidaysAndAdjustedWeekends() {
        // 元旦：2027-01-01 周五休市，01-04 周一开市
        assertFalse(AShareTradingCalendar.isTradingDay(LocalDate.of(2027, 1, 1)))
        assertEquals(LocalDate.of(2027, 1, 4), AShareTradingCalendar.nextTradingDay(LocalDate.of(2026, 12, 31)))

        // 春节：2027-02-05(除夕)至02-13休市；01-31(周日)与02-14(周日)虽调休上班但A股照常休市；02-15(周一)开市
        assertFalse(AShareTradingCalendar.isTradingDay(LocalDate.of(2027, 1, 31)))
        assertFalse(AShareTradingCalendar.isTradingDay(LocalDate.of(2027, 2, 5)))
        assertFalse(AShareTradingCalendar.isTradingDay(LocalDate.of(2027, 2, 12)))
        assertFalse(AShareTradingCalendar.isTradingDay(LocalDate.of(2027, 2, 14)))
        assertTrue(AShareTradingCalendar.isTradingDay(LocalDate.of(2027, 2, 15)))
        assertEquals(LocalDate.of(2027, 2, 15), AShareTradingCalendar.nextTradingDay(LocalDate.of(2027, 2, 4)))

        // 清明、劳动节、端午、中秋、国庆
        assertFalse(AShareTradingCalendar.isTradingDay(LocalDate.of(2027, 4, 5)))
        assertFalse(AShareTradingCalendar.isTradingDay(LocalDate.of(2027, 5, 3)))
        assertFalse(AShareTradingCalendar.isTradingDay(LocalDate.of(2027, 5, 5)))
        assertFalse(AShareTradingCalendar.isTradingDay(LocalDate.of(2027, 5, 8))) // 周六调休A股仍休市
        assertTrue(AShareTradingCalendar.isTradingDay(LocalDate.of(2027, 5, 6)))
        assertFalse(AShareTradingCalendar.isTradingDay(LocalDate.of(2027, 6, 9)))
        assertFalse(AShareTradingCalendar.isTradingDay(LocalDate.of(2027, 9, 15)))
        assertFalse(AShareTradingCalendar.isTradingDay(LocalDate.of(2027, 10, 1)))
        assertFalse(AShareTradingCalendar.isTradingDay(LocalDate.of(2027, 10, 7)))
        assertTrue(AShareTradingCalendar.isTradingDay(LocalDate.of(2027, 10, 8)))
        assertFalse(AShareTradingCalendar.isTradingDay(LocalDate.of(2027, 10, 9))) // 周六调休A股仍休市
    }
}
