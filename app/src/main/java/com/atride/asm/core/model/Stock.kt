package com.atride.asm.core.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

@Immutable
@Serializable
data class Stock(
    val symbol: String,
    val name: String,
    val market: MarketType = MarketType.A_SHARE,
    val currentPrice: Double,
    val changeAmount: Double,
    val changeRate: Double,
    val volume: Long = 0L,
    val turnover: Double = 0.0,
    val sparklinePoints: List<Float> = emptyList(),
    val hasNewAiEvent: Boolean = false,
    val isMonitored: Boolean = false,
    val dataTime: String = "",
    val secId: String = "",
    val openPrice: Double = Double.NaN,
    val highPrice: Double = Double.NaN,
    val lowPrice: Double = Double.NaN,
    val preClose: Double = Double.NaN,
    val turnoverRate: Double = Double.NaN,
    val amplitude: Double = Double.NaN,
    val volumeRatio: Double = Double.NaN,
    val peRatio: Double = Double.NaN,
    val upperLimit: Double = Double.NaN,
    val lowerLimit: Double = Double.NaN,
    val tradingStatusCode: Int = 0,
    val quoteEpochSeconds: Long = 0L
)
