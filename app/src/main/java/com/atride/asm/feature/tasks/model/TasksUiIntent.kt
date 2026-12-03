package com.atride.asm.feature.tasks.model

import com.atride.asm.core.model.MonitorTask
import com.atride.asm.core.model.TaskStatus
import com.atride.asm.core.mvi.UiIntent

sealed interface TasksUiIntent : UiIntent {
    data class FilterStatus(val status: TaskStatus?) : TasksUiIntent
    data class ToggleTask(val taskId: String) : TasksUiIntent
    data class DeleteTask(val taskId: String) : TasksUiIntent
    data class SelectTask(val task: MonitorTask) : TasksUiIntent
    data class OpenCreateDialog(
        val initialPrompt: String = "",
        val initialSymbol: String = ""
    ) : TasksUiIntent
    data object CloseCreateDialog : TasksUiIntent
    data class UpdatePromptInput(val input: String) : TasksUiIntent
    data object ParseRule : TasksUiIntent
    data object ConfirmCreateTask : TasksUiIntent
}
