package com.atride.asm.feature.detail.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atride.asm.core.model.Stock
import com.atride.asm.feature.detail.analysis.KlineStructureAnalyzer
import com.atride.asm.feature.detail.analysis.KlineStructureReport
import com.atride.asm.feature.detail.analysis.KlineTrendStage
import com.atride.asm.feature.detail.analysis.MaLineKind
import com.atride.asm.feature.detail.analysis.MaLineReading
import com.atride.asm.feature.detail.analysis.MaSlopeDirection
import com.atride.asm.feature.detail.model.ChartPeriod
import com.atride.asm.feature.glossary.ui.formatGlossaryRichText
import com.atride.asm.ui.component.FintechHairline
import com.atride.asm.ui.i18n.isChineseUi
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
import com.atride.asm.ui.theme.MarketTagSzBg
import com.atride.asm.ui.theme.NumericStyle
import com.atride.asm.ui.theme.StockNameStyle
import com.atride.asm.ui.theme.WarningAmber
import com.atride.asm.ui.theme.WarningContainer
import java.util.Locale

@Composable
internal fun KlineGuideTerminalSection(
    stock: Stock,
    selectedPeriod: ChartPeriod,
    report: KlineStructureReport?,
    showStructureOverlay: Boolean,
    onToggleStructureOverlay: () -> Unit,
    onSwitchToDaily: () -> Unit,
    onAskAiCoach: (String) -> Unit
) {
    val colors = FintechTheme.colors
    val isChinese = isChineseUi()
    val isKlinePeriod = selectedPeriod != ChartPeriod.TIMELINE && selectedPeriod != ChartPeriod.FIVE_DAY

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (!isKlinePeriod || report == null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.bgSurface)
                    .border(0.5.dp, colors.hairline, RoundedCornerShape(8.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.Start
            ) {
                Text(
                    text = tr("实时 K 线看图拆解", "Live K-Line Chart Coach"),
                    style = StockNameStyle.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary
                )
                Text(
                    text = if (!isKlinePeriod) {
                        tr(
                            "当前处于分时视图。切换到日 K / 周 K / 月 K 后，将自动结合当前走势拆解波段高低点、四条均线角色、支撑压力位与多空剧本。",
                            "Switch to Daily, Weekly, or Monthly K-line to inspect wave highs/lows, MA structure, support/resistance, and bull/bear scenarios."
                        )
                    } else {
                        tr(
                            "当前 K 线数据不足（需至少 8 根 K 线），暂无法生成波段与均线结构拆解。",
                            "At least 8 K-line bars are required to compute wave and moving-average structure."
                        )
                    },
                    style = CodeTextStyle.copy(fontSize = 12.sp, lineHeight = 18.sp),
                    color = colors.textSecondary
                )
                if (!isKlinePeriod) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(BrandPrimaryContainer)
                            .border(0.5.dp, BrandPrimary.copy(alpha = 0.65f), RoundedCornerShape(6.dp))
                            .clickable(onClick = onSwitchToDaily)
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = tr("切换到日 K 查看图解", "Switch to Daily K-Line"),
                            style = CodeTextStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                            color = BrandPrimary
                        )
                    }
                }
            }
            return
        }

        // 1. 头部：阶段标签 + 图上支撑/压力线开关
        val (stageLabel, stageColor) = stageStyle(report.stage, isChinese)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(stageColor.copy(alpha = 0.16f))
                        .border(0.5.dp, stageColor.copy(alpha = 0.45f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 7.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = stageLabel,
                        style = CodeTextStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                        color = stageColor,
                        maxLines = 1
                    )
                }
                Text(
                    text = tr("近 ${report.lookbackBars} 根结构拆解", "${report.lookbackBars}-Bar Readout"),
                    style = CodeTextStyle.copy(fontSize = 11.sp),
                    color = colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(if (showStructureOverlay) MarketTagSzBg else colors.bgSurface)
                    .border(
                        width = 0.5.dp,
                        color = if (showStructureOverlay) MarketTagSz.copy(alpha = 0.7f) else colors.hairline,
                        shape = RoundedCornerShape(5.dp)
                    )
                    .clickable(onClick = onToggleStructureOverlay)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (showStructureOverlay) MarketTagSz else colors.textMuted)
                )
                Text(
                    text = if (showStructureOverlay) {
                        tr("图上标注：开", "Lines: ON")
                    } else {
                        tr("图上标注：关", "Lines: OFF")
                    },
                    style = CodeTextStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Medium),
                    color = if (showStructureOverlay) MarketTagSz else colors.textSecondary,
                    maxLines = 1
                )
            }
        }

        // 一句话阶段定性
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .clip(RoundedCornerShape(8.dp))
                .background(colors.bgSurface)
                .border(0.5.dp, colors.hairline, RoundedCornerShape(8.dp))
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .background(stageColor)
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = if (isChinese) report.stageHeadlineZh else report.stageHeadlineEn,
                    style = StockNameStyle.copy(fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, lineHeight = 20.sp),
                    color = colors.textPrimary
                )
                Text(
                    text = if (isChinese) report.waveNarrativeZh else report.waveNarrativeEn,
                    style = CodeTextStyle.copy(fontSize = 12.sp, lineHeight = 18.sp),
                    color = colors.textSecondary
                )
            }
        }

        // 2. 波段高低刻度条 + 关键支撑/压力位卡片（颜色与 K 线图上虚线严格一致）
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(colors.bgSurface)
                .border(0.5.dp, colors.hairline, RoundedCornerShape(8.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = tr("波段高低与关键位", "SWING RANGE & KEY LEVELS"),
                    style = CodeTextStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.textMuted
                )
                Text(
                    text = tr("区间分位 ${report.rangePositionPct.toInt()}%", "Range Pos ${report.rangePositionPct.toInt()}%"),
                    style = NumericStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary
                )
            }

            // 区间位置可视化刻度条
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(14.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    val fraction = (report.rangePositionPct / 100.0).toFloat().coerceIn(0f, 1f)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(colors.bgInteractive)
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(fraction)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(BrandPrimary.copy(alpha = 0.65f))
                    )
                    val dotOffset = (maxWidth - 10.dp) * fraction
                    Box(
                        modifier = Modifier
                            .offset(x = dotOffset)
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(BrandPrimary)
                            .border(1.5.dp, colors.bgSurface, CircleShape)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = tr(
                            "区间低 ${fmtPrice(report.recentLow)} (${report.recentLowDate.takeLast(5)})",
                            "Low ${fmtPrice(report.recentLow)} (${report.recentLowDate.takeLast(5)})"
                        ),
                        style = CodeTextStyle.copy(fontSize = 10.5.sp),
                        color = colors.textSecondary
                    )
                    Text(
                        text = tr(
                            "区间高 ${fmtPrice(report.recentHigh)} (${report.recentHighDate.takeLast(5)})",
                            "High ${fmtPrice(report.recentHigh)} (${report.recentHighDate.takeLast(5)})"
                        ),
                        style = CodeTextStyle.copy(fontSize = 10.5.sp),
                        color = colors.textSecondary
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val supDistPct = (report.supportPrice - report.latestClose) / report.latestClose * 100.0
                val resDistPct = (report.resistancePrice - report.latestClose) / report.latestClose * 100.0
                KeyLevelPillBox(
                    tag = tr("关键支撑", "SUPPORT"),
                    price = fmtPrice(report.supportPrice),
                    distText = String.format(Locale.US, "%+.1f%%", supDistPct),
                    source = if (isChinese) report.supportSourceZh else report.supportSourceEn,
                    accent = MarketTagSz,
                    modifier = Modifier.weight(1f)
                )
                KeyLevelPillBox(
                    tag = tr("关键压力", "RESISTANCE"),
                    price = fmtPrice(report.resistancePrice),
                    distText = String.format(Locale.US, "%+.1f%%", resDistPct),
                    source = if (isChinese) report.resistanceSourceZh else report.resistanceSourceEn,
                    accent = AiAccent,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // 3. 图上黄/蓝/紫/青四条彩线速读
        if (report.maReadings.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.bgSurface)
                    .border(0.5.dp, colors.hairline, RoundedCornerShape(8.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = tr("图上彩线含义与当前位置（点击对照上方 K 线）", "MOVING AVERAGES COLOR LEGEND"),
                    style = CodeTextStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.textMuted
                )
                report.maReadings.forEachIndexed { idx, reading ->
                    if (idx > 0) FintechHairline()
                    MaLegendRow(reading = reading, isChinese = isChinese)
                }
            }
        }

        // 4. 量价与副图指标白话翻译
        val styledVp = remember(report.volumePriceReadZh, report.volumePriceReadEn, isChinese, colors.textPrimary, colors.bgInteractive) {
            formatGlossaryRichText(
                raw = if (isChinese) report.volumePriceReadZh else report.volumePriceReadEn,
                boldColor = colors.textPrimary,
                codeBg = colors.bgInteractive,
                codeColor = BrandPrimary
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(colors.bgSurface)
                .border(0.5.dp, colors.hairline, RoundedCornerShape(8.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = tr("量价与动能翻译", "VOLUME & MOMENTUM TRANSLATION"),
                style = CodeTextStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                color = colors.textMuted
            )
            Text(
                text = styledVp,
                style = CodeTextStyle.copy(fontSize = 12.5.sp, lineHeight = 19.sp),
                color = colors.textPrimary
            )
            Text(
                text = if (isChinese) report.indicatorReadZh else report.indicatorReadEn,
                style = CodeTextStyle.copy(fontSize = 12.sp, lineHeight = 18.sp),
                color = colors.textSecondary
            )
        }

        // 5. 多空情景验证剧本（把“猜涨跌”变成“有条件验证”）
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = tr("多空验证剧本（怎么看涨 · 哪里认错）", "BULL / BEAR VERIFICATION PLAYBOOK"),
                style = CodeTextStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                color = colors.textMuted
            )
            ScenarioRuleBox(
                title = tr("看涨确认条件（多头延续/反转信号）", "BULLISH CONFIRMATION"),
                body = if (isChinese) report.bullishConditionZh else report.bullishConditionEn,
                accent = MarketTagSz
            )
            ScenarioRuleBox(
                title = tr("看跌失效底线（结构破坏/防守线）", "BEARISH INVALIDATION"),
                body = if (isChinese) report.bearishInvalidationZh else report.bearishInvalidationEn,
                accent = WarningAmber
            )
        }

        // 6. 让 AI 老师傅结合这张 K 线教我看 CTA
        val periodLabel = when (selectedPeriod) {
            ChartPeriod.WEEKLY -> tr("周K", "Weekly")
            ChartPeriod.MONTHLY -> tr("月K", "Monthly")
            else -> tr("日K", "Daily")
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(42.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(AiAccentContainer)
                .border(0.5.dp, AiAccent.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
                .clickable {
                    val prompt = KlineStructureAnalyzer.buildCoachAiPrompt(
                        stockName = stock.name,
                        symbol = stock.symbol,
                        periodLabel = periodLabel,
                        report = report,
                        isChinese = isChinese
                    )
                    onAskAiCoach(prompt)
                }
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = AppIcons.AutoAwesome,
                contentDescription = null,
                tint = AiAccent,
                modifier = Modifier.size(15.dp)
            )
            Spacer(modifier = Modifier.width(7.dp))
            Text(
                text = tr(
                    "让 AI 结合这张 K 线手把手教我看",
                    "Ask AI Coach to Walk Through This Chart"
                ),
                style = StockNameStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                color = AiAccent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun KeyLevelPillBox(
    tag: String,
    price: String,
    distText: String,
    source: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val colors = FintechTheme.colors
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(accent.copy(alpha = 0.08f))
            .border(0.5.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = tag,
                style = BadgeTextStyle.copy(fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold),
                color = accent
            )
            Text(
                text = distText,
                style = CodeTextStyle.copy(fontSize = 10.sp),
                color = colors.textSecondary
            )
        }
        Text(
            text = price,
            style = NumericStyle.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold),
            color = colors.textPrimary
        )
        Text(
            text = source,
            style = CodeTextStyle.copy(fontSize = 10.5.sp),
            color = colors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun MaLegendRow(
    reading: MaLineReading,
    isChinese: Boolean
) {
    val colors = FintechTheme.colors
    val (dotColor, titleText, roleText) = when (reading.kind) {
        MaLineKind.MA5 -> Triple(
            colors.avgPriceLine,
            if (isChinese) "黄线 MA5" else "Yellow MA5",
            if (isChinese) "5日短线进攻" else "5-bar momentum"
        )
        MaLineKind.MA10 -> Triple(
            BrandPrimary,
            if (isChinese) "蓝线 MA10" else "Blue MA10",
            if (isChinese) "10日短波段防守" else "10-bar swing"
        )
        MaLineKind.MA20 -> Triple(
            AiAccent,
            if (isChinese) "紫线 MA20" else "Purple MA20",
            when (reading.slope) {
                MaSlopeDirection.RISING -> if (isChinese) "生命线 · 拐头向上" else "Lifeline · Rising"
                MaSlopeDirection.FALLING -> if (isChinese) "生命线 · 向下压制" else "Lifeline · Falling"
                else -> if (isChinese) "生命线 · 走平震荡" else "Lifeline · Flat"
            }
        )
        MaLineKind.MA60 -> Triple(
            MarketTagSz,
            if (isChinese) "青线 MA60" else "Cyan MA60",
            if (isChinese) "60日中期牛熊线" else "60-bar trendline"
        )
    }

    val statusText = if (reading.isPriceAbove) {
        if (isChinese) "站上支撑" else "Above"
    } else {
        if (isChinese) "在线下受压" else "Below"
    }
    val statusColor = if (reading.isPriceAbove) MarketTagSz else WarningAmber

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            modifier = Modifier.weight(1f)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = titleText,
                    style = CodeTextStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary,
                    maxLines = 1
                )
                Text(
                    text = roleText,
                    style = CodeTextStyle.copy(fontSize = 10.5.sp),
                    color = colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = fmtPrice(reading.value),
                    style = NumericStyle.copy(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary
                )
                Text(
                    text = String.format(Locale.US, "%+.1f%%", reading.diffPctFromClose),
                    style = CodeTextStyle.copy(fontSize = 10.sp),
                    color = colors.textSecondary
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(3.dp))
                    .background(statusColor.copy(alpha = 0.14f))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = statusText,
                    style = BadgeTextStyle.copy(fontSize = 9.5.sp),
                    color = statusColor,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun ScenarioRuleBox(
    title: String,
    body: String,
    accent: Color
) {
    val colors = FintechTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clip(RoundedCornerShape(8.dp))
            .background(colors.bgSurface)
            .border(0.5.dp, accent.copy(alpha = 0.3f), RoundedCornerShape(8.dp))
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .fillMaxHeight()
                .background(accent)
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = title,
                style = CodeTextStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                color = accent
            )
            Text(
                text = body,
                style = CodeTextStyle.copy(fontSize = 12.sp, lineHeight = 18.5.sp),
                color = colors.textPrimary
            )
        }
    }
}

private fun stageStyle(stage: KlineTrendStage, isChinese: Boolean): Pair<String, Color> = when (stage) {
    KlineTrendStage.BULL_TREND -> (if (isChinese) "多头上升趋势" else "Bull Uptrend") to MarketTagSz
    KlineTrendStage.REBOUND_PULLBACK -> (if (isChinese) "反弹后回踩蓄势" else "Rebound Pullback") to BrandPrimary
    KlineTrendStage.BOTTOM_BASE -> (if (isChinese) "低位筑底观察" else "Bottom Base") to AiAccent
    KlineTrendStage.RANGE_CONSOLIDATION -> (if (isChinese) "箱体震荡拉锯" else "Range Chop") to BrandPrimary
    KlineTrendStage.WEAK_REBOUND -> (if (isChinese) "跌势弱反抽" else "Weak Bounce") to WarningAmber
    KlineTrendStage.BEAR_DOWNTREND -> (if (isChinese) "空头下行趋势" else "Bear Downtrend") to WarningAmber
}

private fun fmtPrice(v: Double): String = String.format(Locale.US, "%.2f", v)
