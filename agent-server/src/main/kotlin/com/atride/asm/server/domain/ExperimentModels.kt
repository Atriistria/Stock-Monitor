package com.atride.asm.server.domain

import kotlinx.serialization.Serializable

/**
 * 正交实验臂定义（均在 A_CLEAN 代码正确性基线之上运行，绝不覆盖生产策略或生产 System Prompt）。
 */
@Serializable
enum class ExperimentArmType(
    val shortCode: String,
    val displayName: String,
    val description: String
) {
    A_CLEAN(
        shortCode = "A_CLEAN",
        displayName = "A_CLEAN 正确性基线",
        description = "仅含5项代码正确性与审计修复，保留原复盘注入、原市场环境/体检措辞与原执行行为"
    ),
    B1(
        shortCode = "B1",
        displayName = "B1 解除复盘规则注入",
        description = "仅解除 nextSessionRules 与 mistakesAndBlindSpots 对后续决策与绩效反馈的注入"
    ),
    B2(
        shortCode = "B2",
        displayName = "B2 客观化市场与体检工具",
        description = "仅将 get_market_regime / get_benchmark_context / 组合体检 / 策略配置改为纯客观数据输出"
    ),
    B3(
        shortCode = "B3",
        displayName = "B3 联合信号剥离 (B1+B2)",
        description = "同时解除复盘软性规则注入并客观化市场/体检工具输出"
    ),
    C1_LIFECYCLE(
        shortCode = "C1a",
        displayName = "C1a 同意图挂单保护",
        description = "在 B3 基础上解决同一 BUY 意图下无条件撤旧限价单问题，不改动 AI 原始限价"
    ),
    C1_GUARDRAIL(
        shortCode = "C1b",
        displayName = "C1b 同意图保护+可配折价护栏",
        description = "在 C1a 基础上启用独立参数 maxBuyLimitDiscountPct，保留 AI 原限价审计不静默覆盖"
    ),
    C2_MARKET(
        shortCode = "C2",
        displayName = "C2 开盘/实时市价对照",
        description = "在 B3 基础上统一将 BUY 路由为实时/次日开盘市价执行（同滑点、流动性、涨跌停与费率）"
    ),
    CASH_BENCHMARK(
        shortCode = "CASH",
        displayName = "纯现金空仓基准",
        description = "100% 现金、0 委托、0 成交、0 费用，用于量化空仓机会成本"
    );

    fun toArmConfig(
        maxBuyLimitDiscountPct: Double? = if (this == C1_GUARDRAIL) 0.8 else null,
        limitReplaceThresholdPct: Double = 1.5
    ): ExperimentArmConfig = when (this) {
        A_CLEAN -> ExperimentArmConfig(
            armType = this,
            disableSelfReviewInjection = false,
            objectiveMarketToolsOnly = false,
            executionPolicy = ExperimentExecutionPolicy.LEGACY_CLEAN
        )
        B1 -> ExperimentArmConfig(
            armType = this,
            disableSelfReviewInjection = true,
            objectiveMarketToolsOnly = false,
            executionPolicy = ExperimentExecutionPolicy.LEGACY_CLEAN
        )
        B2 -> ExperimentArmConfig(
            armType = this,
            disableSelfReviewInjection = false,
            objectiveMarketToolsOnly = true,
            executionPolicy = ExperimentExecutionPolicy.LEGACY_CLEAN
        )
        B3 -> ExperimentArmConfig(
            armType = this,
            disableSelfReviewInjection = true,
            objectiveMarketToolsOnly = true,
            executionPolicy = ExperimentExecutionPolicy.LEGACY_CLEAN
        )
        C1_LIFECYCLE -> ExperimentArmConfig(
            armType = this,
            disableSelfReviewInjection = true,
            objectiveMarketToolsOnly = true,
            executionPolicy = ExperimentExecutionPolicy.C1_LIFECYCLE,
            maxBuyLimitDiscountPct = null,
            limitReplaceThresholdPct = limitReplaceThresholdPct.coerceIn(0.2, 10.0)
        )
        C1_GUARDRAIL -> ExperimentArmConfig(
            armType = this,
            disableSelfReviewInjection = true,
            objectiveMarketToolsOnly = true,
            executionPolicy = ExperimentExecutionPolicy.C1_LIFECYCLE_GUARDRAIL,
            maxBuyLimitDiscountPct = (maxBuyLimitDiscountPct ?: 0.8).coerceIn(0.1, 5.0),
            limitReplaceThresholdPct = limitReplaceThresholdPct.coerceIn(0.2, 10.0)
        )
        C2_MARKET -> ExperimentArmConfig(
            armType = this,
            disableSelfReviewInjection = true,
            objectiveMarketToolsOnly = true,
            executionPolicy = ExperimentExecutionPolicy.C2_MARKET
        )
        CASH_BENCHMARK -> ExperimentArmConfig(
            armType = this,
            disableSelfReviewInjection = true,
            objectiveMarketToolsOnly = true,
            executionPolicy = ExperimentExecutionPolicy.LEGACY_CLEAN,
            isCashBenchmark = true
        )
    }

    companion object {
        val DEFAULT_COHORT_ARMS: List<ExperimentArmType> = listOf(
            A_CLEAN,
            B1,
            B2,
            B3,
            C1_LIFECYCLE,
            C1_GUARDRAIL,
            C2_MARKET,
            CASH_BENCHMARK
        )
    }
}

@Serializable
enum class ExperimentExecutionPolicy {
    LEGACY_CLEAN,
    C1_LIFECYCLE,
    C1_LIFECYCLE_GUARDRAIL,
    C2_MARKET
}

@Serializable
enum class OrderCancelReason(val label: String) {
    VIEW_FLIPPED_WATCH("观点转观望(WATCH)"),
    VIEW_FLIPPED_SELL_REDUCE("观点转卖出/减仓"),
    CONDITION_INVALIDATED("交易条件失效(公告硬雷/破位)"),
    EXPLICIT_PRICE_REPLACE("明确替换委托方案/价位"),
    SAME_INTENT_REDUNDANT_LEGACY("旧逻辑同意图撤单"),
    USER_MANUAL("用户手动撤单"),
    PORTFOLIO_RESET("账户重置自动撤单"),
    OTHER("其他原因")
}

@Serializable
data class ExperimentArmConfig(
    val armType: ExperimentArmType = ExperimentArmType.A_CLEAN,
    val disableSelfReviewInjection: Boolean = false,
    val objectiveMarketToolsOnly: Boolean = false,
    val executionPolicy: ExperimentExecutionPolicy = ExperimentExecutionPolicy.LEGACY_CLEAN,
    val maxBuyLimitDiscountPct: Double? = null,
    val limitReplaceThresholdPct: Double = 1.5,
    val isCashBenchmark: Boolean = false
)

// =====================================================================
// 在线影子实验组 & 离线历史回放 API DTOs
// =====================================================================

@Serializable
data class CreateExperimentCohortRequest(
    val groupName: String = "A/B/C 信号与执行对照实验",
    val basePromptProfileId: PromptProfileId = PromptProfileId.AUTONOMOUS_FREE,
    val arms: List<ExperimentArmType> = ExperimentArmType.DEFAULT_COHORT_ARMS,
    val initialCash: Double = 50_000.0,
    val llmProfileId: String? = null,
    val riskConfig: PaperRiskConfig = PaperRiskConfig(),
    val feeConfig: FeeAndSlippageConfig = FeeAndSlippageConfig(),
    val c1bMaxBuyLimitDiscountPct: Double = 0.8,
    val c1LimitReplaceThresholdPct: Double = 1.5
)

@Serializable
data class ExperimentArmPortfolioRef(
    val portfolioId: String,
    val name: String,
    val armType: ExperimentArmType,
    val executionPolicy: ExperimentExecutionPolicy,
    val maxBuyLimitDiscountPct: Double? = null
)

@Serializable
data class ExperimentCohortSummary(
    val groupId: String,
    val groupName: String,
    val basePromptProfileId: PromptProfileId,
    val createdAt: String,
    val initialCash: Double,
    val riskConfig: PaperRiskConfig,
    val feeConfig: FeeAndSlippageConfig,
    val arms: List<ExperimentArmPortfolioRef> = emptyList()
)

@Serializable
data class RunExperimentCohortRequest(
    val tradeDate: String? = null,
    val maxCandidates: Int = 4,
    val holdingsOnly: Boolean = false
)

@Serializable
data class RunExperimentCohortResponse(
    val groupId: String,
    val tradeDate: String,
    val startedCycles: List<AutonomousCycleRecord> = emptyList(),
    val cashBenchmarkRefreshedIds: List<String> = emptyList()
)

// =====================================================================
// 16 项全链路实验评估指标 DTOs
// =====================================================================

@Serializable
data class UnfilledOrderTouchSummary(
    val totalUnfilledBuyOrders: Int = 0,
    val strictlyCrossedInWindow: Int = 0,
    val strictlyCrossedDueToEarlyCancel: Int = 0,
    val exactTouchBlockedInWindow: Int = 0,
    val missedWithin1PctInWindow: Int = 0,
    val missedOver1PctInWindow: Int = 0,
    val crossedAfterExpiry5d: Int = 0,
    val noMarketDataCount: Int = 0
)

@Serializable
data class PostFillExcursionStats(
    val sampleCount: Int = 0,
    val holdingWindowAvgMfePct: Double? = null,
    val holdingWindowMedianMfePct: Double? = null,
    val holdingWindowAvgMaePct: Double? = null,
    val holdingWindowMedianMaePct: Double? = null,
    val mfe1dAvgPct: Double? = null,
    val mae1dAvgPct: Double? = null,
    val mfe5dAvgPct: Double? = null,
    val mae5dAvgPct: Double? = null,
    val mfe10dAvgPct: Double? = null,
    val mae10dAvgPct: Double? = null,
    val mfe20dAvgPct: Double? = null,
    val mae20dAvgPct: Double? = null
)

@Serializable
data class ExperimentArmMetrics(
    val portfolioId: String,
    val portfolioName: String,
    val armCode: String,
    val armLabel: String,
    val promptProfileId: PromptProfileId,
    val promptVersion: String,
    val executionPolicy: String,
    val maxBuyLimitDiscountPct: Double? = null,
    // 1. BUY 建议数量
    val validBuyDecisionCount: Int = 0,
    val totalValidDecisionCount: Int = 0,
    // 2. BUY 到订单转化率
    val buyOrderCreatedCount: Int = 0,
    val buyOrderApprovedCount: Int = 0,
    val buyOrderRejectedRiskCount: Int = 0,
    val buyToOrderConversionRatePct: Double? = null,
    val buyToApprovedOrderRatePct: Double? = null,
    // 3. 订单成交率
    val buyFilledFullCount: Int = 0,
    val buyFilledPartialCount: Int = 0,
    val buyExpiredCount: Int = 0,
    val buyCancelledCount: Int = 0,
    val buyPendingCount: Int = 0,
    val approvedBuyFillRatePct: Double? = null,
    val approvedLimitBuyCount: Int = 0,
    val approvedLimitBuyFillRatePct: Double? = null,
    val approvedMarketBuyCount: Int = 0,
    val approvedMarketBuyFillRatePct: Double? = null,
    // 4. 平均限价偏离（同时保留 AI 原限价偏离与护栏后有效限价偏离）
    val limitBuyOrderCount: Int = 0,
    val avgAiLimitDeviationPct: Double? = null,
    val medianAiLimitDeviationPct: Double? = null,
    val avgEffectiveLimitDeviationPct: Double? = null,
    val guardrailClampedOrderCount: Int = 0,
    // 5. 平均持仓时间
    val closedTradeCount: Int = 0,
    val avgHoldingTradingDays: Double? = null,
    val medianHoldingTradingDays: Double? = null,
    val openPositionCount: Int = 0,
    val avgOpenHoldingTradingDays: Double? = null,
    // 6. 现金占比
    val currentCashRatioPct: Double = 100.0,
    val avgDailyCashRatioPct: Double? = null,
    val snapshotDaysCount: Int = 0,
    // 7-9. 累计收益、最大回撤、相对沪深300与纯现金超额收益
    val initialCash: Double = 50_000.0,
    val endTotalAsset: Double = 50_000.0,
    val netPnlCny: Double = 0.0,
    val grossPnlBeforeFeesCny: Double = 0.0,
    val cumulativeReturnPct: Double = 0.0,
    val maxDrawdownPct: Double = 0.0,
    val hs300BenchmarkReturnPct: Double? = null,
    val excessReturnVsHs300Pct: Double? = null,
    val cashBenchmarkReturnPct: Double = 0.0,
    val excessReturnVsCashPct: Double = 0.0,
    // 10. 未成交订单后续价格触及情况
    val unfilledOrderTouch: UnfilledOrderTouchSummary = UnfilledOrderTouchSummary(),
    // 11. BUY 决策与实际成交之间的时间差
    val avgBuyDecisionToFillHours: Double? = null,
    val medianBuyDecisionToFillHours: Double? = null,
    val avgBuyDecisionToFillTradingDays: Double? = null,
    // 12. 撤单原因分布
    val cancelReasonDistribution: Map<String, Int> = emptyMap(),
    // 13-14. 成交后 MFE / MAE
    val postFillExcursion: PostFillExcursionStats = PostFillExcursionStats(),
    // 15. 费用占收益比例
    val totalFeesCny: Double = 0.0,
    val feeToInitialCashPct: Double = 0.0,
    val feeToGrossProfitPct: Double? = null,
    val feeToAbsNetPnlPct: Double? = null,
    // 16. 附加质量指标（防唯交易次数论）
    val winRatePct: Double? = null,
    val profitLossRatio: Double? = null,
    val thinkingProfileBreakdown: Map<String, Int> = emptyMap()
)

@Serializable
data class ExperimentCohortReportResponse(
    val groupId: String,
    val groupName: String,
    val generatedAt: String,
    val observationHorizonNote: String = "15~20 个交易日仅作为第一轮机制观察期，不据此直接决定生产策略上线；请结合扣费后净收益、最大回撤、双基准超额收益与执行质量综合评判，切勿以 BUY 数量或成交次数作为优化目标。",
    val scopeNote: String = "在线并行独立影子账户对照（同组共用同一 10 分钟全市场快照与组级随机种子，不混入现有生产策略与生产看板）。",
    val riskConfig: PaperRiskConfig,
    val feeConfig: FeeAndSlippageConfig,
    val hs300BenchmarkReturnPct: Double? = null,
    val hs300BenchmarkMaxDrawdownPct: Double? = null,
    val cashBenchmarkReturnPct: Double = 0.0,
    val cashBenchmarkMaxDrawdownPct: Double = 0.0,
    val arms: List<ExperimentArmMetrics> = emptyList(),
    val aRawProductionReferences: List<ExperimentArmMetrics> = emptyList()
)

@Serializable
data class AbHistoricalReplayRequest(
    val groupName: String = "离线固定股票池 A/B/C 回放",
    val symbols: List<String>,
    val tradeDates: List<String>,
    val basePromptProfileId: PromptProfileId = PromptProfileId.AUTONOMOUS_FREE,
    val arms: List<ExperimentArmType> = ExperimentArmType.DEFAULT_COHORT_ARMS,
    val initialCash: Double = 50_000.0,
    val llmProfileId: String? = null,
    val riskConfig: PaperRiskConfig = PaperRiskConfig(),
    val feeConfig: FeeAndSlippageConfig = FeeAndSlippageConfig(),
    val c1bMaxBuyLimitDiscountPct: Double = 0.8,
    val c1LimitReplaceThresholdPct: Double = 1.5
)

@Serializable
data class AbHistoricalReplayResponse(
    val groupId: String,
    val symbols: List<String>,
    val tradeDates: List<String>,
    val replayScopeDisclaimer: String = "【离线历史回放范围声明】本实验仅基于已收盘日 K 线（fqt=0/1，严格截断 date<=tradeDate 防未来泄漏）在固定股票池上验证决策信号隔离与订单执行链路，无法还原历史当日 10:00/14:30 的盘中全市场快照、分时现价与盘中热榜，不宣称完整复现当时的市场选股环境。",
    val report: ExperimentCohortReportResponse
)
