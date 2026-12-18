package com.atride.asm.feature.ledger.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.atride.asm.R
import com.atride.asm.core.adaptive.AppWindowInfo
import com.atride.asm.core.adaptive.rememberAppWindowInfo
import com.atride.asm.core.format.MarketFormatters
import com.atride.asm.core.model.PersonalLedgerSummary
import com.atride.asm.core.model.PersonalPosition
import com.atride.asm.core.model.PersonalTradeRecord
import com.atride.asm.core.model.PersonalTradeSide
import com.atride.asm.core.prefs.LocalAppPreferencesController
import com.atride.asm.feature.ledger.PersonalLedgerViewModel
import com.atride.asm.feature.ledger.model.LedgerDetailTab
import com.atride.asm.feature.ledger.model.PersonalLedgerUiEffect
import com.atride.asm.feature.ledger.model.PersonalLedgerUiIntent
import com.atride.asm.feature.ledger.model.PersonalLedgerUiState
import com.atride.asm.feature.ledger.model.TradeDialogMode
import com.atride.asm.ui.component.FintechHairline
import com.atride.asm.ui.component.FintechSegmentedTabs
import com.atride.asm.ui.component.MarketBoardTag
import com.atride.asm.ui.component.PercentChangePill
import com.atride.asm.ui.component.fintechRowClickable
import com.atride.asm.ui.i18n.tr
import com.atride.asm.ui.theme.AppIcons
import com.atride.asm.ui.theme.BadgeTextStyle
import com.atride.asm.ui.theme.BrandPrimary
import com.atride.asm.ui.theme.BrandPrimaryContainer
import com.atride.asm.ui.theme.CodeTextStyle
import com.atride.asm.ui.theme.FintechTheme
import com.atride.asm.ui.theme.HeroPriceStyle
import com.atride.asm.ui.theme.MarketTagSz
import com.atride.asm.ui.theme.MarketTagSzBg
import com.atride.asm.ui.theme.NumericStyle
import com.atride.asm.ui.theme.ScreenTitleStyle
import com.atride.asm.ui.theme.StockNameStyle
import com.atride.asm.ui.theme.WarningAmber
import com.atride.asm.ui.theme.WarningContainer
import org.koin.androidx.compose.koinViewModel
import java.util.Locale

@Composable
fun PersonalLedgerScreen(
    openImportOnLaunch: Boolean = false,
    onBack: () -> Unit,
    onNavigateToStockDetail: (symbol: String, accountId: String) -> Unit,
    viewModel: PersonalLedgerViewModel = koinViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val windowInfo = rememberAppWindowInfo()
    var hasAutoOpenedImport by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(openImportOnLaunch) {
        if (openImportOnLaunch && !hasAutoOpenedImport) {
            hasAutoOpenedImport = true
            viewModel.sendIntent(PersonalLedgerUiIntent.OpenImportDialog)
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.effect.collect { effect ->
            when (effect) {
                is PersonalLedgerUiEffect.ShowToast ->
                    Toast.makeText(context, effect.message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    PersonalLedgerContent(
        state = state,
        windowInfo = windowInfo,
        onBack = onBack,
        onIntent = viewModel::sendIntent,
        onNavigateToStockDetail = onNavigateToStockDetail
    )
}

@Composable
internal fun PersonalLedgerContent(
    state: PersonalLedgerUiState,
    windowInfo: AppWindowInfo,
    onBack: () -> Unit,
    onIntent: (PersonalLedgerUiIntent) -> Unit,
    onNavigateToStockDetail: (symbol: String, accountId: String) -> Unit
) {
    val colors = FintechTheme.colors
    val prefsController = LocalAppPreferencesController.current
    val hideBalance = prefsController.prefs.hideBalance

    var activeTabName by rememberSaveable { mutableStateOf(LedgerDetailTab.POSITIONS.name) }
    val activeTab = LedgerDetailTab.entries.firstOrNull { it.name == activeTabName } ?: LedgerDetailTab.POSITIONS

    val positionsListState = rememberLazyListState()
    val tradesListState = rememberLazyListState()
    val summaryScrollState = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bgCanvas)
    ) {
        // 顶部栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.bgCanvas)
                .statusBarsPadding()
                .height(48.dp)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
                Icon(
                    imageVector = AppIcons.ArrowBack,
                    contentDescription = stringResource(R.string.common_back),
                    tint = colors.textPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
            Text(
                text = state.summary.account.name.ifBlank { tr("我的实盘账本", "Personal Live Ledger") },
                style = ScreenTitleStyle.copy(fontSize = 18.sp),
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = prefsController.onToggleHideBalance, modifier = Modifier.size(38.dp)) {
                Icon(
                    imageVector = if (hideBalance) AppIcons.VisibilityOff else AppIcons.Visibility,
                    contentDescription = stringResource(R.string.profile_toggle_privacy),
                    tint = colors.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
            IconButton(
                onClick = { onIntent(PersonalLedgerUiIntent.RefreshQuotes) },
                enabled = !state.isRefreshingQuotes,
                modifier = Modifier.size(38.dp)
            ) {
                Icon(
                    imageVector = AppIcons.Refresh,
                    contentDescription = stringResource(R.string.common_refresh),
                    tint = if (state.isRefreshingQuotes) colors.textMuted else colors.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
            IconButton(
                onClick = { onIntent(PersonalLedgerUiIntent.OpenFeeConfig) },
                modifier = Modifier.size(38.dp)
            ) {
                Icon(
                    imageVector = AppIcons.Tune,
                    contentDescription = tr("费率设置", "Fee Settings"),
                    tint = colors.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        FintechHairline()

        if (windowInfo.canShowTwoPanes) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.TopCenter
            ) {
                Row(
                    modifier = Modifier
                        .widthIn(max = 1200.dp)
                        .fillMaxSize()
                ) {
                    Column(
                        modifier = Modifier
                            .weight(0.42f)
                            .fillMaxHeight()
                            .verticalScroll(summaryScrollState)
                            .padding(16.dp)
                            .navigationBarsPadding(),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        PersonalEquityHeroCard(
                            summary = state.summary,
                            hideBalance = hideBalance
                        )
                        LedgerQuickActionsBar(onIntent = onIntent)
                    }
                    VerticalDivider(thickness = 0.5.dp, color = colors.hairline, modifier = Modifier.fillMaxHeight())
                    Column(
                        modifier = Modifier
                            .weight(0.58f)
                            .fillMaxHeight()
                    ) {
                        LedgerListPane(
                            state = state,
                            activeTab = activeTab,
                            hideBalance = hideBalance,
                            positionsListState = positionsListState,
                            tradesListState = tradesListState,
                            onSelectTab = { activeTabName = it.name },
                            onIntent = onIntent,
                            onNavigateToStockDetail = onNavigateToStockDetail
                        )
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    PersonalEquityHeroCard(
                        summary = state.summary,
                        hideBalance = hideBalance
                    )
                    LedgerQuickActionsBar(onIntent = onIntent)
                }
                FintechHairline()
                LedgerListPane(
                    state = state,
                    activeTab = activeTab,
                    hideBalance = hideBalance,
                    positionsListState = positionsListState,
                    tradesListState = tradesListState,
                    onSelectTab = { activeTabName = it.name },
                    onIntent = onIntent,
                    onNavigateToStockDetail = onNavigateToStockDetail
                )
            }
        }
    }

    // 4 个核心操作弹窗
    if (state.isTradeDialogVisible) {
        LedgerTradeDialog(state = state, onIntent = onIntent)
    }
    if (state.isCashCalibrateVisible) {
        CalibrateCashDialog(
            currentCash = state.summary.account.cashBalance,
            onDismiss = { onIntent(PersonalLedgerUiIntent.CloseCashCalibrate) },
            onConfirm = { cash, note -> onIntent(PersonalLedgerUiIntent.SubmitCashCalibrate(cash, note)) }
        )
    }
    state.calibratingPosition?.let { pos ->
        CalibratePositionDialog(
            position = pos,
            onDismiss = { onIntent(PersonalLedgerUiIntent.ClosePositionCalibrate) },
            onConfirm = { q, avail, cost, note ->
                onIntent(PersonalLedgerUiIntent.SubmitPositionCalibrate(pos, q, avail, cost, note))
            }
        )
    }
    if (state.isFeeConfigVisible) {
        FeeConfigDialog(
            account = state.summary.account,
            onDismiss = { onIntent(PersonalLedgerUiIntent.CloseFeeConfig) },
            onConfirm = { name, cfg -> onIntent(PersonalLedgerUiIntent.SubmitFeeConfig(name, cfg)) }
        )
    }
    if (state.isImportDialogVisible) {
        OcrAndTextImportDialog(state = state, onIntent = onIntent)
    }
}

@Composable
private fun PersonalEquityHeroCard(
    summary: PersonalLedgerSummary,
    hideBalance: Boolean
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
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(3.dp))
                        .background(BrandPrimaryContainer)
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = tr("本地实盘", "LOCAL LIVE"),
                        style = BadgeTextStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.SemiBold),
                        color = BrandPrimary
                    )
                }
                Text(
                    text = tr("总资产 (CNY)", "Total Equity (CNY)"),
                    style = CodeTextStyle.copy(fontSize = 11.sp),
                    color = colors.textSecondary
                )
            }
            Text(
                text = tr(
                    "仓位 ${String.format(Locale.US, "%.1f%%", summary.exposureRatioPct)}",
                    "Exp ${String.format(Locale.US, "%.1f%%", summary.exposureRatioPct)}"
                ),
                style = CodeTextStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                color = BrandPrimary
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (summary.hasConfiguredLedger) {
                    MarketFormatters.formatMoney(summary.totalEquity, hideBalance = hideBalance)
                } else {
                    if (hideBalance) MarketFormatters.MASKED_AMOUNT else "¥0.00"
                },
                style = HeroPriceStyle.copy(fontSize = 28.sp, lineHeight = 32.sp),
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (summary.positions.isNotEmpty()) {
                PercentChangePill(
                    changeRatePct = summary.totalUnrealizedPnlPct,
                    isRedUp = colors.isRedUp
                )
            }
        }

        // 仓位比例细条
        val expFrac = (summary.exposureRatioPct / 100.0).toFloat().coerceIn(0f, 1f)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(colors.bgInteractive)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(expFrac)
                    .fillMaxHeight()
                    .background(BrandPrimary)
            )
        }

        // 4 格核心财务指标
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LedgerHeroMetric(
                label = tr("持仓市值", "Holdings"),
                value = MarketFormatters.formatMoney(summary.totalPositionValue, hideBalance = hideBalance),
                valueColor = colors.textPrimary,
                modifier = Modifier.weight(1f)
            )
            VerticalDivider(thickness = 0.5.dp, color = colors.hairline, modifier = Modifier.padding(vertical = 3.dp))
            LedgerHeroMetric(
                label = tr("可用现金", "Cash"),
                value = MarketFormatters.formatMoney(summary.account.cashBalance, hideBalance = hideBalance),
                valueColor = colors.textPrimary,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 10.dp)
            )
        }

        FintechHairline()

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LedgerHeroMetric(
                label = tr("今日估算盈亏", "Today P&L"),
                value = MarketFormatters.formatSignedMoney(summary.todayPnl, hideBalance = hideBalance),
                valueColor = if (hideBalance) colors.textSecondary else colors.quoteColor(summary.todayPnl),
                modifier = Modifier.weight(1f)
            )
            VerticalDivider(thickness = 0.5.dp, color = colors.hairline, modifier = Modifier.padding(vertical = 3.dp))
            LedgerHeroMetric(
                label = tr("累计浮盈 / 已实现", "Unrealized / Realized"),
                value = if (hideBalance) {
                    MarketFormatters.MASKED_AMOUNT
                } else {
                    "${MarketFormatters.formatSignedMoney(summary.totalUnrealizedPnl)} / ${MarketFormatters.formatSignedMoney(summary.totalRealizedPnl)}"
                },
                valueColor = if (hideBalance) colors.textSecondary else colors.quoteColor(summary.totalUnrealizedPnl),
                modifier = Modifier
                    .weight(1.25f)
                    .padding(start = 10.dp)
            )
        }
    }
}

@Composable
private fun LedgerHeroMetric(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    val colors = FintechTheme.colors
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = CodeTextStyle.copy(fontSize = 10.5.sp), color = colors.textMuted, maxLines = 1)
        Text(
            text = value,
            style = NumericStyle.copy(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold),
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun LedgerQuickActionsBar(
    onIntent: (PersonalLedgerUiIntent) -> Unit
) {
    val colors = FintechTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .height(38.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(BrandPrimaryContainer)
                .border(0.5.dp, BrandPrimary.copy(alpha = 0.65f), RoundedCornerShape(7.dp))
                .clickable { onIntent(PersonalLedgerUiIntent.OpenTradeDialog(TradeDialogMode.BUY)) },
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = tr("+ 记一笔", "+ Trade"),
                style = CodeTextStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                color = BrandPrimary,
                maxLines = 1
            )
        }
        Box(
            modifier = Modifier
                .weight(1.15f)
                .height(38.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(MarketTagSzBg)
                .border(0.5.dp, MarketTagSz.copy(alpha = 0.6f), RoundedCornerShape(7.dp))
                .clickable { onIntent(PersonalLedgerUiIntent.OpenImportDialog) },
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = tr("截图 / 文本导入", "OCR / Paste"),
                style = CodeTextStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                color = MarketTagSz,
                maxLines = 1
            )
        }
        Box(
            modifier = Modifier
                .weight(0.95f)
                .height(38.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(colors.bgSurface)
                .border(0.5.dp, colors.hairline, RoundedCornerShape(7.dp))
                .clickable { onIntent(PersonalLedgerUiIntent.OpenCashCalibrate) },
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = tr("校准现金", "Set Cash"),
                style = CodeTextStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                color = colors.textPrimary,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun LedgerListPane(
    state: PersonalLedgerUiState,
    activeTab: LedgerDetailTab,
    hideBalance: Boolean,
    positionsListState: LazyListState,
    tradesListState: LazyListState,
    onSelectTab: (LedgerDetailTab) -> Unit,
    onIntent: (PersonalLedgerUiIntent) -> Unit,
    onNavigateToStockDetail: (symbol: String, accountId: String) -> Unit
) {
    val colors = FintechTheme.colors
    val positionsLabel = tr("当前持仓 (${state.summary.positions.size})", "Holdings (${state.summary.positions.size})")
    val tradesLabel = tr("交易与校准流水 (${state.trades.size})", "Ledger Log (${state.trades.size})")

    FintechSegmentedTabs(
        items = LedgerDetailTab.entries,
        selected = activeTab,
        labelOf = { tab ->
            when (tab) {
                LedgerDetailTab.POSITIONS -> positionsLabel
                LedgerDetailTab.TRADES -> tradesLabel
            }
        },
        onSelect = onSelectTab
    )

    when (activeTab) {
        LedgerDetailTab.POSITIONS -> {
            if (state.summary.positions.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp, vertical = 32.dp)
                        .navigationBarsPadding(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = tr("还没有录入个人实盘持仓", "No Live Holdings Yet"),
                        style = StockNameStyle.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                        color = colors.textPrimary
                    )
                    Text(
                        text = tr(
                            "支持离线截一张券商持仓图一键识别，或点「+ 记一笔」只填股票、股数和成本价即可；录入后所有 K 线与分时图会自动画出你的实盘成本线。",
                            "Pick a broker screenshot for offline OCR or tap + Trade to add Ticker, Shares, and Cost. Live cost lines will appear automatically on all K-line & intraday charts."
                        ),
                        style = CodeTextStyle.copy(fontSize = 12.sp, lineHeight = 18.sp),
                        color = colors.textSecondary
                    )
                }
            } else {
                LazyColumn(
                    state = positionsListState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    items(state.summary.positions, key = { it.symbol }) { pos ->
                        PersonalPositionRow(
                            position = pos,
                            hideBalance = hideBalance,
                            onClick = { onNavigateToStockDetail(pos.symbol, pos.accountId) },
                            onBuy = { onIntent(PersonalLedgerUiIntent.OpenTradeDialog(TradeDialogMode.BUY, pos)) },
                            onSell = { onIntent(PersonalLedgerUiIntent.OpenTradeDialog(TradeDialogMode.SELL, pos)) },
                            onCalibrate = { onIntent(PersonalLedgerUiIntent.OpenPositionCalibrate(pos)) }
                        )
                        FintechHairline(modifier = Modifier.padding(horizontal = 16.dp))
                    }
                    item(key = "pos_nav_spacer") {
                        Spacer(modifier = Modifier.navigationBarsPadding())
                    }
                }
            }
        }
        LedgerDetailTab.TRADES -> {
            if (state.trades.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = tr("暂无交易或校准流水", "No ledger records yet"),
                        style = CodeTextStyle.copy(fontSize = 12.sp),
                        color = colors.textMuted
                    )
                }
            } else {
                LazyColumn(
                    state = tradesListState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    items(state.trades, key = { it.id }) { record ->
                        PersonalTradeRow(
                            record = record,
                            hideBalance = hideBalance,
                            onDelete = { onIntent(PersonalLedgerUiIntent.DeleteTrade(record.id)) }
                        )
                        FintechHairline(modifier = Modifier.padding(horizontal = 16.dp))
                    }
                    item(key = "trade_nav_spacer") {
                        Spacer(modifier = Modifier.navigationBarsPadding())
                    }
                }
            }
        }
    }
}

@Composable
private fun PersonalPositionRow(
    position: PersonalPosition,
    hideBalance: Boolean,
    onClick: () -> Unit,
    onBuy: () -> Unit,
    onSell: () -> Unit,
    onCalibrate: () -> Unit
) {
    val colors = FintechTheme.colors
    val pnlColor = colors.quoteColor(position.unrealizedPnl)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fintechRowClickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 11.dp),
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
                MarketBoardTag(symbol = position.symbol)
                Text(
                    text = position.stockName,
                    style = StockNameStyle.copy(fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = position.symbol,
                    style = CodeTextStyle.copy(fontSize = 11.sp),
                    color = colors.textMuted
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = MarketFormatters.formatSignedMoney(position.unrealizedPnl, hideBalance = hideBalance),
                    style = NumericStyle.copy(fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold),
                    color = if (hideBalance) colors.textSecondary else pnlColor
                )
                Text(
                    text = String.format(Locale.US, "%+.2f%%", position.unrealizedPnlPct),
                    style = CodeTextStyle.copy(fontSize = 10.5.sp),
                    color = pnlColor
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = tr(
                    "持仓 ${position.quantity} (可卖 ${position.availableQuantity})",
                    "Qty ${position.quantity} (${position.availableQuantity} avail)"
                ),
                style = CodeTextStyle.copy(fontSize = 11.sp),
                color = colors.textSecondary
            )
            Text(
                text = tr(
                    "现价 ${String.format(Locale.US, "%.2f", position.effectivePrice)} / 成本 ${String.format(Locale.US, "%.2f", position.averageCost)}",
                    "Last ${String.format(Locale.US, "%.2f", position.effectivePrice)} / Avg ${String.format(Locale.US, "%.2f", position.averageCost)}"
                ),
                style = CodeTextStyle.copy(fontSize = 11.sp),
                color = colors.textSecondary
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = tr(
                    "市值 ${MarketFormatters.formatMoney(position.marketValue, hideBalance = hideBalance)}",
                    "Val ${MarketFormatters.formatMoney(position.marketValue, hideBalance = hideBalance)}"
                ),
                style = CodeTextStyle.copy(fontSize = 11.sp),
                color = colors.textMuted
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MiniRowActionChip(label = tr("加仓", "Buy"), accent = BrandPrimary, onClick = onBuy)
                MiniRowActionChip(label = tr("卖出", "Sell"), accent = WarningAmber, onClick = onSell)
                MiniRowActionChip(label = tr("校准", "Edit"), accent = colors.textSecondary, onClick = onCalibrate)
            }
        }
    }
}

@Composable
private fun MiniRowActionChip(
    label: String,
    accent: Color,
    onClick: () -> Unit
) {
    val colors = FintechTheme.colors
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(colors.bgSurface)
            .border(0.5.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(4.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = label,
            style = CodeTextStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Medium),
            color = accent
        )
    }
}

@Composable
private fun PersonalTradeRow(
    record: PersonalTradeRecord,
    hideBalance: Boolean,
    onDelete: () -> Unit
) {
    val colors = FintechTheme.colors
    val (badgeLabel, badgeFg, badgeBg) = when (record.side) {
        PersonalTradeSide.BUY -> Triple(tr("买入", "BUY"), colors.quoteGainColor, colors.quoteGainPillBg)
        PersonalTradeSide.SELL -> Triple(tr("卖出", "SELL"), colors.quoteLossColor, colors.quoteLossPillBg)
        PersonalTradeSide.CALIBRATE -> Triple(tr("校准", "SYNC"), BrandPrimary, BrandPrimaryContainer)
        PersonalTradeSide.CASH_ADJUST -> Triple(tr("现金", "CASH"), WarningAmber, WarningContainer)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(3.dp))
                        .background(badgeBg)
                        .padding(horizontal = 5.dp, vertical = 1.5.dp)
                ) {
                    Text(badgeLabel, style = BadgeTextStyle.copy(fontSize = 9.5.sp), color = badgeFg)
                }
                Text(
                    text = record.stockName,
                    style = StockNameStyle.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Medium),
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = record.tradeDate,
                    style = CodeTextStyle.copy(fontSize = 10.5.sp),
                    color = colors.textMuted
                )
            }
            val detail = when (record.side) {
                PersonalTradeSide.CASH_ADJUST -> tr(
                    "校准可用现金至 ${MarketFormatters.formatMoney(record.price, hideBalance = hideBalance)}",
                    "Cash set to ${MarketFormatters.formatMoney(record.price, hideBalance = hideBalance)}"
                )
                PersonalTradeSide.CALIBRATE -> if (record.symbol == "BATCH") {
                    record.note.ifBlank { tr("批量同步持仓", "Batch sync") }
                } else {
                    tr(
                        "${record.quantity}股 · 成本 ¥${String.format(Locale.US, "%.2f", record.price)}",
                        "${record.quantity} sh · Avg ¥${String.format(Locale.US, "%.2f", record.price)}"
                    )
                }
                else -> tr(
                    "${record.quantity}股 @ ¥${String.format(Locale.US, "%.2f", record.price)} · 费用 ¥${String.format(Locale.US, "%.2f", record.fee)}",
                    "${record.quantity} sh @ ¥${String.format(Locale.US, "%.2f", record.price)} · Fee ¥${String.format(Locale.US, "%.2f", record.fee)}"
                )
            }
            Text(
                text = listOf(detail, record.note).filter { it.isNotBlank() && it != detail }.joinToString(" · "),
                style = CodeTextStyle.copy(fontSize = 11.sp),
                color = colors.textSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (record.side == PersonalTradeSide.SELL) {
                Text(
                    text = MarketFormatters.formatSignedMoney(record.realizedPnl, hideBalance = hideBalance),
                    style = NumericStyle.copy(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold),
                    color = if (hideBalance) colors.textSecondary else colors.quoteColor(record.realizedPnl)
                )
            }
            Icon(
                imageVector = AppIcons.Delete,
                contentDescription = tr("删除流水", "Delete"),
                tint = colors.textMuted,
                modifier = Modifier
                    .size(16.dp)
                    .clickable(onClick = onDelete)
            )
        }
    }
}
