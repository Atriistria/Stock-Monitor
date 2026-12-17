package com.atride.asm.feature.monitor.ui

import android.widget.Toast
import androidx.activity.compose.ReportDrawnWhen
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import com.atride.asm.R
import com.atride.asm.core.adaptive.AppWindowInfo
import com.atride.asm.core.format.MarketFormatters
import com.atride.asm.ui.i18n.isChineseUi
import com.atride.asm.ui.i18n.localizedLabel
import com.atride.asm.ui.i18n.tr
import com.atride.asm.ui.i18n.trRuntime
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
import com.atride.asm.ui.DevicePreviews
import com.atride.asm.ui.PreviewFixtures
import com.atride.asm.ui.StockMonitorAdaptiveThemePreview
import com.atride.asm.ui.StockMonitorPreview
import com.atride.asm.ui.ThemePreviews
import com.atride.asm.ui.component.FintechHairline
import com.atride.asm.ui.component.FintechSegmentedTabs
import com.atride.asm.ui.component.FintechShimmerRowSkeleton
import com.atride.asm.ui.component.FintechTableColumnHeader
import com.atride.asm.ui.component.MarketBoardTag
import com.atride.asm.ui.component.PercentChangePill
import com.atride.asm.ui.component.StockSearchDialog
import com.atride.asm.ui.component.TickFlashPriceText
import com.atride.asm.ui.component.fintechRowClickable
import com.atride.asm.ui.theme.AiAccent
import com.atride.asm.ui.theme.AiAccentContainer
import com.atride.asm.ui.theme.AppIcons
import com.atride.asm.ui.theme.BadgeTextStyle
import com.atride.asm.ui.theme.BrandPrimary
import com.atride.asm.ui.theme.BrandPrimaryContainer
import com.atride.asm.ui.theme.CodeTextStyle
import com.atride.asm.ui.theme.FintechTheme
import com.atride.asm.ui.theme.NumericStyle
import com.atride.asm.ui.theme.RowPriceStyle
import com.atride.asm.ui.theme.StockNameStyle
import com.atride.asm.ui.theme.WarningAmber
import org.koin.androidx.compose.koinViewModel
import java.util.Locale
import kotlin.math.abs

@Composable
fun MonitorScreen(
    viewModel: MonitorViewModel = koinViewModel(),
    onNavigateToDetail: (String) -> Unit = {},
    onNavigateToCreateTask: (String) -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val windowInfo = rememberAppWindowInfo()

    ReportDrawnWhen { state.marketOverview != null || state.events.isNotEmpty() }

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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MonitorContent(
    state: MonitorUiState,
    windowInfo: AppWindowInfo,
    onIntent: (MonitorUiIntent) -> Unit
) {
    val colors = FintechTheme.colors
    val eventsListState = rememberLazyListState()
    val rankingListState = rememberLazyListState()
    val fallbackStatus = remember(state.selectedMarket) {
        com.atride.asm.core.calendar.AShareTradingCalendar.marketSessionStatus(state.selectedMarket)
    }
    val effectiveIsOpen = state.marketOverview?.isMarketOpen ?: fallbackStatus.first
    val effectiveSessionLabel = state.marketOverview?.sessionLabel?.takeIf { it.isNotBlank() } ?: fallbackStatus.second

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bgCanvas)
    ) {
        MonitorTerminalHeader(
            selectedMarket = state.selectedMarket,
            isMarketOpen = effectiveIsOpen,
            sessionLabel = effectiveSessionLabel,
            onMarketSelect = { onIntent(MonitorUiIntent.SelectMarket(it)) },
            onSearchClick = { onIntent(MonitorUiIntent.OpenSearchDialog) },
            onRefresh = { onIntent(MonitorUiIntent.Refresh) }
        )

        if (windowInfo.isCompactWidth) {
            PullToRefreshBox(
                isRefreshing = state.isLoading || state.isRankingLoading,
                onRefresh = { onIntent(MonitorUiIntent.Refresh) },
                modifier = Modifier.fillMaxSize()
            ) {
                LazyColumn(
                    state = if (state.activeFeedTab == MonitorFeedTab.EVENTS) eventsListState else rankingListState,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("monitor_feed_list"),
                    contentPadding = PaddingValues(bottom = 16.dp)
                ) {
                state.marketOverview?.let { overview ->
                    item(key = "index_ticker_bar") {
                        IndexTickerBar(
                            overview = overview,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                        )
                    }
                }

                item(key = "feed_tabs") {
                    val eventsTabLabel = stringResource(R.string.monitor_tab_events)
                    val rankingTabLabel = stringResource(R.string.monitor_tab_ranking)
                    FintechSegmentedTabs(
                        items = MonitorFeedTab.entries,
                        selected = state.activeFeedTab,
                        labelOf = { tab ->
                            when (tab) {
                                MonitorFeedTab.EVENTS -> eventsTabLabel
                                MonitorFeedTab.RANKING -> rankingTabLabel
                            }
                        },
                        onSelect = { onIntent(MonitorUiIntent.SelectFeedTab(it)) },
                        tagOf = { "monitor_feed_${it.name.lowercase()}" }
                    )
                }

                if (state.activeFeedTab == MonitorFeedTab.EVENTS) {
                    if (state.events.isEmpty()) {
                        item(key = "events_empty") {
                            EmptyMonitorHint(stringResource(R.string.monitor_empty_events))
                        }
                    } else {
                        itemsIndexed(state.events, key = { _, it -> it.id }) { idx, event ->
                            FinancialWireEventRow(
                                event = event,
                                isLast = idx == state.events.lastIndex,
                                onRowClick = { onIntent(MonitorUiIntent.EventClicked(event.id)) },
                                onCreateTask = { onIntent(MonitorUiIntent.CreateTaskFromEvent(event.stockSymbol)) }
                            )
                        }
                    }
                } else {
                    item(key = "rank_filter") {
                        RankTypeFilterStrip(
                            selectedRankType = state.selectedRankType,
                            onSelect = { onIntent(MonitorUiIntent.SelectRankType(it)) }
                        )
                        FintechTableColumnHeader(
                            leftLabel = "${tr("名称", "Symbol")} / ${rankMetricHeaderLabel(state.selectedRankType)}",
                            priceLabel = tr("最新价", "Last"),
                            changeLabel = tr("涨跌幅", "Chg %")
                        )
                    }
                    when {
                        state.isRankingLoading && state.rankingStocks.isEmpty() -> item(key = "rank_shimmer") {
                            FintechShimmerRowSkeleton(rowCount = 8)
                        }
                        state.rankingError != null && state.rankingStocks.isEmpty() -> item(key = "rank_error") {
                            RankingErrorBlock(
                                message = state.rankingError,
                                onRetry = { onIntent(MonitorUiIntent.SelectRankType(state.selectedRankType)) }
                            )
                        }
                        else -> itemsIndexed(
                            items = state.rankingStocks,
                            key = { _, stock -> stock.secId.ifBlank { stock.symbol } }
                        ) { index, stock ->
                            MarketRankStockRow(
                                rank = index + 1,
                                stock = stock,
                                rankType = state.selectedRankType,
                                onClick = { onIntent(MonitorUiIntent.StockClicked(stock)) }
                            )
                            if (index < state.rankingStocks.lastIndex) {
                                FintechHairline(modifier = Modifier.padding(horizontal = 16.dp))
                            }
                        }
                    }
                }
            }
            }
        } else {
            // 宽屏双栏精密布局（无 Card 阴影，0.5.dp 纵向极细分割线分隔左右盘面）
            Row(modifier = Modifier.fillMaxSize()) {
                LazyColumn(
                    state = eventsListState,
                    modifier = Modifier
                        .weight(0.46f)
                        .fillMaxHeight(),
                    contentPadding = PaddingValues(bottom = 16.dp)
                ) {
                    state.marketOverview?.let { overview ->
                        item(key = "wide_index_bar") {
                            IndexTickerBar(
                                overview = overview,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                            )
                        }
                    }
                    item(key = "wide_events_title") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = tr("7×24 AI 盯盘电报", "24/7 AI Market Wire"),
                                style = StockNameStyle.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.textPrimary
                            )
                            Text(
                                text = tr("${state.events.size} 条", "${state.events.size}"),
                                style = CodeTextStyle,
                                color = colors.textMuted
                            )
                        }
                        FintechHairline()
                    }
                    itemsIndexed(state.events, key = { _, it -> it.id }) { idx, event ->
                        FinancialWireEventRow(
                            event = event,
                            isLast = idx == state.events.lastIndex,
                            onRowClick = { onIntent(MonitorUiIntent.EventClicked(event.id)) },
                            onCreateTask = { onIntent(MonitorUiIntent.CreateTaskFromEvent(event.stockSymbol)) }
                        )
                    }
                }

                VerticalDivider(thickness = 0.5.dp, color = colors.hairline)

                Column(
                    modifier = Modifier
                        .weight(0.54f)
                        .fillMaxHeight()
                ) {
                    RankTypeFilterStrip(
                        selectedRankType = state.selectedRankType,
                        onSelect = { onIntent(MonitorUiIntent.SelectRankType(it)) }
                    )
                    FintechTableColumnHeader(
                        leftLabel = "${state.selectedMarket.localizedLabel()} · ${rankMetricHeaderLabel(state.selectedRankType)}",
                        priceLabel = tr("最新价", "Last"),
                        changeLabel = tr("涨跌幅", "Chg %")
                    )

                    when {
                        state.isRankingLoading && state.rankingStocks.isEmpty() -> {
                            FintechShimmerRowSkeleton(rowCount = 8)
                        }
                        state.rankingError != null && state.rankingStocks.isEmpty() -> {
                            RankingErrorBlock(
                                message = state.rankingError,
                                onRetry = { onIntent(MonitorUiIntent.SelectRankType(state.selectedRankType)) }
                            )
                        }
                        else -> LazyColumn(
                            state = rankingListState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = 16.dp)
                        ) {
                            itemsIndexed(
                                items = state.rankingStocks,
                                key = { _, stock -> stock.secId.ifBlank { stock.symbol } }
                            ) { index, stock ->
                                MarketRankStockRow(
                                    rank = index + 1,
                                    stock = stock,
                                    rankType = state.selectedRankType,
                                    onClick = { onIntent(MonitorUiIntent.StockClicked(stock)) }
                                )
                                if (index < state.rankingStocks.lastIndex) {
                                    FintechHairline(modifier = Modifier.padding(horizontal = 16.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun rankMetricHeaderLabel(rankType: MarketRankType): String = when (rankType) {
    MarketRankType.TOP_GAINERS, MarketRankType.TOP_TURNOVER -> tr("成交额", "Turnover")
    MarketRankType.VOLUME_RATIO -> tr("量比", "Vol Ratio")
    MarketRankType.TURNOVER_RATE -> tr("换手率", "Turn %")
}

/**
 * 单行专业行情顶栏（富途 / 雪球极简范式）：
 * 左侧大字市场切换（A股 / 港股 / 美股），右侧紧凑状态灯 + 日夜切换 + 搜索 + 刷新，
 * 消灭多层叠加标题栏，把首屏黄金空间留给大盘指数与实时行情。
 */
@Composable
private fun MonitorTerminalHeader(
    selectedMarket: MarketType,
    isMarketOpen: Boolean,
    sessionLabel: String,
    onMarketSelect: (MarketType) -> Unit,
    onSearchClick: () -> Unit,
    onRefresh: () -> Unit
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
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                modifier = Modifier.fillMaxHeight()
            ) {
                MarketType.entries.forEach { market ->
                    val active = market == selectedMarket
                    val interactionSource = remember { MutableInteractionSource() }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxHeight()
                            .clickable(
                                interactionSource = interactionSource,
                                indication = null
                            ) { onMarketSelect(market) }
                    ) {
                        Spacer(modifier = Modifier.height(4.dp))
                        val marketLabel = when (market) {
                            MarketType.A_SHARE -> stringResource(R.string.market_a_share)
                            MarketType.HK_SHARE -> stringResource(R.string.market_hk_share)
                            MarketType.US_SHARE -> stringResource(R.string.market_us_share)
                        }
                        Text(
                            text = marketLabel,
                            style = NumericStyle.copy(
                                fontSize = if (active) 18.sp else 15.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = if (active) colors.textPrimary else colors.textMuted,
                            maxLines = 1
                        )
                        Box(
                            modifier = Modifier
                                .width(18.dp)
                                .height(2.5.dp)
                                .clip(RoundedCornerShape(1.5.dp))
                                .background(if (active) colors.stockUp else Color.Transparent)
                        )
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                val dotColor = when {
                    isMarketOpen -> colors.statusOk
                    sessionLabel == "午休" || sessionLabel == "盘前" || sessionLabel == "盘后" -> WarningAmber
                    else -> colors.textMuted
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(colors.bgSurface)
                        .border(0.5.dp, colors.hairline, RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                    Text(
                        text = if (isMarketOpen) stringResource(R.string.market_open) else stringResource(R.string.market_closed),
                        style = BadgeTextStyle.copy(fontSize = 9.sp),
                        color = if (isMarketOpen) colors.textPrimary else colors.textSecondary,
                        maxLines = 1
                    )
                }
                IconButton(onClick = onSearchClick, modifier = Modifier.size(38.dp)) {
                    Icon(
                        imageVector = AppIcons.Search,
                        contentDescription = stringResource(R.string.monitor_search_desc),
                        tint = colors.textPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(onClick = onRefresh, modifier = Modifier.size(38.dp)) {
                    Icon(
                        imageVector = AppIcons.Refresh,
                        contentDescription = tr("刷新", "Refresh"),
                        tint = colors.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
        FintechHairline()
    }
}

/**
 * DESIGN.md Section 4.A — 顶部大盘指数精简条 (Index Ticker Bar) + 涨跌分布温度条
 * 单一 BgSurface 微浮层圆角容器 (10.dp) + 0.5.dp 极细描边，三等分核心指数 + 0.5.dp 纵向分割线，零阴影。
 */
@Composable
private fun IndexTickerBar(
    overview: MarketOverview,
    modifier: Modifier = Modifier
) {
    val colors = FintechTheme.colors
    val isRedUp = colors.isRedUp
    val indices = overview.indices.take(3)
    val totalStocks = (overview.upCount + overview.flatCount + overview.downCount).coerceAtLeast(1)
    val upRatio = (overview.upCount.toFloat() / totalStocks).coerceIn(0.02f, 0.96f)
    val flatRatio = (overview.flatCount.toFloat() / totalStocks).coerceIn(0.01f, 0.2f)
    val downRatio = (overview.downCount.toFloat() / totalStocks).coerceIn(0.02f, 0.96f)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.bgSurface)
            .border(0.5.dp, colors.hairline, RoundedCornerShape(10.dp))
            .padding(vertical = 11.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically
        ) {
            indices.forEachIndexed { idx, index ->
                IndexTickerItem(
                    index = index,
                    isRedUp = isRedUp,
                    modifier = Modifier.weight(1f)
                )
                if (idx < indices.lastIndex) {
                    VerticalDivider(
                        thickness = 0.5.dp,
                        color = colors.hairline,
                        modifier = Modifier
                            .fillMaxHeight()
                            .padding(vertical = 3.dp)
                    )
                }
            }
        }

        // 视觉化涨跌家数分布条（一眼读取盘面温度）
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .height(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Box(
                modifier = Modifier
                    .weight(upRatio)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(if (isRedUp) colors.stockUp else colors.stockDown)
            )
            Box(
                modifier = Modifier
                    .weight(flatRatio)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(colors.stockFlat.copy(alpha = 0.45f))
            )
            Box(
                modifier = Modifier
                    .weight(downRatio)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(if (isRedUp) colors.stockDown else colors.stockUp)
            )
        }

        Spacer(modifier = Modifier.height(7.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.monitor_breadth_up, overview.upCount),
                    style = CodeTextStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                    color = if (isRedUp) colors.stockUp else colors.stockDown
                )
                Text(
                    text = stringResource(R.string.monitor_breadth_flat, overview.flatCount),
                    style = CodeTextStyle.copy(fontSize = 11.sp),
                    color = colors.textMuted
                )
                Text(
                    text = stringResource(R.string.monitor_breadth_down, overview.downCount),
                    style = CodeTextStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                    color = if (isRedUp) colors.stockDown else colors.stockUp
                )
            }
            Text(
                text = "${overview.totalTurnover} · ${overview.lastUpdateTime}",
                style = CodeTextStyle.copy(fontSize = 11.sp),
                color = colors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun IndexTickerItem(
    index: MarketIndex,
    isRedUp: Boolean,
    modifier: Modifier = Modifier
) {
    val colors = FintechTheme.colors
    val isFlat = abs(index.changeRate) < 0.005
    val isUp = index.changeRate > 0.0
    val semanticColor = when {
        isFlat -> colors.stockFlat
        isRedUp -> if (isUp) colors.stockUp else colors.stockDown
        else -> if (isUp) colors.stockDown else colors.stockUp
    }
    val deltaText = when {
        isFlat -> "0.00"
        index.changeAmount >= 0 -> String.format(Locale.US, "+%.2f", index.changeAmount)
        else -> String.format(Locale.US, "%.2f", index.changeAmount)
    }
    val pctText = when {
        isFlat -> "0.00%"
        isUp -> String.format(Locale.US, "+%.2f%%", index.changeRate)
        else -> String.format(Locale.US, "%.2f%%", index.changeRate)
    }

    Column(
        modifier = modifier.padding(horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = index.name,
            style = CodeTextStyle.copy(fontSize = 11.sp),
            color = colors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        TickFlashPriceText(
            price = index.current,
            formattedText = String.format(Locale.US, "%.2f", index.current),
            baseColor = semanticColor,
            isRedUp = isRedUp,
            style = NumericStyle.copy(
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.3).sp
            )
        )
        Text(
            text = "$deltaText  $pctText",
            style = NumericStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Medium),
            color = semanticColor.copy(alpha = 0.92f),
            maxLines = 1
        )
    }
}

@Composable
private fun RankTypeFilterStrip(
    selectedRankType: MarketRankType,
    onSelect: (MarketRankType) -> Unit
) {
    val colors = FintechTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        MarketRankType.entries.forEach { type ->
            val selected = selectedRankType == type
            val interactionSource = remember { MutableInteractionSource() }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .height(27.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(if (selected) colors.bgInteractive else Color.Transparent)
                    .then(
                        if (selected) Modifier.border(0.5.dp, colors.hairline, RoundedCornerShape(5.dp))
                        else Modifier
                    )
                    .clickable(
                        interactionSource = interactionSource,
                        indication = null
                    ) { onSelect(type) }
                    .padding(horizontal = 10.dp)
            ) {
                Text(
                    text = type.localizedLabel(),
                    style = NumericStyle.copy(
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                    ),
                    color = if (selected) colors.textPrimary else colors.textSecondary,
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * 扁平精密全市场榜单行（64.dp 固定高度、16.dp 水平留白、定宽右对齐价格 + 74.dp 涨跌幅胶囊、零阴影卡片）。
 */
@Composable
private fun MarketRankStockRow(
    rank: Int,
    stock: Stock,
    rankType: MarketRankType,
    onClick: () -> Unit
) {
    val colors = FintechTheme.colors
    val isRedUp = colors.isRedUp

    val isChinese = isChineseUi()
    val focusMetric = when (rankType) {
        MarketRankType.TOP_GAINERS, MarketRankType.TOP_TURNOVER ->
            if (isChinese) String.format(Locale.US, "额 %.2f亿", stock.turnover)
            else "Amt ${MarketFormatters.formatCompactAmount(stock.turnover * 1e8, false)}"
        MarketRankType.VOLUME_RATIO ->
            "${tr("量比", "VR")} ${if (stock.volumeRatio.isNaN()) "—" else String.format(Locale.US, "%.2f", stock.volumeRatio)}"
        MarketRankType.TURNOVER_RATE ->
            "${tr("换手", "TR")} ${if (stock.turnoverRate.isNaN()) "—" else String.format(Locale.US, "%.2f%%", stock.turnoverRate)}"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
            .fintechRowClickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = String.format(Locale.US, "%02d", rank),
            style = NumericStyle.copy(
                fontSize = 11.sp,
                fontWeight = if (rank <= 3) FontWeight.Bold else FontWeight.Normal
            ),
            color = if (rank <= 3) WarningAmber else colors.textMuted,
            modifier = Modifier.width(22.dp)
        )

        Column(
            modifier = Modifier.weight(1.25f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = stock.name,
                style = StockNameStyle,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                MarketBoardTag(symbol = stock.symbol, market = stock.market)
                Text(
                    text = stock.symbol,
                    style = CodeTextStyle,
                    color = colors.textSecondary,
                    maxLines = 1
                )
                Text(
                    text = focusMetric,
                    style = CodeTextStyle.copy(fontSize = 11.sp),
                    color = colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(modifier = Modifier.width(8.dp))

        TickFlashPriceText(
            price = stock.currentPrice,
            formattedText = String.format(Locale.US, "%.2f", stock.currentPrice),
            baseColor = colors.textPrimary,
            isRedUp = isRedUp,
            style = RowPriceStyle,
            textAlign = TextAlign.End,
            modifier = Modifier.width(68.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        PercentChangePill(
            changeRatePct = stock.changeRate,
            isRedUp = isRedUp
        )
    }
}

@Composable
private fun RankingErrorBlock(message: String, onRetry: () -> Unit) {
    val colors = FintechTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = tr("榜单加载失败：$message", "Failed to load movers: $message"),
            style = CodeTextStyle,
            color = colors.textSecondary
        )
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(colors.bgInteractive)
                .border(0.5.dp, colors.hairline, RoundedCornerShape(6.dp))
                .clickable(onClick = onRetry)
                .padding(horizontal = 16.dp, vertical = 7.dp)
        ) {
            Text(
                text = tr("重新加载", "Retry"),
                style = CodeTextStyle.copy(fontWeight = FontWeight.Medium),
                color = colors.textPrimary
            )
        }
    }
}

@Composable
private fun EmptyMonitorHint(text: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 48.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = CodeTextStyle,
            color = FintechTheme.colors.textMuted
        )
    }
}

/**
 * 7×24 财经电报时间轴行（财联社 / 富途要闻极简范式）：
 * 左侧固定时间轴轨道（时间戳 + 语义状态圆点 + 0.5.dp 极细竖线），
 * 右侧标的标签 + 事实标题 + 2.dp 竖轨 AI 解读，完全摆脱传统安卓卡片感。
 */
@Composable
private fun FinancialWireEventRow(
    event: MarketEvent,
    isLast: Boolean,
    onRowClick: () -> Unit,
    onCreateTask: () -> Unit
) {
    val colors = FintechTheme.colors
    val dotColor = when (event.eventType) {
        EventType.MARKET_ANOMALY -> colors.stockUp
        EventType.AI_INSIGHT -> AiAccent
        EventType.RULE_TRIGGER -> WarningAmber
        EventType.NEWS_EVENT -> BrandPrimary
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .fintechRowClickable(onClick = onRowClick)
            .padding(horizontal = 16.dp)
    ) {
        // 左侧 7×24 时间轴轨道
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .width(42.dp)
                .fillMaxHeight()
                .padding(top = 14.dp)
        ) {
            Text(
                text = formatWireTimeLabel(event.timestamp, isChineseUi()),
                style = CodeTextStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                color = colors.textMuted,
                maxLines = 1
            )
            Spacer(modifier = Modifier.height(6.dp))
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            if (!isLast) {
                Box(
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .width(0.5.dp)
                        .weight(1f)
                        .background(colors.hairline)
                )
            }
        }

        Spacer(modifier = Modifier.width(8.dp))

        // 右侧电报正文
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(top = 12.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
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
                    EventTypeBadge(type = event.eventType)
                    MarketBoardTag(symbol = event.stockSymbol)
                    Text(
                        text = event.stockName,
                        style = StockNameStyle.copy(fontSize = 14.sp),
                        color = colors.textPrimary,
                        maxLines = 1
                    )
                    Text(
                        text = event.stockSymbol,
                        style = CodeTextStyle.copy(fontSize = 11.sp),
                        color = colors.textMuted,
                        maxLines = 1
                    )
                }
            }

            Text(
                text = event.factSummary,
                style = NumericStyle.copy(
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 20.sp
                ),
                color = colors.textPrimary
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .clip(RoundedCornerShape(6.dp))
                    .background(colors.bgSurface)
                    .border(0.5.dp, colors.hairline, RoundedCornerShape(6.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .width(2.dp)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(1.dp))
                        .background(AiAccent)
                )
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = event.aiExplanation,
                        style = NumericStyle.copy(fontSize = 12.sp, lineHeight = 17.sp),
                        color = colors.textSecondary
                    )
                    if (event.dataSourceTime.isNotBlank()) {
                        Text(
                            text = tr(
                                "行情 ${event.dataSourceTime} · AI ${event.analysisGeneratedTime}",
                                "Quote ${event.dataSourceTime} · AI ${event.analysisGeneratedTime}"
                            ),
                            style = CodeTextStyle.copy(fontSize = 10.sp),
                            color = colors.textMuted
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(colors.bgInteractive)
                        .clickable(onClick = onCreateTask)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Icon(
                        imageVector = AppIcons.AddAlert,
                        contentDescription = null,
                        tint = colors.textSecondary,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = tr("设为监控", "Alert"),
                        style = BadgeTextStyle.copy(fontSize = 10.sp),
                        color = colors.textPrimary
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable(onClick = onRowClick)
                ) {
                    Text(
                        text = tr("盘口详情", "Chart & Detail"),
                        style = BadgeTextStyle.copy(fontSize = 11.sp),
                        color = BrandPrimary
                    )
                    Icon(
                        imageVector = AppIcons.KeyboardArrowRight,
                        contentDescription = null,
                        tint = BrandPrimary,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }

            if (!isLast) {
                Spacer(modifier = Modifier.height(2.dp))
                FintechHairline()
            }
        }
    }
}

private val WIRE_TIME_HH_MM_REGEX = Regex("""(\d{2}:\d{2})(?::\d{2})?""")

/**
 * 将电报时间戳统一格式化为 HH:mm：
 * - "15:40:15" / "2026-12-07 15:40:15" -> "15:40"（避免 takeLast(5) 错截成 "40:15" 分:秒）
 * - "14:52" -> "14:52"
 * - "最新" / "待刷新" -> 原样展示
 */
internal fun formatWireTimeLabel(
    raw: String,
    isChinese: Boolean = MarketFormatters.isChineseLocale()
): String {
    val trimmed = raw.trim()
    if (trimmed.isBlank()) return if (isChinese) "最新" else "Live"
    return WIRE_TIME_HH_MM_REGEX.find(trimmed)?.groupValues?.getOrNull(1)
        ?: trimmed.take(5)
}

@Composable
private fun EventTypeBadge(type: EventType) {
    val colors = FintechTheme.colors
    val (bgColor, textColor) = when (type) {
        EventType.RULE_TRIGGER -> Color(0x24F5A623) to WarningAmber
        EventType.AI_INSIGHT -> AiAccentContainer to AiAccent
        EventType.MARKET_ANOMALY -> colors.stockUpPillBg to colors.stockUp
        EventType.NEWS_EVENT -> BrandPrimaryContainer to BrandPrimary
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .clip(RoundedCornerShape(3.dp))
            .background(bgColor)
            .padding(horizontal = 5.dp, vertical = 2.dp)
    ) {
        Text(
            text = type.localizedLabel(),
            color = textColor,
            style = BadgeTextStyle.copy(fontSize = 10.sp)
        )
    }
}

@DevicePreviews
@Composable
private fun MonitorScreenDevicePreview() {
    StockMonitorPreview {
        MonitorContent(
            state = PreviewFixtures.monitorState,
            windowInfo = rememberAppWindowInfo(),
            onIntent = {}
        )
    }
}

@ThemePreviews
@Composable
private fun MonitorScreenThemePreview() {
    StockMonitorAdaptiveThemePreview {
        MonitorContent(
            state = PreviewFixtures.monitorState,
            windowInfo = rememberAppWindowInfo(),
            onIntent = {}
        )
    }
}

@ThemePreviews
@Composable
private fun MonitorRankingTabPreview() {
    StockMonitorAdaptiveThemePreview {
        MonitorContent(
            state = PreviewFixtures.monitorState.copy(activeFeedTab = MonitorFeedTab.RANKING),
            windowInfo = rememberAppWindowInfo(),
            onIntent = {}
        )
    }
}
