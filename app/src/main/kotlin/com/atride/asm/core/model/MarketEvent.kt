package com.atride.asm.core.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

@Serializable
enum class EventType(val label: String) {
    RULE_TRIGGER("规则触发"),
    AI_INSIGHT("AI洞察"),
    MARKET_ANOMALY("行情异动"),
    NEWS_EVENT("新闻事件")
}

@Immutable
@Serializable
data class MarketEvent(
    val id: String,
    val stockSymbol: String,
    val stockName: String,
    val market: MarketType = MarketType.A_SHARE,
    val eventType: EventType,
    val timestamp: String,
    val factSummary: String,
    val aiExplanation: String,
    val dataSourceTime: String = "",
    val analysisGeneratedTime: String = "",
    val isRead: Boolean = false
)
