package com.atride.asm.data.ai

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

@Serializable
data class DeepSeekMessage(
    val role: String,
    val content: String
)

@Serializable
data class DeepSeekResponseFormat(
    val type: String
)

/**
 * DeepSeek V4.1 系列思考模式控制参数（`{"type": "enabled" | "disabled"}`）。
 */
@Serializable
data class DeepSeekThinking(
    val type: String
)

@Serializable
data class OpenRouterReasoning(
    val effort: String
)

@Serializable
data class DeepSeekChatRequest(
    val model: String,
    val messages: List<DeepSeekMessage>,
    val temperature: Double? = null,
    @SerialName("max_tokens")
    val maxTokens: Int? = null,
    @SerialName("max_completion_tokens")
    val maxCompletionTokens: Int? = null,
    @SerialName("response_format")
    val responseFormat: DeepSeekResponseFormat? = null,
    val thinking: DeepSeekThinking? = null,
    @SerialName("enable_thinking")
    val enableThinking: Boolean? = null,
    val reasoning: OpenRouterReasoning? = null,
    @SerialName("reasoning_effort")
    val reasoningEffort: String? = null
)

object LlmDialectRequestBuilder {
    fun buildChatRequest(
        dialect: LlmProviderDialect,
        model: String,
        systemPrompt: String,
        userPrompt: String,
        temperature: Double,
        nonThinkingMaxTokens: Int,
        enableThinking: Boolean,
        reasoningEffort: String,
        requireJsonObject: Boolean
    ): DeepSeekChatRequest {
        val normalizedEffort = AiProviderConfig.normalizeReasoningEffort(reasoningEffort)
        val openAiEffort = if (normalizedEffort == "low") "low" else "high"
        val thinkingTokens = when (normalizedEffort) {
            "max" -> 32_768
            "high" -> 24_576
            else -> 12_288
        }
        val responseFmt = if (requireJsonObject) DeepSeekResponseFormat("json_object") else null
        val messages = listOf(
            DeepSeekMessage(role = "system", content = systemPrompt),
            DeepSeekMessage(role = "user", content = userPrompt)
        )
        return when (dialect) {
            LlmProviderDialect.DEEPSEEK -> DeepSeekChatRequest(
                model = model,
                messages = messages,
                temperature = if (enableThinking) null else temperature,
                maxTokens = if (enableThinking) thinkingTokens else nonThinkingMaxTokens,
                responseFormat = responseFmt,
                thinking = DeepSeekThinking(if (enableThinking) "enabled" else "disabled"),
                reasoningEffort = if (enableThinking) normalizedEffort else null
            )

            LlmProviderDialect.DASHSCOPE_QWEN -> DeepSeekChatRequest(
                model = model,
                messages = messages,
                temperature = if (enableThinking) null else temperature,
                maxTokens = if (enableThinking) thinkingTokens else nonThinkingMaxTokens,
                responseFormat = responseFmt,
                enableThinking = enableThinking
            )

            LlmProviderDialect.ZHIPU_GLM,
            LlmProviderDialect.KIMI -> DeepSeekChatRequest(
                model = model,
                messages = messages,
                temperature = if (enableThinking) null else temperature,
                maxTokens = if (enableThinking) thinkingTokens else nonThinkingMaxTokens,
                responseFormat = responseFmt,
                thinking = DeepSeekThinking(if (enableThinking) "enabled" else "disabled")
            )

            LlmProviderDialect.VOLCENGINE_ARK -> DeepSeekChatRequest(
                model = model,
                messages = messages,
                temperature = if (enableThinking) null else temperature,
                maxTokens = if (enableThinking) thinkingTokens else nonThinkingMaxTokens,
                responseFormat = responseFmt,
                thinking = DeepSeekThinking(if (enableThinking) "enabled" else "disabled"),
                reasoningEffort = if (enableThinking) openAiEffort else null
            )

            LlmProviderDialect.OPENAI_REASONING -> DeepSeekChatRequest(
                model = model,
                messages = messages,
                temperature = null,
                maxCompletionTokens = if (enableThinking) thinkingTokens else maxOf(nonThinkingMaxTokens, 2048),
                responseFormat = responseFmt,
                reasoningEffort = if (enableThinking) openAiEffort else "low"
            )

            LlmProviderDialect.OPENAI_STANDARD -> DeepSeekChatRequest(
                model = model,
                messages = messages,
                temperature = temperature,
                maxTokens = nonThinkingMaxTokens,
                responseFormat = responseFmt
            )

            LlmProviderDialect.GEMINI_OPENAI_COMPAT -> DeepSeekChatRequest(
                model = model,
                messages = messages,
                temperature = if (enableThinking) null else temperature,
                maxTokens = if (enableThinking) thinkingTokens else nonThinkingMaxTokens,
                responseFormat = responseFmt,
                reasoningEffort = if (enableThinking) openAiEffort else "none"
            )

            LlmProviderDialect.OPENROUTER -> DeepSeekChatRequest(
                model = model,
                messages = messages,
                temperature = if (enableThinking) null else temperature,
                maxTokens = if (enableThinking) thinkingTokens else nonThinkingMaxTokens,
                responseFormat = responseFmt,
                reasoning = if (enableThinking) OpenRouterReasoning(normalizedEffort) else null
            )

            LlmProviderDialect.CUSTOM_OPENAI -> DeepSeekChatRequest(
                model = model,
                messages = messages,
                temperature = if (enableThinking) null else temperature,
                maxTokens = if (enableThinking) thinkingTokens else nonThinkingMaxTokens,
                responseFormat = responseFmt,
                reasoningEffort = if (enableThinking) normalizedEffort else null
            )
        }
    }
}

@Serializable
data class DeepSeekChatResponse(
    val id: String? = null,
    val model: String? = null,
    val choices: List<DeepSeekChoice> = emptyList(),
    val error: DeepSeekApiError? = null
)

@Serializable
data class DeepSeekChoice(
    val index: Int = 0,
    val message: DeepSeekChoiceMessage? = null,
    @SerialName("finish_reason")
    val finishReason: String? = null
)

@Serializable
data class DeepSeekChoiceMessage(
    val role: String? = null,
    val content: String? = null,
    @SerialName("reasoning_content")
    val reasoningContent: String? = null
)

@Serializable
data class DeepSeekApiError(
    val message: String? = null,
    val type: String? = null,
    val code: String? = null
)

/**
 * 约束 DeepSeek 分析输出的 JSON 结构，UI 只能消费校验后的 AnalysisResponse。
 */
@Serializable
data class RawAnalysisJson(
    val content: String? = null,
    val structuredFacts: List<String>? = null,
    val uncertaintyNote: String? = null
)

/**
 * 约束 DeepSeek 规则解析输出的 JSON 结构，随后映射到受控枚举域 MonitorRule。
 */
@Serializable
data class RawRuleJson(
    val symbol: String? = null,
    val logic: String? = null,
    val cooldownMinutes: Int? = null,
    val conditions: List<RawRuleConditionJson>? = null
)

@Serializable
data class RawRuleConditionJson(
    val indicator: String? = null,
    val comparison: String? = null,
    val threshold: Double? = null
)

/**
 * 解析 OpenAI 兼容 `/models` 接口响应（兼容 `{ "data": [{"id": ...}] }`、Gemini `{ "models": [{"name": ...}] }` 及顶层数组）。
 * 自动去除 `models/` 前缀、去重，并在存在对话模型时优先滤除纯 embedding / audio / moderation / image 专用模型。
 */
fun parseOpenAiModelsList(rawJson: String): List<String> {
    val root = runCatching { DeepSeekParsers.json.parseToJsonElement(rawJson) }.getOrNull() ?: return emptyList()
    val items: JsonArray = when (root) {
        is JsonObject -> (root["data"] as? JsonArray) ?: (root["models"] as? JsonArray) ?: return emptyList()
        is JsonArray -> root
        else -> return emptyList()
    }
    val rawIds = items.mapNotNull { el ->
        when (el) {
            is JsonPrimitive -> el.content.trim().takeIf { it.isNotBlank() }
            is JsonObject -> {
                val id = (el["id"] as? JsonPrimitive)?.content?.trim()
                    ?: (el["name"] as? JsonPrimitive)?.content?.trim()
                id?.removePrefix("models/")?.takeIf { it.isNotBlank() }
            }
            else -> null
        }
    }.distinct()

    if (rawIds.isEmpty()) return emptyList()

    val nonChatHints = listOf(
        "embedding", "embed-", "rerank", "tts-", "whisper", "dall-e",
        "moderation", "bge-", "text-similarity", "davinci-002", "babbage-002",
        "realtime-preview", "transcribe", "speech", "imagen", "veo-"
    )
    val chatCandidates = rawIds.filter { id ->
        val lower = id.lowercase()
        nonChatHints.none { hint -> lower.contains(hint) }
    }
    val chosen = if (chatCandidates.isNotEmpty()) chatCandidates else rawIds
    return chosen.sortedWith(compareBy<String> { it.lowercase() })
}
