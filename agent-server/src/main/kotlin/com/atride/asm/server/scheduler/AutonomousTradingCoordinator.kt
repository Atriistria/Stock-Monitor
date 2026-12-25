package com.atride.asm.server.scheduler

import com.atride.asm.server.agent.LlmProfileResolver
import com.atride.asm.server.agent.LlmRuntimeOverride
import com.atride.asm.server.agent.MarketDiscoveryAgent
import com.atride.asm.server.agent.PortfolioSelfReviewAgent
import com.atride.asm.server.agent.PromptProfileRegistry
import com.atride.asm.server.agent.StockResearchAgentRunner
import com.atride.asm.server.analytics.ExperimentMetricsService
import com.atride.asm.server.analytics.PortfolioAnalyticsService
import com.atride.asm.server.config.ServerConfig
import com.atride.asm.server.domain.AShareTradingCalendar
import com.atride.asm.server.domain.AbHistoricalReplayRequest
import com.atride.asm.server.domain.AbHistoricalReplayResponse
import com.atride.asm.server.domain.AnalysisRunStatus
import com.atride.asm.server.domain.AnalysisTriggerType
import com.atride.asm.server.domain.ArenaRunAllRequest
import com.atride.asm.server.domain.ArenaRunAllResponse
import com.atride.asm.server.domain.AutonomousCycleRecord
import com.atride.asm.server.domain.AutonomousCycleStatus
import com.atride.asm.server.domain.CreateAnalysisRunRequest
import com.atride.asm.server.domain.CreateAutonomousCycleRequest
import com.atride.asm.server.domain.CreateExperimentCohortRequest
import com.atride.asm.server.domain.DefensiveStance
import com.atride.asm.server.domain.ExperimentArmPortfolioRef
import com.atride.asm.server.domain.ExperimentArmType
import com.atride.asm.server.domain.ExperimentCohortSummary
import com.atride.asm.server.domain.ExperimentExecutionPolicy
import com.atride.asm.server.domain.HistoricalReplayPortfolioSummary
import com.atride.asm.server.domain.HistoricalReplayRequest
import com.atride.asm.server.domain.HistoricalReplayResponse
import com.atride.asm.server.domain.PaperOrderStatus
import com.atride.asm.server.domain.PortfolioStatus
import com.atride.asm.server.domain.RunExperimentCohortRequest
import com.atride.asm.server.domain.RunExperimentCohortResponse
import com.atride.asm.server.domain.StrategyHypothesisRecord
import com.atride.asm.server.quant.QuantMultiFactorEngine
import com.atride.asm.server.quant.QuantPortfolioRunner
import com.atride.asm.server.storage.AgentRepository
import com.atride.asm.server.storage.PaperTradingRepository
import com.atride.asm.server.trading.AShareTradingRules
import com.atride.asm.server.trading.PaperTradingEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID

/**
 * 全市场 AI 自主选股 + 已有持仓巡检编排器（两阶段流水线）：
 * 1. Stage 1：启动 Koog MarketDiscoveryAgent 结合当前 5 万元模拟账户买力与大盘强弱，自主筛查 0~5 只活跃可负担 A 股；
 * 2. Stage 2：对「当前全部已有持仓（巡检止盈/止损/减仓/持有）」∪「新筛候选股」逐只运行 StockResearchAgent 深度多轮工具研究；
 * 3. 研究通过确定性校验后，外层 PaperTradingEngine 自动按风控规则创建次日开盘模拟委托，全程可追踪回溯。
 */
class AutonomousTradingCoordinator(
    private val config: ServerConfig,
    private val agentRepo: AgentRepository,
    private val paperRepo: PaperTradingRepository,
    private val discoveryAgent: MarketDiscoveryAgent,
    private val researchRunner: StockResearchAgentRunner,
    private val paperTradingEngine: PaperTradingEngine,
    private val selfReviewAgent: PortfolioSelfReviewAgent? = null,
    private val quantRunner: QuantPortfolioRunner? = null,
    private val clockProvider: () -> ZonedDateTime = { AShareTradingCalendar.nowShanghai() }
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val isoFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ssXXX")
    private val llmProfileResolver = LlmProfileResolver(config, paperRepo)

    private fun nowIso(): String =
        clockProvider().withZoneSameInstant(AShareTradingCalendar.ZONE_SHANGHAI).format(isoFmt)

    fun submitCycleAsync(
        request: CreateAutonomousCycleRequest = CreateAutonomousCycleRequest(),
        override: LlmRuntimeOverride = LlmRuntimeOverride()
    ): AutonomousCycleRecord {
        val now = clockProvider().withZoneSameInstant(AShareTradingCalendar.ZONE_SHANGHAI)
        val tradeDate = request.tradeDate?.trim()?.takeIf { it.isNotBlank() }
            ?: AShareTradingCalendar.latestClosedTradingDate(now).toString()
        val portfolio = request.portfolioId?.trim()?.takeIf { it.isNotBlank() }
            ?.let { paperRepo.getPortfolio(it) }
            ?: paperTradingEngine.getOrCreateActivePortfolio()
        val resolvedProfile = PromptProfileRegistry.resolve(portfolio.promptProfileId, portfolio.customStrategyDirective)
        val effectiveOverride = llmProfileResolver.resolveOverrideForPortfolio(portfolio, override)
        val effectiveModel = if (portfolio.promptProfileId.isQuantRuleBased) {
            QuantMultiFactorEngine.MODEL_ID_BASE
        } else {
            effectiveOverride.modelId?.trim()?.takeIf { it.isNotBlank() } ?: config.deepSeekModel
        }
        val cycleId = "auto_${portfolio.id.takeLast(6)}_${tradeDate}_${UUID.randomUUID().toString().take(6)}"

        if (portfolio.experimentConfig?.isCashBenchmark == true) {
            val doneNow = now.format(isoFmt)
            val cashDone = AutonomousCycleRecord(
                id = cycleId,
                portfolioId = portfolio.id,
                tradeDate = tradeDate,
                triggerType = request.triggerType,
                status = AutonomousCycleStatus.COMPLETED,
                defensiveStance = DefensiveStance.DEFENSIVE_CASH,
                marketRegimeSummary = "纯现金基准（0 委托、0 成交、0 费用，用于衡量空仓机会成本）",
                modelId = "cash-benchmark",
                promptVersion = resolvedProfile.promptVersion,
                strategyVersion = resolvedProfile.strategyVersion,
                startedAt = doneNow,
                completedAt = doneNow,
                summaryMessage = "【纯现金基准 · 0 Token】保持 100% 现金空仓，不产生任何委托或交易费用。"
            )
            paperRepo.saveAutonomousCycle(cashDone)
            return cashDone
        }

        val initial = AutonomousCycleRecord(
            id = cycleId,
            portfolioId = portfolio.id,
            tradeDate = tradeDate,
            triggerType = request.triggerType,
            status = if (request.holdingsOnly) AutonomousCycleStatus.RESEARCHING else AutonomousCycleStatus.DISCOVERING,
            modelId = effectiveModel,
            promptVersion = resolvedProfile.promptVersion,
            strategyVersion = resolvedProfile.strategyVersion,
            startedAt = now.format(isoFmt),
            summaryMessage = when {
                portfolio.promptProfileId.isQuantRuleBased && request.holdingsOnly ->
                    "【量化多因子 · 0 Token】正在执行早盘持仓止损与风控巡检..."
                portfolio.promptProfileId.isQuantRuleBased ->
                    "【量化多因子 · ${portfolio.quantConfig.preset.displayName} · 0 Token】正在扫描全市场活跃股并计算多因子得分..."
                request.holdingsOnly ->
                    "【${resolvedProfile.displayName} · $effectiveModel】早盘持仓风控巡检中（仅检查已有持仓与在途挂单，不开新仓）..."
                else ->
                    "【${resolvedProfile.displayName} · $effectiveModel】正在自主研究大盘、历史反馈与全市场活跃 A 股..."
            }
        )
        paperRepo.saveAutonomousCycle(initial)

        scope.launch {
            executeCycleInternal(
                initialCycle = initial,
                maxCandidates = request.maxCandidates.coerceIn(0, 5),
                override = effectiveOverride,
                holdingsOnly = request.holdingsOnly
            )
        }
        return initial
    }

    /**
     * 多策略并行对照运行：为全部（或指定）活跃实验账户在同一交易日同时启动独立自主选股与交易周期。
     * - 手动 Arena 调用默认 includeExperiments=false，仅运行生产策略账户；
     * - DailyMarketScheduler 自动巡检传入 includeExperiments=true，使在线影子实验组与生产账户共享同一 10 分钟行情快照并行运行。
     */
    fun runArenaAllPortfoliosAsync(
        request: ArenaRunAllRequest = ArenaRunAllRequest(),
        override: LlmRuntimeOverride = LlmRuntimeOverride(),
        triggerType: AnalysisTriggerType = AnalysisTriggerType.USER_MANUAL,
        includeExperiments: Boolean = false
    ): ArenaRunAllResponse {
        val now = clockProvider().withZoneSameInstant(AShareTradingCalendar.ZONE_SHANGHAI)
        val tradeDate = request.tradeDate?.trim()?.takeIf { it.isNotBlank() }
            ?: AShareTradingCalendar.latestClosedTradingDate(now).toString()
        val allActive = paperRepo.listActivePortfolios(includeExperiments = includeExperiments).ifEmpty {
            listOf(paperTradingEngine.getOrCreateActivePortfolio())
        }
        val targets = if (request.portfolioIds.isNotEmpty()) {
            val wanted = request.portfolioIds.toSet()
            allActive.filter { it.id in wanted }
        } else {
            allActive
        }.filter { it.experimentConfig?.isCashBenchmark != true }
        val started = targets.map { pf ->
            submitCycleAsync(
                request = CreateAutonomousCycleRequest(
                    portfolioId = pf.id,
                    maxCandidates = if (request.holdingsOnly) 0 else request.maxCandidates.coerceIn(1, 5),
                    tradeDate = tradeDate,
                    triggerType = triggerType,
                    holdingsOnly = request.holdingsOnly
                ),
                override = override
            )
        }
        return ArenaRunAllResponse(tradeDate = tradeDate, startedCycles = started)
    }

    /**
     * 创建正交 A/B/C 在线独立影子实验组（默认包含 A_CLEAN / B1 / B2 / B3 / C1a / C1b / C2 / CASH_BENCHMARK 全部 8 臂）。
     * 同组共用完全一致的初始资金、PaperRiskConfig、FeeAndSlippageConfig、基线 PromptProfile 与 LLM 配置，
     * 绝不修改现有生产账户或生产 System Prompt。
     */
    fun createExperimentCohort(request: CreateExperimentCohortRequest): ExperimentCohortSummary {
        val nowStr = nowIso()
        val groupId = "expgrp_${UUID.randomUUID().toString().take(8)}"
        val cleanGroupName = request.groupName.trim().ifBlank { "A/B/C 信号与执行对照实验" }
        val arms = request.arms.distinct().ifEmpty { ExperimentArmType.DEFAULT_COHORT_ARMS }

        val createdRefs = mutableListOf<ExperimentArmPortfolioRef>()
        for (arm in arms) {
            val armCfg = arm.toArmConfig(
                maxBuyLimitDiscountPct = if (arm == ExperimentArmType.C1_GUARDRAIL) request.c1bMaxBuyLimitDiscountPct else null,
                limitReplaceThresholdPct = request.c1LimitReplaceThresholdPct
            )
            val pf = paperRepo.createPortfolio(
                name = "[${arm.shortCode}] $cleanGroupName",
                initialCash = request.initialCash,
                promptProfileId = request.basePromptProfileId,
                llmProfileId = if (armCfg.isCashBenchmark) null else request.llmProfileId,
                riskConfig = request.riskConfig,
                feeConfig = request.feeConfig,
                isExperimentShadow = true,
                experimentGroupId = groupId,
                experimentConfig = armCfg,
                nowIso = nowStr
            )
            createdRefs += ExperimentArmPortfolioRef(
                portfolioId = pf.id,
                name = pf.name,
                armType = arm,
                executionPolicy = armCfg.executionPolicy,
                maxBuyLimitDiscountPct = armCfg.maxBuyLimitDiscountPct
            )
        }

        return ExperimentCohortSummary(
            groupId = groupId,
            groupName = cleanGroupName,
            basePromptProfileId = request.basePromptProfileId,
            createdAt = nowStr,
            initialCash = AShareTradingRules.round2(request.initialCash.coerceIn(1_000.0, 10_000_000.0)),
            riskConfig = request.riskConfig,
            feeConfig = request.feeConfig,
            arms = createdRefs
        )
    }

    /**
     * 手动触发指定影子实验组的并行巡检与选股（所有非现金臂使用完全相同的交易日、候选上限与组级随机种子）。
     */
    suspend fun runExperimentCohortAsync(
        groupId: String,
        request: RunExperimentCohortRequest = RunExperimentCohortRequest(),
        analyticsService: PortfolioAnalyticsService,
        override: LlmRuntimeOverride = LlmRuntimeOverride(),
        triggerType: AnalysisTriggerType = AnalysisTriggerType.USER_MANUAL
    ): RunExperimentCohortResponse {
        val members = paperRepo.listExperimentPortfolios(groupId = groupId, activeOnly = true)
        require(members.isNotEmpty()) { "未找到活跃影子实验组 $groupId" }
        val now = clockProvider().withZoneSameInstant(AShareTradingCalendar.ZONE_SHANGHAI)
        val tradeDate = request.tradeDate?.trim()?.takeIf { it.isNotBlank() }
            ?: AShareTradingCalendar.latestClosedTradingDate(now).toString()
        val parsedDate = runCatching { LocalDate.parse(tradeDate) }.getOrNull()

        val started = mutableListOf<AutonomousCycleRecord>()
        val cashRefreshed = mutableListOf<String>()
        for (pf in members) {
            if (pf.experimentConfig?.isCashBenchmark == true) {
                analyticsService.refreshValuationAndSnapshot(pf.id, parsedDate)
                cashRefreshed += pf.id
            } else {
                started += submitCycleAsync(
                    request = CreateAutonomousCycleRequest(
                        portfolioId = pf.id,
                        maxCandidates = if (request.holdingsOnly) 0 else request.maxCandidates.coerceIn(1, 5),
                        tradeDate = tradeDate,
                        triggerType = triggerType,
                        holdingsOnly = request.holdingsOnly
                    ),
                    override = override
                )
            }
        }
        return RunExperimentCohortResponse(
            groupId = groupId,
            tradeDate = tradeDate,
            startedCycles = started,
            cashBenchmarkRefreshedIds = cashRefreshed
        )
    }

    /**
     * 离线固定股票池多臂历史回放（A_CLEAN / B1 / B2 / B3 / C1a / C1b / C2 / CASH_BENCHMARK）：
     * - 自动创建完全隔离的离线影子回放组，结束后自动归档为 PAUSED（不参与线上实盘自动巡检）；
     * - 严格按时间正序零未来泄漏回放，并明确附带 replayScopeDisclaimer 说明日K回放无法复现历史10:00/14:30盘中选股环境。
     */
    suspend fun runAbHistoricalReplay(
        request: AbHistoricalReplayRequest,
        analyticsService: PortfolioAnalyticsService,
        metricsService: ExperimentMetricsService,
        override: LlmRuntimeOverride = LlmRuntimeOverride()
    ): AbHistoricalReplayResponse {
        val validSymbols = request.symbols.map { it.trim() }
            .filter { AShareTradingRules.isSupportedAShare(it) }
            .distinct()
            .take(12)
        val orderedDates = request.tradeDates
            .mapNotNull { runCatching { LocalDate.parse(it.trim()) }.getOrNull() }
            .filter { AShareTradingCalendar.isTradingDay(it) }
            .distinct()
            .sorted()
            .take(30)

        require(validSymbols.isNotEmpty()) { "至少需要提供 1 只合法沪深 A 股代码" }
        require(orderedDates.isNotEmpty()) { "至少需要提供 1 个有效历史交易日" }

        val cohort = createExperimentCohort(
            CreateExperimentCohortRequest(
                groupName = "[离线回放] ${request.groupName.trim().ifBlank { "A/B/C 历史回放" }}",
                basePromptProfileId = request.basePromptProfileId,
                arms = request.arms,
                initialCash = request.initialCash,
                llmProfileId = request.llmProfileId,
                riskConfig = request.riskConfig,
                feeConfig = request.feeConfig,
                c1bMaxBuyLimitDiscountPct = request.c1bMaxBuyLimitDiscountPct,
                c1LimitReplaceThresholdPct = request.c1LimitReplaceThresholdPct
            )
        )
        val members = paperRepo.listExperimentPortfolios(groupId = cohort.groupId, activeOnly = true)
        val today = clockProvider().withZoneSameInstant(AShareTradingCalendar.ZONE_SHANGHAI).toLocalDate()
        val settleAfter = AShareTradingCalendar.nextTradingDay(orderedDates.last())
        val finalEvalDate = if (!settleAfter.isAfter(today)) settleAfter else orderedDates.last()

        for (pf in members) {
            val isCash = pf.experimentConfig?.isCashBenchmark == true
            val effectiveOverride = llmProfileResolver.resolveOverrideForPortfolio(pf, override)
            val armCode = pf.experimentConfig?.armType?.shortCode ?: "EXP"

            if (isCash) {
                for (date in orderedDates) {
                    analyticsService.refreshValuationAndSnapshot(pf.id, date)
                }
                if (!settleAfter.isAfter(today)) {
                    analyticsService.refreshValuationAndSnapshot(pf.id, settleAfter)
                }
            } else {
                for (date in orderedDates) {
                    paperTradingEngine.settlePendingOrders(pf.id, date)
                    for (sym in validSymbols) {
                        researchRunner.executeSyncForTest(
                            request = CreateAnalysisRunRequest(
                                symbol = sym,
                                stockName = sym,
                                tradeDate = date.toString(),
                                triggerType = AnalysisTriggerType.USER_MANUAL,
                                rerunReason = "A/B/C离线固定池回放($armCode)",
                                portfolioId = pf.id
                            ),
                            override = effectiveOverride
                        )
                    }
                    analyticsService.refreshValuationAndSnapshot(pf.id, date)
                    val reviewAgent = selfReviewAgent
                    if (reviewAgent != null && pf.experimentConfig?.disableSelfReviewInjection != true) {
                        runCatching {
                            reviewAgent.generateAutoReviewIfNeeded(
                                portfolioId = pf.id,
                                tradeDate = date.toString(),
                                triggerSource = "REPLAY_AUTO",
                                override = effectiveOverride
                            )
                        }
                    }
                }
                if (!settleAfter.isAfter(today)) {
                    paperTradingEngine.settlePendingOrders(pf.id, settleAfter)
                    analyticsService.refreshValuationAndSnapshot(pf.id, settleAfter)
                }
            }

            // 离线回放结束后将影子回放账户标记为 PAUSED，避免日常实盘定时调度器误跑离线回放账户
            val latestPf = paperRepo.getPortfolio(pf.id) ?: pf
            paperRepo.savePortfolio(
                latestPf.copy(
                    status = PortfolioStatus.PAUSED,
                    updatedAt = nowIso()
                )
            )
        }

        val report = metricsService.buildCohortReport(
            groupId = cohort.groupId,
            includePaused = true,
            includeARawReference = true,
            asOfDate = finalEvalDate,
            scopeNoteOverride = "离线固定股票池历史日 K 回放（仅用于验证决策信号隔离与订单执行链路，不代表历史盘中 10:00/14:30 完整选股环境）。"
        )
        return AbHistoricalReplayResponse(
            groupId = cohort.groupId,
            symbols = validSymbols,
            tradeDates = orderedDates.map { it.toString() },
            report = report
        )
    }

    /**
     * 固定股票池历史日期无未来泄漏回放对照：
     * 严格按时间正序在每个历史交易日仅读取 date <= tradeDate 的日线与指标，
     * 依次为多个对照账户独立生成决策、在下一交易日开盘真实撮合、生成收盘净值快照。
     */
    suspend fun runHistoricalPoolReplay(
        request: HistoricalReplayRequest,
        analyticsService: PortfolioAnalyticsService,
        override: LlmRuntimeOverride = LlmRuntimeOverride()
    ): HistoricalReplayResponse {
        val validSymbols = request.symbols.map { it.trim() }.filter { AShareTradingRules.isSupportedAShare(it) }.distinct().take(8)
        val orderedDates = request.tradeDates.mapNotNull { runCatching { LocalDate.parse(it.trim()) }.getOrNull() }
            .filter { AShareTradingCalendar.isTradingDay(it) }
            .distinct()
            .sorted()
            .take(15)

        require(validSymbols.isNotEmpty()) { "至少需要提供 1 只合法沪深 A 股代码" }
        require(orderedDates.isNotEmpty()) { "至少需要提供 1 个有效历史交易日" }

        val allActive = paperRepo.listActivePortfolios().ifEmpty {
            listOf(paperTradingEngine.getOrCreateActivePortfolio())
        }
        val targetPortfolios = if (request.portfolioIds.isNotEmpty()) {
            val wanted = request.portfolioIds.toSet()
            allActive.filter { it.id in wanted }
        } else {
            allActive
        }

        val summaries = mutableListOf<HistoricalReplayPortfolioSummary>()
        for (pf in targetPortfolios) {
            val resolved = PromptProfileRegistry.resolve(pf.promptProfileId, pf.customStrategyDirective)
            val effectiveOverride = llmProfileResolver.resolveOverrideForPortfolio(pf, override)
            var decisionsCount = 0
            val ordersBefore = paperRepo.listOrders(pf.id, limit = 500).size
            val fillsBefore = paperRepo.listFills(pf.id, limit = 500).size

            for (date in orderedDates) {
                // 1. 先结算此前挂单在今日开盘的成交（NEXT_SESSION_OPEN）
                paperTradingEngine.settlePendingOrders(pf.id, date)
                // 2. 在今日收盘视角（仅可见 <= date 数据）对固定股票池逐只运行该账户策略
                if (pf.promptProfileId.isQuantRuleBased && quantRunner != null) {
                    decisionsCount += quantRunner.evaluatePoolForHistoricalReplay(
                        portfolio = pf,
                        symbols = validSymbols,
                        tradeDate = date
                    )
                } else {
                    for (sym in validSymbols) {
                        val runRes = researchRunner.executeSyncForTest(
                            request = CreateAnalysisRunRequest(
                                symbol = sym,
                                stockName = sym,
                                tradeDate = date.toString(),
                                triggerType = AnalysisTriggerType.USER_MANUAL,
                                rerunReason = "多策略历史日期对照回放",
                                portfolioId = pf.id
                            ),
                            override = effectiveOverride
                        )
                        if (runRes.decision != null) decisionsCount++
                    }
                }
                // 3. 当日收盘后按 <= date 真实收盘价估值并记录快照
                analyticsService.refreshValuationAndSnapshot(pf.id, date)
            }

            // 结算最后一个回放交易日之后下一交易日可能成交的订单
            val settleAfter = AShareTradingCalendar.nextTradingDay(orderedDates.last())
            val today = clockProvider().withZoneSameInstant(AShareTradingCalendar.ZONE_SHANGHAI).toLocalDate()
            if (!settleAfter.isAfter(today)) {
                paperTradingEngine.settlePendingOrders(pf.id, settleAfter)
                analyticsService.refreshValuationAndSnapshot(pf.id, settleAfter)
            }

            val finalPf = paperRepo.getPortfolio(pf.id) ?: pf
            val snaps = paperRepo.listDailySnapshots(pf.id)
            val dd = PortfolioAnalyticsService.computeMaxDrawdownPct(
                buildList { add(finalPf.initialCash); addAll(snaps.map { it.totalAsset }) }
            )
            val retPct = if (finalPf.initialCash > 0.0) {
                AShareTradingRules.round2((finalPf.totalAsset - finalPf.initialCash) / finalPf.initialCash * 100.0)
            } else 0.0

            summaries += HistoricalReplayPortfolioSummary(
                portfolioId = finalPf.id,
                portfolioName = finalPf.name,
                promptProfileId = finalPf.promptProfileId,
                promptVersion = resolved.promptVersion,
                initialCash = finalPf.initialCash,
                endTotalAsset = finalPf.totalAsset,
                cumulativeReturnPct = retPct,
                maxDrawdownPct = dd,
                ordersCreated = (paperRepo.listOrders(pf.id, limit = 500).size - ordersBefore).coerceAtLeast(0),
                fillsExecuted = (paperRepo.listFills(pf.id, limit = 500).size - fillsBefore).coerceAtLeast(0),
                decisionsGenerated = decisionsCount
            )
        }

        return HistoricalReplayResponse(
            symbols = validSymbols,
            tradeDates = orderedDates.map { it.toString() },
            results = summaries
        )
    }

    suspend fun executeCycleSyncForTest(
        request: CreateAutonomousCycleRequest = CreateAutonomousCycleRequest(),
        override: LlmRuntimeOverride = LlmRuntimeOverride()
    ): AutonomousCycleRecord {
        val now = clockProvider().withZoneSameInstant(AShareTradingCalendar.ZONE_SHANGHAI)
        val tradeDate = request.tradeDate?.trim()?.takeIf { it.isNotBlank() }
            ?: AShareTradingCalendar.latestClosedTradingDate(now).toString()
        val portfolio = request.portfolioId?.trim()?.takeIf { it.isNotBlank() }
            ?.let { paperRepo.getPortfolio(it) }
            ?: paperTradingEngine.getOrCreateActivePortfolio()
        val resolvedProfile = PromptProfileRegistry.resolve(portfolio.promptProfileId, portfolio.customStrategyDirective)
        val effectiveOverride = llmProfileResolver.resolveOverrideForPortfolio(portfolio, override)
        val effectiveModel = effectiveOverride.modelId?.trim()?.takeIf { it.isNotBlank() } ?: config.deepSeekModel
        val cycleId = "auto_${portfolio.id.takeLast(6)}_${tradeDate}_${UUID.randomUUID().toString().take(6)}"

        if (portfolio.experimentConfig?.isCashBenchmark == true) {
            val doneNow = now.format(isoFmt)
            val cashDone = AutonomousCycleRecord(
                id = cycleId,
                portfolioId = portfolio.id,
                tradeDate = tradeDate,
                triggerType = request.triggerType,
                status = AutonomousCycleStatus.COMPLETED,
                defensiveStance = DefensiveStance.DEFENSIVE_CASH,
                marketRegimeSummary = "纯现金基准（0 委托、0 成交、0 费用，用于衡量空仓机会成本）",
                modelId = "cash-benchmark",
                promptVersion = resolvedProfile.promptVersion,
                strategyVersion = resolvedProfile.strategyVersion,
                startedAt = doneNow,
                completedAt = doneNow,
                summaryMessage = "【纯现金基准 · 0 Token】保持 100% 现金空仓，不产生任何委托或交易费用。"
            )
            paperRepo.saveAutonomousCycle(cashDone)
            return cashDone
        }

        val initial = AutonomousCycleRecord(
            id = cycleId,
            portfolioId = portfolio.id,
            tradeDate = tradeDate,
            triggerType = request.triggerType,
            status = AutonomousCycleStatus.DISCOVERING,
            modelId = effectiveModel,
            promptVersion = resolvedProfile.promptVersion,
            strategyVersion = resolvedProfile.strategyVersion,
            startedAt = now.format(isoFmt)
        )
        paperRepo.saveAutonomousCycle(initial)
        executeCycleInternal(
            initialCycle = initial,
            maxCandidates = if (request.holdingsOnly) 0 else request.maxCandidates.coerceIn(1, 5),
            override = effectiveOverride,
            holdingsOnly = request.holdingsOnly
        )
        return paperRepo.getAutonomousCycle(cycleId)!!
    }

    fun getCycle(cycleId: String): AutonomousCycleRecord? = paperRepo.getAutonomousCycle(cycleId)

    fun listCyclesForPortfolio(portfolioId: String? = null, limit: Int = 15): List<AutonomousCycleRecord> {
        val id = portfolioId?.trim()?.takeIf { it.isNotBlank() }
            ?: paperTradingEngine.getOrCreateActivePortfolio().id
        return paperRepo.listAutonomousCycles(id, limit)
    }

    private suspend fun executeCycleInternal(
        initialCycle: AutonomousCycleRecord,
        maxCandidates: Int,
        override: LlmRuntimeOverride,
        holdingsOnly: Boolean = false
    ) {
        val portfolio = paperRepo.getPortfolio(initialCycle.portfolioId)
            ?: paperTradingEngine.getOrCreateActivePortfolio()

        if (portfolio.experimentConfig?.isCashBenchmark == true) {
            paperRepo.saveAutonomousCycle(
                initialCycle.copy(
                    status = AutonomousCycleStatus.COMPLETED,
                    defensiveStance = DefensiveStance.DEFENSIVE_CASH,
                    marketRegimeSummary = "纯现金基准（0 委托、0 成交、0 费用）",
                    completedAt = nowIso(),
                    summaryMessage = "【纯现金基准 · 0 Token】保持 100% 现金空仓。"
                )
            )
            return
        }

        // 纯规则量化多因子账户直接分流至 0 Token 确定性量化引擎，不调用任何大模型
        if (portfolio.promptProfileId.isQuantRuleBased) {
            val runner = quantRunner
            if (runner == null) {
                paperRepo.saveAutonomousCycle(
                    initialCycle.copy(
                        status = AutonomousCycleStatus.FAILED,
                        completedAt = nowIso(),
                        errorMessage = "量化执行引擎未初始化",
                        summaryMessage = "量化多因子引擎未初始化"
                    )
                )
            } else {
                runner.runCycle(
                    initialCycle = initialCycle,
                    portfolio = portfolio,
                    holdingsOnly = holdingsOnly
                )
            }
            return
        }

        val resolvedProfile = PromptProfileRegistry.resolve(portfolio.promptProfileId, portfolio.customStrategyDirective)
        val openPositions = paperRepo.listPositions(portfolio.id, includeZero = false)
        val holdingSymbols = openPositions.map { it.symbol }
        val activeOpenOrders = paperRepo.listOrders(portfolio.id, limit = 100).filter {
            it.status == PaperOrderStatus.PENDING || it.status == PaperOrderStatus.PARTIALLY_FILLED
        }

        val liveTraces = mutableListOf<com.atride.asm.server.domain.DiscoveryTraceRecord>()
        try {
            // Stage 1: 全市场自主选股发现（早盘持仓风控模式下跳过选股，零 Token 消耗、避免早盘情绪追高）
            val discovery = if (holdingsOnly || maxCandidates <= 0) {
                val totalAsset = portfolio.totalAsset.coerceAtLeast(portfolio.initialCash).coerceAtLeast(1.0)
                val posValue = openPositions.sumOf { it.marketValue }
                val exposurePct = (posValue / totalAsset * 100.0).coerceIn(0.0, 100.0)
                val holdingNames = openPositions.take(4).joinToString("、") {
                    it.stockName.ifBlank { it.symbol }
                }
                val (morningStance, morningSummary) = when {
                    openPositions.isEmpty() && activeOpenOrders.isEmpty() -> {
                        DefensiveStance.DEFENSIVE_CASH to
                            "【${resolvedProfile.displayName}】早盘空仓防守（可用现金 ¥${AShareTradingRules.formatPrice(portfolio.cashBalance)}，无持仓与在途挂单），等待 14:30 尾盘主力选股窗口。"
                    }
                    openPositions.isEmpty() -> {
                        DefensiveStance.SELECTIVE_CAUTIOUS to
                            "【${resolvedProfile.displayName}】早盘当前空仓，正在复核 ${activeOpenOrders.size} 笔在途挂单（主力选股留在 14:30 尾盘）。"
                    }
                    else -> {
                        val stance = if (exposurePct >= 50.0) DefensiveStance.BALANCED_ACTIVE else DefensiveStance.SELECTIVE_CAUTIOUS
                        stance to
                            "【${resolvedProfile.displayName}】早盘持仓风控巡检：当前 ${openPositions.size} 只持仓（仓位 ${String.format(java.util.Locale.US, "%.1f", exposurePct)}%：$holdingNames），按最新盘中价逐只复核止盈/止损纪律。"
                    }
                }
                com.atride.asm.server.agent.DiscoveryAgentResult(
                    stance = morningStance,
                    marketRegimeSummary = morningSummary,
                    candidates = emptyList(),
                    traces = emptyList(),
                    proposedHypothesis = null
                )
            } else {
                discoveryAgent.discover(
                    portfolio = portfolio,
                    openPositions = openPositions,
                    tradeDate = initialCycle.tradeDate,
                    maxCandidates = maxCandidates,
                    override = override,
                    onTrace = { rec ->
                        synchronized(liveTraces) { liveTraces += rec }
                    }
                )
            }

            // 持久化 AI 自主提出的新策略假设（供下一轮历史反馈闭环读取 & App 展示）
            val hypSummary = discovery.proposedHypothesis?.let { h ->
                paperRepo.saveStrategyHypothesis(
                    StrategyHypothesisRecord(
                        id = "hyp_${portfolio.id.takeLast(6)}_${UUID.randomUUID().toString().take(8)}",
                        portfolioId = portfolio.id,
                        cycleId = initialCycle.id,
                        tradeDate = initialCycle.tradeDate,
                        observation = h.observation,
                        hypothesis = h.hypothesis,
                        expectedValidationSignal = h.expectedValidationSignal,
                        modelId = initialCycle.modelId,
                        promptVersion = initialCycle.promptVersion,
                        createdAt = nowIso()
                    )
                )
                h.hypothesis
            }

            // Stage 2: 组装深度研究列表（已有持仓巡检 ∪ 未成交挂单复审 ∪ 新筛候选股）
            data class TargetStock(val symbol: String, val name: String, val secId: String, val kind: String)

            val targets = buildList {
                openPositions.forEach { pos ->
                    add(TargetStock(pos.symbol, pos.stockName, pos.secId, kind = "HOLDING"))
                }
                activeOpenOrders.forEach { ord ->
                    if (none { it.symbol == ord.symbol }) {
                        add(TargetStock(ord.symbol, ord.stockName, "", kind = "PENDING_ORDER"))
                    }
                }
                discovery.candidates.forEach { cand ->
                    if (none { it.symbol == cand.symbol }) {
                        add(TargetStock(cand.symbol, cand.stockName, cand.secId, kind = "NEW_CANDIDATE"))
                    }
                }
            }

            if (targets.isEmpty()) {
                val stanceLabel = stanceLabel(discovery.stance)
                val emptySummary = if (holdingsOnly) {
                    "早盘持仓风控巡检：当前空仓且无在途挂单，跳过新开仓（等待 14:30 尾盘主力选股窗口）。"
                } else {
                    "姿态【$stanceLabel】：当前无持仓与在途挂单且 AI 主动选择空仓观望（0 只新候选），耐心等待更低风险机会。"
                }
                val done = initialCycle.copy(
                    status = AutonomousCycleStatus.COMPLETED,
                    defensiveStance = discovery.stance,
                    marketRegimeSummary = discovery.marketRegimeSummary,
                    holdingSymbolsChecked = holdingSymbols,
                    candidates = emptyList(),
                    discoveryTraces = discovery.traces,
                    completedAt = nowIso(),
                    proposedHypothesisSummary = hypSummary,
                    summaryMessage = emptySummary
                )
                paperRepo.saveAutonomousCycle(done)
                return
            }

            val runIdBySymbol = linkedMapOf<String, String>()
            for (t in targets) {
                val reason = when (t.kind) {
                    "HOLDING" -> "AI自主持仓巡检"
                    "PENDING_ORDER" -> "AI自主未成交挂单复审"
                    else -> "AI自主全市场选股研究"
                }
                val submitted = researchRunner.submitAsync(
                    request = CreateAnalysisRunRequest(
                        symbol = t.symbol,
                        stockName = t.name,
                        secId = t.secId,
                        tradeDate = initialCycle.tradeDate,
                        triggerType = initialCycle.triggerType,
                        rerunReason = reason,
                        portfolioId = portfolio.id
                    ),
                    override = override
                )
                runIdBySymbol[t.symbol] = submitted.run.id
            }

            val researching = initialCycle.copy(
                status = AutonomousCycleStatus.RESEARCHING,
                defensiveStance = discovery.stance,
                marketRegimeSummary = discovery.marketRegimeSummary,
                holdingSymbolsChecked = holdingSymbols,
                candidates = discovery.candidates.map { c -> c.copy(researchRunId = runIdBySymbol[c.symbol]) },
                discoveryTraces = discovery.traces,
                researchRunIds = runIdBySymbol.values.toList(),
                proposedHypothesisSummary = hypSummary,
                summaryMessage = "初筛完成（${stanceLabel(discovery.stance)}）：正在深度研究 ${holdingSymbols.size} 只持仓 + ${discovery.candidates.size} 只新候选..."
            )
            paperRepo.saveAutonomousCycle(researching)

            // 等待全部个股深度研究任务完成（多策略 + 8臂影子实验组在 thinking=max 下并发排队，给足 15 分钟汇总超时避免误标 FAILED）
            val allRunIds = runIdBySymbol.values.toList()
            val deadlineMs = System.currentTimeMillis() + 900_000L
            while (System.currentTimeMillis() < deadlineMs) {
                val activeCount = allRunIds.count { id ->
                    val st = agentRepo.getRun(id)?.status
                    st == AnalysisRunStatus.PENDING || st == AnalysisRunStatus.RUNNING
                }
                if (activeCount == 0) break
                delay(600L)
            }

            // 汇总每只股票最终决策与自动风控生成的模拟订单
            val orders = paperRepo.listOrders(portfolio.id, limit = 200)
            val orderByDecisionId = orders.associateBy { it.decisionId }

            var completedRuns = 0
            var failedRuns = 0
            var ordersCreated = 0
            var ordersRejected = 0

            val decisionByRunId = allRunIds.associateWith { runId ->
                val r = agentRepo.getRun(runId)
                if (r?.status == AnalysisRunStatus.COMPLETED) completedRuns++ else failedRuns++
                r?.resultDecisionId?.let { agentRepo.getDecision(it) }
            }

            decisionByRunId.values.filterNotNull().forEach { dec ->
                val ord = orderByDecisionId[dec.id]
                if (ord != null) {
                    when (ord.status) {
                        PaperOrderStatus.PENDING, PaperOrderStatus.FILLED, PaperOrderStatus.PARTIALLY_FILLED -> ordersCreated++
                        PaperOrderStatus.REJECTED_RISK, PaperOrderStatus.REJECTED_DATA, PaperOrderStatus.REJECTED_EXECUTION -> ordersRejected++
                        else -> Unit
                    }
                }
            }

            val enrichedCandidates = discovery.candidates.map { cand ->
                val runId = runIdBySymbol[cand.symbol]
                val dec = runId?.let { decisionByRunId[it] }
                val ord = dec?.let { orderByDecisionId[it.id] }
                cand.copy(
                    researchRunId = runId,
                    finalAction = dec?.action?.name ?: agentRepo.getRun(runId.orEmpty())?.status?.name,
                    orderStatus = ord?.status?.name,
                    orderNote = ord?.rejectReason ?: ord?.let {
                        when (it.status) {
                            PaperOrderStatus.FILLED ->
                                "${it.side.name} 已成交 ${it.filledQuantity}股 @ ¥${AShareTradingRules.formatPrice(it.executedPrice ?: it.expectedPrice)}"
                            PaperOrderStatus.PARTIALLY_FILLED ->
                                "${it.side.name} 部分成交 ${it.filledQuantity}/${it.requestedQuantity}股 @ ¥${AShareTradingRules.formatPrice(it.executedPrice ?: it.expectedPrice)}"
                            else -> {
                                val modeTag = when (it.orderType) {
                                    com.atride.asm.server.domain.OrderType.LIVE_INTRADAY -> "盘中实时挂单"
                                    com.atride.asm.server.domain.OrderType.LIMIT -> "限价 ¥${AShareTradingRules.formatPrice(it.limitPrice ?: it.expectedPrice)}"
                                    com.atride.asm.server.domain.OrderType.NEXT_SESSION_OPEN -> "次日开盘 ${it.effectiveTradeDate}"
                                }
                                "${it.side.name} ${it.requestedQuantity}股 ($modeTag)"
                            }
                        }
                    }
                )
            }

            val finalStatus = when {
                failedRuns == 0 -> AutonomousCycleStatus.COMPLETED
                completedRuns > 0 -> AutonomousCycleStatus.PARTIAL_FAILED
                else -> AutonomousCycleStatus.FAILED
            }

            val summary = buildString {
                if (holdingsOnly) {
                    val actionDigest = targets.take(4).mapNotNull { t ->
                        val dec = runIdBySymbol[t.symbol]?.let { decisionByRunId[it] } ?: return@mapNotNull null
                        val label = t.name.ifBlank { t.symbol }
                        "$label→${dec.action.name}"
                    }.joinToString("、")
                    append("早盘持仓巡检 · 复核 ${targets.size} 只")
                    if (actionDigest.isNotBlank()) append("（$actionDigest）")
                } else {
                    append("姿态【${stanceLabel(discovery.stance)}】· ")
                    append("巡检持仓 ${holdingSymbols.size} 只，自主选股 ${enrichedCandidates.size} 只")
                    append("（完成 $completedRuns/${allRunIds.size}）")
                }
                if (ordersCreated > 0) append(" · 生成委托 $ordersCreated 笔")
                if (ordersRejected > 0) append(" · 风控拦截 $ordersRejected 笔")
                if (ordersCreated == 0 && ordersRejected == 0) append(" · 本轮保持观望未下单")
            }

            paperRepo.saveAutonomousCycle(
                researching.copy(
                    status = finalStatus,
                    candidates = enrichedCandidates,
                    ordersCreatedCount = ordersCreated,
                    ordersRejectedCount = ordersRejected,
                    completedAt = nowIso(),
                    summaryMessage = summary
                )
            )

            // 自主周期完成后，后台自动触发幂等自我复盘（早盘仅风控巡检不提前打断复盘，留待 14:30/15:10 完整复盘）
            if (!holdingsOnly && selfReviewAgent != null && finalStatus != AutonomousCycleStatus.FAILED) {
                scope.launch {
                    runCatching {
                        selfReviewAgent.generateAutoReviewIfNeeded(
                            portfolioId = portfolio.id,
                            tradeDate = initialCycle.tradeDate,
                            triggerSource = "POST_CYCLE_AUTO",
                            override = override
                        )
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            paperRepo.saveAutonomousCycle(
                initialCycle.copy(
                    status = AutonomousCycleStatus.FAILED,
                    holdingSymbolsChecked = holdingSymbols,
                    discoveryTraces = synchronized(liveTraces) { liveTraces.toList() },
                    completedAt = nowIso(),
                    errorMessage = (e.message ?: e::class.simpleName ?: "自主选股执行异常").take(260),
                    summaryMessage = "自主选股任务失败：${(e.message ?: "执行异常").take(120)}"
                )
            )
        }
    }

    private fun stanceLabel(stance: DefensiveStance): String = when (stance) {
        DefensiveStance.DEFENSIVE_CASH -> "空仓防守"
        DefensiveStance.SELECTIVE_CAUTIOUS -> "谨慎精选"
        DefensiveStance.BALANCED_ACTIVE -> "稳健参与"
    }
}
