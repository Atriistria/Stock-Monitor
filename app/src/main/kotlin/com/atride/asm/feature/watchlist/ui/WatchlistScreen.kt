package com.atride.asm.feature.watchlist.ui

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import com.atride.asm.R
import com.atride.asm.core.adaptive.AppWindowInfo
import com.atride.asm.core.adaptive.rememberAppWindowInfo
import com.atride.asm.core.model.AnnouncementRiskLevel
import com.atride.asm.core.model.Stock
import com.atride.asm.core.model.StockDecision
import com.atride.asm.feature.watchlist.WatchlistViewModel
import com.atride.asm.feature.watchlist.model.AnnouncementRiskBadge
import com.atride.asm.feature.watchlist.model.RadarSignalFilter
import com.atride.asm.feature.watchlist.model.RadarSignalStats
import com.atride.asm.feature.watchlist.model.WatchlistSortMode
import com.atride.asm.feature.watchlist.model.WatchlistUiEffect
import com.atride.asm.feature.watchlist.model.WatchlistUiIntent
import com.atride.asm.feature.watchlist.model.WatchlistUiState
import com.atride.asm.ui.DevicePreviews
import com.atride.asm.ui.PreviewFixtures
import com.atride.asm.ui.StockMonitorAdaptiveThemePreview
import com.atride.asm.ui.StockMonitorPreview
import com.atride.asm.ui.ThemePreviews
import com.atride.asm.ui.chart.SparklineChart
import com.atride.asm.ui.component.DataStatusPill
import com.atride.asm.ui.component.DecisionActionPill
import com.atride.asm.ui.component.FintechHairline
import com.atride.asm.ui.component.FintechSegmentedTabs
import com.atride.asm.ui.component.FintechShimmerRowSkeleton
import com.atride.asm.ui.component.FintechTableColumnHeader
import com.atride.asm.ui.component.MarketBoardTag
import com.atride.asm.ui.component.PercentChangePill
import com.atride.asm.ui.component.StockSearchDialog
import com.atride.asm.ui.component.TickFlashPriceText
import com.atride.asm.ui.component.fintechRowClickable
import com.atride.asm.core.format.MarketFormatters
import com.atride.asm.ui.i18n.isChineseUi
import com.atride.asm.ui.i18n.localizedWatchlistGroup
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
import kotlin.math.abs

@Composable
fun WatchlistScreen(
    viewModel: WatchlistViewModel = koinViewModel(),
    onNavigateToDetail: (String) -> Unit = {},
    onNavigateToAskAi: (String) -> Unit = {},
    onNavigateToCreateTask: (String) -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val windowInfo = rememberAppWindowInfo()

    LaunchedEffect(viewModel) {
        viewModel.effect.collect { effect ->
            when (effect) {
                is WatchlistUiEffect.NavigateToDetail -> onNavigateToDetail(effect.symbol)
                is WatchlistUiEffect.NavigateToAskAi -> onNavigateToAskAi(effect.symbol)
                is WatchlistUiEffect.NavigateToCreateTask -> onNavigateToCreateTask(effect.symbol)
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WatchlistContent(
    state: WatchlistUiState,
    windowInfo: AppWindowInfo,
    onIntent: (WatchlistUiIntent) -> Unit
) {
    val colors = FintechTheme.colors
    val watchlistListState = rememberLazyListState()
    var actionTargetSymbol by rememberSaveable { mutableStateOf<String?>(null) }
    val actionTargetStock = remember(actionTargetSymbol, state.stocks) {
        actionTargetSymbol?.let { sym -> state.stocks.firstOrNull { it.symbol == sym } }
    }

    val colSymbol = stringResource(R.string.table_col_name_code)
    val colPrice = stringResource(R.string.table_col_price)
    val colChange = stringResource(R.string.table_col_change)
    val leftHeaderLabel = if (state.sortMode == WatchlistSortMode.RISK_FIRST) "$colSymbol ↓" else colSymbol
    val priceHeaderLabel = when (state.sortMode) {
        WatchlistSortMode.PRICE_DESC -> "$colPrice ↓"
        WatchlistSortMode.PRICE_ASC -> "$colPrice ↑"
        else -> colPrice
    }
    val changeHeaderLabel = when (state.sortMode) {
        WatchlistSortMode.CHANGE_DESC -> "$colChange ↓"
        WatchlistSortMode.CHANGE_ASC -> "$colChange ↑"
        else -> colChange
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bgCanvas)
    ) {
        WatchlistTerminalHeader(
            stockCount = state.stocks.size,
            availableGroups = state.availableGroups,
            selectedGroup = state.selectedGroup,
            isRunningRadar = state.isRunningRadarAnalysis,
            onSelectGroup = { onIntent(WatchlistUiIntent.SelectGroup(it)) },
            onRunRadar = { onIntent(WatchlistUiIntent.RunDailyRadarAnalysis) },
            onOpenSearch = { onIntent(WatchlistUiIntent.OpenSearchDialog) },
            onRefresh = { onIntent(WatchlistUiIntent.Refresh) }
        )

        // 紧凑 AI 雷达信号总览条（兼具筛选功能，替代原有双排臃肿 FilterChip 与大块卡片）
        RadarStatsStrip(
            stats = state.radarStats,
            selectedFilter = state.selectedSignalFilter,
            onFilterClick = { onIntent(WatchlistUiIntent.SelectSignalFilter(it)) },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
        )

        val bannerText = state.radarProgressText ?: state.lastRadarRunMessage
        if (!bannerText.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(if (state.isRunningRadarAnalysis) AiAccent else colors.textMuted)
                )
                Text(
                    text = bannerText,
                    style = CodeTextStyle.copy(fontSize = 11.sp),
                    color = if (state.isRunningRadarAnalysis) AiAccent else colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (windowInfo.isCompactWidth) {
            FintechTableColumnHeader(
                leftLabel = leftHeaderLabel,
                middleLabel = stringResource(R.string.table_col_trend),
                priceLabel = priceHeaderLabel,
                changeLabel = changeHeaderLabel,
                onLeftClick = { onIntent(WatchlistUiIntent.ToggleRiskSort) },
                onPriceClick = { onIntent(WatchlistUiIntent.CyclePriceSort) },
                onChangeClick = { onIntent(WatchlistUiIntent.CycleChangeSort) },
                leftActive = state.sortMode == WatchlistSortMode.RISK_FIRST,
                priceActive = state.sortMode == WatchlistSortMode.PRICE_DESC || state.sortMode == WatchlistSortMode.PRICE_ASC,
                changeActive = state.sortMode == WatchlistSortMode.CHANGE_DESC || state.sortMode == WatchlistSortMode.CHANGE_ASC
            )

            PullToRefreshBox(
                isRefreshing = state.isLoading,
                onRefresh = { onIntent(WatchlistUiIntent.Refresh) },
                modifier = Modifier.fillMaxSize()
            ) {
                when {
                    state.isLoading && state.stocks.isEmpty() -> {
                        FintechShimmerRowSkeleton(rowCount = 7)
                    }
                    state.stocks.isEmpty() -> {
                        EmptyWatchlistBlock(
                            isFiltered = state.selectedSignalFilter != RadarSignalFilter.ALL || state.selectedGroup != "全部",
                            onClearFilter = {
                                onIntent(WatchlistUiIntent.SelectSignalFilter(RadarSignalFilter.ALL))
                                onIntent(WatchlistUiIntent.SelectGroup("全部"))
                            },
                            onOpenSearch = { onIntent(WatchlistUiIntent.OpenSearchDialog) }
                        )
                    }
                    else -> {
                        LazyColumn(
                            state = watchlistListState,
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("watchlist_list"),
                            contentPadding = PaddingValues(bottom = 16.dp)
                        ) {
                            itemsIndexed(state.stocks, key = { _, stock -> stock.symbol }) { idx, stock ->
                                GoldenWatchlistRow(
                                    stock = stock,
                                    decision = state.latestDecisions[stock.symbol],
                                    announcementRisk = state.announcementRisks[stock.symbol],
                                    isPinned = stock.symbol in state.pinnedSymbols,
                                    isSelected = false,
                                    onClick = { onIntent(WatchlistUiIntent.StockClicked(stock.symbol)) },
                                    onLongClick = { actionTargetSymbol = stock.symbol }
                                )
                                if (idx < state.stocks.lastIndex) {
                                    FintechHairline(modifier = Modifier.padding(horizontal = 16.dp))
                                }
                            }
                        }
                    }
                }
            }
        } else {
            FintechHairline()
            Row(modifier = Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier
                        .weight(0.5f)
                        .fillMaxHeight()
                ) {
                    FintechTableColumnHeader(
                        leftLabel = leftHeaderLabel,
                        middleLabel = tr("日内走势", "Intraday"),
                        priceLabel = priceHeaderLabel,
                        changeLabel = changeHeaderLabel,
                        onLeftClick = { onIntent(WatchlistUiIntent.ToggleRiskSort) },
                        onPriceClick = { onIntent(WatchlistUiIntent.CyclePriceSort) },
                        onChangeClick = { onIntent(WatchlistUiIntent.CycleChangeSort) },
                        leftActive = state.sortMode == WatchlistSortMode.RISK_FIRST,
                        priceActive = state.sortMode == WatchlistSortMode.PRICE_DESC || state.sortMode == WatchlistSortMode.PRICE_ASC,
                        changeActive = state.sortMode == WatchlistSortMode.CHANGE_DESC || state.sortMode == WatchlistSortMode.CHANGE_ASC
                    )
                    LazyColumn(
                        state = watchlistListState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 16.dp)
                    ) {
                        itemsIndexed(state.stocks, key = { _, stock -> stock.symbol }) { idx, stock ->
                            GoldenWatchlistRow(
                                stock = stock,
                                decision = state.latestDecisions[stock.symbol],
                                announcementRisk = state.announcementRisks[stock.symbol],
                                isPinned = stock.symbol in state.pinnedSymbols,
                                isSelected = state.selectedStock?.symbol == stock.symbol,
                                onClick = { onIntent(WatchlistUiIntent.SelectStock(stock)) },
                                onLongClick = { actionTargetSymbol = stock.symbol }
                            )
                            if (idx < state.stocks.lastIndex) {
                                FintechHairline(modifier = Modifier.padding(horizontal = 16.dp))
                            }
                        }
                    }
                }

                VerticalDivider(thickness = 0.5.dp, color = colors.hairline)

                Box(
                    modifier = Modifier
                        .weight(0.5f)
                        .fillMaxHeight()
                ) {
                    state.selectedStock?.let { stock ->
                        StockQuickDetailPane(
                            stock = stock,
                            decision = state.latestDecisions[stock.symbol],
                            onOpenFullDetail = { onIntent(WatchlistUiIntent.StockClicked(stock.symbol)) }
                        )
                    } ?: Text(
                        text = tr("选择左侧自选标的查看盘口速览", "Select a stock on the left for quick overview"),
                        style = CodeTextStyle,
                        color = colors.textMuted,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
            }
        }
    }

    actionTargetStock?.let { target ->
        val isPinned = target.symbol in state.pinnedSymbols
        WatchlistStockActionDialog(
            stock = target,
            isPinned = isPinned,
            onTogglePin = {
                actionTargetSymbol = null
                onIntent(WatchlistUiIntent.TogglePin(target.symbol))
            },
            onAskAi = {
                actionTargetSymbol = null
                onIntent(WatchlistUiIntent.AskAi(target.symbol))
            },
            onCreateTask = {
                actionTargetSymbol = null
                onIntent(WatchlistUiIntent.CreateTask(target.symbol))
            },
            onRemove = {
                actionTargetSymbol = null
                onIntent(WatchlistUiIntent.RemoveStock(target.symbol))
            },
            onDismiss = { actionTargetSymbol = null }
        )
    }
}

@Composable
private fun WatchlistTerminalHeader(
    stockCount: Int,
    availableGroups: List<String>,
    selectedGroup: String,
    isRunningRadar: Boolean,
    onSelectGroup: (String) -> Unit,
    onRunRadar: () -> Unit,
    onOpenSearch: () -> Unit,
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
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.watchlist_title),
                    style = ScreenTitleStyle,
                    color = colors.textPrimary
                )
                Text(
                    text = "($stockCount)",
                    style = CodeTextStyle.copy(fontSize = 12.sp),
                    color = colors.textMuted,
                    modifier = Modifier.padding(bottom = 2.dp)
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (isRunningRadar) AiAccentContainer else colors.bgSurface)
                        .border(
                            width = 0.5.dp,
                            color = if (isRunningRadar) AiAccent.copy(alpha = 0.55f) else colors.hairline,
                            shape = RoundedCornerShape(6.dp)
                        )
                        .clickable(enabled = !isRunningRadar, onClick = onRunRadar)
                        .padding(horizontal = 9.dp, vertical = 5.dp)
                ) {
                    if (isRunningRadar) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(AiAccent)
                        )
                    } else {
                        Icon(
                            imageVector = AppIcons.AutoAwesome,
                            contentDescription = tr("运行 AI 雷达", "Run AI Radar"),
                            tint = AiAccent,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                    Text(
                        text = if (isRunningRadar) tr("雷达分析中", "Scanning…") else tr("AI 雷达", "AI Radar"),
                        style = BadgeTextStyle.copy(fontSize = 11.sp),
                        color = if (isRunningRadar) AiAccent else colors.textPrimary
                    )
                }

                IconButton(onClick = onOpenSearch, modifier = Modifier.size(38.dp)) {
                    Icon(
                        imageVector = AppIcons.Add,
                        contentDescription = tr("搜索添加股票", "Add stock"),
                        tint = colors.textPrimary,
                        modifier = Modifier.size(21.dp)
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

        if (availableGroups.size > 1) {
            val groupLabels = availableGroups.associateWith { localizedWatchlistGroup(it) }
            FintechSegmentedTabs(
                items = availableGroups,
                selected = selectedGroup,
                labelOf = { groupLabels[it] ?: it },
                onSelect = onSelectGroup
            )
        } else {
            FintechHairline()
        }
    }
}

/**
 * 单一精简 AI 雷达信号条（0.5.dp 描边 + 0.5.dp 竖线等分，点击即可按信号过滤，零阴影）。
 */
@Composable
private fun RadarStatsStrip(
    stats: RadarSignalStats,
    selectedFilter: RadarSignalFilter,
    onFilterClick: (RadarSignalFilter) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = FintechTheme.colors
    val cells = listOf(
        Triple(tr("买入", "Buy"), stats.buyCount, RadarSignalFilter.BUY to colors.quoteGainColor),
        Triple(tr("持有", "Hold"), stats.holdCount, RadarSignalFilter.HOLD to AiAccent),
        Triple(tr("减/卖", "Sell"), stats.sellOrReduceCount, RadarSignalFilter.SELL_OR_REDUCE to colors.quoteLossColor),
        Triple(tr("观望", "Watch"), stats.watchCount, RadarSignalFilter.WATCH to colors.textSecondary),
        Triple(tr("待补", "N/A"), stats.insufficientCount, RadarSignalFilter.INSUFFICIENT_DATA to WarningAmber)
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clip(RoundedCornerShape(8.dp))
            .background(colors.bgSurface)
            .border(0.5.dp, colors.hairline, RoundedCornerShape(8.dp)),
        verticalAlignment = Alignment.CenterVertically
    ) {
        cells.forEachIndexed { idx, (label, count, pair) ->
            val (filter, accent) = pair
            val selected = selectedFilter == filter
            val interactionSource = remember { MutableInteractionSource() }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .weight(1f)
                    .background(if (selected) accent.copy(alpha = 0.14f) else Color.Transparent)
                    .clickable(
                        interactionSource = interactionSource,
                        indication = null
                    ) {
                        onFilterClick(if (selected) RadarSignalFilter.ALL else filter)
                    }
                    .padding(top = 7.dp, bottom = 5.dp)
            ) {
                Text(
                    text = count.toString(),
                    style = NumericStyle.copy(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = if (count > 0 || selected) accent else colors.textMuted,
                    maxLines = 1
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = label,
                    style = BadgeTextStyle.copy(
                        fontSize = 10.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                    ),
                    color = if (selected) colors.textPrimary else colors.textSecondary,
                    maxLines = 1
                )
                Spacer(modifier = Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .width(14.dp)
                        .height(1.5.dp)
                        .clip(RoundedCornerShape(1.dp))
                        .background(if (selected) accent else Color.Transparent)
                )
            }

            if (idx < cells.lastIndex) {
                VerticalDivider(
                    thickness = 0.5.dp,
                    color = colors.hairline,
                    modifier = Modifier
                        .fillMaxHeight()
                        .padding(vertical = 8.dp)
                )
            }
        }
    }
}

/**
 * DESIGN.md Section 4.B — 黄金自选股列表行 (The Golden Watchlist Row)
 * 严禁 Card 阴影包裹；固定 64.dp 核心行高 + 16.dp 水平留白；
 * 左侧(名称 + 板块标/代码) | 中间(64.dp × 28.dp 迷你分时) | 右侧(跳价数字 + 74.dp × 30.dp 涨跌幅胶囊)。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GoldenWatchlistRow(
    stock: Stock,
    decision: StockDecision?,
    isSelected: Boolean,
    onClick: () -> Unit,
    announcementRisk: AnnouncementRiskBadge? = null,
    isPinned: Boolean = false,
    onLongClick: (() -> Unit)? = null
) {
    val colors = FintechTheme.colors
    val isRedUp = colors.isRedUp
    val isFlat = abs(stock.changeRate) < 0.005
    val isUp = stock.changeRate > 0.0
    val trendColor = when {
        isFlat -> colors.stockFlat
        isRedUp -> if (isUp) colors.stockUp else colors.stockDown
        else -> if (isUp) colors.stockDown else colors.stockUp
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("watchlist_row_${stock.symbol}")
            .background(if (isSelected) colors.bgInteractive else Color.Transparent)
            .then(
                if (onLongClick != null) {
                    Modifier.combinedClickable(
                        onClick = onClick,
                        onLongClick = onLongClick
                    )
                } else {
                    Modifier.fintechRowClickable(onClick = onClick)
                }
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left: Name + Board Tag + Symbol
            Column(
                modifier = Modifier.weight(1.25f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    if (isPinned) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(3.dp))
                                .background(BrandPrimary.copy(alpha = 0.16f))
                                .padding(horizontal = 4.dp, vertical = 1.dp)
                        ) {
                            Text(
                                text = tr("顶", "PIN"),
                                style = BadgeTextStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.SemiBold),
                                color = BrandPrimary
                            )
                        }
                    }
                    Text(
                        text = stock.name,
                        style = StockNameStyle,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (stock.hasNewAiEvent && decision == null) {
                        Box(
                            modifier = Modifier
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(AiAccent)
                        )
                    }
                    if (stock.isMonitored) {
                        Icon(
                            imageVector = AppIcons.NotificationsActive,
                            contentDescription = tr("监控中", "Monitored"),
                            tint = BrandPrimary,
                            modifier = Modifier.size(11.dp)
                        )
                    }
                }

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
                    if (announcementRisk != null) {
                        val isFatal = announcementRisk.level == AnnouncementRiskLevel.FATAL
                        val badgeFg = if (isFatal) colors.stockUp else WarningAmber
                        val badgeBg = if (isFatal) colors.stockUpPillBg else Color(0x24F5A623)
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(3.dp))
                                .background(badgeBg)
                                .padding(horizontal = 4.dp, vertical = 1.dp)
                        ) {
                            Text(
                                text = announcementRisk.tag,
                                style = BadgeTextStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.SemiBold),
                                color = badgeFg,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // Middle: 64.dp × 28.dp Sparkline (固定占位，避免无分时数据时列错位)
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .width(64.dp)
                    .height(28.dp)
            ) {
                if (stock.sparklinePoints.size >= 2) {
                    SparklineChart(
                        points = stock.sparklinePoints,
                        preClose = stock.preClose.toFloat(),
                        lineColor = trendColor,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    FintechHairline(
                        modifier = Modifier.width(36.dp),
                        color = colors.textMuted.copy(alpha = 0.35f)
                    )
                }
            }

            Spacer(modifier = Modifier.width(10.dp))

            // Right: Tabular Price + Fixed 74.dp × 30.dp Percent Pill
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

        // 若有 AI 日线雷达信号，仅追加单行紧凑情报条（保持扁平无卡片嵌套）
        if (decision != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                DecisionActionPill(decision.action)
                Text(
                    text = decision.summary,
                    style = NumericStyle.copy(fontSize = 11.sp),
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = decision.decisionDate.takeLast(5),
                    style = CodeTextStyle.copy(fontSize = 10.sp),
                    color = colors.textMuted,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun EmptyWatchlistBlock(
    isFiltered: Boolean,
    onClearFilter: () -> Unit,
    onOpenSearch: () -> Unit
) {
    val colors = FintechTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = if (isFiltered) {
                tr("当前筛选条件下暂无匹配的自选标的", "No watched stocks match the current filter")
            } else {
                tr("还没有添加自选股", "Your watchlist is empty")
            },
            style = CodeTextStyle,
            color = colors.textMuted
        )
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(colors.bgSurface)
                .border(0.5.dp, colors.hairline, RoundedCornerShape(6.dp))
                .clickable(onClick = if (isFiltered) onClearFilter else onOpenSearch)
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Text(
                text = if (isFiltered) tr("显示全部自选", "Show All") else tr("搜索添加股票", "Search & Add Stock"),
                style = CodeTextStyle.copy(fontWeight = FontWeight.Medium),
                color = colors.textPrimary
            )
        }
    }
}

@Composable
private fun StockQuickDetailPane(
    stock: Stock,
    decision: StockDecision?,
    onOpenFullDetail: () -> Unit
) {
    val colors = FintechTheme.colors
    val isRedUp = colors.isRedUp
    val isUp = stock.changeRate >= 0
    val trendColor = if (isRedUp) {
        if (isUp) colors.stockUp else colors.stockDown
    } else {
        if (isUp) colors.stockDown else colors.stockUp
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bgCanvas)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = stock.name,
                    style = ScreenTitleStyle,
                    color = colors.textPrimary
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MarketBoardTag(symbol = stock.symbol, market = stock.market)
                    Text(
                        text = "${stock.symbol} · ${stock.dataTime.ifBlank { "—" }}",
                        style = CodeTextStyle,
                        color = colors.textSecondary
                    )
                }
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(colors.bgSurface)
                    .border(0.5.dp, colors.hairline, RoundedCornerShape(6.dp))
                    .clickable(onClick = onOpenFullDetail)
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text(
                    text = tr("完整图表 ›", "Full Chart ›"),
                    color = BrandPrimary,
                    style = BadgeTextStyle.copy(fontSize = 11.sp)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = String.format(Locale.US, "%.2f", stock.currentPrice),
                style = HeroPriceStyle.copy(fontSize = 28.sp),
                color = trendColor
            )
            PercentChangePill(changeRatePct = stock.changeRate, isRedUp = isRedUp)
        }

        FintechHairline()

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            val isChinese = isChineseUi()
            QuickMetricCell(tr("成交额", "Turnover"), MarketFormatters.formatCompactAmount(stock.turnover * 1e8, isChinese))
            QuickMetricCell(tr("最高", "High"), if (stock.highPrice.isNaN()) "—" else String.format(Locale.US, "%.2f", stock.highPrice))
            QuickMetricCell(tr("最低", "Low"), if (stock.lowPrice.isNaN()) "—" else String.format(Locale.US, "%.2f", stock.lowPrice))
            QuickMetricCell(tr("换手", "Turn %"), if (stock.turnoverRate.isNaN()) "—" else String.format(Locale.US, "%.2f%%", stock.turnoverRate))
        }

        if (stock.sparklinePoints.size >= 2) {
            SparklineChart(
                points = stock.sparklinePoints,
                preClose = stock.preClose.toFloat(),
                lineColor = trendColor,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(76.dp)
            )
        }

        if (decision != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.bgSurface)
                    .border(0.5.dp, colors.hairline, RoundedCornerShape(8.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    DecisionActionPill(decision.action)
                    DataStatusPill(decision.dataStatus)
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        text = decision.dataAsOf,
                        style = CodeTextStyle.copy(fontSize = 10.sp),
                        color = colors.textMuted
                    )
                }
                Text(
                    text = decision.summary,
                    style = NumericStyle.copy(fontSize = 12.sp, lineHeight = 18.sp),
                    color = colors.textSecondary
                )
            }
        }
    }
}

@Composable
private fun QuickMetricCell(label: String, value: String) {
    val colors = FintechTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            text = label,
            style = CodeTextStyle.copy(fontSize = 11.sp),
            color = colors.textMuted
        )
        Text(
            text = value,
            style = NumericStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
            color = colors.textPrimary
        )
    }
}

@Composable
private fun WatchlistStockActionDialog(
    stock: Stock,
    isPinned: Boolean,
    onTogglePin: () -> Unit,
    onAskAi: () -> Unit,
    onCreateTask: () -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = FintechTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.bgSurface,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                MarketBoardTag(symbol = stock.symbol, market = stock.market)
                Text(
                    text = "${stock.name} (${stock.symbol})",
                    style = StockNameStyle.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                WatchlistActionSheetItem(
                    title = if (isPinned) tr("取消置顶", "Unpin Stock") else tr("置顶到自选顶部", "Pin to Top"),
                    subtitle = if (isPinned) tr("恢复按当前排序规则展示", "Restore normal sort order") else tr("始终排在自选列表最前方", "Always keep at top of watchlist"),
                    accent = BrandPrimary,
                    onClick = onTogglePin
                )
                WatchlistActionSheetItem(
                    title = tr("问 AI 分析该股", "Ask AI About Stock"),
                    subtitle = tr("携带实时行情与公告上下文直接进入 AI 对话", "Launch AI research with live quote & filings context"),
                    accent = AiAccent,
                    onClick = onAskAi
                )
                WatchlistActionSheetItem(
                    title = tr("创建价格/异动监控", "Create Price / Anomaly Alert"),
                    subtitle = tr("为 ${stock.name} 配置自动盯盘提醒规则", "Configure alert trigger rules for ${stock.name}"),
                    accent = colors.textPrimary,
                    onClick = onCreateTask
                )
                WatchlistActionSheetItem(
                    title = tr("移出自选股", "Remove from Watchlist"),
                    subtitle = tr("从本地及服务端自选列表删除该标的", "Delete from local and server watchlist"),
                    accent = colors.stockUp,
                    onClick = onRemove
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(tr("关闭", "Close"), color = colors.textSecondary)
            }
        }
    )
}

@Composable
private fun WatchlistActionSheetItem(
    title: String,
    subtitle: String,
    accent: Color,
    onClick: () -> Unit
) {
    val colors = FintechTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(colors.bgCanvas)
            .border(0.5.dp, colors.hairline, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = title,
            style = NumericStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
            color = accent
        )
        Text(
            text = subtitle,
            style = CodeTextStyle.copy(fontSize = 11.sp),
            color = colors.textMuted
        )
    }
}

@DevicePreviews
@Composable
private fun WatchlistScreenDevicePreview() {
    StockMonitorPreview {
        WatchlistContent(
            state = PreviewFixtures.watchlistState,
            windowInfo = rememberAppWindowInfo(),
            onIntent = {}
        )
    }
}

@ThemePreviews
@Composable
private fun WatchlistScreenThemePreview() {
    StockMonitorAdaptiveThemePreview {
        WatchlistContent(
            state = PreviewFixtures.watchlistState,
            windowInfo = rememberAppWindowInfo(),
            onIntent = {}
        )
    }
}
