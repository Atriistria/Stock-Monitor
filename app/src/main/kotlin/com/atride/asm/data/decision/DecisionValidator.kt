package com.atride.asm.data.decision

import com.atride.asm.core.calendar.AShareTradingCalendar
import com.atride.asm.core.indicator.TechnicalIndicatorCalculator
import com.atride.asm.core.indicator.TechnicalIndicatorSnapshot
import com.atride.asm.core.model.AnalysisTriggerType
import com.atride.asm.core.model.BenchmarkSnapshot
import com.atride.asm.core.model.CandleBar
import com.atride.asm.core.model.ConfidenceLabel
import com.atride.asm.core.model.DataQualityStatus
import com.atride.asm.core.model.DataSufficiency
import com.atride.asm.core.model.DecisionAction
import com.atride.asm.core.model.DecisionDataQuality
import com.atride.asm.core.model.DecisionEntryPlan
import com.atride.asm.core.model.DecisionInputSnapshot
import com.atride.asm.core.model.DecisionPriceSnapshot
import com.atride.asm.core.model.DecisionValidationStatus
import com.atride.asm.core.model.EntryPlanType
import com.atride.asm.core.model.StockDecision
import com.atride.asm.data.ai.DeepSeekParsers
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlin.math.abs

@Serializable
data class RawDecisionJson(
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
data class RawHorizonJson(
    val min: Int? = null,
    val max: Int? = null
)

@Serializable
data class RawEntryPlanJson(
    val type: String? = null,
    val limitPrice: Double? = null,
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

sealed interface InputCheckResult {
    data class Ready(val snapshot: DecisionInputSnapshot) : InputCheckResult
    data class Blocked(
        val snapshot: DecisionInputSnapshot,
        val status: DecisionValidationStatus,
        val reason: String
    ) : InputCheckResult
}

/**
 * 投资决策输入/输出严格校验器（纯函数，可直接单元测试）。
 *
 * 强制保障：
 * 1. 行情未收盘时不生成正式日线决策（[DecisionValidationStatus.MARKET_NOT_CLOSED]）；
 * 2. 原始未复权 OHLC 缺失、价格异常或停牌时直接返回 `INSUFFICIENT_DATA`；
 * 3. AI 返回非法 action、虚构参考价或非法 JSON 时严格拒绝，绝不进入模拟交易流程；
 * 4. 缺失的基本面与公告数据会被强制写入 `missingData`，禁止模型假装已完成基本面分析。
 */
object DecisionValidator {

    private val ISO_OFFSET_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ssXXX")
    private val FORBIDDEN_PROMISE_PHRASES = listOf("强烈推荐", "稳赚", "必涨", "确定性买入", "稳赢", "翻倍保证")
    private const val REFERENCE_PRICE_TOLERANCE = 0.005 // 0.5% 容差，防止浮点小数舍入误差同时拦截虚构价格

    fun prepareAndValidateInput(
        symbol: String,
        stockName: String,
        exchange: String,
        decisionDate: LocalDate,
        nowShanghai: ZonedDateTime,
        rawUnadjustedBars: List<CandleBar>,
        adjustedBars: List<CandleBar>,
        upperLimit: Double = Double.NaN,
        lowerLimit: Double = Double.NaN,
        tradingStatusCode: Int = 0,
        benchmarkBars: List<CandleBar> = emptyList()
    ): InputCheckResult {
        val snapshotId = "snap_${symbol}_${decisionDate}_${UUID.randomUUID().toString().take(8)}"
        val fetchedAt = nowShanghai.withZoneSameInstant(AShareTradingCalendar.ZONE_SHANGHAI).format(ISO_OFFSET_FMT)
        val decisionDateStr = decisionDate.toString()

        // 1. 收盘校验（严禁在交易时段尚未收盘时生成当日正式日线决策）
        val isClosed = AShareTradingCalendar.isDailyDataClosed(decisionDate, nowShanghai)
        if (!isClosed) {
            val snapshot = DecisionInputSnapshot(
                snapshotId = snapshotId,
                symbol = symbol,
                name = stockName,
                exchange = exchange,
                decisionDate = decisionDateStr,
                dataAsOf = "$decisionDateStr 尚未收盘",
                fetchedAt = fetchedAt,
                marketStatus = "OPEN_OR_UNCLOSED",
                rawPrice = null,
                indicators = null,
                benchmarkContext = null,
                fundamentals = null,
                newsAndAnnouncements = null,
                dataQuality = DecisionDataQuality(
                    isComplete = false,
                    status = DataQualityStatus.DELAYED,
                    missingFields = listOf("当日收盘日线数据"),
                    warnings = listOf("A股 $decisionDateStr 尚未确认收盘（需 15:05 Asia/Shanghai 后），禁止生成正式日线决策。")
                )
            )
            return InputCheckResult.Blocked(
                snapshot = snapshot,
                status = DecisionValidationStatus.MARKET_NOT_CLOSED,
                reason = "当前交易日（$decisionDateStr）尚未确认收盘，暂不生成日线正式决策。"
            )
        }

        // 2. 严格防未来数据泄漏：只保留 <= decisionDate 的 K 线
        val filteredRaw = rawUnadjustedBars.filter { it.date <= decisionDateStr }
        val filteredAdj = adjustedBars.filter { it.date <= decisionDateStr }
        val filteredBench = benchmarkBars.filter { it.date <= decisionDateStr }

        val missingFields = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        if (filteredRaw.isEmpty()) {
            missingFields += "原始未复权日K线"
        }

        val rawOrderValid = isStrictlyAscendingAndPositive(filteredRaw)
        if (filteredRaw.isNotEmpty() && !rawOrderValid) {
            warnings += "原始日K线存在价格<=0、高低价倒挂或日期乱序/重复异常"
        }

        val latestRaw = filteredRaw.lastOrNull()
        val prevRaw = if (filteredRaw.size >= 2) filteredRaw[filteredRaw.size - 2] else null

        if (latestRaw != null && latestRaw.date != decisionDateStr) {
            warnings += "最新原始日K日期为 ${latestRaw.date}，落后于目标决策日 $decisionDateStr（可能停牌或数据源延迟）"
        }

        // 停牌检查：东方财富 f292 == 4 通常表示停牌，或最新交易日成交量为 0
        val isSuspended = tradingStatusCode == 4 || (latestRaw != null && latestRaw.volume <= 0L)
        if (isSuspended) {
            warnings += "标的可能处于停牌或当日零成交状态，无法形成有效交易判断"
        }

        val indicators = if (filteredAdj.isNotEmpty()) {
            TechnicalIndicatorCalculator.calculate(filteredAdj, isForwardAdjusted = true)
        } else {
            null
        }
        if (indicators == null) {
            missingFields += "前复权技术指标序列"
        } else if (indicators.barCount < 60) {
            warnings += "历史日K仅 ${indicators.barCount} 根（不足 60 根），MA60 与长周期区间分析受限"
        } else if (indicators.barCount < 250) {
            warnings += "历史日K为 ${indicators.barCount} 根（建议 250 根），超长周期参考有限"
        }

        // 总是诚实声明未接入的外部数据源
        missingFields += "财务基本面数据（V1 暂未接入）"
        missingFields += "公司公告与新闻数据（V1 暂未接入）"

        val benchmarkSnap = buildBenchmarkSnapshot(filteredBench)
        if (benchmarkSnap == null) {
            warnings += "沪深300 基准日线暂不可用，市场环境分析受限"
        }

        val priceSnap = latestRaw?.let { bar ->
            DecisionPriceSnapshot(
                tradeDate = bar.date,
                open = bar.open,
                high = bar.high,
                low = bar.low,
                close = bar.close,
                previousClose = prevRaw?.close,
                volume = bar.volume,
                turnoverYi = bar.turnover,
                changeRatePct = bar.changeRate.takeIf { !it.isNaN() },
                upperLimit = upperLimit.takeIf { !it.isNaN() && it > 0.0 },
                lowerLimit = lowerLimit.takeIf { !it.isNaN() && it > 0.0 },
                tradingStatusCode = tradingStatusCode,
                isRawUnadjusted = true
            )
        }

        val blockedReason = when {
            latestRaw == null -> "缺少原始未复权日K线数据，无法进行客观分析。"
            !rawOrderValid -> "原始日K线存在价格异常、高低倒挂或日期乱序/重复，已拦截分析。"
            isSuspended -> "标的处于停牌或当日零成交状态，返回数据不足。"
            indicators == null -> "前复权 K 线数据不足或异常，无法计算本地确定性技术指标。"
            else -> null
        }

        val qualityStatus = when {
            blockedReason != null && latestRaw == null -> DataQualityStatus.MISSING
            blockedReason != null -> DataQualityStatus.ABNORMAL
            latestRaw != null && latestRaw.date != decisionDateStr -> DataQualityStatus.DELAYED
            else -> DataQualityStatus.NORMAL
        }

        val snapshot = DecisionInputSnapshot(
            snapshotId = snapshotId,
            symbol = symbol,
            name = stockName,
            exchange = exchange,
            decisionDate = decisionDateStr,
            dataAsOf = "${latestRaw?.date ?: decisionDateStr} 15:00:00+08:00",
            fetchedAt = fetchedAt,
            marketStatus = "CLOSED",
            rawPrice = priceSnap,
            indicators = indicators,
            benchmarkContext = benchmarkSnap,
            fundamentals = null,
            newsAndAnnouncements = null,
            dataQuality = DecisionDataQuality(
                isComplete = blockedReason == null && qualityStatus == DataQualityStatus.NORMAL,
                status = qualityStatus,
                missingFields = missingFields.distinct(),
                warnings = warnings.distinct()
            )
        )

        return if (blockedReason != null) {
            InputCheckResult.Blocked(
                snapshot = snapshot,
                status = DecisionValidationStatus.DATA_INSUFFICIENT,
                reason = blockedReason
            )
        } else {
            InputCheckResult.Ready(snapshot)
        }
    }

    /**
     * 校验 AI 原始 JSON 输出，构造最终可落库的 [StockDecision]。
     * 任何格式错误、非法动作或虚构参考价都会被拦截并强制降级为 `INSUFFICIENT_DATA`（绝不进入模拟下单）。
     */
    fun validateAndBuildDecision(
        rawAiOutput: String,
        snapshot: DecisionInputSnapshot,
        modelId: String,
        promptVersion: String,
        tradingRuleVersion: String,
        triggerType: AnalysisTriggerType,
        rerunReason: String? = null,
        generatedAt: ZonedDateTime = AShareTradingCalendar.nowShanghai()
    ): StockDecision {
        val decisionId = "dec_${snapshot.symbol}_${snapshot.decisionDate}_${UUID.randomUUID().toString().take(8)}"
        val generatedAtStr = generatedAt.withZoneSameInstant(AShareTradingCalendar.ZONE_SHANGHAI).format(ISO_OFFSET_FMT)
        val generatedEpochMs = generatedAt.toInstant().toEpochMilli()
        val snapshotJson = DeepSeekParsers.json.encodeToString(snapshot)
        val expectedClose = snapshot.rawPrice?.close ?: 0.0
        val indicatorVersion = snapshot.indicators?.indicatorVersion ?: TechnicalIndicatorCalculator.INDICATOR_VERSION

        fun buildRejected(
            status: DecisionValidationStatus,
            errorMsg: String
        ): StockDecision = StockDecision(
            id = decisionId,
            symbol = snapshot.symbol,
            stockName = snapshot.name,
            decisionDate = snapshot.decisionDate,
            generatedAt = generatedAtStr,
            generatedEpochMs = generatedEpochMs,
            dataAsOf = snapshot.dataAsOf,
            action = DecisionAction.INSUFFICIENT_DATA,
            summary = "决策校验未通过：$errorMsg",
            referencePrice = expectedClose,
            supportingEvidence = emptyList(),
            contradictingEvidence = listOf(errorMsg),
            riskFactors = listOf("本次 AI 输出未通过本地结构/事实校验，已阻断进入模拟交易流程。"),
            dataSufficiency = DataSufficiency.INSUFFICIENT,
            missingData = snapshot.dataQuality.missingFields,
            limitations = listOf(errorMsg),
            dataStatus = DataQualityStatus.ABNORMAL,
            confidenceLabel = ConfidenceLabel.LOW,
            confidenceExplanation = "本地校验失败，不采信模型输出。",
            modelId = modelId,
            promptVersion = promptVersion,
            indicatorVersion = indicatorVersion,
            tradingRuleVersion = tradingRuleVersion,
            inputSnapshotId = snapshot.snapshotId,
            inputSnapshotJson = snapshotJson,
            rawOutputJson = rawAiOutput,
            validationStatus = status,
            errorMessage = errorMsg,
            triggerType = triggerType,
            isLatestForDate = true,
            rerunReason = rerunReason,
            enteredSimulationFlow = false
        )

        val cleaned = DeepSeekParsers.extractJsonObject(rawAiOutput)
        val parsed = runCatching {
            DeepSeekParsers.json.decodeFromString<RawDecisionJson>(cleaned)
        }.getOrNull() ?: return buildRejected(
            status = DecisionValidationStatus.INVALID_FORMAT,
            errorMsg = "AI 返回内容不是合法 JSON 结构"
        )

        // 1. 严格校验 action 枚举（严禁非法动作进入后续流程）
        val rawAction = parsed.action?.trim()?.uppercase()
        val action = DecisionAction.entries.firstOrNull { it.name == rawAction }
            ?: return buildRejected(
                status = DecisionValidationStatus.INVALID_FORMAT,
                errorMsg = "AI 返回了非法动作 '${parsed.action ?: "null"}'，仅允许 ${DecisionAction.entries.joinToString("/")}"
            )

        // 2. 严格校验 referencePrice 必须与输入原始未复权收盘价一致（防止编造价格）
        val reportedPrice = parsed.referencePrice
        if (reportedPrice == null || reportedPrice.isNaN() || reportedPrice.isInfinite() || reportedPrice <= 0.0) {
            return buildRejected(
                status = DecisionValidationStatus.INVALID_REFERENCE_PRICE,
                errorMsg = "AI 未提供有效参考价（预期未复权收盘价 ${format2(expectedClose)}）"
            )
        }
        if (expectedClose > 0.0) {
            val relDiff = abs(reportedPrice - expectedClose) / expectedClose
            if (relDiff > REFERENCE_PRICE_TOLERANCE) {
                return buildRejected(
                    status = DecisionValidationStatus.INVALID_REFERENCE_PRICE,
                    errorMsg = "AI 参考价 ${format2(reportedPrice)} 与真实未复权收盘价 ${format2(expectedClose)} 偏差过大，已拒绝"
                )
            }
        }

        // 3. 校验摘要与合规措辞
        val rawSummary = parsed.summary?.trim().orEmpty()
        if (rawSummary.isBlank()) {
            return buildRejected(
                status = DecisionValidationStatus.INVALID_FORMAT,
                errorMsg = "AI 缺少核心结论摘要（summary）"
            )
        }
        val safeSummary = sanitizeForbiddenPhrases(rawSummary)

        // 4. 持有周期、入场计划、风险计划、证据列表标准化
        val minDays = (parsed.timeHorizonTradingDays?.min ?: 5).coerceIn(1, 60)
        val maxDays = (parsed.timeHorizonTradingDays?.max ?: 20).coerceIn(minDays, 120)

        val entryType = EntryPlanType.entries.firstOrNull {
            it.name == parsed.entryPlan?.type?.trim()?.uppercase()
        } ?: if (action == DecisionAction.BUY) EntryPlanType.NEXT_SESSION_OPEN else EntryPlanType.NONE

        val entryPlan = DecisionEntryPlan(
            type = entryType,
            limitPrice = parsed.entryPlan?.limitPrice?.takeIf { !it.isNaN() && !it.isInfinite() && it > 0.0 },
            conditions = parsed.entryPlan?.conditions.orEmpty().map { sanitizeForbiddenPhrases(it.trim()) }.filter { it.isNotBlank() }.take(4)
        )

        val supporting = parsed.evidence?.supporting.orEmpty()
            .map { sanitizeForbiddenPhrases(it.trim()) }
            .filter { it.isNotBlank() }
            .distinct()
            .take(5)

        val contradicting = parsed.evidence?.contradicting.orEmpty()
            .map { sanitizeForbiddenPhrases(it.trim()) }
            .filter { it.isNotBlank() }
            .distinct()
            .take(5)
            .ifEmpty { listOf("当前仅基于公开量价与技术指标分析，未覆盖基本面与突发性公告风险。") }

        val riskFactors = parsed.riskPlan?.riskFactors.orEmpty()
            .map { sanitizeForbiddenPhrases(it.trim()) }
            .filter { it.isNotBlank() }
            .distinct()
            .take(5)
            .ifEmpty { listOf("市场风格切换及突发消息可能导致技术面形态失效，本结论不构成投资建议。") }

        val invalidation = parsed.riskPlan?.invalidationConditions.orEmpty()
            .map { sanitizeForbiddenPhrases(it.trim()) }
            .filter { it.isNotBlank() }
            .distinct()
            .take(4)

        val suggestedMaxPos = (parsed.riskPlan?.suggestedMaxPositionRatio ?: 0.0).coerceIn(0.0, 0.25)

        // 5. 数据充分度与强制缺失项声明
        val rawSufficiency = DataSufficiency.entries.firstOrNull {
            it.name == parsed.dataAssessment?.sufficiency?.trim()?.uppercase()
        } ?: when {
            action == DecisionAction.INSUFFICIENT_DATA -> DataSufficiency.INSUFFICIENT
            (snapshot.indicators?.barCount ?: 0) < 60 -> DataSufficiency.LOW
            else -> DataSufficiency.MEDIUM
        }
        // V1 无基本面与公告数据，最高数据充分度保守封顶为 MEDIUM（不可宣称完整基本面 HIGH）
        val cappedSufficiency = if (rawSufficiency == DataSufficiency.HIGH &&
            snapshot.fundamentals == null && snapshot.newsAndAnnouncements == null
        ) {
            DataSufficiency.MEDIUM
        } else {
            rawSufficiency
        }

        val mandatoryMissing = buildList {
            if (snapshot.fundamentals == null) add("财务基本面数据（未纳入分析）")
            if (snapshot.newsAndAnnouncements == null) add("公司公告与新闻数据（未纳入分析）")
            if (snapshot.benchmarkContext == null) add("沪深300基准行情")
        }
        val mergedMissing = (parsed.dataAssessment?.missingData.orEmpty().map { it.trim() } + mandatoryMissing)
            .filter { it.isNotBlank() }
            .distinct()

        val mergedLimitations = (parsed.dataAssessment?.limitations.orEmpty().map { it.trim() } +
            snapshot.dataQuality.warnings +
            "当前定位为「技术面 + 市场环境」分析，非完整基本面研究，也不构成投资建议。")
            .filter { it.isNotBlank() }
            .distinct()
            .take(5)

        val confidenceLabel = ConfidenceLabel.entries.firstOrNull {
            it.name == parsed.confidenceLabel?.trim()?.uppercase()
        } ?: ConfidenceLabel.LOW

        val confidenceExplanation = parsed.confidenceExplanation?.trim()
            ?.takeIf { it.isNotBlank() }
            ?.let(::sanitizeForbiddenPhrases)
            ?: "该判断等级仅反映当前技术面与量价证据的一致程度，并非经过历史校准的统计胜率。"

        return StockDecision(
            id = decisionId,
            symbol = snapshot.symbol,
            stockName = snapshot.name,
            decisionDate = snapshot.decisionDate,
            generatedAt = generatedAtStr,
            generatedEpochMs = generatedEpochMs,
            dataAsOf = snapshot.dataAsOf,
            action = action,
            summary = safeSummary,
            referencePrice = expectedClose, // 落库统一以核验通过的原始未复权收盘价为准
            horizonMinDays = minDays,
            horizonMaxDays = maxDays,
            entryPlan = entryPlan,
            invalidationConditions = invalidation,
            riskFactors = riskFactors,
            suggestedMaxPositionRatio = if (action == DecisionAction.BUY) suggestedMaxPos else 0.0,
            supportingEvidence = supporting,
            contradictingEvidence = contradicting,
            dataSufficiency = cappedSufficiency,
            missingData = mergedMissing,
            limitations = mergedLimitations,
            dataStatus = snapshot.dataQuality.status,
            confidenceLabel = confidenceLabel,
            confidenceExplanation = confidenceExplanation,
            modelId = modelId,
            promptVersion = promptVersion,
            indicatorVersion = indicatorVersion,
            tradingRuleVersion = tradingRuleVersion,
            inputSnapshotId = snapshot.snapshotId,
            inputSnapshotJson = snapshotJson,
            rawOutputJson = rawAiOutput,
            validationStatus = DecisionValidationStatus.VALID,
            errorMessage = null,
            triggerType = triggerType,
            isLatestForDate = true,
            rerunReason = rerunReason,
            enteredSimulationFlow = false
        )
    }

    fun buildBlockedDecision(
        blocked: InputCheckResult.Blocked,
        modelId: String,
        promptVersion: String,
        tradingRuleVersion: String,
        triggerType: AnalysisTriggerType,
        rerunReason: String? = null,
        generatedAt: ZonedDateTime = AShareTradingCalendar.nowShanghai()
    ): StockDecision {
        val snap = blocked.snapshot
        val generatedAtStr = generatedAt.withZoneSameInstant(AShareTradingCalendar.ZONE_SHANGHAI).format(ISO_OFFSET_FMT)
        return StockDecision(
            id = "dec_${snap.symbol}_${snap.decisionDate}_${UUID.randomUUID().toString().take(8)}",
            symbol = snap.symbol,
            stockName = snap.name,
            decisionDate = snap.decisionDate,
            generatedAt = generatedAtStr,
            generatedEpochMs = generatedAt.toInstant().toEpochMilli(),
            dataAsOf = snap.dataAsOf,
            action = DecisionAction.INSUFFICIENT_DATA,
            summary = blocked.reason,
            referencePrice = snap.rawPrice?.close ?: 0.0,
            supportingEvidence = emptyList(),
            contradictingEvidence = listOf(blocked.reason),
            riskFactors = listOf("输入数据未满足正式日线决策前提，已中止分析。"),
            dataSufficiency = DataSufficiency.INSUFFICIENT,
            missingData = snap.dataQuality.missingFields,
            limitations = (snap.dataQuality.warnings + blocked.reason).distinct(),
            dataStatus = snap.dataQuality.status,
            confidenceLabel = ConfidenceLabel.LOW,
            confidenceExplanation = "因数据未收盘或不完整，未生成交易建议。",
            modelId = modelId,
            promptVersion = promptVersion,
            indicatorVersion = snap.indicators?.indicatorVersion ?: TechnicalIndicatorCalculator.INDICATOR_VERSION,
            tradingRuleVersion = tradingRuleVersion,
            inputSnapshotId = snap.snapshotId,
            inputSnapshotJson = DeepSeekParsers.json.encodeToString(snap),
            rawOutputJson = "",
            validationStatus = blocked.status,
            errorMessage = blocked.reason,
            triggerType = triggerType,
            isLatestForDate = true,
            rerunReason = rerunReason,
            enteredSimulationFlow = false
        )
    }

    fun buildRequestFailedDecision(
        snapshot: DecisionInputSnapshot,
        errorReason: String,
        modelId: String,
        promptVersion: String,
        tradingRuleVersion: String,
        triggerType: AnalysisTriggerType,
        rerunReason: String? = null,
        generatedAt: ZonedDateTime = AShareTradingCalendar.nowShanghai()
    ): StockDecision {
        val generatedAtStr = generatedAt.withZoneSameInstant(AShareTradingCalendar.ZONE_SHANGHAI).format(ISO_OFFSET_FMT)
        return StockDecision(
            id = "dec_${snapshot.symbol}_${snapshot.decisionDate}_${UUID.randomUUID().toString().take(8)}",
            symbol = snapshot.symbol,
            stockName = snapshot.name,
            decisionDate = snapshot.decisionDate,
            generatedAt = generatedAtStr,
            generatedEpochMs = generatedAt.toInstant().toEpochMilli(),
            dataAsOf = snapshot.dataAsOf,
            action = DecisionAction.INSUFFICIENT_DATA,
            summary = "AI 分析未能完成：$errorReason",
            referencePrice = snapshot.rawPrice?.close ?: 0.0,
            supportingEvidence = emptyList(),
            contradictingEvidence = listOf(errorReason),
            riskFactors = listOf("本次未能收到有效 AI 决策响应，不产生模拟交易指令。"),
            dataSufficiency = DataSufficiency.INSUFFICIENT,
            missingData = snapshot.dataQuality.missingFields,
            limitations = listOf(errorReason),
            dataStatus = snapshot.dataQuality.status,
            confidenceLabel = ConfidenceLabel.LOW,
            confidenceExplanation = "AI 请求失败。",
            modelId = modelId,
            promptVersion = promptVersion,
            indicatorVersion = snapshot.indicators?.indicatorVersion ?: TechnicalIndicatorCalculator.INDICATOR_VERSION,
            tradingRuleVersion = tradingRuleVersion,
            inputSnapshotId = snapshot.snapshotId,
            inputSnapshotJson = DeepSeekParsers.json.encodeToString(snapshot),
            rawOutputJson = "",
            validationStatus = DecisionValidationStatus.AI_REQUEST_FAILED,
            errorMessage = errorReason,
            triggerType = triggerType,
            isLatestForDate = true,
            rerunReason = rerunReason,
            enteredSimulationFlow = false
        )
    }

    private fun isStrictlyAscendingAndPositive(bars: List<CandleBar>): Boolean {
        for (i in bars.indices) {
            val b = bars[i]
            if (b.open <= 0.0 || b.high <= 0.0 || b.low <= 0.0 || b.close <= 0.0) return false
            if (b.high < b.low) return false
            if (i > 0 && b.date <= bars[i - 1].date) return false
        }
        return true
    }

    private fun buildBenchmarkSnapshot(bars: List<CandleBar>): BenchmarkSnapshot? {
        if (bars.isEmpty() || !isStrictlyAscendingAndPositive(bars)) return null
        val ind = TechnicalIndicatorCalculator.calculate(bars, isForwardAdjusted = false) ?: return null
        val last = bars.last()
        return BenchmarkSnapshot(
            tradeDate = last.date,
            close = last.close,
            changeRatePct = last.changeRate.takeIf { !it.isNaN() },
            return5dPct = ind.return5dPct,
            return20dPct = ind.return20dPct,
            ma20 = ind.ma20,
            ma60 = ind.ma60
        )
    }

    private fun sanitizeForbiddenPhrases(text: String): String {
        var result = text
        for (phrase in FORBIDDEN_PROMISE_PHRASES) {
            if (result.contains(phrase)) {
                result = result.replace(phrase, "谨慎关注")
            }
        }
        return result
    }

    private fun format2(value: Double): String = String.format(java.util.Locale.US, "%.2f", value)
}
