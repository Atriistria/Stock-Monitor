package com.atride.asm.data.local.db

import com.atride.asm.core.model.AnalysisMessage
import com.atride.asm.core.model.EventType
import com.atride.asm.core.model.MarketEvent
import com.atride.asm.core.model.MarketType
import com.atride.asm.core.model.MonitorRule
import com.atride.asm.core.model.MonitorTask
import com.atride.asm.core.model.RuleComparison
import com.atride.asm.core.model.RuleCondition
import com.atride.asm.core.model.RuleIndicator
import com.atride.asm.core.model.RuleLogic
import com.atride.asm.core.model.Stock
import com.atride.asm.core.model.TaskStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EntityMapperTest {

    @Test
    fun `Stock 含 NaN 指标与迷你走势线往返 Entity 后保持完整且不把 NaN 变成 0`() {
        val stock = Stock(
            symbol = "600519",
            name = "贵州茅台",
            market = MarketType.A_SHARE,
            currentPrice = 1461.15,
            changeAmount = -13.69,
            changeRate = -0.93,
            volume = 31044L,
            turnover = 45.5,
            sparklinePoints = listOf(1470f, 1465f, 1461.15f),
            hasNewAiEvent = true,
            isMonitored = true,
            dataTime = "15:00:00",
            secId = "1.600519",
            openPrice = 1470.0,
            highPrice = Double.NaN,
            lowPrice = 1456.0,
            preClose = 1474.84,
            turnoverRate = Double.NaN,
            amplitude = 1.15,
            volumeRatio = 0.61,
            peRatio = Double.NaN
        )

        val entity = stock.toEntity(addedAt = 123456L)
        assertNull(entity.highPrice)
        assertNull(entity.turnoverRate)
        assertNull(entity.peRatio)

        val restored = entity.toDomain()
        assertEquals(stock.symbol, restored.symbol)
        assertEquals(stock.secId, restored.secId)
        assertEquals(stock.sparklinePoints, restored.sparklinePoints)
        assertEquals(1470.0, restored.openPrice, 0.0001)
        assertTrue(restored.highPrice.isNaN())
        assertTrue(restored.turnoverRate.isNaN())
        assertTrue(restored.peRatio.isNaN())
        assertEquals(0.61, restored.volumeRatio, 0.0001)
    }

    @Test
    fun `MonitorTask 含结构化 MonitorRule 往返 Entity 后无损还原`() {
        val rule = MonitorRule(
            symbol = "300750",
            logic = RuleLogic.AND,
            conditions = listOf(
                RuleCondition(RuleIndicator.VOLUME_RATIO, RuleComparison.GREATER, 1.5),
                RuleCondition(RuleIndicator.CHANGE_RATE, RuleComparison.GREATER_OR_EQUAL, 2.0)
            )
        )
        val task = MonitorTask(
            id = "task_test",
            stockSymbol = "300750",
            stockName = "宁德时代",
            title = "放量异动",
            naturalPrompt = "量比大于1.5且涨幅超2%",
            structuredRuleSummary = rule.summary,
            status = TaskStatus.TRIGGERED,
            triggerCount = 3,
            lastCheckedTime = "14:55:00",
            lastTriggeredTime = "14:50:00",
            rule = rule
        )

        val restored = task.toEntity(createdAt = 999L).toDomain()
        assertEquals(task.id, restored.id)
        assertEquals(TaskStatus.TRIGGERED, restored.status)
        assertNotNull(restored.rule)
        assertEquals(rule, restored.rule)
    }

    @Test
    fun `MarketEvent 与 AnalysisMessage 往返 Entity 后保持完整`() {
        val event = MarketEvent(
            id = "evt_100",
            stockSymbol = "NVDA",
            stockName = "英伟达",
            market = MarketType.US_SHARE,
            eventType = EventType.MARKET_ANOMALY,
            timestamp = "04:00:00",
            factSummary = "振幅 5.92%",
            aiExplanation = "波动扩大",
            dataSourceTime = "04:00:00",
            analysisGeneratedTime = "实盘扫描",
            isRead = true
        )
        assertEquals(event, event.toEntity(createdAt = 1L).toDomain())

        val message = AnalysisMessage(
            id = "msg_100",
            isFromUser = false,
            content = "分析结论",
            timestamp = "11:20",
            stockSymbol = "600519",
            structuredFacts = listOf("事实1", "事实2"),
            evidenceSourceTime = "11:20:00",
            uncertaintyNote = "待进一步确认"
        )
        assertEquals(message, message.toEntity(createdAt = 2L).toDomain())
    }
}
