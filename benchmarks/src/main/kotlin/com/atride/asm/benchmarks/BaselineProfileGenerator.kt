package com.atride.asm.benchmarks

import androidx.annotation.RequiresApi
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 生产级 Baseline Profile + Startup Profile 生成器：
 * - [generateStartupProfile]：专录冷启动首屏路径（写入 startup-prof.txt，触发主 DEX 紧凑排布优化）；
 * - [generateFullBaselineProfile]：录全量高频 CUJ（5 Tab 切换、全市场榜/自选滚动、K 线绘制与拖动、公告排雷、模拟子 Tab）。
 *
 * 在连接真机后运行：`./gradlew :app:generateReleaseBaselineProfile`
 */
@LargeTest
@RequiresApi(28)
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val baselineProfileRule = BaselineProfileRule()

    @Test
    fun generateStartupProfile() {
        baselineProfileRule.collect(
            packageName = TARGET_PACKAGE,
            includeInStartupProfile = true
        ) {
            pressHome()
            startActivityAndWait()
            waitForHomeReady()
        }
    }

    @Test
    fun generateFullBaselineProfile() {
        baselineProfileRule.collect(
            packageName = TARGET_PACKAGE,
            includeInStartupProfile = false
        ) {
            pressHome()
            startActivityAndWait()
            waitForHomeReady()

            // 1. 行情实时榜与自选股高频列表滚动
            scrollMarketRankingAndWatchlistFlow()

            // 2. 个股详情 + K 线 Canvas 平移/指标/周期 + 公告排雷
            openStockDetailAndExploreKline()

            // 3. 模拟盘、监控与 AI 顶层 Tab 热路径
            tapTag(BenchmarkTags.NAV_SIMULATION)
            tapTag(BenchmarkTags.SIM_SUBTAB_POSITIONS, timeoutMs = 2_000L)
            tapTag(BenchmarkTags.SIM_SUBTAB_ORDERS_FILLS, timeoutMs = 2_000L)
            tapTag(BenchmarkTags.SIM_SUBTAB_REVIEW, timeoutMs = 2_000L)
            tapTag(BenchmarkTags.SIM_SUBTAB_OVERVIEW, timeoutMs = 2_000L)

            tapTag(BenchmarkTags.NAV_ANALYSIS)
            tapTag(BenchmarkTags.NAV_PROFILE)
            tapTag(BenchmarkTags.NAV_MONITOR)
        }
    }
}
