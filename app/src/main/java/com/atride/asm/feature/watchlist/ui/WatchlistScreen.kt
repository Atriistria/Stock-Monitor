package com.atride.asm.feature.watchlist.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.atride.asm.core.adaptive.AppWindowInfo
import com.atride.asm.core.adaptive.rememberAppWindowInfo
import com.atride.asm.core.model.Stock
import com.atride.asm.core.model.StockDecision
import com.atride.asm.feature.watchlist.WatchlistViewModel
import com.atride.asm.feature.watchlist.model.RadarSignalFilter
import com.atride.asm.feature.watchlist.model.RadarSignalStats
import com.atride.asm.feature.watchlist.model.WatchlistUiEffect
import com.atride.asm.feature.watchlist.model.WatchlistUiIntent
import com.atride.asm.feature.watchlist.model.WatchlistUiState
import com.atride.asm.ui.chart.SparklineChart
import com.atride.asm.ui.component.DataStatusPill
import com.atride.asm.ui.component.DecisionActionPill
import com.atride.asm.ui.component.StockSearchDialog
import com.atride.asm.ui.theme.AiAccent
import com.atride.asm.ui.theme.AiAccentContainer
import com.atride.asm.ui.theme.AppIcons
import com.atride.asm.ui.theme.BrandPrimary
import com.atride.asm.ui.theme.PriceDisplayStyle
import com.atride.asm.ui.theme.SmallPriceStyle
import com.atride.asm.ui.theme.StockGreenContainer
import com.atride.asm.ui.theme.StockGreenDown
import com.atride.asm.ui.theme.StockRedContainer
import com.atride.asm.ui.theme.StockRedUp
import com.atride.asm.ui.theme.WarningAmber
import org.koin.androidx.compose.koinViewModel

@Composable
fun WatchlistScreen(
    viewModel: WatchlistViewModel = koinViewModel(),
    onNavigateToDetail: (String) -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val windowInfo = rememberAppWindowInfo()

    LaunchedEffect(viewModel) {
        viewModel.effect.collect { effect ->
            when (effect) {
                is WatchlistUiEffect.NavigateToDetail -> onNavigateToDetail(effect.symbol)
                is WatchlistUiEffect.ShowToast -> Toast.makeText(context, effect.message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    WatchlistContent(
        state = state,
        windowInfo = windowInfo,
        onIntent = viewModel::sendIntent
    )

    if (state.isSearchDialogVisible) {
        val existingSymbols = remember(state.stocks) { state.stocks.map { it.symbol }.toSet() }
        StockSearchDialog(
            keyword = state.searchKeyword,
            isSearching = state.isSearching,
            results = state.searchResults,
            error = state.searchError,
            existingSymbols = existingSymbols,
            onKeywordChange = { viewModel.sendIntent(WatchlistUiIntent.UpdateSearchKeyword(it)) },
            onOpenDetail = { viewModel.sendIntent(WatchlistUiIntent.OpenSearchCandidateDetail(it)) },
            onAddWatchlist = { viewModel.sendIntent(WatchlistUiIntent.AddSearchCandidate(it)) },
            onDismiss = { viewModel.sendIntent(WatchlistUiIntent.CloseSearchDialog) }
        )
    }
}

@Composable
fun WatchlistContent(
    state: WatchlistUiState,
    windowInfo: AppWindowInfo,
    onIntent: (WatchlistUiIntent) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Top Header + AI Radar Summary
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "自选股 · AI 雷达",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "日线技术面与市场环境信号总览（非真实交易指令）",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            color = AiAccentContainer,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.clickable(enabled = !state.isRunningRadarAnalysis) {
                                onIntent(WatchlistUiIntent.RunDailyRadarAnalysis)
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (state.isRunningRadarAnalysis) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(12.dp),
                                        strokeWidth = 2.dp,
                                        color = AiAccent
                                    )
                                } else {
                                    Icon(
                                        imageVector = AppIcons.AutoAwesome,
                                        contentDescription = "运行 AI 雷达",
                                        tint = AiAccent,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = if (state.isRunningRadarAnalysis) "分析中" else "AI 雷达",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AiAccent,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        IconButton(onClick = { onIntent(WatchlistUiIntent.OpenSearchDialog) }) {
                            Icon(imageVector = AppIcons.Add, contentDescription = "搜索添加股票")
                        }
                        IconButton(onClick = { onIntent(WatchlistUiIntent.Refresh) }) {
                            Icon(imageVector = AppIcons.Refresh, contentDescription = "刷新")
                        }
                    }
                }

                // 当日 AI 信号统计条（只统计每只股票最新一条有效决策）
                Spacer(modifier = Modifier.height(8.dp))
                RadarStatsBar(
                    stats = state.radarStats,
                    selectedFilter = state.selectedSignalFilter,
                    onFilterClick = { onIntent(WatchlistUiIntent.SelectSignalFilter(it)) }
                )

                // 运行进度或结果反馈条（失败必须明确可见）
                val bannerText = state.radarProgressText ?: state.lastRadarRunMessage
                if (!bannerText.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = bannerText,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (state.isRunningRadarAnalysis) AiAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // 市场分组筛选
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    state.availableGroups.forEach { group ->
                        FilterChip(
                            selected = state.selectedGroup == group,
                            onClick = { onIntent(WatchlistUiIntent.SelectGroup(group)) },
                            label = { Text(group) }
                        )
                    }
                }

                // AI 信号筛选
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    RadarSignalFilter.entries.forEach { filter ->
                        FilterChip(
                            selected = state.selectedSignalFilter == filter,
                            onClick = { onIntent(WatchlistUiIntent.SelectSignalFilter(filter)) },
                            label = { Text(filter.label, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
            }
        }

        // 断点来自官方 WindowSizeClass：窄窗口单列表，宽窗口列表 + 速览
        if (windowInfo.isCompactWidth) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(state.stocks, key = { it.symbol }) { stock ->
                    StockListItem(
                        stock = stock,
                        decision = state.latestDecisions[stock.symbol],
                        isSelected = false,
                        onClick = { onIntent(WatchlistUiIntent.StockClicked(stock.symbol)) }
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Left List
                LazyColumn(
                    modifier = Modifier
                        .weight(0.5f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(state.stocks, key = { it.symbol }) { stock ->
                        StockListItem(
                            stock = stock,
                            decision = state.latestDecisions[stock.symbol],
                            isSelected = state.selectedStock?.symbol == stock.symbol,
                            onClick = { onIntent(WatchlistUiIntent.SelectStock(stock)) }
                        )
                    }
                }

                // Right Detail Snapshot
                Box(
                    modifier = Modifier
                        .weight(0.5f)
                        .fillMaxHeight()
                ) {
                    state.selectedStock?.let { stock ->
                        StockQuickDetailCard(
                            stock = stock,
                            decision = state.latestDecisions[stock.symbol],
                            onOpenFullDetail = { onIntent(WatchlistUiIntent.StockClicked(stock.symbol)) }
                        )
                    } ?: Text(
                        text = "选择左侧股票查看速览",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
            }
        }
    }
}

@Composable
private fun RadarStatsBar(
    stats: RadarSignalStats,
    selectedFilter: RadarSignalFilter,
    onFilterClick: (RadarSignalFilter) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        StatChipCell(
            label = "买入候选",
            count = stats.buyCount,
            color = StockRedUp,
            selected = selectedFilter == RadarSignalFilter.BUY,
            onClick = {
                onFilterClick(
                    if (selectedFilter == RadarSignalFilter.BUY) RadarSignalFilter.ALL else RadarSignalFilter.BUY
                )
            },
            modifier = Modifier.weight(1f)
        )
        StatChipCell(
            label = "持有",
            count = stats.holdCount,
            color = AiAccent,
            selected = selectedFilter == RadarSignalFilter.HOLD,
            onClick = {
                onFilterClick(
                    if (selectedFilter == RadarSignalFilter.HOLD) RadarSignalFilter.ALL else RadarSignalFilter.HOLD
                )
            },
            modifier = Modifier.weight(1f)
        )
        StatChipCell(
            label = "减/卖",
            count = stats.sellOrReduceCount,
            color = StockGreenDown,
            selected = selectedFilter == RadarSignalFilter.SELL_OR_REDUCE,
            onClick = {
                onFilterClick(
                    if (selectedFilter == RadarSignalFilter.SELL_OR_REDUCE) RadarSignalFilter.ALL else RadarSignalFilter.SELL_OR_REDUCE
                )
            },
            modifier = Modifier.weight(1f)
        )
        StatChipCell(
            label = "观望",
            count = stats.watchCount,
            color = Color(0xFF455A64),
            selected = selectedFilter == RadarSignalFilter.WATCH,
            onClick = {
                onFilterClick(
                    if (selectedFilter == RadarSignalFilter.WATCH) RadarSignalFilter.ALL else RadarSignalFilter.WATCH
                )
            },
            modifier = Modifier.weight(1f)
        )
        StatChipCell(
            label = "数据不足",
            count = stats.insufficientCount,
            color = WarningAmber,
            selected = selectedFilter == RadarSignalFilter.INSUFFICIENT_DATA,
            onClick = {
                onFilterClick(
                    if (selectedFilter == RadarSignalFilter.INSUFFICIENT_DATA) RadarSignalFilter.ALL else RadarSignalFilter.INSUFFICIENT_DATA
                )
            },
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun StatChipCell(
    label: String,
    count: Int,
    color: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = if (selected) color.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        shape = RoundedCornerShape(8.dp),
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 6.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = color
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
fun StockListItem(
    stock: Stock,
    decision: StockDecision?,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val isRedUp = stock.market.isRedUp()
    val isUp = stock.changeRate >= 0
    val trendColor = if (isRedUp) {
        if (isUp) StockRedUp else StockGreenDown
    } else {
        if (isUp) StockGreenDown else StockRedUp
    }
    val badgeBg = if (isRedUp) {
        if (isUp) StockRedContainer else StockGreenContainer
    } else {
        if (isUp) StockGreenContainer else StockRedContainer
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)
            else MaterialTheme.colorScheme.surface
        ),
        shape = RoundedCornerShape(10.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                // Left: Name, Symbol, Badges
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stock.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        if (stock.hasNewAiEvent && decision == null) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Surface(
                                color = AiAccentContainer,
                                shape = RoundedCornerShape(4.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                ) {
                                    Icon(
                                        imageVector = AppIcons.AutoAwesome,
                                        contentDescription = null,
                                        tint = AiAccent,
                                        modifier = Modifier.size(10.dp)
                                    )
                                    Spacer(modifier = Modifier.width(2.dp))
                                    Text(
                                        text = "AI异动",
                                        color = AiAccent,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontSize = 10.sp
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "${stock.symbol} · ${stock.market.displayName}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.outline
                        )
                        if (stock.isMonitored) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(
                                imageVector = AppIcons.NotificationsActive,
                                contentDescription = "监控中",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                    }
                }

                // Middle: 迷你趋势线（有真实数据时绘制）
                if (stock.sparklinePoints.size >= 2) {
                    SparklineChart(
                        points = stock.sparklinePoints,
                        preClose = stock.preClose.toFloat(),
                        lineColor = trendColor,
                        modifier = Modifier
                            .width(60.dp)
                            .height(28.dp)
                            .padding(horizontal = 4.dp)
                    )
                }

                // Right: Price and Change Rate Badge
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = String.format("%.2f", stock.currentPrice),
                        style = PriceDisplayStyle,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Surface(
                        color = badgeBg,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = (if (isUp) "+" else "") + String.format("%.2f%%", stock.changeRate),
                            color = trendColor,
                            style = SmallPriceStyle,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            // AI 日线雷达信号摘要区
            if (decision != null) {
                Spacer(modifier = Modifier.height(8.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        DecisionActionPill(decision.action)
                        DataStatusPill(decision.dataStatus)
                    }
                    Text(
                        text = "截止 ${decision.decisionDate} · 生成 ${decision.generatedAt.takeLast(14).take(8)}",
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.outline
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = decision.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun StockQuickDetailCard(
    stock: Stock,
    decision: StockDecision?,
    onOpenFullDetail: () -> Unit
) {
    val isRedUp = stock.market.isRedUp()
    val isUp = stock.changeRate >= 0
    val trendColor = if (isRedUp) {
        if (isUp) StockRedUp else StockGreenDown
    } else {
        if (isUp) StockGreenDown else StockRedUp
    }

    Card(
        modifier = Modifier.fillMaxSize(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(text = stock.name, style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = "${stock.symbol} · ${stock.market.displayName} · 更新 ${stock.dataTime.ifBlank { "—" }}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                }
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.clickable(onClick = onOpenFullDetail)
                ) {
                    Text(
                        text = "查看完整图表",
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(text = "最新价格", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                    Text(text = String.format("%.2f", stock.currentPrice), style = PriceDisplayStyle)
                }
                Column {
                    Text(text = "今日涨跌幅", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                    Text(
                        text = String.format("%+.2f%%", stock.changeRate),
                        style = PriceDisplayStyle,
                        color = trendColor
                    )
                }
                Column {
                    Text(text = "成交额", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                    Text(text = String.format("%.2f亿", stock.turnover), style = PriceDisplayStyle)
                }
            }

            if (stock.sparklinePoints.size >= 2) {
                Spacer(modifier = Modifier.height(14.dp))
                SparklineChart(
                    points = stock.sparklinePoints,
                    preClose = stock.preClose.toFloat(),
                    lineColor = trendColor,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(72.dp)
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            if (decision != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "最新 AI 决策",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    DecisionActionPill(decision.action)
                    DataStatusPill(decision.dataStatus)
                }
                Spacer(modifier = Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(AiAccentContainer.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                        .padding(12.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(text = decision.summary, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "数据截止 ${decision.dataAsOf} · ${decision.modelId}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline
                        )
                    }
                }
            } else {
                Text(
                    text = "盘口事实摘要",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(AiAccentContainer.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                        .padding(12.dp)
                ) {
                    val highText = if (stock.highPrice.isNaN()) "—" else String.format("%.2f", stock.highPrice)
                    val lowText = if (stock.lowPrice.isNaN()) "—" else String.format("%.2f", stock.lowPrice)
                    val ampText = if (stock.amplitude.isNaN()) "—" else String.format("%.2f%%", stock.amplitude)
                    val volRatioText = if (stock.volumeRatio.isNaN()) "—" else String.format("%.2f", stock.volumeRatio)
                    val turnRateText = if (stock.turnoverRate.isNaN()) "—" else String.format("%.2f%%", stock.turnoverRate)
                    Text(
                        text = "日内最高 $highText / 最低 $lowText · 振幅 $ampText · 换手率 $turnRateText · 量比 $volRatioText。点击右上角进入完整图表与 AI 日线决策。",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }
    }
}
