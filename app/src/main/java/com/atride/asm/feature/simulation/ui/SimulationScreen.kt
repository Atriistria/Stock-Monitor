package com.atride.asm.feature.simulation.ui

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atride.asm.core.model.ArenaPortfolioComparisonItem
import com.atride.asm.core.model.AutonomousCycleItem
import com.atride.asm.core.model.AutonomousCycleStatus
import com.atride.asm.core.model.DecisionEvaluationItem
import com.atride.asm.core.model.DecisionEvaluationStatus
import com.atride.asm.core.model.DefensiveStance
import com.atride.asm.core.model.DiscoveredCandidateItem
import com.atride.asm.core.model.OrderSide
import com.atride.asm.core.model.PaperFill
import com.atride.asm.core.model.PaperOrder
import com.atride.asm.core.model.PaperOrderStatus
import com.atride.asm.core.model.PaperPortfolio
import com.atride.asm.core.model.PaperPosition
import com.atride.asm.core.model.PortfolioDashboard
import com.atride.asm.core.model.PortfolioMode
import com.atride.asm.core.model.PortfolioPerformanceReview
import com.atride.asm.core.model.SchedulerStatusInfo
import com.atride.asm.core.model.StrategyHypothesisItem
import com.atride.asm.core.model.VersionPerformanceGroup
import com.atride.asm.feature.simulation.SimulationViewModel
import com.atride.asm.feature.simulation.model.OrdersSectionMode
import com.atride.asm.feature.simulation.model.SimulationSubTab
import com.atride.asm.feature.simulation.model.SimulationUiEffect
import com.atride.asm.feature.simulation.model.SimulationUiIntent
import com.atride.asm.ui.chart.EquityCurveCard
import com.atride.asm.ui.component.DataStatusPill
import com.atride.asm.ui.theme.AiAccent
import com.atride.asm.ui.theme.AiAccentContainer
import com.atride.asm.ui.theme.AppIcons
import com.atride.asm.ui.theme.BrandPrimary
import com.atride.asm.ui.theme.StockFlatGray
import com.atride.asm.ui.theme.StockGreenContainer
import com.atride.asm.ui.theme.StockGreenDown
import com.atride.asm.ui.theme.StockRedContainer
import com.atride.asm.ui.theme.StockRedUp
import com.atride.asm.ui.theme.SuccessGreen
import com.atride.asm.ui.theme.WarningAmber
import com.atride.asm.ui.theme.WarningContainer
import org.koin.androidx.compose.koinViewModel
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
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

    val dashboard = state.dashboard

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "模拟投资组合",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Surface(
                                color = WarningContainer,
                                shape = RoundedCornerShape(4.dp)
                            ) {
                                Text(
                                    text = "虚拟资金 · 非真实成交",
                                    color = Color(0xFF8D4E00),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        if (dashboard != null) {
                            Text(
                                text = "${dashboard.portfolio.name} · ${dashboard.portfolio.promptProfileId.uiLabel} · ${dashboard.portfolio.mode.uiLabel}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                actions = {
                    IconButton(
                        enabled = !state.isLoading && !state.isActionRunning,
                        onClick = { viewModel.sendIntent(SimulationUiIntent.Refresh) }
                    ) {
                        Icon(AppIcons.Refresh, contentDescription = "刷新模拟账户")
                    }
                    if (dashboard != null) {
                        IconButton(
                            onClick = { viewModel.sendIntent(SimulationUiIntent.OpenSettingsDialog) }
                        ) {
                            Icon(AppIcons.Settings, contentDescription = "模拟账户设置")
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (state.isActionRunning) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                state.actionStatusText?.let { text ->
                    Text(
                        text = text,
                        style = MaterialTheme.typography.labelSmall,
                        color = AiAccent,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                }
            }

            when {
                state.isLoading && dashboard == null -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }

                dashboard == null -> {
                    DisconnectedCard(
                        message = state.errorMessage ?: "无法连接模拟交易后端服务",
                        onRetry = { viewModel.sendIntent(SimulationUiIntent.Refresh) }
                    )
                }

                else -> {
                    PortfolioSwitcherBar(
                        portfolios = dashboard.allActivePortfolios.ifEmpty { listOf(dashboard.portfolio) },
                        selectedId = dashboard.portfolio.id,
                        onSelect = { viewModel.sendIntent(SimulationUiIntent.SelectPortfolio(it)) },
                        onCreateNew = { viewModel.sendIntent(SimulationUiIntent.OpenCreatePortfolioDialog) }
                    )

                    SecondaryTabRow(
                        selectedTabIndex = state.selectedSubTab.ordinal
                    ) {
                        SimulationSubTab.entries.forEach { tab ->
                            val badge = when (tab) {
                                SimulationSubTab.POSITIONS -> if (dashboard.positions.isNotEmpty()) " (${dashboard.positions.size})" else ""
                                SimulationSubTab.ORDERS_FILLS -> {
                                    val pending = dashboard.orders.count {
                                        it.status == PaperOrderStatus.PENDING || it.status == PaperOrderStatus.PARTIALLY_FILLED
                                    }
                                    if (pending > 0) " ($pending)" else ""
                                }
                                else -> ""
                            }
                            Tab(
                                selected = state.selectedSubTab == tab,
                                onClick = { viewModel.sendIntent(SimulationUiIntent.SelectSubTab(tab)) },
                                text = {
                                    Text(
                                        text = tab.title + badge,
                                        maxLines = 1,
                                        fontWeight = if (state.selectedSubTab == tab) FontWeight.Bold else FontWeight.Normal
                                    )
                                }
                            )
                        }
                    }

                    when (state.selectedSubTab) {
                        SimulationSubTab.OVERVIEW -> OverviewTabContent(
                            dashboard = dashboard,
                            activeCycle = state.activeAutonomousCycle,
                            selectedRange = state.selectedRange,
                            isActionRunning = state.isActionRunning,
                            onRangeSelected = { viewModel.sendIntent(SimulationUiIntent.SelectEquityRange(it)) },
                            onSwitchMode = { viewModel.sendIntent(SimulationUiIntent.SwitchPortfolioMode(it)) },
                            onSettleOrders = { viewModel.sendIntent(SimulationUiIntent.SettlePendingOrders) },
                            onRefreshValuation = { viewModel.sendIntent(SimulationUiIntent.RefreshValuationAndEval) },
                            onRunAutonomousDiscovery = { viewModel.sendIntent(SimulationUiIntent.RunAutonomousDiscovery(4)) },
                            onRunArenaAll = { viewModel.sendIntent(SimulationUiIntent.RunArenaAllPortfolios(4)) },
                            onRunBatch = { viewModel.sendIntent(SimulationUiIntent.RunWatchlistBatch) },
                            onStockClick = { viewModel.sendIntent(SimulationUiIntent.OpenStockDetail(it)) }
                        )

                        SimulationSubTab.POSITIONS -> PositionsTabContent(
                            positions = dashboard.positions,
                            onStockClick = { viewModel.sendIntent(SimulationUiIntent.OpenStockDetail(it)) }
                        )

                        SimulationSubTab.ORDERS_FILLS -> OrdersAndFillsTabContent(
                            orders = dashboard.orders,
                            fills = dashboard.fills,
                            sectionMode = state.ordersSectionMode,
                            onSelectSection = { viewModel.sendIntent(SimulationUiIntent.SelectOrdersSection(it)) },
                            onOrderClick = { viewModel.sendIntent(SimulationUiIntent.OpenOrderDetail(it)) },
                            onCancelOrder = { viewModel.sendIntent(SimulationUiIntent.CancelPendingOrder(it)) }
                        )

                        SimulationSubTab.REVIEW -> ReviewTabContent(
                            review = dashboard.review,
                            arenaComparison = dashboard.arenaComparison,
                            selectedPortfolioId = dashboard.portfolio.id,
                            evaluations = dashboard.recentEvaluations,
                            onSelectPortfolio = { viewModel.sendIntent(SimulationUiIntent.SelectPortfolio(it)) },
                            onCreateNewPortfolio = { viewModel.sendIntent(SimulationUiIntent.OpenCreatePortfolioDialog) },
                            onStockClick = { viewModel.sendIntent(SimulationUiIntent.OpenStockDetail(it)) }
                        )
                    }
                }
            }
        }
    }

    if (state.isCreatePortfolioDialogVisible) {
        CreatePortfolioDialog(
            onDismiss = { viewModel.sendIntent(SimulationUiIntent.CloseCreatePortfolioDialog) },
            onCreate = { name, cash, profile, directive ->
                viewModel.sendIntent(SimulationUiIntent.CreateExperimentPortfolio(name, cash, profile, directive))
            }
        )
    }

    if (state.isSettingsDialogVisible && dashboard != null) {
        PortfolioSettingsDialog(
            portfolio = dashboard.portfolio,
            onDismiss = { viewModel.sendIntent(SimulationUiIntent.CloseSettingsDialog) },
            onSave = { name, mode, profile, directive, risk, fee ->
                viewModel.sendIntent(SimulationUiIntent.SavePortfolioSettings(name, mode, profile, directive, risk, fee))
            },
            onOpenReset = {
                viewModel.sendIntent(SimulationUiIntent.CloseSettingsDialog)
                viewModel.sendIntent(SimulationUiIntent.OpenResetDialog)
            }
        )
    }

    if (state.isResetDialogVisible && dashboard != null) {
        ResetPortfolioDialog(
            currentPortfolio = dashboard.portfolio,
            onDismiss = { viewModel.sendIntent(SimulationUiIntent.CloseResetDialog) },
            onConfirmReset = { cash, name ->
                viewModel.sendIntent(SimulationUiIntent.ConfirmResetPortfolio(cash, name))
            }
        )
    }

    state.selectedOrderDetail?.let { detail ->
        OrderDetailDialog(
            detail = detail,
            onDismiss = { viewModel.sendIntent(SimulationUiIntent.CloseOrderDetail) },
            onCancelOrder = { viewModel.sendIntent(SimulationUiIntent.CancelPendingOrder(it)) }
        )
    }
}

// =====================================================================
// 多策略对照实验账户切换条（Arena Portfolio Switcher）
// =====================================================================

@Composable
private fun PortfolioSwitcherBar(
    portfolios: List<PaperPortfolio>,
    selectedId: String,
    onSelect: (String) -> Unit,
    onCreateNew: () -> Unit
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        items(portfolios, key = { it.id }) { pf ->
            val selected = pf.id == selectedId
            val retPct = if (pf.initialCash > 0.0) (pf.totalAsset - pf.initialCash) / pf.initialCash * 100.0 else 0.0
            FilterChip(
                selected = selected,
                onClick = { if (!selected) onSelect(pf.id) },
                label = {
                    Text(
                        text = "${pf.promptProfileId.uiLabel} ${formatSignedPct(retPct)}",
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                    )
                }
            )
        }
        item {
            FilterChip(
                selected = false,
                onClick = onCreateNew,
                label = { Text("+ 新建对照账户", fontSize = 11.sp, color = BrandPrimary) }
            )
        }
    }
}

// =====================================================================
// Sub-Tab 1: 总览（账户资产 + 模式切换 + 快捷操作 + 自主日志 + 策略假设 + 资产曲线）
// =====================================================================

@Composable
private fun OverviewTabContent(
    dashboard: PortfolioDashboard,
    activeCycle: AutonomousCycleItem?,
    selectedRange: com.atride.asm.feature.simulation.model.EquityRange,
    isActionRunning: Boolean,
    onRangeSelected: (com.atride.asm.feature.simulation.model.EquityRange) -> Unit,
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
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            PortfolioHeroCard(portfolio = pf, review = review)
        }

        item {
            ModeAndActionsCard(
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
                onRunBatch = onRunBatch
            )
        }

        if (cycles.isNotEmpty()) {
            item {
                AutonomousDiscoveryLogCard(
                    cycles = cycles.take(5),
                    onStockClick = onStockClick
                )
            }
        }

        if (dashboard.strategyHypotheses.isNotEmpty()) {
            item {
                StrategyHypothesesCard(hypotheses = dashboard.strategyHypotheses.take(6))
            }
        }

        item {
            EquityCurveCard(
                snapshots = dashboard.snapshots,
                initialCash = pf.initialCash,
                selectedRange = selectedRange,
                onRangeSelected = onRangeSelected
            )
        }

        item {
            SchedulerAndRuleCard(
                portfolio = pf,
                scheduler = dashboard.scheduler
            )
        }
    }
}

@Composable
private fun PortfolioHeroCard(
    portfolio: PaperPortfolio,
    review: PortfolioPerformanceReview
) {
    val retColor = pnlColor(review.cumulativeReturnPct)
    val dailyColor = pnlColor(review.dailyPnlCny)

    Surface(
        shape = RoundedCornerShape(16.dp),
        tonalElevation = 2.dp,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Column {
                    Text(
                        text = "当前总资产 (CNY)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "¥${fmtMoney(portfolio.totalAsset)}",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "累计收益率",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = formatSignedPct(review.cumulativeReturnPct),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = retColor
                    )
                    Text(
                        text = "累计 ${formatSignedMoney(review.cumulativePnlCny)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = retColor
                    )
                }
            }

            HorizontalDivider()

            Row(modifier = Modifier.fillMaxWidth()) {
                MetricCell("初始本金", "¥${fmtMoney(portfolio.initialCash)}", Modifier.weight(1f))
                MetricCell("可用现金", "¥${fmtMoney(portfolio.cashBalance)}", Modifier.weight(1f))
                MetricCell("冻结资金", "¥${fmtMoney(portfolio.frozenCash)}", Modifier.weight(1f))
            }
            Row(modifier = Modifier.fillMaxWidth()) {
                MetricCell("持仓市值", "¥${fmtMoney(portfolio.positionMarketValue)}", Modifier.weight(1f))
                MetricCell("已实现盈亏", formatSignedMoney(portfolio.realizedPnl), Modifier.weight(1f), pnlColor(portfolio.realizedPnl))
                MetricCell("未实现盈亏", formatSignedMoney(portfolio.unrealizedPnl), Modifier.weight(1f), pnlColor(portfolio.unrealizedPnl))
            }
            Row(modifier = Modifier.fillMaxWidth()) {
                MetricCell("当日盈亏", formatSignedMoney(review.dailyPnlCny), Modifier.weight(1f), dailyColor)
                MetricCell("最大回撤", "${fmt2(review.maxDrawdownPct)}%", Modifier.weight(1f), StockGreenDown)
                MetricCell("累计手续费", "¥${fmt2(portfolio.totalFeesPaid)}", Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun ModeAndActionsCard(
    portfolio: PaperPortfolio,
    activePortfolioCount: Int,
    pendingOrdersCount: Int,
    isActionRunning: Boolean,
    onSwitchMode: (PortfolioMode) -> Unit,
    onSettleOrders: () -> Unit,
    onRefreshValuation: () -> Unit,
    onRunAutonomousDiscovery: () -> Unit,
    onRunArenaAll: () -> Unit,
    onRunBatch: () -> Unit
) {
    val mode = portfolio.mode
    Surface(
        shape = RoundedCornerShape(14.dp),
        tonalElevation = 1.dp,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "当前策略：${portfolio.promptProfileId.uiLabel}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = portfolio.promptProfileId.shortDesc,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PortfolioMode.entries.forEach { m ->
                        FilterChip(
                            selected = mode == m,
                            enabled = !isActionRunning,
                            onClick = { if (m != mode) onSwitchMode(m) },
                            label = { Text(m.uiLabel, fontSize = 11.sp) }
                        )
                    }
                }
            }

            Button(
                enabled = !isActionRunning,
                onClick = onRunAutonomousDiscovery,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("AI 自主研究选股 + 巡检持仓（${portfolio.promptProfileId.uiLabel}）", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }

            if (activePortfolioCount >= 2) {
                OutlinedButton(
                    enabled = !isActionRunning,
                    onClick = onRunArenaAll,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("全策略同场对照运行（$activePortfolioCount 个实验账户同步跑今日行情）", fontSize = 12.sp, color = AiAccent)
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    enabled = !isActionRunning,
                    onClick = onSettleOrders,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = if (pendingOrdersCount > 0) "撮合挂单 ($pendingOrdersCount)" else "检查挂单撮合",
                        fontSize = 12.sp,
                        maxLines = 1
                    )
                }
                OutlinedButton(
                    enabled = !isActionRunning,
                    onClick = onRefreshValuation,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("刷新估值/评估", fontSize = 12.sp, maxLines = 1)
                }
            }

            TextButton(
                enabled = !isActionRunning,
                onClick = onRunBatch,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                modifier = Modifier.align(Alignment.End)
            ) {
                Text("仅分析我的自选 A 股 →", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun StrategyHypothesesCard(
    hypotheses: List<StrategyHypothesisItem>
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        tonalElevation = 1.dp,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "AI 自主策略假设与自我迭代日志",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "AI 根据实时市场与历史盈亏反馈自主提出假设，并在下一轮自动读取复盘。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            hypotheses.forEachIndexed { idx, h ->
                if (idx > 0) HorizontalDivider()
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(h.tradeDate, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = AiAccent)
                        Text(h.promptVersion, style = MaterialTheme.typography.labelSmall, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (h.observation.isNotBlank()) {
                        Text("观察：${h.observation}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text("假设：${h.hypothesis}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                    if (h.expectedValidationSignal.isNotBlank()) {
                        Text("验证标准：${h.expectedValidationSignal}", style = MaterialTheme.typography.labelSmall, color = BrandPrimary)
                    }
                }
            }
        }
    }
}

@Composable
private fun AutonomousDiscoveryLogCard(
    cycles: List<AutonomousCycleItem>,
    onStockClick: (String) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        tonalElevation = 1.dp,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "AI 全市场自主选股与巡检日志",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )

            cycles.forEachIndexed { idx, cycle ->
                if (idx > 0) HorizontalDivider()
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = cycle.tradeDate.ifBlank { cycle.startedAt.take(10) },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Surface(color = AiAccentContainer, shape = RoundedCornerShape(4.dp)) {
                                Text(
                                    text = cycle.defensiveStance.uiLabel,
                                    color = AiAccent,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        val statusColor = when (cycle.status) {
                            AutonomousCycleStatus.COMPLETED -> SuccessGreen
                            AutonomousCycleStatus.FAILED -> StockRedUp
                            AutonomousCycleStatus.PARTIAL_FAILED -> WarningAmber
                            else -> AiAccent
                        }
                        Text(
                            text = cycle.status.uiLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = statusColor
                        )
                    }

                    if (cycle.marketRegimeSummary.isNotBlank()) {
                        Text(
                            text = "大盘环境：${cycle.marketRegimeSummary}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    cycle.summaryMessage?.takeIf { it.isNotBlank() }?.let { summary ->
                        Text(
                            text = summary,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = BrandPrimary
                        )
                    }

                    if (cycle.holdingSymbolsChecked.isNotEmpty()) {
                        Text(
                            text = "已巡检持仓：${cycle.holdingSymbolsChecked.joinToString("、")}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    cycle.proposedHypothesisSummary?.takeIf { it.isNotBlank() }?.let { hyp ->
                        Text(
                            text = "本轮策略假设：$hyp",
                            style = MaterialTheme.typography.labelSmall,
                            color = AiAccent
                        )
                    }

                    if (cycle.candidates.isNotEmpty()) {
                        cycle.candidates.forEach { cand ->
                            DiscoveredCandidateRow(candidate = cand, onClick = { onStockClick(cand.symbol) })
                        }
                    }

                    if (cycle.discoveryTraces.isNotEmpty()) {
                        val traceLine = cycle.discoveryTraces.joinToString(" → ") { "#${it.sequence} ${it.toolName}" }
                        Text(
                            text = "选股工具轨迹：$traceLine",
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DiscoveredCandidateRow(
    candidate: DiscoveredCandidateItem,
    onClick: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(candidate.stockName, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                    Text(
                        text = buildString {
                            append(candidate.symbol)
                            if (candidate.industry.isNotBlank()) append(" · ${candidate.industry}")
                            if (candidate.screenedPrice > 0.0) append(" · ¥${fmt2(candidate.screenedPrice)}")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                candidate.finalAction?.let { act ->
                    val color = when (act) {
                        "BUY" -> StockRedUp
                        "SELL", "REDUCE" -> StockGreenDown
                        else -> StockFlatGray
                    }
                    Text(
                        text = act,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = color
                    )
                }
            }
            if (candidate.reason.isNotBlank()) {
                Text(
                    text = "入选理由：${candidate.reason}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            if (!candidate.orderNote.isNullOrBlank()) {
                Text(
                    text = "模拟委托(${candidate.orderStatus.orEmpty()})：${candidate.orderNote}",
                    style = MaterialTheme.typography.labelSmall,
                    color = BrandPrimary
                )
            }
        }
    }
}

@Composable
private fun SchedulerAndRuleCard(
    portfolio: PaperPortfolio,
    scheduler: SchedulerStatusInfo
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        tonalElevation = 1.dp,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("交易规则与 Termux 后端调度状态", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(
                text = "规则口径：${portfolio.tradingRuleVersion}（1x 现金 / T+1 可卖 / 主板与ST ±10%、创业板与科创板 ±20% / 一字涨跌停与停牌保守不成交）",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "风控限额：单股 ≤ ${(portfolio.riskConfig.maxSingleStockRatio * 100).toInt()}% · 总仓 ≤ ${(portfolio.riskConfig.maxTotalPositionRatio * 100).toInt()}% · 最低现金 ≥ ${(portfolio.riskConfig.minCashReserveRatio * 100).toInt()}% · 最大 ${portfolio.riskConfig.maxHoldingCount} 只",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "费率假设：滑点 ${fmt2(portfolio.feeConfig.slippageRate * 100)}% · 佣金万${fmt2(portfolio.feeConfig.commissionRate * 10000)}（最低 ¥${fmt2(portfolio.feeConfig.minCommissionCny)}）· 卖出印花税 ${fmt2(portfolio.feeConfig.stampDutyRate * 100)}%",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            HorizontalDivider()
            Text(
                text = "调度器：${if (scheduler.enabled) "运行中" else "已关闭"} · 已同步自选 A 股 ${scheduler.syncedAShareWatchlistCount} 只 · 最近收盘日 ${scheduler.latestClosedTradeDate}",
                style = MaterialTheme.typography.labelSmall,
                color = BrandPrimary
            )
            if (scheduler.lastSchedulerNote.isNotBlank()) {
                Text(
                    text = scheduler.lastSchedulerNote,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

// =====================================================================
// Sub-Tab 2: 当前持仓（区分总持仓与 T+1 可卖数量）
// =====================================================================

@Composable
private fun PositionsTabContent(
    positions: List<PaperPosition>,
    onStockClick: (String) -> Unit
) {
    if (positions.isEmpty()) {
        EmptyStateBox(
            title = "当前模拟账户空仓",
            subtitle = "空仓与观望（WATCH）完全合法。当 AI 生成有效买入候选并通过风控后，待下一交易日开盘撮合成交将在此显示持仓与 T+1 可卖数量。"
        )
        return
    }

    LazyColumn(
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        items(positions, key = { it.id }) { pos ->
            PositionItemCard(pos = pos, onClick = { onStockClick(pos.symbol) })
        }
    }
}

@Composable
private fun PositionItemCard(
    pos: PaperPosition,
    onClick: () -> Unit
) {
    val uColor = pnlColor(pos.unrealizedPnl)
    Surface(
        shape = RoundedCornerShape(14.dp),
        tonalElevation = 1.dp,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(pos.stockName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(pos.symbol, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    DataStatusPill(status = pos.priceDataStatus)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = formatSignedMoney(pos.unrealizedPnl),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = uColor
                    )
                    Text(
                        text = formatSignedPct(pos.unrealizedPnlPct),
                        style = MaterialTheme.typography.labelSmall,
                        color = uColor
                    )
                }
            }

            Row(modifier = Modifier.fillMaxWidth()) {
                MetricCell("持仓 / T+1可卖", "${pos.quantity} / ${pos.availableQuantity} 股", Modifier.weight(1.2f))
                MetricCell("成本 / 现价", "¥${fmt2(pos.averageCost)} / ¥${fmt2(pos.marketPrice)}", Modifier.weight(1.2f))
                MetricCell("市值 / 占比", "¥${fmtMoney(pos.marketValue)} (${fmt1(pos.weightRatio * 100)}%)", Modifier.weight(1.2f))
            }

            if (!pos.latestAiAction.isNullOrBlank()) {
                Text(
                    text = "最近 AI 信号：${pos.latestAiAction}（${pos.latestAiDecisionDate.orEmpty()}）· 估值日：${pos.lastPriceDate}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

// =====================================================================
// Sub-Tab 3: 模拟委托与成交明细
// =====================================================================

@Composable
private fun OrdersAndFillsTabContent(
    orders: List<PaperOrder>,
    fills: List<PaperFill>,
    sectionMode: OrdersSectionMode,
    onSelectSection: (OrdersSectionMode) -> Unit,
    onOrderClick: (String) -> Unit,
    onCancelOrder: (String) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OrdersSectionMode.entries.forEach { m ->
                val count = if (m == OrdersSectionMode.ORDERS) orders.size else fills.size
                FilterChip(
                    selected = sectionMode == m,
                    onClick = { onSelectSection(m) },
                    label = { Text("${m.label} ($count)") }
                )
            }
        }

        if (sectionMode == OrdersSectionMode.ORDERS) {
            if (orders.isEmpty()) {
                EmptyStateBox(
                    title = "暂无模拟委托记录",
                    subtitle = "在「自动模拟」模式下，每当 AI 生成合法的买入/卖出/减仓决策并通过风控校验（或被风控拒绝），委托都会完整追溯展示在这里。"
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(orders, key = { it.id }) { ord ->
                        OrderItemCard(
                            order = ord,
                            onClick = { onOrderClick(ord.id) },
                            onCancel = { onCancelOrder(ord.id) }
                        )
                    }
                }
            }
        } else {
            if (fills.isEmpty()) {
                EmptyStateBox(
                    title = "暂无模拟成交记录",
                    subtitle = "待执行模拟委托在下一交易日满足开盘撮合条件（未停牌、非一字涨跌停）后，将按真实原始开盘价+滑点生成成交凭证。"
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(fills, key = { it.id }) { fill ->
                        FillItemCard(fill = fill)
                    }
                }
            }
        }
    }
}

@Composable
private fun OrderItemCard(
    order: PaperOrder,
    onClick: () -> Unit,
    onCancel: () -> Unit
) {
    val (bg, fg) = orderStatusColors(order.status)
    val sideColor = if (order.side == OrderSide.BUY) StockRedUp else StockGreenDown

    Surface(
        shape = RoundedCornerShape(14.dp),
        tonalElevation = 1.dp,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(color = sideColor.copy(alpha = 0.14f), shape = RoundedCornerShape(4.dp)) {
                        Text(
                            text = order.side.uiLabel,
                            color = sideColor,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Text(order.stockName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(order.symbol, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Surface(color = bg, shape = RoundedCornerShape(6.dp)) {
                    Text(
                        text = order.status.uiLabel,
                        color = fg,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                val qtyText = if (order.status == PaperOrderStatus.PARTIALLY_FILLED) {
                    "已成 ${order.filledQuantity}/${order.requestedQuantity} 股"
                } else {
                    "数量 ${order.requestedQuantity} 股"
                }
                val limitText = order.limitPrice?.let { " · 限价 ¥${fmt2(it)}" } ?: ""
                Text(
                    text = "$qtyText$limitText · 参考 ¥${fmt2(order.referencePrice)}" +
                        (order.executedPrice?.let { " · 成交 ¥${fmt2(it)}" } ?: " · 预计 ¥${fmt2(order.expectedPrice)}"),
                    style = MaterialTheme.typography.bodySmall
                )
            }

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
                    text = "$typeLabel · 生效 ${order.effectiveTradeDate} · 有效期至 ${order.expireDate}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (order.status == PaperOrderStatus.PENDING || order.status == PaperOrderStatus.PARTIALLY_FILLED) {
                    TextButton(onClick = onCancel, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) {
                        Text(
                            text = if (order.status == PaperOrderStatus.PARTIALLY_FILLED) "撤余单" else "撤单",
                            color = StockRedUp,
                            fontSize = 12.sp
                        )
                    }
                }
            }

            if (!order.rejectReason.isNullOrBlank()) {
                Text(
                    text = "说明：${order.rejectReason}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF9C4A00)
                )
            }
        }
    }
}

@Composable
private fun FillItemCard(fill: PaperFill) {
    val sideColor = if (fill.side == OrderSide.BUY) StockRedUp else StockGreenDown
    Surface(
        shape = RoundedCornerShape(14.dp),
        tonalElevation = 1.dp,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(fill.side.uiLabel, color = sideColor, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                    Text("${fill.stockName} (${fill.symbol})", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                }
                Text(fill.tradeDate, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                text = "模拟成交价 ¥${fmt2(fill.fillPrice)} × ${fill.filledQuantity} 股 = ¥${fmtMoney(fill.grossAmount)}",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = "费用合计 ¥${fmt2(fill.totalFees)}（佣金 ¥${fmt2(fill.commission)} · 印花税 ¥${fmt2(fill.stampDuty)} · 过户费 ¥${fmt2(fill.transferFee)}）· 资金净变动 ${formatSignedMoney(fill.netCashChange)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (fill.side == OrderSide.SELL) {
                Text(
                    text = "本笔已实现盈亏：${formatSignedMoney(fill.realizedPnlDelta)}" +
                        (fill.holdingTradingDays?.let { " · 持有 $it 交易日" } ?: ""),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = pnlColor(fill.realizedPnlDelta)
                )
            }
            Text(
                text = "溯源：决策 ${fill.decisionId} · 快照 ${fill.marketDataSnapshotId} · ${fill.executionRuleVersion}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

// =====================================================================
// Sub-Tab 4: 投资复盘（账户统计 + 样本量提示 + 版本对比 + 1/5/10/20d 决策评估）
// =====================================================================

@Composable
private fun ReviewTabContent(
    review: PortfolioPerformanceReview,
    arenaComparison: List<ArenaPortfolioComparisonItem>,
    selectedPortfolioId: String,
    evaluations: List<DecisionEvaluationItem>,
    onSelectPortfolio: (String) -> Unit,
    onCreateNewPortfolio: () -> Unit,
    onStockClick: (String) -> Unit
) {
    LazyColumn(
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            ArenaComparisonCard(
                items = arenaComparison,
                selectedPortfolioId = selectedPortfolioId,
                onSelectPortfolio = onSelectPortfolio,
                onCreateNewPortfolio = onCreateNewPortfolio
            )
        }

        if (review.isSampleSizeLow) {
            item {
                Surface(
                    color = WarningContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "⚠️ ${review.sampleSizeWarning}",
                        color = Color(0xFF8D4E00),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(14.dp),
                tonalElevation = 1.dp,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("账户表现与沪深 300 基准对比", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Row(modifier = Modifier.fillMaxWidth()) {
                        MetricCell("累计收益", formatSignedPct(review.cumulativeReturnPct), Modifier.weight(1f), pnlColor(review.cumulativeReturnPct))
                        MetricCell(
                            "沪深300同期",
                            review.benchmarkReturnPct?.let { formatSignedPct(it) } ?: "暂不可用",
                            Modifier.weight(1f),
                            review.benchmarkReturnPct?.let { pnlColor(it) } ?: StockFlatGray
                        )
                        MetricCell(
                            "超额收益",
                            review.excessReturnPct?.let { formatSignedPct(it) } ?: "—",
                            Modifier.weight(1f),
                            review.excessReturnPct?.let { pnlColor(it) } ?: StockFlatGray
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth()) {
                        MetricCell("账户最大回撤", "${fmt2(review.maxDrawdownPct)}%", Modifier.weight(1f), StockGreenDown)
                        MetricCell("基准最大回撤", review.benchmarkMaxDrawdownPct?.let { "${fmt2(it)}%" } ?: "—", Modifier.weight(1f))
                        MetricCell("手续费合计", "¥${fmt2(review.totalFeesCny)}", Modifier.weight(1f))
                    }
                    Row(modifier = Modifier.fillMaxWidth()) {
                        MetricCell("1周收益", review.return1wPct?.let { formatSignedPct(it) } ?: "—", Modifier.weight(1f))
                        MetricCell("1月收益", review.return1mPct?.let { formatSignedPct(it) } ?: "—", Modifier.weight(1f))
                        MetricCell("3月收益", review.return3mPct?.let { formatSignedPct(it) } ?: "—", Modifier.weight(1f))
                    }
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(14.dp),
                tonalElevation = 1.dp,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("已完成交易质量统计", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(
                        text = "盈利交易 ${review.winningTradeCount} / 亏损交易 ${review.losingTradeCount} / 总已完成 ${review.completedTradeCount} 笔" +
                            (review.winRatePct?.let { "（胜率 ${fmt1(it)}%）" } ?: "（暂无已平仓样本）"),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium
                    )
                    Row(modifier = Modifier.fillMaxWidth()) {
                        MetricCell("平均盈利", review.avgWinCny?.let { formatSignedMoney(it) } ?: "—", Modifier.weight(1f), StockRedUp)
                        MetricCell("平均亏损", review.avgLossCny?.let { formatSignedMoney(it) } ?: "—", Modifier.weight(1f), StockGreenDown)
                        MetricCell("盈亏比", review.profitLossRatio?.let { fmt2(it) } ?: "—", Modifier.weight(1f))
                    }
                    Row(modifier = Modifier.fillMaxWidth()) {
                        MetricCell("平均持有日", review.avgHoldingTradingDays?.let { "${fmt1(it)} 日" } ?: "—", Modifier.weight(1f))
                        MetricCell("换手率", review.turnoverRatePct?.let { "${fmt1(it)}%" } ?: "—", Modifier.weight(1f))
                        MetricCell("累计成交笔数", "${review.totalFillCount} 笔", Modifier.weight(1f))
                    }
                }
            }
        }

        if (review.versionGroups.isNotEmpty()) {
            item {
                VersionGroupsCard(groups = review.versionGroups)
            }
        }

        item {
            Text(
                text = "AI 决策后续表现追踪（1 / 5 / 10 / 20 交易日）",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        if (evaluations.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "暂无历史决策追踪记录。生成有效 AI 决策并点击「收盘估值/评估」后，系统将在后续 1/5/10/20 个真实交易日自动统计涨跌幅、MFE 与 MAE。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        } else {
            val grouped = evaluations.groupBy { it.decisionId }.entries.take(25)
            items(grouped, key = { it.key }) { (_, itemsForDecision) ->
                val head = itemsForDecision.first()
                DecisionEvaluationGroupCard(
                    head = head,
                    horizons = itemsForDecision.sortedBy { it.horizonTradingDays },
                    onClick = { onStockClick(head.symbol) }
                )
            }
        }
    }
}

@Composable
private fun ArenaComparisonCard(
    items: List<ArenaPortfolioComparisonItem>,
    selectedPortfolioId: String,
    onSelectPortfolio: (String) -> Unit,
    onCreateNewPortfolio: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        tonalElevation = 1.dp,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("多策略同场横向对照榜 (Arena)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                TextButton(
                    onClick = onCreateNewPortfolio,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                ) {
                    Text("+ 添加对照", fontSize = 11.sp)
                }
            }
            Text(
                text = "相同虚拟资金、相同行情与费用规则下独立运行不同 Prompt 版本，点击行可切换查看该账户详情。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            items.forEachIndexed { index, item ->
                val isCurrent = item.portfolioId == selectedPortfolioId
                Surface(
                    color = if (isCurrent) AiAccentContainer.copy(alpha = 0.55f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectPortfolio(item.portfolioId) }
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("#${index + 1}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = AiAccent)
                                Text(item.name, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text(
                                text = formatSignedPct(item.cumulativeReturnPct),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Bold,
                                color = pnlColor(item.cumulativeReturnPct)
                            )
                        }
                        Text(
                            text = "${item.promptProfileId.uiLabel} · 资产 ¥${fmtMoney(item.totalAsset)} · 仓位 ${fmt1(item.positionRatioPct)}% · 回撤 ${fmt2(item.maxDrawdownPct)}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "持仓 ${item.openPositionCount}只 · 挂单 ${item.pendingOrderCount}笔 · 平仓 ${item.completedTradeCount}笔" +
                                (item.winRatePct?.let { " (胜率 ${fmt1(it)}%)" } ?: "") +
                                (item.excessReturnPct?.let { " · 超额 ${formatSignedPct(it)}" } ?: "") +
                                " · 策略假设 ${item.hypothesisCount}条",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VersionGroupsCard(groups: List<VersionPerformanceGroup>) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        tonalElevation = 1.dp,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("按模型 / Prompt / 策略版本分组统计", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(
                text = "不同版本结果严格隔离统计，避免混合旧版本数据误判新模型表现。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            groups.forEach { g ->
                HorizontalDivider()
                Text(
                    text = "${g.modelId} · ${g.promptVersion}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "有效决策 ${g.decisionCount} 条 · 5日均收益 ${g.avg5dReturnPct?.let { formatSignedPct(it) } ?: "待满5日"}(n=${g.evaluated5dCount}) · " +
                        "20日均收益 ${g.avg20dReturnPct?.let { formatSignedPct(it) } ?: "待满20日"}(n=${g.evaluated20dCount}) · " +
                        "已平仓 ${g.completedSellTrades} 笔(胜 ${g.winTrades}) · 已实现 ${formatSignedMoney(g.realizedPnlCny)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun DecisionEvaluationGroupCard(
    head: DecisionEvaluationItem,
    horizons: List<DecisionEvaluationItem>,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        tonalElevation = 1.dp,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    text = "${head.stockName} (${head.symbol}) · ${head.decisionAction}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${head.decisionDate} @ ¥${fmt2(head.referencePrice)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                horizons.forEach { ev ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(
                            modifier = Modifier.padding(6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("${ev.horizonTradingDays}日", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                            if (ev.evaluationStatus == DecisionEvaluationStatus.EVALUATED && ev.returnRatePct != null) {
                                Text(
                                    text = formatSignedPct(ev.returnRatePct),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = pnlColor(ev.returnRatePct)
                                )
                                Text(
                                    text = "MFE ${ev.maxFavorableExcursionPct?.let { fmt1(it) } ?: "-"}%",
                                    fontSize = 9.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "MAE ${ev.maxAdverseExcursionPct?.let { fmt1(it) } ?: "-"}%",
                                    fontSize = 9.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                Text(
                                    text = ev.evaluationStatus.uiLabel,
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
            Text(
                text = "版本：${head.modelId} · ${head.promptVersion}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

// =====================================================================
// Shared UI Helpers
// =====================================================================

@Composable
private fun MetricCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = MaterialTheme.colorScheme.onSurface
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun DisconnectedCard(
    message: String,
    onRetry: () -> Unit
) {
    Box(modifier = Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            tonalElevation = 1.dp,
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("未连接到本机模拟交易服务", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(onClick = onRetry) { Text("重试连接") }
            }
        }
    }
}

@Composable
private fun EmptyStateBox(title: String, subtitle: String) {
    Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun orderStatusColors(status: PaperOrderStatus): Pair<Color, Color> = when (status) {
    PaperOrderStatus.FILLED -> Color(0xFFE8F5E9) to SuccessGreen
    PaperOrderStatus.PENDING, PaperOrderStatus.CREATED, PaperOrderStatus.PARTIALLY_FILLED -> AiAccentContainer to AiAccent
    PaperOrderStatus.REJECTED_RISK, PaperOrderStatus.REJECTED_DATA, PaperOrderStatus.REJECTED_EXECUTION -> StockRedContainer to StockRedUp
    PaperOrderStatus.EXPIRED, PaperOrderStatus.CANCELLED -> Color(0xFFECEFF1) to StockFlatGray
}

private fun pnlColor(v: Double): Color = when {
    v > 0.005 -> StockRedUp
    v < -0.005 -> StockGreenDown
    else -> StockFlatGray
}

private fun fmtMoney(v: Double): String = String.format(Locale.US, "%,.2f", v)
private fun fmt2(v: Double): String = String.format(Locale.US, "%.2f", v)
private fun fmt1(v: Double): String = String.format(Locale.US, "%.1f", v)
private fun formatSignedPct(v: Double): String = String.format(Locale.US, "%+.2f%%", v)
private fun formatSignedMoney(v: Double): String = String.format(Locale.US, "%+,.2f", v)
