package com.atride.asm.core.prefs

import android.app.LocaleManager
import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import java.util.Locale

enum class ThemeMode(val key: String) {
    SYSTEM("system"),
    DARK("dark"),
    LIGHT("light");

    companion object {
        fun fromKey(raw: String?, legacyIsDark: Boolean? = null): ThemeMode {
            return entries.firstOrNull { it.key.equals(raw, ignoreCase = true) }
                ?: when (legacyIsDark) {
                    false -> LIGHT
                    true, null -> DARK
                }
        }
    }
}

enum class StockColorMode(val key: String) {
    RED_UP("red_up"),
    GREEN_UP("green_up");

    val isRedUp: Boolean
        get() = this == RED_UP

    companion object {
        fun fromKey(raw: String?): StockColorMode =
            entries.firstOrNull { it.key.equals(raw, ignoreCase = true) } ?: RED_UP
    }
}

enum class AppLanguage(val key: String, val languageTag: String) {
    SYSTEM("system", ""),
    ZH_CN("zh-CN", "zh-CN"),
    EN("en", "en");

    companion object {
        fun fromKey(raw: String?): AppLanguage =
            entries.firstOrNull { it.key.equals(raw, ignoreCase = true) } ?: SYSTEM

        fun fromTag(tag: String?): AppLanguage {
            val normalized = tag?.trim()?.lowercase(Locale.ROOT).orEmpty()
            return when {
                normalized.isBlank() -> SYSTEM
                normalized.startsWith("zh") -> ZH_CN
                normalized.startsWith("en") -> EN
                else -> SYSTEM
            }
        }
    }
}

@Immutable
data class AppUiPrefsSnapshot(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val stockColorMode: StockColorMode = StockColorMode.RED_UP,
    val language: AppLanguage = AppLanguage.SYSTEM,
    val hideBalance: Boolean = false
)

@Immutable
data class AppPreferencesController(
    val prefs: AppUiPrefsSnapshot = AppUiPrefsSnapshot(),
    val effectiveDarkTheme: Boolean = true,
    val onThemeModeChange: (ThemeMode) -> Unit = {},
    val onStockColorModeChange: (StockColorMode) -> Unit = {},
    val onLanguageChange: (AppLanguage) -> Unit = {},
    val onToggleHideBalance: () -> Unit = {}
)

val LocalAppPreferencesController = staticCompositionLocalOf {
    AppPreferencesController()
}

object AppUiPrefsStorage {
    const val PREFS_NAME = "stock_monitor_ui_prefs"
    private const val KEY_LEGACY_IS_DARK = "is_dark_theme"
    private const val KEY_THEME_MODE = "theme_mode"
    private const val KEY_STOCK_COLOR_MODE = "stock_color_mode"
    private const val KEY_LANGUAGE = "app_language"
    private const val KEY_HIDE_BALANCE = "hide_balance"

    fun open(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(context: Context): AppUiPrefsSnapshot {
        val sp = open(context)
        val legacyDark = if (sp.contains(KEY_LEGACY_IS_DARK)) {
            sp.getBoolean(KEY_LEGACY_IS_DARK, true)
        } else {
            null
        }
        val themeMode = ThemeMode.fromKey(sp.getString(KEY_THEME_MODE, null), legacyDark)
        val colorMode = StockColorMode.fromKey(sp.getString(KEY_STOCK_COLOR_MODE, null))
        val language = AppLocaleHelper.readCurrentLanguage(context, sp)
        val hideBalance = sp.getBoolean(KEY_HIDE_BALANCE, false)
        return AppUiPrefsSnapshot(
            themeMode = themeMode,
            stockColorMode = colorMode,
            language = language,
            hideBalance = hideBalance
        )
    }

    fun saveThemeMode(context: Context, mode: ThemeMode) {
        val sp = open(context)
        sp.edit()
            .putString(KEY_THEME_MODE, mode.key)
            .putBoolean(KEY_LEGACY_IS_DARK, mode != ThemeMode.LIGHT)
            .apply()
    }

    fun saveStockColorMode(context: Context, mode: StockColorMode) {
        open(context).edit().putString(KEY_STOCK_COLOR_MODE, mode.key).apply()
    }

    fun saveLanguage(context: Context, language: AppLanguage) {
        open(context).edit().putString(KEY_LANGUAGE, language.key).apply()
    }

    fun saveHideBalance(context: Context, hide: Boolean) {
        open(context).edit().putBoolean(KEY_HIDE_BALANCE, hide).apply()
    }

    internal fun readPersistedLanguage(sp: SharedPreferences): AppLanguage =
        AppLanguage.fromKey(sp.getString(KEY_LANGUAGE, null))
}

object AppLocaleHelper {

    fun readCurrentLanguage(context: Context, sp: SharedPreferences = AppUiPrefsStorage.open(context)): AppLanguage {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val localeManager = context.getSystemService(LocaleManager::class.java)
            val locales = localeManager?.applicationLocales
            if (locales != null && !locales.isEmpty) {
                return AppLanguage.fromTag(locales.toLanguageTags())
            }
            return AppLanguage.SYSTEM
        }
        return AppUiPrefsStorage.readPersistedLanguage(sp)
    }

    /**
     * 应用语言切换：
     * - Android 13+ 使用官方原生 [LocaleManager]，自动与系统「应用语言」同步并平滑重建界面；
     * - Android 8–12 持久化至 SharedPreferences 并通过 [onLegacyRecreate] 重建 Activity 生效。
     */
    fun applyLanguage(
        context: Context,
        language: AppLanguage,
        onLegacyRecreate: () -> Unit
    ) {
        AppUiPrefsStorage.saveLanguage(context, language)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val localeManager = context.getSystemService(LocaleManager::class.java)
            val targetList = if (language == AppLanguage.SYSTEM) {
                LocaleList.getEmptyLocaleList()
            } else {
                LocaleList.forLanguageTags(language.languageTag)
            }
            localeManager?.applicationLocales = targetList
        } else {
            val targetLocale = when (language) {
                AppLanguage.SYSTEM -> Locale.getDefault()
                AppLanguage.ZH_CN -> Locale.SIMPLIFIED_CHINESE
                AppLanguage.EN -> Locale.ENGLISH
            }
            Locale.setDefault(targetLocale)
            onLegacyRecreate()
        }
    }

    /**
     * 供 MainActivity.attachBaseContext 在 Android 8–12 注入已选 Locale。
     * Android 13+ 由系统原生 LocaleManager 托管，直接返回 base。
     */
    fun wrapBaseContext(base: Context): Context {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return base
        }
        val language = AppUiPrefsStorage.readPersistedLanguage(AppUiPrefsStorage.open(base))
        if (language == AppLanguage.SYSTEM) {
            return base
        }
        val locale = Locale.forLanguageTag(language.languageTag)
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        config.setLayoutDirection(locale)
        return base.createConfigurationContext(config)
    }

    fun isChineseActive(context: Context): Boolean {
        val locales = context.resources.configuration.locales
        val active = if (!locales.isEmpty) locales[0] else Locale.getDefault()
        return active?.language.equals("zh", ignoreCase = true)
    }

    /**
     * 在 Activity 启动时将 JVM 默认 Locale 与当前 Activity Configuration 对齐，
     * 确保 ViewModel / Formatter / AI Prompt 读取 Locale.getDefault() 时与系统单应用语言完全同步。
     */
    fun syncDefaultLocale(context: Context) {
        val locales = context.resources.configuration.locales
        if (!locales.isEmpty) {
            val active = locales[0]
            if (active != null && Locale.getDefault() != active) {
                Locale.setDefault(active)
            }
        }
    }

    fun acceptLanguageTag(context: Context): String =
        if (isChineseActive(context)) "zh-CN" else "en-US"
}
