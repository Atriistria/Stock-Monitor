package com.atride.asm.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.atride.asm.ui.theme.AiAccent
import com.atride.asm.ui.theme.AiAccentContainer
import com.atride.asm.ui.theme.BrandPrimary
import com.atride.asm.ui.theme.StockGreenContainer
import com.atride.asm.ui.theme.StockGreenDown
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
    DecisionAction.REDUCE -> DecisionBadgeStyle(Color(0xFFFFF3E0), Color(0xFFE65100))
    DecisionAction.SELL -> DecisionBadgeStyle(StockGreenContainer, StockGreenDown)
    DecisionAction.WATCH -> DecisionBadgeStyle(Color(0xFFECEFF1), Color(0xFF455A64))
    DecisionAction.INSUFFICIENT_DATA -> DecisionBadgeStyle(Color(0xFFFFF8E1), Color(0xFF8D6E63))
}

fun DataQualityStatus.badgeStyle(): DecisionBadgeStyle = when (this) {
    DataQualityStatus.NORMAL -> DecisionBadgeStyle(Color(0xFFE8F5E9), Color(0xFF2E7D32))
    DataQualityStatus.DELAYED -> DecisionBadgeStyle(Color(0xFFFFF8E1), WarningAmber)
    DataQualityStatus.MISSING, DataQualityStatus.ABNORMAL -> DecisionBadgeStyle(Color(0xFFFFEBEE), Color(0xFFC62828))
}

@Composable
fun DecisionActionPill(
    action: DecisionAction,
    modifier: Modifier = Modifier
) {
    val style = action.badgeStyle()
    Surface(
        color = style.containerColor,
        shape = RoundedCornerShape(6.dp),
        modifier = modifier
    ) {
        Text(
            text = action.uiLabel,
            color = style.contentColor,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
        )
    }
}

@Composable
fun DataStatusPill(
    status: DataQualityStatus,
    modifier: Modifier = Modifier
) {
    val style = status.badgeStyle()
    Surface(
        color = style.containerColor,
        shape = RoundedCornerShape(4.dp),
        modifier = modifier
    ) {
        Text(
            text = "数据${status.uiLabel}",
            color = style.contentColor,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 10.sp,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
        )
    }
}

@Composable
fun AgentExecutionTraceSection(
    run: AgentRunSummary,
    modifier: Modifier = Modifier
) {
    val statusColor = when (run.status) {
        AgentRunStatus.COMPLETED -> Color(0xFF2E7D32)
        AgentRunStatus.PENDING, AgentRunStatus.RUNNING -> AiAccent
        AgentRunStatus.LIMIT_EXCEEDED, AgentRunStatus.INCOMPLETE -> WarningAmber
        AgentRunStatus.FAILED -> Color(0xFFC62828)
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        shape = RoundedCornerShape(8.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Agent 执行轨迹（Koog Runtime）",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = AiAccent
                )
                Surface(
                    color = statusColor.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(4.dp)
                ) {
                    Text(
                        text = run.status.uiLabel,
                        color = statusColor,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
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
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline
            )

            if (run.toolTraces.isEmpty()) {
                Text(
                    text = if (run.status.isTerminal) "本次任务未记录工具调用" else "等待 Agent 自主选择并调用只读数据工具...",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                run.toolTraces.forEach { trace ->
                    ToolTraceRow(trace)
                }
            }

            if (!run.errorMessage.isNullOrBlank()) {
                Text(
                    text = "异常说明：${run.errorMessage}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFFC62828)
                )
            }
        }
    }
}

@Composable
private fun ToolTraceRow(trace: AgentToolTraceItem) {
    val traceColor = when (trace.status) {
        "SUCCESS" -> Color(0xFF2E7D32)
        "REJECTED", "TIMEOUT" -> WarningAmber
        else -> Color(0xFFC62828)
    }
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(6.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "#${trace.sequence} ${trace.toolName}",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "${trace.status} · ${trace.durationMs}ms",
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 10.sp,
                    color = traceColor,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Text(
                text = "参数：${trace.inputSummaryJson}",
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.outline
            )
            trace.outputSummaryJson?.takeIf { it.isNotBlank() }?.let { out ->
                Text(
                    text = "结果：$out",
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * 「查看完整分析」结构化详情弹窗（严格以结构化数据、本地指标与证据列表呈现，非聊天窗口）。
 */
@Composable
fun DecisionFullAnalysisDialog(
    decision: StockDecision,
    agentRun: AgentRunSummary? = null,
    onDismiss: () -> Unit
) {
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
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "${decision.stockName}（${decision.symbol}）",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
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
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )

                // 基础核验信息
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        InfoLine("决策日期", decision.decisionDate)
                        InfoLine("分析范围", "${decision.analysisScope}（仅技术面，非综合结论）")
                        InfoLine("数据截止", decision.dataAsOf)
                        InfoLine("参考价（未复权收盘）", if (decision.referencePrice > 0.0) formatNum2(decision.referencePrice) else "—")
                        InfoLine("持有研究周期", "${decision.horizonMinDays}～${decision.horizonMaxDays} 个交易日")
                        InfoLine("判断等级", decision.confidenceLabel.uiLabel)
                        InfoLine("数据充分度", "${decision.dataSufficiency.uiLabel}（数据${decision.dataStatus.uiLabel}）")
                        InfoLine("校验状态", decision.validationStatus.uiLabel)
                        if (decision.unavailableSources.isNotEmpty()) {
                            InfoLine("未接入数据源", decision.unavailableSources.joinToString(", "))
                        }
                        if (decision.rerunReason != null) {
                            InfoLine("重跑原因", decision.rerunReason)
                        }
                    }
                }

                if (agentRun != null && (decision.analysisRunId.isBlank() || agentRun.id == decision.analysisRunId)) {
                    AgentExecutionTraceSection(run = agentRun)
                }

                // 本地确定性指标快照
                snapshot?.indicators?.let { ind ->
                    SectionHeader("本地确定性技术指标（${ind.indicatorVersion}）")
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            InfoLine("MA5 / MA10", "${fmtNullable(ind.ma5)} / ${fmtNullable(ind.ma10)}")
                            InfoLine("MA20 / MA60", "${fmtNullable(ind.ma20)} / ${fmtNullable(ind.ma60)}")
                            InfoLine("RSI14", fmtNullable(ind.rsi14))
                            InfoLine("MACD (DIF/DEA/柱)", "${fmtNullable(ind.macdDif)} / ${fmtNullable(ind.macdDea)} / ${fmtNullable(ind.macdHist)}")
                            InfoLine("ATR14 (波动率)", "${fmtNullable(ind.atr14)} (${fmtNullablePct(ind.atr14Percent)})")
                            InfoLine("近5/20/60日涨跌", "${fmtNullableSignedPct(ind.return5dPct)} / ${fmtNullableSignedPct(ind.return20dPct)} / ${fmtNullableSignedPct(ind.return60dPct)}")
                            InfoLine("20日/60日区间分位", "${fmtNullablePct(ind.positionIn20dRangePct)} / ${fmtNullablePct(ind.positionIn60dRangePct)}")
                            InfoLine("成交量/20日均量", fmtNullable(ind.volumeVsAvg20))
                            InfoLine("有效前复权K线", "${ind.barCount} 根")
                        }
                    }
                }

                snapshot?.benchmarkContext?.let { bench ->
                    SectionHeader("市场环境基准（${bench.name}）")
                    Text(
                        text = "日期 ${bench.tradeDate} · 收盘 ${formatNum2(bench.close)}（日涨跌 ${fmtNullableSignedPct(bench.changeRatePct)}，近5日 ${fmtNullableSignedPct(bench.return5dPct)}，近20日 ${fmtNullableSignedPct(bench.return20dPct)}）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (decision.supportingEvidence.isNotEmpty()) {
                    SectionHeader("支持证据")
                    decision.supportingEvidence.forEach { BulletItem("• $it") }
                }

                if (decision.contradictingEvidence.isNotEmpty()) {
                    SectionHeader("反向证据与分歧")
                    decision.contradictingEvidence.forEach { BulletItem("• $it", Color(0xFF8D6E63)) }
                }

                if (decision.entryPlan.conditions.isNotEmpty() || decision.entryPlan.limitPrice != null) {
                    SectionHeader("入场计划（${decision.entryPlan.type.uiLabel}）")
                    decision.entryPlan.limitPrice?.let {
                        BulletItem("• 条件观察参考价：${formatNum2(it)}")
                    }
                    decision.entryPlan.conditions.forEach { BulletItem("• $it") }
                }

                if (decision.invalidationConditions.isNotEmpty()) {
                    SectionHeader("判断失效条件")
                    decision.invalidationConditions.forEach { BulletItem("• $it", StockRedUp) }
                }

                if (decision.riskFactors.isNotEmpty()) {
                    SectionHeader("风险因素")
                    decision.riskFactors.forEach { BulletItem("• $it") }
                }

                if (decision.missingData.isNotEmpty()) {
                    SectionHeader("缺失数据与分析边界")
                    decision.missingData.forEach { BulletItem("• $it", MaterialTheme.colorScheme.outline) }
                    decision.limitations.forEach { BulletItem("• $it", MaterialTheme.colorScheme.outline) }
                }

                HorizontalDivider()
                Text(
                    text = "模型 ${decision.modelId} · 提示词 ${decision.promptVersion} · 规则 ${decision.tradingRuleVersion}\n生成时间 ${decision.generatedAt} · 来源 ${decision.triggerType.uiLabel}\n快照ID ${decision.inputSnapshotId}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭")
            }
        }
    )
}

/**
 * 「历史决策」版本列表弹窗（展示所有历史记录与手动重跑版本，旧记录永不覆盖）。
 */
@Composable
fun DecisionHistoryDialog(
    symbol: String,
    stockName: String,
    decisions: List<StockDecision>,
    onSelectDecision: (StockDecision) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "$stockName（$symbol）历史决策（${decisions.size}）",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            if (decisions.isEmpty()) {
                Text(
                    text = "暂无历史决策记录。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.outline
                )
            } else {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    decisions.forEach { item ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                            shape = RoundedCornerShape(8.dp),
                            onClick = { onSelectDecision(item) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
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
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        if (item.isLatestForDate) {
                                            Text(
                                                text = "当日最新",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = BrandPrimary,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                    DataStatusPill(item.dataStatus)
                                }
                                Text(
                                    text = item.summary,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                val statusNote = if (item.validationStatus != DecisionValidationStatus.VALID) {
                                    " · ${item.validationStatus.uiLabel}"
                                } else {
                                    ""
                                }
                                val rerunNote = item.rerunReason?.let { " · 重跑：$it" }.orEmpty()
                                Text(
                                    text = "${item.triggerType.uiLabel}$statusNote$rerunNote · ${item.modelId} · ${item.generatedAt}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.outline
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭")
            }
        }
    )
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        color = AiAccent
    )
}

@Composable
private fun BulletItem(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = color
    )
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

private fun formatNum2(v: Double): String = String.format(Locale.US, "%.2f", v)
private fun fmtNullable(v: Double?): String = v?.let { String.format(Locale.US, "%.2f", it) } ?: "—"
private fun fmtNullablePct(v: Double?): String = v?.let { String.format(Locale.US, "%.2f%%", it) } ?: "—"
private fun fmtNullableSignedPct(v: Double?): String = v?.let { String.format(Locale.US, "%+.2f%%", it) } ?: "—"
