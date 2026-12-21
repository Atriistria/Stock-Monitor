package com.atride.asm.feature.profile.ui

import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.atride.asm.BuildConfig
import com.atride.asm.R
import com.atride.asm.core.adaptive.AppWindowInfo
import com.atride.asm.core.adaptive.rememberAppWindowInfo
import com.atride.asm.core.format.MarketFormatters
import com.atride.asm.core.model.PersonalLedgerSummary
import com.atride.asm.core.prefs.AppLanguage
import com.atride.asm.core.prefs.LocalAppPreferencesController
import com.atride.asm.core.prefs.StockColorMode
import com.atride.asm.core.prefs.ThemeMode
import com.atride.asm.data.ai.AiProviderConfig
import com.atride.asm.data.ai.LlmProviderDialect
import com.atride.asm.feature.glossary.data.GlossaryCatalog
import com.atride.asm.feature.profile.ProfileViewModel
import com.atride.asm.feature.profile.model.AggregatedPaperSummary
import com.atride.asm.feature.profile.model.ProfileLedgerTab
import com.atride.asm.feature.profile.model.ProfileUiEffect
import com.atride.asm.feature.profile.model.ProfileUiIntent
import com.atride.asm.feature.profile.model.ProfileUiState
import com.atride.asm.ui.DevicePreviews
import com.atride.asm.ui.StockMonitorPreview
import com.atride.asm.ui.ThemePreviews
import com.atride.asm.ui.component.AgentServerConfigDialog
import com.atride.asm.ui.component.FintechHairline
import com.atride.asm.ui.component.LlmProfilesManagerDialog
import com.atride.asm.ui.component.PercentChangePill
import com.atride.asm.ui.component.fintechRowClickable
import com.atride.asm.ui.i18n.tr
import com.atride.asm.ui.theme.AiAccent
import com.atride.asm.ui.theme.AiAccentContainer
import com.atride.asm.ui.theme.AppIcons
import com.atride.asm.ui.theme.BadgeTextStyle
import com.atride.asm.ui.theme.BrandPrimary
import com.atride.asm.ui.theme.BrandPrimaryContainer
import com.atride.asm.ui.theme.CodeTextStyle
import com.atride.asm.ui.theme.FintechTheme
import com.atride.asm.ui.theme.HeroPriceStyle
import com.atride.asm.ui.theme.MarketTagSz
import com.atride.asm.ui.theme.MarketTagSzBg
import com.atride.asm.ui.theme.NumericStyle
import com.atride.asm.ui.theme.ScreenTitleStyle
import com.atride.asm.ui.theme.StockNameStyle
import com.atride.asm.ui.theme.WarningAmber
import com.atride.asm.ui.theme.WarningContainer
import org.koin.androidx.compose.koinViewModel
import java.util.Locale

@Composable
fun ProfileScreen(
    onNavigateToSettings: () -> Unit,
    onNavigateToTasks: () -> Unit,
    onNavigateToGlossary: () -> Unit = {},
    onNavigateToPersonalLedger: (openImport: Boolean) -> Unit = {},
    onNavigateToSimulation: () -> Unit,
    onNavigateToWatchlist: () -> Unit,
    viewModel: ProfileViewModel = koinViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val windowInfo = rememberAppWindowInfo()

    LaunchedEffect(viewModel) {
        viewModel.effect.collect { effect ->
            when (effect) {
                is ProfileUiEffect.ShowToast ->
                    Toast.makeText(context, effect.message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    ProfileContent(
        state = state,
        windowInfo = windowInfo,
        onIntent = viewModel::sendIntent,
        onNavigateToSettings = onNavigateToSettings,
        onNavigateToTasks = onNavigateToTasks,
        onNavigateToGlossary = onNavigateToGlossary,
        onNavigateToPersonalLedger = onNavigateToPersonalLedger,
        onNavigateToSimulation = onNavigateToSimulation,
        onNavigateToWatchlist = onNavigateToWatchlist,
        onFetchModels = viewModel::fetchAvailableModels
    )
}

@Composable
fun ProfileContent(
    state: ProfileUiState,
    windowInfo: AppWindowInfo,
    onIntent: (ProfileUiIntent) -> Unit,
    onNavigateToSettings: () -> Unit,
    onNavigateToTasks: () -> Unit,
    onNavigateToGlossary: () -> Unit = {},
    onNavigateToPersonalLedger: (openImport: Boolean) -> Unit = {},
    onNavigateToSimulation: () -> Unit,
    onNavigateToWatchlist: () -> Unit,
    onFetchModels: (suspend (apiKey: String, baseUrl: String, dialect: LlmProviderDialect) -> Result<List<String>>)? = null
) {
    val colors = FintechTheme.colors
    val prefsController = LocalAppPreferencesController.current
    val hideBalance = prefsController.prefs.hideBalance
    val primaryScrollState = rememberScrollState()
    val secondaryScrollState = rememberScrollState()

    val settingsSummary = buildSettingsSummary(
        themeMode = prefsController.prefs.themeMode,
        language = prefsController.prefs.language,
        colorMode = prefsController.prefs.stockColorMode
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bgCanvas)
    ) {
        ProfileTopBar(
            isServerOnline = state.isServerOnline,
            isCheckingServer = state.isCheckingServer,
            hideBalance = hideBalance,
            onServerStatusClick = { onIntent(ProfileUiIntent.OpenServerDialog) },
            onTogglePrivacy = prefsController.onToggleHideBalance,
            onOpenSettings = onNavigateToSettings
        )
        FintechHairline()

        if (windowInfo.canShowTwoPanes) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter
            ) {
                Row(
                    modifier = Modifier
                        .widthIn(max = 1120.dp)
                        .fillMaxSize()
                ) {
                    Column(
                        modifier = Modifier
                            .weight(0.46f)
                            .fillMaxHeight()
                            .verticalScroll(primaryScrollState)
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        PortfolioVaultCard(
                            selectedTab = state.selectedLedgerTab,
                            summary = state.paperSummary,
                            personalSummary = state.personalLedgerSummary,
                            isServerOnline = state.isServerOnline,
                            isCheckingServer = state.isCheckingServer,
                            hideBalance = hideBalance,
                            onSelectTab = { onIntent(ProfileUiIntent.SelectLedgerTab(it)) },
                            onRefresh = { onIntent(ProfileUiIntent.Refresh) },
                            onOpenSimulation = onNavigateToSimulation,
                            onOpenServerConfig = { onIntent(ProfileUiIntent.OpenServerDialog) },
                            onOpenPersonalLedger = onNavigateToPersonalLedger
                        )
                        WorkspaceKpiStrip(
                            watchlistCount = state.watchlistCount,
                            runningTaskCount = state.runningTaskCount,
                            totalTaskCount = state.totalTaskCount,
                            aiConfig = state.aiConfig,
                            onWatchlistClick = onNavigateToWatchlist,
                            onTasksClick = onNavigateToTasks,
                            onModelsClick = { onIntent(ProfileUiIntent.OpenModelsDialog) }
                        )
                    }

                    VerticalDivider(
                        thickness = 0.5.dp,
                        color = colors.hairline,
                        modifier = Modifier.fillMaxHeight()
                    )

                    Column(
                        modifier = Modifier
                            .weight(0.54f)
                            .fillMaxHeight()
                            .verticalScroll(secondaryScrollState)
                            .padding(bottom = 24.dp)
                    ) {
                        ProfileActionSections(
                            state = state,
                            settingsSummary = settingsSummary,
                            onNavigateToTasks = onNavigateToTasks,
                            onNavigateToGlossary = onNavigateToGlossary,
                            onOpenModels = { onIntent(ProfileUiIntent.OpenModelsDialog) },
                            onOpenServer = { onIntent(ProfileUiIntent.OpenServerDialog) },
                            onNavigateToSettings = onNavigateToSettings
                        )
                        ProfileFooter()
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(primaryScrollState)
                    .padding(bottom = 24.dp)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    PortfolioVaultCard(
                        selectedTab = state.selectedLedgerTab,
                        summary = state.paperSummary,
                        personalSummary = state.personalLedgerSummary,
                        isServerOnline = state.isServerOnline,
                        isCheckingServer = state.isCheckingServer,
                        hideBalance = hideBalance,
                        onSelectTab = { onIntent(ProfileUiIntent.SelectLedgerTab(it)) },
                        onRefresh = { onIntent(ProfileUiIntent.Refresh) },
                        onOpenSimulation = onNavigateToSimulation,
                        onOpenServerConfig = { onIntent(ProfileUiIntent.OpenServerDialog) },
                        onOpenPersonalLedger = onNavigateToPersonalLedger
                    )
                    WorkspaceKpiStrip(
                        watchlistCount = state.watchlistCount,
                        runningTaskCount = state.runningTaskCount,
                        totalTaskCount = state.totalTaskCount,
                        aiConfig = state.aiConfig,
                        onWatchlistClick = onNavigateToWatchlist,
                        onTasksClick = onNavigateToTasks,
                        onModelsClick = { onIntent(ProfileUiIntent.OpenModelsDialog) }
                    )
                }

                ProfileActionSections(
                    state = state,
                    settingsSummary = settingsSummary,
                    onNavigateToTasks = onNavigateToTasks,
                    onNavigateToGlossary = onNavigateToGlossary,
                    onOpenModels = { onIntent(ProfileUiIntent.OpenModelsDialog) },
                    onOpenServer = { onIntent(ProfileUiIntent.OpenServerDialog) },
                    onNavigateToSettings = onNavigateToSettings
                )
                ProfileFooter()
            }
        }
    }

    if (state.isModelsDialogVisible) {
        LlmProfilesManagerDialog(
            config = state.aiConfig,
            boundPortfolioNamesByProfileId = state.boundPortfolioNamesByProfileId,
            isTesting = state.isTestingProfile,
            testMessage = state.profileTestMessage,
            testSuccess = state.profileTestSuccess,
            onDismiss = { onIntent(ProfileUiIntent.CloseModelsDialog) },
            onSelectActive = { onIntent(ProfileUiIntent.SelectActiveProfile(it)) },
            onUpsertProfile = { profile, makeDefault ->
                onIntent(ProfileUiIntent.UpsertProfile(profile, makeDefault))
            },
            onDeleteProfile = { onIntent(ProfileUiIntent.DeleteProfile(it)) },
            onTestProfile = { onIntent(ProfileUiIntent.TestProfile(it)) },
            onFetchModels = onFetchModels,
            onClearTestMessage = { onIntent(ProfileUiIntent.ClearProfileTestMessage) },
            onUpdateAgentServerUrl = { onIntent(ProfileUiIntent.UpdateAgentServerUrl(it)) },
            showAgentServerField = false
        )
    }

    if (state.isServerDialogVisible) {
        AgentServerConfigDialog(
            currentUrl = state.aiConfig.normalizedAgentServerUrl,
            isChecking = state.isCheckingServer,
            testMessage = state.serverTestMessage,
            testSuccess = state.serverTestSuccess,
            hithinkStatus = state.hithinkStatus,
            isTestingHithink = state.isTestingHithink,
            hithinkTestMessage = state.hithinkTestMessage,
            hithinkTestSuccess = state.hithinkTestSuccess,
            onDismiss = { onIntent(ProfileUiIntent.CloseServerDialog) },
            onTest = { onIntent(ProfileUiIntent.TestAgentServer(it)) },
            onSave = { onIntent(ProfileUiIntent.UpdateAgentServerUrl(it)) },
            onSaveHithinkKey = { onIntent(ProfileUiIntent.SaveHithinkApiKey(it)) },
            onClearHithinkKey = { onIntent(ProfileUiIntent.ClearHithinkApiKey) },
            onTestHithinkKey = { onIntent(ProfileUiIntent.TestHithinkApiKey(it)) }
        )
    }
}

@Composable
private fun ProfileTopBar(
    isServerOnline: Boolean,
    isCheckingServer: Boolean,
    hideBalance: Boolean,
    onServerStatusClick: () -> Unit,
    onTogglePrivacy: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val colors = FintechTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.bgCanvas)
            .statusBarsPadding()
            .height(48.dp)
            .padding(start = 16.dp, end = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f)
        ) {
            Text(
                text = stringResource(R.string.profile_title),
                style = ScreenTitleStyle,
                color = colors.textPrimary,
                maxLines = 1
            )
            val statusDot = when {
                isCheckingServer -> WarningAmber
                isServerOnline -> colors.statusOk
                else -> colors.textMuted
            }
            val statusLabel = when {
                isCheckingServer -> stringResource(R.string.common_status_checking)
                isServerOnline -> stringResource(R.string.profile_agent_online)
                else -> stringResource(R.string.profile_agent_offline)
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(colors.bgSurface)
                    .border(0.5.dp, colors.hairline, RoundedCornerShape(5.dp))
                    .clickable(onClick = onServerStatusClick)
                    .padding(horizontal = 7.dp, vertical = 3.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(statusDot)
                )
                Text(
                    text = statusLabel,
                    style = BadgeTextStyle.copy(fontSize = 9.5.sp),
                    color = if (isServerOnline) colors.textPrimary else colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onTogglePrivacy, modifier = Modifier.size(38.dp)) {
                Icon(
                    imageVector = if (hideBalance) AppIcons.VisibilityOff else AppIcons.Visibility,
                    contentDescription = stringResource(R.string.profile_toggle_privacy),
                    tint = colors.textSecondary,
                    modifier = Modifier.size(19.dp)
                )
            }
            IconButton(onClick = onOpenSettings, modifier = Modifier.size(38.dp)) {
                Icon(
                    imageVector = AppIcons.Settings,
                    contentDescription = stringResource(R.string.settings_title),
                    tint = colors.textPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

/**
 * 核心资金与仓位总览金库卡片（Obsidian Pro 金融终端质感）：
 * - 默认汇总模拟盘实时总资产、持仓市值、可用现金与综合仓位水位；
 * - 顶栏预留「实盘账本」切换入口，后续接入个人实盘资金与持仓统计时零改动扩展。
 */
@Composable
private fun PortfolioVaultCard(
    selectedTab: ProfileLedgerTab,
    summary: AggregatedPaperSummary,
    personalSummary: PersonalLedgerSummary,
    isServerOnline: Boolean,
    isCheckingServer: Boolean,
    hideBalance: Boolean,
    onSelectTab: (ProfileLedgerTab) -> Unit,
    onRefresh: () -> Unit,
    onOpenSimulation: () -> Unit,
    onOpenServerConfig: () -> Unit,
    onOpenPersonalLedger: (openImport: Boolean) -> Unit
) {
    val colors = FintechTheme.colors
    val sheenBrush = Brush.verticalGradient(
        colors = listOf(
            BrandPrimary.copy(alpha = if (colors.isDark) 0.08f else 0.05f),
            Color.Transparent
        )
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.bgSurface)
            .background(sheenBrush)
            .border(0.5.dp, colors.hairline, RoundedCornerShape(12.dp))
    ) {
        // Vault 顶部切换条：模拟汇总 | 实盘账本
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 8.dp, top = 10.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(7.dp))
                    .background(colors.bgCanvas)
                    .border(0.5.dp, colors.hairline, RoundedCornerShape(7.dp))
                    .padding(2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LedgerPillTab(
                    label = stringResource(R.string.profile_ledger_paper),
                    badge = null,
                    selected = selectedTab == ProfileLedgerTab.PAPER,
                    onClick = { onSelectTab(ProfileLedgerTab.PAPER) }
                )
                val liveBadge = if (personalSummary.positions.isNotEmpty()) {
                    personalSummary.positions.size.toString()
                } else {
                    tr("本地", "Local")
                }
                LedgerPillTab(
                    label = stringResource(R.string.profile_ledger_live),
                    badge = liveBadge,
                    selected = selectedTab == ProfileLedgerTab.LIVE_RESERVED,
                    onClick = { onSelectTab(ProfileLedgerTab.LIVE_RESERVED) }
                )
            }

            IconButton(
                onClick = onRefresh,
                enabled = !isCheckingServer,
                modifier = Modifier.size(30.dp)
            ) {
                Icon(
                    imageVector = AppIcons.Refresh,
                    contentDescription = stringResource(R.string.common_refresh),
                    tint = if (isCheckingServer) colors.textMuted else colors.textSecondary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        AnimatedContent(
            targetState = selectedTab,
            transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(120)) },
            label = "profile_ledger_tab"
        ) { tab ->
            when (tab) {
                ProfileLedgerTab.PAPER -> {
                    PaperLedgerVaultBody(
                        summary = summary,
                        isServerOnline = isServerOnline,
                        hideBalance = hideBalance,
                        onOpenSimulation = onOpenSimulation,
                        onOpenServerConfig = onOpenServerConfig
                    )
                }
                ProfileLedgerTab.LIVE_RESERVED -> {
                    PersonalLiveLedgerVaultBody(
                        summary = personalSummary,
                        hideBalance = hideBalance,
                        onOpenLedger = { onOpenPersonalLedger(false) },
                        onOpenImport = { onOpenPersonalLedger(true) }
                    )
                }
            }
        }
    }
}

@Composable
private fun LedgerPillTab(
    label: String,
    badge: String?,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = FintechTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(if (selected) colors.bgInteractive else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 4.dp)
    ) {
        Text(
            text = label,
            style = NumericStyle.copy(
                fontSize = 11.5.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
            ),
            color = if (selected) colors.textPrimary else colors.textSecondary,
            maxLines = 1
        )
        if (badge != null) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(3.dp))
                    .background(AiAccentContainer)
                    .padding(horizontal = 4.dp, vertical = 1.dp)
            ) {
                Text(
                    text = badge,
                    style = BadgeTextStyle.copy(fontSize = 8.5.sp),
                    color = AiAccent,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun PaperLedgerVaultBody(
    summary: AggregatedPaperSummary,
    isServerOnline: Boolean,
    hideBalance: Boolean,
    onOpenSimulation: () -> Unit,
    onOpenServerConfig: () -> Unit
) {
    val colors = FintechTheme.colors
    val animatedExposure by animateFloatAsState(
        targetValue = (summary.exposureRatioPct / 100.0).toFloat().coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 420),
        label = "exposure_bar"
    )

    Column(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "${stringResource(R.string.profile_total_assets)} (CNY)",
                style = CodeTextStyle.copy(fontSize = 11.sp),
                color = colors.textSecondary
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (summary.hasData) {
                        MarketFormatters.formatMoney(
                            amount = summary.totalEquity,
                            hideBalance = hideBalance
                        )
                    } else {
                        if (hideBalance) MarketFormatters.MASKED_AMOUNT else "--"
                    },
                    style = HeroPriceStyle.copy(fontSize = 30.sp, lineHeight = 34.sp),
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (summary.hasData) {
                    Spacer(modifier = Modifier.width(8.dp))
                    PercentChangePill(
                        changeRatePct = summary.totalReturnPct,
                        isRedUp = colors.isRedUp
                    )
                }
            }

            if (summary.hasData) {
                val pnlColor = colors.quoteColor(summary.totalPnl)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.sim_total_return),
                        style = CodeTextStyle.copy(fontSize = 11.sp),
                        color = colors.textMuted
                    )
                    Text(
                        text = MarketFormatters.formatMoney(
                            amount = summary.totalPnl,
                            signed = true,
                            hideBalance = hideBalance
                        ),
                        style = NumericStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                        color = if (hideBalance) colors.textSecondary else pnlColor,
                        maxLines = 1
                    )
                }
            }

            // 仓位水位进度条
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.profile_exposure_ratio),
                        style = CodeTextStyle.copy(fontSize = 11.sp),
                        color = colors.textSecondary
                    )
                    Text(
                        text = if (summary.hasData) {
                            String.format(Locale.US, "%.1f%%", summary.exposureRatioPct)
                        } else {
                            "--%"
                        },
                        style = NumericStyle.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
                        color = colors.textPrimary
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(colors.bgInteractive)
                ) {
                    if (summary.hasData && animatedExposure > 0.005f) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(animatedExposure)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(3.dp))
                                .background(BrandPrimary)
                        )
                    }
                }
            }

            // 三列精密资金拆解（无嵌套边框，0.5dp 垂直分割线）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .padding(top = 4.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                VaultMetricCell(
                    label = stringResource(R.string.profile_position_value),
                    value = if (summary.hasData) {
                        MarketFormatters.formatMoney(summary.totalPositionValue, hideBalance = hideBalance)
                    } else {
                        "--"
                    },
                    modifier = Modifier.weight(1f)
                )
                VerticalDivider(
                    thickness = 0.5.dp,
                    color = colors.hairline,
                    modifier = Modifier.padding(vertical = 4.dp)
                )
                VaultMetricCell(
                    label = stringResource(R.string.profile_available_cash),
                    value = if (summary.hasData) {
                        MarketFormatters.formatMoney(summary.totalCashBalance, hideBalance = hideBalance)
                    } else {
                        "--"
                    },
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 10.dp)
                )
                VerticalDivider(
                    thickness = 0.5.dp,
                    color = colors.hairline,
                    modifier = Modifier.padding(vertical = 4.dp)
                )
                VaultMetricCell(
                    label = stringResource(R.string.sim_subtab_positions),
                    value = if (summary.hasData) {
                        stringResource(R.string.profile_positions_count, summary.openPositionCount)
                    } else {
                        "--"
                    },
                    modifier = Modifier
                        .weight(0.75f)
                        .padding(start = 10.dp)
                )
            }
        }

        FintechHairline()

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = if (isServerOnline) onOpenSimulation else onOpenServerConfig)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (summary.hasData) {
                    stringResource(
                        R.string.profile_portfolios_summary,
                        summary.portfolioCount,
                        summary.openPositionCount
                    )
                } else {
                    stringResource(R.string.profile_offline_ledger_hint)
                },
                style = CodeTextStyle.copy(fontSize = 11.sp),
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (isServerOnline) {
                        stringResource(R.string.profile_open_paper)
                    } else {
                        stringResource(R.string.profile_row_server_title)
                    },
                    style = NumericStyle.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
                    color = BrandPrimary,
                    maxLines = 1
                )
                Icon(
                    imageVector = AppIcons.KeyboardArrowRight,
                    contentDescription = null,
                    tint = BrandPrimary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun PersonalLiveLedgerVaultBody(
    summary: PersonalLedgerSummary,
    hideBalance: Boolean,
    onOpenLedger: () -> Unit,
    onOpenImport: () -> Unit
) {
    val colors = FintechTheme.colors
    if (!summary.hasConfiguredLedger) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(BrandPrimaryContainer)
                ) {
                    Icon(
                        imageVector = AppIcons.AccountBalance,
                        contentDescription = null,
                        tint = BrandPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = stringResource(R.string.profile_live_ledger_title),
                        style = StockNameStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = tr(
                            "纯本机存储，支持持仓截图离线 OCR 一键识别或手动只填 3 个数建账；录入后 K 线与分时图自动画实盘成本线。",
                            "Stored locally on device. Import via offline screenshot OCR or manual entry to enable live cost lines on all charts."
                        ),
                        style = CodeTextStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
                        color = colors.textSecondary
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(36.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(MarketTagSzBg)
                        .border(0.5.dp, MarketTagSz.copy(alpha = 0.65f), RoundedCornerShape(7.dp))
                        .clickable(onClick = onOpenImport),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = tr("截图 OCR 导入", "OCR Screenshot"),
                        style = CodeTextStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                        color = MarketTagSz
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(36.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(BrandPrimaryContainer)
                        .border(0.5.dp, BrandPrimary.copy(alpha = 0.65f), RoundedCornerShape(7.dp))
                        .clickable(onClick = onOpenLedger),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = tr("手动录入建账", "Manual Entry"),
                        style = CodeTextStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                        color = BrandPrimary
                    )
                }
            }
        }
        return
    }

    val animatedExposure by animateFloatAsState(
        targetValue = (summary.exposureRatioPct / 100.0).toFloat().coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 420),
        label = "live_exposure_bar"
    )

    Column(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "${summary.account.name.ifBlank { tr("个人实盘总资产", "Live Equity") }} (CNY)",
                style = CodeTextStyle.copy(fontSize = 11.sp),
                color = colors.textSecondary
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = MarketFormatters.formatMoney(summary.totalEquity, hideBalance = hideBalance),
                    style = HeroPriceStyle.copy(fontSize = 30.sp, lineHeight = 34.sp),
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (summary.positions.isNotEmpty()) {
                    Spacer(modifier = Modifier.width(8.dp))
                    PercentChangePill(
                        changeRatePct = summary.totalUnrealizedPnlPct,
                        isRedUp = colors.isRedUp
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("今日", "Today"), style = CodeTextStyle.copy(fontSize = 11.sp), color = colors.textMuted)
                    Text(
                        text = MarketFormatters.formatSignedMoney(summary.todayPnl, hideBalance = hideBalance),
                        style = NumericStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                        color = if (hideBalance) colors.textSecondary else colors.quoteColor(summary.todayPnl)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("浮盈", "P&L"), style = CodeTextStyle.copy(fontSize = 11.sp), color = colors.textMuted)
                    Text(
                        text = MarketFormatters.formatSignedMoney(summary.totalUnrealizedPnl, hideBalance = hideBalance),
                        style = NumericStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                        color = if (hideBalance) colors.textSecondary else colors.quoteColor(summary.totalUnrealizedPnl)
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.profile_exposure_ratio),
                        style = CodeTextStyle.copy(fontSize = 10.5.sp),
                        color = colors.textMuted
                    )
                    Text(
                        text = String.format(Locale.US, "%.1f%%", summary.exposureRatioPct),
                        style = CodeTextStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Medium),
                        color = BrandPrimary
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(colors.bgInteractive)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(animatedExposure)
                            .fillMaxHeight()
                            .background(BrandPrimary)
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .padding(top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                VaultMetricCell(
                    label = stringResource(R.string.profile_position_value),
                    value = MarketFormatters.formatMoney(summary.totalPositionValue, hideBalance = hideBalance),
                    modifier = Modifier.weight(1f)
                )
                VerticalDivider(thickness = 0.5.dp, color = colors.hairline, modifier = Modifier.padding(vertical = 4.dp))
                VaultMetricCell(
                    label = stringResource(R.string.profile_available_cash),
                    value = MarketFormatters.formatMoney(summary.account.cashBalance, hideBalance = hideBalance),
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 10.dp)
                )
                VerticalDivider(thickness = 0.5.dp, color = colors.hairline, modifier = Modifier.padding(vertical = 4.dp))
                VaultMetricCell(
                    label = stringResource(R.string.sim_subtab_positions),
                    value = stringResource(R.string.profile_positions_count, summary.positions.size),
                    modifier = Modifier
                        .weight(0.75f)
                        .padding(start = 10.dp)
                )
            }
        }

        FintechHairline()

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenLedger)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = tr("记买卖 / 截图导入 / 校准资金与持仓", "Record trades · OCR import · Calibrate"),
                style = CodeTextStyle.copy(fontSize = 11.sp),
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = tr("进入实盘账本", "Open Ledger"),
                    style = NumericStyle.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
                    color = BrandPrimary,
                    maxLines = 1
                )
                Icon(
                    imageVector = AppIcons.KeyboardArrowRight,
                    contentDescription = null,
                    tint = BrandPrimary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun VaultMetricCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    val colors = FintechTheme.colors
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(
            text = label,
            style = CodeTextStyle.copy(fontSize = 10.5.sp),
            color = colors.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = value,
            style = NumericStyle.copy(fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold),
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * 3 列精简状态遥测条（复刻 IndexTickerBar 的金融精密几何语言）。
 */
@Composable
private fun WorkspaceKpiStrip(
    watchlistCount: Int,
    runningTaskCount: Int,
    totalTaskCount: Int,
    aiConfig: AiProviderConfig,
    onWatchlistClick: () -> Unit,
    onTasksClick: () -> Unit,
    onModelsClick: () -> Unit
) {
    val colors = FintechTheme.colors
    val profileCount = aiConfig.profiles.size.coerceAtLeast(1)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clip(RoundedCornerShape(10.dp))
            .background(colors.bgSurface)
            .border(0.5.dp, colors.hairline, RoundedCornerShape(10.dp)),
        verticalAlignment = Alignment.CenterVertically
    ) {
        KpiCell(
            label = stringResource(R.string.profile_kpi_watchlist),
            value = stringResource(R.string.profile_kpi_stocks_unit, watchlistCount),
            subLabel = null,
            dotColor = null,
            onClick = onWatchlistClick,
            modifier = Modifier.weight(1f)
        )
        VerticalDivider(
            thickness = 0.5.dp,
            color = colors.hairline,
            modifier = Modifier.padding(vertical = 10.dp)
        )
        KpiCell(
            label = stringResource(R.string.profile_kpi_alerts),
            value = stringResource(R.string.profile_kpi_alerts_unit, runningTaskCount, totalTaskCount),
            subLabel = null,
            dotColor = if (runningTaskCount > 0) colors.statusOk else null,
            onClick = onTasksClick,
            modifier = Modifier.weight(1f)
        )
        VerticalDivider(
            thickness = 0.5.dp,
            color = colors.hairline,
            modifier = Modifier.padding(vertical = 10.dp)
        )
        KpiCell(
            label = stringResource(R.string.profile_kpi_models),
            value = stringResource(R.string.profile_kpi_models_unit, profileCount),
            subLabel = if (aiConfig.isConfigured) aiConfig.normalizedModel else stringResource(R.string.profile_row_models_unconfigured),
            dotColor = null,
            onClick = onModelsClick,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun KpiCell(
    label: String,
    value: String,
    subLabel: String?,
    dotColor: Color?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = FintechTheme.colors
    Column(
        modifier = modifier
            .fintechRowClickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (dotColor != null) {
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
            }
            Text(
                text = label,
                style = CodeTextStyle.copy(fontSize = 11.sp),
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = value,
            style = NumericStyle.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
            color = colors.textPrimary,
            maxLines = 1
        )
        if (subLabel != null) {
            Text(
                text = subLabel,
                style = CodeTextStyle.copy(fontSize = 9.5.sp),
                color = AiAccent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ProfileActionSections(
    state: ProfileUiState,
    settingsSummary: String,
    onNavigateToTasks: () -> Unit,
    onNavigateToGlossary: () -> Unit,
    onOpenModels: () -> Unit,
    onOpenServer: () -> Unit,
    onNavigateToSettings: () -> Unit
) {
    val colors = FintechTheme.colors

    SectionCaption(text = stringResource(R.string.profile_section_workspace))
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.bgSurface)
    ) {
        FintechHairline()
        ProfileActionRow(
            icon = AppIcons.NotificationsActive,
            iconTint = WarningAmber,
            iconBg = WarningContainer,
            title = stringResource(R.string.profile_row_alerts_title),
            subtitle = stringResource(R.string.profile_row_alerts_subtitle),
            trailingText = stringResource(R.string.profile_row_alerts_badge, state.runningTaskCount),
            trailingDotColor = if (state.runningTaskCount > 0) colors.statusOk else null,
            onClick = onNavigateToTasks
        )
        FintechHairline(modifier = Modifier.padding(start = 56.dp))
        ProfileActionRow(
            icon = AppIcons.AutoAwesome,
            iconTint = AiAccent,
            iconBg = AiAccentContainer,
            title = stringResource(R.string.profile_row_models_title),
            subtitle = stringResource(R.string.profile_row_models_subtitle),
            trailingText = if (state.aiConfig.isConfigured) {
                state.aiConfig.normalizedModel
            } else {
                stringResource(R.string.profile_row_models_unconfigured)
            },
            trailingDotColor = null,
            onClick = onOpenModels
        )
        FintechHairline(modifier = Modifier.padding(start = 56.dp))
        ProfileActionRow(
            icon = AppIcons.Dns,
            iconTint = BrandPrimary,
            iconBg = BrandPrimaryContainer,
            title = stringResource(R.string.profile_row_server_title),
            subtitle = state.aiConfig.normalizedAgentServerUrl,
            trailingText = if (state.isServerOnline) {
                stringResource(R.string.common_status_online)
            } else {
                stringResource(R.string.common_status_offline)
            },
            trailingDotColor = if (state.isServerOnline) colors.statusOk else colors.textMuted,
            onClick = onOpenServer
        )
        FintechHairline(modifier = Modifier.padding(start = 56.dp))
        ProfileActionRow(
            icon = AppIcons.MenuBook,
            iconTint = MarketTagSz,
            iconBg = MarketTagSzBg,
            title = stringResource(R.string.profile_row_glossary_title),
            subtitle = stringResource(R.string.profile_row_glossary_subtitle),
            trailingText = stringResource(R.string.profile_row_glossary_badge, GlossaryCatalog.allTerms.size),
            trailingDotColor = null,
            onClick = onNavigateToGlossary
        )
        FintechHairline()
    }

    SectionCaption(text = stringResource(R.string.profile_section_system))
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.bgSurface)
    ) {
        FintechHairline()
        ProfileActionRow(
            icon = AppIcons.Settings,
            iconTint = colors.textPrimary,
            iconBg = colors.bgInteractive,
            title = stringResource(R.string.profile_row_settings_title),
            subtitle = stringResource(R.string.profile_row_settings_subtitle),
            trailingText = settingsSummary,
            trailingDotColor = null,
            onClick = onNavigateToSettings
        )
        FintechHairline()
    }
}

@Composable
internal fun SectionCaption(text: String) {
    val colors = FintechTheme.colors
    Text(
        text = text,
        style = CodeTextStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
        color = colors.textMuted,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 6.dp)
    )
}

@Composable
internal fun ProfileActionRow(
    icon: ImageVector,
    iconTint: Color,
    iconBg: Color,
    title: String,
    subtitle: String,
    trailingText: String?,
    trailingDotColor: Color?,
    onClick: () -> Unit
) {
    val colors = FintechTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .fintechRowClickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(iconBg)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(16.dp)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = StockNameStyle.copy(fontSize = 14.5.sp),
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = CodeTextStyle.copy(fontSize = 11.sp),
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (trailingText != null) {
            Spacer(modifier = Modifier.width(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier.padding(end = 2.dp)
            ) {
                if (trailingDotColor != null) {
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(trailingDotColor)
                    )
                }
                Text(
                    text = trailingText,
                    style = CodeTextStyle.copy(fontSize = 11.sp),
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Icon(
            imageVector = AppIcons.KeyboardArrowRight,
            contentDescription = null,
            tint = colors.textMuted,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun ProfileFooter() {
    val colors = FintechTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = stringResource(R.string.profile_footer_version, BuildConfig.VERSION_NAME),
            style = CodeTextStyle.copy(fontSize = 11.sp),
            color = colors.textMuted
        )
        Text(
            text = stringResource(R.string.profile_footer_disclaimer),
            style = CodeTextStyle.copy(fontSize = 10.sp),
            color = colors.textMuted
        )
    }
}

@Composable
private fun buildSettingsSummary(
    themeMode: ThemeMode,
    language: AppLanguage,
    colorMode: StockColorMode
): String {
    val themeLabel = when (themeMode) {
        ThemeMode.SYSTEM -> stringResource(R.string.settings_theme_system)
        ThemeMode.DARK -> stringResource(R.string.settings_theme_dark)
        ThemeMode.LIGHT -> stringResource(R.string.settings_theme_light)
    }
    val langLabel = when (language) {
        AppLanguage.SYSTEM -> stringResource(R.string.settings_language_system)
        AppLanguage.ZH_CN -> "中文"
        AppLanguage.EN -> "EN"
    }
    return "$themeLabel · $langLabel"
}

@DevicePreviews
@ThemePreviews
@Composable
private fun ProfileScreenPreview() {
    StockMonitorPreview {
        ProfileContent(
            state = ProfileUiState(
                watchlistCount = 12,
                runningTaskCount = 3,
                totalTaskCount = 5,
                isServerOnline = true,
                paperSummary = AggregatedPaperSummary(
                    portfolioCount = 2,
                    totalEquity = 104_820.50,
                    totalInitialCash = 100_000.0,
                    totalCashBalance = 39_420.50,
                    totalPositionValue = 65_400.00,
                    totalPnl = 4_820.50,
                    totalReturnPct = 4.82,
                    exposureRatioPct = 62.4,
                    openPositionCount = 4
                )
            ),
            windowInfo = rememberAppWindowInfo(),
            onIntent = {},
            onNavigateToSettings = {},
            onNavigateToTasks = {},
            onNavigateToSimulation = {},
            onNavigateToWatchlist = {}
        )
    }
}
