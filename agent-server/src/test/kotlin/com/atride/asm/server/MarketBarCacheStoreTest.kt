package com.atride.asm.server

import com.atride.asm.server.domain.DailyBar
import com.atride.asm.server.market.MarketDataGateway
import com.atride.asm.server.market.RunScopedMarketCache
import com.atride.asm.server.market.StockQuoteDetail
import com.atride.asm.server.storage.MarketBarCacheStore
import com.atride.asm.server.storage.SqliteAgentRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.util.UUID

class MarketBarCacheStoreTest {

    private fun createTempStore(): MarketBarCacheStore {
        val dir = File(System.getProperty("java.io.tmpdir"), "asm_bar_cache_${UUID.randomUUID().toString().take(8)}")
        dir.mkdirs()
        val repo = SqliteAgentRepository(File(dir, "agent_test").absolutePath)
        return MarketBarCacheStore(repo)
    }

    private fun makeBars(
        startDate: LocalDate,
        count: Int,
        basePrice: Double = 20.0,
        scale: Double = 1.0
    ): List<DailyBar> = (0 until count).map { idx ->
        val d = startDate.plusDays(idx.toLong())
        val close = (basePrice + idx * 0.1) * scale
        DailyBar(
            date = d.toString(),
            open = close * 0.99,
            high = close * 1.02,
            low = close * 0.98,
            close = close,
            volume = 1_000_000L + idx * 1000L,
            turnoverYi = 1.5
        )
    }

    @Test
    fun `cache hit skips fetcher and incremental update merges without full refresh`() = runBlocking {
        val store = createTempStore()
        val start = LocalDate.of(2026, 1, 1)
        val barsDay60 = makeBars(start, count = 60)
        val date60 = barsDay60.last().date

        var fetchCalls = 0
        var lastRequestedLimit = 0

        val first = store.getClosedDailyBarsWithFetcher(
            symbol = "600519",
            targetClosedDate = date60,
            limit = 40,
            fqt = 1
        ) { reqLimit ->
            fetchCalls++
            lastRequestedLimit = reqLimit
            barsDay60
        }
        assertFalse(first.cacheHit)
        assertTrue(first.fullRefreshed)
        assertEquals(40, first.bars.size)
        assertEquals(1, fetchCalls)

        // Second call for same targetClosedDate -> pure cache hit (0 fetches)
        val second = store.getClosedDailyBarsWithFetcher(
            symbol = "600519",
            targetClosedDate = date60,
            limit = 40,
            fqt = 1
        ) {
            fetchCalls++
            barsDay60
        }
        assertTrue(second.cacheHit)
        assertEquals(1, fetchCalls)
        assertEquals(date60, second.bars.last().date)

        // Next 3 days -> incremental fetch (limit = 25), no full refresh
        val barsDay63 = makeBars(start, count = 63)
        val date63 = barsDay63.last().date
        val third = store.getClosedDailyBarsWithFetcher(
            symbol = "600519",
            targetClosedDate = date63,
            limit = 40,
            fqt = 1
        ) { reqLimit ->
            fetchCalls++
            lastRequestedLimit = reqLimit
            barsDay63.takeLast(reqLimit)
        }
        assertFalse(third.cacheHit)
        assertFalse(third.fullRefreshed)
        assertEquals(MarketBarCacheStore.INCREMENTAL_FETCH_LIMIT, lastRequestedLimit)
        assertEquals(date63, third.bars.last().date)
        assertEquals(2, fetchCalls)
    }

    @Test
    fun `forward adjustment dividend drift automatically triggers full refresh`() = runBlocking {
        val store = createTempStore()
        val start = LocalDate.of(2026, 2, 1)
        val beforeDiv = makeBars(start, count = 50, basePrice = 30.0, scale = 1.0)
        val date50 = beforeDiv.last().date

        store.getClosedDailyBarsWithFetcher("000001", date50, limit = 30, fqt = 1) { beforeDiv }

        // Simulate 10% ex-dividend adjustment shift on day 52
        val afterDiv = makeBars(start, count = 52, basePrice = 30.0, scale = 0.90)
        val date52 = afterDiv.last().date
        val requestedLimits = mutableListOf<Int>()

        val refreshed = store.getClosedDailyBarsWithFetcher("000001", date52, limit = 30, fqt = 1) { reqLimit ->
            requestedLimits += reqLimit
            afterDiv.takeLast(reqLimit)
        }

        // First tried incremental (25), detected 10% close mismatch, then triggered full refresh (140)
        assertEquals(2, requestedLimits.size)
        assertEquals(MarketBarCacheStore.INCREMENTAL_FETCH_LIMIT, requestedLimits[0])
        assertTrue(requestedLimits[1] >= MarketBarCacheStore.DEFAULT_FULL_FETCH_LIMIT)
        assertTrue(refreshed.fullRefreshed)
        assertEquals(afterDiv.first().close, store.readBars("000001", 1).first().close, 1e-6)
    }

    @Test
    fun `RunScopedMarketCache shares local H2 daily bars across independent AI research runs`() = runBlocking {
        val store = createTempStore()
        val start = LocalDate.of(2026, 3, 1)
        val bars = makeBars(start, count = 160, basePrice = 50.0)
        val closedDate = bars.last().date

        var networkCalls = 0
        val countingGateway = object : MarketDataGateway {
            override suspend fun getStockQuote(symbol: String, secIdHint: String): StockQuoteDetail? = null
            override suspend fun getDailyBars(symbol: String, limit: Int, fqt: Int, secIdHint: String): List<DailyBar> {
                networkCalls++
                return bars.takeLast(limit)
            }
            override suspend fun getBenchmarkBars(secId: String, limit: Int): List<DailyBar> = emptyList()
        }

        // First AI strategy run fetches from network and populates H2
        val run1Cache = RunScopedMarketCache(countingGateway, barCacheStore = store, closedTargetDate = closedDate)
        val firstRes = run1Cache.getDailyBars("600519", limit = 60, fqt = 1)
        assertEquals(60, firstRes.size)
        assertEquals(1, networkCalls)

        // Second independent AI strategy run (new RunScopedMarketCache instance) hits H2 with 0 network calls
        val run2Cache = RunScopedMarketCache(countingGateway, barCacheStore = store, closedTargetDate = closedDate)
        val secondRes = run2Cache.getDailyBars("600519", limit = 90, fqt = 1)
        assertEquals(90, secondRes.size)
        assertEquals(closedDate, secondRes.last().date)
        assertEquals(1, networkCalls)
    }
}
