package com.atride.asm.feature.simulation.model

import com.atride.asm.core.model.FeeAndSlippageConfig
import com.atride.asm.core.model.PaperRiskConfig
import com.atride.asm.core.model.PortfolioMode
import com.atride.asm.core.model.PromptProfileId
import com.atride.asm.core.model.QuantStrategyConfig
import com.atride.asm.core.mvi.UiIntent
import com.atride.asm.data.ai.LlmProviderProfile

sealed interface SimulationUiIntent : UiIntent {
    data object Refresh : SimulationUiIntent
    data class SelectPortfolio(val portfolioId: String) : SimulationUiIntent
    data class SelectSubTab(val tab: SimulationSubTab) : SimulationUiIntent
    data class SelectEquityRange(val range: EquityRange) : SimulationUiIntent
    data class SelectOrdersSection(val mode: OrdersSectionMode) : SimulationUiIntent
    data class SelectOrderSideFilter(val filter: TradeSideFilter) : SimulationUiIntent
    data class SelectOrderStatusFilter(val filter: OrderStatusFilter) : SimulationUiIntent
    data class SelectFillSideFilter(val filter: TradeSideFilter) : SimulationUiIntent
    data class SelectFillPnlFilter(val filter: FillPnlFilter) : SimulationUiIntent
    data object TriggerManualSelfReview : SimulationUiIntent
    data class SwitchPortfolioMode(val mode: PortfolioMode) : SimulationUiIntent
    data object SettlePendingOrders : SimulationUiIntent
    data object RefreshValuationAndEval : SimulationUiIntent
    data class RunAutonomousDiscovery(val maxCandidates: Int = 4) : SimulationUiIntent
    data class RunArenaAllPortfolios(val maxCandidates: Int = 4) : SimulationUiIntent
    data object RunWatchlistBatch : SimulationUiIntent
    data object OpenCreatePortfolioDialog : SimulationUiIntent
    data object CloseCreatePortfolioDialog : SimulationUiIntent
    data class CreateExperimentPortfolio(
        val name: String,
        val initialCash: Double,
        val promptProfileId: PromptProfileId,
        val customDirective: String,
        val llmProfileId: String? = null,
        val quantConfig: QuantStrategyConfig? = null
    ) : SimulationUiIntent

    data object OpenSettingsDialog : SimulationUiIntent
    data object CloseSettingsDialog : SimulationUiIntent
    data class SavePortfolioSettings(
        val name: String,
        val mode: PortfolioMode,
        val promptProfileId: PromptProfileId,
        val customDirective: String,
        val llmProfileId: String? = null,
        val quantConfig: QuantStrategyConfig? = null,
        val riskConfig: PaperRiskConfig,
        val feeConfig: FeeAndSlippageConfig
    ) : SimulationUiIntent

    data object OpenResetDialog : SimulationUiIntent
    data object CloseResetDialog : SimulationUiIntent
    data class ConfirmResetPortfolio(val initialCash: Double, val name: String) : SimulationUiIntent
    data class OpenOrderDetail(val orderId: String) : SimulationUiIntent
    data object CloseOrderDetail : SimulationUiIntent
    data class CancelPendingOrder(val orderId: String) : SimulationUiIntent
    data class OpenStockDetail(val symbol: String) : SimulationUiIntent
    data class QuickAddLlmProfile(val profile: LlmProviderProfile, val makeDefault: Boolean = false) : SimulationUiIntent
    data class TestQuickLlmProfile(val profile: LlmProviderProfile) : SimulationUiIntent
    data object ClearQuickLlmTestState : SimulationUiIntent
}
