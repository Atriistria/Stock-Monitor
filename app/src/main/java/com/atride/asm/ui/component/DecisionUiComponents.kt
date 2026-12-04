package com.atride.asm.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atride.asm.core.model.AgentRunStatus
import com.atride.asm.core.model.AgentRunSummary
import com.atride.asm.core.model.AgentToolTraceItem
import com.atride.asm.core.model.DataQualityStatus
import com.atride.asm.core.model.DecisionAction
import com.atride.asm.core.model.DecisionInputSnapshot
import com.atride.asm.core.model.DecisionValidationStatus
import com.atride.asm.core.model.StockDecision
import com.atride.asm.data.ai.DeepSeekParsers
import com.atride.asm.ui.ComponentThemePreviews
import com.atride.asm.ui.PreviewFixtures
import com.atride.asm.ui.StockMonitorAdaptiveThemePreview
import com.atride.asm.ui.theme.AiAccent
import com.atride.asm.ui.theme.AiAccentContainer
import com.atride.asm.ui.theme.BadgeTextStyle
import com.atride.asm.ui.theme.BrandPrimary
import com.atride.asm.ui.theme.CodeTextStyle
import com.atride.asm.ui.theme.FintechTheme
import com.atride.asm.ui.theme.NumericStyle
import com.atride.asm.ui.theme.StockGreenContainer
import com.atride.asm.ui.theme.StockGreenDown
import com.atride.asm.ui.theme.StockNameStyle
import com.atride.asm.ui.theme.StockRedContainer
import com.atride.asm.ui.theme.StockRedUp
import com.atride.asm.ui.theme.WarningAmber
import java.util.Locale

data class DecisionBadgeStyle(
    val containerColor: Color,
    val contentColor: Color
)

fun DecisionAction.badgeStyle(): DecisionBadgeStyle = when (this) {
    DecisionAction.BUY -> DecisionBadgeStyle(StockRedContainer, StockRedUp)
    DecisionAction.HOLD -> DecisionBadgeStyle(AiAccentContainer, AiAccent)
    DecisionAction.REDUCE -> DecisionBadgeStyle(Color(0x24F5A623), WarningAmber)
    DecisionAction.SELL -> DecisionBadgeStyle(StockGreenContainer, StockGreenDown)
    DecisionAction.WATCH -> DecisionBadgeStyle(Color(0x1F8E95A5), Color(0xFF8E95A5))
    DecisionAction.INSUFFICIENT_DATA -> DecisionBadgeStyle(Color(0x24F5A623), WarningAmber)
}

fun DataQualityStatus.badgeStyle(): DecisionBadgeStyle = when (this) {
    DataQualityStatus.NORMAL -> DecisionBadgeStyle(StockGreenContainer, StockGreenDown)
    DataQualityStatus.DELAYED -> DecisionBadgeStyle(Color(0x24F5A623), WarningAmber)
    DataQualityStatus.MISSING, DataQualityStatus.ABNORMAL -> DecisionBadgeStyle(StockRedContainer, StockRedUp)
}

@Composable
fun DecisionActionPill(
    action: DecisionAction,
    modifier: Modifier = Modifier
) {
    val style = action.badgeStyle()
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(style.containerColor)
            .padding(horizontal = 6.dp, vertical = 2.5.dp)
    ) {
        Text(
            text = action.uiLabel,
            color = style.contentColor,
            style = BadgeTextStyle.copy(fontSize = 10.sp)
        )
    }
}

@Composable
fun DataStatusPill(
    status: DataQualityStatus,
    modifier: Modifier = Modifier
) {
    val style = status.badgeStyle()
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(3.dp))
            .background(style.containerColor)
            .padding(horizontal = 5.dp, vertical = 2.dp)
    ) {
        Text(
            text = "数据${status.uiLabel}",
            color = style.contentColor,
            style = BadgeTextStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.Medium)
        )
    }
}

@Composable
fun AgentExecutionTraceSection(
    run: AgentRunSummary,
    modifier: Modifier = Modifier
) {
    val colors = FintechTheme.colors
    val statusColor = when (run.status) {
        AgentRunStatus.COMPLETED -> colors.stockDown
        AgentRunStatus.PENDING, AgentRunStatus.RUNNING -> AiAccent
        AgentRunStatus.LIMIT_EXCEEDED, AgentRunStatus.INCOMPLETE -> WarningAmber
        AgentRunStatus.FAILED -> colors.stockUp
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(colors.bgSurface)
            .border(0.5.dp, colors.hairline, RoundedCornerShape(8.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Agent 执行轨迹（Koog Runtime）",
                style = BadgeTextStyle.copy(fontSize = 11.sp),
                color = AiAccent
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(3.dp))
                    .background(statusColor.copy(alpha = 0.14f))
                    .padding(horizontal = 5.dp, vertical = 2.dp)
            ) {
                Text(
                    text = run.status.uiLabel,
                    color = statusColor,
                    style = BadgeTextStyle.copy(fontSize = 10.sp)
                )
            }
        }

        Text(
            text = buildString {
                append("Run ${run.id.takeLast(12)}")
                if (run.iterationCount > 0 || run.toolCallCount > 0) {
                    append(" · ${run.iterationCount} 轮推理 · ${run.toolCallCount} 次工具")
                }
                if (run.totalTokens > 0) append(" · ${run.totalTokens} tokens")
                if (run.durationMs > 0) append(" · ${String.format(Locale.US, "%.1fs", run.durationMs / 1000.0)}")
            },
            style = CodeTextStyle.copy(fontSize = 10.sp),
            color = colors.textMuted
        )

        if (run.toolTraces.isEmpty()) {
            Text(
                text = if (run.status.isTerminal) "本次任务未记录工具调用" else "等待 Agent 自主选择并调用只读数据工具...",
                style = CodeTextStyle.copy(fontSize = 11.sp),
                color = colors.textSecondary
            )
        } else {
            run.toolTraces.forEach { trace ->
                ToolTraceRow(trace)
            }
        }

        if (!run.errorMessage.isNullOrBlank()) {
            Text(
                text = "异常说明：${run.errorMessage}",
                style = CodeTextStyle.copy(fontSize = 11.sp),
                color = colors.stockUp
            )
        }
    }
}

@Composable
private fun ToolTraceRow(trace: AgentToolTraceItem) {
    val colors = FintechTheme.colors
    val traceColor = when (trace.status) {
        "SUCCESS" -> colors.stockDown
        "REJECTED", "TIMEOUT" -> WarningAmber
        else -> colors.stockUp
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(colors.bgCanvas)
            .border(0.5.dp, colors.hairline, RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "#${trace.sequence} ${trace.toolName}",
                style = CodeTextStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary
            )
            Text(
                text = "${trace.status} · ${trace.durationMs}ms",
                style = CodeTextStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                color = traceColor
            )
        }
        Text(
            text = "参数：${trace.inputSummaryJson}",
            style = CodeTextStyle.copy(fontSize = 10.sp),
            color = colors.textMuted
        )
        trace.outputSummaryJson?.takeIf { it.isNotBlank() }?.let { out ->
            Text(
                text = "结果：$out",
                style = CodeTextStyle.copy(fontSize = 10.sp),
                color = colors.textSecondary
            )
        }
    }
}

/**
 * 「查看完整分析」结构化详情弹窗。
 */
@Composable
fun DecisionFullAnalysisDialog(
    decision: StockDecision,
    agentRun: AgentRunSummary? = null,
    onDismiss: () -> Unit
) {
    val colors = FintechTheme.colors
    val snapshot = remember(decision.inputSnapshotJson) {
        if (decision.inputSnapshotJson.isBlank()) {
            null
        } else {
            runCatching {
                DeepSeekParsers.json.decodeFromString<DecisionInputSnapshot>(decision.inputSnapshotJson)
            }.getOrNull()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.bgSurface,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "${decision.stockName}（${decision.symbol}）",
                    style = StockNameStyle.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary
                )
                DecisionActionPill(decision.action)
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = decision.summary,
                    style = NumericStyle.copy(fontSize = 13.sp, lineHeight = 19.sp),
                    color = colors.textPrimary
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.bgCanvas)
                        .border(0.5.dp, colors.hairline, RoundedCornerShape(8.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    InfoLine("决策日期", decision.decisionDate)
                    InfoLine("分析范围", "${decision.analysisScope}（仅技术面）")
                    InfoLine("数据截止", decision.dataAsOf)
                    InfoLine("参考价(未复权)", if (decision.referencePrice > 0.0) formatNum2(decision.referencePrice) else "—")
                    InfoLine("研究周期", "${decision.horizonMinDays}～${decision.horizonMaxDays} 交易日")
                    InfoLine("置信等级", decision.confidenceLabel.uiLabel)
                    InfoLine("数据充分度", "${decision.dataSufficiency.uiLabel}（${decision.dataStatus.uiLabel}）")
                    InfoLine("校验状态", decision.validationStatus.uiLabel)
                    if (decision.unavailableSources.isNotEmpty()) {
                        InfoLine("未接入数据源", decision.unavailableSources.joinToString(", "))
                    }
                    if (decision.rerunReason != null) {
                        InfoLine("重跑原因", decision.rerunReason)
                    }
                }

                if (agentRun != null && (decision.analysisRunId.isBlank() || agentRun.id == decision.analysisRunId)) {
                    AgentExecutionTraceSection(run = agentRun)
                }

                snapshot?.indicators?.let { ind ->
                    SectionHeader("本地确定性技术指标（${ind.indicatorVersion}）")
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.bgCanvas)
                            .border(0.5.dp, colors.hairline, RoundedCornerShape(8.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        InfoLine("MA5 / MA10", "${fmtNullable(ind.ma5)} / ${fmtNullable(ind.ma10)}")
                        InfoLine("MA20 / MA60", "${fmtNullable(ind.ma20)} / ${fmtNullable(ind.ma60)}")
                        InfoLine("RSI14", fmtNullable(ind.rsi14))
                        InfoLine("MACD (DIF/DEA/柱)", "${fmtNullable(ind.macdDif)} / ${fmtNullable(ind.macdDea)} / ${fmtNullable(ind.macdHist)}")
                        InfoLine("ATR14 (波动率)", "${fmtNullable(ind.atr14)} (${fmtNullablePct(ind.atr14Percent)})")
                        InfoLine("近5/20/60日", "${fmtNullableSignedPct(ind.return5dPct)} / ${fmtNullableSignedPct(ind.return20dPct)} / ${fmtNullableSignedPct(ind.return60dPct)}")
                        InfoLine("20/60日分位", "${fmtNullablePct(ind.positionIn20dRangePct)} / ${fmtNullablePct(ind.positionIn60dRangePct)}")
                        InfoLine("量比20日均量", fmtNullable(ind.volumeVsAvg20))
                        InfoLine("有效前复权K线", "${ind.barCount} 根")
                    }
                }

                snapshot?.benchmarkContext?.let { bench ->
                    SectionHeader("市场环境基准（${bench.name}）")
                    Text(
                        text = "日期 ${bench.tradeDate} · 收盘 ${formatNum2(bench.close)}（日 ${fmtNullableSignedPct(bench.changeRatePct)} · 5日 ${fmtNullableSignedPct(bench.return5dPct)} · 20日 ${fmtNullableSignedPct(bench.return20dPct)}）",
                        style = CodeTextStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
                        color = colors.textSecondary
                    )
                }

                if (decision.supportingEvidence.isNotEmpty()) {
                    SectionHeader("支持证据")
                    decision.supportingEvidence.forEach { BulletItem("• $it", colors.textPrimary) }
                }

                if (decision.contradictingEvidence.isNotEmpty()) {
                    SectionHeader("反向证据与分歧")
                    decision.contradictingEvidence.forEach { BulletItem("• $it", WarningAmber) }
                }

                if (decision.entryPlan.conditions.isNotEmpty() || decision.entryPlan.limitPrice != null) {
                    SectionHeader("入场计划（${decision.entryPlan.type.uiLabel}）")
                    decision.entryPlan.limitPrice?.let {
                        BulletItem("• 条件观察参考价：${formatNum2(it)}", colors.textPrimary)
                    }
                    decision.entryPlan.conditions.forEach { BulletItem("• $it", colors.textSecondary) }
                }

                if (decision.invalidationConditions.isNotEmpty()) {
                    SectionHeader("判断失效条件")
                    decision.invalidationConditions.forEach { BulletItem("• $it", colors.stockUp) }
                }

                if (decision.riskFactors.isNotEmpty()) {
                    SectionHeader("风险因素")
                    decision.riskFactors.forEach { BulletItem("• $it", colors.textSecondary) }
                }

                if (decision.missingData.isNotEmpty()) {
                    SectionHeader("缺失数据与分析边界")
                    decision.missingData.forEach { BulletItem("• $it", colors.textMuted) }
                    decision.limitations.forEach { BulletItem("• $it", colors.textMuted) }
                }

                FintechHairline()
                Text(
                    text = "模型 ${decision.modelId} · 提示词 ${decision.promptVersion} · 规则 ${decision.tradingRuleVersion}\n生成 ${decision.generatedAt} · 来源 ${decision.triggerType.uiLabel}\n快照 ${decision.inputSnapshotId}",
                    style = CodeTextStyle.copy(fontSize = 10.sp, lineHeight = 15.sp),
                    color = colors.textMuted
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭", color = colors.textPrimary)
            }
        }
    )
}

/**
 * 「历史决策」版本列表弹窗。
 */
@Composable
fun DecisionHistoryDialog(
    symbol: String,
    stockName: String,
    decisions: List<StockDecision>,
    onSelectDecision: (StockDecision) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = FintechTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.bgSurface,
        title = {
            Text(
                text = "$stockName（$symbol）历史决策（${decisions.size}）",
                style = StockNameStyle.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary
            )
        },
        text = {
            if (decisions.isEmpty()) {
                Text(
                    text = "暂无历史决策记录。",
                    style = CodeTextStyle,
                    color = colors.textMuted
                )
            } else {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    decisions.forEach { item ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(colors.bgCanvas)
                                .border(0.5.dp, colors.hairline, RoundedCornerShape(8.dp))
                                .clickable { onSelectDecision(item) }
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    DecisionActionPill(item.action)
                                    Text(
                                        text = item.decisionDate,
                                        style = CodeTextStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                                        color = colors.textPrimary
                                    )
                                    if (item.isLatestForDate) {
                                        Text(
                                            text = "最新",
                                            style = BadgeTextStyle.copy(fontSize = 10.sp),
                                            color = BrandPrimary
                                        )
                                    }
                                }
                                DataStatusPill(item.dataStatus)
                            }
                            Text(
                                text = item.summary,
                                style = NumericStyle.copy(fontSize = 12.sp, lineHeight = 17.sp),
                                maxLines = 2,
                                color = colors.textSecondary
                            )
                            val statusNote = if (item.validationStatus != DecisionValidationStatus.VALID) {
                                " · ${item.validationStatus.uiLabel}"
                            } else {
                                ""
                            }
                            val rerunNote = item.rerunReason?.let { " · 重跑：$it" }.orEmpty()
                            Text(
                                text = "${item.triggerType.uiLabel}$statusNote$rerunNote · ${item.modelId}",
                                style = CodeTextStyle.copy(fontSize = 10.sp),
                                color = colors.textMuted
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭", color = colors.textPrimary)
            }
        }
    )
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = BadgeTextStyle.copy(fontSize = 11.sp),
        color = AiAccent
    )
}

@Composable
private fun BulletItem(text: String, color: Color = FintechTheme.colors.textSecondary) {
    Text(
        text = text,
        style = NumericStyle.copy(fontSize = 12.sp, lineHeight = 17.sp),
        color = color
    )
}

@Composable
private fun InfoLine(label: String, value: String) {
    val colors = FintechTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = CodeTextStyle.copy(fontSize = 11.sp),
            color = colors.textMuted
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = value,
            style = CodeTextStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
            color = colors.textPrimary
        )
    }
}

private fun formatNum2(v: Double): String = String.format(Locale.US, "%.2f", v)
private fun fmtNullable(v: Double?): String = v?.let { String.format(Locale.US, "%.2f", it) } ?: "—"
private fun fmtNullablePct(v: Double?): String = v?.let { String.format(Locale.US, "%.2f%%", it) } ?: "—"
private fun fmtNullableSignedPct(v: Double?): String = v?.let { String.format(Locale.US, "%+.2f%%", it) } ?: "—"

@ComponentThemePreviews
@Composable
private fun DecisionBadgesAndTracePreview() {
    StockMonitorAdaptiveThemePreview(fillWidth = true) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DecisionAction.entries.forEach { DecisionActionPill(it) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DataQualityStatus.entries.forEach { DataStatusPill(it) }
            }
            AgentExecutionTraceSection(run = PreviewFixtures.sampleAgentRun)
        }
    }
}

@ComponentThemePreviews
@Composable
private fun DecisionFullAnalysisDialogPreview() {
    StockMonitorAdaptiveThemePreview {
        DecisionFullAnalysisDialog(
            decision = PreviewFixtures.sampleBuyDecision,
            agentRun = PreviewFixtures.sampleAgentRun,
            onDismiss = {}
        )
    }
}

@ComponentThemePreviews
@Composable
private fun DecisionHistoryDialogPreview() {
    StockMonitorAdaptiveThemePreview {
        DecisionHistoryDialog(
            symbol = "300750",
            stockName = "宁德时代",
            decisions = listOf(
                PreviewFixtures.sampleBuyDecision,
                PreviewFixtures.sampleHoldDecision.copy(symbol = "300750", stockName = "宁德时代", decisionDate = "2026-12-03")
            ),
            onSelectDecision = {},
            onDismiss = {}
        )
    }
}
