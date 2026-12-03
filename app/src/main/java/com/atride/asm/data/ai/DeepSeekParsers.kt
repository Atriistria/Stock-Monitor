package com.atride.asm.data.ai

import com.atride.asm.core.model.MonitorRule
import com.atride.asm.core.model.RuleComparison
import com.atride.asm.core.model.RuleCondition
import com.atride.asm.core.model.RuleIndicator
import com.atride.asm.core.model.RuleLogic
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json

/**
 * DeepSeek 结构化输出解析与白名单校验器（纯函数，无网络与 Android 依赖）。
 *
 * 严格遵循设计约束：
 * - 不直接把未经约束的原始模型文本塞给 UI；
 * - 规则解析只接受 [RuleIndicator]、[RuleComparison]、[RuleLogic] 枚举域内的合法值，拒绝模型自造指标。
 */
@OptIn(ExperimentalSerializationApi::class)
object DeepSeekParsers {

    val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
        encodeDefaults = false
    }

    private const val DEFAULT_UNCERTAINTY_NOTE =
        "风险提示：以上分析仅基于已采集的公开行情数据归纳，不构成任何投资或交易建议，请结合市场动态独立判断。"

    private val THINK_TAG_REGEX = Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE)
    private val CODE_FENCE_REGEX = Regex("^```(?:json)?\\s*([\\s\\S]*?)\\s*```$", RegexOption.IGNORE_CASE)

    fun extractJsonObject(raw: String): String {
        val withoutThink = THINK_TAG_REGEX.replace(raw, "").trim()
        val unwrapped = CODE_FENCE_REGEX.find(withoutThink)?.groupValues?.getOrNull(1)?.trim()
            ?: withoutThink
        val firstBrace = unwrapped.indexOf('{')
        val lastBrace = unwrapped.lastIndexOf('}')
        return if (firstBrace >= 0 && lastBrace > firstBrace) {
            unwrapped.substring(firstBrace, lastBrace + 1)
        } else {
            unwrapped
        }
    }

    fun parseAnalysisResponse(
        rawContent: String,
        evidenceSourceTime: String
    ): AnalysisResponse {
        val cleaned = extractJsonObject(rawContent)
        val decoded = runCatching {
            json.decodeFromString<RawAnalysisJson>(cleaned)
        }.getOrNull()

        if (decoded != null && !decoded.content.isNullOrBlank()) {
            val facts = decoded.structuredFacts
                .orEmpty()
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .distinct()
                .take(5)

            val note = decoded.uncertaintyNote
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: DEFAULT_UNCERTAINTY_NOTE

            return AnalysisResponse(
                content = decoded.content.trim(),
                structuredFacts = facts,
                evidenceSourceTime = evidenceSourceTime,
                uncertaintyNote = note
            )
        }

        val fallbackText = THINK_TAG_REGEX.replace(rawContent, "").trim()
            .ifBlank { "模型返回内容为空，请稍后重试。" }

        return AnalysisResponse(
            content = fallbackText,
            structuredFacts = emptyList(),
            evidenceSourceTime = evidenceSourceTime,
            uncertaintyNote = "提示：模型未严格按 JSON 结构返回，已降级展示正文；$DEFAULT_UNCERTAINTY_NOTE"
        )
    }

    fun parseMonitorRule(
        rawContent: String,
        fallbackSymbol: String
    ): MonitorRule {
        val cleaned = extractJsonObject(rawContent)
        val decoded = runCatching {
            json.decodeFromString<RawRuleJson>(cleaned)
        }.getOrNull() ?: return MonitorRule(symbol = fallbackSymbol)

        val resolvedSymbol = fallbackSymbol.trim().ifBlank {
            decoded.symbol?.trim().orEmpty()
        }

        val logic = when (decoded.logic?.trim()?.uppercase()) {
            "OR", "任一满足" -> RuleLogic.OR
            else -> RuleLogic.AND
        }

        val cooldown = (decoded.cooldownMinutes ?: 30).coerceIn(5, 240)

        val validConditions = decoded.conditions.orEmpty().mapNotNull { item ->
            val indicator = parseIndicator(item.indicator) ?: return@mapNotNull null
            val comparison = parseComparison(item.comparison) ?: return@mapNotNull null
            val threshold = item.threshold ?: return@mapNotNull null
            if (threshold.isNaN() || threshold.isInfinite()) return@mapNotNull null
            RuleCondition(
                indicator = indicator,
                comparison = comparison,
                threshold = threshold
            )
        }.distinct()

        return MonitorRule(
            symbol = resolvedSymbol,
            logic = logic,
            conditions = validConditions,
            cooldownMinutes = cooldown
        )
    }

    private fun parseIndicator(raw: String?): RuleIndicator? {
        val normalized = raw?.trim()?.uppercase() ?: return null
        return RuleIndicator.entries.firstOrNull { it.name == normalized }
    }

    private fun parseComparison(raw: String?): RuleComparison? {
        return when (raw?.trim()?.uppercase()) {
            "GREATER", ">" -> RuleComparison.GREATER
            "GREATER_OR_EQUAL", ">=" -> RuleComparison.GREATER_OR_EQUAL
            "LESS", "<" -> RuleComparison.LESS
            "LESS_OR_EQUAL", "<=" -> RuleComparison.LESS_OR_EQUAL
            else -> null
        }
    }
}
