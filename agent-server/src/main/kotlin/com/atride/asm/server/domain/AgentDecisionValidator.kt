package com.atride.asm.server.domain

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

@Serializable
data class RawAgentDecisionJson(
    val symbol: String? = null,
    val decisionDate: String? = null,
    val action: String? = null,
    val summary: String? = null,
    val timeHorizonTradingDays: RawHorizonJson? = null,
    val referencePrice: Double? = null,
    val entryPlan: RawEntryPlanJson? = null,
    val riskPlan: RawRiskPlanJson? = null,
    val evidence: RawEvidenceJson? = null,
    val dataAssessment: RawDataAssessmentJson? = null,
    val confidenceLabel: String? = null,
    val confidenceExplanation: String? = null
)

@Serializable
data class RawHorizonJson(val min: Int? = null, val max: Int? = null)

@Serializable
data class RawEntryPlanJson(
    val type: String? = null,
    val limitPrice: Double? = null,
    val requestedShares: Int? = null,
    val conditions: List<String>? = null
)

@Serializable
data class RawRiskPlanJson(
    val invalidationConditions: List<String>? = null,
    val riskFactors: List<String>? = null,
    val suggestedMaxPositionRatio: Double? = null
)

@Serializable
data class RawEvidenceJson(
    val supporting: List<String>? = null,
    val contradicting: List<String>? = null
)

@Serializable
data class RawDataAssessmentJson(
    val sufficiency: String? = null,
    val missingData: List<String>? = null,
    val limitations: List<String>? = null
)

/**
 * 确定性决策后置校验器（Agent 输出绝不直接信任）：
 * 1. 强校验 JSON Schema 与 6 动作枚举白名单；
 * 2. 强校验 Agent 确实通过工具获取过行情事实，且 referencePrice 与真实未复权收盘价偏差 <= 0.5%；
 * 3. Phase 1 强制标记 analysisScope = TECHNICAL_ONLY，并强写 unavailableSources；
 * 4. 清理禁用确定性承诺措辞，阻断任何未通过校验的结果进入后续模拟交易流程。
 */
object AgentDecisionValidator {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val ISO_OFFSET_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ssXXX")
    private val THINK_TAG_REGEX = Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE)
    private val CODE_FENCE_REGEX = Regex("^```(?:json)?\\s*([\\s\\S]*?)\\s*```$", RegexOption.IGNORE_CASE)
    private val FORBIDDEN_PHRASES = listOf("强烈推荐", "稳赚", "必涨", "确定性买入", "稳赢", "翻倍保证", "综合投资结论")
    private const val REFERENCE_PRICE_TOLERANCE = 0.005

    fun extractJsonObject(raw: String): String {
        val noThink = THINK_TAG_REGEX.replace(raw, "").trim()
        val unwrapped = CODE_FENCE_REGEX.find(noThink)?.groupValues?.getOrNull(1)?.trim() ?: noThink
        val start = unwrapped.indexOf('{')
        val end = unwrapped.lastIndexOf('}')
        return if (start >= 0 && end > start) unwrapped.substring(start, end + 1) else unwrapped
    }

    fun validateAndBuild(
        rawOutput: String,
        runId: String,
        symbol: String,
        stockName: String,
        tradeDate: String,
        observedMarket: MarketSnapshotData?,
        observedIndicators: TechnicalIndicatorSnapshot?,
        observedBenchmark: BenchmarkContextData?,
        inputSnapshotId: String,
        toolTraceIds: List<String>,
        dataSourcesUsed: List<String>,
        modelId: String,
        promptVersion: String,
        toolSchemaVersion: String,
        strategyVersion: String,
        triggerType: AnalysisTriggerType,
        rerunReason: String?,
        now: ZonedDateTime = AShareTradingCalendar.nowShanghai(),
        observedAnnouncements: StockAnnouncementDigest? = null,
        observedHithinkFundamentals: Boolean = false,
        enableThinking: Boolean? = null,
        reasoningEffort: String? = null,
        resolvedModelId: String? = null,
        experimentGroupId: String? = null,
        experimentArm: String? = null
    ): StockDecisionRecord {
        val decisionId = "dec_${symbol}_${tradeDate}_${UUID.randomUUID().toString().take(8)}"
        val generatedAt = now.withZoneSameInstant(AShareTradingCalendar.ZONE_SHANGHAI).format(ISO_OFFSET_FMT)
        val epochMs = now.toInstant().toEpochMilli()
        val expectedClose = observedMarket?.close ?: 0.0
        val dataAsOf = observedMarket?.dataAsOf ?: "$tradeDate 15:00:00+08:00"
        val indicatorVersion = observedIndicators?.indicatorVersion ?: TechnicalIndicatorCalculator.INDICATOR_VERSION
        val hasAnnouncements = observedAnnouncements != null
        val effectiveScope = when {
            hasAnnouncements && observedHithinkFundamentals -> AgentVersions.PHASE2_ANALYSIS_SCOPE_FULL
            observedHithinkFundamentals -> AgentVersions.PHASE2_ANALYSIS_SCOPE_WITH_FUNDAMENTALS
            hasAnnouncements -> AgentVersions.PHASE2_ANALYSIS_SCOPE_WITH_ANNOUNCEMENTS
            else -> AgentVersions.PHASE1_ANALYSIS_SCOPE
        }
        val unavailableSources = buildList {
            if (!observedHithinkFundamentals) add("fundamentals")
            if (!hasAnnouncements) add("announcements")
            add("news")
            if (observedBenchmark == null) add("benchmark")
        }.distinct()

        fun rejected(
            status: DecisionValidationStatus,
            reason: String
        ): StockDecisionRecord = StockDecisionRecord(
            id = decisionId,
            analysisRunId = runId,
            symbol = symbol,
            stockName = observedMarket?.name?.takeIf { it.isNotBlank() } ?: stockName,
            decisionDate = tradeDate,
            generatedAt = generatedAt,
            generatedEpochMs = epochMs,
            dataAsOf = dataAsOf,
            action = DecisionAction.INSUFFICIENT_DATA,
            summary = "确定性校验未通过：$reason",
            referencePrice = expectedClose,
            supportingEvidence = emptyList(),
            contradictingEvidence = listOf(reason),
            riskFactors = listOf("本次 Agent 输出未通过本地结构或数据引用校验，已阻断进入模拟交易流程。"),
            dataSufficiency = DataSufficiency.INSUFFICIENT,
            missingData = listOf("财务基本面数据", "公司公告与新闻数据"),
            limitations = listOf(reason, "Phase 1 仅覆盖技术面分析（TECHNICAL_ONLY），不含基本面与消息面。"),
            dataStatus = DataQualityStatus.ABNORMAL,
            confidenceLabel = ConfidenceLabel.LOW,
            confidenceExplanation = "本地确定性校验失败，不采信模型输出。",
            modelId = modelId,
            promptVersion = promptVersion,
            indicatorVersion = indicatorVersion,
            toolSchemaVersion = toolSchemaVersion,
            strategyVersion = strategyVersion,
            inputSnapshotId = inputSnapshotId,
            rawOutputJson = rawOutput,
            validationStatus = status,
            errorMessage = reason,
            triggerType = triggerType,
            isLatestForDate = true,
            rerunReason = rerunReason,
            enteredSimulationFlow = false,
            toolTraceIds = toolTraceIds,
            dataSourcesUsed = dataSourcesUsed,
            unavailableSources = unavailableSources,
            analysisScope = effectiveScope,
            completionStatus = "VALIDATION_REJECTED",
            enableThinking = enableThinking,
            reasoningEffort = reasoningEffort,
            resolvedModelId = resolvedModelId,
            experimentGroupId = experimentGroupId,
            experimentArm = experimentArm
        )

        val cleaned = extractJsonObject(rawOutput)
        val rootObj = runCatching { json.parseToJsonElement(cleaned) as? JsonObject }.getOrNull()
            ?: return rejected(DecisionValidationStatus.INVALID_FORMAT, "Agent 最终输出不是合法 JSON 对象")

        val parsed = parseTolerantDecisionJson(rootObj)

        // 1. 强校验 action 枚举
        val action = DecisionAction.entries.firstOrNull {
            it.name == parsed.action?.trim()?.uppercase()
        } ?: return rejected(
            DecisionValidationStatus.INVALID_FORMAT,
            "Agent 返回了非法动作 '${parsed.action ?: "null"}'"
        )

        // 2. 若输出非 INSUFFICIENT_DATA，则必须真实调用过 get_market_snapshot 并拿到有效非停牌原始未复权行情
        if (action != DecisionAction.INSUFFICIENT_DATA) {
            if (observedMarket == null || observedMarket.close <= 0.0) {
                return rejected(
                    DecisionValidationStatus.TOOL_EVIDENCE_MISSING,
                    "Agent 未通过 get_market_snapshot 获取有效原始未复权收盘价即尝试给出 $action 决策"
                )
            }
            if (observedMarket.isSuspended) {
                return rejected(
                    DecisionValidationStatus.DATA_INSUFFICIENT,
                    "标的处于停牌或当日零成交状态，不允许输出 $action 决策"
                )
            }
            val reportedPrice = parsed.referencePrice
            if (reportedPrice == null || reportedPrice.isNaN() || reportedPrice.isInfinite() || reportedPrice <= 0.0) {
                return rejected(
                    DecisionValidationStatus.INVALID_REFERENCE_PRICE,
                    "Agent 缺少有效 referencePrice（预期未复权收盘价 ${fmt2(expectedClose)}）"
                )
            }
            val livePrice = observedMarket.liveIntradayPrice?.takeIf { it > 0.0 }
            val matchesClose = abs(reportedPrice - expectedClose) / expectedClose <= REFERENCE_PRICE_TOLERANCE
            val matchesLive = livePrice != null && abs(reportedPrice - livePrice) / livePrice <= REFERENCE_PRICE_TOLERANCE
            if (!matchesClose && !matchesLive) {
                val expectedDesc = if (livePrice != null) {
                    "上日收盘价 ${fmt2(expectedClose)} 或实时现价 ${fmt2(livePrice)}"
                } else {
                    "未复权收盘价 ${fmt2(expectedClose)}"
                }
                return rejected(
                    DecisionValidationStatus.INVALID_REFERENCE_PRICE,
                    "Agent 报告的参考价 ${fmt2(reportedPrice)} 与工具实测${expectedDesc}偏差超过 0.5%，疑似编造价格已拦截"
                )
            }
        }

        val resolvedReferencePrice = observedMarket?.liveIntradayPrice?.takeIf { it > 0.0 }
            ?: expectedClose

        val summary = parsed.summary?.trim()?.takeIf { it.isNotBlank() }?.let(::sanitize)
            ?: return rejected(DecisionValidationStatus.INVALID_FORMAT, "Agent 输出缺少 summary 结论")

        val minDays = (parsed.timeHorizonTradingDays?.min ?: 5).coerceIn(1, 60)
        val maxDays = (parsed.timeHorizonTradingDays?.max ?: 20).coerceIn(minDays, 120)

        val entryType = when (val rawType = parsed.entryPlan?.type?.trim()?.uppercase()) {
            "CONDITIONAL_LIMIT", "LIMIT", "LIMIT_ORDER", "LIMIT_STAGGERED" -> EntryPlanType.CONDITIONAL_LIMIT
            "NEXT_SESSION_OPEN", "MARKET", "OPEN", "LIVE_INTRADAY" -> EntryPlanType.NEXT_SESSION_OPEN
            "NONE" -> EntryPlanType.NONE
            else -> EntryPlanType.entries.firstOrNull { it.name == rawType }
                ?: if (parsed.entryPlan?.limitPrice != null && parsed.entryPlan.limitPrice > 0.0 && action == DecisionAction.BUY) {
                    EntryPlanType.CONDITIONAL_LIMIT
                } else if (action == DecisionAction.BUY) {
                    EntryPlanType.NEXT_SESSION_OPEN
                } else {
                    EntryPlanType.NONE
                }
        }

        val entryPlan = DecisionEntryPlan(
            type = entryType,
            limitPrice = parsed.entryPlan?.limitPrice?.takeIf { !it.isNaN() && !it.isInfinite() && it > 0.0 },
            requestedShares = parsed.entryPlan?.requestedShares?.takeIf { it > 0 },
            conditions = parsed.entryPlan?.conditions.orEmpty().map { sanitize(it.trim()) }.filter { it.isNotBlank() }.take(4)
        )

        val supporting = parsed.evidence?.supporting.orEmpty()
            .map { sanitize(it.trim()) }.filter { it.isNotBlank() }.distinct().take(5)
        val contradicting = parsed.evidence?.contradicting.orEmpty()
            .map { sanitize(it.trim()) }.filter { it.isNotBlank() }.distinct().take(5)
            .ifEmpty { listOf("当前仅为技术面分析（TECHNICAL_ONLY），未纳入财报、公司公告与新闻事件风险。") }
        val risks = parsed.riskPlan?.riskFactors.orEmpty()
            .map { sanitize(it.trim()) }.filter { it.isNotBlank() }.distinct().take(5)
            .ifEmpty { listOf("市场波动与未覆盖的基本面/公告事件可能导致纯技术面信号失效。") }
        val invalidations = parsed.riskPlan?.invalidationConditions.orEmpty()
            .map { sanitize(it.trim()) }.filter { it.isNotBlank() }.distinct().take(4)

        val rawSufficiency = DataSufficiency.entries.firstOrNull {
            it.name == parsed.dataAssessment?.sufficiency?.trim()?.uppercase()
        } ?: when {
            action == DecisionAction.INSUFFICIENT_DATA -> DataSufficiency.INSUFFICIENT
            (observedIndicators?.barCount ?: 0) < 60 -> DataSufficiency.LOW
            else -> DataSufficiency.MEDIUM
        }
        // 无基本面数据时充分度最高封顶 MEDIUM；已获取真实基本面且核查公告时允许保留 HIGH
        val cappedSufficiency = if (rawSufficiency == DataSufficiency.HIGH && !(observedHithinkFundamentals && hasAnnouncements)) {
            DataSufficiency.MEDIUM
        } else {
            rawSufficiency
        }

        val mandatoryMissing = buildList {
            if (!observedHithinkFundamentals) {
                add("财务基本面数据（fundamentals，未接入或本次未拉取）")
            }
            if (!hasAnnouncements) {
                add("公司公告数据（announcements，本次未拉取或暂不可用）")
            }
            add("新闻资讯数据（news，未接入）")
        }
        val missingData = (parsed.dataAssessment?.missingData.orEmpty().map { it.trim() } + mandatoryMissing)
            .filter { it.isNotBlank() }
            .filterNot { hasAnnouncements && (it.contains("公告") && it.contains("未接入")) }
            .filterNot { observedHithinkFundamentals && (it.contains("基本面") || it.contains("财报")) && it.contains("未接入") }
            .distinct()

        val scopeLimitation = when {
            hasAnnouncements && observedHithinkFundamentals ->
                "分析范围标记为 TECH_ANNOUNCEMENTS_AND_FUNDAMENTALS：已结合行情技术面、近30日公司公告及同花顺估值/季报指标，仍未覆盖实时新闻与盘口资金流，不构成收益承诺。"
            observedHithinkFundamentals ->
                "分析范围标记为 TECH_AND_FUNDAMENTALS：已结合行情技术面及同花顺估值/季报指标，仍未覆盖公司公告与实时新闻，不构成收益承诺。"
            hasAnnouncements ->
                "分析范围标记为 TECH_AND_ANNOUNCEMENTS：已结合行情技术面与近30日公司公告，仍未覆盖完整财报财务细节与实时新闻，不构成收益承诺。"
            else ->
                "分析范围标记为 TECHNICAL_ONLY：仅基于行情与技术指标，不得视为综合投资结论或收益承诺。"
        }
        val limitations = (parsed.dataAssessment?.limitations.orEmpty().map { sanitize(it.trim()) } + scopeLimitation)
            .filter { it.isNotBlank() }
            .distinct()
            .take(5)

        val confidenceLabel = ConfidenceLabel.entries.firstOrNull {
            it.name == parsed.confidenceLabel?.trim()?.uppercase()
        } ?: ConfidenceLabel.LOW

        val confidenceExplanation = parsed.confidenceExplanation?.trim()
            ?.takeIf { it.isNotBlank() }
            ?.let(::sanitize)
            ?: "该判断等级仅反映纯技术面证据一致度，并非经过历史校准的统计胜率。"

        return StockDecisionRecord(
            id = decisionId,
            analysisRunId = runId,
            symbol = symbol,
            stockName = observedMarket?.name?.takeIf { it.isNotBlank() } ?: stockName,
            decisionDate = tradeDate,
            generatedAt = generatedAt,
            generatedEpochMs = epochMs,
            dataAsOf = dataAsOf,
            action = action,
            summary = summary,
            referencePrice = resolvedReferencePrice,
            horizonMinDays = minDays,
            horizonMaxDays = maxDays,
            entryPlan = entryPlan,
            invalidationConditions = invalidations,
            riskFactors = risks,
            suggestedMaxPositionRatio = if (action == DecisionAction.BUY) {
                (parsed.riskPlan?.suggestedMaxPositionRatio ?: 0.20).coerceIn(0.0, 1.0)
            } else {
                0.0
            },
            supportingEvidence = supporting,
            contradictingEvidence = contradicting,
            dataSufficiency = cappedSufficiency,
            missingData = missingData,
            limitations = limitations,
            dataStatus = observedMarket?.dataQuality ?: DataQualityStatus.MISSING,
            confidenceLabel = confidenceLabel,
            confidenceExplanation = confidenceExplanation,
            modelId = modelId,
            promptVersion = promptVersion,
            indicatorVersion = indicatorVersion,
            toolSchemaVersion = toolSchemaVersion,
            strategyVersion = strategyVersion,
            inputSnapshotId = inputSnapshotId,
            rawOutputJson = rawOutput,
            validationStatus = DecisionValidationStatus.VALID,
            errorMessage = null,
            triggerType = triggerType,
            isLatestForDate = true,
            rerunReason = rerunReason,
            enteredSimulationFlow = false,
            toolTraceIds = toolTraceIds,
            dataSourcesUsed = dataSourcesUsed.distinct(),
            unavailableSources = unavailableSources,
            analysisScope = effectiveScope,
            completionStatus = "COMPLETED",
            enableThinking = enableThinking,
            reasoningEffort = reasoningEffort,
            resolvedModelId = resolvedModelId,
            experimentGroupId = experimentGroupId,
            experimentArm = experimentArm
        )
    }

    private fun parseTolerantDecisionJson(root: JsonObject): RawAgentDecisionJson {
        fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.takeIf { it.isString || it.content != "null" }?.content
        fun JsonElement?.dbl(): Double? = (this as? JsonPrimitive)?.doubleOrNull
        fun JsonElement?.intVal(): Int? = (this as? JsonPrimitive)?.intOrNull ?: (this as? JsonPrimitive)?.doubleOrNull?.toInt()
        fun JsonElement?.strList(): List<String> = when (this) {
            is JsonArray -> mapNotNull { item ->
                when (item) {
                    is JsonPrimitive -> item.content.takeIf { it.isNotBlank() && it != "null" }
                    is JsonObject -> {
                        val t = item["type"].str() ?: item["category"].str()
                        val d = item["detail"].str() ?: item["description"].str() ?: item["note"].str() ?: item["reason"].str()
                        when {
                            !t.isNullOrBlank() && !d.isNullOrBlank() -> "[$t] $d"
                            !d.isNullOrBlank() -> d
                            else -> null
                        }
                    }
                    else -> null
                }
            }
            is JsonPrimitive -> listOfNotNull(str()?.takeIf { it.isNotBlank() })
            else -> emptyList()
        }

        // 兼容 timeHorizonTradingDays 为 {"min":5,"max":20} 或单数字 15
        val horizon = when (val hEl = root["timeHorizonTradingDays"]) {
            is JsonObject -> RawHorizonJson(
                min = hEl["min"].intVal(),
                max = hEl["max"].intVal()
            )
            is JsonPrimitive -> hEl.intVal()?.let { days ->
                RawHorizonJson(min = (days / 2).coerceAtLeast(1), max = days.coerceAtLeast(1))
            }
            else -> null
        }

        // 兼容 entryPlan（含 LIMIT / limitPrice / entryPriceHigh / requestedShares / suggestedMaxPositionRatio）
        val epObj = root["entryPlan"] as? JsonObject
        val epLimit = epObj?.get("limitPrice").dbl()
            ?: epObj?.get("entryPriceHigh").dbl()
            ?: epObj?.get("price").dbl()
            ?: (epObj?.get("tranches") as? JsonArray)?.firstOrNull()?.let { firstTranche ->
                val pr = (firstTranche as? JsonObject)?.get("priceRange") as? JsonArray
                pr?.lastOrNull().dbl() ?: pr?.firstOrNull().dbl()
            }
        val epConditions = buildList {
            if (epObj != null) {
                addAll(epObj["conditions"].strList())
                epObj["trigger"].str()?.takeIf { it.isNotBlank() }?.let { add(it) }
                epObj["triggerCondition"].str()?.takeIf { it.isNotBlank() }?.let { add(it) }
                epObj["notes"].str()?.takeIf { it.isNotBlank() }?.let { add(it) }
                epObj["note"].str()?.takeIf { it.isNotBlank() }?.let { add(it) }
            }
        }.distinct()
        val entryPlan = epObj?.let {
            RawEntryPlanJson(
                type = it["type"].str(),
                limitPrice = epLimit,
                requestedShares = it["requestedShares"].intVal(),
                conditions = epConditions
            )
        }

        // 兼容 riskPlan（允许 suggestedMaxPositionRatio 写在 riskPlan 或 entryPlan，或从止损/止盈说明提取风险因子）
        val rpObj = root["riskPlan"] as? JsonObject
        val ratioFromRiskOrEntry = rpObj?.get("suggestedMaxPositionRatio").dbl()
            ?: epObj?.get("suggestedMaxPositionRatio").dbl()
            ?: root["suggestedMaxPositionRatio"].dbl()
        val invalidations = buildList {
            if (rpObj != null) {
                addAll(rpObj["invalidationConditions"].strList())
                rpObj["stopLossBasis"].str()?.takeIf { it.isNotBlank() }?.let { add("止损依据：$it") }
                rpObj["reviewTrigger"].str()?.takeIf { it.isNotBlank() }?.let { add(it) }
                rpObj["trailingStopRule"].str()?.takeIf { it.isNotBlank() }?.let { add(it) }
            }
            epObj?.get("invalidationCondition").str()?.takeIf { it.isNotBlank() }?.let { add(it) }
        }.distinct()
        val riskFactors = buildList {
            if (rpObj != null) {
                addAll(rpObj["riskFactors"].strList())
                rpObj["positionSizingNote"].str()?.takeIf { it.isNotBlank() }?.let { add(it) }
            }
        }.distinct()
        val riskPlan = RawRiskPlanJson(
            invalidationConditions = invalidations,
            riskFactors = riskFactors,
            suggestedMaxPositionRatio = ratioFromRiskOrEntry
        )

        // 兼容 evidence 为 {"supporting":[...],"contradicting":[...]} 或数组 [{"type":...,"detail":...}]
        val evidence = when (val evEl = root["evidence"]) {
            is JsonObject -> RawEvidenceJson(
                supporting = evEl["supporting"].strList(),
                contradicting = evEl["contradicting"].strList()
            )
            is JsonArray -> RawEvidenceJson(
                supporting = evEl.strList(),
                contradicting = emptyList()
            )
            else -> null
        }

        // 兼容 dataAssessment 的 missingData/missingSources 及 limitations/warnings/notes
        val daObj = root["dataAssessment"] as? JsonObject
        val dataAssessment = daObj?.let {
            val missing = (it["missingData"].strList() + it["missingSources"].strList()).distinct()
            val limits = buildList {
                addAll(it["limitations"].strList())
                addAll(it["warnings"].strList())
                it["notes"].str()?.takeIf { s -> s.isNotBlank() }?.let { s -> add(s) }
            }.distinct()
            RawDataAssessmentJson(
                sufficiency = it["sufficiency"].str(),
                missingData = missing,
                limitations = limits
            )
        }

        val resolvedSummary = root["summary"].str()?.takeIf { it.isNotBlank() }
            ?: root["conclusion"].str()?.takeIf { it.isNotBlank() }
            ?: root["rationale"].str()?.takeIf { it.isNotBlank() }
            ?: root["reason"].str()?.takeIf { it.isNotBlank() }
            ?: root["thesis"].str()?.takeIf { it.isNotBlank() }
            ?: root["overview"].str()?.takeIf { it.isNotBlank() }
            ?: root["analysis"].str()?.takeIf { it.isNotBlank() }
            ?: evidence?.supporting?.firstOrNull()?.takeIf { it.isNotBlank() }

        return RawAgentDecisionJson(
            symbol = root["symbol"].str(),
            decisionDate = root["decisionDate"].str(),
            action = root["action"].str(),
            summary = resolvedSummary,
            timeHorizonTradingDays = horizon,
            referencePrice = root["referencePrice"].dbl(),
            entryPlan = entryPlan,
            riskPlan = riskPlan,
            evidence = evidence,
            dataAssessment = dataAssessment,
            confidenceLabel = root["confidenceLabel"].str(),
            confidenceExplanation = root["confidenceExplanation"].str()
        )
    }

    private fun sanitize(text: String): String {
        var out = text
        for (p in FORBIDDEN_PHRASES) {
            if (out.contains(p)) out = out.replace(p, "技术面参考")
        }
        return out
    }

    private fun fmt2(v: Double): String = String.format(Locale.US, "%.2f", v)
}
