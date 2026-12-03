package com.atride.asm.ui.chart

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atride.asm.core.model.PortfolioDailySnapshot
import com.atride.asm.feature.simulation.model.EquityRange
import com.atride.asm.ui.theme.BrandPrimary
import com.atride.asm.ui.theme.StockGreenDown
import com.atride.asm.ui.theme.StockRedUp
import com.atride.asm.ui.theme.WarningAmber
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * 模拟账户资产曲线与沪深 300 基准对比图（严格仅绘制服务端真实每日收盘快照，绝不造假插点）。
 */
@Composable
fun EquityCurveCard(
    snapshots: List<PortfolioDailySnapshot>,
    initialCash: Double,
    selectedRange: EquityRange,
    onRangeSelected: (EquityRange) -> Unit,
    modifier: Modifier = Modifier
) {
    val visible = remember(snapshots, selectedRange) {
        val sorted = snapshots.sortedBy { it.tradeDate }
        val limit = selectedRange.tradingDays
        if (limit == null || sorted.size <= limit) sorted else sorted.takeLast(limit)
    }

    val hasBenchmark = remember(visible) { visible.any { it.benchmarkReturnPct != null } }

    Surface(
        shape = RoundedCornerShape(14.dp),
        tonalElevation = 1.dp,
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "资产收益曲线",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    LegendDot(color = BrandPrimary, label = "模拟账户")
                    LegendDot(
                        color = if (hasBenchmark) WarningAmber else MaterialTheme.colorScheme.outline,
                        label = if (hasBenchmark) "沪深300" else "基准暂缺"
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                EquityRange.entries.forEach { range ->
                    FilterChip(
                        selected = range == selectedRange,
                        onClick = { onRangeSelected(range) },
                        label = { Text(range.label, fontSize = 11.sp) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            if (visible.size < 2) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        val last = visible.lastOrNull()
                        Text(
                            text = if (last == null) {
                                "尚无每日收盘估值快照（点击「刷新收盘估值」生成首日基线）"
                            } else {
                                "已记录首日快照（${last.tradeDate}，总资产 ¥${String.format(Locale.US, "%.2f", last.totalAsset)}）"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "累计满 2 个交易日收盘快照后自动绘制真实资产曲线与沪深 300 基准对比，绝不编造历史点位。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                return@Column
            }

            // 相对所选区间起点归一化累计收益率（同起点口径对比账户 vs 沪深300）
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
                lastPfRet > 0.005 -> StockRedUp
                lastPfRet < -0.005 -> StockGreenDown
                else -> BrandPrimary
            }
            val gridColor = MaterialTheme.colorScheme.outlineVariant

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(150.dp)
            ) {
                val w = size.width
                val h = size.height
                val stepX = w / (visible.size - 1).coerceAtLeast(1)

                fun yOf(pct: Double): Float {
                    val ratio = ((pct - minVal) / span).toFloat().coerceIn(0f, 1f)
                    return h - ratio * h
                }

                // 0% 初始本金基线（虚线）
                val zeroY = yOf(0.0)
                drawLine(
                    color = gridColor,
                    start = Offset(0f, zeroY),
                    end = Offset(w, zeroY),
                    strokeWidth = 2f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                )

                // 沪深 300 基准曲线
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
                        color = WarningAmber,
                        style = Stroke(width = 3.5f, cap = StrokeCap.Round)
                    )
                }

                // 模拟账户收益曲线与渐变面积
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
                        colors = listOf(pfColor.copy(alpha = 0.22f), Color.Transparent),
                        startY = 0f,
                        endY = h
                    )
                )
                drawPath(
                    path = pfPath,
                    color = pfColor,
                    style = Stroke(width = 5f, cap = StrokeCap.Round)
                )
            }

            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = visible.first().tradeDate,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val benchLast = benchmarkReturns.lastOrNull()
                Text(
                    text = buildString {
                        append("区间账户 ${formatSignedPct(lastPfRet)}")
                        if (benchLast != null) {
                            append(" · 沪深300 ${formatSignedPct(benchLast)}")
                        }
                    },
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = visible.last().tradeDate,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(color, CircleShape)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun formatSignedPct(v: Double): String =
    String.format(Locale.US, "%+.2f%%", v)
