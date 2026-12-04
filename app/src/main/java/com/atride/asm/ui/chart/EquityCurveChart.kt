package com.atride.asm.ui.chart

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atride.asm.core.model.PortfolioDailySnapshot
import com.atride.asm.feature.simulation.model.EquityRange
import com.atride.asm.ui.ComponentThemePreviews
import com.atride.asm.ui.PreviewFixtures
import com.atride.asm.ui.StockMonitorAdaptiveThemePreview
import com.atride.asm.ui.theme.BrandPrimary
import com.atride.asm.ui.theme.CodeTextStyle
import com.atride.asm.ui.theme.FintechTheme
import com.atride.asm.ui.theme.NumericStyle
import com.atride.asm.ui.theme.StockNameStyle
import java.util.Locale
import kotlin.math.max

/**
 * 扁平精密模拟账户资产曲线与沪深 300 基准对比图（仅绘制服务端真实每日收盘快照，绝不造假插点）。
 */
@Composable
fun EquityCurveCard(
    snapshots: List<PortfolioDailySnapshot>,
    initialCash: Double,
    selectedRange: EquityRange,
    onRangeSelected: (EquityRange) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = FintechTheme.colors
    val visible = remember(snapshots, selectedRange) {
        val sorted = snapshots.sortedBy { it.tradeDate }
        val limit = selectedRange.tradingDays
        if (limit == null || sorted.size <= limit) sorted else sorted.takeLast(limit)
    }

    val hasBenchmark = remember(visible) { visible.any { it.benchmarkReturnPct != null } }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.bgSurface)
            .border(0.5.dp, colors.hairline, RoundedCornerShape(10.dp))
            .padding(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "资产收益曲线",
                style = StockNameStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LegendDot(color = BrandPrimary, label = "模拟账户")
                LegendDot(
                    color = if (hasBenchmark) colors.avgPriceLine else colors.textMuted,
                    label = if (hasBenchmark) "沪深300" else "基准暂缺"
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            EquityRange.entries.forEach { range ->
                val selected = range == selectedRange
                val interactionSource = remember { MutableInteractionSource() }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .height(26.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(if (selected) colors.bgInteractive else Color.Transparent)
                        .then(
                            if (selected) Modifier.border(0.5.dp, colors.hairline, RoundedCornerShape(5.dp))
                            else Modifier
                        )
                        .clickable(
                            interactionSource = interactionSource,
                            indication = null
                        ) { onRangeSelected(range) }
                        .padding(horizontal = 9.dp)
                ) {
                    Text(
                        text = range.label,
                        style = NumericStyle.copy(
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                        ),
                        color = if (selected) colors.textPrimary else colors.textSecondary
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        if (visible.size < 2) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(colors.bgCanvas)
                    .border(0.5.dp, colors.hairline, RoundedCornerShape(6.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val last = visible.lastOrNull()
                Text(
                    text = if (last == null) {
                        "尚无每日收盘估值快照（点击「刷新估值」生成首日基线）"
                    } else {
                        "已记录首日快照（${last.tradeDate} · 总资产 ¥${String.format(Locale.US, "%,.2f", last.totalAsset)}）"
                    },
                    style = NumericStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                    color = colors.textPrimary
                )
                Text(
                    text = "累计满 2 个交易日收盘快照后自动绘制真实资产曲线与沪深 300 基准对比，绝不编造历史点位。",
                    style = CodeTextStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
                    color = colors.textMuted
                )
            }
            return
        }

        val baseAsset = visible.first().totalAsset.takeIf { it > 0.0 } ?: initialCash.coerceAtLeast(1.0)
        val baseBench = visible.firstOrNull { it.benchmarkValue != null && it.benchmarkValue > 0.0 }?.benchmarkValue
        val portfolioReturns = visible.map { ((it.totalAsset - baseAsset) / baseAsset) * 100.0 }
        val benchmarkReturns = visible.map { snap ->
            val bv = snap.benchmarkValue
            if (bv != null && baseBench != null && baseBench > 0.0) {
                ((bv - baseBench) / baseBench) * 100.0
            } else null
        }

        val allVals = buildList {
            add(0.0)
            addAll(portfolioReturns)
            addAll(benchmarkReturns.filterNotNull())
        }
        val rawMin = allVals.minOrNull() ?: -1.0
        val rawMax = allVals.maxOrNull() ?: 1.0
        val pad = max(0.5, (rawMax - rawMin) * 0.15)
        val minVal = rawMin - pad
        val maxVal = rawMax + pad
        val span = (maxVal - minVal).coerceAtLeast(1.0)

        val lastPfRet = portfolioReturns.last()
        val pfColor = when {
            lastPfRet > 0.005 -> colors.stockUp
            lastPfRet < -0.005 -> colors.stockDown
            else -> BrandPrimary
        }
        val gridColor = colors.hairline
        val zeroLineColor = colors.textMuted.copy(alpha = 0.55f)
        val benchColor = colors.avgPriceLine

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(154.dp)
        ) {
            val w = size.width
            val h = size.height
            val stepX = w / (visible.size - 1).coerceAtLeast(1)
            val hairlinePx = 0.5.dp.toPx()

            fun yOf(pct: Double): Float {
                val ratio = ((pct - minVal) / span).toFloat().coerceIn(0f, 1f)
                return h - ratio * h
            }

            drawLine(gridColor, Offset(0f, 0f), Offset(w, 0f), strokeWidth = hairlinePx)
            drawLine(gridColor, Offset(0f, h), Offset(w, h), strokeWidth = hairlinePx)

            val zeroY = yOf(0.0)
            drawLine(
                color = zeroLineColor,
                start = Offset(0f, zeroY),
                end = Offset(w, zeroY),
                strokeWidth = 0.8.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
            )

            val benchPath = Path()
            var benchStarted = false
            benchmarkReturns.forEachIndexed { idx, value ->
                if (value != null) {
                    val pt = Offset(idx * stepX, yOf(value))
                    if (!benchStarted) {
                        benchPath.moveTo(pt.x, pt.y)
                        benchStarted = true
                    } else {
                        benchPath.lineTo(pt.x, pt.y)
                    }
                }
            }
            if (benchStarted) {
                drawPath(
                    path = benchPath,
                    color = benchColor,
                    style = Stroke(width = 1.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
            }

            val pfPath = Path()
            val fillPath = Path()
            portfolioReturns.forEachIndexed { idx, value ->
                val x = idx * stepX
                val y = yOf(value)
                if (idx == 0) {
                    pfPath.moveTo(x, y)
                    fillPath.moveTo(x, h)
                    fillPath.lineTo(x, y)
                } else {
                    pfPath.lineTo(x, y)
                    fillPath.lineTo(x, y)
                }
            }
            fillPath.lineTo(w, h)
            fillPath.close()

            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    colors = listOf(pfColor.copy(alpha = 0.16f), Color.Transparent),
                    startY = 0f,
                    endY = h
                )
            )
            drawPath(
                path = pfPath,
                color = pfColor,
                style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = visible.first().tradeDate,
                style = CodeTextStyle.copy(fontSize = 10.sp),
                color = colors.textMuted
            )
            val benchLast = benchmarkReturns.lastOrNull()
            Text(
                text = buildString {
                    append("区间 ${formatSignedPct(lastPfRet)}")
                    if (benchLast != null) {
                        append(" · 沪深300 ${formatSignedPct(benchLast)}")
                    }
                },
                style = CodeTextStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Medium),
                color = colors.textSecondary
            )
            Text(
                text = visible.last().tradeDate,
                style = CodeTextStyle.copy(fontSize = 10.sp),
                color = colors.textMuted
            )
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .background(color, CircleShape)
        )
        Text(
            text = label,
            style = CodeTextStyle.copy(fontSize = 10.sp),
            color = FintechTheme.colors.textSecondary
        )
    }
}

private fun formatSignedPct(v: Double): String =
    String.format(Locale.US, "%+.2f%%", v)

@ComponentThemePreviews
@Composable
private fun EquityCurveCardPreview() {
    StockMonitorAdaptiveThemePreview(fillWidth = true) {
        EquityCurveCard(
            snapshots = PreviewFixtures.equitySnapshots,
            initialCash = 50_000.0,
            selectedRange = EquityRange.ALL,
            onRangeSelected = {},
            modifier = Modifier.padding(12.dp)
        )
    }
}
