package com.atride.asm.ui.chart

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atride.asm.core.format.MarketFormatters
import com.atride.asm.core.model.CandleBar
import com.atride.asm.core.model.CandleTradeMarker
import com.atride.asm.core.model.TradeMarkerSide
import com.atride.asm.ui.i18n.tr
import com.atride.asm.ui.ComponentThemePreviews
import com.atride.asm.ui.PreviewFixtures
import com.atride.asm.ui.StockMonitorAdaptiveThemePreview
import com.atride.asm.ui.component.FintechHairline
import com.atride.asm.ui.theme.AiAccent
import com.atride.asm.ui.theme.BadgeTextStyle
import com.atride.asm.ui.theme.BrandPrimary
import com.atride.asm.ui.theme.CodeTextStyle
import com.atride.asm.ui.theme.FintechTheme
import com.atride.asm.ui.theme.MarketTagSz
import com.atride.asm.ui.theme.NumericStyle
import com.atride.asm.ui.theme.WarningAmber
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class KlineSubIndicator(val label: String) {
    VOL("成交量"),
    MACD("MACD"),
    KDJ("KDJ"),
    RSI("RSI")
}

internal class KlineIndicators(
    val volMa5: DoubleArray,
    val volMa10: DoubleArray,
    val macdDif: DoubleArray,
    val macdDea: DoubleArray,
    val macdHist: DoubleArray,
    val kdjK: DoubleArray,
    val kdjD: DoubleArray,
    val kdjJ: DoubleArray,
    val rsi6: DoubleArray,
    val rsi12: DoubleArray,
    val rsi24: DoubleArray
)

internal fun computeKlineIndicators(candles: List<CandleBar>): KlineIndicators {
    val n = candles.size
    val volMa5 = DoubleArray(n) { Double.NaN }
    val volMa10 = DoubleArray(n) { Double.NaN }
    val macdDif = DoubleArray(n) { Double.NaN }
    val macdDea = DoubleArray(n) { Double.NaN }
    val macdHist = DoubleArray(n) { Double.NaN }
    val kdjK = DoubleArray(n) { Double.NaN }
    val kdjD = DoubleArray(n) { Double.NaN }
    val kdjJ = DoubleArray(n) { Double.NaN }
    val rsi6 = DoubleArray(n) { Double.NaN }
    val rsi12 = DoubleArray(n) { Double.NaN }
    val rsi24 = DoubleArray(n) { Double.NaN }

    if (n == 0) {
        return KlineIndicators(volMa5, volMa10, macdDif, macdDea, macdHist, kdjK, kdjD, kdjJ, rsi6, rsi12, rsi24)
    }

    // 1. 成交量均线 VOL MA5 / MA10
    val volPrefix = DoubleArray(n + 1)
    for (i in 0 until n) volPrefix[i + 1] = volPrefix[i] + candles[i].volume.toDouble()
    for (i in 0 until n) {
        if (i + 1 >= 5) volMa5[i] = (volPrefix[i + 1] - volPrefix[i + 1 - 5]) / 5.0
        if (i + 1 >= 10) volMa10[i] = (volPrefix[i + 1] - volPrefix[i + 1 - 10]) / 10.0
    }

    // 2. MACD(12, 26, 9) — A 股标准口径 MACD = (DIF - DEA) * 2
    var ema12 = candles[0].close
    var ema26 = candles[0].close
    var dea = 0.0
    for (i in 0 until n) {
        val c = candles[i].close
        if (i > 0) {
            ema12 = ema12 * (11.0 / 13.0) + c * (2.0 / 13.0)
            ema26 = ema26 * (25.0 / 27.0) + c * (2.0 / 27.0)
        }
        val dif = ema12 - ema26
        dea = if (i == 0) dif else (dea * (8.0 / 10.0) + dif * (2.0 / 10.0))
        macdDif[i] = dif
        macdDea[i] = dea
        macdHist[i] = (dif - dea) * 2.0
    }

    // 3. KDJ(9, 3, 3) — A 股标准口径（初值 50）
    var k = 50.0
    var d = 50.0
    for (i in 0 until n) {
        val winStart = (i - 8).coerceAtLeast(0)
        var high9 = Double.NEGATIVE_INFINITY
        var low9 = Double.POSITIVE_INFINITY
        for (j in winStart..i) {
            if (candles[j].high > high9) high9 = candles[j].high
            if (candles[j].low < low9) low9 = candles[j].low
        }
        val rsv = if (high9 > low9) ((candles[i].close - low9) / (high9 - low9)) * 100.0 else 50.0
        k = (2.0 / 3.0) * k + (1.0 / 3.0) * rsv
        d = (2.0 / 3.0) * d + (1.0 / 3.0) * k
        val jVal = 3.0 * k - 2.0 * d
        kdjK[i] = k
        kdjD[i] = d
        kdjJ[i] = jVal
    }

    // 4. RSI(6, 12, 24) — Wilder 平滑
    fun fillRsi(period: Int, target: DoubleArray) {
        var avgGain = 0.0
        var avgLoss = 0.0
        for (i in 1 until n) {
            val diff = candles[i].close - candles[i - 1].close
            val gain = if (diff > 0.0) diff else 0.0
            val loss = if (diff < 0.0) -diff else 0.0
            when {
                i < period -> {
                    avgGain += gain
                    avgLoss += loss
                }
                i == period -> {
                    avgGain = (avgGain + gain) / period
                    avgLoss = (avgLoss + loss) / period
                    target[i] = if (avgLoss == 0.0) 100.0 else 100.0 - 100.0 / (1.0 + avgGain / avgLoss)
                }
                else -> {
                    avgGain = (avgGain * (period - 1) + gain) / period
                    avgLoss = (avgLoss * (period - 1) + loss) / period
                    target[i] = if (avgLoss == 0.0) 100.0 else 100.0 - 100.0 / (1.0 + avgGain / avgLoss)
                }
            }
        }
    }
    fillRsi(6, rsi6)
    fillRsi(12, rsi12)
    fillRsi(24, rsi24)

    return KlineIndicators(volMa5, volMa10, macdDif, macdDea, macdHist, kdjK, kdjD, kdjJ, rsi6, rsi12, rsi24)
}

/**
 * 专业证券终端级交互式 K 线图（同花顺 / 富途 / 雪球范式）：
 * - 主图：红绿蜡烛 + MA5/MA10/MA20/MA60 四均线 + 可视区最高/最低点箭头标注 + 最新收盘虚线价签；
 * - 副图：一键切换 成交量(VOL含均量线) / MACD / KDJ / RSI 四大专业指标；
 * - 交互：浮点无级双指捏合缩放（以两指中心为锚点）+ 单指像素级平滑左右拖动历史 + 点击/长按拖动十字光标 +
 *   自动避让手指的悬浮 OHLCV 详情浮窗 + 单手快捷「− / + / 最新」缩放按钮。
 */
@Composable
fun KlineChart(
    candles: List<CandleBar>,
    isRedUp: Boolean,
    modifier: Modifier = Modifier,
    costPrice: Double? = null,
    costAccentColor: Color = WarningAmber,
    costLabelPrefix: String? = null,
    supportPrice: Double? = null,
    resistancePrice: Double? = null,
    showStructureOverlay: Boolean = false,
    tradeMarkers: Map<Int, CandleTradeMarker> = emptyMap(),
    onScrubCandleChange: (CandleBar?) -> Unit = {}
) {
    val colors = FintechTheme.colors
    val costPrefix = costLabelPrefix ?: tr("成本", "Cost")
    val supportPrefix = tr("支撑", "Sup")
    val resistancePrefix = tr("压力", "Res")
    if (candles.isEmpty()) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Text(
                text = tr("暂无 K 线数据", "No K-line data available"),
                style = CodeTextStyle,
                color = colors.textMuted
            )
        }
        return
    }

    val indicators = remember(candles) { computeKlineIndicators(candles) }
    var activeIndicator by rememberSaveable { mutableStateOf(KlineSubIndicator.VOL) }
    var showTradeMarkers by rememberSaveable { mutableStateOf(true) }
    val hasAnyTradeMarkers = tradeMarkers.isNotEmpty()
    val drawTradeMarkers = hasAnyTradeMarkers && showTradeMarkers

    val minVisibleF = minOf(14, candles.size).toFloat().coerceAtLeast(1f)
    val maxVisibleF = minOf(180, candles.size).toFloat().coerceAtLeast(minVisibleF)
    val defaultVisibleF = minOf(52, candles.size).toFloat().coerceIn(minVisibleF, maxVisibleF)
    val seriesKey = "${candles.size}_${candles.first().date}_${candles.last().date}"

    var visibleCountF by rememberSaveable(seriesKey) { mutableFloatStateOf(defaultVisibleF) }
    var rightEdgeF by rememberSaveable(seriesKey) { mutableFloatStateOf(candles.size.toFloat()) }
    var selectedGlobalIndex by remember(candles) { mutableStateOf<Int?>(null) }

    val visCount = visibleCountF.roundToInt().coerceIn(minVisibleF.toInt(), maxVisibleF.toInt())
    val endExclusive = rightEdgeF.roundToInt().coerceIn(visCount, candles.size)
    val startIdx = (endExclusive - visCount).coerceAtLeast(0)
    val visibleCandles = candles.subList(startIdx, endExclusive)

    val scrubbedCandle = selectedGlobalIndex?.let { idx ->
        if (idx in startIdx until endExclusive) candles[idx] else null
    }
    val activeGlobalIdx = scrubbedCandle?.let { selectedGlobalIndex } ?: (endExclusive - 1)
    val activeCandle = candles[activeGlobalIdx]
    val prevCandleClose = if (activeGlobalIdx > 0) candles[activeGlobalIdx - 1].close else activeCandle.open

    LaunchedEffect(scrubbedCandle) {
        onScrubCandleChange(scrubbedCandle)
    }
    DisposableEffect(Unit) {
        onDispose { onScrubCandleChange(null) }
    }

    val upColor = if (isRedUp) colors.stockUp else colors.stockDown
    val downColor = if (isRedUp) colors.stockDown else colors.stockUp
    val ma5Color = colors.avgPriceLine
    val ma10Color = BrandPrimary
    val ma20Color = AiAccent
    val ma60Color = MarketTagSz
    val hairlineColor = colors.hairline
    val crosshairColor = colors.textSecondary.copy(alpha = 0.85f)
    val axisTextColor = colors.textMuted
    val calloutTextColor = colors.textPrimary
    val latestLineColor = if (activeCandle.close >= activeCandle.open) upColor else downColor
    val tagBgColor = colors.bgInteractive
    val canvasBg = colors.bgCanvas

    val textMeasurer = rememberTextMeasurer()
    val axisStyle = remember(axisTextColor) {
        CodeTextStyle.copy(fontSize = 9.sp, color = axisTextColor)
    }
    val calloutStyle = remember(calloutTextColor) {
        CodeTextStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.Medium, color = calloutTextColor)
    }
    val pillLabelStyle = remember {
        BadgeTextStyle.copy(fontSize = 9.sp, color = Color.White)
    }
    val tradeBadgeLetterStyle = remember {
        BadgeTextStyle.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = Color.White)
    }

    val linePath = remember { Path() }
    val markerPointerPath = remember { Path() }

    // 扫描可见区最高/最低（含 MA 均线）
    var rawMax = Double.NEGATIVE_INFINITY
    var rawMin = Double.POSITIVE_INFINITY
    var peakLocalIdx = 0
    var peakPrice = Double.NEGATIVE_INFINITY
    var troughLocalIdx = 0
    var troughPrice = Double.POSITIVE_INFINITY

    visibleCandles.forEachIndexed { localIdx, bar ->
        if (bar.high > peakPrice) {
            peakPrice = bar.high
            peakLocalIdx = localIdx
        }
        if (bar.low < troughPrice) {
            troughPrice = bar.low
            troughLocalIdx = localIdx
        }
        val hiCandidates = listOf(bar.high, bar.ma5, bar.ma10, bar.ma20, bar.ma60)
        for (v in hiCandidates) {
            if (!v.isNaN() && v > rawMax) rawMax = v
        }
        val loCandidates = listOf(bar.low, bar.ma5, bar.ma10, bar.ma20, bar.ma60)
        for (v in loCandidates) {
            if (!v.isNaN() && v < rawMin) rawMin = v
        }
    }
    if (!rawMax.isFinite() || !rawMin.isFinite()) {
        rawMax = 1.0
        rawMin = 0.0
    }
    val validCostPrice = costPrice?.takeIf { it.isFinite() && it > 0.0 }
    if (validCostPrice != null && validCostPrice in (rawMin * 0.78)..(rawMax * 1.22)) {
        if (validCostPrice > rawMax) rawMax = validCostPrice
        if (validCostPrice < rawMin) rawMin = validCostPrice
    }
    val validSupportPrice = if (showStructureOverlay) supportPrice?.takeIf { it.isFinite() && it > 0.0 } else null
    val validResistancePrice = if (showStructureOverlay) resistancePrice?.takeIf { it.isFinite() && it > 0.0 } else null
    if (validSupportPrice != null && validSupportPrice in (rawMin * 0.85)..(rawMax * 1.15)) {
        if (validSupportPrice < rawMin) rawMin = validSupportPrice
    }
    if (validResistancePrice != null && validResistancePrice in (rawMin * 0.85)..(rawMax * 1.15)) {
        if (validResistancePrice > rawMax) rawMax = validResistancePrice
    }
    val visibleHasTopMarker = drawTradeMarkers && (startIdx until endExclusive).any { gi ->
        val kind = tradeMarkers[gi]?.kind
        kind == TradeMarkerSide.SELL || kind == TradeMarkerSide.BOTH
    }
    val visibleHasBottomMarker = drawTradeMarkers && (startIdx until endExclusive).any { gi ->
        tradeMarkers[gi]?.kind == TradeMarkerSide.BUY
    }
    val rawRange = (rawMax - rawMin).coerceAtLeast(rawMax * 0.006).coerceAtLeast(0.01)
    val maxPrice = rawMax + rawRange * (if (visibleHasTopMarker) 0.17 else 0.09)
    val minPrice = rawMin - rawRange * (if (visibleHasBottomMarker) 0.17 else 0.09)
    val priceRange = (maxPrice - minPrice).coerceAtLeast(0.01)

    val isZoomedOrPanned = abs(visibleCountF - defaultVisibleF) > 1.5f || endExclusive < candles.size

    Column(modifier = modifier) {
        // 1. 顶部四均线实时读数条 (MA5 / MA10 / MA20 / MA60)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("MA5 ${fmtMa(activeCandle.ma5)}", style = CodeTextStyle.copy(fontSize = 10.sp), color = ma5Color, maxLines = 1)
            Text("MA10 ${fmtMa(activeCandle.ma10)}", style = CodeTextStyle.copy(fontSize = 10.sp), color = ma10Color, maxLines = 1)
            Text("MA20 ${fmtMa(activeCandle.ma20)}", style = CodeTextStyle.copy(fontSize = 10.sp), color = ma20Color, maxLines = 1)
            Text("MA60 ${fmtMa(activeCandle.ma60)}", style = CodeTextStyle.copy(fontSize = 10.sp), color = ma60Color, maxLines = 1)
        }

        // 2. 主图 + 副图联动画布（支持无级双指缩放 + 平滑平移 + 十字光标 + 避让悬浮窗）
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("kline_canvas")
                    .pointerInput(candles) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val downTime = System.currentTimeMillis()
                            val startX = down.position.x
                            val startY = down.position.y
                            var prevSingleX = startX
                            var horizontalLocked = false
                            var movedBeyondSlop = false
                            var multiTouchUsed = false
                            var scrubbingCrosshair = selectedGlobalIndex != null

                            while (true) {
                                val event = awaitPointerEvent()
                                val pressedChanges = event.changes.filter { it.pressed }
                                if (pressedChanges.isEmpty()) {
                                    // 单击切换十字光标开关
                                    if (!movedBeyondSlop && !multiTouchUsed) {
                                        val curVis = visibleCountF.roundToInt()
                                            .coerceIn(minVisibleF.toInt(), maxVisibleF.toInt())
                                        val curEnd = rightEdgeF.roundToInt().coerceIn(curVis, candles.size)
                                        val curStart = (curEnd - curVis).coerceAtLeast(0)
                                        val slotW = size.width.toFloat() / curVis.coerceAtLeast(1)
                                        val tappedLocal = (startX / slotW).toInt().coerceIn(0, curVis - 1)
                                        val tappedGlobal = curStart + tappedLocal
                                        selectedGlobalIndex = if (selectedGlobalIndex != null) null else tappedGlobal
                                    }
                                    break
                                }

                                // 双指捏合无级缩放（以两指中点为锚点，浮点精度零丢帧）
                                if (pressedChanges.size >= 2) {
                                    multiTouchUsed = true
                                    movedBeyondSlop = true
                                    scrubbingCrosshair = false
                                    selectedGlobalIndex = null

                                    val zoom = event.calculateZoom()
                                    if (zoom.isFinite() && zoom > 0.05f && abs(zoom - 1f) > 0.0005f) {
                                        event.changes.forEach { it.consume() }
                                        val centroid = event.calculateCentroid(useCurrent = true)
                                        val anchorRatio = if (centroid != Offset.Unspecified && size.width > 0) {
                                            (centroid.x / size.width.toFloat()).coerceIn(0f, 1f)
                                        } else {
                                            0.5f
                                        }
                                        val anchorIdx = (rightEdgeF - visibleCountF) + anchorRatio * visibleCountF
                                        val newVisible = (visibleCountF / zoom).coerceIn(minVisibleF, maxVisibleF)
                                        val newRight = (anchorIdx + (1f - anchorRatio) * newVisible)
                                            .coerceIn(newVisible, candles.size.toFloat())
                                        visibleCountF = newVisible
                                        rightEdgeF = newRight
                                    } else {
                                        event.changes.forEach { it.consume() }
                                    }
                                    // 防止松开一根手指瞬间跳动
                                    prevSingleX = pressedChanges.first().position.x
                                    continue
                                }

                                // 单指处理：如果刚刚结束双指操作，等待松手再开始新拖拽
                                if (multiTouchUsed) {
                                    event.changes.forEach { it.consume() }
                                    continue
                                }

                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break

                                val totalDx = change.position.x - startX
                                val totalDy = change.position.y - startY

                                // 长按 260ms 未明显移动自动激活十字光标查价模式
                                if (!movedBeyondSlop && !scrubbingCrosshair &&
                                    (System.currentTimeMillis() - downTime) >= 260L &&
                                    abs(totalDx) < 12f && abs(totalDy) < 12f
                                ) {
                                    scrubbingCrosshair = true
                                    horizontalLocked = true
                                    movedBeyondSlop = true
                                }

                                if (!horizontalLocked && (abs(totalDx) > 7f || abs(totalDy) > 7f)) {
                                    movedBeyondSlop = true
                                    if (abs(totalDx) >= abs(totalDy) * 0.85f) {
                                        horizontalLocked = true
                                        prevSingleX = change.position.x
                                    } else {
                                        // 纵向滑动立即交还外层列表滚动
                                        break
                                    }
                                }

                                if (horizontalLocked) {
                                    change.consume()
                                    val curVis = visibleCountF.roundToInt()
                                        .coerceIn(minVisibleF.toInt(), maxVisibleF.toInt())
                                    val curEnd = rightEdgeF.roundToInt().coerceIn(curVis, candles.size)
                                    val curStart = (curEnd - curVis).coerceAtLeast(0)
                                    val slotW = size.width.toFloat() / curVis.coerceAtLeast(1)

                                    if (scrubbingCrosshair) {
                                        val localIdx = (change.position.x / slotW).toInt().coerceIn(0, curVis - 1)
                                        selectedGlobalIndex = curStart + localIdx
                                    } else {
                                        val stepDx = change.position.x - prevSingleX
                                        prevSingleX = change.position.x
                                        if (slotW > 0.1f) {
                                            rightEdgeF = (rightEdgeF - stepDx / slotW)
                                                .coerceIn(visibleCountF, candles.size.toFloat())
                                        }
                                    }
                                }
                            }
                        }
                    }
            ) {
                val width = size.width
                val height = size.height
                val mainTop = 2.dp.toPx()
                val mainHeight = height * 0.63f
                val mainBottom = mainTop + mainHeight
                val subHeaderHeight = 18.dp.toPx()
                val subTop = mainBottom + subHeaderHeight
                val subBottom = height - 16.dp.toPx()
                val subHeight = (subBottom - subTop).coerceAtLeast(12f)
                val hairlinePx = 0.5.dp.toPx()

                fun priceToY(price: Double): Float =
                    mainTop + ((maxPrice - price) / priceRange * mainHeight).toFloat()

                // --- A. 主图极细参考网格与右侧刻度 ---
                for (step in 0..2) {
                    val y = mainTop + mainHeight * (step / 2f)
                    drawLine(hairlineColor, Offset(0f, y), Offset(width, y), strokeWidth = hairlinePx)
                    val tickPrice = maxPrice - priceRange * (step / 2.0)
                    val layout = textMeasurer.measure(fmtP(tickPrice), axisStyle)
                    val textY = when (step) {
                        0 -> y + 2.dp.toPx()
                        2 -> y - layout.size.height - 2.dp.toPx()
                        else -> y - layout.size.height / 2f
                    }
                    drawText(
                        textLayoutResult = layout,
                        topLeft = Offset(width - layout.size.width - 6.dp.toPx(), textY)
                    )
                }
                drawLine(hairlineColor, Offset(0f, subTop), Offset(width, subTop), strokeWidth = hairlinePx)
                drawLine(hairlineColor, Offset(0f, subBottom), Offset(width, subBottom), strokeWidth = hairlinePx)

                val slotWidth = width / visibleCandles.size.coerceAtLeast(1)
                val bodyWidth = (slotWidth * 0.68f).coerceIn(1.5.dp.toPx(), 16.dp.toPx())
                val wickWidth = (slotWidth * 0.10f).coerceIn(0.9.dp.toPx(), 1.4.dp.toPx())

                // --- B. 绘制每一根蜡烛（影线 + 实体） ---
                visibleCandles.forEachIndexed { i, candle ->
                    val centerX = (i + 0.5f) * slotWidth
                    val isCandleUp = candle.close >= candle.open
                    val color = if (isCandleUp) upColor else downColor

                    drawLine(
                        color = color,
                        start = Offset(centerX, priceToY(candle.high)),
                        end = Offset(centerX, priceToY(candle.low)),
                        strokeWidth = wickWidth
                    )

                    val topY = priceToY(max(candle.open, candle.close))
                    val bottomY = priceToY(min(candle.open, candle.close))
                    val bodyH = (bottomY - topY).coerceAtLeast(1.dp.toPx())
                    drawRect(
                        color = color,
                        topLeft = Offset(centerX - bodyWidth / 2f, topY),
                        size = Size(bodyWidth, bodyH)
                    )
                }

                // --- C. MA5 / MA10 / MA20 / MA60 均线 ---
                fun drawMainCurve(color: Color, selector: (CandleBar) -> Double) {
                    linePath.reset()
                    var started = false
                    visibleCandles.forEachIndexed { i, candle ->
                        val v = selector(candle)
                        if (v.isNaN()) return@forEachIndexed
                        val x = (i + 0.5f) * slotWidth
                        val y = priceToY(v)
                        if (!started) {
                            linePath.moveTo(x, y)
                            started = true
                        } else {
                            linePath.lineTo(x, y)
                        }
                    }
                    if (started) {
                        drawPath(
                            path = linePath,
                            color = color,
                            style = Stroke(width = 1.15.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                    }
                }
                drawMainCurve(ma5Color) { it.ma5 }
                drawMainCurve(ma10Color) { it.ma10 }
                drawMainCurve(ma20Color) { it.ma20 }
                drawMainCurve(ma60Color) { it.ma60 }

                // --- D. 可视区最高 / 最低价箭头标注（自动避让同根蜡烛上的 B / S / T 标记） ---
                fun drawExtremeCallout(localIdx: Int, price: Double, isPeak: Boolean) {
                    val cx = (localIdx + 0.5f) * slotWidth
                    val cy = priceToY(price)
                    val sameBarKind = if (drawTradeMarkers) tradeMarkers[startIdx + localIdx]?.kind else null
                    val collidesWithMarker = (isPeak && (sameBarKind == TradeMarkerSide.SELL || sameBarKind == TradeMarkerSide.BOTH)) ||
                        (!isPeak && sameBarKind == TradeMarkerSide.BUY)
                    val pointLeft = cx > width * 0.55f
                    val text = if (pointLeft) "${fmtP(price)} →" else "← ${fmtP(price)}"
                    val layout = textMeasurer.measure(text, calloutStyle)
                    val extraHoriz = if (collidesWithMarker) 9.dp.toPx() else 3.dp.toPx()
                    val tx = if (pointLeft) {
                        (cx - layout.size.width - extraHoriz).coerceAtLeast(4.dp.toPx())
                    } else {
                        (cx + extraHoriz).coerceAtMost(width - layout.size.width - 4.dp.toPx())
                    }
                    val ty = if (isPeak) {
                        (cy - layout.size.height - 1.dp.toPx()).coerceAtLeast(mainTop + 1.dp.toPx())
                    } else {
                        (cy + 1.dp.toPx()).coerceAtMost(mainBottom - layout.size.height - 1.dp.toPx())
                    }
                    drawText(textLayoutResult = layout, topLeft = Offset(tx, ty))
                }
                drawExtremeCallout(peakLocalIdx, peakPrice, isPeak = true)
                if (troughLocalIdx != peakLocalIdx) {
                    drawExtremeCallout(troughLocalIdx, troughPrice, isPeak = false)
                }

                // --- D2. 持仓成本虚线参考位（支持个人实盘与模拟多账户，左侧浮签） ---
                var drawnCostY: Float? = null
                if (validCostPrice != null && validCostPrice in minPrice..maxPrice) {
                    val costY = priceToY(validCostPrice).coerceIn(mainTop + 8.dp.toPx(), mainBottom - 8.dp.toPx())
                    drawnCostY = costY
                    drawLine(
                        color = costAccentColor.copy(alpha = 0.78f),
                        start = Offset(0f, costY),
                        end = Offset(width, costY),
                        strokeWidth = 0.9.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 5f), 0f)
                    )
                    val costLayout = textMeasurer.measure("$costPrefix ${fmtP(validCostPrice)}", pillLabelStyle)
                    val padH = 4.dp.toPx()
                    val padV = 1.5.dp.toPx()
                    val pillW = costLayout.size.width + padH * 2
                    val pillH = costLayout.size.height + padV * 2
                    drawRoundRect(
                        color = costAccentColor,
                        topLeft = Offset(3.dp.toPx(), costY - pillH / 2f),
                        size = Size(pillW, pillH),
                        cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                    )
                    drawText(
                        textLayoutResult = costLayout,
                        topLeft = Offset(3.dp.toPx() + padH, costY - costLayout.size.height / 2f)
                    )
                }

                // --- D3. K 线图解支撑 / 压力参考虚线（仅开启图解标注时绘制，自动避让成本浮签） ---
                fun drawStructureGuideLine(price: Double?, prefix: String, guideColor: Color) {
                    if (price == null || price !in minPrice..maxPrice) return
                    val gy = priceToY(price).coerceIn(mainTop + 9.dp.toPx(), mainBottom - 9.dp.toPx())
                    drawLine(
                        color = guideColor.copy(alpha = 0.68f),
                        start = Offset(0f, gy),
                        end = Offset(width, gy),
                        strokeWidth = 0.85.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 5f), 0f)
                    )
                    val layout = textMeasurer.measure("$prefix ${fmtP(price)}", pillLabelStyle)
                    val padH = 4.dp.toPx()
                    val padV = 1.5.dp.toPx()
                    val pillW = layout.size.width + padH * 2
                    val pillH = layout.size.height + padV * 2
                    val nearCostLeft = drawnCostY != null && abs(gy - drawnCostY!!) < 16.dp.toPx()
                    val leftX = if (nearCostLeft) {
                        (width - pillW - 4.dp.toPx()).coerceAtLeast(3.dp.toPx())
                    } else {
                        3.dp.toPx()
                    }
                    drawRoundRect(
                        color = guideColor.copy(alpha = 0.9f),
                        topLeft = Offset(leftX, gy - pillH / 2f),
                        size = Size(pillW, pillH),
                        cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                    )
                    drawText(
                        textLayoutResult = layout,
                        topLeft = Offset(leftX + padH, gy - layout.size.height / 2f)
                    )
                }
                if (showStructureOverlay) {
                    drawStructureGuideLine(validSupportPrice, supportPrefix, MarketTagSz)
                    drawStructureGuideLine(validResistancePrice, resistancePrefix, AiAccent)
                }

                // --- D4. 买卖点 B / S / T 打点标注 + 精确成交价圆点（对标富途 / 同花顺 / 东财规范） ---
                if (drawTradeMarkers) {
                    val badgeSize = 14.dp.toPx()
                    val badgeCorner = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                    val triH = 3.5.dp.toPx()
                    val triHalfW = 3.dp.toPx()
                    val gapPx = 2.5.dp.toPx()
                    val dotOuterR = 3.2.dp.toPx()
                    val dotInnerR = 2.1.dp.toPx()
                    val buyColor = upColor
                    val sellColor = downColor
                    val bothColor = AiAccent

                    visibleCandles.forEachIndexed { localIdx, candle ->
                        val marker = tradeMarkers[startIdx + localIdx] ?: return@forEachIndexed
                        val cx = (localIdx + 0.5f) * slotWidth

                        // 1. K 线柱上的精确成交均价小圆点
                        marker.buyAvgPrice?.takeIf { it in minPrice..maxPrice }?.let { bp ->
                            val py = priceToY(bp).coerceIn(mainTop + dotOuterR, mainBottom - dotOuterR)
                            drawCircle(color = canvasBg, radius = dotOuterR, center = Offset(cx, py))
                            drawCircle(color = buyColor, radius = dotInnerR, center = Offset(cx, py))
                        }
                        marker.sellAvgPrice?.takeIf { it in minPrice..maxPrice }?.let { sp ->
                            val py = priceToY(sp).coerceIn(mainTop + dotOuterR, mainBottom - dotOuterR)
                            drawCircle(color = canvasBg, radius = dotOuterR, center = Offset(cx, py))
                            drawCircle(color = sellColor, radius = dotInnerR, center = Offset(cx, py))
                        }

                        // 2. 尖角箭头 + 大写 B / S / T 徽标（B 在蜡烛下方指上，S / T 在蜡烛上方指下）
                        val badgeColor = when (marker.kind) {
                            TradeMarkerSide.BUY -> buyColor
                            TradeMarkerSide.SELL -> sellColor
                            TradeMarkerSide.BOTH -> bothColor
                        }
                        val boxLeft = (cx - badgeSize / 2f).coerceIn(2.dp.toPx(), width - badgeSize - 2.dp.toPx())
                        val arrowCx = cx.coerceIn(boxLeft + triHalfW + 1f, boxLeft + badgeSize - triHalfW - 1f)
                        val boxTop: Float

                        markerPointerPath.reset()
                        if (marker.kind == TradeMarkerSide.BUY) {
                            val lowY = priceToY(candle.low)
                            val tipY = (lowY + gapPx).coerceIn(mainTop + 2.dp.toPx(), mainBottom - badgeSize - triH - 1.dp.toPx())
                            boxTop = tipY + triH
                            markerPointerPath.moveTo(arrowCx, tipY)
                            markerPointerPath.lineTo(arrowCx - triHalfW, boxTop + 0.6f)
                            markerPointerPath.lineTo(arrowCx + triHalfW, boxTop + 0.6f)
                            markerPointerPath.close()
                        } else {
                            val highY = priceToY(candle.high)
                            val tipY = (highY - gapPx).coerceIn(mainTop + badgeSize + triH + 1.dp.toPx(), mainBottom - 2.dp.toPx())
                            val boxBottom = tipY - triH
                            boxTop = boxBottom - badgeSize
                            markerPointerPath.moveTo(arrowCx, tipY)
                            markerPointerPath.lineTo(arrowCx - triHalfW, boxBottom - 0.6f)
                            markerPointerPath.lineTo(arrowCx + triHalfW, boxBottom - 0.6f)
                            markerPointerPath.close()
                        }

                        drawPath(path = markerPointerPath, color = badgeColor)
                        drawRoundRect(
                            color = badgeColor,
                            topLeft = Offset(boxLeft, boxTop),
                            size = Size(badgeSize, badgeSize),
                            cornerRadius = badgeCorner
                        )
                        val letterLayout = textMeasurer.measure(marker.kind.badgeLetter, tradeBadgeLetterStyle)
                        drawText(
                            textLayoutResult = letterLayout,
                            topLeft = Offset(
                                boxLeft + (badgeSize - letterLayout.size.width) / 2f,
                                boxTop + (badgeSize - letterLayout.size.height) / 2f
                            )
                        )
                    }
                }

                // --- E. 最新收盘虚线与右侧价签（仅在最新 K 线可见且未拖查价时显示） ---
                if (endExclusive == candles.size && scrubbedCandle == null) {
                    val lastBar = visibleCandles.last()
                    val lastY = priceToY(lastBar.close).coerceIn(mainTop + 8.dp.toPx(), mainBottom - 8.dp.toPx())
                    drawLine(
                        color = latestLineColor.copy(alpha = 0.55f),
                        start = Offset(0f, lastY),
                        end = Offset(width, lastY),
                        strokeWidth = 0.7.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f), 0f)
                    )
                    val tagLayout = textMeasurer.measure(fmtP(lastBar.close), pillLabelStyle)
                    val padH = 4.dp.toPx()
                    val padV = 2.dp.toPx()
                    val pillW = tagLayout.size.width + padH * 2
                    val pillH = tagLayout.size.height + padV * 2
                    drawRoundRect(
                        color = latestLineColor,
                        topLeft = Offset(width - pillW - 2.dp.toPx(), lastY - pillH / 2f),
                        size = Size(pillW, pillH),
                        cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                    )
                    drawText(
                        textLayoutResult = tagLayout,
                        topLeft = Offset(width - pillW - 2.dp.toPx() + padH, lastY - tagLayout.size.height / 2f)
                    )
                }

                // --- F. 副图绘制（VOL / MACD / KDJ / RSI） ---
                fun drawSubCurve(values: DoubleArray, minV: Double, maxV: Double, color: Color) {
                    val span = (maxV - minV).coerceAtLeast(1e-6)
                    linePath.reset()
                    var started = false
                    for (localIdx in visibleCandles.indices) {
                        val v = values[startIdx + localIdx]
                        if (v.isNaN()) continue
                        val x = (localIdx + 0.5f) * slotWidth
                        val y = subTop + ((maxV - v) / span * subHeight).toFloat().coerceIn(0f, subHeight)
                        if (!started) {
                            linePath.moveTo(x, y)
                            started = true
                        } else {
                            linePath.lineTo(x, y)
                        }
                    }
                    if (started) {
                        drawPath(
                            path = linePath,
                            color = color,
                            style = Stroke(width = 1.1.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                    }
                }

                when (activeIndicator) {
                    KlineSubIndicator.VOL -> {
                        var maxVol = 1.0
                        for (i in visibleCandles.indices) {
                            val gi = startIdx + i
                            maxVol = max(maxVol, visibleCandles[i].volume.toDouble())
                            if (!indicators.volMa5[gi].isNaN()) maxVol = max(maxVol, indicators.volMa5[gi])
                            if (!indicators.volMa10[gi].isNaN()) maxVol = max(maxVol, indicators.volMa10[gi])
                        }
                        visibleCandles.forEachIndexed { i, candle ->
                            val cx = (i + 0.5f) * slotWidth
                            val barColor = if (candle.close >= candle.open) upColor else downColor
                            val barH = (candle.volume.toFloat() / maxVol.toFloat()) * subHeight
                            drawRect(
                                color = barColor.copy(alpha = 0.72f),
                                topLeft = Offset(cx - bodyWidth / 2f, subBottom - barH),
                                size = Size(bodyWidth, barH.coerceAtLeast(0.8.dp.toPx()))
                            )
                        }
                        drawSubCurve(indicators.volMa5, 0.0, maxVol, ma5Color)
                        drawSubCurve(indicators.volMa10, 0.0, maxVol, ma10Color)
                    }

                    KlineSubIndicator.MACD -> {
                        var maxAbs = 0.01
                        for (i in visibleCandles.indices) {
                            val gi = startIdx + i
                            val dif = indicators.macdDif[gi]
                            val dea = indicators.macdDea[gi]
                            val hist = indicators.macdHist[gi]
                            if (!dif.isNaN()) maxAbs = max(maxAbs, abs(dif))
                            if (!dea.isNaN()) maxAbs = max(maxAbs, abs(dea))
                            if (!hist.isNaN()) maxAbs = max(maxAbs, abs(hist))
                        }
                        maxAbs *= 1.12
                        val zeroY = subTop + subHeight / 2f
                        drawLine(
                            color = hairlineColor,
                            start = Offset(0f, zeroY),
                            end = Offset(width, zeroY),
                            strokeWidth = hairlinePx,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 4f), 0f)
                        )
                        val barW = (bodyWidth * 0.55f).coerceAtLeast(1.2.dp.toPx())
                        for (i in visibleCandles.indices) {
                            val hist = indicators.macdHist[startIdx + i]
                            if (hist.isNaN()) continue
                            val cx = (i + 0.5f) * slotWidth
                            val barH = (abs(hist) / maxAbs * (subHeight / 2f)).toFloat()
                            val isPos = hist >= 0.0
                            drawRect(
                                color = (if (isPos) upColor else downColor).copy(alpha = 0.8f),
                                topLeft = Offset(cx - barW / 2f, if (isPos) zeroY - barH else zeroY),
                                size = Size(barW, barH.coerceAtLeast(0.8.dp.toPx()))
                            )
                        }
                        drawSubCurve(indicators.macdDif, -maxAbs, maxAbs, ma5Color)
                        drawSubCurve(indicators.macdDea, -maxAbs, maxAbs, ma10Color)
                    }

                    KlineSubIndicator.KDJ -> {
                        var lo = 0.0
                        var hi = 100.0
                        for (i in visibleCandles.indices) {
                            val jv = indicators.kdjJ[startIdx + i]
                            if (!jv.isNaN()) {
                                lo = min(lo, jv)
                                hi = max(hi, jv)
                            }
                        }
                        val span = (hi - lo).coerceAtLeast(10.0)
                        for (level in listOf(20.0, 50.0, 80.0)) {
                            val ly = subTop + ((hi - level) / span * subHeight).toFloat()
                            drawLine(
                                color = hairlineColor,
                                start = Offset(0f, ly),
                                end = Offset(width, ly),
                                strokeWidth = hairlinePx,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 5f), 0f)
                            )
                        }
                        drawSubCurve(indicators.kdjK, lo, hi, ma5Color)
                        drawSubCurve(indicators.kdjD, lo, hi, ma10Color)
                        drawSubCurve(indicators.kdjJ, lo, hi, ma20Color)
                    }

                    KlineSubIndicator.RSI -> {
                        for (level in listOf(30.0, 70.0)) {
                            val ly = subTop + ((100.0 - level) / 100.0 * subHeight).toFloat()
                            drawLine(
                                color = hairlineColor,
                                start = Offset(0f, ly),
                                end = Offset(width, ly),
                                strokeWidth = hairlinePx,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 5f), 0f)
                            )
                        }
                        drawSubCurve(indicators.rsi6, 0.0, 100.0, ma5Color)
                        drawSubCurve(indicators.rsi12, 0.0, 100.0, ma10Color)
                        drawSubCurve(indicators.rsi24, 0.0, 100.0, ma20Color)
                    }
                }

                // --- G. 副图顶部实时指标读数 ---
                val subLegend = when (activeIndicator) {
                    KlineSubIndicator.VOL ->
                        "VOL ${fmtVol(activeCandle.volume)}   MA5 ${fmtVolDouble(indicators.volMa5[activeGlobalIdx])}   MA10 ${fmtVolDouble(indicators.volMa10[activeGlobalIdx])}"
                    KlineSubIndicator.MACD ->
                        "MACD(12,26,9)   DIF ${fmtMa(indicators.macdDif[activeGlobalIdx])}   DEA ${fmtMa(indicators.macdDea[activeGlobalIdx])}   M ${fmtMa(indicators.macdHist[activeGlobalIdx])}"
                    KlineSubIndicator.KDJ ->
                        "KDJ(9,3,3)   K ${fmtMa(indicators.kdjK[activeGlobalIdx])}   D ${fmtMa(indicators.kdjD[activeGlobalIdx])}   J ${fmtMa(indicators.kdjJ[activeGlobalIdx])}"
                    KlineSubIndicator.RSI ->
                        "RSI   6:${fmtMa(indicators.rsi6[activeGlobalIdx])}   12:${fmtMa(indicators.rsi12[activeGlobalIdx])}   24:${fmtMa(indicators.rsi24[activeGlobalIdx])}"
                }
                val subLegendLayout = textMeasurer.measure(subLegend, axisStyle)
                drawText(
                    textLayoutResult = subLegendLayout,
                    topLeft = Offset(8.dp.toPx(), mainBottom + (subHeaderHeight - subLegendLayout.size.height) / 2f)
                )

                // --- H. 底部日期起止刻度 ---
                val leftDateLayout = textMeasurer.measure(visibleCandles.first().date, axisStyle)
                val rightDateLayout = textMeasurer.measure(visibleCandles.last().date, axisStyle)
                val dateY = subBottom + 2.dp.toPx()
                drawText(leftDateLayout, topLeft = Offset(6.dp.toPx(), dateY))
                drawText(rightDateLayout, topLeft = Offset(width - rightDateLayout.size.width - 6.dp.toPx(), dateY))
                if (visibleCandles.size >= 10) {
                    val midDate = visibleCandles[visibleCandles.size / 2].date
                    val midLayout = textMeasurer.measure(midDate, axisStyle)
                    drawText(midLayout, topLeft = Offset((width - midLayout.size.width) / 2f, dateY))
                }

                // --- I. 十字光标 + 右轴价签 + 底部日期签 ---
                scrubbedCandle?.let { bar ->
                    val localIdx = (activeGlobalIdx - startIdx).coerceIn(0, visibleCandles.lastIndex)
                    val cx = (localIdx + 0.5f) * slotWidth
                    val cy = priceToY(bar.close).coerceIn(mainTop, mainBottom)

                    drawLine(crosshairColor, Offset(cx, mainTop), Offset(cx, subBottom), strokeWidth = 0.8.dp.toPx())
                    drawLine(crosshairColor, Offset(0f, cy), Offset(width, cy), strokeWidth = 0.8.dp.toPx())
                    drawCircle(color = canvasBg, radius = 4.dp.toPx(), center = Offset(cx, cy))
                    drawCircle(color = crosshairColor, radius = 2.5.dp.toPx(), center = Offset(cx, cy))

                    // 右侧价格轴十字价签
                    val pLayout = textMeasurer.measure(fmtP(bar.close), calloutStyle)
                    val padH = 4.dp.toPx()
                    val padV = 2.dp.toPx()
                    val pW = pLayout.size.width + padH * 2
                    val pH = pLayout.size.height + padV * 2
                    val pTop = (cy - pH / 2f).coerceIn(mainTop, mainBottom - pH)
                    drawRoundRect(
                        color = tagBgColor,
                        topLeft = Offset(width - pW - 2.dp.toPx(), pTop),
                        size = Size(pW, pH),
                        cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                    )
                    drawText(pLayout, topLeft = Offset(width - pW - 2.dp.toPx() + padH, pTop + padV))

                    // 底部日期轴十字日期签
                    val dLayout = textMeasurer.measure(bar.date, calloutStyle)
                    val dW = dLayout.size.width + padH * 2
                    val dH = dLayout.size.height + 2.dp.toPx()
                    val dLeft = (cx - dW / 2f).coerceIn(2.dp.toPx(), width - dW - 2.dp.toPx())
                    drawRoundRect(
                        color = tagBgColor,
                        topLeft = Offset(dLeft, subBottom + 1.dp.toPx()),
                        size = Size(dW, dH),
                        cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                    )
                    drawText(dLayout, topLeft = Offset(dLeft + padH, subBottom + 2.dp.toPx()))
                }
            }

            // 自动避让手指的悬浮 OHLCV + 买卖成交详情浮窗（查价激活时显示）
            scrubbedCandle?.let { bar ->
                val localIdx = (activeGlobalIdx - startIdx).coerceIn(0, visibleCandles.lastIndex)
                val alignRight = localIdx < visibleCandles.size / 2
                KlineCrosshairTooltip(
                    candle = bar,
                    prevClose = prevCandleClose,
                    upColor = upColor,
                    downColor = downColor,
                    tradeMarker = if (drawTradeMarkers) tradeMarkers[activeGlobalIdx] else null,
                    modifier = Modifier
                        .align(if (alignRight) Alignment.TopEnd else Alignment.TopStart)
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                )
            }
        }

        // 3. 底部专业副图切换 + 单手快捷缩放工具栏
        FintechHairline()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                KlineSubIndicator.entries.forEach { ind ->
                    val selected = ind == activeIndicator
                    val interaction = remember { MutableInteractionSource() }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .testTag("kline_sub_${ind.name.lowercase()}")
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (selected) colors.bgInteractive else Color.Transparent)
                            .clickable(interactionSource = interaction, indication = null) {
                                activeIndicator = ind
                            }
                            .padding(horizontal = 7.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = if (ind == KlineSubIndicator.VOL) tr("成交量", "VOL") else ind.label,
                            style = BadgeTextStyle.copy(
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                            ),
                            color = if (selected) colors.textPrimary else colors.textMuted
                        )
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (hasAnyTradeMarkers) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .height(24.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (showTradeMarkers) BrandPrimary.copy(alpha = 0.14f) else colors.bgSurface)
                            .border(
                                width = 0.5.dp,
                                color = if (showTradeMarkers) BrandPrimary.copy(alpha = 0.7f) else colors.hairline,
                                shape = RoundedCornerShape(4.dp)
                            )
                            .clickable { showTradeMarkers = !showTradeMarkers }
                            .padding(horizontal = 7.dp)
                    ) {
                        Text(
                            text = "B/S",
                            style = BadgeTextStyle.copy(
                                fontSize = 10.sp,
                                fontWeight = if (showTradeMarkers) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = if (showTradeMarkers) BrandPrimary else colors.textMuted
                        )
                    }
                }
                if (isZoomedOrPanned) {
                    ZoomMicroButton(
                        label = tr("最新", "Latest"),
                        onClick = {
                            visibleCountF = defaultVisibleF
                            rightEdgeF = candles.size.toFloat()
                            selectedGlobalIndex = null
                        }
                    )
                }
                ZoomMicroButton(
                    label = "−",
                    enabled = visibleCountF < maxVisibleF - 0.5f,
                    onClick = {
                        val next = (visibleCountF * 1.32f).coerceIn(minVisibleF, maxVisibleF)
                        visibleCountF = next
                        rightEdgeF = rightEdgeF.coerceIn(next, candles.size.toFloat())
                        selectedGlobalIndex = null
                    }
                )
                ZoomMicroButton(
                    label = "+",
                    enabled = visibleCountF > minVisibleF + 0.5f,
                    onClick = {
                        val next = (visibleCountF / 1.32f).coerceIn(minVisibleF, maxVisibleF)
                        visibleCountF = next
                        rightEdgeF = rightEdgeF.coerceIn(next, candles.size.toFloat())
                        selectedGlobalIndex = null
                    }
                )
            }
        }
    }
}

@Composable
private fun ZoomMicroButton(
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val colors = FintechTheme.colors
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .height(24.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(colors.bgSurface)
            .border(0.5.dp, colors.hairline, RoundedCornerShape(4.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp)
    ) {
        Text(
            text = label,
            style = NumericStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
            color = if (enabled) colors.textPrimary else colors.textMuted
        )
    }
}

@Composable
private fun KlineCrosshairTooltip(
    candle: CandleBar,
    prevClose: Double,
    upColor: Color,
    downColor: Color,
    tradeMarker: CandleTradeMarker? = null,
    modifier: Modifier = Modifier
) {
    val colors = FintechTheme.colors
    fun priceColor(v: Double): Color = when {
        prevClose <= 0.0 -> colors.textPrimary
        v > prevClose + 1e-6 -> upColor
        v < prevClose - 1e-6 -> downColor
        else -> colors.textPrimary
    }

    val pctColor = when {
        candle.changeRate.isNaN() -> colors.textPrimary
        candle.changeRate > 0.005 -> upColor
        candle.changeRate < -0.005 -> downColor
        else -> colors.stockFlat
    }

    Column(
        modifier = modifier
            .width(if (tradeMarker != null) 156.dp else 136.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(colors.bgSurface.copy(alpha = 0.94f))
            .border(0.5.dp, colors.hairline, RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(
            text = candle.date,
            style = CodeTextStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
            color = colors.textPrimary
        )
        FintechHairline()
        TooltipMetricRow(tr("开盘", "Open"), fmtP(candle.open), priceColor(candle.open))
        TooltipMetricRow(tr("最高", "High"), fmtP(candle.high), priceColor(candle.high))
        TooltipMetricRow(tr("最低", "Low"), fmtP(candle.low), priceColor(candle.low))
        TooltipMetricRow(tr("收盘", "Close"), fmtP(candle.close), priceColor(candle.close))
        TooltipMetricRow(
            label = tr("涨幅", "Chg %"),
            value = if (candle.changeRate.isNaN()) "—" else String.format(Locale.US, "%+.2f%%", candle.changeRate),
            valueColor = pctColor
        )
        if (!candle.amplitude.isNaN()) {
            TooltipMetricRow(tr("振幅", "Amp"), String.format(Locale.US, "%.2f%%", candle.amplitude), colors.textSecondary)
        }
        TooltipMetricRow(tr("成交", "Vol"), fmtVol(candle.volume), colors.textSecondary)
        if (tradeMarker != null) {
            FintechHairline()
            if (tradeMarker.buyQuantity > 0 && tradeMarker.buyAvgPrice != null) {
                TooltipMetricRow(
                    label = tr("B 买入", "B Buy"),
                    value = "${tradeMarker.buyQuantity}${tr("股", "")} @${fmtP(tradeMarker.buyAvgPrice)}",
                    valueColor = upColor
                )
            }
            if (tradeMarker.sellQuantity > 0 && tradeMarker.sellAvgPrice != null) {
                TooltipMetricRow(
                    label = tr("S 卖出", "S Sell"),
                    value = "${tradeMarker.sellQuantity}${tr("股", "")} @${fmtP(tradeMarker.sellAvgPrice)}",
                    valueColor = downColor
                )
            }
            if (tradeMarker.sellQuantity > 0 && abs(tradeMarker.realizedPnl) >= 0.01) {
                val pnlColor = if (tradeMarker.realizedPnl >= 0.0) upColor else downColor
                TooltipMetricRow(
                    label = tr("已实现", "P&L"),
                    value = String.format(Locale.US, "%+.2f", tradeMarker.realizedPnl),
                    valueColor = pnlColor
                )
            }
        }
    }
}

@Composable
private fun TooltipMetricRow(label: String, value: String, valueColor: Color) {
    val colors = FintechTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, style = CodeTextStyle.copy(fontSize = 10.sp), color = colors.textMuted)
        Text(
            text = value,
            style = NumericStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Medium),
            color = valueColor
        )
    }
}

private fun fmtP(v: Double): String = String.format(Locale.US, "%.2f", v)
private fun fmtMa(v: Double): String = if (v.isNaN()) "—" else String.format(Locale.US, "%.2f", v)

private fun fmtVol(v: Long): String = when {
    v <= 0L -> "—"
    else -> MarketFormatters.formatCompactAmount(v.toDouble(), MarketFormatters.isChineseLocale())
}

private fun fmtVolDouble(v: Double): String = if (v.isNaN() || v <= 0.0) "—" else fmtVol(v.toLong())

@ComponentThemePreviews
@Composable
private fun KlineChartPreview() {
    StockMonitorAdaptiveThemePreview(fillWidth = true) {
        KlineChart(
            candles = PreviewFixtures.dailyCandles,
            isRedUp = true,
            modifier = Modifier
                .fillMaxWidth()
                .height(340.dp)
        )
    }
}
