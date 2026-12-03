package com.atride.asm.feature.analysis.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.atride.asm.core.adaptive.AppWindowInfo
import com.atride.asm.core.adaptive.rememberAppWindowInfo
import com.atride.asm.core.model.AnalysisMessage
import com.atride.asm.data.ai.AiProviderConfig
import com.atride.asm.feature.analysis.AnalysisViewModel
import com.atride.asm.feature.analysis.model.AnalysisUiEffect
import com.atride.asm.feature.analysis.model.AnalysisUiIntent
import com.atride.asm.feature.analysis.model.AnalysisUiState
import com.atride.asm.ui.theme.AiAccent
import com.atride.asm.ui.theme.AiAccentContainer
import com.atride.asm.ui.theme.AppIcons
import com.atride.asm.ui.theme.BrandPrimary
import com.atride.asm.ui.theme.StockGreenDown
import com.atride.asm.ui.theme.StockRedUp
import com.atride.asm.ui.theme.WarningAmber
import org.koin.androidx.compose.koinViewModel

@Composable
fun AnalysisScreen(
    viewModel: AnalysisViewModel = koinViewModel(),
    initialSymbol: String = "",
    onNavigateToCreateTask: (String, String) -> Unit = { _, _ -> }
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val windowInfo = rememberAppWindowInfo()

    LaunchedEffect(initialSymbol) {
        if (initialSymbol.isNotBlank()) {
            viewModel.sendIntent(AnalysisUiIntent.OpenWithSymbol(initialSymbol))
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.effect.collect { effect ->
            when (effect) {
                is AnalysisUiEffect.NavigateToCreateTask -> onNavigateToCreateTask(effect.stockSymbol, effect.prompt)
                is AnalysisUiEffect.ShowToast -> Toast.makeText(context, effect.message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    AnalysisContent(
        state = state,
        windowInfo = windowInfo,
        onIntent = viewModel::sendIntent
    )

    if (state.isSettingsDialogOpen) {
        DeepSeekSettingsDialog(
            config = state.aiConfig,
            isTesting = state.isTestingConnection,
            testMessage = state.connectionTestMessage,
            testSuccess = state.connectionTestSuccess,
            onDismiss = { viewModel.sendIntent(AnalysisUiIntent.CloseSettingsDialog) },
            onTest = { apiKey, baseUrl, model, enableThinking ->
                viewModel.sendIntent(
                    AnalysisUiIntent.TestAiConnection(apiKey, baseUrl, model, enableThinking)
                )
            },
            onSave = { apiKey, baseUrl, model, enableThinking, agentServerUrl ->
                viewModel.sendIntent(
                    AnalysisUiIntent.SaveAiConfig(apiKey, baseUrl, model, enableThinking, agentServerUrl)
                )
            }
        )
    }
}

@Composable
fun AnalysisContent(
    state: AnalysisUiState,
    windowInfo: AppWindowInfo,
    onIntent: (AnalysisUiIntent) -> Unit
) {
    val listState = rememberLazyListState()

    LaunchedEffect(state.messages.size, state.isAnalyzing) {
        val total = state.messages.size + if (state.isAnalyzing) 1 else 0
        if (total > 0) {
            listState.animateScrollToItem(total - 1)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Top Header
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = AppIcons.AutoAwesome,
                    contentDescription = null,
                    tint = AiAccent,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "AI 盯盘分析与追问",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        if (state.activeSymbol != null) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Surface(
                                color = AiAccentContainer,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.clickable { onIntent(AnalysisUiIntent.ClearActiveSymbol) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = state.activeSymbol,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = AiAccent,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Spacer(modifier = Modifier.width(2.dp))
                                    Icon(
                                        imageVector = AppIcons.Close,
                                        contentDescription = "清除分析标的",
                                        tint = AiAccent,
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                            }
                        }
                    }
                    val statusSubtitle = if (state.aiConfig.isConfigured) {
                        val thinkSuffix = if (state.aiConfig.enableThinking) " · 思考模式" else ""
                        "${state.aiConfig.normalizedModel}$thinkSuffix · 结合东方财富实时量价"
                    } else {
                        "未配置 API Key · 当前为本地演示模式"
                    }
                    Text(
                        text = statusSubtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (state.aiConfig.isConfigured) AiAccent else MaterialTheme.colorScheme.outline
                    )
                }
                IconButton(onClick = { onIntent(AnalysisUiIntent.OpenSettingsDialog) }) {
                    Icon(
                        imageVector = AppIcons.Settings,
                        contentDescription = "配置 DeepSeek API",
                        tint = if (state.aiConfig.isConfigured) BrandPrimary else WarningAmber
                    )
                }
            }
        }

        // Unconfigured prompt banner
        if (!state.aiConfig.isConfigured) {
            Surface(
                color = Color(0xFFFFF8E1),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = AppIcons.Info,
                            contentDescription = null,
                            tint = WarningAmber,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "尚未配置 DeepSeek API Key，当前使用本地模拟回复",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF795548)
                        )
                    }
                    Text(
                        text = "去配置",
                        style = MaterialTheme.typography.labelMedium,
                        color = BrandPrimary,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clickable { onIntent(AnalysisUiIntent.OpenSettingsDialog) }
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }

        when {
            windowInfo.isCompactWidth -> {
                // Phone: Chat stream with quick questions above input
                Column(modifier = Modifier.weight(1f)) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 16.dp),
                        contentPadding = PaddingValues(vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(state.messages, key = { it.id }) { msg ->
                            MessageBubble(
                                message = msg,
                                onCreateTask = { symbol, fact ->
                                    onIntent(AnalysisUiIntent.CreateTaskFromFact(symbol, fact))
                                }
                            )
                        }
                        if (state.isAnalyzing) {
                            item(key = "analyzing_indicator") {
                                AnalyzingBubble(
                                    modelName = if (state.aiConfig.isConfigured) {
                                        state.aiConfig.normalizedModel
                                    } else {
                                        "本地引擎"
                                    }
                                )
                            }
                        }
                    }

                    QuickQuestionsRow(
                        questions = state.quickQuestions,
                        enabled = !state.isAnalyzing,
                        onQuestionClick = { onIntent(AnalysisUiIntent.ClickQuickQuestion(it)) }
                    )

                    ChatInputField(
                        input = state.inputQuery,
                        isAnalyzing = state.isAnalyzing,
                        onInputChange = { onIntent(AnalysisUiIntent.UpdateInput(it)) },
                        onSend = { onIntent(AnalysisUiIntent.SubmitQuery(state.inputQuery)) }
                    )
                }
            }
            else -> {
                // Tablet / Large screen: Two panes
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // Left: Chat Conversation
                    Column(
                        modifier = Modifier
                            .weight(0.6f)
                            .fillMaxHeight()
                    ) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(state.messages, key = { it.id }) { msg ->
                                MessageBubble(
                                    message = msg,
                                    onCreateTask = { symbol, fact ->
                                        onIntent(AnalysisUiIntent.CreateTaskFromFact(symbol, fact))
                                    }
                                )
                            }
                            if (state.isAnalyzing) {
                                item(key = "analyzing_indicator") {
                                    AnalyzingBubble(
                                        modelName = if (state.aiConfig.isConfigured) {
                                            state.aiConfig.normalizedModel
                                        } else {
                                            "本地引擎"
                                        }
                                    )
                                }
                            }
                        }

                        QuickQuestionsRow(
                            questions = state.quickQuestions,
                            enabled = !state.isAnalyzing,
                            onQuestionClick = { onIntent(AnalysisUiIntent.ClickQuickQuestion(it)) }
                        )

                        ChatInputField(
                            input = state.inputQuery,
                            isAnalyzing = state.isAnalyzing,
                            onInputChange = { onIntent(AnalysisUiIntent.UpdateInput(it)) },
                            onSend = { onIntent(AnalysisUiIntent.SubmitQuery(state.inputQuery)) }
                        )
                    }

                    // Right: Structured Evidence Dossier
                    Card(
                        modifier = Modifier
                            .weight(0.4f)
                            .fillMaxHeight(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                text = "结构化分析说明规范",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = "1. 客观事实与模型推论分离：提问前自动拉取东方财富实时报价与近 20 日 K 线，避免大模型凭空编造行情。\n\n2. 时间严谨：明确标注行情基准时间、调用模型与生成时间。\n\n3. 合规与不确定性标注：不输出买卖指令，强制附带数据局限性与风险提示。",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AnalyzingBubble(modelName: String) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(4.dp, 16.dp, 16.dp, 16.dp),
        modifier = Modifier.padding(end = 48.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = AiAccent
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = "正在拉取最新盘口并由 $modelName 分析中...",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun MessageBubble(
    message: AnalysisMessage,
    onCreateTask: (stockSymbol: String, fact: String) -> Unit
) {
    if (message.isFromUser) {
        // User message
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            Surface(
                color = BrandPrimary,
                shape = RoundedCornerShape(16.dp, 4.dp, 16.dp, 16.dp),
                modifier = Modifier.padding(start = 48.dp)
            ) {
                Text(
                    text = message.content,
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }
    } else {
        // AI message
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = 24.dp)
        ) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(4.dp, 16.dp, 16.dp, 16.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = message.content,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    // Structured Facts
                    if (message.structuredFacts.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "关键数据依据：",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = AiAccent
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        message.structuredFacts.forEach { fact ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 2.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "• $fact",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f)
                                )
                                if (message.stockSymbol != null) {
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "+监控",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = BrandPrimary,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.clickable {
                                            onCreateTask(message.stockSymbol, fact)
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // Uncertainty note
                    message.uncertaintyNote?.let { note ->
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            verticalAlignment = Alignment.Top,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color(0xFFFFF8E1), RoundedCornerShape(6.dp))
                                .padding(8.dp)
                        ) {
                            Icon(
                                imageVector = AppIcons.Info,
                                contentDescription = null,
                                tint = WarningAmber,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = note,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF8D6E63)
                            )
                        }
                    }

                    // Evidence time
                    if (message.evidenceSourceTime.isNotBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = message.evidenceSourceTime,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun QuickQuestionsRow(
    questions: List<String>,
    enabled: Boolean = true,
    onQuestionClick: (String) -> Unit
) {
    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(questions) { q ->
            FilterChip(
                selected = false,
                enabled = enabled,
                onClick = { onQuestionClick(q) },
                label = { Text(q, maxLines = 1) }
            )
        }
    }
}

@Composable
fun ChatInputField(
    input: String,
    isAnalyzing: Boolean,
    onInputChange: (String) -> Unit,
    onSend: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 4.dp,
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = onInputChange,
                placeholder = { Text("追问个股量价异动或输入代码（如 600519）...") },
                modifier = Modifier.weight(1f),
                maxLines = 3
            )
            Spacer(modifier = Modifier.width(8.dp))
            IconButton(
                onClick = onSend,
                enabled = input.isNotBlank() && !isAnalyzing
            ) {
                Icon(
                    imageVector = AppIcons.Send,
                    contentDescription = "发送",
                    tint = if (input.isNotBlank() && !isAnalyzing) BrandPrimary else MaterialTheme.colorScheme.outline
                )
            }
        }
    }
}

@Composable
private fun DeepSeekSettingsDialog(
    config: AiProviderConfig,
    isTesting: Boolean,
    testMessage: String?,
    testSuccess: Boolean?,
    onDismiss: () -> Unit,
    onTest: (apiKey: String, baseUrl: String, model: String, enableThinking: Boolean) -> Unit,
    onSave: (apiKey: String, baseUrl: String, model: String, enableThinking: Boolean, agentServerUrl: String) -> Unit
) {
    var apiKey by remember(config) { mutableStateOf(if (config.isFromLocalProperties) "" else config.apiKey) }
    var baseUrl by remember(config) { mutableStateOf(config.normalizedBaseUrl) }
    var modelName by remember(config) { mutableStateOf(config.normalizedModel) }
    var enableThinking by remember(config) { mutableStateOf(config.enableThinking) }
    var agentServerUrl by remember(config) { mutableStateOf(config.normalizedAgentServerUrl) }
    var showKey by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "DeepSeek / AI 模型配置",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "配置仅保存在本机 Room 数据库中，兼容 DeepSeek 官方 API（deepseek-flash / deepseek-v4-pro）及 OpenAI 协议中转接口。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text("API Key") },
                    placeholder = {
                        Text(
                            if (config.isFromLocalProperties) {
                                "已加载 local.properties 默认 Key（可在此覆盖）"
                            } else {
                                "sk-xxxxxxxxxxxxxxxx"
                            }
                        )
                    },
                    singleLine = true,
                    visualTransformation = if (showKey) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    trailingIcon = {
                        TextButton(onClick = { showKey = !showKey }) {
                            Text(if (showKey) "隐藏" else "显示", style = MaterialTheme.typography.labelSmall)
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    text = "常用预设模型（可点选或在下方自定义）",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AiProviderConfig.PRESET_MODELS.forEach { preset ->
                        FilterChip(
                            selected = modelName.trim() == preset,
                            onClick = { modelName = preset },
                            label = {
                                Text(preset, maxLines = 1)
                            }
                        )
                    }
                }

                OutlinedTextField(
                    value = modelName,
                    onValueChange = { modelName = it },
                    label = { Text("模型 ID（支持自定义）") },
                    placeholder = { Text(AiProviderConfig.DEFAULT_MODEL) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "盘面分析开启深度思考",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "通过 thinking 参数控制；规则解析固定关闭以保持低延迟",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = enableThinking,
                        onCheckedChange = { enableThinking = it }
                    )
                }

                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text("模型接口 Base URL") },
                    placeholder = { Text(AiProviderConfig.DEFAULT_BASE_URL) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = agentServerUrl,
                    onValueChange = { agentServerUrl = it },
                    label = { Text("Agent 后端地址 (Koog Server)") },
                    placeholder = { Text(AiProviderConfig.DEFAULT_AGENT_SERVER_URL) },
                    supportingText = {
                        Text(
                            "真机 USB 调试可执行 adb reverse tcp:8080 tcp:8080 后用 http://127.0.0.1:8080，或填电脑局域网 IP",
                            style = MaterialTheme.typography.labelSmall
                        )
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (testMessage != null) {
                    val textColor = when (testSuccess) {
                        true -> StockGreenDown
                        false -> StockRedUp
                        null -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (isTesting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                        }
                        Text(
                            text = testMessage,
                            style = MaterialTheme.typography.labelSmall,
                            color = textColor
                        )
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    enabled = !isTesting && (apiKey.isNotBlank() || config.isConfigured),
                    onClick = { onTest(apiKey, baseUrl, modelName, enableThinking) }
                ) {
                    Text("测试连接")
                }
                Button(
                    enabled = !isTesting,
                    onClick = { onSave(apiKey, baseUrl, modelName, enableThinking, agentServerUrl) }
                ) {
                    Text("保存")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}
