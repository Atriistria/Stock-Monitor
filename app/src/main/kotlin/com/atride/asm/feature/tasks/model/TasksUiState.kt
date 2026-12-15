package com.atride.asm.feature.tasks.model

import androidx.compose.runtime.Immutable
import com.atride.asm.core.model.MonitorRule
import com.atride.asm.core.model.MonitorTask
import com.atride.asm.core.model.TaskStatus
import com.atride.asm.core.mvi.UiState

@Immutable
data class TasksUiState(
    val tasks: List<MonitorTask> = emptyList(),
    val filterStatus: TaskStatus? = null,
    val isCreatingTask: Boolean = false,
    val naturalLanguageInput: String = "",
    val draftSymbol: String = "",
    val parsedRule: MonitorRule? = null,
    val isParsing: Boolean = false,
    val selectedTask: MonitorTask? = null,
    val isLoading: Boolean = false
) : UiState
