package com.atride.asm.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atride.asm.R
import com.atride.asm.core.model.HithinkIntegrationStatus
import com.atride.asm.data.ai.AiProviderConfig
import com.atride.asm.data.ai.LlmProviderDialect
import com.atride.asm.data.ai.LlmProviderPresets
import com.atride.asm.data.ai.LlmProviderProfile
import com.atride.asm.ui.i18n.tr
import com.atride.asm.ui.theme.AiAccent
import com.atride.asm.ui.i18n.tr
import com.atride.asm.ui.theme.AiAccentContainer
import com.atride.asm.ui.theme.AppIcons
import com.atride.asm.ui.theme.BadgeTextStyle
import com.atride.asm.ui.theme.BrandPrimary
import com.atride.asm.ui.theme.CodeTextStyle
import com.atride.asm.ui.theme.FintechTheme
import com.atride.asm.ui.theme.NumericStyle
import com.atride.asm.ui.theme.StockNameStyle
import com.atride.asm.ui.theme.WarningAmber
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * 紧凑型 Fintech 下拉选择触发器，替代超长纵向卡片列表。
 */
@Composable
fun FintechDropdownTrigger(
    primaryText: String,
    secondaryText: String? = null,
    badgeText: String? = null,
    badgeColor: Color = AiAccent,
    accentBorder: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = FintechTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(colors.bgCanvas)
            .border(
                width = 0.5.dp,
                color = if (accentBorder) BrandPrimary else colors.hairline,
                shape = RoundedCornerShape(8.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = primaryText,
                    style = NumericStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!badgeText.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(AiAccentContainer)
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    ) {
                        Text(
                            text = badgeText,
                            style = BadgeTextStyle.copy(fontSize = 9.sp),
                            color = badgeColor,
                            maxLines = 1
                        )
                    }
                }
            }
            if (!secondaryText.isNullOrBlank()) {
                Text(
                    text = secondaryText,
                    style = CodeTextStyle.copy(fontSize = 10.sp),
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Icon(
            imageVector = AppIcons.KeyboardArrowDown,
            contentDescription = tr("展开选项", "Expand"),
            tint = colors.textSecondary,
            modifier = Modifier.size(18.dp)
        )
    }
}

/**
 * 通用「新增 / 编辑模型方案」弹窗（AI 设置页与模拟盘账户配置页共用）：
 * - 厂商预设改为紧凑下拉框；
 * - 同厂商新建第二个模型（例如同 Key 下再配 deepseek-v4-pro）自动复用已存 API Key。
 */
@Composable
fun EditLlmProfileDialog(
    initialProfile: LlmProviderProfile,
    existingProfiles: List<LlmProviderProfile> = emptyList(),
    isNew: Boolean,
    showMakeDefaultOption: Boolean = true,
    isTesting: Boolean,
    testMessage: String?,
    testSuccess: Boolean?,
    onFetchModels: (suspend (apiKey: String, baseUrl: String, dialect: LlmProviderDialect) -> Result<List<String>>)? = null,
    onDismiss: () -> Unit,
    onTest: (LlmProviderProfile) -> Unit,
    onSave: (LlmProviderProfile, Boolean) -> Unit
) {
    val colors = FintechTheme.colors
    val coroutineScope = rememberCoroutineScope()
    var dialect by rememberSaveable(initialProfile.id) { mutableStateOf(initialProfile.dialect) }
    var name by rememberSaveable(initialProfile.id) { mutableStateOf(initialProfile.name) }
    var apiKey by rememberSaveable(initialProfile.id) {
        val reused = if (isNew && initialProfile.apiKey.isBlank()) {
            existingProfiles.firstOrNull { it.dialect == initialProfile.dialect && it.apiKey.isNotBlank() }?.apiKey.orEmpty()
        } else {
            initialProfile.apiKey
        }
        mutableStateOf(reused)
    }
    var reusedKeyHint by rememberSaveable(initialProfile.id) {
        mutableStateOf(isNew && initialProfile.apiKey.isBlank() && apiKey.isNotBlank())
    }
    var baseUrl by rememberSaveable(initialProfile.id) { mutableStateOf(initialProfile.baseUrl) }
    var modelName by rememberSaveable(initialProfile.id) { mutableStateOf(initialProfile.model) }
    var enableThinking by rememberSaveable(initialProfile.id) { mutableStateOf(initialProfile.enableThinking) }
    var reasoningEffort by rememberSaveable(initialProfile.id) { mutableStateOf(initialProfile.normalizedReasoningEffort) }
    var makeDefault by rememberSaveable(initialProfile.id) { mutableStateOf(initialProfile.isDefault) }
    var showKey by rememberSaveable(initialProfile.id) { mutableStateOf(false) }
    var vendorMenuExpanded by remember { mutableStateOf(false) }
    var fetchedModels by remember(initialProfile.id) { mutableStateOf<List<String>>(emptyList()) }
    var isFetchingModels by remember { mutableStateOf(false) }
    var fetchModelsError by remember { mutableStateOf<String?>(null) }
    var isModelPickerOpen by remember { mutableStateOf(false) }

    val currentPreset = LlmProviderPresets.presetFor(dialect)

    fun applySelectedModel(pickedModel: String) {
        modelName = pickedModel
        if (isNew && (name == currentPreset.defaultProfileName || name.startsWith("${currentPreset.defaultProfileName} "))) {
            name = "${currentPreset.defaultProfileName} ${pickedModel.substringAfterLast('/')}"
        }
        val lower = pickedModel.lowercase()
        if (dialect == LlmProviderDialect.OPENAI_REASONING && (lower.startsWith("gpt-4") || lower.startsWith("gpt-3"))) {
            dialect = LlmProviderDialect.OPENAI_STANDARD
        } else if (dialect == LlmProviderDialect.OPENAI_STANDARD &&
            (lower.startsWith("gpt-6") || lower.startsWith("gpt-5") || lower.startsWith("o3") || lower.startsWith("o4"))
        ) {
            dialect = LlmProviderDialect.OPENAI_REASONING
        }
    }

    fun buildDraft(): LlmProviderProfile = initialProfile.copy(
        name = name.trim().ifBlank { dialect.shortLabel },
        dialect = dialect,
        baseUrl = baseUrl.trim().trimEnd('/').ifBlank { dialect.defaultBaseUrl },
        apiKey = apiKey.trim(),
        model = modelName.trim().ifBlank { currentPreset.defaultModel },
        enableThinking = enableThinking && dialect.supportsThinking,
        reasoningEffort = AiProviderConfig.normalizeReasoningEffort(reasoningEffort),
        isDefault = makeDefault
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.bgSurface,
        modifier = Modifier.widthIn(max = 560.dp),
        title = {
            Text(
                text = if (isNew) stringResource(R.string.llm_add_profile) else stringResource(R.string.llm_edit_profile),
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
                    text = tr("厂商预设（自动匹配协议方言与接口地址）", "Provider Preset (auto-matches protocol & endpoint)"),
                    style = CodeTextStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary
                )
                Box(modifier = Modifier.fillMaxWidth()) {
                    FintechDropdownTrigger(
                        primaryText = dialect.displayName,
                        secondaryText = currentPreset.defaultBaseUrl.ifBlank { tr("自定义 OpenAI 兼容接口地址", "Custom OpenAI-compatible endpoint") },
                        badgeText = dialect.shortLabel,
                        accentBorder = vendorMenuExpanded,
                        onClick = { vendorMenuExpanded = true }
                    )
                    DropdownMenu(
                        expanded = vendorMenuExpanded,
                        onDismissRequest = { vendorMenuExpanded = false },
                        containerColor = colors.bgSurface
                    ) {
                        LlmProviderPresets.ALL.forEach { preset ->
                            val isSel = preset.dialect == dialect
                            DropdownMenuItem(
                                text = {
                                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                        Text(
                                            text = preset.dialect.displayName,
                                            style = NumericStyle.copy(
                                                fontSize = 12.sp,
                                                fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Normal
                                            ),
                                            color = if (isSel) BrandPrimary else colors.textPrimary
                                        )
                                        if (preset.recommendedModels.isNotEmpty()) {
                                            Text(
                                                text = preset.recommendedModels.joinToString(" / "),
                                                style = CodeTextStyle.copy(fontSize = 10.sp),
                                                color = colors.textMuted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                },
                                onClick = {
                                    vendorMenuExpanded = false
                                    dialect = preset.dialect
                                    baseUrl = preset.defaultBaseUrl
                                    fetchedModels = emptyList()
                                    fetchModelsError = null
                                    if (preset.defaultModel.isNotBlank()) modelName = preset.defaultModel
                                    if (isNew || LlmProviderPresets.ALL.any { it.defaultProfileName == name }) {
                                        name = preset.defaultProfileName
                                    }
                                    enableThinking = preset.defaultEnableThinking
                                    reasoningEffort = preset.defaultReasoningEffort
                                    if (isNew) {
                                        val sameVendorKey = existingProfiles
                                            .firstOrNull { it.dialect == preset.dialect && it.apiKey.isNotBlank() }
                                            ?.apiKey.orEmpty()
                                        if (sameVendorKey.isNotBlank()) {
                                            apiKey = sameVendorKey
                                            reusedKeyHint = true
                                        } else if (reusedKeyHint) {
                                            apiKey = ""
                                            reusedKeyHint = false
                                        }
                                    }
                                }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(tr("方案名称（用于模拟盘区分）", "Profile Name (for Arena display)")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = apiKey,
                    onValueChange = {
                        apiKey = it
                        reusedKeyHint = false
                    },
                    label = { Text("API Key") },
                    placeholder = { Text(currentPreset.apiKeyPlaceholder) },
                    supportingText = if (reusedKeyHint) {
                        {
                            Text(
                                tr("已自动复用同厂商已存 Key，可直接保存或替换为独立 Key", "Reused saved API key from the same provider; edit if needed"),
                                style = CodeTextStyle.copy(fontSize = 10.sp),
                                color = AiAccent
                            )
                        }
                    } else null,
                    singleLine = true,
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        TextButton(onClick = { showKey = !showKey }) {
                            Text(if (showKey) tr("隐藏", "Hide") else tr("显示", "Show"), style = CodeTextStyle.copy(fontSize = 11.sp))
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (fetchedModels.isNotEmpty()) {
                            tr("模型（已拉取 ${fetchedModels.size} 个）", "Models (${fetchedModels.size} fetched)")
                        } else {
                            tr("模型选择 / 自定义 ID", "Model / Custom ID")
                        },
                        style = CodeTextStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                        color = colors.textPrimary
                    )
                    if (onFetchModels != null) {
                        val canFetch = !isFetchingModels && apiKey.isNotBlank() && baseUrl.isNotBlank()
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (fetchedModels.isNotEmpty()) {
                                Text(
                                    text = tr("展开列表", "Browse"),
                                    style = BadgeTextStyle.copy(fontSize = 11.sp),
                                    color = AiAccent,
                                    modifier = Modifier
                                        .clickable { isModelPickerOpen = true }
                                        .padding(vertical = 2.dp)
                                )
                            }
                            Text(
                                text = if (isFetchingModels) tr("拉取中...", "Fetching…") else tr("按 Key 拉取模型", "Fetch Models"),
                                style = BadgeTextStyle.copy(fontSize = 11.sp),
                                color = if (canFetch) BrandPrimary else colors.textMuted,
                                modifier = Modifier
                                    .clickable(enabled = canFetch) {
                                        isFetchingModels = true
                                        fetchModelsError = null
                                        coroutineScope.launch {
                                            val res = onFetchModels(apiKey.trim(), baseUrl.trim(), dialect)
                                            isFetchingModels = false
                                            res.fold(
                                                onSuccess = { list ->
                                                    fetchedModels = list
                                                    fetchModelsError = null
                                                    isModelPickerOpen = true
                                                },
                                                onFailure = { err ->
                                                    fetchModelsError = err.message ?: "Fetch failed"
                                                }
                                            )
                                        }
                                    }
                                    .padding(vertical = 2.dp)
                            )
                        }
                    }
                }

                if (fetchModelsError != null) {
                    Text(
                        text = tr("拉取失败：$fetchModelsError", "Fetch failed: $fetchModelsError"),
                        style = CodeTextStyle.copy(fontSize = 10.sp),
                        color = colors.statusError
                    )
                }

                val quickChips = if (fetchedModels.isNotEmpty()) {
                    fetchedModels.take(8)
                } else {
                    currentPreset.recommendedModels
                }
                if (quickChips.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        quickChips.forEach { presetModel ->
                            val active = modelName.trim() == presetModel
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .height(28.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (active) colors.bgInteractive else colors.bgCanvas)
                                    .border(0.5.dp, if (active) BrandPrimary else colors.hairline, RoundedCornerShape(6.dp))
                                    .clickable { applySelectedModel(presetModel) }
                                    .padding(horizontal = 9.dp)
                            ) {
                                Text(
                                    text = presetModel,
                                    style = CodeTextStyle.copy(fontSize = 10.sp),
                                    color = if (active) BrandPrimary else colors.textSecondary,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = modelName,
                    onValueChange = { modelName = it },
                    label = { Text(tr("模型 ID（支持自定义或上方拉取）", "Model ID (custom or fetched above)")) },
                    placeholder = { Text(currentPreset.defaultModel.ifBlank { "kimi-k3.1-pro / qwen4-max" }) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (dialect.supportsThinking) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = if (dialect.supportsEffortLevels) tr("深度思考等级", "Reasoning Effort") else tr("深度思考开关", "Reasoning / Thinking"),
                            style = CodeTextStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                            color = colors.textPrimary
                        )
                        val offLabel = tr("关闭", "Off")
                        val onLabel = tr("开启深度思考", "Enable Thinking")
                        val options = if (dialect.supportsEffortLevels) {
                            listOf("none" to offLabel, "low" to "low", "high" to "high", "max" to "max")
                        } else {
                            listOf("none" to offLabel, "high" to onLabel)
                        }
                        val selectedKey = if (enableThinking) {
                            if (dialect.supportsEffortLevels) reasoningEffort else "high"
                        } else {
                            "none"
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            options.forEach { (key, label) ->
                                val active = selectedKey == key
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(30.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (active) colors.bgInteractive else colors.bgCanvas)
                                        .border(0.5.dp, if (active) BrandPrimary else colors.hairline, RoundedCornerShape(6.dp))
                                        .clickable {
                                            if (key == "none") {
                                                enableThinking = false
                                            } else {
                                                enableThinking = true
                                                reasoningEffort = key
                                            }
                                        }
                                ) {
                                    Text(
                                        text = label,
                                        style = CodeTextStyle.copy(
                                            fontSize = 11.sp,
                                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                                        ),
                                        color = if (active) BrandPrimary else colors.textSecondary,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text(tr("接口 Base URL（OpenAI 兼容）", "Base URL (OpenAI-compatible)")) },
                    placeholder = { Text(currentPreset.defaultBaseUrl) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (showMakeDefaultOption) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { makeDefault = !makeDefault }
                    ) {
                        Checkbox(checked = makeDefault, onCheckedChange = { makeDefault = it })
                        Text(
                            text = tr("保存后设为全局默认模型方案", "Set as global default after saving"),
                            style = NumericStyle.copy(fontSize = 12.sp),
                            color = colors.textPrimary
                        )
                    }
                }

                if (testMessage != null) {
                    val textColor = when (testSuccess) {
                        true -> colors.statusOk
                        false -> colors.statusError
                        null -> colors.textSecondary
                    }
                    Text(
                        text = if (isTesting) "${tr("测试中", "Testing")} · $testMessage" else testMessage,
                        style = CodeTextStyle.copy(fontSize = 11.sp),
                        color = textColor
                    )
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    enabled = !isTesting && apiKey.isNotBlank(),
                    onClick = { onTest(buildDraft()) }
                ) {
                    Text(tr("测试连接", "Test"), color = BrandPrimary)
                }
                Button(
                    enabled = !isTesting && modelName.isNotBlank() && baseUrl.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = BrandPrimary),
                    shape = RoundedCornerShape(6.dp),
                    onClick = { onSave(buildDraft(), makeDefault) }
                ) {
                    Text(tr("保存方案", "Save"))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(tr("取消", "Cancel"), color = colors.textSecondary)
            }
        }
    )

    if (isModelPickerOpen && fetchedModels.isNotEmpty()) {
        RemoteModelPickerDialog(
            vendorTitle = dialect.displayName,
            models = fetchedModels,
            selectedModel = modelName,
            onSelect = { picked ->
                applySelectedModel(picked)
                isModelPickerOpen = false
            },
            onDismiss = { isModelPickerOpen = false }
        )
    }
}

@Composable
private fun RemoteModelPickerDialog(
    vendorTitle: String,
    models: List<String>,
    selectedModel: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = FintechTheme.colors
    var query by rememberSaveable { mutableStateOf("") }
    val filtered = remember(models, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) models else models.filter { it.lowercase().contains(q) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.bgSurface,
        modifier = Modifier.widthIn(max = 560.dp),
        title = {
            Text(
                text = "$vendorTitle · ${stringResource(R.string.llm_picker_title)} (${filtered.size}/${models.size})",
                style = StockNameStyle.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text(stringResource(R.string.llm_picker_search_hint)) },
                    placeholder = { Text("kimi / qwen / claude / pro") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(filtered, key = { it }) { id ->
                        val active = id == selectedModel.trim()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (active) colors.bgInteractive else colors.bgCanvas)
                                .border(0.5.dp, if (active) BrandPrimary else colors.hairline, RoundedCornerShape(6.dp))
                                .clickable { onSelect(id) }
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = id,
                                style = CodeTextStyle.copy(
                                    fontSize = 11.sp,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                                ),
                                color = if (active) BrandPrimary else colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (active) {
                                Text(
                                    text = stringResource(R.string.common_active),
                                    style = BadgeTextStyle.copy(fontSize = 9.sp),
                                    color = BrandPrimary
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_close), color = colors.textSecondary)
            }
        }
    )
}

/**
 * 共享多模型方案管理弹窗（AI 页 / 我的页 / 设置页复用同一套方案管理能力）。
 */
@Composable
fun LlmProfilesManagerDialog(
    config: AiProviderConfig,
    boundPortfolioNamesByProfileId: Map<String, List<String>>,
    isTesting: Boolean,
    testMessage: String?,
    testSuccess: Boolean?,
    onDismiss: () -> Unit,
    onSelectActive: (String) -> Unit,
    onUpsertProfile: (LlmProviderProfile, Boolean) -> Unit,
    onDeleteProfile: (String) -> Unit,
    onTestProfile: (LlmProviderProfile) -> Unit,
    onFetchModels: (suspend (apiKey: String, baseUrl: String, dialect: LlmProviderDialect) -> Result<List<String>>)? = null,
    onClearTestMessage: () -> Unit,
    onUpdateAgentServerUrl: (String) -> Unit,
    showAgentServerField: Boolean = true
) {
    val colors = FintechTheme.colors
    var agentServerUrl by rememberSaveable(config.agentServerBaseUrl) { mutableStateOf(config.normalizedAgentServerUrl) }
    var editingProfileId by rememberSaveable { mutableStateOf<String?>(null) }
    var isCreatingNew by rememberSaveable { mutableStateOf(false) }
    var pendingDeleteProfileId by rememberSaveable { mutableStateOf<String?>(null) }

    val profiles = config.profiles.ifEmpty {
        listOf(
            LlmProviderProfile(
                id = config.activeProfileId,
                name = config.activeProfileName,
                dialect = config.effectiveDialect,
                baseUrl = config.normalizedBaseUrl,
                apiKey = config.apiKey,
                model = config.normalizedModel,
                enableThinking = config.enableThinking,
                reasoningEffort = config.normalizedReasoningEffort,
                isDefault = true
            )
        )
    }
    val editingProfile = remember(editingProfileId, isCreatingNew, profiles) {
        val targetId = editingProfileId ?: return@remember null
        if (isCreatingNew) {
            val defaultPreset = LlmProviderPresets.presetFor(LlmProviderDialect.DASHSCOPE_QWEN)
            LlmProviderProfile(
                id = targetId,
                name = defaultPreset.defaultProfileName,
                dialect = defaultPreset.dialect,
                baseUrl = defaultPreset.defaultBaseUrl,
                apiKey = "",
                model = defaultPreset.defaultModel,
                enableThinking = defaultPreset.defaultEnableThinking,
                reasoningEffort = defaultPreset.defaultReasoningEffort,
                isDefault = false
            )
        } else {
            profiles.firstOrNull { it.id == targetId }
        }
    }
    val pendingDeleteProfile = remember(pendingDeleteProfileId, profiles) {
        pendingDeleteProfileId?.let { id -> profiles.firstOrNull { it.id == id } }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.bgSurface,
        modifier = Modifier.widthIn(max = 560.dp),
        title = {
            Text(
                text = stringResource(R.string.llm_manager_title),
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
                profiles.forEach { profile ->
                    val isDefault = profile.id == config.activeProfileId
                    val boundNames = boundPortfolioNamesByProfileId[profile.id].orEmpty()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isDefault) colors.bgInteractive else colors.bgCanvas)
                            .border(
                                width = 0.5.dp,
                                color = if (isDefault) BrandPrimary else colors.hairline,
                                shape = RoundedCornerShape(8.dp)
                            )
                            .clickable { if (!isDefault) onSelectActive(profile.id) }
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = profile.name,
                                    style = StockNameStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                                    color = if (isDefault) BrandPrimary else colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(AiAccentContainer)
                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                ) {
                                    Text(
                                        text = profile.dialect.shortLabel,
                                        style = BadgeTextStyle.copy(fontSize = 9.sp),
                                        color = AiAccent,
                                        maxLines = 1
                                    )
                                }
                            }
                            Text(
                                text = if (isDefault) stringResource(R.string.llm_default_badge) else stringResource(R.string.llm_set_default),
                                style = BadgeTextStyle.copy(fontSize = 10.sp),
                                color = if (isDefault) BrandPrimary else colors.textMuted,
                                maxLines = 1
                            )
                        }

                        Text(
                            text = "${profile.displayModelTag} · ${if (profile.isConfigured) "Key ${profile.maskedApiKey}" else stringResource(R.string.profile_row_models_unconfigured)}",
                            style = CodeTextStyle.copy(fontSize = 10.sp),
                            color = if (profile.isConfigured) colors.textSecondary else WarningAmber,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        if (boundNames.isNotEmpty()) {
                            Text(
                                text = "Arena · ${boundNames.joinToString(", ")}",
                                style = CodeTextStyle.copy(fontSize = 10.sp),
                                color = AiAccent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.common_test_connection),
                                style = CodeTextStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                                color = if (!isTesting && profile.isConfigured) BrandPrimary else colors.textMuted,
                                modifier = Modifier
                                    .clickable(enabled = !isTesting && profile.isConfigured) {
                                        onTestProfile(profile)
                                    }
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                            Text(
                                text = stringResource(R.string.common_edit),
                                style = CodeTextStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                                color = colors.textPrimary,
                                modifier = Modifier
                                    .clickable {
                                        onClearTestMessage()
                                        isCreatingNew = false
                                        editingProfileId = profile.id
                                    }
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                            if (profiles.size > 1) {
                                Text(
                                    text = stringResource(R.string.common_delete),
                                    style = CodeTextStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                                    color = colors.statusError,
                                    modifier = Modifier
                                        .clickable { pendingDeleteProfileId = profile.id }
                                        .padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(36.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.bgCanvas)
                        .border(0.5.dp, BrandPrimary, RoundedCornerShape(8.dp))
                        .clickable {
                            onClearTestMessage()
                            isCreatingNew = true
                            editingProfileId = "prof_${UUID.randomUUID().toString().take(8)}"
                        }
                ) {
                    Text(
                        text = "+ ${stringResource(R.string.llm_add_profile)}",
                        style = NumericStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                        color = BrandPrimary
                    )
                }

                if (testMessage != null) {
                    val textColor = when (testSuccess) {
                        true -> colors.statusOk
                        false -> colors.statusError
                        null -> colors.textSecondary
                    }
                    Text(
                        text = if (isTesting) "${stringResource(R.string.common_testing)} · $testMessage" else testMessage,
                        style = CodeTextStyle.copy(fontSize = 11.sp),
                        color = textColor
                    )
                }

                if (showAgentServerField) {
                    FintechHairline()
                    OutlinedTextField(
                        value = agentServerUrl,
                        onValueChange = { agentServerUrl = it },
                        label = { Text(stringResource(R.string.settings_server_url_label)) },
                        placeholder = { Text(AiProviderConfig.DEFAULT_AGENT_SERVER_URL) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (showAgentServerField && agentServerUrl.trim().trimEnd('/') != config.normalizedAgentServerUrl) {
                    Button(
                        colors = ButtonDefaults.buttonColors(containerColor = BrandPrimary),
                        shape = RoundedCornerShape(6.dp),
                        onClick = { onUpdateAgentServerUrl(agentServerUrl) }
                    ) {
                        Text(stringResource(R.string.common_save))
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.common_close), color = BrandPrimary)
                }
            }
        }
    )

    editingProfile?.let { target ->
        EditLlmProfileDialog(
            initialProfile = target,
            existingProfiles = profiles,
            isNew = isCreatingNew,
            isTesting = isTesting,
            testMessage = testMessage,
            testSuccess = testSuccess,
            onFetchModels = onFetchModels,
            onDismiss = { editingProfileId = null },
            onTest = onTestProfile,
            onSave = { saved, makeDefault ->
                onUpsertProfile(saved, makeDefault)
                editingProfileId = null
            }
        )
    }

    pendingDeleteProfile?.let { del ->
        val affected = boundPortfolioNamesByProfileId[del.id].orEmpty()
        AlertDialog(
            onDismissRequest = { pendingDeleteProfileId = null },
            containerColor = colors.bgSurface,
            modifier = Modifier.widthIn(max = 520.dp),
            title = {
                Text(
                    text = "${stringResource(R.string.common_delete)} 「${del.name}」?",
                    style = StockNameStyle.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary
                )
            },
            text = {
                Text(
                    text = if (affected.isNotEmpty()) {
                        "Arena: ${affected.joinToString(", ")} → ${stringResource(R.string.sim_follow_global_model)}"
                    } else {
                        "${del.name} (${del.displayModelTag})"
                    },
                    style = NumericStyle.copy(fontSize = 12.sp, lineHeight = 18.sp),
                    color = colors.textSecondary
                )
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = colors.statusError),
                    shape = RoundedCornerShape(6.dp),
                    onClick = {
                        onDeleteProfile(del.id)
                        pendingDeleteProfileId = null
                    }
                ) {
                    Text(stringResource(R.string.common_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteProfileId = null }) {
                    Text(stringResource(R.string.common_cancel), color = colors.textSecondary)
                }
            }
        )
    }
}

/**
 * Agent Server 连接配置、健康检测与同花顺数据增强 Key 可选配置弹窗。
 */
@Composable
fun AgentServerConfigDialog(
    currentUrl: String,
    isChecking: Boolean,
    testMessage: String?,
    testSuccess: Boolean?,
    hithinkStatus: HithinkIntegrationStatus = HithinkIntegrationStatus(),
    isTestingHithink: Boolean = false,
    hithinkTestMessage: String? = null,
    hithinkTestSuccess: Boolean? = null,
    onDismiss: () -> Unit,
    onTest: (String) -> Unit,
    onSave: (String) -> Unit,
    onSaveHithinkKey: (String) -> Unit = {},
    onClearHithinkKey: () -> Unit = {},
    onTestHithinkKey: (String) -> Unit = {}
) {
    val colors = FintechTheme.colors
    var urlInput by rememberSaveable(currentUrl) { mutableStateOf(currentUrl) }
    var hithinkKeyInput by rememberSaveable { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.bgSurface,
        modifier = Modifier.widthIn(max = 520.dp),
        title = {
            Text(
                text = stringResource(R.string.settings_server_dialog_title),
                style = StockNameStyle.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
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
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    label = { Text(stringResource(R.string.settings_server_url_label)) },
                    placeholder = { Text(stringResource(R.string.settings_server_url_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (testMessage != null || isChecking) {
                    val statusColor = when {
                        isChecking -> colors.textSecondary
                        testSuccess == true -> colors.statusOk
                        testSuccess == false -> colors.statusError
                        else -> colors.textSecondary
                    }
                    Text(
                        text = if (isChecking) stringResource(R.string.common_testing) else testMessage.orEmpty(),
                        style = CodeTextStyle.copy(fontSize = 11.sp),
                        color = statusColor
                    )
                }

                FintechHairline()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = tr("同花顺数据增强（可选）", "Hithink Financial API (Optional)"),
                        style = StockNameStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                        color = colors.textPrimary
                    )
                    val badgeText = when {
                        hithinkStatus.dailyLimited -> tr("今日已限流", "Daily Limited")
                        hithinkStatus.configured -> "${tr("已配置", "Active")} ${hithinkStatus.maskedKey}"
                        else -> tr("未配置", "Off")
                    }
                    val badgeColor = when {
                        hithinkStatus.dailyLimited -> WarningAmber
                        hithinkStatus.configured -> colors.statusOk
                        else -> colors.textMuted
                    }
                    Text(
                        text = badgeText,
                        style = CodeTextStyle.copy(fontSize = 10.5.sp),
                        color = badgeColor,
                        maxLines = 1
                    )
                }

                Text(
                    text = tr(
                        "填入 fuyao.aicubes.cn 免费 API Key 后，量化与 AI 投研将自动补充财报、标准估值、热榜与炸板过滤；不填默认走免费行情源。",
                        "Optional free key from fuyao.aicubes.cn enriches Quant & AI with financials, PE/PB/PCF, hot list & limit-break filtering."
                    ),
                    style = CodeTextStyle.copy(fontSize = 10.5.sp, lineHeight = 15.sp),
                    color = colors.textSecondary
                )

                OutlinedTextField(
                    value = hithinkKeyInput,
                    onValueChange = { hithinkKeyInput = it },
                    label = { Text(tr("同花顺 API Key", "Hithink API Key")) },
                    placeholder = {
                        Text(
                            if (hithinkStatus.configured) {
                                tr("留空保持现有 Key，输入新值可覆盖", "Leave blank to keep current key")
                            } else {
                                "X-api-key"
                            }
                        )
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (hithinkStatus.configured) {
                        TextButton(
                            enabled = !isTestingHithink,
                            onClick = {
                                hithinkKeyInput = ""
                                onClearHithinkKey()
                            }
                        ) {
                            Text(tr("清除", "Clear"), color = colors.statusError, fontSize = 12.sp)
                        }
                    }
                    TextButton(
                        enabled = !isTestingHithink && (hithinkKeyInput.isNotBlank() || hithinkStatus.configured),
                        onClick = { onTestHithinkKey(hithinkKeyInput) }
                    ) {
                        Text(
                            text = if (isTestingHithink) tr("验证中…", "Testing…") else tr("测试 Key", "Test Key"),
                            color = BrandPrimary,
                            fontSize = 12.sp
                        )
                    }
                    TextButton(
                        enabled = !isTestingHithink && hithinkKeyInput.isNotBlank(),
                        onClick = {
                            val toSave = hithinkKeyInput.trim()
                            hithinkKeyInput = ""
                            onSaveHithinkKey(toSave)
                        }
                    ) {
                        Text(tr("保存 Key", "Save Key"), color = BrandPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                if (hithinkTestMessage != null) {
                    val hColor = when (hithinkTestSuccess) {
                        true -> colors.statusOk
                        false -> colors.statusError
                        null -> colors.textSecondary
                    }
                    Text(
                        text = hithinkTestMessage,
                        style = CodeTextStyle.copy(fontSize = 11.sp),
                        color = hColor
                    )
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    enabled = !isChecking,
                    onClick = { onTest(urlInput) }
                ) {
                    Text(
                        text = if (isChecking) stringResource(R.string.common_testing) else stringResource(R.string.common_test_connection),
                        color = BrandPrimary
                    )
                }
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = BrandPrimary),
                    shape = RoundedCornerShape(6.dp),
                    onClick = {
                        val pendingKey = hithinkKeyInput.trim()
                        if (pendingKey.isNotBlank()) {
                            onSaveHithinkKey(pendingKey)
                        }
                        onSave(urlInput)
                    }
                ) {
                    Text(stringResource(R.string.common_save))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel), color = colors.textSecondary)
            }
        }
    )
}
