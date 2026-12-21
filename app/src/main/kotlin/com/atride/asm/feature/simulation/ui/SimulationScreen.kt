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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.atride.asm.ui.i18n.localizedDesc
import com.atride.asm.ui.i18n.localizedLabel
import com.atride.asm.ui.i18n.tr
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
    onNavigateToDetail: (symbol: String, portfolioId: String?) -> Unit,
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
                is SimulationUiEffect.NavigateToDetail -> onNavigateToDetail(effect.symbol, effect.portfolioId)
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
                    message = state.errorMessage ?: tr(
                        "无法连接模拟交易后端服务",
                        "Unable to connect to the paper trading backend."
                    ),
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

                val overviewListState = rememberLazyListState()
                val positionsListState = rememberLazyListState()
                val ordersListState = rememberLazyListState()
                val fillsListState = rememberLazyListState()
                val reviewListState = rememberLazyListState()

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
                                    listState = overviewListState,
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
                                        listState = positionsListState,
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
                                        ordersListState = ordersListState,
                                        fillsListState = fillsListState,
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
                                        listState = reviewListState,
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
                                listState = overviewListState,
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
                                listState = positionsListState,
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
                                ordersListState = ordersListState,
                                fillsListState = fillsListState,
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
                                listState = reviewListState,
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
            onCreate = { name, cash, profile, directive, llmProfileId, quantConfig ->
                onIntent(
                    SimulationUiIntent.CreateExperimentPortfolio(
                        name = name,
                        initialCash = cash,
                        promptProfileId = profile,
                        customDirective = directive,
                        llmProfileId = llmProfileId,
                        quantConfig = quantConfig
                    )
                )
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
            onSave = { name, mode, profile, directive, llmProfileId, quantConfig, risk, fee ->
                onIntent(
                    SimulationUiIntent.SavePortfolioSettings(
                        name = name,
                        mode = mode,
                        promptProfileId = profile,
                        customDirective = directive,
                        llmProfileId = llmProfileId,
                        quantConfig = quantConfig,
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
                        text = tr("虚拟资金", "PAPER"),
                        style = BadgeTextStyle.copy(fontSize = 9.sp),
                        color = WarningAmber
                    )
                }
                if (dashboard != null) {
                    val curArena = dashboard.arenaComparison.firstOrNull { it.portfolioId == dashboard.portfolio.id }
                    val modelShort = curArena?.boundModelLabel?.takeIf { it.isNotBlank() }
                    val modeLabel = dashboard.portfolio.mode.localizedLabel()
                    val metaLabel = if (modelShort != null) {
                        "$modeLabel · $modelShort"
                    } else {
                        modeLabel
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
                        contentDescription = tr("刷新模拟账户", "Refresh Portfolio"),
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
                            contentDescription = tr("模拟账户设置", "Portfolio Settings"),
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
                    text = pf.promptProfileId.localizedLabel(),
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
                    text = tr("+ 对照账户", "+ Account"),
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
    listState: LazyListState = rememberLazyListState(),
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
        state = listState,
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
                    text = tr("${portfolio.name} · 总资产 (CNY)", "${portfolio.name} · Equity (CNY)"),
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
                    text = tr("累计 ${formatSignedMoney(review.cumulativePnlCny)}", "Total ${formatSignedMoney(review.cumulativePnlCny)}"),
                    style = CodeTextStyle.copy(fontSize = 11.sp),
                    color = retColor
                )
            }
        }

        FintechHairline()

        Row(modifier = Modifier.fillMaxWidth()) {
            SimMetricCell(tr("初始本金", "Initial"), "¥${fmtMoney(portfolio.initialCash)}", Modifier.weight(1f))
            SimMetricCell(tr("可用现金", "Cash"), "¥${fmtMoney(portfolio.cashBalance)}", Modifier.weight(1f))
            SimMetricCell(tr("冻结资金", "Frozen"), "¥${fmtMoney(portfolio.frozenCash)}", Modifier.weight(1f))
        }
        Row(modifier = Modifier.fillMaxWidth()) {
            SimMetricCell(tr("持仓市值", "Holdings"), "¥${fmtMoney(portfolio.positionMarketValue)}", Modifier.weight(1f))
            SimMetricCell(tr("已实现盈亏", "Realized"), formatSignedMoney(portfolio.realizedPnl), Modifier.weight(1f), pnlColor(portfolio.realizedPnl))
            SimMetricCell(tr("未实现盈亏", "Unrealized"), formatSignedMoney(portfolio.unrealizedPnl), Modifier.weight(1f), pnlColor(portfolio.unrealizedPnl))
        }
        Row(modifier = Modifier.fillMaxWidth()) {
            SimMetricCell(tr("当日盈亏", "Day P&L"), formatSignedMoney(review.dailyPnlCny), Modifier.weight(1f), dailyColor)
            SimMetricCell(tr("最大回撤", "Max DD"), "${fmt2(review.maxDrawdownPct)}%", Modifier.weight(1f), colors.quoteLossColor)
            SimMetricCell(tr("累计费用", "Total Fees"), "¥${fmt2(portfolio.totalFeesPaid)}", Modifier.weight(1f))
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
                    text = portfolio.promptProfileId.localizedLabel(),
                    style = StockNameStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary
                )
                Text(
                    text = if (portfolio.promptProfileId.isQuantRuleBased) {
                        val q = portfolio.quantConfig
                        tr(
                            "${q.preset.localizedLabel()} · 止损-${String.format(Locale.US, "%.1f", q.stopLossPct)}% · 持满${q.minHoldTradingDays}日 · 分差${q.rotationScoreGap.toInt()} · 0 Token",
                            "${q.preset.localizedLabel()} · SL -${String.format(Locale.US, "%.1f", q.stopLossPct)}% · Hold ${q.minHoldTradingDays}d · Gap ${q.rotationScoreGap.toInt()} · 0 Token"
                        )
                    } else {
                        portfolio.promptProfileId.localizedDesc()
                    },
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
                            text = m.localizedLabel(),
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
                val profileLabel = portfolio.promptProfileId.localizedLabel()
                Text(
                    text = tr("研究选股 + 巡检持仓（$profileLabel）", "Research & Inspect ($profileLabel)"),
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
                        tr(
                            "自动托管中 · 交易日 10:00 / 14:30 / 15:10 自动同步巡检全部 $activePortfolioCount 个策略并复盘",
                            "Auto-managed · Syncs all $activePortfolioCount strategies & reviews at 10:00 / 14:30 / 15:10"
                        )
                    } else {
                        tr(
                            "自动托管中 · 交易日 10:00 / 14:30 / 15:10 自动选股、巡检持仓并复盘",
                            "Auto-managed · Auto-screens, inspects positions & reviews at 10:00 / 14:30 / 15:10"
                        )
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
                label = if (pendingOrdersCount > 0) {
                    tr("撮合挂单 ($pendingOrdersCount)", "Settle Orders ($pendingOrdersCount)")
                } else {
                    tr("检查挂单撮合", "Check Pending Orders")
                },
                enabled = !isActionRunning,
                onClick = onSettleOrders,
                modifier = Modifier.weight(1f)
            )
            SimOutlineButton(
                label = tr("刷新估值 / 评估", "Refresh Valuation"),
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
                text = tr("仅分析我的自选 A 股 ›", "Analyze My A-Share Watchlist ›"),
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
            text = tr("AI 自主策略假设与迭代日志", "AI Strategy Hypotheses & Iteration Log"),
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
                        text = tr("观察：${h.observation}", "Observation: ${h.observation}"),
                        style = NumericStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
                        color = colors.textSecondary
                    )
                }
                Text(
                    text = tr("假设：${h.hypothesis}", "Hypothesis: ${h.hypothesis}"),
                    style = NumericStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium, lineHeight = 17.sp),
                    color = colors.textPrimary
                )
                if (h.expectedValidationSignal.isNotBlank()) {
                    Text(
                        text = tr("验证：${h.expectedValidationSignal}", "Validation: ${h.expectedValidationSignal}"),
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
            text = tr("巡检选股日志", "Patrol & Screening Log"),
            style = StockNameStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
            color = colors.textPrimary
        )

        cycles.forEachIndexed { idx, cycle ->
            if (idx > 0) FintechHairline()
            val (displayTime, baselineDate) = formatAutonomousCycleTime(
                startedAt = cycle.startedAt,
                tradeDate = cycle.tradeDate
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                            text = displayTime,
                            style = CodeTextStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(3.dp))
                                .background(AiAccentContainer)
                                .padding(horizontal = 5.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = cycle.defensiveStance.localizedLabel(),
                                color = AiAccent,
                                style = BadgeTextStyle.copy(fontSize = 10.sp),
                                maxLines = 1
                            )
                        }
                    }
                    val statusColor = when (cycle.status) {
                        AutonomousCycleStatus.COMPLETED -> colors.statusOk
                        AutonomousCycleStatus.FAILED -> colors.statusError
                        AutonomousCycleStatus.PARTIAL_FAILED -> WarningAmber
                        else -> AiAccent
                    }
                    Text(
                        text = cycle.status.localizedLabel(),
                        style = BadgeTextStyle.copy(fontSize = 11.sp),
                        color = statusColor,
                        maxLines = 1
                    )
                }

                if (baselineDate != null) {
                    Text(
                        text = tr(
                            "盘中实时巡检 · 日线指标基准 $baselineDate",
                            "Intraday run · EOD indicator base $baselineDate"
                        ),
                        style = CodeTextStyle.copy(fontSize = 10.5.sp),
                        color = colors.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (cycle.marketRegimeSummary.isNotBlank()) {
                    Text(
                        text = tr("大盘环境：${cycle.marketRegimeSummary}", "Market Regime: ${cycle.marketRegimeSummary}"),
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
                    val sep = tr("、", ", ")
                    Text(
                        text = tr(
                            "已巡检持仓：${cycle.holdingSymbolsChecked.joinToString(sep)}",
                            "Inspected Holdings: ${cycle.holdingSymbolsChecked.joinToString(sep)}"
                        ),
                        style = CodeTextStyle.copy(fontSize = 11.sp),
                        color = colors.textMuted
                    )
                }

                cycle.proposedHypothesisSummary?.takeIf { it.isNotBlank() }?.let { hyp ->
                    Text(
                        text = tr("本轮假设：$hyp", "Cycle Hypothesis: $hyp"),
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
                        text = tr("工具轨迹：$traceLine", "Tool Trace: $traceLine"),
                        style = CodeTextStyle.copy(fontSize = 10.sp),
                        color = colors.textMuted
                    )
                }
            }
        }
    }
}

/**
 * 格式化巡检日志展示时间：
 * - 主时间优先展示实际执行时间（`YYYY-MM-DD HH:mm`，如 `2026-12-17 10:00`），避免盘中巡检误显示成昨日收盘日期；
 * - 若盘中运行所引用的已收盘日线基准日（`tradeDate`）早于实际执行日期，返回该基准日作为辅助说明。
 */
internal fun formatAutonomousCycleTime(
    startedAt: String,
    tradeDate: String
): Pair<String, String?> {
    val cleanStart = startedAt.trim().replace('T', ' ')
    val cleanTradeDate = tradeDate.trim()
    val displayTime = when {
        cleanStart.length >= 16 -> cleanStart.take(16)
        cleanStart.length >= 10 -> cleanStart.take(10)
        cleanTradeDate.isNotBlank() -> cleanTradeDate
        else -> "--"
    }
    val runDate = cleanStart.take(10)
    val baselineDate = if (cleanTradeDate.isNotBlank() && runDate.length == 10 && cleanTradeDate != runDate) {
        cleanTradeDate
    } else {
        null
    }
    return displayTime to baselineDate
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
                    "BUY" -> colors.quoteGainColor to colors.quoteGainPillBg
                    "SELL", "REDUCE" -> colors.quoteLossColor to colors.quoteLossPillBg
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
                text = tr(
                    "委托(${candidate.orderStatus.orEmpty()})：${candidate.orderNote}",
                    "Order (${candidate.orderStatus.orEmpty()}): ${candidate.orderNote}"
                ),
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
            text = tr("交易规则与后端调度状态", "Trading Rules & Scheduler Status"),
            style = StockNameStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
            color = colors.textPrimary
        )
        Text(
            text = tr(
                "规则口径：${portfolio.tradingRuleVersion}（1x 现金 / T+1 / 涨跌停与停牌保守不成交）",
                "Rules: ${portfolio.tradingRuleVersion} (1x Cash / T+1 / No fill on limit-up/down or halt)"
            ),
            style = CodeTextStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
            color = colors.textSecondary
        )
        Text(
            text = tr(
                "风控：单股 ≤ ${(portfolio.riskConfig.maxSingleStockRatio * 100).toInt()}% · 总仓 ≤ ${(portfolio.riskConfig.maxTotalPositionRatio * 100).toInt()}% · 预留现金 ≥ ${(portfolio.riskConfig.minCashReserveRatio * 100).toInt()}% · 上限 ${portfolio.riskConfig.maxHoldingCount} 只",
                "Risk: Single ≤ ${(portfolio.riskConfig.maxSingleStockRatio * 100).toInt()}% · Total ≤ ${(portfolio.riskConfig.maxTotalPositionRatio * 100).toInt()}% · Cash ≥ ${(portfolio.riskConfig.minCashReserveRatio * 100).toInt()}% · Max ${portfolio.riskConfig.maxHoldingCount} stocks"
            ),
            style = CodeTextStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
            color = colors.textSecondary
        )
        Text(
            text = tr(
                "费率：滑点 ${fmt2(portfolio.feeConfig.slippageRate * 100)}% · 佣金万${fmt2(portfolio.feeConfig.commissionRate * 10000)}（最低 ¥${fmt2(portfolio.feeConfig.minCommissionCny)}）· 印花税 ${fmt2(portfolio.feeConfig.stampDutyRate * 100)}%",
                "Fees: Slip ${fmt2(portfolio.feeConfig.slippageRate * 100)}% · Comm ${fmt2(portfolio.feeConfig.commissionRate * 10000)}bps (min ¥${fmt2(portfolio.feeConfig.minCommissionCny)}) · Stamp ${fmt2(portfolio.feeConfig.stampDutyRate * 100)}%"
            ),
            style = CodeTextStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
            color = colors.textSecondary
        )
        FintechHairline(modifier = Modifier.padding(vertical = 2.dp))
        val schedStatusText = when {
            scheduler.enabled && scheduler.unattendedLlmAutoRunReady -> tr("已就绪（无需手动点击）", "Ready (Unattended)")
            scheduler.enabled -> tr("待同步模型 API Key", "Awaiting API Key Sync")
            else -> tr("已关闭", "Disabled")
        }
        Text(
            text = tr("无人值守自动巡检：$schedStatusText", "Unattended Auto-Run: $schedStatusText"),
            style = CodeTextStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
            color = if (scheduler.enabled && scheduler.unattendedLlmAutoRunReady) colors.statusOk else WarningAmber
        )
        Text(
            text = tr(
                "自动排班：09:35 开盘撮合 · 10:00 早盘持仓风控 · 14:30 尾盘主力选股 · 15:10 盘后估值与复盘",
                "Schedule: 09:35 Open Match · 10:00 AM Risk Check · 14:30 Screening · 15:10 Close Valuation & Review"
            ),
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
    listState: LazyListState = rememberLazyListState(),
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
                title = tr("当前模拟账户空仓", "No Open Positions"),
                subtitle = portfolioHealth?.summary?.takeIf { it.isNotBlank() }
                    ?: tr(
                        "空仓与观望完全合法。当 AI 生成有效买入信号并撮合成交后，将在此展示实时盈亏与 T+1 可卖数量。",
                        "Staying in cash is valid. Once AI triggers and fills a buy order, live P&L and T+1 sellable shares appear here."
                    )
            )
        }
        return
    }

    val healthBySymbol = remember(portfolioHealth) {
        portfolioHealth?.positionHealths?.associateBy { it.symbol }.orEmpty()
    }

    LazyColumn(
        state = listState,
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
                    val annFg = if (isFatal) colors.statusError else WarningAmber
                    val annBg = if (isFatal) colors.stockUpPillBg else Color(0x24F5A623)
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(3.dp))
                            .background(annBg)
                            .padding(horizontal = 5.dp, vertical = 1.5.dp)
                    ) {
                        Text(
                            text = health.announcementRiskTag?.takeIf { it.isNotBlank() }
                                ?: if (isFatal) tr("硬雷", "Alert") else tr("公告", "Filing"),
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
            SimMetricCell(tr("持仓 / 可卖", "Shares / Avail"), "${pos.quantity} / ${pos.availableQuantity}", Modifier.weight(1f))
            SimMetricCell(tr("成本 / 现价", "Cost / Last"), "${fmt2(pos.averageCost)} / ${fmt2(pos.marketPrice)}", Modifier.weight(1.1f))
            SimMetricCell(tr("市值 / 占比", "Value / Weight"), "¥${fmtMoney(pos.marketValue)} (${fmt1(pos.weightRatio * 100)}%)", Modifier.weight(1.2f))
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
                        text = "${health.status.localizedLabel()} ${health.healthScore}",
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
                        text = tr("持 ${health.holdingTradingDays}日", "${health.holdingTradingDays}d"),
                        style = CodeTextStyle.copy(fontSize = 10.sp),
                        color = colors.textMuted
                    )
                }
            }
            if (health.advice.isNotBlank() && health.status != HealthStatusLevel.HEALTHY) {
                Text(
                    text = health.advice,
                    style = NumericStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
                    color = if (health.status == HealthStatusLevel.WARNING) colors.statusError else WarningAmber
                )
            }
        }

        if (!pos.latestAiAction.isNullOrBlank()) {
            Text(
                text = tr(
                    "AI 信号 ${pos.latestAiAction}（${pos.latestAiDecisionDate.orEmpty()}）· 估值日 ${pos.lastPriceDate}",
                    "AI Signal ${pos.latestAiAction} (${pos.latestAiDecisionDate.orEmpty()}) · As of ${pos.lastPriceDate}"
                ),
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
                        text = tr("市场环境", "Market Regime"),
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
                            text = marketRegime.regime.localizedLabel(),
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
                    text = tr(
                        "趋势 ${marketRegime.trendScore} · 上限 ${marketRegime.suggestedMaxPositionPct}%",
                        "Trend ${marketRegime.trendScore} · Cap ${marketRegime.suggestedMaxPositionPct}%"
                    ),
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
                                    true -> tr("站MA20", ">MA20")
                                    false -> tr("破MA20", "<MA20")
                                    null -> ""
                                }
                                if (maLabel.isNotBlank()) {
                                    Text(
                                        text = maLabel,
                                        style = CodeTextStyle.copy(fontSize = 9.sp),
                                        color = if (idx.aboveMa20 == true) colors.quoteGainColor else colors.quoteLossColor
                                    )
                                }
                            }
                            Text(
                                text = tr("20日 ${formatSignedPct(ret)}", "20D ${formatSignedPct(ret)}"),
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
                        text = tr("持仓健康度", "Portfolio Health"),
                        style = StockNameStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                        color = colors.textPrimary
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(hBg)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        val statusText = portfolioHealth.status.localizedLabel()
                        Text(
                            text = tr("${portfolioHealth.overallScore}分 · $statusText", "${portfolioHealth.overallScore} · $statusText"),
                            style = BadgeTextStyle.copy(fontSize = 10.sp),
                            color = hFg
                        )
                    }
                }
                Text(
                    text = tr(
                        "仓位 ${fmt1(portfolioHealth.positionRatioPct)}% / 建议≤${portfolioHealth.suggestedMaxPositionPct}%",
                        "Pos ${fmt1(portfolioHealth.positionRatioPct)}% / Cap ${portfolioHealth.suggestedMaxPositionPct}%"
                    ),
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
                    text = tr("组合健康体检", "Portfolio Health Check"),
                    style = StockNameStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(hBg)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    val statusText = health.status.localizedLabel()
                    Text(
                        text = tr("${health.overallScore}分 · $statusText", "${health.overallScore} · $statusText"),
                        style = BadgeTextStyle.copy(fontSize = 10.sp),
                        color = hFg
                    )
                }
            }
            Text(
                text = tr("预警 ${health.warningPositionCount} 只", "${health.warningPositionCount} warnings"),
                style = CodeTextStyle.copy(fontSize = 11.sp),
                color = if (health.warningPositionCount > 0) colors.statusError else colors.textMuted
            )
        }
        Row(modifier = Modifier.fillMaxWidth()) {
            SimMetricCell(tr("总仓位 / 上限", "Pos / Cap"), "${fmt1(health.positionRatioPct)}% / ${health.suggestedMaxPositionPct}%", Modifier.weight(1.2f))
            SimMetricCell(tr("最大单票", "Max Single"), "${fmt1(health.maxSingleWeightPct)}%", Modifier.weight(0.9f))
            SimMetricCell(tr("前3集中度", "Top 3"), "${fmt1(health.top3WeightPct)}%", Modifier.weight(0.9f))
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
                text = alert.severity.localizedLabel(),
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
        MarketRegimeLevel.BULL_OFFENSIVE -> colors.quoteGainColor to colors.quoteGainPillBg
        MarketRegimeLevel.RANGE_ROTATION -> BrandPrimary to Color(0x243B82F6)
        MarketRegimeLevel.WEAK_DEFENSIVE -> WarningAmber to Color(0x22F5A623)
        MarketRegimeLevel.EXTREME_RISK_OFF -> colors.quoteLossColor to colors.quoteLossPillBg
        MarketRegimeLevel.UNKNOWN -> colors.textSecondary to colors.stockFlatPillBg
    }
}

@Composable
private fun healthColors(level: HealthStatusLevel): Pair<Color, Color> {
    val colors = FintechTheme.colors
    return when (level) {
        HealthStatusLevel.HEALTHY -> colors.statusOk to colors.stockDownPillBg
        HealthStatusLevel.ATTENTION -> WarningAmber to Color(0x22F5A623)
        HealthStatusLevel.WARNING -> colors.statusError to colors.stockUpPillBg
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
    ordersListState: LazyListState = rememberLazyListState(),
    fillsListState: LazyListState = rememberLazyListState(),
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
                        text = "${m.localizedLabel()} ($count)",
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
                        TradeSideFilter.BUY -> colors.quoteGainColor
                        TradeSideFilter.SELL -> colors.quoteLossColor
                        TradeSideFilter.ALL -> colors.textPrimary
                    }
                    CompactFilterChip(
                        label = sf.localizedLabel(),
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
                        OrderStatusFilter.FILLED -> colors.statusOk
                        OrderStatusFilter.EXCEPTION -> WarningAmber
                        OrderStatusFilter.ALL -> colors.textPrimary
                    }
                    CompactFilterChip(
                        label = stf.localizedLabel(),
                        selected = active,
                        activeColor = accent,
                        onClick = { onSelectOrderStatus(stf) }
                    )
                }
            } else {
                TradeSideFilter.entries.forEach { sf ->
                    val active = fillSideFilter == sf
                    val accent = when (sf) {
                        TradeSideFilter.BUY -> colors.quoteGainColor
                        TradeSideFilter.SELL -> colors.quoteLossColor
                        TradeSideFilter.ALL -> colors.textPrimary
                    }
                    CompactFilterChip(
                        label = sf.localizedLabel(),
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
                        FillPnlFilter.PROFIT -> colors.quoteGainColor
                        FillPnlFilter.LOSS -> colors.quoteLossColor
                        FillPnlFilter.ALL -> colors.textPrimary
                    }
                    val baseLabel = pf.localizedLabel()
                    val label = when (pf) {
                        FillPnlFilter.PROFIT -> "$baseLabel $winFillCount"
                        FillPnlFilter.LOSS -> "$baseLabel $lossFillCount"
                        FillPnlFilter.ALL -> baseLabel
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
                        text = tr(
                            "筛选结果 ${filteredOrders.size} / ${orders.size} 条委托",
                            "Showing ${filteredOrders.size} / ${orders.size} orders"
                        ),
                        style = CodeTextStyle.copy(fontSize = 11.sp),
                        color = colors.textSecondary
                    )
                    Text(
                        text = tr("重置筛选", "Reset"),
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
                    title = tr("暂无模拟委托记录", "No Paper Orders Yet"),
                    subtitle = tr(
                        "在自动模拟模式下，每笔 AI 买卖委托及其风控校验与撮合轨迹都会完整留痕。",
                        "Every AI buy/sell order, risk check, and matching trace will be recorded here."
                    )
                )
            } else if (filteredOrders.isEmpty()) {
                EmptyStatePane(
                    title = tr("当前筛选条件下无委托记录", "No Matching Orders"),
                    subtitle = tr(
                        "可切换上方方向或状态条件，或点击「重置筛选」查看全部委托。",
                        "Adjust side or status filters above, or tap Reset to view all orders."
                    )
                )
            } else {
                LazyColumn(
                    state = ordersListState,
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
                            text = tr("筛选 ${filteredFills.size} / ${fills.size} 笔", "${filteredFills.size} / ${fills.size} fills"),
                            style = CodeTextStyle.copy(fontSize = 11.sp),
                            color = colors.textSecondary
                        )
                        if (hasSellInFiltered) {
                            Text(
                                text = tr("净盈亏 ${formatSignedMoney(realizedSum)}", "Net P&L ${formatSignedMoney(realizedSum)}"),
                                style = NumericStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                                color = pnlColor(realizedSum)
                            )
                        }
                    }
                    Text(
                        text = tr("重置筛选", "Reset"),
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
                    title = tr("暂无模拟成交记录", "No Paper Fills Yet"),
                    subtitle = tr(
                        "挂单满足撮合条件并成交后，将按真实行情 + 滑点/费用生成完整成交凭证。",
                        "Filled orders will appear here with market execution prices, slippage, and fees."
                    )
                )
            } else if (filteredFills.isEmpty()) {
                EmptyStatePane(
                    title = tr("当前筛选条件下无成交记录", "No Matching Fills"),
                    subtitle = tr(
                        "盈亏筛选针对已平仓卖出成交；可切换方向/盈亏标签或点击「重置筛选」。",
                        "P&L filter applies to closed sell fills. Switch chips above or tap Reset."
                    )
                )
            } else {
                LazyColumn(
                    state = fillsListState,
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
    val sideColor = if (order.side == OrderSide.BUY) colors.quoteGainColor else colors.quoteLossColor
    val sideBg = if (order.side == OrderSide.BUY) colors.quoteGainPillBg else colors.quoteLossPillBg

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
                        text = order.side.localizedLabel(),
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
                    text = order.status.localizedLabel(),
                    color = fg,
                    style = BadgeTextStyle.copy(fontSize = 10.sp)
                )
            }
        }

        val qtyText = if (order.status == PaperOrderStatus.PARTIALLY_FILLED) {
            tr("已成 ${order.filledQuantity}/${order.requestedQuantity}股", "Filled ${order.filledQuantity}/${order.requestedQuantity} sh")
        } else {
            tr("${order.requestedQuantity}股", "${order.requestedQuantity} sh")
        }
        val limitText = order.limitPrice?.let { tr(" · 限价 ${fmt2(it)}", " · Limit ${fmt2(it)}") } ?: ""
        val execText = order.executedPrice?.let { tr(" · 成交 ${fmt2(it)}", " · Fill ${fmt2(it)}") }
            ?: tr(" · 预计 ${fmt2(order.expectedPrice)}", " · Est ${fmt2(order.expectedPrice)}")
        Text(
            text = "$qtyText$limitText" + tr(" · 参考 ${fmt2(order.referencePrice)}", " · Ref ${fmt2(order.referencePrice)}") + execText,
            style = CodeTextStyle.copy(fontSize = 12.sp),
            color = colors.textPrimary
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val typeLabel = when (order.orderType) {
                "LIVE_INTRADAY" -> tr("盘中实时", "Intraday")
                "LIMIT" -> tr("严格限价", "Limit")
                else -> tr("次日开盘", "Next Open")
            }
            Text(
                text = tr(
                    "$typeLabel · 生效 ${order.effectiveTradeDate} · 至 ${order.expireDate}",
                    "$typeLabel · Eff ${order.effectiveTradeDate} · Exp ${order.expireDate}"
                ),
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
                        text = if (order.status == PaperOrderStatus.PARTIALLY_FILLED) {
                            tr("撤余单", "Cancel Rem.")
                        } else {
                            tr("撤单", "Cancel")
                        },
                        color = colors.statusError,
                        style = BadgeTextStyle.copy(fontSize = 11.sp)
                    )
                }
            }
        }

        if (!order.rejectReason.isNullOrBlank()) {
            Text(
                text = tr("说明：${order.rejectReason}", "Note: ${order.rejectReason}"),
                style = NumericStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
                color = WarningAmber
            )
        }
    }
}

@Composable
private fun FillFlatRow(fill: PaperFill) {
    val colors = FintechTheme.colors
    val sideColor = if (fill.side == OrderSide.BUY) colors.quoteGainColor else colors.quoteLossColor
    val sideBg = if (fill.side == OrderSide.BUY) colors.quoteGainPillBg else colors.quoteLossPillBg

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
                    Text(fill.side.localizedLabel(), color = sideColor, style = BadgeTextStyle.copy(fontSize = 10.sp))
                }
                Text(fill.stockName, style = StockNameStyle, color = colors.textPrimary)
                Text(fill.symbol, style = CodeTextStyle, color = colors.textMuted)
            }
            Text(fill.tradeDate, style = CodeTextStyle.copy(fontSize = 11.sp), color = colors.textMuted)
        }
        Text(
            text = tr(
                "成交 ¥${fmt2(fill.fillPrice)} × ${fill.filledQuantity} 股 = ¥${fmtMoney(fill.grossAmount)}",
                "Fill ¥${fmt2(fill.fillPrice)} × ${fill.filledQuantity} sh = ¥${fmtMoney(fill.grossAmount)}"
            ),
            style = CodeTextStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
            color = colors.textPrimary
        )
        Text(
            text = tr(
                "费用 ¥${fmt2(fill.totalFees)}（佣 ¥${fmt2(fill.commission)} · 税 ¥${fmt2(fill.stampDuty)} · 过 ¥${fmt2(fill.transferFee)}）· 净变动 ${formatSignedMoney(fill.netCashChange)}",
                "Fees ¥${fmt2(fill.totalFees)} (Comm ¥${fmt2(fill.commission)} · Tax ¥${fmt2(fill.stampDuty)} · Xfer ¥${fmt2(fill.transferFee)}) · Net ${formatSignedMoney(fill.netCashChange)}"
            ),
            style = CodeTextStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
            color = colors.textSecondary
        )
        if (fill.side == OrderSide.SELL) {
            val holdText = fill.holdingTradingDays?.let { tr(" · 持有 $it 交易日", " · Held ${it}d") } ?: ""
            Text(
                text = tr(
                    "本笔已实现盈亏 ${formatSignedMoney(fill.realizedPnlDelta)}$holdText",
                    "Realized P&L ${formatSignedMoney(fill.realizedPnlDelta)}$holdText"
                ),
                style = NumericStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                color = pnlColor(fill.realizedPnlDelta)
            )
        }
        Text(
            text = tr("溯源 ${fill.decisionId} · ${fill.executionRuleVersion}", "Ref ${fill.decisionId} · ${fill.executionRuleVersion}"),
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
    listState: LazyListState = rememberLazyListState(),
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
        state = listState,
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
                    text = tr("账户表现与沪深 300 基准对比", "Performance vs. CSI 300 Benchmark"),
                    style = StockNameStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary
                )
                Row(modifier = Modifier.fillMaxWidth()) {
                    SimMetricCell(tr("累计收益", "Cum. Return"), formatSignedPct(review.cumulativeReturnPct), Modifier.weight(1f), pnlColor(review.cumulativeReturnPct))
                    SimMetricCell(
                        tr("沪深300同期", "CSI 300"),
                        review.benchmarkReturnPct?.let { formatSignedPct(it) } ?: tr("暂缺", "N/A"),
                        Modifier.weight(1f),
                        review.benchmarkReturnPct?.let { pnlColor(it) } ?: colors.textMuted
                    )
                    SimMetricCell(
                        tr("超额收益", "Excess"),
                        review.excessReturnPct?.let { formatSignedPct(it) } ?: "—",
                        Modifier.weight(1f),
                        review.excessReturnPct?.let { pnlColor(it) } ?: colors.textMuted
                    )
                }
                Row(modifier = Modifier.fillMaxWidth()) {
                    SimMetricCell(tr("账户最大回撤", "Max DD"), "${fmt2(review.maxDrawdownPct)}%", Modifier.weight(1f), colors.quoteLossColor)
                    SimMetricCell(tr("基准最大回撤", "Bench DD"), review.benchmarkMaxDrawdownPct?.let { "${fmt2(it)}%" } ?: "—", Modifier.weight(1f))
                    SimMetricCell(tr("手续费合计", "Total Fees"), "¥${fmt2(review.totalFeesCny)}", Modifier.weight(1f))
                }
                Row(modifier = Modifier.fillMaxWidth()) {
                    SimMetricCell(tr("1周收益", "1W Return"), review.return1wPct?.let { formatSignedPct(it) } ?: "—", Modifier.weight(1f))
                    SimMetricCell(tr("1月收益", "1M Return"), review.return1mPct?.let { formatSignedPct(it) } ?: "—", Modifier.weight(1f))
                    SimMetricCell(tr("3月收益", "3M Return"), review.return3mPct?.let { formatSignedPct(it) } ?: "—", Modifier.weight(1f))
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
                    text = tr("已完成交易质量统计", "Closed Trade Quality"),
                    style = StockNameStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary
                )
                val winRatePart = review.winRatePct?.let {
                    tr(" · 胜率 ${fmt1(it)}%", " · Win Rate ${fmt1(it)}%")
                } ?: tr(" · 暂无已平仓样本", " · No closed trades yet")
                Text(
                    text = tr(
                        "盈利 ${review.winningTradeCount} / 亏损 ${review.losingTradeCount} / 共 ${review.completedTradeCount} 笔$winRatePart",
                        "Win ${review.winningTradeCount} / Loss ${review.losingTradeCount} / Total ${review.completedTradeCount}$winRatePart"
                    ),
                    style = CodeTextStyle.copy(fontSize = 12.sp),
                    color = colors.textSecondary
                )
                Row(modifier = Modifier.fillMaxWidth()) {
                    SimMetricCell(tr("平均盈利", "Avg Win"), review.avgWinCny?.let { formatSignedMoney(it) } ?: "—", Modifier.weight(1f), colors.quoteGainColor)
                    SimMetricCell(tr("平均亏损", "Avg Loss"), review.avgLossCny?.let { formatSignedMoney(it) } ?: "—", Modifier.weight(1f), colors.quoteLossColor)
                    SimMetricCell(tr("盈亏比", "P/L Ratio"), review.profitLossRatio?.let { fmt2(it) } ?: "—", Modifier.weight(1f))
                }
                Row(modifier = Modifier.fillMaxWidth()) {
                    SimMetricCell(
                        tr("平均持有日", "Avg Hold"),
                        review.avgHoldingTradingDays?.let { tr("${fmt1(it)} 日", "${fmt1(it)}d") } ?: "—",
                        Modifier.weight(1f)
                    )
                    SimMetricCell(tr("换手率", "Turnover"), review.turnoverRatePct?.let { "${fmt1(it)}%" } ?: "—", Modifier.weight(1f))
                    SimMetricCell(tr("累计成交", "Total Fills"), tr("${review.totalFillCount} 笔", "${review.totalFillCount}"), Modifier.weight(1f))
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
                text = tr("AI 决策后续表现追踪（1 / 5 / 10 / 20 交易日）", "AI Decision Post-Tracking (1 / 5 / 10 / 20D)"),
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
                        text = tr(
                            "暂无历史决策追踪记录。生成有效 AI 决策并刷新收盘估值后，系统将在后续 1/5/10/20 个交易日自动统计收益、MFE 与 MAE。",
                            "No decision tracking records yet. After valid AI decisions and close valuations, returns, MFE, and MAE will be tracked over 1/5/10/20 trading days."
                        ),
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
                    text = tr("AI 自动自我复盘日记", "AI Self-Review Journal"),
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
                    text = if (isActionRunning) tr("复盘中...", "Reviewing...") else tr("立即复盘", "Review Now"),
                    style = BadgeTextStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                    color = if (isActionRunning) colors.textMuted else AiAccent
                )
            }
        }

        if (reviews.isEmpty()) {
            Text(
                text = tr(
                    "无需手动操作：每日 15:10 盘后估值结算后或产生真实持仓/成交后，AI 将自动对照真实账本复盘盈亏得失，并把沉淀的纪律自动注入下一轮决策记忆。",
                    "No manual action required: after 15:10 daily close settlement or executed trades, AI reviews its ledger and carries refined rules into the next session's memory."
                ),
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
    var expanded by rememberSaveable(item.id) { mutableStateOf(expandedByDefault) }
    val scoreColor = when {
        item.selfScore >= 75 -> colors.statusOk
        item.selfScore >= 55 -> WarningAmber
        else -> colors.statusError
    }
    val scoreBg = when {
        item.selfScore >= 75 -> colors.stockDownPillBg
        item.selfScore >= 55 -> Color(0x22F5A623)
        else -> colors.stockUpPillBg
    }
    val triggerLabel = when (item.triggerSource) {
        "POST_CLOSE_AUTO" -> tr("盘后终局复盘", "Post-Close Auto")
        "USER_MANUAL" -> tr("手动即时复盘", "Manual Review")
        else -> tr("周期自动复盘", "Scheduled Auto")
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
                    text = if (expanded) tr("收起", "Collapse") else tr("展开详情", "Details"),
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
                    text = tr("自评 ${item.selfScore} 分", "Score ${item.selfScore}"),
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
                        text = tr("逐笔操作解剖", "Trade-by-Trade Breakdown"),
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
                        text = tr("暴露问题与盲区", "Mistakes & Blind Spots"),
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
                        text = tr("做对的纪律", "What Worked Well"),
                        style = BadgeTextStyle.copy(fontSize = 11.sp),
                        color = colors.statusOk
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
                        text = tr("旧策略假设验真", "Hypothesis Verification"),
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
                    text = tr("下一轮自定纪律（已自动注入决策记忆）", "Next-Session Rules (Injected into Memory)"),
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
            text = tr(
                "${item.modelId} · 收益 ${formatSignedPct(item.cumulativeReturnPct)} · ${item.createdAt.take(19)}",
                "${item.modelId} · Return ${formatSignedPct(item.cumulativeReturnPct)} · ${item.createdAt.take(19)}"
            ),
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
        "WIN" -> Triple(tr("盈利", "Win"), colors.quoteGainColor, colors.quoteGainPillBg)
        "LOSS" -> Triple(tr("亏损", "Loss"), colors.quoteLossColor, colors.quoteLossPillBg)
        "MISSED_ORDER" -> Triple(tr("踏空", "Missed"), WarningAmber, Color(0x22F5A623))
        "REJECTED" -> Triple(tr("拒单", "Rejected"), colors.statusError, colors.stockUpPillBg)
        else -> Triple(tr("持仓", "Holding"), BrandPrimary, Color(0x243B82F6))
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
                text = tr("改进：${note.improvement}", "Action: ${note.improvement}"),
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
        "SUPPORTED" -> Triple(tr("已证实", "Supported"), colors.statusOk, colors.stockDownPillBg)
        "REFUTED" -> Triple(tr("已证伪", "Refuted"), colors.statusError, colors.stockUpPillBg)
        else -> Triple(tr("待观察", "Pending"), colors.textSecondary, colors.stockFlatPillBg)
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
                text = tr("多模型 · 多策略竞技榜 (Arena)", "Multi-Model & Strategy Arena"),
                style = StockNameStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary
            )
            Text(
                text = tr("+ 添加对照", "+ Add"),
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
                        text = item.promptProfileId.localizedLabel(),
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
                    text = tr(
                        "资产 ¥${fmtMoney(item.totalAsset)} · 仓位 ${fmt1(item.positionRatioPct)}% · 回撤 ${fmt2(item.maxDrawdownPct)}%",
                        "Equity ¥${fmtMoney(item.totalAsset)} · Pos ${fmt1(item.positionRatioPct)}% · DD ${fmt2(item.maxDrawdownPct)}%"
                    ),
                    style = CodeTextStyle.copy(fontSize = 11.sp),
                    color = colors.textSecondary
                )
                val winPart = item.winRatePct?.let { tr(" (胜率 ${fmt1(it)}%)", " (Win ${fmt1(it)}%)") } ?: ""
                val excessPart = item.excessReturnPct?.let { tr(" · 超额 ${formatSignedPct(it)}", " · Alpha ${formatSignedPct(it)}") } ?: ""
                Text(
                    text = tr(
                        "持仓 ${item.openPositionCount} · 挂单 ${item.pendingOrderCount} · 平仓 ${item.completedTradeCount}$winPart$excessPart · 假设 ${item.hypothesisCount}",
                        "Pos ${item.openPositionCount} · Open ${item.pendingOrderCount} · Closed ${item.completedTradeCount}$winPart$excessPart · Hyp ${item.hypothesisCount}"
                    ),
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
            text = tr("按模型 / Prompt 版本隔离统计", "Performance by Model / Prompt Version"),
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
                val avg5d = g.avg5dReturnPct?.let { formatSignedPct(it) } ?: tr("待满5日", "Pending")
                val avg20d = g.avg20dReturnPct?.let { formatSignedPct(it) } ?: tr("待满20日", "Pending")
                Text(
                    text = tr(
                        "决策 ${g.decisionCount} · 5日均 $avg5d(n=${g.evaluated5dCount}) · 20日均 $avg20d(n=${g.evaluated20dCount}) · 已平仓 ${g.completedSellTrades}(胜 ${g.winTrades}) · 已实现 ${formatSignedMoney(g.realizedPnlCny)}",
                        "Calls ${g.decisionCount} · 5D Avg $avg5d(n=${g.evaluated5dCount}) · 20D Avg $avg20d(n=${g.evaluated20dCount}) · Closed ${g.completedSellTrades}(W ${g.winTrades}) · Realized ${formatSignedMoney(g.realizedPnlCny)}"
                    ),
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
                    Text(
                        tr("${ev.horizonTradingDays}日", "${ev.horizonTradingDays}D"),
                        style = CodeTextStyle.copy(fontSize = 10.sp),
                        color = colors.textMuted
                    )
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
                            text = ev.evaluationStatus.localizedLabel(),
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
                text = tr("未连接到本机模拟交易服务", "Paper Trading Server Disconnected"),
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
                    text = tr("重试连接", "Retry Connection"),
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
        PaperOrderStatus.FILLED -> colors.stockDownPillBg to colors.statusOk
        PaperOrderStatus.PENDING, PaperOrderStatus.CREATED, PaperOrderStatus.PARTIALLY_FILLED -> AiAccentContainer to AiAccent
        PaperOrderStatus.REJECTED_RISK, PaperOrderStatus.REJECTED_DATA, PaperOrderStatus.REJECTED_EXECUTION -> colors.stockUpPillBg to colors.statusError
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
