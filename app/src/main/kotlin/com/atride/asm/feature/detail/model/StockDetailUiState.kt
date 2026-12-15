package com.atride.asm.feature.detail.model

import androidx.compose.runtime.Immutable
import com.atride.asm.core.model.AgentRunSummary
import com.atride.asm.core.model.AnnouncementDocumentContent
import com.atride.asm.core.model.CandleBar
import com.atride.asm.core.model.PaperPosition
import com.atride.asm.core.model.Stock
import com.atride.asm.core.model.StockAnnouncementDigest
import com.atride.asm.core.model.StockAnnouncementItem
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

enum class DetailBottomSection(val label: String) {
    AI_DECISION("AI 决策"),
    ANNOUNCEMENTS("公告排雷")
}

@Immutable
data class StockDetailUiState(
    val symbol: String = "",
    val stock: Stock? = null,
    val isLoading: Boolean = true,
    val isWatched: Boolean = false,
    val heldPosition: PaperPosition? = null,
    val selectedPeriod: ChartPeriod = ChartPeriod.DAILY,
    val selectedBottomSection: DetailBottomSection = DetailBottomSection.AI_DECISION,
    val isChartLoading: Boolean = false,
    val chartError: String? = null,
    val trendSeries: TrendSeries? = null,
    val candles: List<CandleBar> = emptyList(),
    val announcementsDigest: StockAnnouncementDigest? = null,
    val isAnnouncementsLoading: Boolean = false,
    val announcementsError: String? = null,
    val viewingAnnouncement: StockAnnouncementItem? = null,
    val viewingAnnouncementContent: AnnouncementDocumentContent? = null,
    val isViewingAnnouncementLoading: Boolean = false,
    val viewingAnnouncementError: String? = null,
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
