package com.atride.asm.ui.chart

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atride.asm.core.model.PortfolioDailySnapshot
import com.atride.asm.feature.simulation.model.EquityRange
import com.atride.asm.ui.ComponentThemePreviews
import com.atride.asm.ui.PreviewFixtures
import com.atride.asm.ui.StockMonitorAdaptiveThemePreview
import com.atride.asm.ui.i18n.isChineseUi
import com.atride.asm.ui.i18n.localizedLabel
import com.atride.asm.ui.i18n.tr
import com.atride.asm.ui.theme.BrandPrimary
import com.atride.asm.ui.theme.CodeTextStyle
import com.atride.asm.ui.theme.FintechTheme
import com.atride.asm.ui.theme.NumericStyle
import com.atride.asm.ui.theme.StockNameStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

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
                text = tr("资产收益曲线", "Equity Curve"),
                style = StockNameStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LegendDot(color = BrandPrimary, label = tr("模拟账户", "Portfolio"))
                LegendDot(
                    color = if (hasBenchmark) colors.avgPriceLine else colors.textMuted,
                    label = if (hasBenchmark) tr("沪深300", "CSI 300") else tr("基准暂缺", "No Bench")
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
                        text = range.localizedLabel(),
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
                        tr(
                            "尚无每日收盘估值快照（点击「刷新估值」生成首日基线）",
                            "No daily valuation snapshot yet (tap Refresh Valuation to create baseline)"
                        )
                    } else {
                        tr(
                            "已记录首日快照（${last.tradeDate} · 总资产 ¥${String.format(Locale.US, "%,.2f", last.totalAsset)}）",
                            "Day-1 baseline recorded (${last.tradeDate} · Equity ¥${String.format(Locale.US, "%,.2f", last.totalAsset)})"
                        )
                    },
                    style = NumericStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                    color = colors.textPrimary
                )
                Text(
                    text = tr(
                        "累计满 2 个交易日收盘快照后自动绘制真实资产曲线与沪深 300 基准对比，绝不编造历史点位。",
                        "Equity curve vs CSI 300 renders automatically once 2+ trading days of snapshots are recorded."
                    ),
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
            lastPfRet > 0.005 -> colors.quoteGainColor
            lastPfRet < -0.005 -> colors.quoteLossColor
            else -> BrandPrimary
        }
        val gridColor = colors.hairline
        val zeroLineColor = colors.textMuted.copy(alpha = 0.55f)
        val benchColor = colors.avgPriceLine
        val crosshairColor = colors.textSecondary.copy(alpha = 0.78f)

        var scrubIndex by remember(visible) { mutableStateOf<Int?>(null) }
        val activeScrubIdx = scrubIndex?.takeIf { it in visible.indices }

        // 手指按压/拖拽历史查净值 HUD（松手即回归简洁模式）
        if (activeScrubIdx != null) {
            val snap = visible[activeScrubIdx]
            val pfRet = portfolioReturns[activeScrubIdx]
            val benchRet = benchmarkReturns[activeScrubIdx]
            val retColor = colors.quoteColor(pfRet)
            val isChinese = isChineseUi()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(colors.bgCanvas)
                    .border(0.5.dp, colors.hairline, RoundedCornerShape(6.dp))
                    .padding(horizontal = 9.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = if (isChinese) {
                            "${snap.tradeDate} · 总资产 ¥${String.format(Locale.US, "%,.2f", snap.totalAsset)}"
                        } else {
                            "${snap.tradeDate} · Equity ¥${String.format(Locale.US, "%,.2f", snap.totalAsset)}"
                        },
                        style = CodeTextStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                        color = colors.textPrimary
                    )
                    Text(
                        text = buildString {
                            append(if (isChinese) "回撤 " else "DD ")
                            append(String.format(Locale.US, "%.2f%%", snap.drawdownPct))
                            if (benchRet != null) {
                                append(if (isChinese) " · 沪深300 " else " · CSI300 ")
                                append(formatSignedPct(benchRet))
                            }
                        },
                        style = CodeTextStyle.copy(fontSize = 10.sp),
                        color = colors.textMuted
                    )
                }
                Text(
                    text = formatSignedPct(pfRet),
                    style = NumericStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
                    color = retColor
                )
            }
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(154.dp)
                .pointerInput(visible) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val startX = down.position.x
                        val startY = down.position.y
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val count = visible.size
                        fun idxForX(x: Float): Int =
                            ((x / w) * (count - 1)).roundToInt().coerceIn(0, count - 1)

                        scrubIndex = idxForX(startX)
                        var horizontalLocked = false
                        var moved = false

                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break

                                val dx = change.position.x - startX
                                val dy = change.position.y - startY
                                if (!moved && (abs(dx) > 6f || abs(dy) > 6f)) {
                                    moved = true
                                    if (abs(dx) >= abs(dy) * 0.8f) {
                                        horizontalLocked = true
                                    } else {
                                        // 纵向手势立即归还外层滚动，避免卡住列表上下滑
                                        break
                                    }
                                }
                                if (horizontalLocked) {
                                    change.consume()
                                    scrubIndex = idxForX(change.position.x)
                                }
                            }
                        } finally {
                            scrubIndex = null
                        }
                    }
                }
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

            // 查净值十字标线与高亮点
            if (activeScrubIdx != null) {
                val sx = activeScrubIdx * stepX
                val sy = yOf(portfolioReturns[activeScrubIdx])
                drawLine(
                    color = crosshairColor,
                    start = Offset(sx, 0f),
                    end = Offset(sx, h),
                    strokeWidth = 0.9.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 4f), 0f)
                )
                benchmarkReturns[activeScrubIdx]?.let { bVal ->
                    drawCircle(
                        color = benchColor,
                        radius = 3.2.dp.toPx(),
                        center = Offset(sx, yOf(bVal))
                    )
                }
                drawCircle(
                    color = pfColor.copy(alpha = 0.28f),
                    radius = 7.dp.toPx(),
                    center = Offset(sx, sy)
                )
                drawCircle(
                    color = pfColor,
                    radius = 3.8.dp.toPx(),
                    center = Offset(sx, sy)
                )
            }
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
            val isChineseFooter = isChineseUi()
            Text(
                text = buildString {
                    append(if (isChineseFooter) "区间 " else "Range ")
                    append(formatSignedPct(lastPfRet))
                    if (benchLast != null) {
                        append(if (isChineseFooter) " · 沪深300 " else " · CSI300 ")
                        append(formatSignedPct(benchLast))
                    }
                    append(if (isChineseFooter) " · 滑动查净值" else " · Drag to inspect")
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
