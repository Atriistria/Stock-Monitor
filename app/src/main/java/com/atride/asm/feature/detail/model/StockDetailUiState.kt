package com.atride.asm.feature.detail.model

import androidx.compose.runtime.Immutable
import com.atride.asm.core.model.AgentRunSummary
import com.atride.asm.core.model.CandleBar
import com.atride.asm.core.model.Stock
import com.atride.asm.core.model.StockDecision
import com.atride.asm.core.model.TrendSeries
import com.atride.asm.core.mvi.UiState

enum class ChartPeriod(val label: String) {
    TIMELINE("分时"),
    FIVE_DAY("5日"),
    DAILY("日K"),
    WEEKLY("周K"),
    MONTHLY("月K")
}

@Immutable
data class StockDetailUiState(
    val symbol: String = "",
    val stock: Stock? = null,
    val isLoading: Boolean = true,
    val isWatched: Boolean = false,
    val selectedPeriod: ChartPeriod = ChartPeriod.DAILY,
    val isChartLoading: Boolean = false,
    val chartError: String? = null,
    val trendSeries: TrendSeries? = null,
    val candles: List<CandleBar> = emptyList(),
    val latestDecision: StockDecision? = null,
    val decisionHistory: List<StockDecision> = emptyList(),
    val activeAgentRun: AgentRunSummary? = null,
    val agentError: String? = null,
    val isGeneratingDecision: Boolean = false,
    val inspectingDecision: StockDecision? = null,
    val isHistoryDialogVisible: Boolean = false,
    val isRerunDialogVisible: Boolean = false,
    val error: String? = null
) : UiState
