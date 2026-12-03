package com.atride.asm.data.local.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 轻量元数据表：记录首屏种子初始化标记（如 `watchlist_seeded`）与用户偏好（如 `selected_market`）。
 */
@Entity(tableName = "app_meta")
data class AppMetaEntity(
    @PrimaryKey val key: String,
    val value: String
)

/**
 * 自选股持久化实体。
 *
 * SQLite 不支持 `Double.NaN`（写入非空 Double 列会退化为 0.0 导致规则引擎假阳性），
 * 因此可缺失指标必须使用可空 `Double?`，写入时将 `NaN -> null`，读取时 `null -> Double.NaN`。
 */
@Entity(tableName = "watched_stocks")
data class WatchedStockEntity(
    @PrimaryKey val symbol: String,
    val name: String,
    val secId: String,
    val market: String,
    val currentPrice: Double,
    val changeAmount: Double,
    val changeRate: Double,
    val volume: Long,
    val turnover: Double,
    val sparklinePointsJson: String,
    val hasNewAiEvent: Boolean,
    val isMonitored: Boolean,
    val dataTime: String,
    val openPrice: Double?,
    val highPrice: Double?,
    val lowPrice: Double?,
    val preClose: Double?,
    val turnoverRate: Double?,
    val amplitude: Double?,
    val volumeRatio: Double?,
    val peRatio: Double?,
    val addedAt: Long
)

@Entity(tableName = "monitor_tasks")
data class MonitorTaskEntity(
    @PrimaryKey val id: String,
    val stockSymbol: String,
    val stockName: String,
    val title: String,
    val naturalPrompt: String,
    val structuredRuleSummary: String,
    val status: String,
    val checkFrequency: String,
    val triggerCount: Int,
    val lastCheckedTime: String,
    val lastTriggeredTime: String?,
    val ruleJson: String?,
    val createdAt: Long
)

@Entity(tableName = "market_events")
data class MarketEventEntity(
    @PrimaryKey val id: String,
    val stockSymbol: String,
    val stockName: String,
    val market: String,
    val eventType: String,
    val timestamp: String,
    val factSummary: String,
    val aiExplanation: String,
    val dataSourceTime: String,
    val analysisGeneratedTime: String,
    val isRead: Boolean,
    val createdAt: Long
)

@Entity(tableName = "analysis_messages")
data class AnalysisMessageEntity(
    @PrimaryKey val id: String,
    val isFromUser: Boolean,
    val content: String,
    val timestamp: String,
    val stockSymbol: String?,
    val structuredFactsJson: String,
    val evidenceSourceTime: String,
    val uncertaintyNote: String?,
    val createdAt: Long
)

@Entity(
    tableName = "stock_decisions",
    indices = [
        Index(value = ["symbol", "decisionDate"]),
        Index(value = ["symbol", "isLatestForDate"])
    ]
)
data class StockDecisionEntity(
    @PrimaryKey val id: String,
    val portfolioId: String?,
    val symbol: String,
    val stockName: String,
    val decisionDate: String,
    val generatedAt: String,
    val generatedEpochMs: Long,
    val dataAsOf: String,
    val action: String,
    val summary: String,
    val referencePrice: Double,
    val horizonMinDays: Int,
    val horizonMaxDays: Int,
    val entryPlanJson: String,
    val invalidationConditionsJson: String,
    val riskFactorsJson: String,
    val suggestedMaxPositionRatio: Double,
    val supportingEvidenceJson: String,
    val contradictingEvidenceJson: String,
    val dataSufficiency: String,
    val missingDataJson: String,
    val limitationsJson: String,
    val dataStatus: String,
    val confidenceLabel: String,
    val confidenceExplanation: String,
    val modelId: String,
    val promptVersion: String,
    val indicatorVersion: String,
    val tradingRuleVersion: String,
    val inputSnapshotId: String,
    val inputSnapshotJson: String,
    val rawOutputJson: String,
    val validationStatus: String,
    val errorMessage: String?,
    val triggerType: String,
    val isLatestForDate: Boolean,
    val rerunReason: String?,
    val enteredSimulationFlow: Boolean
)
