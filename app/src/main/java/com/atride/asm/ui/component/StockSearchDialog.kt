package com.atride.asm.ui.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.atride.asm.core.model.StockSearchCandidate
import com.atride.asm.ui.theme.AppIcons
import com.atride.asm.ui.theme.BrandPrimary

/**
 * 全局股票搜索弹窗（支持 A 股 / 港股 / 美股代码、名称、拼音模糊搜索）。
 *
 * - 点击股票主行直接跳入股票详情页查看盘口、分时与 K 线；
 * - 点击右侧 "+ 自选" 按钮可不跳页面直接加入自选股。
 */
@Composable
fun StockSearchDialog(
    keyword: String,
    isSearching: Boolean,
    results: List<StockSearchCandidate>,
    error: String?,
    existingSymbols: Set<String>,
    onKeywordChange: (String) -> Unit,
    onOpenDetail: (StockSearchCandidate) -> Unit,
    onAddWatchlist: (StockSearchCandidate) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("全市场搜索股票") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = keyword,
                    onValueChange = onKeywordChange,
                    placeholder = { Text("代码 / 名称 / 拼音，如 600036、小米、AAPL") },
                    leadingIcon = { Icon(imageVector = AppIcons.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                when {
                    isSearching -> Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(100.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp))
                    }
                    error != null -> Text(
                        text = "搜索出错：$error",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                    keyword.isNotBlank() && results.isEmpty() -> Text(
                        text = "未找到匹配的 A股/港股/美股标的",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.outline
                    )
                    keyword.isBlank() -> Text(
                        text = "支持搜全市场 A 股、港股与美股，点击任意标的直接查看盘口与 K 线。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                    else -> LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(results, key = { it.secId }) { candidate ->
                            val alreadyAdded = candidate.symbol in existingSymbols
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenDetail(candidate) }
                                    .padding(vertical = 6.dp, horizontal = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = candidate.name,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "${candidate.symbol} · ${candidate.securityTypeName}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.outline
                                    )
                                }

                                Surface(
                                    color = if (alreadyAdded) {
                                        MaterialTheme.colorScheme.surfaceVariant
                                    } else {
                                        MaterialTheme.colorScheme.primaryContainer
                                    },
                                    shape = RoundedCornerShape(6.dp),
                                    modifier = Modifier.clickable(enabled = !alreadyAdded) {
                                        onAddWatchlist(candidate)
                                    }
                                ) {
                                    Text(
                                        text = if (alreadyAdded) "已自选" else "+ 自选",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (alreadyAdded) {
                                            MaterialTheme.colorScheme.outline
                                        } else {
                                            BrandPrimary
                                        },
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}
