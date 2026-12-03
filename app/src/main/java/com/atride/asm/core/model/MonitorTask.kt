package com.atride.asm.core.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

@Serializable
enum class TaskStatus(val displayName: String) {
    RUNNING("运行中"),
    PAUSED("已暂停"),
    TRIGGERED("已触发"),
    ARCHIVED("已归档")
}

@Immutable
@Serializable
data class MonitorTask(
    val id: String,
    val stockSymbol: String,
    val stockName: String,
    val title: String,
    val naturalPrompt: String,
    val structuredRuleSummary: String,
    val status: TaskStatus = TaskStatus.RUNNING,
    val checkFrequency: String = "实时行情推送时检测",
    val triggerCount: Int = 0,
    val lastCheckedTime: String = "",
    val lastTriggeredTime: String? = null,
    val rule: MonitorRule? = null
)
