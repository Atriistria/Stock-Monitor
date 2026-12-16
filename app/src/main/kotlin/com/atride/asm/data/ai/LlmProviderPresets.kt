package com.atride.asm.data.ai

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

/**
 * 与后端 `agent-server` 严格对齐的多厂商 OpenAI 兼容协议方言枚举。
 */
@Serializable
enum class LlmProviderDialect(
    val displayName: String,
    val shortLabel: String,
    val defaultBaseUrl: String,
    val supportsThinking: Boolean = true,
    val supportsEffortLevels: Boolean = true
) {
    DEEPSEEK(
        displayName = "DeepSeek",
        shortLabel = "DeepSeek",
        defaultBaseUrl = "https://api.deepseek.com",
        supportsThinking = true,
        supportsEffortLevels = true
    ),
    DASHSCOPE_QWEN(
        displayName = "通义千问 (百炼)",
        shortLabel = "通义千问",
        defaultBaseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1",
        supportsThinking = true,
        supportsEffortLevels = false
    ),
    ZHIPU_GLM(
        displayName = "智谱 GLM",
        shortLabel = "智谱",
        defaultBaseUrl = "https://open.bigmodel.cn/api/paas/v4",
        supportsThinking = true,
        supportsEffortLevels = false
    ),
    KIMI(
        displayName = "Kimi (月之暗面)",
        shortLabel = "Kimi",
        defaultBaseUrl = "https://api.moonshot.cn/v1",
        supportsThinking = true,
        supportsEffortLevels = false
    ),
    VOLCENGINE_ARK(
        displayName = "豆包 (火山方舟)",
        shortLabel = "豆包",
        defaultBaseUrl = "https://ark.cn-beijing.volces.com/api/v3",
        supportsThinking = true,
        supportsEffortLevels = true
    ),
    OPENAI_REASONING(
        displayName = "OpenAI 推理系",
        shortLabel = "OpenAI",
        defaultBaseUrl = "https://api.openai.com/v1",
        supportsThinking = true,
        supportsEffortLevels = true
    ),
    OPENAI_STANDARD(
        displayName = "OpenAI 标准",
        shortLabel = "OpenAI标准",
        defaultBaseUrl = "https://api.openai.com/v1",
        supportsThinking = false,
        supportsEffortLevels = false
    ),
    GEMINI_OPENAI_COMPAT(
        displayName = "Gemini (兼容端点)",
        shortLabel = "Gemini",
        defaultBaseUrl = "https://generativelanguage.googleapis.com/v1beta/openai",
        supportsThinking = true,
        supportsEffortLevels = true
    ),
    OPENROUTER(
        displayName = "OpenRouter 聚合",
        shortLabel = "OpenRouter",
        defaultBaseUrl = "https://openrouter.ai/api/v1",
        supportsThinking = true,
        supportsEffortLevels = true
    ),
    CUSTOM_OPENAI(
        displayName = "自定义 OpenAI 兼容",
        shortLabel = "自定义",
        defaultBaseUrl = "https://api.openai.com/v1",
        supportsThinking = true,
        supportsEffortLevels = true
    );

    companion object {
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

@Immutable
@Serializable
data class LlmProviderProfile(
    val id: String,
    val name: String,
    val dialect: LlmProviderDialect = LlmProviderDialect.DEEPSEEK,
    val baseUrl: String = LlmProviderDialect.DEEPSEEK.defaultBaseUrl,
    val apiKey: String = "",
    val model: String = "deepseek-flash",
    val enableThinking: Boolean = true,
    val reasoningEffort: String = "high",
    val isDefault: Boolean = false
) {
    val isConfigured: Boolean
        get() = apiKey.isNotBlank()

    val normalizedBaseUrl: String
        get() = baseUrl.trim().trimEnd('/').ifBlank { dialect.defaultBaseUrl }

    val normalizedModel: String
        get() = model.trim().ifBlank { LlmProviderPresets.presetFor(dialect).defaultModel }

    val normalizedReasoningEffort: String
        get() = AiProviderConfig.normalizeReasoningEffort(reasoningEffort)

    val displayModelTag: String
        get() = if (enableThinking && dialect.supportsThinking) {
            if (dialect.supportsEffortLevels) "$normalizedModel · $normalizedReasoningEffort" else "$normalizedModel · 思考"
        } else {
            normalizedModel
        }

    val maskedApiKey: String
        get() {
            val k = apiKey.trim()
            if (k.isBlank()) return ""
            return if (k.length <= 8) "****" else "${k.take(4)}***${k.takeLast(4)}"
        }
}

@Immutable
data class LlmProviderPreset(
    val dialect: LlmProviderDialect,
    val defaultProfileName: String,
    val defaultBaseUrl: String,
    val defaultModel: String,
    val recommendedModels: List<String>,
    val defaultEnableThinking: Boolean = true,
    val defaultReasoningEffort: String = "high",
    val apiKeyPlaceholder: String = "sk-xxxxxxxxxxxxxxxx"
)

object LlmProviderPresets {
    val ALL: List<LlmProviderPreset> = listOf(
        LlmProviderPreset(
            dialect = LlmProviderDialect.DEEPSEEK,
            defaultProfileName = "DeepSeek",
            defaultBaseUrl = "https://api.deepseek.com",
            defaultModel = "deepseek-flash",
            recommendedModels = listOf("deepseek-flash", "deepseek-v4-pro"),
            defaultEnableThinking = true,
            defaultReasoningEffort = "high"
        ),
        LlmProviderPreset(
            dialect = LlmProviderDialect.DASHSCOPE_QWEN,
            defaultProfileName = "通义千问",
            defaultBaseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1",
            defaultModel = "qwen4-max",
            recommendedModels = listOf("qwen4-max", "qwen3.7-max", "qwen3.6-plus", "qwen3.6-flash"),
            defaultEnableThinking = true,
            defaultReasoningEffort = "high"
        ),
        LlmProviderPreset(
            dialect = LlmProviderDialect.ZHIPU_GLM,
            defaultProfileName = "智谱 GLM",
            defaultBaseUrl = "https://open.bigmodel.cn/api/paas/v4",
            defaultModel = "glm-5.3",
            recommendedModels = listOf("glm-5.3", "glm-5.2", "glm-4.7-flash"),
            defaultEnableThinking = true,
            defaultReasoningEffort = "high",
            apiKeyPlaceholder = "id.secret"
        ),
        LlmProviderPreset(
            dialect = LlmProviderDialect.KIMI,
            defaultProfileName = "Kimi",
            defaultBaseUrl = "https://api.moonshot.cn/v1",
            defaultModel = "kimi-k3.1-pro",
            recommendedModels = listOf("kimi-k3.1-pro", "kimi-k3.1-pro-highspeed", "kimi-k3"),
            defaultEnableThinking = true,
            defaultReasoningEffort = "high"
        ),
        LlmProviderPreset(
            dialect = LlmProviderDialect.VOLCENGINE_ARK,
            defaultProfileName = "豆包 (方舟)",
            defaultBaseUrl = "https://ark.cn-beijing.volces.com/api/v3",
            defaultModel = "doubao-seed-2-0-lite-260428",
            recommendedModels = listOf("doubao-seed-2-0-lite-260428", "doubao-seed-1-6-thinking"),
            defaultEnableThinking = true,
            defaultReasoningEffort = "high"
        ),
        LlmProviderPreset(
            dialect = LlmProviderDialect.OPENAI_REASONING,
            defaultProfileName = "OpenAI",
            defaultBaseUrl = "https://api.openai.com/v1",
            defaultModel = "gpt-6.3-astra",
            recommendedModels = listOf("gpt-6.3-astra", "gpt-6.2-sol", "gpt-6.1-terra", "gpt-6-luna"),
            defaultEnableThinking = true,
            defaultReasoningEffort = "high"
        ),
        LlmProviderPreset(
            dialect = LlmProviderDialect.GEMINI_OPENAI_COMPAT,
            defaultProfileName = "Gemini",
            defaultBaseUrl = "https://generativelanguage.googleapis.com/v1beta/openai",
            defaultModel = "gemini-4-neon",
            recommendedModels = listOf("gemini-4-neon", "gemini-4-hydrogen", "gemini-4-argon", "gemini-3.8-flash"),
            defaultEnableThinking = true,
            defaultReasoningEffort = "high",
            apiKeyPlaceholder = "AIzaSy..."
        ),
        LlmProviderPreset(
            dialect = LlmProviderDialect.OPENROUTER,
            defaultProfileName = "OpenRouter",
            defaultBaseUrl = "https://openrouter.ai/api/v1",
            defaultModel = "anthropic/claude-opus-5-5",
            recommendedModels = listOf(
                "anthropic/claude-opus-5-5",
                "anthropic/claude-sonnet-5-5",
                "openai/gpt-6.3-astra",
                "google/gemini-4-neon",
                "openrouter/auto"
            ),
            defaultEnableThinking = true,
            defaultReasoningEffort = "high",
            apiKeyPlaceholder = "sk-or-v1-..."
        ),
        LlmProviderPreset(
            dialect = LlmProviderDialect.CUSTOM_OPENAI,
            defaultProfileName = "自定义模型",
            defaultBaseUrl = "",
            defaultModel = "",
            recommendedModels = emptyList(),
            defaultEnableThinking = false,
            defaultReasoningEffort = "high",
            apiKeyPlaceholder = "API Key"
        )
    )

    fun presetFor(dialect: LlmProviderDialect): LlmProviderPreset =
        ALL.firstOrNull { it.dialect == dialect }
            ?: if (dialect == LlmProviderDialect.OPENAI_STANDARD) {
                ALL.first { it.dialect == LlmProviderDialect.OPENAI_REASONING }
            } else {
                ALL.first()
            }
}
