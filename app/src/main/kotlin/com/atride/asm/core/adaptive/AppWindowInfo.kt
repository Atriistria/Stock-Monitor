package com.atride.asm.core.adaptive

import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.window.core.layout.WindowSizeClass

/**
 * 应用层的窗口断点信息。
 *
 * 唯一数据来源是官方 [currentWindowAdaptiveInfo]：它由 WindowManager 计算，能正确反映
 * 分屏、自由窗口、折叠屏展开等场景，并且窗口尺寸变化时会触发重组。
 */
@Immutable
data class AppWindowInfo(val sizeClass: WindowSizeClass) {

    /** 窄窗口（手机竖屏）：只能单栏展示 */
    val isCompactWidth: Boolean
        get() = !sizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)

    /** 矮窗口（手机横屏 / 上下分屏 < 480dp）：需要收紧纵向高度与图表区避免裁切 */
    val isCompactHeight: Boolean
        get() = !sizeClass.isHeightAtLeastBreakpoint(WindowSizeClass.HEIGHT_DP_MEDIUM_LOWER_BOUND)

    /** 宽到可以同时放下列表和详情两栏（平板、折叠屏展开、分屏） */
    val canShowTwoPanes: Boolean
        get() = !isCompactWidth

    /** 平板横屏 / 桌面级窗口 */
    val isExpandedWidth: Boolean
        get() = sizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND)
}

/**
 * 在顶层 [com.atride.asm.StockMonitorApp] 统一计算一次并向下分发，
 * 避免 4 个 Tab 各自重复订阅 `currentWindowAdaptiveInfo()`。
 */
val LocalAppWindowInfo = compositionLocalOf<AppWindowInfo?> { null }

@Composable
fun rememberComputedAppWindowInfo(): AppWindowInfo {
    val adaptiveInfo = currentWindowAdaptiveInfo()
    return remember(adaptiveInfo) { AppWindowInfo(adaptiveInfo.windowSizeClass) }
}

@Composable
fun rememberAppWindowInfo(): AppWindowInfo {
    return LocalAppWindowInfo.current ?: rememberComputedAppWindowInfo()
}
