package com.atride.asm.feature.tasks.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.atride.asm.R
import com.atride.asm.core.adaptive.AppWindowInfo
import com.atride.asm.core.adaptive.rememberAppWindowInfo
import com.atride.asm.core.model.MonitorRule
import com.atride.asm.core.model.MonitorTask
import com.atride.asm.core.model.TaskStatus
import com.atride.asm.feature.tasks.TasksViewModel
import com.atride.asm.feature.tasks.model.TasksUiEffect
import com.atride.asm.feature.tasks.model.TasksUiIntent
import com.atride.asm.feature.tasks.model.TasksUiState
import com.atride.asm.ui.ComponentThemePreviews
import com.atride.asm.ui.DevicePreviews
import com.atride.asm.ui.PreviewFixtures
import com.atride.asm.ui.StockMonitorAdaptiveThemePreview
import com.atride.asm.ui.StockMonitorPreview
import com.atride.asm.ui.ThemePreviews
import com.atride.asm.ui.component.FintechHairline
import com.atride.asm.ui.component.MarketBoardTag
import com.atride.asm.ui.component.fintechRowClickable
import com.atride.asm.ui.i18n.localizedLabel
import com.atride.asm.ui.i18n.tr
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
fun TasksScreen(
    viewModel: TasksViewModel = koinViewModel(),
    initialPrompt: String = "",
    initialSymbol: String = "",
    onBack: (() -> Unit)? = null
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val windowInfo = rememberAppWindowInfo()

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

    TasksContent(
        state = state,
        windowInfo = windowInfo,
        onBack = onBack,
        onIntent = viewModel::sendIntent
    )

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
    onBack: (() -> Unit)? = null,
    onIntent: (TasksUiIntent) -> Unit
) {
    val colors = FintechTheme.colors
    val tasksListState = rememberLazyListState()
    val filteredTasks = remember(state.tasks, state.filterStatus) {
        state.tasks.filter {
            state.filterStatus == null || it.status == state.filterStatus
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bgCanvas)
            .navigationBarsPadding()
    ) {
        // 扁平顶栏 + 极细下划线筛选条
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
                    .padding(start = if (onBack != null) 6.dp else 16.dp, end = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    if (onBack != null) {
                        IconButton(onClick = onBack, modifier = Modifier.size(38.dp)) {
                            Icon(
                                imageVector = AppIcons.ArrowBack,
                                contentDescription = stringResource(R.string.common_back),
                                tint = colors.textPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Text(
                        text = stringResource(R.string.tasks_title),
                        style = ScreenTitleStyle,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "(${filteredTasks.size})",
                        style = CodeTextStyle.copy(fontSize = 12.sp),
                        color = colors.textMuted,
                        maxLines = 1
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(BrandPrimary)
                        .clickable { onIntent(TasksUiIntent.OpenCreateDialog()) }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Icon(
                        imageVector = AppIcons.Add,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = stringResource(R.string.tasks_new_task),
                        style = BadgeTextStyle.copy(fontSize = 11.sp),
                        color = Color.White,
                        maxLines = 1
                    )
                }
            }

            TaskStatusFilterTabs(
                selected = state.filterStatus,
                onSelect = { onIntent(TasksUiIntent.FilterStatus(it)) }
            )
            FintechHairline()
        }

        if (filteredTasks.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = tr("暂无匹配条件的盯盘规则", "No alert rules match the current filter"),
                        style = CodeTextStyle,
                        color = colors.textMuted
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(colors.bgSurface)
                            .border(0.5.dp, colors.hairline, RoundedCornerShape(6.dp))
                            .clickable { onIntent(TasksUiIntent.OpenCreateDialog()) }
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = tr("用自然语言新建一条监控", "Create an Alert with Natural Language"),
                            style = CodeTextStyle.copy(fontWeight = FontWeight.Medium),
                            color = colors.textPrimary
                        )
                    }
                }
            }
        } else if (windowInfo.isCompactWidth) {
            LazyColumn(
                state = tasksListState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                itemsIndexed(filteredTasks, key = { _, it -> it.id }) { idx, task ->
                    TaskFlatRow(
                        task = task,
                        isSelected = false,
                        onToggle = { onIntent(TasksUiIntent.ToggleTask(task.id)) },
                        onDelete = { onIntent(TasksUiIntent.DeleteTask(task.id)) }
                    )
                    if (idx < filteredTasks.lastIndex) {
                        FintechHairline(modifier = Modifier.padding(horizontal = 16.dp))
                    }
                }
            }
        } else {
            Row(modifier = Modifier.fillMaxSize()) {
                LazyColumn(
                    state = tasksListState,
                    modifier = Modifier
                        .weight(0.55f)
                        .fillMaxHeight(),
                    contentPadding = PaddingValues(bottom = 16.dp)
                ) {
                    itemsIndexed(filteredTasks, key = { _, it -> it.id }) { idx, task ->
                        TaskFlatRow(
                            task = task,
                            isSelected = state.selectedTask?.id == task.id,
                            onToggle = { onIntent(TasksUiIntent.ToggleTask(task.id)) },
                            onDelete = { onIntent(TasksUiIntent.DeleteTask(task.id)) },
                            onClick = { onIntent(TasksUiIntent.SelectTask(task)) }
                        )
                        if (idx < filteredTasks.lastIndex) {
                            FintechHairline(modifier = Modifier.padding(horizontal = 16.dp))
                        }
                    }
                }

                VerticalDivider(thickness = 0.5.dp, color = colors.hairline)

                TaskDetailPane(
                    task = state.selectedTask,
                    modifier = Modifier
                        .weight(0.45f)
                        .fillMaxHeight()
                )
            }
        }
    }
}

@Composable
private fun TaskStatusFilterTabs(
    selected: TaskStatus?,
    onSelect: (TaskStatus?) -> Unit
) {
    val colors = FintechTheme.colors
    val items = remember { listOf<TaskStatus?>(null) + TaskStatus.entries }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(36.dp)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        items.forEach { status ->
            val active = selected == status
            val interactionSource = remember { MutableInteractionSource() }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxHeight()
                    .clickable(
                        interactionSource = interactionSource,
                        indication = null
                    ) { onSelect(status) }
            ) {
                Spacer(modifier = Modifier.height(2.dp))
                val label = when (status) {
                    null -> stringResource(R.string.tasks_filter_all)
                    TaskStatus.RUNNING -> stringResource(R.string.tasks_filter_running)
                    TaskStatus.PAUSED -> stringResource(R.string.tasks_filter_paused)
                    TaskStatus.TRIGGERED -> stringResource(R.string.tasks_filter_triggered)
                    else -> status.displayName
                }
                Text(
                    text = label,
                    style = NumericStyle.copy(
                        fontSize = 13.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                    ),
                    color = if (active) colors.textPrimary else colors.textSecondary,
                    maxLines = 1
                )
                Box(
                    modifier = Modifier
                        .width(16.dp)
                        .height(2.dp)
                        .clip(RoundedCornerShape(1.dp))
                        .background(if (active) colors.textPrimary else Color.Transparent)
                )
            }
        }
    }
}

@Composable
private fun TaskFlatRow(
    task: MonitorTask,
    isSelected: Boolean,
    onToggle: () -> Unit,
    onDelete: () -> Unit,
    onClick: (() -> Unit)? = null
) {
    val colors = FintechTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (isSelected) colors.bgInteractive else Color.Transparent)
            .then(if (onClick != null) Modifier.fintechRowClickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                if (task.stockSymbol.isNotBlank()) {
                    MarketBoardTag(symbol = task.stockSymbol)
                }
                Text(
                    text = task.stockName,
                    style = StockNameStyle,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = task.stockSymbol,
                    style = CodeTextStyle,
                    color = colors.textMuted
                )
            }
            TaskStatusBadge(status = task.status)
        }

        Text(
            text = task.title,
            style = NumericStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
            color = colors.textPrimary
        )

        Text(
            text = "“${task.naturalPrompt}”",
            style = NumericStyle.copy(fontSize = 12.sp, lineHeight = 17.sp),
            color = colors.textSecondary
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .background(colors.bgSurface)
                .border(0.5.dp, colors.hairline, RoundedCornerShape(6.dp))
                .padding(horizontal = 10.dp, vertical = 7.dp)
        ) {
            Text(
                text = tr("规则引擎：${task.structuredRuleSummary}", "Rule Engine: ${task.structuredRuleSummary}"),
                style = CodeTextStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
                color = BrandPrimary
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = tr(
                    "已触发 ${task.triggerCount} 次 · 检查 ${task.lastCheckedTime.ifBlank { "—" }}",
                    "Triggered ${task.triggerCount}x · Checked ${task.lastCheckedTime.ifBlank { "—" }}"
                ),
                style = CodeTextStyle.copy(fontSize = 11.sp),
                color = colors.textMuted
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onToggle, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = if (task.status == TaskStatus.RUNNING) AppIcons.Pause else AppIcons.PlayArrow,
                        contentDescription = if (task.status == TaskStatus.RUNNING) tr("暂停", "Pause") else tr("启动", "Resume"),
                        tint = BrandPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = AppIcons.Delete,
                        contentDescription = tr("删除", "Delete"),
                        tint = colors.textMuted,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun TaskStatusBadge(status: TaskStatus) {
    val colors = FintechTheme.colors
    val (fg, bg) = when (status) {
        TaskStatus.RUNNING -> colors.statusOk to colors.statusOk.copy(alpha = 0.14f)
        TaskStatus.PAUSED -> colors.textSecondary to colors.stockFlatPillBg
        TaskStatus.TRIGGERED -> WarningAmber to Color(0x22F5A623)
        TaskStatus.ARCHIVED -> colors.textMuted to colors.stockFlatPillBg
    }

    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(bg)
            .padding(horizontal = 6.dp, vertical = 2.5.dp)
    ) {
        Text(
            text = status.localizedLabel(),
            color = fg,
            style = BadgeTextStyle.copy(fontSize = 10.sp)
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
    val colors = FintechTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.bgSurface,
        modifier = Modifier.widthIn(max = 560.dp),
        title = {
            Text(
                text = tr("新建 AI 盯盘监控", "New Natural-Language Alert"),
                style = StockNameStyle.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                if (draftSymbol.isNotBlank()) {
                    Text(
                        text = tr("监控标的：$draftSymbol", "Symbol: $draftSymbol"),
                        style = CodeTextStyle.copy(fontSize = 11.sp),
                        color = BrandPrimary
                    )
                }
                Text(
                    text = tr(
                        "用一句话描述关注目标，AI 将解析为确定性规则条件；确认启用前可预览解析结果。",
                        "Describe your trigger in plain language. AI parses it into deterministic rule conditions for preview."
                    ),
                    style = NumericStyle.copy(fontSize = 12.sp, lineHeight = 18.sp),
                    color = colors.textSecondary
                )
                OutlinedTextField(
                    value = naturalPrompt,
                    onValueChange = onPromptChange,
                    placeholder = {
                        Text(tr("例如：当放量突破近20日高点时提醒我", "e.g. Alert me when volume ratio > 2 and price breaks 20-day high"))
                    },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3
                )
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(colors.bgInteractive)
                        .border(0.5.dp, colors.hairline, RoundedCornerShape(6.dp))
                        .clickable(enabled = naturalPrompt.isNotBlank() && !isParsing, onClick = onParse)
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = if (isParsing) tr("解析中…", "Parsing…") else tr("解析规则条件", "Parse Rule"),
                        style = NumericStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                        color = if (naturalPrompt.isNotBlank() && !isParsing) colors.textPrimary else colors.textMuted
                    )
                }
                parsedRule?.let { rule ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(AiAccentContainer)
                            .border(0.5.dp, AiAccent.copy(alpha = 0.4f), RoundedCornerShape(6.dp))
                            .padding(10.dp)
                    ) {
                        Text(
                            text = if (rule.isEmpty) {
                                tr("未能识别出可执行条件，请补充具体指标或阈值。", "No executable conditions parsed. Please specify an indicator or threshold.")
                            } else {
                                tr(
                                    "解析结果：${rule.summary}\n检查时机：${rule.checkTrigger.localizedLabel()}",
                                    "Parsed: ${rule.summary}\nTrigger: ${rule.checkTrigger.localizedLabel()}"
                                )
                            },
                            style = NumericStyle.copy(fontSize = 11.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
                            color = AiAccent
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = parsedRule != null && !parsedRule.isEmpty && !isParsing,
                colors = ButtonDefaults.buttonColors(containerColor = BrandPrimary),
                shape = RoundedCornerShape(6.dp)
            ) {
                Text(tr("确认启用", "Enable"))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(tr("取消", "Cancel"), color = colors.textSecondary)
            }
        }
    )
}

@Composable
private fun TaskDetailPane(
    task: MonitorTask?,
    modifier: Modifier = Modifier
) {
    val colors = FintechTheme.colors
    if (task == null) {
        Box(
            modifier = modifier.background(colors.bgCanvas),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = tr("选择左侧任务查看规则详情", "Select a rule on the left to view details"),
                style = CodeTextStyle,
                color = colors.textMuted
            )
        }
    } else {
        Column(
            modifier = modifier
                .background(colors.bgCanvas)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${task.stockName} ${task.stockSymbol}",
                    style = StockNameStyle.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary
                )
                TaskStatusBadge(status = task.status)
            }
            Text(
                text = task.title,
                style = NumericStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                color = colors.textPrimary
            )
            FintechHairline()
            TaskDetailLine(tr("自然语言描述", "Prompt"), "“${task.naturalPrompt}”")
            TaskDetailLine(tr("结构化条件", "Rule Conditions"), task.structuredRuleSummary, BrandPrimary)
            TaskDetailLine(tr("检查时机", "Check Frequency"), task.checkFrequency)
            TaskDetailLine(tr("已触发", "Triggered"), tr("${task.triggerCount} 次", "${task.triggerCount}x"))
            TaskDetailLine(tr("最近检查", "Last Checked"), task.lastCheckedTime.ifBlank { "—" })
            TaskDetailLine(tr("最近触发", "Last Triggered"), task.lastTriggeredTime ?: "—")
        }
    }
}

@Composable
private fun TaskDetailLine(
    label: String,
    value: String,
    valueColor: Color = FintechTheme.colors.textPrimary
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = CodeTextStyle.copy(fontSize = 11.sp),
            color = FintechTheme.colors.textMuted
        )
        Text(
            text = value,
            style = NumericStyle.copy(fontSize = 13.sp, lineHeight = 19.sp),
            color = valueColor
        )
    }
}

@DevicePreviews
@Composable
private fun TasksScreenDevicePreview() {
    StockMonitorPreview {
        TasksContent(
            state = PreviewFixtures.tasksState,
            windowInfo = rememberAppWindowInfo(),
            onIntent = {}
        )
    }
}

@ThemePreviews
@Composable
private fun TasksScreenThemePreview() {
    StockMonitorAdaptiveThemePreview {
        TasksContent(
            state = PreviewFixtures.tasksState,
            windowInfo = rememberAppWindowInfo(),
            onIntent = {}
        )
    }
}

@ComponentThemePreviews
@Composable
private fun CreateTaskDialogPreview() {
    StockMonitorAdaptiveThemePreview {
        CreateTaskDialog(
            naturalPrompt = "宁德时代站上215元且量比大于1.5时提醒我",
            draftSymbol = "300750",
            parsedRule = PreviewFixtures.sampleRule,
            isParsing = false,
            onPromptChange = {},
            onDismiss = {},
            onParse = {},
            onConfirm = {}
        )
    }
}
