package com.atride.asm.core.network

import com.atride.asm.core.model.MarketRankType
import com.atride.asm.core.model.MarketType
import com.atride.asm.core.model.Stock
import com.atride.asm.core.model.buildQuoteSnapshot
import com.atride.asm.core.model.withMovingAverages
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EastmoneyParserTest {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @Test
    fun `JsonElement 遇到横杠占位符和 null 时返回 NaN 而不是抛异常`() {
        assertTrue(JsonPrimitive("-").asDoubleOrNaN().isNaN())
        assertTrue(JsonNull.asDoubleOrNaN().isNaN())
        assertTrue((null as kotlinx.serialization.json.JsonElement?).asDoubleOrNaN().isNaN())
        assertEquals(21.25, JsonPrimitive(21.25).asDoubleOrNaN(), 0.0001)
        assertEquals(1461.15, JsonPrimitive("1461.15").asDoubleOrNaN(), 0.0001)
    }

    @Test
    fun `SecIdResolver 正确识别沪深 A 股与港美股`() {
        assertEquals("1.600519", SecIdResolver.resolve("600519"))
        assertEquals("1.688981", SecIdResolver.resolve("688981"))
        assertEquals("0.300750", SecIdResolver.resolve("300750"))
        assertEquals("116.00700", SecIdResolver.resolve("00700"))
        assertEquals("105.NVDA", SecIdResolver.resolve("nvda"))
        assertEquals(MarketType.HK_SHARE, SecIdResolver.marketFromMktNum(100, "HSI"))
        assertEquals(MarketType.US_SHARE, SecIdResolver.marketFromMktNum(100, "SPX"))
    }

    @Test
    fun `批量行情 JSON 反序列化能够容忍指数上的横杠字段`() {
        val raw = """
            {
              "rc": 0,
              "data": {
                "total": 1,
                "diff": [
                  {
                    "f2": 3466.76, "f3": -0.28, "f4": -9.71, "f6": 604887297425.9,
                    "f9": "-", "f10": 0.94, "f12": "000001", "f13": 1, "f14": "上证指数",
                    "f104": 761, "f105": 1522, "f106": 75, "f124": 1795676397
                  }
                ]
              }
            }
        """.trimIndent()

        val parsed = json.decodeFromString<EastmoneyListResponse>(raw)
        val item = parsed.data!!.diff.first()
        val stock = item.toStock()
        assertEquals("000001", stock.symbol)
        assertEquals(3466.76, stock.currentPrice, 0.001)
        assertTrue(stock.peRatio.isNaN())
        assertEquals(761, item.f104.asIntOrZero())
    }

    @Test
    fun `分时 CSV 解析取第3列为当前分钟成交价并处理5日首点0开盘`() {
        val line = "2026-11-20 09:30,0.00,1450.89,1450.89,1450.89,235,34091562.00,1450.890"
        val point = parseTrendCsv(line)
        assertNotNull(point)
        assertEquals("2026-11-20 09:30", point!!.time)
        assertEquals(1450.89, point.price, 0.001)
        assertEquals(1450.89, point.avgPrice, 0.001)
        assertEquals(235L, point.volume)
    }

    @Test
    fun `K 线 CSV 解析与 MA5 均线及 QuoteSnapshot 计算正确`() {
        val lines = listOf(
            "2026-11-20,10.0,11.0,11.5,9.8,1000,100000000.0,5.0,1.0,0.1,1.2",
            "2026-11-21,11.0,12.0,12.5,10.8,2000,200000000.0,5.0,2.0,0.2,1.3",
            "2026-11-22,12.0,13.0,13.5,11.8,3000,300000000.0,5.0,3.0,0.3,1.4",
            "2026-11-23,13.0,14.0,14.5,12.8,4000,400000000.0,5.0,4.0,0.4,1.5",
            "2026-11-24,14.0,15.0,15.5,13.8,5000,500000000.0,5.0,5.0,0.5,1.6",
            "2026-11-25,15.0,16.0,16.2,14.8,6000,600000000.0,5.0,6.67,1.0,2.0"
        )
        val bars = lines.mapNotNull(::parseKlineCsv).withMovingAverages()
        assertEquals(6, bars.size)
        // 前4根不足5日，MA5 应为 NaN
        assertTrue(bars[3].ma5.isNaN())
        // 第5根 MA5 = (11+12+13+14+15)/5 = 13.0
        assertEquals(13.0, bars[4].ma5, 0.0001)
        // 第6根 MA5 = (12+13+14+15+16)/5 = 14.0
        assertEquals(14.0, bars[5].ma5, 0.0001)
        assertEquals(6.0, bars[5].turnover, 0.0001)

        // 构造 QuoteSnapshot：剔除最后一根当日 K 线后，前5根最高价为 15.5，均量为 3000
        val stock = Stock(
            symbol = "600519",
            name = "贵州茅台",
            currentPrice = 16.0,
            changeAmount = 1.0,
            changeRate = 6.67,
            volume = 6000L,
            volumeRatio = 2.0,
            turnoverRate = 2.0,
            amplitude = 5.0
        )
        val snapshot = buildQuoteSnapshot(stock, bars)
        assertEquals(15.5, snapshot.periodHigh, 0.0001)
        assertEquals(2.0, snapshot.volumeVsAverage, 0.0001)
    }

    @Test
    fun `搜索建议只保留受支持的 A 股港股美股标的代码`() {
        val fund = EastmoneySuggestItem(code = "002594", name = "某混合基金", mktNum = "150", quoteId = "150.002594")
        val stock = EastmoneySuggestItem(code = "002594", name = "比亚迪", securityTypeName = "深A", mktNum = "0", quoteId = "0.002594")
        assertNull(fund.toSearchCandidateOrNull())
        val parsed = stock.toSearchCandidateOrNull()
        assertNotNull(parsed)
        assertEquals(MarketType.A_SHARE, parsed!!.market)
        assertEquals("0.002594", parsed.secId)
    }

    @Test
    fun `clist 全市场榜单 JSON 反序列化正确解析美股与 A 股并保留 secId`() {
        val raw = """
            {
              "rc": 0,
              "data": {
                "total": 13878,
                "diff": [
                  {
                    "f2": 732.92, "f3": 0.63, "f4": 4.6, "f5": 59930670, "f6": 43893923072.0,
                    "f7": 0.95, "f8": "-", "f9": "-", "f10": 0.72,
                    "f12": "SPY", "f13": 107, "f14": "标普500ETF-SPDR",
                    "f15": 735.74, "f16": 728.83, "f17": 731.83, "f18": 728.32, "f124": 1796072400
                  }
                ]
              }
            }
        """.trimIndent()
        val parsed = json.decodeFromString<EastmoneyListResponse>(raw)
        val stock = parsed.data!!.diff.first().toStock()
        assertEquals("SPY", stock.symbol)
        assertEquals("107.SPY", stock.secId)
        assertEquals(MarketType.US_SHARE, stock.market)
        assertTrue(stock.turnoverRate.isNaN())
        assertTrue(stock.peRatio.isNaN())
        assertEquals("f3", MarketRankType.TOP_GAINERS.fid)
        assertEquals("f10", MarketRankType.VOLUME_RATIO.fid)
    }

    @Test
    fun `腾讯与新浪全市场 A 股实时榜解析正确换算亿元并过滤北交所`() {
        val qqRaw = """
            {
              "code": 0,
              "msg": "ok",
              "data": {
                "rank_list": [
                  {"code":"bj920023","name":"*ST田野","zxj":"0.55","zd":"0.12","zdf":"27.91","turnover":"1208","volume":"231942.00","hsl":"8.63","lb":"1.08","zf":"27.91","pe_ttm":"-9.95"},
                  {"code":"sz300308","name":"中际旭创","zxj":"445.00","zd":"26.82","zdf":"6.41","turnover":"2062582","volume":"474952.00","hsl":"4.30","lb":"1.35","zf":"7.20","pe_ttm":"20.14"}
                ]
              }
            }
        """.trimIndent()
        val qqStocks = parseTencentBoardRankPayload(qqRaw, limit = 10)
        assertEquals(1, qqStocks.size)
        val s1 = qqStocks.single()
        assertEquals("300308", s1.symbol)
        assertEquals("0.300308", s1.secId)
        assertEquals(445.0, s1.currentPrice, 0.001)
        assertEquals(206.2582, s1.turnover, 0.001)
        assertEquals(1.35, s1.volumeRatio, 0.001)
        assertEquals(4.30, s1.turnoverRate, 0.001)

        val sinaRaw = """
            [
              {"symbol":"bj920023","code":"920023","name":"*ST田野","trade":"0.55","pricechange":0.12,"changepercent":27.91,"open":"0.43","high":"0.55","low":"0.43","settlement":"0.43","volume":23194229,"amount":12080000,"turnoverratio":8.63,"per":-9.95},
              {"symbol":"sh600519","code":"600519","name":"贵州茅台","trade":"1520.00","pricechange":15.0,"changepercent":1.00,"open":"1508.00","high":"1530.00","low":"1500.00","settlement":"1505.00","volume":3500000,"amount":5320000000,"turnoverratio":0.28,"per":22.5}
            ]
        """.trimIndent()
        val sinaStocks = parseSinaMarketRankPayload(sinaRaw, limit = 10)
        assertEquals(1, sinaStocks.size)
        val s2 = sinaStocks.single()
        assertEquals("600519", s2.symbol)
        assertEquals("1.600519", s2.secId)
        assertEquals(53.2, s2.turnover, 0.01)
        assertEquals(35000L, s2.volume)
        assertEquals(0.28, s2.turnoverRate, 0.001)
    }
}
