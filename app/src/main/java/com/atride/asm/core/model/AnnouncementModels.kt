package com.atride.asm.core.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

@Serializable
enum class AnnouncementRiskLevel(val uiLabel: String, val priority: Int) {
    FATAL("致命硬雷", 3),
    WARNING("负面关注", 2),
    POSITIVE("利好催化", 1),
    NEUTRAL("常规", 0)
}

@Immutable
@Serializable
data class StockAnnouncementItem(
    val id: String,
    val symbol: String,
    val title: String,
    val publishDate: String,
    val category: String = "",
    val riskLevel: AnnouncementRiskLevel = AnnouncementRiskLevel.NEUTRAL,
    val riskTag: String = "",
    val sourceName: String = "",
    val detailUrl: String = ""
)

@Immutable
@Serializable
data class EarningsWindowInfo(
    val hasRecentOrUpcoming: Boolean = false,
    val label: String = "",
    val latestReportDate: String? = null,
    val summary: String = ""
)

@Immutable
@Serializable
data class StockAnnouncementDigest(
    val symbol: String,
    val tradeDate: String = "",
    val lookbackDays: Int = 30,
    val items: List<StockAnnouncementItem> = emptyList(),
    val highestRisk14d: AnnouncementRiskLevel = AnnouncementRiskLevel.NEUTRAL,
    val highestRiskTag14d: String? = null,
    val fatalAlerts14d: List<String> = emptyList(),
    val warningAlerts14d: List<String> = emptyList(),
    val positiveHighlights14d: List<String> = emptyList(),
    val earningsWindow: EarningsWindowInfo? = null,
    val sourceUsed: String = "",
    val fetchedAt: String = ""
) {
    val isSupportedMarket: Boolean
        get() = sourceUsed != "UNSUPPORTED_MARKET"

    val hasAlertDot: Boolean
        get() = highestRisk14d == AnnouncementRiskLevel.FATAL ||
            highestRisk14d == AnnouncementRiskLevel.WARNING ||
            earningsWindow?.hasRecentOrUpcoming == true
}

sealed interface AnnouncementDocumentContent {
    data class PdfFile(
        val filePath: String,
        val resolvedUrl: String
    ) : AnnouncementDocumentContent

    data class PlainText(
        val title: String,
        val body: String,
        val resolvedUrl: String
    ) : AnnouncementDocumentContent
}
