package com.atride.asm.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atride.asm.core.adaptive.rememberAppWindowInfo
import com.atride.asm.core.model.StockSearchCandidate
import com.atride.asm.ui.ComponentThemePreviews
import com.atride.asm.ui.PreviewFixtures
import com.atride.asm.ui.StockMonitorAdaptiveThemePreview
import com.atride.asm.ui.i18n.tr
import com.atride.asm.ui.theme.AppIcons
import com.atride.asm.ui.theme.BadgeTextStyle
import com.atride.asm.ui.theme.BrandPrimary
import com.atride.asm.ui.theme.BrandPrimaryContainer
import com.atride.asm.ui.theme.CodeTextStyle
import com.atride.asm.ui.theme.FintechTheme
import com.atride.asm.ui.theme.StockNameStyle

/**
 * 全局股票搜索弹窗（支持 A 股 / 港股 / 美股代码、名称、拼音模糊搜索）。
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
    val colors = FintechTheme.colors
    val windowInfo = rememberAppWindowInfo()
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.bgSurface,
        modifier = Modifier.widthIn(max = 560.dp),
        title = {
            Text(
                text = tr("全市场搜索股票", "Search Global Markets"),
                style = StockNameStyle.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = keyword,
                    onValueChange = onKeywordChange,
                    placeholder = {
                        Text(
                            text = tr("代码 / 名称 / 拼音，如 600036、小米、AAPL", "Ticker / name, e.g. 600036, 00700, AAPL"),
                            style = CodeTextStyle.copy(fontSize = 12.sp),
                            color = colors.textMuted
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = AppIcons.Search,
                            contentDescription = null,
                            tint = colors.textSecondary
                        )
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                when {
                    isSearching -> FintechShimmerRowSkeleton(rowCount = 3)
                    error != null -> Text(
                        text = tr("搜索出错：$error", "Search failed: $error"),
                        style = CodeTextStyle,
                        color = colors.statusError
                    )
                    keyword.isNotBlank() && results.isEmpty() -> Text(
                        text = tr("未找到匹配的 A股/港股/美股标的", "No matching A-Share / HK / US symbols"),
                        style = CodeTextStyle,
                        color = colors.textMuted
                    )
                    keyword.isBlank() -> Text(
                        text = tr(
                            "支持全市场 A 股、港股与美股，点击行进入行情详情，点右侧直接加自选。",
                            "Search A-Share, HK, and US stocks. Tap a row for charts or tap right to watch."
                        ),
                        style = CodeTextStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
                        color = colors.textMuted
                    )
                    else -> LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = if (windowInfo.isCompactHeight) 160.dp else 280.dp)
                    ) {
                        itemsIndexed(results, key = { _, it -> it.secId }) { idx, candidate ->
                            val alreadyAdded = candidate.symbol in existingSymbols
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .fintechRowClickable { onOpenDetail(candidate) }
                                    .padding(vertical = 9.dp, horizontal = 2.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Text(
                                        text = candidate.name,
                                        style = StockNameStyle.copy(fontSize = 14.sp),
                                        color = colors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        MarketBoardTag(symbol = candidate.symbol, market = candidate.market)
                                        Text(
                                            text = "${candidate.symbol} · ${candidate.securityTypeName}",
                                            style = CodeTextStyle.copy(fontSize = 11.sp),
                                            color = colors.textSecondary,
                                            maxLines = 1
                                        )
                                    }
                                }

                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(if (alreadyAdded) colors.bgInteractive else BrandPrimaryContainer)
                                        .border(
                                            width = 0.5.dp,
                                            color = if (alreadyAdded) colors.hairline else BrandPrimary.copy(alpha = 0.4f),
                                            shape = RoundedCornerShape(5.dp)
                                        )
                                        .clickable(enabled = !alreadyAdded) {
                                            onAddWatchlist(candidate)
                                        }
                                        .padding(horizontal = 9.dp, vertical = 5.dp)
                                ) {
                                    Text(
                                        text = if (alreadyAdded) tr("已自选", "Added") else tr("+ 自选", "+ Watch"),
                                        style = BadgeTextStyle.copy(fontSize = 11.sp),
                                        color = if (alreadyAdded) colors.textMuted else BrandPrimary
                                    )
                                }
                            }
                            if (idx < results.lastIndex) {
                                FintechHairline()
                            }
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

@ComponentThemePreviews
@Composable
private fun StockSearchDialogPreview() {
    StockMonitorAdaptiveThemePreview {
        StockSearchDialog(
            keyword = "300750",
            isSearching = false,
            results = PreviewFixtures.searchCandidates,
            error = null,
            existingSymbols = setOf("300750"),
            onKeywordChange = {},
            onOpenDetail = {},
            onAddWatchlist = {},
            onDismiss = {}
        )
    }
}
