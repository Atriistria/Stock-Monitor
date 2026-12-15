package com.atride.asm.server

import com.atride.asm.server.agent.LlmClientFactory
import com.atride.asm.server.agent.LlmRuntimeOverride
import com.atride.asm.server.agent.MarketDiscoveryAgent
import com.atride.asm.server.agent.StockResearchAgentRunner
import com.atride.asm.server.analytics.PortfolioAnalyticsService
import com.atride.asm.server.config.ServerConfig
import com.atride.asm.server.domain.AutonomousCycleStatus
import com.atride.asm.server.domain.CreateAutonomousCycleRequest
import com.atride.asm.server.domain.DailyBar
import com.atride.asm.server.market.MarketDataGateway
import com.atride.asm.server.market.StockQuoteDetail
import com.atride.asm.server.scheduler.AutonomousTradingCoordinator
import com.atride.asm.server.scheduler.DailyMarketScheduler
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
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class UnattendedSchedulerTest {

    private class StubGateway : MarketDataGateway {
        override suspend fun getStockQuote(symbol: String, secIdHint: String): StockQuoteDetail? = null
        override suspend fun getDailyBars(symbol: String, limit: Int, fqt: Int, secIdHint: String): List<DailyBar> = emptyList()
        override suspend fun getBenchmarkBars(secId: String, limit: Int): List<DailyBar> = emptyList()
    }

    @Test
    fun clientKeySync_armsUnattendedScheduler_andPersistsAcrossRestart() = runTest {
        val dbDir = Files.createTempDirectory("sched_kv_test").toFile()
        val dbPath = dbDir.resolve("test_db").absolutePath
        val baseRepo = SqliteAgentRepository(dbPath)
        val paperRepo = PaperTradingRepository(baseRepo)
        val gateway = StubGateway()
        val config = ServerConfig(
            deepSeekApiKey = "",
            allowClientKeyOverride = true,
            dbPath = dbPath
        )
        val engine = PaperTradingEngine(paperRepo, gateway)
        val analytics = PortfolioAnalyticsService(baseRepo, paperRepo, gateway)
        val runner = StockResearchAgentRunner(config, gateway, baseRepo)

        val fixedClock = { ZonedDateTime.of(2026, 12, 4, 14, 15, 0, 0, ZoneId.of("Asia/Shanghai")) }
        val scheduler1 = DailyMarketScheduler(
            config = config,
            agentRepo = baseRepo,
            paperRepo = paperRepo,
            runner = runner,
            paperTradingEngine = engine,
            analyticsService = analytics,
            clockProvider = fixedClock
        )

        // 1. 服务端未设环境变量时，初始未就绪
        assertFalse(scheduler1.hasEffectiveApiKey())
        assertFalse(scheduler1.getStatus().unattendedLlmAutoRunReady)

        // 2. App 打开模拟组合后透传 X-DeepSeek-Api-Key 自动同步落库（含默认 flash + high 思考配置）
        scheduler1.syncClientLlmOverrideIfAllowed(
            LlmRuntimeOverride(
                apiKey = "sk-app-synced-key",
                baseUrl = "https://api.deepseek.com",
                modelId = "deepseek-flash",
                enableThinking = true,
                reasoningEffort = "high"
            )
        )
        assertTrue(scheduler1.hasEffectiveApiKey())
        assertTrue(scheduler1.getStatus().unattendedLlmAutoRunReady)

        // 3. 模拟 Termux 重启后新实例自动从 H2 恢复已同步的 Key、模型与思考等级
        val scheduler2 = DailyMarketScheduler(
            config = config,
            agentRepo = baseRepo,
            paperRepo = paperRepo,
            runner = runner,
            paperTradingEngine = engine,
            analyticsService = analytics,
            clockProvider = fixedClock
        )
        val restored = scheduler2.resolveUnattendedLlmOverride()
        assertNotNull(restored)
        assertEquals("sk-app-synced-key", restored.apiKey)
        assertEquals("deepseek-flash", restored.modelId)
        assertEquals(true, restored.enableThinking)
        assertEquals("high", restored.reasoningEffort)
        assertTrue(scheduler2.getStatus().unattendedLlmAutoRunReady)

        // 4. 显式关闭思考同步后应持久化为 disabled
        scheduler2.syncClientLlmOverrideIfAllowed(
            LlmRuntimeOverride(
                apiKey = "sk-app-synced-key",
                baseUrl = "https://api.deepseek.com",
                modelId = "deepseek-flash",
                enableThinking = false,
                reasoningEffort = null
            )
        )
        val scheduler3 = DailyMarketScheduler(
            config = config,
            agentRepo = baseRepo,
            paperRepo = paperRepo,
            runner = runner,
            paperTradingEngine = engine,
            analyticsService = analytics,
            clockProvider = fixedClock
        )
        val restoredOff = scheduler3.resolveUnattendedLlmOverride()
        assertNotNull(restoredOff)
        assertEquals(false, restoredOff.enableThinking)
        assertEquals(null, restoredOff.reasoningEffort)
    }

    @Test
    fun holdingsOnlyMorningPatrol_skipsDiscoveryWithZeroLlmCallsWhenEmpty() = runTest {
        val dbDir = Files.createTempDirectory("morning_patrol_test").toFile()
        val dbPath = dbDir.resolve("test_db").absolutePath
        val baseRepo = SqliteAgentRepository(dbPath)
        val paperRepo = PaperTradingRepository(baseRepo)
        val gateway = StubGateway()
        val config = ServerConfig(deepSeekApiKey = "sk-test", dbPath = dbPath)
        val engine = PaperTradingEngine(paperRepo, gateway)
        val pf = engine.getOrCreateActivePortfolio()

        val llmCalls = AtomicInteger(0)
        val failIfCalledFactory = LlmClientFactory { _, _, _, _ ->
            llmCalls.incrementAndGet()
            error("holdingsOnly 空仓早盘巡检不应调用 LLM 选股")
        }
        val discoveryAgent = MarketDiscoveryAgent(
            config = config,
            marketGateway = gateway,
            llmClientFactory = failIfCalledFactory
        )
        val runner = StockResearchAgentRunner(
            config = config,
            marketGateway = gateway,
            repository = baseRepo,
            llmClientFactory = failIfCalledFactory
        )
        val morningClock = { ZonedDateTime.of(2026, 12, 4, 10, 5, 0, 0, ZoneId.of("Asia/Shanghai")) }
        val coordinator = AutonomousTradingCoordinator(
            config = config,
            agentRepo = baseRepo,
            paperRepo = paperRepo,
            discoveryAgent = discoveryAgent,
            researchRunner = runner,
            paperTradingEngine = engine,
            clockProvider = morningClock
        )

        val cycle = coordinator.executeCycleSyncForTest(
            CreateAutonomousCycleRequest(
                portfolioId = pf.id,
                maxCandidates = 0,
                tradeDate = "2026-12-03",
                holdingsOnly = true
            )
        )

        assertEquals(AutonomousCycleStatus.COMPLETED, cycle.status)
        assertEquals(0, llmCalls.get())
        assertTrue(cycle.candidates.isEmpty())
        assertTrue(cycle.summaryMessage.orEmpty().contains("早盘持仓风控巡检"))
    }
}
