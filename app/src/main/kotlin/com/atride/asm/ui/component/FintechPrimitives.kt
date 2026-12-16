package com.atride.asm.ui.component

import androidx.compose.animation.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atride.asm.R
import com.atride.asm.core.model.MarketType
import com.atride.asm.ui.ComponentThemePreviews
import com.atride.asm.ui.StockMonitorAdaptiveThemePreview
import com.atride.asm.ui.theme.BadgeTextStyle
import com.atride.asm.ui.theme.CodeTextStyle
import com.atride.asm.ui.theme.FintechTheme
import com.atride.asm.ui.theme.MarketTagChiNext
import com.atride.asm.ui.theme.MarketTagChiNextBg
import com.atride.asm.ui.theme.MarketTagSh
import com.atride.asm.ui.theme.MarketTagShBg
import com.atride.asm.ui.theme.MarketTagStar
import com.atride.asm.ui.theme.MarketTagStarBg
import com.atride.asm.ui.theme.MarketTagSz
import com.atride.asm.ui.theme.MarketTagSzBg
import com.atride.asm.ui.theme.NumericStyle
import com.atride.asm.ui.theme.PillPercentStyle
import com.atride.asm.ui.theme.RowPriceStyle
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs

/**
 * 零子组合开销的低透明度按压反馈（替代笨重的 Material 水波纹与高开销 Modifier.composed）。
 * 暗色 4% 白色 / 亮色 3% 黑色，直接由 DrawModifierNode 绘制，不触发任何重组。
 */
data class FintechPressIndication(
    private val highlightColor: Color
) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode {
        return FintechPressNode(interactionSource, highlightColor)
    }

    private class FintechPressNode(
        private val interactionSource: InteractionSource,
        private val highlightColor: Color
    ) : Modifier.Node(), DrawModifierNode {
        private var isPressed = false

        override fun onAttach() {
            coroutineScope.launch {
                interactionSource.interactions.collectLatest { interaction ->
                    val next = when (interaction) {
                        is PressInteraction.Press -> true
                        is PressInteraction.Release, is PressInteraction.Cancel -> false
                        else -> isPressed
                    }
                    if (next != isPressed) {
                        isPressed = next
                        invalidateDraw()
                    }
                }
            }
        }

        override fun ContentDrawScope.draw() {
            drawContent()
            if (isPressed) {
                drawRect(color = highlightColor)
            }
        }
    }
}

/**
 * 0.5.dp 极细金融分割线（DESIGN.md 铁律）。
 */
@Composable
fun FintechHairline(
    modifier: Modifier = Modifier,
    color: Color = FintechTheme.colors.hairline
) {
    HorizontalDivider(
        modifier = modifier,
        thickness = 0.5.dp,
        color = color
    )
}

/**
 * 高性能列表行点击修饰符（复用全局 LocalIndication = FintechPressIndication，零 composed 子组合开销）。
 */
fun Modifier.fintechRowClickable(
    enabled: Boolean = true,
    onClick: () -> Unit
): Modifier = this.clickable(enabled = enabled, onClick = onClick)

/**
 * 28.dp 精密表头栏（名称代码 / 可选走势 / 最新价 / 涨跌幅），锁定金融终端列对齐秩序。
 */
@Composable
fun FintechTableColumnHeader(
    leftLabel: String = stringResource(R.string.table_col_name_code),
    middleLabel: String? = null,
    priceLabel: String = stringResource(R.string.table_col_price),
    changeLabel: String = stringResource(R.string.table_col_change),
    modifier: Modifier = Modifier,
    onLeftClick: (() -> Unit)? = null,
    onPriceClick: (() -> Unit)? = null,
    onChangeClick: (() -> Unit)? = null,
    leftActive: Boolean = false,
    priceActive: Boolean = false,
    changeActive: Boolean = false
) {
    val colors = FintechTheme.colors
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = leftLabel,
                style = CodeTextStyle.copy(
                    fontSize = 11.sp,
                    fontWeight = if (leftActive) FontWeight.SemiBold else FontWeight.Normal
                ),
                color = if (leftActive) colors.textPrimary else colors.textMuted,
                modifier = Modifier
                    .weight(1.25f)
                    .then(if (onLeftClick != null) Modifier.clickable(onClick = onLeftClick) else Modifier)
            )
            if (middleLabel != null) {
                Text(
                    text = middleLabel,
                    style = CodeTextStyle.copy(fontSize = 11.sp),
                    color = colors.textMuted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.width(64.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
            }
            Text(
                text = priceLabel,
                style = CodeTextStyle.copy(
                    fontSize = 11.sp,
                    fontWeight = if (priceActive) FontWeight.SemiBold else FontWeight.Normal
                ),
                color = if (priceActive) colors.textPrimary else colors.textMuted,
                textAlign = TextAlign.End,
                modifier = Modifier
                    .width(68.dp)
                    .then(if (onPriceClick != null) Modifier.clickable(onClick = onPriceClick) else Modifier)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = changeLabel,
                style = CodeTextStyle.copy(
                    fontSize = 11.sp,
                    fontWeight = if (changeActive) FontWeight.SemiBold else FontWeight.Normal
                ),
                color = if (changeActive) colors.textPrimary else colors.textMuted,
                textAlign = TextAlign.End,
                modifier = Modifier
                    .width(74.dp)
                    .then(if (onChangeClick != null) Modifier.clickable(onClick = onChangeClick) else Modifier)
            )
        }
        FintechHairline()
    }
}

/**
 * 极简板块小标（沪 / 深 / 创 / 科 / 港 / 美）：9.sp SemiBold, RoundedCornerShape(3.dp), 严格垂直居中。
 */
@Composable
fun MarketBoardTag(
    symbol: String,
    market: MarketType = MarketType.A_SHARE,
    modifier: Modifier = Modifier
) {
    val clean = symbol.trim()
    val (label, fg, bg) = when (market) {
        MarketType.HK_SHARE -> Triple(stringResource(R.string.market_tag_hk), MarketTagStar, MarketTagStarBg)
        MarketType.US_SHARE -> Triple(stringResource(R.string.market_tag_us), MarketTagSh, MarketTagShBg)
        MarketType.A_SHARE -> when {
            clean.startsWith("688") || clean.startsWith("689") -> Triple(stringResource(R.string.market_tag_star), MarketTagStar, MarketTagStarBg)
            clean.startsWith("300") || clean.startsWith("301") -> Triple(stringResource(R.string.market_tag_chinext), MarketTagChiNext, MarketTagChiNextBg)
            clean.startsWith("6") -> Triple(stringResource(R.string.market_tag_sh), MarketTagSh, MarketTagShBg)
            clean.startsWith("8") || clean.startsWith("4") || clean.startsWith("9") -> Triple(stringResource(R.string.market_tag_bj), MarketTagStar, MarketTagStarBg)
            else -> Triple(stringResource(R.string.market_tag_sz), MarketTagSz, MarketTagSzBg)
        }
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(3.dp))
            .background(bg)
            .padding(horizontal = 4.dp, vertical = 1.5.dp)
    ) {
        Text(
            text = label,
            style = BadgeTextStyle,
            color = fg,
            maxLines = 1
        )
    }
}

/**
 * 精准对齐的定宽涨跌幅胶囊（默认 74.dp × 30.dp, RoundedCornerShape(6.dp), 13.sp SemiBold tnum）。
 */
@Composable
fun PercentChangePill(
    changeRatePct: Double,
    isRedUp: Boolean = FintechTheme.colors.isRedUp,
    modifier: Modifier = Modifier,
    width: Dp = 74.dp,
    height: Dp = 30.dp
) {
    val colors = FintechTheme.colors
    val isFlat = abs(changeRatePct) < 0.005
    val isUp = changeRatePct > 0.0
    val (fg, bg) = when {
        isFlat -> colors.stockFlat to colors.stockFlatPillBg
        isRedUp -> if (isUp) colors.stockUp to colors.stockUpPillBg else colors.stockDown to colors.stockDownPillBg
        else -> if (isUp) colors.stockDown to colors.stockDownPillBg else colors.stockUp to colors.stockUpPillBg
    }
    val text = when {
        isFlat -> "0.00%"
        isUp -> String.format(Locale.US, "+%.2f%%", changeRatePct)
        else -> String.format(Locale.US, "%.2f%%", changeRatePct)
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .width(width)
            .height(height)
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .padding(horizontal = 4.dp)
    ) {
        Text(
            text = text,
            style = PillPercentStyle,
            color = fg,
            textAlign = TextAlign.Center,
            maxLines = 1
        )
    }
}

/**
 * 350ms 惰性微闪烁数字价格组件：
 * 首帧挂载零动画开销，仅当真实价格跳动时才实例化并执行 350ms 文字色回退过渡，绝不闪整行。
 */
@Composable
fun TickFlashPriceText(
    price: Double,
    formattedText: String,
    baseColor: Color = FintechTheme.colors.textPrimary,
    isRedUp: Boolean = FintechTheme.colors.isRedUp,
    style: TextStyle = RowPriceStyle,
    textAlign: TextAlign? = null,
    modifier: Modifier = Modifier
) {
    val colors = FintechTheme.colors
    var lastPrice by remember { mutableDoubleStateOf(price) }
    var activeColor by remember(baseColor) { mutableStateOf(baseColor) }

    LaunchedEffect(price) {
        if (lastPrice > 0.0 && price > 0.0 && abs(price - lastPrice) > 1e-6) {
            val rose = price > lastPrice
            val peak = if (isRedUp) {
                if (rose) colors.stockUp else colors.stockDown
            } else {
                if (rose) colors.stockDown else colors.stockUp
            }
            lastPrice = price
            val anim = Animatable(peak)
            activeColor = peak
            anim.animateTo(
                targetValue = baseColor,
                animationSpec = tween(durationMillis = 350)
            ) {
                activeColor = value
            }
        } else {
            lastPrice = price
        }
    }

    Text(
        text = formattedText,
        style = style,
        color = activeColor,
        textAlign = textAlign,
        maxLines = 1,
        modifier = modifier
    )
}

/**
 * 扁平极简分段切换条（36.dp 高度，激活项用 TextPrimary SemiBold + 16.dp × 2.dp 圆角下划线，绝不用笨重 FilterChip）。
 */
@Composable
fun <T> FintechSegmentedTabs(
    items: List<T>,
    selected: T,
    labelOf: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 36.dp,
    showBottomHairline: Boolean = true,
    tagOf: ((T) -> String)? = null
) {
    val colors = FintechTheme.colors
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(height)
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(22.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items.forEach { item ->
                val isSelected = item == selected
                val interactionSource = remember { MutableInteractionSource() }
                val tagModifier = tagOf?.invoke(item)?.let { Modifier.testTag(it) } ?: Modifier
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxHeight()
                        .then(tagModifier)
                        .clickable(
                            interactionSource = interactionSource,
                            indication = null
                        ) { onSelect(item) }
                ) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = labelOf(item),
                        style = NumericStyle.copy(
                            fontSize = 14.sp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                        ),
                        color = if (isSelected) colors.textPrimary else colors.textSecondary,
                        maxLines = 1
                    )
                    Box(
                        modifier = Modifier
                            .width(16.dp)
                            .height(2.dp)
                            .clip(RoundedCornerShape(1.dp))
                            .background(if (isSelected) colors.textPrimary else Color.Transparent)
                    )
                }
            }
        }
        if (showBottomHairline) {
            FintechHairline()
        }
    }
}

/**
 * 精确匹配 64.dp 行几何尺寸的水平流光骨架屏（DESIGN.md 规范：绝不用居中转圈 CircularProgressIndicator）。
 */
@Composable
fun FintechShimmerRowSkeleton(
    rowCount: Int = 6,
    modifier: Modifier = Modifier
) {
    val colors = FintechTheme.colors
    val transition = rememberInfiniteTransition(label = "fintech_shimmer")
    val shift by transition.animateFloat(
        initialValue = -220f,
        targetValue = 780f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1150, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmer_shift"
    )
    val base = colors.bgInteractive
    val highlight = if (colors.isDark) Color(0xFF2B303B) else Color(0xFFF6F7F9)
    val brush = Brush.linearGradient(
        colors = listOf(base, highlight, base),
        start = Offset(shift, 0f),
        end = Offset(shift + 220f, 0f)
    )

    Column(modifier = modifier.fillMaxWidth()) {
        repeat(rowCount) { idx ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        modifier = Modifier
                            .width(88.dp)
                            .height(14.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(brush)
                    )
                    Box(
                        modifier = Modifier
                            .width(64.dp)
                            .height(10.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(brush)
                    )
                }
                Box(
                    modifier = Modifier
                        .width(64.dp)
                        .height(24.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(brush)
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .width(52.dp)
                            .height(15.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(brush)
                    )
                    Box(
                        modifier = Modifier
                            .width(74.dp)
                            .height(30.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(brush)
                    )
                }
            }
            if (idx < rowCount - 1) {
                FintechHairline(modifier = Modifier.padding(horizontal = 16.dp))
            }
        }
    }
}

@ComponentThemePreviews
@Composable
private fun FintechPrimitivesShowcasePreview() {
    StockMonitorAdaptiveThemePreview(fillWidth = true) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            FintechSegmentedTabs(
                items = listOf("全部", "A股", "港美股", "重点监控"),
                selected = "A股",
                labelOf = { it },
                onSelect = {}
            )
            FintechTableColumnHeader(middleLabel = "分时")
            Row(
                modifier = Modifier.padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MarketBoardTag("600519", MarketType.A_SHARE)
                MarketBoardTag("002594", MarketType.A_SHARE)
                MarketBoardTag("300750", MarketType.A_SHARE)
                MarketBoardTag("688981", MarketType.A_SHARE)
                MarketBoardTag("00700", MarketType.HK_SHARE)
                MarketBoardTag("NVDA", MarketType.US_SHARE)
            }
            Row(
                modifier = Modifier.padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TickFlashPriceText(price = 216.80, formattedText = "216.80")
                PercentChangePill(changeRatePct = 4.03)
                PercentChangePill(changeRatePct = -2.13)
                PercentChangePill(changeRatePct = 0.0)
            }
            FintechHairline()
            FintechShimmerRowSkeleton(rowCount = 2)
        }
    }
}
