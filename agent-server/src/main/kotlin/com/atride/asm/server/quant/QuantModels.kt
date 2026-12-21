package com.atride.asm.server.quant

import com.atride.asm.server.domain.AnnouncementRiskLevel
import com.atride.asm.server.domain.DailyBar
import com.atride.asm.server.domain.DecisionAction
import com.atride.asm.server.domain.DefensiveStance
import com.atride.asm.server.domain.MarketRegimeLevel
import com.atride.asm.server.market.MarketCandidateStock
import com.atride.asm.server.market.hithink.HithinkFinancialSummary
import com.atride.asm.server.market.hithink.HithinkHotStockItem
import com.atride.asm.server.market.hithink.HithinkValuationItem

data class QuantRegimeBudget(
    val regime: MarketRegimeLevel,
    val stance: DefensiveStance,
    val targetTotalExposure: Double,
    val targetHoldingCount: Int,
    val singlePositionRatio: Double
)

data class QuantFactorInput(
    val symbol: String,
    val stockName: String,
    val secId: String,
    val rawPrice: Double,
    val changeRatePct: Double,
    val turnoverYi: Double,
    val turnoverRatePct: Double?,
    val peDynamic: Double?,
    val pb: Double?,
    val marketCapYi: Double?,
    val industry: String = "",
    val barsQfq: List<DailyBar>,
    val barsRaw: List<DailyBar> = emptyList(),
    val hithinkValuation: HithinkValuationItem? = null,
    val hithinkFinancial: HithinkFinancialSummary? = null,
    val hithinkHotItem: HithinkHotStockItem? = null,
    val isLimitBreakToday: Boolean = false,
    val announcementRiskLevel: AnnouncementRiskLevel = AnnouncementRiskLevel.NEUTRAL,
    val announcementRiskNote: String? = null
) {
    val hasHithinkEnhancement: Boolean
        get() = hithinkValuation != null || hithinkFinancial != null || hithinkHotItem != null
}

data class QuantFactorBreakdown(
    val trendScore: Double?,
    val momentumScore: Double?,
    val lowVolScore: Double?,
    val volumePriceScore: Double?,
    val valuationScore: Double?,
    val qualityScore: Double?,
    val sentimentScore: Double?,
    val ma5: Double?,
    val ma10: Double?,
    val ma20: Double?,
    val ma60: Double?,
    val return5dPct: Double?,
    val return20dPct: Double?,
    val vol20dPct: Double?,
    val maxDrawdown20dPct: Double?,
    val volRatio5To20: Double?
)

data class QuantScoredCandidate(
    val input: QuantFactorInput,
    val totalScore: Double,
    val rank: Int,
    val poolSize: Int,
    val breakdown: QuantFactorBreakdown,
    val usedHithinkFactors: Boolean,
    val supportingNotes: List<String>,
    val riskNotes: List<String>
)

enum class QuantExitReason(val uiLabel: String) {
    FATAL_ANNOUNCEMENT("公告致命硬雷清仓"),
    HARD_STOP_LOSS("触发硬止损纪律"),
    TRAILING_STOP_PROFIT("触发移动止盈锁定"),
    TREND_BREAKDOWN("有效跌破MA20趋势线"),
    REGIME_DERISK("大盘极端避险降仓"),
    RANK_ROTATION("低分持仓轮动置换")
}

data class QuantDecisionPlanItem(
    val symbol: String,
    val stockName: String,
    val secId: String,
    val referencePrice: Double,
    val action: DecisionAction,
    val suggestedPositionRatio: Double,
    val totalScore: Double?,
    val rank: Int?,
    val poolSize: Int,
    val exitReason: QuantExitReason? = null,
    val summary: String,
    val supportingEvidence: List<String>,
    val contradictingEvidence: List<String>,
    val invalidationConditions: List<String>,
    val usedHithink: Boolean
)
