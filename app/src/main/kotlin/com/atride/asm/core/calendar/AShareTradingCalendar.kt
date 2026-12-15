package com.atride.asm.core.calendar

import com.atride.asm.core.model.MarketType
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * 沪深 A 股交易日历与收盘时点校验（统一使用 Asia/Shanghai 时区，禁止依赖设备本地时区）。
 */
object AShareTradingCalendar {

    val ZONE_SHANGHAI: ZoneId = ZoneId.of("Asia/Shanghai")
    val ZONE_HONG_KONG: ZoneId = ZoneId.of("Asia/Hong_Kong")
    val ZONE_NEW_YORK: ZoneId = ZoneId.of("America/New_York")

    /** A 股收盘后确认日线数据完整的保守缓冲区（15:00 收盘 + 5 分钟行情落盘缓冲）。 */
    val POST_CLOSE_CONFIRM_TIME: LocalTime = LocalTime.of(15, 5)
    private val CALL_AUCTION_START: LocalTime = LocalTime.of(9, 15)
    private val MORNING_OPEN: LocalTime = LocalTime.of(9, 15)
    private val CONTINUOUS_AM_START: LocalTime = LocalTime.of(9, 30)
    private val MORNING_CLOSE: LocalTime = LocalTime.of(11, 30)
    private val AFTERNOON_OPEN: LocalTime = LocalTime.of(13, 0)
    private val AFTERNOON_CLOSE: LocalTime = LocalTime.of(15, 0)

    enum class MarketSession(val uiLabel: String, val isLive: Boolean) {
        PRE_MARKET("盘前", false),
        CALL_AUCTION("竞价中", true),
        CONTINUOUS_AM("交易中", true),
        LUNCH_BREAK("午休", false),
        CONTINUOUS_PM("交易中", true),
        POST_CLOSE("已收盘", false),
        CLOSED_HOLIDAY("休市", false)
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

    fun isTradingDay(
        date: LocalDate,
        extraHolidays: Set<LocalDate> = emptySet()
    ): Boolean {
        if (date.dayOfWeek == DayOfWeek.SATURDAY || date.dayOfWeek == DayOfWeek.SUNDAY) {
            return false
        }
        return date !in KNOWN_HOLIDAYS && date !in extraHolidays
    }

    fun previousTradingDay(
        date: LocalDate,
        extraHolidays: Set<LocalDate> = emptySet()
    ): LocalDate {
        var cursor = date.minusDays(1)
        while (!isTradingDay(cursor, extraHolidays)) {
            cursor = cursor.minusDays(1)
        }
        return cursor
    }

    fun nextTradingDay(
        date: LocalDate,
        extraHolidays: Set<LocalDate> = emptySet()
    ): LocalDate {
        var cursor = date.plusDays(1)
        while (!isTradingDay(cursor, extraHolidays)) {
            cursor = cursor.plusDays(1)
        }
        return cursor
    }

    /**
     * 判断指定交易日 [targetDate] 的日线数据在 [now] 时刻是否已确认收盘。
     * - 历史交易日：已收盘；
     * - 当日交易日：必须达到 15:05 (Asia/Shanghai) 及以后；
     * - 未来日期或非交易日：返回 false。
     */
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

    /**
     * 返回当前时刻最近一个已收盘的 A 股交易日。
     */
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

    fun isIntradaySession(
        now: ZonedDateTime = nowShanghai(),
        extraHolidays: Set<LocalDate> = emptySet()
    ): Boolean {
        val shanghaiNow = now.withZoneSameInstant(ZONE_SHANGHAI)
        if (!isTradingDay(shanghaiNow.toLocalDate(), extraHolidays)) return false
        val t = shanghaiNow.toLocalTime()
        val inMorning = !t.isBefore(MORNING_OPEN) && !t.isAfter(MORNING_CLOSE)
        val inAfternoon = !t.isBefore(AFTERNOON_OPEN) && !t.isAfter(AFTERNOON_CLOSE)
        return inMorning || inAfternoon
    }

    /**
     * 判断当前 A 股精确交易时段。
     */
    fun currentSession(
        now: ZonedDateTime = nowShanghai(),
        extraHolidays: Set<LocalDate> = emptySet()
    ): MarketSession {
        val shanghaiNow = now.withZoneSameInstant(ZONE_SHANGHAI)
        if (!isTradingDay(shanghaiNow.toLocalDate(), extraHolidays)) {
            return MarketSession.CLOSED_HOLIDAY
        }
        val t = shanghaiNow.toLocalTime()
        return when {
            t.isBefore(CALL_AUCTION_START) -> MarketSession.PRE_MARKET
            t.isBefore(CONTINUOUS_AM_START) -> MarketSession.CALL_AUCTION
            !t.isAfter(MORNING_CLOSE) -> MarketSession.CONTINUOUS_AM
            t.isBefore(AFTERNOON_OPEN) -> MarketSession.LUNCH_BREAK
            !t.isAfter(AFTERNOON_CLOSE) -> MarketSession.CONTINUOUS_PM
            else -> MarketSession.POST_CLOSE
        }
    }

    /**
     * 返回指定市场在 [now] 时刻的 `(isOpen, sessionLabel)`，用于行情顶栏状态灯与状态标签。
     */
    fun marketSessionStatus(
        marketType: MarketType,
        now: ZonedDateTime = nowShanghai(),
        extraHolidays: Set<LocalDate> = emptySet()
    ): Pair<Boolean, String> = when (marketType) {
        MarketType.A_SHARE -> {
            val session = currentSession(now, extraHolidays)
            session.isLive to session.uiLabel
        }
        MarketType.HK_SHARE -> {
            val hkNow = now.withZoneSameInstant(ZONE_HONG_KONG)
            val dow = hkNow.dayOfWeek
            if (dow == DayOfWeek.SATURDAY || dow == DayOfWeek.SUNDAY) {
                false to "休市"
            } else {
                val t = hkNow.toLocalTime()
                when {
                    t.isBefore(LocalTime.of(9, 0)) -> false to "盘前"
                    t.isBefore(LocalTime.of(9, 30)) -> true to "竞价中"
                    !t.isAfter(LocalTime.of(12, 0)) -> true to "交易中"
                    t.isBefore(LocalTime.of(13, 0)) -> false to "午休"
                    !t.isAfter(LocalTime.of(16, 0)) -> true to "交易中"
                    else -> false to "已收盘"
                }
            }
        }
        MarketType.US_SHARE -> {
            val nyNow = now.withZoneSameInstant(ZONE_NEW_YORK)
            val dow = nyNow.dayOfWeek
            if (dow == DayOfWeek.SATURDAY || dow == DayOfWeek.SUNDAY) {
                false to "休市"
            } else {
                val t = nyNow.toLocalTime()
                when {
                    t.isBefore(LocalTime.of(4, 0)) -> false to "已收盘"
                    t.isBefore(LocalTime.of(9, 30)) -> false to "盘前"
                    !t.isAfter(LocalTime.of(16, 0)) -> true to "交易中"
                    !t.isAfter(LocalTime.of(20, 0)) -> false to "盘后"
                    else -> false to "已收盘"
                }
            }
        }
    }
}
