package com.atride.asm.server

import com.atride.asm.server.agent.MarketDiscoveryAgent
import com.atride.asm.server.agent.StockResearchAgentRunner
import com.atride.asm.server.analytics.MarketRegimeAndHealthService
import com.atride.asm.server.config.ServerConfig
import com.atride.asm.server.domain.AutonomousCycleStatus
import com.atride.asm.server.domain.CreateAutonomousCycleRequest
import com.atride.asm.server.domain.DailyBar
import com.atride.asm.server.domain.PromptProfileId
import com.atride.asm.server.domain.QuantStrategyConfig
import com.atride.asm.server.domain.QuantStrategyPreset
import com.atride.asm.server.domain.UpdatePortfolioConfigRequest
import com.atride.asm.server.market.MarketCandidateStock
import com.atride.asm.server.market.MarketDataGateway
import com.atride.asm.server.market.StockQuoteDetail
import com.atride.asm.server.quant.QuantMultiFactorEngine
import com.atride.asm.server.quant.QuantPortfolioRunner
import com.atride.asm.server.scheduler.AutonomousTradingCoordinator
import com.atride.asm.server.storage.MarketBarCacheStore
import com.atride.asm.server.storage.PaperTradingRepository
import com.atride.asm.server.storage.SqliteAgentRepository
import com.atride.asm.server.trading.PaperTradingEngine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.UUID

class QuantArenaIntegrationTest {

    private fun makeUptrendBars(endDate: LocalDate, startPrice: Double, step: Double, count: Int = 90): List<DailyBar> {
        val list = mutableListOf<DailyBar>()
        var d = endDate.minusDays((count + 40).toLong())
        var p = startPrice
        while (list.size < count) {
            if (d.dayOfWeek.value <= 5) {
                p = (p + step).coerceAtLeast(1.0)
                list += DailyBar(
                    date = d.toString(),
                    open = p * 0.995,
                    high = p * 1.01,
                    low = p * 0.99,
                    close = p,
                    volume = 1_500_000L,
                    turnoverYi = 3.2,
                    turnoverRatePct = 3.0
                )
            }
            d = d.plusDays(1)
        }
        return list
    }

    @Test
    fun `quant portfolio runs 0-token full cycle and creates valid paper buy orders`() = runBlocking {
        val dir = File(System.getProperty("java.io.tmpdir"), "asm_quant_int_${UUID.randomUUID().toString().take(8)}")
        dir.mkdirs()
        val repo = SqliteAgentRepository(File(dir, "agent").absolutePath)
        val paperRepo = PaperTradingRepository(repo)
        val barCache = MarketBarCacheStore(repo)
        val closedDate = LocalDate.of(2026, 12, 18)
        val fixedNow = ZonedDateTime.of(2026, 12, 18, 16, 0, 0, 0, ZoneId.of("Asia/Shanghai"))

        val fakeGateway = object : MarketDataGateway {
            private val barsBySym = mapOf(
                "600001" to makeUptrendBars(closedDate, 12.0, 0.12),
                "600002" to makeUptrendBars(closedDate, 15.0, 0.09),
                "000003" to makeUptrendBars(closedDate, 18.0, 0.06),
                "000004" to makeUptrendBars(closedDate, 22.0, -0.08)
            )
            private val benchBars = makeUptrendBars(closedDate, 3600.0, 6.0)

            override suspend fun getStockQuote(symbol: String, secIdHint: String): StockQuoteDetail? {
                val close = barsBySym[symbol]?.lastOrNull()?.close ?: return null
                return StockQuoteDetail(symbol, "测试$symbol", "1.$symbol", "SH", close, close, close * 1.01, close * 0.99, close * 0.99)
            }

            override suspend fun getDailyBars(symbol: String, limit: Int, fqt: Int, secIdHint: String): List<DailyBar> =
                barsBySym[symbol]?.takeLast(limit).orEmpty()

            override suspend fun getBenchmarkBars(secId: String, limit: Int): List<DailyBar> =
                benchBars.takeLast(limit)

            override suspend fun fetchActiveAShareUniverse(minTurnoverYi: Double, forceRefresh: Boolean): List<MarketCandidateStock> =
                barsBySym.entries.map { (sym, bars) ->
                    val last = bars.last()
                    MarketCandidateStock(
                        symbol = sym,
                        name = "测试$sym",
                        secId = if (sym.startsWith("6")) "1.$sym" else "0.$sym",
                        board = "主板",
                        price = last.close,
                        changeRatePct = if (sym == "000004") -1.8 else 1.4,
                        turnoverRatePct = 3.2,
                        turnoverYi = 3.5,
                        peDynamic = if (sym == "000004") 65.0 else 15.0,
                        pb = 1.9,
                        marketCapYi = 150.0
                    )
                }
        }

        val engine = PaperTradingEngine(paperRepo, fakeGateway, clockProvider = { fixedNow })
        val regimeSvc = MarketRegimeAndHealthService(fakeGateway, clockProvider = { fixedNow })
        val quantRunner = QuantPortfolioRunner(
            marketGateway = fakeGateway,
            barCacheStore = barCache,
            agentRepo = repo,
            paperRepo = paperRepo,
            paperTradingEngine = engine,
            regimeService = regimeSvc,
            clockProvider = { fixedNow }
        )

        val config = ServerConfig(deepSeekApiKey = "") // Intentionally NO LLM API key!
        val researchRunner = StockResearchAgentRunner(config, fakeGateway, repo, clockProvider = { fixedNow })
        val discoveryAgent = MarketDiscoveryAgent(config, fakeGateway)
        val coordinator = AutonomousTradingCoordinator(
            config = config,
            agentRepo = repo,
            paperRepo = paperRepo,
            discoveryAgent = discoveryAgent,
            researchRunner = researchRunner,
            paperTradingEngine = engine,
            quantRunner = quantRunner,
            clockProvider = { fixedNow }
        )

        // Create Quant portfolio with Conservative preset, then dynamically update to Balanced
        val pf = paperRepo.createPortfolio(
            name = "量化对照",
            initialCash = 50_000.0,
            promptProfileId = PromptProfileId.QUANT_MULTIFACTOR,
            quantConfig = QuantStrategyConfig.forPreset(QuantStrategyPreset.CONSERVATIVE)
        )
        assertEquals(QuantStrategyPreset.CONSERVATIVE, paperRepo.getPortfolio(pf.id)!!.quantConfig.preset)

        val updated = engine.updatePortfolioConfig(
            pf.id,
            UpdatePortfolioConfigRequest(
                quantConfig = QuantStrategyConfig(
                    preset = QuantStrategyPreset.RESPONSIVE,
                    stopLossPct = 8.0,
                    minHoldTradingDays = 3,
                    rotationScoreGap = 12.0
                )
            )
        )
        assertEquals(8.0, updated.quantConfig.stopLossPct, 1e-6)
        assertEquals(3, updated.quantConfig.minHoldTradingDays)

        val cycle = coordinator.executeCycleSyncForTest(
            request = CreateAutonomousCycleRequest(
                portfolioId = pf.id,
                tradeDate = closedDate.toString()
            )
        )

        assertEquals(AutonomousCycleStatus.COMPLETED, cycle.status)
        assertEquals(QuantMultiFactorEngine.MODEL_ID_BASE, cycle.modelId)
        assertTrue("Expected at least 1 buy order created by quant engine", cycle.ordersCreatedCount >= 1)
        val orders = paperRepo.listOrders(pf.id)
        assertTrue(orders.isNotEmpty())
        val runs = cycle.researchRunIds.mapNotNull { repo.getRun(it) }
        assertTrue(runs.isNotEmpty())
        assertTrue("Quant runs must consume 0 tokens", runs.all { it.totalTokens == 0 && it.costEstimateCny == 0.0 })
    }

    @Test
    fun `creating quant portfolio does not hijack default active AI portfolio or blank system prompt`() {
        val dir = File(System.getProperty("java.io.tmpdir"), "asm_quant_def_${UUID.randomUUID().toString().take(8)}")
        dir.mkdirs()
        val repo = SqliteAgentRepository(File(dir, "agent").absolutePath)
        val paperRepo = PaperTradingRepository(repo)

        val aiPf = paperRepo.createPortfolio(
            name = "主 AI 账户",
            initialCash = 50_000.0,
            promptProfileId = PromptProfileId.AUTONOMOUS_FREE
        )
        val quantPf = paperRepo.createPortfolio(
            name = "量化对照账户",
            initialCash = 50_000.0,
            promptProfileId = PromptProfileId.QUANT_MULTIFACTOR
        )

        // Default active portfolio must remain the AI portfolio, never hijacked by newer quant portfolio
        val active = paperRepo.getOrCreateActivePortfolio()
        assertEquals(aiPf.id, active.id)
        assertTrue(active.id != quantPf.id)

        // Even resolving QUANT_MULTIFACTOR prompt directly must never return an empty researchSystemPrompt
        val quantResolved = com.atride.asm.server.agent.PromptProfileRegistry.resolve(PromptProfileId.QUANT_MULTIFACTOR)
        assertTrue(quantResolved.researchSystemPrompt.isNotBlank())
        assertTrue(quantResolved.researchSystemPrompt.contains("\"summary\""))
    }
}
