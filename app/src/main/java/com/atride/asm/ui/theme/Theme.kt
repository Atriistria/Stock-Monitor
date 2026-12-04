package com.atride.asm.ui.theme

import androidx.compose.foundation.LocalIndication
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.atride.asm.ui.component.FintechPressIndication

/**
 * 金融极简配色语义 Token（严格遵循 DESIGN.md，严禁 Material You 动态取色）。
 */
@Immutable
data class FintechColors(
    val isDark: Boolean,
    val bgCanvas: Color,
    val bgSurface: Color,
    val bgInteractive: Color,
    val hairline: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val rowHighlight: Color,
    val stockUp: Color = StockUp,
    val stockUpPillBg: Color = StockUpPillBg,
    val stockDown: Color = StockDown,
    val stockDownPillBg: Color = StockDownPillBg,
    val stockFlat: Color = StockFlat,
    val stockFlatPillBg: Color = StockFlatPillBg,
    val avgPriceLine: Color = AvgPriceLine
)

private val ObsidianDarkFintechColors = FintechColors(
    isDark = true,
    bgCanvas = DarkBgCanvas,
    bgSurface = DarkBgSurface,
    bgInteractive = DarkBgInteractive,
    hairline = DarkHairline,
    textPrimary = DarkTextPrimary,
    textSecondary = DarkTextSecondary,
    textMuted = DarkTextMuted,
    rowHighlight = DarkRowHighlight
)

private val CrispLightFintechColors = FintechColors(
    isDark = false,
    bgCanvas = LightBgCanvas,
    bgSurface = LightBgSurface,
    bgInteractive = LightBgInteractive,
    hairline = LightHairline,
    textPrimary = LightTextPrimary,
    textSecondary = LightTextSecondary,
    textMuted = LightTextMuted,
    rowHighlight = LightRowHighlight
)

val LocalFintechColors = staticCompositionLocalOf { ObsidianDarkFintechColors }

/**
 * 可选主题切换控制器（默认 Obsidian Pro 暗黑盘面，支持随时一键切换清爽日间盘面）。
 */
@Immutable
data class ThemeModeController(
    val isDark: Boolean,
    val onToggle: () -> Unit
)

val LocalThemeModeController = staticCompositionLocalOf {
    ThemeModeController(isDark = true, onToggle = {})
}

object FintechTheme {
    val colors: FintechColors
        @Composable
        @ReadOnlyComposable
        get() = LocalFintechColors.current
}

private val ObsidianDarkColorScheme = darkColorScheme(
    primary = BrandPrimary,
    onPrimary = Color.White,
    primaryContainer = BrandPrimaryContainer,
    onPrimaryContainer = DarkTextPrimary,
    secondary = AiAccent,
    onSecondary = Color.White,
    secondaryContainer = AiAccentContainer,
    onSecondaryContainer = DarkTextPrimary,
    background = DarkBgCanvas,
    onBackground = DarkTextPrimary,
    surface = DarkBgSurface,
    onSurface = DarkTextPrimary,
    surfaceVariant = DarkBgInteractive,
    onSurfaceVariant = DarkTextSecondary,
    surfaceContainerLowest = DarkBgCanvas,
    surfaceContainerLow = DarkBgSurface,
    surfaceContainer = DarkBgSurface,
    surfaceContainerHigh = DarkBgInteractive,
    surfaceContainerHighest = DarkBgInteractive,
    outline = DarkTextSecondary,
    outlineVariant = DarkHairline,
    error = StockUp,
    onError = Color.White
)

private val CrispLightColorScheme = lightColorScheme(
    primary = BrandPrimary,
    onPrimary = Color.White,
    primaryContainer = BrandPrimaryContainer,
    onPrimaryContainer = LightTextPrimary,
    secondary = AiAccent,
    onSecondary = Color.White,
    secondaryContainer = AiAccentContainer,
    onSecondaryContainer = LightTextPrimary,
    background = LightBgCanvas,
    onBackground = LightTextPrimary,
    surface = LightBgSurface,
    onSurface = LightTextPrimary,
    surfaceVariant = LightBgInteractive,
    onSurfaceVariant = LightTextSecondary,
    surfaceContainerLowest = LightBgCanvas,
    surfaceContainerLow = LightBgSurface,
    surfaceContainer = LightBgSurface,
    surfaceContainerHigh = LightBgInteractive,
    surfaceContainerHighest = LightBgInteractive,
    outline = LightTextSecondary,
    outlineVariant = LightHairline,
    error = StockUp,
    onError = Color.White
)

/**
 * 严格关闭 Material You 动态取色（dynamicColor 恒为禁用），
 * 默认采用 Obsidian Pro 暗黑专业盘面，并将默认重水波纹替换为克制的低透明度按压反馈。
 */
@Composable
fun StockMonitorTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val fintechColors = if (darkTheme) ObsidianDarkFintechColors else CrispLightFintechColors
    val colorScheme = if (darkTheme) ObsidianDarkColorScheme else CrispLightColorScheme
    val subtleIndication = remember(darkTheme) {
        FintechPressIndication(fintechColors.rowHighlight)
    }

    CompositionLocalProvider(
        LocalFintechColors provides fintechColors,
        LocalIndication provides subtleIndication
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content
        )
    }
}
