package com.atride.asm.feature.simulation.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atride.asm.core.model.FeeAndSlippageConfig
import com.atride.asm.core.model.OrderDetailPayload
import com.atride.asm.core.model.PaperOrderStatus
import com.atride.asm.core.model.PaperPortfolio
import com.atride.asm.core.model.PaperRiskConfig
import com.atride.asm.core.model.PortfolioMode
import com.atride.asm.core.model.PromptProfileId
import com.atride.asm.ui.theme.StockRedUp
import com.atride.asm.ui.theme.WarningAmber
import java.util.Locale

@Composable
fun CreatePortfolioDialog(
    onDismiss: () -> Unit,
    onCreate: (name: String, initialCash: Double, promptProfileId: PromptProfileId, customDirective: String) -> Unit
) {
    var selectedProfile by remember { mutableStateOf(PromptProfileId.DEFENSIVE_CONSERVATIVE) }
    var name by remember { mutableStateOf("对照实验 - ${PromptProfileId.DEFENSIVE_CONSERVATIVE.uiLabel}") }
    var cashText by remember { mutableStateOf("50000") }
    var customDirective by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新建多策略对照实验账户", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "新建的账户将与现有账户在相同行情、相同初始资金和相同 2026 A 股费用规则下完全独立记账、同场对照。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Text("选择 Prompt 策略版本", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                PromptProfileId.entries.forEach { profile ->
                    val selected = profile == selectedProfile
                    Surface(
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            selectedProfile = profile
                            name = "对照实验 - ${profile.uiLabel}"
                        }
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(profile.uiLabel, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                            Text(profile.shortDesc, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("账户名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = cashText,
                    onValueChange = { cashText = it },
                    label = { Text("初始虚拟本金（CNY，建议与对照账户保持一致，如 50000）") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = customDirective,
                    onValueChange = { customDirective = it },
                    label = { Text("可选补充实验指令（留空则使用标准模板）") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                enabled = name.isNotBlank() && (cashText.toDoubleOrNull() ?: 0.0) >= 1_000.0,
                onClick = {
                    val cash = (cashText.toDoubleOrNull() ?: 50_000.0).coerceIn(1_000.0, 10_000_000.0)
                    onCreate(name.trim(), cash, selectedProfile, customDirective.trim())
                }
            ) {
                Text("创建实验账户")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
fun PortfolioSettingsDialog(
    portfolio: PaperPortfolio,
    onDismiss: () -> Unit,
    onSave: (String, PortfolioMode, PromptProfileId, String, PaperRiskConfig, FeeAndSlippageConfig) -> Unit,
    onOpenReset: () -> Unit
) {
    var name by remember(portfolio.id) { mutableStateOf(portfolio.name) }
    var mode by remember(portfolio.id) { mutableStateOf(portfolio.mode) }
    var promptProfileId by remember(portfolio.id) { mutableStateOf(portfolio.promptProfileId) }
    var customDirective by remember(portfolio.id) { mutableStateOf(portfolio.customStrategyDirective) }

    var maxSinglePct by remember(portfolio.id) {
        mutableStateOf(String.format(Locale.US, "%.0f", portfolio.riskConfig.maxSingleStockRatio * 100))
    }
    var maxTotalPct by remember(portfolio.id) {
        mutableStateOf(String.format(Locale.US, "%.0f", portfolio.riskConfig.maxTotalPositionRatio * 100))
    }
    var minCashPct by remember(portfolio.id) {
        mutableStateOf(String.format(Locale.US, "%.0f", portfolio.riskConfig.minCashReserveRatio * 100))
    }
    var maxHoldings by remember(portfolio.id) {
        mutableStateOf(portfolio.riskConfig.maxHoldingCount.toString())
    }
    var slippageBps by remember(portfolio.id) {
        mutableStateOf(String.format(Locale.US, "%.1f", portfolio.feeConfig.slippageRate * 10000.0))
    }
    var commissionWan by remember(portfolio.id) {
        mutableStateOf(String.format(Locale.US, "%.2f", portfolio.feeConfig.commissionRate * 10000.0))
    }
    var minComm by remember(portfolio.id) {
        mutableStateOf(String.format(Locale.US, "%.2f", portfolio.feeConfig.minCommissionCny))
    }
    var stampPct by remember(portfolio.id) {
        mutableStateOf(String.format(Locale.US, "%.3f", portfolio.feeConfig.stampDutyRate * 100.0))
    }
    var participationPct by remember(portfolio.id) {
        mutableStateOf(String.format(Locale.US, "%.1f", portfolio.feeConfig.maxVolumeParticipationRate * 100.0))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text("模拟账户风控与费率设置", fontWeight = FontWeight.Bold)
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "所有修改仅对后续新模拟委托生效，绝不回写历史成交。V1 固定为 1x 现金账户（禁止杠杆）。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("账户名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("运行模式", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PortfolioMode.entries.forEach { m ->
                        FilterChip(
                            selected = mode == m,
                            onClick = { mode = m },
                            label = { Text(m.uiLabel) }
                        )
                    }
                }

                HorizontalDivider()
                Text("AI Prompt 策略版本", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                PromptProfileId.entries.forEach { p ->
                    val sel = p == promptProfileId
                    Surface(
                        color = if (sel) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { promptProfileId = p }
                    ) {
                        Column(modifier = Modifier.padding(8.dp)) {
                            Text(p.uiLabel, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                            Text(p.shortDesc, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                OutlinedTextField(
                    value = customDirective,
                    onValueChange = { customDirective = it },
                    label = { Text("自定义补充指令（可选）") },
                    minLines = 2,
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )

                HorizontalDivider()
                Text("风控仓位参数", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField("单股上限(%)", maxSinglePct, { maxSinglePct = it }, Modifier.weight(1f))
                    NumberField("总仓上限(%)", maxTotalPct, { maxTotalPct = it }, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField("最低现金预留(%)", minCashPct, { minCashPct = it }, Modifier.weight(1f))
                    NumberField("最大持仓只数", maxHoldings, { maxHoldings = it }, Modifier.weight(1f))
                }

                HorizontalDivider()
                Text("撮合滑点与费用假设", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField("滑点(bps, 10=0.1%)", slippageBps, { slippageBps = it }, Modifier.weight(1f))
                    NumberField("佣金(万分之)", commissionWan, { commissionWan = it }, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField("最低佣金(元)", minComm, { minComm = it }, Modifier.weight(1f))
                    NumberField("卖出印花税(%)", stampPct, { stampPct = it }, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField("日成交量参与率上限(%)", participationPct, { participationPct = it }, Modifier.weight(1f))
                }

                HorizontalDivider()
                OutlinedButton(
                    onClick = onOpenReset,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = StockRedUp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("重置模拟账户（归档历史并重新初始化本金）")
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val single = ((maxSinglePct.toDoubleOrNull() ?: 100.0) / 100.0).coerceIn(0.05, 1.0)
                    val total = ((maxTotalPct.toDoubleOrNull() ?: 100.0) / 100.0).coerceIn(0.10, 1.0)
                    val reserve = ((minCashPct.toDoubleOrNull() ?: 0.0) / 100.0).coerceIn(0.0, 0.80)
                    val holdings = (maxHoldings.toIntOrNull() ?: 50).coerceIn(1, 50)
                    val slip = ((slippageBps.toDoubleOrNull() ?: 10.0) / 10000.0).coerceIn(0.0, 0.02)
                    val comm = ((commissionWan.toDoubleOrNull() ?: 2.5) / 10000.0).coerceIn(0.0, 0.01)
                    val minC = (minComm.toDoubleOrNull() ?: 5.0).coerceIn(0.0, 50.0)
                    val stamp = ((stampPct.toDoubleOrNull() ?: 0.05) / 100.0).coerceIn(0.0, 0.01)
                    val participation = ((participationPct.toDoubleOrNull() ?: 5.0) / 100.0).coerceIn(0.001, 0.50)

                    onSave(
                        name.trim().ifBlank { portfolio.name },
                        mode,
                        promptProfileId,
                        customDirective.trim(),
                        portfolio.riskConfig.copy(
                            maxSingleStockRatio = single,
                            maxTotalPositionRatio = total,
                            minCashReserveRatio = reserve,
                            maxHoldingCount = holdings,
                            maxSingleOrderRatio = single
                        ),
                        portfolio.feeConfig.copy(
                            slippageRate = slip,
                            commissionRate = comm,
                            minCommissionCny = minC,
                            stampDutyRate = stamp,
                            maxVolumeParticipationRate = participation
                        )
                    )
                }
            ) {
                Text("保存配置")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
fun ResetPortfolioDialog(
    currentPortfolio: PaperPortfolio,
    onDismiss: () -> Unit,
    onConfirmReset: (Double, String) -> Unit
) {
    var initialCashText by remember { mutableStateOf("50000") }
    var newName by remember { mutableStateOf(currentPortfolio.name) }
    var confirmed by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text("确认重置模拟账户", fontWeight = FontWeight.Bold, color = StockRedUp)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    color = WarningAmber.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "重置将会：① 自动撤销当前全部待执行模拟委托；② 将原账户（${currentPortfolio.id}）归档为 RESET 状态（历史订单与成交保留不覆盖）；③ 创建一个全新初始资金的虚拟账户。",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(10.dp)
                    )
                }
                OutlinedTextField(
                    value = initialCashText,
                    onValueChange = { initialCashText = it },
                    label = { Text("新账户初始虚拟资金（CNY，1,000 ~ 10,000,000）") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("新账户名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Checkbox(checked = confirmed, onCheckedChange = { confirmed = it })
                    Text(
                        text = "我已了解重置影响，确认创建全新模拟账户",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = confirmed && (initialCashText.toDoubleOrNull() ?: 0.0) >= 1_000.0,
                colors = ButtonDefaults.buttonColors(containerColor = StockRedUp),
                onClick = {
                    val cash = (initialCashText.toDoubleOrNull() ?: 10_000.0).coerceIn(1_000.0, 10_000_000.0)
                    onConfirmReset(cash, newName.trim())
                }
            ) {
                Text("确认重置")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
fun OrderDetailDialog(
    detail: OrderDetailPayload,
    onDismiss: () -> Unit,
    onCancelOrder: (String) -> Unit
) {
    val ord = detail.order
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "${ord.side.uiLabel} ${ord.stockName} (${ord.symbol})",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val orderTypeLabel = when (ord.orderType) {
                    "LIVE_INTRADAY" -> "盘中实时市价"
                    "LIMIT" -> "严格限价单（保守触价）"
                    else -> "下一开盘模拟"
                }
                Text(
                    text = "当前状态：${ord.status.uiLabel} · 委托方式：$orderTypeLabel(${ord.orderType})",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "委托数量：${ord.requestedQuantity} 股（已成 ${ord.filledQuantity} 股，剩余 ${ord.remainingQuantity} 股）\n" +
                        "参考价：¥${fmt2(ord.referencePrice)} · 预计价：¥${fmt2(ord.expectedPrice)}" +
                        (ord.limitPrice?.let { " · 限价：¥${fmt2(it)}" } ?: "") +
                        (ord.executedPrice?.let { " · 成交均价：¥${fmt2(it)}" } ?: "") + "\n" +
                        "决策日：${ord.decisionDate} · 生效日：${ord.effectiveTradeDate} · 有效期至：${ord.expireDate}\n" +
                        "规则版本：${ord.executionRuleVersion} · 费用版本：${ord.feeConfigVersion}\n" +
                        "关联决策：${ord.decisionId}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 18.sp
                )
                if (!ord.rejectReason.isNullOrBlank()) {
                    Surface(
                        color = WarningAmber.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "原因说明：${ord.rejectReason}",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                }

                if (detail.events.isNotEmpty()) {
                    HorizontalDivider()
                    Text("状态流转追踪", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    detail.events.forEach { ev ->
                        Column(modifier = Modifier.padding(vertical = 2.dp)) {
                            Text(
                                text = "${ev.fromStatus?.uiLabel ?: "新建"} → ${ev.toStatus.uiLabel}  (${ev.createdAt.take(19)})",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = ev.reason,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                if (detail.fills.isNotEmpty()) {
                    HorizontalDivider()
                    Text("成交凭证", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    detail.fills.forEach { fill ->
                        Text(
                            text = "${fill.tradeDate} 成交 ${fill.filledQuantity} 股 @ ¥${fmt2(fill.fillPrice)}，" +
                                "成交额 ¥${fmt2(fill.grossAmount)}，总费用 ¥${fmt2(fill.totalFees)}" +
                                "（佣金 ¥${fmt2(fill.commission)} / 印花税 ¥${fmt2(fill.stampDuty)} / 过户费 ¥${fmt2(fill.transferFee)}）\n" +
                                "行情快照：${fill.marketDataSnapshotId}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            val cancellable = ord.status == PaperOrderStatus.PENDING || ord.status == PaperOrderStatus.PARTIALLY_FILLED
            if (cancellable) {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = StockRedUp),
                    onClick = { onCancelOrder(ord.id) }
                ) {
                    Text(if (ord.status == PaperOrderStatus.PARTIALLY_FILLED) "撤销余单" else "撤销委托")
                }
            } else {
                TextButton(onClick = onDismiss) { Text("关闭") }
            }
        },
        dismissButton = {
            if (ord.status == PaperOrderStatus.PENDING || ord.status == PaperOrderStatus.PARTIALLY_FILLED) {
                TextButton(onClick = onDismiss) { Text("关闭") }
            }
        }
    )
}

@Composable
private fun NumberField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label, fontSize = 11.sp) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        singleLine = true,
        modifier = modifier
    )
}

private fun fmt2(v: Double): String = String.format(Locale.US, "%.2f", v)
