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
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

@Immutable
data class AiProviderConfig(
    val apiKey: String = "",
    val baseUrl: String = DEFAULT_BASE_URL,
    val model: String = DEFAULT_MODEL,
    val enableThinking: Boolean = DEFAULT_ENABLE_THINKING,
    val reasoningEffort: String = DEFAULT_REASONING_EFFORT,
    val dialect: LlmProviderDialect = LlmProviderDialect.DEEPSEEK,
    val activeProfileId: String = DEFAULT_PROFILE_ID,
    val activeProfileName: String = "DeepSeek 默认",
    val profiles: List<LlmProviderProfile> = emptyList(),
    val agentServerBaseUrl: String = DEFAULT_AGENT_SERVER_URL,
    val isFromLocalProperties: Boolean = false
) {
    val isConfigured: Boolean
        get() = apiKey.isNotBlank()

    val normalizedBaseUrl: String
        get() = baseUrl.trim().trimEnd('/').ifBlank { dialect.defaultBaseUrl }

    val normalizedModel: String
        get() = model.trim().ifBlank { DEFAULT_MODEL }

    val normalizedReasoningEffort: String
        get() = normalizeReasoningEffort(reasoningEffort)

    val effectiveDialect: LlmProviderDialect
        get() = dialect

    val reasoningEffortHeaderValue: String
        get() = if (enableThinking && dialect.supportsThinking) normalizedReasoningEffort else "none"

    val normalizedAgentServerUrl: String
        get() = agentServerBaseUrl.trim().trimEnd('/').ifBlank { DEFAULT_AGENT_SERVER_URL }

    val isDeepSeekEndpoint: Boolean
        get() = dialect == LlmProviderDialect.DEEPSEEK

    val displayModeLabel: String
        get() = if (enableThinking && dialect.supportsThinking) {
            if (dialect.supportsEffortLevels) "$normalizedModel · 思考($normalizedReasoningEffort)" else "$normalizedModel · 思考"
        } else {
            normalizedModel
        }

    companion object {
        const val DEFAULT_PROFILE_ID = "default_deepseek"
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
 * 持久化多厂商 LLM 模型方案与 Agent Server 地址配置（保存在本机 Room app_meta 表中）。
 * - 升级后首次加载自动将老版单个 DeepSeek 配置无损迁移为默认方案 `default_deepseek`；
 * - 支持保存多套方案（DeepSeek / 通义千问 / 智谱 / Kimi / 豆包 / OpenAI / Gemini / OpenRouter / 自定义）并一键切换默认方案。
 */
class AiConfigStore(
    private val appMetaDao: AppMetaDao,
    private val buildConfigDefaultKey: String = ""
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val loadMutex = Mutex()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Volatile
    private var loaded = false

    private val _config = MutableStateFlow(
        buildView(
            profiles = listOf(
                LlmProviderProfile(
                    id = AiProviderConfig.DEFAULT_PROFILE_ID,
                    name = "DeepSeek 默认",
                    dialect = LlmProviderDialect.DEEPSEEK,
                    baseUrl = AiProviderConfig.DEFAULT_BASE_URL,
                    apiKey = buildConfigDefaultKey.trim(),
                    model = AiProviderConfig.DEFAULT_MODEL,
                    enableThinking = AiProviderConfig.DEFAULT_ENABLE_THINKING,
                    reasoningEffort = AiProviderConfig.DEFAULT_REASONING_EFFORT,
                    isDefault = true
                )
            ),
            activeProfileId = AiProviderConfig.DEFAULT_PROFILE_ID,
            agentServerBaseUrl = AiProviderConfig.DEFAULT_AGENT_SERVER_URL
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
        agentServerBaseUrl: String = _config.value.agentServerBaseUrl,
        dialect: LlmProviderDialect? = null
    ) = withContext(Dispatchers.IO) {
        ensureLoaded()
        val current = _config.value
        val activeId = current.activeProfileId.ifBlank { AiProviderConfig.DEFAULT_PROFILE_ID }
        val existing = current.profiles.firstOrNull { it.id == activeId }
        val resolvedDialect = dialect ?: LlmProviderDialect.infer(baseUrl, model)
        val updated = LlmProviderProfile(
            id = activeId,
            name = existing?.name ?: resolvedDialect.shortLabel,
            dialect = resolvedDialect,
            baseUrl = baseUrl.trim().trimEnd('/').ifBlank { resolvedDialect.defaultBaseUrl },
            apiKey = apiKey.trim(),
            model = model.trim().ifBlank { LlmProviderPresets.presetFor(resolvedDialect).defaultModel },
            enableThinking = enableThinking && resolvedDialect.supportsThinking,
            reasoningEffort = AiProviderConfig.normalizeReasoningEffort(reasoningEffort),
            isDefault = true
        )
        upsertProfileInternal(
            profile = updated,
            makeDefault = true,
            agentServerBaseUrl = agentServerBaseUrl
        )
    }

    suspend fun upsertProfile(
        profile: LlmProviderProfile,
        makeDefault: Boolean = false
    ): AiProviderConfig = withContext(Dispatchers.IO) {
        ensureLoaded()
        upsertProfileInternal(
            profile = profile,
            makeDefault = makeDefault,
            agentServerBaseUrl = _config.value.agentServerBaseUrl
        )
    }

    suspend fun setActiveProfile(profileId: String): AiProviderConfig = withContext(Dispatchers.IO) {
        ensureLoaded()
        val current = _config.value
        if (current.profiles.none { it.id == profileId }) return@withContext current
        persistAll(
            profiles = current.profiles,
            activeProfileId = profileId,
            agentServerBaseUrl = current.normalizedAgentServerUrl
        )
    }

    suspend fun deleteProfile(profileId: String): AiProviderConfig = withContext(Dispatchers.IO) {
        ensureLoaded()
        val current = _config.value
        val remaining = current.profiles.filterNot { it.id == profileId }
        val finalProfiles = if (remaining.isEmpty()) {
            listOf(
                LlmProviderProfile(
                    id = AiProviderConfig.DEFAULT_PROFILE_ID,
                    name = "DeepSeek 默认",
                    dialect = LlmProviderDialect.DEEPSEEK,
                    baseUrl = AiProviderConfig.DEFAULT_BASE_URL,
                    apiKey = buildConfigDefaultKey.trim(),
                    model = AiProviderConfig.DEFAULT_MODEL,
                    enableThinking = AiProviderConfig.DEFAULT_ENABLE_THINKING,
                    reasoningEffort = AiProviderConfig.DEFAULT_REASONING_EFFORT,
                    isDefault = true
                )
            )
        } else {
            remaining
        }
        val nextActiveId = if (current.activeProfileId == profileId || finalProfiles.none { it.id == current.activeProfileId }) {
            finalProfiles.first().id
        } else {
            current.activeProfileId
        }
        persistAll(
            profiles = finalProfiles,
            activeProfileId = nextActiveId,
            agentServerBaseUrl = current.normalizedAgentServerUrl
        )
    }

    suspend fun updateAgentServerUrl(agentServerBaseUrl: String): AiProviderConfig = withContext(Dispatchers.IO) {
        ensureLoaded()
        val current = _config.value
        val normalizedServer = agentServerBaseUrl.trim().trimEnd('/')
            .ifBlank { AiProviderConfig.DEFAULT_AGENT_SERVER_URL }
        persistAll(
            profiles = current.profiles,
            activeProfileId = current.activeProfileId,
            agentServerBaseUrl = normalizedServer
        )
    }

    private suspend fun upsertProfileInternal(
        profile: LlmProviderProfile,
        makeDefault: Boolean,
        agentServerBaseUrl: String
    ): AiProviderConfig {
        val current = _config.value
        val cleanId = profile.id.trim().ifBlank { "prof_${UUID.randomUUID().toString().take(8)}" }
        val existing = current.profiles.firstOrNull { it.id == cleanId }
        val cleanDialect = profile.dialect
        val cleanProfile = profile.copy(
            id = cleanId,
            name = profile.name.trim().ifBlank { cleanDialect.shortLabel },
            baseUrl = profile.baseUrl.trim().trimEnd('/').ifBlank { cleanDialect.defaultBaseUrl },
            apiKey = profile.apiKey.trim(),
            model = profile.model.trim().ifBlank { LlmProviderPresets.presetFor(cleanDialect).defaultModel },
            enableThinking = profile.enableThinking && cleanDialect.supportsThinking,
            reasoningEffort = AiProviderConfig.normalizeReasoningEffort(profile.reasoningEffort)
        )
        val updatedList = if (existing != null) {
            current.profiles.map { if (it.id == cleanId) cleanProfile else it }
        } else {
            current.profiles + cleanProfile
        }
        val nextActiveId = when {
            makeDefault || current.profiles.isEmpty() -> cleanId
            updatedList.any { it.id == current.activeProfileId } -> current.activeProfileId
            else -> cleanId
        }
        return persistAll(
            profiles = updatedList,
            activeProfileId = nextActiveId,
            agentServerBaseUrl = agentServerBaseUrl.trim().trimEnd('/').ifBlank { AiProviderConfig.DEFAULT_AGENT_SERVER_URL }
        )
    }

    private suspend fun persistAll(
        profiles: List<LlmProviderProfile>,
        activeProfileId: String,
        agentServerBaseUrl: String
    ): AiProviderConfig {
        val resolvedActiveId = activeProfileId.takeIf { id -> profiles.any { it.id == id } }
            ?: profiles.first().id
        val normalizedProfiles = profiles.map { p -> p.copy(isDefault = p.id == resolvedActiveId) }
        val active = normalizedProfiles.first { it.id == resolvedActiveId }

        appMetaDao.upsert(AppMetaEntity(KEY_PROFILES_JSON, json.encodeToString(normalizedProfiles)))
        appMetaDao.upsert(AppMetaEntity(KEY_ACTIVE_PROFILE_ID, resolvedActiveId))
        appMetaDao.upsert(AppMetaEntity(KEY_AGENT_SERVER_URL, agentServerBaseUrl))

        // 同步写入旧版单配置键，确保降级或老读取方兼容
        appMetaDao.upsert(AppMetaEntity(KEY_API_KEY, active.apiKey))
        appMetaDao.upsert(AppMetaEntity(KEY_BASE_URL, active.normalizedBaseUrl))
        appMetaDao.upsert(AppMetaEntity(KEY_MODEL, active.normalizedModel))
        appMetaDao.upsert(AppMetaEntity(KEY_THINKING, if (active.enableThinking) "1" else "0"))
        appMetaDao.upsert(
            AppMetaEntity(
                KEY_REASONING_EFFORT,
                if (active.enableThinking) active.normalizedReasoningEffort else "none"
            )
        )

        loaded = true
        val view = buildView(normalizedProfiles, resolvedActiveId, agentServerBaseUrl)
        _config.value = view
        return view
    }

    private suspend fun ensureLoaded() {
        if (loaded) return
        loadMutex.withLock {
            if (loaded) return
            val storedServerUrl = appMetaDao.getValue(KEY_AGENT_SERVER_URL)?.trim().orEmpty()
                .ifBlank { AiProviderConfig.DEFAULT_AGENT_SERVER_URL }
            val profilesJson = appMetaDao.getValue(KEY_PROFILES_JSON)?.trim()
            val storedActiveId = appMetaDao.getValue(KEY_ACTIVE_PROFILE_ID)?.trim().orEmpty()

            val parsedProfiles = if (!profilesJson.isNullOrBlank()) {
                runCatching { json.decodeFromString<List<LlmProviderProfile>>(profilesJson) }
                    .getOrNull()
                    ?.filter { it.id.isNotBlank() }
                    .orEmpty()
            } else {
                emptyList()
            }

            val finalProfiles: List<LlmProviderProfile>
            val finalActiveId: String
            if (parsedProfiles.isNotEmpty()) {
                finalActiveId = storedActiveId.takeIf { id -> parsedProfiles.any { it.id == id } }
                    ?: parsedProfiles.firstOrNull { it.isDefault }?.id
                    ?: parsedProfiles.first().id
                finalProfiles = parsedProfiles.map { it.copy(isDefault = it.id == finalActiveId) }
            } else {
                // 无损自动迁移老版单个 DeepSeek 配置为默认方案
                val storedKey = appMetaDao.getValue(KEY_API_KEY)?.trim().orEmpty()
                val storedUrl = appMetaDao.getValue(KEY_BASE_URL)?.trim().orEmpty()
                    .ifBlank { AiProviderConfig.DEFAULT_BASE_URL }
                val storedModel = appMetaDao.getValue(KEY_MODEL)?.trim().orEmpty()
                    .ifBlank { AiProviderConfig.DEFAULT_MODEL }
                val storedThinkingRaw = appMetaDao.getValue(KEY_THINKING)?.trim()
                val storedEffortRaw = appMetaDao.getValue(KEY_REASONING_EFFORT)?.trim()

                val (effectiveThinking, effectiveEffort) = when {
                    storedEffortRaw.isNullOrBlank() ->
                        AiProviderConfig.DEFAULT_ENABLE_THINKING to AiProviderConfig.DEFAULT_REASONING_EFFORT
                    storedEffortRaw.equals("none", ignoreCase = true) ->
                        false to AiProviderConfig.DEFAULT_REASONING_EFFORT
                    else ->
                        (storedThinkingRaw?.let { it == "1" } ?: true) to AiProviderConfig.normalizeReasoningEffort(storedEffortRaw)
                }
                val inferredDialect = LlmProviderDialect.infer(storedUrl, storedModel)
                val migrated = LlmProviderProfile(
                    id = AiProviderConfig.DEFAULT_PROFILE_ID,
                    name = if (inferredDialect == LlmProviderDialect.DEEPSEEK) "DeepSeek 默认" else inferredDialect.shortLabel,
                    dialect = inferredDialect,
                    baseUrl = storedUrl,
                    apiKey = storedKey,
                    model = storedModel,
                    enableThinking = effectiveThinking && inferredDialect.supportsThinking,
                    reasoningEffort = effectiveEffort,
                    isDefault = true
                )
                finalProfiles = listOf(migrated)
                finalActiveId = migrated.id
                appMetaDao.upsert(AppMetaEntity(KEY_PROFILES_JSON, json.encodeToString(finalProfiles)))
                appMetaDao.upsert(AppMetaEntity(KEY_ACTIVE_PROFILE_ID, finalActiveId))
            }

            _config.value = buildView(finalProfiles, finalActiveId, storedServerUrl)
            loaded = true
        }
    }

    private fun buildView(
        profiles: List<LlmProviderProfile>,
        activeProfileId: String,
        agentServerBaseUrl: String
    ): AiProviderConfig {
        val active = profiles.firstOrNull { it.id == activeProfileId } ?: profiles.first()
        val effectiveKey = active.apiKey.trim().ifBlank {
            if (active.dialect == LlmProviderDialect.DEEPSEEK) buildConfigDefaultKey.trim() else ""
        }
        val effectiveProfiles = profiles.map { p ->
            if (p.id == active.id && p.apiKey.isBlank() && effectiveKey.isNotBlank()) {
                p.copy(apiKey = effectiveKey, isDefault = true)
            } else {
                p.copy(isDefault = p.id == active.id)
            }
        }
        return AiProviderConfig(
            apiKey = effectiveKey,
            baseUrl = active.normalizedBaseUrl,
            model = active.normalizedModel,
            enableThinking = active.enableThinking && active.dialect.supportsThinking,
            reasoningEffort = active.normalizedReasoningEffort,
            dialect = active.dialect,
            activeProfileId = active.id,
            activeProfileName = active.name,
            profiles = effectiveProfiles,
            agentServerBaseUrl = agentServerBaseUrl,
            isFromLocalProperties = active.apiKey.isBlank() && effectiveKey.isNotBlank()
        )
    }

    private companion object {
        const val KEY_API_KEY = "ai_deepseek_api_key"
        const val KEY_BASE_URL = "ai_deepseek_base_url"
        const val KEY_MODEL = "ai_deepseek_model"
        const val KEY_THINKING = "ai_deepseek_thinking"
        const val KEY_REASONING_EFFORT = "ai_deepseek_reasoning_effort"
        const val KEY_AGENT_SERVER_URL = "ai_agent_server_url"
        const val KEY_PROFILES_JSON = "ai_llm_profiles_json"
        const val KEY_ACTIVE_PROFILE_ID = "ai_active_llm_profile_id"
    }
}
