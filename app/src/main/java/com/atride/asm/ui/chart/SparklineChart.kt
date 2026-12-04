package com.atride.asm.ui.chart

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import com.atride.asm.ui.ComponentThemePreviews
import com.atride.asm.ui.PreviewFixtures
import com.atride.asm.ui.StockMonitorAdaptiveThemePreview
import com.atride.asm.ui.theme.FintechTheme

/**
 * DESIGN.md 迷你分时走势折线图（64.dp × 28.dp 黄金比例）：
 * - 1.4.dp 折线描边（StockUp / StockDown）
 * - 纵向微渐变填充（16% -> 0%）
 * - 0.5.dp 极细昨收价参考虚线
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

        // 0.5.dp 极细昨收基准虚线
        if (!preClose.isNaN() && preClose > 0f) {
            val baseY = priceToY(preClose)
            drawLine(
                color = lineColor.copy(alpha = 0.32f),
                start = Offset(0f, baseY),
                end = Offset(size.width, baseY),
                strokeWidth = 0.5.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 5f), 0f)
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
                colors = listOf(lineColor.copy(alpha = 0.16f), lineColor.copy(alpha = 0.0f)),
                startY = 0f,
                endY = size.height
            )
        )
        drawPath(
            path = linePath,
            color = lineColor,
            style = Stroke(
                width = 1.4.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )
    }
}

@ComponentThemePreviews
@Composable
private fun SparklineChartPreview() {
    StockMonitorAdaptiveThemePreview {
        val colors = FintechTheme.colors
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            SparklineChart(
                points = PreviewFixtures.upSparkline,
                lineColor = colors.stockUp,
                preClose = 208.4f,
                modifier = Modifier.width(64.dp).height(28.dp)
            )
            SparklineChart(
                points = PreviewFixtures.downSparkline,
                lineColor = colors.stockDown,
                preClose = 1475.0f,
                modifier = Modifier.width(64.dp).height(28.dp)
            )
            SparklineChart(
                points = PreviewFixtures.flatSparkline,
                lineColor = colors.stockFlat,
                preClose = 289.4f,
                modifier = Modifier.width(64.dp).height(28.dp)
            )
        }
    }
}
