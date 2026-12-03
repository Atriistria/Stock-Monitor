package com.atride.asm.data.ai

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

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
data class DeepSeekChatRequest(
    val model: String,
    val messages: List<DeepSeekMessage>,
    val temperature: Double? = null,
    @SerialName("max_tokens")
    val maxTokens: Int? = null,
    @SerialName("response_format")
    val responseFormat: DeepSeekResponseFormat? = null,
    val thinking: DeepSeekThinking? = null,
    @SerialName("reasoning_effort")
    val reasoningEffort: String? = null
)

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
