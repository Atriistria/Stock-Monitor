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
import com.atride.asm.server.agent.StockResearchAgentRunner
import com.atride.asm.server.config.ServerConfig
import com.atride.asm.server.domain.AShareTradingCalendar
import com.atride.asm.server.domain.AgentVersions
import com.atride.asm.server.domain.AnalysisRunStatus
import com.atride.asm.server.domain.AnalysisTriggerType
import com.atride.asm.server.domain.CreateAnalysisRunRequest
import com.atride.asm.server.domain.DailyBar
import com.atride.asm.server.domain.DecisionAction
import com.atride.asm.server.domain.DecisionValidationStatus
import com.atride.asm.server.domain.ToolTraceStatus
import com.atride.asm.server.market.MarketDataGateway
import com.atride.asm.server.market.StockQuoteDetail
import com.atride.asm.server.storage.SqliteAgentRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.ZonedDateTime
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Clock

/**
 * Phase 1 最小 Agent Vertical Slice 端到端验收测试（真实运行 Koog 1.4.0 AIAgent + ToolRegistry + SQLite SSOT）：
 * 1. 初始 Prompt 不含历史行情，Agent 自主多轮调用多个只读工具并根据结果继续决策；
 * 2. 完整记录可追踪的 AgentToolTrace 与冻结 DecisionInputSnapshot；
 * 3. 输出强制标记 analysisScope = TECHNICAL_ONLY 且明确披露 unavailableSources；
 * 4. 伪造参考价被确定性校验拦截；
 * 5. 工具调用预算超限标记 LIMIT_EXCEEDED；
 * 6. 工具参数错误可恢复，数据缺失返回 INSUFFICIENT_DATA；
 * 7. 未收盘拦截与 DAILY_AUTO 幂等。
 */
class StockResearchAgentVerticalSliceTest {

    private val afterClose: ZonedDateTime =
        ZonedDateTime.of(2026, 12, 2, 15, 30, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI)
    private val intraday: ZonedDateTime =
        ZonedDateTime.of(2026, 12, 2, 14, 0, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI)
    private val tradeDate = "2026-12-02"

    private fun newTempRepo(): SqliteAgentRepository {
        val db = File.createTempFile("agent_slice_", ".db").apply { deleteOnExit() }
        return SqliteAgentRepository(db.absolutePath)
    }

    private fun buildClosedBars(count: Int = 70, latestClose: Double = 1481.78): List<DailyBar> {
        val dates = mutableListOf<LocalDate>()
        var cursor = LocalDate.parse(tradeDate)
        while (dates.size < count) {
            if (AShareTradingCalendar.isTradingDay(cursor)) dates += cursor
            cursor = cursor.minusDays(1)
        }
        dates.reverse()
        return dates.mapIndexed { idx, d ->
            val close = if (idx == dates.lastIndex) latestClose else 1400.0 + idx * 1.1
            DailyBar(
                date = d.toString(),
                open = close - 5.0,
                high = close + 10.0,
                low = close - 12.0,
                close = close,
                volume = 35_000L + idx * 120L,
                turnoverYi = 52.0,
                amplitudePct = 1.5,
                changeRatePct = 0.45,
                changeAmount = 6.5,
                turnoverRatePct = 0.35
            )
        }
    }

    private fun validDecisionJson(action: String = "BUY", refPrice: Double = 1481.78): String = """
        {
          "symbol": "600519",
          "decisionDate": "$tradeDate",
          "action": "$action",
          "summary": "收盘价站上MA20且RSI14处于中性偏强区间，纯技术面可纳入买入候选观察。",
          "timeHorizonTradingDays": {"min": 5, "max": 20},
          "referencePrice": $refPrice,
          "entryPlan": {
            "type": "NEXT_SESSION_OPEN",
            "limitPrice": null,
            "conditions": ["次日开盘未大幅跳空远离MA5"]
          },
          "riskPlan": {
            "invalidationConditions": ["收盘跌破MA20支撑"],
            "riskFactors": ["未纳入基本面与公告风险"],
            "suggestedMaxPositionRatio": 0.15
          },
          "evidence": {
            "supporting": ["2026-12-02原始未复权收盘1481.78，量能稳定", "均线多头排列，RSI14温和"],
            "contradicting": ["接近近20日区间上沿，存在短线获利消化压力"]
          },
          "dataAssessment": {
            "sufficiency": "HIGH",
            "missingData": ["财务基本面数据"],
            "limitations": ["纯技术面分析"]
          },
          "confidenceLabel": "MEDIUM",
          "confidenceExplanation": "量价与均线同向但缺少基本面校验，非统计概率。"
        }
    """.trimIndent()

    @Test
    fun verticalSlice_autonomousMultiTurnToolCallingGeneratesTraceableTechnicalOnlyDecision() = runBlocking {
        val repo = newTempRepo()
        val fakeMarket = FakeMarketGateway(bars = buildClosedBars())
        val observedPrompts = mutableListOf<Prompt>()

        val scriptedClient = ScriptedKoogLLMClient { turn, prompt, tools ->
            observedPrompts += prompt
            assertEquals(10, tools.size)
            when (turn) {
                1 -> {
                    // 验证初始 Prompt 未预先塞入原始收盘价 1481.78
                    val initialUserText = prompt.messages.filterIsInstance<Message.User>().joinToString { it.textContent() }
                    assertFalse(initialUserText.contains("1481.78"))
                    assistantWithToolCalls(
                        reasoning = "先调用 get_market_snapshot 核实 600519 的未复权收盘价和交易状态",
                        calls = listOf(MessagePart.Tool.Call("c1", "get_market_snapshot", """{"symbol":"600519","tradeDate":"$tradeDate"}"""))
                    )
                }
                2 -> {
                    // 验证 Koog 已将第 1 轮工具真实结果回传给模型
                    val allToolOutputs = prompt.messages.filterIsInstance<Message.User>()
                        .flatMap { it.parts.filterIsInstance<MessagePart.Tool.Result>() }
                        .joinToString { it.output }
                    assertTrue(allToolOutputs.contains("1481.78"))
                    // 根据结果自主选择继续调用指标与沪深300基准，不盲目调用全部 6 个工具
                    assistantWithToolCalls(
                        reasoning = "行情正常未停牌，继续查技术指标和沪深300基准环境",
                        calls = listOf(
                            MessagePart.Tool.Call("c2", "get_technical_indicators", """{"symbol":"600519","tradeDate":"$tradeDate"}"""),
                            MessagePart.Tool.Call("c3", "get_benchmark_context", """{"tradeDate":"$tradeDate"}""")
                        )
                    )
                }
                else -> assistantText(validDecisionJson(action = "BUY", refPrice = 1481.78))
            }
        }

        val runner = StockResearchAgentRunner(
            config = ServerConfig(deepSeekApiKey = "sk-mock"),
            marketGateway = fakeMarket,
            repository = repo,
            llmClientFactory = LlmClientFactory { _, _, modelId, _ ->
                scriptedClient to DeepSeekKoogLLMClient.buildDeepSeekModel(modelId)
            },
            clockProvider = { afterClose }
        )

        val detail = runner.executeSyncForTest(
            CreateAnalysisRunRequest(
                symbol = "600519",
                stockName = "贵州茅台",
                tradeDate = tradeDate,
                triggerType = AnalysisTriggerType.DAILY_AUTO
            )
        )

        assertEquals(AnalysisRunStatus.COMPLETED, detail.run.status)
        assertEquals(3, detail.run.iterationCount)
        assertEquals(3, detail.run.toolCallCount)
        assertTrue(detail.run.totalTokens > 0)

        // 验证 3 条可追踪 ToolTrace 按顺序落库
        assertEquals(3, detail.toolTraces.size)
        assertEquals(listOf("get_market_snapshot", "get_technical_indicators", "get_benchmark_context"), detail.toolTraces.map { it.toolName })
        assertTrue(detail.toolTraces.all { it.status == ToolTraceStatus.SUCCESS })

        // 验证冻结输入快照落库（防未来数据泄漏）
        assertNotNull(detail.inputSnapshot)
        assertTrue(detail.inputSnapshot!!.rawMarketSnapshotJson!!.contains("1481.78"))
        assertNotNull(detail.inputSnapshot!!.indicatorSnapshotJson)
        assertNotNull(detail.inputSnapshot!!.benchmarkSnapshotJson)

        // 验证正式决策结构与 TECHNICAL_ONLY 强制约束
        val dec = detail.decision!!
        assertEquals(DecisionValidationStatus.VALID, dec.validationStatus)
        assertEquals(DecisionAction.BUY, dec.action)
        assertEquals(1481.78, dec.referencePrice, 0.001)
        assertEquals(AgentVersions.PHASE1_ANALYSIS_SCOPE, dec.analysisScope)
        assertEquals(listOf("fundamentals", "announcements", "news"), dec.unavailableSources)
        assertEquals(3, dec.toolTraceIds.size)
        assertTrue(dec.isValidForSimulation)

        // 验证同一交易日 DAILY_AUTO 重复提交命中幂等（零额外模型调用）
        val second = runner.executeSyncForTest(
            CreateAnalysisRunRequest(
                symbol = "600519",
                stockName = "贵州茅台",
                tradeDate = tradeDate,
                triggerType = AnalysisTriggerType.DAILY_AUTO
            )
        )
        assertTrue(second.wasIdempotentHit)
        assertEquals(detail.run.id, second.run.id)
        assertEquals(3, scriptedClient.calls.get())
    }

    @Test
    fun fabricatedReferencePrice_isBlockedByDeterministicValidator() = runBlocking {
        val repo = newTempRepo()
        val scriptedClient = ScriptedKoogLLMClient { turn, _, _ ->
            if (turn == 1) {
                assistantWithToolCalls(
                    calls = listOf(MessagePart.Tool.Call("c1", "get_market_snapshot", """{"symbol":"600519","tradeDate":"$tradeDate"}"""))
                )
            } else {
                // 模型企图伪造不存在的参考价 2999.00
                assistantText(validDecisionJson(action = "BUY", refPrice = 2999.00))
            }
        }
        val runner = StockResearchAgentRunner(
            config = ServerConfig(deepSeekApiKey = "sk-mock"),
            marketGateway = FakeMarketGateway(bars = buildClosedBars()),
            repository = repo,
            llmClientFactory = LlmClientFactory { _, _, m, _ -> scriptedClient to DeepSeekKoogLLMClient.buildDeepSeekModel(m) },
            clockProvider = { afterClose }
        )

        val detail = runner.executeSyncForTest(CreateAnalysisRunRequest(symbol = "600519", tradeDate = tradeDate))
        val dec = detail.decision!!
        assertEquals(DecisionValidationStatus.INVALID_REFERENCE_PRICE, dec.validationStatus)
        assertEquals(DecisionAction.INSUFFICIENT_DATA, dec.action)
        assertFalse(dec.isValidForSimulation)
    }

    @Test
    fun toolBudgetExceeded_marksRunLimitExceededAndNeverDisguisesSuccess() = runBlocking {
        val repo = newTempRepo()
        val scriptedClient = ScriptedKoogLLMClient { turn, _, _ ->
            assistantWithToolCalls(
                calls = listOf(MessagePart.Tool.Call("c$turn", "get_strategy_config", "{}"))
            )
        }
        val runner = StockResearchAgentRunner(
            config = ServerConfig(deepSeekApiKey = "sk-mock", maxToolCalls = 2, maxIterations = 10),
            marketGateway = FakeMarketGateway(bars = buildClosedBars()),
            repository = repo,
            llmClientFactory = LlmClientFactory { _, _, m, _ -> scriptedClient to DeepSeekKoogLLMClient.buildDeepSeekModel(m) },
            clockProvider = { afterClose }
        )

        val detail = runner.executeSyncForTest(CreateAnalysisRunRequest(symbol = "600519", tradeDate = tradeDate))
        assertEquals(AnalysisRunStatus.LIMIT_EXCEEDED, detail.run.status)
        assertEquals("TOOL_BUDGET_EXCEEDED", detail.run.errorCode)
        assertEquals(3, detail.toolTraces.size)
        assertEquals(ToolTraceStatus.REJECTED, detail.toolTraces.last().status)
    }

    @Test
    fun badToolArgsRecover_andMissingMarketDataReturnsInsufficientData() = runBlocking {
        val repo = newTempRepo()
        val scriptedClient = ScriptedKoogLLMClient { turn, _, _ ->
            when (turn) {
                // 第 1 轮传错股票代码，触发 REJECTED 轨迹，验证模型可恢复
                1 -> assistantWithToolCalls(
                    calls = listOf(MessagePart.Tool.Call("c1", "get_market_snapshot", """{"symbol":"000001","tradeDate":"$tradeDate"}"""))
                )
                // 第 2 轮纠正代码查询，但数据源为空
                2 -> assistantWithToolCalls(
                    calls = listOf(MessagePart.Tool.Call("c2", "get_market_snapshot", """{"symbol":"600519","tradeDate":"$tradeDate"}"""))
                )
                else -> assistantText(validDecisionJson(action = "INSUFFICIENT_DATA", refPrice = 0.0))
            }
        }
        val runner = StockResearchAgentRunner(
            config = ServerConfig(deepSeekApiKey = "sk-mock"),
            marketGateway = FakeMarketGateway(bars = emptyList()),
            repository = repo,
            llmClientFactory = LlmClientFactory { _, _, m, _ -> scriptedClient to DeepSeekKoogLLMClient.buildDeepSeekModel(m) },
            clockProvider = { afterClose }
        )

        val detail = runner.executeSyncForTest(CreateAnalysisRunRequest(symbol = "600519", tradeDate = tradeDate))
        assertEquals(AnalysisRunStatus.COMPLETED, detail.run.status)
        assertEquals(ToolTraceStatus.REJECTED, detail.toolTraces[0].status)
        assertEquals(ToolTraceStatus.SUCCESS, detail.toolTraces[1].status)
        assertEquals(DecisionAction.INSUFFICIENT_DATA, detail.decision!!.action)
        assertFalse(detail.decision!!.isValidForSimulation)
    }

    @Test
    fun marketNotClosedYet_failsBeforeCallingLlm_andAsyncSubmitTransitionsToCompleted() = runBlocking {
        val repo = newTempRepo()
        val scriptedClient = ScriptedKoogLLMClient { turn, _, _ ->
            if (turn == 1) {
                assistantWithToolCalls(
                    calls = listOf(MessagePart.Tool.Call("c1", "get_market_snapshot", """{"symbol":"600519","tradeDate":"$tradeDate"}"""))
                )
            } else {
                assistantText(validDecisionJson(action = "WATCH", refPrice = 1481.78))
            }
        }

        // 1. 盘中未收盘（14:00）禁止正式日线决策，零 LLM 调用
        val intradayRunner = StockResearchAgentRunner(
            config = ServerConfig(deepSeekApiKey = "sk-mock"),
            marketGateway = FakeMarketGateway(bars = buildClosedBars()),
            repository = repo,
            llmClientFactory = LlmClientFactory { _, _, m, _ -> scriptedClient to DeepSeekKoogLLMClient.buildDeepSeekModel(m) },
            clockProvider = { intraday }
        )
        val blocked = intradayRunner.executeSyncForTest(CreateAnalysisRunRequest(symbol = "600519", tradeDate = tradeDate))
        assertEquals(AnalysisRunStatus.FAILED, blocked.run.status)
        assertEquals("MARKET_NOT_CLOSED", blocked.run.errorCode)
        assertEquals(0, scriptedClient.calls.get())

        // 2. 收盘后异步 submitAsync 立即返回 PENDING 并异步完成
        val afterCloseRunner = StockResearchAgentRunner(
            config = ServerConfig(deepSeekApiKey = "sk-mock"),
            marketGateway = FakeMarketGateway(bars = buildClosedBars()),
            repository = repo,
            llmClientFactory = LlmClientFactory { _, _, m, _ -> scriptedClient to DeepSeekKoogLLMClient.buildDeepSeekModel(m) },
            clockProvider = { afterClose }
        )
        val submitted = afterCloseRunner.submitAsync(CreateAnalysisRunRequest(symbol = "600519", tradeDate = tradeDate))
        assertTrue(submitted.run.status == AnalysisRunStatus.PENDING || submitted.run.status == AnalysisRunStatus.RUNNING)

        var polled = afterCloseRunner.getRunDetail(submitted.run.id)!!
        repeat(40) {
            if (polled.run.status == AnalysisRunStatus.COMPLETED || polled.run.status == AnalysisRunStatus.FAILED) return@repeat
            delay(50)
            polled = afterCloseRunner.getRunDetail(submitted.run.id)!!
        }
        assertEquals(AnalysisRunStatus.COMPLETED, polled.run.status)
        assertEquals(DecisionAction.WATCH, polled.decision!!.action)
    }

    @Test
    fun tolerantValidator_parsesRealWorldDeepSeekJsonVariants_withoutRelaxingPriceGuard() {
        val observed = com.atride.asm.server.domain.MarketSnapshotData(
            symbol = "002384",
            name = "东山精密",
            exchange = "SZSE",
            tradeDate = "2026-12-02",
            open = 85.0,
            high = 90.0,
            low = 84.5,
            close = 89.08,
            volume = 200_000L,
            turnoverYi = 18.0,
            dataAsOf = "2026-12-02 15:00:00+08:00",
            fetchedAt = "2026-12-03 14:46:00+08:00"
        )
        // 真实线上 DeepSeek 变体：timeHorizonTradingDays 为单整数 10，evidence 为对象数组，entryPlan.type="LIMIT"，suggestedMaxPositionRatio 位于 entryPlan 内
        val realVariantJson = """
            ```json
            {
              "symbol": "002384",
              "decisionDate": "2026-12-02",
              "action": "BUY",
              "summary": "放量突破MA20，轻仓试多（TECHNICAL_ONLY）。",
              "timeHorizonTradingDays": 10,
              "referencePrice": 89.08,
              "entryPlan": {
                "type": "LIMIT",
                "limitPrice": 89.5,
                "requestedShares": 100,
                "suggestedMaxPositionRatio": 0.18,
                "notes": "限价89.5买入1手"
              },
              "riskPlan": {
                "stopLossPrice": 80.0,
                "stopLossBasis": "跌破MA20止损"
              },
              "evidence": [
                {"type": "TREND", "detail": "MA5上穿MA10，MACD金叉"},
                {"type": "VOLUME", "detail": "放量突破"}
              ],
              "dataAssessment": {
                "missingSources": ["fundamentals", "announcements", "news"],
                "warnings": ["纯技术面分析"]
              },
              "confidenceLabel": "MEDIUM",
              "confidenceExplanation": "技术面信号一致，非统计概率"
            }
            ```
        """.trimIndent()

        val valid = com.atride.asm.server.domain.AgentDecisionValidator.validateAndBuild(
            rawOutput = realVariantJson,
            runId = "run_test_var",
            symbol = "002384",
            stockName = "东山精密",
            tradeDate = "2026-12-02",
            observedMarket = observed,
            observedIndicators = null,
            observedBenchmark = null,
            inputSnapshotId = "snap_var",
            toolTraceIds = listOf("t1"),
            dataSourcesUsed = listOf("market-snapshot-raw"),
            modelId = "deepseek-flash",
            promptVersion = "PROMPT_TEST",
            toolSchemaVersion = "TOOLS_V2",
            strategyVersion = "STRAT_TEST",
            triggerType = AnalysisTriggerType.DAILY_AUTO,
            rerunReason = null
        )
        assertEquals(DecisionValidationStatus.VALID, valid.validationStatus)
        assertEquals(DecisionAction.BUY, valid.action)
        assertEquals(89.08, valid.referencePrice, 0.01)
        assertEquals(com.atride.asm.server.domain.EntryPlanType.CONDITIONAL_LIMIT, valid.entryPlan.type)
        assertEquals(89.5, valid.entryPlan.limitPrice!!, 0.01)
        assertEquals(100, valid.entryPlan.requestedShares)
        assertEquals(0.18, valid.suggestedMaxPositionRatio, 0.001)
        assertEquals(5, valid.horizonMinDays)
        assertEquals(10, valid.horizonMaxDays)
        assertTrue(valid.supportingEvidence.any { it.contains("MA5上穿MA10") })

        // 严守价格防幻觉边界：若同变体伪造参考价（如 120.00），仍必须严格拦截！
        val fakePriceJson = realVariantJson.replace("89.08", "120.00")
        val blocked = com.atride.asm.server.domain.AgentDecisionValidator.validateAndBuild(
            rawOutput = fakePriceJson,
            runId = "run_test_var_bad",
            symbol = "002384",
            stockName = "东山精密",
            tradeDate = "2026-12-02",
            observedMarket = observed,
            observedIndicators = null,
            observedBenchmark = null,
            inputSnapshotId = "snap_var_bad",
            toolTraceIds = listOf("t1"),
            dataSourcesUsed = listOf("market-snapshot-raw"),
            modelId = "deepseek-flash",
            promptVersion = "PROMPT_TEST",
            toolSchemaVersion = "TOOLS_V2",
            strategyVersion = "STRAT_TEST",
            triggerType = AnalysisTriggerType.DAILY_AUTO,
            rerunReason = null
        )
        assertEquals(DecisionValidationStatus.INVALID_REFERENCE_PRICE, blocked.validationStatus)
    }

    // -------------------------------------------------------------------------
    // Test Doubles
    // -------------------------------------------------------------------------

    private fun assistantWithToolCalls(
        reasoning: String = "",
        calls: List<MessagePart.Tool.Call>
    ): Message.Assistant {
        val parts = mutableListOf<MessagePart.ResponsePart>()
        if (reasoning.isNotBlank()) parts += MessagePart.Reasoning(listOf(reasoning))
        parts += calls
        return Message.Assistant(
            parts = parts,
            metaInfo = ResponseMetaInfo(Clock.System.now(), totalTokensCount = 300, inputTokensCount = 200, outputTokensCount = 100),
            finishReason = "tool_calls"
        )
    }

    private fun assistantText(text: String): Message.Assistant = Message.Assistant(
        parts = listOf(MessagePart.Text(text)),
        metaInfo = ResponseMetaInfo(Clock.System.now(), totalTokensCount = 450, inputTokensCount = 250, outputTokensCount = 200),
        finishReason = "stop"
    )

    private class ScriptedKoogLLMClient(
        private val responder: (turn: Int, prompt: Prompt, tools: List<ToolDescriptor>) -> Message.Assistant
    ) : LLMClient() {
        val calls = AtomicInteger(0)

        override fun llmProvider(): LLMProvider = LLMProvider.DeepSeek

        override suspend fun execute(
            prompt: Prompt,
            model: LLModel,
            tools: List<ToolDescriptor>
        ): Message.Assistant = responder(calls.incrementAndGet(), prompt, tools)

        override suspend fun moderate(prompt: Prompt, model: LLModel): ModerationResult =
            ModerationResult(isHarmful = false, categories = emptyMap())

        override fun close() = Unit
    }

    private class FakeMarketGateway(
        private val bars: List<DailyBar>
    ) : MarketDataGateway {
        override suspend fun getStockQuote(symbol: String, secIdHint: String): StockQuoteDetail? {
            val last = bars.lastOrNull() ?: return null
            return StockQuoteDetail(
                symbol = symbol,
                name = "贵州茅台",
                secId = "1.$symbol",
                exchange = "SSE",
                currentPrice = last.close,
                openPrice = last.open,
                highPrice = last.high,
                lowPrice = last.low,
                preClose = bars.dropLast(1).lastOrNull()?.close,
                upperLimit = 1629.17,
                lowerLimit = 1332.95,
                tradingStatusCode = 5
            )
        }

        override suspend fun getDailyBars(symbol: String, limit: Int, fqt: Int, secIdHint: String): List<DailyBar> =
            bars.takeLast(limit)

        override suspend fun getBenchmarkBars(secId: String, limit: Int): List<DailyBar> =
            bars.takeLast(limit)
    }
}
