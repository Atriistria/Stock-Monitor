package com.atride.asm.feature.profile.model

import androidx.compose.runtime.Immutable
import com.atride.asm.core.model.HithinkIntegrationStatus
import com.atride.asm.core.model.PersonalLedgerSummary
import com.atride.asm.core.mvi.UiState
import com.atride.asm.data.ai.AiProviderConfig

enum class ProfileLedgerTab {
    PAPER,
    LIVE_RESERVED
}

@Immutable
data class AggregatedPaperSummary(
    val portfolioCount: Int = 0,
    val totalEquity: Double = 0.0,
    val totalInitialCash: Double = 0.0,
    val totalCashBalance: Double = 0.0,
    val totalPositionValue: Double = 0.0,
    val totalPnl: Double = 0.0,
    val totalReturnPct: Double = 0.0,
    val exposureRatioPct: Double = 0.0,
    val openPositionCount: Int = 0
) {
    val hasData: Boolean
        get() = portfolioCount > 0 && totalEquity > 0.0
}

@Immutable
data class ProfileUiState(
    val selectedLedgerTab: ProfileLedgerTab = ProfileLedgerTab.PAPER,
    val aiConfig: AiProviderConfig = AiProviderConfig(),
    val watchlistCount: Int = 0,
    val runningTaskCount: Int = 0,
    val totalTaskCount: Int = 0,
    val paperSummary: AggregatedPaperSummary = AggregatedPaperSummary(),
    val personalLedgerSummary: PersonalLedgerSummary = PersonalLedgerSummary(),
    val boundPortfolioNamesByProfileId: Map<String, List<String>> = emptyMap(),
    val isServerOnline: Boolean = false,
    val isCheckingServer: Boolean = false,
    val serverRuntimeLabel: String = "",
    val serverToolCount: Int = 0,
    val serverTestMessage: String? = null,
    val serverTestSuccess: Boolean? = null,
    val isModelsDialogVisible: Boolean = false,
    val isServerDialogVisible: Boolean = false,
    val isTestingProfile: Boolean = false,
    val profileTestMessage: String? = null,
    val profileTestSuccess: Boolean? = null,
    val hithinkStatus: HithinkIntegrationStatus = HithinkIntegrationStatus(),
    val isTestingHithink: Boolean = false,
    val hithinkTestMessage: String? = null,
    val hithinkTestSuccess: Boolean? = null
) : UiState
