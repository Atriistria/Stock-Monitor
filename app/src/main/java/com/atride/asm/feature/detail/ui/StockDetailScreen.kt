package com.atride.asm.feature.detail.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.atride.asm.core.model.AgentRunSummary
import com.atride.asm.core.model.DecisionValidationStatus
import com.atride.asm.core.model.Stock
import com.atride.asm.core.model.StockDecision
import com.atride.asm.feature.detail.StockDetailViewModel
import com.atride.asm.feature.detail.model.ChartPeriod
import com.atride.asm.feature.detail.model.StockDetailUiEffect
import com.atride.asm.feature.detail.model.StockDetailUiIntent
import com.atride.asm.feature.detail.model.StockDetailUiState
import com.atride.asm.ui.chart.IntradayChart
import com.atride.asm.ui.chart.KlineChart
import com.atride.asm.ui.component.AgentExecutionTraceSection
import com.atride.asm.ui.component.DataStatusPill
import com.atride.asm.ui.component.DecisionActionPill
import com.atride.asm.ui.component.DecisionFullAnalysisDialog
import com.atride.asm.ui.component.DecisionHistoryDialog
import com.atride.asm.ui.theme.AiAccent
import com.atride.asm.ui.theme.AiAccentContainer
import com.atride.asm.ui.theme.AppIcons
import com.atride.asm.ui.theme.BrandPrimary
import com.atride.asm.ui.theme.PriceDisplayStyle
import com.atride.asm.ui.theme.StockGreenDown
import com.atride.asm.ui.theme.StockRedUp
import com.atride.asm.ui.theme.WarningAmber
import org.koin.androidx.compose.koinViewModel

@Composable
fun StockDetailScreen(
    symbol: String,
    onBack: () -> Unit,
    onAskAi: (String) -> Unit,
    onCreateTask: (String) -> Unit,
    viewModel: StockDetailViewModel = koinViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LaunchedEffect(symbol) {
        viewModel.sendIntent(StockDetailUiIntent.Load(symbol))
    }

    LaunchedEffect(viewModel) {
        viewModel.effect.collect { effect ->
            when (effect) {
                is StockDetailUiEffect.NavigateToCreateTask -> onCreateTask(effect.symbol)
                is StockDetailUiEffect.NavigateToAnalysis -> onAskAi(effect.symbol)
                is StockDetailUiEffect.ShowToast ->
                    Toast.makeText(context, effect.message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    StockDetailContent(
        state = state,
        onBack = onBack,
        onIntent = viewModel::sendIntent
    )

    state.inspectingDecision?.let { dec ->
        DecisionFullAnalysisDialog(
            decision = dec,
            agentRun = state.activeAgentRun,
            onDismiss = { viewModel.sendIntent(StockDetailUiIntent.CloseFullAnalysis) }
        )
    }

    if (state.isHistoryDialogVisible) {
        DecisionHistoryDialog(
            symbol = state.symbol,
            stockName = state.stock?.name ?: state.symbol,
            decisions = state.decisionHistory,
            onSelectDecision = { viewModel.sendIntent(StockDetailUiIntent.OpenFullAnalysis(it)) },
            onDismiss = { viewModel.sendIntent(StockDetailUiIntent.CloseHistoryDialog) }
        )
    }

    if (state.isRerunDialogVisible) {
        ManualRerunReasonDialog(
            onDismiss = { viewModel.sendIntent(StockDetailUiIntent.CloseRerunDialog) },
            onConfirm = { reason -> viewModel.sendIntent(StockDetailUiIntent.ConfirmManualRerun(reason)) }
        )
    }
}

@Composable
fun StockDetailContent(
    state: StockDetailUiState,
    onBack: () -> Unit,
    onIntent: (StockDetailUiIntent) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        DetailTopBar(state = state, onBack = onBack, onIntent = onIntent)

        when {
            state.isLoading -> LoadingState()
            state.stock != null -> StockDetailBody(
                state = state,
                stock = state.stock,
                onIntent = onIntent
            )
            else -> ErrorState(
                message = state.error ?: "未获取到行情数据",
                onRetry = { onIntent(StockDetailUiIntent.Retry) }
            )
        }
    }
}

@Composable
private fun DetailTopBar(
    state: StockDetailUiState,
    onBack: () -> Unit,
    onIntent: (StockDetailUiIntent) -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(imageVector = AppIcons.ArrowBack, contentDescription = "返回")
                }
                Column {
                    Text(
                        text = state.stock?.name ?: state.symbol,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = buildString {
                            append(state.symbol)
                            state.stock?.let { append(" · ${it.market.displayName}") }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                }
            }

            IconButton(onClick = { onIntent(StockDetailUiIntent.ToggleWatch) }) {
                Icon(
                    imageVector = if (state.isWatched) AppIcons.Star else AppIcons.StarBorder,
                    contentDescription = if (state.isWatched) "移出自选" else "加入自选",
                    tint = if (state.isWatched) BrandPrimary else MaterialTheme.colorScheme.outline
                )
            }
        }
    }
}

@Composable
private fun LoadingState() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

@Composable
private fun ErrorState(message: String, onRetry: () -> Unit) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.outline
            )
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedButton(onClick = onRetry) { Text("重试") }
        }
    }
}

@Composable
private fun StockDetailBody(
    state: StockDetailUiState,
    stock: Stock,
    onIntent: (StockDetailUiIntent) -> Unit
) {
    val trendColor = stock.trendColor()
    val isRedUp = stock.market.isRedUp()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
            .navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Price Banner
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            Column {
                Text(
                    text = String.format("%.2f", stock.currentPrice),
                    style = PriceDisplayStyle,
                    fontSize = 32.sp,
                    color = trendColor
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = String.format("%+.2f", stock.changeAmount),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = trendColor
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = String.format("%+.2f%%", stock.changeRate),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = trendColor
                    )
                }
            }
            Text(
                text = "行情时间: ${stock.dataTime.ifBlank { "—" }}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline
            )
        }

        // Period Selector
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ChartPeriod.entries.forEach { period ->
                FilterChip(
                    selected = state.selectedPeriod == period,
                    onClick = { onIntent(StockDetailUiIntent.SelectPeriod(period)) },
                    label = { Text(period.label) }
                )
            }
        }

        // 真实行情图表卡片（纯 Compose Canvas 绘制）
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .height(280.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(10.dp),
                contentAlignment = Alignment.Center
            ) {
                when {
                    state.isChartLoading -> CircularProgressIndicator(modifier = Modifier.size(28.dp))
                    state.chartError != null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "图表加载失败：${state.chartError}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.outline
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        TextButton(onClick = { onIntent(StockDetailUiIntent.RetryChart) }) {
                            Text("点击重试")
                        }
                    }
                    state.selectedPeriod == ChartPeriod.TIMELINE || state.selectedPeriod == ChartPeriod.FIVE_DAY -> {
                        val series = state.trendSeries
                        if (series != null) {
                            IntradayChart(
                                series = series,
                                isFiveDay = state.selectedPeriod == ChartPeriod.FIVE_DAY,
                                isRedUp = isRedUp,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Text("暂无分时数据", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.outline)
                        }
                    }
                    else -> {
                        KlineChart(
                            candles = state.candles,
                            isRedUp = isRedUp,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }

        // 真实盘口关键行情指标
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(12.dp)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "关键行情指标",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    MetricItem("今开", fmtOpt(stock.openPrice), modifier = Modifier.weight(1f))
                    MetricItem("最高", fmtOpt(stock.highPrice), stock.priceColorVsPreClose(stock.highPrice), modifier = Modifier.weight(1f))
                    MetricItem("最低", fmtOpt(stock.lowPrice), stock.priceColorVsPreClose(stock.lowPrice), modifier = Modifier.weight(1f))
                    MetricItem("昨收", fmtOpt(stock.preClose), modifier = Modifier.weight(1f))
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    MetricItem("成交额", String.format("%.2f亿", stock.turnover), modifier = Modifier.weight(1f))
                    MetricItem("换手率", fmtPct(stock.turnoverRate), modifier = Modifier.weight(1f))
                    MetricItem("振幅", fmtPct(stock.amplitude), modifier = Modifier.weight(1f))
                    MetricItem("量比", fmtOpt(stock.volumeRatio), modifier = Modifier.weight(1f))
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    MetricItem("成交量", formatVolume(stock.volume), modifier = Modifier.weight(1f))
                    MetricItem("市盈率(动)", fmtOpt(stock.peRatio), modifier = Modifier.weight(1f))
                    MetricItem("数据时间", stock.dataTime.ifBlank { "—" }, modifier = Modifier.weight(2f))
                }
            }
        }

        // AI Insight
        // 结构化 AI 日线投资决策面板（接入 Koog Agent Server 异步执行 + 工具轨迹展示）
        AiDecisionPanelCard(
            stock = stock,
            decision = state.latestDecision,
            activeRun = state.activeAgentRun,
            agentError = state.agentError,
            historyCount = state.decisionHistory.size,
            isGenerating = state.isGeneratingDecision,
            onGenerate = { onIntent(StockDetailUiIntent.GenerateDailyDecision) },
            onManualRerun = { onIntent(StockDetailUiIntent.OpenRerunDialog) },
            onViewFull = { dec -> onIntent(StockDetailUiIntent.OpenFullAnalysis(dec)) },
            onViewHistory = { onIntent(StockDetailUiIntent.OpenHistoryDialog) }
        )

        // Actions (no real brokerage operations by design)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedButton(
                onClick = { onIntent(StockDetailUiIntent.CreateTask) },
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = AppIcons.AddAlert,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("创建监控")
            }

            Button(
                onClick = { onIntent(StockDetailUiIntent.AskAi) },
                colors = ButtonDefaults.buttonColors(containerColor = AiAccent),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = AppIcons.AutoAwesome,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("问 AI 异动")
            }
        }
    }
}

@Composable
private fun AiDecisionPanelCard(
    stock: Stock,
    decision: StockDecision?,
    activeRun: AgentRunSummary?,
    agentError: String?,
    historyCount: Int,
    isGenerating: Boolean,
    onGenerate: () -> Unit,
    onManualRerun: () -> Unit,
    onViewFull: (StockDecision) -> Unit,
    onViewHistory: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = AppIcons.AutoAwesome,
                            contentDescription = null,
                            tint = AiAccent,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "AI 日线投资决策 (Agent)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = "范围：TECHNICAL_ONLY（仅技术面，不含财报/公告/新闻）",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                }
                if (decision != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        DecisionActionPill(decision.action)
                        DataStatusPill(decision.dataStatus)
                    }
                }
            }

            if (!agentError.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFFFFEBEE), RoundedCornerShape(6.dp))
                        .padding(8.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = AppIcons.Info,
                        contentDescription = null,
                        tint = Color(0xFFC62828),
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = agentError,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFB71C1C)
                    )
                }
            }

            if (isGenerating) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(AiAccentContainer.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = AiAccent
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = activeRun?.let {
                            "服务端 Koog Agent ${it.status.uiLabel}（已执行 ${it.toolTraces.size} 次工具调用）..."
                        } ?: "正在向 Agent Server 提交异步研究任务...",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                activeRun?.let { run ->
                    AgentExecutionTraceSection(run = run)
                }
            } else if (decision == null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(AiAccentContainer.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
                        .padding(12.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "点击下方按钮将向独立 Koog Agent Server 提交 ${stock.name}（${stock.symbol}）异步研究任务：Agent 将自主选择调用 6 个只读工具，经过本地确定性校验后落库服务端 SQLite。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = onGenerate,
                            colors = ButtonDefaults.buttonColors(containerColor = BrandPrimary)
                        ) {
                            Text("启动 Agent 日线研究")
                        }
                    }
                }
                activeRun?.let { run ->
                    AgentExecutionTraceSection(run = run)
                }
            } else {
                // Summary & meta
                Text(
                    text = decision.summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "参考价（未复权收盘） ${if (decision.referencePrice > 0.0) String.format("%.2f", decision.referencePrice) else "—"}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "周期 ${decision.horizonMinDays}～${decision.horizonMaxDays} 交易日",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "判断等级：${decision.confidenceLabel.uiLabel}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "充分度：${decision.dataSufficiency.uiLabel}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = "数据截止：${decision.dataAsOf}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline
                        )
                    }
                }

                if (decision.validationStatus != DecisionValidationStatus.VALID) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFFFFF8E1), RoundedCornerShape(6.dp))
                            .padding(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = AppIcons.Info,
                            contentDescription = null,
                            tint = WarningAmber,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "状态：${decision.validationStatus.uiLabel}（${decision.errorMessage ?: "未通过校验，不会进入模拟交易"}）",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF795548)
                        )
                    }
                }

                // Supporting evidence
                if (decision.supportingEvidence.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = "支持证据",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = AiAccent
                        )
                        decision.supportingEvidence.take(5).forEach { item ->
                            Text(
                                text = "• $item",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                // Contradicting evidence / risks
                if (decision.contradictingEvidence.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = "反向证据与风险",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = WarningAmber
                        )
                        decision.contradictingEvidence.take(5).forEach { item ->
                            Text(
                                text = "• $item",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF795548)
                            )
                        }
                    }
                }

                // Entry & invalidation conditions
                if (decision.entryPlan.conditions.isNotEmpty() || decision.invalidationConditions.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        if (decision.entryPlan.conditions.isNotEmpty()) {
                            Text(
                                text = "入场条件（${decision.entryPlan.type.uiLabel}）：${decision.entryPlan.conditions.joinToString("；")}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (decision.invalidationConditions.isNotEmpty()) {
                            Text(
                                text = "失效条件：${decision.invalidationConditions.joinToString("；")}",
                                style = MaterialTheme.typography.labelSmall,
                                color = StockRedUp
                            )
                        }
                    }
                }

                // Missing data & version traceability
                val unavailableText = decision.unavailableSources.joinToString(", ")
                if (unavailableText.isNotBlank() || decision.missingData.isNotEmpty()) {
                    Text(
                        text = "未纳入数据源（${decision.analysisScope}）：${unavailableText.ifBlank { decision.missingData.joinToString("、") }}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                }

                // 真实 Agent 工具调用轨迹区
                if (activeRun != null) {
                    AgentExecutionTraceSection(run = activeRun)
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                Text(
                    text = "模型 ${decision.modelId} · ${decision.promptVersion} · 生成 ${decision.generatedAt}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )

                // Structured navigation actions (NOT a chat window)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { onViewFull(decision) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("完整分析", style = MaterialTheme.typography.labelMedium)
                    }
                    OutlinedButton(
                        onClick = onViewHistory,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("历史 ($historyCount)", style = MaterialTheme.typography.labelMedium)
                    }
                    TextButton(onClick = onManualRerun) {
                        Text("重跑", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun ManualRerunReasonDialog(
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var reason by remember { mutableStateOf("手动重新评估收盘信号") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "手动重跑日线决策",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "手动重跑会生成一条新版本记录，不会覆盖历史决策，并将记录此次重跑原因。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    label = { Text("重跑原因") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(reason) }) {
                Text("确认重跑")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

@Composable
private fun MetricItem(
    label: String,
    value: String,
    color: Color = MaterialTheme.colorScheme.onSurface,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = color
        )
    }
}

private fun fmtOpt(v: Double): String = if (v.isNaN()) "—" else String.format("%.2f", v)
private fun fmtPct(v: Double): String = if (v.isNaN()) "—" else String.format("%.2f%%", v)

private fun formatVolume(vol: Long): String = when {
    vol <= 0L -> "—"
    vol >= 100_000_000L -> String.format("%.2f亿", vol / 100_000_000.0)
    vol >= 10_000L -> String.format("%.1f万", vol / 10_000.0)
    else -> vol.toString()
}

private fun Stock.trendColor(): Color = when {
    market.isRedUp() -> if (changeRate >= 0) StockRedUp else StockGreenDown
    else -> if (changeRate >= 0) StockGreenDown else StockRedUp
}

@Composable
private fun Stock.priceColorVsPreClose(price: Double): Color {
    if (price.isNaN() || preClose.isNaN()) return MaterialTheme.colorScheme.onSurface
    val isUp = price >= preClose
    return when {
        market.isRedUp() -> if (isUp) StockRedUp else StockGreenDown
        else -> if (isUp) StockGreenDown else StockRedUp
    }
}
