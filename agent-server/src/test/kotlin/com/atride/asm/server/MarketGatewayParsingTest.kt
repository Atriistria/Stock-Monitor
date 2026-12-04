package com.atride.asm.server

import com.atride.asm.server.market.buildSettledCloseBarFromQuote
import com.atride.asm.server.market.parseSinaDailyBarsPayload
import com.atride.asm.server.market.parseSinaMarketRankPayload
import com.atride.asm.server.market.parseSinaQuotePayload
import com.atride.asm.server.market.parseSinaSectorsPayload
import com.atride.asm.server.market.parseTencentDailyBarsPayload
import com.atride.asm.server.market.parseTencentQuotePayload
import com.atride.asm.server.market.secIdToTencentCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MarketGatewayParsingTest {

    @Test
    fun parseTencentDailyBars_handlesIndexAndStockWithQtTurnover() {
        assertEquals("sh000300", secIdToTencentCode("1.000300"))
        assertEquals("sz300750", secIdToTencentCode("0.300750"))

        val indexJson = """
            {
              "code": 0,
              "data": {
                "sh000300": {
                  "day": [
                    ["2026-12-02","4080.880","4076.090","4093.550","4053.870","183203426.000"],
                    ["2026-12-03","4058.42","4059.93","4075.64","4045.48","148880357"]
                  ],
                  "prec": "4082.270"
                }
              }
            }
        """.trimIndent()
        val bars = parseTencentDailyBarsPayload(indexJson, "sh000300", "")
        assertEquals(2, bars.size)
        assertEquals("2026-12-03", bars.last().date)
        assertEquals(4059.93, bars.last().close, 1e-4)
        assertEquals(-0.40, bars.last().changeRatePct!!, 0.02)
        assertEquals(148880357L, bars.last().volume)
    }

    @Test
    fun parseTencentQuote_extractsLimitsAndEpochSeconds() {
        val raw = """v_sh600519="1~贵州茅台~600519~1485.00~1481.78~1477.02~29834~16197~13638~1483.00~1~1482.17~1~1482.07~10~1481.80~2~1481.10~3~1485.00~273~1485.02~1~1485.15~8~1485.16~1~1485.19~1~~20261203161433~3.22~0.22~1485.00~1466.00~1485.00/29834/4403979322~29834~440398~0.24~22.59~~1485.00~1466.00~1.28~18563.71~18563.71~6.84~1629.96~1333.60~0.75";"""
        val q = parseTencentQuotePayload(raw, "sh600519", "1.600519")
        assertNotNull(q)
        assertEquals("600519", q.symbol)
        assertEquals("贵州茅台", q.name)
        assertEquals(1485.00, q.currentPrice, 1e-4)
        assertEquals(1481.78, q.preClose!!, 1e-4)
        assertEquals(1629.96, q.upperLimit!!, 1e-4)
        assertEquals(1333.60, q.lowerLimit!!, 1e-4)
        assertEquals(29834L, q.volumeLots)
        assertTrue(q.quoteEpochSeconds > 1_700_000_000L)
    }

    @Test
    fun parseSinaRankAndSectors_parsesCleanly() {
        val rankJson = """
            [{"symbol":"sz300502","code":"300502","name":"新易盛","trade":"214.140","changepercent":-3.532,"settlement":"221.980","open":"219.000","high":"223.770","low":"211.820","volume":77227617,"amount":16732398937,"per":22.283,"pb":10.683,"mktcap":29866904.0,"turnoverratio":6.15495}]
        """.trimIndent()
        val cands = parseSinaMarketRankPayload(rankJson)
        assertEquals(1, cands.size)
        assertEquals("300502", cands[0].symbol)
        assertEquals("CHINEXT", cands[0].board)
        assertEquals(167.32, cands[0].turnoverYi, 0.05)
        assertEquals(2986.7, cands[0].marketCapYi!!, 0.2)

        val sectorRaw = """var S_Finance_bankuai_sinaindustry = {"new_blhy":"new_blhy,玻璃行业,19,13.35,0.025,0.19,426793989,7279173728,sh600184,4.29,14.34,0.59,光电股份","new_cbzz":"new_cbzz,船舶制造,8,13.09,0.065,0.50,135258284,2178413300,sh600072,1.65,8.00,0.13,中船科技"}"""
        val sectors = parseSinaSectorsPayload(sectorRaw, 5)
        assertEquals(2, sectors.size)
        assertEquals("船舶制造", sectors[0].name)
        assertEquals("600072", sectors[0].leaderSymbol)
    }

    @Test
    fun parseSinaDailyBarsAndQuote_parsesLotsAndLimitPrices() {
        val klineJson = """
            [
              {"day":"2026-12-03","open":"49.750","high":"50.070","low":"49.050","close":"49.530","volume":"27290925"},
              {"day":"2026-12-04","open":"49.490","high":"49.750","low":"48.860","close":"49.660","volume":"32798706"}
            ]
        """.trimIndent()
        val bars = parseSinaDailyBarsPayload(klineJson)
        assertEquals(2, bars.size)
        assertEquals(272909L, bars[0].volume)
        assertEquals(327987L, bars[1].volume)
        assertEquals(0.26, bars[1].changeRatePct!!, 0.02)

        val quoteRaw = """var hq_str_sh601088="中国神华,49.490,49.530,49.660,49.750,48.860,49.660,49.670,32798706,1618321972.000,0,0.000,0,0,0,0,0,0,0,0,37100,49.660,0,0,0,0,0,0,0,0,2026-12-04,15:21:31,00";"""
        val q = parseSinaQuotePayload(quoteRaw, "sh601088", "1.601088")
        assertNotNull(q)
        assertEquals("601088", q.symbol)
        assertEquals("中国神华", q.name)
        assertEquals(49.66, q.currentPrice, 1e-4)
        assertEquals(54.48, q.upperLimit!!, 0.02)
        assertEquals(44.58, q.lowerLimit!!, 0.02)
        assertEquals(327987L, q.volumeLots)
        assertTrue(q.quoteEpochSeconds > 1_700_000_000L)

        // 15:21 收盘后报价应能合成当日真实 DailyBar；若停牌或盘中未收盘则拒绝合成
        val settled = buildSettledCloseBarFromQuote(q, "2026-12-04", 49.53)
        assertNotNull(settled)
        assertEquals("2026-12-04", settled.date)
        assertEquals(49.66, settled.close, 1e-4)
        assertEquals(327987L, settled.volume)

        assertNull(buildSettledCloseBarFromQuote(q.copy(tradingStatusCode = 4), "2026-12-04", 49.53))
        assertNull(buildSettledCloseBarFromQuote(q, "2026-12-05", 49.53))
    }
}
