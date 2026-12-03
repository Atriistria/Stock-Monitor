package com.atride.asm.server.scheduler

import com.atride.asm.server.agent.LlmRuntimeOverride
import com.atride.asm.server.agent.StockResearchAgentRunner
import com.atride.asm.server.analytics.PortfolioAnalyticsService
import com.atride.asm.server.config.ServerConfig
import com.atride.asm.server.domain.AShareTradingCalendar
import com.atride.asm.server.domain.AnalysisBatchRecord
import com.atride.asm.server.domain.AnalysisRunStatus
import com.atride.asm.server.domain.AnalysisTriggerType
import com.atride.asm.server.domain.BatchRunDetailResponse
import com.atride.asm.server.domain.BatchRunStatus
import com.atride.asm.server.domain.CreateAnalysisRunRequest
import com.atride.asm.server.domain.CreateAutonomousCycleRequest
import com.atride.asm.server.domain.CreateBatchAnalysisRequest
import com.atride.asm.server.domain.PaperOrderStatus
import com.atride.asm.server.domain.SchedulerStatusResponse
import com.atride.asm.server.storage.AgentRepository
import com.atride.asm.server.storage.PaperTradingRepository
import com.atride.asm.server.trading.AShareTradingRules
import com.atride.asm.server.trading.PaperTradingEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID

/**
 * Phase 2/3 服务端批量并发调度与每日交易日历调度器（只管何时触发与并发/幂等，不把研究逻辑写死）：
 * - 手动或定时批量创建每只自选 A 股的独立 AnalysisRun，由 runner 并发信号量限流执行；
 * - 交易日 09:35 后自动尝试结算到期 PENDING 模拟委托（NEXT_SESSION_OPEN）；
 * - 交易日 15:10 后自动刷新持仓估值、日度快照与 1/5/10/20 日决策评估；若服务端配置了 DEEPSEEK_API_KEY，亦自动运行全自选 DAILY_AUTO 分析。
 */
class DailyMarketScheduler(
    private val config: ServerConfig,
    private val agentRepo: AgentRepository,
    private val paperRepo: PaperTradingRepository,
    private val runner: StockResearchAgentRunner,
    private val paperTradingEngine: PaperTradingEngine,
    private val analyticsService: PortfolioAnalyticsService,
    private val autonomousCoordinator: AutonomousTradingCoordinator? = null,
    private val clockProvider: () -> ZonedDateTime = { AShareTradingCalendar.nowShanghai() }
) {
    private val logger = LoggerFactory.getLogger(DailyMarketScheduler::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val isoFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ssXXX")

    private var loopJob: Job? = null

    @Volatile
    private var lastOpenSettlementDate: String? = null

    @Volatile
    private var lastPostCloseSettlementDate: String? = null

    @Volatile
    private var lastPostCloseBatchDate: String? = null

    @Volatile
    private var lastValuationDate: String? = null

    @Volatile
    private var lastSchedulerNote: String = "调度器已就绪（按 Asia/Shanghai 交易日历全自动盯单撮合与盘后运行）"

    fun start(enabled: Boolean = true) {
        if (!enabled || loopJob?.isActive == true) return
        loopJob = scope.launch {
            logger.info("DailyMarketScheduler started (Shanghai calendar, poll=60s)")
            while (isActive) {
                runCatching { tickOnce() }.onFailure { err ->
                    logger.warn("Scheduler tick warning: ${err.message}")
                    lastSchedulerNote = "调度轮询异常：${err.message?.take(120)}"
                }
                delay(60_000L)
            }
        }
    }

    fun stop() {
        loopJob?.cancel()
        loopJob = null
    }

    suspend fun tickOnce() {
        val now = clockProvider().withZoneSameInstant(AShareTradingCalendar.ZONE_SHANGHAI)
        val today = now.toLocalDate()
        val todayStr = today.toString()
        val time = now.toLocalTime()

        if (!AShareTradingCalendar.isTradingDay(today)) {
            return
        }

        val activePortfolios = paperRepo.listActivePortfolios().ifEmpty {
            listOf(paperTradingEngine.getOrCreateActivePortfolio())
        }

        // 1. 09:35 后自动为全部活跃实验账户撮合上一交易日创建的开盘待执行委托
        if (!time.isBefore(OPEN_SETTLEMENT_TIME) && lastOpenSettlementDate != todayStr) {
            var totalFilled = 0
            var totalExpired = 0
            var totalPending = 0
            for (pf in activePortfolios) {
                val res = paperTradingEngine.settlePendingOrders(pf.id, today)
                totalFilled += res.filledCount
                totalExpired += res.expiredCount
                totalPending += res.stillPendingCount
            }
            lastOpenSettlementDate = todayStr
            lastSchedulerNote = "$todayStr 开盘结算完成（${activePortfolios.size}个账户）：成交 $totalFilled，过期 $totalExpired，待执行 $totalPending"
            logger.info(lastSchedulerNote)
        }

        // 2. 盘中连续交易时段（09:30–11:30 / 13:00–15:00）：只要存在 PENDING / PARTIALLY_FILLED 活跃挂单（限价单、午休单等），每分钟自动盯单撮合
        if (AShareTradingCalendar.isLiveTradingSession(now)) {
            var liveFilled = 0
            var liveExpired = 0
            for (pf in activePortfolios) {
                val hasActiveOrders = paperRepo.listOrders(pf.id, limit = 100).any {
                    it.status == PaperOrderStatus.PENDING || it.status == PaperOrderStatus.PARTIALLY_FILLED
                }
                if (!hasActiveOrders) continue
                val res = paperTradingEngine.settlePendingOrders(pf.id, today)
                liveFilled += res.filledCount
                liveExpired += res.expiredCount
            }
            if (liveFilled > 0 || liveExpired > 0) {
                lastSchedulerNote = "$todayStr ${time.toString().take(5)} 盘中自动盯单撮合：成交 $liveFilled 笔，过期/拒绝 $liveExpired 笔"
                logger.info(lastSchedulerNote)
            }
        }

        // 3. 15:10 收盘确认后全自动闭环：盘后终局日线结算（限价单/过期单） -> 收盘估值与决策评估 -> 全账户 AI 自主选股与挂单/持仓巡检
        if (!time.isBefore(POST_CLOSE_JOB_TIME)) {
            if (lastPostCloseSettlementDate != todayStr) {
                var eodFilled = 0
                var eodExpired = 0
                for (pf in activePortfolios) {
                    val hasActiveOrders = paperRepo.listOrders(pf.id, limit = 100).any {
                        it.status == PaperOrderStatus.PENDING || it.status == PaperOrderStatus.PARTIALLY_FILLED
                    }
                    if (!hasActiveOrders) continue
                    val res = paperTradingEngine.settlePendingOrders(pf.id, today)
                    eodFilled += res.filledCount
                    eodExpired += res.expiredCount
                }
                lastPostCloseSettlementDate = todayStr
                if (eodFilled > 0 || eodExpired > 0) {
                    logger.info("$todayStr 盘后终局日线结算完成：成交 $eodFilled，过期 $eodExpired")
                }
            }

            if (lastValuationDate != todayStr) {
                for (pf in activePortfolios) {
                    analyticsService.refreshValuationAndSnapshot(pf.id, today)
                }
                lastValuationDate = todayStr
                logger.info("$todayStr 盘后全部 ${activePortfolios.size} 个账户估值快照与决策评估已刷新")
            }

            if (lastPostCloseBatchDate != todayStr) {
                if (config.deepSeekApiKey.isNotBlank() && autonomousCoordinator != null) {
                    val arenaRes = autonomousCoordinator.runArenaAllPortfoliosAsync(
                        com.atride.asm.server.domain.ArenaRunAllRequest(
                            maxCandidates = 4,
                            tradeDate = todayStr
                        )
                    )
                    lastPostCloseBatchDate = todayStr
                    lastSchedulerNote = "$todayStr 盘后已为 ${arenaRes.startedCycles.size} 个实验账户全自动启动 AI 自主研究"
                    logger.info(lastSchedulerNote)
                } else {
                    lastPostCloseBatchDate = todayStr
                    if (config.deepSeekApiKey.isBlank()) {
                        lastSchedulerNote = "$todayStr 盘后结算与估值已自动完成（配置 DEEPSEEK_API_KEY 后可开启 15:10 无人值守 AI 选股）"
                    }
                }
            }
        }
    }

    /**
     * 立即异步创建全自选批量并发任务：每只 A 股独立一个 AnalysisRun，受服务端并发信号量限流保护。
     */
    fun submitBatch(
        request: CreateBatchAnalysisRequest,
        override: LlmRuntimeOverride = LlmRuntimeOverride()
    ): BatchRunDetailResponse {
        val now = clockProvider().withZoneSameInstant(AShareTradingCalendar.ZONE_SHANGHAI)
        val nowStr = now.format(isoFmt)
        val tradeDate = request.tradeDate?.trim()?.takeIf { it.isNotBlank() }
            ?: AShareTradingCalendar.latestClosedTradingDate(now).toString()

        val sourceList = if (request.stocks.isNotEmpty()) {
            paperRepo.replaceWatchlist(request.stocks, nowStr)
        } else {
            paperRepo.listWatchlist()
        }

        val aShares = sourceList.filter { AShareTradingRules.isSupportedAShare(it.symbol) }
        val skippedNonAShare = sourceList.size - aShares.size
        val activePortfolioId = request.portfolioId ?: paperTradingEngine.getOrCreateActivePortfolio().id

        val batchId = "batch_${tradeDate}_${UUID.randomUUID().toString().take(8)}"
        val runIds = mutableListOf<String>()
        var idempotentHits = 0

        for (stock in aShares) {
            val submitted = runner.submitAsync(
                request = CreateAnalysisRunRequest(
                    symbol = stock.symbol,
                    stockName = stock.stockName,
                    secId = stock.secId,
                    tradeDate = tradeDate,
                    triggerType = request.triggerType,
                    portfolioId = activePortfolioId
                ),
                override = override
            )
            runIds += submitted.run.id
            if (submitted.wasIdempotentHit) idempotentHits++
        }

        val batch = AnalysisBatchRecord(
            id = batchId,
            tradeDate = tradeDate,
            triggerType = request.triggerType,
            status = if (aShares.isEmpty()) BatchRunStatus.COMPLETED else BatchRunStatus.RUNNING,
            totalTargetCount = aShares.size,
            skippedNonAShareCount = skippedNonAShare,
            runIds = runIds,
            startedAt = nowStr,
            completedAt = if (aShares.isEmpty()) nowStr else null,
            summaryMessage = if (aShares.isEmpty()) "自选列表中暂无沪深 A 股标的" else null
        )
        paperRepo.saveBatch(batch)
        return buildBatchDetail(batch, knownIdempotentHits = idempotentHits)
    }

    fun getBatchDetail(batchId: String): BatchRunDetailResponse? {
        val batch = paperRepo.getBatch(batchId) ?: return null
        return buildBatchDetail(batch)
    }

    private fun buildBatchDetail(
        batch: AnalysisBatchRecord,
        knownIdempotentHits: Int = 0
    ): BatchRunDetailResponse {
        val runs = batch.runIds.mapNotNull { agentRepo.getRun(it) }
        var completed = 0
        var active = 0
        var failed = 0
        val signalBreakdown = linkedMapOf<String, Int>()

        for (r in runs) {
            when (r.status) {
                AnalysisRunStatus.COMPLETED -> {
                    completed++
                    val dec = r.resultDecisionId?.let { agentRepo.getDecision(it) }
                    if (dec != null) {
                        signalBreakdown[dec.action.name] = (signalBreakdown[dec.action.name] ?: 0) + 1
                    }
                }
                AnalysisRunStatus.PENDING, AnalysisRunStatus.RUNNING -> active++
                AnalysisRunStatus.FAILED, AnalysisRunStatus.INCOMPLETE, AnalysisRunStatus.LIMIT_EXCEEDED -> failed++
            }
        }

        val effectiveBatch = if (active == 0 && batch.status == BatchRunStatus.RUNNING) {
            val finalStatus = when {
                runs.isEmpty() -> BatchRunStatus.COMPLETED
                failed == 0 -> BatchRunStatus.COMPLETED
                completed > 0 -> BatchRunStatus.PARTIAL_FAILED
                else -> BatchRunStatus.FAILED
            }
            val nowStr = clockProvider().withZoneSameInstant(AShareTradingCalendar.ZONE_SHANGHAI).format(isoFmt)
            val updated = batch.copy(
                status = finalStatus,
                completedAt = batch.completedAt ?: nowStr,
                summaryMessage = "决策日 ${batch.tradeDate}：完成 $completed / ${runs.size} 只，失败 $failed 只" +
                    if (batch.skippedNonAShareCount > 0) "（跳过非A股 ${batch.skippedNonAShareCount} 只）" else ""
            )
            paperRepo.saveBatch(updated)
            updated
        } else {
            batch
        }

        return BatchRunDetailResponse(
            batch = effectiveBatch,
            runs = runs,
            completedCount = completed,
            runningOrPendingCount = active,
            failedCount = failed,
            idempotentCount = knownIdempotentHits,
            signalBreakdown = signalBreakdown
        )
    }

    fun getStatus(): SchedulerStatusResponse {
        val now = clockProvider().withZoneSameInstant(AShareTradingCalendar.ZONE_SHANGHAI)
        val today = now.toLocalDate()
        val aShareCount = paperRepo.listWatchlist().count { AShareTradingRules.isSupportedAShare(it.symbol) }
        return SchedulerStatusResponse(
            enabled = loopJob?.isActive == true,
            nowShanghai = now.format(isoFmt),
            isTradingDayToday = AShareTradingCalendar.isTradingDay(today),
            latestClosedTradeDate = AShareTradingCalendar.latestClosedTradingDate(now).toString(),
            syncedAShareWatchlistCount = aShareCount,
            hasServerApiKey = config.deepSeekApiKey.isNotBlank(),
            unattendedLlmAutoRunReady = config.deepSeekApiKey.isNotBlank() && aShareCount > 0,
            lastOpenSettlementDate = lastOpenSettlementDate,
            lastPostCloseBatchDate = lastPostCloseBatchDate,
            lastValuationDate = lastValuationDate,
            lastSchedulerNote = lastSchedulerNote
        )
    }

    companion object {
        private val OPEN_SETTLEMENT_TIME: LocalTime = LocalTime.of(9, 35)
        private val POST_CLOSE_JOB_TIME: LocalTime = LocalTime.of(15, 10)
    }
}
