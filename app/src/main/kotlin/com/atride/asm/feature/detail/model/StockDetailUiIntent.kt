package com.atride.asm.feature.detail.model

import com.atride.asm.core.model.StockAnnouncementItem
import com.atride.asm.core.model.StockDecision
import com.atride.asm.core.mvi.UiIntent
import java.io.File

sealed interface StockDetailUiIntent : UiIntent {
    data class Load(
        val symbol: String,
        val preferredPortfolioId: String? = null
    ) : StockDetailUiIntent
    data class SelectHoldingAccount(val accountId: String) : StockDetailUiIntent
    data class SelectPeriod(val period: ChartPeriod) : StockDetailUiIntent
    data class SelectBottomSection(val section: DetailBottomSection) : StockDetailUiIntent
    data object RefreshAnnouncements : StockDetailUiIntent
    data class OpenAnnouncementDocument(val item: StockAnnouncementItem, val cacheDir: File) : StockDetailUiIntent
    data object CloseAnnouncementDocument : StockDetailUiIntent
    data class AskAiAboutAnnouncement(val item: StockAnnouncementItem) : StockDetailUiIntent
    data class AskAiAboutChartGuide(val prompt: String) : StockDetailUiIntent
    data object ToggleWatch : StockDetailUiIntent
    data object CreateTask : StockDetailUiIntent
    data object AskAi : StockDetailUiIntent
    data object Retry : StockDetailUiIntent
    data object RetryChart : StockDetailUiIntent
    data object GenerateDailyDecision : StockDetailUiIntent
    data object OpenRerunDialog : StockDetailUiIntent
    data object CloseRerunDialog : StockDetailUiIntent
    data class ConfirmManualRerun(val reason: String) : StockDetailUiIntent
    data class OpenFullAnalysis(val decision: StockDecision) : StockDetailUiIntent
    data object CloseFullAnalysis : StockDetailUiIntent
    data object OpenHistoryDialog : StockDetailUiIntent
    data object CloseHistoryDialog : StockDetailUiIntent
}
