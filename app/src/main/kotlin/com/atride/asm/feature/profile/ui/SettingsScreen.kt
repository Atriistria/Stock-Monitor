package com.atride.asm.feature.profile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.atride.asm.BuildConfig
import com.atride.asm.R
import com.atride.asm.core.prefs.AppLanguage
import com.atride.asm.core.prefs.LocalAppPreferencesController
import com.atride.asm.core.prefs.StockColorMode
import com.atride.asm.core.prefs.ThemeMode
import com.atride.asm.data.ai.LlmProviderDialect
import com.atride.asm.feature.profile.ProfileViewModel
import com.atride.asm.feature.profile.model.ProfileUiIntent
import com.atride.asm.feature.profile.model.ProfileUiState
import com.atride.asm.ui.DevicePreviews
import com.atride.asm.ui.StockMonitorPreview
import com.atride.asm.ui.ThemePreviews
import com.atride.asm.ui.component.AgentServerConfigDialog
import com.atride.asm.ui.component.FintechHairline
import com.atride.asm.ui.component.LlmProfilesManagerDialog
import com.atride.asm.ui.theme.AiAccent
import com.atride.asm.ui.theme.AiAccentContainer
import com.atride.asm.ui.theme.AppIcons
import com.atride.asm.ui.theme.BrandPrimary
import com.atride.asm.ui.theme.BrandPrimaryContainer
import com.atride.asm.ui.theme.CodeTextStyle
import com.atride.asm.ui.theme.FintechTheme
import com.atride.asm.ui.theme.NumericStyle
import com.atride.asm.ui.theme.ScreenTitleStyle
import com.atride.asm.ui.theme.StockDown
import com.atride.asm.ui.theme.StockNameStyle
import com.atride.asm.ui.theme.StockUp
import com.atride.asm.ui.theme.WarningAmber
import com.atride.asm.ui.theme.WarningContainer
import org.koin.androidx.compose.koinViewModel

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onNavigateToTasks: () -> Unit,
    viewModel: ProfileViewModel = koinViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    SettingsContent(
        state = state,
        onBack = onBack,
        onIntent = viewModel::sendIntent,
        onNavigateToTasks = onNavigateToTasks,
        onFetchModels = viewModel::fetchAvailableModels
    )
}

@Composable
fun SettingsContent(
    state: ProfileUiState,
    onBack: () -> Unit,
    onIntent: (ProfileUiIntent) -> Unit,
    onNavigateToTasks: () -> Unit,
    onFetchModels: (suspend (apiKey: String, baseUrl: String, dialect: LlmProviderDialect) -> Result<List<String>>)? = null
) {
    val colors = FintechTheme.colors
    val prefsController = LocalAppPreferencesController.current
    val prefs = prefsController.prefs

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bgCanvas)
    ) {
        // 顶部返回栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.bgCanvas)
                .statusBarsPadding()
                .height(48.dp)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
                Icon(
                    imageVector = AppIcons.ArrowBack,
                    contentDescription = stringResource(R.string.common_back),
                    tint = colors.textPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
            Text(
                text = stringResource(R.string.settings_title),
                style = ScreenTitleStyle.copy(fontSize = 18.sp),
                color = colors.textPrimary,
                maxLines = 1
            )
        }
        FintechHairline()

        // 自适应宽屏居中容器（最大阅读宽度 720.dp）
        Box(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 720.dp)
                    .padding(bottom = 28.dp)
            ) {
                // 1. 外观与显示
                SectionCaption(text = stringResource(R.string.settings_section_display))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.bgSurface)
                ) {
                    FintechHairline()
                    SettingsSegmentedRow(
                        title = stringResource(R.string.settings_theme_title),
                        subtitle = stringResource(R.string.settings_theme_desc),
                        options = listOf(
                            ThemeMode.SYSTEM to stringResource(R.string.settings_theme_system),
                            ThemeMode.DARK to stringResource(R.string.settings_theme_dark),
                            ThemeMode.LIGHT to stringResource(R.string.settings_theme_light)
                        ),
                        selected = prefs.themeMode,
                        onSelect = prefsController.onThemeModeChange
                    )
                    FintechHairline(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsSegmentedRow(
                        title = stringResource(R.string.settings_language_title),
                        subtitle = stringResource(R.string.settings_language_desc),
                        options = listOf(
                            AppLanguage.SYSTEM to stringResource(R.string.settings_language_system),
                            AppLanguage.ZH_CN to stringResource(R.string.settings_language_zh),
                            AppLanguage.EN to stringResource(R.string.settings_language_en)
                        ),
                        selected = prefs.language,
                        onSelect = prefsController.onLanguageChange
                    )
                    FintechHairline(modifier = Modifier.padding(horizontal = 16.dp))
                    QuoteColorModeRow(
                        selected = prefs.stockColorMode,
                        onSelect = prefsController.onStockColorModeChange
                    )
                    FintechHairline(modifier = Modifier.padding(horizontal = 16.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = prefsController.onToggleHideBalance)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.settings_privacy_title),
                                style = StockNameStyle.copy(fontSize = 14.5.sp),
                                color = colors.textPrimary
                            )
                            Text(
                                text = stringResource(R.string.settings_privacy_desc),
                                style = CodeTextStyle.copy(fontSize = 11.sp),
                                color = colors.textSecondary
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Switch(
                            checked = prefs.hideBalance,
                            onCheckedChange = { prefsController.onToggleHideBalance() },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = BrandPrimary,
                                uncheckedThumbColor = colors.textSecondary,
                                uncheckedTrackColor = colors.bgInteractive,
                                uncheckedBorderColor = colors.hairline
                            )
                        )
                    }
                    FintechHairline()
                }

                // 2. AI 与执行引擎
                SectionCaption(text = stringResource(R.string.settings_section_ai))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.bgSurface)
                ) {
                    FintechHairline()
                    ProfileActionRow(
                        icon = AppIcons.AutoAwesome,
                        iconTint = AiAccent,
                        iconBg = AiAccentContainer,
                        title = stringResource(R.string.settings_models_title),
                        subtitle = stringResource(R.string.settings_models_desc),
                        trailingText = if (state.aiConfig.isConfigured) {
                            state.aiConfig.normalizedModel
                        } else {
                            stringResource(R.string.profile_row_models_unconfigured)
                        },
                        trailingDotColor = null,
                        onClick = { onIntent(ProfileUiIntent.OpenModelsDialog) }
                    )
                    FintechHairline(modifier = Modifier.padding(start = 56.dp))
                    ProfileActionRow(
                        icon = AppIcons.Dns,
                        iconTint = BrandPrimary,
                        iconBg = BrandPrimaryContainer,
                        title = stringResource(R.string.settings_server_title),
                        subtitle = state.aiConfig.normalizedAgentServerUrl,
                        trailingText = if (state.isServerOnline) {
                            stringResource(R.string.common_status_online)
                        } else {
                            stringResource(R.string.common_status_offline)
                        },
                        trailingDotColor = if (state.isServerOnline) colors.statusOk else colors.textMuted,
                        onClick = { onIntent(ProfileUiIntent.OpenServerDialog) }
                    )
                    FintechHairline()
                }

                // 3. 盯盘与监控（原一级 Tab 监控页收拢至此入口）
                SectionCaption(text = stringResource(R.string.settings_section_tools))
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
                        title = stringResource(R.string.settings_tasks_title),
                        subtitle = stringResource(R.string.settings_tasks_desc),
                        trailingText = stringResource(R.string.profile_row_alerts_badge, state.runningTaskCount),
                        trailingDotColor = if (state.runningTaskCount > 0) colors.statusOk else null,
                        onClick = onNavigateToTasks
                    )
                    FintechHairline()
                }

                // 4. 关于
                SectionCaption(text = stringResource(R.string.settings_section_about))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.bgSurface)
                ) {
                    FintechHairline()
                    AboutKeyValueRow(
                        label = stringResource(R.string.settings_about_version),
                        value = "v${BuildConfig.VERSION_NAME}"
                    )
                    FintechHairline(modifier = Modifier.padding(horizontal = 16.dp))
                    AboutKeyValueRow(
                        label = stringResource(R.string.settings_about_engine),
                        value = stringResource(R.string.settings_about_engine_value)
                    )
                    FintechHairline()
                }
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
private fun <T> SettingsSegmentedRow(
    title: String,
    subtitle: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit
) {
    val colors = FintechTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = StockNameStyle.copy(fontSize = 14.5.sp),
                color = colors.textPrimary
            )
            Text(
                text = subtitle,
                style = CodeTextStyle.copy(fontSize = 11.sp),
                color = colors.textSecondary
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(colors.bgCanvas)
                .border(0.5.dp, colors.hairline, RoundedCornerShape(8.dp))
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            options.forEach { (value, label) ->
                val isSelected = value == selected
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (isSelected) colors.bgInteractive else Color.Transparent)
                        .border(
                            width = if (isSelected) 0.5.dp else 0.dp,
                            color = if (isSelected) BrandPrimary.copy(alpha = 0.65f) else Color.Transparent,
                            shape = RoundedCornerShape(6.dp)
                        )
                        .clickable { if (!isSelected) onSelect(value) }
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = label,
                        style = NumericStyle.copy(
                            fontSize = 12.sp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                        ),
                        color = if (isSelected) colors.textPrimary else colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun QuoteColorModeRow(
    selected: StockColorMode,
    onSelect: (StockColorMode) -> Unit
) {
    val colors = FintechTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = stringResource(R.string.settings_color_mode_title),
                style = StockNameStyle.copy(fontSize = 14.5.sp),
                color = colors.textPrimary
            )
            Text(
                text = stringResource(R.string.settings_color_mode_desc),
                style = CodeTextStyle.copy(fontSize = 11.sp),
                color = colors.textSecondary
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(colors.bgCanvas)
                .border(0.5.dp, colors.hairline, RoundedCornerShape(8.dp))
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            QuotePolarityOption(
                label = stringResource(R.string.settings_color_red_up),
                upColor = StockUp,
                downColor = StockDown,
                selected = selected == StockColorMode.RED_UP,
                onClick = { onSelect(StockColorMode.RED_UP) },
                modifier = Modifier.weight(1f)
            )
            QuotePolarityOption(
                label = stringResource(R.string.settings_color_green_up),
                upColor = StockDown,
                downColor = StockUp,
                selected = selected == StockColorMode.GREEN_UP,
                onClick = { onSelect(StockColorMode.GREEN_UP) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun QuotePolarityOption(
    label: String,
    upColor: Color,
    downColor: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = FintechTheme.colors
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (selected) colors.bgInteractive else Color.Transparent)
            .border(
                width = if (selected) 0.5.dp else 0.dp,
                color = if (selected) BrandPrimary.copy(alpha = 0.65f) else Color.Transparent,
                shape = RoundedCornerShape(6.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(upColor)
        )
        Spacer(modifier = Modifier.width(3.dp))
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(downColor)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = NumericStyle.copy(
                fontSize = 11.5.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
            ),
            color = if (selected) colors.textPrimary else colors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun AboutKeyValueRow(
    label: String,
    value: String
) {
    val colors = FintechTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 13.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = StockNameStyle.copy(fontSize = 14.sp),
            color = colors.textPrimary
        )
        Text(
            text = value,
            style = CodeTextStyle.copy(fontSize = 12.sp),
            color = colors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@DevicePreviews
@ThemePreviews
@Composable
private fun SettingsScreenPreview() {
    StockMonitorPreview {
        SettingsContent(
            state = ProfileUiState(
                runningTaskCount = 3,
                totalTaskCount = 5,
                isServerOnline = true
            ),
            onBack = {},
            onIntent = {},
            onNavigateToTasks = {}
        )
    }
}
