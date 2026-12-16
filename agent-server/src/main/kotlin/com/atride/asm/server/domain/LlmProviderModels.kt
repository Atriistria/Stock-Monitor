package com.atride.asm.server.domain

import kotlinx.serialization.Serializable
import kotlin.math.round

/**
 * 多厂商 OpenAI 兼容协议方言枚举：
 * 按实际 API 请求字段差异划分（而非为每个模型硬编码独立客户端）。
 */
@Serializable
enum class LlmProviderDialect(
    val displayName: String,
    val defaultBaseUrl: String,
    val supportsThinking: Boolean = true,
    val supportsEffortLevels: Boolean = true,
    val preserveReasoningContent: Boolean = false
) {
    DEEPSEEK(
        displayName = "DeepSeek",
        defaultBaseUrl = "https://api.deepseek.com",
        supportsThinking = true,
        supportsEffortLevels = true,
        preserveReasoningContent = true
    ),
    DASHSCOPE_QWEN(
        displayName = "通义千问 (百炼)",
        defaultBaseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1",
        supportsThinking = true,
        supportsEffortLevels = false,
        preserveReasoningContent = true
    ),
    ZHIPU_GLM(
        displayName = "智谱 GLM",
        defaultBaseUrl = "https://open.bigmodel.cn/api/paas/v4",
        supportsThinking = true,
        supportsEffortLevels = false,
        preserveReasoningContent = true
    ),
    KIMI(
        displayName = "Kimi (月之暗面)",
        defaultBaseUrl = "https://api.moonshot.cn/v1",
        supportsThinking = true,
        supportsEffortLevels = false,
        preserveReasoningContent = true
    ),
    VOLCENGINE_ARK(
        displayName = "豆包 (火山方舟)",
        defaultBaseUrl = "https://ark.cn-beijing.volces.com/api/v3",
        supportsThinking = true,
        supportsEffortLevels = true,
        preserveReasoningContent = true
    ),
    OPENAI_REASONING(
        displayName = "OpenAI 推理系",
        defaultBaseUrl = "https://api.openai.com/v1",
        supportsThinking = true,
        supportsEffortLevels = true,
        preserveReasoningContent = false
    ),
    OPENAI_STANDARD(
        displayName = "OpenAI 标准",
        defaultBaseUrl = "https://api.openai.com/v1",
        supportsThinking = false,
        supportsEffortLevels = false,
        preserveReasoningContent = false
    ),
    GEMINI_OPENAI_COMPAT(
        displayName = "Gemini (兼容端点)",
        defaultBaseUrl = "https://generativelanguage.googleapis.com/v1beta/openai",
        supportsThinking = true,
        supportsEffortLevels = true,
        preserveReasoningContent = false
    ),
    OPENROUTER(
        displayName = "OpenRouter 聚合",
        defaultBaseUrl = "https://openrouter.ai/api/v1",
        supportsThinking = true,
        supportsEffortLevels = true,
        preserveReasoningContent = true
    ),
    CUSTOM_OPENAI(
        displayName = "自定义 OpenAI 兼容",
        defaultBaseUrl = "https://api.openai.com/v1",
        supportsThinking = true,
        supportsEffortLevels = true,
        preserveReasoningContent = true
    );

    companion object {
        fun fromWireName(raw: String?): LlmProviderDialect? {
            val key = raw?.trim()?.uppercase()?.takeIf { it.isNotBlank() } ?: return null
            return entries.firstOrNull { it.name == key }
        }

        fun infer(baseUrl: String?, modelId: String?): LlmProviderDialect {
            val url = baseUrl.orEmpty().trim().lowercase()
            val model = modelId.orEmpty().trim().lowercase()
            return when {
                url.contains("deepseek.com") || model.startsWith("deepseek") -> DEEPSEEK
                url.contains("dashscope.aliyuncs.com") || model.startsWith("qwen") || model.startsWith("qwq") -> DASHSCOPE_QWEN
                url.contains("bigmodel.cn") || model.startsWith("glm") -> ZHIPU_GLM
                url.contains("moonshot.cn") || url.contains("moonshot.ai") || model.startsWith("kimi") || model.startsWith("moonshot") -> KIMI
                url.contains("volces.com") || model.startsWith("doubao") -> VOLCENGINE_ARK
                url.contains("generativelanguage.googleapis.com") || model.startsWith("gemini") -> GEMINI_OPENAI_COMPAT
                url.contains("openrouter.ai") -> OPENROUTER
                url.contains("openai.com") -> {
                    if (model.startsWith("o1") || model.startsWith("o3") || model.startsWith("o4") ||
                        model.startsWith("gpt-5") || model.startsWith("gpt-6")
                    ) {
                        OPENAI_REASONING
                    } else {
                        OPENAI_STANDARD
                    }
                }
                else -> CUSTOM_OPENAI
            }
        }
    }
}

/**
 * 服务端 H2 持久化的完整 LLM 模型方案（包含本机同步的 API Key，仅供本地执行引擎使用，不直接明文对外返回）。
 */
@Serializable
data class LlmProviderProfileRecord(
    val id: String,
    val name: String,
    val dialect: LlmProviderDialect = LlmProviderDialect.DEEPSEEK,
    val baseUrl: String = "https://api.deepseek.com",
    val apiKey: String = "",
    val modelId: String = "deepseek-flash",
    val enableThinking: Boolean = true,
    val reasoningEffort: String = "high",
    val isDefault: Boolean = false,
    val updatedAt: String = ""
) {
    val normalizedBaseUrl: String
        get() = baseUrl.trim().trimEnd('/').ifBlank { dialect.defaultBaseUrl }

    val normalizedModelId: String
        get() = modelId.trim().ifBlank { "deepseek-flash" }

    val displayModelTag: String
        get() = if (enableThinking && dialect.supportsThinking) {
            if (dialect.supportsEffortLevels) "$normalizedModelId · $reasoningEffort" else "$normalizedModelId · 思考"
        } else {
            normalizedModelId
        }

    fun toSummary(): LlmProviderProfileSummary = LlmProviderProfileSummary(
        id = id,
        name = name,
        dialect = dialect,
        baseUrl = normalizedBaseUrl,
        hasApiKey = apiKey.isNotBlank(),
        apiKeyMasked = LlmKeyMasker.mask(apiKey),
        modelId = normalizedModelId,
        enableThinking = enableThinking,
        reasoningEffort = reasoningEffort,
        isDefault = isDefault,
        displayModelTag = displayModelTag,
        updatedAt = updatedAt
    )
}

/**
 * 脱敏模型方案摘要（供 GET /api/v1/llm-profiles 与看板接口返回）。
 */
@Serializable
data class LlmProviderProfileSummary(
    val id: String,
    val name: String,
    val dialect: LlmProviderDialect = LlmProviderDialect.DEEPSEEK,
    val baseUrl: String = "",
    val hasApiKey: Boolean = false,
    val apiKeyMasked: String = "",
    val modelId: String = "",
    val enableThinking: Boolean = true,
    val reasoningEffort: String = "high",
    val isDefault: Boolean = false,
    val displayModelTag: String = "",
    val updatedAt: String = ""
)

@Serializable
data class SyncLlmProfilesRequest(
    val profiles: List<LlmProviderProfileRecord> = emptyList(),
    val activeProfileId: String? = null
)

@Serializable
data class SyncLlmProfilesResponse(
    val profiles: List<LlmProviderProfileSummary> = emptyList(),
    val unboundPortfolioIds: List<String> = emptyList()
)

@Serializable
data class DeleteLlmProfileResponse(
    val deletedProfileId: String,
    val fallbackPortfolioIds: List<String> = emptyList()
)

@Serializable
data class TestLlmProfileRequest(
    val profileId: String? = null,
    val dialect: LlmProviderDialect = LlmProviderDialect.DEEPSEEK,
    val baseUrl: String = "",
    val apiKey: String = "",
    val modelId: String = ""
)

@Serializable
data class TestLlmProfileResponse(
    val ok: Boolean,
    val message: String,
    val latencyMs: Long = 0L,
    val resolvedModelId: String = ""
)

object LlmKeyMasker {
    fun mask(rawKey: String): String {
        val k = rawKey.trim()
        if (k.isBlank()) return ""
        return when {
            k.length <= 8 -> "****"
            else -> "${k.take(4)}***${k.takeLast(4)}"
        }
    }
}

/**
 * 多模型参考单价估算器（按厂商原币种 CNY / USD 维护，双币种换算预留国际化切换；未知自定义模型返回 0.0 不强行估价）。
 */
object LlmPricingEstimator {
    private const val USD_TO_CNY_RATE = 7.25

    data class DualCurrencyCost(
        val cny: Double,
        val usd: Double,
        val nativeCurrency: String, // "CNY" | "USD" | "UNKNOWN"
        val isEstimated: Boolean
    )

    private data class ModelPriceRule(
        val match: (String) -> Boolean,
        val inputPerMillion: Double,
        val outputPerMillion: Double,
        val currency: String // "CNY" | "USD"
    )

    private val rules: List<ModelPriceRule> = listOf(
        // DeepSeek V4.1 (CNY / 1M tokens)
        ModelPriceRule({ it.contains("deepseek") && it.contains("pro") }, 9.0, 27.0, "CNY"),
        ModelPriceRule({ it.contains("deepseek") }, 2.0, 8.0, "CNY"),
        // Aliyun Qwen (CNY / 1M tokens)
        ModelPriceRule({ it.contains("qwen4-max") || it.contains("qwen3.7-max") || it.contains("qwen3-max") || it.contains("qwen-max") }, 2.4, 9.6, "CNY"),
        ModelPriceRule({ it.contains("qwen") || it.contains("qwq") }, 0.8, 2.0, "CNY"),
        // Zhipu GLM (CNY / 1M tokens)
        ModelPriceRule({ it.contains("glm-5") || it.contains("glm-4.7") || it.contains("glm-4.5") }, 4.0, 16.0, "CNY"),
        ModelPriceRule({ it.contains("glm") }, 1.0, 2.0, "CNY"),
        // Moonshot Kimi (CNY / 1M tokens)
        ModelPriceRule({ it.contains("kimi") || it.contains("moonshot") }, 4.0, 16.0, "CNY"),
        // ByteDance Doubao (CNY / 1M tokens)
        ModelPriceRule({ it.contains("doubao") }, 0.8, 2.0, "CNY"),
        // OpenAI (USD / 1M tokens)
        ModelPriceRule({ it.contains("gpt-6") || it.contains("gpt-5") }, 1.25, 10.0, "USD"),
        ModelPriceRule({ it.contains("gpt-4.1") || it.contains("gpt-4o") }, 2.0, 8.0, "USD"),
        ModelPriceRule({ it.contains("o3") || it.contains("o4-mini") }, 1.1, 4.4, "USD"),
        // Anthropic Claude via OpenRouter / Compat (USD / 1M tokens)
        ModelPriceRule({ it.contains("claude") && (it.contains("opus") || it.contains("fable") || it.contains("mythos")) }, 15.0, 75.0, "USD"),
        ModelPriceRule({ it.contains("claude") && it.contains("sonnet") }, 3.0, 15.0, "USD"),
        ModelPriceRule({ it.contains("claude") && it.contains("haiku") }, 0.8, 4.0, "USD"),
        // Google Gemini (USD / 1M tokens)
        ModelPriceRule({ it.contains("gemini") && (it.contains("pro") || it.contains("neon") || it.contains("argon")) }, 1.25, 10.0, "USD"),
        ModelPriceRule({ it.contains("gemini") && (it.contains("flash") || it.contains("hydrogen")) }, 0.15, 0.60, "USD")
    )

    fun estimate(modelId: String, inputTokens: Int, outputTokens: Int): DualCurrencyCost {
        if (inputTokens <= 0 && outputTokens <= 0) {
            return DualCurrencyCost(0.0, 0.0, "UNKNOWN", false)
        }
        val key = modelId.trim().lowercase()
        val rule = rules.firstOrNull { it.match(key) }
            ?: return DualCurrencyCost(0.0, 0.0, "UNKNOWN", false)
        val raw = (inputTokens / 1_000_000.0) * rule.inputPerMillion +
            (outputTokens / 1_000_000.0) * rule.outputPerMillion
        val cny = if (rule.currency == "CNY") raw else raw * USD_TO_CNY_RATE
        val usd = if (rule.currency == "USD") raw else raw / USD_TO_CNY_RATE
        return DualCurrencyCost(
            cny = round4(cny),
            usd = round4(usd),
            nativeCurrency = rule.currency,
            isEstimated = true
        )
    }

    private fun round4(v: Double): Double = round(v * 10_000.0) / 10_000.0
}
