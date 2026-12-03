package com.atride.asm.ui.chart

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atride.asm.core.model.CandleBar
import com.atride.asm.ui.theme.AiAccent
import com.atride.asm.ui.theme.BrandPrimary
import com.atride.asm.ui.theme.StockGreenDown
import com.atride.asm.ui.theme.StockRedUp
import com.atride.asm.ui.theme.WarningAmber
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 纯 Compose Canvas 实现的交互式 K 线图（蜡烛主图 + MA5/10/20 均线 + 成交量副图 + 拖拽/缩放/十字光标）。
 *
 * 完整绘制流程（6 步）：
 * 1. **视口切片**：并不一次画完上百根历史 K 线，而是维护「一屏看几根 [visibleCount]」与「当前起点 [startIndex]」，
 *    切出 `visibleCandles = candles.subList(start, end)` 进行绘制；拖动/缩放只改这两个整数并重组。
 * 2. **坐标映射**：扫描 `visibleCandles` 得到最高价 `maxPrice` 与最低价 `minPrice`，
 *    套用倒置公式 `y = top + (maxPrice - price) / (maxPrice - minPrice) * mainHeight` 把价格转成屏幕像素 Y。
 * 3. **画每根蜡烛**：平分宽度得到格子宽 `slotWidth` 与中心 `centerX`，画一根 `high -> low` 细影线 + 一个 `open <-> close` 实体矩形。
 * 4. **叠画 MA 均线**：分别把可见区间内非 NaN 的 MA5 / MA10 / MA20 连成折线 Path 绘制。
 * 5. **画成交量副图**：在下方 24% 高度对齐同一套 `centerX` 与 `bodyWidth` 绘制成交量柱子。
 * 6. **手势交互**：单指横向拖动平移历史（纵向滑动放行给外层滚动）、双指捏合调整 `visibleCount`、点击激活十字光标查单日 OHLC。
 */
@Composable
fun KlineChart(
    candles: List<CandleBar>,
    isRedUp: Boolean,
    modifier: Modifier = Modifier
) {
    if (candles.isEmpty()) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Text(
                text = "暂无 K 线数据",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.outline
            )
        }
        return
    }

    // 默认一屏看 48 根，贴靠最右侧最新交易日
    var visibleCount by remember(candles.size) {
        mutableIntStateOf(minOf(48, candles.size).coerceAtLeast(10))
    }
    var startIndex by remember(candles.size) {
        mutableIntStateOf((candles.size - minOf(48, candles.size)).coerceAtLeast(0))
    }
    var selectedOffset by remember(candles) { mutableStateOf<Int?>(null) }

    val safeVisibleCount = visibleCount.coerceIn(minOf(15, candles.size), minOf(120, candles.size))
    val maxStart = (candles.size - safeVisibleCount).coerceAtLeast(0)
    val safeStart = startIndex.coerceIn(0, maxStart)
    val visibleCandles = candles.subList(safeStart, (safeStart + safeVisibleCount).coerceAtMost(candles.size))

    val activeCandle = selectedOffset?.let { visibleCandles.getOrNull(it) } ?: visibleCandles.last()

    val upColor = if (isRedUp) StockRedUp else StockGreenDown
    val downColor = if (isRedUp) StockGreenDown else StockRedUp
    val ma5Color = WarningAmber
    val ma10Color = BrandPrimary
    val ma20Color = AiAccent
    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.22f)
    val crosshairColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
    val maPath = remember { Path() }

    // 扫描当前视口内所有高/低点与均线，动态计算上下天花板/地板价格并留 4% 呼吸边距
    val rawMax = visibleCandles.maxOf { bar ->
        listOf(bar.high, bar.ma5, bar.ma10, bar.ma20)
            .filterNot { it.isNaN() }
            .max()
    }
    val rawMin = visibleCandles.minOf { bar ->
        listOf(bar.low, bar.ma5, bar.ma10, bar.ma20)
            .filterNot { it.isNaN() }
            .min()
    }
    val rawRange = (rawMax - rawMin).coerceAtLeast(rawMax * 0.005).coerceAtLeast(0.01)
    val maxPrice = rawMax + rawRange * 0.04
    val minPrice = rawMin - rawRange * 0.04
    val priceRange = (maxPrice - minPrice).coerceAtLeast(0.01)

    Column(modifier = modifier) {
        // 顶部均线图例 + 十字光标精确 OHLC 信息栏
        KlineLegendBar(
            candle = activeCandle,
            isCrosshairActive = selectedOffset != null,
            upColor = upColor,
            downColor = downColor,
            ma5Color = ma5Color,
            ma10Color = ma10Color,
            ma20Color = ma20Color
        )

        Spacer(modifier = Modifier.height(6.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    // 点击激活/移动/收起十字光标
                    .pointerInput(visibleCandles.size, safeStart) {
                        detectTapGestures(
                            onTap = { offset ->
                                val slotWidth = size.width / visibleCandles.size.coerceAtLeast(1)
                                val idx = (offset.x / slotWidth).toInt().coerceIn(0, visibleCandles.lastIndex)
                                selectedOffset = if (selectedOffset == idx) null else idx
                            }
                        )
                    }
                    // 单指横向拖拽看历史 + 双指捏合缩放看多/少根数
                    .pointerInput(candles.size) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val startX = down.position.x
                            val startY = down.position.y
                            var horizontalLocked = false
                            var dragAccumulatorPx = 0f
                            var prevSingleX = startX

                            while (true) {
                                val event = awaitPointerEvent()
                                val pressedCount = event.changes.count { it.pressed }
                                if (pressedCount == 0) break

                                if (pressedCount >= 2) {
                                    // 双指缩放：张开放大(减少 visibleCount)，捏合缩小(增大 visibleCount)
                                    val zoom = event.calculateZoom()
                                    if (zoom != 1f) {
                                        event.changes.forEach { it.consume() }
                                        val oldCount = visibleCount
                                        val newCount = (oldCount / zoom).roundToInt()
                                            .coerceIn(minOf(15, candles.size), minOf(120, candles.size))
                                        if (newCount != oldCount) {
                                            val centerIdx = startIndex + oldCount / 2
                                            visibleCount = newCount
                                            startIndex = (centerIdx - newCount / 2)
                                                .coerceIn(0, (candles.size - newCount).coerceAtLeast(0))
                                            selectedOffset = null
                                        }
                                    }
                                    continue
                                }

                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break

                                val totalDx = change.position.x - startX
                                val totalDy = change.position.y - startY
                                if (!horizontalLocked && (abs(totalDx) > 8f || abs(totalDy) > 8f)) {
                                    if (abs(totalDx) >= abs(totalDy)) {
                                        horizontalLocked = true
                                        prevSingleX = change.position.x
                                    } else {
                                        // 纵向滑动不消费，放行给详情页外层 verticalScroll
                                        break
                                    }
                                }

                                if (horizontalLocked) {
                                    change.consume()
                                    val stepDx = change.position.x - prevSingleX
                                    prevSingleX = change.position.x
                                    dragAccumulatorPx += stepDx

                                    val slotWidth = size.width / visibleCount.coerceAtLeast(1)
                                    val shiftBars = (dragAccumulatorPx / slotWidth).toInt()
                                    if (shiftBars != 0) {
                                        // 手指向右滑看更早的历史，startIndex 减小
                                        startIndex = (startIndex - shiftBars)
                                            .coerceIn(0, (candles.size - visibleCount).coerceAtLeast(0))
                                        dragAccumulatorPx -= shiftBars * slotWidth
                                        selectedOffset = null
                                    }
                                }
                            }
                        }
                    }
            ) {
                val width = size.width
                val height = size.height
                val mainHeight = height * 0.72f
                val gapHeight = height * 0.04f
                val volumeTop = mainHeight + gapHeight
                val volumeHeight = (height - volumeTop).coerceAtLeast(1f)

                fun priceToY(price: Double): Float =
                    ((maxPrice - price) / priceRange * mainHeight).toFloat()

                // 1. 绘制 4 条横向价格网格线
                for (step in 0..3) {
                    val y = mainHeight * (step / 3f)
                    drawLine(gridColor, Offset(0f, y), Offset(width, y), strokeWidth = 0.8.dp.toPx())
                }
                drawLine(gridColor, Offset(0f, volumeTop), Offset(width, volumeTop), strokeWidth = 0.8.dp.toPx())

                val slotWidth = width / visibleCandles.size.coerceAtLeast(1)
                val bodyWidth = (slotWidth * 0.68f).coerceAtLeast(1.5.dp.toPx())
                val maxVol = visibleCandles.maxOf { it.volume }.coerceAtLeast(1L)

                // 2. 循环画每根 K 线的上下影线、实体矩形，以及下方对齐的成交量柱子
                visibleCandles.forEachIndexed { i, candle ->
                    val centerX = (i + 0.5f) * slotWidth
                    val isCandleUp = candle.close >= candle.open
                    val color: Color = if (isCandleUp) upColor else downColor

                    // 2a. 上下影线 (Highest -> Lowest)
                    drawLine(
                        color = color,
                        start = Offset(centerX, priceToY(candle.high)),
                        end = Offset(centerX, priceToY(candle.low)),
                        strokeWidth = 1.dp.toPx()
                    )

                    // 2b. 蜡烛实体 (Open <-> Close)，十字星平盘给至少 1dp 高度保证可见
                    val topY = priceToY(maxOf(candle.open, candle.close))
                    val bottomY = priceToY(minOf(candle.open, candle.close))
                    val bodyHeight = (bottomY - topY).coerceAtLeast(1.dp.toPx())
                    drawRect(
                        color = color,
                        topLeft = Offset(centerX - bodyWidth / 2f, topY),
                        size = Size(bodyWidth, bodyHeight)
                    )

                    // 2c. 成交量副图柱子
                    val volBarHeight = (candle.volume.toFloat() / maxVol.toFloat()) * volumeHeight
                    drawRect(
                        color = color.copy(alpha = 0.75f),
                        topLeft = Offset(centerX - bodyWidth / 2f, volumeTop + (volumeHeight - volBarHeight)),
                        size = Size(bodyWidth, volBarHeight.coerceAtLeast(0.8.dp.toPx()))
                    )
                }

                // 3. 叠加绘制 MA5 / MA10 / MA20 均线 Path（复用 remembered Path 避免每帧分配）
                fun drawMaLine(color: Color, selector: (CandleBar) -> Double) {
                    maPath.reset()
                    var started = false
                    visibleCandles.forEachIndexed { i, candle ->
                        val value = selector(candle)
                        if (value.isNaN()) return@forEachIndexed
                        val x = (i + 0.5f) * slotWidth
                        val y = priceToY(value)
                        if (!started) {
                            maPath.moveTo(x, y)
                            started = true
                        } else {
                            maPath.lineTo(x, y)
                        }
                    }
                    if (started) {
                        drawPath(
                            path = maPath,
                            color = color,
                            style = Stroke(width = 1.2.dp.toPx(), join = StrokeJoin.Round)
                        )
                    }
                }

                drawMaLine(ma5Color) { it.ma5 }
                drawMaLine(ma10Color) { it.ma10 }
                drawMaLine(ma20Color) { it.ma20 }

                // 4. 绘制激活态十字光标（交叉于选中蜡烛收盘价）
                selectedOffset?.let { idx ->
                    visibleCandles.getOrNull(idx)?.let { candle ->
                        val cx = (idx + 0.5f) * slotWidth
                        val cy = priceToY(candle.close)
                        drawLine(
                            color = crosshairColor,
                            start = Offset(cx, 0f),
                            end = Offset(cx, height),
                            strokeWidth = 0.8.dp.toPx()
                        )
                        drawLine(
                            color = crosshairColor,
                            start = Offset(0f, cy),
                            end = Offset(width, cy),
                            strokeWidth = 0.8.dp.toPx()
                        )
                    }
                }
            }

            // 左侧最高/最低价格刻度
            Column(
                modifier = Modifier
                    .height(152.dp)
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = String.format("%.2f", maxPrice),
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.outline
                )
                Text(
                    text = String.format("%.2f", minPrice),
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.outline
                )
            }
        }

        // 底部日期区间 & 手势提示
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = visibleCandles.first().date,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.outline
            )
            Text(
                text = "左滑看历史 · 双指缩放(${visibleCandles.size}根) · 点击查OHLC",
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.outline
            )
            Text(
                text = visibleCandles.last().date,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.outline
            )
        }
    }
}

@Composable
private fun KlineLegendBar(
    candle: CandleBar,
    isCrosshairActive: Boolean,
    upColor: Color,
    downColor: Color,
    ma5Color: Color,
    ma10Color: Color,
    ma20Color: Color
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (isCrosshairActive) MaterialTheme.colorScheme.surfaceVariant
                else Color.Transparent,
                RoundedCornerShape(6.dp)
            )
            .padding(horizontal = 6.dp, vertical = 3.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        if (isCrosshairActive) {
            val pctColor = if (candle.changeRate.isNaN() || candle.changeRate >= 0) upColor else downColor
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = candle.date,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "开${fmtP(candle.open)} 高${fmtP(candle.high)} 低${fmtP(candle.low)} 收${fmtP(candle.close)}",
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    text = if (candle.changeRate.isNaN()) "—" else String.format("%+.2f%%", candle.changeRate),
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = pctColor
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "MA5:${fmtMa(candle.ma5)}",
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                color = ma5Color
            )
            Text(
                text = "MA10:${fmtMa(candle.ma10)}",
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                color = ma10Color
            )
            Text(
                text = "MA20:${fmtMa(candle.ma20)}",
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                color = ma20Color
            )
            if (isCrosshairActive && !candle.turnoverRate.isNaN()) {
                Text(
                    text = "换手:${String.format("%.2f%%", candle.turnoverRate)}",
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.outline
                )
            }
        }
    }
}

private fun fmtP(v: Double): String = String.format("%.2f", v)
private fun fmtMa(v: Double): String = if (v.isNaN()) "—" else String.format("%.2f", v)
