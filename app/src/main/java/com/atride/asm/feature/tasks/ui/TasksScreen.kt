package com.atride.asm.feature.tasks.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.atride.asm.core.adaptive.AppWindowInfo
import com.atride.asm.core.adaptive.rememberAppWindowInfo
import com.atride.asm.core.model.MonitorRule
import com.atride.asm.core.model.MonitorTask
import com.atride.asm.core.model.TaskStatus
import com.atride.asm.feature.tasks.TasksViewModel
import com.atride.asm.feature.tasks.model.TasksUiEffect
import com.atride.asm.feature.tasks.model.TasksUiIntent
import com.atride.asm.feature.tasks.model.TasksUiState
import com.atride.asm.ui.theme.AiAccent
import com.atride.asm.ui.theme.AiAccentContainer
import com.atride.asm.ui.theme.AppIcons
import com.atride.asm.ui.theme.BrandPrimary
import com.atride.asm.ui.theme.StockGreenDown
import com.atride.asm.ui.theme.WarningAmber
import org.koin.androidx.compose.koinViewModel

@Composable
fun TasksScreen(
    viewModel: TasksViewModel = koinViewModel(),
    initialPrompt: String = "",
    initialSymbol: String = ""
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val windowInfo = rememberAppWindowInfo()

    // 路由参数只消费一次：旋转屏幕或从其它 Tab 切回来时不应重复弹出新建对话框
    var argumentsConsumed by rememberSaveable(initialPrompt, initialSymbol) { mutableStateOf(false) }

    LaunchedEffect(initialPrompt, initialSymbol) {
        val hasContext = initialPrompt.isNotBlank() || initialSymbol.isNotBlank()
        if (hasContext && !argumentsConsumed) {
            argumentsConsumed = true
            viewModel.sendIntent(
                TasksUiIntent.OpenCreateDialog(
                    initialPrompt = initialPrompt,
                    initialSymbol = initialSymbol
                )
            )
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.effect.collect { effect ->
            when (effect) {
                is TasksUiEffect.ShowToast -> Toast.makeText(context, effect.message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        floatingActionButton = {
            if (windowInfo.isCompactWidth) {
                FloatingActionButton(
                    onClick = { viewModel.sendIntent(TasksUiIntent.OpenCreateDialog()) },
                    containerColor = BrandPrimary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ) {
                    Icon(imageVector = AppIcons.Add, contentDescription = "新建监控")
                }
            }
        }
    ) { innerPadding ->
        TasksContent(
            state = state,
            windowInfo = windowInfo,
            modifier = Modifier.padding(innerPadding),
            onIntent = viewModel::sendIntent
        )
    }

    if (state.isCreatingTask) {
        CreateTaskDialog(
            naturalPrompt = state.naturalLanguageInput,
            draftSymbol = state.draftSymbol,
            parsedRule = state.parsedRule,
            isParsing = state.isParsing,
            onPromptChange = { viewModel.sendIntent(TasksUiIntent.UpdatePromptInput(it)) },
            onDismiss = { viewModel.sendIntent(TasksUiIntent.CloseCreateDialog) },
            onParse = { viewModel.sendIntent(TasksUiIntent.ParseRule) },
            onConfirm = { viewModel.sendIntent(TasksUiIntent.ConfirmCreateTask) }
        )
    }
}

@Composable
fun TasksContent(
    state: TasksUiState,
    windowInfo: AppWindowInfo,
    modifier: Modifier = Modifier,
    onIntent: (TasksUiIntent) -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Header
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(text = "监控策略任务", style = MaterialTheme.typography.titleLarge)
                    if (!windowInfo.isCompactWidth) {
                        Button(onClick = { onIntent(TasksUiIntent.OpenCreateDialog()) }) {
                            Icon(imageVector = AppIcons.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("新建监控")
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = state.filterStatus == null,
                        onClick = { onIntent(TasksUiIntent.FilterStatus(null)) },
                        label = { Text("全部") }
                    )
                    TaskStatus.entries.forEach { status ->
                        FilterChip(
                            selected = state.filterStatus == status,
                            onClick = { onIntent(TasksUiIntent.FilterStatus(status)) },
                            label = { Text(status.displayName) }
                        )
                    }
                }
            }
        }

        val filteredTasks = remember(state.tasks, state.filterStatus) {
            state.tasks.filter {
                state.filterStatus == null || it.status == state.filterStatus
            }
        }

        when {
            windowInfo.isCompactWidth -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(filteredTasks, key = { it.id }) { task ->
                        TaskCard(
                            task = task,
                            onToggle = { onIntent(TasksUiIntent.ToggleTask(task.id)) },
                            onDelete = { onIntent(TasksUiIntent.DeleteTask(task.id)) }
                        )
                    }
                }
            }
            else -> {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    LazyColumn(
                        modifier = Modifier
                            .weight(0.55f)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(filteredTasks, key = { it.id }) { task ->
                            TaskCard(
                                task = task,
                                onToggle = { onIntent(TasksUiIntent.ToggleTask(task.id)) },
                                onDelete = { onIntent(TasksUiIntent.DeleteTask(task.id)) },
                                onClick = { onIntent(TasksUiIntent.SelectTask(task)) }
                            )
                        }
                    }

                    // Right side: 选中任务的详情
                    TaskDetailPanel(
                        task = state.selectedTask,
                        modifier = Modifier
                            .weight(0.45f)
                            .fillMaxHeight()
                    )
                }
            }
        }
    }
}

@Composable
fun TaskCard(
    task: MonitorTask,
    onToggle: () -> Unit,
    onDelete: () -> Unit,
    onClick: (() -> Unit)? = null
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(10.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = task.stockName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = task.stockSymbol,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.outline
                    )
                }

                TaskStatusBadge(status = task.status)
            }

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = task.title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold
            )

            Spacer(modifier = Modifier.height(4.dp))

            // Natural language input
            Text(
                text = "描述：“${task.naturalPrompt}”",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.outline
            )

            Spacer(modifier = Modifier.height(6.dp))

            // Structured Rule
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(6.dp))
                    .padding(8.dp)
            ) {
                Text(
                    text = "规则引擎条件: ${task.structuredRuleSummary}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "已触发 ${task.triggerCount} 次 · 最近检查: ${task.lastCheckedTime}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onToggle) {
                        Icon(
                            imageVector = if (task.status == TaskStatus.RUNNING) AppIcons.Pause else AppIcons.PlayArrow,
                            contentDescription = if (task.status == TaskStatus.RUNNING) "暂停" else "启动",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    IconButton(onClick = onDelete) {
                        Icon(
                            imageVector = AppIcons.Delete,
                            contentDescription = "删除",
                            tint = MaterialTheme.colorScheme.outline
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun TaskStatusBadge(status: TaskStatus) {
    val color: Color
    val bgColor: Color
    when (status) {
        TaskStatus.RUNNING -> {
            color = StockGreenDown
            bgColor = Color(0xFFE0F2F1)
        }
        TaskStatus.PAUSED -> {
            color = MaterialTheme.colorScheme.outline
            bgColor = MaterialTheme.colorScheme.surfaceVariant
        }
        TaskStatus.TRIGGERED -> {
            color = WarningAmber
            bgColor = Color(0xFFFFF8E1)
        }
        TaskStatus.ARCHIVED -> {
            color = MaterialTheme.colorScheme.outline
            bgColor = MaterialTheme.colorScheme.surfaceVariant
        }
    }

    Surface(
        color = bgColor,
        shape = RoundedCornerShape(4.dp)
    ) {
        Text(
            text = status.displayName,
            color = color,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
fun CreateTaskDialog(
    naturalPrompt: String,
    draftSymbol: String,
    parsedRule: MonitorRule?,
    isParsing: Boolean,
    onPromptChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onParse: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新建 AI 盯盘监控") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (draftSymbol.isNotBlank()) {
                    Text(
                        text = "监控标的：$draftSymbol",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                }
                Text(
                    text = "用一句话描述关注目标，AI 会把它解析成可执行的确定性条件；确认前你可以看到解析结果。",
                    style = MaterialTheme.typography.bodyMedium
                )
                OutlinedTextField(
                    value = naturalPrompt,
                    onValueChange = onPromptChange,
                    placeholder = { Text("例如：当放量突破近20日高点时提醒我") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3
                )
                OutlinedButton(
                    onClick = onParse,
                    enabled = naturalPrompt.isNotBlank() && !isParsing
                ) {
                    Text(if (isParsing) "解析中…" else "解析条件")
                }
                parsedRule?.let { rule ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(AiAccentContainer, RoundedCornerShape(6.dp))
                            .padding(8.dp)
                    ) {
                        Text(
                            text = if (rule.isEmpty) {
                                "未能从这句话中识别出可执行条件，请补充具体指标或阈值。"
                            } else {
                                "解析结果：${rule.summary}\n检查时机：${rule.checkTrigger.label}"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = AiAccent,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = parsedRule != null && !parsedRule.isEmpty && !isParsing
            ) {
                Text("确认启用")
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
fun TaskDetailPanel(
    task: MonitorTask?,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(12.dp)
    ) {
        if (task == null) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "选择左侧任务查看详情",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.outline
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${task.stockName} ${task.stockSymbol}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    TaskStatusBadge(status = task.status)
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text(text = task.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)

                HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

                DetailRow("自然语言描述", "“${task.naturalPrompt}”")
                DetailRow("结构化条件", task.structuredRuleSummary, valueColor = MaterialTheme.colorScheme.primary)
                DetailRow("检查时机", task.checkFrequency)
                DetailRow("已触发", "${task.triggerCount} 次")
                DetailRow("最近检查", task.lastCheckedTime.ifBlank { "—" })
                DetailRow("最近触发", task.lastTriggeredTime ?: "—")
            }
        }
    }
}

@Composable
private fun DetailRow(
    label: String,
    value: String,
    valueColor: Color = MaterialTheme.colorScheme.onSurface
) {
    Column(modifier = Modifier.padding(bottom = 10.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = valueColor
        )
    }
}
