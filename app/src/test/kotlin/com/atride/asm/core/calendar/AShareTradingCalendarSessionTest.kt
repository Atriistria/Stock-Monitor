package com.atride.asm.core.calendar

import com.atride.asm.core.model.MarketType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZonedDateTime

class AShareTradingCalendarSessionTest {

    private fun shanghai(year: Int, month: Int, day: Int, hour: Int, minute: Int): ZonedDateTime =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI)

    @Test
    fun aShareSessions_coverPreAuctionContinuousLunchAndPostClose() {
        // 2026-12-14 is a Monday (normal A-share trading day)
        assertEquals(
            false to "盘前",
            AShareTradingCalendar.marketSessionStatus(MarketType.A_SHARE, shanghai(2026, 12, 14, 9, 0))
        )
        assertEquals(
            true to "竞价中",
            AShareTradingCalendar.marketSessionStatus(MarketType.A_SHARE, shanghai(2026, 12, 14, 9, 20))
        )
        assertEquals(
            true to "交易中",
            AShareTradingCalendar.marketSessionStatus(MarketType.A_SHARE, shanghai(2026, 12, 14, 10, 30))
        )
        assertEquals(
            false to "午休",
            AShareTradingCalendar.marketSessionStatus(MarketType.A_SHARE, shanghai(2026, 12, 14, 12, 0))
        )
        assertEquals(
            true to "交易中",
            AShareTradingCalendar.marketSessionStatus(MarketType.A_SHARE, shanghai(2026, 12, 14, 14, 15))
        )
        assertEquals(
            false to "已收盘",
            AShareTradingCalendar.marketSessionStatus(MarketType.A_SHARE, shanghai(2026, 12, 14, 15, 10))
        )
    }

    @Test
    fun aShareWeekendAndHoliday_reportClosed() {
        // 2026-12-12 is Saturday
        val (satOpen, satLabel) = AShareTradingCalendar.marketSessionStatus(
            MarketType.A_SHARE,
            shanghai(2026, 12, 12, 10, 30)
        )
        assertFalse(satOpen)
        assertEquals("休市", satLabel)

        // 2027-02-08 is Spring Festival holiday
        val (holOpen, holLabel) = AShareTradingCalendar.marketSessionStatus(
            MarketType.A_SHARE,
            shanghai(2027, 2, 8, 10, 30)
        )
        assertFalse(holOpen)
        assertEquals("休市", holLabel)
    }

    @Test
    fun hkAndUsMarkets_reportLiveDuringRegularHours() {
        // HK trading at 15:30 HKT on a Monday
        val (hkOpen, hkLabel) = AShareTradingCalendar.marketSessionStatus(
            MarketType.HK_SHARE,
            shanghai(2026, 12, 14, 15, 30)
        )
        assertTrue(hkOpen)
        assertEquals("交易中", hkLabel)

        // US trading at 10:30 America/New_York on Monday 2026-12-14
        val nyMorning = ZonedDateTime.of(2026, 12, 14, 10, 30, 0, 0, AShareTradingCalendar.ZONE_NEW_YORK)
        val (usOpen, usLabel) = AShareTradingCalendar.marketSessionStatus(MarketType.US_SHARE, nyMorning)
        assertTrue(usOpen)
        assertEquals("交易中", usLabel)
    }
}
