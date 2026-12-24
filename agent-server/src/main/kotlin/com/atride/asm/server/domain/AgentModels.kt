package com.atride.asm.server.domain

import kotlinx.serialization.Serializable

@Serializable
enum class AnalysisRunStatus {
    PENDING,
    RUNNING,
    COMPLETED,
    FAILED,
    INCOMPLETE,
    LIMIT_EXCEEDED
}

@Serializable
enum class ToolTraceStatus {
    SUCCESS,
    FAILED,
    TIMEOUT,
    REJECTED
}

@Serializable
enum class DecisionAction {
    BUY,
    HOLD,
    REDUCE,
    SELL,
    WATCH,
    INSUFFICIENT_DATA
}

@Serializable
enum class EntryPlanType {
    NEXT_SESSION_OPEN,
    CONDITIONAL_LIMIT,
    NONE
}

@Serializable
enum class DataSufficiency {
    HIGH,
    MEDIUM,
    LOW,
    INSUFFICIENT
}

@Serializable
enum class ConfidenceLabel {
    HIGH,
    MEDIUM,
    LOW
}

@Serializable
enum class DataQualityStatus {
    NORMAL,
    DELAYED,
    MISSING,
    ABNORMAL
}

@Serializable
enum class AnalysisTriggerType {
    DAILY_AUTO,
    USER_MANUAL,
    RETRY
}

@Serializable
enum class DecisionValidationStatus {
    VALID,
    MARKET_NOT_CLOSED,
    DATA_INSUFFICIENT,
    AI_REQUEST_FAILED,
    INVALID_FORMAT,
    INVALID_REFERENCE_PRICE,
    TOOL_EVIDENCE_MISSING
}

@Serializable
data class MarketSnapshotData(
    val symbol: String,
    val name: String,
    val exchange: String,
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
    val isSuspended: Boolean = false,
    val isRawUnadjusted: Boolean = true,
    val dataAsOf: String,
    val fetchedAt: String,
    val dataSource: String = "东方财富公开行情",
    val dataQuality: DataQualityStatus = DataQualityStatus.NORMAL,
    val warnings: List<String> = emptyList(),
    val liveIntradayPrice: Double? = null,
    val liveIntradayOpen: Double? = null,
    val liveIntradayChangePct: Double? = null,
    val liveQuoteTime: String? = null,
    val liveSessionLabel: String? = null
)

@Serializable
data class BenchmarkContextData(
    val name: String = "沪深300",
    val secId: String = "1.000300",
    val tradeDate: String,
    val close: Double,
    val changeRatePct: Double? = null,
    val return5dPct: Double? = null,
    val return20dPct: Double? = null,
    val ma20: Double? = null,
    val ma60: Double? = null,
    val dataAsOf: String,
    val dataSource: String = "东方财富公开行情",
    val regime: String? = null,
    val regimeLabel: String? = null,
    val trendScore: Int? = null,
    val suggestedMaxPositionPct: Int? = null,
    val regimeGuidance: String? = null
)

@Serializable
data class DecisionEntryPlan(
    val type: EntryPlanType = EntryPlanType.NONE,
    val limitPrice: Double? = null,
    val requestedShares: Int? = null,
    val conditions: List<String> = emptyList()
)

/**
 * 服务端 SSOT：单次异步 Agent 分析任务记录。
 */
@Serializable
data class AnalysisRunRecord(
    val id: String,
    val symbol: String,
    val stockName: String,
    val tradeDate: String,
    val portfolioId: String? = null,
    val triggerType: AnalysisTriggerType = AnalysisTriggerType.USER_MANUAL,
    val status: AnalysisRunStatus = AnalysisRunStatus.PENDING,
    val agentId: String = "stock-research-agent-v1",
    val modelId: String = "deepseek-flash",
    val promptVersion: String = AgentVersions.PROMPT_VERSION,
    val toolSchemaVersion: String = AgentVersions.TOOL_SCHEMA_VERSION,
    val strategyVersion: String = AgentVersions.STRATEGY_VERSION,
    val startedAt: String,
    val completedAt: String? = null,
    val durationMs: Long = 0L,
    val iterationCount: Int = 0,
    val toolCallCount: Int = 0,
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
    val totalTokens: Int = 0,
    val costEstimateCny: Double = 0.0,
    val costEstimateUsd: Double = 0.0,
    val resultDecisionId: String? = null,
    val errorCode: String? = null,
    val errorMessage: String? = null,
    val idempotencyKey: String,
    val rerunReason: String? = null,
    val enableThinking: Boolean? = null,
    val reasoningEffort: String? = null,
    val resolvedModelId: String? = null,
    val experimentGroupId: String? = null,
    val experimentArm: String? = null
)

/**
 * 服务端 SSOT：单次工具调用轨迹（参数脱敏，仅保存必要摘要，不保存 API Key 或超大原始数组）。
 */
@Serializable
data class AgentToolTraceRecord(
    val id: String,
    val analysisRunId: String,
    val sequence: Int,
    val toolName: String,
    val inputSummaryJson: String,
    val outputSummaryJson: String? = null,
    val status: ToolTraceStatus,
    val startedAt: String,
    val completedAt: String? = null,
    val durationMs: Long = 0L,
    val errorCode: String? = null,
    val dataAsOf: String? = null,
    val dataSource: String? = null
)

/**
 * 服务端 SSOT：冻结保存当次决策实际使用的时点行情与指标快照，严禁事后回填覆盖。
 */
@Serializable
data class DecisionInputSnapshotRecord(
    val id: String,
    val analysisRunId: String,
    val symbol: String,
    val tradeDate: String,
    val dataAsOf: String,
    val fetchedAt: String,
    val rawMarketSnapshotJson: String? = null,
    val dailyBarsRange: String? = null,
    val indicatorSnapshotJson: String? = null,
    val benchmarkSnapshotJson: String? = null,
    val dataSourcesUsed: List<String> = emptyList(),
    val unavailableSources: List<String> = AgentVersions.PHASE1_UNAVAILABLE_SOURCES,
    val dataQualityJson: String = "{}",
    val createdAt: String
)

/**
 * 服务端 SSOT：正式结构化 AI 决策记录（含 v1.0 与 v1.1 全部追踪字段，Phase 1 固定 analysisScope = TECHNICAL_ONLY）。
 */
@Serializable
data class StockDecisionRecord(
    val id: String,
    val analysisRunId: String,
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
    val modelId: String,
    val promptVersion: String,
    val indicatorVersion: String,
    val toolSchemaVersion: String,
    val strategyVersion: String,
    val tradingRuleVersion: String = AgentVersions.TRADING_RULE_VERSION,
    val inputSnapshotId: String,
    val rawOutputJson: String,
    val validationStatus: DecisionValidationStatus,
    val errorMessage: String? = null,
    val triggerType: AnalysisTriggerType,
    val isLatestForDate: Boolean = true,
    val rerunReason: String? = null,
    val enteredSimulationFlow: Boolean = false,
    // v1.1 Agent 扩展字段
    val toolTraceIds: List<String> = emptyList(),
    val dataSourcesUsed: List<String> = emptyList(),
    val unavailableSources: List<String> = AgentVersions.PHASE1_UNAVAILABLE_SOURCES,
    val analysisScope: String = AgentVersions.PHASE1_ANALYSIS_SCOPE,
    val completionStatus: String = "COMPLETED",
    val enableThinking: Boolean? = null,
    val reasoningEffort: String? = null,
    val resolvedModelId: String? = null,
    val experimentGroupId: String? = null,
    val experimentArm: String? = null
) {
    val isValidForSimulation: Boolean
        get() = validationStatus == DecisionValidationStatus.VALID &&
            (action == DecisionAction.BUY || action == DecisionAction.SELL || action == DecisionAction.REDUCE) &&
            referencePrice > 0.0
}

object AgentVersions {
    const val AGENT_ID = "stock-research-agent-koog-v1"
    const val PROMPT_VERSION = "PROMPT_AUTONOMOUS_FREE_V2_2026_12"
    const val TOOL_SCHEMA_VERSION = "TOOLS_V3_READONLY_10"
    const val STRATEGY_VERSION = "STRATEGY_AUTONOMOUS_FREE_V2"
    const val TRADING_RULE_VERSION = "CN_A_2026_07"
    const val PHASE1_ANALYSIS_SCOPE = "TECHNICAL_ONLY"
    const val PHASE2_ANALYSIS_SCOPE_WITH_ANNOUNCEMENTS = "TECH_AND_ANNOUNCEMENTS"
    const val PHASE2_ANALYSIS_SCOPE_WITH_FUNDAMENTALS = "TECH_AND_FUNDAMENTALS"
    const val PHASE2_ANALYSIS_SCOPE_FULL = "TECH_ANNOUNCEMENTS_AND_FUNDAMENTALS"
    val PHASE1_UNAVAILABLE_SOURCES = listOf("fundamentals", "announcements", "news")
}

// =====================================================================
// REST API DTOs
// =====================================================================

@Serializable
data class CreateAnalysisRunRequest(
    val symbol: String,
    val stockName: String = "",
    val secId: String = "",
    val tradeDate: String? = null,
    val triggerType: AnalysisTriggerType = AnalysisTriggerType.USER_MANUAL,
    val rerunReason: String? = null,
    val portfolioId: String? = null
)

@Serializable
data class AnalysisRunDetailResponse(
    val run: AnalysisRunRecord,
    val toolTraces: List<AgentToolTraceRecord> = emptyList(),
    val decision: StockDecisionRecord? = null,
    val inputSnapshot: DecisionInputSnapshotRecord? = null,
    val wasIdempotentHit: Boolean = false
)

@Serializable
data class SymbolDecisionsResponse(
    val symbol: String,
    val decisions: List<StockDecisionRecord> = emptyList(),
    val latestRun: AnalysisRunDetailResponse? = null
)

@Serializable
data class LatestDecisionsResponse(
    val decisions: Map<String, StockDecisionRecord> = emptyMap()
)

@Serializable
data class HealthResponse(
    val status: String = "ok",
    val runtime: String = "koog-1.4.0",
    val analysisScope: String = AgentVersions.PHASE1_ANALYSIS_SCOPE,
    val registeredTools: List<String>,
    val hasServerApiKey: Boolean,
    val defaultModel: String
)
