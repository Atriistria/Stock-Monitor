package com.atride.asm.ui.chart

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/**
 * 迷你走势折线图（用于自选股列表右侧与宽屏速览卡片）。
 *
 * 绘制原理：
 * 1. 遍历价格序列求出最大值 maxP、最小值 minP（若提供有效昨收价 preClose，一并纳入极值范围）。
 * 2. 横坐标 x 按点索引等距分布：x(i) = i / (size - 1) * 画布宽。
 * 3. 纵坐标 y 利用倒置比例公式：y(p) = (maxP - p) / (maxP - minP) * 画布高（留少量上下边距防止贴边裁切）。
 * 4. 连成折线 Path，并复制一份闭合到底部做纵向透明渐变填充。
 */
@Composable
fun SparklineChart(
    points: List<Float>,
    lineColor: Color,
    modifier: Modifier = Modifier,
    preClose: Float = Float.NaN
) {
    val linePath = remember { Path() }
    val fillPath = remember { Path() }

    Canvas(modifier = modifier) {
        if (points.size < 2) return@Canvas
        linePath.reset()
        fillPath.reset()

        val padY = 2.dp.toPx()
        val drawHeight = (size.height - padY * 2f).coerceAtLeast(1f)

        var maxVal = points.max()
        var minVal = points.min()
        if (!preClose.isNaN() && preClose > 0f) {
            maxVal = maxOf(maxVal, preClose)
            minVal = minOf(minVal, preClose)
        }
        val range = (maxVal - minVal).takeIf { it > 1e-4f } ?: 1f

        fun priceToY(value: Float): Float =
            padY + ((maxVal - value) / range) * drawHeight

        // 若有昨收价，先画一条极细基准虚线
        if (!preClose.isNaN() && preClose > 0f) {
            val baseY = priceToY(preClose)
            drawLine(
                color = lineColor.copy(alpha = 0.35f),
                start = Offset(0f, baseY),
                end = Offset(size.width, baseY),
                strokeWidth = 0.8.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
            )
        }

        val stepX = size.width / (points.size - 1).coerceAtLeast(1)

        points.forEachIndexed { index, value ->
            val x = index * stepX
            val y = priceToY(value)
            if (index == 0) {
                linePath.moveTo(x, y)
                fillPath.moveTo(x, size.height)
                fillPath.lineTo(x, y)
            } else {
                linePath.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
        }
        fillPath.lineTo((points.size - 1) * stepX, size.height)
        fillPath.close()

        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(
                colors = listOf(lineColor.copy(alpha = 0.22f), lineColor.copy(alpha = 0.0f)),
                startY = 0f,
                endY = size.height
            )
        )
        drawPath(
            path = linePath,
            color = lineColor,
            style = Stroke(
                width = 1.6.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )
    }
}
