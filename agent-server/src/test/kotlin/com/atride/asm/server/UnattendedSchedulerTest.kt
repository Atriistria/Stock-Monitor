package com.atride.asm.server

import com.atride.asm.server.agent.LlmRuntimeOverride
import com.atride.asm.server.agent.StockResearchAgentRunner
import com.atride.asm.server.analytics.PortfolioAnalyticsService
import com.atride.asm.server.config.ServerConfig
import com.atride.asm.server.domain.DailyBar
import com.atride.asm.server.market.MarketDataGateway
import com.atride.asm.server.market.StockQuoteDetail
import com.atride.asm.server.scheduler.DailyMarketScheduler
import com.atride.asm.server.storage.PaperTradingRepository
import com.atride.asm.server.storage.SqliteAgentRepository
import com.atride.asm.server.trading.PaperTradingEngine
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import java.time.ZoneId
import java.time.ZonedDateTime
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

        // 2. App 打开模拟组合后透传 X-DeepSeek-Api-Key 自动同步落库
        scheduler1.syncClientLlmOverrideIfAllowed(
            LlmRuntimeOverride(
                apiKey = "sk-app-synced-key",
                baseUrl = "https://api.deepseek.com",
                modelId = "deepseek-flash",
                enableThinking = false
            )
        )
        assertTrue(scheduler1.hasEffectiveApiKey())
        assertTrue(scheduler1.getStatus().unattendedLlmAutoRunReady)

        // 3. 模拟 Termux 重启后新实例自动从 H2 恢复已同步的 Key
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
        assertTrue(scheduler2.getStatus().unattendedLlmAutoRunReady)
    }
}
