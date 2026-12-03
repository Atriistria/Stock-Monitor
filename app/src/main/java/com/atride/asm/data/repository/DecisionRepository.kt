package com.atride.asm.data.repository

import com.atride.asm.core.calendar.AShareTradingCalendar
import com.atride.asm.core.model.AgentRunStatus
import com.atride.asm.core.model.AgentRunSummary
import com.atride.asm.core.model.AnalysisTriggerType
import com.atride.asm.core.model.DecisionAction
import com.atride.asm.core.model.DecisionValidationStatus
import com.atride.asm.core.model.MarketType
import com.atride.asm.core.model.Stock
import com.atride.asm.core.model.StockDecision
import com.atride.asm.core.network.AgentServerApiClient
import com.atride.asm.core.network.ApiResult
import com.atride.asm.data.decision.DecisionStore
import com.atride.asm.data.local.db.StockDecisionDao
import com.atride.asm.data.local.db.toDomain
import com.atride.asm.data.local.db.toEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.time.LocalDate

data class BatchDecisionSummary(
    val decisionDate: String,
    val totalProcessed: Int,
    val validCount: Int,
    val idempotentSkippedCount: Int,
    val blockedOrInsufficientCount: Int,
    val failedCount: Int,
    val nonAShareSkippedCount: Int,
    val firstError: String? = null
)

sealed interface AgentRunExecutionResult {
    data class Finished(
        val run: AgentRunSummary,
        val decision: StockDecision?
    ) : AgentRunExecutionResult

    data class ConnectionError(val message: String) : AgentRunExecutionResult
}

/**
 * 决策仓储（遵守 v1.1 数据归属原则）：
 * - Server SQLite 为 Agent 执行记录与正式 AI 决策的唯一事实来源（SSOT）；
 * - Android Room `stock_decisions` 仅作为展示缓存，通过本仓储从 Agent Server 同步刷新，不允许本地篡改正式决策。
 */
interface DecisionRepository {
    fun observeLatestDecisionsBySymbol(): Flow<Map<String, StockDecision>>
    fun observeDecisionsForStock(symbol: String): Flow<List<StockDecision>>

    suspend fun syncLatestFromServer(): ApiResult<Map<String, StockDecision>>
    suspend fun syncSymbolFromServer(symbol: String): ApiResult<AgentRunSummary?>
    suspend fun syncWatchlistToServer(stocks: List<Stock>)

    /**
     * 异步向 Agent Server 提交单股研究任务并按短间隔轮询进度，
     * 实时通过 [onRunUpdate] 回传 PENDING / RUNNING 及增量工具调用轨迹，绝不阻塞单条长 HTTP 连接。
     */
    suspend fun runAgentForStockAsync(
        stock: Stock,
        triggerType: AnalysisTriggerType = AnalysisTriggerType.USER_MANUAL,
        rerunReason: String? = null,
        onRunUpdate: (AgentRunSummary) -> Unit = {}
    ): AgentRunExecutionResult

    suspend fun analyzeWatchlistViaAgent(
        stocks: List<Stock>,
        triggerType: AnalysisTriggerType = AnalysisTriggerType.DAILY_AUTO,
        onProgress: (completed: Int, total: Int, currentName: String) -> Unit = { _, _, _ -> }
    ): BatchDecisionSummary
}

class RoomDecisionStore(
    private val decisionDao: StockDecisionDao
) : DecisionStore {

    override suspend fun findFormalAutoDecision(
        symbol: String,
        decisionDate: String,
        promptVersion: String
    ): StockDecision? = decisionDao.findFormalDecision(
        symbol = symbol,
        decisionDate = decisionDate,
        promptVersion = promptVersion,
        triggerType = AnalysisTriggerType.DAILY_AUTO.name
    )?.toDomain()

    override suspend fun saveDecisionAsLatestForDate(decision: StockDecision) {
        decisionDao.insertAsLatestForDate(decision.toEntity())
    }
}

class DecisionRepositoryImpl(
    private val decisionDao: StockDecisionDao,
    private val agentServerApiClient: AgentServerApiClient
) : DecisionRepository {

    override fun observeLatestDecisionsBySymbol(): Flow<Map<String, StockDecision>> =
        decisionDao.observeAllLatestForDate().map { entities ->
            val result = LinkedHashMap<String, StockDecision>()
            for (entity in entities) {
                if (!result.containsKey(entity.symbol)) {
                    result[entity.symbol] = entity.toDomain()
                }
            }
            result
        }

    override fun observeDecisionsForStock(symbol: String): Flow<List<StockDecision>> =
        decisionDao.observeBySymbol(symbol).map { list -> list.map { it.toDomain() } }

    override suspend fun syncLatestFromServer(): ApiResult<Map<String, StockDecision>> =
        withContext(Dispatchers.IO) {
            when (val res = agentServerApiClient.syncLatestDecisions()) {
                is ApiResult.Success -> {
                    res.data.values.forEach { cacheDecision(it) }
                    res
                }
                is ApiResult.Error -> res
                ApiResult.Loading -> res
            }
        }

    override suspend fun syncSymbolFromServer(symbol: String): ApiResult<AgentRunSummary?> =
        withContext(Dispatchers.IO) {
            when (val res = agentServerApiClient.syncSymbolDecisions(symbol, limit = 20)) {
                is ApiResult.Success -> {
                    // 按时间正序写入缓存，确保最新一条保持 isLatestForDate=true
                    res.data.decisions.reversed().forEach { cacheDecision(it) }
                    ApiResult.Success(res.data.latestRun)
                }
                is ApiResult.Error -> res
                ApiResult.Loading -> ApiResult.Loading
            }
        }

    override suspend fun syncWatchlistToServer(stocks: List<Stock>) {
        if (stocks.isEmpty()) return
        runCatching { agentServerApiClient.syncWatchlistToServer(stocks) }
    }

    override suspend fun runAgentForStockAsync(
        stock: Stock,
        triggerType: AnalysisTriggerType,
        rerunReason: String?,
        onRunUpdate: (AgentRunSummary) -> Unit
    ): AgentRunExecutionResult = withContext(Dispatchers.IO) {
        val created = agentServerApiClient.createAnalysisRun(
            symbol = stock.symbol,
            stockName = stock.name,
            secId = stock.secId,
            triggerType = triggerType,
            rerunReason = rerunReason
        )
        val initialPayload = when (created) {
            is ApiResult.Success -> created.data
            is ApiResult.Error -> {
                return@withContext AgentRunExecutionResult.ConnectionError(
                    "无法连接 Agent 后端服务（${created.message}）。请确认手机 Termux 已运行 sh ~/agent-server/start-termux.sh。"
                )
            }
            ApiResult.Loading -> return@withContext AgentRunExecutionResult.ConnectionError("请求未就绪")
        }

        var latestRun = initialPayload.run
        var latestDecision = initialPayload.decision
        onRunUpdate(latestRun)

        if (latestRun.status.isTerminal) {
            latestDecision?.let { cacheDecision(it) }
            return@withContext AgentRunExecutionResult.Finished(latestRun, latestDecision)
        }

        // 异步短间隔轮询，绝不阻塞单条长 HTTP 连接（最长轮询 130 秒）
        val maxPolls = 110
        repeat(maxPolls) {
            delay(1_200L)
            when (val polled = agentServerApiClient.getAnalysisRun(latestRun.id)) {
                is ApiResult.Success -> {
                    latestRun = polled.data.run
                    latestDecision = polled.data.decision
                    onRunUpdate(latestRun)
                    if (latestRun.status.isTerminal) {
                        latestDecision?.let { cacheDecision(it) }
                        return@withContext AgentRunExecutionResult.Finished(latestRun, latestDecision)
                    }
                }
                is ApiResult.Error -> {
                    return@withContext AgentRunExecutionResult.ConnectionError(
                        "轮询 Agent 任务状态中断（${polled.message}）"
                    )
                }
                ApiResult.Loading -> Unit
            }
        }

        AgentRunExecutionResult.Finished(
            run = latestRun.copy(
                status = AgentRunStatus.INCOMPLETE,
                errorMessage = "客户端轮询等待超时，服务端任务仍在后台运行（runId=${latestRun.id}）"
            ),
            decision = latestDecision
        )
    }

    override suspend fun analyzeWatchlistViaAgent(
        stocks: List<Stock>,
        triggerType: AnalysisTriggerType,
        onProgress: (completed: Int, total: Int, currentName: String) -> Unit
    ): BatchDecisionSummary = withContext(Dispatchers.IO) {
        val decisionDate = AShareTradingCalendar.latestClosedTradingDate()
        val aShares = stocks.filter { it.market == MarketType.A_SHARE }
        val nonAShareCount = stocks.size - aShares.size

        if (aShares.isEmpty()) {
            return@withContext BatchDecisionSummary(
                decisionDate = decisionDate.toString(),
                totalProcessed = 0,
                validCount = 0,
                idempotentSkippedCount = 0,
                blockedOrInsufficientCount = 0,
                failedCount = 0,
                nonAShareSkippedCount = nonAShareCount,
                firstError = "自选列表中暂无沪深 A 股标的"
            )
        }

        onProgress(0, aShares.size, "提交服务端并发批量任务")
        val batchCreated = agentServerApiClient.createDailyBatch(
            stocks = stocks,
            triggerType = triggerType
        )
        val initialBatch = when (batchCreated) {
            is ApiResult.Success -> batchCreated.data
            is ApiResult.Error -> {
                return@withContext BatchDecisionSummary(
                    decisionDate = decisionDate.toString(),
                    totalProcessed = aShares.size,
                    validCount = 0,
                    idempotentSkippedCount = 0,
                    blockedOrInsufficientCount = 0,
                    failedCount = aShares.size,
                    nonAShareSkippedCount = nonAShareCount,
                    firstError = "无法连接 Agent 后端服务（${batchCreated.message}）。请确认 Termux 已启动 agent-server。"
                )
            }
            ApiResult.Loading -> {
                return@withContext BatchDecisionSummary(
                    decisionDate = decisionDate.toString(),
                    totalProcessed = 0,
                    validCount = 0,
                    idempotentSkippedCount = 0,
                    blockedOrInsufficientCount = 0,
                    failedCount = 0,
                    nonAShareSkippedCount = nonAShareCount,
                    firstError = "批量任务未就绪"
                )
            }
        }

        val initialIdempotent = initialBatch.idempotentCount
        var latestBatch = initialBatch
        val batchId = initialBatch.batch.id
        val maxPolls = 180 // 最多等待约 4 分钟
        repeat(maxPolls) {
            val doneCount = latestBatch.completedCount + latestBatch.failedCount
            val runningNames = latestBatch.runs
                .filter { it.status == "RUNNING" || it.status == "PENDING" }
                .take(2)
                .joinToString("、") { it.stockName.ifBlank { it.symbol } }
                .ifBlank { "汇总结果" }
            onProgress(doneCount, aShares.size, runningNames)

            if (latestBatch.runningOrPendingCount <= 0) {
                return@repeat
            }
            delay(1_500L)
            when (val polled = agentServerApiClient.getBatchDetail(batchId)) {
                is ApiResult.Success -> latestBatch = polled.data
                is ApiResult.Error -> {
                    return@withContext BatchDecisionSummary(
                        decisionDate = latestBatch.batch.tradeDate.ifBlank { decisionDate.toString() },
                        totalProcessed = aShares.size,
                        validCount = latestBatch.completedCount,
                        idempotentSkippedCount = initialIdempotent,
                        blockedOrInsufficientCount = 0,
                        failedCount = latestBatch.failedCount,
                        nonAShareSkippedCount = nonAShareCount,
                        firstError = "轮询批量进度中断（${polled.message}）"
                    )
                }
                ApiResult.Loading -> Unit
            }
        }

        // 批量结束后从服务端 SSOT 一次性同步最新决策到本地展示缓存
        syncLatestFromServer()

        val insufficientCount = latestBatch.signalBreakdown["INSUFFICIENT_DATA"] ?: 0
        val newCompleted = (latestBatch.completedCount - initialIdempotent - insufficientCount).coerceAtLeast(0)
        val firstErr = latestBatch.runs.firstOrNull { !it.errorMessage.isNullOrBlank() }?.errorMessage

        onProgress(aShares.size, aShares.size, "完成")
        BatchDecisionSummary(
            decisionDate = latestBatch.batch.tradeDate.ifBlank { decisionDate.toString() },
            totalProcessed = aShares.size,
            validCount = newCompleted,
            idempotentSkippedCount = initialIdempotent,
            blockedOrInsufficientCount = insufficientCount,
            failedCount = latestBatch.failedCount,
            nonAShareSkippedCount = latestBatch.batch.skippedNonAShareCount,
            firstError = firstErr
        )
    }

    private suspend fun cacheDecision(decision: StockDecision) {
        if (decision.isLatestForDate) {
            decisionDao.insertAsLatestForDate(decision.toEntity())
        } else {
            decisionDao.upsert(decision.toEntity())
        }
    }
}
