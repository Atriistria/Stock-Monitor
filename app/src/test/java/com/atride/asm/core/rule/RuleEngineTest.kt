package com.atride.asm.core.rule

import com.atride.asm.core.model.MonitorRule
import com.atride.asm.core.model.RuleComparison
import com.atride.asm.core.model.RuleCondition
import com.atride.asm.core.model.RuleIndicator
import com.atride.asm.core.model.RuleLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuleEngineTest {

    private val snapshot = QuoteSnapshot(
        symbol = "600519",
        lastPrice = 1582.5,
        changeRate = 2.10,
        volumeRatio = 1.8,
        volumeVsAverage = 2.3,
        turnoverRate = 1.82,
        amplitude = 2.77,
        periodHigh = 1580.0
    )

    private fun rule(
        logic: RuleLogic,
        vararg conditions: RuleCondition
    ) = MonitorRule(symbol = "600519", logic = logic, conditions = conditions.toList())

    @Test
    fun `AND 在所有条件满足时触发`() {
        val result = RuleEngine.evaluate(
            rule(
                RuleLogic.AND,
                RuleCondition(RuleIndicator.VOLUME_VS_AVERAGE, RuleComparison.GREATER_OR_EQUAL, 2.0),
                RuleCondition(RuleIndicator.LAST_PRICE, RuleComparison.GREATER, 1580.0)
            ),
            snapshot
        )

        assertTrue(result.matched)
    }

    @Test
    fun `AND 在任一条件不满足时不触发`() {
        val result = RuleEngine.evaluate(
            rule(
                RuleLogic.AND,
                RuleCondition(RuleIndicator.VOLUME_VS_AVERAGE, RuleComparison.GREATER_OR_EQUAL, 2.0),
                RuleCondition(RuleIndicator.LAST_PRICE, RuleComparison.GREATER, 1600.0)
            ),
            snapshot
        )

        assertFalse(result.matched)
    }

    @Test
    fun `OR 在任一条件满足时触发`() {
        val result = RuleEngine.evaluate(
            rule(
                RuleLogic.OR,
                RuleCondition(RuleIndicator.LAST_PRICE, RuleComparison.GREATER, 1600.0),
                RuleCondition(RuleIndicator.CHANGE_RATE, RuleComparison.GREATER_OR_EQUAL, 2.0)
            ),
            snapshot
        )

        assertTrue(result.matched)
    }

    @Test
    fun `含等号的比较符在边界值上成立`() {
        val result = RuleEngine.evaluate(
            rule(
                RuleLogic.AND,
                RuleCondition(RuleIndicator.VOLUME_VS_AVERAGE, RuleComparison.GREATER_OR_EQUAL, 2.3)
            ),
            snapshot
        )

        assertTrue(result.matched)
    }

    @Test
    fun `缺失指标不会被当成满足条件`() {
        val incomplete = snapshot.copy(periodHigh = Double.NaN)
        val result = RuleEngine.evaluate(
            rule(
                RuleLogic.AND,
                RuleCondition(RuleIndicator.DISTANCE_TO_PERIOD_HIGH, RuleComparison.GREATER_OR_EQUAL, 0.0)
            ),
            incomplete
        )

        assertFalse(result.matched)
        assertEquals(listOf(RuleIndicator.DISTANCE_TO_PERIOD_HIGH), result.unknownIndicators)
    }

    @Test
    fun `空条件规则永远不触发`() {
        val result = RuleEngine.evaluate(MonitorRule(symbol = "600519"), snapshot)

        assertFalse(result.matched)
        assertTrue(result.results.isEmpty())
    }

    @Test
    fun `距区间最高价按百分比计算`() {
        val actual = snapshot.valueOf(RuleIndicator.DISTANCE_TO_PERIOD_HIGH)

        assertEquals((1582.5 - 1580.0) / 1580.0 * 100, actual, 0.0001)
    }
}
