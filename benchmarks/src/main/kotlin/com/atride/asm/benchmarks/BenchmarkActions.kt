package com.atride.asm.benchmarks

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until
import java.util.regex.Pattern

internal const val TARGET_PACKAGE = "com.atride.asm"

internal object BenchmarkTags {
    const val NAV_MONITOR = "nav_tab_monitor"
    const val NAV_WATCHLIST = "nav_tab_watchlist"
    const val NAV_SIMULATION = "nav_tab_simulation"
    const val NAV_ANALYSIS = "nav_tab_analysis"
    const val NAV_PROFILE = "nav_tab_profile"

    const val MONITOR_FEED_LIST = "monitor_feed_list"
    const val MONITOR_TAB_EVENTS = "monitor_feed_events"
    const val MONITOR_TAB_RANKING = "monitor_feed_ranking"

    const val WATCHLIST_LIST = "watchlist_list"
    val WATCHLIST_ROW_PATTERN: Pattern = Pattern.compile("watchlist_row_.*")

    const val DETAIL_SCROLL_CONTAINER = "detail_scroll_container"
    const val DETAIL_PERIOD_TIMELINE = "detail_period_timeline"
    const val DETAIL_PERIOD_DAILY = "detail_period_daily"
    const val DETAIL_PERIOD_WEEKLY = "detail_period_weekly"
    const val DETAIL_BOTTOM_DECISION = "detail_bottom_ai_decision"
    const val DETAIL_BOTTOM_ANNOUNCEMENTS = "detail_bottom_announcements"

    const val KLINE_CANVAS = "kline_canvas"
    const val KLINE_SUB_VOL = "kline_sub_vol"
    const val KLINE_SUB_MACD = "kline_sub_macd"
    const val KLINE_SUB_KDJ = "kline_sub_kdj"
    const val KLINE_SUB_RSI = "kline_sub_rsi"

    const val SIM_SUBTAB_OVERVIEW = "sim_subtab_overview"
    const val SIM_SUBTAB_POSITIONS = "sim_subtab_positions"
    const val SIM_SUBTAB_ORDERS_FILLS = "sim_subtab_orders_fills"
    const val SIM_SUBTAB_REVIEW = "sim_subtab_review"
}

/**
 * 等待首屏底部导航与行情内容容器就绪。
 */
internal fun MacrobenchmarkScope.waitForHomeReady(timeoutMs: Long = 10_000L) {
    device.wait(Until.hasObject(By.res(BenchmarkTags.NAV_MONITOR)), timeoutMs)
    device.wait(Until.hasObject(By.res(BenchmarkTags.MONITOR_FEED_LIST)), timeoutMs)
    device.waitForIdle()
}

/**
 * 点击指定 testTag 对应的 Compose 节点（需开启 testTagsAsResourceId = true）。
 */
internal fun MacrobenchmarkScope.tapTag(tag: String, timeoutMs: Long = 5_000L): Boolean {
    val node = device.wait(Until.findObject(By.res(tag)), timeoutMs) ?: return false
    node.click()
    device.waitForIdle()
    return true
}

/**
 * 在纵向可滚动列表上执行安全边界内的上下 Fling 滚动，避免触发系统侧滑返回手势；
 * 每一步重新查找节点，避免行情实时刷新重组导致的 StaleObjectException。
 */
internal fun MacrobenchmarkScope.flingVertically(tag: String, rounds: Int = 2, timeoutMs: Long = 6_000L) {
    fun performFling(direction: Direction) {
        val container = device.wait(Until.findObject(By.res(tag)), timeoutMs) ?: return
        runCatching {
            container.setGestureMargin(device.displayWidth / 5)
            container.fling(direction)
        }
        device.waitForIdle()
    }
    repeat(rounds) { performFling(Direction.DOWN) }
    repeat(rounds) { performFling(Direction.UP) }
}

/**
 * 遍历全部 5 个顶层 Tab（盯盘 -> 自选 -> 模拟 -> 监控 -> AI -> 盯盘）。
 */
internal fun MacrobenchmarkScope.cycleAllTopLevelTabs() {
    val tabs = listOf(
        BenchmarkTags.NAV_WATCHLIST,
        BenchmarkTags.NAV_SIMULATION,
        BenchmarkTags.NAV_ANALYSIS,
        BenchmarkTags.NAV_PROFILE,
        BenchmarkTags.NAV_MONITOR
    )
    tabs.forEach { tab ->
        tapTag(tab)
    }
}

/**
 * 在盯盘页切至「全市场实时榜」并滚动，随后切至「自选」页滚动列表。
 */
internal fun MacrobenchmarkScope.scrollMarketRankingAndWatchlistFlow() {
    tapTag(BenchmarkTags.NAV_MONITOR)
    tapTag(BenchmarkTags.MONITOR_TAB_RANKING)
    // 等待榜单请求落盘（如网络暂不可用也静默继续）
    Thread.sleep(600)
    flingVertically(BenchmarkTags.MONITOR_FEED_LIST, rounds = 2)
    tapTag(BenchmarkTags.MONITOR_TAB_EVENTS)

    tapTag(BenchmarkTags.NAV_WATCHLIST)
    device.wait(Until.hasObject(By.res(BenchmarkTags.WATCHLIST_ROW_PATTERN)), 6_000L)
    flingVertically(BenchmarkTags.WATCHLIST_LIST, rounds = 2)
}

/**
 * 进入自选首只股票详情页，依次测分时/日K/周K、K 线画布拖动与副图切换、以及公告排雷 Tab，最后返回。
 */
internal fun MacrobenchmarkScope.openStockDetailAndExploreKline() {
    tapTag(BenchmarkTags.NAV_WATCHLIST)
    val firstStockRow = device.wait(
        Until.findObject(By.res(BenchmarkTags.WATCHLIST_ROW_PATTERN)),
        8_000L
    ) ?: return
    firstStockRow.click()
    device.wait(Until.hasObject(By.res(BenchmarkTags.DETAIL_SCROLL_CONTAINER)), 8_000L)
    device.waitForIdle()

    // 1. 等待日 K 画布就绪后执行横向平移与副图切换（VOL -> MACD -> KDJ -> RSI -> VOL）
    val klineCanvas = device.wait(Until.findObject(By.res(BenchmarkTags.KLINE_CANVAS)), 8_000L)
    if (klineCanvas != null) {
        val bounds = klineCanvas.visibleBounds
        val dragY = bounds.top + (bounds.height() * 0.42f).toInt()
        val leftX = bounds.left + (bounds.width() * 0.25f).toInt()
        val rightX = bounds.left + (bounds.width() * 0.75f).toInt()
        // 向右拖拽看历史 K 线，再拖回最新
        device.drag(leftX, dragY, rightX, dragY, 24)
        device.waitForIdle()
        device.drag(rightX, dragY, leftX, dragY, 24)
        device.waitForIdle()

        tapTag(BenchmarkTags.KLINE_SUB_MACD, timeoutMs = 2_000L)
        tapTag(BenchmarkTags.KLINE_SUB_KDJ, timeoutMs = 2_000L)
        tapTag(BenchmarkTags.KLINE_SUB_RSI, timeoutMs = 2_000L)
        tapTag(BenchmarkTags.KLINE_SUB_VOL, timeoutMs = 2_000L)
    }

    // 2. 切换 K 线周期：分时 -> 周K -> 日K
    tapTag(BenchmarkTags.DETAIL_PERIOD_TIMELINE, timeoutMs = 3_000L)
    Thread.sleep(400)
    tapTag(BenchmarkTags.DETAIL_PERIOD_WEEKLY, timeoutMs = 3_000L)
    Thread.sleep(400)
    tapTag(BenchmarkTags.DETAIL_PERIOD_DAILY, timeoutMs = 3_000L)

    // 3. 切至「公告排雷」并滚动详情页
    tapTag(BenchmarkTags.DETAIL_BOTTOM_ANNOUNCEMENTS, timeoutMs = 3_000L)
    Thread.sleep(400)
    flingVertically(BenchmarkTags.DETAIL_SCROLL_CONTAINER, rounds = 1)
    tapTag(BenchmarkTags.DETAIL_BOTTOM_DECISION, timeoutMs = 3_000L)

    // 4. 返回自选页
    device.pressBack()
    device.wait(Until.hasObject(By.res(BenchmarkTags.NAV_WATCHLIST)), 5_000L)
}
