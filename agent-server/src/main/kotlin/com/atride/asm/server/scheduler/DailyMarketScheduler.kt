package com.atride.asm.server.scheduler

import com.atride.asm.server.agent.DeepSeekKoogLLMClient
import com.atride.asm.server.agent.LlmProfileResolver
import com.atride.asm.server.agent.LlmRuntimeOverride
import com.atride.asm.server.agent.PortfolioSelfReviewAgent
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
    private val selfReviewAgent: PortfolioSelfReviewAgent? = null,
    private val clockProvider: () -> ZonedDateTime = { AShareTradingCalendar.nowShanghai() }
) {
    private val logger = LoggerFactory.getLogger(DailyMarketScheduler::class.java)
    private val llmProfileResolver = LlmProfileResolver(config, paperRepo)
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
    private var lastSelfReviewDate: String? = null

    @Volatile
    private var lastMorningPatrolDate: String? = null

    @Volatile
    private var lastAfternoonPatrolDate: String? = null

    @Volatile
    private var cachedSyncedApiKey: String? = null

    @Volatile
    private var cachedSyncedBaseUrl: String? = null

    @Volatile
    private var cachedSyncedModel: String? = null

    @Volatile
    private var cachedSyncedThinking: Boolean? = null

    @Volatile
    private var cachedSyncedReasoningEffort: String? = null

    @Volatile
    private var lastSchedulerNote: String = "调度器已就绪（09:35开盘撮合 · 10:00早盘持仓风控 · 14:30尾盘主力选股 · 15:10盘后估值与复盘）"

    /**
     * 当客户端携带了有效 X-DeepSeek-Api-Key 时，同步落库到本地 H2，
     * 使 10:00 / 14:30 / 15:10 无人值守自动巡检在未配置 Termux 环境变量时也能全自动执行。
     */
    fun syncClientLlmOverrideIfAllowed(override: LlmRuntimeOverride) {
        if (!config.allowClientKeyOverride) return
        val key = override.apiKey?.trim()?.takeIf { it.isNotBlank() } ?: return
        val baseUrl = override.baseUrl?.trim()?.takeIf { it.isNotBlank() }
        val model = override.modelId?.trim()?.takeIf { it.isNotBlank() }
        val thinking = override.enableThinking
        val persistedEffort = when {
            thinking == false -> "none"
            !override.reasoningEffort.isNullOrBlank() -> DeepSeekKoogLLMClient.normalizeReasoningEffort(override.reasoningEffort)
            thinking == true -> config.deepSeekReasoningEffort
            else -> null
        }

        if (cachedSyncedApiKey == key &&
            cachedSyncedBaseUrl == baseUrl &&
            cachedSyncedModel == model &&
            cachedSyncedThinking == thinking &&
            cachedSyncedReasoningEffort == persistedEffort
        ) {
            return
        }
        paperRepo.setKv(KV_RUNTIME_API_KEY, key)
        if (baseUrl != null) paperRepo.setKv(KV_RUNTIME_BASE_URL, baseUrl)
        if (model != null) paperRepo.setKv(KV_RUNTIME_MODEL, model)
        if (thinking != null) paperRepo.setKv(KV_RUNTIME_THINKING, thinking.toString())
        if (persistedEffort != null) paperRepo.setKv(KV_RUNTIME_REASONING_EFFORT, persistedEffort)

        cachedSyncedApiKey = key
        cachedSyncedBaseUrl = baseUrl
        cachedSyncedModel = model
        cachedSyncedThinking = thinking
        cachedSyncedReasoningEffort = persistedEffort
        logger.info(
            "已同步 App 端 DeepSeek 运行配置至本地调度器（model=${model ?: config.deepSeekModel}, thinking=${thinking ?: config.deepSeekThinking}, effort=${persistedEffort ?: config.deepSeekReasoningEffort}），无人值守自动巡检已就绪"
        )
    }

    fun resolveUnattendedLlmOverride(): LlmRuntimeOverride? {
        if (config.deepSeekApiKey.isNotBlank()) {
            return LlmRuntimeOverride()
        }
        if (!config.allowClientKeyOverride) return null
        val defaultProfile = paperRepo.getDefaultLlmProfile()
        if (defaultProfile != null && defaultProfile.apiKey.isNotBlank()) {
            val thinkingEnabled = defaultProfile.enableThinking && defaultProfile.dialect.supportsThinking
            return LlmRuntimeOverride(
                apiKey = defaultProfile.apiKey.trim(),
                baseUrl = defaultProfile.normalizedBaseUrl,
                modelId = defaultProfile.normalizedModelId,
                enableThinking = thinkingEnabled,
                reasoningEffort = if (thinkingEnabled) {
                    DeepSeekKoogLLMClient.normalizeReasoningEffort(defaultProfile.reasoningEffort)
                } else {
                    null
                },
                dialect = defaultProfile.dialect,
                profileId = defaultProfile.id
            )
        }
        val key = cachedSyncedApiKey ?: paperRepo.getKv(KV_RUNTIME_API_KEY)?.trim()?.takeIf { it.isNotBlank() }?.also {
            cachedSyncedApiKey = it
        } ?: return null
        val baseUrl = cachedSyncedBaseUrl ?: paperRepo.getKv(KV_RUNTIME_BASE_URL)?.trim()?.takeIf { it.isNotBlank() }?.also {
            cachedSyncedBaseUrl = it
        }
        val model = cachedSyncedModel ?: paperRepo.getKv(KV_RUNTIME_MODEL)?.trim()?.takeIf { it.isNotBlank() }?.also {
            cachedSyncedModel = it
        }
        val storedEffort = cachedSyncedReasoningEffort
            ?: paperRepo.getKv(KV_RUNTIME_REASONING_EFFORT)?.trim()?.takeIf { it.isNotBlank() }?.also {
                cachedSyncedReasoningEffort = it
            }
        val (thinking, reasoningEffort) = when {
            storedEffort == null -> config.deepSeekThinking to config.deepSeekReasoningEffort
            storedEffort.equals("none", ignoreCase = true) -> false to null
            else -> {
                val t = cachedSyncedThinking ?: paperRepo.getKv(KV_RUNTIME_THINKING)?.let {
                    it.equals("true", ignoreCase = true)
                }?.also { cachedSyncedThinking = it } ?: true
                t to DeepSeekKoogLLMClient.normalizeReasoningEffort(storedEffort)
            }
        }
        return LlmRuntimeOverride(
            apiKey = key,
            baseUrl = baseUrl,
            modelId = model,
            enableThinking = thinking,
            reasoningEffort = reasoningEffort
        )
    }

    fun hasEffectiveApiKey(): Boolean =
        resolveUnattendedLlmOverride() != null || llmProfileResolver.hasAnyConfiguredProfileKey()

    private fun hasRanToday(kvKey: String, memVal: String?, todayStr: String): Boolean {
        if (memVal == todayStr) return true
        return paperRepo.getKv(kvKey) == todayStr
    }

    private fun markRanToday(kvKey: String, todayStr: String) {
        paperRepo.setKv(kvKey, todayStr)
    }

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

        val activePortfolios = paperRepo.listActivePortfolios(includeExperiments = true).ifEmpty {
            listOf(paperTradingEngine.getOrCreateActivePortfolio())
        }

        // 1. 09:35 后自动为全部活跃实验账户撮合上一交易日创建的开盘待执行委托
        if (!time.isBefore(OPEN_SETTLEMENT_TIME) && !hasRanToday(KV_SCHED_OPEN_SETTLEMENT, lastOpenSettlementDate, todayStr)) {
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
            markRanToday(KV_SCHED_OPEN_SETTLEMENT, todayStr)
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

        // 2.5 早盘 10:00–11:25 持仓风控巡检（仅复核已有持仓与在途挂单；量化账户即使未配大模型 Key 也会 0 Token 运行）
        if (!time.isBefore(MORNING_PATROL_START) && time.isBefore(MORNING_PATROL_END) &&
            !hasRanToday(KV_SCHED_MORNING_PATROL, lastMorningPatrolDate, todayStr)
        ) {
            val unattendedOverride = resolveUnattendedLlmOverride()
            val hasLlmKey = hasEffectiveApiKey()
            val targetIds = if (hasLlmKey) {
                emptyList()
            } else {
                activePortfolios.filter { it.promptProfileId.isQuantRuleBased }.map { it.id }
            }
            if ((hasLlmKey || targetIds.isNotEmpty()) && autonomousCoordinator != null) {
                val closedDateStr = AShareTradingCalendar.latestClosedTradingDate(now).toString()
                val arenaRes = autonomousCoordinator.runArenaAllPortfoliosAsync(
                    request = com.atride.asm.server.domain.ArenaRunAllRequest(
                        maxCandidates = 0,
                        tradeDate = closedDateStr,
                        portfolioIds = targetIds,
                        holdingsOnly = true
                    ),
                    override = unattendedOverride ?: LlmRuntimeOverride(),
                    triggerType = AnalysisTriggerType.DAILY_AUTO,
                    includeExperiments = true
                )
                lastMorningPatrolDate = todayStr
                markRanToday(KV_SCHED_MORNING_PATROL, todayStr)
                lastSchedulerNote = "$todayStr 10:00 早盘持仓风控巡检已启动（${arenaRes.startedCycles.size}个组合，仅巡检持仓不开新仓）"
                logger.info(lastSchedulerNote)
            }
        }

        // 2.6 尾盘 14:30–14:55 主力选股与调仓窗口（量化账户 0 Token 自动运行，AI 账户需有效 LLM Key）
        if (!time.isBefore(AFTERNOON_PATROL_START) && time.isBefore(AFTERNOON_PATROL_END) &&
            !hasRanToday(KV_SCHED_AFTERNOON_PATROL, lastAfternoonPatrolDate, todayStr)
        ) {
            val unattendedOverride = resolveUnattendedLlmOverride()
            val hasLlmKey = hasEffectiveApiKey()
            val targetIds = if (hasLlmKey) {
                emptyList()
            } else {
                activePortfolios.filter { it.promptProfileId.isQuantRuleBased }.map { it.id }
            }
            if ((hasLlmKey || targetIds.isNotEmpty()) && autonomousCoordinator != null) {
                val closedDateStr = AShareTradingCalendar.latestClosedTradingDate(now).toString()
                val arenaRes = autonomousCoordinator.runArenaAllPortfoliosAsync(
                    request = com.atride.asm.server.domain.ArenaRunAllRequest(
                        maxCandidates = 4,
                        tradeDate = closedDateStr,
                        portfolioIds = targetIds,
                        holdingsOnly = false
                    ),
                    override = unattendedOverride ?: LlmRuntimeOverride(),
                    triggerType = AnalysisTriggerType.DAILY_AUTO,
                    includeExperiments = true
                )
                lastAfternoonPatrolDate = todayStr
                markRanToday(KV_SCHED_AFTERNOON_PATROL, todayStr)
                lastSchedulerNote = "$todayStr 14:30 尾盘主力选股与持仓巡检已启动（${arenaRes.startedCycles.size}个组合）"
                logger.info(lastSchedulerNote)
            }
        }

        // 3. 15:10 收盘确认后全自动闭环：盘后终局日线结算 -> 收盘估值与决策评估 -> 自动自我复盘 -> 全账户 AI 自主研究
        if (!time.isBefore(POST_CLOSE_JOB_TIME)) {
            if (!hasRanToday(KV_SCHED_POST_CLOSE_SETTLEMENT, lastPostCloseSettlementDate, todayStr)) {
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
                markRanToday(KV_SCHED_POST_CLOSE_SETTLEMENT, todayStr)
                if (eodFilled > 0 || eodExpired > 0) {
                    logger.info("$todayStr 盘后终局日线结算完成：成交 $eodFilled，过期 $eodExpired")
                }
            }

            if (!hasRanToday(KV_SCHED_VALUATION, lastValuationDate, todayStr)) {
                for (pf in activePortfolios) {
                    analyticsService.refreshValuationAndSnapshot(pf.id, today)
                }
                lastValuationDate = todayStr
                markRanToday(KV_SCHED_VALUATION, todayStr)
                logger.info("$todayStr 盘后全部 ${activePortfolios.size} 个账户估值快照与决策评估已刷新")
            }

            val unattendedOverride = resolveUnattendedLlmOverride()

            // 盘后自动自我复盘：在启动新一轮 AI 选股前，先让每个账户按各自绑定的模型复盘今日盈亏并沉淀次日纪律
            if (!hasRanToday(KV_SCHED_SELF_REVIEW, lastSelfReviewDate, todayStr)) {
                if (hasEffectiveApiKey() && selfReviewAgent != null) {
                    var reviewedCount = 0
                    for (pf in activePortfolios) {
                        if (pf.promptProfileId.isQuantRuleBased || pf.experimentConfig?.isCashBenchmark == true) continue
                        val pfOverride = llmProfileResolver.resolveOverrideForPortfolio(
                            portfolio = pf,
                            fallbackOverride = unattendedOverride ?: LlmRuntimeOverride()
                        )
                        val rec = selfReviewAgent.generateAutoReviewIfNeeded(
                            portfolioId = pf.id,
                            tradeDate = todayStr,
                            triggerSource = "POST_CLOSE_AUTO",
                            override = pfOverride
                        )
                        if (rec != null) reviewedCount++
                    }
                    lastSelfReviewDate = todayStr
                    markRanToday(KV_SCHED_SELF_REVIEW, todayStr)
                    if (reviewedCount > 0) {
                        logger.info("$todayStr 盘后自动完成 $reviewedCount 个账户的 AI 自我复盘并已注入下一轮决策记忆")
                    }
                }
            }

            if (!hasRanToday(KV_SCHED_POST_CLOSE_BATCH, lastPostCloseBatchDate, todayStr)) {
                val ranAfternoonToday = hasRanToday(KV_SCHED_AFTERNOON_PATROL, lastAfternoonPatrolDate, todayStr)
                if (ranAfternoonToday) {
                    // 今日 14:30 尾盘主力选股已执行，盘后只做估值与每日复盘，避免同日重复选股导致反复撤单与 Token 浪费
                    lastPostCloseBatchDate = todayStr
                    markRanToday(KV_SCHED_POST_CLOSE_BATCH, todayStr)
                    lastSchedulerNote = "$todayStr 15:10 盘后估值与每日复盘已完成（14:30 尾盘主力选股已执行，不重复选股）"
                    logger.info(lastSchedulerNote)
                } else if (autonomousCoordinator != null && (unattendedOverride != null || activePortfolios.any { it.promptProfileId.isQuantRuleBased })) {
                    val targetIds = if (unattendedOverride != null) {
                        emptyList()
                    } else {
                        activePortfolios.filter { it.promptProfileId.isQuantRuleBased }.map { it.id }
                    }
                    val arenaRes = autonomousCoordinator.runArenaAllPortfoliosAsync(
                        request = com.atride.asm.server.domain.ArenaRunAllRequest(
                            maxCandidates = 4,
                            tradeDate = todayStr,
                            portfolioIds = targetIds,
                            holdingsOnly = false
                        ),
                        override = unattendedOverride ?: LlmRuntimeOverride(),
                        triggerType = AnalysisTriggerType.DAILY_AUTO,
                        includeExperiments = true
                    )
                    lastPostCloseBatchDate = todayStr
                    markRanToday(KV_SCHED_POST_CLOSE_BATCH, todayStr)
                    lastSchedulerNote = "$todayStr 15:10 盘后兜底选股已启动（今日未执行14:30尾盘巡检，补跑 ${arenaRes.startedCycles.size} 个组合）"
                    logger.info(lastSchedulerNote)
                } else if (unattendedOverride == null) {
                    lastSchedulerNote = "$todayStr 盘后结算与估值已自动完成（在 App「AI分析→设置」配置 DeepSeek Key 并打开模拟组合，即可自动启用全天候无人值守选股与复盘）"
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
        val effectiveKeyReady = hasEffectiveApiKey()
        return SchedulerStatusResponse(
            enabled = loopJob?.isActive == true,
            nowShanghai = now.format(isoFmt),
            isTradingDayToday = AShareTradingCalendar.isTradingDay(today),
            latestClosedTradeDate = AShareTradingCalendar.latestClosedTradingDate(now).toString(),
            syncedAShareWatchlistCount = aShareCount,
            hasServerApiKey = effectiveKeyReady,
            unattendedLlmAutoRunReady = effectiveKeyReady,
            lastOpenSettlementDate = lastOpenSettlementDate ?: paperRepo.getKv(KV_SCHED_OPEN_SETTLEMENT),
            lastPostCloseBatchDate = lastPostCloseBatchDate ?: paperRepo.getKv(KV_SCHED_POST_CLOSE_BATCH),
            lastValuationDate = lastValuationDate ?: paperRepo.getKv(KV_SCHED_VALUATION),
            lastSchedulerNote = lastSchedulerNote
        )
    }

    companion object {
        private val OPEN_SETTLEMENT_TIME: LocalTime = LocalTime.of(9, 35)
        private val MORNING_PATROL_START: LocalTime = LocalTime.of(10, 0)
        private val MORNING_PATROL_END: LocalTime = LocalTime.of(11, 25)
        private val AFTERNOON_PATROL_START: LocalTime = LocalTime.of(14, 30)
        private val AFTERNOON_PATROL_END: LocalTime = LocalTime.of(14, 55)
        private val POST_CLOSE_JOB_TIME: LocalTime = LocalTime.of(15, 10)

        private const val KV_RUNTIME_API_KEY = "runtime_llm_api_key"
        private const val KV_RUNTIME_BASE_URL = "runtime_llm_base_url"
        private const val KV_RUNTIME_MODEL = "runtime_llm_model"
        private const val KV_RUNTIME_THINKING = "runtime_llm_thinking"
        private const val KV_RUNTIME_REASONING_EFFORT = "runtime_llm_reasoning_effort"

        private const val KV_SCHED_OPEN_SETTLEMENT = "sched_open_settlement"
        private const val KV_SCHED_MORNING_PATROL = "sched_morning_patrol"
        private const val KV_SCHED_AFTERNOON_PATROL = "sched_afternoon_patrol"
        private const val KV_SCHED_POST_CLOSE_SETTLEMENT = "sched_post_close_settlement"
        private const val KV_SCHED_VALUATION = "sched_valuation"
        private const val KV_SCHED_SELF_REVIEW = "sched_self_review"
        private const val KV_SCHED_POST_CLOSE_BATCH = "sched_post_close_batch"
    }
}
