package com.atride.asm.core.model

import androidx.compose.runtime.Immutable
import com.atride.asm.core.indicator.TechnicalIndicatorSnapshot
import kotlinx.serialization.Serializable

/**
 * AI 投资决策动作枚举（固定白名单，禁止模型自造动作）。
 */
@Serializable
enum class DecisionAction(val uiLabel: String) {
    BUY("买入候选"),
    HOLD("持有"),
    REDUCE("减仓"),
    SELL("卖出"),
    WATCH("观望"),
    INSUFFICIENT_DATA("数据不足");

    val isActionableTradeIntent: Boolean
        get() = this == BUY || this == SELL || this == REDUCE
}

@Serializable
enum class EntryPlanType(val uiLabel: String) {
    NEXT_SESSION_OPEN("下一交易日开盘"),
    CONDITIONAL_LIMIT("条件限价观察"),
    NONE("不适用")
}

@Serializable
enum class DataSufficiency(val uiLabel: String) {
    HIGH("充分"),
    MEDIUM("中等"),
    LOW("偏少"),
    INSUFFICIENT("不足")
}

@Serializable
enum class ConfidenceLabel(val uiLabel: String) {
    HIGH("高（非统计概率）"),
    MEDIUM("中（非统计概率）"),
    LOW("低（非统计概率）")
}

@Serializable
enum class DataQualityStatus(val uiLabel: String) {
    NORMAL("正常"),
    DELAYED("延迟"),
    MISSING("缺失"),
    ABNORMAL("异常")
}

@Serializable
enum class AnalysisTriggerType(val uiLabel: String) {
    DAILY_AUTO("每日收盘自动"),
    USER_MANUAL("手动触发"),
    BACKFILL("历史补算")
}

@Serializable
enum class DecisionValidationStatus(val uiLabel: String) {
    VALID("校验通过"),
    MARKET_NOT_CLOSED("行情尚未收盘"),
    DATA_INSUFFICIENT("数据不足"),
    AI_REQUEST_FAILED("AI 请求失败"),
    INVALID_FORMAT("AI 输出格式异常"),
    INVALID_REFERENCE_PRICE("参考价核验失败"),
    TOOL_EVIDENCE_MISSING("缺少工具核验证据")
}

@Serializable
enum class AgentRunStatus(val uiLabel: String) {
    PENDING("排队中"),
    RUNNING("Agent 分析中"),
    COMPLETED("已完成"),
    FAILED("执行失败"),
    INCOMPLETE("未完成/超时"),
    LIMIT_EXCEEDED("超出预算上限");

    val isTerminal: Boolean
        get() = this == COMPLETED || this == FAILED || this == INCOMPLETE || this == LIMIT_EXCEEDED
}

@Immutable
@Serializable
data class AgentToolTraceItem(
    val id: String,
    val analysisRunId: String,
    val sequence: Int,
    val toolName: String,
    val inputSummaryJson: String = "{}",
    val outputSummaryJson: String? = null,
    val status: String = "SUCCESS",
    val startedAt: String = "",
    val completedAt: String? = null,
    val durationMs: Long = 0L,
    val errorCode: String? = null,
    val dataAsOf: String? = null,
    val dataSource: String? = null
)

@Immutable
@Serializable
data class AgentRunSummary(
    val id: String,
    val symbol: String,
    val stockName: String = "",
    val tradeDate: String = "",
    val status: AgentRunStatus = AgentRunStatus.PENDING,
    val agentId: String = "",
    val modelId: String = "",
    val promptVersion: String = "",
    val toolSchemaVersion: String = "",
    val strategyVersion: String = "",
    val startedAt: String = "",
    val completedAt: String? = null,
    val durationMs: Long = 0L,
    val iterationCount: Int = 0,
    val toolCallCount: Int = 0,
    val totalTokens: Int = 0,
    val costEstimateCny: Double = 0.0,
    val costEstimateUsd: Double = 0.0,
    val resultDecisionId: String? = null,
    val errorCode: String? = null,
    val errorMessage: String? = null,
    val toolTraces: List<AgentToolTraceItem> = emptyList(),
    val wasIdempotentHit: Boolean = false
)

@Immutable
@Serializable
data class DecisionEntryPlan(
    val type: EntryPlanType = EntryPlanType.NONE,
    val limitPrice: Double? = null,
    val conditions: List<String> = emptyList()
)

@Immutable
@Serializable
data class DecisionPriceSnapshot(
    val tradeDate: String,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val previousClose: Double? = null,
    val volume: Long,
    val turnoverYi: Double,
    val changeRatePct: Double? = null,
    val upperLimit: Double? = null,
    val lowerLimit: Double? = null,
    val tradingStatusCode: Int = 0,
    val isRawUnadjusted: Boolean = true
)

@Immutable
@Serializable
data class BenchmarkSnapshot(
    val name: String = "沪深300",
    val secId: String = "1.000300",
    val tradeDate: String,
    val close: Double,
    val changeRatePct: Double? = null,
    val return5dPct: Double? = null,
    val return20dPct: Double? = null,
    val ma20: Double? = null,
    val ma60: Double? = null
)

@Immutable
@Serializable
data class DecisionDataQuality(
    val isComplete: Boolean,
    val status: DataQualityStatus,
    val missingFields: List<String> = emptyList(),
    val warnings: List<String> = emptyList()
)

/**
 * 单次 AI 决策的完整可追溯输入快照。
 *
 * 严格区分：
 * - [rawPrice] 为原始未复权日线价格（用于参考价核验及后续模拟成交）；
 * - [indicators] 基于前复权日 K 线由本地确定性代码计算；
 * - [fundamentals] 与 [newsAndAnnouncements] 在无可靠数据源时恒为 null。
 */
@Immutable
@Serializable
data class DecisionInputSnapshot(
    val snapshotId: String,
    val symbol: String,
    val name: String,
    val exchange: String,
    val decisionDate: String,
    val dataAsOf: String,
    val fetchedAt: String,
    val dataSource: String = "东方财富公开行情",
    val marketStatus: String,
    val rawPrice: DecisionPriceSnapshot?,
    val indicators: TechnicalIndicatorSnapshot?,
    val benchmarkContext: BenchmarkSnapshot? = null,
    val fundamentals: String? = null,
    val newsAndAnnouncements: String? = null,
    val dataQuality: DecisionDataQuality
)

/**
 * 可持久化、可追溯、可版本对比的结构化投资决策记录。
 */
@Immutable
@Serializable
data class StockDecision(
    val id: String,
    val portfolioId: String? = null,
    val symbol: String,
    val stockName: String,
    val decisionDate: String,
    val generatedAt: String,
    val generatedEpochMs: Long,
    val dataAsOf: String,
    val action: DecisionAction,
    val summary: String,
    val referencePrice: Double,
    val horizonMinDays: Int = 5,
    val horizonMaxDays: Int = 20,
    val entryPlan: DecisionEntryPlan = DecisionEntryPlan(),
    val invalidationConditions: List<String> = emptyList(),
    val riskFactors: List<String> = emptyList(),
    val suggestedMaxPositionRatio: Double = 0.0,
    val supportingEvidence: List<String> = emptyList(),
    val contradictingEvidence: List<String> = emptyList(),
    val dataSufficiency: DataSufficiency = DataSufficiency.INSUFFICIENT,
    val missingData: List<String> = emptyList(),
    val limitations: List<String> = emptyList(),
    val dataStatus: DataQualityStatus = DataQualityStatus.NORMAL,
    val confidenceLabel: ConfidenceLabel = ConfidenceLabel.LOW,
    val confidenceExplanation: String = "",
    val modelId: String = "",
    val promptVersion: String = "",
    val indicatorVersion: String = "",
    val tradingRuleVersion: String = "",
    val inputSnapshotId: String = "",
    val inputSnapshotJson: String = "",
    val rawOutputJson: String = "",
    val validationStatus: DecisionValidationStatus = DecisionValidationStatus.VALID,
    val errorMessage: String? = null,
    val triggerType: AnalysisTriggerType = AnalysisTriggerType.USER_MANUAL,
    val isLatestForDate: Boolean = true,
    val rerunReason: String? = null,
    val enteredSimulationFlow: Boolean = false,
    // v1.1 Agent 扩展字段
    val analysisRunId: String = "",
    val toolTraceIds: List<String> = emptyList(),
    val dataSourcesUsed: List<String> = emptyList(),
    val unavailableSources: List<String> = listOf("fundamentals", "announcements", "news"),
    val analysisScope: String = "TECHNICAL_ONLY",
    val completionStatus: String = "COMPLETED",
    val toolSchemaVersion: String = "",
    val strategyVersion: String = ""
) {
    val isValidForSimulation: Boolean
        get() = validationStatus == DecisionValidationStatus.VALID &&
            action.isActionableTradeIntent &&
            referencePrice > 0.0
}
