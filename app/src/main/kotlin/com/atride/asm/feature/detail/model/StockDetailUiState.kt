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
import com.atride.asm.core.model.StockHoldingOverlay
import com.atride.asm.core.model.StockTradeMark
import com.atride.asm.core.model.TrendSeries
import com.atride.asm.core.model.selectDefaultTradeAccountId
import com.atride.asm.core.model.toHoldingOverlay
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
    KLINE_GUIDE("K 线图解"),
    ANNOUNCEMENTS("公告排雷")
}

@Immutable
data class StockDetailUiState(
    val symbol: String = "",
    val stock: Stock? = null,
    val isLoading: Boolean = true,
    val isWatched: Boolean = false,
    val heldPosition: PaperPosition? = null,
    val holdingOverlays: List<StockHoldingOverlay> = emptyList(),
    val tradeMarks: List<StockTradeMark> = emptyList(),
    val selectedHoldingAccountId: String? = null,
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
) : UiState {
    /** 当前激活展示在顶部成本条与 K 线/分时画布上的持仓叠加项（统一兼容实盘与多模拟账户） */
    val activeHolding: StockHoldingOverlay?
        get() = holdingOverlays.firstOrNull { it.accountId == selectedHoldingAccountId }
            ?: holdingOverlays.firstOrNull()
            ?: heldPosition?.takeIf { it.quantity > 0 && it.averageCost > 0.0 }
                ?.toHoldingOverlay(accountId = "default", accountName = "")

    /** 当前 K 线画布要展示 B/S/T 买卖点标记的归属账户 ID（跟随当前持仓账户，清仓票则自动选默认交易账户） */
    val activeTradeAccountId: String?
        get() = activeHolding?.accountId
            ?: selectedHoldingAccountId?.takeIf { id -> tradeMarks.any { it.accountId == id } }
            ?: selectDefaultTradeAccountId(tradeMarks, preferredAccountId = selectedHoldingAccountId)

    /** 过滤出当前激活账户的历史买卖记录 */
    val activeTradeMarks: List<StockTradeMark>
        get() {
            val accId = activeTradeAccountId ?: return emptyList()
            return tradeMarks.filter { it.accountId == accId }
        }
}
