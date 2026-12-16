package com.atride.asm.server

import ai.koog.prompt.Prompt
import ai.koog.prompt.message.Message
import ai.koog.prompt.message.MessagePart
import ai.koog.prompt.message.RequestMetaInfo
import ai.koog.prompt.message.ResponseMetaInfo
import com.atride.asm.server.agent.DeepSeekKoogLLMClient
import com.atride.asm.server.agent.LlmProfileResolver
import com.atride.asm.server.agent.LlmRuntimeOverride
import com.atride.asm.server.config.ServerConfig
import com.atride.asm.server.domain.LlmKeyMasker
import com.atride.asm.server.domain.LlmPricingEstimator
import com.atride.asm.server.domain.LlmProviderDialect
import com.atride.asm.server.domain.LlmProviderProfileRecord
import com.atride.asm.server.domain.PromptProfileId
import com.atride.asm.server.storage.PaperTradingRepository
import com.atride.asm.server.storage.SqliteAgentRepository
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock

class LlmProviderDialectAndArenaTest {

    private fun sampleMultiTurnPrompt(): Prompt {
        val now = Clock.System.now()
        return Prompt(
            id = "dialect_prompt",
            messages = listOf(
                Message.System("你是专业投研助手", RequestMetaInfo(now)),
                Message.User("分析 600519", RequestMetaInfo(now)),
                Message.Assistant(
                    parts = listOf(
                        MessagePart.Reasoning(listOf("先检查收盘价")),
                        MessagePart.Tool.Call("call_1", "get_market_snapshot", """{"symbol":"600519"}""")
                    ),
                    metaInfo = ResponseMetaInfo(now)
                ),
                Message.User(
                    parts = listOf(MessagePart.Tool.Result("call_1", "get_market_snapshot", """{"close":1500.0}""")),
                    metaInfo = RequestMetaInfo(now)
                )
            )
        )
    }

    @Test
    fun dialects_buildProviderSpecificPayloadsAccurately() {
        val prompt = sampleMultiTurnPrompt()

        // 1. DashScope Qwen: enable_thinking=true + preserve reasoning_content + no temperature
        val qwenClient = DeepSeekKoogLLMClient(
            apiKey = "sk-qwen",
            baseUrl = LlmProviderDialect.DASHSCOPE_QWEN.defaultBaseUrl,
            enableThinking = true,
            reasoningEffort = "high",
            dialect = LlmProviderDialect.DASHSCOPE_QWEN
        )
        val qwenJson = qwenClient.buildRequestJson(prompt, DeepSeekKoogLLMClient.buildDeepSeekModel("qwen3-max"), emptyList())
        qwenClient.close()
        assertTrue(qwenJson["enable_thinking"]!!.jsonPrimitive.boolean)
        assertFalse(qwenJson.containsKey("thinking"))
        assertFalse(qwenJson.containsKey("temperature"))
        assertEquals(24_576, qwenJson["max_tokens"]!!.jsonPrimitive.int)
        assertEquals("先检查收盘价", qwenJson["messages"]!!.jsonArray[2].jsonObject["reasoning_content"]!!.jsonPrimitive.content)

        // 2. OpenAI Reasoning (GPT-5 / o3): max_completion_tokens, NO max_tokens, NO temperature, NO reasoning_content
        val oaiClient = DeepSeekKoogLLMClient(
            apiKey = "sk-openai",
            baseUrl = LlmProviderDialect.OPENAI_REASONING.defaultBaseUrl,
            enableThinking = true,
            reasoningEffort = "max",
            dialect = LlmProviderDialect.OPENAI_REASONING
        )
        val oaiJson = oaiClient.buildRequestJson(prompt, DeepSeekKoogLLMClient.buildDeepSeekModel("gpt-5"), emptyList())
        oaiClient.close()
        assertEquals("high", oaiJson["reasoning_effort"]!!.jsonPrimitive.content)
        assertEquals(32_768, oaiJson["max_completion_tokens"]!!.jsonPrimitive.int)
        assertFalse(oaiJson.containsKey("max_tokens"))
        assertFalse(oaiJson.containsKey("temperature"))
        assertFalse(oaiJson["messages"]!!.jsonArray[2].jsonObject.containsKey("reasoning_content"))

        // 3. OpenRouter: reasoning: { effort }
        val orClient = DeepSeekKoogLLMClient(
            apiKey = "sk-or",
            baseUrl = LlmProviderDialect.OPENROUTER.defaultBaseUrl,
            enableThinking = true,
            reasoningEffort = "high",
            dialect = LlmProviderDialect.OPENROUTER
        )
        val orJson = orClient.buildRequestJson(prompt, DeepSeekKoogLLMClient.buildDeepSeekModel("anthropic/claude-sonnet-4"), emptyList())
        orClient.close()
        assertEquals("high", orJson["reasoning"]!!.jsonObject["effort"]!!.jsonPrimitive.content)
        assertEquals(24_576, orJson["max_tokens"]!!.jsonPrimitive.int)

        // 4. Gemini OpenAI compat: reasoning_effort="none" when disabled, "high" when enabled
        val gemOn = DeepSeekKoogLLMClient(
            apiKey = "AIza-test",
            baseUrl = LlmProviderDialect.GEMINI_OPENAI_COMPAT.defaultBaseUrl,
            enableThinking = true,
            reasoningEffort = "high",
            dialect = LlmProviderDialect.GEMINI_OPENAI_COMPAT
        )
        val gemOnJson = gemOn.buildRequestJson(prompt, DeepSeekKoogLLMClient.buildDeepSeekModel("gemini-2.5-pro"), emptyList())
        gemOn.close()
        assertEquals("high", gemOnJson["reasoning_effort"]!!.jsonPrimitive.content)

        val gemOff = DeepSeekKoogLLMClient(
            apiKey = "AIza-test",
            baseUrl = LlmProviderDialect.GEMINI_OPENAI_COMPAT.defaultBaseUrl,
            enableThinking = false,
            dialect = LlmProviderDialect.GEMINI_OPENAI_COMPAT
        )
        val gemOffJson = gemOff.buildRequestJson(prompt, DeepSeekKoogLLMClient.buildDeepSeekModel("gemini-2.5-flash"), emptyList())
        gemOff.close()
        assertEquals("none", gemOffJson["reasoning_effort"]!!.jsonPrimitive.content)
        assertTrue(gemOffJson.containsKey("temperature"))

        // 5. Zhipu GLM & Kimi: thinking: { type: enabled }
        val glmClient = DeepSeekKoogLLMClient(
            apiKey = "glm-key",
            baseUrl = LlmProviderDialect.ZHIPU_GLM.defaultBaseUrl,
            enableThinking = true,
            dialect = LlmProviderDialect.ZHIPU_GLM
        )
        val glmJson = glmClient.buildRequestJson(prompt, DeepSeekKoogLLMClient.buildDeepSeekModel("glm-4.7"), emptyList())
        glmClient.close()
        assertEquals("enabled", glmJson["thinking"]!!.jsonObject["type"]!!.jsonPrimitive.content)
    }

    @Test
    fun pricingEstimator_handlesDualCurrencyAndUnknownModels() {
        val ds = LlmPricingEstimator.estimate("deepseek-flash", inputTokens = 1_000_000, outputTokens = 1_000_000)
        assertTrue(ds.isEstimated)
        assertEquals("CNY", ds.nativeCurrency)
        assertEquals(10.0, ds.cny, 0.001)
        assertTrue(ds.usd > 1.0 && ds.usd < 2.0)

        val claude = LlmPricingEstimator.estimate("anthropic/claude-sonnet-4", inputTokens = 1_000_000, outputTokens = 1_000_000)
        assertTrue(claude.isEstimated)
        assertEquals("USD", claude.nativeCurrency)
        assertEquals(18.0, claude.usd, 0.001)
        assertTrue(claude.cny > 120.0)

        val custom = LlmPricingEstimator.estimate("my-local-llama-finetune", inputTokens = 50_000, outputTokens = 10_000)
        assertFalse(custom.isEstimated)
        assertEquals(0.0, custom.cny, 0.0001)
        assertEquals(0.0, custom.usd, 0.0001)

        assertEquals("sk-a***9876", LlmKeyMasker.mask("sk-abcdef12349876"))
    }

    @Test
    fun portfolioBinding_resolvesPerPortfolioModel_andAutoFallbacksOnProfileDelete() {
        val dbDir = Files.createTempDirectory("l3_arena_profiles_test").toFile()
        val dbPath = dbDir.resolve("test_db").absolutePath
        val baseRepo = SqliteAgentRepository(dbPath)
        val paperRepo = PaperTradingRepository(baseRepo)
        val config = ServerConfig(deepSeekApiKey = "", dbPath = dbPath)
        val resolver = LlmProfileResolver(config, paperRepo)

        val deepseekProfile = LlmProviderProfileRecord(
            id = "prof_deepseek",
            name = "DeepSeek Flash",
            dialect = LlmProviderDialect.DEEPSEEK,
            baseUrl = "https://api.deepseek.com",
            apiKey = "sk-deepseek-key",
            modelId = "deepseek-flash",
            enableThinking = true,
            reasoningEffort = "high",
            isDefault = true
        )
        val qwenProfile = LlmProviderProfileRecord(
            id = "prof_qwen",
            name = "通义千问 Qwen3",
            dialect = LlmProviderDialect.DASHSCOPE_QWEN,
            baseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1",
            apiKey = "sk-qwen-key",
            modelId = "qwen3-max",
            enableThinking = true,
            reasoningEffort = "high",
            isDefault = false
        )
        val (saved, unbound) = paperRepo.replaceLlmProfiles(
            profiles = listOf(deepseekProfile, qwenProfile),
            activeProfileId = "prof_deepseek"
        )
        assertEquals(2, saved.size)
        assertTrue(unbound.isEmpty())

        val pfDefault = paperRepo.createPortfolio(
            name = "自主探索 · 默认",
            promptProfileId = PromptProfileId.AUTONOMOUS_FREE,
            llmProfileId = null
        )
        val pfQwen = paperRepo.createPortfolio(
            name = "自主探索 · Qwen3",
            promptProfileId = PromptProfileId.AUTONOMOUS_FREE,
            llmProfileId = "prof_qwen"
        )

        // 1. 各自解析到独立的厂商、模型和 Key
        val resDefault = resolver.resolveOverrideForPortfolio(pfDefault, LlmRuntimeOverride())
        assertEquals("deepseek-flash", resDefault.modelId)
        assertEquals(LlmProviderDialect.DEEPSEEK, resDefault.dialect)
        assertEquals("sk-deepseek-key", resDefault.apiKey)

        val resQwen = resolver.resolveOverrideForPortfolio(pfQwen, LlmRuntimeOverride(modelId = "deepseek-flash"))
        assertEquals("qwen3-max", resQwen.modelId)
        assertEquals(LlmProviderDialect.DASHSCOPE_QWEN, resQwen.dialect)
        assertEquals("sk-qwen-key", resQwen.apiKey)

        // 2. 方式 A：删除 prof_qwen 后，pfQwen 自动解绑回退到全局默认（DeepSeek）
        val fallbackPfIds = paperRepo.deleteLlmProfile("prof_qwen")
        assertEquals(listOf(pfQwen.id), fallbackPfIds)

        val reloadedPfQwen = paperRepo.getPortfolio(pfQwen.id)!!
        assertNull(reloadedPfQwen.llmProfileId)

        val resAfterDelete = resolver.resolveOverrideForPortfolio(reloadedPfQwen, LlmRuntimeOverride())
        assertEquals("deepseek-flash", resAfterDelete.modelId)
        assertEquals(LlmProviderDialect.DEEPSEEK, resAfterDelete.dialect)
    }
}
