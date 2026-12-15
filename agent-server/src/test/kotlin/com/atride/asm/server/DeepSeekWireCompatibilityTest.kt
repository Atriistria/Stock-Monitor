package com.atride.asm.server

import ai.koog.prompt.Prompt
import ai.koog.prompt.message.Message
import ai.koog.prompt.message.MessagePart
import ai.koog.prompt.message.RequestMetaInfo
import ai.koog.prompt.message.ResponseMetaInfo
import com.atride.asm.server.agent.DeepSeekKoogLLMClient
import com.atride.asm.server.agent.StockResearchToolFactory
import com.atride.asm.server.agent.ToolExecutionContext
import com.atride.asm.server.domain.DailyBar
import com.atride.asm.server.market.MarketDataGateway
import com.atride.asm.server.market.StockQuoteDetail
import com.atride.asm.server.storage.SqliteAgentRepository
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.time.Clock

class DeepSeekWireCompatibilityTest {

    @Test
    fun thinkingModeMultiTurnToolCalling_preservesReasoningContentAndEncodesAll10ReadOnlyTools() {
        val tempDb = File.createTempFile("wire_test_", ".db").apply { deleteOnExit() }
        val repo = SqliteAgentRepository(tempDb.absolutePath)
        val ctx = ToolExecutionContext(
            runId = "run_wire",
            targetSymbol = "600519",
            targetStockName = "贵州茅台",
            secIdHint = "1.600519",
            targetTradeDate = "2026-12-02",
            maxToolCalls = 10,
            toolTimeoutMs = 15_000L,
            repository = repo
        )
        val dummyGateway = object : MarketDataGateway {
            override suspend fun getStockQuote(symbol: String, secIdHint: String): StockQuoteDetail? = null
            override suspend fun getDailyBars(symbol: String, limit: Int, fqt: Int, secIdHint: String): List<DailyBar> = emptyList()
            override suspend fun getBenchmarkBars(secId: String, limit: Int): List<DailyBar> = emptyList()
        }
        val registry = StockResearchToolFactory.createToolRegistry(ctx, dummyGateway, repo)
        val descriptors = registry.tools.map { it.descriptor }
        assertEquals(10, descriptors.size)

        val now = Clock.System.now()
        val prompt = Prompt(
            id = "p1",
            messages = listOf(
                Message.System("system prompt", RequestMetaInfo(now)),
                Message.User("研究 600519", RequestMetaInfo(now)),
                Message.Assistant(
                    parts = listOf(
                        MessagePart.Reasoning(listOf("先检查未复权收盘价")),
                        MessagePart.Tool.Call("call_1", "get_market_snapshot", """{"symbol":"600519","tradeDate":"2026-12-02"}""")
                    ),
                    metaInfo = ResponseMetaInfo(now)
                ),
                Message.User(
                    parts = listOf(
                        MessagePart.Tool.Result("call_1", "get_market_snapshot", """{"close":1481.78}""")
                    ),
                    metaInfo = RequestMetaInfo(now)
                )
            )
        )

        val thinkingClient = DeepSeekKoogLLMClient(apiKey = "sk-test")
        val payloadThinking = thinkingClient.buildRequestJson(
            prompt = prompt,
            model = DeepSeekKoogLLMClient.buildDeepSeekModel("deepseek-flash"),
            tools = descriptors
        )
        thinkingClient.close()

        assertEquals("deepseek-flash", payloadThinking["model"]!!.jsonPrimitive.content)
        assertEquals("enabled", payloadThinking["thinking"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals("high", payloadThinking["reasoning_effort"]!!.jsonPrimitive.content)
        assertEquals(24_576, payloadThinking["max_tokens"]!!.jsonPrimitive.content.toInt())
        assertFalse(payloadThinking.containsKey("temperature"))

        val lowThinkingClient = DeepSeekKoogLLMClient(apiKey = "sk-test", enableThinking = true, reasoningEffort = "low")
        val payloadLow = lowThinkingClient.buildRequestJson(
            prompt = prompt,
            model = DeepSeekKoogLLMClient.buildDeepSeekModel("deepseek-flash"),
            tools = descriptors
        )
        lowThinkingClient.close()
        assertEquals("low", payloadLow["reasoning_effort"]!!.jsonPrimitive.content)
        assertEquals(12_288, payloadLow["max_tokens"]!!.jsonPrimitive.content.toInt())

        val maxThinkingClient = DeepSeekKoogLLMClient(apiKey = "sk-test", enableThinking = true, reasoningEffort = "max")
        val payloadMax = maxThinkingClient.buildRequestJson(
            prompt = prompt,
            model = DeepSeekKoogLLMClient.buildDeepSeekModel("deepseek-v4-pro"),
            tools = descriptors
        )
        maxThinkingClient.close()
        assertEquals("max", payloadMax["reasoning_effort"]!!.jsonPrimitive.content)
        assertEquals(32_768, payloadMax["max_tokens"]!!.jsonPrimitive.content.toInt())

        val toolsArr = payloadThinking["tools"]!!.jsonArray
        assertEquals(10, toolsArr.size)
        val toolNames = toolsArr.map { it.jsonObject["function"]!!.jsonObject["name"]!!.jsonPrimitive.content }
        assertTrue(toolNames.containsAll(StockResearchToolFactory.REGISTERED_TOOL_NAMES))

        val msgs = payloadThinking["messages"]!!.jsonArray
        val assistantMsg = msgs[2].jsonObject
        assertEquals("assistant", assistantMsg["role"]!!.jsonPrimitive.content)
        // 关键验证：DeepSeek thinking + tool_calls 多轮必须回传 reasoning_content
        assertEquals("先检查未复权收盘价", assistantMsg["reasoning_content"]!!.jsonPrimitive.content)
        assertNotNull(assistantMsg["tool_calls"])

        val toolResultMsg = msgs[3].jsonObject
        assertEquals("tool", toolResultMsg["role"]!!.jsonPrimitive.content)
        assertEquals("call_1", toolResultMsg["tool_call_id"]!!.jsonPrimitive.content)

        // 非思考模式验证 deepseek-flash
        val fastClient = DeepSeekKoogLLMClient(apiKey = "sk-test", enableThinking = false)
        val payloadFast = fastClient.buildRequestJson(
            prompt = prompt,
            model = DeepSeekKoogLLMClient.buildDeepSeekModel("deepseek-flash"),
            tools = descriptors
        )
        fastClient.close()
        assertEquals("deepseek-flash", payloadFast["model"]!!.jsonPrimitive.content)
        assertEquals("disabled", payloadFast["thinking"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        assertTrue(payloadFast.containsKey("temperature"))
    }

    @Test
    fun parseAssistantMessage_dropsPrefaceTextWhenToolCallsPresentSoKoogDoesNotPrematurelyFinish() {
        val client = DeepSeekKoogLLMClient(apiKey = "sk-test", enableThinking = false)
        val rawResp = DeepSeekKoogLLMClient.DeepSeekApiResponse(
            model = "deepseek-flash",
            choices = listOf(
                DeepSeekKoogLLMClient.DeepSeekChoice(
                    finishReason = "tool_calls",
                    message = DeepSeekKoogLLMClient.DeepSeekAssistantMsg(
                        role = "assistant",
                        content = "我先重试一次获取行情快照。",
                        reasoningContent = "检查瞬时故障",
                        toolCalls = listOf(
                            DeepSeekKoogLLMClient.DeepSeekToolCall(
                                id = "call_retry_1",
                                type = "function",
                                function = DeepSeekKoogLLMClient.DeepSeekFunctionCall(
                                    name = "get_market_snapshot",
                                    arguments = """{"symbol":"601825","tradeDate":"2026-12-02"}"""
                                )
                            )
                        )
                    )
                )
            )
        )

        val assistant = client.parseAssistantMessage(rawResp, DeepSeekKoogLLMClient.buildDeepSeekModel("deepseek-flash"))
        client.close()

        assertTrue(assistant.parts.none { it is MessagePart.Text })
        assertEquals(1, assistant.parts.filterIsInstance<MessagePart.Reasoning>().size)
        assertEquals(1, assistant.parts.filterIsInstance<MessagePart.Tool.Call>().size)
    }
}
