package com.atride.asm.server.market

import com.atride.asm.server.domain.DailyBar
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

@Serializable
data class StockQuoteDetail(
    val symbol: String,
    val name: String,
    val secId: String,
    val exchange: String,
    val currentPrice: Double,
    val openPrice: Double? = null,
    val highPrice: Double? = null,
    val lowPrice: Double? = null,
    val preClose: Double? = null,
    val upperLimit: Double? = null,
    val lowerLimit: Double? = null,
    val tradingStatusCode: Int = 0,
    val quoteEpochSeconds: Long = 0L,
    val volumeLots: Long = 0L
)

@Serializable
data class MarketCandidateStock(
    val symbol: String,
    val name: String,
    val secId: String,
    val board: String,
    val price: Double,
    val changeRatePct: Double,
    val amplitudePct: Double? = null,
    val turnoverRatePct: Double? = null,
    val turnoverYi: Double = 0.0,
    val volumeRatio: Double? = null,
    val peDynamic: Double? = null,
    val pb: Double? = null,
    val marketCapYi: Double? = null,
    val industry: String = ""
)

@Serializable
data class SectorSnapshot(
    val code: String,
    val name: String,
    val changeRatePct: Double,
    val turnoverYi: Double = 0.0,
    val upCount: Int = 0,
    val downCount: Int = 0,
    val leaderName: String = "",
    val leaderSymbol: String = ""
)

enum class MarketScreenSort(val fid: String, val po: Int, val label: String) {
    TURNOVER("f6", 1, "成交额由高到低"),
    MARKET_CAP("f20", 1, "总市值由高到低"),
    VOLUME_RATIO("f10", 1, "量比由高到低"),
    CHANGE_PCT_DESC("f3", 1, "涨幅由高到低"),
    CHANGE_PCT_ASC("f3", 0, "回调跌幅由深到浅"),
    TURNOVER_RATE("f8", 1, "换手率由高到低")
}

interface MarketDataGateway {
    suspend fun getStockQuote(symbol: String, secIdHint: String = ""): StockQuoteDetail?
    suspend fun getDailyBars(
        symbol: String,
        limit: Int = 260,
        fqt: Int = 0,
        secIdHint: String = ""
    ): List<DailyBar>
    suspend fun getBenchmarkBars(secId: String = "1.000300", limit: Int = 120): List<DailyBar>

    /**
     * 全市场沪深 A 股筛选（复用东方财富 clist/get 接口，默认空实现以便既有测试桩无需修改）。
     */
    suspend fun screenAShares(
        sortBy: MarketScreenSort = MarketScreenSort.TURNOVER,
        pageSize: Int = 80
    ): List<MarketCandidateStock> = emptyList()

    /**
     * 行业板块活跃度与涨跌排行（复用东方财富板块 clist/get 接口）。
     */
    suspend fun getTopSectors(limit: Int = 12): List<SectorSnapshot> = emptyList()
}

/**
 * 单次 AnalysisRun 内的短期数据缓存，避免 Agent 同一轮内重复拉取同一只股票的相同数据。
 */
class RunScopedMarketCache(
    private val delegate: MarketDataGateway
) : MarketDataGateway {

    private val quoteCache = ConcurrentHashMap<String, StockQuoteDetail>()
    private val barsCache = ConcurrentHashMap<String, List<DailyBar>>()
    private val benchmarkCache = ConcurrentHashMap<String, List<DailyBar>>()

    override suspend fun getStockQuote(symbol: String, secIdHint: String): StockQuoteDetail? {
        val key = "$symbol|$secIdHint"
        quoteCache[key]?.let { return it }
        val fetched = delegate.getStockQuote(symbol, secIdHint)
        if (fetched != null) quoteCache[key] = fetched
        return fetched
    }

    override suspend fun getDailyBars(
        symbol: String,
        limit: Int,
        fqt: Int,
        secIdHint: String
    ): List<DailyBar> {
        val key = "$symbol|$fqt|$secIdHint"
        barsCache[key]?.let { cached ->
            if (cached.size >= limit) return cached.takeLast(limit)
        }
        val fetched = delegate.getDailyBars(symbol, maxOf(limit, 260), fqt, secIdHint)
        if (fetched.isNotEmpty()) {
            barsCache[key] = fetched
        }
        return fetched.takeLast(limit)
    }

    override suspend fun getBenchmarkBars(secId: String, limit: Int): List<DailyBar> {
        benchmarkCache[secId]?.let { cached ->
            if (cached.size >= limit) return cached.takeLast(limit)
        }
        val fetched = delegate.getBenchmarkBars(secId, maxOf(limit, 120))
        if (fetched.isNotEmpty()) {
            benchmarkCache[secId] = fetched
        }
        return fetched.takeLast(limit)
    }
}

/**
 * 复用 Android 端已验证的东方财富公共 JSON 接口：
 * - 单股报价详情 `stock/get`（含 f51 涨停价、f52 跌停价、f292 交易状态、f86 时间戳）
 * - 日 K 线 `kline/get`（显式支持 fqt=0 原始未复权 与 fqt=1 前复权）
 * - 沪深 300 基准 `1.000300`
 */
class EastmoneyMarketGateway(
    private val httpClient: HttpClient = createDefaultHttpClient()
) : MarketDataGateway {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    override suspend fun getStockQuote(symbol: String, secIdHint: String): StockQuoteDetail? {
        for (secId in candidateSecIds(symbol, secIdHint)) {
            val raw = getWithRetry(URL_STOCK_GET) {
                parameter("fltt", 2)
                parameter("invt", 2)
                parameter("fields", "f43,f44,f45,f46,f47,f48,f51,f52,f57,f58,f60,f86,f292")
                parameter("secid", secId)
            }
            val parsed = runCatching { json.decodeFromString<StockGetEnvelope>(raw) }.getOrNull()
            val obj = parsed?.data ?: continue
            val code = obj["f57"].asStringOrEmpty()
            if (code.isBlank()) continue
            val preClose = obj["f60"].asDoubleOrNull()
            val price = obj["f43"].asDoubleOrNull() ?: preClose ?: 0.0
            return StockQuoteDetail(
                symbol = code,
                name = obj["f58"].asStringOrEmpty().ifBlank { code },
                secId = secId,
                exchange = exchangeFromSecId(secId, code),
                currentPrice = price,
                openPrice = obj["f46"].asDoubleOrNull(),
                highPrice = obj["f44"].asDoubleOrNull(),
                lowPrice = obj["f45"].asDoubleOrNull(),
                preClose = preClose,
                upperLimit = obj["f51"].asDoubleOrNull()?.takeIf { it > 0.0 },
                lowerLimit = obj["f52"].asDoubleOrNull()?.takeIf { it > 0.0 },
                tradingStatusCode = obj["f292"].asIntOrZero(),
                quoteEpochSeconds = obj["f86"].asLongOrZero(),
                volumeLots = obj["f47"].asLongOrZero()
            )
        }
        return null
    }

    override suspend fun getDailyBars(
        symbol: String,
        limit: Int,
        fqt: Int,
        secIdHint: String
    ): List<DailyBar> {
        for (secId in candidateSecIds(symbol, secIdHint)) {
            val bars = fetchKlineBySecId(secId = secId, limit = limit, fqt = fqt)
            if (bars.isNotEmpty()) return bars
        }
        return emptyList()
    }

    override suspend fun getBenchmarkBars(secId: String, limit: Int): List<DailyBar> =
        fetchKlineBySecId(secId = secId, limit = limit, fqt = 0)

    override suspend fun screenAShares(
        sortBy: MarketScreenSort,
        pageSize: Int
    ): List<MarketCandidateStock> {
        val raw = getWithRetry(URL_MARKET_CLIST) {
            parameter("pn", 1)
            parameter("pz", pageSize.coerceIn(10, 120))
            parameter("po", sortBy.po)
            parameter("np", 1)
            parameter("fltt", 2)
            parameter("invt", 2)
            parameter("fid", sortBy.fid)
            parameter("fs", "m:0+t:6,m:0+t:80,m:1+t:2,m:1+t:23")
            parameter("fields", "f2,f3,f5,f6,f7,f8,f9,f10,f12,f13,f14,f20,f23,f100")
        }
        val parsed = runCatching { json.decodeFromString<ClistEnvelope>(raw) }.getOrNull()
        return parsed?.data?.diff.orEmpty().mapNotNull { obj ->
            val symbol = obj["f12"].asStringOrEmpty().trim()
            val name = obj["f14"].asStringOrEmpty().trim()
            val price = obj["f2"].asDoubleOrNull() ?: return@mapNotNull null
            if (symbol.length != 6 || price <= 0.0 || name.isBlank()) return@mapNotNull null
            val marketNum = obj["f13"].asIntOrZero()
            val secId = "$marketNum.$symbol"
            val board = when {
                symbol.startsWith("688") || symbol.startsWith("689") -> "STAR"
                symbol.startsWith("300") || symbol.startsWith("301") -> "CHINEXT"
                else -> "MAIN_BOARD"
            }
            val turnoverYuan = obj["f6"].asDoubleOrNull() ?: 0.0
            val marketCapYuan = obj["f20"].asDoubleOrNull()
            MarketCandidateStock(
                symbol = symbol,
                name = name,
                secId = secId,
                board = board,
                price = price,
                changeRatePct = obj["f3"].asDoubleOrNull() ?: 0.0,
                amplitudePct = obj["f7"].asDoubleOrNull(),
                turnoverRatePct = obj["f8"].asDoubleOrNull(),
                turnoverYi = kotlin.math.round((turnoverYuan / 100_000_000.0) * 100.0) / 100.0,
                volumeRatio = obj["f10"].asDoubleOrNull(),
                peDynamic = obj["f9"].asDoubleOrNull(),
                pb = obj["f23"].asDoubleOrNull(),
                marketCapYi = marketCapYuan?.let { kotlin.math.round((it / 100_000_000.0) * 10.0) / 10.0 },
                industry = obj["f100"].asStringOrEmpty()
            )
        }
    }

    override suspend fun getTopSectors(limit: Int): List<SectorSnapshot> {
        val raw = getWithRetry(URL_MARKET_CLIST) {
            parameter("pn", 1)
            parameter("pz", limit.coerceIn(5, 30))
            parameter("po", 1)
            parameter("np", 1)
            parameter("fltt", 2)
            parameter("invt", 2)
            parameter("fid", "f3")
            parameter("fs", "m:90+t:2+f:!50")
            parameter("fields", "f3,f6,f12,f14,f104,f105,f128,f140")
        }
        val parsed = runCatching { json.decodeFromString<ClistEnvelope>(raw) }.getOrNull()
        return parsed?.data?.diff.orEmpty().mapNotNull { obj ->
            val code = obj["f12"].asStringOrEmpty().trim()
            val name = obj["f14"].asStringOrEmpty().trim()
            if (code.isBlank() || name.isBlank()) return@mapNotNull null
            val turnoverYuan = obj["f6"].asDoubleOrNull() ?: 0.0
            SectorSnapshot(
                code = code,
                name = name,
                changeRatePct = obj["f3"].asDoubleOrNull() ?: 0.0,
                turnoverYi = kotlin.math.round((turnoverYuan / 100_000_000.0) * 10.0) / 10.0,
                upCount = obj["f104"].asIntOrZero(),
                downCount = obj["f105"].asIntOrZero(),
                leaderName = obj["f128"].asStringOrEmpty(),
                leaderSymbol = obj["f140"].asStringOrEmpty()
            )
        }
    }

    private suspend fun fetchKlineBySecId(secId: String, limit: Int, fqt: Int): List<DailyBar> {
        val raw = getWithRetry(URL_KLINE) {
            parameter("fields1", "f1,f2,f3,f4,f5,f6")
            parameter("fields2", "f51,f52,f53,f54,f55,f56,f57,f58,f59,f60,f61")
            parameter("klt", 101)
            parameter("fqt", fqt)
            parameter("end", "20500101")
            parameter("lmt", limit.coerceIn(1, 500))
            parameter("secid", secId)
        }
        val parsed = runCatching { json.decodeFromString<KlineEnvelope>(raw) }.getOrNull()
        return parsed?.data?.klines.orEmpty().mapNotNull(::parseKlineCsv)
    }

    private suspend fun getWithRetry(
        url: String,
        maxAttempts: Int = 2,
        configure: io.ktor.client.request.HttpRequestBuilder.() -> Unit
    ): String {
        var lastErr: Exception? = null
        repeat(maxAttempts) { attempt ->
            try {
                return httpClient.get(url, configure).bodyAsText()
            } catch (e: Exception) {
                lastErr = e
                if (attempt + 1 < maxAttempts) delay(300L)
            }
        }
        throw lastErr ?: IllegalStateException("东财接口请求失败")
    }

    private fun parseKlineCsv(line: String): DailyBar? {
        val parts = line.split(',')
        if (parts.size < 11) return null
        val open = parts[1].toDoubleOrNull() ?: return null
        val close = parts[2].toDoubleOrNull() ?: return null
        val high = parts[3].toDoubleOrNull() ?: return null
        val low = parts[4].toDoubleOrNull() ?: return null
        val volume = parts[5].toLongOrNull() ?: 0L
        val turnoverYi = (parts[6].toDoubleOrNull() ?: 0.0) / 100_000_000.0
        return DailyBar(
            date = parts[0].trim(),
            open = open,
            high = high,
            low = low,
            close = close,
            volume = volume,
            turnoverYi = turnoverYi,
            amplitudePct = parts[7].toDoubleOrNull(),
            changeRatePct = parts[8].toDoubleOrNull(),
            changeAmount = parts[9].toDoubleOrNull(),
            turnoverRatePct = parts[10].toDoubleOrNull()
        )
    }

    private fun candidateSecIds(symbol: String, secIdHint: String): List<String> = buildList {
        if (secIdHint.contains('.')) add(secIdHint)
        val clean = symbol.trim()
        when {
            clean.startsWith("6") -> add("1.$clean")
            clean.startsWith("0") || clean.startsWith("3") -> add("0.$clean")
            else -> {
                add("1.$clean")
                add("0.$clean")
            }
        }
    }.distinct()

    private fun exchangeFromSecId(secId: String, symbol: String): String = when {
        secId.startsWith("1.") || symbol.startsWith("6") -> "SSE"
        secId.startsWith("0.") || symbol.startsWith("0") || symbol.startsWith("3") -> "SZSE"
        else -> "CN_A"
    }

    @Serializable
    private data class StockGetEnvelope(val rc: Int = -1, val data: JsonObject? = null)

    @Serializable
    private data class KlineEnvelope(val rc: Int = -1, val data: KlineData? = null)

    @Serializable
    private data class KlineData(val code: String = "", val name: String = "", val klines: List<String> = emptyList())

    @Serializable
    private data class ClistEnvelope(val rc: Int = -1, val data: ClistData? = null)

    @Serializable
    private data class ClistData(val total: Int = 0, val diff: List<JsonObject> = emptyList())

    private fun JsonElement?.asDoubleOrNull(): Double? {
        val p = this as? JsonPrimitive ?: return null
        return p.doubleOrNull ?: p.content.toDoubleOrNull()
    }

    private fun JsonElement?.asIntOrZero(): Int {
        val p = this as? JsonPrimitive ?: return 0
        return p.intOrNull ?: p.doubleOrNull?.toInt() ?: 0
    }

    private fun JsonElement?.asLongOrZero(): Long {
        val p = this as? JsonPrimitive ?: return 0L
        return p.longOrNull ?: p.doubleOrNull?.toLong() ?: 0L
    }

    private fun JsonElement?.asStringOrEmpty(): String = (this as? JsonPrimitive)?.content.orEmpty()

    companion object {
        private const val URL_STOCK_GET = "https://push2.eastmoney.com/api/qt/stock/get"
        private const val URL_KLINE = "https://push2his.eastmoney.com/api/qt/stock/kline/get"
        private const val URL_MARKET_CLIST = "https://push2.eastmoney.com/api/qt/clist/get"

        fun createDefaultHttpClient(): HttpClient = HttpClient(OkHttp) {
            engine {
                config {
                    connectTimeout(12, TimeUnit.SECONDS)
                    readTimeout(20, TimeUnit.SECONDS)
                    writeTimeout(20, TimeUnit.SECONDS)
                    retryOnConnectionFailure(true)
                }
            }
            install(HttpTimeout) {
                connectTimeoutMillis = 12_000
                requestTimeoutMillis = 20_000
                socketTimeoutMillis = 20_000
            }
            defaultRequest {
                header(HttpHeaders.UserAgent, "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                header(HttpHeaders.Referrer, "https://quote.eastmoney.com/")
                header(HttpHeaders.Accept, ContentType.Application.Json.toString())
            }
        }
    }
}
