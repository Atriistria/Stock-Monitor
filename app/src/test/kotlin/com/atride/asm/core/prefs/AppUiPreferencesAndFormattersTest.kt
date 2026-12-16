package com.atride.asm.core.prefs

import com.atride.asm.core.format.MarketFormatters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUiPreferencesAndFormattersTest {

    @Test
    fun themeMode_migratesLegacyDarkFlagSafely() {
        assertEquals(ThemeMode.DARK, ThemeMode.fromKey(null, legacyIsDark = true))
        assertEquals(ThemeMode.LIGHT, ThemeMode.fromKey(null, legacyIsDark = false))
        assertEquals(ThemeMode.DARK, ThemeMode.fromKey(null, legacyIsDark = null))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromKey("system", legacyIsDark = false))
        assertEquals(ThemeMode.LIGHT, ThemeMode.fromKey("LIGHT", legacyIsDark = true))
    }

    @Test
    fun stockColorMode_parsesPolarityCleanly() {
        assertTrue(StockColorMode.fromKey(null).isRedUp)
        assertTrue(StockColorMode.fromKey("red_up").isRedUp)
        assertFalse(StockColorMode.fromKey("green_up").isRedUp)
    }

    @Test
    fun appLanguage_parsesLocaleTags() {
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromTag(""))
        assertEquals(AppLanguage.ZH_CN, AppLanguage.fromTag("zh-Hans-CN"))
        assertEquals(AppLanguage.ZH_CN, AppLanguage.fromTag("zh-CN"))
        assertEquals(AppLanguage.EN, AppLanguage.fromTag("en-US"))
        assertEquals(AppLanguage.EN, AppLanguage.fromTag("en"))
    }

    @Test
    fun marketFormatters_formatsDualCurrencyAndCompactAmounts() {
        assertEquals("¥0.0123", MarketFormatters.formatAiCost(0.0123, 0.0017, isChinese = true))
        assertEquals("$0.0017", MarketFormatters.formatAiCost(0.0123, 0.0017, isChinese = false))
        assertEquals("--", MarketFormatters.formatAiCost(0.0, 0.0, isChinese = true))
        assertEquals("--", MarketFormatters.formatAiCost(0.0, 0.0, isChinese = false))

        assertEquals("1.25亿", MarketFormatters.formatCompactAmount(125_000_000.0, isChinese = true))
        assertEquals("125.00M", MarketFormatters.formatCompactAmount(125_000_000.0, isChinese = false))
        assertEquals("1.50B", MarketFormatters.formatCompactAmount(1_500_000_000.0, isChinese = false))

        assertEquals("¥104,820.50", MarketFormatters.formatMoney(104_820.50))
        assertEquals("+¥4,820.50", MarketFormatters.formatMoney(4_820.50, signed = true))
        assertEquals("-¥320.10", MarketFormatters.formatMoney(-320.10, signed = true))
        assertEquals(MarketFormatters.MASKED_AMOUNT, MarketFormatters.formatMoney(104_820.50, hideBalance = true))
    }
}
