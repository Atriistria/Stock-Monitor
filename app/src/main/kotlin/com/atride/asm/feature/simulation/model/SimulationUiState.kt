package com.atride.asm.feature.simulation.model

import com.atride.asm.core.model.AutonomousCycleItem
import com.atride.asm.core.model.OrderDetailPayload
import com.atride.asm.core.model.PortfolioDashboard
import com.atride.asm.core.mvi.UiState
import com.atride.asm.data.ai.LlmProviderProfile

enum class SimulationSubTab(val title: String) {
    OVERVIEW("总览"),
    POSITIONS("持仓"),
    ORDERS_FILLS("委托成交"),
    REVIEW("复盘")
}

enum class EquityRange(val label: String, val tradingDays: Int?) {
    ONE_WEEK("1周", 5),
    ONE_MONTH("1月", 20),
    THREE_MONTHS("3月", 60),
    ALL("全部", null)
}

enum class OrdersSectionMode(val label: String) {
    ORDERS("模拟委托"),
    FILLS("成交明细")
}

enum class TradeSideFilter(val label: String) {
    ALL("全部方向"),
    BUY("买入"),
    SELL("卖出")
}

enum class OrderStatusFilter(val label: String) {
    ALL("全部状态"),
    ACTIVE("待成交"),
    FILLED("已成交"),
    EXCEPTION("撤单/拒单")
}

enum class FillPnlFilter(val label: String) {
    ALL("全部盈亏"),
    PROFIT("盈利"),
    LOSS("亏损")
}

data class SimulationUiState(
    val isLoading: Boolean = false,
    val isSwitchingPortfolio: Boolean = false,
    val isActionRunning: Boolean = false,
    val actionStatusText: String? = null,
    val errorMessage: String? = null,
    val dashboard: PortfolioDashboard? = null,
    val availableLlmProfiles: List<LlmProviderProfile> = emptyList(),
    val defaultLlmModelLabel: String = "deepseek-flash · high",
    val lastQuickCreatedProfileId: String? = null,
    val isTestingQuickLlm: Boolean = false,
    val quickLlmTestMessage: String? = null,
    val quickLlmTestSuccess: Boolean? = null,
    val selectedPortfolioId: String? = null,
    val activeAutonomousCycle: AutonomousCycleItem? = null,
    val selectedSubTab: SimulationSubTab = SimulationSubTab.OVERVIEW,
    val selectedRange: EquityRange = EquityRange.ALL,
    val ordersSectionMode: OrdersSectionMode = OrdersSectionMode.ORDERS,
    val orderSideFilter: TradeSideFilter = TradeSideFilter.ALL,
    val orderStatusFilter: OrderStatusFilter = OrderStatusFilter.ALL,
    val fillSideFilter: TradeSideFilter = TradeSideFilter.ALL,
    val fillPnlFilter: FillPnlFilter = FillPnlFilter.ALL,
    val isSettingsDialogVisible: Boolean = false,
    val isCreatePortfolioDialogVisible: Boolean = false,
    val isResetDialogVisible: Boolean = false,
    val selectedOrderDetail: OrderDetailPayload? = null,
    val isLoadingOrderDetail: Boolean = false
) : UiState
