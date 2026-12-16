package com.atride.asm.feature.tasks

import androidx.lifecycle.viewModelScope
import com.atride.asm.core.model.MonitorTask
import com.atride.asm.core.model.TaskStatus
import com.atride.asm.core.mvi.BaseViewModel
import com.atride.asm.data.ai.AiAnalysisService
import com.atride.asm.data.ai.RuleParseRequest
import com.atride.asm.data.repository.MonitorTaskRepository
import com.atride.asm.data.repository.WatchlistRepository
import com.atride.asm.feature.tasks.model.TasksUiEffect
import com.atride.asm.feature.tasks.model.TasksUiIntent
import com.atride.asm.feature.tasks.model.TasksUiState
import com.atride.asm.ui.i18n.trRuntime
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import java.util.UUID

class TasksViewModel(
    private val taskRepository: MonitorTaskRepository,
    private val watchlistRepository: WatchlistRepository,
    private val aiService: AiAnalysisService
) : BaseViewModel<TasksUiState, TasksUiIntent, TasksUiEffect>(TasksUiState()) {

    init {
        observeTasks()
    }

    override suspend fun handleIntent(intent: TasksUiIntent) {
        when (intent) {
            is TasksUiIntent.FilterStatus -> {
                setState { copy(filterStatus = intent.status) }
            }
            is TasksUiIntent.ToggleTask -> {
                taskRepository.toggleTaskStatus(intent.taskId)
            }
            is TasksUiIntent.DeleteTask -> {
                taskRepository.deleteTask(intent.taskId)
                sendEffect(TasksUiEffect.ShowToast(trRuntime("任务已删除", "Alert deleted")))
            }
            is TasksUiIntent.SelectTask -> {
                setState { copy(selectedTask = intent.task) }
            }
            is TasksUiIntent.OpenCreateDialog -> {
                setState {
                    copy(
                        isCreatingTask = true,
                        naturalLanguageInput = intent.initialPrompt,
                        draftSymbol = intent.initialSymbol,
                        parsedRule = null
                    )
                }
                if (intent.initialPrompt.isNotBlank()) {
                    parseCurrentPrompt()
                }
            }
            TasksUiIntent.CloseCreateDialog -> resetDraft()
            is TasksUiIntent.UpdatePromptInput -> {
                setState { copy(naturalLanguageInput = intent.input, parsedRule = null) }
            }
            TasksUiIntent.ParseRule -> parseCurrentPrompt()
            TasksUiIntent.ConfirmCreateTask -> confirmCreateTask()
        }
    }

    private suspend fun parseCurrentPrompt() {
        val prompt = currentState.naturalLanguageInput
        if (prompt.isBlank()) return

        setState { copy(isParsing = true) }
        val rule = aiService.parseRule(RuleParseRequest(prompt, currentState.draftSymbol))
        setState { copy(parsedRule = rule, isParsing = false) }
    }

    private suspend fun confirmCreateTask() {
        val state = currentState
        val rule = state.parsedRule ?: return
        if (state.naturalLanguageInput.isBlank() || rule.isEmpty) return

        val stock = watchlistRepository.findStock(rule.symbol)
        val task = MonitorTask(
            id = UUID.randomUUID().toString(),
            stockSymbol = rule.symbol,
            stockName = stock?.name ?: rule.symbol.ifBlank { trRuntime("未指定标的", "Any Symbol") },
            title = state.naturalLanguageInput.take(24),
            naturalPrompt = state.naturalLanguageInput,
            structuredRuleSummary = rule.summary,
            status = TaskStatus.RUNNING,
            checkFrequency = rule.checkTrigger.label,
            lastCheckedTime = trRuntime("刚刚", "Just now"),
            rule = rule
        )

        taskRepository.createTask(task)
        resetDraft()
        sendEffect(TasksUiEffect.ShowToast(trRuntime("监控任务已创建", "Alert created")))
    }

    private fun resetDraft() {
        setState {
            copy(
                isCreatingTask = false,
                naturalLanguageInput = "",
                draftSymbol = "",
                parsedRule = null,
                isParsing = false
            )
        }
    }

    private fun observeTasks() {
        taskRepository.getTasks()
            .onEach { tasks ->
                setState {
                    copy(
                        tasks = tasks,
                        selectedTask = tasks.firstOrNull { it.id == selectedTask?.id } ?: tasks.firstOrNull()
                    )
                }
            }
            .launchIn(viewModelScope)
    }
}
