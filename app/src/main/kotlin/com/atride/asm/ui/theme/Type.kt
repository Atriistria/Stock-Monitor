package com.atride.asm.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// =========================================================================
// DESIGN.md — Mandatory Numeric & Fintech Typography System
// =========================================================================

private val NoFontPaddingPlatformStyle = PlatformTextStyle(includeFontPadding = false)

/**
 * 全局强制等宽数字基准样式：所有价格、涨跌幅、成交量、6位股票代码必须继承或合并此样式。
 */
val NumericStyle = TextStyle(
    fontFamily = FontFamily.Default,
    fontFeatureSettings = "tnum",
    platformStyle = NoFontPaddingPlatformStyle
)

/** 个股详情主价 (Hero Price): 34.sp, Bold, -0.5.sp, tnum */
val HeroPriceStyle = NumericStyle.copy(
    fontWeight = FontWeight.Bold,
    fontSize = 34.sp,
    lineHeight = 38.sp,
    letterSpacing = (-0.5).sp
)

/** 页面主标题: 20.sp, SemiBold */
val ScreenTitleStyle = TextStyle(
    fontFamily = FontFamily.Default,
    fontWeight = FontWeight.SemiBold,
    fontSize = 20.sp,
    lineHeight = 26.sp,
    letterSpacing = (-0.2).sp,
    platformStyle = NoFontPaddingPlatformStyle
)

/** 列表股票名称: 15.sp, Medium */
val StockNameStyle = TextStyle(
    fontFamily = FontFamily.Default,
    fontWeight = FontWeight.Medium,
    fontSize = 15.sp,
    lineHeight = 20.sp,
    letterSpacing = 0.sp,
    platformStyle = NoFontPaddingPlatformStyle
)

/** 列表现价: 16.sp, SemiBold, tnum */
val RowPriceStyle = NumericStyle.copy(
    fontWeight = FontWeight.SemiBold,
    fontSize = 16.sp,
    lineHeight = 20.sp
)

/** 6位股票代码 / 指标数值辅助文案: 12.sp, Normal, tnum */
val CodeTextStyle = NumericStyle.copy(
    fontWeight = FontWeight.Normal,
    fontSize = 12.sp,
    lineHeight = 16.sp
)

/** 涨跌幅定宽胶囊内文字: 13.sp, SemiBold, tnum, 消除上下留白居中 */
val PillPercentStyle = NumericStyle.copy(
    fontWeight = FontWeight.SemiBold,
    fontSize = 13.sp,
    lineHeight = 16.sp
)

/** 板块极小徽章 (沪/深/创/科/ST): 9.sp, SemiBold, 垂直死居中 */
val BadgeTextStyle = TextStyle(
    fontFamily = FontFamily.Default,
    fontWeight = FontWeight.SemiBold,
    fontSize = 9.sp,
    lineHeight = 11.sp,
    letterSpacing = 0.sp,
    platformStyle = NoFontPaddingPlatformStyle
)

/** 底部导航栏极简标签: 10.sp */
val BottomNavLabelStyle = TextStyle(
    fontFamily = FontFamily.Default,
    fontWeight = FontWeight.Medium,
    fontSize = 10.sp,
    lineHeight = 12.sp,
    platformStyle = NoFontPaddingPlatformStyle
)

// Backward-compatible numeric style aliases upgraded to true tnum + includeFontPadding=false
val PriceDisplayStyle = NumericStyle.copy(
    fontWeight = FontWeight.SemiBold,
    fontSize = 17.sp,
    lineHeight = 21.sp
)

val SmallPriceStyle = NumericStyle.copy(
    fontWeight = FontWeight.SemiBold,
    fontSize = 13.sp,
    lineHeight = 16.sp
)

val Typography = Typography(
    titleLarge = ScreenTitleStyle,
    titleMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.sp,
        platformStyle = NoFontPaddingPlatformStyle
    ),
    titleSmall = StockNameStyle,
    bodyLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        platformStyle = NoFontPaddingPlatformStyle
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        platformStyle = NoFontPaddingPlatformStyle
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        platformStyle = NoFontPaddingPlatformStyle
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        platformStyle = NoFontPaddingPlatformStyle
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        platformStyle = NoFontPaddingPlatformStyle
    )
)
