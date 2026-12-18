package com.atride.asm.feature.ledger.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atride.asm.core.model.LedgerImportMode
import com.atride.asm.core.model.MarketType
import com.atride.asm.core.model.PersonalAccount
import com.atride.asm.core.model.PersonalFeeConfig
import com.atride.asm.core.model.PersonalPosition
import com.atride.asm.core.model.PersonalTradeSide
import com.atride.asm.core.model.StockSearchCandidate
import com.atride.asm.feature.ledger.domain.PersonalLedgerCalculator
import com.atride.asm.feature.ledger.model.PersonalLedgerUiIntent
import com.atride.asm.feature.ledger.model.PersonalLedgerUiState
import com.atride.asm.feature.ledger.model.TradeDialogMode
import com.atride.asm.feature.ledger.ocr.OcrRowConfidence
import com.atride.asm.feature.ledger.ocr.ParsedHoldingDraftRow
import com.atride.asm.ui.component.FintechHairline
import com.atride.asm.ui.component.MarketBoardTag
import com.atride.asm.ui.i18n.tr
import com.atride.asm.ui.theme.AiAccent
import com.atride.asm.ui.theme.AiAccentContainer
import com.atride.asm.ui.theme.AppIcons
import com.atride.asm.ui.theme.BadgeTextStyle
import com.atride.asm.ui.theme.BrandPrimary
import com.atride.asm.ui.theme.BrandPrimaryContainer
import com.atride.asm.ui.theme.CodeTextStyle
import com.atride.asm.ui.theme.FintechTheme
import com.atride.asm.ui.theme.MarketTagSz
import com.atride.asm.ui.theme.NumericStyle
import com.atride.asm.ui.theme.StockNameStyle
import com.atride.asm.ui.theme.WarningAmber
import com.atride.asm.ui.theme.WarningContainer
import java.util.Locale

/**
 * 极简「记一笔（买入 / 卖出）」弹窗：
 * - 首次建仓或加仓只需填 3 项：搜索股票 + 股数 + 成本/成交价；
 * - 卖出自动列出已有持仓并提供 1/3、1/2、全部快捷按钮，实时预估手续费、剩余现金与已实现盈亏。
 */
@Composable
internal fun LedgerTradeDialog(
    state: PersonalLedgerUiState,
    onIntent: (PersonalLedgerUiIntent) -> Unit
) {
    val colors = FintechTheme.colors
    val account = state.summary.account
    val positions = state.summary.positions

    var mode by rememberSaveable { mutableStateOf(state.tradeDialogMode) }
    var selectedSymbol by rememberSaveable { mutableStateOf(state.tradePresetPosition?.symbol.orEmpty()) }
    var selectedSecId by rememberSaveable { mutableStateOf(state.tradePresetPosition?.secId.orEmpty()) }
    var selectedName by rememberSaveable { mutableStateOf(state.tradePresetPosition?.stockName.orEmpty()) }
    var selectedMarketName by rememberSaveable {
        mutableStateOf((state.tradePresetPosition?.marketType ?: MarketType.A_SHARE).name)
    }
    var qtyText by rememberSaveable { mutableStateOf("") }
    var priceText by rememberSaveable {
        mutableStateOf(
            state.tradePresetPosition?.effectivePrice?.takeIf { it > 0.0 }
                ?.let { String.format(Locale.US, "%.2f", it) }.orEmpty()
        )
    }
    var feeOverrideText by rememberSaveable { mutableStateOf("") }
    var syncCash by rememberSaveable { mutableStateOf(true) }
    var isInitialSnapshot by rememberSaveable { mutableStateOf(false) }
    var noteText by rememberSaveable { mutableStateOf("") }
    var showInlineSearch by remember { mutableStateOf(state.tradePresetPosition == null && mode == TradeDialogMode.BUY) }

    val selectedMarket = remember(selectedMarketName) {
        MarketType.entries.firstOrNull { it.name == selectedMarketName } ?: MarketType.A_SHARE
    }
    val existingPos = remember(positions, selectedSymbol) {
        positions.firstOrNull { it.symbol.equals(selectedSymbol, ignoreCase = true) }
    }

    val parsedQty = qtyText.trim().toIntOrNull() ?: 0
    val parsedPrice = priceText.trim().toDoubleOrNull() ?: 0.0
    val parsedFeeOverride = feeOverrideText.trim().toDoubleOrNull()
    val estAmount = if (parsedQty > 0 && parsedPrice > 0.0) parsedQty * parsedPrice else 0.0
    val estFee = when {
        mode == TradeDialogMode.BUY && isInitialSnapshot -> 0.0
        parsedFeeOverride != null -> parsedFeeOverride.coerceAtLeast(0.0)
        estAmount > 0.0 -> PersonalLedgerCalculator.calculateFee(
            side = if (mode == TradeDialogMode.BUY) PersonalTradeSide.BUY else PersonalTradeSide.SELL,
            amount = estAmount,
            feeConfig = account.feeConfig,
            marketType = selectedMarket,
            symbol = selectedSymbol
        )
        else -> 0.0
    }

    val canSubmit = selectedSymbol.isNotBlank() && parsedQty > 0 && parsedPrice > 0.0 &&
        (mode == TradeDialogMode.BUY || (existingPos != null && parsedQty <= existingPos.quantity))

    AlertDialog(
        onDismissRequest = { onIntent(PersonalLedgerUiIntent.CloseTradeDialog) },
        containerColor = colors.bgSurface,
        modifier = Modifier.widthIn(max = 520.dp),
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = tr("记一笔实盘交易", "Record Live Trade"),
                    style = StockNameStyle.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary
                )
                // 买 / 卖切换胶囊
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(colors.bgCanvas)
                        .border(0.5.dp, colors.hairline, RoundedCornerShape(6.dp))
                        .padding(2.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    val buySelected = mode == TradeDialogMode.BUY
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (buySelected) colors.quoteGainPillBg else Color.Transparent)
                            .clickable {
                                mode = TradeDialogMode.BUY
                                if (selectedSymbol.isBlank()) showInlineSearch = true
                            }
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = tr("买入", "Buy"),
                            style = CodeTextStyle.copy(
                                fontSize = 11.5.sp,
                                fontWeight = if (buySelected) FontWeight.SemiBold else FontWeight.Normal
                            ),
                            color = if (buySelected) colors.quoteGainColor else colors.textSecondary
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (!buySelected) colors.quoteLossPillBg else Color.Transparent)
                            .clickable {
                                mode = TradeDialogMode.SELL
                                showInlineSearch = false
                                if (existingPos == null && positions.isNotEmpty()) {
                                    val first = positions.first()
                                    selectedSymbol = first.symbol
                                    selectedSecId = first.secId
                                    selectedName = first.stockName
                                    selectedMarketName = first.marketType.name
                                    priceText = String.format(Locale.US, "%.2f", first.effectivePrice)
                                }
                            }
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = tr("卖出", "Sell"),
                            style = CodeTextStyle.copy(
                                fontSize = 11.5.sp,
                                fontWeight = if (!buySelected) FontWeight.SemiBold else FontWeight.Normal
                            ),
                            color = if (!buySelected) colors.quoteLossColor else colors.textSecondary
                        )
                    }
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // 1. 标的区域
                if (mode == TradeDialogMode.SELL) {
                    if (positions.isEmpty()) {
                        Text(
                            text = tr("当前暂无可卖持仓，请先录入持仓或导入截图。", "No open holdings to sell yet."),
                            style = CodeTextStyle.copy(fontSize = 12.sp),
                            color = WarningAmber
                        )
                    } else {
                        Text(
                            text = tr("选择要卖出的持仓", "Select Holding"),
                            style = CodeTextStyle.copy(fontSize = 11.sp),
                            color = colors.textMuted
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            positions.forEach { pos ->
                                val isSel = pos.symbol.equals(selectedSymbol, ignoreCase = true)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (isSel) BrandPrimaryContainer else colors.bgCanvas)
                                        .border(
                                            0.5.dp,
                                            if (isSel) BrandPrimary else colors.hairline,
                                            RoundedCornerShape(6.dp)
                                        )
                                        .clickable {
                                            selectedSymbol = pos.symbol
                                            selectedSecId = pos.secId
                                            selectedName = pos.stockName
                                            selectedMarketName = pos.marketType.name
                                            priceText = String.format(Locale.US, "%.2f", pos.effectivePrice)
                                        }
                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        MarketBoardTag(symbol = pos.symbol)
                                        Text(
                                            text = "${pos.stockName} (${pos.symbol})",
                                            style = StockNameStyle.copy(fontSize = 13.sp),
                                            color = colors.textPrimary
                                        )
                                    }
                                    Text(
                                        text = tr("${pos.quantity}股 · 均${fmt2(pos.averageCost)}", "${pos.quantity}sh · ${fmt2(pos.averageCost)}"),
                                        style = CodeTextStyle.copy(fontSize = 11.sp),
                                        color = colors.textSecondary
                                    )
                                }
                            }
                        }
                    }
                } else {
                    // 买入：显示已选股票或展开搜索框
                    if (selectedSymbol.isNotBlank() && !showInlineSearch) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(7.dp))
                                .background(colors.bgCanvas)
                                .border(0.5.dp, BrandPrimary.copy(alpha = 0.55f), RoundedCornerShape(7.dp))
                                .clickable { showInlineSearch = true }
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                MarketBoardTag(symbol = selectedSymbol)
                                Text(
                                    text = "$selectedName ($selectedSymbol)",
                                    style = StockNameStyle.copy(fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold),
                                    color = colors.textPrimary
                                )
                            }
                            Text(
                                text = tr("更换", "Change"),
                                style = CodeTextStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                                color = BrandPrimary
                            )
                        }
                    } else {
                        InlineStockSearchBox(
                            keyword = state.searchKeyword,
                            isSearching = state.isSearchingStock,
                            results = state.searchResults,
                            error = state.searchError,
                            onKeywordChange = { onIntent(PersonalLedgerUiIntent.SearchStock(it)) },
                            onPick = { cand ->
                                selectedSymbol = cand.symbol
                                selectedSecId = cand.secId
                                selectedName = cand.name
                                selectedMarketName = cand.market.name
                                showInlineSearch = false
                                onIntent(PersonalLedgerUiIntent.ClearStockSearch)
                            }
                        )
                    }
                }

                // 2. 股数 + 成交/成本价（核心 2 个数字）
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = qtyText,
                        onValueChange = { qtyText = it.filter { ch -> ch.isDigit() } },
                        label = { Text(tr("股数", "Shares"), style = CodeTextStyle) },
                        placeholder = { Text("100", style = CodeTextStyle) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = priceText,
                        onValueChange = { priceText = filterDecimalInput(it) },
                        label = {
                            Text(
                                if (mode == TradeDialogMode.BUY && isInitialSnapshot) {
                                    tr("成本价", "Avg Cost")
                                } else {
                                    tr("成交价", "Price")
                                },
                                style = CodeTextStyle
                            )
                        },
                        placeholder = { Text("0.00", style = CodeTextStyle) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                }

                // 卖出仓位快捷比例
                if (mode == TradeDialogMode.SELL && existingPos != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            tr("1/3仓", "1/3") to ((existingPos.quantity / 300).coerceAtLeast(1) * 100).coerceAtMost(existingPos.quantity),
                            tr("半仓", "1/2") to ((existingPos.quantity / 200).coerceAtLeast(1) * 100).coerceAtMost(existingPos.quantity),
                            tr("清仓 (${existingPos.quantity})", "All (${existingPos.quantity})") to existingPos.quantity
                        ).forEach { (label, q) ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(colors.bgCanvas)
                                    .border(0.5.dp, colors.hairline, RoundedCornerShape(5.dp))
                                    .clickable { qtyText = q.toString() }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(label, style = CodeTextStyle.copy(fontSize = 11.sp), color = colors.textSecondary)
                            }
                        }
                    }
                }

                // 买入时：老持仓直接建账开关（免佣/不扣现金，填好即走）
                if (mode == TradeDialogMode.BUY) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = tr("录入已有老持仓（直接建账）", "Record Existing Position"),
                                style = CodeTextStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                                color = colors.textPrimary
                            )
                            Text(
                                text = tr("不重复扣减手续费与现金，且当日即可卖", "Skips fees/cash deduction and T+1 lock"),
                                style = CodeTextStyle.copy(fontSize = 10.5.sp),
                                color = colors.textMuted
                            )
                        }
                        Switch(checked = isInitialSnapshot, onCheckedChange = { isInitialSnapshot = it })
                    }
                }

                if (!(mode == TradeDialogMode.BUY && isInitialSnapshot)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (mode == TradeDialogMode.BUY) {
                                tr("同步扣减可用现金", "Deduct from cash")
                            } else {
                                tr("卖出款同步回笼现金", "Add proceeds to cash")
                            },
                            style = CodeTextStyle.copy(fontSize = 12.sp),
                            color = colors.textPrimary
                        )
                        Switch(checked = syncCash, onCheckedChange = { syncCash = it })
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = feeOverrideText,
                            onValueChange = { feeOverrideText = filterDecimalInput(it) },
                            label = { Text(tr("手续费(留空自动算)", "Fee (auto)"), style = CodeTextStyle.copy(fontSize = 11.sp)) },
                            placeholder = { Text(fmt2(estFee), style = CodeTextStyle) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = noteText,
                            onValueChange = { noteText = it },
                            label = { Text(tr("备注(可选)", "Note"), style = CodeTextStyle.copy(fontSize = 11.sp)) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // 实时变动预览
                if (estAmount > 0.0) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(colors.bgCanvas)
                            .border(0.5.dp, colors.hairline, RoundedCornerShape(6.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = tr(
                                "成交额 ¥${fmt2(estAmount)} · 预估费用 ¥${fmt2(estFee)}",
                                "Notional ¥${fmt2(estAmount)} · Est. Fee ¥${fmt2(estFee)}"
                            ),
                            style = CodeTextStyle.copy(fontSize = 11.sp),
                            color = colors.textSecondary
                        )
                        if (mode == TradeDialogMode.BUY) {
                            val oldQty = existingPos?.quantity ?: 0
                            val oldCost = if (existingPos != null) oldQty * existingPos.averageCost else 0.0
                            val nextAvg = (oldCost + estAmount + estFee) / (oldQty + parsedQty)
                            Text(
                                text = tr(
                                    "变动后持仓 ${oldQty + parsedQty} 股 · 新均价 ¥${fmt3(nextAvg)}",
                                    "Post-trade ${oldQty + parsedQty} sh · New Avg ¥${fmt3(nextAvg)}"
                                ),
                                style = NumericStyle.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
                                color = BrandPrimary
                            )
                        } else if (existingPos != null) {
                            val estPnl = (estAmount - estFee) - parsedQty * existingPos.averageCost
                            val pnlColor = colors.quoteColor(estPnl)
                            Text(
                                text = tr(
                                    "预计已实现盈亏 ${String.format(Locale.US, "%+.2f", estPnl)}（剩余均价保持 ¥${fmt2(existingPos.averageCost)}）",
                                    "Est. Realized P&L ${String.format(Locale.US, "%+.2f", estPnl)} (Avg stays ¥${fmt2(existingPos.averageCost)})"
                                ),
                                style = NumericStyle.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
                                color = pnlColor
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = canSubmit,
                onClick = {
                    if (mode == TradeDialogMode.BUY) {
                        onIntent(
                            PersonalLedgerUiIntent.SubmitBuy(
                                symbol = selectedSymbol,
                                secId = selectedSecId,
                                stockName = selectedName.ifBlank { selectedSymbol },
                                marketType = selectedMarket,
                                quantity = parsedQty,
                                price = parsedPrice,
                                feeOverride = parsedFeeOverride,
                                syncCash = syncCash,
                                isInitialSnapshot = isInitialSnapshot,
                                note = noteText
                            )
                        )
                    } else {
                        onIntent(
                            PersonalLedgerUiIntent.SubmitSell(
                                symbol = selectedSymbol,
                                quantity = parsedQty,
                                price = parsedPrice,
                                feeOverride = parsedFeeOverride,
                                syncCash = syncCash,
                                note = noteText
                            )
                        )
                    }
                }
            ) {
                Text(
                    text = if (mode == TradeDialogMode.BUY) tr("确认买入", "Confirm Buy") else tr("确认卖出", "Confirm Sell"),
                    color = if (canSubmit) BrandPrimary else colors.textMuted,
                    fontWeight = FontWeight.SemiBold
                )
            }
        },
        dismissButton = {
            TextButton(onClick = { onIntent(PersonalLedgerUiIntent.CloseTradeDialog) }) {
                Text(tr("取消", "Cancel"), color = colors.textSecondary)
            }
        }
    )
}

@Composable
internal fun CalibrateCashDialog(
    currentCash: Double,
    onDismiss: () -> Unit,
    onConfirm: (Double, String) -> Unit
) {
    val colors = FintechTheme.colors
    var cashText by rememberSaveable {
        mutableStateOf(if (currentCash > 0.0) String.format(Locale.US, "%.2f", currentCash) else "")
    }
    var noteText by rememberSaveable { mutableStateOf("") }
    val parsed = cashText.trim().toDoubleOrNull()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.bgSurface,
        modifier = Modifier.widthIn(max = 460.dp),
        title = {
            Text(
                text = tr("校准可用现金", "Calibrate Available Cash"),
                style = StockNameStyle.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = tr(
                        "直接输入券商 App 里当前的「可用资金」，用于银证转账、分红或打新后的一键对齐。",
                        "Enter your broker's current available cash to sync after transfers or dividends."
                    ),
                    style = CodeTextStyle.copy(fontSize = 11.5.sp, lineHeight = 17.sp),
                    color = colors.textSecondary
                )
                OutlinedTextField(
                    value = cashText,
                    onValueChange = { cashText = filterDecimalInput(it) },
                    label = { Text(tr("可用现金 (CNY)", "Cash Balance"), style = CodeTextStyle) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    label = { Text(tr("备注（可选，如银证转入）", "Note (optional)"), style = CodeTextStyle) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = parsed != null && parsed >= 0.0,
                onClick = { parsed?.let { onConfirm(it, noteText) } }
            ) {
                Text(tr("保存校准", "Save"), color = BrandPrimary, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(tr("取消", "Cancel"), color = colors.textSecondary)
            }
        }
    )
}

@Composable
internal fun CalibratePositionDialog(
    position: PersonalPosition,
    onDismiss: () -> Unit,
    onConfirm: (qty: Int, availQty: Int, avgCost: Double, note: String) -> Unit
) {
    val colors = FintechTheme.colors
    var qtyText by rememberSaveable(position.symbol) { mutableStateOf(position.quantity.toString()) }
    var availText by rememberSaveable(position.symbol) { mutableStateOf(position.availableQuantity.toString()) }
    var costText by rememberSaveable(position.symbol) {
        mutableStateOf(String.format(Locale.US, "%.3f", position.averageCost).trimEnd('0').trimEnd('.'))
    }
    var noteText by rememberSaveable(position.symbol) { mutableStateOf("") }

    val parsedQty = qtyText.trim().toIntOrNull()
    val parsedAvail = availText.trim().toIntOrNull() ?: parsedQty ?: 0
    val parsedCost = costText.trim().toDoubleOrNull()
    val valid = parsedQty != null && parsedQty >= 0 && (parsedQty == 0 || (parsedCost != null && parsedCost > 0.0))

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.bgSurface,
        modifier = Modifier.widthIn(max = 480.dp),
        title = {
            Text(
                text = tr("校准持仓 · ${position.stockName}", "Calibrate · ${position.stockName}"),
                style = StockNameStyle.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = tr(
                        "直接按券商 App 当前数字覆盖股数与成本价（股数填 0 即可移出持仓）。",
                        "Directly override shares and average cost to match your broker (set shares to 0 to clear)."
                    ),
                    style = CodeTextStyle.copy(fontSize = 11.5.sp, lineHeight = 17.sp),
                    color = colors.textSecondary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = qtyText,
                        onValueChange = {
                            val clean = it.filter { ch -> ch.isDigit() }
                            qtyText = clean
                            if (availText.toIntOrNull()?.let { a -> (clean.toIntOrNull() ?: 0) < a } == true) {
                                availText = clean
                            }
                        },
                        label = { Text(tr("总股数", "Shares"), style = CodeTextStyle) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = availText,
                        onValueChange = { availText = it.filter { ch -> ch.isDigit() } },
                        label = { Text(tr("可卖股数", "Avail"), style = CodeTextStyle) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = costText,
                    onValueChange = { costText = filterDecimalInput(it) },
                    label = { Text(tr("持仓成本价", "Average Cost"), style = CodeTextStyle) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    label = { Text(tr("校准原因（可选，如分红除权/做T对齐）", "Note (optional)"), style = CodeTextStyle) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    if (parsedQty != null) {
                        onConfirm(parsedQty, parsedAvail.coerceIn(0, parsedQty), parsedCost ?: 0.0, noteText)
                    }
                }
            ) {
                Text(tr("确认校准", "Apply"), color = BrandPrimary, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(tr("取消", "Cancel"), color = colors.textSecondary)
            }
        }
    )
}

@Composable
internal fun FeeConfigDialog(
    account: PersonalAccount,
    onDismiss: () -> Unit,
    onConfirm: (String, PersonalFeeConfig) -> Unit
) {
    val colors = FintechTheme.colors
    var nameText by rememberSaveable { mutableStateOf(account.name) }
    var commBpsText by rememberSaveable {
        mutableStateOf(String.format(Locale.US, "%.2f", account.feeConfig.commissionRate * 10000.0))
    }
    var minCommText by rememberSaveable {
        mutableStateOf(String.format(Locale.US, "%.1f", account.feeConfig.minCommission))
    }
    var stampBpsText by rememberSaveable {
        mutableStateOf(String.format(Locale.US, "%.1f", account.feeConfig.stampDutyRate * 10000.0))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.bgSurface,
        modifier = Modifier.widthIn(max = 460.dp),
        title = {
            Text(
                text = tr("实盘账本与券商费率", "Ledger & Broker Fee Config"),
                style = StockNameStyle.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = nameText,
                    onValueChange = { nameText = it },
                    label = { Text(tr("账户名称", "Account Name"), style = CodeTextStyle) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = commBpsText,
                        onValueChange = { commBpsText = filterDecimalInput(it) },
                        label = { Text(tr("佣金(万分之)", "Comm (bps)"), style = CodeTextStyle) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = minCommText,
                        onValueChange = { minCommText = filterDecimalInput(it) },
                        label = { Text(tr("最低佣金(元)", "Min Fee (¥)"), style = CodeTextStyle) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        tr("标准万2.5(最低5元)", "2.5bps / ¥5 min") to Triple("2.50", "5.0", "5.0"),
                        tr("万1免五", "1bp / No min") to Triple("1.00", "0.0", "5.0")
                    ).forEach { (label, preset) ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(colors.bgCanvas)
                                .border(0.5.dp, colors.hairline, RoundedCornerShape(5.dp))
                                .clickable {
                                    commBpsText = preset.first
                                    minCommText = preset.second
                                    stampBpsText = preset.third
                                }
                                .padding(horizontal = 8.dp, vertical = 5.dp)
                        ) {
                            Text(label, style = CodeTextStyle.copy(fontSize = 11.sp), color = BrandPrimary)
                        }
                    }
                }
                OutlinedTextField(
                    value = stampBpsText,
                    onValueChange = { stampBpsText = filterDecimalInput(it) },
                    label = { Text(tr("卖出印花税(万分之，A股默认5即0.05%)", "Sell Stamp Duty (bps)"), style = CodeTextStyle.copy(fontSize = 11.sp)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val commRate = ((commBpsText.toDoubleOrNull() ?: 2.5) / 10000.0).coerceAtLeast(0.0)
                    val minComm = (minCommText.toDoubleOrNull() ?: 5.0).coerceAtLeast(0.0)
                    val stampRate = ((stampBpsText.toDoubleOrNull() ?: 5.0) / 10000.0).coerceAtLeast(0.0)
                    onConfirm(
                        nameText.trim().ifBlank { "我的实盘" },
                        PersonalFeeConfig(
                            commissionRate = commRate,
                            minCommission = minComm,
                            stampDutyRate = stampRate,
                            transferFeeRate = account.feeConfig.transferFeeRate
                        )
                    )
                }
            ) {
                Text(tr("保存", "Save"), color = BrandPrimary, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(tr("取消", "Cancel"), color = colors.textSecondary)
            }
        }
    )
}

/**
 * 本地离线 OCR 截图识别 + 文本粘贴导入 + 可编辑核对确认弹窗。
 */
@Composable
internal fun OcrAndTextImportDialog(
    state: PersonalLedgerUiState,
    onIntent: (PersonalLedgerUiIntent) -> Unit
) {
    val colors = FintechTheme.colors
    var useTextTab by rememberSaveable { mutableStateOf(false) }
    var pasteText by rememberSaveable { mutableStateOf("") }
    var pickingStockForRowId by remember { mutableStateOf<String?>(null) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onIntent(PersonalLedgerUiIntent.RunOcrScreenshot(uri))
        }
    }

    val draft = state.importDraft

    AlertDialog(
        onDismissRequest = { onIntent(PersonalLedgerUiIntent.CloseImportDialog) },
        containerColor = colors.bgSurface,
        modifier = Modifier.widthIn(max = 560.dp),
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = if (draft == null) {
                        tr("离线 OCR 截图 / 文本导入", "Offline OCR / Text Import")
                    } else {
                        tr("核对识别结果", "Review Parsed Holdings")
                    },
                    style = StockNameStyle.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary
                )
                Text(
                    text = tr(
                        "纯手机本地中文识别，截图绝不上传云端",
                        "100% on-device OCR — screenshots never leave your phone"
                    ),
                    style = CodeTextStyle.copy(fontSize = 10.5.sp),
                    color = MarketTagSz
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (state.isParsingImport) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = BrandPrimary
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = tr("本地离线识别并匹配股票行情中…", "Running on-device OCR & verifying quotes…"),
                            style = CodeTextStyle.copy(fontSize = 12.sp),
                            color = colors.textSecondary
                        )
                    }
                } else if (draft == null) {
                    // 入口切换：截图识别 vs 文本粘贴
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(colors.bgCanvas)
                            .border(0.5.dp, colors.hairline, RoundedCornerShape(6.dp))
                            .padding(2.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(4.dp))
                                .background(if (!useTextTab) BrandPrimaryContainer else Color.Transparent)
                                .clickable { useTextTab = false }
                                .padding(vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = tr("持仓截图识别", "Screenshot OCR"),
                                style = CodeTextStyle.copy(
                                    fontSize = 12.sp,
                                    fontWeight = if (!useTextTab) FontWeight.SemiBold else FontWeight.Normal
                                ),
                                color = if (!useTextTab) BrandPrimary else colors.textSecondary
                            )
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(4.dp))
                                .background(if (useTextTab) BrandPrimaryContainer else Color.Transparent)
                                .clickable { useTextTab = true }
                                .padding(vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = tr("文本 / CSV 粘贴", "Paste Text"),
                                style = CodeTextStyle.copy(
                                    fontSize = 12.sp,
                                    fontWeight = if (useTextTab) FontWeight.SemiBold else FontWeight.Normal
                                ),
                                color = if (useTextTab) BrandPrimary else colors.textSecondary
                            )
                        }
                    }

                    if (!useTextTab) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(colors.bgCanvas)
                                .border(0.5.dp, colors.hairline, RoundedCornerShape(8.dp))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = tr(
                                    "兼容同花顺、东方财富、华泰涨乐、招商、中信、国泰君安、通达信等主流券商持仓截图。",
                                    "Supports Tonghuashun, Eastmoney, Huatai, CMB, CITIC, GTJA, and TDX holding screenshots."
                                ),
                                style = CodeTextStyle.copy(fontSize = 11.5.sp, lineHeight = 17.sp),
                                color = colors.textSecondary
                            )
                            Text(
                                text = tr(
                                    "小提示：截图尽量保留「持仓表头（如 持仓/可用、成本/现价）」与持仓行，识别准确率最高；长持仓可分 2 张图选「增量合并」。",
                                    "Tip: Include the table header row for best accuracy. Use Merge mode for multi-screenshot portfolios."
                                ),
                                style = CodeTextStyle.copy(fontSize = 10.5.sp, lineHeight = 16.sp),
                                color = colors.textMuted
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(42.dp)
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(BrandPrimaryContainer)
                                    .border(0.5.dp, BrandPrimary.copy(alpha = 0.7f), RoundedCornerShape(7.dp))
                                    .clickable {
                                        photoPickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = tr("从相册选择持仓截图", "Pick Holdings Screenshot"),
                                    style = StockNameStyle.copy(fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold),
                                    color = BrandPrimary
                                )
                            }
                        }
                    } else {
                        OutlinedTextField(
                            value = pasteText,
                            onValueChange = { pasteText = it },
                            label = { Text(tr("每行一只：代码/名称 股数 成本价", "One per line: Ticker/Name Qty Cost"), style = CodeTextStyle) },
                            placeholder = {
                                Text(
                                    "可用现金 25000\n002594 500 73.50\n贵州茅台 100 1480.00",
                                    style = CodeTextStyle.copy(fontSize = 11.5.sp)
                                )
                            },
                            minLines = 4,
                            maxLines = 8,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(38.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(BrandPrimaryContainer)
                                .border(0.5.dp, BrandPrimary.copy(alpha = 0.7f), RoundedCornerShape(7.dp))
                                .clickable(enabled = pasteText.isNotBlank()) {
                                    onIntent(PersonalLedgerUiIntent.RunPlainTextParse(pasteText))
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = tr("解析文本内容", "Parse Text"),
                                style = CodeTextStyle.copy(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold),
                                color = BrandPrimary
                            )
                        }
                    }

                    state.importError?.let { err ->
                        Text(
                            text = err,
                            style = CodeTextStyle.copy(fontSize = 11.5.sp),
                            color = WarningAmber
                        )
                    }
                } else {
                    // ====== 识别结果可编辑核对视图 ======
                    if (draft.detectedLayoutHint.isNotBlank()) {
                        Text(
                            text = draft.detectedLayoutHint,
                            style = CodeTextStyle.copy(fontSize = 10.5.sp),
                            color = colors.textMuted
                        )
                    }
                    draft.warnings.forEach { w ->
                        Text(
                            text = "• $w",
                            style = CodeTextStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
                            color = WarningAmber
                        )
                    }

                    // 导入模式：全量对齐 vs 增量合并
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            LedgerImportMode.REPLACE_ALL to tr("全量对齐（替换旧持仓）", "Replace All"),
                            LedgerImportMode.MERGE_UPDATE to tr("增量合并（保留旧持仓）", "Merge Update")
                        ).forEach { (m, label) ->
                            val selected = state.importMode == m
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(if (selected) BrandPrimaryContainer else colors.bgCanvas)
                                    .border(0.5.dp, if (selected) BrandPrimary else colors.hairline, RoundedCornerShape(5.dp))
                                    .clickable { onIntent(PersonalLedgerUiIntent.UpdateImportMode(m)) }
                                    .padding(vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    style = CodeTextStyle.copy(
                                        fontSize = 11.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                    ),
                                    color = if (selected) BrandPrimary else colors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    // 识别出的可用现金（可编辑，留空则不改动原现金）
                    var cashInput by remember(draft.detectedCash) {
                        mutableStateOf(
                            draft.detectedCash?.let { String.format(Locale.US, "%.2f", it) }.orEmpty()
                        )
                    }
                    OutlinedTextField(
                        value = cashInput,
                        onValueChange = { raw ->
                            val clean = filterDecimalInput(raw)
                            cashInput = clean
                            onIntent(PersonalLedgerUiIntent.UpdateDraftCash(clean.toDoubleOrNull()))
                        },
                        label = { Text(tr("识别到可用现金（留空则保持原现金不变）", "Detected Cash (leave blank to keep)"), style = CodeTextStyle.copy(fontSize = 11.sp)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth()
                    )

                    // 若用户正在给某一行手动重新搜股票，弹出内嵌搜索框
                    pickingStockForRowId?.let { targetRowId ->
                        val targetRow = draft.rows.firstOrNull { it.tempId == targetRowId }
                        if (targetRow != null) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(BrandPrimaryContainer.copy(alpha = 0.3f))
                                    .border(0.5.dp, BrandPrimary, RoundedCornerShape(7.dp))
                                    .padding(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = tr("重新匹配标的：${targetRow.rawName.ifBlank { "新行" }}", "Match Stock"),
                                        style = CodeTextStyle.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
                                        color = BrandPrimary
                                    )
                                    Text(
                                        text = tr("收起", "Done"),
                                        style = CodeTextStyle.copy(fontSize = 11.sp),
                                        color = colors.textSecondary,
                                        modifier = Modifier.clickable {
                                            pickingStockForRowId = null
                                            onIntent(PersonalLedgerUiIntent.ClearStockSearch)
                                        }
                                    )
                                }
                                val matchedManuallyHint = tr("已手动确认标的", "Matched manually")
                                InlineStockSearchBox(
                                    keyword = state.searchKeyword,
                                    isSearching = state.isSearchingStock,
                                    results = state.searchResults,
                                    error = state.searchError,
                                    onKeywordChange = { onIntent(PersonalLedgerUiIntent.SearchStock(it)) },
                                    onPick = { cand ->
                                        onIntent(
                                            PersonalLedgerUiIntent.UpdateDraftRow(
                                                targetRow.copy(
                                                    resolvedSymbol = cand.symbol,
                                                    resolvedSecId = cand.secId,
                                                    resolvedName = cand.name,
                                                    marketType = cand.market,
                                                    confidence = OcrRowConfidence.HIGH,
                                                    hint = matchedManuallyHint
                                                )
                                            )
                                        )
                                        pickingStockForRowId = null
                                        onIntent(PersonalLedgerUiIntent.ClearStockSearch)
                                    }
                                )
                            }
                        }
                    }

                    // 持仓识别行列表（逐行可编辑）
                    draft.rows.forEach { row ->
                        DraftHoldingEditCard(
                            row = row,
                            onChange = { onIntent(PersonalLedgerUiIntent.UpdateDraftRow(it)) },
                            onPickStock = {
                                pickingStockForRowId = row.tempId
                                onIntent(PersonalLedgerUiIntent.SearchStock(row.rawName))
                            },
                            onRemove = { onIntent(PersonalLedgerUiIntent.RemoveDraftRow(row.tempId)) }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = tr("+ 漏识手动补一条", "+ Add Row"),
                            style = CodeTextStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                            color = BrandPrimary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .clickable { onIntent(PersonalLedgerUiIntent.AddEmptyDraftRow) }
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                        )
                        Text(
                            text = tr("重选截图 / 重贴", "Pick Another"),
                            style = CodeTextStyle.copy(fontSize = 11.5.sp),
                            color = colors.textSecondary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .clickable { onIntent(PersonalLedgerUiIntent.ClearImportDraft) }
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (draft != null && !state.isParsingImport) {
                val validCount = draft.rows.count { it.isValidForImport }
                TextButton(
                    enabled = validCount > 0 || draft.detectedCash != null,
                    onClick = { onIntent(PersonalLedgerUiIntent.ConfirmImportDraft) }
                ) {
                    Text(
                        text = tr("确认同步 ($validCount 只)", "Sync ($validCount)"),
                        color = if (validCount > 0 || draft.detectedCash != null) BrandPrimary else colors.textMuted,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = { onIntent(PersonalLedgerUiIntent.CloseImportDialog) }) {
                Text(tr("关闭", "Close"), color = colors.textSecondary)
            }
        }
    )
}

@Composable
private fun DraftHoldingEditCard(
    row: ParsedHoldingDraftRow,
    onChange: (ParsedHoldingDraftRow) -> Unit,
    onPickStock: () -> Unit,
    onRemove: () -> Unit
) {
    val colors = FintechTheme.colors
    val confColor = when {
        !row.isValidForImport -> colors.statusError
        row.confidence == OcrRowConfidence.HIGH -> MarketTagSz
        row.confidence == OcrRowConfidence.MEDIUM -> BrandPrimary
        else -> WarningAmber
    }
    var qtyInput by remember(row.tempId, row.quantity) {
        mutableStateOf(if (row.quantity > 0) row.quantity.toString() else "")
    }
    var costInput by remember(row.tempId, row.averageCost) {
        mutableStateOf(
            if (row.averageCost > 0.0) {
                String.format(Locale.US, "%.3f", row.averageCost).trimEnd('0').trimEnd('.')
            } else {
                ""
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(7.dp))
            .background(colors.bgCanvas)
            .border(0.5.dp, confColor.copy(alpha = 0.45f), RoundedCornerShape(7.dp))
            .padding(9.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = onPickStock)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(confColor)
                )
                Text(
                    text = if (row.resolvedSymbol.isNotBlank()) {
                        "${row.resolvedName} (${row.resolvedSymbol})"
                    } else {
                        "${row.rawName.ifBlank { tr("点击选择股票", "Tap to pick stock") }} · ${tr("点此匹配代码", "Match code")}"
                    },
                    style = StockNameStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                    color = if (row.resolvedSymbol.isNotBlank()) colors.textPrimary else WarningAmber,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = AppIcons.Close,
                contentDescription = tr("删除", "Remove"),
                tint = colors.textMuted,
                modifier = Modifier
                    .size(16.dp)
                    .clickable(onClick = onRemove)
            )
        }

        if (row.hint.isNotBlank() || row.liveQuotePrice != null) {
            val liveNote = row.liveQuotePrice?.let { tr("现价 ¥${fmt2(it)}", "Last ¥${fmt2(it)}") }.orEmpty()
            Text(
                text = listOf(row.hint, liveNote).filter { it.isNotBlank() }.joinToString(" · "),
                style = CodeTextStyle.copy(fontSize = 10.sp),
                color = colors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = qtyInput,
                onValueChange = { raw ->
                    val clean = raw.filter { it.isDigit() }
                    qtyInput = clean
                    val q = clean.toIntOrNull() ?: 0
                    onChange(row.copy(quantity = q, availableQuantity = q))
                },
                label = { Text(tr("股数", "Qty"), style = CodeTextStyle.copy(fontSize = 10.5.sp)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = costInput,
                onValueChange = { raw ->
                    val clean = filterDecimalInput(raw)
                    costInput = clean
                    onChange(row.copy(averageCost = clean.toDoubleOrNull() ?: 0.0))
                },
                label = { Text(tr("成本价", "Avg Cost"), style = CodeTextStyle.copy(fontSize = 10.5.sp)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun InlineStockSearchBox(
    keyword: String,
    isSearching: Boolean,
    results: List<StockSearchCandidate>,
    error: String?,
    onKeywordChange: (String) -> Unit,
    onPick: (StockSearchCandidate) -> Unit
) {
    val colors = FintechTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedTextField(
            value = keyword,
            onValueChange = onKeywordChange,
            label = { Text(tr("搜索股票代码 / 名称", "Search Ticker / Name"), style = CodeTextStyle) },
            placeholder = { Text(tr("如 002594、比亚迪、腾讯", "e.g. 002594, 00700, NVDA"), style = CodeTextStyle.copy(fontSize = 11.5.sp)) },
            leadingIcon = {
                Icon(AppIcons.Search, contentDescription = null, tint = colors.textMuted, modifier = Modifier.size(16.dp))
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        when {
            isSearching -> Text(
                text = tr("搜索中…", "Searching…"),
                style = CodeTextStyle.copy(fontSize = 11.sp),
                color = colors.textMuted
            )
            error != null -> Text(
                text = error,
                style = CodeTextStyle.copy(fontSize = 11.sp),
                color = colors.statusError
            )
            results.isNotEmpty() -> Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(colors.bgCanvas)
                    .border(0.5.dp, colors.hairline, RoundedCornerShape(6.dp))
            ) {
                results.take(5).forEachIndexed { idx, cand ->
                    if (idx > 0) FintechHairline()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPick(cand) }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            MarketBoardTag(symbol = cand.symbol)
                            Text(
                                text = cand.name,
                                style = StockNameStyle.copy(fontSize = 13.sp),
                                color = colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = cand.symbol,
                            style = CodeTextStyle.copy(fontSize = 11.5.sp),
                            color = colors.textSecondary
                        )
                    }
                }
            }
        }
    }
}

private fun filterDecimalInput(raw: String): String {
    var hasDot = false
    return buildString {
        for (ch in raw) {
            when {
                ch.isDigit() -> append(ch)
                ch == '.' && !hasDot -> {
                    hasDot = true
                    append(ch)
                }
            }
        }
    }
}

private fun fmt2(v: Double): String = String.format(Locale.US, "%.2f", v)
private fun fmt3(v: Double): String = String.format(Locale.US, "%.3f", v).trimEnd('0').trimEnd('.')
