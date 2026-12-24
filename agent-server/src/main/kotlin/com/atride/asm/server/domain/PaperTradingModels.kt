package com.atride.asm.server.domain

import kotlinx.serialization.Serializable

// =====================================================================
// Phase 2: 服务端自选股同步、批量并发任务 & 定时调度模型
// =====================================================================

@Serializable
data class WatchlistStockRecord(
    val symbol: String,
    val stockName: String,
    val secId: String = "",
    val market: String = "A_SHARE",
    val enabled: Boolean = true,
    val updatedAt: String = ""
)

@Serializable
data class SyncWatchlistRequest(
    val stocks: List<WatchlistStockRecord>
)

@Serializable
data class WatchlistResponse(
    val stocks: List<WatchlistStockRecord> = emptyList(),
    val aShareCount: Int = 0
)

@Serializable
enum class BatchRunStatus {
    RUNNING,
    COMPLETED,
    PARTIAL_FAILED,
    FAILED
}

@Serializable
data class CreateBatchAnalysisRequest(
    val stocks: List<WatchlistStockRecord> = emptyList(),
    val tradeDate: String? = null,
    val triggerType: AnalysisTriggerType = AnalysisTriggerType.DAILY_AUTO,
    val portfolioId: String? = null
)

@Serializable
data class AnalysisBatchRecord(
    val id: String,
    val tradeDate: String,
    val triggerType: AnalysisTriggerType = AnalysisTriggerType.DAILY_AUTO,
    val status: BatchRunStatus = BatchRunStatus.RUNNING,
    val totalTargetCount: Int = 0,
    val skippedNonAShareCount: Int = 0,
    val runIds: List<String> = emptyList(),
    val startedAt: String,
    val completedAt: String? = null,
    val summaryMessage: String? = null
)

@Serializable
data class BatchRunDetailResponse(
    val batch: AnalysisBatchRecord,
    val runs: List<AnalysisRunRecord> = emptyList(),
    val completedCount: Int = 0,
    val runningOrPendingCount: Int = 0,
    val failedCount: Int = 0,
    val idempotentCount: Int = 0,
    val signalBreakdown: Map<String, Int> = emptyMap()
)

@Serializable
data class SchedulerStatusResponse(
    val enabled: Boolean,
    val nowShanghai: String,
    val isTradingDayToday: Boolean,
    val latestClosedTradeDate: String,
    val syncedAShareWatchlistCount: Int,
    val hasServerApiKey: Boolean,
    val unattendedLlmAutoRunReady: Boolean,
    val lastOpenSettlementDate: String? = null,
    val lastPostCloseBatchDate: String? = null,
    val lastValuationDate: String? = null,
    val lastSchedulerNote: String = ""
)

// =====================================================================
// Phase 3: 模拟账户、风控配置、2026 A 股规则、订单与成交模型
// =====================================================================

@Serializable
enum class PortfolioMode {
    AUTO_SIMULATION,
    ADVICE_ONLY
}

@Serializable
enum class PortfolioStatus {
    ACTIVE,
    PAUSED,
    RESET
}

@Serializable
enum class PromptProfileId(val displayName: String) {
    AUTONOMOUS_FREE("自主探索型（目标与边界）"),
    DEFENSIVE_CONSERVATIVE("保守防守型（低回撤对照）"),
    STRUCTURED_BALANCED("结构化均衡型（规则对照）"),
    QUANT_MULTIFACTOR("量化多因子型（纯规则 · 0 Token）");

    val isQuantRuleBased: Boolean
        get() = this == QUANT_MULTIFACTOR
}

@Serializable
enum class QuantStrategyPreset(val displayName: String) {
    CONSERVATIVE("稳健低换手"),
    BALANCED("均衡默认"),
    RESPONSIVE("灵敏趋势")
}

@Serializable
data class QuantStrategyConfig(
    val preset: QuantStrategyPreset = QuantStrategyPreset.BALANCED,
    val stopLossPct: Double = 7.5,
    val trailingTriggerPct: Double = 12.0,
    val trailingDrawdownPct: Double = 6.0,
    val minHoldTradingDays: Int = 5,
    val rotationScoreGap: Double = 15.0,
    val enableTrendExit: Boolean = true
) {
    fun normalized(): QuantStrategyConfig = copy(
        stopLossPct = stopLossPct.coerceIn(3.0, 20.0),
        trailingTriggerPct = trailingTriggerPct.coerceIn(5.0, 40.0),
        trailingDrawdownPct = trailingDrawdownPct.coerceIn(2.0, 15.0),
        minHoldTradingDays = minHoldTradingDays.coerceIn(1, 20),
        rotationScoreGap = rotationScoreGap.coerceIn(5.0, 35.0)
    )

    companion object {
        fun forPreset(preset: QuantStrategyPreset): QuantStrategyConfig = when (preset) {
            QuantStrategyPreset.CONSERVATIVE -> QuantStrategyConfig(
                preset = preset,
                stopLossPct = 6.0,
                trailingTriggerPct = 10.0,
                trailingDrawdownPct = 5.0,
                minHoldTradingDays = 8,
                rotationScoreGap = 20.0,
                enableTrendExit = true
            )
            QuantStrategyPreset.BALANCED -> QuantStrategyConfig(preset = preset)
            QuantStrategyPreset.RESPONSIVE -> QuantStrategyConfig(
                preset = preset,
                stopLossPct = 8.5,
                trailingTriggerPct = 10.0,
                trailingDrawdownPct = 5.0,
                minHoldTradingDays = 3,
                rotationScoreGap = 10.0,
                enableTrendExit = true
            )
        }
    }
}

@Serializable
data class PaperRiskConfig(
    val maxSingleStockRatio: Double = 1.0,
    val maxTotalPositionRatio: Double = 1.0,
    val minCashReserveRatio: Double = 0.0,
    val maxHoldingCount: Int = 50,
    val maxSingleOrderRatio: Double = 1.0,
    val reduceSellRatio: Double = 0.50,
    val orderValidTradingDays: Int = 3,
    val configVersion: String = "RISK_V2_CASH_BOUNDARY_2026_12"
)

@Serializable
data class FeeAndSlippageConfig(
    val slippageRate: Double = 0.001,        // 10 bps (0.10%)
    val commissionRate: Double = 0.00025,    // 万 2.5（双边）
    val minCommissionCny: Double = 5.0,      // 单笔最低佣金 5 元
    val stampDutyRate: Double = 0.0005,      // 印花税 0.05%（仅卖出，现行标准）
    val transferFeeRate: Double = 0.00001,   // 过户费万 0.1（双边）
    val maxVolumeParticipationRate: Double = 0.05, // V1 流动性参与率上限（单日市场成交量的 5%，超出触发部分成交）
    val conservativeLimitTouch: Boolean = true,    // V1 限价仅触价未击穿时保守不成交
    val feeConfigVersion: String = "FEE_CN_A_V1_2026",
    val slippageConfigVersion: String = "SLIP_V1_10BPS",
    val feeSourceNote: String = "默认假设：佣金万2.5最低5元、卖出印花税0.05%、过户费0.001%、滑点0.10%、成交量参与率上限5%（触价未击穿保守不成交）"
)

@Serializable
data class PaperPortfolioRecord(
    val id: String,
    val name: String = "AI 模拟账户（默认 5 万元）",
    val baseCurrency: String = "CNY",
    val initialCash: Double = 50_000.0,
    val cashBalance: Double = 50_000.0,
    val frozenCash: Double = 0.0,
    val positionMarketValue: Double = 0.0,
    val totalAsset: Double = 50_000.0,
    val realizedPnl: Double = 0.0,
    val unrealizedPnl: Double = 0.0,
    val totalFeesPaid: Double = 0.0,
    val mode: PortfolioMode = PortfolioMode.AUTO_SIMULATION,
    val status: PortfolioStatus = PortfolioStatus.ACTIVE,
    val promptProfileId: PromptProfileId = PromptProfileId.AUTONOMOUS_FREE,
    val customStrategyDirective: String = "",
    val llmProfileId: String? = null,
    val quantConfig: QuantStrategyConfig = QuantStrategyConfig(),
    val riskConfig: PaperRiskConfig = PaperRiskConfig(),
    val feeConfig: FeeAndSlippageConfig = FeeAndSlippageConfig(),
    val tradingRuleVersion: String = AgentVersions.TRADING_RULE_VERSION,
    val createdAt: String,
    val updatedAt: String,
    val resetAt: String? = null,
    val isExperimentShadow: Boolean = false,
    val experimentGroupId: String? = null,
    val experimentConfig: ExperimentArmConfig? = null
)

@Serializable
data class PaperPositionRecord(
    val id: String,
    val portfolioId: String,
    val symbol: String,
    val stockName: String,
    val secId: String = "",
    val quantity: Int,
    val availableQuantity: Int,
    val averageCost: Double,
    val totalCost: Double,
    val marketPrice: Double,
    val marketValue: Double,
    val realizedPnl: Double = 0.0,
    val unrealizedPnl: Double = 0.0,
    val unrealizedPnlPct: Double = 0.0,
    val weightRatio: Double = 0.0,
    val lastBuyTradeDate: String = "",
    val priceDataStatus: DataQualityStatus = DataQualityStatus.NORMAL,
    val lastPriceDate: String = "",
    val latestAiAction: String? = null,
    val latestAiDecisionDate: String? = null,
    val openedAt: String,
    val updatedAt: String
)

@Serializable
enum class OrderSide {
    BUY,
    SELL
}

@Serializable
enum class OrderType {
    NEXT_SESSION_OPEN,
    LIVE_INTRADAY,
    LIMIT
}

@Serializable
enum class PaperOrderStatus {
    CREATED,
    PENDING,
    PARTIALLY_FILLED,
    FILLED,
    EXPIRED,
    CANCELLED,
    REJECTED_RISK,
    REJECTED_DATA,
    REJECTED_EXECUTION
}

@Serializable
data class PaperOrderEventRecord(
    val id: String,
    val orderId: String,
    val fromStatus: PaperOrderStatus? = null,
    val toStatus: PaperOrderStatus,
    val reason: String,
    val detailJson: String? = null,
    val createdAt: String
)

@Serializable
data class PaperOrderRecord(
    val id: String,
    val portfolioId: String,
    val decisionId: String,
    val analysisRunId: String = "",
    val symbol: String,
    val stockName: String,
    val side: OrderSide,
    val orderType: OrderType = OrderType.NEXT_SESSION_OPEN,
    val decisionAction: DecisionAction,
    val decisionDate: String,
    val effectiveTradeDate: String,
    val expireDate: String,
    val requestedQuantity: Int,
    val filledQuantity: Int = 0,
    val remainingQuantity: Int,
    val referencePrice: Double,
    val expectedPrice: Double,
    val limitPrice: Double? = null,
    val aiRequestedLimitPrice: Double? = null,
    val limitAdjustmentNote: String? = null,
    val executedPrice: Double? = null,
    val frozenCashAmount: Double = 0.0,
    val lastFillTradeDate: String? = null,
    val status: PaperOrderStatus,
    val rejectReason: String? = null,
    val cancelReasonCode: OrderCancelReason? = null,
    val idempotencyKey: String,
    val createdAt: String,
    val updatedAt: String,
    val executionRuleVersion: String = AgentVersions.TRADING_RULE_VERSION,
    val feeConfigVersion: String = "FEE_CN_A_V1_2026",
    val slippageConfigVersion: String = "SLIP_V1_10BPS",
    val modelId: String = "",
    val promptVersion: String = "",
    val strategyVersion: String = ""
)

@Serializable
data class PaperFillRecord(
    val id: String,
    val orderId: String,
    val portfolioId: String,
    val decisionId: String = "",
    val symbol: String,
    val stockName: String,
    val side: OrderSide,
    val filledQuantity: Int,
    val fillPrice: Double,
    val grossAmount: Double,
    val commission: Double,
    val stampDuty: Double,
    val transferFee: Double,
    val otherFees: Double = 0.0,
    val totalFees: Double,
    val netCashChange: Double,
    val realizedPnlDelta: Double = 0.0,
    val holdingTradingDays: Int? = null,
    val tradeDate: String,
    val filledAt: String,
    val marketDataSnapshotId: String,
    val slippageRateUsed: Double,
    val executionRuleVersion: String = AgentVersions.TRADING_RULE_VERSION,
    val feeConfigVersion: String = "FEE_CN_A_V1_2026",
    val modelId: String = "",
    val promptVersion: String = "",
    val strategyVersion: String = ""
)

// =====================================================================
// Phase 4: 每日净值快照、绩效统计、版本对比与 1/5/10/20 交易日决策评估
// =====================================================================

@Serializable
data class PortfolioDailySnapshotRecord(
    val id: String,
    val portfolioId: String,
    val tradeDate: String,
    val cashBalance: Double,
    val frozenCash: Double,
    val positionMarketValue: Double,
    val totalAsset: Double,
    val dailyPnl: Double,
    val dailyReturnPct: Double,
    val cumulativePnl: Double,
    val cumulativeReturnPct: Double,
    val benchmarkValue: Double? = null,
    val benchmarkReturnPct: Double? = null,
    val drawdownPct: Double = 0.0,
    val dataStatus: DataQualityStatus = DataQualityStatus.NORMAL,
    val dataStatusNote: String? = null,
    val createdAt: String
)

@Serializable
enum class DecisionEvaluationStatus {
    PENDING,
    EVALUATED,
    DATA_MISSING
}

@Serializable
data class DecisionEvaluationRecord(
    val id: String,
    val decisionId: String,
    val portfolioId: String? = null,
    val symbol: String,
    val stockName: String,
    val decisionDate: String,
    val decisionAction: DecisionAction,
    val modelId: String,
    val promptVersion: String,
    val strategyVersion: String,
    val horizonTradingDays: Int,          // 1 / 5 / 10 / 20
    val targetDate: String,
    val referencePrice: Double,
    val evaluatedPrice: Double? = null,
    val returnRatePct: Double? = null,
    val maxFavorableExcursionPct: Double? = null,
    val maxAdverseExcursionPct: Double? = null,
    val evaluationStatus: DecisionEvaluationStatus = DecisionEvaluationStatus.PENDING,
    val dataAsOf: String? = null,
    val evaluatedAt: String
)

@Serializable
data class VersionPerformanceGroup(
    val versionKey: String,
    val modelId: String,
    val promptVersion: String,
    val strategyVersion: String,
    val decisionCount: Int,
    val evaluated5dCount: Int,
    val avg5dReturnPct: Double? = null,
    val evaluated20dCount: Int,
    val avg20dReturnPct: Double? = null,
    val completedSellTrades: Int,
    val winTrades: Int,
    val realizedPnlCny: Double
)

@Serializable
data class PortfolioPerformanceReview(
    val portfolioId: String,
    val initialCash: Double,
    val currentTotalAsset: Double,
    val cumulativePnlCny: Double,
    val cumulativeReturnPct: Double,
    val dailyPnlCny: Double,
    val dailyReturnPct: Double,
    val return1wPct: Double? = null,
    val return1mPct: Double? = null,
    val return3mPct: Double? = null,
    val maxDrawdownPct: Double,
    val benchmarkName: String = "沪深300",
    val benchmarkReturnPct: Double? = null,
    val excessReturnPct: Double? = null,
    val benchmarkMaxDrawdownPct: Double? = null,
    val benchmarkAvailable: Boolean = false,
    val realizedPnlCny: Double,
    val unrealizedPnlCny: Double,
    val totalFeesCny: Double,
    val totalFillCount: Int,
    val completedTradeCount: Int,
    val winningTradeCount: Int,
    val losingTradeCount: Int,
    val flatTradeCount: Int = 0,
    val winRatePct: Double? = null,
    val avgWinCny: Double? = null,
    val avgLossCny: Double? = null,
    val profitLossRatio: Double? = null,
    val avgHoldingTradingDays: Double? = null,
    val turnoverRatePct: Double? = null,
    val isSampleSizeLow: Boolean = true,
    val sampleSizeWarning: String = "样本较少（已完成 0 笔 < 20 笔），统计结果不稳定",
    val versionGroups: List<VersionPerformanceGroup> = emptyList()
)

// =====================================================================
// Phase 3/4 REST API Request & Response DTOs
// =====================================================================

@Serializable
data class UpdatePortfolioConfigRequest(
    val name: String? = null,
    val mode: PortfolioMode? = null,
    val promptProfileId: PromptProfileId? = null,
    val customStrategyDirective: String? = null,
    val llmProfileId: String? = null,
    val clearLlmProfileBinding: Boolean = false,
    val quantConfig: QuantStrategyConfig? = null,
    val riskConfig: PaperRiskConfig? = null,
    val feeConfig: FeeAndSlippageConfig? = null
)

@Serializable
data class CreatePortfolioRequest(
    val name: String,
    val initialCash: Double = 50_000.0,
    val promptProfileId: PromptProfileId = PromptProfileId.AUTONOMOUS_FREE,
    val customStrategyDirective: String = "",
    val llmProfileId: String? = null,
    val quantConfig: QuantStrategyConfig? = null,
    val mode: PortfolioMode = PortfolioMode.AUTO_SIMULATION
)

@Serializable
data class ResetPortfolioRequest(
    val confirmReset: Boolean = false,
    val initialCash: Double = 50_000.0,
    val name: String? = null
)

@Serializable
data class StrategyHypothesisRecord(
    val id: String,
    val portfolioId: String,
    val cycleId: String = "",
    val tradeDate: String,
    val observation: String,
    val hypothesis: String,
    val expectedValidationSignal: String = "",
    val modelId: String = "",
    val promptVersion: String = "",
    val createdAt: String
)

@Serializable
data class SelfReviewTradeNote(
    val symbol: String,
    val stockName: String = "",
    val category: String = "HOLDING", // WIN | LOSS | HOLDING | MISSED_ORDER | REJECTED
    val verdict: String = "",
    val analysis: String = "",
    val improvement: String = ""
)

@Serializable
data class SelfReviewHypothesisVerdict(
    val hypothesis: String,
    val verdict: String = "INCONCLUSIVE", // SUPPORTED | REFUTED | INCONCLUSIVE
    val evidence: String = ""
)

@Serializable
data class PortfolioSelfReviewRecord(
    val id: String,
    val portfolioId: String,
    val tradeDate: String,
    val triggerSource: String = "POST_CLOSE_AUTO", // POST_CLOSE_AUTO | POST_CYCLE_AUTO
    val selfScore: Int = 60,
    val headline: String = "",
    val pnlAttribution: String = "",
    val whatWorkedWell: List<String> = emptyList(),
    val mistakesAndBlindSpots: List<String> = emptyList(),
    val tradeReflections: List<SelfReviewTradeNote> = emptyList(),
    val hypothesisVerdicts: List<SelfReviewHypothesisVerdict> = emptyList(),
    val nextSessionRules: List<String> = emptyList(),
    val cumulativeReturnPct: Double = 0.0,
    val excessReturnPct: Double? = null,
    val openPositionCount: Int = 0,
    val completedTradeCount: Int = 0,
    val modelId: String = "",
    val promptVersion: String = "",
    val createdAt: String
)

@Serializable
data class ArenaPortfolioComparisonItem(
    val portfolioId: String,
    val name: String,
    val promptProfileId: PromptProfileId,
    val promptVersion: String,
    val llmProfileId: String? = null,
    val llmProfileName: String = "",
    val boundModelLabel: String = "",
    val initialCash: Double,
    val totalAsset: Double,
    val cashBalance: Double,
    val positionRatioPct: Double,
    val cumulativeReturnPct: Double,
    val maxDrawdownPct: Double,
    val benchmarkReturnPct: Double? = null,
    val excessReturnPct: Double? = null,
    val realizedPnlCny: Double,
    val unrealizedPnlCny: Double,
    val totalFeesCny: Double,
    val openPositionCount: Int,
    val pendingOrderCount: Int,
    val completedTradeCount: Int,
    val winRatePct: Double? = null,
    val hypothesisCount: Int = 0
)

@Serializable
data class ArenaRunAllRequest(
    val maxCandidates: Int = 4,
    val tradeDate: String? = null,
    val portfolioIds: List<String> = emptyList(),
    val holdingsOnly: Boolean = false
)

@Serializable
data class ArenaRunAllResponse(
    val tradeDate: String,
    val startedCycles: List<AutonomousCycleRecord> = emptyList()
)

@Serializable
data class HistoricalReplayRequest(
    val symbols: List<String>,
    val tradeDates: List<String>,
    val portfolioIds: List<String> = emptyList()
)

@Serializable
data class HistoricalReplayPortfolioSummary(
    val portfolioId: String,
    val portfolioName: String,
    val promptProfileId: PromptProfileId,
    val promptVersion: String,
    val initialCash: Double,
    val endTotalAsset: Double,
    val cumulativeReturnPct: Double,
    val maxDrawdownPct: Double,
    val ordersCreated: Int,
    val fillsExecuted: Int,
    val decisionsGenerated: Int
)

@Serializable
data class HistoricalReplayResponse(
    val symbols: List<String>,
    val tradeDates: List<String>,
    val results: List<HistoricalReplayPortfolioSummary> = emptyList()
)

// =====================================================================
// Phase 5A: AI 全市场自主选股发现 + 持仓自动巡检模型
// =====================================================================

@Serializable
enum class AutonomousCycleStatus {
    DISCOVERING,
    RESEARCHING,
    COMPLETED,
    PARTIAL_FAILED,
    FAILED
}

@Serializable
enum class DefensiveStance {
    DEFENSIVE_CASH,
    SELECTIVE_CAUTIOUS,
    BALANCED_ACTIVE
}

@Serializable
data class DiscoveredCandidateRecord(
    val symbol: String,
    val stockName: String,
    val secId: String = "",
    val screenedPrice: Double = 0.0,
    val industry: String = "",
    val reason: String = "",
    val riskNote: String = "",
    val researchRunId: String? = null,
    val finalAction: String? = null,
    val orderStatus: String? = null,
    val orderNote: String? = null
)

@Serializable
data class DiscoveryTraceRecord(
    val sequence: Int,
    val toolName: String,
    val inputSummary: String,
    val outputSummary: String,
    val durationMs: Long = 0L,
    val status: String = "SUCCESS"
)

@Serializable
data class AutonomousCycleRecord(
    val id: String,
    val portfolioId: String,
    val tradeDate: String,
    val triggerType: AnalysisTriggerType = AnalysisTriggerType.USER_MANUAL,
    val status: AutonomousCycleStatus = AutonomousCycleStatus.DISCOVERING,
    val defensiveStance: DefensiveStance = DefensiveStance.SELECTIVE_CAUTIOUS,
    val marketRegimeSummary: String = "",
    val holdingSymbolsChecked: List<String> = emptyList(),
    val candidates: List<DiscoveredCandidateRecord> = emptyList(),
    val discoveryTraces: List<DiscoveryTraceRecord> = emptyList(),
    val researchRunIds: List<String> = emptyList(),
    val ordersCreatedCount: Int = 0,
    val ordersRejectedCount: Int = 0,
    val modelId: String = "",
    val promptVersion: String = AgentVersions.PROMPT_VERSION,
    val strategyVersion: String = AgentVersions.STRATEGY_VERSION,
    val startedAt: String,
    val completedAt: String? = null,
    val summaryMessage: String? = null,
    val errorMessage: String? = null,
    val proposedHypothesisSummary: String? = null
)

@Serializable
data class CreateAutonomousCycleRequest(
    val portfolioId: String? = null,
    val maxCandidates: Int = 4,
    val tradeDate: String? = null,
    val triggerType: AnalysisTriggerType = AnalysisTriggerType.USER_MANUAL,
    val holdingsOnly: Boolean = false
)

@Serializable
enum class MarketRegimeLevel(val uiLabel: String, val defaultSuggestedMaxPositionPct: Int) {
    BULL_OFFENSIVE("多头进攻", 85),
    RANGE_ROTATION("震荡轮动", 60),
    WEAK_DEFENSIVE("弱势防守", 35),
    EXTREME_RISK_OFF("极端避险", 15),
    UNKNOWN("环境待确认", 50)
}

@Serializable
data class IndexRegimeBrief(
    val secId: String,
    val name: String,
    val tradeDate: String,
    val close: Double,
    val changeRatePct: Double = 0.0,
    val return5dPct: Double? = null,
    val return20dPct: Double? = null,
    val ma20: Double? = null,
    val ma60: Double? = null,
    val aboveMa20: Boolean? = null,
    val aboveMa60: Boolean? = null,
    val ma20AboveMa60: Boolean? = null
)

@Serializable
data class MarketRegimeSnapshot(
    val tradeDate: String = "",
    val regime: MarketRegimeLevel = MarketRegimeLevel.UNKNOWN,
    val regimeLabel: String = MarketRegimeLevel.UNKNOWN.uiLabel,
    val trendScore: Int = 50,
    val volatility20dPct: Double? = null,
    val suggestedMaxPositionPct: Int = 50,
    val styleBias: String = "",
    val summary: String = "",
    val actionGuidance: String = "",
    val indices: List<IndexRegimeBrief> = emptyList(),
    val computedAt: String = ""
)

@Serializable
enum class HealthStatusLevel(val uiLabel: String) {
    HEALTHY("健康"),
    ATTENTION("关注"),
    WARNING("预警")
}

@Serializable
data class HealthAlertItem(
    val code: String,
    val severity: HealthStatusLevel,
    val title: String,
    val detail: String,
    val symbol: String? = null
)

@Serializable
data class PositionHealthItem(
    val symbol: String,
    val stockName: String,
    val status: HealthStatusLevel,
    val healthScore: Int,
    val weightPct: Double,
    val unrealizedPnlPct: Double,
    val holdingTradingDays: Int = 0,
    val tags: List<String> = emptyList(),
    val advice: String = "",
    val announcementRiskLevel: AnnouncementRiskLevel? = null,
    val announcementRiskTag: String? = null
)

@Serializable
data class PortfolioHealthReport(
    val overallScore: Int = 100,
    val status: HealthStatusLevel = HealthStatusLevel.HEALTHY,
    val statusLabel: String = HealthStatusLevel.HEALTHY.uiLabel,
    val positionRatioPct: Double = 0.0,
    val suggestedMaxPositionPct: Int = 60,
    val maxSingleWeightPct: Double = 0.0,
    val top3WeightPct: Double = 0.0,
    val openPositionCount: Int = 0,
    val warningPositionCount: Int = 0,
    val summary: String = "",
    val alerts: List<HealthAlertItem> = emptyList(),
    val positionHealths: List<PositionHealthItem> = emptyList()
)

@Serializable
data class PortfolioDashboardResponse(
    val portfolio: PaperPortfolioRecord,
    val allActivePortfolios: List<PaperPortfolioRecord> = emptyList(),
    val positions: List<PaperPositionRecord> = emptyList(),
    val orders: List<PaperOrderRecord> = emptyList(),
    val fills: List<PaperFillRecord> = emptyList(),
    val snapshots: List<PortfolioDailySnapshotRecord> = emptyList(),
    val review: PortfolioPerformanceReview,
    val recentEvaluations: List<DecisionEvaluationRecord> = emptyList(),
    val recentAutonomousCycles: List<AutonomousCycleRecord> = emptyList(),
    val strategyHypotheses: List<StrategyHypothesisRecord> = emptyList(),
    val selfReviews: List<PortfolioSelfReviewRecord> = emptyList(),
    val arenaComparison: List<ArenaPortfolioComparisonItem> = emptyList(),
    val scheduler: SchedulerStatusResponse,
    val marketRegime: MarketRegimeSnapshot? = null,
    val portfolioHealth: PortfolioHealthReport? = null,
    val llmProfiles: List<LlmProviderProfileSummary> = emptyList()
)

@Serializable
data class SettleOrdersResponse(
    val portfolioId: String,
    val tradeDate: String,
    val checkedPendingCount: Int,
    val filledCount: Int,
    val expiredCount: Int,
    val stillPendingCount: Int,
    val details: List<String> = emptyList()
)

@Serializable
data class RefreshValuationResponse(
    val portfolioId: String,
    val tradeDate: String,
    val snapshot: PortfolioDailySnapshotRecord,
    val updatedEvaluationsCount: Int
)

@Serializable
data class OrderDetailResponse(
    val order: PaperOrderRecord,
    val events: List<PaperOrderEventRecord> = emptyList(),
    val fills: List<PaperFillRecord> = emptyList(),
    val linkedDecision: StockDecisionRecord? = null
)
