package com.atride.asm.server.agent

import com.atride.asm.server.config.ServerConfig
import com.atride.asm.server.domain.LlmProviderDialect
import com.atride.asm.server.domain.LlmProviderProfileRecord
import com.atride.asm.server.domain.PaperPortfolioRecord
import com.atride.asm.server.storage.PaperTradingRepository

/**
 * L3 多模型方案统一解析器：
 * 按严格优先级确定某个模拟账户（或全局任务）实际执行的模型、方言、凭证与思考等级：
 * 1. 若模拟账户显式绑定了 `llmProfileId` 且该方案存在于 H2 中，则强制使用该账户专属模型方案（保障 Arena 多模型 PK 隔离）；
 * 2. 否则依次回退到：本次请求覆盖 Header -> H2 全局默认模型方案 -> `ServerConfig` 环境变量默认值。
 */
class LlmProfileResolver(
    private val config: ServerConfig,
    private val paperRepo: PaperTradingRepository
) {
    fun resolveOverrideForPortfolio(
        portfolio: PaperPortfolioRecord?,
        fallbackOverride: LlmRuntimeOverride = LlmRuntimeOverride()
    ): LlmRuntimeOverride {
        val boundId = portfolio?.llmProfileId?.trim()?.takeIf { it.isNotBlank() }
        if (boundId != null) {
            val boundProfile = paperRepo.getLlmProfile(boundId)
            if (boundProfile != null) {
                return boundProfile.toRuntimeOverride(config)
            }
        }

        val defaultProfile = paperRepo.getDefaultLlmProfile()
        val effectiveApiKey = fallbackOverride.apiKey?.trim()?.takeIf { it.isNotBlank() }
            ?: defaultProfile?.apiKey?.trim()?.takeIf { it.isNotBlank() }
            ?: config.deepSeekApiKey.trim().takeIf { it.isNotBlank() }
        val effectiveBaseUrl = fallbackOverride.baseUrl?.trim()?.takeIf { it.isNotBlank() }
            ?: defaultProfile?.normalizedBaseUrl
            ?: config.deepSeekBaseUrl
        val effectiveModel = fallbackOverride.modelId?.trim()?.takeIf { it.isNotBlank() }
            ?: defaultProfile?.normalizedModelId
            ?: config.deepSeekModel
        val effectiveDialect = fallbackOverride.dialect
            ?: defaultProfile?.dialect
            ?: LlmProviderDialect.infer(effectiveBaseUrl, effectiveModel)
        val effectiveThinking = fallbackOverride.enableThinking
            ?: defaultProfile?.enableThinking
            ?: config.deepSeekThinking
        val effectiveEffort = if (!effectiveThinking || !effectiveDialect.supportsThinking) {
            null
        } else {
            DeepSeekKoogLLMClient.normalizeReasoningEffort(
                fallbackOverride.reasoningEffort
                    ?: defaultProfile?.reasoningEffort
                    ?: config.deepSeekReasoningEffort
            )
        }

        return LlmRuntimeOverride(
            apiKey = effectiveApiKey,
            baseUrl = effectiveBaseUrl,
            modelId = effectiveModel,
            enableThinking = effectiveThinking && effectiveDialect.supportsThinking,
            reasoningEffort = effectiveEffort,
            dialect = effectiveDialect,
            profileId = fallbackOverride.profileId ?: defaultProfile?.id
        )
    }

    fun resolveBoundProfileDisplay(
        portfolio: PaperPortfolioRecord,
        allProfilesById: Map<String, LlmProviderProfileRecord>,
        defaultProfile: LlmProviderProfileRecord?,
        hithinkEnabled: Boolean = false
    ): Triple<String?, String, String> {
        if (portfolio.promptProfileId.isQuantRuleBased) {
            val tag = if (hithinkEnabled) {
                "${portfolio.quantConfig.preset.displayName} · 同花顺增强"
            } else {
                "${portfolio.quantConfig.preset.displayName} · 0 Token"
            }
            return Triple(null, "量化规则引擎", tag)
        }
        val bound = portfolio.llmProfileId?.let { allProfilesById[it] }
        if (bound != null) {
            return Triple(bound.id, bound.name, bound.displayModelTag)
        }
        val active = defaultProfile
        val fallbackLabel = active?.displayModelTag
            ?: if (config.deepSeekThinking) {
                "${config.deepSeekModel} · ${config.deepSeekReasoningEffort}"
            } else {
                config.deepSeekModel
            }
        val fallbackName = active?.let { "默认(${it.name})" } ?: "跟随全局默认"
        return Triple(null, fallbackName, fallbackLabel)
    }

    fun hasAnyConfiguredProfileKey(): Boolean =
        paperRepo.listLlmProfiles().any { it.apiKey.isNotBlank() }

    private fun LlmProviderProfileRecord.toRuntimeOverride(config: ServerConfig): LlmRuntimeOverride {
        val effectiveKey = apiKey.trim().ifBlank { config.deepSeekApiKey.trim() }.takeIf { it.isNotBlank() }
        val thinkingEnabled = enableThinking && dialect.supportsThinking
        return LlmRuntimeOverride(
            apiKey = effectiveKey,
            baseUrl = normalizedBaseUrl,
            modelId = normalizedModelId,
            enableThinking = thinkingEnabled,
            reasoningEffort = if (thinkingEnabled) DeepSeekKoogLLMClient.normalizeReasoningEffort(reasoningEffort) else null,
            dialect = dialect,
            profileId = id
        )
    }
}
