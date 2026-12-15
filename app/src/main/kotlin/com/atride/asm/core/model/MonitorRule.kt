package com.atride.asm.core.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

/**
 * 可用作监控条件的行情指标。
 *
 * 只放"能由行情数据确定计算"的指标：这是规则引擎的取值域，
 * AI 只能把自然语言映射到这些指标上，不能自造指标。
 */
@Serializable
enum class RuleIndicator(val label: String) {
    LAST_PRICE("最新价"),
    CHANGE_RATE("涨跌幅%"),
    VOLUME_RATIO("量比"),
    VOLUME_VS_AVERAGE("成交量/近N日同段均量"),
    TURNOVER_RATE("换手率%"),
    AMPLITUDE("振幅%"),
    DISTANCE_TO_PERIOD_HIGH("距区间最高价%")
}

@Serializable
enum class RuleComparison(val symbol: String) {
    GREATER(">"),
    GREATER_OR_EQUAL(">="),
    LESS("<"),
    LESS_OR_EQUAL("<=");

    fun test(actual: Double, threshold: Double): Boolean = when (this) {
        GREATER -> actual > threshold
        GREATER_OR_EQUAL -> actual >= threshold
        LESS -> actual < threshold
        LESS_OR_EQUAL -> actual <= threshold
    }
}

@Serializable
enum class RuleLogic(val label: String) {
    AND("同时满足"),
    OR("任一满足")
}

/** 条件何时被检查。端上只做"收到新行情"这一种，其余留给服务端调度。 */
@Serializable
enum class RuleCheckTrigger(val label: String) {
    QUOTE_TICK("收到新行情数据后检查"),
    SCHEDULED("按固定周期检查")
}

@Immutable
@Serializable
data class RuleCondition(
    val indicator: RuleIndicator,
    val comparison: RuleComparison,
    val threshold: Double
) {
    val summary: String
        get() = "${indicator.label} ${comparison.symbol} ${formatThreshold(threshold)}"

    private fun formatThreshold(value: Double): String =
        if (value == value.toLong().toDouble()) value.toLong().toString() else value.toString()
}

/**
 * 结构化监控规则。由规则引擎逐条判定，不依赖大模型临时理解自然语言。
 */
@Immutable
@Serializable
data class MonitorRule(
    val symbol: String,
    val logic: RuleLogic = RuleLogic.AND,
    val conditions: List<RuleCondition> = emptyList(),
    val checkTrigger: RuleCheckTrigger = RuleCheckTrigger.QUOTE_TICK,
    /** 触发后的冷却期，避免同一条件持续满足时反复提醒 */
    val cooldownMinutes: Int = 30
) {
    val isEmpty: Boolean get() = conditions.isEmpty()

    val summary: String
        get() = if (conditions.isEmpty()) {
            "未解析出可执行条件"
        } else {
            conditions.joinToString(" ${logic.label} ") { it.summary }
        }
}
