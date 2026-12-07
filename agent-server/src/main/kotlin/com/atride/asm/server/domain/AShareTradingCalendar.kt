package com.atride.asm.server.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * 沪深 A 股交易日历与收盘确认门禁（与 Android 端保持 100% 算法一致性，经双端 Parity 测试验证）。
 */
object AShareTradingCalendar {

    val ZONE_SHANGHAI: ZoneId = ZoneId.of("Asia/Shanghai")
    val MARKET_OPEN_AM: LocalTime = LocalTime.of(9, 30)
    val MARKET_CLOSE_AM: LocalTime = LocalTime.of(11, 30)
    val MARKET_OPEN_PM: LocalTime = LocalTime.of(13, 0)
    val MARKET_CLOSE_PM: LocalTime = LocalTime.of(15, 0)
    val POST_CLOSE_CONFIRM_TIME: LocalTime = LocalTime.of(15, 5)

    enum class MarketSession(val uiLabel: String) {
        PRE_MARKET("盘前"),
        CONTINUOUS_AM("早盘交易中"),
        LUNCH_BREAK("午间休市"),
        CONTINUOUS_PM("午盘交易中"),
        POST_CLOSE("盘后休市"),
        NON_TRADING_DAY("休市日")
    }

    /**
     * 2026–2027 年沪深交易所主要法定休市日表（周六/周日由 isTradingDay 自动休市，即便法定调休上班 A 股亦不开市）。
     * 2027 年依据《国务院办公厅关于2027年部分节假日安排的通知》（国办发明电〔2026〕10号）。
     */
    private val KNOWN_HOLIDAYS: Set<LocalDate> = setOf(
        // 2026 元旦
        LocalDate.of(2026, 1, 1),
        LocalDate.of(2026, 1, 2),
        // 2026 春节
        LocalDate.of(2026, 2, 16),
        LocalDate.of(2026, 2, 17),
        LocalDate.of(2026, 2, 18),
        LocalDate.of(2026, 2, 19),
        LocalDate.of(2026, 2, 20),
        LocalDate.of(2026, 2, 23),
        // 2026 清明
        LocalDate.of(2026, 4, 6),
        // 2026 劳动节
        LocalDate.of(2026, 5, 1),
        LocalDate.of(2026, 5, 4),
        LocalDate.of(2026, 5, 5),
        // 2026 端午
        LocalDate.of(2026, 6, 19),
        // 2026 中秋
        LocalDate.of(2026, 9, 25),
        // 2026 国庆
        LocalDate.of(2026, 10, 1),
        LocalDate.of(2026, 10, 2),
        LocalDate.of(2026, 10, 5),
        LocalDate.of(2026, 10, 6),
        LocalDate.of(2026, 10, 7),
        // 2027 元旦（1月1日周五至1月3日周日）
        LocalDate.of(2027, 1, 1),
        // 2027 春节（2月5日除夕周五至2月13日周六；2月14日周日调休上班但A股照常休市）
        LocalDate.of(2027, 2, 5),
        LocalDate.of(2027, 2, 8),
        LocalDate.of(2027, 2, 9),
        LocalDate.of(2027, 2, 10),
        LocalDate.of(2027, 2, 11),
        LocalDate.of(2027, 2, 12),
        // 2027 清明（4月3日周六至4月5日周一）
        LocalDate.of(2027, 4, 5),
        // 2027 劳动节（5月1日周六至5月5日周三；5月8日周六调休上班但A股照常休市）
        LocalDate.of(2027, 5, 3),
        LocalDate.of(2027, 5, 4),
        LocalDate.of(2027, 5, 5),
        // 2027 端午（6月9日周三）
        LocalDate.of(2027, 6, 9),
        // 2027 中秋（9月15日周三）
        LocalDate.of(2027, 9, 15),
        // 2027 国庆（10月1日周五至10月7日周四；9月26日周日、10月9日周六调休但A股照常休市）
        LocalDate.of(2027, 10, 1),
        LocalDate.of(2027, 10, 4),
        LocalDate.of(2027, 10, 5),
        LocalDate.of(2027, 10, 6),
        LocalDate.of(2027, 10, 7)
    )

    fun nowShanghai(): ZonedDateTime = ZonedDateTime.now(ZONE_SHANGHAI)

    fun isTradingDay(date: LocalDate, extraHolidays: Set<LocalDate> = emptySet()): Boolean {
        if (date.dayOfWeek == DayOfWeek.SATURDAY || date.dayOfWeek == DayOfWeek.SUNDAY) return false
        return date !in KNOWN_HOLIDAYS && date !in extraHolidays
    }

    fun previousTradingDay(date: LocalDate, extraHolidays: Set<LocalDate> = emptySet()): LocalDate {
        var cursor = date.minusDays(1)
        while (!isTradingDay(cursor, extraHolidays)) {
            cursor = cursor.minusDays(1)
        }
        return cursor
    }

    fun nextTradingDay(date: LocalDate, extraHolidays: Set<LocalDate> = emptySet()): LocalDate {
        var cursor = date.plusDays(1)
        while (!isTradingDay(cursor, extraHolidays)) {
            cursor = cursor.plusDays(1)
        }
        return cursor
    }

    fun addTradingDays(date: LocalDate, tradingDays: Int, extraHolidays: Set<LocalDate> = emptySet()): LocalDate {
        if (tradingDays <= 0) return date
        var cursor = date
        var remaining = tradingDays
        while (remaining > 0) {
            cursor = cursor.plusDays(1)
            if (isTradingDay(cursor, extraHolidays)) {
                remaining--
            }
        }
        return cursor
    }

    fun tradingDaysBetween(
        startExclusive: LocalDate,
        endInclusive: LocalDate,
        extraHolidays: Set<LocalDate> = emptySet()
    ): Int {
        if (!endInclusive.isAfter(startExclusive)) return 0
        var count = 0
        var cursor = startExclusive.plusDays(1)
        while (!cursor.isAfter(endInclusive)) {
            if (isTradingDay(cursor, extraHolidays)) count++
            cursor = cursor.plusDays(1)
        }
        return count
    }

    fun isDailyDataClosed(
        targetDate: LocalDate,
        now: ZonedDateTime = nowShanghai(),
        extraHolidays: Set<LocalDate> = emptySet()
    ): Boolean {
        if (!isTradingDay(targetDate, extraHolidays)) return false
        val shanghaiNow = now.withZoneSameInstant(ZONE_SHANGHAI)
        val today = shanghaiNow.toLocalDate()
        return when {
            targetDate.isBefore(today) -> true
            targetDate.isAfter(today) -> false
            else -> !shanghaiNow.toLocalTime().isBefore(POST_CLOSE_CONFIRM_TIME)
        }
    }

    fun latestClosedTradingDate(
        now: ZonedDateTime = nowShanghai(),
        extraHolidays: Set<LocalDate> = emptySet()
    ): LocalDate {
        val shanghaiNow = now.withZoneSameInstant(ZONE_SHANGHAI)
        val today = shanghaiNow.toLocalDate()
        return if (isTradingDay(today, extraHolidays) &&
            !shanghaiNow.toLocalTime().isBefore(POST_CLOSE_CONFIRM_TIME)
        ) {
            today
        } else {
            previousTradingDay(today, extraHolidays)
        }
    }

    /**
     * 精确判定当前时刻所处的沪深 A 股交易时段（Asia/Shanghai）。
     */
    fun currentSession(
        now: ZonedDateTime = nowShanghai(),
        extraHolidays: Set<LocalDate> = emptySet()
    ): MarketSession {
        val sh = now.withZoneSameInstant(ZONE_SHANGHAI)
        val today = sh.toLocalDate()
        if (!isTradingDay(today, extraHolidays)) return MarketSession.NON_TRADING_DAY
        val t = sh.toLocalTime()
        return when {
            t.isBefore(MARKET_OPEN_AM) -> MarketSession.PRE_MARKET
            t.isBefore(MARKET_CLOSE_AM) -> MarketSession.CONTINUOUS_AM
            t.isBefore(MARKET_OPEN_PM) -> MarketSession.LUNCH_BREAK
            t.isBefore(MARKET_CLOSE_PM) -> MarketSession.CONTINUOUS_PM
            else -> MarketSession.POST_CLOSE
        }
    }

    /**
     * 当前是否处于沪深 A 股盘中连续交易时段（09:30–11:30 或 13:00–15:00）。
     */
    fun isLiveTradingSession(
        now: ZonedDateTime = nowShanghai(),
        extraHolidays: Set<LocalDate> = emptySet()
    ): Boolean = when (currentSession(now, extraHolidays)) {
        MarketSession.CONTINUOUS_AM, MarketSession.CONTINUOUS_PM -> true
        else -> false
    }

    /**
     * 返回当前时刻之后“尚未开盘（09:30 尚未到达）”的最近一个交易日，严防委托穿越回已过开盘价。
     */
    fun nextUnopenedTradingDay(
        now: ZonedDateTime = nowShanghai(),
        extraHolidays: Set<LocalDate> = emptySet()
    ): LocalDate {
        val sh = now.withZoneSameInstant(ZONE_SHANGHAI)
        val today = sh.toLocalDate()
        return if (isTradingDay(today, extraHolidays) && sh.toLocalTime().isBefore(MARKET_OPEN_AM)) {
            today
        } else {
            nextTradingDay(today, extraHolidays)
        }
    }
}
