package com.atride.asm.server

import ai.koog.agents.core.tools.ToolDescriptor
import ai.koog.prompt.Prompt
import ai.koog.prompt.dsl.ModerationResult
import ai.koog.prompt.executor.clients.LLMClient
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.message.Message
import ai.koog.prompt.message.MessagePart
import ai.koog.prompt.message.ResponseMetaInfo
import com.atride.asm.server.agent.DeepSeekKoogLLMClient
import com.atride.asm.server.agent.LlmClientFactory
import com.atride.asm.server.agent.MarketDiscoveryAgent
import com.atride.asm.server.agent.StockResearchAgentRunner
import com.atride.asm.server.config.ServerConfig
import com.atride.asm.server.domain.AShareTradingCalendar
import com.atride.asm.server.domain.AutonomousCycleStatus
import com.atride.asm.server.domain.CreateAutonomousCycleRequest
import com.atride.asm.server.domain.DailyBar
import com.atride.asm.server.domain.DefensiveStance
import com.atride.asm.server.domain.PaperOrderStatus
import com.atride.asm.server.market.MarketCandidateStock
import com.atride.asm.server.market.MarketDataGateway
import com.atride.asm.server.market.MarketScreenSort
import com.atride.asm.server.market.SectorSnapshot
import com.atride.asm.server.market.StockQuoteDetail
import com.atride.asm.server.scheduler.AutonomousTradingCoordinator
import com.atride.asm.server.storage.PaperTradingRepository
import com.atride.asm.server.storage.SqliteAgentRepository
import com.atride.asm.server.trading.PaperTradingEngine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.ZonedDateTime
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Clock

class AutonomousDiscoveryAgentTest {

    private class ScriptedLLMClient(
        private val responder: (turn: Int, prompt: Prompt, tools: List<ToolDescriptor>) -> Message.Assistant
    ) : LLMClient() {
        private val turnCounter = AtomicInteger(0)

        override suspend fun execute(
            prompt: Prompt,
            model: LLModel,
            tools: List<ToolDescriptor>
        ): Message.Assistant {
            val turn = turnCounter.incrementAndGet()
            return responder(turn, prompt, tools)
        }

        override suspend fun moderate(prompt: Prompt, model: LLModel): ModerationResult =
            ModerationResult(isHarmful = false, categories = emptyMap())

        override fun llmProvider() = DeepSeekKoogLLMClient.buildDeepSeekModel("deepseek-flash").provider
        override fun close() = Unit
    }

    private fun buildClosedBars(basePrice: Double = 16.0): List<DailyBar> {
        val list = mutableListOf<DailyBar>()
        var date = LocalDate.of(2026, 7, 1)
        var price = basePrice - 2.0
        repeat(80) { i ->
            while (!AShareTradingCalendar.isTradingDay(date)) date = date.plusDays(1)
            val close = kotlin.math.round((price + 0.025 * i) * 100.0) / 100.0
            list += DailyBar(
                date = date.toString(),
                open = close - 0.1,
                high = close + 0.2,
                low = close - 0.2,
                close = close,
                volume = 500_000L + i * 2_000L,
                turnoverYi = 3.2,
                changeRatePct = 0.6
            )
            date = date.plusDays(1)
        }
        // 明确最后一天为 2026-12-02，收盘价 18.00
        list += DailyBar("2026-12-02", 17.80, 18.25, 17.70, 18.00, 620_000L, 4.1, changeRatePct = 1.1)
        return list
    }

    private fun fakeGateway(): MarketDataGateway = object : MarketDataGateway {
        private val bars = buildClosedBars()
        override suspend fun getStockQuote(symbol: String, secIdHint: String): StockQuoteDetail =
            StockQuoteDetail(symbol, if (symbol == "601825") "沪农商行" else "测试股", "1.$symbol", "SSE", 18.00, 17.80, 18.25, 17.70, 17.80, 19.58, 16.02, 0, 1796200000L)

        override suspend fun getDailyBars(symbol: String, limit: Int, fqt: Int, secIdHint: String): List<DailyBar> =
            bars.takeLast(limit)

        override suspend fun getBenchmarkBars(secId: String, limit: Int): List<DailyBar> =
            bars.takeLast(limit).map { it.copy(close = it.close * 220.0, high = it.high * 220.0, low = it.low * 220.0, open = it.open * 220.0) }

        override suspend fun screenAShares(sortBy: MarketScreenSort, pageSize: Int): List<MarketCandidateStock> = listOf(
            // 合法可负担稳健股（5万元账户单笔上限10000元 -> 18元买100股仅1800元）
            MarketCandidateStock("601825", "沪农商行", "1.601825", "MAIN_BOARD", 18.00, 1.1, 2.5, 1.8, 4.1, 1.3, 6.8, 0.7, 850.0, "银行"),
            // ST 风险股 -> 必须被筛选工具自动过滤！
            MarketCandidateStock("600111", "*ST风险", "1.600111", "MAIN_BOARD", 5.00, 1.0, 2.0, 2.0, 3.0, 1.2, null, null, 40.0, "其他"),
            // 超贵股（1500元，1手15万元 > 10000元单笔上限）-> 必须被自动过滤！
            MarketCandidateStock("600519", "贵州茅台", "1.600519", "MAIN_BOARD", 1500.00, 0.5, 1.2, 0.3, 45.0, 1.0, 22.0, 8.0, 18000.0, "白酒")
        )

        override suspend fun getTopSectors(limit: Int): List<SectorSnapshot> = listOf(
            SectorSnapshot("BK0475", "银行", 1.2, 220.0, 35, 7, "沪农商行", "601825")
        )
    }

    @Test
    fun discoveryAgent_filtersStAndUnaffordable_blocksHallucinatedSymbols_andTriggersFullAutonomousOrder() = runBlocking {
        val tempDb = File.createTempFile("auto_disc_", ".db").apply { deleteOnExit() }
        val agentRepo = SqliteAgentRepository(tempDb.absolutePath)
        val paperRepo = PaperTradingRepository(agentRepo)
        val gateway = fakeGateway()
        val fixedClock = { ZonedDateTime.of(2026, 12, 2, 15, 20, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI) }
        val engine = PaperTradingEngine(paperRepo, gateway, fixedClock)
        val pf = engine.getOrCreateActivePortfolio()
        assertEquals(50_000.0, pf.initialCash, 0.01)

        // 1. 脚本化 Discovery LLM：模拟真实模型连续 4 轮顺序单工具调用（确保超过原 maxIterations=8 也能顺利完成）并混入幻觉代码验证防幻觉拦截！
        val discoveryFactory = LlmClientFactory { _, _, modelId, _ ->
            ScriptedLLMClient { turn, _, _ ->
                val now = Clock.System.now()
                when (turn) {
                    1 -> Message.Assistant(
                        parts = listOf(MessagePart.Tool.Call("d1", "get_portfolio_state", "{}")),
                        metaInfo = ResponseMetaInfo(now)
                    )
                    2 -> Message.Assistant(
                        parts = listOf(MessagePart.Tool.Call("d2", "get_market_regime", "{}")),
                        metaInfo = ResponseMetaInfo(now)
                    )
                    3 -> Message.Assistant(
                        parts = listOf(MessagePart.Tool.Call("d3", "get_top_sectors", """{"limit":8}""")),
                        metaInfo = ResponseMetaInfo(now)
                    )
                    4 -> Message.Assistant(
                        parts = listOf(
                            MessagePart.Tool.Call("d4", "screen_a_share_market", """{"sortBy":"TURNOVER","minTurnoverYi":1.5,"maxChangePct":6.0,"limit":10}""")
                        ),
                        metaInfo = ResponseMetaInfo(now)
                    )
                    else -> Message.Assistant(
                        parts = listOf(
                            MessagePart.Text(
                                """
                                {
                                  "defensiveStance": "SELECTIVE_CAUTIOUS",
                                  "marketRegimeSummary": "沪深300温和偏强，优先选择低波动高流动性主板标的。",
                                  "selectedCandidates": [
                                    {"symbol": "601825", "stockName": "沪农商行", "reason": "银行板块活跃，成交4.1亿且波动温和", "riskNote": "需核实均线支撑"},
                                    {"symbol": "600111", "stockName": "*ST风险", "reason": "不应通过过滤", "riskNote": "ST股"},
                                    {"symbol": "600519", "stockName": "贵州茅台", "reason": "超预算不应通过过滤", "riskNote": "高价"},
                                    {"symbol": "000999", "stockName": "幻觉股", "reason": "未出现在工具结果中", "riskNote": "幻觉"}
                                  ]
                                }
                                """.trimIndent()
                            )
                        ),
                        metaInfo = ResponseMetaInfo(now)
                    )
                }
            } to DeepSeekKoogLLMClient.buildDeepSeekModel(modelId)
        }

        // 2. 脚本化 Research LLM：调用快照 + 指标后输出 BUY（referencePrice=18.00）
        val researchFactory = LlmClientFactory { _, _, modelId, _ ->
            ScriptedLLMClient { turn, _, _ ->
                val now = Clock.System.now()
                when (turn) {
                    1 -> Message.Assistant(
                        parts = listOf(MessagePart.Tool.Call("r1", "get_market_snapshot", """{"symbol":"601825","tradeDate":"2026-12-02"}""")),
                        metaInfo = ResponseMetaInfo(now)
                    )
                    2 -> Message.Assistant(
                        parts = listOf(MessagePart.Tool.Call("r2", "get_technical_indicators", """{"symbol":"601825","tradeDate":"2026-12-02"}""")),
                        metaInfo = ResponseMetaInfo(now)
                    )
                    else -> Message.Assistant(
                        parts = listOf(
                            MessagePart.Text(
                                """
                                {
                                  "symbol": "601825",
                                  "decisionDate": "2026-12-02",
                                  "action": "BUY",
                                  "summary": "均线多头且回撤温和，适合轻仓防守型试仓。",
                                  "timeHorizonTradingDays": {"min": 5, "max": 20},
                                  "referencePrice": 18.00,
                                  "entryPlan": {"type": "NEXT_SESSION_OPEN", "limitPrice": null, "conditions": ["次日开盘不大幅高开"]},
                                  "riskPlan": {"invalidationConditions": ["收盘跌破MA20止损"], "riskFactors": ["无基本面保护"], "suggestedMaxPositionRatio": 0.18},
                                  "evidence": {"supporting": ["2026-12-02收盘18.00站稳MA20"], "contradicting": ["缺少财报与公告验证"]},
                                  "dataAssessment": {"sufficiency": "MEDIUM", "missingData": ["财报"], "limitations": ["TECHNICAL_ONLY"]},
                                  "confidenceLabel": "MEDIUM",
                                  "confidenceExplanation": "技术面趋势温和但无基本面保护，非统计概率。"
                                }
                                """.trimIndent()
                            )
                        ),
                        metaInfo = ResponseMetaInfo(now)
                    )
                }
            } to DeepSeekKoogLLMClient.buildDeepSeekModel(modelId)
        }

        val config = ServerConfig(deepSeekApiKey = "sk-test")
        val discoveryAgent = MarketDiscoveryAgent(config, gateway, discoveryFactory)
        val runner = StockResearchAgentRunner(
            config = config,
            marketGateway = gateway,
            repository = agentRepo,
            llmClientFactory = researchFactory,
            clockProvider = fixedClock,
            onValidatedDecision = { dec, pfId -> engine.onDecisionGenerated(dec, pfId) }
        )
        val coordinator = AutonomousTradingCoordinator(
            config = config,
            agentRepo = agentRepo,
            paperRepo = paperRepo,
            discoveryAgent = discoveryAgent,
            researchRunner = runner,
            paperTradingEngine = engine,
            clockProvider = fixedClock
        )

        val cycle = coordinator.executeCycleSyncForTest(
            CreateAutonomousCycleRequest(maxCandidates = 4, tradeDate = "2026-12-02")
        )

        assertEquals(AutonomousCycleStatus.COMPLETED, cycle.status)
        assertEquals(DefensiveStance.SELECTIVE_CAUTIOUS, cycle.defensiveStance)
        // 验证只保留了真实通过筛查的 601825（ST、超预算茅台、幻觉000999全部被拦截）
        assertEquals(1, cycle.candidates.size)
        assertEquals("601825", cycle.candidates.single().symbol)
        assertEquals("BUY", cycle.candidates.single().finalAction)
        assertEquals("PENDING", cycle.candidates.single().orderStatus)
        assertEquals(1, cycle.ordersCreatedCount)
        assertEquals(4, cycle.discoveryTraces.size)

        // 验证 50,000 元账户实际创建了 500 股（约 9,000 元 <= 50,000 * 18%）模拟买单并冻结资金
        val orders = paperRepo.listOrders(pf.id)
        assertEquals(1, orders.size)
        assertEquals(PaperOrderStatus.PENDING, orders.single().status)
        assertEquals(400, orders.single().requestedQuantity) // 50000*0.18=9000 -> 400*18.02+5.07=7213 <= 9000 (500*18.02=9010 > 9000)
        assertTrue(paperRepo.getPortfolio(pf.id)!!.frozenCash > 7000.0)
        assertFalse(orders.any { it.symbol == "600111" || it.symbol == "600519" || it.symbol == "000999" })
    }

    @Test
    fun multiPortfolioArena_isolatesPromptsOrdersAndPersistsStrategyHypotheses() = runBlocking {
        val tempDb = File.createTempFile("arena_test_", ".db").apply { deleteOnExit() }
        val agentRepo = SqliteAgentRepository(tempDb.absolutePath)
        val paperRepo = PaperTradingRepository(agentRepo)
        val gateway = fakeGateway()
        val fixedClock = { ZonedDateTime.of(2026, 12, 2, 15, 20, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI) }
        val engine = PaperTradingEngine(paperRepo, gateway, fixedClock)

        // 创建两个同条件 50,000 CNY 对照账户：自主探索型 vs 保守防守型
        val pfFree = paperRepo.createPortfolio(
            name = "实验A-自主探索",
            initialCash = 50_000.0,
            promptProfileId = com.atride.asm.server.domain.PromptProfileId.AUTONOMOUS_FREE
        )
        val pfDef = paperRepo.createPortfolio(
            name = "实验B-保守防守",
            initialCash = 50_000.0,
            promptProfileId = com.atride.asm.server.domain.PromptProfileId.DEFENSIVE_CONSERVATIVE
        )

        val readPort = object : com.atride.asm.server.agent.PaperPortfolioReadPort {
            override fun getActivePortfolio() = pfFree
            override fun getPortfolioById(portfolioId: String) = paperRepo.getPortfolio(portfolioId)
            override fun getPositionForSymbol(portfolioId: String, symbol: String) = paperRepo.getPosition(portfolioId, symbol)
            override fun countActivePositions(portfolioId: String) = paperRepo.listPositions(portfolioId).size
            override fun getPerformanceFeedback(portfolioId: String): com.atride.asm.server.agent.PerformanceFeedbackSnapshot? {
                val pf = paperRepo.getPortfolio(portfolioId) ?: return null
                val hyps = paperRepo.listStrategyHypotheses(portfolioId).map {
                    com.atride.asm.server.agent.HypothesisFeedbackItem(it.tradeDate, it.observation, it.hypothesis, it.expectedValidationSignal)
                }
                return com.atride.asm.server.agent.PerformanceFeedbackSnapshot(
                    portfolioId = pf.id,
                    promptProfileId = pf.promptProfileId.name,
                    cumulativeReturnPct = 0.0,
                    maxDrawdownPct = 0.0,
                    realizedPnlCny = 0.0,
                    unrealizedPnlCny = 0.0,
                    completedTradeCount = 0,
                    activeHypotheses = hyps
                )
            }
        }

        val observedSystemPrompts = mutableListOf<String>()

        val discoveryFactory = LlmClientFactory { _, _, modelId, _ ->
            ScriptedLLMClient { turn, prompt, _ ->
                val sysText = prompt.messages.filterIsInstance<Message.System>()
                    .flatMap { it.parts.filterIsInstance<MessagePart.Text>() }
                    .joinToString { it.text }
                if (turn == 1) observedSystemPrompts += sysText
                val isFree = sysText.contains("亏损是正常且被允许")
                val now = Clock.System.now()
                when (turn) {
                    1 -> Message.Assistant(
                        parts = listOf(MessagePart.Tool.Call("t1", "get_performance_feedback", "{}")),
                        metaInfo = ResponseMetaInfo(now)
                    )
                    2 -> Message.Assistant(
                        parts = listOf(MessagePart.Tool.Call("t2", "screen_a_share_market", """{"sortBy":"TURNOVER","limit":10}""")),
                        metaInfo = ResponseMetaInfo(now)
                    )
                    else -> Message.Assistant(
                        parts = listOf(
                            MessagePart.Text(
                                if (isFree) {
                                    """
                                    {
                                      "defensiveStance": "BALANCED_ACTIVE",
                                      "marketRegimeSummary": "震荡市但存在高流动性龙头结构机会，愿意承担合理回撤测试。",
                                      "selectedCandidates": [
                                        {"symbol": "601825", "stockName": "沪农商行", "reason": "量价温和、赔率合适", "riskNote": "可能小幅回撤"}
                                      ],
                                      "strategyHypothesis": {
                                        "observation": "震荡市高流动性银行股波动率低",
                                        "hypothesis": "在震荡市轻仓切入量比放大且未超买的银行龙头，观察5~10日超额表现",
                                        "expectedValidationSignal": "5日收益跑赢沪深300且最大回撤小于4%"
                                      }
                                    }
                                    """.trimIndent()
                                } else {
                                    """
                                    {
                                      "defensiveStance": "DEFENSIVE_CASH",
                                      "marketRegimeSummary": "大盘未站稳MA60，保守防守空仓观望。",
                                      "selectedCandidates": []
                                    }
                                    """.trimIndent()
                                }
                            )
                        ),
                        metaInfo = ResponseMetaInfo(now)
                    )
                }
            } to DeepSeekKoogLLMClient.buildDeepSeekModel(modelId)
        }

        val researchFactory = LlmClientFactory { _, _, modelId, _ ->
            ScriptedLLMClient { turn, _, _ ->
                val now = Clock.System.now()
                when (turn) {
                    1 -> Message.Assistant(
                        parts = listOf(MessagePart.Tool.Call("r1", "get_market_snapshot", """{"symbol":"601825","tradeDate":"2026-12-02"}""")),
                        metaInfo = ResponseMetaInfo(now)
                    )
                    else -> Message.Assistant(
                        parts = listOf(
                            MessagePart.Text(
                                """
                                {
                                  "symbol": "601825",
                                  "decisionDate": "2026-12-02",
                                  "action": "BUY",
                                  "summary": "自主探索账户愿意承担合理回撤，15%轻仓试探。",
                                  "timeHorizonTradingDays": {"min": 5, "max": 20},
                                  "referencePrice": 18.00,
                                  "entryPlan": {"type": "NEXT_SESSION_OPEN", "limitPrice": null, "conditions": ["次日开盘买入"]},
                                  "riskPlan": {"invalidationConditions": ["跌破MA20退出"], "riskFactors": ["短期震荡亏损"], "suggestedMaxPositionRatio": 0.15},
                                  "evidence": {"supporting": ["2026-12-02收盘18.00"], "contradicting": ["无基本面数据"]},
                                  "dataAssessment": {"sufficiency": "MEDIUM", "missingData": ["财报"], "limitations": ["TECHNICAL_ONLY"]},
                                  "confidenceLabel": "MEDIUM",
                                  "confidenceExplanation": "赔率评估，非统计概率"
                                }
                                """.trimIndent()
                            )
                        ),
                        metaInfo = ResponseMetaInfo(now)
                    )
                }
            } to DeepSeekKoogLLMClient.buildDeepSeekModel(modelId)
        }

        val config = ServerConfig(deepSeekApiKey = "sk-test")
        val discoveryAgent = MarketDiscoveryAgent(config, gateway, discoveryFactory, readPort)
        val runner = StockResearchAgentRunner(
            config = config,
            marketGateway = gateway,
            repository = agentRepo,
            llmClientFactory = researchFactory,
            clockProvider = fixedClock,
            portfolioReadPort = readPort,
            onValidatedDecision = { dec, pfId -> engine.onDecisionGenerated(dec, pfId) }
        )
        val coordinator = AutonomousTradingCoordinator(
            config = config,
            agentRepo = agentRepo,
            paperRepo = paperRepo,
            discoveryAgent = discoveryAgent,
            researchRunner = runner,
            paperTradingEngine = engine,
            clockProvider = fixedClock
        )

        val cycleFree = coordinator.executeCycleSyncForTest(
            CreateAutonomousCycleRequest(portfolioId = pfFree.id, maxCandidates = 3, tradeDate = "2026-12-02")
        )
        val cycleDef = coordinator.executeCycleSyncForTest(
            CreateAutonomousCycleRequest(portfolioId = pfDef.id, maxCandidates = 3, tradeDate = "2026-12-02")
        )

        // 1. 验证两账户各自加载了对应 PromptProfile（一个允许亏损自由探索，一个保守防守）
        assertEquals(2, observedSystemPrompts.size)
        assertTrue(observedSystemPrompts[0].contains("亏损是正常且被允许"))
        assertTrue(observedSystemPrompts[1].contains("保守防守型"))

        // 2. 验证自主探索账户成功下单并持久化策略假设，而保守防守账户保持空仓且资金完全隔离
        assertEquals(1, cycleFree.ordersCreatedCount)
        assertEquals(0, cycleDef.ordersCreatedCount)
        assertEquals(1, paperRepo.listOrders(pfFree.id).size)
        assertEquals(0, paperRepo.listOrders(pfDef.id).size)
        assertTrue(paperRepo.getPortfolio(pfFree.id)!!.frozenCash > 0.0)
        assertEquals(50_000.0, paperRepo.getPortfolio(pfDef.id)!!.cashBalance, 0.01)

        // 3. 验证策略假设日志已落库且可被下轮 get_performance_feedback 读取
        val savedHyps = paperRepo.listStrategyHypotheses(pfFree.id)
        assertEquals(1, savedHyps.size)
        assertTrue(savedHyps.single().hypothesis.contains("银行龙头"))
        assertEquals(1, readPort.getPerformanceFeedback(pfFree.id)!!.activeHypotheses.size)
        assertEquals(0, paperRepo.listStrategyHypotheses(pfDef.id).size)
    }
}
