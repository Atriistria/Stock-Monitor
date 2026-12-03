package com.atride.asm.data.ai

import com.atride.asm.core.model.RuleComparison
import com.atride.asm.core.model.RuleIndicator
import com.atride.asm.core.model.RuleLogic
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeepSeekParserTest {

    @Test
    fun parseAnalysisResponse_parsesCleanJson() {
        val raw = """
            {
              "content": "1. 今日温和放量，站稳 MA5 上方。\n2. 换手率保持在健康区间。",
              "structuredFacts": [
                "最新价 1580.00 (+2.35%)",
                "量比 1.85，换手率 1.20%",
                "最新价 1580.00 (+2.35%)",
                "   "
              ],
              "uncertaintyNote": "暂未接入公告全文，注意午后缩量回落风险，不构成投资建议。"
            }
        """.trimIndent()

        val result = DeepSeekParsers.parseAnalysisResponse(raw, "行情基准 14:30:00 · 模型 deepseek-flash")

        assertEquals("1. 今日温和放量，站稳 MA5 上方。\n2. 换手率保持在健康区间。", result.content)
        assertEquals(2, result.structuredFacts.size)
        assertEquals("最新价 1580.00 (+2.35%)", result.structuredFacts[0])
        assertEquals("行情基准 14:30:00 · 模型 deepseek-flash", result.evidenceSourceTime)
        assertEquals("暂未接入公告全文，注意午后缩量回落风险，不构成投资建议。", result.uncertaintyNote)
    }

    @Test
    fun parseAnalysisResponse_stripsThinkTagsAndMarkdownFence() {
        val raw = """
            <think>先检查量比与均线关系</think>
            ```json
            {
              "content": "量价同步放大，处于近20日区间上沿。",
              "structuredFacts": ["量比 2.10"]
            }
            ```
        """.trimIndent()

        val result = DeepSeekParsers.parseAnalysisResponse(raw, "模型 deepseek-v4-pro·思考")

        assertEquals("量价同步放大，处于近20日区间上沿。", result.content)
        assertEquals(listOf("量比 2.10"), result.structuredFacts)
        assertNotNull(result.uncertaintyNote)
        assertTrue(result.uncertaintyNote!!.contains("不构成"))
    }

    @Test
    fun parseAnalysisResponse_degradesGracefullyOnPlainText() {
        val raw = "当前盘面呈震荡走势，量能较昨日持平。"
        val result = DeepSeekParsers.parseAnalysisResponse(raw, "基准 15:00:00")

        assertEquals("当前盘面呈震荡走势，量能较昨日持平。", result.content)
        assertTrue(result.structuredFacts.isEmpty())
        assertTrue(result.uncertaintyNote!!.contains("降级展示"))
    }

    @Test
    fun parseMonitorRule_parsesMultiConditionAndSupportsSymbols() {
        val raw = """
            ```json
            {
              "symbol": "600519",
              "logic": "OR",
              "cooldownMinutes": 45,
              "conditions": [
                {"indicator": "VOLUME_RATIO", "comparison": ">=", "threshold": 2.0},
                {"indicator": "CHANGE_RATE", "comparison": "LESS", "threshold": -3.5}
              ]
            }
            ```
        """.trimIndent()

        val rule = DeepSeekParsers.parseMonitorRule(raw, fallbackSymbol = "")

        assertEquals("600519", rule.symbol)
        assertEquals(RuleLogic.OR, rule.logic)
        assertEquals(45, rule.cooldownMinutes)
        assertEquals(2, rule.conditions.size)
        assertEquals(RuleIndicator.VOLUME_RATIO, rule.conditions[0].indicator)
        assertEquals(RuleComparison.GREATER_OR_EQUAL, rule.conditions[0].comparison)
        assertEquals(2.0, rule.conditions[0].threshold, 0.0001)
        assertEquals(RuleIndicator.CHANGE_RATE, rule.conditions[1].indicator)
        assertEquals(RuleComparison.LESS, rule.conditions[1].comparison)
        assertEquals(-3.5, rule.conditions[1].threshold, 0.0001)
    }

    @Test
    fun parseMonitorRule_rejectsHallucinatedIndicatorsAndClampsCooldown() {
        val raw = """
            {
              "symbol": "000001",
              "logic": "AND",
              "cooldownMinutes": 999,
              "conditions": [
                {"indicator": "MACD_GOLDEN_CROSS", "comparison": "GREATER", "threshold": 1.0},
                {"indicator": "TURNOVER_RATE", "comparison": "INVALID_OP", "threshold": 5.0},
                {"indicator": "AMPLITUDE", "comparison": ">=", "threshold": 6.0}
              ]
            }
        """.trimIndent()

        val rule = DeepSeekParsers.parseMonitorRule(raw, fallbackSymbol = "300750")

        assertEquals("300750", rule.symbol)
        assertEquals(RuleLogic.AND, rule.logic)
        assertEquals(240, rule.cooldownMinutes)
        assertEquals(1, rule.conditions.size)
        assertEquals(RuleIndicator.AMPLITUDE, rule.conditions[0].indicator)
        assertEquals(RuleComparison.GREATER_OR_EQUAL, rule.conditions[0].comparison)
        assertEquals(6.0, rule.conditions[0].threshold, 0.0001)
    }

    @Test
    fun chatRequestSerialization_encodesThinkingAndOmitsNullTemperature() {
        val payload = DeepSeekChatRequest(
            model = "deepseek-flash",
            messages = listOf(DeepSeekMessage("user", "ping")),
            temperature = null,
            maxTokens = 8192,
            responseFormat = DeepSeekResponseFormat("json_object"),
            thinking = DeepSeekThinking("enabled"),
            reasoningEffort = "low"
        )

        val encoded = DeepSeekParsers.json.encodeToString(payload)

        assertTrue(encoded.contains("\"model\":\"deepseek-flash\""))
        assertTrue(encoded.contains("\"response_format\":{\"type\":\"json_object\"}"))
        assertTrue(encoded.contains("\"thinking\":{\"type\":\"enabled\"}"))
        assertTrue(encoded.contains("\"reasoning_effort\":\"low\""))
        assertTrue(encoded.contains("\"max_tokens\":8192"))
        assertFalse(encoded.contains("temperature"))
    }
}
