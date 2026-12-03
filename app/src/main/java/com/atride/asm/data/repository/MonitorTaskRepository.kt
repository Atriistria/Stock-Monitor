package com.atride.asm.data.repository

import com.atride.asm.core.model.MonitorRule
import com.atride.asm.core.model.MonitorTask
import com.atride.asm.core.model.RuleComparison
import com.atride.asm.core.model.RuleCondition
import com.atride.asm.core.model.RuleIndicator
import com.atride.asm.core.model.RuleLogic
import com.atride.asm.core.model.TaskStatus
import com.atride.asm.data.local.db.AppMetaDao
import com.atride.asm.data.local.db.AppMetaEntity
import com.atride.asm.data.local.db.MonitorTaskDao
import com.atride.asm.data.local.db.toDomain
import com.atride.asm.data.local.db.toEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

interface MonitorTaskRepository {
    fun getTasks(): Flow<List<MonitorTask>>
    suspend fun createTask(task: MonitorTask)
    suspend fun toggleTaskStatus(taskId: String)
    suspend fun deleteTask(taskId: String)
}

class MonitorTaskRepositoryImpl(
    private val taskDao: MonitorTaskDao,
    private val appMetaDao: AppMetaDao
) : MonitorTaskRepository {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val seedMutex = Mutex()

    init {
        scope.launch { ensureSeeded() }
    }

    private suspend fun ensureSeeded() {
        seedMutex.withLock {
            if (appMetaDao.getValue(META_KEY_SEEDED) != null) return
            if (taskDao.getAllOnce().isEmpty()) {
                val now = System.currentTimeMillis()
                val defaults = generateInitialTasks().mapIndexed { index, task ->
                    // 越靠前的默认任务 createdAt 越大，与 ORDER BY createdAt DESC 顺序一致
                    task.toEntity(createdAt = now - index)
                }
                taskDao.upsertAll(defaults)
            }
            appMetaDao.upsert(AppMetaEntity(META_KEY_SEEDED, "1"))
        }
    }

    override fun getTasks(): Flow<List<MonitorTask>> =
        taskDao.observeAll().map { list -> list.map { it.toDomain() } }

    override suspend fun createTask(task: MonitorTask) = withContext(Dispatchers.IO) {
        ensureSeeded()
        taskDao.upsert(task.toEntity(createdAt = System.currentTimeMillis()))
    }

    override suspend fun toggleTaskStatus(taskId: String) = withContext(Dispatchers.IO) {
        ensureSeeded()
        val existing = taskDao.getAllOnce().firstOrNull { it.id == taskId } ?: return@withContext
        val newStatus = if (existing.status == TaskStatus.RUNNING.name) {
            TaskStatus.PAUSED.name
        } else {
            TaskStatus.RUNNING.name
        }
        taskDao.updateStatus(taskId, newStatus)
    }

    override suspend fun deleteTask(taskId: String) = withContext(Dispatchers.IO) {
        ensureSeeded()
        taskDao.deleteById(taskId)
    }

    private fun generateInitialTasks(): List<MonitorTask> {
        val rule1 = MonitorRule(
            symbol = "600519",
            logic = RuleLogic.AND,
            conditions = listOf(
                RuleCondition(RuleIndicator.VOLUME_VS_AVERAGE, RuleComparison.GREATER_OR_EQUAL, 2.0),
                RuleCondition(RuleIndicator.DISTANCE_TO_PERIOD_HIGH, RuleComparison.GREATER_OR_EQUAL, 0.0)
            )
        )
        val rule2 = MonitorRule(
            symbol = "300750",
            logic = RuleLogic.AND,
            conditions = listOf(
                RuleCondition(RuleIndicator.CHANGE_RATE, RuleComparison.GREATER_OR_EQUAL, 2.0),
                RuleCondition(RuleIndicator.VOLUME_RATIO, RuleComparison.GREATER, 1.5)
            )
        )
        val rule3 = MonitorRule(
            symbol = "NVDA",
            logic = RuleLogic.OR,
            conditions = listOf(
                RuleCondition(RuleIndicator.CHANGE_RATE, RuleComparison.LESS_OR_EQUAL, -3.0),
                RuleCondition(RuleIndicator.AMPLITUDE, RuleComparison.GREATER_OR_EQUAL, 5.0)
            )
        )

        return listOf(
            MonitorTask(
                id = "task_1",
                stockSymbol = "600519",
                stockName = "贵州茅台",
                title = "放量且突破20日高点",
                naturalPrompt = "当成交量明显放大，并且价格突破近 20 个交易日最高价时提醒我",
                structuredRuleSummary = rule1.summary,
                status = TaskStatus.RUNNING,
                checkFrequency = rule1.checkTrigger.label,
                triggerCount = 0,
                lastCheckedTime = "待检测",
                rule = rule1
            ),
            MonitorTask(
                id = "task_2",
                stockSymbol = "300750",
                stockName = "宁德时代",
                title = "放量拉升异动预警",
                naturalPrompt = "涨幅超过 2% 且量比大于 1.5 时提醒",
                structuredRuleSummary = rule2.summary,
                status = TaskStatus.RUNNING,
                checkFrequency = rule2.checkTrigger.label,
                triggerCount = 0,
                lastCheckedTime = "待检测",
                rule = rule2
            ),
            MonitorTask(
                id = "task_3",
                stockSymbol = "NVDA",
                stockName = "英伟达",
                title = "美股回撤与高波动监控",
                naturalPrompt = "盘中跌幅达到 3% 或单日振幅超过 5% 时提醒",
                structuredRuleSummary = rule3.summary,
                status = TaskStatus.PAUSED,
                checkFrequency = rule3.checkTrigger.label,
                triggerCount = 0,
                lastCheckedTime = "待检测",
                rule = rule3
            )
        )
    }

    private companion object {
        const val META_KEY_SEEDED = "tasks_seeded"
    }
}
