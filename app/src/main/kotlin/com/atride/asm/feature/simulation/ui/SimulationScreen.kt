package com.atride.asm.feature.simulation.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atride.asm.R
import com.atride.asm.core.adaptive.AppWindowInfo
import com.atride.asm.core.adaptive.rememberAppWindowInfo
import com.atride.asm.core.model.ArenaPortfolioComparisonItem
import com.atride.asm.core.model.AutonomousCycleItem
import com.atride.asm.core.model.AutonomousCycleStatus
import com.atride.asm.core.model.DecisionEvaluationItem
import com.atride.asm.core.model.DecisionEvaluationStatus
import com.atride.asm.core.model.DiscoveredCandidateItem
import com.atride.asm.core.model.HealthAlertItem
import com.atride.asm.core.model.HealthStatusLevel
import com.atride.asm.core.model.MarketRegimeLevel
import com.atride.asm.core.model.MarketRegimeSnapshot
import com.atride.asm.core.model.OrderSide
import com.atride.asm.core.model.PaperFill
import com.atride.asm.core.model.PaperOrder
import com.atride.asm.core.model.PaperOrderStatus
import com.atride.asm.core.model.PaperPortfolio
import com.atride.asm.core.model.PaperPosition
import com.atride.asm.core.model.PortfolioDashboard
import com.atride.asm.core.model.PortfolioHealthReport
import com.atride.asm.core.model.PortfolioMode
import com.atride.asm.core.model.PortfolioPerformanceReview
import com.atride.asm.core.model.PortfolioSelfReviewItem
import com.atride.asm.core.model.PositionHealthItem
import com.atride.asm.core.model.SchedulerStatusInfo
import com.atride.asm.core.model.SelfReviewHypothesisVerdictItem
import com.atride.asm.core.model.SelfReviewTradeNoteItem
import com.atride.asm.core.model.StrategyHypothesisItem
import com.atride.asm.core.model.VersionPerformanceGroup
import com.atride.asm.feature.simulation.SimulationViewModel
import com.atride.asm.feature.simulation.model.EquityRange
import com.atride.asm.feature.simulation.model.FillPnlFilter
import com.atride.asm.feature.simulation.model.OrderStatusFilter
import com.atride.asm.feature.simulation.model.OrdersSectionMode
import com.atride.asm.feature.simulation.model.SimulationSubTab
import com.atride.asm.feature.simulation.model.SimulationUiEffect
import com.atride.asm.feature.simulation.model.SimulationUiIntent
import com.atride.asm.feature.simulation.model.SimulationUiState
import com.atride.asm.feature.simulation.model.TradeSideFilter
import com.atride.asm.ui.DevicePreviews
import com.atride.asm.ui.PreviewFixtures
import com.atride.asm.ui.StockMonitorAdaptiveThemePreview
import com.atride.asm.ui.StockMonitorPreview
import com.atride.asm.ui.ThemePreviews
import com.atride.asm.ui.chart.EquityCurveCard
import com.atride.asm.ui.component.DataStatusPill
import com.atride.asm.ui.component.FintechHairline
import com.atride.asm.ui.component.FintechSegmentedTabs
import com.atride.asm.ui.component.FintechShimmerRowSkeleton
import com.atride.asm.ui.component.MarketBoardTag
import com.atride.asm.ui.component.fintechRowClickable
import com.atride.asm.ui.theme.AiAccent
import com.atride.asm.ui.theme.AiAccentContainer
import com.atride.asm.ui.theme.AppIcons
import com.atride.asm.ui.theme.BadgeTextStyle
import com.atride.asm.ui.theme.BrandPrimary
import com.atride.asm.ui.theme.CodeTextStyle
import com.atride.asm.ui.theme.FintechTheme
import com.atride.asm.ui.theme.HeroPriceStyle
import com.atride.asm.ui.theme.NumericStyle
import com.atride.asm.ui.theme.RowPriceStyle
import com.atride.asm.ui.theme.ScreenTitleStyle
import com.atride.asm.ui.theme.StockNameStyle
import com.atride.asm.ui.theme.WarningAmber
import org.koin.androidx.compose.koinViewModel
import java.util.Locale

@Composable
fun SimulationScreen(
    onNavigateToDetail: (String) -> Unit,
    viewModel: SimulationViewModel = koinViewModel()
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        viewModel.effect.collect { effect ->
            when (effect) {
                is SimulationUiEffect.ShowToast -> {
                    Toast.makeText(context, effect.message, Toast.LENGTH_LONG).show()
                }
                is SimulationUiEffect.NavigateToDetail -> onNavigateToDetail(effect.symbol)
            }
        }
    }

    SimulationContent(
        state = state,
        onIntent = viewModel::sendIntent,
        onFetchModels = viewModel::fetchAvailableModels
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SimulationContent(
    state: SimulationUiState,
    onIntent: (SimulationUiIntent) -> Unit,
    windowInfo: AppWindowInfo = rememberAppWindowInfo(),
    onFetchModels: (suspend (apiKey: String, baseUrl: String, dialect: com.atride.asm.data.ai.LlmProviderDialect) -> Result<List<String>>)? = null
) {
    val dashboard = state.dashboard
    val colors = FintechTheme.colors

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bgCanvas)
    ) {
        SimulationTerminalHeader(
            dashboard = dashboard,
            isBusy = state.isLoading || state.isActionRunning,
            onRefresh = { onIntent(SimulationUiIntent.Refresh) },
            onOpenSettings = { onIntent(SimulationUiIntent.OpenSettingsDialog) }
        )

        if (state.isActionRunning) {
            LinearProgressIndicator(
                color = AiAccent,
                trackColor = colors.bgSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
            )
            state.actionStatusText?.let { text ->
                Text(
                    text = text,
                    style = CodeTextStyle.copy(fontSize = 11.sp),
                    color = AiAccent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 5.dp)
                )
            }
        } else if (state.isSwitchingPortfolio) {
            LinearProgressIndicator(
                color = AiAccent,
                trackColor = colors.bgCanvas,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.5.dp)
            )
        }

        when {
            state.isLoading && dashboard == null -> {
                FintechShimmerRowSkeleton(rowCount = 6, modifier = Modifier.padding(top = 8.dp))
            }

            dashboard == null -> {
                DisconnectedPane(
                    message = state.errorMessage ?: "无法连接模拟交易后端服务",
                    onRetry = { onIntent(SimulationUiIntent.Refresh) }
                )
            }

            else -> {
                val effectiveSelectedPortfolioId = state.selectedPortfolioId ?: dashboard.portfolio.id
                val activePortfolios = remember(dashboard) {
                    dashboard.allActivePortfolios.ifEmpty { listOf(dashboard.portfolio) }
                }
                PortfolioSwitcherStrip(
                    portfolios = activePortfolios,
                    selectedId = effectiveSelectedPortfolioId,
                    onSelect = { onIntent(SimulationUiIntent.SelectPortfolio(it)) },
                    onCreateNew = { onIntent(SimulationUiIntent.OpenCreatePortfolioDialog) }
                )

                val pendingCount = remember(dashboard.orders) {
                    dashboard.orders.count {
                        it.status == PaperOrderStatus.PENDING || it.status == PaperOrderStatus.PARTIALLY_FILLED
                    }
                }
                val overviewLabel = stringResource(R.string.sim_subtab_overview)
                val positionsLabel = stringResource(R.string.sim_subtab_positions)
                val ordersLabel = stringResource(R.string.sim_subtab_orders_fills)
                val reviewLabel = stringResource(R.string.sim_subtab_review)
                val tabLabelOf: (SimulationSubTab) -> String = { tab ->
                    when (tab) {
                        SimulationSubTab.OVERVIEW -> overviewLabel
                        SimulationSubTab.POSITIONS ->
                            if (dashboard.positions.isNotEmpty()) "$positionsLabel ${dashboard.positions.size}" else positionsLabel
                        SimulationSubTab.ORDERS_FILLS ->
                            if (pendingCount > 0) "$ordersLabel $pendingCount" else ordersLabel
                        SimulationSubTab.REVIEW -> reviewLabel
                    }
                }

                if (windowInfo.canShowTwoPanes) {
                    val rightTabs = remember {
                        listOf(
                            SimulationSubTab.POSITIONS,
                            SimulationSubTab.ORDERS_FILLS,
                            SimulationSubTab.REVIEW
                        )
                    }
                    val activeRightTab = if (state.selectedSubTab == SimulationSubTab.OVERVIEW) {
                        SimulationSubTab.POSITIONS
                    } else {
                        state.selectedSubTab
                    }
                    Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        Box(modifier = Modifier.weight(0.45f).fillMaxHeight()) {
                            PullToRefreshBox(
                                isRefreshing = state.isLoading,
                                onRefresh = { onIntent(SimulationUiIntent.Refresh) },
                                modifier = Modifier.fillMaxSize()
                            ) {
                                OverviewTabContent(
                                    dashboard = dashboard,
                                    activeCycle = state.activeAutonomousCycle,
                                    selectedRange = state.selectedRange,
                                    isActionRunning = state.isActionRunning,
                                    onRangeSelected = { onIntent(SimulationUiIntent.SelectEquityRange(it)) },
                                    onSwitchMode = { onIntent(SimulationUiIntent.SwitchPortfolioMode(it)) },
                                    onSettleOrders = { onIntent(SimulationUiIntent.SettlePendingOrders) },
                                    onRefreshValuation = { onIntent(SimulationUiIntent.RefreshValuationAndEval) },
                                    onRunAutonomousDiscovery = { onIntent(SimulationUiIntent.RunAutonomousDiscovery(4)) },
                                    onRunArenaAll = { onIntent(SimulationUiIntent.RunArenaAllPortfolios(4)) },
                                    onRunBatch = { onIntent(SimulationUiIntent.RunWatchlistBatch) },
                                    onStockClick = { onIntent(SimulationUiIntent.OpenStockDetail(it)) }
                                )
                            }
                        }
                        VerticalDivider(
                            thickness = 0.5.dp,
                            color = colors.hairline,
                            modifier = Modifier.fillMaxHeight()
                        )
                        Column(modifier = Modifier.weight(0.55f).fillMaxHeight()) {
                            FintechSegmentedTabs(
                                items = rightTabs,
                                selected = activeRightTab,
                                labelOf = tabLabelOf,
                                onSelect = { onIntent(SimulationUiIntent.SelectSubTab(it)) },
                                tagOf = { "sim_subtab_${it.name.lowercase()}" }
                            )
                            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                when (activeRightTab) {
                                    SimulationSubTab.POSITIONS -> PositionsTabContent(
                                        positions = dashboard.positions,
                                        portfolioHealth = dashboard.portfolioHealth,
                                        onStockClick = { onIntent(SimulationUiIntent.OpenStockDetail(it)) }
                                    )
                                    SimulationSubTab.ORDERS_FILLS -> OrdersAndFillsTabContent(
                                        orders = dashboard.orders,
                                        fills = dashboard.fills,
                                        sectionMode = state.ordersSectionMode,
                                        orderSideFilter = state.orderSideFilter,
                                        orderStatusFilter = state.orderStatusFilter,
                                        fillSideFilter = state.fillSideFilter,
                                        fillPnlFilter = state.fillPnlFilter,
                                        onSelectSection = { onIntent(SimulationUiIntent.SelectOrdersSection(it)) },
                                        onSelectOrderSide = { onIntent(SimulationUiIntent.SelectOrderSideFilter(it)) },
                                        onSelectOrderStatus = { onIntent(SimulationUiIntent.SelectOrderStatusFilter(it)) },
                                        onSelectFillSide = { onIntent(SimulationUiIntent.SelectFillSideFilter(it)) },
                                        onSelectFillPnl = { onIntent(SimulationUiIntent.SelectFillPnlFilter(it)) },
                                        onOrderClick = { onIntent(SimulationUiIntent.OpenOrderDetail(it)) },
                                        onCancelOrder = { onIntent(SimulationUiIntent.CancelPendingOrder(it)) }
                                    )
                                    else -> ReviewTabContent(
                                        review = dashboard.review,
                                        selfReviews = dashboard.selfReviews,
                                        arenaComparison = dashboard.arenaComparison,
                                        selectedPortfolioId = effectiveSelectedPortfolioId,
                                        evaluations = dashboard.recentEvaluations,
                                        isActionRunning = state.isActionRunning,
                                        onSelectPortfolio = { onIntent(SimulationUiIntent.SelectPortfolio(it)) },
                                        onCreateNewPortfolio = { onIntent(SimulationUiIntent.OpenCreatePortfolioDialog) },
                                        onTriggerManualReview = { onIntent(SimulationUiIntent.TriggerManualSelfReview) },
                                        onStockClick = { onIntent(SimulationUiIntent.OpenStockDetail(it)) }
                                    )
                                }
                            }
                        }
                    }
                } else {
                    FintechSegmentedTabs(
                        items = SimulationSubTab.entries,
                        selected = state.selectedSubTab,
                        labelOf = tabLabelOf,
                        onSelect = { onIntent(SimulationUiIntent.SelectSubTab(it)) },
                        tagOf = { "sim_subtab_${it.name.lowercase()}" }
                    )

                    PullToRefreshBox(
                        isRefreshing = state.isLoading,
                        onRefresh = { onIntent(SimulationUiIntent.Refresh) },
                        modifier = Modifier.weight(1f)
                    ) {
                        when (state.selectedSubTab) {
                            SimulationSubTab.OVERVIEW -> OverviewTabContent(
                                dashboard = dashboard,
                                activeCycle = state.activeAutonomousCycle,
                                selectedRange = state.selectedRange,
                                isActionRunning = state.isActionRunning,
                                onRangeSelected = { onIntent(SimulationUiIntent.SelectEquityRange(it)) },
                                onSwitchMode = { onIntent(SimulationUiIntent.SwitchPortfolioMode(it)) },
                                onSettleOrders = { onIntent(SimulationUiIntent.SettlePendingOrders) },
                                onRefreshValuation = { onIntent(SimulationUiIntent.RefreshValuationAndEval) },
                                onRunAutonomousDiscovery = { onIntent(SimulationUiIntent.RunAutonomousDiscovery(4)) },
                                onRunArenaAll = { onIntent(SimulationUiIntent.RunArenaAllPortfolios(4)) },
                                onRunBatch = { onIntent(SimulationUiIntent.RunWatchlistBatch) },
                                onStockClick = { onIntent(SimulationUiIntent.OpenStockDetail(it)) }
                            )

                            SimulationSubTab.POSITIONS -> PositionsTabContent(
                                positions = dashboard.positions,
                                portfolioHealth = dashboard.portfolioHealth,
                                onStockClick = { onIntent(SimulationUiIntent.OpenStockDetail(it)) }
                            )

                            SimulationSubTab.ORDERS_FILLS -> OrdersAndFillsTabContent(
                                orders = dashboard.orders,
                                fills = dashboard.fills,
                                sectionMode = state.ordersSectionMode,
                                orderSideFilter = state.orderSideFilter,
                                orderStatusFilter = state.orderStatusFilter,
                                fillSideFilter = state.fillSideFilter,
                                fillPnlFilter = state.fillPnlFilter,
                                onSelectSection = { onIntent(SimulationUiIntent.SelectOrdersSection(it)) },
                                onSelectOrderSide = { onIntent(SimulationUiIntent.SelectOrderSideFilter(it)) },
                                onSelectOrderStatus = { onIntent(SimulationUiIntent.SelectOrderStatusFilter(it)) },
                                onSelectFillSide = { onIntent(SimulationUiIntent.SelectFillSideFilter(it)) },
                                onSelectFillPnl = { onIntent(SimulationUiIntent.SelectFillPnlFilter(it)) },
                                onOrderClick = { onIntent(SimulationUiIntent.OpenOrderDetail(it)) },
                                onCancelOrder = { onIntent(SimulationUiIntent.CancelPendingOrder(it)) }
                            )

                            SimulationSubTab.REVIEW -> ReviewTabContent(
                                review = dashboard.review,
                                selfReviews = dashboard.selfReviews,
                                arenaComparison = dashboard.arenaComparison,
                                selectedPortfolioId = effectiveSelectedPortfolioId,
                                evaluations = dashboard.recentEvaluations,
                                isActionRunning = state.isActionRunning,
                                onSelectPortfolio = { onIntent(SimulationUiIntent.SelectPortfolio(it)) },
                                onCreateNewPortfolio = { onIntent(SimulationUiIntent.OpenCreatePortfolioDialog) },
                                onTriggerManualReview = { onIntent(SimulationUiIntent.TriggerManualSelfReview) },
                                onStockClick = { onIntent(SimulationUiIntent.OpenStockDetail(it)) }
                            )
                        }
                    }
                }
            }
        }
    }

    if (state.isCreatePortfolioDialogVisible) {
        CreatePortfolioDialog(
            availableLlmProfiles = state.availableLlmProfiles,
            defaultLlmLabel = state.defaultLlmModelLabel,
            lastCreatedProfileId = state.lastQuickCreatedProfileId,
            isTestingQuickLlm = state.isTestingQuickLlm,
            quickLlmTestMessage = state.quickLlmTestMessage,
            quickLlmTestSuccess = state.quickLlmTestSuccess,
            onQuickAddLlmProfile = { profile, makeDefault ->
                onIntent(SimulationUiIntent.QuickAddLlmProfile(profile, makeDefault))
            },
            onTestQuickLlmProfile = { onIntent(SimulationUiIntent.TestQuickLlmProfile(it)) },
            onFetchModels = onFetchModels,
            onClearQuickLlmTest = { onIntent(SimulationUiIntent.ClearQuickLlmTestState) },
            onDismiss = { onIntent(SimulationUiIntent.CloseCreatePortfolioDialog) },
            onCreate = { name, cash, profile, directive, llmProfileId ->
                onIntent(SimulationUiIntent.CreateExperimentPortfolio(name, cash, profile, directive, llmProfileId))
            }
        )
    }

    if (state.isSettingsDialogVisible && dashboard != null) {
        PortfolioSettingsDialog(
            portfolio = dashboard.portfolio,
            availableLlmProfiles = state.availableLlmProfiles,
            defaultLlmLabel = state.defaultLlmModelLabel,
            lastCreatedProfileId = state.lastQuickCreatedProfileId,
            isTestingQuickLlm = state.isTestingQuickLlm,
            quickLlmTestMessage = state.quickLlmTestMessage,
            quickLlmTestSuccess = state.quickLlmTestSuccess,
            onQuickAddLlmProfile = { profile, makeDefault ->
                onIntent(SimulationUiIntent.QuickAddLlmProfile(profile, makeDefault))
            },
            onTestQuickLlmProfile = { onIntent(SimulationUiIntent.TestQuickLlmProfile(it)) },
            onFetchModels = onFetchModels,
            onClearQuickLlmTest = { onIntent(SimulationUiIntent.ClearQuickLlmTestState) },
            onDismiss = { onIntent(SimulationUiIntent.CloseSettingsDialog) },
            onSave = { name, mode, profile, directive, llmProfileId, risk, fee ->
                onIntent(
                    SimulationUiIntent.SavePortfolioSettings(
                        name = name,
                        mode = mode,
                        promptProfileId = profile,
                        customDirective = directive,
                        llmProfileId = llmProfileId,
                        riskConfig = risk,
                        feeConfig = fee
                    )
                )
            },
            onOpenReset = {
                onIntent(SimulationUiIntent.CloseSettingsDialog)
                onIntent(SimulationUiIntent.OpenResetDialog)
            }
        )
    }

    if (state.isResetDialogVisible && dashboard != null) {
        ResetPortfolioDialog(
            currentPortfolio = dashboard.portfolio,
            onDismiss = { onIntent(SimulationUiIntent.CloseResetDialog) },
            onConfirmReset = { cash, name ->
                onIntent(SimulationUiIntent.ConfirmResetPortfolio(cash, name))
            }
        )
    }

    state.selectedOrderDetail?.let { detail ->
        OrderDetailDialog(
            detail = detail,
            onDismiss = { onIntent(SimulationUiIntent.CloseOrderDetail) },
            onCancelOrder = { onIntent(SimulationUiIntent.CancelPendingOrder(it)) }
        )
    }
}

@Composable
private fun SimulationTerminalHeader(
    dashboard: PortfolioDashboard?,
    isBusy: Boolean,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val colors = FintechTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.bgCanvas)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .padding(start = 16.dp, end = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = stringResource(R.string.sim_title),
                    style = ScreenTitleStyle,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(3.dp))
                        .background(Color(0x22F5A623))
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "虚拟资金",
                        style = BadgeTextStyle.copy(fontSize = 9.sp),
                        color = WarningAmber
                    )
                }
                if (dashboard != null) {
                    val curArena = dashboard.arenaComparison.firstOrNull { it.portfolioId == dashboard.portfolio.id }
                    val modelShort = curArena?.boundModelLabel?.takeIf { it.isNotBlank() }
                    val metaLabel = if (modelShort != null) {
                        "${dashboard.portfolio.mode.uiLabel} · $modelShort"
                    } else {
                        dashboard.portfolio.mode.uiLabel
                    }
                    Text(
                        text = metaLabel,
                        style = CodeTextStyle.copy(fontSize = 10.sp),
                        color = colors.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    enabled = !isBusy,
                    onClick = onRefresh,
                    modifier = Modifier.size(38.dp)
                ) {
                    Icon(
                        imageVector = AppIcons.Refresh,
                        contentDescription = "刷新模拟账户",
                        tint = colors.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                if (dashboard != null) {
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(
                            imageVector = AppIcons.Settings,
                            contentDescription = "模拟账户设置",
                            tint = colors.textPrimary,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }
        }
        FintechHairline()
    }
}

// =====================================================================
// 多策略对照实验账户切换条（扁平极细描边胶囊，替代 FilterChip）
// =====================================================================

@Composable
private fun PortfolioSwitcherStrip(
    portfolios: List<PaperPortfolio>,
    selectedId: String,
    onSelect: (String) -> Unit,
    onCreateNew: () -> Unit
) {
    val colors = FintechTheme.colors
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        items(portfolios, key = { it.id }) { pf ->
            val selected = pf.id == selectedId
            val retPct = if (pf.initialCash > 0.0) (pf.totalAsset - pf.initialCash) / pf.initialCash * 100.0 else 0.0
            val retColor = pnlColor(retPct)
            val interactionSource = remember { MutableInteractionSource() }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier
                    .height(30.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (selected) colors.bgInteractive else colors.bgSurface)
                    .border(
                        width = 0.5.dp,
                        color = if (selected) colors.textSecondary.copy(alpha = 0.55f) else colors.hairline,
                        shape = RoundedCornerShape(6.dp)
                    )
                    .clickable(
                        interactionSource = interactionSource,
                        indication = null
                    ) { if (!selected) onSelect(pf.id) }
                    .padding(horizontal = 10.dp)
            ) {
                Text(
                    text = pf.promptProfileId.uiLabel,
                    style = NumericStyle.copy(
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                    ),
                    color = if (selected) colors.textPrimary else colors.textSecondary
                )
                Text(
                    text = formatSignedPct(retPct),
                    style = NumericStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                    color = retColor
                )
            }
        }
        item {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .height(30.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(colors.bgSurface)
                    .border(0.5.dp, colors.hairline, RoundedCornerShape(6.dp))
                    .clickable(onClick = onCreateNew)
                    .padding(horizontal = 10.dp)
            ) {
                Text(
                    text = "+ 对照账户",
                    style = NumericStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                    color = BrandPrimary
                )
            }
        }
    }
}

// =====================================================================
// Sub-Tab 1: 总览
// =====================================================================

@Composable
private fun OverviewTabContent(
    dashboard: PortfolioDashboard,
    activeCycle: AutonomousCycleItem?,
    selectedRange: EquityRange,
    isActionRunning: Boolean,
    onRangeSelected: (EquityRange) -> Unit,
    onSwitchMode: (PortfolioMode) -> Unit,
    onSettleOrders: () -> Unit,
    onRefreshValuation: () -> Unit,
    onRunAutonomousDiscovery: () -> Unit,
    onRunArenaAll: () -> Unit,
    onRunBatch: () -> Unit,
    onStockClick: (String) -> Unit
) {
    val pf = dashboard.portfolio
    val review = dashboard.review
    val cycles = buildList {
        if (activeCycle != null && activeCycle.portfolioId == pf.id) add(activeCycle)
        dashboard.recentAutonomousCycles.forEach { c ->
            if (none { it.id == c.id }) add(c)
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(bottom = 20.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item(key = "hero_asset") {
            PortfolioHeroSection(portfolio = pf, review = review)
        }

        if (dashboard.marketRegime != null || dashboard.portfolioHealth != null) {
            item(key = "regime_and_health") {
                MarketRegimeAndHealthCard(
                    marketRegime = dashboard.marketRegime,
                    portfolioHealth = dashboard.portfolioHealth,
                    onStockClick = onStockClick,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }
        }

        item(key = "actions_panel") {
            ModeAndActionsSection(
                portfolio = pf,
                activePortfolioCount = dashboard.allActivePortfolios.size.coerceAtLeast(1),
                pendingOrdersCount = dashboard.orders.count {
                    it.status == PaperOrderStatus.PENDING || it.status == PaperOrderStatus.PARTIALLY_FILLED
                },
                isActionRunning = isActionRunning,
                onSwitchMode = onSwitchMode,
                onSettleOrders = onSettleOrders,
                onRefreshValuation = onRefreshValuation,
                onRunAutonomousDiscovery = onRunAutonomousDiscovery,
                onRunArenaAll = onRunArenaAll,
                onRunBatch = onRunBatch,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
            )
        }

        if (cycles.isNotEmpty()) {
            item(key = "autonomous_logs") {
                AutonomousDiscoveryLogSection(
                    cycles = cycles.take(5),
                    onStockClick = onStockClick,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }
        }

        if (dashboard.strategyHypotheses.isNotEmpty()) {
            item(key = "hypotheses") {
                StrategyHypothesesSection(
                    hypotheses = dashboard.strategyHypotheses.take(6),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }
        }

        item(key = "equity_curve") {
            EquityCurveCard(
                snapshots = dashboard.snapshots,
                initialCash = pf.initialCash,
                selectedRange = selectedRange,
                onRangeSelected = onRangeSelected,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )
        }

        item(key = "scheduler_rules") {
            SchedulerAndRuleSection(
                portfolio = pf,
                scheduler = dashboard.scheduler,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )
        }
    }
}

@Composable
private fun PortfolioHeroSection(
    portfolio: PaperPortfolio,
    review: PortfolioPerformanceReview
) {
    val colors = FintechTheme.colors
    val retColor = pnlColor(review.cumulativeReturnPct)
    val dailyColor = pnlColor(review.dailyPnlCny)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.bgCanvas)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "${portfolio.name} · 总资产 (CNY)",
                    style = CodeTextStyle.copy(fontSize = 11.sp),
                    color = colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "¥${fmtMoney(portfolio.totalAsset)}",
                    style = HeroPriceStyle.copy(fontSize = 30.sp),
                    color = colors.textPrimary
                )
            }
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = formatSignedPct(review.cumulativeReturnPct),
                    style = NumericStyle.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold),
                    color = retColor
                )
                Text(
                    text = "累计 ${formatSignedMoney(review.cumulativePnlCny)}",
                    style = CodeTextStyle.copy(fontSize = 11.sp),
                    color = retColor
                )
            }
        }

        FintechHairline()

        Row(modifier = Modifier.fillMaxWidth()) {
            SimMetricCell("初始本金", "¥${fmtMoney(portfolio.initialCash)}", Modifier.weight(1f))
            SimMetricCell("可用现金", "¥${fmtMoney(portfolio.cashBalance)}", Modifier.weight(1f))
            SimMetricCell("冻结资金", "¥${fmtMoney(portfolio.frozenCash)}", Modifier.weight(1f))
        }
        Row(modifier = Modifier.fillMaxWidth()) {
            SimMetricCell("持仓市值", "¥${fmtMoney(portfolio.positionMarketValue)}", Modifier.weight(1f))
            SimMetricCell("已实现盈亏", formatSignedMoney(portfolio.realizedPnl), Modifier.weight(1f), pnlColor(portfolio.realizedPnl))
            SimMetricCell("未实现盈亏", formatSignedMoney(portfolio.unrealizedPnl), Modifier.weight(1f), pnlColor(portfolio.unrealizedPnl))
        }
        Row(modifier = Modifier.fillMaxWidth()) {
            SimMetricCell("当日盈亏", formatSignedMoney(review.dailyPnlCny), Modifier.weight(1f), dailyColor)
            SimMetricCell("最大回撤", "${fmt2(review.maxDrawdownPct)}%", Modifier.weight(1f), colors.stockDown)
            SimMetricCell("累计费用", "¥${fmt2(portfolio.totalFeesPaid)}", Modifier.weight(1f))
        }
    }
    FintechHairline()
}

@Composable
private fun ModeAndActionsSection(
    portfolio: PaperPortfolio,
    activePortfolioCount: Int,
    pendingOrdersCount: Int,
    isActionRunning: Boolean,
    onSwitchMode: (PortfolioMode) -> Unit,
    onSettleOrders: () -> Unit,
    onRefreshValuation: () -> Unit,
    onRunAutonomousDiscovery: () -> Unit,
    onRunArenaAll: () -> Unit,
    onRunBatch: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = FintechTheme.colors
    val mode = portfolio.mode

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.bgSurface)
            .border(0.5.dp, colors.hairline, RoundedCornerShape(10.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = portfolio.promptProfileId.uiLabel,
                    style = StockNameStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary
                )
                Text(
                    text = portfolio.promptProfileId.shortDesc,
                    style = CodeTextStyle.copy(fontSize = 11.sp),
                    color = colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            // 紧凑分段模式开关（替代 FilterChip）
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(colors.bgCanvas)
                    .border(0.5.dp, colors.hairline, RoundedCornerShape(6.dp))
                    .padding(2.dp)
            ) {
                PortfolioMode.entries.forEach { m ->
                    val active = m == mode
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (active) colors.bgInteractive else Color.Transparent)
                            .clickable(enabled = !isActionRunning && !active) { onSwitchMode(m) }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = m.uiLabel,
                            style = BadgeTextStyle.copy(fontSize = 10.sp),
                            color = if (active) colors.textPrimary else colors.textMuted
                        )
                    }
                }
            }
        }

        if (mode == PortfolioMode.ADVICE_ONLY) {
            // 仅建议模式下才提供手动触发研究（不自动下单、不干扰模拟盘账本纪律）
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isActionRunning) BrandPrimary.copy(alpha = 0.45f) else BrandPrimary)
                    .clickable(enabled = !isActionRunning, onClick = onRunAutonomousDiscovery)
            ) {
                Text(
                    text = "研究选股 + 巡检持仓（${portfolio.promptProfileId.uiLabel}）",
                    style = NumericStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
            }
        } else {
            // 自动模拟模式由服务端定时全自动托管，隐藏手动跑单按钮以防重复下单污染复盘纪律
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.bgCanvas)
                    .border(0.5.dp, colors.hairline, RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(AiAccent)
                )
                Text(
                    text = if (activePortfolioCount >= 2) {
                        "自动托管中 · 交易日 10:00 / 14:30 / 15:10 自动同步巡检全部 $activePortfolioCount 个策略并复盘"
                    } else {
                        "自动托管中 · 交易日 10:00 / 14:30 / 15:10 自动选股、巡检持仓并复盘"
                    },
                    style = CodeTextStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
                    color = colors.textSecondary
                )
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            SimOutlineButton(
                label = if (pendingOrdersCount > 0) "撮合挂单 ($pendingOrdersCount)" else "检查挂单撮合",
                enabled = !isActionRunning,
                onClick = onSettleOrders,
                modifier = Modifier.weight(1f)
            )
            SimOutlineButton(
                label = "刷新估值 / 评估",
                enabled = !isActionRunning,
                onClick = onRefreshValuation,
                modifier = Modifier.weight(1f)
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            Text(
                text = "仅分析我的自选 A 股 ›",
                style = CodeTextStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                color = if (isActionRunning) colors.textMuted else colors.textSecondary,
                modifier = Modifier
                    .clickable(enabled = !isActionRunning, onClick = onRunBatch)
                    .padding(vertical = 2.dp)
            )
        }
    }
}

@Composable
private fun SimOutlineButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = FintechTheme.colors
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(36.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(colors.bgCanvas)
            .border(0.5.dp, colors.hairline, RoundedCornerShape(6.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp)
    ) {
        Text(
            text = label,
            style = NumericStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
            color = if (enabled) colors.textPrimary else colors.textMuted,
            maxLines = 1
        )
    }
}

@Composable
private fun StrategyHypothesesSection(
    hypotheses: List<StrategyHypothesisItem>,
    modifier: Modifier = Modifier
) {
    val colors = FintechTheme.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.bgSurface)
            .border(0.5.dp, colors.hairline, RoundedCornerShape(10.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "AI 自主策略假设与迭代日志",
            style = StockNameStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
            color = colors.textPrimary
        )
        hypotheses.forEachIndexed { idx, h ->
            if (idx > 0) FintechHairline()
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        text = h.tradeDate,
                        style = CodeTextStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                        color = AiAccent
                    )
                    Text(
                        text = h.promptVersion,
                        style = CodeTextStyle.copy(fontSize = 10.sp),
                        color = colors.textMuted
                    )
                }
                if (h.observation.isNotBlank()) {
                    Text(
                        text = "观察：${h.observation}",
                        style = NumericStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
                        color = colors.textSecondary
                    )
                }
                Text(
                    text = "假设：${h.hypothesis}",
                    style = NumericStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium, lineHeight = 17.sp),
                    color = colors.textPrimary
                )
                if (h.expectedValidationSignal.isNotBlank()) {
                    Text(
                        text = "验证：${h.expectedValidationSignal}",
                        style = NumericStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
                        color = BrandPrimary
                    )
                }
            }
        }
    }
}

@Composable
private fun AutonomousDiscoveryLogSection(
    cycles: List<AutonomousCycleItem>,
    onStockClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = FintechTheme.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.bgSurface)
            .border(0.5.dp, colors.hairline, RoundedCornerShape(10.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "AI 全市场自主选股与巡检日志",
            style = StockNameStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
            color = colors.textPrimary
        )

        cycles.forEachIndexed { idx, cycle ->
            if (idx > 0) FintechHairline()
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = cycle.tradeDate.ifBlank { cycle.startedAt.take(10) },
                            style = CodeTextStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                            color = colors.textPrimary
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(3.dp))
                                .background(AiAccentContainer)
                                .padding(horizontal = 5.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = cycle.defensiveStance.uiLabel,
                                color = AiAccent,
                                style = BadgeTextStyle.copy(fontSize = 10.sp)
                            )
                        }
                    }
                    val statusColor = when (cycle.status) {
                        AutonomousCycleStatus.COMPLETED -> colors.stockDown
                        AutonomousCycleStatus.FAILED -> colors.stockUp
                        AutonomousCycleStatus.PARTIAL_FAILED -> WarningAmber
                        else -> AiAccent
                    }
                    Text(
                        text = cycle.status.uiLabel,
                        style = BadgeTextStyle.copy(fontSize = 11.sp),
                        color = statusColor
                    )
                }

                if (cycle.marketRegimeSummary.isNotBlank()) {
                    Text(
                        text = "大盘环境：${cycle.marketRegimeSummary}",
                        style = NumericStyle.copy(fontSize = 12.sp, lineHeight = 17.sp),
                        color = colors.textSecondary
                    )
                }

                cycle.summaryMessage?.takeIf { it.isNotBlank() }?.let { summary ->
                    Text(
                        text = summary,
                        style = NumericStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium, lineHeight = 16.sp),
                        color = BrandPrimary
                    )
                }

                if (cycle.holdingSymbolsChecked.isNotEmpty()) {
                    Text(
                        text = "已巡检持仓：${cycle.holdingSymbolsChecked.joinToString("、")}",
                        style = CodeTextStyle.copy(fontSize = 11.sp),
                        color = colors.textMuted
                    )
                }

                cycle.proposedHypothesisSummary?.takeIf { it.isNotBlank() }?.let { hyp ->
                    Text(
                        text = "本轮假设：$hyp",
                        style = NumericStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
                        color = AiAccent
                    )
                }

                if (cycle.candidates.isNotEmpty()) {
                    cycle.candidates.forEach { cand ->
                        DiscoveredCandidateFlatRow(candidate = cand, onClick = { onStockClick(cand.symbol) })
                    }
                }

                if (cycle.discoveryTraces.isNotEmpty()) {
                    val traceLine = cycle.discoveryTraces.joinToString(" → ") { "#${it.sequence} ${it.toolName}" }
                    Text(
                        text = "工具轨迹：$traceLine",
                        style = CodeTextStyle.copy(fontSize = 10.sp),
                        color = colors.textMuted
                    )
                }
            }
        }
    }
}

@Composable
private fun DiscoveredCandidateFlatRow(
    candidate: DiscoveredCandidateItem,
    onClick: () -> Unit
) {
    val colors = FintechTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(colors.bgCanvas)
            .border(0.5.dp, colors.hairline, RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                MarketBoardTag(symbol = candidate.symbol)
                Text(
                    text = candidate.stockName,
                    style = StockNameStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary,
                    maxLines = 1
                )
                Text(
                    text = buildString {
                        append(candidate.symbol)
                        if (candidate.screenedPrice > 0.0) append(" · ¥${fmt2(candidate.screenedPrice)}")
                    },
                    style = CodeTextStyle.copy(fontSize = 11.sp),
                    color = colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            candidate.finalAction?.let { act ->
                val (fg, bg) = when (act) {
                    "BUY" -> colors.stockUp to colors.stockUpPillBg
                    "SELL", "REDUCE" -> colors.stockDown to colors.stockDownPillBg
                    else -> colors.stockFlat to colors.stockFlatPillBg
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(bg)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = act,
                        style = BadgeTextStyle.copy(fontSize = 10.sp),
                        color = fg
                    )
                }
            }
        }
        if (candidate.reason.isNotBlank()) {
            Text(
                text = candidate.reason,
                style = NumericStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
                color = colors.textSecondary
            )
        }
        if (!candidate.orderNote.isNullOrBlank()) {
            Text(
                text = "委托(${candidate.orderStatus.orEmpty()})：${candidate.orderNote}",
                style = CodeTextStyle.copy(fontSize = 11.sp),
                color = BrandPrimary
            )
        }
    }
}

@Composable
private fun SchedulerAndRuleSection(
    portfolio: PaperPortfolio,
    scheduler: SchedulerStatusInfo,
    modifier: Modifier = Modifier
) {
    val colors = FintechTheme.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.bgSurface)
            .border(0.5.dp, colors.hairline, RoundedCornerShape(10.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = "交易规则与后端调度状态",
            style = StockNameStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
            color = colors.textPrimary
        )
        Text(
            text = "规则口径：${portfolio.tradingRuleVersion}（1x 现金 / T+1 / 涨跌停与停牌保守不成交）",
            style = CodeTextStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
            color = colors.textSecondary
        )
        Text(
            text = "风控：单股 ≤ ${(portfolio.riskConfig.maxSingleStockRatio * 100).toInt()}% · 总仓 ≤ ${(portfolio.riskConfig.maxTotalPositionRatio * 100).toInt()}% · 预留现金 ≥ ${(portfolio.riskConfig.minCashReserveRatio * 100).toInt()}% · 上限 ${portfolio.riskConfig.maxHoldingCount} 只",
            style = CodeTextStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
            color = colors.textSecondary
        )
        Text(
            text = "费率：滑点 ${fmt2(portfolio.feeConfig.slippageRate * 100)}% · 佣金万${fmt2(portfolio.feeConfig.commissionRate * 10000)}（最低 ¥${fmt2(portfolio.feeConfig.minCommissionCny)}）· 印花税 ${fmt2(portfolio.feeConfig.stampDutyRate * 100)}%",
            style = CodeTextStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
            color = colors.textSecondary
        )
        FintechHairline(modifier = Modifier.padding(vertical = 2.dp))
        Text(
            text = "无人值守自动巡检：${if (scheduler.enabled && scheduler.unattendedLlmAutoRunReady) "已就绪（无需手动点击）" else if (scheduler.enabled) "待同步 DeepSeek Key" else "已关闭"}",
            style = CodeTextStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
            color = if (scheduler.enabled && scheduler.unattendedLlmAutoRunReady) colors.stockDown else WarningAmber
        )
        Text(
            text = "自动排班：09:35 开盘撮合 · 10:00 早盘持仓风控 · 14:30 尾盘主力选股 · 15:10 盘后估值与复盘",
            style = CodeTextStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
            color = BrandPrimary
        )
        if (scheduler.lastSchedulerNote.isNotBlank()) {
            Text(
                text = scheduler.lastSchedulerNote,
                style = CodeTextStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
                color = colors.textMuted
            )
        }
    }
}

// =====================================================================
// Sub-Tab 2: 当前持仓（边到边扁平持仓行 + 0.5.dp 分割线）
// =====================================================================

@Composable
private fun PositionsTabContent(
    positions: List<PaperPosition>,
    portfolioHealth: PortfolioHealthReport?,
    onStockClick: (String) -> Unit
) {
    if (positions.isEmpty()) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (portfolioHealth != null) {
                PortfolioHealthSummaryStrip(
                    health = portfolioHealth,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                )
            }
            EmptyStatePane(
                title = "当前模拟账户空仓",
                subtitle = portfolioHealth?.summary?.takeIf { it.isNotBlank() }
                    ?: "空仓与观望完全合法。当 AI 生成有效买入信号并撮合成交后，将在此展示实时盈亏与 T+1 可卖数量。"
            )
        }
        return
    }

    val healthBySymbol = remember(portfolioHealth) {
        portfolioHealth?.positionHealths?.associateBy { it.symbol }.orEmpty()
    }

    LazyColumn(
        contentPadding = PaddingValues(bottom = 16.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        if (portfolioHealth != null) {
            item(key = "positions_health_summary") {
                PortfolioHealthSummaryStrip(
                    health = portfolioHealth,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                )
            }
        }
        itemsIndexed(positions, key = { _, it -> it.id }) { idx, pos ->
            PositionFlatRow(
                pos = pos,
                health = healthBySymbol[pos.symbol],
                onClick = { onStockClick(pos.symbol) }
            )
            if (idx < positions.lastIndex) {
                FintechHairline(modifier = Modifier.padding(horizontal = 16.dp))
            }
        }
    }
}

@Composable
private fun PositionFlatRow(
    pos: PaperPosition,
    health: PositionHealthItem?,
    onClick: () -> Unit
) {
    val colors = FintechTheme.colors
    val uColor = pnlColor(pos.unrealizedPnl)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fintechRowClickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                MarketBoardTag(symbol = pos.symbol)
                Text(
                    text = pos.stockName,
                    style = StockNameStyle,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = pos.symbol,
                    style = CodeTextStyle,
                    color = colors.textMuted
                )
                DataStatusPill(status = pos.priceDataStatus)
                if (health?.announcementRiskLevel == com.atride.asm.core.model.AnnouncementRiskLevel.FATAL ||
                    health?.announcementRiskLevel == com.atride.asm.core.model.AnnouncementRiskLevel.WARNING
                ) {
                    val isFatal = health.announcementRiskLevel == com.atride.asm.core.model.AnnouncementRiskLevel.FATAL
                    val annFg = if (isFatal) colors.stockUp else WarningAmber
                    val annBg = if (isFatal) colors.stockUpPillBg else Color(0x24F5A623)
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(3.dp))
                            .background(annBg)
                            .padding(horizontal = 5.dp, vertical = 1.5.dp)
                    ) {
                        Text(
                            text = health.announcementRiskTag?.takeIf { it.isNotBlank() } ?: if (isFatal) "硬雷" else "公告",
                            style = BadgeTextStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.SemiBold),
                            color = annFg,
                            maxLines = 1
                        )
                    }
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = formatSignedMoney(pos.unrealizedPnl),
                    style = RowPriceStyle.copy(fontSize = 15.sp),
                    color = uColor
                )
                Text(
                    text = formatSignedPct(pos.unrealizedPnlPct),
                    style = CodeTextStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                    color = uColor
                )
            }
        }

        Row(modifier = Modifier.fillMaxWidth()) {
            SimMetricCell("持仓 / 可卖", "${pos.quantity} / ${pos.availableQuantity}", Modifier.weight(1f))
            SimMetricCell("成本 / 现价", "${fmt2(pos.averageCost)} / ${fmt2(pos.marketPrice)}", Modifier.weight(1.1f))
            SimMetricCell("市值 / 占比", "¥${fmtMoney(pos.marketValue)} (${fmt1(pos.weightRatio * 100)}%)", Modifier.weight(1.2f))
        }

        if (health != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val (hFg, hBg) = healthColors(health.status)
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(3.dp))
                        .background(hBg)
                        .padding(horizontal = 5.dp, vertical = 1.5.dp)
                ) {
                    Text(
                        text = "${health.status.uiLabel} ${health.healthScore}",
                        style = BadgeTextStyle.copy(fontSize = 9.sp),
                        color = hFg
                    )
                }
                health.tags.forEach { tag ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(3.dp))
                            .background(colors.bgSurface)
                            .border(0.5.dp, colors.hairline, RoundedCornerShape(3.dp))
                            .padding(horizontal = 5.dp, vertical = 1.5.dp)
                    ) {
                        Text(
                            text = tag,
                            style = BadgeTextStyle.copy(fontSize = 9.sp),
                            color = if (health.status == HealthStatusLevel.WARNING) hFg else colors.textSecondary
                        )
                    }
                }
                if (health.holdingTradingDays > 0) {
                    Text(
                        text = "持 ${health.holdingTradingDays}日",
                        style = CodeTextStyle.copy(fontSize = 10.sp),
                        color = colors.textMuted
                    )
                }
            }
            if (health.advice.isNotBlank() && health.status != HealthStatusLevel.HEALTHY) {
                Text(
                    text = health.advice,
                    style = NumericStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
                    color = if (health.status == HealthStatusLevel.WARNING) colors.stockUp else WarningAmber
                )
            }
        }

        if (!pos.latestAiAction.isNullOrBlank()) {
            Text(
                text = "AI 信号 ${pos.latestAiAction}（${pos.latestAiDecisionDate.orEmpty()}）· 估值日 ${pos.lastPriceDate}",
                style = CodeTextStyle.copy(fontSize = 10.sp),
                color = colors.textMuted
            )
        }
    }
}

@Composable
private fun MarketRegimeAndHealthCard(
    marketRegime: MarketRegimeSnapshot?,
    portfolioHealth: PortfolioHealthReport?,
    onStockClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = FintechTheme.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.bgSurface)
            .border(0.5.dp, colors.hairline, RoundedCornerShape(10.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (marketRegime != null) {
            val (regimeFg, regimeBg) = marketRegimeColors(marketRegime.regime)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "市场环境",
                        style = StockNameStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                        color = colors.textPrimary
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(regimeBg)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = marketRegime.regimeLabel,
                            style = BadgeTextStyle.copy(fontSize = 10.sp),
                            color = regimeFg
                        )
                    }
                    if (marketRegime.styleBias.isNotBlank()) {
                        Text(
                            text = marketRegime.styleBias,
                            style = CodeTextStyle.copy(fontSize = 10.sp),
                            color = colors.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Text(
                    text = "趋势 ${marketRegime.trendScore} · 上限 ${marketRegime.suggestedMaxPositionPct}%",
                    style = CodeTextStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Medium),
                    color = colors.textSecondary
                )
            }

            if (marketRegime.indices.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    marketRegime.indices.forEach { idx ->
                        val ret = idx.return20dPct ?: idx.changeRatePct
                        val retColor = pnlColor(ret)
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(6.dp))
                                .background(colors.bgCanvas)
                                .border(0.5.dp, colors.hairline, RoundedCornerShape(6.dp))
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = idx.name,
                                    style = CodeTextStyle.copy(fontSize = 10.sp),
                                    color = colors.textSecondary,
                                    maxLines = 1
                                )
                                val maLabel = when (idx.aboveMa20) {
                                    true -> "站MA20"
                                    false -> "破MA20"
                                    null -> ""
                                }
                                if (maLabel.isNotBlank()) {
                                    Text(
                                        text = maLabel,
                                        style = CodeTextStyle.copy(fontSize = 9.sp),
                                        color = if (idx.aboveMa20 == true) colors.stockUp else colors.stockDown
                                    )
                                }
                            }
                            Text(
                                text = "20日 ${formatSignedPct(ret)}",
                                style = NumericStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                                color = retColor,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            if (marketRegime.summary.isNotBlank()) {
                Text(
                    text = marketRegime.summary,
                    style = NumericStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
                    color = colors.textSecondary
                )
            }
        }

        if (marketRegime != null && portfolioHealth != null) {
            FintechHairline()
        }

        if (portfolioHealth != null) {
            val (hFg, hBg) = healthColors(portfolioHealth.status)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "持仓健康度",
                        style = StockNameStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                        color = colors.textPrimary
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(hBg)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "${portfolioHealth.overallScore}分 · ${portfolioHealth.statusLabel}",
                            style = BadgeTextStyle.copy(fontSize = 10.sp),
                            color = hFg
                        )
                    }
                }
                Text(
                    text = "仓位 ${fmt1(portfolioHealth.positionRatioPct)}% / 建议≤${portfolioHealth.suggestedMaxPositionPct}%",
                    style = CodeTextStyle.copy(fontSize = 10.sp),
                    color = if (portfolioHealth.positionRatioPct > portfolioHealth.suggestedMaxPositionPct + 8.0) WarningAmber else colors.textMuted
                )
            }

            if (portfolioHealth.summary.isNotBlank()) {
                Text(
                    text = portfolioHealth.summary,
                    style = NumericStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
                    color = colors.textSecondary
                )
            }

            portfolioHealth.alerts.take(2).forEach { alert ->
                HealthAlertInlineRow(
                    alert = alert,
                    onClick = alert.symbol?.let { sym -> { onStockClick(sym) } }
                )
            }
        }
    }
}

@Composable
private fun PortfolioHealthSummaryStrip(
    health: PortfolioHealthReport,
    modifier: Modifier = Modifier
) {
    val colors = FintechTheme.colors
    val (hFg, hBg) = healthColors(health.status)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(colors.bgSurface)
            .border(0.5.dp, colors.hairline, RoundedCornerShape(8.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "组合健康体检",
                    style = StockNameStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(hBg)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "${health.overallScore}分 · ${health.statusLabel}",
                        style = BadgeTextStyle.copy(fontSize = 10.sp),
                        color = hFg
                    )
                }
            }
            Text(
                text = "预警 ${health.warningPositionCount} 只",
                style = CodeTextStyle.copy(fontSize = 11.sp),
                color = if (health.warningPositionCount > 0) colors.stockUp else colors.textMuted
            )
        }
        Row(modifier = Modifier.fillMaxWidth()) {
            SimMetricCell("总仓位 / 上限", "${fmt1(health.positionRatioPct)}% / ${health.suggestedMaxPositionPct}%", Modifier.weight(1.2f))
            SimMetricCell("最大单票", "${fmt1(health.maxSingleWeightPct)}%", Modifier.weight(0.9f))
            SimMetricCell("前3集中度", "${fmt1(health.top3WeightPct)}%", Modifier.weight(0.9f))
        }
        if (health.summary.isNotBlank()) {
            Text(
                text = health.summary,
                style = NumericStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
                color = colors.textSecondary
            )
        }
    }
}

@Composable
private fun HealthAlertInlineRow(
    alert: HealthAlertItem,
    onClick: (() -> Unit)?
) {
    val colors = FintechTheme.colors
    val (fg, bg) = healthColors(alert.severity)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(colors.bgCanvas)
            .border(0.5.dp, colors.hairline, RoundedCornerShape(6.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .padding(top = 1.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(bg)
                .padding(horizontal = 5.dp, vertical = 1.dp)
        ) {
            Text(
                text = alert.severity.uiLabel,
                style = BadgeTextStyle.copy(fontSize = 9.sp),
                color = fg
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = alert.title,
                style = NumericStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary
            )
            Text(
                text = alert.detail,
                style = NumericStyle.copy(fontSize = 11.sp, lineHeight = 15.sp),
                color = colors.textSecondary
            )
        }
    }
}

@Composable
private fun marketRegimeColors(level: MarketRegimeLevel): Pair<Color, Color> {
    val colors = FintechTheme.colors
    return when (level) {
        MarketRegimeLevel.BULL_OFFENSIVE -> colors.stockUp to colors.stockUpPillBg
        MarketRegimeLevel.RANGE_ROTATION -> BrandPrimary to Color(0x243B82F6)
        MarketRegimeLevel.WEAK_DEFENSIVE -> WarningAmber to Color(0x22F5A623)
        MarketRegimeLevel.EXTREME_RISK_OFF -> colors.stockDown to colors.stockDownPillBg
        MarketRegimeLevel.UNKNOWN -> colors.textSecondary to colors.stockFlatPillBg
    }
}

@Composable
private fun healthColors(level: HealthStatusLevel): Pair<Color, Color> {
    val colors = FintechTheme.colors
    return when (level) {
        HealthStatusLevel.HEALTHY -> colors.stockDown to colors.stockDownPillBg
        HealthStatusLevel.ATTENTION -> WarningAmber to Color(0x22F5A623)
        HealthStatusLevel.WARNING -> colors.stockUp to colors.stockUpPillBg
    }
}

// =====================================================================
// Sub-Tab 3: 模拟委托与成交明细（边到边扁平列表）
// =====================================================================

@Composable
private fun OrdersAndFillsTabContent(
    orders: List<PaperOrder>,
    fills: List<PaperFill>,
    sectionMode: OrdersSectionMode,
    orderSideFilter: TradeSideFilter,
    orderStatusFilter: OrderStatusFilter,
    fillSideFilter: TradeSideFilter,
    fillPnlFilter: FillPnlFilter,
    onSelectSection: (OrdersSectionMode) -> Unit,
    onSelectOrderSide: (TradeSideFilter) -> Unit,
    onSelectOrderStatus: (OrderStatusFilter) -> Unit,
    onSelectFillSide: (TradeSideFilter) -> Unit,
    onSelectFillPnl: (FillPnlFilter) -> Unit,
    onOrderClick: (String) -> Unit,
    onCancelOrder: (String) -> Unit
) {
    val colors = FintechTheme.colors

    val filteredOrders = remember(orders, orderSideFilter, orderStatusFilter) {
        orders.filter { ord ->
            val matchSide = when (orderSideFilter) {
                TradeSideFilter.ALL -> true
                TradeSideFilter.BUY -> ord.side == OrderSide.BUY
                TradeSideFilter.SELL -> ord.side == OrderSide.SELL
            }
            val matchStatus = when (orderStatusFilter) {
                OrderStatusFilter.ALL -> true
                OrderStatusFilter.ACTIVE -> ord.status == PaperOrderStatus.CREATED ||
                    ord.status == PaperOrderStatus.PENDING ||
                    ord.status == PaperOrderStatus.PARTIALLY_FILLED
                OrderStatusFilter.FILLED -> ord.status == PaperOrderStatus.FILLED
                OrderStatusFilter.EXCEPTION -> ord.status == PaperOrderStatus.CANCELLED ||
                    ord.status == PaperOrderStatus.EXPIRED ||
                    ord.status == PaperOrderStatus.REJECTED_RISK ||
                    ord.status == PaperOrderStatus.REJECTED_DATA ||
                    ord.status == PaperOrderStatus.REJECTED_EXECUTION
            }
            matchSide && matchStatus
        }
    }

    val filteredFills = remember(fills, fillSideFilter, fillPnlFilter) {
        fills.filter { fill ->
            val matchSide = when (fillSideFilter) {
                TradeSideFilter.ALL -> true
                TradeSideFilter.BUY -> fill.side == OrderSide.BUY
                TradeSideFilter.SELL -> fill.side == OrderSide.SELL
            }
            val matchPnl = when (fillPnlFilter) {
                FillPnlFilter.ALL -> true
                FillPnlFilter.PROFIT -> fill.side == OrderSide.SELL && fill.realizedPnlDelta > 0.0
                FillPnlFilter.LOSS -> fill.side == OrderSide.SELL && fill.realizedPnlDelta < 0.0
            }
            matchSide && matchPnl
        }
    }

    val winFillCount = remember(fills) { fills.count { it.side == OrderSide.SELL && it.realizedPnlDelta > 0.0 } }
    val lossFillCount = remember(fills) { fills.count { it.side == OrderSide.SELL && it.realizedPnlDelta < 0.0 } }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OrdersSectionMode.entries.forEach { m ->
                val count = if (m == OrdersSectionMode.ORDERS) orders.size else fills.size
                val selected = sectionMode == m
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .height(28.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(if (selected) colors.bgInteractive else Color.Transparent)
                        .then(
                            if (selected) Modifier.border(0.5.dp, colors.hairline, RoundedCornerShape(5.dp))
                            else Modifier
                        )
                        .clickable { onSelectSection(m) }
                        .padding(horizontal = 10.dp)
                ) {
                    Text(
                        text = "${m.label} ($count)",
                        style = NumericStyle.copy(
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                        ),
                        color = if (selected) colors.textPrimary else colors.textSecondary
                    )
                }
            }
        }

        // 方向 + 状态/盈亏 多维筛选条
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (sectionMode == OrdersSectionMode.ORDERS) {
                TradeSideFilter.entries.forEach { sf ->
                    val active = orderSideFilter == sf
                    val accent = when (sf) {
                        TradeSideFilter.BUY -> colors.stockUp
                        TradeSideFilter.SELL -> colors.stockDown
                        TradeSideFilter.ALL -> colors.textPrimary
                    }
                    CompactFilterChip(
                        label = sf.label,
                        selected = active,
                        activeColor = accent,
                        onClick = { onSelectOrderSide(sf) }
                    )
                }
                Box(
                    modifier = Modifier
                        .width(0.5.dp)
                        .height(14.dp)
                        .background(colors.hairline)
                )
                OrderStatusFilter.entries.forEach { stf ->
                    val active = orderStatusFilter == stf
                    val accent = when (stf) {
                        OrderStatusFilter.ACTIVE -> BrandPrimary
                        OrderStatusFilter.FILLED -> colors.stockDown
                        OrderStatusFilter.EXCEPTION -> WarningAmber
                        OrderStatusFilter.ALL -> colors.textPrimary
                    }
                    CompactFilterChip(
                        label = stf.label,
                        selected = active,
                        activeColor = accent,
                        onClick = { onSelectOrderStatus(stf) }
                    )
                }
            } else {
                TradeSideFilter.entries.forEach { sf ->
                    val active = fillSideFilter == sf
                    val accent = when (sf) {
                        TradeSideFilter.BUY -> colors.stockUp
                        TradeSideFilter.SELL -> colors.stockDown
                        TradeSideFilter.ALL -> colors.textPrimary
                    }
                    CompactFilterChip(
                        label = sf.label,
                        selected = active,
                        activeColor = accent,
                        onClick = { onSelectFillSide(sf) }
                    )
                }
                Box(
                    modifier = Modifier
                        .width(0.5.dp)
                        .height(14.dp)
                        .background(colors.hairline)
                )
                FillPnlFilter.entries.forEach { pf ->
                    val active = fillPnlFilter == pf
                    val accent = when (pf) {
                        FillPnlFilter.PROFIT -> colors.stockUp
                        FillPnlFilter.LOSS -> colors.stockDown
                        FillPnlFilter.ALL -> colors.textPrimary
                    }
                    val label = when (pf) {
                        FillPnlFilter.PROFIT -> "${pf.label} $winFillCount"
                        FillPnlFilter.LOSS -> "${pf.label} $lossFillCount"
                        FillPnlFilter.ALL -> pf.label
                    }
                    CompactFilterChip(
                        label = label,
                        selected = active,
                        activeColor = accent,
                        onClick = { onSelectFillPnl(pf) }
                    )
                }
            }
        }
        FintechHairline()

        if (sectionMode == OrdersSectionMode.ORDERS) {
            val isFiltered = orderSideFilter != TradeSideFilter.ALL || orderStatusFilter != OrderStatusFilter.ALL
            if (isFiltered && orders.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.bgSurface)
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "筛选结果 ${filteredOrders.size} / ${orders.size} 条委托",
                        style = CodeTextStyle.copy(fontSize = 11.sp),
                        color = colors.textSecondary
                    )
                    Text(
                        text = "重置筛选",
                        style = BadgeTextStyle.copy(fontSize = 10.sp),
                        color = BrandPrimary,
                        modifier = Modifier.clickable {
                            onSelectOrderSide(TradeSideFilter.ALL)
                            onSelectOrderStatus(OrderStatusFilter.ALL)
                        }
                    )
                }
                FintechHairline()
            }

            if (orders.isEmpty()) {
                EmptyStatePane(
                    title = "暂无模拟委托记录",
                    subtitle = "在自动模拟模式下，每笔 AI 买卖委托及其风控校验与撮合轨迹都会完整留痕。"
                )
            } else if (filteredOrders.isEmpty()) {
                EmptyStatePane(
                    title = "当前筛选条件下无委托记录",
                    subtitle = "可切换上方方向或状态条件，或点击「重置筛选」查看全部委托。"
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 16.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    itemsIndexed(filteredOrders, key = { _, it -> it.id }) { idx, ord ->
                        OrderFlatRow(
                            order = ord,
                            onClick = { onOrderClick(ord.id) },
                            onCancel = { onCancelOrder(ord.id) }
                        )
                        if (idx < filteredOrders.lastIndex) {
                            FintechHairline(modifier = Modifier.padding(horizontal = 16.dp))
                        }
                    }
                }
            }
        } else {
            val isFiltered = fillSideFilter != TradeSideFilter.ALL || fillPnlFilter != FillPnlFilter.ALL
            if (isFiltered && fills.isNotEmpty()) {
                val realizedSum = remember(filteredFills) {
                    filteredFills.filter { it.side == OrderSide.SELL }.sumOf { it.realizedPnlDelta }
                }
                val hasSellInFiltered = remember(filteredFills) {
                    filteredFills.any { it.side == OrderSide.SELL }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.bgSurface)
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "筛选 ${filteredFills.size} / ${fills.size} 笔",
                            style = CodeTextStyle.copy(fontSize = 11.sp),
                            color = colors.textSecondary
                        )
                        if (hasSellInFiltered) {
                            Text(
                                text = "净盈亏 ${formatSignedMoney(realizedSum)}",
                                style = NumericStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                                color = pnlColor(realizedSum)
                            )
                        }
                    }
                    Text(
                        text = "重置筛选",
                        style = BadgeTextStyle.copy(fontSize = 10.sp),
                        color = BrandPrimary,
                        modifier = Modifier.clickable {
                            onSelectFillSide(TradeSideFilter.ALL)
                            onSelectFillPnl(FillPnlFilter.ALL)
                        }
                    )
                }
                FintechHairline()
            }

            if (fills.isEmpty()) {
                EmptyStatePane(
                    title = "暂无模拟成交记录",
                    subtitle = "挂单满足撮合条件并成交后，将按真实行情 + 滑点/费用生成完整成交凭证。"
                )
            } else if (filteredFills.isEmpty()) {
                EmptyStatePane(
                    title = "当前筛选条件下无成交记录",
                    subtitle = "盈亏筛选针对已平仓卖出成交；可切换方向/盈亏标签或点击「重置筛选」。"
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 16.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    itemsIndexed(filteredFills, key = { _, it -> it.id }) { idx, fill ->
                        FillFlatRow(fill = fill)
                        if (idx < filteredFills.lastIndex) {
                            FintechHairline(modifier = Modifier.padding(horizontal = 16.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactFilterChip(
    label: String,
    selected: Boolean,
    activeColor: Color,
    onClick: () -> Unit
) {
    val colors = FintechTheme.colors
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .height(24.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(if (selected) colors.bgInteractive else colors.bgSurface)
            .border(
                width = 0.5.dp,
                color = if (selected) activeColor.copy(alpha = 0.55f) else colors.hairline,
                shape = RoundedCornerShape(4.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp)
    ) {
        Text(
            text = label,
            style = BadgeTextStyle.copy(
                fontSize = 10.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
            ),
            color = if (selected) activeColor else colors.textSecondary,
            maxLines = 1
        )
    }
}

@Composable
private fun OrderFlatRow(
    order: PaperOrder,
    onClick: () -> Unit,
    onCancel: () -> Unit
) {
    val colors = FintechTheme.colors
    val (bg, fg) = orderStatusColors(order.status)
    val sideColor = if (order.side == OrderSide.BUY) colors.stockUp else colors.stockDown
    val sideBg = if (order.side == OrderSide.BUY) colors.stockUpPillBg else colors.stockDownPillBg

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fintechRowClickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(3.dp))
                        .background(sideBg)
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = order.side.uiLabel,
                        color = sideColor,
                        style = BadgeTextStyle.copy(fontSize = 10.sp)
                    )
                }
                Text(
                    text = order.stockName,
                    style = StockNameStyle,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = order.symbol,
                    style = CodeTextStyle,
                    color = colors.textMuted
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(bg)
                    .padding(horizontal = 6.dp, vertical = 2.5.dp)
            ) {
                Text(
                    text = order.status.uiLabel,
                    color = fg,
                    style = BadgeTextStyle.copy(fontSize = 10.sp)
                )
            }
        }

        val qtyText = if (order.status == PaperOrderStatus.PARTIALLY_FILLED) {
            "已成 ${order.filledQuantity}/${order.requestedQuantity}股"
        } else {
            "${order.requestedQuantity}股"
        }
        val limitText = order.limitPrice?.let { " · 限价 ${fmt2(it)}" } ?: ""
        Text(
            text = "$qtyText$limitText · 参考 ${fmt2(order.referencePrice)}" +
                (order.executedPrice?.let { " · 成交 ${fmt2(it)}" } ?: " · 预计 ${fmt2(order.expectedPrice)}"),
            style = CodeTextStyle.copy(fontSize = 12.sp),
            color = colors.textPrimary
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val typeLabel = when (order.orderType) {
                "LIVE_INTRADAY" -> "盘中实时"
                "LIMIT" -> "严格限价"
                else -> "次日开盘"
            }
            Text(
                text = "$typeLabel · 生效 ${order.effectiveTradeDate} · 至 ${order.expireDate}",
                style = CodeTextStyle.copy(fontSize = 11.sp),
                color = colors.textMuted
            )
            if (order.status == PaperOrderStatus.PENDING || order.status == PaperOrderStatus.PARTIALLY_FILLED) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(colors.stockUpPillBg)
                        .clickable(onClick = onCancel)
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = if (order.status == PaperOrderStatus.PARTIALLY_FILLED) "撤余单" else "撤单",
                        color = colors.stockUp,
                        style = BadgeTextStyle.copy(fontSize = 11.sp)
                    )
                }
            }
        }

        if (!order.rejectReason.isNullOrBlank()) {
            Text(
                text = "说明：${order.rejectReason}",
                style = NumericStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
                color = WarningAmber
            )
        }
    }
}

@Composable
private fun FillFlatRow(fill: PaperFill) {
    val colors = FintechTheme.colors
    val sideColor = if (fill.side == OrderSide.BUY) colors.stockUp else colors.stockDown
    val sideBg = if (fill.side == OrderSide.BUY) colors.stockUpPillBg else colors.stockDownPillBg

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(3.dp))
                        .background(sideBg)
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                ) {
                    Text(fill.side.uiLabel, color = sideColor, style = BadgeTextStyle.copy(fontSize = 10.sp))
                }
                Text(fill.stockName, style = StockNameStyle, color = colors.textPrimary)
                Text(fill.symbol, style = CodeTextStyle, color = colors.textMuted)
            }
            Text(fill.tradeDate, style = CodeTextStyle.copy(fontSize = 11.sp), color = colors.textMuted)
        }
        Text(
            text = "成交 ¥${fmt2(fill.fillPrice)} × ${fill.filledQuantity} 股 = ¥${fmtMoney(fill.grossAmount)}",
            style = CodeTextStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
            color = colors.textPrimary
        )
        Text(
            text = "费用 ¥${fmt2(fill.totalFees)}（佣 ¥${fmt2(fill.commission)} · 税 ¥${fmt2(fill.stampDuty)} · 过 ¥${fmt2(fill.transferFee)}）· 净变动 ${formatSignedMoney(fill.netCashChange)}",
            style = CodeTextStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
            color = colors.textSecondary
        )
        if (fill.side == OrderSide.SELL) {
            Text(
                text = "本笔已实现盈亏 ${formatSignedMoney(fill.realizedPnlDelta)}" +
                    (fill.holdingTradingDays?.let { " · 持有 $it 交易日" } ?: ""),
                style = NumericStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                color = pnlColor(fill.realizedPnlDelta)
            )
        }
        Text(
            text = "溯源 ${fill.decisionId} · ${fill.executionRuleVersion}",
            style = CodeTextStyle.copy(fontSize = 10.sp),
            color = colors.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

// =====================================================================
// Sub-Tab 4: 投资复盘
// =====================================================================

@Composable
private fun ReviewTabContent(
    review: PortfolioPerformanceReview,
    selfReviews: List<PortfolioSelfReviewItem>,
    arenaComparison: List<ArenaPortfolioComparisonItem>,
    selectedPortfolioId: String,
    evaluations: List<DecisionEvaluationItem>,
    isActionRunning: Boolean,
    onSelectPortfolio: (String) -> Unit,
    onCreateNewPortfolio: () -> Unit,
    onTriggerManualReview: () -> Unit,
    onStockClick: (String) -> Unit
) {
    val colors = FintechTheme.colors
    val groupedEvaluations = remember(evaluations) {
        evaluations
            .groupBy { it.decisionId }
            .entries
            .take(25)
            .map { (id, itemsForDecision) ->
                val sorted = itemsForDecision.sortedBy { it.horizonTradingDays }
                Triple(id, sorted.first(), sorted)
            }
    }
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item(key = "arena_board") {
            ArenaComparisonSection(
                items = arenaComparison,
                selectedPortfolioId = selectedPortfolioId,
                onSelectPortfolio = onSelectPortfolio,
                onCreateNewPortfolio = onCreateNewPortfolio
            )
        }

        item(key = "ai_self_review_journal") {
            AiSelfReviewJournalSection(
                reviews = selfReviews,
                isActionRunning = isActionRunning,
                onTriggerManualReview = onTriggerManualReview,
                onStockClick = onStockClick
            )
        }

        if (review.isSampleSizeLow) {
            item(key = "sample_warn") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0x22F5A623))
                        .border(0.5.dp, WarningAmber.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
                        .padding(10.dp)
                ) {
                    Text(
                        text = review.sampleSizeWarning,
                        color = WarningAmber,
                        style = NumericStyle.copy(fontSize = 12.sp, lineHeight = 17.sp)
                    )
                }
            }
        }

        item(key = "benchmark_stats") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.bgSurface)
                    .border(0.5.dp, colors.hairline, RoundedCornerShape(10.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "账户表现与沪深 300 基准对比",
                    style = StockNameStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary
                )
                Row(modifier = Modifier.fillMaxWidth()) {
                    SimMetricCell("累计收益", formatSignedPct(review.cumulativeReturnPct), Modifier.weight(1f), pnlColor(review.cumulativeReturnPct))
                    SimMetricCell(
                        "沪深300同期",
                        review.benchmarkReturnPct?.let { formatSignedPct(it) } ?: "暂缺",
                        Modifier.weight(1f),
                        review.benchmarkReturnPct?.let { pnlColor(it) } ?: colors.textMuted
                    )
                    SimMetricCell(
                        "超额收益",
                        review.excessReturnPct?.let { formatSignedPct(it) } ?: "—",
                        Modifier.weight(1f),
                        review.excessReturnPct?.let { pnlColor(it) } ?: colors.textMuted
                    )
                }
                Row(modifier = Modifier.fillMaxWidth()) {
                    SimMetricCell("账户最大回撤", "${fmt2(review.maxDrawdownPct)}%", Modifier.weight(1f), colors.stockDown)
                    SimMetricCell("基准最大回撤", review.benchmarkMaxDrawdownPct?.let { "${fmt2(it)}%" } ?: "—", Modifier.weight(1f))
                    SimMetricCell("手续费合计", "¥${fmt2(review.totalFeesCny)}", Modifier.weight(1f))
                }
                Row(modifier = Modifier.fillMaxWidth()) {
                    SimMetricCell("1周收益", review.return1wPct?.let { formatSignedPct(it) } ?: "—", Modifier.weight(1f))
                    SimMetricCell("1月收益", review.return1mPct?.let { formatSignedPct(it) } ?: "—", Modifier.weight(1f))
                    SimMetricCell("3月收益", review.return3mPct?.let { formatSignedPct(it) } ?: "—", Modifier.weight(1f))
                }
            }
        }

        item(key = "trade_quality") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.bgSurface)
                    .border(0.5.dp, colors.hairline, RoundedCornerShape(10.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "已完成交易质量统计",
                    style = StockNameStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary
                )
                Text(
                    text = "盈利 ${review.winningTradeCount} / 亏损 ${review.losingTradeCount} / 共 ${review.completedTradeCount} 笔" +
                        (review.winRatePct?.let { " · 胜率 ${fmt1(it)}%" } ?: " · 暂无已平仓样本"),
                    style = CodeTextStyle.copy(fontSize = 12.sp),
                    color = colors.textSecondary
                )
                Row(modifier = Modifier.fillMaxWidth()) {
                    SimMetricCell("平均盈利", review.avgWinCny?.let { formatSignedMoney(it) } ?: "—", Modifier.weight(1f), colors.stockUp)
                    SimMetricCell("平均亏损", review.avgLossCny?.let { formatSignedMoney(it) } ?: "—", Modifier.weight(1f), colors.stockDown)
                    SimMetricCell("盈亏比", review.profitLossRatio?.let { fmt2(it) } ?: "—", Modifier.weight(1f))
                }
                Row(modifier = Modifier.fillMaxWidth()) {
                    SimMetricCell("平均持有日", review.avgHoldingTradingDays?.let { "${fmt1(it)} 日" } ?: "—", Modifier.weight(1f))
                    SimMetricCell("换手率", review.turnoverRatePct?.let { "${fmt1(it)}%" } ?: "—", Modifier.weight(1f))
                    SimMetricCell("累计成交", "${review.totalFillCount} 笔", Modifier.weight(1f))
                }
            }
        }

        if (review.versionGroups.isNotEmpty()) {
            item(key = "version_groups") {
                VersionGroupsSection(groups = review.versionGroups)
            }
        }

        item(key = "eval_header") {
            Text(
                text = "AI 决策后续表现追踪（1 / 5 / 10 / 20 交易日）",
                style = StockNameStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        if (evaluations.isEmpty()) {
            item(key = "eval_empty") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.bgSurface)
                        .border(0.5.dp, colors.hairline, RoundedCornerShape(8.dp))
                        .padding(14.dp)
                ) {
                    Text(
                        text = "暂无历史决策追踪记录。生成有效 AI 决策并刷新收盘估值后，系统将在后续 1/5/10/20 个交易日自动统计收益、MFE 与 MAE。",
                        style = NumericStyle.copy(fontSize = 12.sp, lineHeight = 18.sp),
                        color = colors.textSecondary
                    )
                }
            }
        } else {
            items(groupedEvaluations, key = { it.first }) { (_, head, sortedHorizons) ->
                DecisionEvaluationFlatCard(
                    head = head,
                    horizons = sortedHorizons,
                    onClick = { onStockClick(head.symbol) }
                )
            }
        }
    }
}

@Composable
private fun AiSelfReviewJournalSection(
    reviews: List<PortfolioSelfReviewItem>,
    isActionRunning: Boolean,
    onTriggerManualReview: () -> Unit,
    onStockClick: (String) -> Unit
) {
    val colors = FintechTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.bgSurface)
            .border(0.5.dp, colors.hairline, RoundedCornerShape(10.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = AppIcons.AutoAwesome,
                    contentDescription = null,
                    tint = AiAccent,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = "AI 自动自我复盘日记",
                    style = StockNameStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(if (isActionRunning) colors.bgCanvas else AiAccentContainer)
                    .border(
                        width = 0.5.dp,
                        color = if (isActionRunning) colors.hairline else AiAccent.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(5.dp)
                    )
                    .clickable(enabled = !isActionRunning, onClick = onTriggerManualReview)
                    .padding(horizontal = 8.dp, vertical = 3.5.dp)
            ) {
                Text(
                    text = if (isActionRunning) "复盘中..." else "立即复盘",
                    style = BadgeTextStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                    color = if (isActionRunning) colors.textMuted else AiAccent
                )
            }
        }

        if (reviews.isEmpty()) {
            Text(
                text = "无需手动操作：每日 15:10 盘后估值结算后或产生真实持仓/成交后，AI 将自动对照真实账本复盘盈亏得失，并把沉淀的纪律自动注入下一轮决策记忆。",
                style = NumericStyle.copy(fontSize = 12.sp, lineHeight = 18.sp),
                color = colors.textMuted
            )
        } else {
            val visibleReviews = remember(reviews) { reviews.take(5) }
            visibleReviews.forEachIndexed { idx, item ->
                key(item.id) {
                    if (idx > 0) FintechHairline()
                    SelfReviewEntryBlock(
                        item = item,
                        expandedByDefault = idx == 0,
                        onStockClick = onStockClick
                    )
                }
            }
        }
    }
}

@Composable
private fun SelfReviewEntryBlock(
    item: PortfolioSelfReviewItem,
    expandedByDefault: Boolean,
    onStockClick: (String) -> Unit
) {
    val colors = FintechTheme.colors
    var expanded by remember(item.id) { mutableStateOf(expandedByDefault) }
    val scoreColor = when {
        item.selfScore >= 75 -> colors.stockDown
        item.selfScore >= 55 -> WarningAmber
        else -> colors.stockUp
    }
    val scoreBg = when {
        item.selfScore >= 75 -> colors.stockDownPillBg
        item.selfScore >= 55 -> Color(0x22F5A623)
        else -> colors.stockUpPillBg
    }
    val triggerLabel = when (item.triggerSource) {
        "POST_CLOSE_AUTO" -> "盘后终局复盘"
        "USER_MANUAL" -> "手动即时复盘"
        else -> "周期自动复盘"
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = item.tradeDate,
                    style = CodeTextStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary
                )
                Text(
                    text = triggerLabel,
                    style = CodeTextStyle.copy(fontSize = 10.sp),
                    color = colors.textMuted
                )
                Text(
                    text = if (expanded) "收起" else "展开详情",
                    style = CodeTextStyle.copy(fontSize = 10.sp),
                    color = BrandPrimary
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(scoreBg)
                    .padding(horizontal = 7.dp, vertical = 2.5.dp)
            ) {
                Text(
                    text = "自评 ${item.selfScore} 分",
                    style = BadgeTextStyle.copy(fontSize = 10.sp),
                    color = scoreColor
                )
            }
        }

        Text(
            text = item.headline,
            style = StockNameStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
            color = colors.textPrimary
        )

        Text(
            text = item.pnlAttribution,
            style = NumericStyle.copy(fontSize = 12.sp, lineHeight = 18.sp),
            color = colors.textSecondary
        )

        if (expanded) {
            if (item.tradeReflections.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "逐笔操作解剖",
                        style = BadgeTextStyle.copy(fontSize = 11.sp),
                        color = BrandPrimary
                    )
                    item.tradeReflections.forEach { note ->
                        SelfReviewTradeNoteRow(note = note, onClick = { onStockClick(note.symbol) })
                    }
                }
            }

            if (item.mistakesAndBlindSpots.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = "暴露问题与盲区",
                        style = BadgeTextStyle.copy(fontSize = 11.sp),
                        color = WarningAmber
                    )
                    item.mistakesAndBlindSpots.forEach { m ->
                        Text(
                            text = "• $m",
                            style = NumericStyle.copy(fontSize = 12.sp, lineHeight = 17.sp),
                            color = colors.textSecondary
                        )
                    }
                }
            }

            if (item.whatWorkedWell.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = "做对的纪律",
                        style = BadgeTextStyle.copy(fontSize = 11.sp),
                        color = colors.stockDown
                    )
                    item.whatWorkedWell.forEach { w ->
                        Text(
                            text = "• $w",
                            style = NumericStyle.copy(fontSize = 12.sp, lineHeight = 17.sp),
                            color = colors.textSecondary
                        )
                    }
                }
            }

            if (item.hypothesisVerdicts.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "旧策略假设验真",
                        style = BadgeTextStyle.copy(fontSize = 11.sp),
                        color = colors.textPrimary
                    )
                    item.hypothesisVerdicts.forEach { hv ->
                        SelfReviewHypothesisRow(hv)
                    }
                }
            }
        }

        if (item.nextSessionRules.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(colors.bgCanvas)
                    .border(0.5.dp, colors.hairline, RoundedCornerShape(6.dp))
                    .drawBehind {
                        val barW = 2.dp.toPx()
                        val inset = 10.dp.toPx()
                        drawRoundRect(
                            color = AiAccent,
                            topLeft = Offset(inset, inset),
                            size = Size(barW, (size.height - inset * 2f).coerceAtLeast(0f)),
                            cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx())
                        )
                    }
                    .padding(start = 20.dp, top = 10.dp, end = 10.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = "下一轮自定纪律（已自动注入决策记忆）",
                    style = BadgeTextStyle.copy(fontSize = 10.sp),
                    color = AiAccent
                )
                item.nextSessionRules.forEach { rule ->
                    Text(
                        text = "• $rule",
                        style = NumericStyle.copy(fontSize = 12.sp, lineHeight = 17.sp),
                        color = colors.textPrimary
                    )
                }
            }
        }

        Text(
            text = "${item.modelId} · 收益 ${formatSignedPct(item.cumulativeReturnPct)} · ${item.createdAt.take(19)}",
            style = CodeTextStyle.copy(fontSize = 10.sp),
            color = colors.textMuted
        )
    }
}

@Composable
private fun SelfReviewTradeNoteRow(
    note: SelfReviewTradeNoteItem,
    onClick: () -> Unit
) {
    val colors = FintechTheme.colors
    val (catLabel, catFg, catBg) = when (note.category) {
        "WIN" -> Triple("盈利", colors.stockUp, colors.stockUpPillBg)
        "LOSS" -> Triple("亏损", colors.stockDown, colors.stockDownPillBg)
        "MISSED_ORDER" -> Triple("踏空", WarningAmber, Color(0x22F5A623))
        "REJECTED" -> Triple("拒单", colors.stockUp, colors.stockUpPillBg)
        else -> Triple("持仓", BrandPrimary, Color(0x243B82F6))
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(colors.bgCanvas)
            .border(0.5.dp, colors.hairline, RoundedCornerShape(6.dp))
            .clickable(enabled = note.symbol.isNotBlank(), onClick = onClick)
            .padding(9.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(3.dp))
                        .background(catBg)
                        .padding(horizontal = 5.dp, vertical = 1.5.dp)
                ) {
                    Text(catLabel, style = BadgeTextStyle.copy(fontSize = 9.sp), color = catFg)
                }
                if (note.symbol.isNotBlank()) {
                    MarketBoardTag(symbol = note.symbol)
                }
                Text(
                    text = note.stockName.ifBlank { note.symbol },
                    style = StockNameStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary
                )
            }
            if (note.verdict.isNotBlank()) {
                Text(
                    text = note.verdict,
                    style = CodeTextStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Medium),
                    color = catFg
                )
            }
        }
        if (note.analysis.isNotBlank()) {
            Text(
                text = note.analysis,
                style = NumericStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
                color = colors.textSecondary
            )
        }
        if (note.improvement.isNotBlank()) {
            Text(
                text = "改进：${note.improvement}",
                style = NumericStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
                color = BrandPrimary
            )
        }
    }
}

@Composable
private fun SelfReviewHypothesisRow(hv: SelfReviewHypothesisVerdictItem) {
    val colors = FintechTheme.colors
    val (label, fg, bg) = when (hv.verdict) {
        "SUPPORTED" -> Triple("已证实", colors.stockDown, colors.stockDownPillBg)
        "REFUTED" -> Triple("已证伪", colors.stockUp, colors.stockUpPillBg)
        else -> Triple("待观察", colors.textSecondary, colors.stockFlatPillBg)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(colors.bgCanvas)
            .border(0.5.dp, colors.hairline, RoundedCornerShape(6.dp))
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(3.dp))
                    .background(bg)
                    .padding(horizontal = 5.dp, vertical = 1.5.dp)
            ) {
                Text(label, style = BadgeTextStyle.copy(fontSize = 9.sp), color = fg)
            }
            Text(
                text = hv.hypothesis,
                style = NumericStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                color = colors.textPrimary,
                modifier = Modifier.weight(1f)
            )
        }
        if (hv.evidence.isNotBlank()) {
            Text(
                text = hv.evidence,
                style = CodeTextStyle.copy(fontSize = 10.sp, lineHeight = 15.sp),
                color = colors.textMuted
            )
        }
    }
}

@Composable
private fun ArenaComparisonSection(
    items: List<ArenaPortfolioComparisonItem>,
    selectedPortfolioId: String,
    onSelectPortfolio: (String) -> Unit,
    onCreateNewPortfolio: () -> Unit
) {
    val colors = FintechTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.bgSurface)
            .border(0.5.dp, colors.hairline, RoundedCornerShape(10.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "多模型 · 多策略竞技榜 (Arena)",
                style = StockNameStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary
            )
            Text(
                text = "+ 添加对照",
                style = BadgeTextStyle.copy(fontSize = 11.sp),
                color = BrandPrimary,
                modifier = Modifier
                    .clickable(onClick = onCreateNewPortfolio)
                    .padding(vertical = 2.dp)
            )
        }

        items.forEachIndexed { index, item ->
            val isCurrent = item.portfolioId == selectedPortfolioId
            val barColor = if (isCurrent) AiAccent else Color.Transparent
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isCurrent) colors.bgInteractive else colors.bgCanvas)
                    .border(
                        width = 0.5.dp,
                        color = if (isCurrent) AiAccent.copy(alpha = 0.55f) else colors.hairline,
                        shape = RoundedCornerShape(8.dp)
                    )
                    .clickable { if (!isCurrent) onSelectPortfolio(item.portfolioId) }
                    .drawBehind {
                        if (barColor != Color.Transparent) {
                            val barW = 2.dp.toPx()
                            val inset = 10.dp.toPx()
                            drawRoundRect(
                                color = barColor,
                                topLeft = Offset(inset, inset),
                                size = Size(barW, (size.height - inset * 2f).coerceAtLeast(0f)),
                                cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx())
                            )
                        }
                    }
                    .padding(start = 20.dp, top = 10.dp, end = 10.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = String.format(Locale.US, "#%02d", index + 1),
                            style = CodeTextStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                            color = if (index == 0) WarningAmber else AiAccent
                        )
                        Text(
                            text = item.name,
                            style = StockNameStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = formatSignedPct(item.cumulativeReturnPct),
                        style = RowPriceStyle.copy(fontSize = 14.sp),
                        color = pnlColor(item.cumulativeReturnPct)
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = item.promptProfileId.uiLabel,
                        style = CodeTextStyle.copy(fontSize = 10.sp),
                        color = colors.textSecondary
                    )
                    if (item.boundModelLabel.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(AiAccentContainer)
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        ) {
                            Text(
                                text = item.boundModelLabel,
                                style = BadgeTextStyle.copy(fontSize = 9.sp),
                                color = AiAccent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                Text(
                    text = "资产 ¥${fmtMoney(item.totalAsset)} · 仓位 ${fmt1(item.positionRatioPct)}% · 回撤 ${fmt2(item.maxDrawdownPct)}%",
                    style = CodeTextStyle.copy(fontSize = 11.sp),
                    color = colors.textSecondary
                )
                Text(
                    text = "持仓 ${item.openPositionCount} · 挂单 ${item.pendingOrderCount} · 平仓 ${item.completedTradeCount}" +
                        (item.winRatePct?.let { " (胜率 ${fmt1(it)}%)" } ?: "") +
                        (item.excessReturnPct?.let { " · 超额 ${formatSignedPct(it)}" } ?: "") +
                        " · 假设 ${item.hypothesisCount}",
                    style = CodeTextStyle.copy(fontSize = 10.sp),
                    color = colors.textMuted
                )
            }
        }
    }
}

@Composable
private fun VersionGroupsSection(groups: List<VersionPerformanceGroup>) {
    val colors = FintechTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.bgSurface)
            .border(0.5.dp, colors.hairline, RoundedCornerShape(10.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "按模型 / Prompt 版本隔离统计",
            style = StockNameStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
            color = colors.textPrimary
        )
        groups.forEachIndexed { idx, g ->
            if (idx > 0) FintechHairline()
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = "${g.modelId} · ${g.promptVersion}",
                    style = CodeTextStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary
                )
                Text(
                    text = "决策 ${g.decisionCount} · 5日均 ${g.avg5dReturnPct?.let { formatSignedPct(it) } ?: "待满5日"}(n=${g.evaluated5dCount}) · " +
                        "20日均 ${g.avg20dReturnPct?.let { formatSignedPct(it) } ?: "待满20日"}(n=${g.evaluated20dCount}) · " +
                        "已平仓 ${g.completedSellTrades}(胜 ${g.winTrades}) · 已实现 ${formatSignedMoney(g.realizedPnlCny)}",
                    style = CodeTextStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
                    color = colors.textSecondary
                )
            }
        }
    }
}

@Composable
private fun DecisionEvaluationFlatCard(
    head: DecisionEvaluationItem,
    horizons: List<DecisionEvaluationItem>,
    onClick: () -> Unit
) {
    val colors = FintechTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.bgSurface)
            .border(0.5.dp, colors.hairline, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                MarketBoardTag(symbol = head.symbol)
                Text(
                    text = "${head.stockName} · ${head.decisionAction}",
                    style = StockNameStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary
                )
            }
            Text(
                text = "${head.decisionDate} @ ${fmt2(head.referencePrice)}",
                style = CodeTextStyle.copy(fontSize = 11.sp),
                color = colors.textMuted
            )
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            horizons.forEach { ev ->
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(6.dp))
                        .background(colors.bgCanvas)
                        .border(0.5.dp, colors.hairline, RoundedCornerShape(6.dp))
                        .padding(vertical = 6.dp, horizontal = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text("${ev.horizonTradingDays}日", style = CodeTextStyle.copy(fontSize = 10.sp), color = colors.textMuted)
                    if (ev.evaluationStatus == DecisionEvaluationStatus.EVALUATED && ev.returnRatePct != null) {
                        Text(
                            text = formatSignedPct(ev.returnRatePct),
                            style = NumericStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                            color = pnlColor(ev.returnRatePct)
                        )
                        Text(
                            text = "MFE ${ev.maxFavorableExcursionPct?.let { fmt1(it) } ?: "-"}%",
                            style = CodeTextStyle.copy(fontSize = 9.sp),
                            color = colors.textMuted
                        )
                        Text(
                            text = "MAE ${ev.maxAdverseExcursionPct?.let { fmt1(it) } ?: "-"}%",
                            style = CodeTextStyle.copy(fontSize = 9.sp),
                            color = colors.textMuted
                        )
                    } else {
                        Text(
                            text = ev.evaluationStatus.uiLabel,
                            style = CodeTextStyle.copy(fontSize = 10.sp),
                            color = colors.textMuted
                        )
                    }
                }
            }
        }
        Text(
            text = "${head.modelId} · ${head.promptVersion}",
            style = CodeTextStyle.copy(fontSize = 10.sp),
            color = colors.textMuted
        )
    }
}

// =====================================================================
// Shared UI Helpers
// =====================================================================

@Composable
private fun SimMetricCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = FintechTheme.colors.textPrimary
) {
    val colors = FintechTheme.colors
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            text = label,
            style = CodeTextStyle.copy(fontSize = 11.sp),
            color = colors.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = value,
            style = NumericStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun DisconnectedPane(
    message: String,
    onRetry: () -> Unit
) {
    val colors = FintechTheme.colors
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(colors.bgSurface)
                .border(0.5.dp, colors.hairline, RoundedCornerShape(10.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "未连接到本机模拟交易服务",
                style = StockNameStyle.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary
            )
            Text(
                text = message,
                style = NumericStyle.copy(fontSize = 12.sp, lineHeight = 18.sp),
                color = colors.textSecondary
            )
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(BrandPrimary)
                    .clickable(onClick = onRetry)
                    .padding(horizontal = 20.dp, vertical = 9.dp)
            ) {
                Text(
                    text = "重试连接",
                    style = NumericStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                    color = Color.White
                )
            }
        }
    }
}

@Composable
private fun EmptyStatePane(title: String, subtitle: String) {
    val colors = FintechTheme.colors
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(28.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                style = StockNameStyle.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary
            )
            Text(
                text = subtitle,
                style = NumericStyle.copy(fontSize = 12.sp, lineHeight = 18.sp),
                color = colors.textMuted
            )
        }
    }
}

@Composable
private fun orderStatusColors(status: PaperOrderStatus): Pair<Color, Color> {
    val colors = FintechTheme.colors
    return when (status) {
        PaperOrderStatus.FILLED -> colors.stockDownPillBg to colors.stockDown
        PaperOrderStatus.PENDING, PaperOrderStatus.CREATED, PaperOrderStatus.PARTIALLY_FILLED -> AiAccentContainer to AiAccent
        PaperOrderStatus.REJECTED_RISK, PaperOrderStatus.REJECTED_DATA, PaperOrderStatus.REJECTED_EXECUTION -> colors.stockUpPillBg to colors.stockUp
        PaperOrderStatus.EXPIRED, PaperOrderStatus.CANCELLED -> colors.stockFlatPillBg to colors.stockFlat
    }
}

@Composable
private fun pnlColor(v: Double): Color {
    return FintechTheme.colors.quoteColor(v)
}

private fun fmtMoney(v: Double): String = String.format(Locale.US, "%,.2f", v)
private fun fmt2(v: Double): String = String.format(Locale.US, "%.2f", v)
private fun fmt1(v: Double): String = String.format(Locale.US, "%.1f", v)
private fun formatSignedPct(v: Double): String = String.format(Locale.US, "%+.2f%%", v)
private fun formatSignedMoney(v: Double): String = String.format(Locale.US, "%+,.2f", v)

@DevicePreviews
@Composable
private fun SimulationOverviewDevicePreview() {
    StockMonitorPreview {
        SimulationContent(
            state = PreviewFixtures.simulationState(SimulationSubTab.OVERVIEW),
            onIntent = {}
        )
    }
}

@ThemePreviews
@Composable
private fun SimulationOverviewThemePreview() {
    StockMonitorAdaptiveThemePreview {
        SimulationContent(
            state = PreviewFixtures.simulationState(SimulationSubTab.OVERVIEW),
            onIntent = {}
        )
    }
}

@ThemePreviews
@Composable
private fun SimulationPositionsPreview() {
    StockMonitorAdaptiveThemePreview {
        SimulationContent(
            state = PreviewFixtures.simulationState(SimulationSubTab.POSITIONS),
            onIntent = {}
        )
    }
}

@ThemePreviews
@Composable
private fun SimulationOrdersPreview() {
    StockMonitorAdaptiveThemePreview {
        SimulationContent(
            state = PreviewFixtures.simulationState(SimulationSubTab.ORDERS_FILLS, OrdersSectionMode.ORDERS),
            onIntent = {}
        )
    }
}

@ThemePreviews
@Composable
private fun SimulationReviewSelfJournalPreview() {
    StockMonitorAdaptiveThemePreview {
        SimulationContent(
            state = PreviewFixtures.simulationState(SimulationSubTab.REVIEW),
            onIntent = {}
        )
    }
}
