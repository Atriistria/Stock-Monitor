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
import com.atride.asm.server.config.ServerConfig
import com.atride.asm.server.domain.DailyBar
import com.atride.asm.server.domain.FeeAndSlippageConfig
import com.atride.asm.server.domain.PaperPortfolioRecord
import com.atride.asm.server.domain.PaperRiskConfig
import com.atride.asm.server.domain.PortfolioMode
import com.atride.asm.server.domain.PortfolioStatus
import com.atride.asm.server.domain.PromptProfileId
import com.atride.asm.server.market.MarketCandidateStock
import com.atride.asm.server.market.MarketDataGateway
import com.atride.asm.server.market.MarketScreenSort
import com.atride.asm.server.market.MarketUniverseScreener
import com.atride.asm.server.market.SectorSnapshot
import com.atride.asm.server.market.StockQuoteDetail
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Clock

class MarketUniverseScreenerTest {

    private fun buildSyntheticUniverse(size: Int = 600): List<MarketCandidateStock> {
        return (1..size).map { i ->
            val symbol = when (i % 5) {
                0 -> String.format("300%03d", i)
                1 -> String.format("688%03d", i)
                else -> String.format("60%04d", i)
            }
            val board = when {
                symbol.startsWith("688") -> "STAR"
                symbol.startsWith("300") -> "CHINEXT"
                else -> "MAIN_BOARD"
            }
            val secId = if (symbol.startsWith("6")) "1.$symbol" else "0.$symbol"
            // Spread changeRatePct across [-8.5%, +8.5%] cleanly (avoiding limit-up/down)
            val chg = when {
                i <= 160 -> 8.5 - (i - 1) * 0.04 // +8.5% down to +2.14%
                i <= 320 -> -8.5 + (i - 161) * 0.04 // -8.5% up to -2.14%
                else -> ((i % 41) - 20) * 0.08 // -1.6% to +1.6% mid-market
            }
            val capYi = when (i % 3) {
                0 -> 450.0 + (i % 50) * 10.0 // Large cap >= 300
                1 -> 150.0 + (i % 20) * 5.0  // Mid cap 80..300
                else -> 35.0 + (i % 15) * 2.5 // Small cap < 80
            }
            val pe = if (i % 11 == 0) -12.0 else 8.0 + (i % 45)
            MarketCandidateStock(
                symbol = symbol,
                name = "测试股$i",
                secId = secId,
                board = board,
                price = 12.0 + (i % 30), // 12..41 CNY, easily affordable
                changeRatePct = kotlin.math.round(chg * 100.0) / 100.0,
                amplitudePct = 3.2,
                turnoverRatePct = 1.5 + (i % 10) * 0.4,
                turnoverYi = 1.2 + (i % 25) * 0.5,
                volumeRatio = null,
                peDynamic = pe,
                pb = 1.8,
                marketCapYi = capYi,
                industry = ""
            )
        }
    }

    @Test
    fun filterInvestable_excludesStNewHeldUnaffordableAndLimitLocked() {
        val raw = listOf(
            MarketCandidateStock("601825", "沪农商行", "1.601825", "MAIN_BOARD", 18.0, 2.5, turnoverYi = 4.0, marketCapYi = 850.0),
            MarketCandidateStock("600111", "*ST风险", "1.600111", "MAIN_BOARD", 6.0, 1.0, turnoverYi = 3.0),
            MarketCandidateStock("600112", "N新股", "1.600112", "MAIN_BOARD", 12.0, 2.0, turnoverYi = 5.0),
            MarketCandidateStock("600113", "已持仓股", "1.600113", "MAIN_BOARD", 12.0, 1.5, turnoverYi = 5.0),
            MarketCandidateStock("600114", "一字涨停", "1.600114", "MAIN_BOARD", 15.0, 9.98, turnoverYi = 8.0),
            MarketCandidateStock("600115", "封死跌停", "1.600115", "MAIN_BOARD", 15.0, -9.95, turnoverYi = 8.0),
            // 科创板最少买 200 股，60 * 200 = 12000 > 10000 预算 -> 应过滤
            MarketCandidateStock("688116", "科创偏贵", "1.688116", "STAR", 60.0, 3.0, turnoverYi = 6.0),
            // 科创板 30 * 200 = 6000 <= 10000 预算 -> 可买
            MarketCandidateStock("688117", "科创可买", "1.688117", "STAR", 30.0, 14.5, turnoverYi = 6.0)
        )

        val kept = MarketUniverseScreener.filterInvestable(
            raw = raw,
            heldSymbols = setOf("600113"),
            singleOrderBudget = 10_000.0,
            minCommissionCny = 5.0,
            excludeLimitDown = true
        )

        assertEquals(listOf("601825", "688117"), kept.map { it.symbol })
    }

    @Test
    fun buildBroadBuckets_returnsDisjointGainersLosersAndStratifiedDistinctRandomByPortfolioSeed() {
        val universe = buildSyntheticUniverse(600)
        val investable = MarketUniverseScreener.filterInvestable(
            raw = universe,
            heldSymbols = emptySet(),
            singleOrderBudget = 20_000.0,
            minCommissionCny = 5.0
        )

        val bucketsA = MarketUniverseScreener.buildBroadBuckets(
            rawUniverseCount = universe.size,
            investable = investable,
            minTurnoverYi = 0.8,
            gainersCount = 100,
            losersCount = 100,
            randomCount = 60,
            seed = "pf_autonomous|2026-12-17".hashCode().toLong()
        )
        val bucketsB = MarketUniverseScreener.buildBroadBuckets(
            rawUniverseCount = universe.size,
            investable = investable,
            minTurnoverYi = 0.8,
            gainersCount = 100,
            losersCount = 100,
            randomCount = 60,
            seed = "pf_balanced|2026-12-17".hashCode().toLong()
        )

        assertEquals(100, bucketsA.gainers.size)
        assertEquals(100, bucketsA.losers.size)
        assertEquals(60, bucketsA.randomExplore.size)
        assertEquals(260, bucketsA.allCandidates.map { it.symbol }.toSet().size)

        // 涨幅榜降序且全为正，跌幅榜升序且全为负
        assertTrue(bucketsA.gainers.all { it.changeRatePct > 0.0 })
        assertTrue(bucketsA.gainers.first().changeRatePct >= bucketsA.gainers.last().changeRatePct)
        assertTrue(bucketsA.losers.all { it.changeRatePct < 0.0 })
        assertTrue(bucketsA.losers.first().changeRatePct <= bucketsA.losers.last().changeRatePct)

        // 分层随机覆盖大/中/小盘三层
        val randomLarge = bucketsA.randomExplore.count { (it.marketCapYi ?: 0.0) >= 300.0 }
        val randomMid = bucketsA.randomExplore.count { (it.marketCapYi ?: 0.0) in 80.0..<300.0 }
        val randomSmall = bucketsA.randomExplore.count { (it.marketCapYi ?: 0.0) < 80.0 }
        assertTrue("Large cap stratified count=$randomLarge", randomLarge >= 12)
        assertTrue("Mid cap stratified count=$randomMid", randomMid >= 18)
        assertTrue("Small cap stratified count=$randomSmall", randomSmall >= 12)

        // 不同实验账户的随机桶必须产生显著分化（不能完全相同）
        val symbolsA = bucketsA.randomExplore.map { it.symbol }.toSet()
        val symbolsB = bucketsB.randomExplore.map { it.symbol }.toSet()
        assertNotEquals(symbolsA, symbolsB)
        assertTrue("Expected distinct random slices across portfolios", (symbolsA intersect symbolsB).size < 45)
    }

    @Test
    fun queryPool_supportsCapPeFilterAndPagination() {
        val universe = buildSyntheticUniverse(300)
        val page1 = MarketUniverseScreener.queryPool(
            investable = universe,
            params = MarketUniverseScreener.PoolQueryParams(
                sortBy = MarketScreenSort.PE_ASC,
                minMarketCapYi = 300.0,
                maxPe = 25.0,
                page = 1,
                limit = 15
            )
        )
        val page2 = MarketUniverseScreener.queryPool(
            investable = universe,
            params = MarketUniverseScreener.PoolQueryParams(
                sortBy = MarketScreenSort.PE_ASC,
                minMarketCapYi = 300.0,
                maxPe = 25.0,
                page = 2,
                limit = 15
            )
        )

        assertTrue(page1.totalMatched > 15)
        assertEquals(15, page1.candidates.size)
        assertTrue(page1.candidates.all { (it.marketCapYi ?: 0.0) >= 300.0 })
        assertTrue(page1.candidates.all { (it.peDynamic ?: 0.0) in 0.01..25.0 })
        assertTrue(page1.candidates.first().peDynamic!! <= page1.candidates.last().peDynamic!!)
        assertTrue((page1.candidates.map { it.symbol }.toSet() intersect page2.candidates.map { it.symbol }.toSet()).isEmpty())
    }

    @Test
    fun discoveryAgent_exploreBroadMarket_registersAllBucketsAndAcceptsRandomPickWhileBlockingHallucination() = runBlocking {
        val universe = buildSyntheticUniverse(400)
        val gateway = object : MarketDataGateway {
            override suspend fun getStockQuote(symbol: String, secIdHint: String): StockQuoteDetail? = null
            override suspend fun getDailyBars(symbol: String, limit: Int, fqt: Int, secIdHint: String): List<DailyBar> = emptyList()
            override suspend fun getBenchmarkBars(secId: String, limit: Int): List<DailyBar> = emptyList()
            override suspend fun fetchActiveAShareUniverse(minTurnoverYi: Double, forceRefresh: Boolean): List<MarketCandidateStock> = universe
            override suspend fun getTopSectors(limit: Int): List<SectorSnapshot> = emptyList()
        }

        val json = Json { ignoreUnknownKeys = true }
        var pickedFromRandom = ""
        val factory = LlmClientFactory { _, _, modelId, _ ->
            val turnCounter = AtomicInteger(0)
            object : LLMClient() {
                override suspend fun execute(prompt: Prompt, model: LLModel, tools: List<ToolDescriptor>): Message.Assistant {
                    val turn = turnCounter.incrementAndGet()
                    val now = Clock.System.now()
                    return when (turn) {
                        1 -> Message.Assistant(
                            parts = listOf(
                                MessagePart.Tool.Call(
                                    "call_broad",
                                    "explore_broad_market",
                                    """{"gainersCount":100,"losersCount":100,"randomCount":60,"minTurnoverYi":0.8}"""
                                )
                            ),
                            metaInfo = ResponseMetaInfo(now)
                        )
                        else -> {
                            // 从上一轮工具返回 JSON 的 randomExplore 桶里真实解析第一只股票，验证随机桶同样进入防幻觉白名单
                            val toolOutput = prompt.messages
                                .filterIsInstance<Message.User>()
                                .flatMap { it.parts }
                                .filterIsInstance<MessagePart.Tool.Result>()
                                .last()
                                .output
                            val payload = json.parseToJsonElement(toolOutput).jsonObject
                            val randomRow = payload["randomExplore"]!!.jsonArray.first().jsonPrimitive.content
                            pickedFromRandom = randomRow.substringBefore('|')
                            val stockName = randomRow.split('|')[1]
                            Message.Assistant(
                                parts = listOf(
                                    MessagePart.Text(
                                        """
                                        {
                                          "defensiveStance": "BALANCED_ACTIVE",
                                          "marketRegimeSummary": "从全市场宽幅三桶随机潜伏池发现标的。",
                                          "selectedCandidates": [
                                            {"symbol": "$pickedFromRandom", "stockName": "$stockName", "reason": "池外分层随机探索发现的低估值潜伏标的", "riskNote": "需深度核查技术面"},
                                            {"symbol": "009999", "stockName": "幻觉代码", "reason": "未在宽幅池中出现", "riskNote": "幻觉"}
                                          ]
                                        }
                                        """.trimIndent()
                                    )
                                ),
                                metaInfo = ResponseMetaInfo(now)
                            )
                        }
                    }
                }

                override suspend fun moderate(prompt: Prompt, model: LLModel): ModerationResult =
                    ModerationResult(isHarmful = false, categories = emptyMap())

                override fun llmProvider() = DeepSeekKoogLLMClient.buildDeepSeekModel("deepseek-flash").provider
                override fun close() = Unit
            } to DeepSeekKoogLLMClient.buildDeepSeekModel(modelId)
        }

        val pf = PaperPortfolioRecord(
            id = "pf_broad_test",
            name = "宽池测试账户",
            mode = PortfolioMode.AUTO_SIMULATION,
            status = PortfolioStatus.ACTIVE,
            initialCash = 50_000.0,
            cashBalance = 50_000.0,
            frozenCash = 0.0,
            positionMarketValue = 0.0,
            totalAsset = 50_000.0,
            realizedPnl = 0.0,
            unrealizedPnl = 0.0,
            totalFeesPaid = 0.0,
            tradingRuleVersion = "V1",
            riskConfig = PaperRiskConfig(),
            feeConfig = FeeAndSlippageConfig(),
            promptProfileId = PromptProfileId.AUTONOMOUS_FREE,
            createdAt = "2026-12-16T00:00:00+08:00",
            updatedAt = "2026-12-16T00:00:00+08:00"
        )

        val agent = MarketDiscoveryAgent(ServerConfig(deepSeekApiKey = "sk-test"), gateway, factory)
        val result = agent.discover(pf, emptyList(), "2026-12-17", maxCandidates = 4)

        assertTrue(pickedFromRandom.isNotBlank())
        assertEquals(1, result.candidates.size)
        assertEquals(pickedFromRandom, result.candidates.single().symbol)
        assertFalse(result.candidates.any { it.symbol == "009999" })
        assertTrue(result.traces.any { it.toolName == "explore_broad_market" && it.outputSummary.contains("涨100+跌100+池外随机60=260只") })
    }
}
