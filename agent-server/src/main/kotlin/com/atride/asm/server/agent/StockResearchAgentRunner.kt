package com.atride.asm.server.agent

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.features.eventHandler.feature.EventHandler
import ai.koog.prompt.executor.clients.LLMClient
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import com.atride.asm.server.config.ServerConfig
import com.atride.asm.server.domain.AShareTradingCalendar
import com.atride.asm.server.domain.AgentDecisionValidator
import com.atride.asm.server.domain.AgentVersions
import com.atride.asm.server.domain.AnalysisRunDetailResponse
import com.atride.asm.server.domain.AnalysisRunRecord
import com.atride.asm.server.domain.AnalysisRunStatus
import com.atride.asm.server.domain.AnalysisTriggerType
import com.atride.asm.server.domain.CreateAnalysisRunRequest
import com.atride.asm.server.domain.DecisionInputSnapshotRecord
import com.atride.asm.server.domain.DecisionValidationStatus
import com.atride.asm.server.domain.LlmPricingEstimator
import com.atride.asm.server.domain.LlmProviderDialect
import com.atride.asm.server.market.AnnouncementRadarService
import com.atride.asm.server.market.MarketDataGateway
import com.atride.asm.server.market.RunScopedMarketCache
import com.atride.asm.server.market.hithink.HithinkEnrichmentService
import com.atride.asm.server.storage.AgentRepository
import com.atride.asm.server.storage.MarketBarCacheStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

data class LlmRuntimeOverride(
    val apiKey: String? = null,
    val baseUrl: String? = null,
    val modelId: String? = null,
    val enableThinking: Boolean? = null,
    val reasoningEffort: String? = null,
    val dialect: LlmProviderDialect? = null,
    val profileId: String? = null
)

fun interface LlmClientFactory {
    fun create(
        apiKey: String,
        baseUrl: String,
        modelId: String,
        enableThinking: Boolean
    ): Pair<LLMClient, LLModel>

    fun create(
        apiKey: String,
        baseUrl: String,
        modelId: String,
        enableThinking: Boolean,
        reasoningEffort: String
    ): Pair<LLMClient, LLModel> = create(apiKey, baseUrl, modelId, enableThinking)

    fun create(
        apiKey: String,
        baseUrl: String,
        modelId: String,
        enableThinking: Boolean,
        reasoningEffort: String,
        dialect: LlmProviderDialect?
    ): Pair<LLMClient, LLModel> = create(apiKey, baseUrl, modelId, enableThinking, reasoningEffort)
}

/**
 * 异步 Agent 任务编排器：
 * - POST 创建任务立即落库 PENDING 并返回 runId（不阻塞 HTTP 连接）；
 * - 后台受并发信号量保护运行 Koog `AIAgent`；
 * - 严格执行收盘校验、幂等控制、工具调用上限、最大迭代轮数、总超时与 Token 统计；
 * - 结束后冻结保存 `DecisionInputSnapshotRecord` 并通过确定性 `AgentDecisionValidator` 核验后落库 `StockDecisionRecord`。
 */
class StockResearchAgentRunner(
    private val config: ServerConfig,
    private val marketGateway: MarketDataGateway,
    private val repository: AgentRepository,
    private val llmClientFactory: LlmClientFactory = DeepSeekKoogLLMClient.defaultFactory(),
    private val clockProvider: () -> ZonedDateTime = { AShareTradingCalendar.nowShanghai() },
    private val promptVersion: String = AgentVersions.PROMPT_VERSION,
    private val strategyVersion: String = AgentVersions.STRATEGY_VERSION,
    private val portfolioReadPort: PaperPortfolioReadPort? = null,
    private val announcementService: AnnouncementRadarService? = null,
    private val hithinkService: HithinkEnrichmentService? = null,
    private val barCacheStore: MarketBarCacheStore? = null,
    private val onValidatedDecision: (suspend (com.atride.asm.server.domain.StockDecisionRecord, String?) -> Unit)? = null
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val concurrencyGate = Semaphore(config.maxConcurrentRuns)
    private val isoFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ssXXX")
    private val json = Json { encodeDefaults = true }

    /**
     * 异步提交分析任务：命中幂等时直接返回已有 COMPLETED Run；否则落库 PENDING 并立即返回 runId。
     */
    fun submitAsync(
        request: CreateAnalysisRunRequest,
        override: LlmRuntimeOverride = LlmRuntimeOverride()
    ): AnalysisRunDetailResponse {
        val now = clockProvider()
        val symbol = request.symbol.trim()
        val tradeDate = request.tradeDate?.trim()?.takeIf { it.isNotBlank() }
            ?: AShareTradingCalendar.latestClosedTradingDate(now).toString()

        val targetPortfolio = resolvePortfolio(request.portfolioId)
        val resolvedProfile = targetPortfolio?.let { PromptProfileRegistry.resolve(it.promptProfileId, it.customStrategyDirective) }
        val effectivePromptVersion = resolvedProfile?.promptVersion ?: promptVersion
        val effectiveStrategyVersion = resolvedProfile?.strategyVersion ?: strategyVersion

        val effectiveModel = override.modelId?.trim()?.takeIf { it.isNotBlank() } ?: config.deepSeekModel
        val effectiveThinking = override.enableThinking ?: config.deepSeekThinking
        val effectiveReasoningEffort = if (effectiveThinking) {
            DeepSeekKoogLLMClient.normalizeReasoningEffort(override.reasoningEffort ?: config.deepSeekReasoningEffort)
        } else {
            "none"
        }
        val idempotencyKey = buildIdempotencyKey(
            portfolioId = request.portfolioId,
            symbol = symbol,
            tradeDate = tradeDate,
            now = now,
            effectivePromptVersion = effectivePromptVersion,
            effectiveModelId = effectiveModel,
            triggerType = request.triggerType
        )

        if (request.triggerType == AnalysisTriggerType.DAILY_AUTO) {
            val existing = repository.findCompletedRunByIdempotencyKey(idempotencyKey)
            if (existing != null) {
                return getRunDetail(existing.id)!!.copy(wasIdempotentHit = true)
            }
        }

        val runId = "run_${symbol}_${tradeDate}_${UUID.randomUUID().toString().take(8)}"
        val initialRun = AnalysisRunRecord(
            id = runId,
            symbol = symbol,
            stockName = request.stockName.trim().ifBlank { symbol },
            tradeDate = tradeDate,
            portfolioId = request.portfolioId,
            triggerType = request.triggerType,
            status = AnalysisRunStatus.PENDING,
            agentId = AgentVersions.AGENT_ID,
            modelId = effectiveModel,
            promptVersion = effectivePromptVersion,
            toolSchemaVersion = AgentVersions.TOOL_SCHEMA_VERSION,
            strategyVersion = effectiveStrategyVersion,
            startedAt = now.withZoneSameInstant(AShareTradingCalendar.ZONE_SHANGHAI).format(isoFmt),
            idempotencyKey = idempotencyKey,
            rerunReason = request.rerunReason?.trim()?.takeIf { it.isNotBlank() },
            enableThinking = effectiveThinking,
            reasoningEffort = effectiveReasoningEffort,
            experimentGroupId = targetPortfolio?.experimentGroupId,
            experimentArm = targetPortfolio?.experimentConfig?.armType?.shortCode
        )
        repository.saveRun(initialRun)

        scope.launch {
            executeRunInternal(
                run = initialRun,
                secIdHint = request.secId.trim(),
                override = override
            )
        }

        return AnalysisRunDetailResponse(run = initialRun, toolTraces = emptyList())
    }

    /**
     * 供测试直接同步执行完整单次 Agent 任务（走与异步任务 100% 相同的核心执行链路）。
     */
    suspend fun executeSyncForTest(
        request: CreateAnalysisRunRequest,
        override: LlmRuntimeOverride = LlmRuntimeOverride()
    ): AnalysisRunDetailResponse {
        val now = clockProvider()
        val symbol = request.symbol.trim()
        val tradeDate = request.tradeDate?.trim()?.takeIf { it.isNotBlank() }
            ?: AShareTradingCalendar.latestClosedTradingDate(now).toString()
        val targetPortfolio = resolvePortfolio(request.portfolioId)
        val resolvedProfile = targetPortfolio?.let { PromptProfileRegistry.resolve(it.promptProfileId, it.customStrategyDirective) }
        val effectivePromptVersion = resolvedProfile?.promptVersion ?: promptVersion
        val effectiveStrategyVersion = resolvedProfile?.strategyVersion ?: strategyVersion
        val effectiveModel = override.modelId?.trim()?.takeIf { it.isNotBlank() } ?: config.deepSeekModel
        val effectiveThinking = override.enableThinking ?: config.deepSeekThinking
        val effectiveReasoningEffort = if (effectiveThinking) {
            DeepSeekKoogLLMClient.normalizeReasoningEffort(override.reasoningEffort ?: config.deepSeekReasoningEffort)
        } else {
            "none"
        }
        val idempotencyKey = buildIdempotencyKey(
            portfolioId = request.portfolioId,
            symbol = symbol,
            tradeDate = tradeDate,
            now = now,
            effectivePromptVersion = effectivePromptVersion,
            effectiveModelId = effectiveModel,
            triggerType = request.triggerType
        )

        if (request.triggerType == AnalysisTriggerType.DAILY_AUTO) {
            val existing = repository.findCompletedRunByIdempotencyKey(idempotencyKey)
            if (existing != null) {
                return getRunDetail(existing.id)!!.copy(wasIdempotentHit = true)
            }
        }

        val runId = "run_${symbol}_${tradeDate}_${UUID.randomUUID().toString().take(8)}"
        val initialRun = AnalysisRunRecord(
            id = runId,
            symbol = symbol,
            stockName = request.stockName.trim().ifBlank { symbol },
            tradeDate = tradeDate,
            portfolioId = request.portfolioId,
            triggerType = request.triggerType,
            status = AnalysisRunStatus.PENDING,
            agentId = AgentVersions.AGENT_ID,
            modelId = effectiveModel,
            promptVersion = effectivePromptVersion,
            toolSchemaVersion = AgentVersions.TOOL_SCHEMA_VERSION,
            strategyVersion = effectiveStrategyVersion,
            startedAt = now.withZoneSameInstant(AShareTradingCalendar.ZONE_SHANGHAI).format(isoFmt),
            idempotencyKey = idempotencyKey,
            rerunReason = request.rerunReason?.trim()?.takeIf { it.isNotBlank() },
            enableThinking = effectiveThinking,
            reasoningEffort = effectiveReasoningEffort,
            experimentGroupId = targetPortfolio?.experimentGroupId,
            experimentArm = targetPortfolio?.experimentConfig?.armType?.shortCode
        )
        repository.saveRun(initialRun)
        executeRunInternal(initialRun, request.secId.trim(), override)
        return getRunDetail(runId)!!
    }

    fun getRunDetail(runId: String): AnalysisRunDetailResponse? {
        val run = repository.getRun(runId) ?: return null
        val traces = repository.listToolTraces(runId)
        val decision = run.resultDecisionId?.let { repository.getDecision(it) }
        val snapshot = decision?.inputSnapshotId?.takeIf { it.isNotBlank() }?.let { repository.getInputSnapshot(it) }
        return AnalysisRunDetailResponse(
            run = run,
            toolTraces = traces,
            decision = decision,
            inputSnapshot = snapshot
        )
    }

    private suspend fun executeRunInternal(
        run: AnalysisRunRecord,
        secIdHint: String,
        override: LlmRuntimeOverride
    ) = concurrencyGate.withPermit {
        val startMs = System.currentTimeMillis()
        val now = clockProvider()
        val runningRun = run.copy(status = AnalysisRunStatus.RUNNING)
        repository.saveRun(runningRun)

        fun finishFailure(
            status: AnalysisRunStatus,
            errorCode: String,
            errorMessage: String,
            iterations: Int = 0,
            toolCalls: Int = 0,
            inputTokens: Int = 0,
            outputTokens: Int = 0,
            totalTokens: Int = 0
        ) {
            val completedAt = clockProvider().withZoneSameInstant(AShareTradingCalendar.ZONE_SHANGHAI).format(isoFmt)
            val cost = LlmPricingEstimator.estimate(run.modelId, inputTokens, outputTokens)
            repository.saveRun(
                runningRun.copy(
                    status = status,
                    completedAt = completedAt,
                    durationMs = (System.currentTimeMillis() - startMs).coerceAtLeast(0L),
                    iterationCount = iterations,
                    toolCallCount = toolCalls,
                    inputTokens = inputTokens,
                    outputTokens = outputTokens,
                    totalTokens = totalTokens,
                    costEstimateCny = cost.cny,
                    costEstimateUsd = cost.usd,
                    errorCode = errorCode,
                    errorMessage = errorMessage
                )
            )
        }

        // 1. A 股代码基本合法性校验（V1 仅支持沪深 6 位 A 股）
        if (!A_SHARE_SYMBOL_REGEX.matches(run.symbol)) {
            finishFailure(
                status = AnalysisRunStatus.FAILED,
                errorCode = "UNSUPPORTED_SYMBOL",
                errorMessage = "V1 Agent 仅支持沪深 6 位 A 股代码，收到：${run.symbol}"
            )
            return@withPermit
        }

        // 2. 收盘日期校验（严禁在交易时段尚未收盘时执行当日正式日线分析）
        val parsedDate = runCatching { LocalDate.parse(run.tradeDate) }.getOrNull()
        if (parsedDate == null || !AShareTradingCalendar.isDailyDataClosed(parsedDate, now)) {
            finishFailure(
                status = AnalysisRunStatus.FAILED,
                errorCode = "MARKET_NOT_CLOSED",
                errorMessage = "目标交易日 ${run.tradeDate} 非有效交易日或尚未确认收盘（需 15:05 Asia/Shanghai 后）。"
            )
            return@withPermit
        }

        // 3. 解析有效 API 配置（绝不将 Key 写入 Trace 或数据库）
        val effectiveApiKey = if (config.allowClientKeyOverride) {
            override.apiKey?.trim()?.takeIf { it.isNotBlank() } ?: config.deepSeekApiKey
        } else {
            config.deepSeekApiKey
        }
        val effectiveBaseUrl = if (config.allowClientKeyOverride) {
            override.baseUrl?.trim()?.takeIf { it.isNotBlank() } ?: config.deepSeekBaseUrl
        } else {
            config.deepSeekBaseUrl
        }
        val effectiveModel = run.modelId
        val effectiveThinking = override.enableThinking ?: run.enableThinking ?: config.deepSeekThinking
        val effectiveReasoningEffort = DeepSeekKoogLLMClient.normalizeReasoningEffort(
            override.reasoningEffort ?: run.reasoningEffort?.takeUnless { it == "none" } ?: config.deepSeekReasoningEffort
        )
        val persistedReasoningEffort = if (effectiveThinking) effectiveReasoningEffort else "none"

        val targetPortfolio = resolvePortfolio(run.portfolioId)
        val expCfg = targetPortfolio?.experimentConfig
        val cachedGateway = RunScopedMarketCache(
            delegate = marketGateway,
            barCacheStore = barCacheStore,
            closedTargetDate = run.tradeDate
        )
        val toolCtx = ToolExecutionContext(
            runId = run.id,
            targetSymbol = run.symbol,
            targetStockName = run.stockName,
            secIdHint = secIdHint,
            targetTradeDate = run.tradeDate,
            maxToolCalls = config.maxToolCalls,
            toolTimeoutMs = config.toolTimeoutMs,
            repository = repository,
            targetPortfolioId = run.portfolioId,
            clockProvider = clockProvider,
            objectiveMarketToolsOnly = expCfg?.objectiveMarketToolsOnly == true,
            disableSelfReviewInjection = expCfg?.disableSelfReviewInjection == true,
            isExperimentShadow = targetPortfolio?.isExperimentShadow == true
        )

        val resolvedProfile = targetPortfolio?.let { PromptProfileRegistry.resolve(it.promptProfileId, it.customStrategyDirective) }
        val activeSystemPrompt = resolvedProfile?.researchSystemPrompt?.takeIf { it.isNotBlank() } ?: AGENT_SYSTEM_PROMPT

        val toolRegistry = StockResearchToolFactory.createToolRegistry(
            context = toolCtx,
            marketGateway = cachedGateway,
            repository = repository,
            portfolioReadPort = portfolioReadPort,
            announcementService = announcementService,
            hithinkService = hithinkService
        )

        val llmCalls = AtomicInteger(0)
        val inTokens = AtomicInteger(0)
        val outTokens = AtomicInteger(0)
        val totalTokens = AtomicInteger(0)
        val resolvedModelRef = java.util.concurrent.atomic.AtomicReference<String?>(null)

        val (llmClient, llModel) = llmClientFactory.create(
            apiKey = effectiveApiKey,
            baseUrl = effectiveBaseUrl,
            modelId = effectiveModel,
            enableThinking = effectiveThinking,
            reasoningEffort = effectiveReasoningEffort,
            dialect = override.dialect
        )
        val promptExecutor = PromptExecutor.builder()
            .addClient(llmClient)
            .build()

        // Koog singleRunStrategy 每轮工具调用占 2 个图节点步数，确保图节点步数上限不早于工具预算提前截断
        val koogGraphStepBudget = maxOf(config.maxIterations, config.maxToolCalls * 2 + 8)
        val agent = AIAgent.builder()
            .promptExecutor(promptExecutor)
            .llmModel(llModel)
            .toolRegistry(toolRegistry)
            .systemPrompt(activeSystemPrompt)
            .maxIterations(koogGraphStepBudget)
            .install(EventHandler) { eventConfig ->
                eventConfig.onLLMCallStarting { _ ->
                    if (toolCtx.budgetExceeded) {
                        throw ToolBudgetExceededException(config.maxToolCalls)
                    }
                }
                eventConfig.onLLMCallCompleted { event ->
                    llmCalls.incrementAndGet()
                    val meta = event.response?.metaInfo
                    if (meta != null) {
                        meta.modelId?.trim()?.takeIf { it.isNotBlank() }?.let { resolvedModelRef.set(it) }
                        inTokens.addAndGet(meta.inputTokensCount ?: 0)
                        outTokens.addAndGet(meta.outputTokensCount ?: 0)
                        val t = meta.totalTokensCount ?: ((meta.inputTokensCount ?: 0) + (meta.outputTokensCount ?: 0))
                        totalTokens.addAndGet(t)
                    }
                }
            }
            .build()

        val initialGoal = buildInitialAgentPrompt(
            run = run,
            disableSelfReviewInjection = expCfg?.disableSelfReviewInjection == true
        )

        try {
            val rawFinalOutput = withTimeout(config.runTimeoutMs) {
                agent.run(initialGoal)
            }

            if (toolCtx.budgetExceeded) {
                throw ToolBudgetExceededException(config.maxToolCalls)
            }

            // 检查 Token 预算是否超限
            if (totalTokens.get() > config.maxTotalTokens) {
                finishFailure(
                    status = AnalysisRunStatus.LIMIT_EXCEEDED,
                    errorCode = "TOKEN_BUDGET_EXCEEDED",
                    errorMessage = "Token 消耗 (${totalTokens.get()}) 超过预算上限 (${config.maxTotalTokens})",
                    iterations = llmCalls.get(),
                    toolCalls = toolCtx.toolCallCount,
                    inputTokens = inTokens.get(),
                    outputTokens = outTokens.get(),
                    totalTokens = totalTokens.get()
                )
                return@withPermit
            }

            // 4. 冻结保存当次 Agent 实际用到的时点快照（防止历史回溯未来数据泄漏）
            val snapshotId = "snap_${run.symbol}_${run.tradeDate}_${UUID.randomUUID().toString().take(8)}"
            val nowDone = clockProvider()
            val doneStr = nowDone.withZoneSameInstant(AShareTradingCalendar.ZONE_SHANGHAI).format(isoFmt)
            val obsMarket = toolCtx.observedMarketSnapshot
            val obsIndicators = toolCtx.observedIndicators
            val obsBenchmark = toolCtx.observedBenchmark
            val obsAnnouncements = toolCtx.observedAnnouncements
            val obsFundamentals = toolCtx.observedHithinkFundamentals
            val actualResolvedModel = resolvedModelRef.get() ?: effectiveModel
            val unavailable = buildList {
                if (!obsFundamentals) add("fundamentals")
                if (obsAnnouncements == null) add("announcements")
                add("news")
                if (obsBenchmark == null) add("benchmark")
            }.distinct()

            val frozenSnapshot = DecisionInputSnapshotRecord(
                id = snapshotId,
                analysisRunId = run.id,
                symbol = run.symbol,
                tradeDate = run.tradeDate,
                dataAsOf = obsMarket?.dataAsOf ?: "${run.tradeDate} 15:00:00+08:00",
                fetchedAt = obsMarket?.fetchedAt ?: doneStr,
                rawMarketSnapshotJson = obsMarket?.let { json.encodeToString(it) },
                dailyBarsRange = toolCtx.observedBarsRange,
                indicatorSnapshotJson = obsIndicators?.let { json.encodeToString(it) },
                benchmarkSnapshotJson = obsBenchmark?.let { json.encodeToString(it) },
                dataSourcesUsed = toolCtx.dataSourcesUsed,
                unavailableSources = unavailable,
                dataQualityJson = """{"marketQuality":"${obsMarket?.dataQuality ?: "MISSING"}","toolCallCount":${toolCtx.toolCallCount},"announcementsChecked":${obsAnnouncements != null},"fundamentalsChecked":$obsFundamentals}""",
                createdAt = doneStr
            )
            repository.saveInputSnapshot(frozenSnapshot)

            // 5. 确定性后置校验并落库正式 StockDecisionRecord
            val decision = AgentDecisionValidator.validateAndBuild(
                rawOutput = rawFinalOutput,
                runId = run.id,
                symbol = run.symbol,
                stockName = run.stockName,
                tradeDate = run.tradeDate,
                observedMarket = obsMarket,
                observedIndicators = obsIndicators,
                observedBenchmark = obsBenchmark,
                inputSnapshotId = snapshotId,
                toolTraceIds = toolCtx.traces.map { it.id },
                dataSourcesUsed = toolCtx.dataSourcesUsed,
                modelId = effectiveModel,
                promptVersion = run.promptVersion,
                toolSchemaVersion = AgentVersions.TOOL_SCHEMA_VERSION,
                strategyVersion = run.strategyVersion,
                triggerType = run.triggerType,
                rerunReason = run.rerunReason,
                now = nowDone,
                observedAnnouncements = obsAnnouncements,
                observedHithinkFundamentals = obsFundamentals,
                enableThinking = effectiveThinking,
                reasoningEffort = persistedReasoningEffort,
                resolvedModelId = actualResolvedModel,
                experimentGroupId = targetPortfolio?.experimentGroupId,
                experimentArm = targetPortfolio?.experimentConfig?.armType?.shortCode
            ).copy(portfolioId = run.portfolioId)
            repository.saveDecisionAsLatestForDate(decision)

            // 6. 若决策通过确定性校验，外层业务服务自动触发模拟交易风控与委托流程（Agent 绝不直接改账户）
            if (decision.validationStatus == DecisionValidationStatus.VALID) {
                runCatching { onValidatedDecision?.invoke(decision, run.portfolioId) }
            }

            val finalRunStatus = if (decision.validationStatus == DecisionValidationStatus.VALID) {
                AnalysisRunStatus.COMPLETED
            } else {
                AnalysisRunStatus.FAILED
            }

            val cost = LlmPricingEstimator.estimate(effectiveModel, inTokens.get(), outTokens.get())
            repository.saveRun(
                runningRun.copy(
                    stockName = decision.stockName,
                    status = finalRunStatus,
                    completedAt = doneStr,
                    durationMs = (System.currentTimeMillis() - startMs).coerceAtLeast(0L),
                    iterationCount = llmCalls.get(),
                    toolCallCount = toolCtx.toolCallCount,
                    inputTokens = inTokens.get(),
                    outputTokens = outTokens.get(),
                    totalTokens = totalTokens.get(),
                    costEstimateCny = cost.cny,
                    costEstimateUsd = cost.usd,
                    resultDecisionId = decision.id,
                    errorCode = if (decision.errorMessage != null) decision.validationStatus.name else null,
                    errorMessage = decision.errorMessage,
                    enableThinking = effectiveThinking,
                    reasoningEffort = persistedReasoningEffort,
                    resolvedModelId = actualResolvedModel,
                    experimentGroupId = targetPortfolio?.experimentGroupId,
                    experimentArm = targetPortfolio?.experimentConfig?.armType?.shortCode
                )
            )
        } catch (e: ToolBudgetExceededException) {
            finishFailure(
                status = AnalysisRunStatus.LIMIT_EXCEEDED,
                errorCode = "TOOL_BUDGET_EXCEEDED",
                errorMessage = e.message ?: "工具调用超限",
                iterations = llmCalls.get(),
                toolCalls = toolCtx.toolCallCount,
                inputTokens = inTokens.get(),
                outputTokens = outTokens.get(),
                totalTokens = totalTokens.get()
            )
        } catch (e: TimeoutCancellationException) {
            finishFailure(
                status = AnalysisRunStatus.INCOMPLETE,
                errorCode = "RUN_TIMEOUT",
                errorMessage = "Agent 任务执行超时（上限 ${config.runTimeoutMs / 1000} 秒）",
                iterations = llmCalls.get(),
                toolCalls = toolCtx.toolCallCount,
                inputTokens = inTokens.get(),
                outputTokens = outTokens.get(),
                totalTokens = totalTokens.get()
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (toolCtx.budgetExceeded || e.cause is ToolBudgetExceededException) {
                finishFailure(
                    status = AnalysisRunStatus.LIMIT_EXCEEDED,
                    errorCode = "TOOL_BUDGET_EXCEEDED",
                    errorMessage = "工具调用次数超过单次任务上限（最多 ${config.maxToolCalls} 次）",
                    iterations = llmCalls.get(),
                    toolCalls = toolCtx.toolCallCount,
                    inputTokens = inTokens.get(),
                    outputTokens = outTokens.get(),
                    totalTokens = totalTokens.get()
                )
                return@withPermit
            }
            val rawMsg = e.message ?: e::class.simpleName ?: "Agent 执行异常"
            val isLimit = rawMsg.contains("iteration", ignoreCase = true) || rawMsg.contains("max", ignoreCase = true)
            finishFailure(
                status = if (isLimit) AnalysisRunStatus.LIMIT_EXCEEDED else AnalysisRunStatus.FAILED,
                errorCode = if (isLimit) "MAX_ITERATIONS_EXCEEDED" else "AGENT_EXECUTION_ERROR",
                errorMessage = rawMsg.take(300),
                iterations = llmCalls.get(),
                toolCalls = toolCtx.toolCallCount,
                inputTokens = inTokens.get(),
                outputTokens = outTokens.get(),
                totalTokens = totalTokens.get()
            )
        } finally {
            runCatching { agent.close() }
            runCatching { promptExecutor.close() }
            runCatching { llmClient.close() }
        }
    }

    private fun resolvePortfolio(portfolioId: String?): com.atride.asm.server.domain.PaperPortfolioRecord? {
        val port = portfolioReadPort ?: return null
        return if (!portfolioId.isNullOrBlank()) port.getPortfolioById(portfolioId) else port.getActivePortfolio()
    }

    private fun resolveProfileForPortfolio(portfolioId: String?): ResolvedPromptProfile? {
        return resolvePortfolio(portfolioId)?.let { PromptProfileRegistry.resolve(it.promptProfileId, it.customStrategyDirective) }
    }

    private fun resolveLatestReviewForPortfolio(portfolioId: String?): SelfReviewMemoryItem? {
        val port = portfolioReadPort ?: return null
        val pf = if (!portfolioId.isNullOrBlank()) port.getPortfolioById(portfolioId) else port.getActivePortfolio()
        return pf?.let { port.getLatestSelfReview(it.id) }
    }

    internal fun resolveSessionIdempotencySlot(
        now: ZonedDateTime,
        tradeDate: String
    ): String {
        val sh = now.withZoneSameInstant(AShareTradingCalendar.ZONE_SHANGHAI)
        val todayStr = sh.toLocalDate().toString()
        val latestClosedStr = AShareTradingCalendar.latestClosedTradingDate(sh).toString()
        val session = AShareTradingCalendar.currentSession(sh)
        return if (tradeDate == latestClosedStr && (
                session == AShareTradingCalendar.MarketSession.CONTINUOUS_AM ||
                    session == AShareTradingCalendar.MarketSession.LUNCH_BREAK ||
                    session == AShareTradingCalendar.MarketSession.CONTINUOUS_PM
                )
        ) {
            "$todayStr:${session.name}"
        } else {
            "$tradeDate:EOD"
        }
    }

    internal fun buildIdempotencyKey(
        portfolioId: String?,
        symbol: String,
        tradeDate: String,
        now: ZonedDateTime,
        effectivePromptVersion: String,
        effectiveModelId: String,
        triggerType: AnalysisTriggerType
    ): String {
        val sessionSlot = resolveSessionIdempotencySlot(now = now, tradeDate = tradeDate)
        return "${portfolioId.orEmpty()}:$symbol:$tradeDate:$sessionSlot:$effectivePromptVersion:$effectiveModelId:${AgentVersions.TOOL_SCHEMA_VERSION}:${triggerType.name}"
    }

    private fun buildInitialAgentPrompt(
        run: AnalysisRunRecord,
        disableSelfReviewInjection: Boolean = false
    ): String = buildString {
        appendLine("【研究任务元数据】")
        appendLine("- analysisRunId: ${run.id}")
        appendLine("- symbol: ${run.symbol}")
        appendLine("- stockName: ${run.stockName}")
        appendLine("- tradeDate: ${run.tradeDate}")
        appendLine("- portfolioId: ${run.portfolioId ?: "default"}")
        appendLine("- strategyVersion: ${run.strategyVersion}")
        appendLine("- promptVersion: ${run.promptVersion}")
        val hithinkOn = hithinkService?.isEnabled() == true
        appendLine(
            if (hithinkOn) {
                "- analysisScope: 技术面 + 公司公告排雷 + 同花顺基本面/估值增强（可调用 `get_announcements` 与 `get_hithink_fundamentals`）"
            } else {
                "- analysisScope: 技术面 + 公司公告排雷（可调用 `get_announcements`；仍无完整财报财务细节与实时新闻）"
            }
        )
        val latestReview = if (disableSelfReviewInjection) null else resolveLatestReviewForPortfolio(run.portfolioId)
        val activeRules = latestReview?.nextSessionRules?.filter { it.isNotBlank() }?.take(3).orEmpty()
        if (activeRules.isNotEmpty()) {
            appendLine()
            appendLine("【你上一次复盘（${latestReview!!.tradeDate}）留给自己的交易纪律（软约束）】")
            activeRules.forEachIndexed { idx, rule ->
                appendLine("${idx + 1}. $rule")
            }
            appendLine("（注：原则上应遵守你此前为自己定下的纪律以保持执行连贯性；若今日该股的真实数据与结构充分证明某条纪律不适用，允许偏离，但请在 summary 或 evidence 中简要说明破例依据。）")
        }
        appendLine()
        appendLine("【任务目标】")
        appendLine("请自主调用注册给你的只读工具研究该股票在 ${run.tradeDate} 收盘后的真实市场数据、近期公告风险与你所在账户的状态：")
        appendLine("1. 必须先调用 `get_market_snapshot` 核实原始未复权收盘价与交易状态；若缺失或停牌直接输出 `INSUFFICIENT_DATA`；")
        appendLine(
            if (hithinkService?.isEnabled() == true) {
                "2. 之后完全由你自主决定分析方法与要调用的工具（`get_technical_indicators`、`get_daily_bars`、`get_benchmark_context`、`get_announcements`、`get_hithink_fundamentals`、`get_paper_position`、`get_portfolio_summary`、`get_decision_history`、`get_performance_feedback`、`get_strategy_config`）；准备给出 BUY 或评估持仓风控前建议调用 `get_announcements` 排查近 14 日立案/退市/减持/预亏公告，并可按需调用 `get_hithink_fundamentals` 核查标准估值、最新季报与异动原因；"
            } else {
                "2. 之后完全由你自主决定分析方法与要调用的工具（`get_technical_indicators`、`get_daily_bars`、`get_benchmark_context`、`get_announcements`、`get_paper_position`、`get_portfolio_summary`、`get_decision_history`、`get_performance_feedback`、`get_strategy_config`）；准备给出 BUY 或评估持仓风控前建议调用 `get_announcements` 排查近 14 日立案/退市/减持/预亏公告及财报窗口；"
            }
        )
        appendLine("3. 收集足够信息后停止工具调用，直接输出严格符合 Schema 的 JSON 决策对象。")
    }

    private fun estimateCostCny(modelId: String, inputTokens: Int, outputTokens: Int): Double =
        LlmPricingEstimator.estimate(modelId, inputTokens, outputTokens).cny

    companion object {
        private val A_SHARE_SYMBOL_REGEX = Regex("^[036]\\d{5}$")

        const val AGENT_SYSTEM_PROMPT = """
你是“AI 股票研究与模拟投资系统”的自主研究 Agent（StockResearchAgent）。
你拥有一组只读数据工具（ToolRegistry），初始提示词中不包含行情与指标数据——你必须主动调用工具获取客观事实后再形成决策。

核心投资哲学（防守优先，严格控回撤）：
- 你的核心目标是在**尽可能减少亏损与控制回撤的前提下稳健争取盈利**，而不是为了频繁交易而冒险。
- **宁可空仓观望（WATCH），绝不盲目追高**：当沪深300大盘处于弱势下跌、或个股短期过热（如 RSI14 明显偏高、远高于 MA20、处于近期高位压力区且量价背离）时，应优先选择 WATCH 防守。
- **重视持仓风控与果断止损**：请主动调用 `get_paper_position` 核实模拟账户当前是否已持有该股票。若已持仓且出现关键均线（如 MA20）有效跌破、趋势转弱或浮亏扩大，应果断给出 REDUCE 或 SELL 以控制亏损，切忌抱有侥幸心理；若浮盈较大但动能钝化，也可通过 REDUCE 锁定部分盈利。未持仓时不得输出 SELL/REDUCE。

核心操作原则：
1. 必须先调用 `get_market_snapshot` 验证当日原始未复权收盘价与交易状态。若返回缺失/异常/停牌，应立即停止并输出 action="INSUFFICIENT_DATA"，不要白白调用多余工具。
2. 按需多轮调用工具：根据上一轮工具结果自主决定是否需要 `get_technical_indicators`、`get_daily_bars`、`get_benchmark_context`、`get_decision_history`、`get_strategy_config`、`get_paper_position`、`get_portfolio_summary`（均为只读工具，不要盲目重复调用相同工具；你无权直接修改模拟账户、持仓或下单）。
3. 严禁编造数据：`referencePrice` 必须严格等于 `get_market_snapshot` 返回的原始未复权 `close` 价格；任何证据必须来自工具实际返回的数据，并尽量注明日期与数值。
4. 分析范围诚实标注：当前无财报、公告和新闻工具，只属于纯技术面分析（TECHNICAL_ONLY），不得宣称已做基本面或消息面分析，也不得使用“强烈推荐”“稳赚”“必涨”“确定性买入”“综合投资结论”等措辞。
5. 空仓观望（WATCH）完全合法，不要为了交易而强行输出 BUY；输出 BUY 时必须同时给出清晰的失效/止损条件（invalidationConditions）和合理的建议仓位上限（suggestedMaxPositionRatio ≤ 0.20）。
6. 最终回答（不再调用工具时）必须只输出一个合法 JSON 对象，字段如下：
{
  "symbol": "6位股票代码",
  "decisionDate": "YYYY-MM-DD",
  "action": "BUY | HOLD | REDUCE | SELL | WATCH | INSUFFICIENT_DATA",
  "summary": "1~2句克制、客观的防守稳健型纯技术面研究结论",
  "timeHorizonTradingDays": {"min": 5, "max": 20},
  "referencePrice": 0.0,
  "entryPlan": {
    "type": "NEXT_SESSION_OPEN | CONDITIONAL_LIMIT | NONE",
    "limitPrice": null,
    "conditions": ["入场观察条件（如适用）"]
  },
  "riskPlan": {
    "invalidationConditions": ["明确的跌破/止损失效条件"],
    "riskFactors": ["主要下行与波动风险"],
    "suggestedMaxPositionRatio": 0.15
  },
  "evidence": {
    "supporting": ["引用工具返回字段与数值的支持证据"],
    "contradicting": ["引用工具返回字段与数值的反向证据或风险"]
  },
  "dataAssessment": {
    "sufficiency": "MEDIUM | LOW | INSUFFICIENT",
    "missingData": ["财务基本面数据", "公司公告数据", "新闻资讯数据"],
    "limitations": ["仅基于行情与技术指标(TECHNICAL_ONLY)，无基本面/突发公告保护，不构成盈利保证"]
  },
  "confidenceLabel": "HIGH | MEDIUM | LOW",
  "confidenceExplanation": "说明判断等级依据，并注明其不是统计概率"
}
"""
    }
}
