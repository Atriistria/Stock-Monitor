package com.atride.asm.feature.analysis.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.atride.asm.core.adaptive.AppWindowInfo
import com.atride.asm.core.adaptive.rememberAppWindowInfo
import com.atride.asm.core.model.AnalysisMessage
import com.atride.asm.data.ai.AiProviderConfig
import com.atride.asm.feature.analysis.AnalysisViewModel
import com.atride.asm.feature.analysis.model.AnalysisUiEffect
import com.atride.asm.feature.analysis.model.AnalysisUiIntent
import com.atride.asm.feature.analysis.model.AnalysisUiState
import com.atride.asm.ui.ComponentThemePreviews
import com.atride.asm.ui.DevicePreviews
import com.atride.asm.ui.PreviewFixtures
import com.atride.asm.ui.StockMonitorAdaptiveThemePreview
import com.atride.asm.ui.StockMonitorPreview
import com.atride.asm.ui.ThemePreviews
import com.atride.asm.ui.component.FintechHairline
import com.atride.asm.ui.component.StockSearchDialog
import com.atride.asm.ui.theme.AiAccent
import com.atride.asm.ui.theme.AiAccentContainer
import com.atride.asm.ui.theme.AppIcons
import com.atride.asm.ui.theme.BadgeTextStyle
import com.atride.asm.ui.theme.BrandPrimary
import com.atride.asm.ui.theme.CodeTextStyle
import com.atride.asm.ui.theme.FintechTheme
import com.atride.asm.ui.theme.NumericStyle
import com.atride.asm.ui.theme.ScreenTitleStyle
import com.atride.asm.ui.theme.StockNameStyle
import com.atride.asm.ui.theme.WarningAmber
import org.koin.androidx.compose.koinViewModel

@Composable
fun AnalysisScreen(
    viewModel: AnalysisViewModel = koinViewModel(),
    initialSymbol: String = "",
    initialPrompt: String = "",
    onNavigateToCreateTask: (String, String) -> Unit = { _, _ -> }
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val windowInfo = rememberAppWindowInfo()

    var routeConsumed by rememberSaveable(initialSymbol, initialPrompt) { mutableStateOf(false) }

    LaunchedEffect(initialSymbol, initialPrompt) {
        if (!routeConsumed && (initialSymbol.isNotBlank() || initialPrompt.isNotBlank())) {
            routeConsumed = true
            if (initialSymbol.isNotBlank()) {
                viewModel.sendIntent(AnalysisUiIntent.OpenWithSymbol(initialSymbol))
            }
            if (initialPrompt.isNotBlank()) {
                viewModel.sendIntent(AnalysisUiIntent.UpdateInput(initialPrompt))
                Toast.makeText(context, "已带入公告解读问题，点击发送即可询问 AI", Toast.LENGTH_SHORT).show()
            }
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

    if (state.isStockSearchOpen) {
        StockSearchDialog(
            keyword = state.searchKeyword,
            isSearching = state.isSearching,
            results = state.searchResults,
            error = state.searchError,
            existingSymbols = emptySet(),
            onKeywordChange = { viewModel.sendIntent(AnalysisUiIntent.UpdateSearchKeyword(it)) },
            onOpenDetail = { viewModel.sendIntent(AnalysisUiIntent.SelectSearchCandidate(it)) },
            onAddWatchlist = { viewModel.sendIntent(AnalysisUiIntent.SelectSearchCandidate(it)) },
            onDismiss = { viewModel.sendIntent(AnalysisUiIntent.CloseStockSearch) }
        )
    }

    if (state.isSettingsDialogOpen) {
        DeepSeekSettingsDialog(
            config = state.aiConfig,
            isTesting = state.isTestingConnection,
            testMessage = state.connectionTestMessage,
            testSuccess = state.connectionTestSuccess,
            onDismiss = { viewModel.sendIntent(AnalysisUiIntent.CloseSettingsDialog) },
            onTest = { apiKey, baseUrl, model, enableThinking, reasoningEffort ->
                viewModel.sendIntent(
                    AnalysisUiIntent.TestAiConnection(apiKey, baseUrl, model, enableThinking, reasoningEffort)
                )
            },
            onSave = { apiKey, baseUrl, model, enableThinking, reasoningEffort, agentServerUrl ->
                viewModel.sendIntent(
                    AnalysisUiIntent.SaveAiConfig(
                        apiKey = apiKey,
                        baseUrl = baseUrl,
                        model = model,
                        enableThinking = enableThinking,
                        reasoningEffort = reasoningEffort,
                        agentServerBaseUrl = agentServerUrl
                    )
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
    val colors = FintechTheme.colors
    val context = LocalContext.current
    val listState = rememberLazyListState()
    var isClearConfirmOpen by remember { mutableStateOf(false) }

    val copyMessageToClipboard: (AnalysisMessage) -> Unit = { msg ->
        val fullText = buildString {
            append(msg.content.trim())
            if (msg.structuredFacts.isNotEmpty()) {
                append("\n\n关键数据依据：\n")
                msg.structuredFacts.forEach { append("• ").append(it).append('\n') }
            }
            if (!msg.uncertaintyNote.isNullOrBlank()) {
                append("\n风险提示：").append(msg.uncertaintyNote)
            }
        }.trim()
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("AI投研分析", fullText))
        Toast.makeText(context, "已复制分析内容", Toast.LENGTH_SHORT).show()
    }

    LaunchedEffect(state.messages.size, state.isAnalyzing) {
        val total = state.messages.size + if (state.isAnalyzing) 1 else 0
        if (total > 0) {
            listState.animateScrollToItem(total - 1)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bgCanvas)
    ) {
        // 扁平极简顶栏
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.bgCanvas)
                .statusBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .padding(start = 16.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = AppIcons.AutoAwesome,
                    contentDescription = null,
                    tint = AiAccent,
                    modifier = Modifier.size(19.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "AI 投研追问",
                            style = ScreenTitleStyle.copy(fontSize = 18.sp),
                            color = colors.textPrimary
                        )
                        if (state.activeSymbol != null) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(AiAccentContainer)
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = state.activeSymbol,
                                    style = BadgeTextStyle.copy(fontSize = 10.sp),
                                    color = AiAccent,
                                    modifier = Modifier.clickable { onIntent(AnalysisUiIntent.OpenStockSearch) }
                                )
                                Icon(
                                    imageVector = AppIcons.Close,
                                    contentDescription = "清除分析标的",
                                    tint = AiAccent,
                                    modifier = Modifier
                                        .size(11.dp)
                                        .clickable { onIntent(AnalysisUiIntent.ClearActiveSymbol) }
                                )
                            }
                        } else {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(colors.bgSurface)
                                    .border(0.5.dp, colors.hairline, RoundedCornerShape(4.dp))
                                    .clickable { onIntent(AnalysisUiIntent.OpenStockSearch) }
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Icon(
                                    imageVector = AppIcons.Search,
                                    contentDescription = "选择股票上下文",
                                    tint = colors.textSecondary,
                                    modifier = Modifier.size(10.dp)
                                )
                                Text(
                                    text = "选股",
                                    style = BadgeTextStyle.copy(fontSize = 10.sp),
                                    color = colors.textSecondary
                                )
                            }
                        }
                    }
                    val statusSubtitle = if (state.aiConfig.isConfigured) {
                        val thinkSuffix = if (state.aiConfig.enableThinking) {
                            " · 思考(${state.aiConfig.normalizedReasoningEffort})"
                        } else {
                            ""
                        }
                        "${state.aiConfig.normalizedModel}$thinkSuffix · 实时量价与公告上下文"
                    } else {
                        "未配置 API Key · 本地演示模式"
                    }
                    Text(
                        text = statusSubtitle,
                        style = CodeTextStyle.copy(fontSize = 10.sp),
                        color = if (state.aiConfig.isConfigured) colors.textMuted else WarningAmber,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (state.messages.isNotEmpty()) {
                    IconButton(
                        onClick = { isClearConfirmOpen = true },
                        enabled = !state.isAnalyzing,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = AppIcons.Delete,
                            contentDescription = "清空对话",
                            tint = colors.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                IconButton(
                    onClick = { onIntent(AnalysisUiIntent.OpenSettingsDialog) },
                    modifier = Modifier.size(38.dp)
                ) {
                    Icon(
                        imageVector = AppIcons.Settings,
                        contentDescription = "配置 DeepSeek API",
                        tint = if (state.aiConfig.isConfigured) colors.textPrimary else WarningAmber,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
            FintechHairline()
        }

        // 未配置 API Key 暗/亮兼容提示条
        if (!state.aiConfig.isConfigured) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0x22F5A623))
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = AppIcons.Info,
                        contentDescription = null,
                        tint = WarningAmber,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "尚未配置 DeepSeek API Key，当前使用本地模拟回复",
                        style = NumericStyle.copy(fontSize = 11.sp),
                        color = WarningAmber
                    )
                }
                Text(
                    text = "去配置",
                    style = BadgeTextStyle.copy(fontSize = 11.sp),
                    color = BrandPrimary,
                    modifier = Modifier
                        .clickable { onIntent(AnalysisUiIntent.OpenSettingsDialog) }
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
            FintechHairline()
        }

        if (windowInfo.isCompactWidth) {
            Column(modifier = Modifier.weight(1f)) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 16.dp),
                    contentPadding = PaddingValues(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (state.messages.isEmpty() && !state.isAnalyzing) {
                        item(key = "empty_chat_hint") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 36.dp, bottom = 12.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(colors.bgSurface)
                                    .border(0.5.dp, colors.hairline, RoundedCornerShape(10.dp))
                                    .padding(16.dp)
                            ) {
                                Text(
                                    text = "已开启全新投研对话。可点击顶部「选股」锁定个股，或直接点击下方快捷问题，系统将自动注入实时量价、近 20 日 K 线与近 14 日公司公告。",
                                    style = NumericStyle.copy(fontSize = 12.5.sp, lineHeight = 19.sp),
                                    color = colors.textSecondary
                                )
                            }
                        }
                    }
                    items(state.messages, key = { it.id }) { msg ->
                        MessageBubble(
                            message = msg,
                            onCreateTask = { symbol, fact ->
                                onIntent(AnalysisUiIntent.CreateTaskFromFact(symbol, fact))
                            },
                            onCopy = { copyMessageToClipboard(msg) }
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
        } else {
            Row(modifier = Modifier.weight(1f)) {
                Column(
                    modifier = Modifier
                        .weight(0.6f)
                        .fillMaxHeight()
                ) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        contentPadding = PaddingValues(vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (state.messages.isEmpty() && !state.isAnalyzing) {
                            item(key = "empty_chat_hint_wide") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 36.dp, bottom = 12.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(colors.bgSurface)
                                        .border(0.5.dp, colors.hairline, RoundedCornerShape(10.dp))
                                        .padding(16.dp)
                                ) {
                                    Text(
                                        text = "已开启全新投研对话。可点击顶部「选股」锁定个股，或直接点击下方快捷问题，系统将自动注入实时量价、近 20 日 K 线与近 14 日公司公告。",
                                        style = NumericStyle.copy(fontSize = 12.5.sp, lineHeight = 19.sp),
                                        color = colors.textSecondary
                                    )
                                }
                            }
                        }
                        items(state.messages, key = { it.id }) { msg ->
                            MessageBubble(
                                message = msg,
                                onCreateTask = { symbol, fact ->
                                    onIntent(AnalysisUiIntent.CreateTaskFromFact(symbol, fact))
                                },
                                onCopy = { copyMessageToClipboard(msg) }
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

                VerticalDivider(thickness = 0.5.dp, color = colors.hairline)

                Column(
                    modifier = Modifier
                        .weight(0.4f)
                        .fillMaxHeight()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "结构化投研说明规范",
                        style = StockNameStyle.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                        color = colors.textPrimary
                    )
                    Text(
                        text = "1. 客观事实与模型推论分离：提问前自动拉取东方财富实时报价、近 20 日 K 线及巨潮/东财近 14 日公告摘要，避免凭空编造行情。\n\n2. 时间严谨：明确标注行情基准时间、调用模型与生成时间。\n\n3. 合规边界：不输出真实交易指令，附带数据局限性与风险提示。",
                        style = NumericStyle.copy(fontSize = 13.sp, lineHeight = 20.sp),
                        color = colors.textSecondary
                    )
                }
            }
        }
    }

    if (isClearConfirmOpen) {
        AlertDialog(
            onDismissRequest = { isClearConfirmOpen = false },
            containerColor = colors.bgSurface,
            title = {
                Text(
                    text = "清空全部对话记录？",
                    style = StockNameStyle.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary
                )
            },
            text = {
                Text(
                    text = "将清空本地 AI 投研对话历史，不会影响个股日线决策、自选股或模拟交易账本。",
                    style = NumericStyle.copy(fontSize = 13.sp, lineHeight = 19.sp),
                    color = colors.textSecondary
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        isClearConfirmOpen = false
                        onIntent(AnalysisUiIntent.ClearConversation)
                    }
                ) {
                    Text("确认清空", color = colors.stockUp, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { isClearConfirmOpen = false }) {
                    Text("取消", color = colors.textSecondary)
                }
            }
        )
    }
}

@Composable
private fun AnalyzingBubble(modelName: String) {
    val colors = FintechTheme.colors
    Row(
        modifier = Modifier
            .padding(end = 48.dp)
            .clip(RoundedCornerShape(4.dp, 12.dp, 12.dp, 12.dp))
            .background(colors.bgSurface)
            .border(0.5.dp, AiAccent.copy(alpha = 0.4f), RoundedCornerShape(4.dp, 12.dp, 12.dp, 12.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(AiAccent)
        )
        Text(
            text = "正在拉取最新盘口并由 $modelName 分析中...",
            style = NumericStyle.copy(fontSize = 12.sp),
            color = colors.textSecondary
        )
    }
}

@Composable
fun MessageBubble(
    message: AnalysisMessage,
    onCreateTask: (stockSymbol: String, fact: String) -> Unit,
    onCopy: (() -> Unit)? = null
) {
    val colors = FintechTheme.colors
    if (message.isFromUser) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            Box(
                modifier = Modifier
                    .padding(start = 48.dp)
                    .clip(RoundedCornerShape(12.dp, 4.dp, 12.dp, 12.dp))
                    .background(BrandPrimary)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Text(
                    text = message.content,
                    color = Color.White,
                    style = NumericStyle.copy(fontSize = 14.sp, lineHeight = 20.sp)
                )
            }
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = 16.dp)
                .clip(RoundedCornerShape(4.dp, 12.dp, 12.dp, 12.dp))
                .background(colors.bgSurface)
                .border(0.5.dp, colors.hairline, RoundedCornerShape(4.dp, 12.dp, 12.dp, 12.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = message.content,
                style = NumericStyle.copy(fontSize = 14.sp, lineHeight = 21.sp),
                color = colors.textPrimary
            )

            if (message.structuredFacts.isNotEmpty()) {
                FintechHairline()
                Text(
                    text = "关键数据依据",
                    style = BadgeTextStyle.copy(fontSize = 11.sp),
                    color = AiAccent
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    message.structuredFacts.forEach { fact ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "• $fact",
                                style = NumericStyle.copy(fontSize = 12.sp, lineHeight = 17.sp),
                                color = colors.textSecondary,
                                modifier = Modifier.weight(1f)
                            )
                            if (message.stockSymbol != null) {
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "+监控",
                                    style = BadgeTextStyle.copy(fontSize = 11.sp),
                                    color = BrandPrimary,
                                    modifier = Modifier.clickable {
                                        onCreateTask(message.stockSymbol, fact)
                                    }
                                )
                            }
                        }
                    }
                }
            }

            message.uncertaintyNote?.let { note ->
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0x22F5A623))
                        .border(0.5.dp, WarningAmber.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
                        .padding(8.dp)
                ) {
                    Icon(
                        imageVector = AppIcons.Info,
                        contentDescription = null,
                        tint = WarningAmber,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = note,
                        style = NumericStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
                        color = WarningAmber
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = message.evidenceSourceTime.ifBlank { message.timestamp },
                    style = CodeTextStyle.copy(fontSize = 10.sp),
                    color = colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (onCopy != null) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(colors.bgCanvas)
                            .border(0.5.dp, colors.hairline, RoundedCornerShape(4.dp))
                            .clickable(onClick = onCopy)
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "复制",
                            style = BadgeTextStyle.copy(fontSize = 10.sp),
                            color = colors.textSecondary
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
    val colors = FintechTheme.colors
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(questions) { q ->
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .height(29.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(colors.bgSurface)
                    .border(0.5.dp, colors.hairline, RoundedCornerShape(6.dp))
                    .clickable(enabled = enabled) { onQuestionClick(q) }
                    .padding(horizontal = 10.dp)
            ) {
                Text(
                    text = q,
                    style = NumericStyle.copy(fontSize = 12.sp),
                    color = if (enabled) colors.textSecondary else colors.textMuted,
                    maxLines = 1
                )
            }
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
    val colors = FintechTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.bgCanvas)
            .imePadding()
    ) {
        FintechHairline()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = onInputChange,
                placeholder = {
                    Text(
                        text = "追问个股量价异动或输入代码（如 600519）...",
                        style = NumericStyle.copy(fontSize = 13.sp),
                        color = colors.textMuted
                    )
                },
                modifier = Modifier.weight(1f),
                maxLines = 3
            )
            Spacer(modifier = Modifier.width(8.dp))
            val canSend = input.isNotBlank() && !isAnalyzing
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (canSend) BrandPrimary else colors.bgSurface)
                    .border(0.5.dp, if (canSend) BrandPrimary else colors.hairline, RoundedCornerShape(8.dp))
                    .clickable(enabled = canSend, onClick = onSend)
            ) {
                Icon(
                    imageVector = AppIcons.Send,
                    contentDescription = "发送",
                    tint = if (canSend) Color.White else colors.textMuted,
                    modifier = Modifier.size(18.dp)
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
    onTest: (apiKey: String, baseUrl: String, model: String, enableThinking: Boolean, reasoningEffort: String) -> Unit,
    onSave: (
        apiKey: String,
        baseUrl: String,
        model: String,
        enableThinking: Boolean,
        reasoningEffort: String,
        agentServerUrl: String
    ) -> Unit
) {
    val colors = FintechTheme.colors
    var apiKey by remember(config) { mutableStateOf(if (config.isFromLocalProperties) "" else config.apiKey) }
    var baseUrl by remember(config) { mutableStateOf(config.normalizedBaseUrl) }
    var modelName by remember(config) { mutableStateOf(config.normalizedModel) }
    var enableThinking by remember(config) { mutableStateOf(config.enableThinking) }
    var reasoningEffort by remember(config) { mutableStateOf(config.normalizedReasoningEffort) }
    var agentServerUrl by remember(config) { mutableStateOf(config.normalizedAgentServerUrl) }
    var showKey by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.bgSurface,
        title = {
            Text(
                text = "DeepSeek / AI 模型配置",
                style = StockNameStyle.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "配置仅保存在本机 Room 数据库中，兼容 DeepSeek 官方 API 及 OpenAI 协议中转接口。",
                    style = NumericStyle.copy(fontSize = 12.sp, lineHeight = 17.sp),
                    color = colors.textSecondary
                )

                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text("API Key") },
                    placeholder = {
                        Text(
                            if (config.isFromLocalProperties) {
                                "已加载 local.properties 默认 Key（可覆盖）"
                            } else {
                                "sk-xxxxxxxxxxxxxxxx"
                            }
                        )
                    },
                    singleLine = true,
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        TextButton(onClick = { showKey = !showKey }) {
                            Text(if (showKey) "隐藏" else "显示", style = CodeTextStyle.copy(fontSize = 11.sp))
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    text = "常用预设模型",
                    style = CodeTextStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AiProviderConfig.PRESET_MODELS.forEach { preset ->
                        val active = modelName.trim() == preset
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .height(30.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (active) colors.bgInteractive else colors.bgCanvas)
                                .border(0.5.dp, if (active) BrandPrimary else colors.hairline, RoundedCornerShape(6.dp))
                                .clickable { modelName = preset }
                                .padding(horizontal = 10.dp)
                        ) {
                            Text(
                                text = preset,
                                style = CodeTextStyle.copy(fontSize = 11.sp),
                                color = if (active) BrandPrimary else colors.textSecondary,
                                maxLines = 1
                            )
                        }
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

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "深度思考等级（盘面分析 + 模拟盘决策/复盘）",
                        style = CodeTextStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                        color = colors.textPrimary
                    )
                    val effortOptions = listOf(
                        "none" to "关闭",
                        "low" to "low",
                        "high" to "high",
                        "max" to "max"
                    )
                    val selectedKey = if (enableThinking) reasoningEffort else "none"
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        effortOptions.forEach { (key, label) ->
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
                                    style = CodeTextStyle.copy(fontSize = 11.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal),
                                    color = if (active) BrandPrimary else colors.textSecondary,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                    Text(
                        text = "默认 deepseek-flash + high；规则解析与连通性测试固定关闭以保持低延迟",
                        style = CodeTextStyle.copy(fontSize = 10.sp),
                        color = colors.textMuted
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
                            "本机 Termux 直接填 http://127.0.0.1:8080，或填局域网 IP",
                            style = CodeTextStyle.copy(fontSize = 10.sp)
                        )
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (testMessage != null) {
                    val textColor = when (testSuccess) {
                        true -> colors.stockDown
                        false -> colors.stockUp
                        null -> colors.textSecondary
                    }
                    Text(
                        text = if (isTesting) "测试中 · $testMessage" else testMessage,
                        style = CodeTextStyle.copy(fontSize = 11.sp),
                        color = textColor
                    )
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    enabled = !isTesting && (apiKey.isNotBlank() || config.isConfigured),
                    onClick = { onTest(apiKey, baseUrl, modelName, enableThinking, reasoningEffort) }
                ) {
                    Text("测试连接", color = BrandPrimary)
                }
                Button(
                    enabled = !isTesting,
                    colors = ButtonDefaults.buttonColors(containerColor = BrandPrimary),
                    shape = RoundedCornerShape(6.dp),
                    onClick = { onSave(apiKey, baseUrl, modelName, enableThinking, reasoningEffort, agentServerUrl) }
                ) {
                    Text("保存")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = colors.textSecondary)
            }
        }
    )
}

@DevicePreviews
@Composable
private fun AnalysisScreenDevicePreview() {
    StockMonitorPreview {
        AnalysisContent(
            state = PreviewFixtures.analysisState,
            windowInfo = rememberAppWindowInfo(),
            onIntent = {}
        )
    }
}

@ThemePreviews
@Composable
private fun AnalysisScreenThemePreview() {
    StockMonitorAdaptiveThemePreview {
        AnalysisContent(
            state = PreviewFixtures.analysisState,
            windowInfo = rememberAppWindowInfo(),
            onIntent = {}
        )
    }
}

@ComponentThemePreviews
@Composable
private fun DeepSeekSettingsDialogPreview() {
    StockMonitorAdaptiveThemePreview {
        DeepSeekSettingsDialog(
            config = PreviewFixtures.analysisState.aiConfig,
            isTesting = false,
            testMessage = "DeepSeek 连接正常 · deepseek-flash (210ms)",
            testSuccess = true,
            onDismiss = {},
            onTest = { _, _, _, _, _ -> },
            onSave = { _, _, _, _, _, _ -> }
        )
    }
}
