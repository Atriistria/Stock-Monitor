package com.atride.asm.data.ai

import com.atride.asm.data.local.db.AppMetaDao
import com.atride.asm.data.local.db.AppMetaEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LlmMultiProfileAndDialectTest {

    private class FakeAppMetaDao(initial: Map<String, String> = emptyMap()) : AppMetaDao {
        private val map = initial.toMutableMap()
        override suspend fun getValue(key: String): String? = map[key]
        override fun observeValue(key: String): Flow<String?> = flowOf(map[key])
        override suspend fun upsert(entity: AppMetaEntity) {
            map[entity.key] = entity.value
        }
    }

    @Test
    fun legacySingleDeepSeekConfig_migratesLosslesslyToMultiProfileStore() = runBlocking {
        val dao = FakeAppMetaDao(
            mapOf(
                "ai_deepseek_api_key" to "sk-legacy-deepseek",
                "ai_deepseek_base_url" to "https://api.deepseek.com",
                "ai_deepseek_model" to "deepseek-flash",
                "ai_deepseek_thinking" to "1",
                "ai_deepseek_reasoning_effort" to "high"
            )
        )
        val store = AiConfigStore(appMetaDao = dao)
        val cfg = store.currentConfig()

        assertEquals("sk-legacy-deepseek", cfg.apiKey)
        assertEquals("deepseek-flash", cfg.model)
        assertEquals(LlmProviderDialect.DEEPSEEK, cfg.dialect)
        assertTrue(cfg.enableThinking)
        assertEquals("high", cfg.reasoningEffort)
        assertEquals(1, cfg.profiles.size)
        assertEquals(AiProviderConfig.DEFAULT_PROFILE_ID, cfg.profiles.first().id)

        // 添加第二个方案（通义千问）但不改变全局默认
        val qwen = LlmProviderProfile(
            id = "prof_qwen",
            name = "通义千问",
            dialect = LlmProviderDialect.DASHSCOPE_QWEN,
            baseUrl = LlmProviderDialect.DASHSCOPE_QWEN.defaultBaseUrl,
            apiKey = "sk-qwen-key",
            model = "qwen3-max",
            enableThinking = true
        )
        val afterAdd = store.upsertProfile(qwen, makeDefault = false)
        assertEquals(2, afterAdd.profiles.size)
        assertEquals(AiProviderConfig.DEFAULT_PROFILE_ID, afterAdd.activeProfileId)

        // 切换全局默认至通义千问，再删除之 -> 自动回退到 DeepSeek
        val afterSwitch = store.setActiveProfile("prof_qwen")
        assertEquals("prof_qwen", afterSwitch.activeProfileId)
        assertEquals("qwen3-max", afterSwitch.model)
        assertEquals(LlmProviderDialect.DASHSCOPE_QWEN, afterSwitch.dialect)

        val afterDelete = store.deleteProfile("prof_qwen")
        assertEquals(1, afterDelete.profiles.size)
        assertEquals(AiProviderConfig.DEFAULT_PROFILE_ID, afterDelete.activeProfileId)
        assertEquals("deepseek-flash", afterDelete.model)
    }

    @Test
    fun dialectRequestBuilder_mapsProviderSpecificFields() {
        val qwenReq = LlmDialectRequestBuilder.buildChatRequest(
            dialect = LlmProviderDialect.DASHSCOPE_QWEN,
            model = "qwen3-max",
            systemPrompt = "sys",
            userPrompt = "usr",
            temperature = 0.2,
            nonThinkingMaxTokens = 1024,
            enableThinking = true,
            reasoningEffort = "high",
            requireJsonObject = true
        )
        assertEquals(true, qwenReq.enableThinking)
        assertNull(qwenReq.thinking)
        assertNull(qwenReq.temperature)
        assertEquals(24_576, qwenReq.maxTokens)

        val oaiReasonReq = LlmDialectRequestBuilder.buildChatRequest(
            dialect = LlmProviderDialect.OPENAI_REASONING,
            model = "gpt-5",
            systemPrompt = "sys",
            userPrompt = "usr",
            temperature = 0.2,
            nonThinkingMaxTokens = 1024,
            enableThinking = true,
            reasoningEffort = "max",
            requireJsonObject = true
        )
        assertNull(oaiReasonReq.maxTokens)
        assertEquals(32_768, oaiReasonReq.maxCompletionTokens)
        assertEquals("high", oaiReasonReq.reasoningEffort)
        assertNull(oaiReasonReq.temperature)

        val orReq = LlmDialectRequestBuilder.buildChatRequest(
            dialect = LlmProviderDialect.OPENROUTER,
            model = "anthropic/claude-sonnet-4",
            systemPrompt = "sys",
            userPrompt = "usr",
            temperature = 0.2,
            nonThinkingMaxTokens = 1024,
            enableThinking = true,
            reasoningEffort = "high",
            requireJsonObject = false
        )
        assertEquals("high", orReq.reasoning?.effort)
        assertNull(orReq.responseFormat)

        val gemOff = LlmDialectRequestBuilder.buildChatRequest(
            dialect = LlmProviderDialect.GEMINI_OPENAI_COMPAT,
            model = "gemini-4-hydrogen",
            systemPrompt = "sys",
            userPrompt = "usr",
            temperature = 0.2,
            nonThinkingMaxTokens = 1024,
            enableThinking = false,
            reasoningEffort = "high",
            requireJsonObject = true
        )
        assertEquals("none", gemOff.reasoningEffort)
        assertFalse(gemOff.temperature == null)
    }

    @Test
    fun parseOpenAiModelsList_parsesStandardAndGeminiAndFiltersNonChatModels() {
        val standardPayload = """
            {
              "object": "list",
              "data": [
                {"id": "kimi-k3.1-pro"},
                {"id": "kimi-k3.1-pro-highspeed"},
                {"id": "text-embedding-3-large"},
                {"id": "whisper-1"},
                {"id": "kimi-k3.1-pro"}
              ]
            }
        """.trimIndent()
        val parsed = parseOpenAiModelsList(standardPayload)
        assertEquals(listOf("kimi-k3.1-pro", "kimi-k3.1-pro-highspeed"), parsed)

        val geminiPayload = """
            {
              "models": [
                {"name": "models/gemini-4-neon"},
                {"name": "models/gemini-4-hydrogen"},
                {"name": "models/text-embedding-004"}
              ]
            }
        """.trimIndent()
        val parsedGemini = parseOpenAiModelsList(geminiPayload)
        assertEquals(listOf("gemini-4-hydrogen", "gemini-4-neon"), parsedGemini)
    }
}
