package com.atride.asm.feature.detail.ui

import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.atride.asm.R
import com.atride.asm.core.adaptive.rememberAppWindowInfo
import com.atride.asm.core.format.MarketFormatters
import com.atride.asm.core.model.AgentRunSummary
import com.atride.asm.core.model.AnnouncementRiskLevel
import com.atride.asm.core.model.CandleBar
import com.atride.asm.core.model.DecisionValidationStatus
import com.atride.asm.core.model.Stock
import com.atride.asm.core.model.StockAnnouncementDigest
import com.atride.asm.core.model.StockAnnouncementItem
import com.atride.asm.core.model.StockDecision
import com.atride.asm.core.model.TradeCandleMatchMode
import com.atride.asm.core.model.TradeMarkerSide
import com.atride.asm.core.model.TrendPoint
import com.atride.asm.core.model.aggregateTradeMarkersForCandles
import com.atride.asm.feature.detail.StockDetailViewModel
import com.atride.asm.feature.detail.analysis.KlineStructureAnalyzer
import com.atride.asm.feature.detail.model.ChartPeriod
import com.atride.asm.feature.detail.model.DetailBottomSection
import com.atride.asm.feature.detail.model.StockDetailUiEffect
import com.atride.asm.feature.detail.model.StockDetailUiIntent
import com.atride.asm.feature.detail.model.StockDetailUiState
import com.atride.asm.ui.ComponentThemePreviews
import com.atride.asm.ui.DevicePreviews
import com.atride.asm.ui.PreviewFixtures
import com.atride.asm.ui.StockMonitorAdaptiveThemePreview
import com.atride.asm.ui.StockMonitorPreview
import com.atride.asm.ui.ThemePreviews
import com.atride.asm.ui.chart.IntradayChart
import com.atride.asm.ui.chart.KlineChart
import com.atride.asm.ui.component.AgentExecutionTraceSection
import com.atride.asm.ui.component.AnnouncementDocumentDialog
import com.atride.asm.ui.component.DataStatusPill
import com.atride.asm.ui.component.DecisionActionPill
import com.atride.asm.ui.component.DecisionFullAnalysisDialog
import com.atride.asm.ui.component.DecisionHistoryDialog
import com.atride.asm.ui.component.EvidenceBulletRow
import com.atride.asm.ui.component.FintechHairline
import com.atride.asm.ui.component.FintechSegmentedTabs
import com.atride.asm.ui.component.FintechShimmerRowSkeleton
import com.atride.asm.ui.component.MarketBoardTag
import com.atride.asm.ui.component.TickFlashPriceText
import com.atride.asm.ui.component.formatAnalysisScopeLabel
import com.atride.asm.ui.component.formatUnavailableSourceLabel
import com.atride.asm.ui.i18n.isChineseUi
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
import com.atride.asm.ui.theme.StockNameStyle
import com.atride.asm.ui.theme.WarningAmber
import org.koin.androidx.compose.koinViewModel
import java.util.Locale
import kotlin.math.abs

@Composable
fun StockDetailScreen(
    symbol: String,
    portfolioId: String? = null,
    onBack: () -> Unit,
    onAskAi: (String) -> Unit,
    onCreateTask: (String) -> Unit,
    onAskAiWithPrompt: (String, String) -> Unit = { sym, _ -> onAskAi(sym) },
    viewModel: StockDetailViewModel = koinViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LaunchedEffect(symbol, portfolioId) {
        viewModel.sendIntent(StockDetailUiIntent.Load(symbol, portfolioId))
    }

    LaunchedEffect(viewModel) {
        viewModel.effect.collect { effect ->
            when (effect) {
                is StockDetailUiEffect.NavigateToCreateTask -> onCreateTask(effect.symbol)
                is StockDetailUiEffect.NavigateToAnalysis -> onAskAi(effect.symbol)
                is StockDetailUiEffect.NavigateToAnalysisWithPrompt ->
                    onAskAiWithPrompt(effect.symbol, effect.prompt)
                is StockDetailUiEffect.ShowToast ->
                    Toast.makeText(context, effect.message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    StockDetailContent(
        state = state,
        onBack = onBack,
        onIntent = viewModel::sendIntent
    )

    state.inspectingDecision?.let { dec ->
        DecisionFullAnalysisDialog(
            decision = dec,
            agentRun = state.activeAgentRun,
            onDismiss = { viewModel.sendIntent(StockDetailUiIntent.CloseFullAnalysis) }
        )
    }

    if (state.isHistoryDialogVisible) {
        DecisionHistoryDialog(
            symbol = state.symbol,
            stockName = state.stock?.name ?: state.symbol,
            decisions = state.decisionHistory,
            onSelectDecision = { viewModel.sendIntent(StockDetailUiIntent.OpenFullAnalysis(it)) },
            onDismiss = { viewModel.sendIntent(StockDetailUiIntent.CloseHistoryDialog) }
        )
    }

    if (state.isRerunDialogVisible) {
        ManualRerunReasonDialog(
            onDismiss = { viewModel.sendIntent(StockDetailUiIntent.CloseRerunDialog) },
            onConfirm = { reason -> viewModel.sendIntent(StockDetailUiIntent.ConfirmManualRerun(reason)) }
        )
    }

    state.viewingAnnouncement?.let { annItem ->
        AnnouncementDocumentDialog(
            item = annItem,
            content = state.viewingAnnouncementContent,
            isLoading = state.isViewingAnnouncementLoading,
            error = state.viewingAnnouncementError,
            onRetry = {
                viewModel.sendIntent(StockDetailUiIntent.OpenAnnouncementDocument(annItem, context.cacheDir))
            },
            onAskAi = {
                viewModel.sendIntent(StockDetailUiIntent.AskAiAboutAnnouncement(annItem))
            },
            onDismiss = {
                viewModel.sendIntent(StockDetailUiIntent.CloseAnnouncementDocument)
            }
        )
    }
}

@Composable
fun StockDetailContent(
    state: StockDetailUiState,
    onBack: () -> Unit,
    onIntent: (StockDetailUiIntent) -> Unit
) {
    val colors = FintechTheme.colors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bgCanvas)
    ) {
        DetailTerminalTopBar(state = state, onBack = onBack, onIntent = onIntent)

        when {
            state.isLoading -> DetailShimmerLoading(modifier = Modifier.weight(1f))
            state.stock != null -> {
                StockDetailBody(
                    state = state,
                    stock = state.stock,
                    onIntent = onIntent,
                    modifier = Modifier.weight(1f)
                )
                DetailStickyActionBar(
                    onCreateTask = { onIntent(StockDetailUiIntent.CreateTask) },
                    onAskAi = { onIntent(StockDetailUiIntent.AskAi) }
                )
            }
            else -> DetailErrorState(
                message = state.error ?: tr("未获取到行情数据", "Quote data unavailable"),
                onRetry = { onIntent(StockDetailUiIntent.Retry) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun DetailTerminalTopBar(
    state: StockDetailUiState,
    onBack: () -> Unit,
    onIntent: (StockDetailUiIntent) -> Unit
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
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
                    Icon(
                        imageVector = AppIcons.ArrowBack,
                        contentDescription = stringResource(R.string.common_back),
                        tint = colors.textPrimary,
                        modifier = Modifier.size(21.dp)
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = state.stock?.name ?: state.symbol,
                        style = StockNameStyle.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        state.stock?.let { stock ->
                            MarketBoardTag(symbol = stock.symbol, market = stock.market)
                        }
                        Text(
                            text = state.symbol,
                            style = CodeTextStyle.copy(fontSize = 11.sp),
                            color = colors.textSecondary
                        )
                    }
                }
            }

            IconButton(
                onClick = { onIntent(StockDetailUiIntent.ToggleWatch) },
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    imageVector = if (state.isWatched) AppIcons.Star else AppIcons.StarBorder,
                    contentDescription = if (state.isWatched) tr("移出自选", "Remove from watchlist") else tr("加入自选", "Add to watchlist"),
                    tint = if (state.isWatched) WarningAmber else colors.textSecondary,
                    modifier = Modifier.size(21.dp)
                )
            }
        }
        FintechHairline()
    }
}

@Composable
private fun DetailShimmerLoading(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
    ) {
        FintechShimmerRowSkeleton(rowCount = 5)
    }
}

@Composable
private fun DetailErrorState(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = FintechTheme.colors
    Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = message,
                style = CodeTextStyle,
                color = colors.textSecondary
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(colors.bgSurface)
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
}

@Composable
private fun StockDetailBody(
    state: StockDetailUiState,
    stock: Stock,
    onIntent: (StockDetailUiIntent) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = FintechTheme.colors
    val windowInfo = rememberAppWindowInfo()
    val isRedUp = colors.isRedUp

    // 十字光标拖拽实时联动顶部 34.sp 价格 HUD（松手即刻回归实时行情）
    var scrubTrendPoint by remember(state.selectedPeriod) { mutableStateOf<TrendPoint?>(null) }
    var scrubCandle by remember(state.selectedPeriod) { mutableStateOf<CandleBar?>(null) }

    val hudPrice: Double
    val hudDelta: Double
    val hudRate: Double
    val hudTimeLabel: String
    val isScrubbing: Boolean

    val inspectPrefix = tr("查价", "Inspect")
    when {
        scrubTrendPoint != null -> {
            val pt = scrubTrendPoint!!
            val basePreClose = state.trendSeries?.preClose?.takeIf { !it.isNaN() && it > 0.0 }
                ?: stock.preClose.takeIf { !it.isNaN() && it > 0.0 }
                ?: pt.price
            hudPrice = pt.price
            hudDelta = pt.price - basePreClose
            hudRate = if (basePreClose > 0.0) (hudDelta / basePreClose) * 100.0 else 0.0
            hudTimeLabel = "$inspectPrefix ${pt.time.takeLast(11)}"
            isScrubbing = true
        }
        scrubCandle != null -> {
            val bar = scrubCandle!!
            hudPrice = bar.close
            hudDelta = if (!bar.changeAmount.isNaN()) bar.changeAmount else (bar.close - bar.open)
            hudRate = if (!bar.changeRate.isNaN()) bar.changeRate else {
                if (bar.open > 0.0) ((bar.close - bar.open) / bar.open) * 100.0 else 0.0
            }
            hudTimeLabel = "$inspectPrefix ${bar.date}"
            isScrubbing = true
        }
        else -> {
            hudPrice = stock.currentPrice
            hudDelta = stock.changeAmount
            hudRate = stock.changeRate
            hudTimeLabel = stock.dataTime.ifBlank { "—" }
            isScrubbing = false
        }
    }

    val isFlat = abs(hudRate) < 0.005
    val isUp = hudRate > 0.0
    val hudColor = when {
        isFlat -> colors.stockFlat
        isRedUp -> if (isUp) colors.stockUp else colors.stockDown
        else -> if (isUp) colors.stockDown else colors.stockUp
    }
    var showStructureOverlay by rememberSaveable { mutableStateOf(true) }
    val klineStructureReport = remember(state.candles) {
        KlineStructureAnalyzer.analyze(state.candles)
    }
    val drawStructureGuidesOnChart =
        state.selectedBottomSection == DetailBottomSection.KLINE_GUIDE && showStructureOverlay
    val klineTradeMarkers = remember(state.candles, state.activeTradeMarks, state.selectedPeriod) {
        val matchMode = when (state.selectedPeriod) {
            ChartPeriod.WEEKLY -> TradeCandleMatchMode.WEEKLY
            ChartPeriod.MONTHLY -> TradeCandleMatchMode.MONTHLY
            else -> TradeCandleMatchMode.DAILY
        }
        aggregateTradeMarkersForCandles(
            candles = state.candles,
            trades = state.activeTradeMarks,
            mode = matchMode
        )
    }

    val chartAndQuoteSection: @Composable () -> Unit = {
        // 1. Hero 报价区（Edge-to-Edge 无边框 34.sp tnum 价格 + 实时联动 HUD）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                TickFlashPriceText(
                    price = hudPrice,
                    formattedText = String.format(Locale.US, "%.2f", hudPrice),
                    baseColor = hudColor,
                    isRedUp = isRedUp,
                    style = HeroPriceStyle
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = String.format(Locale.US, "%+.2f", hudDelta),
                        style = NumericStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                        color = hudColor
                    )
                    Text(
                        text = String.format(Locale.US, "%+.2f%%", hudRate),
                        style = NumericStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                        color = hudColor
                    )
                }
            }

            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (isScrubbing) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(colors.bgInteractive)
                            .border(0.5.dp, colors.hairline, RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = hudTimeLabel,
                            style = CodeTextStyle.copy(fontSize = 10.sp),
                            color = colors.textPrimary
                        )
                    }
                } else {
                    Text(
                        text = hudTimeLabel,
                        style = CodeTextStyle.copy(fontSize = 11.sp),
                        color = colors.textMuted
                    )
                }
                Text(
                    text = "${tr("昨收", "Prev")} ${fmtOpt(stock.preClose)}",
                    style = CodeTextStyle.copy(fontSize = 11.sp),
                    color = colors.textSecondary
                )
            }
        }

        // 2. 无边框紧凑关键指标网格（11.sp 标签 / 12.sp tnum 数值，零 Card 包裹）
        FintechHairline(modifier = Modifier.padding(horizontal = 16.dp))
        val isChinese = isChineseUi()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth()) {
                MiniMetricCell(tr("今开", "Open"), fmtOpt(stock.openPrice), stock.priceColorVsPreClose(stock.openPrice), Modifier.weight(1f))
                MiniMetricCell(tr("最高", "High"), fmtOpt(stock.highPrice), stock.priceColorVsPreClose(stock.highPrice), Modifier.weight(1f))
                MiniMetricCell(tr("最低", "Low"), fmtOpt(stock.lowPrice), stock.priceColorVsPreClose(stock.lowPrice), Modifier.weight(1f))
                MiniMetricCell(tr("成交额", "Turnover"), MarketFormatters.formatCompactAmount(stock.turnover * 1e8, isChinese), colors.textPrimary, Modifier.weight(1f))
            }
            Row(modifier = Modifier.fillMaxWidth()) {
                MiniMetricCell(tr("换手率", "Turn %"), fmtPct(stock.turnoverRate), colors.textPrimary, Modifier.weight(1f))
                MiniMetricCell(tr("振幅", "Amp"), fmtPct(stock.amplitude), colors.textPrimary, Modifier.weight(1f))
                MiniMetricCell(tr("量比", "Vol Ratio"), fmtOpt(stock.volumeRatio), colors.textPrimary, Modifier.weight(1f))
                MiniMetricCell(tr("PE(动)", "P/E"), fmtOpt(stock.peRatio), colors.textPrimary, Modifier.weight(1f))
            }
        }
        FintechHairline()

        // 2B. 统一持仓成本联动条（兼容个人实盘账户预留与多模拟策略账户，支持多账户一键切换成本线）
        val activeHolding = state.activeHolding
        activeHolding?.let { pos ->
            val accentColor = if (pos.isLive) BrandPrimary else WarningAmber
            val bannerBg = accentColor.copy(alpha = 0.09f)
            val pnlColor = when {
                pos.unrealizedPnl > 0.0 -> if (isRedUp) colors.stockUp else colors.stockDown
                pos.unrealizedPnl < 0.0 -> if (isRedUp) colors.stockDown else colors.stockUp
                else -> colors.stockFlat
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(bannerBg)
                    .padding(horizontal = 16.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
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
                                .background(accentColor.copy(alpha = 0.22f))
                                .padding(horizontal = 5.dp, vertical = 1.5.dp)
                        ) {
                            Text(
                                text = if (pos.isLive) {
                                    tr("实盘持仓", "Live Pos")
                                } else {
                                    tr("模拟持仓", "Paper Pos")
                                },
                                style = BadgeTextStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.SemiBold),
                                color = accentColor,
                                maxLines = 1
                            )
                        }
                        if (pos.accountName.isNotBlank() && state.holdingOverlays.size == 1) {
                            Text(
                                text = pos.accountName,
                                style = CodeTextStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Medium),
                                color = colors.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = tr(
                                "${pos.quantity}股(可卖${pos.availableQuantity}) · 成本 ${String.format(Locale.US, "%.2f", pos.averageCost)}",
                                "${pos.quantity} sh (${pos.availableQuantity} avail) · Avg ${String.format(Locale.US, "%.2f", pos.averageCost)}"
                            ),
                            style = CodeTextStyle.copy(fontSize = 11.sp),
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = String.format(Locale.US, "%+.2f (%+.2f%%)", pos.unrealizedPnl, pos.unrealizedPnlPct),
                        style = NumericStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                        color = pnlColor,
                        maxLines = 1
                    )
                }

                // 若该标的被多个账户同时持有（如个人实盘 + 模拟策略，或多个模拟策略），提供极简切换条对比成本线
                if (state.holdingOverlays.size > 1) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        state.holdingOverlays.forEach { item ->
                            val selected = item.accountId == pos.accountId
                            val chipAccent = if (item.isLive) BrandPrimary else WarningAmber
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(if (selected) chipAccent.copy(alpha = 0.2f) else colors.bgSurface.copy(alpha = 0.7f))
                                    .border(
                                        width = 0.5.dp,
                                        color = if (selected) chipAccent.copy(alpha = 0.7f) else colors.hairline,
                                        shape = RoundedCornerShape(4.dp)
                                    )
                                    .clickable {
                                        onIntent(StockDetailUiIntent.SelectHoldingAccount(item.accountId))
                                    }
                                    .padding(horizontal = 7.dp, vertical = 2.5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = item.accountName.ifBlank {
                                        if (item.isLive) tr("个人实盘", "Live") else tr("模拟账户", "Paper")
                                    },
                                    style = CodeTextStyle.copy(
                                        fontSize = 10.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                    ),
                                    color = if (selected) chipAccent else colors.textSecondary,
                                    maxLines = 1
                                )
                                Text(
                                    text = String.format(Locale.US, "%.2f", item.averageCost),
                                    style = CodeTextStyle.copy(fontSize = 10.sp),
                                    color = if (selected) colors.textPrimary else colors.textMuted,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
            FintechHairline()
        }

        // 2C. 若当前已清仓但存在历史买卖成交记录，提供极简一行复盘切换条（支持多账户切换查看 B/S 点）
        if (activeHolding == null && state.tradeMarks.isNotEmpty()) {
            val tradeAccounts = remember(state.tradeMarks) {
                state.tradeMarks.groupBy { it.accountId }.values.map { list ->
                    val first = list.first()
                    Triple(first.accountId, first.accountName, first.isLive)
                }
            }
            val selectedTradeAccId = state.activeTradeAccountId
            val activeMarks = state.activeTradeMarks
            val buyCnt = activeMarks.count { it.side == TradeMarkerSide.BUY }
            val sellCnt = activeMarks.count { it.side == TradeMarkerSide.SELL }
            val activeAcc = tradeAccounts.firstOrNull { it.first == selectedTradeAccId } ?: tradeAccounts.firstOrNull()
            if (activeAcc != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.bgSurface)
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = tr("历史买卖点", "Trade Marks"),
                            style = BadgeTextStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                            color = colors.textSecondary
                        )
                        if (tradeAccounts.size == 1) {
                            Text(
                                text = activeAcc.second.ifBlank {
                                    if (activeAcc.third) tr("个人实盘", "Live") else tr("模拟账户", "Paper")
                                },
                                style = CodeTextStyle.copy(fontSize = 10.5.sp),
                                color = colors.textPrimary,
                                maxLines = 1
                            )
                        } else {
                            tradeAccounts.forEach { (accId, accName, isLiveAcc) ->
                                val selected = accId == selectedTradeAccId
                                val chipAccent = if (isLiveAcc) BrandPrimary else WarningAmber
                                Text(
                                    text = accName.ifBlank { if (isLiveAcc) tr("个人实盘", "Live") else tr("模拟账户", "Paper") },
                                    style = CodeTextStyle.copy(
                                        fontSize = 10.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                    ),
                                    color = if (selected) chipAccent else colors.textSecondary,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(if (selected) chipAccent.copy(alpha = 0.16f) else Color.Transparent)
                                        .border(
                                            width = 0.5.dp,
                                            color = if (selected) chipAccent.copy(alpha = 0.65f) else colors.hairline,
                                            shape = RoundedCornerShape(4.dp)
                                        )
                                        .clickable { onIntent(StockDetailUiIntent.SelectHoldingAccount(accId)) }
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = tr("${buyCnt}买 ${sellCnt}卖", "${buyCnt}B ${sellCnt}S"),
                        style = CodeTextStyle.copy(fontSize = 10.5.sp),
                        color = colors.textMuted
                    )
                }
                FintechHairline()
            }
        }

        // 3. 36.dp 无边框周期切换条（16.dp × 2.dp 圆角下划线，绝不用 FilterChip）
        val pTimeline = stringResource(R.string.detail_period_timeline)
        val pFiveDay = stringResource(R.string.detail_period_five_day)
        val pDaily = stringResource(R.string.detail_period_daily)
        val pWeekly = stringResource(R.string.detail_period_weekly)
        val pMonthly = stringResource(R.string.detail_period_monthly)
        FintechSegmentedTabs(
            items = ChartPeriod.entries,
            selected = state.selectedPeriod,
            labelOf = { period ->
                when (period) {
                    ChartPeriod.TIMELINE -> pTimeline
                    ChartPeriod.FIVE_DAY -> pFiveDay
                    ChartPeriod.DAILY -> pDaily
                    ChartPeriod.WEEKLY -> pWeekly
                    ChartPeriod.MONTHLY -> pMonthly
                }
            },
            onSelect = { onIntent(StockDetailUiIntent.SelectPeriod(it)) },
            tagOf = { "detail_period_${it.name.lowercase()}" }
        )

        // 4. 全幅边到边实时图表画布（矮窗口/横屏自适应缩减高度防止裁切，正常屏给足 372.dp 专业高度）
        val isKlinePeriod = state.selectedPeriod != ChartPeriod.TIMELINE && state.selectedPeriod != ChartPeriod.FIVE_DAY
        val chartHeight = when {
            isKlinePeriod && windowInfo.isCompactHeight -> 248.dp
            isKlinePeriod -> 372.dp
            windowInfo.isCompactHeight -> 204.dp
            else -> 296.dp
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(chartHeight)
                .background(colors.bgCanvas)
                .padding(top = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            AnimatedContent(
                targetState = Triple(state.selectedPeriod, state.isChartLoading, state.chartError),
                transitionSpec = {
                    fadeIn(animationSpec = tween(160)) togetherWith fadeOut(animationSpec = tween(120))
                },
                label = "detail_chart_switch"
            ) { (period, loading, error) ->
                when {
                    loading -> FintechShimmerRowSkeleton(rowCount = 4)
                    error != null -> Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Text(
                            text = tr("图表加载失败：$error", "Chart error: $error"),
                            style = CodeTextStyle,
                            color = colors.textSecondary
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(colors.bgSurface)
                                .border(0.5.dp, colors.hairline, RoundedCornerShape(5.dp))
                                .clickable { onIntent(StockDetailUiIntent.RetryChart) }
                                .padding(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = tr("重新加载", "Retry"),
                                style = CodeTextStyle.copy(fontWeight = FontWeight.Medium),
                                color = colors.textPrimary
                            )
                        }
                    }
                    period == ChartPeriod.TIMELINE || period == ChartPeriod.FIVE_DAY -> {
                        val series = state.trendSeries
                        if (series != null) {
                            val costAccent = if (activeHolding?.isLive == true) BrandPrimary else WarningAmber
                            val costPrefix = if (activeHolding?.isLive == true) tr("实盘", "Live") else tr("成本", "Cost")
                            IntradayChart(
                                series = series,
                                isFiveDay = period == ChartPeriod.FIVE_DAY,
                                isRedUp = isRedUp,
                                costPrice = activeHolding?.averageCost,
                                costAccentColor = costAccent,
                                costLabelPrefix = costPrefix,
                                onScrubPointChange = { scrubTrendPoint = it },
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Text(
                                text = tr("暂无分时数据", "No intraday data"),
                                style = CodeTextStyle,
                                color = colors.textMuted
                            )
                        }
                    }
                    else -> {
                        val costAccent = if (activeHolding?.isLive == true) BrandPrimary else WarningAmber
                        val costPrefix = if (activeHolding?.isLive == true) tr("实盘成本", "Live") else tr("成本", "Cost")
                        KlineChart(
                            candles = state.candles,
                            isRedUp = isRedUp,
                            costPrice = activeHolding?.averageCost,
                            costAccentColor = costAccent,
                            costLabelPrefix = costPrefix,
                            supportPrice = klineStructureReport?.supportPrice,
                            resistancePrice = klineStructureReport?.resistancePrice,
                            showStructureOverlay = drawStructureGuidesOnChart,
                            tradeMarkers = klineTradeMarkers,
                            onScrubCandleChange = { scrubCandle = it },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }

        // 5. 紧凑成交量补充条 + 板块分割带
        FintechHairline()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${stringResource(R.string.detail_volume)} ${formatVolume(stock.volume)}",
                style = CodeTextStyle.copy(fontSize = 11.sp),
                color = colors.textSecondary
            )
            Text(
                text = "${stringResource(R.string.detail_turnover)} ${String.format(Locale.US, "%.2f", stock.turnover)}",
                style = CodeTextStyle.copy(fontSize = 11.sp),
                color = colors.textSecondary
            )
            Text(
                text = when (stock.market) {
                    com.atride.asm.core.model.MarketType.A_SHARE -> stringResource(R.string.market_a_share)
                    com.atride.asm.core.model.MarketType.HK_SHARE -> stringResource(R.string.market_hk_share)
                    com.atride.asm.core.model.MarketType.US_SHARE -> stringResource(R.string.market_us_share)
                },
                style = CodeTextStyle.copy(fontSize = 11.sp),
                color = colors.textMuted
            )
        }
    }

    val researchAndFilingsSection: @Composable () -> Unit = {
        // 6. K 线下方极简双段切换条：AI 决策 / 公告排雷（含高危红点/财报黄点提醒）
        DetailBottomSectionTabs(
            selected = state.selectedBottomSection,
            digest = state.announcementsDigest,
            onSelect = { onIntent(StockDetailUiIntent.SelectBottomSection(it)) }
        )

        when (state.selectedBottomSection) {
            DetailBottomSection.AI_DECISION -> {
                AiDecisionTerminalSection(
                    stock = stock,
                    decision = state.latestDecision,
                    activeRun = state.activeAgentRun,
                    agentError = state.agentError,
                    historyCount = state.decisionHistory.size,
                    isGenerating = state.isGeneratingDecision,
                    onGenerate = { onIntent(StockDetailUiIntent.GenerateDailyDecision) },
                    onManualRerun = { onIntent(StockDetailUiIntent.OpenRerunDialog) },
                    onViewFull = { dec -> onIntent(StockDetailUiIntent.OpenFullAnalysis(dec)) },
                    onViewHistory = { onIntent(StockDetailUiIntent.OpenHistoryDialog) }
                )
            }
            DetailBottomSection.KLINE_GUIDE -> {
                KlineGuideTerminalSection(
                    stock = stock,
                    selectedPeriod = state.selectedPeriod,
                    report = klineStructureReport,
                    showStructureOverlay = showStructureOverlay,
                    onToggleStructureOverlay = { showStructureOverlay = !showStructureOverlay },
                    onSwitchToDaily = { onIntent(StockDetailUiIntent.SelectPeriod(ChartPeriod.DAILY)) },
                    onAskAiCoach = { prompt -> onIntent(StockDetailUiIntent.AskAiAboutChartGuide(prompt)) }
                )
            }
            DetailBottomSection.ANNOUNCEMENTS -> {
                val ctx = LocalContext.current
                AnnouncementRadarTerminalSection(
                    digest = state.announcementsDigest,
                    isLoading = state.isAnnouncementsLoading,
                    error = state.announcementsError,
                    onRefresh = { onIntent(StockDetailUiIntent.RefreshAnnouncements) },
                    onOpenDocument = { item ->
                        onIntent(StockDetailUiIntent.OpenAnnouncementDocument(item, ctx.cacheDir))
                    },
                    onAskAi = { item -> onIntent(StockDetailUiIntent.AskAiAboutAnnouncement(item)) }
                )
            }
        }

        Spacer(modifier = Modifier.height(20.dp))
    }

    val mainScrollState = rememberScrollState()
    val rightScrollState = rememberScrollState()

    if (windowInfo.canShowTwoPanes) {
        Row(
            modifier = modifier
                .fillMaxSize()
                .testTag("detail_scroll_container")
        ) {
            Column(
                modifier = Modifier
                    .weight(0.54f)
                    .fillMaxHeight()
                    .verticalScroll(mainScrollState)
            ) {
                chartAndQuoteSection()
            }
            VerticalDivider(
                thickness = 0.5.dp,
                color = colors.hairline,
                modifier = Modifier.fillMaxHeight()
            )
            Column(
                modifier = Modifier
                    .weight(0.46f)
                    .fillMaxHeight()
                    .verticalScroll(rightScrollState)
            ) {
                researchAndFilingsSection()
            }
        }
    } else {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .testTag("detail_scroll_container")
                .verticalScroll(mainScrollState)
        ) {
            chartAndQuoteSection()
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .background(colors.bgSurface)
            )
            FintechHairline()
            researchAndFilingsSection()
        }
    }
}

@Composable
private fun MiniMetricCell(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    val colors = FintechTheme.colors
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(
            text = label,
            style = CodeTextStyle.copy(fontSize = 11.sp),
            color = colors.textMuted,
            maxLines = 1
        )
        Text(
            text = value,
            style = NumericStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
            color = valueColor,
            maxLines = 1
        )
    }
}

@Composable
private fun AiDecisionTerminalSection(
    stock: Stock,
    decision: StockDecision?,
    activeRun: AgentRunSummary?,
    agentError: String?,
    historyCount: Int,
    isGenerating: Boolean,
    onGenerate: () -> Unit,
    onManualRerun: () -> Unit,
    onViewFull: (StockDecision) -> Unit,
    onViewHistory: () -> Unit
) {
    val colors = FintechTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Section Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = AppIcons.AutoAwesome,
                        contentDescription = null,
                        tint = AiAccent,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = tr("AI 日线投资决策", "AI Daily Decision"),
                        style = StockNameStyle.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                        color = colors.textPrimary
                    )
                }
                Text(
                    text = tr("TECHNICAL_ONLY · 仅基于量价与市场环境数据", "TECHNICAL_ONLY · Price, volume & regime signals"),
                    style = CodeTextStyle.copy(fontSize = 10.sp),
                    color = colors.textMuted
                )
            }
            if (decision != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    DecisionActionPill(decision.action)
                    DataStatusPill(decision.dataStatus)
                }
            }
        }

        if (!agentError.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(colors.stockUpPillBg)
                    .border(0.5.dp, colors.stockUp.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
                    .padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.Top
            ) {
                Icon(
                    imageVector = AppIcons.Info,
                    contentDescription = null,
                    tint = colors.stockUp,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = agentError,
                    style = NumericStyle.copy(fontSize = 12.sp, lineHeight = 17.sp),
                    color = colors.stockUp
                )
            }
        }

        when {
            isGenerating -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.bgSurface)
                        .border(0.5.dp, AiAccent.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(AiAccent)
                    )
                    Text(
                        text = activeRun?.let {
                            tr(
                                "Koog Agent ${it.status.localizedLabel()}（已执行 ${it.toolTraces.size} 次只读工具调用）...",
                                "Koog Agent ${it.status.localizedLabel()} (${it.toolTraces.size} read-only tool calls)…"
                            )
                        } ?: tr("正在向 Agent Server 提交异步研究任务...", "Submitting research task to Agent Server…"),
                        style = NumericStyle.copy(fontSize = 12.sp, lineHeight = 18.sp),
                        color = colors.textPrimary
                    )
                }
                activeRun?.let { AgentExecutionTraceSection(run = it) }
            }

            decision == null -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.bgSurface)
                        .border(0.5.dp, colors.hairline, RoundedCornerShape(8.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = tr(
                            "向 Koog Agent Server 提交 ${stock.name}（${stock.symbol}）日线研究任务：自主调用 6 个只读工具并经确定性校验落库。",
                            "Submit daily research for ${stock.name} (${stock.symbol}) to Koog Agent Server with deterministic tool verification."
                        ),
                        style = NumericStyle.copy(fontSize = 12.sp, lineHeight = 18.sp),
                        color = colors.textSecondary
                    )
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(BrandPrimary)
                            .clickable(onClick = onGenerate)
                            .padding(horizontal = 16.dp, vertical = 9.dp)
                    ) {
                        Text(
                            text = tr("启动 Agent 日线研究", "Start AI Daily Research"),
                            style = NumericStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                            color = Color.White
                        )
                    }
                }
                activeRun?.let { AgentExecutionTraceSection(run = it) }
            }

            else -> {
                // 核心结论（左侧 2.dp AiAccent 轨道）
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min)
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.bgSurface)
                        .border(0.5.dp, colors.hairline, RoundedCornerShape(8.dp))
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .width(2.dp)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(1.dp))
                            .background(AiAccent)
                    )
                    Text(
                        text = decision.summary,
                        style = NumericStyle.copy(fontSize = 13.sp, lineHeight = 20.sp),
                        color = colors.textPrimary
                    )
                }

                // 参数摘要表（无边框对齐）
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.bgSurface)
                        .border(0.5.dp, colors.hairline, RoundedCornerShape(8.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        MiniMetricCell(
                            label = tr("参考价(未复权)", "Ref Price"),
                            value = if (decision.referencePrice > 0.0) String.format(Locale.US, "%.2f", decision.referencePrice) else "—",
                            valueColor = colors.textPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        MiniMetricCell(
                            label = tr("持有周期", "Horizon"),
                            value = tr("${decision.horizonMinDays}~${decision.horizonMaxDays}日", "${decision.horizonMinDays}–${decision.horizonMaxDays}D"),
                            valueColor = colors.textPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        MiniMetricCell(
                            label = tr("置信等级", "Confidence"),
                            value = decision.confidenceLabel.localizedLabel(),
                            valueColor = AiAccent,
                            modifier = Modifier.weight(1f)
                        )
                        MiniMetricCell(
                            label = tr("数据充分度", "Data"),
                            value = decision.dataSufficiency.localizedLabel(),
                            valueColor = colors.textSecondary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    FintechHairline()
                    Text(
                        text = "${tr("数据截止", "As of")} ${decision.dataAsOf} · ${decision.modelId} · ${decision.promptVersion}",
                        style = CodeTextStyle.copy(fontSize = 10.sp),
                        color = colors.textMuted
                    )
                }

                if (decision.validationStatus != DecisionValidationStatus.VALID) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0x22F5A623))
                            .border(0.5.dp, WarningAmber.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = AppIcons.Info,
                            contentDescription = null,
                            tint = WarningAmber,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = tr(
                                "校验状态：${decision.validationStatus.localizedLabel()}（${decision.errorMessage ?: "未通过校验，不会进入模拟交易"}）",
                                "Validation: ${decision.validationStatus.localizedLabel()} (${decision.errorMessage ?: "Not validated for paper execution"})"
                            ),
                            style = NumericStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
                            color = WarningAmber
                        )
                    }
                }

                if (decision.supportingEvidence.isNotEmpty()) {
                    EvidenceBlock(
                        title = tr("支持证据", "Supporting Evidence"),
                        titleColor = AiAccent,
                        items = decision.supportingEvidence.take(5),
                        textColor = colors.textPrimary
                    )
                }

                if (decision.contradictingEvidence.isNotEmpty()) {
                    EvidenceBlock(
                        title = tr("反向证据与风险", "Risks & Counter-Evidence"),
                        titleColor = WarningAmber,
                        items = decision.contradictingEvidence.take(5),
                        textColor = colors.textSecondary
                    )
                }

                if (decision.entryPlan.conditions.isNotEmpty() || decision.invalidationConditions.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.bgSurface)
                            .border(0.5.dp, colors.hairline, RoundedCornerShape(8.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (decision.entryPlan.conditions.isNotEmpty()) {
                            Text(
                                text = tr(
                                    "入场条件（${decision.entryPlan.type.localizedLabel()}）：${decision.entryPlan.conditions.joinToString("；")}",
                                    "Entry (${decision.entryPlan.type.localizedLabel()}): ${decision.entryPlan.conditions.joinToString("; ")}"
                                ),
                                style = NumericStyle.copy(fontSize = 12.sp, lineHeight = 17.sp),
                                color = colors.textPrimary
                            )
                        }
                        if (decision.invalidationConditions.isNotEmpty()) {
                            Text(
                                text = tr(
                                    "失效条件：${decision.invalidationConditions.joinToString("；")}",
                                    "Invalidation: ${decision.invalidationConditions.joinToString("; ")}"
                                ),
                                style = NumericStyle.copy(fontSize = 12.sp, lineHeight = 17.sp),
                                color = colors.statusError
                            )
                        }
                    }
                }

                val isChinese = isChineseUi()
                val unavailableText = decision.unavailableSources
                    .map { formatUnavailableSourceLabel(it, isChinese) }
                    .joinToString(if (isChinese) "、" else ", ")
                if (unavailableText.isNotBlank() || decision.missingData.isNotEmpty()) {
                    val scopeLabel = formatAnalysisScopeLabel(decision.analysisScope, isChinese)
                    Text(
                        text = tr(
                            "未纳入数据源（$scopeLabel）：${unavailableText.ifBlank { decision.missingData.joinToString("、") }}",
                            "Excluded ($scopeLabel): ${unavailableText.ifBlank { decision.missingData.joinToString(", ") }}"
                        ),
                        style = CodeTextStyle.copy(fontSize = 10.sp),
                        color = colors.textMuted
                    )
                }

                if (activeRun != null) {
                    AgentExecutionTraceSection(run = activeRun)
                }

                // 扁平三等分功能操作条
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DetailFlatActionChip(
                        label = tr("完整分析", "Full Report"),
                        onClick = { onViewFull(decision) },
                        modifier = Modifier.weight(1f)
                    )
                    DetailFlatActionChip(
                        label = "${tr("历史", "History")} ($historyCount)",
                        onClick = onViewHistory,
                        modifier = Modifier.weight(1f)
                    )
                    DetailFlatActionChip(
                        label = tr("重跑", "Re-run"),
                        accentColor = BrandPrimary,
                        onClick = onManualRerun,
                        modifier = Modifier.weight(0.75f)
                    )
                }
            }
        }
    }
}

@Composable
private fun EvidenceBlock(
    title: String,
    titleColor: Color,
    items: List<String>,
    textColor: Color
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            style = BadgeTextStyle.copy(fontSize = 11.sp),
            color = titleColor
        )
        items.forEach { item ->
            EvidenceBulletRow(
                rawText = item,
                textColor = textColor
            )
        }
    }
}

@Composable
private fun DetailFlatActionChip(
    label: String,
    onClick: () -> Unit,
    accentColor: Color = FintechTheme.colors.textPrimary,
    modifier: Modifier = Modifier
) {
    val colors = FintechTheme.colors
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(34.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(colors.bgSurface)
            .border(0.5.dp, colors.hairline, RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            style = NumericStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
            color = accentColor,
            maxLines = 1
        )
    }
}

/**
 * 底部吸底极简操作栏（56.dp + navigationBarsPadding，顶部 0.5.dp 极细分割线）。
 */
@Composable
private fun DetailStickyActionBar(
    onCreateTask: () -> Unit,
    onAskAi: () -> Unit
) {
    val colors = FintechTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.bgCanvas)
            .navigationBarsPadding()
    ) {
        FintechHairline()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.bgSurface)
                    .border(0.5.dp, colors.hairline, RoundedCornerShape(8.dp))
                    .clickable(onClick = onCreateTask)
            ) {
                Icon(
                    imageVector = AppIcons.AddAlert,
                    contentDescription = null,
                    tint = colors.textPrimary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.detail_create_alert),
                    style = NumericStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(AiAccent)
                    .clickable(onClick = onAskAi)
            ) {
                Icon(
                    imageVector = AppIcons.AutoAwesome,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.detail_ask_ai),
                    style = NumericStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun DetailBottomSectionTabs(
    selected: DetailBottomSection,
    digest: StockAnnouncementDigest?,
    onSelect: (DetailBottomSection) -> Unit
) {
    val colors = FintechTheme.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
                .background(colors.bgCanvas),
            verticalAlignment = Alignment.CenterVertically
        ) {
            DetailBottomSection.entries.forEach { section ->
                val isSelected = section == selected
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .testTag("detail_bottom_${section.name.lowercase()}")
                        .clickable { onSelect(section) },
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        val sectionLabel = when (section) {
                            DetailBottomSection.AI_DECISION -> stringResource(R.string.detail_section_decision)
                            DetailBottomSection.KLINE_GUIDE -> stringResource(R.string.detail_section_kline_guide)
                            DetailBottomSection.ANNOUNCEMENTS -> stringResource(R.string.detail_section_announcements)
                        }
                        Text(
                            text = sectionLabel,
                            style = StockNameStyle.copy(
                                fontSize = 13.sp,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                            ),
                            color = if (isSelected) colors.textPrimary else colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (section == DetailBottomSection.ANNOUNCEMENTS && digest != null && digest.isSupportedMarket) {
                            when {
                                digest.highestRisk14d == AnnouncementRiskLevel.FATAL -> {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(colors.stockUp)
                                    )
                                }
                                digest.highestRisk14d == AnnouncementRiskLevel.WARNING ||
                                    digest.earningsWindow?.hasRecentOrUpcoming == true -> {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(WarningAmber)
                                    )
                                }
                            }
                        }
                    }
                    if (isSelected) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .width(28.dp)
                                .height(2.dp)
                                .clip(RoundedCornerShape(1.dp))
                                .background(if (section == DetailBottomSection.AI_DECISION) AiAccent else BrandPrimary)
                        )
                    }
                }
            }
        }
        FintechHairline()
    }
}

@Composable
private fun AnnouncementRadarTerminalSection(
    digest: StockAnnouncementDigest?,
    isLoading: Boolean,
    error: String?,
    onRefresh: () -> Unit,
    onOpenDocument: (StockAnnouncementItem) -> Unit,
    onAskAi: (StockAnnouncementItem) -> Unit
) {
    val colors = FintechTheme.colors

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 顶部状态栏：14日风险总览 + 数据源 + 刷新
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
                    text = tr("近30日公告与财报排雷", "30-Day Filings & Risk Radar"),
                    style = StockNameStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary
                )
                if (digest != null && digest.isSupportedMarket) {
                    val (riskFg, riskBg, riskLabel) = announcementLevelVisual(digest.highestRisk14d, digest.highestRiskTag14d)
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(riskBg)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = riskLabel,
                            style = BadgeTextStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                            color = riskFg
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(colors.bgSurface)
                    .border(0.5.dp, colors.hairline, RoundedCornerShape(5.dp))
                    .clickable(enabled = !isLoading, onClick = onRefresh)
                    .padding(horizontal = 9.dp, vertical = 4.dp)
            ) {
                Text(
                    text = if (isLoading) tr("拉取中...", "Loading…") else tr("刷新", "Refresh"),
                    style = BadgeTextStyle.copy(fontSize = 10.sp),
                    color = if (isLoading) colors.textMuted else colors.textPrimary
                )
            }
        }

        when {
            isLoading && digest == null -> {
                FintechShimmerRowSkeleton(rowCount = 3)
            }
            error != null && digest == null -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.bgSurface)
                        .border(0.5.dp, colors.hairline, RoundedCornerShape(8.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = tr("公告拉取失败：$error", "Failed to load filings: $error"),
                        style = CodeTextStyle.copy(fontSize = 12.sp),
                        color = colors.textSecondary
                    )
                    Text(
                        text = tr(
                            "可点击右上角「刷新」重试（支持巨潮资讯与东方财富双源自动回退）。",
                            "Tap Refresh above to retry (CNINFO & Eastmoney dual-source fallback)."
                        ),
                        style = CodeTextStyle.copy(fontSize = 11.sp),
                        color = colors.textMuted
                    )
                }
            }
            digest == null || !digest.isSupportedMarket -> {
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
                            "公告排雷与财报窗口当前仅支持沪深 A 股（0/3/6 开头 6 位代码）。",
                            "Filings risk radar & earnings window currently support Mainland A-Shares only."
                        ),
                        style = CodeTextStyle.copy(fontSize = 12.sp),
                        color = colors.textSecondary
                    )
                }
            }
            else -> {
                // 致命硬雷置顶警示带
                if (digest.highestRisk14d == AnnouncementRiskLevel.FATAL) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.stockUpPillBg)
                            .border(0.5.dp, colors.stockUp.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = tr("触发近14日致命硬雷（模拟买入已自动硬拦截）", "14-Day Critical Risk Flagged (Auto-buy blocked)"),
                            style = BadgeTextStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                            color = colors.statusError
                        )
                        digest.fatalAlerts14d.take(2).forEach { alert ->
                            Text(
                                text = "• $alert",
                                style = NumericStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
                                color = colors.textPrimary
                            )
                        }
                    }
                }

                // 财报 / 业绩预告窗口提醒
                digest.earningsWindow?.takeIf { it.hasRecentOrUpcoming }?.let { win ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0x18F5A623))
                            .border(0.5.dp, WarningAmber.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(top = 2.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(WarningAmber.copy(alpha = 0.22f))
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        ) {
                            Text(
                                text = win.label.ifBlank { tr("财报窗口", "Earnings") },
                                style = BadgeTextStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.SemiBold),
                                color = WarningAmber
                            )
                        }
                        Text(
                            text = win.summary,
                            style = NumericStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
                            color = colors.textPrimary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // 公告列表（分类快速筛选 + 应用内阅读 PDF + 右侧「问 AI」按需解读）
                if (digest.items.isEmpty()) {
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
                                "近 30 日暂无公开公司公告（数据源：${digest.sourceUsed.ifBlank { "巨潮资讯" }}）",
                                "No public filings in the past 30 days (Source: ${digest.sourceUsed.ifBlank { "CNINFO" }})"
                            ),
                            style = CodeTextStyle.copy(fontSize = 12.sp),
                            color = colors.textSecondary
                        )
                    }
                } else {
                    var selectedFilter by rememberSaveable(digest.symbol) { mutableStateOf(AnnouncementFilterChip.ALL) }
                    val riskCount = remember(digest.items) {
                        digest.items.count {
                            it.riskLevel == AnnouncementRiskLevel.FATAL || it.riskLevel == AnnouncementRiskLevel.WARNING
                        }
                    }
                    val earningsCount = remember(digest.items) {
                        digest.items.count {
                            com.atride.asm.core.rule.AnnouncementRiskClassifier.isEarningsRelatedTitle(it.title)
                        }
                    }
                    val positiveCount = remember(digest.items) {
                        digest.items.count { it.riskLevel == AnnouncementRiskLevel.POSITIVE }
                    }
                    val filteredItems = remember(digest.items, selectedFilter) {
                        when (selectedFilter) {
                            AnnouncementFilterChip.ALL -> digest.items
                            AnnouncementFilterChip.RISK -> digest.items.filter {
                                it.riskLevel == AnnouncementRiskLevel.FATAL || it.riskLevel == AnnouncementRiskLevel.WARNING
                            }
                            AnnouncementFilterChip.EARNINGS -> digest.items.filter {
                                com.atride.asm.core.rule.AnnouncementRiskClassifier.isEarningsRelatedTitle(it.title)
                            }
                            AnnouncementFilterChip.POSITIVE -> digest.items.filter {
                                it.riskLevel == AnnouncementRiskLevel.POSITIVE
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AnnouncementFilterChip.entries.forEach { chip ->
                            val count = when (chip) {
                                AnnouncementFilterChip.ALL -> digest.items.size
                                AnnouncementFilterChip.RISK -> riskCount
                                AnnouncementFilterChip.EARNINGS -> earningsCount
                                AnnouncementFilterChip.POSITIVE -> positiveCount
                            }
                            val active = chip == selectedFilter
                            val activeFg = when (chip) {
                                AnnouncementFilterChip.RISK -> colors.stockUp
                                AnnouncementFilterChip.EARNINGS -> WarningAmber
                                AnnouncementFilterChip.POSITIVE -> colors.stockDown
                                AnnouncementFilterChip.ALL -> colors.textPrimary
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(if (active) colors.bgInteractive else colors.bgSurface)
                                    .border(
                                        width = 0.5.dp,
                                        color = if (active) activeFg.copy(alpha = 0.55f) else colors.hairline,
                                        shape = RoundedCornerShape(5.dp)
                                    )
                                    .clickable { selectedFilter = chip }
                                    .padding(horizontal = 9.dp, vertical = 4.dp)
                            ) {
                                val chipLabel = when (chip) {
                                    AnnouncementFilterChip.ALL -> tr("全部", "All")
                                    AnnouncementFilterChip.RISK -> tr("仅风险", "Risks")
                                    AnnouncementFilterChip.EARNINGS -> tr("财报", "Earnings")
                                    AnnouncementFilterChip.POSITIVE -> tr("利好", "Positive")
                                }
                                Text(
                                    text = "$chipLabel $count",
                                    style = BadgeTextStyle.copy(
                                        fontSize = 10.sp,
                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                                    ),
                                    color = if (active) activeFg else colors.textSecondary
                                )
                            }
                        }
                    }

                    if (filteredItems.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(colors.bgSurface)
                                .border(0.5.dp, colors.hairline, RoundedCornerShape(8.dp))
                                .padding(14.dp)
                        ) {
                            Text(
                                text = tr("当前筛选「${selectedFilter.label}」下暂无公告记录", "No filings match the current filter"),
                                style = CodeTextStyle.copy(fontSize = 12.sp),
                                color = colors.textMuted
                            )
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(colors.bgSurface)
                                .border(0.5.dp, colors.hairline, RoundedCornerShape(8.dp))
                        ) {
                            val visibleItems = filteredItems.take(15)
                            visibleItems.forEachIndexed { idx, item ->
                                AnnouncementFlatRow(
                                    item = item,
                                    onOpenDocument = { onOpenDocument(item) },
                                    onAskAi = { onAskAi(item) }
                                )
                                if (idx < visibleItems.lastIndex) {
                                    FintechHairline(modifier = Modifier.padding(horizontal = 12.dp))
                                }
                            }
                        }
                    }

                    Text(
                        text = tr(
                            "数据源：${digest.sourceUsed.ifBlank { "巨潮资讯" }} · 点击标题直接应用内阅读 PDF 原文，点击「问 AI」按需解读",
                            "Source: ${digest.sourceUsed.ifBlank { "CNINFO" }} · Tap title for in-app PDF reader, or tap Ask AI to analyze"
                        ),
                        style = CodeTextStyle.copy(fontSize = 10.sp, lineHeight = 15.sp),
                        color = colors.textMuted
                    )
                }
            }
        }
    }
}

private enum class AnnouncementFilterChip(val label: String) {
    ALL("全部"),
    RISK("仅风险"),
    EARNINGS("财报"),
    POSITIVE("利好")
}

@Composable
private fun AnnouncementFlatRow(
    item: StockAnnouncementItem,
    onOpenDocument: () -> Unit,
    onAskAi: () -> Unit
) {
    val colors = FintechTheme.colors
    val (tagFg, tagBg, tagText) = announcementItemVisual(item)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenDocument)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(3.dp))
                        .background(tagBg)
                        .padding(horizontal = 5.dp, vertical = 1.5.dp)
                ) {
                    Text(
                        text = tagText,
                        style = BadgeTextStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.SemiBold),
                        color = tagFg,
                        maxLines = 1
                    )
                }
                Text(
                    text = item.publishDate,
                    style = CodeTextStyle.copy(fontSize = 10.sp),
                    color = colors.textMuted
                )
                if (item.sourceName.isNotBlank()) {
                    val suffix = if (item.detailUrl.endsWith(".PDF", ignoreCase = true)) "${item.sourceName} PDF" else item.sourceName
                    Text(
                        text = suffix,
                        style = CodeTextStyle.copy(fontSize = 10.sp),
                        color = colors.textMuted,
                        maxLines = 1
                    )
                }
            }
            Text(
                text = item.title,
                style = NumericStyle.copy(fontSize = 12.5.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
                color = colors.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        Box(
            modifier = Modifier
                .padding(top = 2.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(AiAccentContainer)
                .border(0.5.dp, AiAccent.copy(alpha = 0.4f), RoundedCornerShape(5.dp))
                .clickable(onClick = onAskAi)
                .padding(horizontal = 8.dp, vertical = 5.dp)
        ) {
            Text(
                text = tr("问 AI", "Ask AI"),
                style = BadgeTextStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                color = AiAccent
            )
        }
    }
}

@Composable
private fun announcementLevelVisual(
    level: AnnouncementRiskLevel,
    tag: String?
): Triple<Color, Color, String> {
    val colors = FintechTheme.colors
    return when (level) {
        AnnouncementRiskLevel.FATAL -> Triple(colors.statusError, colors.stockUpPillBg, tr("硬雷·${tag ?: "高危"}", "Critical · ${tag ?: "High"}"))
        AnnouncementRiskLevel.WARNING -> Triple(WarningAmber, Color(0x24F5A623), tr("关注·${tag ?: "负面"}", "Watch · ${tag ?: "Risk"}"))
        AnnouncementRiskLevel.POSITIVE -> Triple(colors.statusOk, colors.stockDownPillBg, tr("利好·${tag ?: "催化"}", "Positive · ${tag ?: "Catalyst"}"))
        AnnouncementRiskLevel.NEUTRAL -> Triple(colors.textSecondary, colors.bgSurface, tr("近14日平稳", "14D Routine"))
    }
}

@Composable
private fun announcementItemVisual(item: StockAnnouncementItem): Triple<Color, Color, String> {
    val colors = FintechTheme.colors
    val label = item.riskTag.takeIf { it.isNotBlank() } ?: item.riskLevel.localizedLabel()
    return when (item.riskLevel) {
        AnnouncementRiskLevel.FATAL -> Triple(colors.statusError, colors.stockUpPillBg, label)
        AnnouncementRiskLevel.WARNING -> Triple(WarningAmber, Color(0x24F5A623), label)
        AnnouncementRiskLevel.POSITIVE -> Triple(colors.statusOk, colors.stockDownPillBg, label)
        AnnouncementRiskLevel.NEUTRAL -> Triple(colors.textSecondary, colors.bgCanvas, label)
    }
}

@Composable
private fun ManualRerunReasonDialog(
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val colors = FintechTheme.colors
    val defaultReason = tr("手动重新评估收盘信号", "Manual re-evaluation")
    var reason by rememberSaveable { mutableStateOf(defaultReason) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.bgSurface,
        title = {
            Text(
                text = tr("手动重跑日线决策", "Manual Re-run"),
                style = StockNameStyle.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = tr(
                        "手动重跑会生成一条新版本记录，不会覆盖历史决策，并将记录此次重跑原因。",
                        "Re-running creates a new version without overwriting history and records your reason."
                    ),
                    style = NumericStyle.copy(fontSize = 12.sp, lineHeight = 18.sp),
                    color = colors.textSecondary
                )
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    label = { Text(tr("重跑原因", "Reason")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(reason) },
                colors = ButtonDefaults.buttonColors(containerColor = BrandPrimary),
                shape = RoundedCornerShape(6.dp)
            ) {
                Text(tr("确认重跑", "Re-run"))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(tr("取消", "Cancel"), color = colors.textSecondary)
            }
        }
    )
}

private fun fmtOpt(v: Double): String = if (v.isNaN()) "—" else String.format(Locale.US, "%.2f", v)
private fun fmtPct(v: Double): String = if (v.isNaN()) "—" else String.format(Locale.US, "%.2f%%", v)

private fun formatVolume(vol: Long): String = when {
    vol <= 0L -> "—"
    else -> MarketFormatters.formatCompactAmount(vol.toDouble(), MarketFormatters.isChineseLocale())
}

@Composable
private fun Stock.priceColorVsPreClose(price: Double): Color {
    val colors = FintechTheme.colors
    if (price.isNaN() || preClose.isNaN()) return colors.textPrimary
    val isUp = price >= preClose
    return when {
        colors.isRedUp -> if (isUp) colors.stockUp else colors.stockDown
        else -> if (isUp) colors.stockDown else colors.stockUp
    }
}

@DevicePreviews
@Composable
private fun StockDetailScreenDevicePreview() {
    StockMonitorPreview {
        StockDetailContent(
            state = PreviewFixtures.stockDetailState,
            onBack = {},
            onIntent = {}
        )
    }
}

@ThemePreviews
@Composable
private fun StockDetailScreenThemePreview() {
    StockMonitorAdaptiveThemePreview {
        StockDetailContent(
            state = PreviewFixtures.stockDetailState,
            onBack = {},
            onIntent = {}
        )
    }
}

@ThemePreviews
@Composable
private fun StockDetailIntradayPreview() {
    StockMonitorAdaptiveThemePreview {
        StockDetailContent(
            state = PreviewFixtures.stockDetailState.copy(selectedPeriod = ChartPeriod.TIMELINE),
            onBack = {},
            onIntent = {}
        )
    }
}

@ThemePreviews
@Composable
private fun StockDetailAnnouncementsPreview() {
    StockMonitorAdaptiveThemePreview {
        StockDetailContent(
            state = PreviewFixtures.stockDetailState.copy(
                selectedBottomSection = DetailBottomSection.ANNOUNCEMENTS
            ),
            onBack = {},
            onIntent = {}
        )
    }
}

@ComponentThemePreviews
@Composable
private fun ManualRerunReasonDialogPreview() {
    StockMonitorAdaptiveThemePreview {
        ManualRerunReasonDialog(
            onDismiss = {},
            onConfirm = {}
        )
    }
}
