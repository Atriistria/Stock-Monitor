package com.atride.asm

import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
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
import com.atride.asm.ui.ComponentThemePreviews
import com.atride.asm.ui.StockMonitorAdaptiveThemePreview
import com.atride.asm.ui.component.FintechHairline
import com.atride.asm.ui.theme.BottomNavLabelStyle
import com.atride.asm.ui.theme.FintechTheme
import com.atride.asm.ui.theme.LocalThemeModeController
import com.atride.asm.ui.theme.StockMonitorTheme
import com.atride.asm.ui.theme.ThemeModeController

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uiPrefs = getSharedPreferences(UI_PREFS_NAME, MODE_PRIVATE)
        val initialDarkTheme = uiPrefs.getBoolean(KEY_IS_DARK_THEME, true)
        val initialBarStyle = if (initialDarkTheme) {
            SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        } else {
            SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
        }
        enableEdgeToEdge(
            statusBarStyle = initialBarStyle,
            navigationBarStyle = initialBarStyle
        )
        setContent {
            // DESIGN.md: Default to Obsidian Pro Dark Mode; persisted in SharedPreferences across cold restarts
            var isDarkTheme by rememberSaveable { mutableStateOf(initialDarkTheme) }

            LaunchedEffect(isDarkTheme) {
                val barStyle = if (isDarkTheme) {
                    SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                } else {
                    SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
            }

            val themeController = remember(isDarkTheme) {
                ThemeModeController(
                    isDark = isDarkTheme,
                    onToggle = {
                        val next = !isDarkTheme
                        isDarkTheme = next
                        uiPrefs.edit().putBoolean(KEY_IS_DARK_THEME, next).apply()
                    }
                )
            }

            CompositionLocalProvider(LocalThemeModeController provides themeController) {
                StockMonitorTheme(darkTheme = isDarkTheme) {
                    StockMonitorApp()
                }
            }
        }
    }

    private companion object {
        const val UI_PREFS_NAME = "stock_monitor_ui_prefs"
        const val KEY_IS_DARK_THEME = "is_dark_theme"
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun StockMonitorApp() {
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination
    val windowInfo = rememberComputedAppWindowInfo()

    val isDetailRoute = currentDestination?.hierarchy?.any {
        it.hasRoute(AppRoute.StockDetail::class)
    } == true

    val onSelectDestination = remember(navController) {
        { destination: TopLevelDestination ->
            navController.navigateToTopLevel(destination)
        }
    }

    CompositionLocalProvider(LocalAppWindowInfo provides windowInfo) {
        Scaffold(
            containerColor = FintechTheme.colors.bgCanvas,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                if (!isDetailRoute) {
                    FintechBottomBar(
                        currentDestination = currentDestination,
                        onSelectDestination = onSelectDestination
                    )
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .semantics { testTagsAsResourceId = true }
        ) { innerPadding ->
            AppNavHost(
                navController = navController,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            )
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
    currentDestination: androidx.navigation.NavDestination?,
    onSelectDestination: (TopLevelDestination) -> Unit
) {
    val selectedDestination = TopLevelDestination.entries.firstOrNull { destination ->
        currentDestination?.hierarchy?.any { it.hasRoute(destination.route::class) } == true
    }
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
                        contentDescription = destination.title,
                        tint = tint,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = destination.title,
                        style = BottomNavLabelStyle,
                        color = tint,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@ComponentThemePreviews
@Composable
private fun FintechBottomBarPreview() {
    StockMonitorAdaptiveThemePreview(fillWidth = true) {
        FintechBottomBarContent(
            selectedDestination = TopLevelDestination.SIMULATION,
            onSelectDestination = {}
        )
    }
}
