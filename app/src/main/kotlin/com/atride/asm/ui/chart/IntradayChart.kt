package com.atride.asm.ui.chart

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atride.asm.core.model.TrendPoint
import com.atride.asm.core.model.TrendSeries
import com.atride.asm.ui.ComponentThemePreviews
import com.atride.asm.ui.PreviewFixtures
import com.atride.asm.ui.StockMonitorAdaptiveThemePreview
import com.atride.asm.ui.i18n.tr
import com.atride.asm.ui.theme.CodeTextStyle
import com.atride.asm.ui.theme.FintechTheme
import com.atride.asm.ui.theme.NumericStyle
import com.atride.asm.ui.theme.WarningAmber
import java.util.Locale
import kotlin.math.abs

/**
 * DESIGN.md Section 4.C — 纯 Compose Canvas 高精密分时图 / 5日分时图：
 * - 1.8.dp 价格主折线（含 16% -> 0% 垂直渐变填充）+ 1.2.dp AvgPriceLine (#F5A623) 均价线；
 * - 昨收虚线严格居中；主图最多 3 条 0.5.dp 极细参考线，底部 22% 留给红绿成交量柱状副图；
 * - 横向拖动/点击激活 0.8.dp 十字光标，并通过 [onScrubPointChange] 实时联动顶部 34.sp 价格 HUD。
 */
@Composable
fun IntradayChart(
    series: TrendSeries,
    isFiveDay: Boolean,
    isRedUp: Boolean,
    modifier: Modifier = Modifier,
    costPrice: Double? = null,
    costAccentColor: Color = WarningAmber,
    costLabelPrefix: String? = null,
    onScrubPointChange: (TrendPoint?) -> Unit = {}
) {
    val colors = FintechTheme.colors
    val costPrefix = costLabelPrefix ?: tr("成本", "Cost")
    val textMeasurer = rememberTextMeasurer()
    val costPillStyle = remember {
        CodeTextStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
    }
    val points = series.points
    if (points.isEmpty()) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Text(
                text = tr("暂无分时走势数据", "No intraday data available"),
                style = CodeTextStyle,
                color = colors.textMuted
            )
        }
        return
    }

    var selectedIndex by remember(series, isFiveDay) { mutableStateOf<Int?>(null) }

    LaunchedEffect(selectedIndex, points) {
        onScrubPointChange(selectedIndex?.let { points.getOrNull(it) })
    }
    DisposableEffect(Unit) {
        onDispose { onScrubPointChange(null) }
    }

    val totalSlots = if (isFiveDay) {
        points.size.coerceAtLeast(2)
    } else {
        maxOf(points.size, 241)
    }

    val preClose = series.preClose.takeIf { !it.isNaN() && it > 0.0 } ?: points.first().price
    val maxPrice = points.maxOf { maxOf(it.price, it.avgPrice) }
    val minPrice = points.minOf { minOf(it.price, it.avgPrice) }
    val maxDelta = maxOf(
        abs(maxPrice - preClose),
        abs(preClose - minPrice),
        preClose * 0.005
    )
    val topPrice = preClose + maxDelta
    val bottomPrice = preClose - maxDelta
    val topPct = (maxDelta / preClose) * 100.0

    val activePoint = selectedIndex?.let { points.getOrNull(it) } ?: points.last()
    val upColor = if (isRedUp) colors.stockUp else colors.stockDown
    val downColor = if (isRedUp) colors.stockDown else colors.stockUp
    val priceLineColor = if (colors.isDark) Color(0xFF4C8DFF) else Color(0xFF2563EB)
    val avgLineColor = colors.avgPriceLine
    val hairlineColor = colors.hairline
    val midLineColor = colors.textMuted.copy(alpha = 0.55f)
    val crosshairColor = colors.textSecondary.copy(alpha = 0.75f)
    val canvasBg = colors.bgCanvas

    val pricePath = remember { Path() }
    val fillPath = remember { Path() }
    val avgPath = remember { Path() }

    Column(modifier = modifier) {
        IntradayLegendStrip(
            point = activePoint,
            preClose = preClose,
            isCrosshairActive = selectedIndex != null,
            priceLineColor = priceLineColor,
            avgLineColor = avgLineColor,
            upColor = upColor,
            downColor = downColor
        )

        Spacer(modifier = Modifier.height(4.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(points.size, totalSlots) {
                        detectTapGestures(
                            onTap = { offset ->
                                val idx = ((offset.x / size.width) * (totalSlots - 1))
                                    .toInt()
                                    .coerceIn(0, points.lastIndex)
                                selectedIndex = if (selectedIndex == idx) null else idx
                            }
                        )
                    }
                    .pointerInput(points.size, totalSlots) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val dragStartX = down.position.x
                            val dragStartY = down.position.y
                            var horizontalLocked = false

                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) {
                                    if (horizontalLocked) {
                                        selectedIndex = null
                                    }
                                    break
                                }

                                val dx = change.position.x - dragStartX
                                val dy = change.position.y - dragStartY
                                if (!horizontalLocked && (abs(dx) > 6f || abs(dy) > 6f)) {
                                    if (abs(dx) >= abs(dy)) {
                                        horizontalLocked = true
                                    } else {
                                        break
                                    }
                                }
                                if (horizontalLocked) {
                                    change.consume()
                                    val idx = ((change.position.x / size.width) * (totalSlots - 1))
                                        .toInt()
                                        .coerceIn(0, points.lastIndex)
                                    selectedIndex = idx
                                }
                            }
                        }
                    }
            ) {
                val width = size.width
                val height = size.height
                // DESIGN.md: 主图 74% + 间隔 4% + 底部成交量柱状副图 22%
                val mainHeight = height * 0.74f
                val gapHeight = height * 0.04f
                val volumeTop = mainHeight + gapHeight
                val volumeHeight = (height - volumeTop).coerceAtLeast(1f)
                val hairlinePx = 0.5.dp.toPx()

                fun priceToY(price: Double): Float {
                    val ratio = ((topPrice - price) / (topPrice - bottomPrice)).toFloat()
                    return ratio * mainHeight
                }

                // 最多 3 条 0.5.dp 极细横向参考线（上沿、主图下沿、成交量分隔线）+ 居中昨收虚线
                drawLine(hairlineColor, Offset(0f, 0f), Offset(width, 0f), strokeWidth = hairlinePx)
                drawLine(hairlineColor, Offset(0f, mainHeight), Offset(width, mainHeight), strokeWidth = hairlinePx)
                drawLine(hairlineColor, Offset(0f, volumeTop), Offset(width, volumeTop), strokeWidth = hairlinePx)
                drawLine(
                    color = midLineColor,
                    start = Offset(0f, mainHeight / 2f),
                    end = Offset(width, mainHeight / 2f),
                    strokeWidth = 0.8.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
                )

                val slotWidth = width / (totalSlots - 1).coerceAtLeast(1)

                pricePath.reset()
                fillPath.reset()
                avgPath.reset()

                points.forEachIndexed { i, pt ->
                    val x = i * slotWidth
                    val yPrice = priceToY(pt.price)
                    val yAvg = priceToY(pt.avgPrice)
                    if (i == 0) {
                        pricePath.moveTo(x, yPrice)
                        fillPath.moveTo(x, mainHeight)
                        fillPath.lineTo(x, yPrice)
                        avgPath.moveTo(x, yAvg)
                    } else {
                        pricePath.lineTo(x, yPrice)
                        fillPath.lineTo(x, yPrice)
                        avgPath.lineTo(x, yAvg)
                    }
                }
                val lastX = (points.size - 1) * slotWidth
                fillPath.lineTo(lastX, mainHeight)
                fillPath.close()

                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(priceLineColor.copy(alpha = 0.16f), Color.Transparent),
                        startY = 0f,
                        endY = mainHeight
                    )
                )
                drawPath(
                    path = avgPath,
                    color = avgLineColor,
                    style = Stroke(width = 1.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
                drawPath(
                    path = pricePath,
                    color = priceLineColor,
                    style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )

                // 持仓成本参考虚线（仅当成本位于当前分时纵轴区间内时绘制，避免破坏昨收居中比例）
                val validCostPrice = costPrice?.takeIf { it.isFinite() && it > 0.0 }
                if (validCostPrice != null && validCostPrice in bottomPrice..topPrice) {
                    val costY = priceToY(validCostPrice).coerceIn(10.dp.toPx(), mainHeight - 10.dp.toPx())
                    drawLine(
                        color = costAccentColor.copy(alpha = 0.78f),
                        start = Offset(0f, costY),
                        end = Offset(width, costY),
                        strokeWidth = 0.85.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 5f), 0f)
                    )
                    val costText = "$costPrefix ${String.format(Locale.US, "%.2f", validCostPrice)}"
                    val costLayout = textMeasurer.measure(costText, costPillStyle)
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

                // 底部 22% 成交量副图
                val maxVol = points.maxOf { it.volume }.coerceAtLeast(1L)
                val barWidth = (slotWidth * 0.72f).coerceAtLeast(1.dp.toPx())
                points.forEachIndexed { i, pt ->
                    val prevPrice = if (i == 0) preClose else points[i - 1].price
                    val barColor = if (pt.price >= prevPrice) upColor else downColor
                    val barH = (pt.volume.toFloat() / maxVol.toFloat()) * volumeHeight
                    val x = i * slotWidth
                    drawRect(
                        color = barColor.copy(alpha = 0.72f),
                        topLeft = Offset(x - barWidth / 2f, volumeTop + (volumeHeight - barH)),
                        size = Size(barWidth, barH.coerceAtLeast(0.5.dp.toPx()))
                    )
                }

                // 0.8.dp 精密十字光标
                selectedIndex?.let { idx ->
                    points.getOrNull(idx)?.let { pt ->
                        val cx = idx * slotWidth
                        val cy = priceToY(pt.price)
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
                        drawCircle(
                            color = canvasBg,
                            radius = 4.5.dp.toPx(),
                            center = Offset(cx, cy)
                        )
                        drawCircle(
                            color = priceLineColor,
                            radius = 3.dp.toPx(),
                            center = Offset(cx, cy)
                        )
                    }
                }
            }

            // 左右极值等宽刻度叠层
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(166.dp)
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = String.format(Locale.US, "%.2f", topPrice),
                        style = CodeTextStyle.copy(fontSize = 10.sp),
                        color = upColor.copy(alpha = 0.88f)
                    )
                    Text(
                        text = String.format(Locale.US, "+%.2f%%", topPct),
                        style = CodeTextStyle.copy(fontSize = 10.sp),
                        color = upColor.copy(alpha = 0.88f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = String.format(Locale.US, "%.2f", bottomPrice),
                        style = CodeTextStyle.copy(fontSize = 10.sp),
                        color = downColor.copy(alpha = 0.88f)
                    )
                    Text(
                        text = String.format(Locale.US, "-%.2f%%", topPct),
                        style = CodeTextStyle.copy(fontSize = 10.sp),
                        color = downColor.copy(alpha = 0.88f)
                    )
                }
            }
        }

        // 底部起止时间轴
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = points.first().time.takeLast(5),
                style = CodeTextStyle.copy(fontSize = 10.sp),
                color = colors.textMuted
            )
            Text(
                text = if (isFiveDay) tr("5日分时 · 拖动查价", "5D Intraday · Drag to inspect") else tr("左右拖动查价", "Drag to inspect"),
                style = CodeTextStyle.copy(fontSize = 10.sp),
                color = colors.textMuted
            )
            Text(
                text = points.last().time.takeLast(5),
                style = CodeTextStyle.copy(fontSize = 10.sp),
                color = colors.textMuted
            )
        }
    }
}

@Composable
private fun IntradayLegendStrip(
    point: TrendPoint,
    preClose: Double,
    isCrosshairActive: Boolean,
    priceLineColor: Color,
    avgLineColor: Color,
    upColor: Color,
    downColor: Color
) {
    val colors = FintechTheme.colors
    val pct = if (preClose > 0) (point.price - preClose) / preClose * 100.0 else 0.0
    val pctColor = if (pct >= 0) upColor else downColor

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .background(
                if (isCrosshairActive) colors.bgInteractive else Color.Transparent,
                RoundedCornerShape(4.dp)
            )
            .padding(horizontal = 6.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = point.time.takeLast(11),
            style = CodeTextStyle.copy(fontSize = 10.sp),
            color = colors.textMuted
        )
        Text(
            text = "${tr("分时", "Px")} ${String.format(Locale.US, "%.2f", point.price)}",
            style = NumericStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
            color = priceLineColor
        )
        Text(
            text = "${tr("均价", "Avg")} ${String.format(Locale.US, "%.2f", point.avgPrice)}",
            style = NumericStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Medium),
            color = avgLineColor
        )
        Text(
            text = String.format(Locale.US, "%+.2f%%", pct),
            style = NumericStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
            color = pctColor
        )
    }
}

@ComponentThemePreviews
@Composable
private fun IntradayChartPreview() {
    StockMonitorAdaptiveThemePreview(fillWidth = true) {
        IntradayChart(
            series = PreviewFixtures.intradaySeries,
            isFiveDay = false,
            isRedUp = true,
            modifier = Modifier
                .fillMaxWidth()
                .height(260.dp)
        )
    }
}
