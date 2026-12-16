package com.atride.asm.ui

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import com.atride.asm.core.prefs.AppPreferencesController
import com.atride.asm.core.prefs.AppUiPrefsSnapshot
import com.atride.asm.core.prefs.LocalAppPreferencesController
import com.atride.asm.core.prefs.ThemeMode
import com.atride.asm.ui.theme.FintechTheme
import com.atride.asm.ui.theme.LocalThemeModeController
import com.atride.asm.ui.theme.StockMonitorTheme
import com.atride.asm.ui.theme.ThemeModeController

@Preview(name = "phone", device = Devices.PHONE, showBackground = true)
@Preview(name = "phone_in_landscape", widthDp = 891, heightDp = 411, showBackground = true)
@Preview(name = "foldable", device = Devices.FOLDABLE, showBackground = true)
@Preview(name = "tablet", device = Devices.TABLET, showBackground = true)
@Preview(name = "desktop", device = Devices.DESKTOP, showBackground = true)
annotation class DevicePreviews

@Preview(
    name = "Obsidian Dark",
    device = Devices.PHONE,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    showBackground = true,
    backgroundColor = 0xFF0A0C10
)
@Preview(
    name = "Crisp Light",
    device = Devices.PHONE,
    uiMode = Configuration.UI_MODE_NIGHT_NO,
    showBackground = true,
    backgroundColor = 0xFFF7F8FA
)
annotation class ThemePreviews

@Preview(
    name = "Component Dark",
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    showBackground = true,
    backgroundColor = 0xFF0A0C10
)
@Preview(
    name = "Component Light",
    uiMode = Configuration.UI_MODE_NIGHT_NO,
    showBackground = true,
    backgroundColor = 0xFFF7F8FA
)
annotation class ComponentThemePreviews

/**
 * 统一预览容器：自动注入 [StockMonitorTheme] 与 [LocalThemeModeController]，
 * 默认跟随系统/预览 `uiMode`（`DevicePreviews` 下自动渲染 Obsidian Pro 暗黑盘面）。
 */
@Composable
fun StockMonitorPreview(
    darkTheme: Boolean = true,
    fillWidth: Boolean = false,
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(
        LocalThemeModeController provides ThemeModeController(isDark = darkTheme, onToggle = {}),
        LocalAppPreferencesController provides AppPreferencesController(
            prefs = AppUiPrefsSnapshot(themeMode = if (darkTheme) ThemeMode.DARK else ThemeMode.LIGHT),
            effectiveDarkTheme = darkTheme
        )
    ) {
        StockMonitorTheme(darkTheme = darkTheme) {
            Box(
                modifier = (if (fillWidth) Modifier.fillMaxWidth() else Modifier)
                    .background(FintechTheme.colors.bgCanvas)
            ) {
                content()
            }
        }
    }
}

/**
 * 随 `@ThemePreviews` / `@ComponentThemePreviews` 的 `uiMode` 自动切换 Obsidian Dark / Crisp Light。
 */
@Composable
fun StockMonitorAdaptiveThemePreview(
    fillWidth: Boolean = false,
    content: @Composable () -> Unit
) {
    StockMonitorPreview(
        darkTheme = isSystemInDarkTheme(),
        fillWidth = fillWidth,
        content = content
    )
}
