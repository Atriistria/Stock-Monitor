package com.atride.asm.core.network

import com.atride.asm.core.model.CandleBar
import com.atride.asm.core.model.MarketIndex
import com.atride.asm.core.model.MarketType
import com.atride.asm.core.model.Stock
import com.atride.asm.core.model.StockSearchCandidate
import com.atride.asm.core.model.TrendPoint
import com.atride.asm.core.model.TrendSeries
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// =====================================================================
// 1. 东方财富批量行情接口 DTO (ulist.np/get)
// =====================================================================

@Serializable
data class EastmoneyListResponse(
    val rc: Int = -1,
    val data: EastmoneyListData? = null
)

@Serializable
data class EastmoneyListData(
    val total: Int = 0,
    val diff: List<EastmoneyQuoteDiffItem> = emptyList()
)

@Serializable
data class EastmoneyQuoteDiffItem(
    val f2: JsonElement? = null,   // 最新价
    val f3: JsonElement? = null,   // 涨跌幅 %
    val f4: JsonElement? = null,   // 涨跌额
    val f5: JsonElement? = null,   // 成交量
    val f6: JsonElement? = null,   // 成交额 (元)
    val f7: JsonElement? = null,   // 振幅 %
    val f8: JsonElement? = null,   // 换手率 %
    val f9: JsonElement? = null,   // 动态市盈率
    val f10: JsonElement? = null,  // 量比
    val f12: String = "",          // 证券代码
    val f13: Int = 0,              // 市场编号 (0深/1沪/116港/105美...)
    val f14: String = "",          // 证券名称
    val f15: JsonElement? = null,  // 最高价
    val f16: JsonElement? = null,  // 最低价
    val f17: JsonElement? = null,  // 今开
    val f18: JsonElement? = null,  // 昨收
    val f104: JsonElement? = null, // 上涨家数 (指数有效)
    val f105: JsonElement? = null, // 下跌家数 (指数有效)
    val f106: JsonElement? = null, // 平盘家数 (指数有效)
    val f124: JsonElement? = null  // 行情更新时间戳 (秒)
)

// =====================================================================
// 2. 东方财富单股行情详情 DTO (stock/get)
// =====================================================================

@Serializable
data class EastmoneyStockGetResponse(
    val rc: Int = -1,
    val data: JsonObject? = null
)

// =====================================================================
// 3. 东方财富分时 / 5日线 DTO (trends2/get)
// =====================================================================

@Serializable
data class EastmoneyTrendsResponse(
    val rc: Int = -1,
    val data: EastmoneyTrendsData? = null
)

@Serializable
data class EastmoneyTrendsData(
    val code: String = "",
    val name: String = "",
    val preClose: JsonElement? = null,
    val trends: List<String> = emptyList()
)

// =====================================================================
// 4. 东方财富 K 线 DTO (kline/get)
// =====================================================================

@Serializable
data class EastmoneyKlineResponse(
    val rc: Int = -1,
    val data: EastmoneyKlineData? = null
)

@Serializable
data class EastmoneyKlineData(
    val code: String = "",
    val name: String = "",
    val klines: List<String> = emptyList()
)

// =====================================================================
// 5. 东方财富搜索建议 DTO (searchadapter.eastmoney.com/api/suggest/get)
// =====================================================================

@Serializable
data class EastmoneySuggestResponse(
    @SerialName("QuotationCodeTable")
    val quotationCodeTable: EastmoneySuggestTable? = null
)

@Serializable
data class EastmoneySuggestTable(
    @SerialName("Data")
    val data: List<EastmoneySuggestItem>? = null,
    @SerialName("Status")
    val status: Int = -1
)

@Serializable
data class EastmoneySuggestItem(
    @SerialName("Code") val code: String = "",
    @SerialName("Name") val name: String = "",
    @SerialName("Classify") val classify: String = "",
    @SerialName("SecurityTypeName") val securityTypeName: String = "",
    @SerialName("MktNum") val mktNum: String = "",
    @SerialName("QuoteID") val quoteId: String = ""
)

// =====================================================================
// 6. 容错解析工具（防东财 "-" 占位字符串）与模型转换纯函数
// =====================================================================

fun JsonElement?.asDoubleOrNaN(): Double {
    val primitive = this as? JsonPrimitive ?: return Double.NaN
    return primitive.doubleOrNull ?: primitive.content.toDoubleOrNull() ?: Double.NaN
}

fun JsonElement?.asLongOrZero(): Long {
    val primitive = this as? JsonPrimitive ?: return 0L
    return primitive.longOrNull ?: primitive.doubleOrNull?.toLong() ?: 0L
}

fun JsonElement?.asIntOrZero(): Int {
    val primitive = this as? JsonPrimitive ?: return 0
    return primitive.intOrNull ?: primitive.doubleOrNull?.toInt() ?: 0
}

fun JsonElement?.asStringOrEmpty(): String {
    val primitive = this as? JsonPrimitive ?: return ""
    return primitive.content
}

private val ZONE_SHANGHAI: ZoneId = ZoneId.of("Asia/Shanghai")
private val TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")
private val DATE_TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")

fun formatEpochSeconds(epochSeconds: Long): String {
    if (epochSeconds <= 0L) return ""
    val zoned = Instant.ofEpochSecond(epochSeconds).atZone(ZONE_SHANGHAI)
    val today = LocalDate.now(ZONE_SHANGHAI)
    return if (zoned.toLocalDate() == today) {
        zoned.format(TIME_FMT)
    } else {
        zoned.format(DATE_TIME_FMT)
    }
}

fun EastmoneyQuoteDiffItem.toStock(): Stock {
    val market = SecIdResolver.marketFromMktNum(f13, f12)
    val secId = "$f13.$f12"
    SecIdResolver.cache(f12, secId)
    val preClose = f18.asDoubleOrNaN()
    val price = f2.asDoubleOrNaN().let { if (it.isNaN()) preClose else it }
    val turnoverYuan = f6.asDoubleOrNaN()
    return Stock(
        symbol = f12,
        name = f14,
        market = market,
        currentPrice = if (price.isNaN()) 0.0 else price,
        changeAmount = f4.asDoubleOrNaN().let { if (it.isNaN()) 0.0 else it },
        changeRate = f3.asDoubleOrNaN().let { if (it.isNaN()) 0.0 else it },
        volume = f5.asLongOrZero(),
        turnover = if (turnoverYuan.isNaN()) 0.0 else turnoverYuan / 100_000_000.0,
        dataTime = formatEpochSeconds(f124.asLongOrZero()),
        secId = secId,
        openPrice = f17.asDoubleOrNaN(),
        highPrice = f15.asDoubleOrNaN(),
        lowPrice = f16.asDoubleOrNaN(),
        preClose = preClose,
        turnoverRate = f8.asDoubleOrNaN(),
        amplitude = f7.asDoubleOrNaN(),
        volumeRatio = f10.asDoubleOrNaN(),
        peRatio = f9.asDoubleOrNaN(),
        quoteEpochSeconds = f124.asLongOrZero()
    )
}

fun EastmoneyQuoteDiffItem.toMarketIndex(): MarketIndex {
    val preClose = f18.asDoubleOrNaN()
    val price = f2.asDoubleOrNaN().let { if (it.isNaN()) preClose else it }
    return MarketIndex(
        name = f14,
        code = f12,
        current = if (price.isNaN()) 0.0 else price,
        changeAmount = f4.asDoubleOrNaN().let { if (it.isNaN()) 0.0 else it },
        changeRate = f3.asDoubleOrNaN().let { if (it.isNaN()) 0.0 else it }
    )
}

fun JsonObject.toStockFromDetail(secId: String, marketHint: MarketType? = null): Stock? {
    val symbol = this["f57"].asStringOrEmpty()
    if (symbol.isBlank()) return null
    val mktNum = secId.substringBefore('.').toIntOrNull() ?: 0
    val market = marketHint ?: SecIdResolver.marketFromMktNum(mktNum, symbol)
    SecIdResolver.cache(symbol, secId)
    val preClose = this["f60"].asDoubleOrNaN()
    val price = this["f43"].asDoubleOrNaN().let { if (it.isNaN()) preClose else it }
    val turnoverYuan = this["f48"].asDoubleOrNaN()
    return Stock(
        symbol = symbol,
        name = this["f58"].asStringOrEmpty().ifBlank { symbol },
        market = market,
        currentPrice = if (price.isNaN()) 0.0 else price,
        changeAmount = this["f169"].asDoubleOrNaN().let { if (it.isNaN()) 0.0 else it },
        changeRate = this["f170"].asDoubleOrNaN().let { if (it.isNaN()) 0.0 else it },
        volume = this["f47"].asLongOrZero(),
        turnover = if (turnoverYuan.isNaN()) 0.0 else turnoverYuan / 100_000_000.0,
        dataTime = formatEpochSeconds(this["f86"].asLongOrZero()),
        secId = secId,
        openPrice = this["f46"].asDoubleOrNaN(),
        highPrice = this["f44"].asDoubleOrNaN(),
        lowPrice = this["f45"].asDoubleOrNaN(),
        preClose = preClose,
        turnoverRate = this["f168"].asDoubleOrNaN(),
        amplitude = this["f171"].asDoubleOrNaN(),
        volumeRatio = this["f50"].asDoubleOrNaN(),
        peRatio = this["f162"].asDoubleOrNaN(),
        upperLimit = this["f51"].asDoubleOrNaN(),
        lowerLimit = this["f52"].asDoubleOrNaN(),
        tradingStatusCode = this["f292"].asIntOrZero(),
        quoteEpochSeconds = this["f86"].asLongOrZero()
    )
}

/**
 * 解析分时 CSV 行：
 * 格式："2026-11-26 09:30,1470.00,1470.00,1470.00,1470.00,555,81585000.00,1470.000"
 * 注意：parts[1] 在 5 日分时首点可能为 0.00，当前分钟成交价取 parts[2]，均价取 parts[7]。
 */
fun parseTrendCsv(line: String): TrendPoint? {
    val parts = line.split(',')
    if (parts.size < 8) return null
    val price = parts[2].toDoubleOrNull() ?: return null
    val avgPrice = parts[7].toDoubleOrNull()?.takeIf { it > 0.0 } ?: price
    val volume = parts[5].toLongOrNull() ?: 0L
    return TrendPoint(
        time = parts[0].trim(),
        price = price,
        avgPrice = avgPrice,
        volume = volume
    )
}

/**
 * 解析 K 线 CSV 行（11 列）：
 * 格式："2026-11-26,1470.00,1461.15,1473.00,1456.00,31044,4547355855.00,1.15,-0.93,-13.69,0.25"
 * 列序：日期,开盘,收盘,最高,最低,成交量,成交额(元),振幅%,涨跌幅%,涨跌额,换手率%
 */
fun parseKlineCsv(line: String): CandleBar? {
    val parts = line.split(',')
    if (parts.size < 11) return null
    val open = parts[1].toDoubleOrNull() ?: return null
    val close = parts[2].toDoubleOrNull() ?: return null
    val high = parts[3].toDoubleOrNull() ?: return null
    val low = parts[4].toDoubleOrNull() ?: return null
    val volume = parts[5].toLongOrNull() ?: 0L
    val turnoverYi = (parts[6].toDoubleOrNull() ?: 0.0) / 100_000_000.0
    val amplitude = parts[7].toDoubleOrNull() ?: Double.NaN
    val changeRate = parts[8].toDoubleOrNull() ?: Double.NaN
    val changeAmount = parts[9].toDoubleOrNull() ?: Double.NaN
    val turnoverRate = parts[10].toDoubleOrNull() ?: Double.NaN
    return CandleBar(
        date = parts[0].trim(),
        open = open,
        high = high,
        low = low,
        close = close,
        volume = volume,
        turnover = turnoverYi,
        amplitude = amplitude,
        changeRate = changeRate,
        changeAmount = changeAmount,
        turnoverRate = turnoverRate
    )
}

private val SUPPORTED_SEARCH_MARKETS = setOf("0", "1", "116", "105", "106", "107")

fun EastmoneySuggestItem.toSearchCandidateOrNull(): StockSearchCandidate? {
    if (code.isBlank() || name.isBlank() || quoteId.isBlank()) return null
    if (mktNum !in SUPPORTED_SEARCH_MARKETS) return null
    val mktInt = mktNum.toIntOrNull() ?: return null
    val market = SecIdResolver.marketFromMktNum(mktInt, code)
    return StockSearchCandidate(
        symbol = code,
        name = name,
        secId = quoteId,
        market = market,
        securityTypeName = securityTypeName.ifBlank { market.displayName }
    )
}
