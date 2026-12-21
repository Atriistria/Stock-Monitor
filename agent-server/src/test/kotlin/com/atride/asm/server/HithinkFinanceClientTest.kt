package com.atride.asm.server

import com.atride.asm.server.market.hithink.HithinkFinanceClient
import com.atride.asm.server.market.hithink.HithinkHttpResponse
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class HithinkFinanceClientTest {

    @Test
    fun `toThsCode maps A-share exchanges accurately`() {
        assertEquals("600519.SH", HithinkFinanceClient.toThsCode("600519"))
        assertEquals("000001.SZ", HithinkFinanceClient.toThsCode("000001"))
        assertEquals("300033.SZ", HithinkFinanceClient.toThsCode("300033"))
        assertEquals("688981.SH", HithinkFinanceClient.toThsCode("688981"))
        assertEquals("600519.SH", HithinkFinanceClient.toThsCode("600519.sh"))
        assertNull(HithinkFinanceClient.toThsCode("AAPL"))
    }

    @Test
    fun `valuations preserve nulls and never coerce missing metrics to zero`() = runBlocking {
        val mockBody = """
            {
              "code": 0,
              "message": "success",
              "request_id": "req-1",
              "data": {
                "timestamp": 1784736000000,
                "total": 2,
                "item": [
                  {
                    "thscode": "600519.SH",
                    "ticker": "600519",
                    "name": "贵州茅台",
                    "pe_ttm": 21.35,
                    "pe_mrq": 20.88,
                    "pb_mrq": 7.15,
                    "ps_ttm": 10.32,
                    "pcf_ttm": 19.77
                  },
                  {
                    "thscode": "000001.SZ",
                    "ticker": "000001",
                    "name": "平安银行",
                    "pe_ttm": null,
                    "pe_mrq": -5.2,
                    "pb_mrq": 0.55,
                    "ps_ttm": null,
                    "pcf_ttm": null
                  }
                ]
              }
            }
        """.trimIndent()

        val client = HithinkFinanceClient(minSpacingMs = 0L) { _, _ ->
            HithinkHttpResponse(200, mockBody)
        }
        val map = client.fetchValuationsBatch(listOf("600519", "000001"), apiKey = "test-key")
        assertEquals(2, map.size)
        assertEquals(21.35, map["600519"]!!.peTtm!!, 1e-6)
        assertNull(map["000001"]!!.peTtm)
        assertEquals(-5.2, map["000001"]!!.peMrq!!, 1e-6)
        assertNull(map["000001"]!!.pcfTtm)
    }

    @Test
    fun `daily_limited 429 trips circuit breaker and suppresses subsequent network calls`() = runBlocking {
        var calls = 0
        val fixedNow = ZonedDateTime.of(2026, 12, 21, 14, 30, 0, 0, ZoneId.of("Asia/Shanghai"))
        val client = HithinkFinanceClient(
            minSpacingMs = 0L,
            clockProvider = { fixedNow }
        ) { _, _ ->
            calls++
            HithinkHttpResponse(
                statusCode = 429,
                body = """{"code":4001,"message":"daily_limited","request_id":"r2","data":null}"""
            )
        }

        assertFalse(client.isDailyLimited())
        val first = client.fetchHotStockList(apiKey = "test-key")
        assertTrue(first.isEmpty())
        assertTrue(client.isDailyLimited())
        assertEquals(1, calls)

        // Second call must short-circuit without hitting transport again
        val second = client.fetchValuationsBatch(listOf("600519"), apiKey = "test-key")
        assertTrue(second.isEmpty())
        assertEquals(1, calls)
    }

    @Test
    fun `financial indicators parse string numbers cleanly and preserve nulls`() = runBlocking {
        val mockBody = """
            {
              "code": 0,
              "message": "success",
              "request_id": "req-3",
              "data": {
                "thscode": "300033.SZ",
                "report": "2026-3",
                "abilities": [
                  {
                    "ability": "growth",
                    "indicators": [
                      {"index_id": "net_profit_yoy_growth_ratio", "value": "24.50"},
                      {"index_id": "operating_income_yoy_growth_ratio", "value": null}
                    ]
                  },
                  {
                    "ability": "profitability",
                    "indicators": [
                      {"index_id": "index_deduct_weighted_avg_roe", "value": "18.62"},
                      {"index_id": "sale_gross_margin", "value": "89.12000000"}
                    ]
                  },
                  {
                    "ability": "solvency",
                    "indicators": [
                      {"index_id": "assets_debt_ratio", "value": "28.4"}
                    ]
                  }
                ]
              }
            }
        """.trimIndent()

        val client = HithinkFinanceClient(minSpacingMs = 0L) { _, _ ->
            HithinkHttpResponse(200, mockBody)
        }
        val fin = client.fetchFinancialIndicators("300033", "2026-3", "test-key")!!
        assertEquals("300033", fin.symbol)
        assertEquals(24.50, fin.netProfitYoyPct!!, 1e-6)
        assertNull(fin.revenueYoyPct)
        assertEquals(18.62, fin.roeDeductPct!!, 1e-6)
        assertEquals(89.12, fin.grossMarginPct!!, 1e-6)
        assertEquals(28.4, fin.debtRatioPct!!, 1e-6)
    }
}
