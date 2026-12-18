package com.atride.asm

import android.content.Context
import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.atride.asm.core.adaptive.LocalAppWindowInfo
import com.atride.asm.core.adaptive.rememberComputedAppWindowInfo
import com.atride.asm.core.navigation.AppNavHost
import com.atride.asm.core.navigation.AppRoute
import com.atride.asm.core.navigation.TopLevelDestination
import com.atride.asm.core.navigation.navigateToTopLevel
import com.atride.asm.core.prefs.AppLocaleHelper
import com.atride.asm.core.prefs.AppPreferencesController
import com.atride.asm.core.prefs.AppUiPrefsStorage
import com.atride.asm.core.prefs.LocalAppPreferencesController
import com.atride.asm.core.prefs.ThemeMode
import com.atride.asm.ui.ComponentThemePreviews
import com.atride.asm.ui.StockMonitorAdaptiveThemePreview
import com.atride.asm.ui.component.FintechHairline
import com.atride.asm.ui.theme.BottomNavLabelStyle
import com.atride.asm.ui.theme.BrandPrimary
import com.atride.asm.ui.theme.FintechTheme
import com.atride.asm.ui.theme.LocalThemeModeController
import com.atride.asm.ui.theme.StockMonitorTheme
import com.atride.asm.ui.theme.ThemeModeController

class MainActivity : ComponentActivity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocaleHelper.wrapBaseContext(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppLocaleHelper.syncDefaultLocale(this)
        val initialPrefs = AppUiPrefsStorage.load(this)
        val initialBarDark = initialPrefs.themeMode != ThemeMode.LIGHT
        val initialBarStyle = if (initialBarDark) {
            SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        } else {
            SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
        }
        enableEdgeToEdge(
            statusBarStyle = initialBarStyle,
            navigationBarStyle = initialBarStyle
        )
        setContent {
            var prefs by remember { mutableStateOf(initialPrefs) }
            val systemDark = isSystemInDarkTheme()
            val effectiveDarkTheme = when (prefs.themeMode) {
                ThemeMode.SYSTEM -> systemDark
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
            }

            LaunchedEffect(effectiveDarkTheme) {
                val barStyle = if (effectiveDarkTheme) {
                    SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                } else {
                    SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
            }

            val prefsController = remember(prefs, effectiveDarkTheme) {
                AppPreferencesController(
                    prefs = prefs,
                    effectiveDarkTheme = effectiveDarkTheme,
                    onThemeModeChange = { next ->
                        prefs = prefs.copy(themeMode = next)
                        AppUiPrefsStorage.saveThemeMode(this@MainActivity, next)
                    },
                    onStockColorModeChange = { next ->
                        prefs = prefs.copy(stockColorMode = next)
                        AppUiPrefsStorage.saveStockColorMode(this@MainActivity, next)
                    },
                    onLanguageChange = { next ->
                        prefs = prefs.copy(language = next)
                        AppLocaleHelper.applyLanguage(
                            context = this@MainActivity,
                            language = next,
                            onLegacyRecreate = { recreate() }
                        )
                    },
                    onToggleHideBalance = {
                        val next = !prefs.hideBalance
                        prefs = prefs.copy(hideBalance = next)
                        AppUiPrefsStorage.saveHideBalance(this@MainActivity, next)
                    }
                )
            }

            val legacyThemeController = remember(effectiveDarkTheme, prefsController) {
                ThemeModeController(
                    isDark = effectiveDarkTheme,
                    onToggle = {
                        val nextMode = if (effectiveDarkTheme) ThemeMode.LIGHT else ThemeMode.DARK
                        prefsController.onThemeModeChange(nextMode)
                    }
                )
            }

            CompositionLocalProvider(
                LocalAppPreferencesController provides prefsController,
                LocalThemeModeController provides legacyThemeController
            ) {
                StockMonitorTheme(
                    darkTheme = effectiveDarkTheme,
                    isRedUp = prefs.stockColorMode.isRedUp
                ) {
                    StockMonitorApp()
                }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun StockMonitorApp() {
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination
    val windowInfo = rememberComputedAppWindowInfo()

    val isSecondaryRoute = currentDestination?.hierarchy?.any {
        it.hasRoute(AppRoute.StockDetail::class) ||
            it.hasRoute(AppRoute.Settings::class) ||
            it.hasRoute(AppRoute.Glossary::class) ||
            it.hasRoute(AppRoute.PersonalLedger::class) ||
            it.hasRoute(AppRoute.Tasks::class)
    } == true

    val onSelectDestination = remember(navController) {
        { destination: TopLevelDestination ->
            navController.navigateToTopLevel(destination)
        }
    }

    val selectedDestination = TopLevelDestination.entries.firstOrNull { destination ->
        currentDestination?.hierarchy?.any { it.hasRoute(destination.route::class) } == true
    }

    // Tier 3 关键保证：用 movableContentOf 保持同一棵 AppNavHost 实例，
    // 折叠屏展开/合起、横竖屏跨越 600dp 断点时绝不销毁重建子页面与列表滚动状态。
    val navHostContent = remember(navController) {
        movableContentOf {
            AppNavHost(
                navController = navController,
                modifier = Modifier.fillMaxSize()
            )
        }
    }

    CompositionLocalProvider(LocalAppWindowInfo provides windowInfo) {
        if (windowInfo.isCompactWidth) {
            Scaffold(
                containerColor = FintechTheme.colors.bgCanvas,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                bottomBar = {
                    if (!isSecondaryRoute) {
                        FintechBottomBar(
                            selectedDestination = selectedDestination,
                            onSelectDestination = onSelectDestination
                        )
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .background(FintechTheme.colors.bgCanvas)
                    .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                    .semantics { testTagsAsResourceId = true }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    navHostContent()
                }
            }
        } else {
            // 平板 / 折叠屏展开 / 横屏宽窗口：自动切换为极简 72.dp 左侧金融导航轨道
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .background(FintechTheme.colors.bgCanvas)
                    .semantics { testTagsAsResourceId = true }
            ) {
                if (!isSecondaryRoute) {
                    FintechNavigationRail(
                        selectedDestination = selectedDestination,
                        isCompactHeight = windowInfo.isCompactHeight,
                        onSelectDestination = onSelectDestination
                    )
                    VerticalDivider(
                        thickness = 0.5.dp,
                        color = FintechTheme.colors.hairline,
                        modifier = Modifier.fillMaxHeight()
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .windowInsetsPadding(
                            WindowInsets.displayCutout.only(
                                if (isSecondaryRoute) WindowInsetsSides.Horizontal else WindowInsetsSides.End
                            )
                        )
                        .windowInsetsPadding(
                            WindowInsets.navigationBars.only(WindowInsetsSides.Bottom + WindowInsetsSides.End)
                        )
                ) {
                    navHostContent()
                }
            }
        }
    }
}

/**
 * DESIGN.md 极简自定义底部导航栏：
 * - 严禁 Material 3 默认大胶囊指示器；
 * - 56.dp 紧凑高度 + 0.5.dp 顶部极细分割线 + 纯色图标与 10.sp 文字高亮。
 */
@Composable
private fun FintechBottomBar(
    selectedDestination: TopLevelDestination?,
    onSelectDestination: (TopLevelDestination) -> Unit
) {
    FintechBottomBarContent(
        selectedDestination = selectedDestination,
        onSelectDestination = onSelectDestination
    )
}

@Composable
internal fun FintechBottomBarContent(
    selectedDestination: TopLevelDestination?,
    onSelectDestination: (TopLevelDestination) -> Unit
) {
    val colors = FintechTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.bgCanvas)
            .navigationBarsPadding()
    ) {
        FintechHairline()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TopLevelDestination.entries.forEach { destination ->
                val selected = destination == selectedDestination
                val tint = if (selected) colors.textPrimary else colors.textMuted
                val label = stringResource(destination.titleRes)
                val interactionSource = remember { MutableInteractionSource() }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .testTag("nav_tab_${destination.name.lowercase()}")
                        .clickable(
                            interactionSource = interactionSource,
                            indication = null
                        ) {
                            if (!selected) onSelectDestination(destination)
                        }
                ) {
                    Icon(
                        imageVector = destination.icon,
                        contentDescription = label,
                        tint = tint,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = label,
                        style = BottomNavLabelStyle,
                        color = tint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * 宽屏 / 平板 / 折叠屏极简左侧导航轨（严格继承 DESIGN.md 风格，拒绝笨重胶囊底色）。
 */
@Composable
internal fun FintechNavigationRail(
    selectedDestination: TopLevelDestination?,
    isCompactHeight: Boolean = false,
    onSelectDestination: (TopLevelDestination) -> Unit
) {
    val colors = FintechTheme.colors
    val itemHeight = if (isCompactHeight) 44.dp else 54.dp
    val itemSpacing = if (isCompactHeight) 2.dp else 8.dp
    Column(
        modifier = Modifier
            .background(colors.bgCanvas)
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Start))
            .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Start + WindowInsetsSides.Bottom))
            .width(72.dp)
            .fillMaxHeight()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(vertical = if (isCompactHeight) 6.dp else 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(itemSpacing)
    ) {
        TopLevelDestination.entries.forEach { destination ->
            val selected = destination == selectedDestination
            val tint = if (selected) colors.textPrimary else colors.textMuted
            val label = stringResource(destination.titleRes)
            val interactionSource = remember { MutableInteractionSource() }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(itemHeight)
                    .testTag("nav_tab_${destination.name.lowercase()}")
                    .clickable(
                        interactionSource = interactionSource,
                        indication = null
                    ) {
                        if (!selected) onSelectDestination(destination)
                    }
            ) {
                Box(
                    modifier = Modifier
                        .width(2.5.dp)
                        .height(if (isCompactHeight) 18.dp else 22.dp)
                        .clip(RoundedCornerShape(topEnd = 2.dp, bottomEnd = 2.dp))
                        .background(if (selected) BrandPrimary else Color.Transparent)
                )
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    Icon(
                        imageVector = destination.icon,
                        contentDescription = label,
                        tint = tint,
                        modifier = Modifier.size(if (isCompactHeight) 19.dp else 22.dp)
                    )
                    Spacer(modifier = Modifier.height(if (isCompactHeight) 2.dp else 4.dp))
                    Text(
                        text = label,
                        style = BottomNavLabelStyle,
                        color = tint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(2.5.dp))
            }
        }
    }
}

@ComponentThemePreviews
@Composable
private fun FintechBottomBarPreview() {
    StockMonitorAdaptiveThemePreview(fillWidth = true) {
        FintechBottomBarContent(
            selectedDestination = TopLevelDestination.PROFILE,
            onSelectDestination = {}
        )
    }
}
