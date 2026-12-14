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
import kotlin.time.Clock
import com.atride.asm.server.agent.DeepSeekKoogLLMClient
import com.atride.asm.server.agent.LlmClientFactory
import com.atride.asm.server.agent.PortfolioSelfReviewAgent
import com.atride.asm.server.analytics.PortfolioAnalyticsService
import com.atride.asm.server.config.ServerConfig
import com.atride.asm.server.domain.DailyBar
import com.atride.asm.server.domain.DataQualityStatus
import com.atride.asm.server.domain.OrderSide
import com.atride.asm.server.domain.OrderType
import com.atride.asm.server.domain.PaperFillRecord
import com.atride.asm.server.domain.PaperOrderRecord
import com.atride.asm.server.domain.PaperOrderStatus
import com.atride.asm.server.domain.PaperPositionRecord
import com.atride.asm.server.domain.StrategyHypothesisRecord
import com.atride.asm.server.market.MarketDataGateway
import com.atride.asm.server.market.StockQuoteDetail
import com.atride.asm.server.storage.PaperTradingRepository
import com.atride.asm.server.storage.SqliteAgentRepository
import com.atride.asm.server.trading.PaperTradingEngine
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PortfolioSelfReviewTest {

    private class FakeReviewLlmClient(
        private val counter: AtomicInteger,
        private val replyJson: String
    ) : LLMClient() {
        override fun llmProvider(): LLMProvider = LLMProvider.DeepSeek
        override suspend fun execute(prompt: Prompt, model: LLModel, tools: List<ToolDescriptor>): Message.Assistant {
            counter.incrementAndGet()
            return Message.Assistant(
                parts = listOf(MessagePart.Text(text = replyJson)),
                metaInfo = ResponseMetaInfo(timestamp = Clock.System.now())
            )
        }
        override suspend fun moderate(prompt: Prompt, model: LLModel): ModerationResult {
            return ModerationResult(isHarmful = false, categories = emptyMap())
        }
        override fun close() = Unit
    }

    private class EmptyMarketGateway : MarketDataGateway {
        override suspend fun getStockQuote(symbol: String, secIdHint: String): StockQuoteDetail? = null
        override suspend fun getDailyBars(symbol: String, limit: Int, fqt: Int, secIdHint: String): List<DailyBar> = emptyList()
        override suspend fun getBenchmarkBars(secId: String, limit: Int): List<DailyBar> = emptyList()
    }

    @Test
    fun autoSelfReview_skipsEmptyPortfolio_persistsStructuredReview_andEnforcesIdempotency() = runTest {
        val dbDir = Files.createTempDirectory("self_review_test").toFile()
        val baseRepo = SqliteAgentRepository(dbDir.resolve("test_db").absolutePath)
        val paperRepo = PaperTradingRepository(baseRepo)
        val gateway = EmptyMarketGateway()
        val engine = PaperTradingEngine(paperRepo, gateway)
        val analytics = PortfolioAnalyticsService(baseRepo, paperRepo, gateway)
        val pf = engine.getOrCreateActivePortfolio()

        val callCount = AtomicInteger(0)
        val fakeReply = """
            {
              "selfScore": 74,
              "headline": "低吸宁德时代节奏合理，但限价过紧错失一笔趋势单",
              "pnlAttribution": "当前浮盈主要来自回踩MA20后的低吸执行，仓位控制在合理水平，但过早挂低限价导致未能成交另一候选。",
              "whatWorkedWell": ["回踩支撑位分批介入", "未追高放量阳线"],
              "mistakesAndBlindSpots": ["限价单偏低0.8%导致踏空"],
              "tradeReflections": [
                {
                  "symbol": "300750",
                  "stockName": "宁德时代",
                  "category": "HOLDING",
                  "verdict": "成本控制较好",
                  "analysis": "210元买入后现价215元浮盈2.38%，符合回踩逻辑。",
                  "improvement": "关注220元前高压力，放量滞涨可分批减仓。"
                }
              ],
              "hypothesisVerdicts": [
                {
                  "hypothesis": "回踩MA20缩量企稳胜率高于追涨",
                  "verdict": "SUPPORTED",
                  "evidence": "300750 买入后次日即脱离成本区"
                }
              ],
              "nextSessionRules": [
                "限价挂单贴近盘口买一/均价线，不盲目压低超过0.5%",
                "浮盈超5%时检查量能是否衰减决定是否止盈"
              ]
            }
        """.trimIndent()

        val config = ServerConfig(
            deepSeekApiKey = "sk-test-fake",
            dbPath = dbDir.resolve("test_db").absolutePath
        )
        val agent = PortfolioSelfReviewAgent(
            config = config,
            agentRepo = baseRepo,
            paperRepo = paperRepo,
            analyticsService = analytics,
            llmClientFactory = LlmClientFactory { _, _, modelId, _ ->
                FakeReviewLlmClient(callCount, fakeReply) to DeepSeekKoogLLMClient.buildDeepSeekModel(modelId)
            },
            clockProvider = { ZonedDateTime.of(2026, 12, 4, 15, 12, 0, 0, ZoneId.of("Asia/Shanghai")) }
        )

        // 1. 全空账户不调用 LLM
        val emptyRes = agent.generateAutoReviewIfNeeded(pf.id, "2026-12-04", "POST_CYCLE_AUTO")
        assertNull(emptyRes)
        assertEquals(0, callCount.get())

        // 2. 注入真实持仓与旧假设后自动生成复盘
        paperRepo.saveStrategyHypothesis(
            StrategyHypothesisRecord(
                id = "hyp_1",
                portfolioId = pf.id,
                tradeDate = "2026-12-03",
                observation = "追高易次日被套",
                hypothesis = "回踩MA20缩量企稳胜率高于追涨",
                expectedValidationSignal = "5日收益转正",
                createdAt = "2026-12-03 15:15:00+08:00"
            )
        )
        paperRepo.runAtomicTransaction { tx ->
            tx.saveOrder(
                PaperOrderRecord(
                    id = "ord_1",
                    portfolioId = pf.id,
                    decisionId = "dec_1",
                    symbol = "300750",
                    stockName = "宁德时代",
                    side = OrderSide.BUY,
                    orderType = OrderType.LIVE_INTRADAY,
                    decisionAction = com.atride.asm.server.domain.DecisionAction.BUY,
                    decisionDate = "2026-12-04",
                    effectiveTradeDate = "2026-12-04",
                    expireDate = "2026-12-04",
                    requestedQuantity = 100,
                    filledQuantity = 100,
                    remainingQuantity = 0,
                    referencePrice = 210.0,
                    expectedPrice = 210.0,
                    executedPrice = 210.2,
                    status = PaperOrderStatus.FILLED,
                    idempotencyKey = "idem_1",
                    createdAt = "2026-12-04 10:00:00+08:00",
                    updatedAt = "2026-12-04 10:00:00+08:00",
                    executionRuleVersion = "v1",
                    feeConfigVersion = "v1",
                    slippageConfigVersion = "v1"
                )
            )
            tx.appendOrderEvent(
                com.atride.asm.server.domain.PaperOrderEventRecord(
                    id = "ev_1",
                    orderId = "ord_1",
                    fromStatus = null,
                    toStatus = PaperOrderStatus.FILLED,
                    reason = "filled",
                    createdAt = "2026-12-04 10:00:00+08:00"
                )
            )
        }

        val firstReview = agent.generateAutoReviewIfNeeded(pf.id, "2026-12-04", "POST_CYCLE_AUTO")
        assertNotNull(firstReview)
        assertEquals(74, firstReview.selfScore)
        assertEquals(1, firstReview.tradeReflections.size)
        assertEquals("SUPPORTED", firstReview.hypothesisVerdicts.first().verdict)
        assertEquals(2, firstReview.nextSessionRules.size)
        assertEquals(1, callCount.get())

        // 3. 同日无新成交重复触发 POST_CYCLE_AUTO 幂等跳过
        val secondReview = agent.generateAutoReviewIfNeeded(pf.id, "2026-12-04", "POST_CYCLE_AUTO")
        assertNotNull(secondReview)
        assertEquals(firstReview.id, secondReview.id)
        assertEquals(1, callCount.get())

        // 4. 盘后 POST_CLOSE_AUTO 允许升级为收盘终局复盘
        val closeReview = agent.generateAutoReviewIfNeeded(pf.id, "2026-12-04", "POST_CLOSE_AUTO")
        assertNotNull(closeReview)
        assertEquals("POST_CLOSE_AUTO", closeReview.triggerSource)
        assertEquals(2, callCount.get())

        // 5. 手动强制复盘 force = true 绕过同日幂等跳过
        val manualReview = agent.generateAutoReviewIfNeeded(
            portfolioId = pf.id,
            tradeDate = "2026-12-04",
            triggerSource = "USER_MANUAL",
            force = true
        )
        assertNotNull(manualReview)
        assertEquals("USER_MANUAL", manualReview.triggerSource)
        assertEquals(3, callCount.get())

        val stored = paperRepo.listSelfReviews(pf.id, limit = 10)
        assertTrue(stored.size >= 3)
    }

    @Test
    fun parseSelfReviewJson_clampsNextSessionRulesToAtMost3StableRules() {
        val dbDir = Files.createTempDirectory("self_review_rules_test").toFile()
        val baseRepo = SqliteAgentRepository(dbDir.resolve("test_db").absolutePath)
        val paperRepo = PaperTradingRepository(baseRepo)
        val gateway = EmptyMarketGateway()
        val analytics = PortfolioAnalyticsService(baseRepo, paperRepo, gateway)
        val agent = PortfolioSelfReviewAgent(
            config = ServerConfig(deepSeekApiKey = "sk-test", dbPath = dbDir.resolve("test_db").absolutePath),
            agentRepo = baseRepo,
            paperRepo = paperRepo,
            analyticsService = analytics
        )

        val raw = """
            {
              "selfScore": 78,
              "headline": "按计划执行，正常震荡持有",
              "pnlAttribution": "首日小幅回撤属于正常震荡。",
              "nextSessionRules": ["纪律1", "纪律2", "纪律3", "纪律4", "纪律5"]
            }
        """.trimIndent()
        val parsed = agent.parseSelfReviewJson(
            rawOutput = raw,
            portfolioId = "pf_1",
            tradeDate = "2026-12-09",
            triggerSource = "POST_CLOSE_AUTO",
            cumulativeReturnPct = 0.0,
            excessReturnPct = null,
            openPositionCount = 1,
            completedTradeCount = 0,
            modelId = "deepseek-flash",
            promptVersion = "v1",
            createdAt = "2026-12-09 15:15:00+08:00"
        )
        assertEquals(listOf("纪律1", "纪律2", "纪律3"), parsed.nextSessionRules)
    }
}
