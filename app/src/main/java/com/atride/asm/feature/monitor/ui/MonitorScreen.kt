package com.atride.asm.feature.monitor.ui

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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.atride.asm.core.adaptive.AppWindowInfo
import com.atride.asm.core.adaptive.rememberAppWindowInfo
import com.atride.asm.core.model.EventType
import com.atride.asm.core.model.MarketEvent
import com.atride.asm.core.model.MarketIndex
import com.atride.asm.core.model.MarketOverview
import com.atride.asm.core.model.MarketRankType
import com.atride.asm.core.model.MarketType
import com.atride.asm.core.model.Stock
import com.atride.asm.feature.monitor.MonitorViewModel
import com.atride.asm.feature.monitor.model.MonitorFeedTab
import com.atride.asm.feature.monitor.model.MonitorUiEffect
import com.atride.asm.feature.monitor.model.MonitorUiIntent
import com.atride.asm.feature.monitor.model.MonitorUiState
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
import com.atride.asm.ui.theme.SuccessGreen
import org.koin.androidx.compose.koinViewModel

@Composable
fun MonitorScreen(
    viewModel: MonitorViewModel = koinViewModel(),
    onNavigateToDetail: (String) -> Unit = {},
    onNavigateToCreateTask: (String) -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val windowInfo = rememberAppWindowInfo()

    LaunchedEffect(viewModel) {
        viewModel.effect.collect { effect ->
            when (effect) {
                is MonitorUiEffect.NavigateToStockDetail -> onNavigateToDetail(effect.symbol)
                is MonitorUiEffect.NavigateToCreateTask -> onNavigateToCreateTask(effect.symbol)
                is MonitorUiEffect.ShowToast -> Toast.makeText(context, effect.message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    MonitorContent(
        state = state,
        windowInfo = windowInfo,
        onIntent = viewModel::sendIntent
    )

    if (state.isSearchDialogVisible) {
        StockSearchDialog(
            keyword = state.searchKeyword,
            isSearching = state.isSearching,
            results = state.searchResults,
            error = state.searchError,
            existingSymbols = state.watchedSymbols,
            onKeywordChange = { viewModel.sendIntent(MonitorUiIntent.UpdateSearchKeyword(it)) },
            onOpenDetail = { viewModel.sendIntent(MonitorUiIntent.OpenSearchCandidateDetail(it)) },
            onAddWatchlist = { viewModel.sendIntent(MonitorUiIntent.AddSearchCandidate(it)) },
            onDismiss = { viewModel.sendIntent(MonitorUiIntent.CloseSearchDialog) }
        )
    }
}

@Composable
fun MonitorContent(
    state: MonitorUiState,
    windowInfo: AppWindowInfo,
    onIntent: (MonitorUiIntent) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Top Header
        MonitorHeader(
            selectedMarket = state.selectedMarket,
            connectionStatus = state.marketOverview?.connectionStatus ?: "连接中",
            onMarketSelect = { onIntent(MonitorUiIntent.SelectMarket(it)) },
            onSearchClick = { onIntent(MonitorUiIntent.OpenSearchDialog) },
            onRefresh = { onIntent(MonitorUiIntent.Refresh) }
        )

        // 断点来自官方 WindowSizeClass：窄窗口单栏可切发现/全市场榜单，宽窗口左栏指数+发现、右栏全市场榜单
        if (windowInfo.isCompactWidth) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    state.marketOverview?.let { overview ->
                        MarketIndicesCard(overview = overview)
                    }
                }
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MonitorFeedTab.entries.forEach { tab ->
                            FilterChip(
                                selected = state.activeFeedTab == tab,
                                onClick = { onIntent(MonitorUiIntent.SelectFeedTab(tab)) },
                                label = { Text(tab.label) }
                            )
                        }
                    }
                }

                if (state.activeFeedTab == MonitorFeedTab.EVENTS) {
                    items(state.events, key = { it.id }) { event ->
                        MarketEventCard(
                            event = event,
                            onCardClick = { onIntent(MonitorUiIntent.EventClicked(event.id)) },
                            onCreateTask = { onIntent(MonitorUiIntent.CreateTaskFromEvent(event.stockSymbol)) }
                        )
                    }
                } else {
                    item {
                        RankTypeFilterRow(
                            selectedRankType = state.selectedRankType,
                            onSelect = { onIntent(MonitorUiIntent.SelectRankType(it)) }
                        )
                    }
                    when {
                        state.isRankingLoading && state.rankingStocks.isEmpty() -> item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(160.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(28.dp))
                            }
                        }
                        state.rankingError != null && state.rankingStocks.isEmpty() -> item {
                            RankingErrorBlock(
                                message = state.rankingError,
                                onRetry = { onIntent(MonitorUiIntent.SelectRankType(state.selectedRankType)) }
                            )
                        }
                        else -> itemsIndexed(
                            items = state.rankingStocks,
                            key = { _, stock -> stock.secId.ifBlank { stock.symbol } }
                        ) { index, stock ->
                            MarketRankStockCard(
                                rank = index + 1,
                                stock = stock,
                                rankType = state.selectedRankType,
                                onClick = { onIntent(MonitorUiIntent.StockClicked(stock)) }
                            )
                        }
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Left Pane: Market Overview + AI Event Stream
                LazyColumn(
                    modifier = Modifier
                        .weight(0.48f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        state.marketOverview?.let { overview ->
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                MarketIndicesCard(overview = overview)
                                MarketBreadthCard(overview = overview)
                            }
                        }
                    }
                    item {
                        Text(
                            text = "AI 盯盘发现与规则触发",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    items(state.events, key = { it.id }) { event ->
                        MarketEventCard(
                            event = event,
                            onCardClick = { onIntent(MonitorUiIntent.EventClicked(event.id)) },
                            onCreateTask = { onIntent(MonitorUiIntent.CreateTaskFromEvent(event.stockSymbol)) }
                        )
                    }
                }

                // Right Pane: Full Market Real-time Rankings
                Column(
                    modifier = Modifier
                        .weight(0.52f)
                        .fillMaxHeight()
                ) {
                    Text(
                        text = "${state.selectedMarket.displayName}全市场实时榜单",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    RankTypeFilterRow(
                        selectedRankType = state.selectedRankType,
                        onSelect = { onIntent(MonitorUiIntent.SelectRankType(it)) }
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                    when {
                        state.isRankingLoading && state.rankingStocks.isEmpty() -> Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator()
                        }
                        state.rankingError != null && state.rankingStocks.isEmpty() -> RankingErrorBlock(
                            message = state.rankingError,
                            onRetry = { onIntent(MonitorUiIntent.SelectRankType(state.selectedRankType)) }
                        )
                        else -> LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            itemsIndexed(
                                items = state.rankingStocks,
                                key = { _, stock -> stock.secId.ifBlank { stock.symbol } }
                            ) { index, stock ->
                                MarketRankStockCard(
                                    rank = index + 1,
                                    stock = stock,
                                    rankType = state.selectedRankType,
                                    onClick = { onIntent(MonitorUiIntent.StockClicked(stock)) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MonitorHeader(
    selectedMarket: MarketType,
    connectionStatus: String,
    onMarketSelect: (MarketType) -> Unit,
    onSearchClick: () -> Unit,
    onRefresh: () -> Unit
) {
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
                        text = "市场盯盘",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(top = 2.dp)
                    ) {
                        Icon(
                            imageVector = AppIcons.CheckCircle,
                            contentDescription = null,
                            tint = SuccessGreen,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = connectionStatus,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onSearchClick) {
                        Icon(
                            imageVector = AppIcons.Search,
                            contentDescription = "搜索全市场股票",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    IconButton(onClick = onRefresh) {
                        Icon(
                            imageVector = AppIcons.Refresh,
                            contentDescription = "刷新",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            // Market Selector Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MarketType.entries.forEach { market ->
                    FilterChip(
                        selected = selectedMarket == market,
                        onClick = { onMarketSelect(market) },
                        label = { Text(market.displayName) }
                    )
                }
            }
        }
    }
}

@Composable
private fun RankTypeFilterRow(
    selectedRankType: MarketRankType,
    onSelect: (MarketRankType) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        MarketRankType.entries.forEach { type ->
            FilterChip(
                selected = selectedRankType == type,
                onClick = { onSelect(type) },
                label = { Text(type.label) }
            )
        }
    }
}

@Composable
private fun MarketRankStockCard(
    rank: Int,
    stock: Stock,
    rankType: MarketRankType,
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

    val focusMetric = when (rankType) {
        MarketRankType.TOP_GAINERS -> "成交额 ${String.format("%.2f亿", stock.turnover)}"
        MarketRankType.TOP_TURNOVER -> "成交额 ${String.format("%.2f亿", stock.turnover)}"
        MarketRankType.VOLUME_RATIO ->
            "量比 ${if (stock.volumeRatio.isNaN()) "—" else String.format("%.2f", stock.volumeRatio)}"
        MarketRankType.TURNOVER_RATE ->
            "换手 ${if (stock.turnoverRate.isNaN()) "—" else String.format("%.2f%%", stock.turnoverRate)}"
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(10.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Surface(
                    color = if (rank <= 3) BrandPrimary.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = rank.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (rank <= 3) BrandPrimary else MaterialTheme.colorScheme.outline,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = stock.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${stock.symbol} · $focusMetric",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                }
            }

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
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun RankingErrorBlock(message: String, onRetry: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(140.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "榜单加载失败：$message",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.outline
            )
            TextButton(onClick = onRetry) { Text("重试") }
        }
    }
}

@Composable
fun MarketIndicesCard(overview: MarketOverview) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "核心指数",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "更新时间 ${overview.lastUpdateTime}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                overview.indices.forEach { index ->
                    IndexColumnItem(
                        index = index,
                        isRedUp = overview.marketType.isRedUp(),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
fun IndexColumnItem(
    index: MarketIndex,
    isRedUp: Boolean,
    modifier: Modifier = Modifier
) {
    val isUp = index.changeRate >= 0
    val color: Color = if (isRedUp) {
        if (isUp) StockRedUp else StockGreenDown
    } else {
        if (isUp) StockGreenDown else StockRedUp
    }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = index.name,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = String.format("%.2f", index.current),
            style = PriceDisplayStyle,
            color = color
        )
        Text(
            text = (if (isUp) "+" else "") + String.format("%.2f%%", index.changeRate),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = color
        )
    }
}

@Composable
fun MarketBreadthCard(overview: MarketOverview) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = "全市场统计",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(text = "上涨家数: ${overview.upCount}", color = StockRedUp, style = MaterialTheme.typography.bodyMedium)
                Text(text = "平盘: ${overview.flatCount}", color = MaterialTheme.colorScheme.outline, style = MaterialTheme.typography.bodyMedium)
                Text(text = "下跌家数: ${overview.downCount}", color = StockGreenDown, style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "两市预估成交额: ${overview.totalTurnover}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline
            )
        }
    }
}

@Composable
fun MarketEventCard(
    event: MarketEvent,
    onCardClick: () -> Unit,
    onCreateTask: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onCardClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                EventTypeBadge(type = event.eventType)
                Text(
                    text = event.timestamp,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = event.stockName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = event.stockSymbol,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.outline
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = event.factSummary,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )

            Spacer(modifier = Modifier.height(6.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(AiAccentContainer.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
                    .padding(8.dp)
            ) {
                Column {
                    Text(
                        text = "AI 解读：${event.aiExplanation}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (event.dataSourceTime.isNotBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "依据行情时段: ${event.dataSourceTime} | 生成: ${event.analysisGeneratedTime}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onCreateTask,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Icon(imageVector = AppIcons.AddAlert, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(text = "设为监控", style = MaterialTheme.typography.labelSmall)
                }
                Spacer(modifier = Modifier.width(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable(onClick = onCardClick)
                ) {
                    Text(
                        text = "详情",
                        style = MaterialTheme.typography.labelSmall,
                        color = BrandPrimary,
                        fontWeight = FontWeight.Bold
                    )
                    Icon(
                        imageVector = AppIcons.KeyboardArrowRight,
                        contentDescription = null,
                        tint = BrandPrimary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun EventTypeBadge(type: EventType) {
    val bgColor: Color
    val textColor: Color
    when (type) {
        EventType.RULE_TRIGGER -> {
            bgColor = MaterialTheme.colorScheme.primaryContainer
            textColor = MaterialTheme.colorScheme.primary
        }
        EventType.AI_INSIGHT -> {
            bgColor = AiAccentContainer
            textColor = AiAccent
        }
        EventType.MARKET_ANOMALY -> {
            bgColor = Color(0xFFFFEBEE)
            textColor = StockRedUp
        }
        EventType.NEWS_EVENT -> {
            bgColor = Color(0xFFE8F0FE)
            textColor = BrandPrimary
        }
    }

    Surface(
        color = bgColor,
        shape = RoundedCornerShape(4.dp)
    ) {
        Text(
            text = type.label,
            color = textColor,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}
