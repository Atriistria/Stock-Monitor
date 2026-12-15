package com.atride.asm.data.ai

import androidx.compose.runtime.Immutable
import com.atride.asm.data.local.db.AppMetaDao
import com.atride.asm.data.local.db.AppMetaEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@Immutable
data class AiProviderConfig(
    val apiKey: String = "",
    val baseUrl: String = DEFAULT_BASE_URL,
    val model: String = DEFAULT_MODEL,
    val enableThinking: Boolean = DEFAULT_ENABLE_THINKING,
    val reasoningEffort: String = DEFAULT_REASONING_EFFORT,
    val agentServerBaseUrl: String = DEFAULT_AGENT_SERVER_URL,
    val isFromLocalProperties: Boolean = false
) {
    val isConfigured: Boolean
        get() = apiKey.isNotBlank()

    val normalizedBaseUrl: String
        get() = baseUrl.trim().trimEnd('/').ifBlank { DEFAULT_BASE_URL }

    val normalizedModel: String
        get() = model.trim().ifBlank { DEFAULT_MODEL }

    val normalizedReasoningEffort: String
        get() = normalizeReasoningEffort(reasoningEffort)

    val reasoningEffortHeaderValue: String
        get() = if (enableThinking) normalizedReasoningEffort else "none"

    val normalizedAgentServerUrl: String
        get() = agentServerBaseUrl.trim().trimEnd('/').ifBlank { DEFAULT_AGENT_SERVER_URL }

    val isDeepSeekEndpoint: Boolean
        get() = normalizedBaseUrl.contains("deepseek.com", ignoreCase = true) ||
            normalizedModel.startsWith("deepseek", ignoreCase = true)

    companion object {
        const val DEFAULT_BASE_URL = "https://api.deepseek.com"
        const val DEFAULT_MODEL = "deepseek-flash"
        const val DEFAULT_ENABLE_THINKING = true
        const val DEFAULT_REASONING_EFFORT = "high"
        const val DEFAULT_AGENT_SERVER_URL = "http://127.0.0.1:8080"
        val PRESET_MODELS = listOf("deepseek-flash", "deepseek-v4-pro")
        val REASONING_EFFORT_OPTIONS = listOf("low", "high", "max")

        fun normalizeReasoningEffort(raw: String?): String = when (raw?.trim()?.lowercase()) {
            "minimal", "low" -> "low"
            "medium", "high", "xhigh" -> "high"
            "max", "ultra" -> "max"
            else -> DEFAULT_REASONING_EFFORT
        }
    }
}

/**
 * 持久化 DeepSeek / OpenAI 兼容模型及 Agent Server 地址配置（保存在 Room app_meta 表中）。
 */
class AiConfigStore(
    private val appMetaDao: AppMetaDao,
    private val buildConfigDefaultKey: String = ""
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val loadMutex = Mutex()
    @Volatile
    private var loaded = false

    private val _config = MutableStateFlow(
        AiProviderConfig(
            apiKey = buildConfigDefaultKey.trim(),
            isFromLocalProperties = buildConfigDefaultKey.isNotBlank()
        )
    )
    val config: Flow<AiProviderConfig> = _config.asStateFlow()

    init {
        scope.launch { ensureLoaded() }
    }

    suspend fun currentConfig(): AiProviderConfig = withContext(Dispatchers.IO) {
        ensureLoaded()
        _config.value
    }

    suspend fun saveConfig(
        apiKey: String,
        baseUrl: String,
        model: String,
        enableThinking: Boolean,
        reasoningEffort: String = AiProviderConfig.DEFAULT_REASONING_EFFORT,
        agentServerBaseUrl: String = _config.value.agentServerBaseUrl
    ) = withContext(Dispatchers.IO) {
        val trimmedKey = apiKey.trim()
        val normalizedUrl = baseUrl.trim().trimEnd('/').ifBlank { AiProviderConfig.DEFAULT_BASE_URL }
        val normalizedModel = model.trim().ifBlank { AiProviderConfig.DEFAULT_MODEL }
        val normalizedEffort = AiProviderConfig.normalizeReasoningEffort(reasoningEffort)
        val normalizedServerUrl = agentServerBaseUrl.trim().trimEnd('/')
            .ifBlank { AiProviderConfig.DEFAULT_AGENT_SERVER_URL }

        appMetaDao.upsert(AppMetaEntity(KEY_API_KEY, trimmedKey))
        appMetaDao.upsert(AppMetaEntity(KEY_BASE_URL, normalizedUrl))
        appMetaDao.upsert(AppMetaEntity(KEY_MODEL, normalizedModel))
        appMetaDao.upsert(AppMetaEntity(KEY_THINKING, if (enableThinking) "1" else "0"))
        appMetaDao.upsert(AppMetaEntity(KEY_REASONING_EFFORT, if (enableThinking) normalizedEffort else "none"))
        appMetaDao.upsert(AppMetaEntity(KEY_AGENT_SERVER_URL, normalizedServerUrl))

        val effectiveKey = trimmedKey.ifBlank { buildConfigDefaultKey.trim() }
        loaded = true
        _config.value = AiProviderConfig(
            apiKey = effectiveKey,
            baseUrl = normalizedUrl,
            model = normalizedModel,
            enableThinking = enableThinking,
            reasoningEffort = normalizedEffort,
            agentServerBaseUrl = normalizedServerUrl,
            isFromLocalProperties = trimmedKey.isBlank() && buildConfigDefaultKey.isNotBlank()
        )
    }

    private suspend fun ensureLoaded() {
        if (loaded) return
        loadMutex.withLock {
            if (loaded) return
            val storedKey = appMetaDao.getValue(KEY_API_KEY)?.trim().orEmpty()
            val storedUrl = appMetaDao.getValue(KEY_BASE_URL)?.trim().orEmpty()
            val storedModel = appMetaDao.getValue(KEY_MODEL)?.trim().orEmpty()
            val storedThinkingRaw = appMetaDao.getValue(KEY_THINKING)?.trim()
            val storedEffortRaw = appMetaDao.getValue(KEY_REASONING_EFFORT)?.trim()
            val storedServerUrl = appMetaDao.getValue(KEY_AGENT_SERVER_URL)?.trim().orEmpty()

            val (effectiveThinking, effectiveEffort) = when {
                storedEffortRaw.isNullOrBlank() ->
                    AiProviderConfig.DEFAULT_ENABLE_THINKING to AiProviderConfig.DEFAULT_REASONING_EFFORT
                storedEffortRaw.equals("none", ignoreCase = true) ->
                    false to AiProviderConfig.DEFAULT_REASONING_EFFORT
                else ->
                    (storedThinkingRaw?.let { it == "1" } ?: true) to AiProviderConfig.normalizeReasoningEffort(storedEffortRaw)
            }

            val effectiveKey = storedKey.ifBlank { buildConfigDefaultKey.trim() }
            _config.value = AiProviderConfig(
                apiKey = effectiveKey,
                baseUrl = storedUrl.ifBlank { AiProviderConfig.DEFAULT_BASE_URL },
                model = storedModel.ifBlank { AiProviderConfig.DEFAULT_MODEL },
                enableThinking = effectiveThinking,
                reasoningEffort = effectiveEffort,
                agentServerBaseUrl = storedServerUrl.ifBlank { AiProviderConfig.DEFAULT_AGENT_SERVER_URL },
                isFromLocalProperties = storedKey.isBlank() && buildConfigDefaultKey.isNotBlank()
            )
            loaded = true
        }
    }

    private companion object {
        const val KEY_API_KEY = "ai_deepseek_api_key"
        const val KEY_BASE_URL = "ai_deepseek_base_url"
        const val KEY_MODEL = "ai_deepseek_model"
        const val KEY_THINKING = "ai_deepseek_thinking"
        const val KEY_REASONING_EFFORT = "ai_deepseek_reasoning_effort"
        const val KEY_AGENT_SERVER_URL = "ai_agent_server_url"
    }
}
