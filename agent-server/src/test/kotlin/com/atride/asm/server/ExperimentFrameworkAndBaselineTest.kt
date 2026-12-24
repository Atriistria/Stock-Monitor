package com.atride.asm.server

import ai.koog.agents.core.tools.ToolDescriptor
import ai.koog.prompt.Prompt
import ai.koog.prompt.dsl.ModerationResult
import ai.koog.prompt.executor.clients.LLMClient
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.llm.LLMProvider
import ai.koog.prompt.message.Message
import ai.koog.prompt.message.MessagePart
import ai.koog.prompt.message.ResponseMetaInfo
import com.atride.asm.server.agent.DeepSeekKoogLLMClient
import com.atride.asm.server.agent.LlmClientFactory
import com.atride.asm.server.agent.LlmRuntimeOverride
import com.atride.asm.server.agent.MarketDiscoveryAgent
import com.atride.asm.server.agent.PaperPortfolioReadPort
import com.atride.asm.server.agent.PerformanceFeedbackSnapshot
import com.atride.asm.server.agent.PortfolioSelfReviewAgent
import com.atride.asm.server.agent.SelfReviewMemoryItem
import com.atride.asm.server.agent.StockResearchAgentRunner
import com.atride.asm.server.analytics.ExperimentMetricsService
import com.atride.asm.server.analytics.MarketRegimeAndHealthService
import com.atride.asm.server.analytics.PortfolioAnalyticsService
import com.atride.asm.server.config.ServerConfig
import com.atride.asm.server.domain.AShareTradingCalendar
import com.atride.asm.server.domain.AgentDecisionValidator
import com.atride.asm.server.domain.AgentVersions
import com.atride.asm.server.domain.AnalysisTriggerType
import com.atride.asm.server.domain.AnnouncementRiskLevel
import com.atride.asm.server.domain.AutonomousCycleStatus
import com.atride.asm.server.domain.ConfidenceLabel
import com.atride.asm.server.domain.CreateAnalysisRunRequest
import com.atride.asm.server.domain.CreateAutonomousCycleRequest
import com.atride.asm.server.domain.CreateExperimentCohortRequest
import com.atride.asm.server.domain.DailyBar
import com.atride.asm.server.domain.DataQualityStatus
import com.atride.asm.server.domain.DataSufficiency
import com.atride.asm.server.domain.DecisionAction
import com.atride.asm.server.domain.DecisionEntryPlan
import com.atride.asm.server.domain.DecisionValidationStatus
import com.atride.asm.server.domain.DefensiveStance
import com.atride.asm.server.domain.EntryPlanType
import com.atride.asm.server.domain.ExperimentArmType
import com.atride.asm.server.domain.HealthStatusLevel
import com.atride.asm.server.domain.MarketSnapshotData
import com.atride.asm.server.domain.OrderCancelReason
import com.atride.asm.server.domain.OrderSide
import com.atride.asm.server.domain.OrderType
import com.atride.asm.server.domain.PaperOrderRecord
import com.atride.asm.server.domain.PaperOrderStatus
import com.atride.asm.server.domain.PaperPortfolioRecord
import com.atride.asm.server.domain.PaperPositionRecord
import com.atride.asm.server.domain.PortfolioHealthReport
import com.atride.asm.server.domain.PortfolioSelfReviewRecord
import com.atride.asm.server.domain.PromptProfileId
import com.atride.asm.server.domain.StockAnnouncementDigest
import com.atride.asm.server.domain.StockDecisionRecord
import com.atride.asm.server.domain.TechnicalIndicatorCalculator
import com.atride.asm.server.market.MarketCandidateStock
import com.atride.asm.server.market.MarketDataGateway
import com.atride.asm.server.market.StockQuoteDetail
import com.atride.asm.server.scheduler.AutonomousTradingCoordinator
import com.atride.asm.server.storage.PaperTradingRepository
import com.atride.asm.server.storage.SqliteAgentRepository
import com.atride.asm.server.trading.AShareTradingRules
import com.atride.asm.server.trading.PaperTradingEngine
import kotlinx.coroutines.test.runTest
import java.io.File
import java.time.LocalDate
import java.time.ZonedDateTime
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock

class ExperimentFrameworkAndBaselineTest {

    private class CapturingLlmClient(
        private val responder: (turn: Int, prompt: Prompt, tools: List<ToolDescriptor>) -> Message.Assistant
    ) : LLMClient() {
        private val counter = AtomicInteger(0)
        override fun llmProvider(): LLMProvider = LLMProvider.DeepSeek
        override suspend fun execute(prompt: Prompt, model: LLModel, tools: List<ToolDescriptor>): Message.Assistant {
            return responder(counter.incrementAndGet(), prompt, tools)
        }
        override suspend fun moderate(prompt: Prompt, model: LLModel): ModerationResult =
            ModerationResult(isHarmful = false, categories = emptyMap())
        override fun close() = Unit
    }

    private fun dumpPromptParts(prompt: Prompt): List<String> = prompt.messages.flatMap { msg ->
        msg.parts.mapNotNull { part ->
            when (part) {
                is MessagePart.Text -> part.text
                is MessagePart.Tool.Result -> part.output
                else -> null
            }
        }
    }

    private class TestMarketGateway(
        private val barsBySymbol: MutableMap<String, List<DailyBar>> = mutableMapOf(),
        private val quoteBySymbol: MutableMap<String, StockQuoteDetail> = mutableMapOf(),
        private var benchBars: List<DailyBar> = emptyList(),
        private var universe: List<MarketCandidateStock> = emptyList()
    ) : MarketDataGateway {
        override suspend fun getStockQuote(symbol: String, secIdHint: String): StockQuoteDetail? = quoteBySymbol[symbol]
        override suspend fun getDailyBars(symbol: String, limit: Int, fqt: Int, secIdHint: String): List<DailyBar> =
            barsBySymbol[symbol].orEmpty().takeLast(limit)
        override suspend fun getBenchmarkBars(secId: String, limit: Int): List<DailyBar> =
            benchBars.takeLast(limit)
        override suspend fun fetchActiveAShareUniverse(minTurnoverYi: Double, forceRefresh: Boolean): List<MarketCandidateStock> =
            universe
    }

    private fun newRepos(): Pair<SqliteAgentRepository, PaperTradingRepository> {
        val tempDb = File.createTempFile("exp_fw_test_", ".db").apply { deleteOnExit() }
        val agentRepo = SqliteAgentRepository(tempDb.absolutePath)
        val paperRepo = PaperTradingRepository(agentRepo)
        return agentRepo to paperRepo
    }

    private fun makeDecision(
        id: String,
        portfolioId: String?,
        symbol: String,
        stockName: String,
        date: String,
        action: DecisionAction,
        refPrice: Double,
        entryType: EntryPlanType = EntryPlanType.NEXT_SESSION_OPEN,
        limitPrice: Double? = null,
        experimentGroupId: String? = null,
        experimentArm: String? = null
    ): StockDecisionRecord = StockDecisionRecord(
        id = id,
        analysisRunId = "run_$id",
        portfolioId = portfolioId,
        symbol = symbol,
        stockName = stockName,
        decisionDate = date,
        generatedAt = "$date 14:35:00+08:00",
        generatedEpochMs = System.currentTimeMillis(),
        dataAsOf = "$date 14:35:00+08:00",
        action = action,
        summary = "单元测试决策",
        referencePrice = refPrice,
        entryPlan = DecisionEntryPlan(type = entryType, limitPrice = limitPrice),
        suggestedMaxPositionRatio = 0.25,
        dataSufficiency = DataSufficiency.MEDIUM,
        dataStatus = DataQualityStatus.NORMAL,
        confidenceLabel = ConfidenceLabel.MEDIUM,
        confidenceExplanation = "单测",
        modelId = "deepseek-flash",
        promptVersion = "PROMPT_TEST",
        indicatorVersion = TechnicalIndicatorCalculator.INDICATOR_VERSION,
        toolSchemaVersion = AgentVersions.TOOL_SCHEMA_VERSION,
        strategyVersion = "STRAT_TEST",
        tradingRuleVersion = AShareTradingRules.RULE_VERSION,
        inputSnapshotId = "snap_$id",
        rawOutputJson = "{}",
        validationStatus = DecisionValidationStatus.VALID,
        triggerType = AnalysisTriggerType.DAILY_AUTO,
        enableThinking = true,
        reasoningEffort = "high",
        resolvedModelId = "deepseek-flash-1214",
        experimentGroupId = experimentGroupId,
        experimentArm = experimentArm
    )

    private fun buildTrendBars(startDate: LocalDate, count: Int, basePrice: Double): List<DailyBar> {
        val list = mutableListOf<DailyBar>()
        var d = startDate
        val p = basePrice
        repeat(count) { i ->
            while (!AShareTradingCalendar.isTradingDay(d)) d = d.plusDays(1)
            val close = AShareTradingRules.round2(p + i * 0.05)
            list += DailyBar(
                date = d.toString(),
                open = AShareTradingRules.round2(close - 0.08),
                high = AShareTradingRules.round2(close + 0.15),
                low = AShareTradingRules.round2(close - 0.15),
                close = close,
                volume = 800_000L,
                turnoverYi = 3.5,
                changeRatePct = 0.5
            )
            d = d.plusDays(1)
        }
        return list
    }

    // -------------------------------------------------------------------------
    // 1. Clean Baseline 修复1：DecisionEvaluationRecord 按 portfolioId 严格隔离
    // -------------------------------------------------------------------------

    @Test
    fun cleanBaseline_decisionEvaluations_isolatedByPortfolioId_andSelfReviewNeverLeaksAcrossPortfolios() = runTest {
        val (agentRepo, paperRepo) = newRepos()
        val bars601825 = listOf(
            DailyBar("2026-12-01", 10.0, 10.2, 9.9, 10.0, 500_000, 2.0),
            DailyBar("2026-12-02", 10.1, 10.5, 10.0, 10.4, 520_000, 2.1),
            DailyBar("2026-12-03", 10.4, 10.8, 10.3, 10.6, 540_000, 2.2)
        )
        val bars300750 = listOf(
            DailyBar("2026-12-01", 200.0, 202.0, 198.0, 200.0, 500_000, 10.0),
            DailyBar("2026-12-02", 198.0, 199.0, 194.0, 195.0, 520_000, 10.0),
            DailyBar("2026-12-03", 195.0, 196.0, 191.0, 192.0, 540_000, 10.0)
        )
        val gateway = TestMarketGateway(
            barsBySymbol = mutableMapOf("601825" to bars601825, "300750" to bars300750)
        )
        val analytics = PortfolioAnalyticsService(agentRepo, paperRepo, gateway)

        val pfA = paperRepo.createPortfolio(name = "账户A", promptProfileId = PromptProfileId.AUTONOMOUS_FREE)
        val pfB = paperRepo.createPortfolio(name = "账户B", promptProfileId = PromptProfileId.DEFENSIVE_CONSERVATIVE)

        agentRepo.saveDecisionAsLatestForDate(makeDecision("dec_A", pfA.id, "601825", "沪农商行", "2026-12-01", DecisionAction.BUY, 10.0))
        agentRepo.saveDecisionAsLatestForDate(makeDecision("dec_B", pfB.id, "300750", "宁德时代", "2026-12-01", DecisionAction.BUY, 200.0))

        analytics.refreshDecisionEvaluations(LocalDate.of(2026, 12, 3))

        val evalsA = paperRepo.listDecisionEvaluationsForPortfolio(pfA.id)
        val evalsB = paperRepo.listDecisionEvaluationsForPortfolio(pfB.id)
        assertTrue(evalsA.isNotEmpty())
        assertTrue(evalsB.isNotEmpty())
        assertTrue(evalsA.all { it.portfolioId == pfA.id && it.symbol == "601825" })
        assertTrue(evalsB.all { it.portfolioId == pfB.id && it.symbol == "300750" })

        val capturedPrompt = AtomicReference("")
        val reviewReply = """
            {
              "selfScore": 70,
              "headline": "仅复盘账户A",
              "pnlAttribution": "仅基于账户A自身轨迹复盘",
              "whatWorkedWell": ["纪律清晰"],
              "mistakesAndBlindSpots": [],
              "tradeReflections": [],
              "hypothesisVerdicts": [],
              "nextSessionRules": ["继续保持独立评估"]
            }
        """.trimIndent()
        val reviewAgent = PortfolioSelfReviewAgent(
            config = ServerConfig(deepSeekApiKey = "sk-test"),
            agentRepo = agentRepo,
            paperRepo = paperRepo,
            analyticsService = analytics,
            llmClientFactory = LlmClientFactory { _, _, modelId, _ ->
                CapturingLlmClient { _, prompt, _ ->
                    capturedPrompt.set(dumpPromptParts(prompt).joinToString("\n"))
                    Message.Assistant(listOf(MessagePart.Text(reviewReply)), ResponseMetaInfo(Clock.System.now()))
                } to DeepSeekKoogLLMClient.buildDeepSeekModel(modelId)
            },
            clockProvider = { ZonedDateTime.of(2026, 12, 3, 15, 15, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI) }
        )

        val reviewA = reviewAgent.generateManualReview(pfA.id, "2026-12-03")
        assertNotNull(reviewA)
        val sentText = capturedPrompt.get()
        assertTrue(sentText.contains("601825"), "账户A复盘应包含自身 601825 评估")
        assertFalse(sentText.contains("300750"), "账户A复盘绝不得泄漏账户B的 300750 评估")
    }

    // -------------------------------------------------------------------------
    // 2. Clean Baseline 修复2：多日限价单在到期日 09:31 不提前过期，盘中可成交，盘后才过期
    // -------------------------------------------------------------------------

    @Test
    fun cleanBaseline_multiDayLimitOrder_survives0931OnExpireDate_fillsIntraday_andExpiresAfterClose() = runTest {
        val (agentRepo, paperRepo) = newRepos()
        val currentClock = AtomicReference(ZonedDateTime.of(2026, 12, 2, 15, 20, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI))
        val gateway = TestMarketGateway(
            barsBySymbol = mutableMapOf(
                "601825" to listOf(
                    DailyBar("2026-12-03", 10.30, 10.50, 10.20, 10.40, 800_000, 3.0),
                    DailyBar("2026-12-04", 10.40, 10.60, 10.25, 10.35, 800_000, 3.0),
                    DailyBar("2026-12-07", 10.35, 10.45, 10.20, 10.30, 800_000, 3.0)
                )
            ),
            quoteBySymbol = mutableMapOf(
                "601825" to StockQuoteDetail("601825", "沪农商行", "1.601825", "SSE", 10.40, 10.35, 10.45, 10.30, 10.35, 11.39, 9.32, 0, 1796600000L),
                "600036" to StockQuoteDetail("600036", "招商银行", "1.600036", "SSE", 30.80, 30.60, 31.00, 30.50, 30.60, 33.66, 27.54, 0, 1796600000L)
            )
        )
        val engine = PaperTradingEngine(paperRepo, gateway, clockProvider = { currentClock.get() })
        val pf = engine.getOrCreateActivePortfolio()

        // 2026-12-02 盘后挂 3 日限价买单 -> effective=2026-12-03, expire=2026-12-07 (跳过周末 12-05/12-06)
        val dec1 = makeDecision("dec_lim1", pf.id, "601825", "沪农商行", "2026-12-02", DecisionAction.BUY, 10.30, EntryPlanType.CONDITIONAL_LIMIT, 10.00)
        val ord1 = engine.onDecisionGenerated(dec1, pf.id)!!
        assertEquals(OrderType.LIMIT, ord1.orderType)
        assertEquals("2026-12-03", ord1.effectiveTradeDate)
        assertEquals("2026-12-07", ord1.expireDate)

        // 到期日 2026-12-07 09:31 盘中价格 10.40 未击穿 10.00 -> 严禁提前过期！
        currentClock.set(ZonedDateTime.of(2026, 12, 7, 9, 31, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI))
        val res0931 = engine.settlePendingOrders(pf.id, LocalDate.of(2026, 12, 7))
        assertEquals(0, res0931.expiredCount)
        assertEquals(PaperOrderStatus.PENDING, paperRepo.getOrder(ord1.id)!!.status)

        // 同日 14:00 价格回落击穿 10.00（现价 9.95）-> 应顺利成交！
        gateway.setQuoteForTest(
            "601825",
            StockQuoteDetail("601825", "沪农商行", "1.601825", "SSE", 9.95, 10.35, 10.45, 9.92, 10.35, 11.39, 9.32, 0, 1796620000L)
        )
        currentClock.set(ZonedDateTime.of(2026, 12, 7, 14, 0, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI))
        val res1400 = engine.settlePendingOrders(pf.id, LocalDate.of(2026, 12, 7))
        assertEquals(1, res1400.filledCount)
        assertEquals(PaperOrderStatus.FILLED, paperRepo.getOrder(ord1.id)!!.status)

        // 第二笔未击穿的限价单，在到期日 15:10 盘后确认时应正常过期
        currentClock.set(ZonedDateTime.of(2026, 12, 2, 15, 20, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI))
        val dec2 = makeDecision("dec_lim2", pf.id, "600036", "招商银行", "2026-12-02", DecisionAction.BUY, 30.80, EntryPlanType.CONDITIONAL_LIMIT, 29.00)
        val ord2 = engine.onDecisionGenerated(dec2, pf.id)!!
        gateway.setBarsForTest("600036", listOf(DailyBar("2026-12-07", 30.60, 31.00, 30.20, 30.50, 900_000, 20.0)))
        currentClock.set(ZonedDateTime.of(2026, 12, 7, 15, 10, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI))
        val res1510 = engine.settlePendingOrders(pf.id, LocalDate.of(2026, 12, 7))
        assertEquals(1, res1510.expiredCount)
        assertEquals(PaperOrderStatus.EXPIRED, paperRepo.getOrder(ord2.id)!!.status)
    }

    // -------------------------------------------------------------------------
    // 3. Clean Baseline 修复3-5：fundamentals 状态、策略配置真相与 Thinking/Model 审计持久化
    // -------------------------------------------------------------------------

    @Test
    fun cleanBaseline_fundamentalsScopeAndAuditMetadata_persistedCorrectly() = runTest {
        val bars = buildTrendBars(LocalDate.of(2026, 8, 1), 80, 10.0)
        val lastBar = bars.last()
        val ind = TechnicalIndicatorCalculator.calculate(bars, isForwardAdjusted = true)!!
        val marketSnap = MarketSnapshotData(
            symbol = "601825",
            name = "沪农商行",
            exchange = "SSE",
            tradeDate = lastBar.date,
            open = lastBar.open,
            high = lastBar.high,
            low = lastBar.low,
            close = lastBar.close,
            previousClose = lastBar.open,
            volume = lastBar.volume,
            turnoverYi = lastBar.turnoverYi,
            changeRatePct = lastBar.changeRatePct,
            dataAsOf = "${lastBar.date} 15:00:00+08:00",
            fetchedAt = "${lastBar.date} 15:10:00+08:00"
        )
        val digest = StockAnnouncementDigest(
            symbol = "601825",
            tradeDate = lastBar.date,
            highestRisk14d = AnnouncementRiskLevel.NEUTRAL,
            fetchedAt = "${lastBar.date} 15:10:00+08:00"
        )
        val rawDecisionJson = """
            {
              "symbol": "601825",
              "decisionDate": "${lastBar.date}",
              "action": "BUY",
              "summary": "基本面与技术面共振",
              "referencePrice": ${lastBar.close},
              "entryPlan": { "type": "NEXT_SESSION_OPEN", "conditions": ["次日开盘介入"] },
              "riskPlan": {
                "invalidationConditions": ["跌破MA20"],
                "riskFactors": ["大盘波动"],
                "suggestedMaxPositionRatio": 0.25
              },
              "evidence": {
                "supporting": ["均线多头", "同花顺基本面稳健"],
                "contradicting": ["短线乖离率略高"]
              },
              "dataAssessment": {
                "sufficiency": "HIGH",
                "missingData": [],
                "limitations": []
              },
              "confidenceLabel": "HIGH",
              "confidenceExplanation": "量价+公告+财务齐全"
            }
        """.trimIndent()

        // 3a. Validator 在已获取公告 + 同花顺基本面时，不再将 fundamentals 标为 unavailable，也不降级 HIGH 充分度
        val validated = AgentDecisionValidator.validateAndBuild(
            rawOutput = rawDecisionJson,
            runId = "run_f1",
            symbol = "601825",
            stockName = "沪农商行",
            tradeDate = lastBar.date,
            observedMarket = marketSnap,
            observedIndicators = ind,
            observedBenchmark = null,
            inputSnapshotId = "snap_f1",
            toolTraceIds = listOf("t1", "t2"),
            dataSourcesUsed = listOf("market-snapshot-raw", "technical-indicators", "hithink-fundamentals"),
            modelId = "deepseek-flash",
            promptVersion = "V_TEST",
            toolSchemaVersion = AgentVersions.TOOL_SCHEMA_VERSION,
            strategyVersion = "S_TEST",
            triggerType = AnalysisTriggerType.USER_MANUAL,
            rerunReason = null,
            observedAnnouncements = digest,
            observedHithinkFundamentals = true,
            enableThinking = true,
            reasoningEffort = "high",
            resolvedModelId = "deepseek-v3.2-flash-1214"
        )
        assertEquals(DecisionValidationStatus.VALID, validated.validationStatus)
        assertEquals(AgentVersions.PHASE2_ANALYSIS_SCOPE_FULL, validated.analysisScope)
        assertFalse("fundamentals" in validated.unavailableSources)
        assertEquals(DataSufficiency.HIGH, validated.dataSufficiency)
        assertEquals(true, validated.enableThinking)
        assertEquals("high", validated.reasoningEffort)
        assertEquals("deepseek-v3.2-flash-1214", validated.resolvedModelId)

        // 3b. StockResearchAgentRunner 端到端持久化 resolvedModelId / enableThinking / reasoningEffort 到 AnalysisRun 与 StockDecision
        val (agentRepo, _) = newRepos()
        val gateway = TestMarketGateway(
            barsBySymbol = mutableMapOf("601825" to bars),
            quoteBySymbol = mutableMapOf(
                "601825" to StockQuoteDetail("601825", "沪农商行", "1.601825", "SSE", lastBar.close, lastBar.open, lastBar.high, lastBar.low, lastBar.open, lastBar.close * 1.1, lastBar.close * 0.9, 0, 1796200000L)
            ),
            benchBars = bars
        )
        val runner = StockResearchAgentRunner(
            config = ServerConfig(deepSeekApiKey = "sk-test", deepSeekThinking = true, deepSeekReasoningEffort = "high"),
            marketGateway = gateway,
            repository = agentRepo,
            llmClientFactory = LlmClientFactory { _, _, modelId, _ ->
                CapturingLlmClient { turn, _, _ ->
                    val meta = ResponseMetaInfo(Clock.System.now(), modelId = "deepseek-flash-resolved-1214")
                    when (turn) {
                        1 -> Message.Assistant(listOf(MessagePart.Tool.Call("c0", "get_market_snapshot", """{"symbol":"601825"}""")), meta)
                        2 -> Message.Assistant(listOf(MessagePart.Tool.Call("c1", "get_daily_bars", """{"symbol":"601825","days":90}""")), meta)
                        3 -> Message.Assistant(listOf(MessagePart.Tool.Call("c2", "get_technical_indicators", """{"symbol":"601825"}""")), meta)
                        4 -> Message.Assistant(listOf(MessagePart.Tool.Call("c3", "get_strategy_config", "{}")), meta)
                        else -> Message.Assistant(listOf(MessagePart.Text(rawDecisionJson)), meta)
                    }
                } to DeepSeekKoogLLMClient.buildDeepSeekModel(modelId)
            }
        )
        val detail = runner.executeSyncForTest(
            request = CreateAnalysisRunRequest(symbol = "601825", stockName = "沪农商行", tradeDate = lastBar.date),
            override = LlmRuntimeOverride(enableThinking = true, reasoningEffort = "high")
        )
        assertEquals(true, detail.run.enableThinking)
        assertEquals("high", detail.run.reasoningEffort)
        assertEquals("deepseek-flash-resolved-1214", detail.run.resolvedModelId)
        val savedDec = detail.decision
        assertNotNull(savedDec)
        assertEquals(DecisionValidationStatus.VALID, savedDec.validationStatus)
        assertEquals(true, savedDec.enableThinking)
        assertEquals("high", savedDec.reasoningEffort)
        assertEquals("deepseek-flash-resolved-1214", savedDec.resolvedModelId)
        assertNotNull(detail.toolTraces.firstOrNull { it.toolName == "get_strategy_config" })
    }

    // -------------------------------------------------------------------------
    // 4. B1 / B2 / B3 信号正交隔离 + 组级共享随机种子
    // -------------------------------------------------------------------------

    @Test
    fun experimentArms_B1_B2_B3_decoupleSignalsOrthogonally_andShareCohortRandomSeed() = runTest {
        val (agentRepo, paperRepo) = newRepos()
        val bars = buildTrendBars(LocalDate.of(2026, 8, 1), 80, 3500.0)
        val lastDate = bars.last().date
        val universe = (1..120).map { idx ->
            val sym = String.format("60%04d", 1000 + idx)
            MarketCandidateStock(
                symbol = sym,
                name = "测试股$idx",
                secId = "1.$sym",
                board = "MAIN_BOARD",
                price = 10.0 + (idx % 20) * 0.5,
                changeRatePct = ((idx % 15) - 7).toDouble(),
                amplitudePct = 2.5,
                turnoverRatePct = 2.0,
                turnoverYi = 2.0 + (idx % 10) * 0.5,
                volumeRatio = 1.2,
                peDynamic = 15.0,
                pb = 1.8,
                marketCapYi = 80.0 + idx * 5.0,
                industry = "机械"
            )
        }
        val gateway = TestMarketGateway(benchBars = bars, universe = universe)
        val engine = PaperTradingEngine(paperRepo, gateway)
        val regimeService = MarketRegimeAndHealthService(gateway)

        val readPort = object : PaperPortfolioReadPort {
            override fun getActivePortfolio(): PaperPortfolioRecord = engine.getOrCreateActivePortfolio()
            override fun getPortfolioById(portfolioId: String): PaperPortfolioRecord? = paperRepo.getPortfolio(portfolioId)
            override fun getPositionForSymbol(portfolioId: String, symbol: String): PaperPositionRecord? = null
            override fun listActiveOrdersForSymbol(portfolioId: String, symbol: String): List<PaperOrderRecord> = emptyList()
            override fun countActivePositions(portfolioId: String): Int = 0
            override fun getPerformanceFeedback(portfolioId: String): PerformanceFeedbackSnapshot {
                val sr = paperRepo.listSelfReviews(portfolioId, limit = 1).map {
                    SelfReviewMemoryItem(it.tradeDate, it.selfScore, it.headline, it.mistakesAndBlindSpots, it.nextSessionRules)
                }
                return PerformanceFeedbackSnapshot(
                    portfolioId = portfolioId,
                    promptProfileId = PromptProfileId.AUTONOMOUS_FREE.name,
                    cumulativeReturnPct = 0.0,
                    maxDrawdownPct = 0.0,
                    realizedPnlCny = 0.0,
                    unrealizedPnlCny = 0.0,
                    completedTradeCount = 0,
                    winRatePct = null,
                    recentSelfReviews = sr
                )
            }
            override fun getLatestSelfReview(portfolioId: String): SelfReviewMemoryItem? =
                paperRepo.listSelfReviews(portfolioId, limit = 1).firstOrNull()?.let {
                    SelfReviewMemoryItem(it.tradeDate, it.selfScore, it.headline, it.mistakesAndBlindSpots, it.nextSessionRules)
                }
            override fun getPortfolioHealth(portfolioId: String): PortfolioHealthReport = PortfolioHealthReport(
                overallScore = 88,
                status = HealthStatusLevel.HEALTHY,
                statusLabel = "健康",
                summary = "组合体检健康分88"
            )
        }

        val runner = StockResearchAgentRunner(
            config = ServerConfig(deepSeekApiKey = "sk-test"),
            marketGateway = gateway,
            repository = agentRepo,
            portfolioReadPort = readPort
        )
        val discoveryPlaceholder = MarketDiscoveryAgent(ServerConfig(deepSeekApiKey = "sk-test"), gateway, portfolioReadPort = readPort, regimeAndHealthService = regimeService)
        val coordinator = AutonomousTradingCoordinator(ServerConfig(deepSeekApiKey = "sk-test"), agentRepo, paperRepo, discoveryPlaceholder, runner, engine)

        val cohort = coordinator.createExperimentCohort(CreateExperimentCohortRequest(groupName = "正交信号验证"))
        assertEquals(8, cohort.arms.size)

        // 为 A_CLEAN / B1 / B2 / B3 注入相同的复盘规则用于检验隔离
        val armPortfolios = cohort.arms.associate { it.armType to paperRepo.getPortfolio(it.portfolioId)!! }
        listOf(ExperimentArmType.A_CLEAN, ExperimentArmType.B1, ExperimentArmType.B2, ExperimentArmType.B3).forEach { arm ->
            val pf = armPortfolios[arm]!!
            paperRepo.saveSelfReview(
                PortfolioSelfReviewRecord(
                    id = "sr_${pf.id}",
                    portfolioId = pf.id,
                    tradeDate = lastDate,
                    triggerSource = "TEST",
                    selfScore = 76,
                    headline = "测试复盘",
                    pnlAttribution = "测试",
                    mistakesAndBlindSpots = listOf("TEST_BLINDSPOT_TOKEN"),
                    nextSessionRules = listOf("TEST_CONSERVATIVE_RULE_XYZ"),
                    createdAt = "$lastDate 15:15:00+08:00"
                )
            )
        }

        suspend fun runDiscoveryCapture(pf: PaperPortfolioRecord): Pair<String, List<String>> {
            val allMessages = CopyOnWriteArrayList<String>()
            val agent = MarketDiscoveryAgent(
                config = ServerConfig(deepSeekApiKey = "sk-test"),
                marketGateway = gateway,
                llmClientFactory = LlmClientFactory { _, _, modelId, _ ->
                    CapturingLlmClient { turn, prompt, _ ->
                        allMessages.clear()
                        allMessages.addAll(dumpPromptParts(prompt))
                        val meta = ResponseMetaInfo(Clock.System.now())
                        when (turn) {
                            1 -> Message.Assistant(listOf(MessagePart.Tool.Call("t1", "get_portfolio_state", "{}")), meta)
                            2 -> Message.Assistant(listOf(MessagePart.Tool.Call("t2", "get_market_regime", "{}")), meta)
                            3 -> Message.Assistant(listOf(MessagePart.Tool.Call("t3", "get_performance_feedback", "{}")), meta)
                            4 -> Message.Assistant(listOf(MessagePart.Tool.Call("t4", "explore_broad_market", """{"gainersCount":5,"losersCount":5,"randomCount":10,"minTurnoverYi":0.5}""")), meta)
                            else -> Message.Assistant(
                                listOf(MessagePart.Text("""{"defensiveStance":"DEFENSIVE_CASH","marketRegimeSummary":"test","selectedCandidates":[]}""")),
                                meta
                            )
                        }
                    } to DeepSeekKoogLLMClient.buildDeepSeekModel(modelId)
                },
                portfolioReadPort = readPort,
                regimeAndHealthService = regimeService
            )
            agent.discover(pf, emptyList(), lastDate, maxCandidates = 3)
            val combined = allMessages.joinToString("\n---\n")
            return combined to allMessages.toList()
        }

        val (aCleanDump, aCleanMsgs) = runDiscoveryCapture(armPortfolios[ExperimentArmType.A_CLEAN]!!)
        val (b1Dump, _) = runDiscoveryCapture(armPortfolios[ExperimentArmType.B1]!!)
        val (b2Dump, _) = runDiscoveryCapture(armPortfolios[ExperimentArmType.B2]!!)
        val (b3Dump, b3Msgs) = runDiscoveryCapture(armPortfolios[ExperimentArmType.B3]!!)

        // A_CLEAN：同时包含复盘规则、建议仓位上限与组合体检分
        assertTrue(aCleanDump.contains("TEST_CONSERVATIVE_RULE_XYZ"))
        assertTrue(aCleanDump.contains("suggestedMaxPositionPct"))
        assertTrue(aCleanDump.contains("actionGuidance"))
        assertTrue(aCleanDump.contains("组合体检健康分88"))

        // B1：仅剥离复盘规则与 mistakesAndBlindSpots，保留市场建议与体检分
        assertFalse(b1Dump.contains("TEST_CONSERVATIVE_RULE_XYZ"))
        assertFalse(b1Dump.contains("TEST_BLINDSPOT_TOKEN"))
        assertTrue(b1Dump.contains("suggestedMaxPositionPct"))
        assertTrue(b1Dump.contains("组合体检健康分88"))

        // B2：仅客观化市场与体检工具，保留复盘规则
        assertTrue(b2Dump.contains("TEST_CONSERVATIVE_RULE_XYZ"))
        assertFalse(b2Dump.contains("suggestedMaxPositionPct"))
        assertFalse(b2Dump.contains("actionGuidance"))
        assertFalse(b2Dump.contains("组合体检健康分88"))

        // B3：两者同时剥离
        assertFalse(b3Dump.contains("TEST_CONSERVATIVE_RULE_XYZ"))
        assertFalse(b3Dump.contains("TEST_BLINDSPOT_TOKEN"))
        assertFalse(b3Dump.contains("suggestedMaxPositionPct"))
        assertFalse(b3Dump.contains("actionGuidance"))
        assertFalse(b3Dump.contains("组合体检健康分88"))

        // 同实验组内 explore_broad_market 的分层随机抽样必须完全一致（共享组级种子）
        val aCleanBroad = aCleanMsgs.first { it.contains("randomExplore") }
        val b3Broad = b3Msgs.first { it.contains("randomExplore") }
        assertEquals(aCleanBroad, b3Broad, "同实验组不同臂必须共享完全相同的随机候选桶")
    }

    // -------------------------------------------------------------------------
    // 5. C1a / C1b / C2 / A_CLEAN / CASH_BENCHMARK 执行策略与结构化撤单原因
    // -------------------------------------------------------------------------

    @Test
    fun experimentArms_C1a_C1b_C2_legacyAndCash_enforceExactExecutionSemantics() = runTest {
        val (agentRepo, paperRepo) = newRepos()
        val clockRef = AtomicReference(ZonedDateTime.of(2026, 12, 2, 15, 20, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI))
        val gateway = TestMarketGateway(
            barsBySymbol = mutableMapOf(
                "601825" to listOf(
                    DailyBar("2026-12-03", 10.10, 10.30, 10.05, 10.20, 1_000_000, 5.0),
                    DailyBar("2026-12-04", 10.20, 10.40, 10.10, 10.30, 1_000_000, 5.0)
                )
            )
        )
        val engine = PaperTradingEngine(paperRepo, gateway, clockProvider = { clockRef.get() })
        val runner = StockResearchAgentRunner(ServerConfig(deepSeekApiKey = "sk-test"), gateway, agentRepo)
        val discovery = MarketDiscoveryAgent(ServerConfig(deepSeekApiKey = "sk-test"), gateway)
        val coordinator = AutonomousTradingCoordinator(ServerConfig(deepSeekApiKey = "sk-test"), agentRepo, paperRepo, discovery, runner, engine)

        val cohort = coordinator.createExperimentCohort(
            CreateExperimentCohortRequest(
                groupName = "执行对照",
                c1bMaxBuyLimitDiscountPct = 0.8,
                c1LimitReplaceThresholdPct = 1.5
            )
        )
        val byArm = cohort.arms.associate { it.armType to it.portfolioId }

        // 5a. C1a：同意图小幅改价(<1.5%)保留原挂单；大幅改价(>=1.5%)明确替换；转 WATCH 记录 VIEW_FLIPPED_WATCH
        val c1aId = byArm[ExperimentArmType.C1_LIFECYCLE]!!
        val c1aOrd1 = engine.onDecisionGenerated(
            makeDecision("c1a_d1", c1aId, "601825", "沪农商行", "2026-12-02", DecisionAction.BUY, 10.00, EntryPlanType.CONDITIONAL_LIMIT, 9.80),
            c1aId
        )!!
        assertEquals(9.80, c1aOrd1.limitPrice)
        assertEquals(9.80, c1aOrd1.aiRequestedLimitPrice)

        clockRef.set(ZonedDateTime.of(2026, 12, 3, 15, 20, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI))
        val c1aOrd2 = engine.onDecisionGenerated(
            makeDecision("c1a_d2", c1aId, "601825", "沪农商行", "2026-12-03", DecisionAction.BUY, 10.00, EntryPlanType.CONDITIONAL_LIMIT, 9.85),
            c1aId
        )!!
        assertEquals(c1aOrd1.id, c1aOrd2.id, "C1a 同意图价差0.51%<1.5% 必须保留原挂单且不重复下单")
        assertEquals(PaperOrderStatus.PENDING, paperRepo.getOrder(c1aOrd1.id)!!.status)
        assertEquals(1, paperRepo.listOrders(c1aId).size)

        // 价差 >= 1.5%（10.20 vs 9.80 = 4.08%）-> 明确替换
        val c1aOrd3 = engine.onDecisionGenerated(
            makeDecision("c1a_d3", c1aId, "601825", "沪农商行", "2026-12-03", DecisionAction.BUY, 10.30, EntryPlanType.CONDITIONAL_LIMIT, 10.20),
            c1aId
        )!!
        assertTrue(c1aOrd3.id != c1aOrd1.id)
        val oldC1a = paperRepo.getOrder(c1aOrd1.id)!!
        assertEquals(PaperOrderStatus.CANCELLED, oldC1a.status)
        assertEquals(OrderCancelReason.EXPLICIT_PRICE_REPLACE, oldC1a.cancelReasonCode)

        // 观点翻转为 WATCH -> VIEW_FLIPPED_WATCH
        engine.onDecisionGenerated(
            makeDecision("c1a_d4", c1aId, "601825", "沪农商行", "2026-12-04", DecisionAction.WATCH, 10.30),
            c1aId
        )
        val watchCancelled = paperRepo.getOrder(c1aOrd3.id)!!
        assertEquals(PaperOrderStatus.CANCELLED, watchCancelled.status)
        assertEquals(OrderCancelReason.VIEW_FLIPPED_WATCH, watchCancelled.cancelReasonCode)

        // 5b. A_CLEAN：保持旧逻辑跨日改价撤单并打标 SAME_INTENT_REDUNDANT_LEGACY
        val aCleanId = byArm[ExperimentArmType.A_CLEAN]!!
        clockRef.set(ZonedDateTime.of(2026, 12, 2, 15, 20, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI))
        val acOrd1 = engine.onDecisionGenerated(
            makeDecision("ac_d1", aCleanId, "601825", "沪农商行", "2026-12-02", DecisionAction.BUY, 10.00, EntryPlanType.CONDITIONAL_LIMIT, 9.80),
            aCleanId
        )!!
        clockRef.set(ZonedDateTime.of(2026, 12, 3, 15, 20, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI))
        engine.onDecisionGenerated(
            makeDecision("ac_d2", aCleanId, "601825", "沪农商行", "2026-12-03", DecisionAction.BUY, 10.00, EntryPlanType.CONDITIONAL_LIMIT, 9.85),
            aCleanId
        )
        val acOrd1After = paperRepo.getOrder(acOrd1.id)!!
        assertEquals(PaperOrderStatus.CANCELLED, acOrd1After.status)
        assertEquals(OrderCancelReason.SAME_INTENT_REDUNDANT_LEGACY, acOrd1After.cancelReasonCode)

        // 5c. C1b：独立参数 -0.8% 折价护栏调整委托限价为 9.92，同时完整保留 aiRequestedLimitPrice=9.50
        val c1bId = byArm[ExperimentArmType.C1_GUARDRAIL]!!
        clockRef.set(ZonedDateTime.of(2026, 12, 2, 15, 20, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI))
        val c1bOrd = engine.onDecisionGenerated(
            makeDecision("c1b_d1", c1bId, "601825", "沪农商行", "2026-12-02", DecisionAction.BUY, 10.00, EntryPlanType.CONDITIONAL_LIMIT, 9.50),
            c1bId
        )!!
        assertEquals(OrderType.LIMIT, c1bOrd.orderType)
        assertEquals(9.92, c1bOrd.limitPrice)
        assertEquals(9.50, c1bOrd.aiRequestedLimitPrice)
        assertTrue(c1bOrd.limitAdjustmentNote.orEmpty().contains("C1b折价护栏"))

        // 5d. C2：将限价买单路由为 NEXT_SESSION_OPEN 市价委托，同滑点与费用成交
        val c2Id = byArm[ExperimentArmType.C2_MARKET]!!
        val c2Ord = engine.onDecisionGenerated(
            makeDecision("c2_d1", c2Id, "601825", "沪农商行", "2026-12-02", DecisionAction.BUY, 10.00, EntryPlanType.CONDITIONAL_LIMIT, 9.50),
            c2Id
        )!!
        assertEquals(OrderType.NEXT_SESSION_OPEN, c2Ord.orderType)
        assertNull(c2Ord.limitPrice)
        assertEquals(9.50, c2Ord.aiRequestedLimitPrice)
        clockRef.set(ZonedDateTime.of(2026, 12, 3, 9, 35, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI))
        val settleC2 = engine.settlePendingOrders(c2Id, LocalDate.of(2026, 12, 3))
        assertEquals(1, settleC2.filledCount)
        val c2Fill = paperRepo.listFills(c2Id).first()
        assertEquals(AShareTradingRules.round2(10.10 * 1.001), c2Fill.fillPrice)
        assertTrue(c2Fill.totalFees >= 5.0)

        // 5e. CASH_BENCHMARK：0 Token 直接完成，0 委托，100% 现金
        val cashId = byArm[ExperimentArmType.CASH_BENCHMARK]!!
        val cashCycle = coordinator.submitCycleAsync(CreateAutonomousCycleRequest(portfolioId = cashId, tradeDate = "2026-12-02"))
        assertEquals(AutonomousCycleStatus.COMPLETED, cashCycle.status)
        assertEquals(DefensiveStance.DEFENSIVE_CASH, cashCycle.defensiveStance)
        assertTrue(paperRepo.listOrders(cashId).isEmpty())
    }

    // -------------------------------------------------------------------------
    // 6. 生产隔离：影子实验账户与影子决策绝不污染生产账户列表、看板与自选股最新决策
    // -------------------------------------------------------------------------

    @Test
    fun productionIsolation_shadowCohortAndShadowDecisions_invisibleToProductionApis() = runTest {
        val (agentRepo, paperRepo) = newRepos()
        val gateway = TestMarketGateway()
        val engine = PaperTradingEngine(paperRepo, gateway)
        val runner = StockResearchAgentRunner(ServerConfig(deepSeekApiKey = "sk-test"), gateway, agentRepo)
        val discovery = MarketDiscoveryAgent(ServerConfig(deepSeekApiKey = "sk-test"), gateway)
        val coordinator = AutonomousTradingCoordinator(ServerConfig(deepSeekApiKey = "sk-test"), agentRepo, paperRepo, discovery, runner, engine)

        val prodPf = engine.getOrCreateActivePortfolio()
        val cohort = coordinator.createExperimentCohort(CreateExperimentCohortRequest(groupName = "隔离验证"))

        // 生产列表只含 1 个生产账户，不含 8 个影子账户
        val prodList = paperRepo.listActivePortfolios()
        assertEquals(1, prodList.size)
        assertEquals(prodPf.id, prodList.first().id)

        // 包含实验时返回全部 9 个
        assertEquals(9, paperRepo.listActivePortfolios(includeExperiments = true).size)

        // 影子决策绝不覆盖生产股票的最新决策与个股历史列表
        val shadowId = cohort.arms.first().portfolioId
        val prodDec = makeDecision("dec_prod", prodPf.id, "601825", "沪农商行", "2026-12-02", DecisionAction.WATCH, 10.0)
        val shadowDec = makeDecision(
            id = "dec_shadow",
            portfolioId = shadowId,
            symbol = "601825",
            stockName = "沪农商行",
            date = "2026-12-02",
            action = DecisionAction.BUY,
            refPrice = 10.0,
            experimentGroupId = cohort.groupId,
            experimentArm = "A_CLEAN"
        )
        agentRepo.saveDecisionAsLatestForDate(prodDec)
        agentRepo.saveDecisionAsLatestForDate(shadowDec)

        val latestMap = agentRepo.listLatestDecisionsBySymbol()
        assertEquals("dec_prod", latestMap["601825"]?.id)
        val symbolHist = agentRepo.listDecisionsForSymbol("601825")
        assertEquals(listOf("dec_prod"), symbolHist.map { it.id })
        val shadowHist = agentRepo.listDecisionsForPortfolio(shadowId)
        assertEquals(listOf("dec_shadow"), shadowHist.map { it.id })
    }

    // -------------------------------------------------------------------------
    // 7. ExperimentMetricsService 16 项全链路指标、未成交触价审计与 MFE/MAE 验证
    // -------------------------------------------------------------------------

    @Test
    fun experimentMetricsService_computesAll16Metrics_unfilledTouchAndExcursions() = runTest {
        val (agentRepo, paperRepo) = newRepos()
        val clockRef = AtomicReference(ZonedDateTime.of(2026, 12, 2, 15, 20, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI))
        val bars601825 = listOf(
            DailyBar("2026-12-02", 10.00, 10.10, 9.90, 10.00, 1_000_000, 5.0),
            DailyBar("2026-12-03", 10.00, 10.20, 9.75, 10.10, 1_000_000, 5.0),
            DailyBar("2026-12-04", 10.10, 10.60, 9.90, 10.50, 1_000_000, 5.0),
            DailyBar("2026-12-07", 10.50, 10.90, 10.20, 10.80, 1_000_000, 5.0),
            DailyBar("2026-12-08", 10.80, 11.00, 10.40, 10.90, 1_000_000, 5.0),
            DailyBar("2026-12-09", 10.90, 11.10, 10.50, 11.00, 1_000_000, 5.0),
            DailyBar("2026-12-10", 11.00, 11.20, 10.60, 11.10, 1_000_000, 5.0)
        )
        val bars600036 = listOf(
            DailyBar("2026-12-02", 30.00, 30.20, 29.80, 30.00, 1_000_000, 10.0),
            DailyBar("2026-12-03", 30.10, 30.40, 29.90, 30.20, 1_000_000, 10.0),
            // 12-04 盘中低点 29.30 严格击穿原限价 29.50（但订单在 12-03 已因旧逻辑撤单）
            DailyBar("2026-12-04", 29.80, 30.00, 29.30, 29.60, 1_000_000, 10.0),
            DailyBar("2026-12-07", 29.60, 29.90, 29.40, 29.70, 1_000_000, 10.0)
        )
        val benchBars = listOf(
            DailyBar("2026-12-02", 4000.0, 4010.0, 3990.0, 4000.0, 10_000_000, 100.0),
            DailyBar("2026-12-03", 4000.0, 4030.0, 3990.0, 4020.0, 10_000_000, 100.0),
            DailyBar("2026-12-10", 4040.0, 4100.0, 4020.0, 4080.0, 10_000_000, 100.0)
        )
        val gateway = TestMarketGateway(
            barsBySymbol = mutableMapOf("601825" to bars601825, "600036" to bars600036),
            benchBars = benchBars
        )
        val engine = PaperTradingEngine(paperRepo, gateway, clockProvider = { clockRef.get() })
        val analytics = PortfolioAnalyticsService(agentRepo, paperRepo, gateway, clockProvider = { clockRef.get() })
        val runner = StockResearchAgentRunner(ServerConfig(deepSeekApiKey = "sk-test"), gateway, agentRepo)
        val discovery = MarketDiscoveryAgent(ServerConfig(deepSeekApiKey = "sk-test"), gateway)
        val coordinator = AutonomousTradingCoordinator(ServerConfig(deepSeekApiKey = "sk-test"), agentRepo, paperRepo, discovery, runner, engine)
        val metricsService = ExperimentMetricsService(agentRepo, paperRepo, gateway, clockProvider = { clockRef.get() })

        val cohort = coordinator.createExperimentCohort(
            CreateExperimentCohortRequest(
                groupName = "16指标验收",
                arms = listOf(ExperimentArmType.A_CLEAN, ExperimentArmType.CASH_BENCHMARK)
            )
        )
        val aCleanId = cohort.arms.first { it.armType == ExperimentArmType.A_CLEAN }.portfolioId
        val cashId = cohort.arms.first { it.armType == ExperimentArmType.CASH_BENCHMARK }.portfolioId

        // 1) 一笔成交买单（601825 限价 9.85 -> 12-03 低点 9.75 成交）并于 12-08 止盈卖出
        val buyDec1 = makeDecision("m_buy1", aCleanId, "601825", "沪农商行", "2026-12-02", DecisionAction.BUY, 10.00, EntryPlanType.CONDITIONAL_LIMIT, 9.85, cohort.groupId, "A_CLEAN")
        agentRepo.saveDecisionAsLatestForDate(buyDec1)
        engine.onDecisionGenerated(buyDec1, aCleanId)

        // 2) 一笔被旧逻辑提前撤单的未成交限价买单（600036 限价 29.50 -> 12-03 改价撤单 -> 12-04 低点 29.30 严格击穿）
        val buyDec2 = makeDecision("m_buy2", aCleanId, "600036", "招商银行", "2026-12-02", DecisionAction.BUY, 30.00, EntryPlanType.CONDITIONAL_LIMIT, 29.50, cohort.groupId, "A_CLEAN")
        agentRepo.saveDecisionAsLatestForDate(buyDec2)
        engine.onDecisionGenerated(buyDec2, aCleanId)

        clockRef.set(ZonedDateTime.of(2026, 12, 3, 15, 10, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI))
        engine.settlePendingOrders(aCleanId, LocalDate.of(2026, 12, 3))
        // 12-03 盘后对 600036 改价为 29.00 触发旧逻辑提前撤单
        val buyDec2b = makeDecision("m_buy2b", aCleanId, "600036", "招商银行", "2026-12-03", DecisionAction.BUY, 30.20, EntryPlanType.CONDITIONAL_LIMIT, 29.00, cohort.groupId, "A_CLEAN")
        agentRepo.saveDecisionAsLatestForDate(buyDec2b)
        engine.onDecisionGenerated(buyDec2b, aCleanId)
        analytics.refreshValuationAndSnapshot(aCleanId, LocalDate.of(2026, 12, 3))
        analytics.refreshValuationAndSnapshot(cashId, LocalDate.of(2026, 12, 3))

        // 12-07 盘后卖出 601825 -> 12-08 开盘 10.80 成交
        clockRef.set(ZonedDateTime.of(2026, 12, 7, 15, 20, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI))
        val sellDec = makeDecision("m_sell1", aCleanId, "601825", "沪农商行", "2026-12-07", DecisionAction.SELL, 10.80, EntryPlanType.NEXT_SESSION_OPEN, null, cohort.groupId, "A_CLEAN")
        agentRepo.saveDecisionAsLatestForDate(sellDec)
        engine.onDecisionGenerated(sellDec, aCleanId)

        clockRef.set(ZonedDateTime.of(2026, 12, 8, 15, 15, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI))
        engine.settlePendingOrders(aCleanId, LocalDate.of(2026, 12, 8))

        clockRef.set(ZonedDateTime.of(2026, 12, 10, 15, 15, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI))
        analytics.refreshValuationAndSnapshot(aCleanId, LocalDate.of(2026, 12, 10))
        analytics.refreshValuationAndSnapshot(cashId, LocalDate.of(2026, 12, 10))

        val report = metricsService.buildCohortReport(cohort.groupId, asOfDate = LocalDate.of(2026, 12, 10))
        assertEquals(2, report.arms.size)
        val aMetrics = report.arms.first { it.armCode == "A_CLEAN" }
        val cashMetrics = report.arms.first { it.armCode == "CASH" }

        assertEquals(3, aMetrics.validBuyDecisionCount)
        assertEquals(3, aMetrics.buyOrderCreatedCount)
        assertEquals(1, aMetrics.buyFilledFullCount)
        assertEquals(1, aMetrics.buyCancelledCount)
        assertNotNull(aMetrics.avgAiLimitDeviationPct)
        assertEquals(1, aMetrics.closedTradeCount)
        assertNotNull(aMetrics.avgHoldingTradingDays)
        assertTrue(aMetrics.cumulativeReturnPct > 0.0, "扣费后应实现正收益")
        assertEquals(1, aMetrics.unfilledOrderTouch.strictlyCrossedInWindow)
        assertEquals(1, aMetrics.unfilledOrderTouch.strictlyCrossedDueToEarlyCancel)
        assertEquals(1, aMetrics.cancelReasonDistribution[OrderCancelReason.SAME_INTENT_REDUNDANT_LEGACY.name])
        assertNotNull(aMetrics.avgBuyDecisionToFillHours)
        assertEquals(1, aMetrics.postFillExcursion.sampleCount)
        assertTrue((aMetrics.postFillExcursion.holdingWindowAvgMfePct ?: 0.0) > 5.0)
        assertNotNull(aMetrics.postFillExcursion.mfe5dAvgPct)
        assertTrue(aMetrics.totalFeesCny > 0.0)
        assertNotNull(aMetrics.feeToGrossProfitPct)
        assertEquals(100.0, aMetrics.winRatePct)
        assertTrue(aMetrics.thinkingProfileBreakdown.keys.any { it.contains("deepseek-flash-1214|thinking=true|effort=high") })

        assertEquals(0.0, cashMetrics.cumulativeReturnPct, 0.001)
        assertEquals(100.0, cashMetrics.currentCashRatioPct, 0.001)
        assertEquals(0, cashMetrics.buyOrderCreatedCount)
    }

    private fun TestMarketGateway.setQuoteForTest(symbol: String, quote: StockQuoteDetail) {
        val field = TestMarketGateway::class.java.getDeclaredField("quoteBySymbol").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        (field.get(this) as MutableMap<String, StockQuoteDetail>)[symbol] = quote
    }

    private fun TestMarketGateway.setBarsForTest(symbol: String, bars: List<DailyBar>) {
        val field = TestMarketGateway::class.java.getDeclaredField("barsBySymbol").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        (field.get(this) as MutableMap<String, List<DailyBar>>)[symbol] = bars
    }
}
