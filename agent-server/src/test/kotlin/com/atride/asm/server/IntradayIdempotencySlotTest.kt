package com.atride.asm.server

import com.atride.asm.server.agent.StockResearchAgentRunner
import com.atride.asm.server.config.ServerConfig
import com.atride.asm.server.domain.AShareTradingCalendar
import com.atride.asm.server.domain.AnalysisTriggerType
import com.atride.asm.server.market.MarketDataGateway
import com.atride.asm.server.market.StockQuoteDetail
import com.atride.asm.server.storage.SqliteAgentRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.ZonedDateTime

class IntradayIdempotencySlotTest {

    private fun createRunner(): StockResearchAgentRunner {
        val tmpDb = File.createTempFile("idem_slot_test_", ".db").apply { deleteOnExit() }
        val repo = SqliteAgentRepository(tmpDb.absolutePath)
        val noopGateway = object : MarketDataGateway {
            override suspend fun getStockQuote(symbol: String, secIdHint: String): StockQuoteDetail? = null
            override suspend fun getDailyBars(
                symbol: String,
                limit: Int,
                fqt: Int,
                secIdHint: String
            ) = emptyList<com.atride.asm.server.domain.DailyBar>()
            override suspend fun getBenchmarkBars(
                secId: String,
                limit: Int
            ) = emptyList<com.atride.asm.server.domain.DailyBar>()
        }
        return StockResearchAgentRunner(
            config = ServerConfig(dbPath = tmpDb.absolutePath),
            repository = repo,
            marketGateway = noopGateway
        )
    }

    @Test
    fun idempotencyKey_isolatesYesterdayPostCloseFromTodayMorningAndAfternoonPatrols() {
        val runner = createRunner()
        val z = AShareTradingCalendar.ZONE_SHANGHAI

        // 2026-12-17 周四 15:10 盘后收盘运行（tradeDate = 2026-12-17）
        val prevPostClose = ZonedDateTime.of(2026, 12, 17, 15, 10, 0, 0, z)
        // 2026-12-18 周五 10:00 早盘巡检（当日未收盘，tradeDate 仍为 2026-12-17）
        val nextMorning1 = ZonedDateTime.of(2026, 12, 18, 10, 0, 0, 0, z)
        val nextMorning2 = ZonedDateTime.of(2026, 12, 18, 10, 25, 0, 0, z)
        // 2026-12-18 周五 14:30 尾盘主力选股（当日未收盘，tradeDate 仍为 2026-12-17）
        val nextAfternoon = ZonedDateTime.of(2026, 12, 18, 14, 30, 0, 0, z)
        // 2026-12-18 周五 15:10 盘后收盘运行（tradeDate 切换为 2026-12-18）
        val nextPostClose = ZonedDateTime.of(2026, 12, 18, 15, 10, 0, 0, z)
        // 2026-12-18 周五 09:05 盘前（尚未开盘，仍命中昨日盘后 EOD 缓存）
        val nextPreMarket = ZonedDateTime.of(2026, 12, 18, 9, 5, 0, 0, z)

        fun keyAt(now: ZonedDateTime, tradeDate: String) = runner.buildIdempotencyKey(
            portfolioId = "pf_1",
            symbol = "002594",
            tradeDate = tradeDate,
            now = now,
            effectivePromptVersion = "v1",
            effectiveModelId = "deepseek-chat",
            triggerType = AnalysisTriggerType.DAILY_AUTO
        )

        val kPrevClose = keyAt(prevPostClose, "2026-12-17")
        val kPreMarket = keyAt(nextPreMarket, "2026-12-17")
        val kMorning1 = keyAt(nextMorning1, "2026-12-17")
        val kMorning2 = keyAt(nextMorning2, "2026-12-17")
        val kAfternoon = keyAt(nextAfternoon, "2026-12-17")
        val kNextClose = keyAt(nextPostClose, "2026-12-18")

        // 昨日盘后与次日盘前共享 EOD 缓存，不重复浪费 Token
        assertEquals(kPrevClose, kPreMarket)
        // 同一天早盘内重复触发保持幂等
        assertEquals(kMorning1, kMorning2)
        // 昨日盘后、今日早盘、今日尾盘、今日盘后四者彼此隔离
        assertNotEquals(kPrevClose, kMorning1)
        assertNotEquals(kPrevClose, kAfternoon)
        assertNotEquals(kMorning1, kAfternoon)
        assertNotEquals(kAfternoon, kNextClose)
    }
}
