package com.atride.asm.data.decision

import com.atride.asm.core.calendar.AShareTradingCalendar
import com.atride.asm.core.model.AnalysisTriggerType
import com.atride.asm.core.model.CandleBar
import com.atride.asm.core.model.DataSufficiency
import com.atride.asm.core.model.DecisionAction
import com.atride.asm.core.model.DecisionValidationStatus
import com.atride.asm.core.model.MarketOverview
import com.atride.asm.core.model.MarketRankType
import com.atride.asm.core.model.MarketType
import com.atride.asm.core.model.Stock
import com.atride.asm.core.model.StockDecision
import com.atride.asm.core.model.StockSearchCandidate
import com.atride.asm.core.model.TrendSeries
import com.atride.asm.core.network.ApiResult
import com.atride.asm.core.network.StockApiService
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZonedDateTime

class AiDecisionEngineTest {

    private val afterCloseTime: ZonedDateTime =
        ZonedDateTime.of(2026, 12, 2, 15, 30, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI)
    private val intradayTime: ZonedDateTime =
        ZonedDateTime.of(2026, 12, 2, 14, 0, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI)
    private val decisionDate: LocalDate = LocalDate.of(2026, 12, 2)

    private val sampleStock = Stock(
        symbol = "600519",
        name = "贵州茅台",
        market = MarketType.A_SHARE,
        currentPrice = 1481.78,
        changeAmount = 0.72,
        changeRate = 0.05,
        secId = "1.600519"
    )

    private fun buildClosedBars(endingAt: LocalDate = decisionDate, count: Int = 70): List<CandleBar> {
        val dates = mutableListOf<LocalDate>()
        var cursor = endingAt
        while (dates.size < count) {
            if (AShareTradingCalendar.isTradingDay(cursor)) {
                dates.add(cursor)
            }
            cursor = cursor.minusDays(1)
        }
        dates.reverse()
        return dates.mapIndexed { idx, d ->
            val close = if (idx == dates.lastIndex) 1481.78 else 1400.0 + idx
            CandleBar(
                date = d.toString(),
                open = close - 5.0,
                high = close + 10.0,
                low = close - 12.0,
                close = close,
                volume = 35_000L + idx * 100L,
                turnover = 52.0,
                amplitude = 1.5,
                changeRate = 0.4,
                changeAmount = 6.0,
                turnoverRate = 0.35
            )
        }
    }

    private fun validAiJson(
        action: String = "BUY",
        refPrice: Double = 1481.78,
        summary: String = "趋势温和走强，处于近20日区间上沿，可纳入买入候选观察。"
    ): String = """
        {
          "symbol": "600519",
          "decisionDate": "2026-12-02",
          "action": "$action",
          "summary": "$summary",
          "timeHorizonTradingDays": {"min": 5, "max": 20},
          "referencePrice": $refPrice,
          "entryPlan": {
            "type": "NEXT_SESSION_OPEN",
            "limitPrice": null,
            "conditions": ["次日开盘不高于前高压力位"]
          },
          "riskPlan": {
            "invalidationConditions": ["跌破 MA20 支撑位"],
            "riskFactors": ["消费板块情绪回落风险"],
            "suggestedMaxPositionRatio": 0.15
          },
          "evidence": {
            "supporting": ["收盘价站上 MA5 与 MA20", "成交量温和放大"],
            "contradicting": ["短期接近区间上沿，存在震荡消化压力"]
          },
          "dataAssessment": {
            "sufficiency": "HIGH",
            "missingData": ["财务基本面数据"],
            "limitations": ["仅基于技术面分析"]
          },
          "confidenceLabel": "MEDIUM",
          "confidenceExplanation": "多周期均线共振但缺乏基本面验证，非统计概率。"
        }
    """.trimIndent()

    @Test
    fun normalMarketData_generatesValidTraceableDecision() = runBlocking {
        val store = InMemoryDecisionStore()
        val client = FakeDecisionModelClient(Result.success(DecisionModelResponse("deepseek-flash", validAiJson())))
        val engine = AiDecisionEngine(
            stockApiService = FakeStockApiService(rawBars = buildClosedBars(), adjBars = buildClosedBars()),
            modelClient = client,
            decisionStore = store,
            clockProvider = { afterCloseTime }
        )

        val outcome = engine.runForStock(sampleStock, targetDate = decisionDate, triggerType = AnalysisTriggerType.DAILY_AUTO)
        val dec = outcome.decision

        assertFalse(outcome.wasIdempotentHit)
        assertEquals(DecisionValidationStatus.VALID, dec.validationStatus)
        assertEquals(DecisionAction.BUY, dec.action)
        assertEquals(1481.78, dec.referencePrice, 0.001)
        assertTrue(dec.isValidForSimulation)
        // V1 无基本面与公告数据，数据充分度封顶为 MEDIUM 且缺失项明确披露
        assertEquals(DataSufficiency.MEDIUM, dec.dataSufficiency)
        assertTrue(dec.missingData.any { it.contains("财务基本面") })
        assertTrue(dec.missingData.any { it.contains("公告") })
        assertEquals(1, client.callCount)
        assertEquals(1, store.saved.size)
    }

    @Test
    fun missingKlineData_returnsInsufficientDataWithoutCallingAi() = runBlocking {
        val store = InMemoryDecisionStore()
        val client = FakeDecisionModelClient(Result.success(DecisionModelResponse("deepseek-flash", validAiJson())))
        val engine = AiDecisionEngine(
            stockApiService = FakeStockApiService(rawBars = emptyList(), adjBars = emptyList()),
            modelClient = client,
            decisionStore = store,
            clockProvider = { afterCloseTime }
        )

        val outcome = engine.runForStock(sampleStock, targetDate = decisionDate, triggerType = AnalysisTriggerType.DAILY_AUTO)

        assertEquals(DecisionAction.INSUFFICIENT_DATA, outcome.decision.action)
        assertEquals(DecisionValidationStatus.DATA_INSUFFICIENT, outcome.decision.validationStatus)
        assertFalse(outcome.decision.isValidForSimulation)
        assertEquals(0, client.callCount)
    }

    @Test
    fun illegalActionFromAi_failsValidationAndBlocksTrading() = runBlocking {
        val store = InMemoryDecisionStore()
        val client = FakeDecisionModelClient(
            Result.success(DecisionModelResponse("deepseek-flash", validAiJson(action = "ALL_IN_NOW")))
        )
        val engine = AiDecisionEngine(
            stockApiService = FakeStockApiService(rawBars = buildClosedBars(), adjBars = buildClosedBars()),
            modelClient = client,
            decisionStore = store,
            clockProvider = { afterCloseTime }
        )

        val outcome = engine.runForStock(sampleStock, targetDate = decisionDate, triggerType = AnalysisTriggerType.DAILY_AUTO)

        assertEquals(DecisionValidationStatus.INVALID_FORMAT, outcome.decision.validationStatus)
        assertEquals(DecisionAction.INSUFFICIENT_DATA, outcome.decision.action)
        assertFalse(outcome.decision.isValidForSimulation)
    }

    @Test
    fun fabricatedReferencePriceFromAi_isRejected() = runBlocking {
        val store = InMemoryDecisionStore()
        val client = FakeDecisionModelClient(
            Result.success(DecisionModelResponse("deepseek-flash", validAiJson(refPrice = 1999.99)))
        )
        val engine = AiDecisionEngine(
            stockApiService = FakeStockApiService(rawBars = buildClosedBars(), adjBars = buildClosedBars()),
            modelClient = client,
            decisionStore = store,
            clockProvider = { afterCloseTime }
        )

        val outcome = engine.runForStock(sampleStock, targetDate = decisionDate, triggerType = AnalysisTriggerType.DAILY_AUTO)

        assertEquals(DecisionValidationStatus.INVALID_REFERENCE_PRICE, outcome.decision.validationStatus)
        assertEquals(DecisionAction.INSUFFICIENT_DATA, outcome.decision.action)
        assertFalse(outcome.decision.isValidForSimulation)
    }

    @Test
    fun duplicateAutoAnalysisSameDayAndPrompt_isIdempotent() = runBlocking {
        val store = InMemoryDecisionStore()
        val client = FakeDecisionModelClient(Result.success(DecisionModelResponse("deepseek-flash", validAiJson())))
        val engine = AiDecisionEngine(
            stockApiService = FakeStockApiService(rawBars = buildClosedBars(), adjBars = buildClosedBars()),
            modelClient = client,
            decisionStore = store,
            promptVersion = "PROMPT_V1",
            clockProvider = { afterCloseTime }
        )

        val first = engine.runForStock(sampleStock, targetDate = decisionDate, triggerType = AnalysisTriggerType.DAILY_AUTO)
        val second = engine.runForStock(sampleStock, targetDate = decisionDate, triggerType = AnalysisTriggerType.DAILY_AUTO)

        assertFalse(first.wasIdempotentHit)
        assertTrue(second.wasIdempotentHit)
        assertEquals(first.decision.id, second.decision.id)
        assertEquals(1, client.callCount)
        assertEquals(1, store.saved.size)
    }

    @Test
    fun differentPromptVersions_areIsolatedAndKeepHistory() = runBlocking {
        val store = InMemoryDecisionStore()
        val client = FakeDecisionModelClient(Result.success(DecisionModelResponse("deepseek-flash", validAiJson())))
        val api = FakeStockApiService(rawBars = buildClosedBars(), adjBars = buildClosedBars())

        val engineV1 = AiDecisionEngine(api, client, store, promptVersion = "PROMPT_V1", clockProvider = { afterCloseTime })
        val engineV2 = AiDecisionEngine(api, client, store, promptVersion = "PROMPT_V2", clockProvider = { afterCloseTime })

        val r1 = engineV1.runForStock(sampleStock, targetDate = decisionDate, triggerType = AnalysisTriggerType.DAILY_AUTO)
        val r2 = engineV2.runForStock(sampleStock, targetDate = decisionDate, triggerType = AnalysisTriggerType.DAILY_AUTO)

        assertFalse(r1.wasIdempotentHit)
        assertFalse(r2.wasIdempotentHit)
        assertEquals("PROMPT_V1", r1.decision.promptVersion)
        assertEquals("PROMPT_V2", r2.decision.promptVersion)
        assertEquals(2, client.callCount)
        assertEquals(2, store.saved.size)
        // 旧记录保留，最新标记只在最新那条为 true
        assertFalse(store.saved[0].isLatestForDate)
        assertTrue(store.saved[1].isLatestForDate)
    }

    @Test
    fun marketNotClosedYet_blocksFormalDailyDecision() = runBlocking {
        val store = InMemoryDecisionStore()
        val client = FakeDecisionModelClient(Result.success(DecisionModelResponse("deepseek-flash", validAiJson())))
        val engine = AiDecisionEngine(
            stockApiService = FakeStockApiService(rawBars = buildClosedBars(), adjBars = buildClosedBars()),
            modelClient = client,
            decisionStore = store,
            clockProvider = { intradayTime }
        )

        val outcome = engine.runForStock(sampleStock, targetDate = decisionDate, triggerType = AnalysisTriggerType.DAILY_AUTO)

        assertEquals(DecisionValidationStatus.MARKET_NOT_CLOSED, outcome.decision.validationStatus)
        assertEquals(DecisionAction.INSUFFICIENT_DATA, outcome.decision.action)
        assertFalse(outcome.decision.isValidForSimulation)
        assertEquals(0, client.callCount)
    }

    // -------------------------------------------------------------------------
    // Test Doubles
    // -------------------------------------------------------------------------

    private class InMemoryDecisionStore : DecisionStore {
        val saved = mutableListOf<StockDecision>()

        override suspend fun findFormalAutoDecision(
            symbol: String,
            decisionDate: String,
            promptVersion: String
        ): StockDecision? = saved.lastOrNull {
            it.symbol == symbol &&
                it.decisionDate == decisionDate &&
                it.promptVersion == promptVersion &&
                it.triggerType == AnalysisTriggerType.DAILY_AUTO &&
                it.validationStatus == DecisionValidationStatus.VALID
        }

        override suspend fun saveDecisionAsLatestForDate(decision: StockDecision) {
            for (i in saved.indices) {
                if (saved[i].symbol == decision.symbol && saved[i].decisionDate == decision.decisionDate) {
                    saved[i] = saved[i].copy(isLatestForDate = false)
                }
            }
            saved.add(decision.copy(isLatestForDate = true))
        }
    }

    private class FakeDecisionModelClient(
        private val result: Result<DecisionModelResponse>
    ) : DecisionModelClient {
        var callCount: Int = 0

        override suspend fun requestDecision(
            systemPrompt: String,
            userPrompt: String
        ): Result<DecisionModelResponse> {
            callCount++
            return result
        }

        override suspend fun activeModelId(): String = "deepseek-flash"
    }

    private class FakeStockApiService(
        private val rawBars: List<CandleBar>,
        private val adjBars: List<CandleBar>
    ) : StockApiService {
        override suspend fun getMarketOverview(marketType: MarketType): ApiResult<MarketOverview> =
            ApiResult.Error(UnsupportedOperationException())

        override suspend fun getMarketRanking(
            marketType: MarketType,
            rankType: MarketRankType,
            pageSize: Int
        ): ApiResult<List<Stock>> = ApiResult.Error(UnsupportedOperationException())

        override suspend fun getBatchQuotes(secIds: List<String>): ApiResult<List<Stock>> =
            ApiResult.Error(UnsupportedOperationException())

        override suspend fun getStockQuote(symbol: String, secIdHint: String): ApiResult<Stock> =
            ApiResult.Success(
                Stock(
                    symbol = symbol,
                    name = "贵州茅台",
                    market = MarketType.A_SHARE,
                    currentPrice = 1481.78,
                    changeAmount = 0.72,
                    changeRate = 0.05,
                    upperLimit = 1629.17,
                    lowerLimit = 1332.95,
                    tradingStatusCode = 5
                )
            )

        override suspend fun getIntradayTrends(
            symbol: String,
            ndays: Int,
            secIdHint: String
        ): ApiResult<TrendSeries> = ApiResult.Error(UnsupportedOperationException())

        override suspend fun getKlines(
            symbol: String,
            klt: Int,
            limit: Int,
            secIdHint: String,
            fqt: Int
        ): ApiResult<List<CandleBar>> = ApiResult.Success(if (fqt == 0) rawBars else adjBars)

        override suspend fun getBenchmarkKlines(secId: String, limit: Int): ApiResult<List<CandleBar>> =
            ApiResult.Success(rawBars)

        override suspend fun searchStocks(keyword: String): ApiResult<List<StockSearchCandidate>> =
            ApiResult.Success(emptyList())
    }
}
