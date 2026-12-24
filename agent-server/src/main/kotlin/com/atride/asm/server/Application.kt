package com.atride.asm.server

import ai.koog.prompt.dsl.prompt
import com.atride.asm.server.agent.ClosedFillFeedbackItem
import com.atride.asm.server.agent.DeepSeekKoogLLMClient
import com.atride.asm.server.agent.EvaluatedDecisionFeedbackItem
import com.atride.asm.server.agent.HypothesisFeedbackItem
import com.atride.asm.server.agent.LlmProfileResolver
import com.atride.asm.server.agent.LlmRuntimeOverride
import com.atride.asm.server.agent.MarketDiscoveryAgent
import com.atride.asm.server.agent.PaperPortfolioReadPort
import com.atride.asm.server.agent.PerformanceFeedbackSnapshot
import com.atride.asm.server.agent.PortfolioSelfReviewAgent
import com.atride.asm.server.agent.PromptProfileRegistry
import com.atride.asm.server.agent.SelfReviewMemoryItem
import com.atride.asm.server.agent.StockResearchAgentRunner
import com.atride.asm.server.agent.StockResearchToolFactory
import com.atride.asm.server.analytics.ExperimentMetricsService
import com.atride.asm.server.analytics.MarketRegimeAndHealthService
import com.atride.asm.server.analytics.PortfolioAnalyticsService
import com.atride.asm.server.config.ServerConfig
import com.atride.asm.server.domain.AShareTradingCalendar
import com.atride.asm.server.domain.AbHistoricalReplayRequest
import com.atride.asm.server.domain.ArenaPortfolioComparisonItem
import com.atride.asm.server.domain.ArenaRunAllRequest
import com.atride.asm.server.domain.CreateAnalysisRunRequest
import com.atride.asm.server.domain.CreateAutonomousCycleRequest
import com.atride.asm.server.domain.CreateBatchAnalysisRequest
import com.atride.asm.server.domain.CreateExperimentCohortRequest
import com.atride.asm.server.domain.CreatePortfolioRequest
import com.atride.asm.server.domain.DecisionEvaluationStatus
import com.atride.asm.server.domain.DeleteLlmProfileResponse
import com.atride.asm.server.domain.HealthResponse
import com.atride.asm.server.domain.HistoricalReplayRequest
import com.atride.asm.server.domain.LatestDecisionsResponse
import com.atride.asm.server.domain.LlmProviderDialect
import com.atride.asm.server.domain.OrderDetailResponse
import com.atride.asm.server.domain.OrderSide
import com.atride.asm.server.domain.PaperOrderRecord
import com.atride.asm.server.domain.PaperOrderStatus
import com.atride.asm.server.domain.PaperPortfolioRecord
import com.atride.asm.server.domain.PaperPositionRecord
import com.atride.asm.server.domain.PortfolioDashboardResponse
import com.atride.asm.server.domain.ResetPortfolioRequest
import com.atride.asm.server.domain.RunExperimentCohortRequest
import com.atride.asm.server.domain.SymbolDecisionsResponse
import com.atride.asm.server.domain.SyncLlmProfilesRequest
import com.atride.asm.server.domain.SyncLlmProfilesResponse
import com.atride.asm.server.domain.SyncWatchlistRequest
import com.atride.asm.server.domain.TestLlmProfileRequest
import com.atride.asm.server.domain.TestLlmProfileResponse
import com.atride.asm.server.domain.UpdatePortfolioConfigRequest
import com.atride.asm.server.domain.WatchlistResponse
import com.atride.asm.server.market.AnnouncementRadarService
import com.atride.asm.server.market.EastmoneyMarketGateway
import com.atride.asm.server.market.hithink.HithinkEnrichmentService
import com.atride.asm.server.market.hithink.HithinkIntegrationStatus
import com.atride.asm.server.market.hithink.TestHithinkConfigRequest
import com.atride.asm.server.market.hithink.TestHithinkConfigResponse
import com.atride.asm.server.market.hithink.UpdateHithinkConfigRequest
import com.atride.asm.server.quant.QuantPortfolioRunner
import com.atride.asm.server.scheduler.AutonomousTradingCoordinator
import com.atride.asm.server.scheduler.DailyMarketScheduler
import com.atride.asm.server.storage.MarketBarCacheStore
import com.atride.asm.server.storage.PaperTradingRepository
import com.atride.asm.server.storage.SqliteAgentRepository
import com.atride.asm.server.trading.AShareTradingRules
import com.atride.asm.server.trading.PaperTradingEngine
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.header
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.routing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Serializable
data class ApiErrorResponse(
    val error: String,
    val message: String
)

fun main() {
    val config = ServerConfig.load()
    val repository = SqliteAgentRepository(config.dbPath)
    val paperRepo = PaperTradingRepository(repository)
    val marketGateway = EastmoneyMarketGateway()
    val barCacheStore = MarketBarCacheStore(repository)
    val hithinkService = HithinkEnrichmentService(config = config, paperRepo = paperRepo)
    val announcementRadarService = AnnouncementRadarService()
    val paperTradingEngine = PaperTradingEngine(
        paperRepo = paperRepo,
        marketGateway = marketGateway,
        announcementService = announcementRadarService
    )
    // 确保至少存在一个默认 5 万元活跃模拟账户
    val activePortfolio = paperTradingEngine.getOrCreateActivePortfolio()

    val analyticsService = PortfolioAnalyticsService(
        agentRepo = repository,
        paperRepo = paperRepo,
        marketGateway = marketGateway,
        barCacheStore = barCacheStore
    )
    val experimentMetricsService = ExperimentMetricsService(
        agentRepo = repository,
        paperRepo = paperRepo,
        marketGateway = marketGateway,
        barCacheStore = barCacheStore
    )
    val regimeAndHealthService = MarketRegimeAndHealthService(
        marketGateway = marketGateway
    )

    val portfolioReadPort = object : PaperPortfolioReadPort {
        override fun getActivePortfolio(): PaperPortfolioRecord = paperTradingEngine.getOrCreateActivePortfolio()
        override fun getPortfolioById(portfolioId: String): PaperPortfolioRecord? =
            paperRepo.getPortfolio(portfolioId) ?: paperTradingEngine.getOrCreateActivePortfolio()
        override fun getPositionForSymbol(portfolioId: String, symbol: String): PaperPositionRecord? =
            paperRepo.getPosition(portfolioId, symbol)
        override fun listActiveOrdersForSymbol(portfolioId: String, symbol: String): List<PaperOrderRecord> =
            paperRepo.listOrders(portfolioId, limit = 100).filter {
                it.symbol == symbol &&
                    (it.status == PaperOrderStatus.PENDING || it.status == PaperOrderStatus.PARTIALLY_FILLED)
            }
        override fun countActivePositions(portfolioId: String): Int =
            paperRepo.listPositions(portfolioId, includeZero = false).size
        override fun getPerformanceFeedback(portfolioId: String): PerformanceFeedbackSnapshot? {
            val pf = paperRepo.getPortfolio(portfolioId) ?: return null
            val positions = paperRepo.listPositions(pf.id, includeZero = false)
            val fills = paperRepo.listFills(pf.id, limit = 100)
            val snaps = paperRepo.listDailySnapshots(pf.id)
            val decisions = repository.listDecisionsForPortfolio(pf.id, limit = 120)
            val evals = paperRepo.listDecisionEvaluationsForPortfolio(pf.id, limit = 120)
            val review = analyticsService.buildPerformanceReview(pf, positions, fills, snaps, decisions, evals)
            val closedFills = fills.filter { it.side == OrderSide.SELL }.take(8).map { f ->
                ClosedFillFeedbackItem(
                    symbol = f.symbol,
                    stockName = f.stockName,
                    tradeDate = f.tradeDate,
                    realizedPnlDelta = f.realizedPnlDelta,
                    holdingTradingDays = f.holdingTradingDays
                )
            }
            val resolvedProfile = PromptProfileRegistry.resolve(pf.promptProfileId, pf.customStrategyDirective)
            val relevantEvals = evals.filter {
                it.evaluationStatus == DecisionEvaluationStatus.EVALUATED &&
                    it.returnRatePct != null &&
                    (it.promptVersion == resolvedProfile.promptVersion || it.horizonTradingDays == 5)
            }.take(8).map { ev ->
                EvaluatedDecisionFeedbackItem(
                    symbol = ev.symbol,
                    decisionDate = ev.decisionDate,
                    action = ev.decisionAction.name,
                    horizonTradingDays = ev.horizonTradingDays,
                    returnRatePct = ev.returnRatePct ?: 0.0,
                    mfePct = ev.maxFavorableExcursionPct,
                    maePct = ev.maxAdverseExcursionPct
                )
            }
            val hypotheses = paperRepo.listStrategyHypotheses(pf.id, limit = 5).map { h ->
                HypothesisFeedbackItem(
                    tradeDate = h.tradeDate,
                    observation = h.observation,
                    hypothesis = h.hypothesis,
                    expectedValidationSignal = h.expectedValidationSignal
                )
            }
            val recentSelfReviews = if (pf.experimentConfig?.disableSelfReviewInjection == true) {
                emptyList()
            } else {
                paperRepo.listSelfReviews(pf.id, limit = 2).map { sr ->
                    SelfReviewMemoryItem(
                        tradeDate = sr.tradeDate,
                        selfScore = sr.selfScore,
                        headline = sr.headline,
                        mistakesAndBlindSpots = sr.mistakesAndBlindSpots,
                        nextSessionRules = sr.nextSessionRules
                    )
                }
            }
            return PerformanceFeedbackSnapshot(
                portfolioId = pf.id,
                promptProfileId = pf.promptProfileId.name,
                cumulativeReturnPct = review.cumulativeReturnPct,
                maxDrawdownPct = review.maxDrawdownPct,
                realizedPnlCny = review.realizedPnlCny,
                unrealizedPnlCny = review.unrealizedPnlCny,
                completedTradeCount = review.completedTradeCount,
                winRatePct = review.winRatePct,
                recentClosedFills = closedFills,
                recentEvaluations = relevantEvals,
                activeHypotheses = hypotheses,
                recentSelfReviews = recentSelfReviews
            )
        }
        override fun getLatestSelfReview(portfolioId: String): SelfReviewMemoryItem? {
            val pf = paperRepo.getPortfolio(portfolioId)
            if (pf?.experimentConfig?.disableSelfReviewInjection == true) return null
            return paperRepo.listSelfReviews(portfolioId, limit = 1).firstOrNull()?.let { sr ->
                SelfReviewMemoryItem(
                    tradeDate = sr.tradeDate,
                    selfScore = sr.selfScore,
                    headline = sr.headline,
                    mistakesAndBlindSpots = sr.mistakesAndBlindSpots,
                    nextSessionRules = sr.nextSessionRules
                )
            }
        }
        override fun getPortfolioHealth(portfolioId: String): com.atride.asm.server.domain.PortfolioHealthReport? {
            val pf = paperRepo.getPortfolio(portfolioId) ?: return null
            val positions = paperRepo.listPositions(pf.id, includeZero = false)
            val fills = paperRepo.listFills(pf.id, limit = 200)
            val snaps = paperRepo.listDailySnapshots(pf.id)
            val decisions = repository.listDecisionsForPortfolio(pf.id, limit = 120)
            val evals = paperRepo.listDecisionEvaluationsForPortfolio(pf.id, limit = 120)
            val review = analyticsService.buildPerformanceReview(pf, positions, fills, snaps, decisions, evals)
            val cachedAnnouncements = positions.mapNotNull { pos ->
                announcementRadarService.getCachedDigestOrNull(pos.symbol)?.let { pos.symbol to it }
            }.toMap()
            return regimeAndHealthService.evaluatePortfolioHealth(
                portfolio = pf,
                positions = positions,
                fills = fills,
                review = review,
                marketRegime = regimeAndHealthService.getCachedRegimeOrNull(),
                announcementDigestsBySymbol = cachedAnnouncements
            )
        }
    }

    val runner = StockResearchAgentRunner(
        config = config,
        marketGateway = marketGateway,
        repository = repository,
        portfolioReadPort = portfolioReadPort,
        announcementService = announcementRadarService,
        hithinkService = hithinkService,
        barCacheStore = barCacheStore,
        onValidatedDecision = { decision, pfId ->
            val targetPf = if (!pfId.isNullOrBlank()) paperRepo.getPortfolio(pfId) else paperTradingEngine.getOrCreateActivePortfolio()
            if (targetPf != null &&
                !targetPf.promptProfileId.isQuantRuleBased &&
                targetPf.experimentConfig?.isCashBenchmark != true
            ) {
                paperTradingEngine.onDecisionGeneratedAndAutoExecute(decision, targetPf.id)
            }
        }
    )

    val selfReviewAgent = PortfolioSelfReviewAgent(
        config = config,
        agentRepo = repository,
        paperRepo = paperRepo,
        analyticsService = analyticsService
    )
    val discoveryAgent = MarketDiscoveryAgent(
        config = config,
        marketGateway = marketGateway,
        portfolioReadPort = portfolioReadPort,
        regimeAndHealthService = regimeAndHealthService,
        announcementService = announcementRadarService,
        hithinkService = hithinkService
    )
    val quantRunner = QuantPortfolioRunner(
        marketGateway = marketGateway,
        barCacheStore = barCacheStore,
        agentRepo = repository,
        paperRepo = paperRepo,
        paperTradingEngine = paperTradingEngine,
        regimeService = regimeAndHealthService,
        announcementService = announcementRadarService,
        hithinkService = hithinkService
    )
    val autonomousCoordinator = AutonomousTradingCoordinator(
        config = config,
        agentRepo = repository,
        paperRepo = paperRepo,
        discoveryAgent = discoveryAgent,
        researchRunner = runner,
        paperTradingEngine = paperTradingEngine,
        selfReviewAgent = selfReviewAgent,
        quantRunner = quantRunner
    )

    val scheduler = DailyMarketScheduler(
        config = config,
        agentRepo = repository,
        paperRepo = paperRepo,
        runner = runner,
        paperTradingEngine = paperTradingEngine,
        analyticsService = analyticsService,
        autonomousCoordinator = autonomousCoordinator,
        selfReviewAgent = selfReviewAgent
    )
    scheduler.start(enabled = config.schedulerEnabled)

    println("============================================================")
    println("StockMonitor Agent & Arena Server (Koog 1.4.0) -> http://${config.host}:${config.port}")
    println("DB (SSOT): ${config.dbPath} | Model: ${config.deepSeekModel} | Tools: ${StockResearchToolFactory.REGISTERED_TOOL_NAMES.size}")
    println("Default Portfolio: ${activePortfolio.id} (${activePortfolio.promptProfileId}, ¥${activePortfolio.totalAsset}) | Scheduler: ${config.schedulerEnabled}")
    println("============================================================")

    embeddedServer(CIO, host = config.host, port = config.port) {
        configureAgentServer(
            config = config,
            repository = repository,
            paperRepo = paperRepo,
            runner = runner,
            paperTradingEngine = paperTradingEngine,
            analyticsService = analyticsService,
            scheduler = scheduler,
            autonomousCoordinator = autonomousCoordinator,
            regimeAndHealthService = regimeAndHealthService,
            announcementRadarService = announcementRadarService,
            selfReviewAgent = selfReviewAgent,
            hithinkService = hithinkService,
            experimentMetricsService = experimentMetricsService
        )
    }.start(wait = true)
}

fun Application.configureAgentServer(
    config: ServerConfig,
    repository: SqliteAgentRepository,
    paperRepo: PaperTradingRepository,
    runner: StockResearchAgentRunner,
    paperTradingEngine: PaperTradingEngine,
    analyticsService: PortfolioAnalyticsService,
    scheduler: DailyMarketScheduler,
    autonomousCoordinator: AutonomousTradingCoordinator,
    regimeAndHealthService: MarketRegimeAndHealthService? = null,
    announcementRadarService: AnnouncementRadarService? = null,
    selfReviewAgent: PortfolioSelfReviewAgent? = null,
    hithinkService: HithinkEnrichmentService? = null,
    experimentMetricsService: ExperimentMetricsService? = null
) {
    val isoFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ssXXX")
    val llmProfileResolver = LlmProfileResolver(config, paperRepo)

    install(CallLogging)
    install(ContentNegotiation) {
        json(Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            prettyPrint = false
        })
    }
    install(StatusPages) {
        exception<IllegalArgumentException> { call, cause ->
            call.respond(
                HttpStatusCode.BadRequest,
                ApiErrorResponse("BAD_REQUEST", cause.message ?: "请求参数非法")
            )
        }
        exception<IllegalStateException> { call, cause ->
            call.respond(
                HttpStatusCode.Conflict,
                ApiErrorResponse("CONFLICT", cause.message ?: "状态冲突")
            )
        }
        exception<Throwable> { call, cause ->
            call.respond(
                HttpStatusCode.InternalServerError,
                ApiErrorResponse(
                    error = cause::class.simpleName ?: "INTERNAL_ERROR",
                    message = cause.message ?: "服务内部异常"
                )
            )
        }
    }

    fun extractLlmOverride(call: io.ktor.server.application.ApplicationCall): LlmRuntimeOverride {
        val rawEffort = call.request.header("X-DeepSeek-Reasoning-Effort")?.trim()?.takeIf { it.isNotBlank() }
        val effortDisablesThinking = rawEffort.equals("none", ignoreCase = true) || rawEffort.equals("off", ignoreCase = true)
        val rawThinking = call.request.header("X-DeepSeek-Thinking")?.let { it.equals("true", ignoreCase = true) }
        val rawDialect = LlmProviderDialect.fromWireName(call.request.header("X-LLM-Dialect"))
        val rawProfileId = call.request.header("X-LLM-Profile-Id")?.trim()?.takeIf { it.isNotBlank() }
        val rawOverride = LlmRuntimeOverride(
            apiKey = call.request.header("X-DeepSeek-Api-Key"),
            baseUrl = call.request.header("X-DeepSeek-Base-Url"),
            modelId = call.request.header("X-DeepSeek-Model"),
            enableThinking = if (effortDisablesThinking) false else rawThinking,
            reasoningEffort = rawEffort?.takeUnless { effortDisablesThinking }?.let {
                DeepSeekKoogLLMClient.normalizeReasoningEffort(it)
            },
            dialect = rawDialect,
            profileId = rawProfileId
        )
        scheduler.syncClientLlmOverrideIfAllowed(rawOverride)
        val persisted = scheduler.resolveUnattendedLlmOverride()
        val mergedThinking = rawOverride.enableThinking ?: persisted?.enableThinking
        val mergedEffort = if (mergedThinking == false) {
            null
        } else {
            rawOverride.reasoningEffort ?: persisted?.reasoningEffort
        }
        return LlmRuntimeOverride(
            apiKey = rawOverride.apiKey?.trim()?.takeIf { it.isNotBlank() } ?: persisted?.apiKey,
            baseUrl = rawOverride.baseUrl?.trim()?.takeIf { it.isNotBlank() } ?: persisted?.baseUrl,
            modelId = rawOverride.modelId?.trim()?.takeIf { it.isNotBlank() } ?: persisted?.modelId,
            enableThinking = mergedThinking,
            reasoningEffort = mergedEffort,
            dialect = rawOverride.dialect ?: persisted?.dialect,
            profileId = rawOverride.profileId ?: persisted?.profileId
        )
    }

    fun buildArenaComparison(
        allPortfolios: List<PaperPortfolioRecord>,
        allDecisions: List<com.atride.asm.server.domain.StockDecisionRecord>,
        allEvaluations: List<com.atride.asm.server.domain.DecisionEvaluationRecord>,
        precomputedCurrent: ArenaPortfolioComparisonItem? = null
    ): List<ArenaPortfolioComparisonItem> {
        val allProfiles = paperRepo.listLlmProfiles()
        val profilesById = allProfiles.associateBy { it.id }
        val defaultProfile = allProfiles.firstOrNull { it.isDefault } ?: allProfiles.firstOrNull()
        return allPortfolios.map { pf ->
            if (precomputedCurrent != null && pf.id == precomputedCurrent.portfolioId) {
                return@map precomputedCurrent
            }
            val pos = paperRepo.listPositions(pf.id, includeZero = false)
            val ords = paperRepo.listOrders(pf.id, limit = 150)
            val fills = paperRepo.listFills(pf.id, limit = 200)
            val snaps = paperRepo.listDailySnapshots(pf.id)
            val hyps = paperRepo.listStrategyHypotheses(pf.id, limit = 50)
            val pfDecisions = repository.listDecisionsForPortfolio(pf.id, limit = 200)
            val pfEvaluations = paperRepo.listDecisionEvaluationsForPortfolio(pf.id, limit = 200)
            val review = analyticsService.buildPerformanceReview(pf, pos, fills, snaps, pfDecisions, pfEvaluations)
            val resolved = PromptProfileRegistry.resolve(pf.promptProfileId, pf.customStrategyDirective)
            val posRatio = if (pf.totalAsset > 0.0) AShareTradingRules.round2((pf.positionMarketValue / pf.totalAsset) * 100.0) else 0.0
            val (boundProfileId, boundProfileName, boundModelLabel) = llmProfileResolver.resolveBoundProfileDisplay(
                portfolio = pf,
                allProfilesById = profilesById,
                defaultProfile = defaultProfile,
                hithinkEnabled = hithinkService?.isEnabled() == true
            )
            ArenaPortfolioComparisonItem(
                portfolioId = pf.id,
                name = pf.name,
                promptProfileId = pf.promptProfileId,
                promptVersion = resolved.promptVersion,
                llmProfileId = boundProfileId,
                llmProfileName = boundProfileName,
                boundModelLabel = boundModelLabel,
                initialCash = pf.initialCash,
                totalAsset = pf.totalAsset,
                cashBalance = pf.cashBalance,
                positionRatioPct = posRatio,
                cumulativeReturnPct = review.cumulativeReturnPct,
                maxDrawdownPct = review.maxDrawdownPct,
                benchmarkReturnPct = review.benchmarkReturnPct,
                excessReturnPct = review.excessReturnPct,
                realizedPnlCny = pf.realizedPnl,
                unrealizedPnlCny = review.unrealizedPnlCny,
                totalFeesCny = pf.totalFeesPaid,
                openPositionCount = pos.size,
                pendingOrderCount = ords.count { it.status == PaperOrderStatus.PENDING },
                completedTradeCount = review.completedTradeCount,
                winRatePct = review.winRatePct,
                hypothesisCount = hyps.size
            )
        }.sortedByDescending { it.cumulativeReturnPct }
    }

    suspend fun buildDashboardFor(requestedPortfolioId: String?): PortfolioDashboardResponse {
        val allActive = paperRepo.listActivePortfolios().ifEmpty {
            listOf(paperTradingEngine.getOrCreateActivePortfolio())
        }
        val pf = requestedPortfolioId?.trim()?.takeIf { it.isNotBlank() }
            ?.let { id -> allActive.firstOrNull { it.id == id } ?: paperRepo.getPortfolio(id) }
            ?: allActive.first()

        val positions = paperRepo.listPositions(pf.id, includeZero = false)
        val orders = paperRepo.listOrders(pf.id, limit = 150)
        val fills = paperRepo.listFills(pf.id, limit = 200)
        val snapshots = paperRepo.listDailySnapshots(pf.id)
        val decisions = repository.listDecisionsForPortfolio(pf.id, limit = 200)
        val evaluations = paperRepo.listDecisionEvaluationsForPortfolio(pf.id, limit = 200)
        val hypotheses = paperRepo.listStrategyHypotheses(pf.id, limit = 50)
        val selfReviews = paperRepo.listSelfReviews(pf.id, limit = 10)
        val review = analyticsService.buildPerformanceReview(
            portfolio = pf,
            positions = positions,
            fills = fills,
            snapshots = snapshots,
            decisions = decisions,
            evaluations = evaluations
        )
        val marketRegime = regimeAndHealthService?.let {
            runCatching { it.getMarketRegime() }.getOrNull()
        }
        val announcementDigests = announcementRadarService?.let { svc ->
            runCatching {
                svc.getDigestsBatch(positions.map { it.symbol }, perSymbolTimeoutMs = 1_500L)
            }.getOrDefault(emptyMap())
        }.orEmpty()
        val portfolioHealth = regimeAndHealthService?.evaluatePortfolioHealth(
            portfolio = pf,
            positions = positions,
            fills = fills,
            review = review,
            marketRegime = marketRegime,
            announcementDigestsBySymbol = announcementDigests
        ) ?: com.atride.asm.server.analytics.PortfolioHealthEngine.evaluate(
            portfolio = pf,
            positions = positions,
            fills = fills,
            review = review,
            marketRegime = marketRegime,
            announcementDigestsBySymbol = announcementDigests
        )
        val resolvedCurrent = PromptProfileRegistry.resolve(pf.promptProfileId, pf.customStrategyDirective)
        val currentPosRatio = if (pf.totalAsset > 0.0) {
            AShareTradingRules.round2((pf.positionMarketValue / pf.totalAsset) * 100.0)
        } else {
            0.0
        }
        val allProfiles = paperRepo.listLlmProfiles()
        val profilesById = allProfiles.associateBy { it.id }
        val defaultProfile = allProfiles.firstOrNull { it.isDefault } ?: allProfiles.firstOrNull()
        val (curProfileId, curProfileName, curBoundModel) = llmProfileResolver.resolveBoundProfileDisplay(
            portfolio = pf,
            allProfilesById = profilesById,
            defaultProfile = defaultProfile,
            hithinkEnabled = hithinkService?.isEnabled() == true
        )
        val currentArenaItem = ArenaPortfolioComparisonItem(
            portfolioId = pf.id,
            name = pf.name,
            promptProfileId = pf.promptProfileId,
            promptVersion = resolvedCurrent.promptVersion,
            llmProfileId = curProfileId,
            llmProfileName = curProfileName,
            boundModelLabel = curBoundModel,
            initialCash = pf.initialCash,
            totalAsset = pf.totalAsset,
            cashBalance = pf.cashBalance,
            positionRatioPct = currentPosRatio,
            cumulativeReturnPct = review.cumulativeReturnPct,
            maxDrawdownPct = review.maxDrawdownPct,
            benchmarkReturnPct = review.benchmarkReturnPct,
            excessReturnPct = review.excessReturnPct,
            realizedPnlCny = pf.realizedPnl,
            unrealizedPnlCny = review.unrealizedPnlCny,
            totalFeesCny = pf.totalFeesPaid,
            openPositionCount = positions.size,
            pendingOrderCount = orders.count { it.status == PaperOrderStatus.PENDING },
            completedTradeCount = review.completedTradeCount,
            winRatePct = review.winRatePct,
            hypothesisCount = hypotheses.size
        )
        return PortfolioDashboardResponse(
            portfolio = pf,
            allActivePortfolios = allActive,
            positions = positions,
            orders = orders,
            fills = fills,
            snapshots = snapshots,
            review = review,
            recentEvaluations = evaluations,
            recentAutonomousCycles = paperRepo.listAutonomousCycles(pf.id, limit = 10),
            strategyHypotheses = hypotheses.take(20),
            selfReviews = selfReviews,
            arenaComparison = buildArenaComparison(allActive, decisions, evaluations, precomputedCurrent = currentArenaItem),
            scheduler = scheduler.getStatus(),
            marketRegime = marketRegime,
            portfolioHealth = portfolioHealth,
            llmProfiles = allProfiles.map { it.toSummary() }
        )
    }

    routing {
        get("/health") {
            extractLlmOverride(call)
            val activeDefault = paperRepo.getDefaultLlmProfile()
            call.respond(
                HealthResponse(
                    registeredTools = StockResearchToolFactory.REGISTERED_TOOL_NAMES,
                    hasServerApiKey = scheduler.hasEffectiveApiKey(),
                    defaultModel = activeDefault?.normalizedModelId ?: config.deepSeekModel
                )
            )
        }

        // =====================================================================
        // L3 多厂商模型方案管理（脱敏读取、原子同步、删除自动解绑回退、连通性测试）
        // =====================================================================

        get("/api/v1/llm-profiles") {
            call.respond(paperRepo.listLlmProfiles().map { it.toSummary() })
        }

        put("/api/v1/llm-profiles") {
            val req = call.receive<SyncLlmProfilesRequest>()
            val nowStr = AShareTradingCalendar.nowShanghai().format(isoFmt)
            val (saved, unboundIds) = paperRepo.replaceLlmProfiles(
                profiles = req.profiles,
                activeProfileId = req.activeProfileId,
                nowIso = nowStr
            )
            call.respond(
                HttpStatusCode.OK,
                SyncLlmProfilesResponse(
                    profiles = saved.map { it.toSummary() },
                    unboundPortfolioIds = unboundIds
                )
            )
        }

        delete("/api/v1/llm-profiles/{id}") {
            val profileId = call.parameters["id"].orEmpty().trim()
            if (profileId.isBlank()) {
                call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("BAD_REQUEST", "profileId 不能为空"))
                return@delete
            }
            val nowStr = AShareTradingCalendar.nowShanghai().format(isoFmt)
            val fallbackIds = paperRepo.deleteLlmProfile(profileId, nowIso = nowStr)
            call.respond(
                HttpStatusCode.OK,
                DeleteLlmProfileResponse(deletedProfileId = profileId, fallbackPortfolioIds = fallbackIds)
            )
        }

        post("/api/v1/llm-profiles/test") {
            val req = call.receive<TestLlmProfileRequest>()
            val stored = req.profileId?.trim()?.takeIf { it.isNotBlank() }?.let { paperRepo.getLlmProfile(it) }
            val effectiveKey = req.apiKey.trim().ifBlank { stored?.apiKey.orEmpty() }
            if (effectiveKey.isBlank()) {
                call.respond(
                    HttpStatusCode.BadRequest,
                    TestLlmProfileResponse(ok = false, message = "请先填写 API Key")
                )
                return@post
            }
            val effectiveBaseUrl = req.baseUrl.trim().ifBlank { stored?.normalizedBaseUrl ?: req.dialect.defaultBaseUrl }
            val effectiveModel = req.modelId.trim().ifBlank { stored?.normalizedModelId ?: config.deepSeekModel }
            val startMs = System.currentTimeMillis()
            val testClient = DeepSeekKoogLLMClient(
                apiKey = effectiveKey,
                baseUrl = effectiveBaseUrl,
                enableThinking = false,
                dialect = req.dialect
            )
            try {
                val testPrompt = prompt("llm_profile_ping") {
                    system("You are a connectivity test assistant. Reply briefly with OK.")
                    user("ping")
                }
                val resp = withContext(Dispatchers.IO) {
                    testClient.execute(
                        prompt = testPrompt,
                        model = DeepSeekKoogLLMClient.buildDeepSeekModel(effectiveModel),
                        tools = emptyList()
                    )
                }
                val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                val resolvedModel = resp.metaInfo.modelId ?: effectiveModel
                call.respond(
                    HttpStatusCode.OK,
                    TestLlmProfileResponse(
                        ok = true,
                        message = "${req.dialect.displayName} 连接成功 · $resolvedModel (${latency}ms)",
                        latencyMs = latency,
                        resolvedModelId = resolvedModel
                    )
                )
            } catch (e: Exception) {
                val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                call.respond(
                    HttpStatusCode.OK,
                    TestLlmProfileResponse(
                        ok = false,
                        message = e.message ?: "连接测试失败",
                        latencyMs = latency,
                        resolvedModelId = effectiveModel
                    )
                )
            } finally {
                runCatching { testClient.close() }
            }
        }

        // =====================================================================
        // 同花顺 Financial-API 可选增强集成（状态查询、Key 落库/清除、最小探针测试）
        // =====================================================================

        get("/api/v1/integrations/hithink") {
            call.respond(hithinkService?.getStatus() ?: HithinkIntegrationStatus())
        }

        put("/api/v1/integrations/hithink") {
            val req = call.receive<UpdateHithinkConfigRequest>()
            val status = hithinkService?.updateApiKey(req) ?: HithinkIntegrationStatus()
            call.respond(HttpStatusCode.OK, status)
        }

        post("/api/v1/integrations/hithink/test") {
            val req = runCatching { call.receive<TestHithinkConfigRequest>() }
                .getOrDefault(TestHithinkConfigRequest())
            val svc = hithinkService
            if (svc == null) {
                call.respond(HttpStatusCode.OK, TestHithinkConfigResponse(ok = false, message = "服务端未启用同花顺集成模块"))
                return@post
            }
            val res = withContext(Dispatchers.IO) { svc.testApiKey(req.apiKey) }
            call.respond(HttpStatusCode.OK, res)
        }

        // =====================================================================
        // Phase 1: 单股异步 Agent 分析任务与决策同步
        // =====================================================================

        post("/api/v1/analysis-runs") {
            val req = call.receive<CreateAnalysisRunRequest>()
            if (req.symbol.isBlank()) {
                call.respond(HttpStatusCode.BadRequest, ApiErrorResponse("BAD_REQUEST", "symbol 不能为空"))
                return@post
            }
            val result = runner.submitAsync(req, extractLlmOverride(call))
            val status = if (result.wasIdempotentHit) HttpStatusCode.OK else HttpStatusCode.Accepted
            call.respond(status, result)
        }

        get("/api/v1/analysis-runs/{runId}") {
            val runId = call.parameters["runId"].orEmpty()
            val detail = runner.getRunDetail(runId)
            if (detail == null) {
                call.respond(HttpStatusCode.NotFound, ApiErrorResponse("NOT_FOUND", "未找到分析任务 $runId"))
                return@get
            }
            call.respond(HttpStatusCode.OK, detail)
        }

        get("/api/v1/decisions/latest") {
            call.respond(LatestDecisionsResponse(decisions = repository.listLatestDecisionsBySymbol()))
        }

        get("/api/v1/decisions/{symbol}") {
            val symbol = call.parameters["symbol"].orEmpty().trim()
            val limit = call.request.queryParameters["limit"]?.toIntOrNull()?.coerceIn(1, 50) ?: 20
            val decisions = repository.listDecisionsForSymbol(symbol, limit)
            val latestRun = decisions.firstOrNull()?.analysisRunId?.let { runner.getRunDetail(it) }
            call.respond(
                SymbolDecisionsResponse(
                    symbol = symbol,
                    decisions = decisions,
                    latestRun = latestRun
                )
            )
        }

        // =====================================================================
        // Phase 2: 服务端自选股同步、全自选并发批量调度 & 定时调度器状态
        // =====================================================================

        get("/api/v1/watchlist") {
            val list = paperRepo.listWatchlist()
            call.respond(
                WatchlistResponse(
                    stocks = list,
                    aShareCount = list.count { AShareTradingRules.isSupportedAShare(it.symbol) }
                )
            )
        }

        put("/api/v1/watchlist") {
            val req = call.receive<SyncWatchlistRequest>()
            val nowStr = AShareTradingCalendar.nowShanghai().format(isoFmt)
            val saved = paperRepo.replaceWatchlist(req.stocks, nowStr)
            call.respond(
                WatchlistResponse(
                    stocks = saved,
                    aShareCount = saved.count { AShareTradingRules.isSupportedAShare(it.symbol) }
                )
            )
        }

        post("/api/v1/batches/daily") {
            val req = runCatching { call.receive<CreateBatchAnalysisRequest>() }
                .getOrDefault(CreateBatchAnalysisRequest())
            val detail = scheduler.submitBatch(req, extractLlmOverride(call))
            call.respond(HttpStatusCode.Accepted, detail)
        }

        get("/api/v1/batches/{batchId}") {
            val batchId = call.parameters["batchId"].orEmpty()
            val detail = scheduler.getBatchDetail(batchId)
            if (detail == null) {
                call.respond(HttpStatusCode.NotFound, ApiErrorResponse("NOT_FOUND", "未找到批量任务 $batchId"))
                return@get
            }
            call.respond(HttpStatusCode.OK, detail)
        }

        get("/api/v1/scheduler/status") {
            call.respond(scheduler.getStatus())
        }

        // =====================================================================
        // Phase 3, 4 & 5: 多策略模拟账户、订单撮合、估值快照、策略假设与 Arena 横向对照
        // =====================================================================

        get("/api/v1/portfolios") {
            val allActive = paperRepo.listActivePortfolios().ifEmpty {
                listOf(paperTradingEngine.getOrCreateActivePortfolio())
            }
            call.respond(allActive)
        }

        post("/api/v1/portfolios") {
            val req = call.receive<CreatePortfolioRequest>()
            val nowStr = AShareTradingCalendar.nowShanghai().format(isoFmt)
            val created = paperRepo.createPortfolio(
                name = req.name,
                initialCash = req.initialCash,
                promptProfileId = req.promptProfileId,
                customStrategyDirective = req.customStrategyDirective,
                llmProfileId = req.llmProfileId,
                quantConfig = req.quantConfig,
                mode = req.mode,
                nowIso = nowStr
            )
            call.respond(HttpStatusCode.Created, created)
        }

        get("/api/v1/market/regime") {
            val force = call.request.queryParameters["refresh"].equals("true", ignoreCase = true)
            val svc = regimeAndHealthService
            if (svc == null) {
                call.respond(com.atride.asm.server.domain.MarketRegimeSnapshot())
            } else {
                call.respond(withContext(Dispatchers.IO) { svc.getMarketRegime(forceRefresh = force) })
            }
        }

        get("/api/v1/stocks/{symbol}/announcements") {
            val symbol = call.parameters["symbol"].orEmpty().trim()
            val lookback = call.request.queryParameters["lookbackDays"]?.toIntOrNull()?.coerceIn(7, 90) ?: 30
            val force = call.request.queryParameters["refresh"].equals("true", ignoreCase = true)
            val svc = announcementRadarService
            if (svc == null || !AShareTradingRules.isSupportedAShare(symbol)) {
                call.respond(
                    HttpStatusCode.BadRequest,
                    ApiErrorResponse("UNSUPPORTED_SYMBOL", "公告排雷仅支持沪深 6 位 A 股代码：$symbol")
                )
                return@get
            }
            val digest = withContext(Dispatchers.IO) {
                svc.getDigest(symbol = symbol, lookbackDays = lookback, forceRefresh = force)
            }
            if (digest == null) {
                call.respond(
                    HttpStatusCode.BadGateway,
                    ApiErrorResponse("ANNOUNCEMENT_UNAVAILABLE", "巨潮资讯与东方财富公告接口均暂不可用")
                )
            } else {
                call.respond(HttpStatusCode.OK, digest)
            }
        }

        get("/api/v1/portfolios/active/dashboard") {
            extractLlmOverride(call)
            val pfId = call.request.queryParameters["portfolioId"]
            call.respond(withContext(Dispatchers.IO) { buildDashboardFor(pfId) })
        }

        get("/api/v1/portfolios/{id}/dashboard") {
            extractLlmOverride(call)
            val pfId = call.parameters["id"].orEmpty()
            call.respond(withContext(Dispatchers.IO) { buildDashboardFor(pfId) })
        }

        get("/api/v1/portfolios/{id}/hypotheses") {
            val pfId = call.parameters["id"].orEmpty()
            call.respond(paperRepo.listStrategyHypotheses(pfId, limit = 30))
        }

        get("/api/v1/portfolios/{id}/self-reviews") {
            val pfId = call.parameters["id"].orEmpty()
            call.respond(paperRepo.listSelfReviews(pfId, limit = 20))
        }

        post("/api/v1/portfolios/{id}/self-review") {
            val pfId = call.parameters["id"].orEmpty()
            val override = extractLlmOverride(call)
            val agent = selfReviewAgent
            if (agent == null) {
                call.respond(
                    HttpStatusCode.ServiceUnavailable,
                    ApiErrorResponse("SELF_REVIEW_UNAVAILABLE", "AI 复盘模块未初始化")
                )
                return@post
            }
            val targetPortfolio = paperRepo.getPortfolio(pfId)
            if (targetPortfolio == null) {
                call.respond(
                    HttpStatusCode.NotFound,
                    ApiErrorResponse("NOT_FOUND", "未找到模拟账户 $pfId")
                )
                return@post
            }
            val effectiveOverride = llmProfileResolver.resolveOverrideForPortfolio(targetPortfolio, override)
            val now = AShareTradingCalendar.nowShanghai()
            val today = now.toLocalDate()
            val tradeDate = if (AShareTradingCalendar.isTradingDay(today)) {
                today.toString()
            } else {
                AShareTradingCalendar.previousTradingDay(today).toString()
            }
            val generated = try {
                withContext(Dispatchers.IO) {
                    agent.generateManualReview(
                        portfolioId = pfId,
                        tradeDate = tradeDate,
                        triggerSource = "USER_MANUAL",
                        override = effectiveOverride
                    )
                }
            } catch (e: IllegalArgumentException) {
                call.respond(
                    HttpStatusCode.BadRequest,
                    ApiErrorResponse("SELF_REVIEW_SKIPPED", e.message ?: "无法生成复盘")
                )
                return@post
            } catch (e: IllegalStateException) {
                call.respond(
                    HttpStatusCode.BadGateway,
                    ApiErrorResponse("SELF_REVIEW_FAILED", e.message ?: "AI 复盘生成失败")
                )
                return@post
            }
            call.respond(HttpStatusCode.OK, generated)
        }

        get("/api/v1/arena/comparison") {
            val allActive = paperRepo.listActivePortfolios().ifEmpty {
                listOf(paperTradingEngine.getOrCreateActivePortfolio())
            }
            val decisions = repository.listRecentDecisions(limit = 200)
            val evals = paperRepo.listDecisionEvaluations(limit = 200)
            call.respond(buildArenaComparison(allActive, decisions, evals))
        }

        post("/api/v1/arena/run-all") {
            val req = runCatching { call.receive<ArenaRunAllRequest>() }.getOrDefault(ArenaRunAllRequest())
            val res = autonomousCoordinator.runArenaAllPortfoliosAsync(req, extractLlmOverride(call))
            call.respond(HttpStatusCode.Accepted, res)
        }

        post("/api/v1/experiments/historical-replay") {
            val req = call.receive<HistoricalReplayRequest>()
            val res = autonomousCoordinator.runHistoricalPoolReplay(req, analyticsService, extractLlmOverride(call))
            call.respond(HttpStatusCode.OK, res)
        }

        // =====================================================================
        // A/B/C 正交对照实验框架（在线独立影子组 + 离线固定池回放 + 16 项全链路报告）
        // =====================================================================

        post("/api/v1/experiments/cohorts") {
            val req = runCatching { call.receive<CreateExperimentCohortRequest>() }
                .getOrDefault(CreateExperimentCohortRequest())
            val created = autonomousCoordinator.createExperimentCohort(req)
            call.respond(HttpStatusCode.Created, created)
        }

        get("/api/v1/experiments/cohorts") {
            val svc = experimentMetricsService
            if (svc == null) {
                call.respond(HttpStatusCode.ServiceUnavailable, ApiErrorResponse("METRICS_UNAVAILABLE", "实验评估模块未初始化"))
                return@get
            }
            val activeOnly = call.request.queryParameters["activeOnly"].equals("true", ignoreCase = true)
            call.respond(HttpStatusCode.OK, svc.listCohortSummaries(activeOnly = activeOnly))
        }

        post("/api/v1/experiments/cohorts/{groupId}/run") {
            val groupId = call.parameters["groupId"].orEmpty().trim()
            val req = runCatching { call.receive<RunExperimentCohortRequest>() }
                .getOrDefault(RunExperimentCohortRequest())
            val res = autonomousCoordinator.runExperimentCohortAsync(
                groupId = groupId,
                request = req,
                analyticsService = analyticsService,
                override = extractLlmOverride(call)
            )
            call.respond(HttpStatusCode.Accepted, res)
        }

        get("/api/v1/experiments/cohorts/{groupId}/report") {
            val svc = experimentMetricsService
            if (svc == null) {
                call.respond(HttpStatusCode.ServiceUnavailable, ApiErrorResponse("METRICS_UNAVAILABLE", "实验评估模块未初始化"))
                return@get
            }
            val groupId = call.parameters["groupId"].orEmpty().trim()
            val includeARaw = !call.request.queryParameters["includeARaw"].equals("false", ignoreCase = true)
            val report = withContext(Dispatchers.IO) {
                svc.buildCohortReport(
                    groupId = groupId,
                    includePaused = true,
                    includeARawReference = includeARaw
                )
            }
            call.respond(HttpStatusCode.OK, report)
        }

        post("/api/v1/experiments/ab-replay") {
            val svc = experimentMetricsService
            if (svc == null) {
                call.respond(HttpStatusCode.ServiceUnavailable, ApiErrorResponse("METRICS_UNAVAILABLE", "实验评估模块未初始化"))
                return@post
            }
            val req = call.receive<AbHistoricalReplayRequest>()
            val res = withContext(Dispatchers.IO) {
                autonomousCoordinator.runAbHistoricalReplay(
                    request = req,
                    analyticsService = analyticsService,
                    metricsService = svc,
                    override = extractLlmOverride(call)
                )
            }
            call.respond(HttpStatusCode.OK, res)
        }

        post("/api/v1/autonomous-cycles") {
            val req = runCatching { call.receive<CreateAutonomousCycleRequest>() }
                .getOrDefault(CreateAutonomousCycleRequest())
            val cycle = autonomousCoordinator.submitCycleAsync(req, extractLlmOverride(call))
            call.respond(HttpStatusCode.Accepted, cycle)
        }

        get("/api/v1/autonomous-cycles") {
            val pfId = call.request.queryParameters["portfolioId"]
            call.respond(autonomousCoordinator.listCyclesForPortfolio(pfId, limit = 15))
        }

        get("/api/v1/autonomous-cycles/{cycleId}") {
            val cycleId = call.parameters["cycleId"].orEmpty()
            val cycle = autonomousCoordinator.getCycle(cycleId)
            if (cycle == null) {
                call.respond(HttpStatusCode.NotFound, ApiErrorResponse("NOT_FOUND", "未找到自主选股任务 $cycleId"))
                return@get
            }
            call.respond(HttpStatusCode.OK, cycle)
        }

        patch("/api/v1/portfolios/{id}/config") {
            val id = call.parameters["id"].orEmpty()
            val req = call.receive<UpdatePortfolioConfigRequest>()
            val updated = paperTradingEngine.updatePortfolioConfig(id, req)
            call.respond(HttpStatusCode.OK, updated)
        }

        post("/api/v1/portfolios/{id}/reset") {
            val id = call.parameters["id"].orEmpty()
            val req = call.receive<ResetPortfolioRequest>()
            if (!req.confirmReset) {
                call.respond(
                    HttpStatusCode.BadRequest,
                    ApiErrorResponse("CONFIRM_REQUIRED", "重置模拟账户必须显式确认 confirmReset=true")
                )
                return@post
            }
            val nowStr = AShareTradingCalendar.nowShanghai().format(isoFmt)
            val fresh = paperRepo.resetPortfolio(
                portfolioId = id,
                newInitialCash = req.initialCash,
                newName = req.name,
                nowIso = nowStr
            )
            call.respond(HttpStatusCode.OK, fresh)
        }

        post("/api/v1/portfolios/{id}/settle-orders") {
            val id = call.parameters["id"].orEmpty()
            val dateParam = call.request.queryParameters["tradeDate"]?.trim()?.takeIf { it.isNotBlank() }
            val targetDate = if (dateParam != null) {
                LocalDate.parse(dateParam)
            } else {
                AShareTradingCalendar.nowShanghai().toLocalDate()
            }
            val res = paperTradingEngine.settlePendingOrders(id, targetDate)
            call.respond(HttpStatusCode.OK, res)
        }

        post("/api/v1/portfolios/{id}/refresh-valuation") {
            val id = call.parameters["id"].orEmpty()
            val dateParam = call.request.queryParameters["tradeDate"]?.trim()?.takeIf { it.isNotBlank() }
            val res = if (dateParam != null) {
                analyticsService.refreshValuationAndSnapshot(id, LocalDate.parse(dateParam))
            } else {
                analyticsService.refreshValuationAndSnapshot(id)
            }
            call.respond(HttpStatusCode.OK, res)
        }

        get("/api/v1/portfolios/{id}/orders/{orderId}") {
            val orderId = call.parameters["orderId"].orEmpty()
            val order = paperRepo.getOrder(orderId)
            if (order == null) {
                call.respond(HttpStatusCode.NotFound, ApiErrorResponse("NOT_FOUND", "未找到委托 $orderId"))
                return@get
            }
            call.respond(
                OrderDetailResponse(
                    order = order,
                    events = paperRepo.listOrderEvents(orderId),
                    fills = paperRepo.listFillsForOrder(orderId),
                    linkedDecision = repository.getDecision(order.decisionId)
                )
            )
        }

        post("/api/v1/portfolios/{id}/orders/{orderId}/cancel") {
            val id = call.parameters["id"].orEmpty()
            val orderId = call.parameters["orderId"].orEmpty()
            val cancelled = paperTradingEngine.cancelOrder(id, orderId)
            call.respond(HttpStatusCode.OK, cancelled)
        }

        get("/api/v1/evaluations") {
            val limit = call.request.queryParameters["limit"]?.toIntOrNull()?.coerceIn(1, 500) ?: 200
            call.respond(paperRepo.listDecisionEvaluations(limit))
        }
    }
}
