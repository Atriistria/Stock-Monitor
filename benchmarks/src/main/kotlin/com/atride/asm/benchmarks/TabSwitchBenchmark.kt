package com.atride.asm.benchmarks

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.ExperimentalMetricApi
import androidx.benchmark.macro.FrameTimingGfxInfoMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 5 个一级 Tab 连续切换帧率基准测试（盯盘 / 自选 / 模拟 / 监控 / AI）。
 * 使用 FrameTimingGfxInfoMetric（基于 dumpsys gfxinfo framestats），兼容小米 HyperOS 等 Perfetto RenderThread 切片受限的 ROM。
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
class TabSwitchBenchmark {

    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    @OptIn(ExperimentalMetricApi::class)
    @Test
    fun switchAllTopLevelTabs() {
        benchmarkRule.measureRepeated(
            packageName = TARGET_PACKAGE,
            metrics = listOf(FrameTimingGfxInfoMetric()),
            compilationMode = CompilationMode.Partial(),
            iterations = 5,
            setupBlock = {
                if (iteration == 0) {
                    pressHome()
                    startActivityAndWait()
                    waitForHomeReady()
                }
            }
        ) {
            cycleAllTopLevelTabs()
        }
    }
}
