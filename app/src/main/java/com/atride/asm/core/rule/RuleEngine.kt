package com.atride.asm.core.rule

import com.atride.asm.core.model.MonitorRule
import com.atride.asm.core.model.RuleCondition
import com.atride.asm.core.model.RuleIndicator
import com.atride.asm.core.model.RuleLogic

/**
 * 一次行情快照中，规则引擎需要的全部输入。
 *
 * 这些字段必须来自真实行情，缺失时用 NaN 表示"未知"，而不是用 0 占位——
 * 0 会让阈值比较产生假阳性。
 */
data class QuoteSnapshot(
    val symbol: String,
    val lastPrice: Double,
    val changeRate: Double,
    val volumeRatio: Double,
    val volumeVsAverage: Double,
    val turnoverRate: Double,
    val amplitude: Double,
    val periodHigh: Double
) {
    fun valueOf(indicator: RuleIndicator): Double = when (indicator) {
        RuleIndicator.LAST_PRICE -> lastPrice
        RuleIndicator.CHANGE_RATE -> changeRate
        RuleIndicator.VOLUME_RATIO -> volumeRatio
        RuleIndicator.VOLUME_VS_AVERAGE -> volumeVsAverage
        RuleIndicator.TURNOVER_RATE -> turnoverRate
        RuleIndicator.AMPLITUDE -> amplitude
        RuleIndicator.DISTANCE_TO_PERIOD_HIGH ->
            if (periodHigh.isNaN() || periodHigh == 0.0) Double.NaN
            else (lastPrice - periodHigh) / periodHigh * 100
    }
}

data class ConditionResult(
    val condition: RuleCondition,
    val actual: Double,
    val matched: Boolean,
    val known: Boolean
)

data class RuleEvaluation(
    val matched: Boolean,
    val results: List<ConditionResult>,
    val unknownIndicators: List<RuleIndicator>
) {
    val summary: String
        get() = if (matched) "条件满足" else "条件未满足"
}

/**
 * 确定性规则求值。纯函数，无副作用，不依赖 Android，可直接单元测试。
 *
 * 缺失数据（NaN）按"未知"处理：只要参与判定的条件里存在未知值，
 * 该条条件视为不满足，并记录到 [RuleEvaluation.unknownIndicators]，
 * 由上层决定是提示"数据不完整"还是静默跳过。
 */
object RuleEngine {

    fun evaluate(rule: MonitorRule, snapshot: QuoteSnapshot): RuleEvaluation {
        if (rule.isEmpty) {
            return RuleEvaluation(matched = false, results = emptyList(), unknownIndicators = emptyList())
        }

        val results = rule.conditions.map { condition ->
            val actual = snapshot.valueOf(condition.indicator)
            val known = !actual.isNaN()
            ConditionResult(
                condition = condition,
                actual = actual,
                matched = known && condition.comparison.test(actual, condition.threshold),
                known = known
            )
        }

        val matched = when (rule.logic) {
            RuleLogic.AND -> results.all { it.matched }
            RuleLogic.OR -> results.any { it.matched }
        }

        val unknown = results.filterNot { it.known }
            .map { it.condition.indicator }
            .distinct()

        return RuleEvaluation(matched = matched, results = results, unknownIndicators = unknown)
    }

    /**
     * 把条件翻译成人能读的判定说明，用于任务详情和触发回溯。
     */
    fun explain(condition: RuleCondition, actual: Double): String {
        val actualText = if (actual.isNaN()) "数据缺失" else format(actual)
        return "${condition.summary}（当前 $actualText）"
    }

    private fun format(value: Double): String =
        if (value == value.toLong().toDouble()) value.toLong().toString() else "%.2f".format(value)
}
