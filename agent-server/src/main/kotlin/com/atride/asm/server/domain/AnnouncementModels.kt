package com.atride.asm.server.domain

import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.Month

@Serializable
enum class AnnouncementRiskLevel(val uiLabel: String, val priority: Int) {
    FATAL("致命硬雷", 3),
    WARNING("负面关注", 2),
    POSITIVE("利好催化", 1),
    NEUTRAL("常规", 0)
}

@Serializable
data class StockAnnouncementRecord(
    val id: String,
    val symbol: String,
    val title: String,
    val publishDate: String,
    val category: String = "",
    val riskLevel: AnnouncementRiskLevel = AnnouncementRiskLevel.NEUTRAL,
    val riskTag: String = "",
    val sourceName: String = "",
    val detailUrl: String = ""
)

@Serializable
data class EarningsWindowInfo(
    val hasRecentOrUpcoming: Boolean = false,
    val label: String = "",
    val latestReportDate: String? = null,
    val summary: String = ""
)

@Serializable
data class StockAnnouncementDigest(
    val symbol: String,
    val tradeDate: String,
    val lookbackDays: Int = 30,
    val items: List<StockAnnouncementRecord> = emptyList(),
    val highestRisk14d: AnnouncementRiskLevel = AnnouncementRiskLevel.NEUTRAL,
    val highestRiskTag14d: String? = null,
    val fatalAlerts14d: List<String> = emptyList(),
    val warningAlerts14d: List<String> = emptyList(),
    val positiveHighlights14d: List<String> = emptyList(),
    val earningsWindow: EarningsWindowInfo? = null,
    val sourceUsed: String = "",
    val fetchedAt: String = ""
)

/**
 * 确定性 A 股公告风险分类器（0 Token，与 Android 端保持 100% 规则一致）：
 * - FATAL（致命硬雷）：近 14 日命中立案调查、退市风险警示与 *ST、重大违法强制退市、停牌核查、破产或造假 -> 拦截选股与新建买单；
 * - WARNING（负面关注）：减持计划、业绩预亏/预减/下修、监管问询/警示函、限售解禁、冻结违约、商誉减值/重大诉讼；
 * - POSITIVE（利好催化）：摘星脱帽、承诺不减持/终止减持、业绩预增/扭亏、股份回购、股东增持、分红派息、中标/重大合同；
 * - NEUTRAL（常规）：日常三会决议、常规财报披露等。
 */
object AnnouncementRiskClassifier {

    data class ClassificationResult(
        val level: AnnouncementRiskLevel,
        val tag: String
    )

    private val HTML_TAG_REGEX = Regex("<[^>]+>")

    fun cleanTitle(rawTitle: String): String =
        HTML_TAG_REGEX.replace(rawTitle, "")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace(Regex("\\s+"), " ")
            .trim()

    fun classify(rawTitle: String, category: String = ""): ClassificationResult {
        val title = cleanTitle(rawTitle)
        val combined = if (category.isBlank()) title else "$title $category"

        val hasInvestigationOrFraud = containsAny(
            title,
            "立案调查", "立案告知书", "证监会立案", "中国证监会立案", "被立案",
            "涉嫌违法违规", "移送司法", "实施留置", "被留置", "留置调查",
            "财务造假", "欺诈发行"
        )
        if (hasInvestigationOrFraud) {
            val tag = when {
                containsAny(title, "留置") -> "高管留置"
                containsAny(title, "造假", "欺诈") -> "涉嫌造假"
                else -> "立案调查"
            }
            return ClassificationResult(AnnouncementRiskLevel.FATAL, tag)
        }

        val isDelistingRevoked = containsAny(
            title,
            "撤销退市风险警示", "撤销其他风险警示", "申请撤销退市风险警示",
            "申请撤销其他风险警示", "撤销风险警示"
        )
        val isResumptionNotice = containsAny(title, "复牌提示", "股票复牌", "起复牌", "恢复交易")

        val hasDelistingOrSt = !isDelistingRevoked && containsAny(
            title,
            "退市风险警示", "实施退市风险", "被实施*ST", "实施*ST",
            "实施其他风险警示", "被实施其他风险警示", "重大违法强制退市",
            "终止上市", "面值退市", "可能被终止上市", "退市整理期"
        )
        if (hasDelistingOrSt) {
            val tag = if (containsAny(title, "其他风险警示") && !containsAny(title, "退市")) "ST风险" else "退市风险"
            return ClassificationResult(AnnouncementRiskLevel.FATAL, tag)
        }

        val hasBankruptcy = containsAny(title, "破产清算", "申请破产", "破产重整", "受理破产")
        if (hasBankruptcy) {
            return ClassificationResult(AnnouncementRiskLevel.FATAL, "破产重整")
        }

        val hasSuspensionCheck = !isResumptionNotice && containsAny(
            title,
            "停牌核查", "股票交易异常波动停牌", "停牌自查", "异常波动暨停牌", "停牌的公告"
        )
        if (hasSuspensionCheck) {
            return ClassificationResult(AnnouncementRiskLevel.FATAL, "停牌核查")
        }

        // 正向反转优先于一般负面词（如“撤销退市风险警示”、“终止减持”、“不减持”）
        if (isDelistingRevoked) {
            return ClassificationResult(AnnouncementRiskLevel.POSITIVE, "摘星脱帽")
        }
        val isReduceCancelled = containsAny(
            title,
            "终止减持", "提前终止减持", "不减持", "承诺不减持", "未减持", "放弃减持"
        )
        if (isReduceCancelled) {
            return ClassificationResult(AnnouncementRiskLevel.POSITIVE, "不减持")
        }

        // Tier 2: WARNING
        val hasReduce = containsAny(
            combined,
            "减持计划", "拟减持", "减持股份", "减持预披露", "集中竞价减持",
            "大宗交易减持", "股东减持", "董监高减持", "减持超过", "减持结果"
        )
        if (hasReduce) {
            return ClassificationResult(AnnouncementRiskLevel.WARNING, "股东减持")
        }

        val hasLossOrDowngrade = containsAny(
            title,
            "业绩预亏", "预亏", "首亏", "续亏", "由盈转亏", "业绩下修",
            "业绩预减", "预减", "净利润同比下降", "大幅下降", "亏损"
        ) && !containsAny(title, "扭亏", "减亏")
        if (hasLossOrDowngrade) {
            val tag = if (containsAny(title, "亏")) "业绩预亏" else "业绩预减"
            return ClassificationResult(AnnouncementRiskLevel.WARNING, tag)
        }

        val hasRegulatory = containsAny(
            combined,
            "问询函", "关注函", "监管函", "警示函", "监管工作函",
            "行政处罚", "纪律处分", "通报批评", "公开谴责", "责令改正"
        )
        if (hasRegulatory) {
            return ClassificationResult(AnnouncementRiskLevel.WARNING, "监管警示")
        }

        val hasUnlock = containsAny(combined, "限售股上市流通", "首发限售股", "限售股份解除限售", "解禁上市")
        if (hasUnlock) {
            return ClassificationResult(AnnouncementRiskLevel.WARNING, "限售解禁")
        }

        val hasFreezeOrDefault = containsAny(
            title,
            "股权冻结", "股份冻结", "司法冻结", "司法拍卖", "强制平仓",
            "债务违约", "逾期债务", "未能清偿", "票据逾期"
        )
        if (hasFreezeOrDefault) {
            return ClassificationResult(AnnouncementRiskLevel.WARNING, "冻结违约")
        }

        val hasImpairmentOrLawsuit = containsAny(
            title,
            "重大诉讼", "重大仲裁", "计提资产减值", "计提商誉减值", "商誉减值", "资产减值准备"
        )
        if (hasImpairmentOrLawsuit) {
            return ClassificationResult(AnnouncementRiskLevel.WARNING, "减值诉讼")
        }

        // Tier 3: POSITIVE
        if (containsAny(title, "业绩预增", "扭亏为盈", "扭亏", "业绩大幅上升", "预盈", "净利润同比增长")) {
            return ClassificationResult(AnnouncementRiskLevel.POSITIVE, "业绩预增")
        }
        if (containsAny(combined, "回购股份", "股份回购", "回购方案", "以集中竞价交易方式回购", "注销回购股份")) {
            return ClassificationResult(AnnouncementRiskLevel.POSITIVE, "股份回购")
        }
        if (containsAny(combined, "增持计划", "拟增持", "股东增持", "增持股份", "董监高增持")) {
            return ClassificationResult(AnnouncementRiskLevel.POSITIVE, "股东增持")
        }
        if (containsAny(combined, "利润分配", "权益分派", "现金分红", "中期分红", "特别分红", "分配预案")) {
            return ClassificationResult(AnnouncementRiskLevel.POSITIVE, "分红派息")
        }
        if (containsAny(title, "中标", "签订重大合同", "重大合同", "战略合作", "新药获批", "注册获批", "临床试验批准", "获得发明专利")) {
            return ClassificationResult(AnnouncementRiskLevel.POSITIVE, "重大利好")
        }

        // Tier 4: NEUTRAL（标注财报类常规公告便于识别）
        if (isEarningsRelatedTitle(title, category)) {
            return ClassificationResult(AnnouncementRiskLevel.NEUTRAL, "财报披露")
        }
        return ClassificationResult(AnnouncementRiskLevel.NEUTRAL, "")
    }

    fun isEarningsRelatedTitle(title: String, category: String = ""): Boolean {
        val combined = "$title $category"
        return containsAny(
            combined,
            "业绩预告", "业绩预增", "业绩预亏", "业绩预减", "业绩扭亏", "业绩修正", "业绩快报",
            "年度报告", "半年度报告",
            "第一季度报告", "第三季度报告", "一季度报告", "三季度报告",
            "年报", "中报", "季报"
        )
    }

    fun detectEarningsWindow(
        items: List<StockAnnouncementRecord>,
        asOfDate: LocalDate
    ): EarningsWindowInfo {
        val earningsItems = items.filter { isEarningsRelatedTitle(it.title, it.category) }
            .sortedByDescending { it.publishDate }
        val latest = earningsItems.firstOrNull()
        val statutoryWindow = statutoryPeakWindowName(asOfDate)

        return when {
            latest != null -> {
                val extra = statutoryWindow?.let { "（当前正处$it）" }.orEmpty()
                EarningsWindowInfo(
                    hasRecentOrUpcoming = true,
                    label = "近期财报/预告",
                    latestReportDate = latest.publishDate,
                    summary = "${latest.publishDate} 披露《${latest.title.take(36)}》$extra"
                )
            }
            statutoryWindow != null -> {
                EarningsWindowInfo(
                    hasRecentOrUpcoming = true,
                    label = "财报密集窗口",
                    latestReportDate = null,
                    summary = "当前处于A股$statutoryWindow，注意业绩不及预期或预告修正导致的跳空波动。"
                )
            }
            else -> {
                EarningsWindowInfo(
                    hasRecentOrUpcoming = false,
                    label = "非财报密集期",
                    latestReportDate = null,
                    summary = "近30日暂无业绩预告或定期财报披露"
                )
            }
        }
    }

    fun buildDigest(
        symbol: String,
        asOfDate: LocalDate,
        lookbackDays: Int,
        rawItems: List<StockAnnouncementRecord>,
        sourceUsed: String,
        fetchedAt: String
    ): StockAnnouncementDigest {
        val cutoff30 = asOfDate.minusDays(lookbackDays.toLong()).toString()
        val cutoff14 = asOfDate.minusDays(14L).toString()

        val sorted = rawItems
            .filter { it.publishDate >= cutoff30 && it.publishDate <= asOfDate.toString() }
            .distinctBy { "${it.publishDate}|${it.title}" }
            .sortedWith(compareByDescending<StockAnnouncementRecord> { it.publishDate }.thenByDescending { it.riskLevel.priority })

        val recent14 = sorted.filter { it.publishDate >= cutoff14 }
        val fatals = recent14.filter { it.riskLevel == AnnouncementRiskLevel.FATAL }
        val warnings = recent14.filter { it.riskLevel == AnnouncementRiskLevel.WARNING }
        val positives = recent14.filter { it.riskLevel == AnnouncementRiskLevel.POSITIVE }

        val highest = when {
            fatals.isNotEmpty() -> AnnouncementRiskLevel.FATAL
            warnings.isNotEmpty() -> AnnouncementRiskLevel.WARNING
            positives.isNotEmpty() -> AnnouncementRiskLevel.POSITIVE
            else -> AnnouncementRiskLevel.NEUTRAL
        }
        val highestTag = when (highest) {
            AnnouncementRiskLevel.FATAL -> fatals.firstOrNull()?.riskTag
            AnnouncementRiskLevel.WARNING -> warnings.firstOrNull()?.riskTag
            AnnouncementRiskLevel.POSITIVE -> positives.firstOrNull()?.riskTag
            AnnouncementRiskLevel.NEUTRAL -> null
        }?.takeIf { it.isNotBlank() }

        return StockAnnouncementDigest(
            symbol = symbol,
            tradeDate = asOfDate.toString(),
            lookbackDays = lookbackDays,
            items = sorted,
            highestRisk14d = highest,
            highestRiskTag14d = highestTag,
            fatalAlerts14d = fatals.map { "[${it.publishDate} ${it.riskTag}] ${it.title.take(48)}" }.take(5),
            warningAlerts14d = warnings.map { "[${it.publishDate} ${it.riskTag}] ${it.title.take(48)}" }.take(5),
            positiveHighlights14d = positives.map { "[${it.publishDate} ${it.riskTag}] ${it.title.take(48)}" }.take(5),
            earningsWindow = detectEarningsWindow(sorted, asOfDate),
            sourceUsed = sourceUsed,
            fetchedAt = fetchedAt
        )
    }

    private fun statutoryPeakWindowName(date: LocalDate): String? = when (date.month) {
        Month.JANUARY -> if (date.dayOfMonth >= 15) "年报业绩预告密集期（1月下旬）" else null
        Month.APRIL -> if (date.dayOfMonth >= 10) "年报与一季报密集披露期（4月中下旬）" else null
        Month.AUGUST -> if (date.dayOfMonth >= 15) "中报密集披露期（8月下旬）" else null
        Month.OCTOBER -> if (date.dayOfMonth >= 15) "三季报密集披露期（10月下旬）" else null
        else -> null
    }

    private fun containsAny(text: String, vararg keywords: String): Boolean =
        keywords.any { text.contains(it, ignoreCase = true) }
}
