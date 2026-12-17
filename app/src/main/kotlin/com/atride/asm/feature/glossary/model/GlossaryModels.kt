package com.atride.asm.feature.glossary.model

import androidx.compose.runtime.Immutable

enum class GlossaryCategory(
    val titleZh: String,
    val titleEn: String,
    val shortZh: String,
    val shortEn: String
) {
    MARKET_BASICS("盘口与基础行情", "Market & Tape", "盘口行情", "Tape"),
    ASHARE_RULES("A 股交易制度", "A-Share Rules", "A股规则", "Rules"),
    TRADING_STRATEGIES("买卖手法与方向", "Trading & Tactics", "交易手法", "Tactics"),
    TECHNICALS("K 线与技术指标", "K-Line & Indicators", "K线指标", "Charts"),
    FUNDAMENTALS("基本面与估值", "Fundamentals", "基本面", "Valuation"),
    FILINGS_EVENTS("公告排雷与事件", "Filings & Events", "公告事件", "Filings"),
    ASSETS_INSTRUMENTS("工具、资金与指数", "ETFs & Market Flow", "工具资金", "Assets"),
    PORTFOLIO_RISK("仓位风控与复盘", "Risk & Review", "风控复盘", "Risk");

    fun label(isChinese: Boolean): String = if (isChinese) titleZh else titleEn
    fun shortLabel(isChinese: Boolean): String = if (isChinese) shortZh else shortEn
}

enum class GlossaryLevel(val labelZh: String, val labelEn: String) {
    BEGINNER("入门必修", "Core"),
    INTERMEDIATE("实战进阶", "Practical"),
    ADVANCED("量化深度", "Pro");

    fun label(isChinese: Boolean): String = if (isChinese) labelZh else labelEn
}

@Immutable
data class GlossaryTerm(
    val id: String,
    val category: GlossaryCategory,
    val level: GlossaryLevel,
    val badge: String,
    val titleZh: String,
    val titleEn: String,
    val aliases: List<String> = emptyList(),
    val oneLinerZh: String,
    val oneLinerEn: String,
    val formulaOrRuleZh: String,
    val formulaOrRuleEn: String,
    val exampleAndAppUsageZh: String,
    val exampleAndAppUsageEn: String,
    val pitfallZh: String,
    val pitfallEn: String,
    val relatedIds: List<String> = emptyList()
) {
    fun title(isChinese: Boolean): String = if (isChinese) titleZh else titleEn
    fun oneLiner(isChinese: Boolean): String = if (isChinese) oneLinerZh else oneLinerEn
    fun formulaOrRule(isChinese: Boolean): String = if (isChinese) formulaOrRuleZh else formulaOrRuleEn
    fun exampleAndAppUsage(isChinese: Boolean): String = if (isChinese) exampleAndAppUsageZh else exampleAndAppUsageEn
    fun pitfall(isChinese: Boolean): String = if (isChinese) pitfallZh else pitfallEn
}
