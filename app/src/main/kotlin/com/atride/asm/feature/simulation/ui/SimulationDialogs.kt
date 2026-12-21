package com.atride.asm.feature.simulation.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atride.asm.core.model.FeeAndSlippageConfig
import com.atride.asm.core.model.OrderDetailPayload
import com.atride.asm.core.model.PaperOrderStatus
import com.atride.asm.core.model.PaperPortfolio
import com.atride.asm.core.model.PaperRiskConfig
import com.atride.asm.core.model.PortfolioMode
import com.atride.asm.core.model.PromptProfileId
import com.atride.asm.core.model.QuantStrategyConfig
import com.atride.asm.core.model.QuantStrategyPreset
import com.atride.asm.data.ai.LlmProviderDialect
import com.atride.asm.data.ai.LlmProviderPresets
import com.atride.asm.data.ai.LlmProviderProfile
import com.atride.asm.ui.ComponentThemePreviews
import com.atride.asm.ui.PreviewFixtures
import com.atride.asm.ui.StockMonitorAdaptiveThemePreview
import com.atride.asm.ui.component.EditLlmProfileDialog
import com.atride.asm.ui.component.FintechDropdownTrigger
import com.atride.asm.ui.component.FintechHairline
import com.atride.asm.ui.i18n.isChineseUi
import com.atride.asm.ui.i18n.localizedDesc
import com.atride.asm.ui.i18n.localizedLabel
import com.atride.asm.ui.i18n.tr
import com.atride.asm.ui.i18n.trRuntime
import com.atride.asm.ui.theme.AiAccent
import com.atride.asm.ui.theme.AiAccentContainer
import com.atride.asm.ui.theme.BadgeTextStyle
import com.atride.asm.ui.theme.BrandPrimary
import com.atride.asm.ui.theme.CodeTextStyle
import com.atride.asm.ui.theme.FintechTheme
import com.atride.asm.ui.theme.NumericStyle
import com.atride.asm.ui.theme.StockNameStyle
import com.atride.asm.ui.theme.WarningAmber
import java.util.Locale
import java.util.UUID

@Composable
fun CreatePortfolioDialog(
    availableLlmProfiles: List<LlmProviderProfile> = emptyList(),
    defaultLlmLabel: String = "deepseek-flash · high",
    lastCreatedProfileId: String? = null,
    isTestingQuickLlm: Boolean = false,
    quickLlmTestMessage: String? = null,
    quickLlmTestSuccess: Boolean? = null,
    onQuickAddLlmProfile: (LlmProviderProfile, Boolean) -> Unit = { _, _ -> },
    onTestQuickLlmProfile: (LlmProviderProfile) -> Unit = {},
    onFetchModels: (suspend (apiKey: String, baseUrl: String, dialect: LlmProviderDialect) -> Result<List<String>>)? = null,
    onClearQuickLlmTest: () -> Unit = {},
    onDismiss: () -> Unit,
    onCreate: (
        name: String,
        initialCash: Double,
        promptProfileId: PromptProfileId,
        customDirective: String,
        llmProfileId: String?,
        quantConfig: QuantStrategyConfig?
    ) -> Unit
) {
    val colors = FintechTheme.colors
    val isChinese = isChineseUi()
    var selectedProfile by rememberSaveable { mutableStateOf(PromptProfileId.AUTONOMOUS_FREE) }
    var selectedLlmProfileId by rememberSaveable { mutableStateOf<String?>(null) }
    var quantPreset by rememberSaveable { mutableStateOf(QuantStrategyPreset.BALANCED) }
    var quantStopLoss by rememberSaveable { mutableStateOf("7.5") }
    var quantTrailTrigger by rememberSaveable { mutableStateOf("12.0") }
    var quantTrailDrawdown by rememberSaveable { mutableStateOf("6.0") }
    var quantMinHoldDays by rememberSaveable { mutableStateOf("5") }
    var quantRotationGap by rememberSaveable { mutableStateOf("15.0") }
    val initialAutoName = tr("对照实验 - ${PromptProfileId.AUTONOMOUS_FREE.localizedLabel()}", "Arena - ${PromptProfileId.AUTONOMOUS_FREE.localizedLabel()}")
    var name by rememberSaveable { mutableStateOf(initialAutoName) }
    var cashText by rememberSaveable { mutableStateOf("50000") }
    var customDirective by rememberSaveable { mutableStateOf("") }
    var quickAddDraft by remember { mutableStateOf<LlmProviderProfile?>(null) }

    fun applyQuantPreset(preset: QuantStrategyPreset) {
        val cfg = QuantStrategyConfig.forPreset(preset)
        quantPreset = preset
        quantStopLoss = fmtClean(cfg.stopLossPct)
        quantTrailTrigger = fmtClean(cfg.trailingTriggerPct)
        quantTrailDrawdown = fmtClean(cfg.trailingDrawdownPct)
        quantMinHoldDays = cfg.minHoldTradingDays.toString()
        quantRotationGap = fmtClean(cfg.rotationScoreGap)
    }

    fun autoPortfolioName(prompt: PromptProfileId, llmId: String?): String {
        val promptName = if (isChinese) prompt.uiLabel else when (prompt) {
            PromptProfileId.AUTONOMOUS_FREE -> "Autonomous Free"
            PromptProfileId.DEFENSIVE_CONSERVATIVE -> "Defensive"
            PromptProfileId.STRUCTURED_BALANCED -> "Balanced"
            PromptProfileId.QUANT_MULTIFACTOR -> "Quant Multi-Factor"
        }
        if (prompt.isQuantRuleBased) {
            return if (isChinese) "量化对照 - $promptName" else "Arena - $promptName"
        }
        val llmName = llmId?.let { id -> availableLlmProfiles.firstOrNull { it.id == id }?.name }
        return if (!llmName.isNullOrBlank()) {
            "$promptName · $llmName"
        } else {
            if (isChinese) "对照实验 - $promptName" else "Arena - $promptName"
        }
    }

    LaunchedEffect(lastCreatedProfileId, availableLlmProfiles) {
        if (!lastCreatedProfileId.isNullOrBlank() && availableLlmProfiles.any { it.id == lastCreatedProfileId }) {
            selectedLlmProfileId = lastCreatedProfileId
            name = autoPortfolioName(selectedProfile, lastCreatedProfileId)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.bgSurface,
        modifier = Modifier.widthIn(max = 560.dp),
        title = {
            Text(
                text = tr("新建多模型 / 多策略对照账户", "New Arena Portfolio"),
                style = StockNameStyle.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = tr(
                        "新建账户在相同行情与 2026 A 股交易规则下独立记账，支持不同策略或不同大模型同场 PK。",
                        "Runs an independent paper ledger under identical A-Share rules to compare strategies or models side by side."
                    ),
                    style = NumericStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
                    color = colors.textSecondary
                )

                PromptProfileDropdown(
                    title = tr("1. 策略类型", "1. Strategy Engine"),
                    selected = selectedProfile,
                    onSelect = { profile ->
                        selectedProfile = profile
                        name = autoPortfolioName(profile, selectedLlmProfileId)
                    }
                )

                if (selectedProfile.isQuantRuleBased) {
                    QuantConfigEditorSection(
                        preset = quantPreset,
                        stopLossText = quantStopLoss,
                        trailTriggerText = quantTrailTrigger,
                        trailDrawdownText = quantTrailDrawdown,
                        minHoldDaysText = quantMinHoldDays,
                        rotationGapText = quantRotationGap,
                        onSelectPreset = ::applyQuantPreset,
                        onStopLossChange = { quantStopLoss = it },
                        onTrailTriggerChange = { quantTrailTrigger = it },
                        onTrailDrawdownChange = { quantTrailDrawdown = it },
                        onMinHoldDaysChange = { quantMinHoldDays = it },
                        onRotationGapChange = { quantRotationGap = it }
                    )
                } else {
                    LlmProfileBindingDropdown(
                        title = tr("2. 绑定 AI 模型方案", "2. Bound AI Model"),
                        selectedLlmProfileId = selectedLlmProfileId,
                        availableLlmProfiles = availableLlmProfiles,
                        defaultLlmLabel = defaultLlmLabel,
                        onSelect = { nextId ->
                            selectedLlmProfileId = nextId
                            name = autoPortfolioName(selectedProfile, nextId)
                        },
                        onRequestAddProfile = {
                            onClearQuickLlmTest()
                            quickAddDraft = buildDefaultNewProfileDraft(availableLlmProfiles)
                        }
                    )
                }

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(tr("账户名称", "Portfolio Name")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = cashText,
                    onValueChange = { cashText = it },
                    label = { Text(tr("初始虚拟本金（CNY，建议 50000）", "Initial Virtual Cash (CNY)")) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (!selectedProfile.isQuantRuleBased) {
                    OutlinedTextField(
                        value = customDirective,
                        onValueChange = { customDirective = it },
                        label = { Text(tr("可选补充实验指令（留空用标准模板）", "Optional Custom Directive")) },
                        minLines = 2,
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = name.isNotBlank() && (cashText.toDoubleOrNull() ?: 0.0) >= 1_000.0,
                colors = ButtonDefaults.buttonColors(containerColor = BrandPrimary),
                shape = RoundedCornerShape(6.dp),
                onClick = {
                    val cash = (cashText.toDoubleOrNull() ?: 50_000.0).coerceIn(1_000.0, 10_000_000.0)
                    val quantCfg = if (selectedProfile.isQuantRuleBased) {
                        buildQuantConfig(
                            preset = quantPreset,
                            stopLossText = quantStopLoss,
                            trailTriggerText = quantTrailTrigger,
                            trailDrawdownText = quantTrailDrawdown,
                            minHoldDaysText = quantMinHoldDays,
                            rotationGapText = quantRotationGap
                        )
                    } else null
                    onCreate(
                        name.trim(),
                        cash,
                        selectedProfile,
                        if (selectedProfile.isQuantRuleBased) "" else customDirective.trim(),
                        if (selectedProfile.isQuantRuleBased) null else selectedLlmProfileId,
                        quantCfg
                    )
                }
            ) {
                Text(tr("创建实验账户", "Create"))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(tr("取消", "Cancel"), color = colors.textSecondary) }
        }
    )

    quickAddDraft?.let { draft ->
        EditLlmProfileDialog(
            initialProfile = draft,
            existingProfiles = availableLlmProfiles,
            isNew = true,
            showMakeDefaultOption = false,
            isTesting = isTestingQuickLlm,
            testMessage = quickLlmTestMessage,
            testSuccess = quickLlmTestSuccess,
            onFetchModels = onFetchModels,
            onDismiss = { quickAddDraft = null },
            onTest = onTestQuickLlmProfile,
            onSave = { saved, makeDefault ->
                onQuickAddLlmProfile(saved, makeDefault)
                quickAddDraft = null
            }
        )
    }
}

@Composable
fun PortfolioSettingsDialog(
    portfolio: PaperPortfolio,
    availableLlmProfiles: List<LlmProviderProfile> = emptyList(),
    defaultLlmLabel: String = "deepseek-flash · high",
    lastCreatedProfileId: String? = null,
    isTestingQuickLlm: Boolean = false,
    quickLlmTestMessage: String? = null,
    quickLlmTestSuccess: Boolean? = null,
    onQuickAddLlmProfile: (LlmProviderProfile, Boolean) -> Unit = { _, _ -> },
    onTestQuickLlmProfile: (LlmProviderProfile) -> Unit = {},
    onFetchModels: (suspend (apiKey: String, baseUrl: String, dialect: LlmProviderDialect) -> Result<List<String>>)? = null,
    onClearQuickLlmTest: () -> Unit = {},
    onDismiss: () -> Unit,
    onSave: (
        String,
        PortfolioMode,
        PromptProfileId,
        String,
        String?,
        QuantStrategyConfig?,
        PaperRiskConfig,
        FeeAndSlippageConfig
    ) -> Unit,
    onOpenReset: () -> Unit
) {
    val colors = FintechTheme.colors
    var name by rememberSaveable(portfolio.id) { mutableStateOf(portfolio.name) }
    var mode by rememberSaveable(portfolio.id) { mutableStateOf(portfolio.mode) }
    var promptProfileId by rememberSaveable(portfolio.id) { mutableStateOf(portfolio.promptProfileId) }
    var customDirective by rememberSaveable(portfolio.id) { mutableStateOf(portfolio.customStrategyDirective) }
    var selectedLlmProfileId by rememberSaveable(portfolio.id) { mutableStateOf(portfolio.llmProfileId) }
    var quantPreset by rememberSaveable(portfolio.id) { mutableStateOf(portfolio.quantConfig.preset) }
    var quantStopLoss by rememberSaveable(portfolio.id) { mutableStateOf(fmtClean(portfolio.quantConfig.stopLossPct)) }
    var quantTrailTrigger by rememberSaveable(portfolio.id) { mutableStateOf(fmtClean(portfolio.quantConfig.trailingTriggerPct)) }
    var quantTrailDrawdown by rememberSaveable(portfolio.id) { mutableStateOf(fmtClean(portfolio.quantConfig.trailingDrawdownPct)) }
    var quantMinHoldDays by rememberSaveable(portfolio.id) { mutableStateOf(portfolio.quantConfig.minHoldTradingDays.toString()) }
    var quantRotationGap by rememberSaveable(portfolio.id) { mutableStateOf(fmtClean(portfolio.quantConfig.rotationScoreGap)) }
    var quickAddDraft by remember { mutableStateOf<LlmProviderProfile?>(null) }

    fun applyQuantPreset(preset: QuantStrategyPreset) {
        val cfg = QuantStrategyConfig.forPreset(preset)
        quantPreset = preset
        quantStopLoss = fmtClean(cfg.stopLossPct)
        quantTrailTrigger = fmtClean(cfg.trailingTriggerPct)
        quantTrailDrawdown = fmtClean(cfg.trailingDrawdownPct)
        quantMinHoldDays = cfg.minHoldTradingDays.toString()
        quantRotationGap = fmtClean(cfg.rotationScoreGap)
    }

    LaunchedEffect(lastCreatedProfileId, availableLlmProfiles) {
        if (!lastCreatedProfileId.isNullOrBlank() && availableLlmProfiles.any { it.id == lastCreatedProfileId }) {
            selectedLlmProfileId = lastCreatedProfileId
        }
    }

    var maxSinglePct by rememberSaveable(portfolio.id) {
        mutableStateOf(String.format(Locale.US, "%.0f", portfolio.riskConfig.maxSingleStockRatio * 100))
    }
    var maxTotalPct by rememberSaveable(portfolio.id) {
        mutableStateOf(String.format(Locale.US, "%.0f", portfolio.riskConfig.maxTotalPositionRatio * 100))
    }
    var minCashPct by rememberSaveable(portfolio.id) {
        mutableStateOf(String.format(Locale.US, "%.0f", portfolio.riskConfig.minCashReserveRatio * 100))
    }
    var maxHoldings by rememberSaveable(portfolio.id) {
        mutableStateOf(portfolio.riskConfig.maxHoldingCount.toString())
    }
    var slippageBps by rememberSaveable(portfolio.id) {
        mutableStateOf(String.format(Locale.US, "%.1f", portfolio.feeConfig.slippageRate * 10000.0))
    }
    var commissionWan by rememberSaveable(portfolio.id) {
        mutableStateOf(String.format(Locale.US, "%.2f", portfolio.feeConfig.commissionRate * 10000.0))
    }
    var minComm by rememberSaveable(portfolio.id) {
        mutableStateOf(String.format(Locale.US, "%.2f", portfolio.feeConfig.minCommissionCny))
    }
    var stampPct by rememberSaveable(portfolio.id) {
        mutableStateOf(String.format(Locale.US, "%.3f", portfolio.feeConfig.stampDutyRate * 100.0))
    }
    var participationPct by rememberSaveable(portfolio.id) {
        mutableStateOf(String.format(Locale.US, "%.1f", portfolio.feeConfig.maxVolumeParticipationRate * 100.0))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.bgSurface,
        modifier = Modifier.widthIn(max = 560.dp),
        title = {
            Text(
                text = tr("模拟账户风控与费率设置", "Portfolio Risk & Fee Settings"),
                style = StockNameStyle.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = tr(
                        "所有修改仅对后续新委托生效，绝不回写历史成交。V1 固定 1x 现金账户。",
                        "Changes apply only to new orders and never alter historical fills. 1x cash account."
                    ),
                    style = NumericStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
                    color = colors.textSecondary
                )

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(tr("账户名称", "Portfolio Name")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    text = tr("运行模式", "Execution Mode"),
                    style = CodeTextStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PortfolioMode.entries.forEach { m ->
                        val active = mode == m
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .height(34.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (active) colors.bgInteractive else colors.bgCanvas)
                                .border(0.5.dp, if (active) BrandPrimary else colors.hairline, RoundedCornerShape(6.dp))
                                .clickable { mode = m }
                        ) {
                            Text(
                                text = m.localizedLabel(),
                                style = NumericStyle.copy(fontSize = 12.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal),
                                color = if (active) BrandPrimary else colors.textSecondary
                            )
                        }
                    }
                }

                FintechHairline()
                PromptProfileDropdown(
                    title = tr("策略版本", "Strategy Engine"),
                    selected = promptProfileId,
                    onSelect = { promptProfileId = it }
                )
                if (promptProfileId.isQuantRuleBased) {
                    QuantConfigEditorSection(
                        preset = quantPreset,
                        stopLossText = quantStopLoss,
                        trailTriggerText = quantTrailTrigger,
                        trailDrawdownText = quantTrailDrawdown,
                        minHoldDaysText = quantMinHoldDays,
                        rotationGapText = quantRotationGap,
                        onSelectPreset = ::applyQuantPreset,
                        onStopLossChange = { quantStopLoss = it },
                        onTrailTriggerChange = { quantTrailTrigger = it },
                        onTrailDrawdownChange = { quantTrailDrawdown = it },
                        onMinHoldDaysChange = { quantMinHoldDays = it },
                        onRotationGapChange = { quantRotationGap = it }
                    )
                } else {
                    OutlinedTextField(
                        value = customDirective,
                        onValueChange = { customDirective = it },
                        label = { Text(tr("自定义补充指令（可选）", "Custom Directive (Optional)")) },
                        minLines = 2,
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )

                    LlmProfileBindingDropdown(
                        title = tr("绑定 AI 模型方案（可独立于全局）", "Bound AI Model (Independent)"),
                        selectedLlmProfileId = selectedLlmProfileId,
                        availableLlmProfiles = availableLlmProfiles,
                        defaultLlmLabel = defaultLlmLabel,
                        onSelect = { selectedLlmProfileId = it },
                        onRequestAddProfile = {
                            onClearQuickLlmTest()
                            quickAddDraft = buildDefaultNewProfileDraft(availableLlmProfiles)
                        }
                    )
                }

                FintechHairline()
                Text(
                    text = tr("风控仓位参数", "Risk & Position Limits"),
                    style = CodeTextStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField(tr("单股上限(%)", "Max Single (%)"), maxSinglePct, { maxSinglePct = it }, Modifier.weight(1f))
                    NumberField(tr("总仓上限(%)", "Max Total (%)"), maxTotalPct, { maxTotalPct = it }, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField(tr("最低现金预留(%)", "Min Cash (%)"), minCashPct, { minCashPct = it }, Modifier.weight(1f))
                    NumberField(tr("最大持仓只数", "Max Positions"), maxHoldings, { maxHoldings = it }, Modifier.weight(1f))
                }

                FintechHairline()
                Text(
                    text = tr("撮合滑点与费用假设", "Slippage & Fee Assumptions"),
                    style = CodeTextStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField(tr("滑点(bps)", "Slippage (bps)"), slippageBps, { slippageBps = it }, Modifier.weight(1f))
                    NumberField(tr("佣金(万分之)", "Comm (bps)"), commissionWan, { commissionWan = it }, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField(tr("最低佣金(元)", "Min Comm (¥)"), minComm, { minComm = it }, Modifier.weight(1f))
                    NumberField(tr("印花税(%)", "Stamp Tax (%)"), stampPct, { stampPct = it }, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField(tr("日成交量参与率上限(%)", "Max Vol Participation (%)"), participationPct, { participationPct = it }, Modifier.weight(1f))
                }

                FintechHairline()
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(38.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(colors.stockUpPillBg)
                        .border(0.5.dp, colors.statusError.copy(alpha = 0.4f), RoundedCornerShape(6.dp))
                        .clickable(onClick = onOpenReset)
                ) {
                    Text(
                        text = tr("重置模拟账户（归档历史并重设本金）", "Reset Portfolio (Archive & Re-init)"),
                        style = NumericStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                        color = colors.statusError
                    )
                }
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = BrandPrimary),
                shape = RoundedCornerShape(6.dp),
                onClick = {
                    val single = ((maxSinglePct.toDoubleOrNull() ?: 100.0) / 100.0).coerceIn(0.05, 1.0)
                    val total = ((maxTotalPct.toDoubleOrNull() ?: 100.0) / 100.0).coerceIn(0.10, 1.0)
                    val reserve = ((minCashPct.toDoubleOrNull() ?: 0.0) / 100.0).coerceIn(0.0, 0.80)
                    val holdings = (maxHoldings.toIntOrNull() ?: 50).coerceIn(1, 50)
                    val slip = ((slippageBps.toDoubleOrNull() ?: 10.0) / 10000.0).coerceIn(0.0, 0.02)
                    val comm = ((commissionWan.toDoubleOrNull() ?: 2.5) / 10000.0).coerceIn(0.0, 0.01)
                    val minC = (minComm.toDoubleOrNull() ?: 5.0).coerceIn(0.0, 50.0)
                    val stamp = ((stampPct.toDoubleOrNull() ?: 0.05) / 100.0).coerceIn(0.0, 0.01)
                    val participation = ((participationPct.toDoubleOrNull() ?: 5.0) / 100.0).coerceIn(0.001, 0.50)

                    val quantCfg = if (promptProfileId.isQuantRuleBased) {
                        buildQuantConfig(
                            preset = quantPreset,
                            stopLossText = quantStopLoss,
                            trailTriggerText = quantTrailTrigger,
                            trailDrawdownText = quantTrailDrawdown,
                            minHoldDaysText = quantMinHoldDays,
                            rotationGapText = quantRotationGap
                        )
                    } else null

                    onSave(
                        name.trim().ifBlank { portfolio.name },
                        mode,
                        promptProfileId,
                        if (promptProfileId.isQuantRuleBased) "" else customDirective.trim(),
                        if (promptProfileId.isQuantRuleBased) null else selectedLlmProfileId,
                        quantCfg,
                        portfolio.riskConfig.copy(
                            maxSingleStockRatio = single,
                            maxTotalPositionRatio = total,
                            minCashReserveRatio = reserve,
                            maxHoldingCount = holdings,
                            maxSingleOrderRatio = single
                        ),
                        portfolio.feeConfig.copy(
                            slippageRate = slip,
                            commissionRate = comm,
                            minCommissionCny = minC,
                            stampDutyRate = stamp,
                            maxVolumeParticipationRate = participation
                        )
                    )
                }
            ) {
                Text(tr("保存配置", "Save"))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(tr("取消", "Cancel"), color = colors.textSecondary) }
        }
    )

    quickAddDraft?.let { draft ->
        EditLlmProfileDialog(
            initialProfile = draft,
            existingProfiles = availableLlmProfiles,
            isNew = true,
            showMakeDefaultOption = false,
            isTesting = isTestingQuickLlm,
            testMessage = quickLlmTestMessage,
            testSuccess = quickLlmTestSuccess,
            onFetchModels = onFetchModels,
            onDismiss = { quickAddDraft = null },
            onTest = onTestQuickLlmProfile,
            onSave = { saved, makeDefault ->
                onQuickAddLlmProfile(saved, makeDefault)
                quickAddDraft = null
            }
        )
    }
}

@Composable
fun ResetPortfolioDialog(
    currentPortfolio: PaperPortfolio,
    onDismiss: () -> Unit,
    onConfirmReset: (Double, String) -> Unit
) {
    val colors = FintechTheme.colors
    var initialCashText by rememberSaveable(currentPortfolio.id) { mutableStateOf("50000") }
    var newName by rememberSaveable(currentPortfolio.id) { mutableStateOf(currentPortfolio.name) }
    var confirmed by rememberSaveable(currentPortfolio.id) { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.bgSurface,
        modifier = Modifier.widthIn(max = 560.dp),
        title = {
            Text(
                text = tr("确认重置模拟账户", "Confirm Portfolio Reset"),
                style = StockNameStyle.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                color = colors.statusError
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0x22F5A623))
                        .border(0.5.dp, WarningAmber.copy(alpha = 0.4f), RoundedCornerShape(6.dp))
                        .padding(10.dp)
                ) {
                    Text(
                        text = tr(
                            "重置将：① 自动撤销全部待执行委托；② 将原账户（${currentPortfolio.id}）归档为 RESET（历史保留不覆盖）；③ 创建全新初始资金模拟账户。",
                            "Reset will: 1) cancel pending orders; 2) archive ${currentPortfolio.id} as RESET (history preserved); 3) initialize a fresh paper portfolio."
                        ),
                        style = NumericStyle.copy(fontSize = 12.sp, lineHeight = 17.sp),
                        color = WarningAmber
                    )
                }
                OutlinedTextField(
                    value = initialCashText,
                    onValueChange = { initialCashText = it },
                    label = { Text(tr("新账户初始资金（1,000 ~ 10,000,000）", "New Initial Cash (1,000 – 10,000,000)")) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text(tr("新账户名称", "New Portfolio Name")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Checkbox(checked = confirmed, onCheckedChange = { confirmed = it })
                    Text(
                        text = tr("我已了解重置影响，确认创建全新模拟账户", "I understand and confirm creating a fresh portfolio"),
                        style = NumericStyle.copy(fontSize = 12.sp),
                        color = colors.textPrimary
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = confirmed && (initialCashText.toDoubleOrNull() ?: 0.0) >= 1_000.0,
                colors = ButtonDefaults.buttonColors(containerColor = colors.statusError),
                shape = RoundedCornerShape(6.dp),
                onClick = {
                    val cash = (initialCashText.toDoubleOrNull() ?: 10_000.0).coerceIn(1_000.0, 10_000_000.0)
                    onConfirmReset(cash, newName.trim())
                }
            ) {
                Text(tr("确认重置", "Confirm Reset"))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(tr("取消", "Cancel"), color = colors.textSecondary) }
        }
    )
}

@Composable
fun OrderDetailDialog(
    detail: OrderDetailPayload,
    onDismiss: () -> Unit,
    onCancelOrder: (String) -> Unit
) {
    val colors = FintechTheme.colors
    val ord = detail.order
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.bgSurface,
        modifier = Modifier.widthIn(max = 560.dp),
        title = {
            Text(
                text = "${ord.side.localizedLabel()} ${ord.stockName} (${ord.symbol})",
                style = StockNameStyle.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val orderTypeLabel = when (ord.orderType) {
                    "LIVE_INTRADAY" -> tr("盘中实时市价", "Live Market")
                    "LIMIT" -> tr("严格限价单（保守触价）", "Strict Limit")
                    else -> tr("下一开盘模拟", "Next Open")
                }
                Text(
                    text = tr(
                        "状态：${ord.status.localizedLabel()} · 方式：$orderTypeLabel(${ord.orderType})",
                        "Status: ${ord.status.localizedLabel()} · Type: $orderTypeLabel"
                    ),
                    style = NumericStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary
                )
                val isChinese = isChineseUi()
                Text(
                    text = if (isChinese) {
                        "委托数量：${ord.requestedQuantity} 股（已成 ${ord.filledQuantity} 股，剩余 ${ord.remainingQuantity} 股）\n" +
                            "参考价：¥${fmt2(ord.referencePrice)} · 预计价：¥${fmt2(ord.expectedPrice)}" +
                            (ord.limitPrice?.let { " · 限价：¥${fmt2(it)}" } ?: "") +
                            (ord.executedPrice?.let { " · 成交均价：¥${fmt2(it)}" } ?: "") + "\n" +
                            "决策日：${ord.decisionDate} · 生效日：${ord.effectiveTradeDate} · 有效期至：${ord.expireDate}\n" +
                            "规则：${ord.executionRuleVersion} · 费率：${ord.feeConfigVersion}\n" +
                            "决策 ID：${ord.decisionId}"
                    } else {
                        "Qty: ${ord.requestedQuantity} sh (Filled ${ord.filledQuantity}, Rem ${ord.remainingQuantity})\n" +
                            "Ref: ¥${fmt2(ord.referencePrice)} · Est: ¥${fmt2(ord.expectedPrice)}" +
                            (ord.limitPrice?.let { " · Limit: ¥${fmt2(it)}" } ?: "") +
                            (ord.executedPrice?.let { " · Fill Avg: ¥${fmt2(it)}" } ?: "") + "\n" +
                            "Decision: ${ord.decisionDate} · Effective: ${ord.effectiveTradeDate} · Exp: ${ord.expireDate}\n" +
                            "Rules: ${ord.executionRuleVersion} · Fees: ${ord.feeConfigVersion}\n" +
                            "Decision ID: ${ord.decisionId}"
                    },
                    style = CodeTextStyle.copy(fontSize = 11.sp, lineHeight = 18.sp),
                    color = colors.textSecondary
                )
                if (!ord.rejectReason.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0x22F5A623))
                            .border(0.5.dp, WarningAmber.copy(alpha = 0.4f), RoundedCornerShape(6.dp))
                            .padding(8.dp)
                    ) {
                        Text(
                            text = tr("原因说明：${ord.rejectReason}", "Reason: ${ord.rejectReason}"),
                            style = NumericStyle.copy(fontSize = 12.sp, lineHeight = 17.sp),
                            color = WarningAmber
                        )
                    }
                }

                if (detail.events.isNotEmpty()) {
                    FintechHairline()
                    Text(
                        text = tr("状态流转追踪", "Status Audit Trail"),
                        style = CodeTextStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                        color = colors.textPrimary
                    )
                    detail.events.forEach { ev ->
                        Column(modifier = Modifier.padding(vertical = 2.dp)) {
                            Text(
                                text = "${ev.fromStatus?.localizedLabel() ?: tr("新建", "New")} → ${ev.toStatus.localizedLabel()}  (${ev.createdAt.take(19)})",
                                style = CodeTextStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                                color = colors.textPrimary
                            )
                            Text(
                                text = ev.reason,
                                style = NumericStyle.copy(fontSize = 11.sp),
                                color = colors.textSecondary
                            )
                        }
                    }
                }

                if (detail.fills.isNotEmpty()) {
                    FintechHairline()
                    Text(
                        text = tr("成交凭证", "Execution Fills"),
                        style = CodeTextStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                        color = colors.textPrimary
                    )
                    detail.fills.forEach { fill ->
                        Text(
                            text = if (isChinese) {
                                "${fill.tradeDate} 成交 ${fill.filledQuantity} 股 @ ¥${fmt2(fill.fillPrice)}，" +
                                    "金额 ¥${fmt2(fill.grossAmount)}，费用 ¥${fmt2(fill.totalFees)}" +
                                    "（佣 ¥${fmt2(fill.commission)} / 税 ¥${fmt2(fill.stampDuty)} / 过 ¥${fmt2(fill.transferFee)}）\n" +
                                    "快照：${fill.marketDataSnapshotId}"
                            } else {
                                "${fill.tradeDate} Filled ${fill.filledQuantity} sh @ ¥${fmt2(fill.fillPrice)}, " +
                                    "Gross ¥${fmt2(fill.grossAmount)}, Fees ¥${fmt2(fill.totalFees)} " +
                                    "(Comm ¥${fmt2(fill.commission)} / Tax ¥${fmt2(fill.stampDuty)} / Xfer ¥${fmt2(fill.transferFee)})\n" +
                                    "Snapshot: ${fill.marketDataSnapshotId}"
                            },
                            style = CodeTextStyle.copy(fontSize = 11.sp, lineHeight = 17.sp),
                            color = colors.textSecondary
                        )
                    }
                }
            }
        },
        confirmButton = {
            val cancellable = ord.status == PaperOrderStatus.PENDING || ord.status == PaperOrderStatus.PARTIALLY_FILLED
            if (cancellable) {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = colors.statusError),
                    shape = RoundedCornerShape(6.dp),
                    onClick = { onCancelOrder(ord.id) }
                ) {
                    Text(if (ord.status == PaperOrderStatus.PARTIALLY_FILLED) tr("撤销余单", "Cancel Remainder") else tr("撤销委托", "Cancel Order"))
                }
            } else {
                TextButton(onClick = onDismiss) { Text(tr("关闭", "Close"), color = colors.textPrimary) }
            }
        },
        dismissButton = {
            if (ord.status == PaperOrderStatus.PENDING || ord.status == PaperOrderStatus.PARTIALLY_FILLED) {
                TextButton(onClick = onDismiss) { Text(tr("关闭", "Close"), color = colors.textSecondary) }
            }
        }
    )
}

private fun buildDefaultNewProfileDraft(existing: List<LlmProviderProfile>): LlmProviderProfile {
    val hasDeepSeekPro = existing.any { it.dialect == LlmProviderDialect.DEEPSEEK && it.model.contains("pro", ignoreCase = true) }
    val preset = if (!hasDeepSeekPro && existing.any { it.dialect == LlmProviderDialect.DEEPSEEK && it.isConfigured }) {
        LlmProviderPresets.presetFor(LlmProviderDialect.DEEPSEEK)
    } else {
        LlmProviderPresets.presetFor(LlmProviderDialect.DASHSCOPE_QWEN)
    }
    val model = if (preset.dialect == LlmProviderDialect.DEEPSEEK && !hasDeepSeekPro) {
        "deepseek-v4-pro"
    } else {
        preset.defaultModel
    }
    val name = if (preset.dialect == LlmProviderDialect.DEEPSEEK && model == "deepseek-v4-pro") {
        "DeepSeek V4 Pro"
    } else {
        preset.defaultProfileName
    }
    return LlmProviderProfile(
        id = "prof_${UUID.randomUUID().toString().take(8)}",
        name = name,
        dialect = preset.dialect,
        baseUrl = preset.defaultBaseUrl,
        apiKey = "",
        model = model,
        enableThinking = preset.defaultEnableThinking,
        reasoningEffort = preset.defaultReasoningEffort,
        isDefault = false
    )
}

@Composable
private fun PromptProfileDropdown(
    title: String,
    selected: PromptProfileId,
    onSelect: (PromptProfileId) -> Unit
) {
    val colors = FintechTheme.colors
    var expanded by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(
            text = title,
            style = CodeTextStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
            color = colors.textPrimary
        )
        Box(modifier = Modifier.fillMaxWidth()) {
            FintechDropdownTrigger(
                primaryText = selected.localizedLabel(),
                secondaryText = selected.localizedDesc(),
                accentBorder = expanded,
                onClick = { expanded = true }
            )
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                containerColor = colors.bgSurface
            ) {
                PromptProfileId.entries.forEach { profile ->
                    val isSel = profile == selected
                    DropdownMenuItem(
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = profile.localizedLabel(),
                                    style = NumericStyle.copy(
                                        fontSize = 12.sp,
                                        fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Normal
                                    ),
                                    color = if (isSel) BrandPrimary else colors.textPrimary
                                )
                                Text(
                                    text = profile.localizedDesc(),
                                    style = CodeTextStyle.copy(fontSize = 10.sp),
                                    color = colors.textMuted,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        },
                        onClick = {
                            expanded = false
                            onSelect(profile)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun LlmProfileBindingDropdown(
    title: String,
    selectedLlmProfileId: String?,
    availableLlmProfiles: List<LlmProviderProfile>,
    defaultLlmLabel: String,
    onSelect: (String?) -> Unit,
    onRequestAddProfile: () -> Unit
) {
    val colors = FintechTheme.colors
    var expanded by remember { mutableStateOf(false) }
    val selectedProfile = selectedLlmProfileId?.let { id -> availableLlmProfiles.firstOrNull { it.id == id } }

    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = CodeTextStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary
            )
            Text(
                text = tr("+ 新增模型", "+ Add Model"),
                style = BadgeTextStyle.copy(fontSize = 11.sp),
                color = BrandPrimary,
                modifier = Modifier
                    .clickable(onClick = onRequestAddProfile)
                    .padding(vertical = 2.dp)
            )
        }
        Box(modifier = Modifier.fillMaxWidth()) {
            val followGlobalText = tr("跟随全局默认模型", "Follow Global Default")
            val missingKeyText = tr("未填 API Key", "Missing API Key")
            FintechDropdownTrigger(
                primaryText = selectedProfile?.name ?: followGlobalText,
                secondaryText = selectedProfile?.let {
                    if (it.isConfigured) it.displayModelTag else "${it.displayModelTag} · $missingKeyText"
                } ?: "${tr("当前全局", "Global")}: $defaultLlmLabel",
                badgeText = selectedProfile?.dialect?.shortLabel ?: tr("全局", "Default"),
                badgeColor = if (selectedProfile != null && !selectedProfile.isConfigured) WarningAmber else AiAccent,
                accentBorder = expanded,
                onClick = { expanded = true }
            )
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                containerColor = colors.bgSurface
            ) {
                val followDefault = selectedLlmProfileId.isNullOrBlank()
                DropdownMenuItem(
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(
                                text = followGlobalText,
                                style = NumericStyle.copy(
                                    fontSize = 12.sp,
                                    fontWeight = if (followDefault) FontWeight.SemiBold else FontWeight.Normal
                                ),
                                color = if (followDefault) BrandPrimary else colors.textPrimary
                            )
                            Text(
                                text = defaultLlmLabel,
                                style = CodeTextStyle.copy(fontSize = 10.sp),
                                color = colors.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    },
                    onClick = {
                        expanded = false
                        onSelect(null)
                    }
                )
                availableLlmProfiles.forEach { lp ->
                    val isSel = selectedLlmProfileId == lp.id
                    DropdownMenuItem(
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(
                                    text = "${lp.name}  [${lp.dialect.shortLabel}]",
                                    style = NumericStyle.copy(
                                        fontSize = 12.sp,
                                        fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Normal
                                    ),
                                    color = if (isSel) AiAccent else colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (lp.isConfigured) lp.displayModelTag else "${lp.displayModelTag} · $missingKeyText",
                                    style = CodeTextStyle.copy(fontSize = 10.sp),
                                    color = if (lp.isConfigured) colors.textMuted else WarningAmber,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        },
                        onClick = {
                            expanded = false
                            onSelect(lp.id)
                        }
                    )
                }
                HorizontalDivider(color = colors.hairline)
                DropdownMenuItem(
                    text = {
                        Text(
                            text = tr("+ 添加新厂商 / 模型方案...", "+ Add Provider / Model…"),
                            style = NumericStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                            color = BrandPrimary
                        )
                    },
                    onClick = {
                        expanded = false
                        onRequestAddProfile()
                    }
                )
            }
        }
    }
}

@Composable
private fun NumberField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label, fontSize = 11.sp) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        singleLine = true,
        modifier = modifier
    )
}

private fun fmt2(v: Double): String = String.format(Locale.US, "%.2f", v)

private fun fmtClean(v: Double): String =
    if (v % 1.0 == 0.0) v.toInt().toString() else String.format(Locale.US, "%.1f", v)

private fun buildQuantConfig(
    preset: QuantStrategyPreset,
    stopLossText: String,
    trailTriggerText: String,
    trailDrawdownText: String,
    minHoldDaysText: String,
    rotationGapText: String
): QuantStrategyConfig = QuantStrategyConfig(
    preset = preset,
    stopLossPct = (stopLossText.toDoubleOrNull() ?: 7.5).coerceIn(3.0, 20.0),
    trailingTriggerPct = (trailTriggerText.toDoubleOrNull() ?: 12.0).coerceIn(5.0, 40.0),
    trailingDrawdownPct = (trailDrawdownText.toDoubleOrNull() ?: 6.0).coerceIn(2.0, 15.0),
    minHoldTradingDays = (minHoldDaysText.toIntOrNull() ?: 5).coerceIn(1, 20),
    rotationScoreGap = (rotationGapText.toDoubleOrNull() ?: 15.0).coerceIn(5.0, 35.0),
    enableTrendExit = true
)

@Composable
private fun QuantConfigEditorSection(
    preset: QuantStrategyPreset,
    stopLossText: String,
    trailTriggerText: String,
    trailDrawdownText: String,
    minHoldDaysText: String,
    rotationGapText: String,
    onSelectPreset: (QuantStrategyPreset) -> Unit,
    onStopLossChange: (String) -> Unit,
    onTrailTriggerChange: (String) -> Unit,
    onTrailDrawdownChange: (String) -> Unit,
    onMinHoldDaysChange: (String) -> Unit,
    onRotationGapChange: (String) -> Unit
) {
    val colors = FintechTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = tr("量化风格与可调参数（随时可改，0 Token）", "Quant Preset & Parameters (0 Token)"),
            style = CodeTextStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
            color = colors.textPrimary
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            QuantStrategyPreset.entries.forEach { p ->
                val active = p == preset
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .height(32.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (active) colors.bgInteractive else colors.bgCanvas)
                        .border(0.5.dp, if (active) BrandPrimary else colors.hairline, RoundedCornerShape(6.dp))
                        .clickable { onSelectPreset(p) }
                ) {
                    Text(
                        text = p.localizedLabel(),
                        style = NumericStyle.copy(
                            fontSize = 11.5.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                        ),
                        color = if (active) BrandPrimary else colors.textSecondary,
                        maxLines = 1
                    )
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumberField(tr("硬止损(%)", "Stop Loss (%)"), stopLossText, onStopLossChange, Modifier.weight(1f))
            NumberField(tr("最少持股日", "Min Hold Days"), minHoldDaysText, onMinHoldDaysChange, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumberField(tr("止盈激活(%)", "Trail Trigger (%)"), trailTriggerText, onTrailTriggerChange, Modifier.weight(1f))
            NumberField(tr("高点回撤(%)", "Trail Drop (%)"), trailDrawdownText, onTrailDrawdownChange, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumberField(tr("换股分差门槛", "Rotation Gap"), rotationGapText, onRotationGapChange, Modifier.weight(1f))
        }
    }
}

@ComponentThemePreviews
@Composable
private fun CreatePortfolioDialogPreview() {
    StockMonitorAdaptiveThemePreview {
        CreatePortfolioDialog(
            onDismiss = {},
            onCreate = { _, _, _, _, _, _ -> }
        )
    }
}

@ComponentThemePreviews
@Composable
private fun PortfolioSettingsDialogPreview() {
    StockMonitorAdaptiveThemePreview {
        PortfolioSettingsDialog(
            portfolio = PreviewFixtures.samplePortfolio,
            onDismiss = {},
            onSave = { _, _, _, _, _, _, _, _ -> },
            onOpenReset = {}
        )
    }
}

@ComponentThemePreviews
@Composable
private fun ResetPortfolioDialogPreview() {
    StockMonitorAdaptiveThemePreview {
        ResetPortfolioDialog(
            currentPortfolio = PreviewFixtures.samplePortfolio,
            onDismiss = {},
            onConfirmReset = { _, _ -> }
        )
    }
}

@ComponentThemePreviews
@Composable
private fun OrderDetailDialogPreview() {
    StockMonitorAdaptiveThemePreview {
        OrderDetailDialog(
            detail = PreviewFixtures.sampleOrderDetail,
            onDismiss = {},
            onCancelOrder = {}
        )
    }
}
