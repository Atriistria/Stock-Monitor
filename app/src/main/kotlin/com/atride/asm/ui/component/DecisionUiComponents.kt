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
import androidx.compose.foundation.layout.widthIn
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
import com.atride.asm.core.format.MarketFormatters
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
import com.atride.asm.ui.i18n.isChineseUi
import com.atride.asm.ui.i18n.localizedLabel
import com.atride.asm.ui.i18n.tr
import com.atride.asm.ui.i18n.trRuntime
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
            text = action.localizedLabel(),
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
            text = tr("数据${status.localizedLabel()}", "Data ${status.localizedLabel()}"),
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
                text = tr("Agent 执行轨迹（Koog Runtime）", "Agent Execution Trace (Koog)"),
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
                    text = run.status.localizedLabel(),
                    color = statusColor,
                    style = BadgeTextStyle.copy(fontSize = 10.sp)
                )
            }
        }

        val isChinese = isChineseUi()
        val formattedCost = MarketFormatters.formatAiCost(run.costEstimateCny, run.costEstimateUsd, isChinese)
        Text(
            text = buildString {
                append("Run ${run.id.takeLast(12)}")
                if (run.iterationCount > 0 || run.toolCallCount > 0) {
                    if (isChinese) {
                        append(" · ${run.iterationCount} 轮推理 · ${run.toolCallCount} 次工具")
                    } else {
                        append(" · ${run.iterationCount} steps · ${run.toolCallCount} tools")
                    }
                }
                if (run.totalTokens > 0) append(" · ${run.totalTokens} tokens")
                if (formattedCost != "--") append(" · $formattedCost")
                if (run.durationMs > 0) append(" · ${String.format(Locale.US, "%.1fs", run.durationMs / 1000.0)}")
            },
            style = CodeTextStyle.copy(fontSize = 10.sp),
            color = colors.textMuted
        )

        if (run.toolTraces.isEmpty()) {
            Text(
                text = if (run.status.isTerminal) {
                    tr("本次任务未记录工具调用", "No tool calls recorded in this run")
                } else {
                    tr("等待 Agent 自主选择并调用只读数据工具...", "Waiting for Agent to invoke read-only data tools…")
                },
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
                text = tr("异常说明：${run.errorMessage}", "Error: ${run.errorMessage}"),
                style = CodeTextStyle.copy(fontSize = 11.sp),
                color = colors.statusError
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
            text = tr("参数：${trace.inputSummaryJson}", "Input: ${trace.inputSummaryJson}"),
            style = CodeTextStyle.copy(fontSize = 10.sp),
            color = colors.textMuted
        )
        trace.outputSummaryJson?.takeIf { it.isNotBlank() }?.let { out ->
            Text(
                text = tr("结果：$out", "Result: $out"),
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
        modifier = Modifier.widthIn(max = 560.dp),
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
                    InfoLine(tr("决策日期", "Decision Date"), decision.decisionDate)
                    InfoLine(tr("分析范围", "Scope"), formatAnalysisScopeLabel(decision.analysisScope, isChineseUi()))
                    InfoLine(tr("数据截止", "Data As Of"), decision.dataAsOf)
                    InfoLine(tr("参考价(未复权)", "Ref Price (Unadj)"), if (decision.referencePrice > 0.0) formatNum2(decision.referencePrice) else "—")
                    InfoLine(tr("研究周期", "Horizon"), tr("${decision.horizonMinDays}～${decision.horizonMaxDays} 交易日", "${decision.horizonMinDays}–${decision.horizonMaxDays} trading days"))
                    InfoLine(tr("置信等级", "Confidence"), decision.confidenceLabel.localizedLabel())
                    InfoLine(tr("数据充分度", "Data Sufficiency"), "${decision.dataSufficiency.localizedLabel()} (${decision.dataStatus.localizedLabel()})")
                    InfoLine(tr("校验状态", "Validation"), decision.validationStatus.localizedLabel())
                    if (decision.unavailableSources.isNotEmpty()) {
                        InfoLine(tr("未接入数据源", "Unavailable Sources"), decision.unavailableSources.joinToString(", "))
                    }
                    if (decision.rerunReason != null) {
                        InfoLine(tr("重跑原因", "Rerun Reason"), decision.rerunReason)
                    }
                }

                if (agentRun != null && (decision.analysisRunId.isBlank() || agentRun.id == decision.analysisRunId)) {
                    AgentExecutionTraceSection(run = agentRun)
                }

                snapshot?.indicators?.let { ind ->
                    SectionHeader(tr("本地确定性技术指标（${ind.indicatorVersion}）", "Deterministic Indicators (${ind.indicatorVersion})"))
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
                        InfoLine(tr("MACD (DIF/DEA/柱)", "MACD (DIF/DEA/Hist)"), "${fmtNullable(ind.macdDif)} / ${fmtNullable(ind.macdDea)} / ${fmtNullable(ind.macdHist)}")
                        InfoLine(tr("ATR14 (波动率)", "ATR14 (Volatility)"), "${fmtNullable(ind.atr14)} (${fmtNullablePct(ind.atr14Percent)})")
                        InfoLine(tr("近5/20/60日", "5D / 20D / 60D"), "${fmtNullableSignedPct(ind.return5dPct)} / ${fmtNullableSignedPct(ind.return20dPct)} / ${fmtNullableSignedPct(ind.return60dPct)}")
                        InfoLine(tr("20/60日分位", "20D / 60D Range"), "${fmtNullablePct(ind.positionIn20dRangePct)} / ${fmtNullablePct(ind.positionIn60dRangePct)}")
                        InfoLine(tr("量比20日均量", "Vol vs 20D Avg"), fmtNullable(ind.volumeVsAvg20))
                        InfoLine(tr("有效前复权K线", "Valid Bars"), tr("${ind.barCount} 根", "${ind.barCount} bars"))
                    }
                }

                snapshot?.benchmarkContext?.let { bench ->
                    SectionHeader(tr("市场环境基准（${bench.name}）", "Market Benchmark (${bench.name})"))
                    Text(
                        text = tr(
                            "日期 ${bench.tradeDate} · 收盘 ${formatNum2(bench.close)}（日 ${fmtNullableSignedPct(bench.changeRatePct)} · 5日 ${fmtNullableSignedPct(bench.return5dPct)} · 20日 ${fmtNullableSignedPct(bench.return20dPct)}）",
                            "${bench.tradeDate} · Close ${formatNum2(bench.close)} (1D ${fmtNullableSignedPct(bench.changeRatePct)} · 5D ${fmtNullableSignedPct(bench.return5dPct)} · 20D ${fmtNullableSignedPct(bench.return20dPct)})"
                        ),
                        style = CodeTextStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
                        color = colors.textSecondary
                    )
                }

                if (decision.supportingEvidence.isNotEmpty()) {
                    SectionHeader(tr("支持证据", "Supporting Evidence"))
                    decision.supportingEvidence.forEach { EvidenceBulletRow(it, colors.textPrimary) }
                }

                if (decision.contradictingEvidence.isNotEmpty()) {
                    SectionHeader(tr("反向证据与分歧", "Contradicting Evidence"))
                    decision.contradictingEvidence.forEach { EvidenceBulletRow(it, WarningAmber) }
                }

                if (decision.entryPlan.conditions.isNotEmpty() || decision.entryPlan.limitPrice != null) {
                    SectionHeader(tr("入场计划（${decision.entryPlan.type.localizedLabel()}）", "Entry Plan (${decision.entryPlan.type.localizedLabel()})"))
                    decision.entryPlan.limitPrice?.let {
                        BulletItem(tr("• 条件观察参考价：${formatNum2(it)}", "• Conditional ref price: ${formatNum2(it)}"), colors.textPrimary)
                    }
                    decision.entryPlan.conditions.forEach { BulletItem("• $it", colors.textSecondary) }
                }

                if (decision.invalidationConditions.isNotEmpty()) {
                    SectionHeader(tr("判断失效条件", "Invalidation Conditions"))
                    decision.invalidationConditions.forEach { BulletItem("• $it", colors.statusError) }
                }

                if (decision.riskFactors.isNotEmpty()) {
                    SectionHeader(tr("风险因素", "Risk Factors"))
                    decision.riskFactors.forEach { BulletItem("• $it", colors.textSecondary) }
                }

                if (decision.missingData.isNotEmpty()) {
                    SectionHeader(tr("缺失数据与分析边界", "Missing Data & Limitations"))
                    decision.missingData.forEach { BulletItem("• $it", colors.textMuted) }
                    decision.limitations.forEach { BulletItem("• $it", colors.textMuted) }
                }

                FintechHairline()
                Text(
                    text = tr(
                        "模型 ${decision.modelId} · 提示词 ${decision.promptVersion} · 规则 ${decision.tradingRuleVersion}\n生成 ${decision.generatedAt} · 来源 ${decision.triggerType.localizedLabel()}\n快照 ${decision.inputSnapshotId}",
                        "Model ${decision.modelId} · Prompt ${decision.promptVersion} · Rules ${decision.tradingRuleVersion}\nGenerated ${decision.generatedAt} · Trigger ${decision.triggerType.localizedLabel()}\nSnapshot ${decision.inputSnapshotId}"
                    ),
                    style = CodeTextStyle.copy(fontSize = 10.sp, lineHeight = 15.sp),
                    color = colors.textMuted
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(tr("关闭", "Close"), color = colors.textPrimary)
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
        modifier = Modifier.widthIn(max = 560.dp),
        title = {
            Text(
                text = tr("$stockName（$symbol）历史决策（${decisions.size}）", "$stockName ($symbol) History (${decisions.size})"),
                style = StockNameStyle.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary
            )
        },
        text = {
            if (decisions.isEmpty()) {
                Text(
                    text = tr("暂无历史决策记录。", "No historical decisions yet."),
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
                                            text = tr("最新", "Latest"),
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
                                " · ${item.validationStatus.localizedLabel()}"
                            } else {
                                ""
                            }
                            val rerunNote = item.rerunReason?.let { tr(" · 重跑：$it", " · Rerun: $it") }.orEmpty()
                            Text(
                                text = "${item.triggerType.localizedLabel()}$statusNote$rerunNote · ${item.modelId}",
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
                Text(tr("关闭", "Close"), color = colors.textPrimary)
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

internal data class FormattedEvidenceItem(
    val sourceTag: String?,
    val body: String
)

private val TOOL_DISPLAY_LABELS = linkedMapOf(
    "get_market_snapshot" to "行情",
    "get_daily_bars" to "日K",
    "get_technical_indicators" to "技术",
    "get_benchmark_context" to "大盘",
    "get_decision_history" to "历史",
    "get_strategy_config" to "策略",
    "get_paper_position" to "持仓",
    "get_portfolio_summary" to "账户",
    "get_performance_feedback" to "复盘",
    "get_announcements" to "公告"
)

private val TOOL_DISPLAY_LABELS_EN = linkedMapOf(
    "get_market_snapshot" to "Quote",
    "get_daily_bars" to "Daily",
    "get_technical_indicators" to "Tech",
    "get_benchmark_context" to "Index",
    "get_decision_history" to "History",
    "get_strategy_config" to "Strategy",
    "get_paper_position" to "Pos",
    "get_portfolio_summary" to "Account",
    "get_performance_feedback" to "Review",
    "get_announcements" to "Filing"
)

private val LEADING_TOOL_PREFIX_REGEX = Regex(
    """^[\[【(]?(get_[a-z_]+)[\]】)]?\s*[:：\-—]\s*""",
    RegexOption.IGNORE_CASE
)
private val INLINE_TOOL_REGEX = Regex("""\b(get_[a-z_]+)\b""", RegexOption.IGNORE_CASE)
private val TIGHT_OPERATOR_REGEX = Regex("""(?<=[0-9A-Za-z)])([<>])(?=[0-9A-Za-z(])""")
private val MULTI_SPACE_REGEX = Regex(""" {2,}""")

private val FIELD_REPLACEMENTS: List<Pair<Regex, String>> = listOf(
    Regex("""\bisSuspended\s*=\s*false\b""", RegexOption.IGNORE_CASE) to "未停牌",
    Regex("""\bisSuspended\s*=\s*true\b""", RegexOption.IGNORE_CASE) to "停牌",
    Regex("""\bisLimitUp\s*=\s*true\b""", RegexOption.IGNORE_CASE) to "涨停",
    Regex("""\bisLimitDown\s*=\s*true\b""", RegexOption.IGNORE_CASE) to "跌停",
    Regex("""\bisSt\s*=\s*false\b""", RegexOption.IGNORE_CASE) to "非ST",
    Regex("""\bisSt\s*=\s*true\b""", RegexOption.IGNORE_CASE) to "ST风险",
    Regex("""\breturn5dPct\s*=\s*|\breturn5d\s*=\s*""", RegexOption.IGNORE_CASE) to "5日涨跌 ",
    Regex("""\breturn20dPct\s*=\s*|\breturn20d\s*=\s*""", RegexOption.IGNORE_CASE) to "20日涨跌 ",
    Regex("""\breturn60dPct\s*=\s*|\breturn60d\s*=\s*""", RegexOption.IGNORE_CASE) to "60日涨跌 ",
    Regex("""\bpositionIn20dRangePct\s*=\s*""", RegexOption.IGNORE_CASE) to "20日区间分位 ",
    Regex("""\bpositionIn60dRangePct\s*=\s*""", RegexOption.IGNORE_CASE) to "60日区间分位 ",
    Regex("""\bvolumeVsAvg20\s*=\s*""", RegexOption.IGNORE_CASE) to "20日量比 ",
    Regex("""\batr14Percent\s*=\s*""", RegexOption.IGNORE_CASE) to "ATR波动率 ",
    Regex("""\bMACD\s+hist\b""", RegexOption.IGNORE_CASE) to "MACD柱"
)

private val FIELD_REPLACEMENTS_EN: List<Pair<Regex, String>> = listOf(
    Regex("""\bisSuspended\s*=\s*false\b""", RegexOption.IGNORE_CASE) to "Active",
    Regex("""\bisSuspended\s*=\s*true\b""", RegexOption.IGNORE_CASE) to "Halted",
    Regex("""\bisLimitUp\s*=\s*true\b""", RegexOption.IGNORE_CASE) to "Limit Up",
    Regex("""\bisLimitDown\s*=\s*true\b""", RegexOption.IGNORE_CASE) to "Limit Down",
    Regex("""\bisSt\s*=\s*false\b""", RegexOption.IGNORE_CASE) to "Non-ST",
    Regex("""\bisSt\s*=\s*true\b""", RegexOption.IGNORE_CASE) to "ST Risk",
    Regex("""\breturn5dPct\s*=\s*|\breturn5d\s*=\s*""", RegexOption.IGNORE_CASE) to "5D Chg ",
    Regex("""\breturn20dPct\s*=\s*|\breturn20d\s*=\s*""", RegexOption.IGNORE_CASE) to "20D Chg ",
    Regex("""\breturn60dPct\s*=\s*|\breturn60d\s*=\s*""", RegexOption.IGNORE_CASE) to "60D Chg ",
    Regex("""\bpositionIn20dRangePct\s*=\s*""", RegexOption.IGNORE_CASE) to "20D Pos ",
    Regex("""\bpositionIn60dRangePct\s*=\s*""", RegexOption.IGNORE_CASE) to "60D Pos ",
    Regex("""\bvolumeVsAvg20\s*=\s*""", RegexOption.IGNORE_CASE) to "20D VolRatio ",
    Regex("""\batr14Percent\s*=\s*""", RegexOption.IGNORE_CASE) to "ATR14 ",
    Regex("""\bMACD\s+hist\b""", RegexOption.IGNORE_CASE) to "MACD Hist"
)

/**
 * 展示层可读化（不修改存储与审计原值）：
 * 1. 将开头偏技术的工具名（如 get_technical_indicators:）转为简短来源标签（中英自适应）；
 * 2. 将常见英文字段名（如 return5dPct= / isSuspended=false / positionIn60dRangePct=）转为可读表达；
 * 3. 在紧密粘连的比较符（如 3994.11<MA20(4009.55)<MA60(4189.31)）前后补空格，消除整串被挤到下一行的留白。
 */
internal fun formatEvidenceForDisplay(raw: String, isChinese: Boolean = true): FormattedEvidenceItem {
    val trimmed = raw.trim()
    var tag: String? = null
    var body = trimmed
    val toolLabels = if (isChinese) TOOL_DISPLAY_LABELS else TOOL_DISPLAY_LABELS_EN
    val fieldRules = if (isChinese) FIELD_REPLACEMENTS else FIELD_REPLACEMENTS_EN

    val prefixMatch = LEADING_TOOL_PREFIX_REGEX.find(body)
    if (prefixMatch != null) {
        val toolKey = prefixMatch.groupValues[1].lowercase(Locale.US)
        val mapped = toolLabels[toolKey]
        if (mapped != null) {
            tag = mapped
            body = body.removeRange(prefixMatch.range).trimStart()
        }
    }

    body = INLINE_TOOL_REGEX.replace(body) { m ->
        toolLabels[m.groupValues[1].lowercase(Locale.US)] ?: m.value
    }

    for ((regex, replacement) in fieldRules) {
        body = regex.replace(body, replacement)
    }

    if (isChinese) {
        // 中文紧接“未停牌”等替换结果时补顿号或空格，避免粘连（如“交易状态正常未停牌” -> “交易状态正常，未停牌”）
        body = body.replace(Regex("""([\u4e00-\u9fa5])(未停牌|停牌|非ST)"""), "$1，$2")
    }
    // 紧密比较符前后补空格，便于系统在符号处优雅断行
    body = TIGHT_OPERATOR_REGEX.replace(body, " $1 ")
    body = MULTI_SPACE_REGEX.replace(body, " ").trim()

    return FormattedEvidenceItem(sourceTag = tag, body = body.ifBlank { trimmed })
}

internal fun formatAnalysisScopeLabel(
    scope: String,
    isChinese: Boolean = MarketFormatters.isChineseLocale()
): String = when (scope.uppercase(Locale.US)) {
    "TECHNICAL_ONLY" -> if (isChinese) "纯技术面" else "Technical Only"
    "TECH_AND_ANNOUNCEMENTS" -> if (isChinese) "技术面+公告" else "Technical + Filings"
    "FULL" -> if (isChinese) "综合面" else "Full Research"
    else -> scope
}

internal fun formatUnavailableSourceLabel(
    source: String,
    isChinese: Boolean = MarketFormatters.isChineseLocale()
): String = when (source.lowercase(Locale.US)) {
    "fundamentals" -> if (isChinese) "基本面" else "Fundamentals"
    "announcements" -> if (isChinese) "公告" else "Filings"
    "news" -> if (isChinese) "资讯" else "News"
    "capital_flow" -> if (isChinese) "资金流" else "Capital Flow"
    else -> source
}

@Composable
fun EvidenceBulletRow(
    rawText: String,
    textColor: Color = FintechTheme.colors.textPrimary,
    modifier: Modifier = Modifier
) {
    val colors = FintechTheme.colors
    val isChinese = isChineseUi()
    val formatted = remember(rawText, isChinese) { formatEvidenceForDisplay(rawText, isChinese) }

    if (formatted.sourceTag != null) {
        Row(
            modifier = modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(colors.bgSurface)
                    .border(0.5.dp, colors.hairline, RoundedCornerShape(3.dp))
                    .padding(horizontal = 5.dp, vertical = 1.dp)
            ) {
                Text(
                    text = formatted.sourceTag,
                    style = BadgeTextStyle.copy(fontSize = 10.sp),
                    color = colors.textSecondary,
                    maxLines = 1
                )
            }
            Text(
                text = formatted.body,
                style = NumericStyle.copy(fontSize = 12.sp, lineHeight = 18.sp),
                color = textColor,
                modifier = Modifier.weight(1f)
            )
        }
    } else {
        Text(
            text = "• ${formatted.body}",
            style = NumericStyle.copy(fontSize = 12.sp, lineHeight = 18.sp),
            color = textColor,
            modifier = modifier
        )
    }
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
