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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atride.asm.core.model.TrendPoint
import com.atride.asm.core.model.TrendSeries
import com.atride.asm.ui.theme.BrandPrimary
import com.atride.asm.ui.theme.StockGreenDown
import com.atride.asm.ui.theme.StockRedUp
import com.atride.asm.ui.theme.WarningAmber
import kotlin.math.abs

/**
 * 纯 Compose Canvas 实现的分时图 / 5日分时图。
 *
 * 绘制原理与 K 线完全同源：
 * 1. 横坐标 X：将盘中总分钟槽位（如 A 股单日固定 241 分钟）均分到画布宽度上，
 *    即使上午只开盘半小时，折线也自然画在左半区，不会强行拉满全屏造成变形。
 * 2. 纵坐标 Y：以昨收价 preClose 为对称中心（上沿 = preClose + maxDelta，下沿 = preClose - maxDelta），
 *    保证昨收基准虚线严格位于主图正中央，一眼看出涨跌幅度。
 * 3. 主图画两条 Path：价格蓝线（带底部透明渐变）+ 均价黄线；下方 26% 高度留给成交量柱状副图。
 * 4. 交互：点击或横向拖动时，通过 `touchX / slotWidth` 反算出对应的分钟索引，激活十字光标展示详情。
 */
@Composable
fun IntradayChart(
    series: TrendSeries,
    isFiveDay: Boolean,
    isRedUp: Boolean,
    modifier: Modifier = Modifier
) {
    val points = series.points
    if (points.isEmpty()) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Text(
                text = "暂无分时走势数据",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.outline
            )
        }
        return
    }

    var selectedIndex by remember(series, isFiveDay) { mutableStateOf<Int?>(null) }

    // 单日分时按标准 241 分钟槽位预留右侧未开盘空白；5日线按实际返回点数切分
    val totalSlots = if (isFiveDay) {
        points.size.coerceAtLeast(2)
    } else {
        maxOf(points.size, 241)
    }

    val preClose = series.preClose.takeIf { !it.isNaN() && it > 0.0 } ?: points.first().price
    val maxPrice = points.maxOf { maxOf(it.price, it.avgPrice) }
    val minPrice = points.minOf { minOf(it.price, it.avgPrice) }
    // 以昨收为中轴取最大对称偏移，至少保留 0.5% 波动空间避免一字板除零
    val maxDelta = maxOf(
        abs(maxPrice - preClose),
        abs(preClose - minPrice),
        preClose * 0.005
    )
    val topPrice = preClose + maxDelta
    val bottomPrice = preClose - maxDelta
    val topPct = (maxDelta / preClose) * 100.0

    val activePoint = selectedIndex?.let { points.getOrNull(it) } ?: points.last()
    val upColor = if (isRedUp) StockRedUp else StockGreenDown
    val downColor = if (isRedUp) StockGreenDown else StockRedUp
    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
    val midLineColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
    val crosshairColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
    val avgLineColor = WarningAmber

    val pricePath = remember { Path() }
    val fillPath = remember { Path() }
    val avgPath = remember { Path() }

    Column(modifier = modifier) {
        // 顶部状态栏：默认展示最新价与均价，激活十字光标后展示选中分钟精确数据
        IntradayHeaderBar(
            point = activePoint,
            preClose = preClose,
            isCrosshairActive = selectedIndex != null,
            upColor = upColor,
            downColor = downColor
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
                            var dragStartX = down.position.x
                            var dragStartY = down.position.y
                            var horizontalLocked = false

                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break

                                val dx = change.position.x - dragStartX
                                val dy = change.position.y - dragStartY
                                if (!horizontalLocked && (abs(dx) > 8f || abs(dy) > 8f)) {
                                    if (abs(dx) >= abs(dy)) {
                                        horizontalLocked = true
                                    } else {
                                        // 纵向手势交还外层列表滚动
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
                val mainHeight = height * 0.72f
                val gapHeight = height * 0.04f
                val volumeTop = mainHeight + gapHeight
                val volumeHeight = (height - volumeTop).coerceAtLeast(1f)

                fun priceToY(price: Double): Float {
                    val ratio = ((topPrice - price) / (topPrice - bottomPrice)).toFloat()
                    return ratio * mainHeight
                }

                // 1. 绘制参考网格与昨收中轴虚线
                drawLine(gridColor, Offset(0f, 0f), Offset(width, 0f), strokeWidth = 0.8.dp.toPx())
                drawLine(gridColor, Offset(0f, mainHeight), Offset(width, mainHeight), strokeWidth = 0.8.dp.toPx())
                drawLine(
                    color = midLineColor,
                    start = Offset(0f, mainHeight / 2f),
                    end = Offset(width, mainHeight / 2f),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                )

                val slotWidth = width / (totalSlots - 1).coerceAtLeast(1)

                // 2. 构造价格线 Path、面积填充 Path 与均价线 Path（复用 remembered Path 避免每帧分配）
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
                        colors = listOf(BrandPrimary.copy(alpha = 0.20f), BrandPrimary.copy(alpha = 0.0f)),
                        startY = 0f,
                        endY = mainHeight
                    )
                )
                drawPath(
                    path = pricePath,
                    color = BrandPrimary,
                    style = Stroke(width = 1.6.dp.toPx(), join = StrokeJoin.Round)
                )
                drawPath(
                    path = avgPath,
                    color = avgLineColor,
                    style = Stroke(width = 1.2.dp.toPx(), join = StrokeJoin.Round)
                )

                // 3. 绘制下方成交量柱状副图
                val maxVol = points.maxOf { it.volume }.coerceAtLeast(1L)
                val barWidth = (slotWidth * 0.75f).coerceAtLeast(1.dp.toPx())
                points.forEachIndexed { i, pt ->
                    val prevPrice = if (i == 0) preClose else points[i - 1].price
                    val barColor = if (pt.price >= prevPrice) upColor else downColor
                    val barH = (pt.volume.toFloat() / maxVol.toFloat()) * volumeHeight
                    val x = i * slotWidth
                    drawRect(
                        color = barColor.copy(alpha = 0.7f),
                        topLeft = Offset(x - barWidth / 2f, volumeTop + (volumeHeight - barH)),
                        size = Size(barWidth, barH.coerceAtLeast(0.5.dp.toPx()))
                    )
                }

                // 4. 若用户激活了十字光标，画横竖指示线与高亮圆点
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
                            color = BrandPrimary,
                            radius = 3.5.dp.toPx(),
                            center = Offset(cx, cy)
                        )
                    }
                }
            }

            // 左右极值文字刻度叠层（避免在 Canvas 上调原生 Android Paint）
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(148.dp)
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = String.format("%.2f", topPrice),
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = upColor
                    )
                    Text(
                        text = String.format("+%.2f%%", topPct),
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = upColor
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = String.format("%.2f", bottomPrice),
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = downColor
                    )
                    Text(
                        text = String.format("-%.2f%%", topPct),
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = downColor
                    )
                }
            }
        }

        // 底部起止时间轴
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = points.first().time.takeLast(5),
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.outline
            )
            Text(
                text = if (isFiveDay) "5日分时（蓝:分时 黄:均价）" else "点击或拖动查看分钟详情",
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.outline
            )
            Text(
                text = points.last().time.takeLast(5),
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.outline
            )
        }
    }
}

@Composable
private fun IntradayHeaderBar(
    point: TrendPoint,
    preClose: Double,
    isCrosshairActive: Boolean,
    upColor: Color,
    downColor: Color
) {
    val pct = if (preClose > 0) (point.price - preClose) / preClose * 100.0 else 0.0
    val pctColor = if (pct >= 0) upColor else downColor
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (isCrosshairActive) MaterialTheme.colorScheme.surfaceVariant
                else Color.Transparent,
                RoundedCornerShape(6.dp)
            )
            .padding(horizontal = 6.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = point.time.takeLast(11),
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.outline
        )
        Text(
            text = "价 ${String.format("%.2f", point.price)}",
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            color = BrandPrimary
        )
        Text(
            text = "均 ${String.format("%.2f", point.avgPrice)}",
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            color = WarningAmber
        )
        Text(
            text = String.format("%+.2f%%", pct),
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            color = pctColor
        )
    }
}
