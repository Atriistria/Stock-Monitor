package com.atride.asm.server.agent

import ai.koog.agents.core.tools.ToolDescriptor
import ai.koog.prompt.Prompt
import ai.koog.prompt.dsl.ModerationResult
import ai.koog.prompt.executor.clients.LLMClient
import ai.koog.prompt.executor.clients.openai.base.OpenAICompatibleToolDescriptorSchemaGenerator
import ai.koog.prompt.llm.LLMCapability
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.llm.LLMProvider
import ai.koog.prompt.message.Message
import ai.koog.prompt.message.MessagePart
import ai.koog.prompt.message.ResponseMetaInfo
import com.atride.asm.server.domain.LlmProviderDialect
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.content.TextContent
import io.ktor.http.isSuccess
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.concurrent.TimeUnit
import kotlin.time.Clock

/**
 * 面向多厂商 OpenAI 兼容协议的 Koog 1.4.0 [LLMClient] 实现（通过 [LlmProviderDialect] 适配各家方言）：
 * 1. DeepSeek / 通义千问百炼 / 智谱 GLM / Kimi / 豆包火山方舟 / OpenAI (标准与推理系) / Gemini 兼容端点 / OpenRouter / 自定义；
 * 2. 按方言精准生成思考参数（`thinking` / `enable_thinking` / `reasoning` / `reasoning_effort`）与 token 字段（`max_tokens` vs `max_completion_tokens`）；
 * 3. 在多轮 Tool Calling + Thinking 模式下，按需将上一轮 `MessagePart.Reasoning` 回传为 assistant 消息的 `reasoning_content` 字段，避免 API 返回 HTTP 400。
 */
@OptIn(ExperimentalSerializationApi::class)
class DeepSeekKoogLLMClient(
    private val apiKey: String,
    private val baseUrl: String = "https://api.deepseek.com",
    private val enableThinking: Boolean = true,
    private val reasoningEffort: String = DEFAULT_REASONING_EFFORT,
    private val dialect: LlmProviderDialect? = null,
    private val httpClient: HttpClient = createDefaultClient()
) : LLMClient() {

    private val schemaGenerator = OpenAICompatibleToolDescriptorSchemaGenerator()

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
        encodeDefaults = false
    }

    private fun resolveDialect(modelId: String): LlmProviderDialect =
        dialect ?: LlmProviderDialect.infer(baseUrl, modelId)

    override fun llmProvider(): LLMProvider = LLMProvider.DeepSeek

    override suspend fun execute(
        prompt: Prompt,
        model: LLModel,
        tools: List<ToolDescriptor>
    ): Message.Assistant {
        val activeDialect = resolveDialect(model.id)
        require(apiKey.isNotBlank()) { "未配置 ${activeDialect.displayName} API Key（请在服务端环境变量或客户端 AI 设置中配置）" }

        val requestJson = buildRequestJson(prompt = prompt, model = model, tools = tools)
        val endpoint = "${baseUrl.trimEnd('/')}/chat/completions"
        val response = httpClient.post(endpoint) {
            header(HttpHeaders.Authorization, "Bearer ${apiKey.trim()}")
            if (activeDialect == LlmProviderDialect.OPENROUTER) {
                header("HTTP-Referer", "https://github.com/Atriistria/Stock-Monitor")
                header("X-Title", "StockMonitor")
            }
            setBody(TextContent(json.encodeToString(requestJson), ContentType.Application.Json))
        }

        val rawBody = response.bodyAsText()
        if (!response.status.isSuccess()) {
            val apiError = runCatching {
                json.decodeFromString<DeepSeekApiResponse>(rawBody).error?.message
            }.getOrNull()
            val detail = when (response.status.value) {
                401 -> "${activeDialect.displayName} API Key 无效或未授权 (HTTP 401)"
                402 -> "${activeDialect.displayName} 账户余额不足 (HTTP 402)"
                429 -> "${activeDialect.displayName} 请求频率受限 (HTTP 429)"
                else -> apiError?.let { "HTTP ${response.status.value}: $it" } ?: "HTTP ${response.status.value}: $rawBody"
            }
            throw IllegalStateException(detail)
        }

        val parsed = json.decodeFromString<DeepSeekApiResponse>(rawBody)
        return parseAssistantMessage(parsed, model)
    }

    internal fun parseAssistantMessage(
        parsed: DeepSeekApiResponse,
        model: LLModel
    ): Message.Assistant {
        val choice = parsed.choices.firstOrNull()
            ?: throw IllegalStateException("DeepSeek 返回空 choices")
        val msg = choice.message
            ?: throw IllegalStateException("DeepSeek 返回空 message")

        val parts = mutableListOf<MessagePart.ResponsePart>()
        msg.reasoningContent?.takeIf { it.isNotEmpty() }?.let { reasoning ->
            parts += MessagePart.Reasoning(content = listOf(reasoning))
        }

        val toolCalls = msg.toolCalls.orEmpty().mapIndexedNotNull { idx, tc ->
            val fnName = tc.function?.name?.takeIf { it.isNotBlank() } ?: return@mapIndexedNotNull null
            val callId = tc.id?.takeIf { it.isNotBlank() } ?: "call_$idx"
            val fnArgs = tc.function.arguments ?: "{}"
            MessagePart.Tool.Call(id = callId, tool = fnName, args = fnArgs)
        }

        if (toolCalls.isNotEmpty()) {
            // 关键兼容修复：DeepSeek 发起 tool_calls 时可能附带一段过渡说明文本（content），
            // 若将 Text 与 Tool.Call 同时放入 parts，Koog 1.4.0 默认 singleRunStrategy 会误判为最终回复直接 __finish__。
            // 因此当存在 tool_calls 时仅输出 Reasoning + Tool.Call，确保 Koog 完整执行所有工具调用。
            parts += toolCalls
        } else {
            msg.content?.takeIf { it.isNotEmpty() }?.let { content ->
                parts += MessagePart.Text(text = content)
            }
        }

        if (parts.isEmpty()) {
            parts += MessagePart.Text("")
        }

        val meta = ResponseMetaInfo(
            timestamp = Clock.System.now(),
            totalTokensCount = parsed.usage?.totalTokens,
            inputTokensCount = parsed.usage?.promptTokens,
            outputTokensCount = parsed.usage?.completionTokens,
            modelId = parsed.model ?: model.id
        )

        return Message.Assistant(
            parts = parts,
            metaInfo = meta,
            finishReason = choice.finishReason
        )
    }

    override suspend fun moderate(prompt: Prompt, model: LLModel): ModerationResult {
        return ModerationResult(isHarmful = false, categories = emptyMap())
    }

    override fun close() {
        httpClient.close()
    }

    internal fun buildRequestJson(
        prompt: Prompt,
        model: LLModel,
        tools: List<ToolDescriptor>
    ): JsonObject = buildJsonObject {
        val activeDialect = resolveDialect(model.id)
        val normalizedEffort = normalizeReasoningEffort(reasoningEffort)
        val openAiEffort = if (normalizedEffort == "low") "low" else "high"
        val defaultTemp = prompt.params.temperature ?: 0.15

        put("model", model.id)
        put("messages", encodeMessages(prompt.messages, activeDialect))
        if (tools.isNotEmpty()) {
            put("tools", encodeTools(tools))
            put("tool_choice", "auto")
        }

        when (activeDialect) {
            LlmProviderDialect.DEEPSEEK -> {
                put("thinking", buildJsonObject {
                    put("type", if (enableThinking) "enabled" else "disabled")
                })
                if (enableThinking) {
                    put("reasoning_effort", normalizedEffort)
                    put("max_tokens", thinkingMaxTokens(normalizedEffort))
                } else {
                    put("temperature", defaultTemp)
                    put("max_tokens", 4096)
                }
            }

            LlmProviderDialect.DASHSCOPE_QWEN -> {
                put("enable_thinking", enableThinking)
                if (enableThinking) {
                    put("max_tokens", thinkingMaxTokens(normalizedEffort))
                } else {
                    put("temperature", defaultTemp)
                    put("max_tokens", 4096)
                }
            }

            LlmProviderDialect.ZHIPU_GLM,
            LlmProviderDialect.KIMI -> {
                put("thinking", buildJsonObject {
                    put("type", if (enableThinking) "enabled" else "disabled")
                })
                if (enableThinking) {
                    put("max_tokens", thinkingMaxTokens(normalizedEffort))
                } else {
                    put("temperature", defaultTemp)
                    put("max_tokens", 4096)
                }
            }

            LlmProviderDialect.VOLCENGINE_ARK -> {
                put("thinking", buildJsonObject {
                    put("type", if (enableThinking) "enabled" else "disabled")
                })
                if (enableThinking) {
                    put("reasoning_effort", openAiEffort)
                    put("max_tokens", thinkingMaxTokens(normalizedEffort))
                } else {
                    put("temperature", defaultTemp)
                    put("max_tokens", 4096)
                }
            }

            LlmProviderDialect.OPENAI_REASONING -> {
                if (enableThinking) {
                    put("reasoning_effort", openAiEffort)
                    put("max_completion_tokens", thinkingMaxTokens(normalizedEffort))
                } else {
                    put("reasoning_effort", "low")
                    put("max_completion_tokens", 8192)
                }
            }

            LlmProviderDialect.OPENAI_STANDARD -> {
                put("temperature", defaultTemp)
                put("max_tokens", 4096)
            }

            LlmProviderDialect.GEMINI_OPENAI_COMPAT -> {
                if (enableThinking) {
                    put("reasoning_effort", openAiEffort)
                    put("max_tokens", thinkingMaxTokens(normalizedEffort))
                } else {
                    put("reasoning_effort", "none")
                    put("temperature", defaultTemp)
                    put("max_tokens", 4096)
                }
            }

            LlmProviderDialect.OPENROUTER -> {
                if (enableThinking) {
                    put("reasoning", buildJsonObject {
                        put("effort", normalizedEffort)
                    })
                    put("max_tokens", thinkingMaxTokens(normalizedEffort))
                } else {
                    put("temperature", defaultTemp)
                    put("max_tokens", 4096)
                }
            }

            LlmProviderDialect.CUSTOM_OPENAI -> {
                if (enableThinking) {
                    put("reasoning_effort", normalizedEffort)
                    put("max_tokens", thinkingMaxTokens(normalizedEffort))
                } else {
                    put("temperature", defaultTemp)
                    put("max_tokens", 4096)
                }
            }
        }
    }

    private fun encodeMessages(messages: List<Message>, activeDialect: LlmProviderDialect): JsonArray = buildJsonArray {
        for (message in messages) {
            when (message) {
                is Message.System -> {
                    add(buildJsonObject {
                        put("role", "system")
                        put("content", message.textContent())
                    })
                }
                is Message.User -> {
                    val toolResults = message.parts.filterIsInstance<MessagePart.Tool.Result>()
                    val textParts = message.parts.filterIsInstance<MessagePart.Text>()
                    if (toolResults.isNotEmpty()) {
                        for (tr in toolResults) {
                            add(buildJsonObject {
                                put("role", "tool")
                                put("tool_call_id", tr.id ?: "")
                                put("content", tr.output)
                            })
                        }
                    }
                    val combinedText = textParts.joinToString("\n") { it.text }.trim()
                    if (combinedText.isNotEmpty() || toolResults.isEmpty()) {
                        add(buildJsonObject {
                            put("role", "user")
                            put("content", combinedText)
                        })
                    }
                }
                is Message.Assistant -> {
                    val reasoningText = message.parts
                        .filterIsInstance<MessagePart.Reasoning>()
                        .flatMap { it.content }
                        .joinToString("\n")
                    val textContent = message.parts
                        .filterIsInstance<MessagePart.Text>()
                        .joinToString("\n") { it.text }
                    val toolCalls = message.parts.filterIsInstance<MessagePart.Tool.Call>()

                    add(buildJsonObject {
                        put("role", "assistant")
                        put("content", textContent)
                        // DeepSeek / 国产思考模型在含 tool_calls 的多轮对话中需回传 reasoning_content
                        val mustPreserveEmpty = activeDialect == LlmProviderDialect.DEEPSEEK && enableThinking && toolCalls.isNotEmpty()
                        if ((activeDialect.preserveReasoningContent && reasoningText.isNotEmpty()) || mustPreserveEmpty) {
                            put("reasoning_content", reasoningText)
                        }
                        if (toolCalls.isNotEmpty()) {
                            put("tool_calls", buildJsonArray {
                                for (tc in toolCalls) {
                                    add(buildJsonObject {
                                        put("id", tc.id ?: "")
                                        put("type", "function")
                                        put("function", buildJsonObject {
                                            put("name", tc.tool)
                                            put("arguments", tc.args.ifBlank { "{}" })
                                        })
                                    })
                                }
                            })
                        }
                    })
                }
            }
        }
    }

    private fun encodeTools(tools: List<ToolDescriptor>): JsonArray = buildJsonArray {
        for (descriptor in tools) {
            val schema = schemaGenerator.generate(descriptor)
            add(buildJsonObject {
                put("type", "function")
                put("function", buildJsonObject {
                    put("name", descriptor.name)
                    put("description", descriptor.description)
                    put("parameters", normalizeParametersSchema(schema))
                })
            })
        }
    }

    private fun normalizeParametersSchema(rawSchema: JsonObject): JsonObject {
        // OpenAICompatibleToolDescriptorSchemaGenerator 返回的标准 JSON Schema 对象，确保包含 type=object
        return if (rawSchema.containsKey("type")) {
            rawSchema
        } else {
            buildJsonObject {
                put("type", "object")
                rawSchema.forEach { (k, v) -> put(k, v) }
                if (!rawSchema.containsKey("properties")) {
                    put("properties", buildJsonObject {})
                }
            }
        }
    }

    @Serializable
    internal data class DeepSeekApiResponse(
        val id: String? = null,
        val model: String? = null,
        val choices: List<DeepSeekChoice> = emptyList(),
        val usage: DeepSeekUsage? = null,
        val error: DeepSeekError? = null
    )

    @Serializable
    internal data class DeepSeekChoice(
        val index: Int = 0,
        val message: DeepSeekAssistantMsg? = null,
        @SerialName("finish_reason")
        val finishReason: String? = null
    )

    @Serializable
    internal data class DeepSeekAssistantMsg(
        val role: String? = null,
        val content: String? = null,
        @SerialName("reasoning_content")
        val reasoningContent: String? = null,
        @SerialName("tool_calls")
        val toolCalls: List<DeepSeekToolCall>? = null
    )

    @Serializable
    internal data class DeepSeekToolCall(
        val id: String? = null,
        val type: String? = null,
        val function: DeepSeekFunctionCall? = null
    )

    @Serializable
    internal data class DeepSeekFunctionCall(
        val name: String? = null,
        val arguments: String? = null
    )

    @Serializable
    internal data class DeepSeekUsage(
        @SerialName("prompt_tokens")
        val promptTokens: Int? = null,
        @SerialName("completion_tokens")
        val completionTokens: Int? = null,
        @SerialName("total_tokens")
        val totalTokens: Int? = null
    )

    @Serializable
    internal data class DeepSeekError(
        val message: String? = null,
        val type: String? = null,
        val code: String? = null
    )

    companion object {
        const val DEFAULT_REASONING_EFFORT: String = "high"

        fun normalizeReasoningEffort(raw: String?): String = when (raw?.trim()?.lowercase()) {
            "minimal", "low" -> "low"
            "medium", "high", "xhigh" -> "high"
            "max", "ultra" -> "max"
            else -> DEFAULT_REASONING_EFFORT
        }

        fun thinkingMaxTokens(effort: String): Int = when (normalizeReasoningEffort(effort)) {
            "low" -> 12_288
            "max" -> 32_768
            else -> 24_576
        }

        fun defaultFactory(): LlmClientFactory = object : LlmClientFactory {
            override fun create(
                apiKey: String,
                baseUrl: String,
                modelId: String,
                enableThinking: Boolean
            ): Pair<LLMClient, LLModel> = create(
                apiKey = apiKey,
                baseUrl = baseUrl,
                modelId = modelId,
                enableThinking = enableThinking,
                reasoningEffort = DEFAULT_REASONING_EFFORT,
                dialect = null
            )

            override fun create(
                apiKey: String,
                baseUrl: String,
                modelId: String,
                enableThinking: Boolean,
                reasoningEffort: String,
                dialect: LlmProviderDialect?
            ): Pair<LLMClient, LLModel> = DeepSeekKoogLLMClient(
                apiKey = apiKey,
                baseUrl = baseUrl,
                enableThinking = enableThinking,
                reasoningEffort = normalizeReasoningEffort(reasoningEffort),
                dialect = dialect
            ) to buildDeepSeekModel(modelId)
        }

        fun buildDeepSeekModel(modelId: String): LLModel = LLModel(
            provider = LLMProvider.DeepSeek,
            id = modelId.trim().ifBlank { "deepseek-flash" },
            capabilities = listOf(
                LLMCapability.Completion,
                LLMCapability.Tools,
                LLMCapability.Temperature
            ),
            contextLength = 1_000_000L,
            maxOutputTokens = 32_768L
        )

        fun createDefaultClient(): HttpClient = HttpClient(OkHttp) {
            engine {
                config {
                    connectTimeout(15, TimeUnit.SECONDS)
                    readTimeout(180, TimeUnit.SECONDS)
                    writeTimeout(30, TimeUnit.SECONDS)
                    retryOnConnectionFailure(true)
                }
            }
            install(HttpTimeout) {
                connectTimeoutMillis = 15_000
                requestTimeoutMillis = 180_000
                socketTimeoutMillis = 180_000
            }
        }
    }
}
