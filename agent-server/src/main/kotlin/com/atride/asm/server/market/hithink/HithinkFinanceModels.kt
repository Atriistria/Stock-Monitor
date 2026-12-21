package com.atride.asm.server.market.hithink

import kotlinx.serialization.Serializable

/**
 * 同花顺金融数据服务（fuyao.aicubes.cn）公开接口领域模型：
 * 严守「上游空值保持 null、绝不自动补零」的数据契约。
 */
@Serializable
data class HithinkValuationItem(
    val thscode: String,
    val symbol: String,
    val name: String? = null,
    val peTtm: Double? = null,
    val peMrq: Double? = null,
    val pbMrq: Double? = null,
    val psTtm: Double? = null,
    val pcfTtm: Double? = null,
    val dataTimestampMs: Long? = null
)

@Serializable
data class HithinkFinancialSummary(
    val thscode: String,
    val symbol: String,
    val report: String,
    val roeDeductPct: Double? = null,
    val roeWeightedPct: Double? = null,
    val netProfitYoyPct: Double? = null,
    val revenueYoyPct: Double? = null,
    val operatingProfitYoyPct: Double? = null,
    val grossMarginPct: Double? = null,
    val netMarginPct: Double? = null,
    val debtRatioPct: Double? = null,
    val currentRatio: Double? = null,
    val cashOperatingIndex: Double? = null,
    val fetchedAtEpochMs: Long = 0L
)

@Serializable
data class HithinkHotStockItem(
    val thscode: String,
    val symbol: String,
    val name: String,
    val rank: Int,
    val heat: String = "",
    val rankChange: Int? = null,
    val rankTrend: String = "unknown"
)

@Serializable
data class HithinkLimitPoolItem(
    val thscode: String,
    val symbol: String,
    val name: String,
    val continueDayCnt: Int? = null,
    val sealMoneyCny: Double? = null,
    val reason: String? = null,
    val limitUpTime: String? = null
)

@Serializable
data class HithinkAnomalyItem(
    val thscode: String,
    val symbol: String,
    val name: String = "",
    val reason: String = "",
    val anomalyType: String = "",
    val time: String = ""
)

@Serializable
data class HithinkNoticeItem(
    val seq: String,
    val title: String,
    val date: String? = null,
    val pcUrl: String = "",
    val noteType: String? = null
)

@Serializable
data class HithinkMarketPulse(
    val fetchedAt: String,
    val hotStocks: List<HithinkHotStockItem> = emptyList(),
    val skyrocketStocks: List<HithinkHotStockItem> = emptyList(),
    val limitUpTotal: Int = 0,
    val limitUpTop: List<HithinkLimitPoolItem> = emptyList(),
    val limitBreakSymbols: Set<String> = emptySet(),
    val dataSource: String = "同花顺金融数据 API"
)

@Serializable
data class HithinkStockFundamentals(
    val symbol: String,
    val thscode: String,
    val valuation: HithinkValuationItem? = null,
    val financial: HithinkFinancialSummary? = null,
    val anomalies: List<HithinkAnomalyItem> = emptyList(),
    val recentNotices: List<HithinkNoticeItem> = emptyList(),
    val dataSource: String = "同花顺金融数据 API"
)

@Serializable
data class HithinkIntegrationStatus(
    val configured: Boolean = false,
    val maskedKey: String = "",
    val keySource: String = "NONE", // APP_CONFIG | SERVER_ENV | NONE
    val dailyLimited: Boolean = false,
    val dailyLimitedUntil: String? = null,
    val lastVerifiedAt: String? = null,
    val lastError: String? = null
)

@Serializable
data class UpdateHithinkConfigRequest(
    val apiKey: String = "",
    val clearKey: Boolean = false
)

@Serializable
data class TestHithinkConfigRequest(
    val apiKey: String = ""
)

@Serializable
data class TestHithinkConfigResponse(
    val ok: Boolean,
    val message: String,
    val latencyMs: Long = 0L,
    val dailyLimited: Boolean = false
)
