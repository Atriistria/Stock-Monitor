package com.atride.asm.core.model

import kotlinx.serialization.Serializable

// =====================================================================
// Phase 2/3/4 客户端强类型领域模型（严格对齐 agent-server SSOT JSON）
// =====================================================================

@Serializable
enum class PortfolioMode(val uiLabel: String) {
    AUTO_SIMULATION("自动模拟"),
    ADVICE_ONLY("仅建议")
}

@Serializable
enum class PortfolioStatus(val uiLabel: String) {
    ACTIVE("运行中"),
    PAUSED("已暂停"),
    RESET("已归档重置")
}

@Serializable
enum class PromptProfileId(val uiLabel: String, val shortDesc: String) {
    AUTONOMOUS_FREE(
        "自主探索型",
        "只给长期正收益目标与硬边界，明确允许正常亏损，不预设具体指标规则，支持自主提策略假设"
    ),
    DEFENSIVE_CONSERVATIVE(
        "保守防守型",
        "对照组：严格低回撤导向，弱势环境高度倾向空仓观望"
    ),
    STRUCTURED_BALANCED(
        "结构化均衡型",
        "对照组：明确趋势/动量/量价分析框架与轻仓试探纪律"
    ),
    QUANT_MULTIFACTOR(
        "量化多因子型",
        "纯规则数学打分（0 Token），大盘仓位状态机 + 多因子排序 + 硬止损/移动止盈，支持同花顺数据增强"
    );

    val isQuantRuleBased: Boolean
        get() = this == QUANT_MULTIFACTOR
}

@Serializable
enum class QuantStrategyPreset(val uiLabel: String) {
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
data class HithinkIntegrationStatus(
    val configured: Boolean = false,
    val maskedKey: String = "",
    val keySource: String = "NONE",
    val dailyLimited: Boolean = false,
    val dailyLimitedUntil: String? = null,
    val lastVerifiedAt: String? = null,
    val lastError: String? = null
)

@Serializable
data class HithinkTestResult(
    val ok: Boolean = false,
    val message: String = "",
    val latencyMs: Long = 0L,
    val dailyLimited: Boolean = false
)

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
    val slippageRate: Double = 0.001,
    val commissionRate: Double = 0.00025,
    val minCommissionCny: Double = 5.0,
    val stampDutyRate: Double = 0.0005,
    val transferFeeRate: Double = 0.00001,
    val maxVolumeParticipationRate: Double = 0.05,
    val conservativeLimitTouch: Boolean = true,
    val feeConfigVersion: String = "FEE_CN_A_V1_2026",
    val slippageConfigVersion: String = "SLIP_V1_10BPS",
    val feeSourceNote: String = ""
)

@Serializable
data class PaperPortfolio(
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
    val tradingRuleVersion: String = "CN_A_2026_07",
    val createdAt: String = "",
    val updatedAt: String = "",
    val resetAt: String? = null
)

@Serializable
data class PaperPosition(
    val id: String,
    val portfolioId: String,
    val symbol: String,
    val stockName: String,
    val secId: String = "",
    val quantity: Int = 0,
    val availableQuantity: Int = 0,
    val averageCost: Double = 0.0,
    val totalCost: Double = 0.0,
    val marketPrice: Double = 0.0,
    val marketValue: Double = 0.0,
    val realizedPnl: Double = 0.0,
    val unrealizedPnl: Double = 0.0,
    val unrealizedPnlPct: Double = 0.0,
    val weightRatio: Double = 0.0,
    val lastBuyTradeDate: String = "",
    val priceDataStatus: DataQualityStatus = DataQualityStatus.NORMAL,
    val lastPriceDate: String = "",
    val latestAiAction: String? = null,
    val latestAiDecisionDate: String? = null,
    val openedAt: String = "",
    val updatedAt: String = ""
)

@Serializable
enum class OrderSide(val uiLabel: String) {
    BUY("买入"),
    SELL("卖出")
}

@Serializable
enum class PaperOrderStatus(val uiLabel: String) {
    CREATED("已创建"),
    PENDING("待执行"),
    PARTIALLY_FILLED("部分成交"),
    FILLED("全部成交"),
    EXPIRED("已过期"),
    CANCELLED("已撤销"),
    REJECTED_RISK("风控拒绝"),
    REJECTED_DATA("数据异常拒绝"),
    REJECTED_EXECUTION("撮合拒绝")
}

@Serializable
data class PaperOrderEvent(
    val id: String,
    val orderId: String,
    val fromStatus: PaperOrderStatus? = null,
    val toStatus: PaperOrderStatus,
    val reason: String = "",
    val detailJson: String? = null,
    val createdAt: String = ""
)

@Serializable
data class PaperOrder(
    val id: String,
    val portfolioId: String,
    val decisionId: String,
    val analysisRunId: String = "",
    val symbol: String,
    val stockName: String,
    val side: OrderSide,
    val orderType: String = "NEXT_SESSION_OPEN",
    val decisionAction: String = "BUY",
    val decisionDate: String = "",
    val effectiveTradeDate: String = "",
    val expireDate: String = "",
    val requestedQuantity: Int = 0,
    val filledQuantity: Int = 0,
    val remainingQuantity: Int = 0,
    val referencePrice: Double = 0.0,
    val expectedPrice: Double = 0.0,
    val limitPrice: Double? = null,
    val executedPrice: Double? = null,
    val frozenCashAmount: Double = 0.0,
    val lastFillTradeDate: String? = null,
    val status: PaperOrderStatus = PaperOrderStatus.PENDING,
    val rejectReason: String? = null,
    val idempotencyKey: String = "",
    val createdAt: String = "",
    val updatedAt: String = "",
    val executionRuleVersion: String = "CN_A_2026_07",
    val feeConfigVersion: String = "",
    val slippageConfigVersion: String = "",
    val modelId: String = "",
    val promptVersion: String = "",
    val strategyVersion: String = ""
)

@Serializable
data class PaperFill(
    val id: String,
    val orderId: String,
    val portfolioId: String,
    val decisionId: String = "",
    val symbol: String,
    val stockName: String,
    val side: OrderSide,
    val filledQuantity: Int = 0,
    val fillPrice: Double = 0.0,
    val grossAmount: Double = 0.0,
    val commission: Double = 0.0,
    val stampDuty: Double = 0.0,
    val transferFee: Double = 0.0,
    val otherFees: Double = 0.0,
    val totalFees: Double = 0.0,
    val netCashChange: Double = 0.0,
    val realizedPnlDelta: Double = 0.0,
    val holdingTradingDays: Int? = null,
    val tradeDate: String = "",
    val filledAt: String = "",
    val marketDataSnapshotId: String = "",
    val slippageRateUsed: Double = 0.0,
    val executionRuleVersion: String = "CN_A_2026_07",
    val feeConfigVersion: String = "",
    val modelId: String = "",
    val promptVersion: String = "",
    val strategyVersion: String = ""
)

@Serializable
data class PortfolioDailySnapshot(
    val id: String,
    val portfolioId: String,
    val tradeDate: String,
    val cashBalance: Double = 0.0,
    val frozenCash: Double = 0.0,
    val positionMarketValue: Double = 0.0,
    val totalAsset: Double = 0.0,
    val dailyPnl: Double = 0.0,
    val dailyReturnPct: Double = 0.0,
    val cumulativePnl: Double = 0.0,
    val cumulativeReturnPct: Double = 0.0,
    val benchmarkValue: Double? = null,
    val benchmarkReturnPct: Double? = null,
    val drawdownPct: Double = 0.0,
    val dataStatus: DataQualityStatus = DataQualityStatus.NORMAL,
    val dataStatusNote: String? = null,
    val createdAt: String = ""
)

@Serializable
enum class DecisionEvaluationStatus(val uiLabel: String) {
    PENDING("待到期"),
    EVALUATED("已评估"),
    DATA_MISSING("行情缺失")
}

@Serializable
data class DecisionEvaluationItem(
    val id: String,
    val decisionId: String,
    val symbol: String,
    val stockName: String,
    val decisionDate: String,
    val decisionAction: String,
    val modelId: String = "",
    val promptVersion: String = "",
    val strategyVersion: String = "",
    val horizonTradingDays: Int,
    val targetDate: String,
    val referencePrice: Double = 0.0,
    val evaluatedPrice: Double? = null,
    val returnRatePct: Double? = null,
    val maxFavorableExcursionPct: Double? = null,
    val maxAdverseExcursionPct: Double? = null,
    val evaluationStatus: DecisionEvaluationStatus = DecisionEvaluationStatus.PENDING,
    val dataAsOf: String? = null,
    val evaluatedAt: String = ""
)

@Serializable
data class VersionPerformanceGroup(
    val versionKey: String,
    val modelId: String,
    val promptVersion: String,
    val strategyVersion: String,
    val decisionCount: Int = 0,
    val evaluated5dCount: Int = 0,
    val avg5dReturnPct: Double? = null,
    val evaluated20dCount: Int = 0,
    val avg20dReturnPct: Double? = null,
    val completedSellTrades: Int = 0,
    val winTrades: Int = 0,
    val realizedPnlCny: Double = 0.0
)

@Serializable
data class PortfolioPerformanceReview(
    val portfolioId: String,
    val initialCash: Double = 10_000.0,
    val currentTotalAsset: Double = 10_000.0,
    val cumulativePnlCny: Double = 0.0,
    val cumulativeReturnPct: Double = 0.0,
    val dailyPnlCny: Double = 0.0,
    val dailyReturnPct: Double = 0.0,
    val return1wPct: Double? = null,
    val return1mPct: Double? = null,
    val return3mPct: Double? = null,
    val maxDrawdownPct: Double = 0.0,
    val benchmarkName: String = "沪深300",
    val benchmarkReturnPct: Double? = null,
    val excessReturnPct: Double? = null,
    val benchmarkMaxDrawdownPct: Double? = null,
    val benchmarkAvailable: Boolean = false,
    val realizedPnlCny: Double = 0.0,
    val unrealizedPnlCny: Double = 0.0,
    val totalFeesCny: Double = 0.0,
    val totalFillCount: Int = 0,
    val completedTradeCount: Int = 0,
    val winningTradeCount: Int = 0,
    val losingTradeCount: Int = 0,
    val flatTradeCount: Int = 0,
    val winRatePct: Double? = null,
    val avgWinCny: Double? = null,
    val avgLossCny: Double? = null,
    val profitLossRatio: Double? = null,
    val avgHoldingTradingDays: Double? = null,
    val turnoverRatePct: Double? = null,
    val isSampleSizeLow: Boolean = true,
    val sampleSizeWarning: String = "",
    val versionGroups: List<VersionPerformanceGroup> = emptyList()
)

@Serializable
data class SchedulerStatusInfo(
    val enabled: Boolean = false,
    val nowShanghai: String = "",
    val isTradingDayToday: Boolean = false,
    val latestClosedTradeDate: String = "",
    val syncedAShareWatchlistCount: Int = 0,
    val hasServerApiKey: Boolean = false,
    val unattendedLlmAutoRunReady: Boolean = false,
    val lastOpenSettlementDate: String? = null,
    val lastPostCloseBatchDate: String? = null,
    val lastValuationDate: String? = null,
    val lastSchedulerNote: String = ""
)

@Serializable
enum class AutonomousCycleStatus(val uiLabel: String) {
    DISCOVERING("全市场选股中"),
    RESEARCHING("深度研究中"),
    COMPLETED("已完成"),
    PARTIAL_FAILED("部分失败"),
    FAILED("失败")
}

@Serializable
enum class DefensiveStance(val uiLabel: String) {
    DEFENSIVE_CASH("空仓防守"),
    SELECTIVE_CAUTIOUS("谨慎精选"),
    BALANCED_ACTIVE("稳健参与")
}

@Serializable
data class DiscoveredCandidateItem(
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
data class DiscoveryTraceItem(
    val sequence: Int = 0,
    val toolName: String = "",
    val inputSummary: String = "",
    val outputSummary: String = "",
    val durationMs: Long = 0L,
    val status: String = "SUCCESS"
)

@Serializable
data class AutonomousCycleItem(
    val id: String,
    val portfolioId: String = "",
    val tradeDate: String = "",
    val triggerType: String = "USER_MANUAL",
    val status: AutonomousCycleStatus = AutonomousCycleStatus.DISCOVERING,
    val defensiveStance: DefensiveStance = DefensiveStance.SELECTIVE_CAUTIOUS,
    val marketRegimeSummary: String = "",
    val holdingSymbolsChecked: List<String> = emptyList(),
    val candidates: List<DiscoveredCandidateItem> = emptyList(),
    val discoveryTraces: List<DiscoveryTraceItem> = emptyList(),
    val researchRunIds: List<String> = emptyList(),
    val ordersCreatedCount: Int = 0,
    val ordersRejectedCount: Int = 0,
    val modelId: String = "",
    val promptVersion: String = "",
    val strategyVersion: String = "",
    val startedAt: String = "",
    val completedAt: String? = null,
    val summaryMessage: String? = null,
    val errorMessage: String? = null,
    val proposedHypothesisSummary: String? = null
) {
    val isTerminal: Boolean
        get() = status == AutonomousCycleStatus.COMPLETED ||
            status == AutonomousCycleStatus.PARTIAL_FAILED ||
            status == AutonomousCycleStatus.FAILED
}

@Serializable
data class StrategyHypothesisItem(
    val id: String,
    val portfolioId: String = "",
    val cycleId: String = "",
    val tradeDate: String = "",
    val observation: String = "",
    val hypothesis: String = "",
    val expectedValidationSignal: String = "",
    val modelId: String = "",
    val promptVersion: String = "",
    val createdAt: String = ""
)

@Serializable
data class SelfReviewTradeNoteItem(
    val symbol: String = "",
    val stockName: String = "",
    val category: String = "HOLDING",
    val verdict: String = "",
    val analysis: String = "",
    val improvement: String = ""
)

@Serializable
data class SelfReviewHypothesisVerdictItem(
    val hypothesis: String = "",
    val verdict: String = "INCONCLUSIVE",
    val evidence: String = ""
)

@Serializable
data class PortfolioSelfReviewItem(
    val id: String = "",
    val portfolioId: String = "",
    val tradeDate: String = "",
    val triggerSource: String = "POST_CLOSE_AUTO",
    val selfScore: Int = 60,
    val headline: String = "",
    val pnlAttribution: String = "",
    val whatWorkedWell: List<String> = emptyList(),
    val mistakesAndBlindSpots: List<String> = emptyList(),
    val tradeReflections: List<SelfReviewTradeNoteItem> = emptyList(),
    val hypothesisVerdicts: List<SelfReviewHypothesisVerdictItem> = emptyList(),
    val nextSessionRules: List<String> = emptyList(),
    val cumulativeReturnPct: Double = 0.0,
    val excessReturnPct: Double? = null,
    val openPositionCount: Int = 0,
    val completedTradeCount: Int = 0,
    val modelId: String = "",
    val promptVersion: String = "",
    val createdAt: String = ""
)

@Serializable
data class ArenaPortfolioComparisonItem(
    val portfolioId: String,
    val name: String,
    val promptProfileId: PromptProfileId = PromptProfileId.AUTONOMOUS_FREE,
    val promptVersion: String = "",
    val llmProfileId: String? = null,
    val llmProfileName: String = "",
    val boundModelLabel: String = "",
    val initialCash: Double = 50_000.0,
    val totalAsset: Double = 50_000.0,
    val cashBalance: Double = 50_000.0,
    val positionRatioPct: Double = 0.0,
    val cumulativeReturnPct: Double = 0.0,
    val maxDrawdownPct: Double = 0.0,
    val benchmarkReturnPct: Double? = null,
    val excessReturnPct: Double? = null,
    val realizedPnlCny: Double = 0.0,
    val unrealizedPnlCny: Double = 0.0,
    val totalFeesCny: Double = 0.0,
    val openPositionCount: Int = 0,
    val pendingOrderCount: Int = 0,
    val completedTradeCount: Int = 0,
    val winRatePct: Double? = null,
    val hypothesisCount: Int = 0
)

@Serializable
data class ArenaRunAllResult(
    val tradeDate: String = "",
    val startedCycles: List<AutonomousCycleItem> = emptyList()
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
    val secId: String = "",
    val name: String = "",
    val tradeDate: String = "",
    val close: Double = 0.0,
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
    val code: String = "",
    val severity: HealthStatusLevel = HealthStatusLevel.ATTENTION,
    val title: String = "",
    val detail: String = "",
    val symbol: String? = null
)

@Serializable
data class PositionHealthItem(
    val symbol: String = "",
    val stockName: String = "",
    val status: HealthStatusLevel = HealthStatusLevel.HEALTHY,
    val healthScore: Int = 100,
    val weightPct: Double = 0.0,
    val unrealizedPnlPct: Double = 0.0,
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
data class ServerLlmProfileSummary(
    val id: String = "",
    val name: String = "",
    val dialect: String = "DEEPSEEK",
    val baseUrl: String = "",
    val hasApiKey: Boolean = false,
    val apiKeyMasked: String = "",
    val modelId: String = "",
    val enableThinking: Boolean = true,
    val reasoningEffort: String = "high",
    val isDefault: Boolean = false,
    val displayModelTag: String = "",
    val updatedAt: String = ""
)

@Serializable
data class PortfolioDashboard(
    val portfolio: PaperPortfolio,
    val allActivePortfolios: List<PaperPortfolio> = emptyList(),
    val positions: List<PaperPosition> = emptyList(),
    val orders: List<PaperOrder> = emptyList(),
    val fills: List<PaperFill> = emptyList(),
    val snapshots: List<PortfolioDailySnapshot> = emptyList(),
    val review: PortfolioPerformanceReview,
    val recentEvaluations: List<DecisionEvaluationItem> = emptyList(),
    val recentAutonomousCycles: List<AutonomousCycleItem> = emptyList(),
    val strategyHypotheses: List<StrategyHypothesisItem> = emptyList(),
    val selfReviews: List<PortfolioSelfReviewItem> = emptyList(),
    val arenaComparison: List<ArenaPortfolioComparisonItem> = emptyList(),
    val scheduler: SchedulerStatusInfo = SchedulerStatusInfo(),
    val marketRegime: MarketRegimeSnapshot? = null,
    val portfolioHealth: PortfolioHealthReport? = null,
    val llmProfiles: List<ServerLlmProfileSummary> = emptyList()
)

@Serializable
data class SettleOrdersResult(
    val portfolioId: String,
    val tradeDate: String = "",
    val checkedPendingCount: Int = 0,
    val filledCount: Int = 0,
    val expiredCount: Int = 0,
    val stillPendingCount: Int = 0,
    val details: List<String> = emptyList()
)

@Serializable
data class RefreshValuationResult(
    val portfolioId: String,
    val tradeDate: String = "",
    val snapshot: PortfolioDailySnapshot,
    val updatedEvaluationsCount: Int = 0
)

@Serializable
data class OrderDetailPayload(
    val order: PaperOrder,
    val events: List<PaperOrderEvent> = emptyList(),
    val fills: List<PaperFill> = emptyList()
)
