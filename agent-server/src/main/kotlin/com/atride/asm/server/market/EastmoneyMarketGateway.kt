package com.atride.asm.server.market

import com.atride.asm.server.domain.DailyBar
import com.atride.asm.server.storage.MarketBarCacheStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import org.slf4j.LoggerFactory
import java.nio.charset.Charset
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.round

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
    VOLUME_RATIO("f10", 1, "量比/活跃度由高到低"),
    CHANGE_PCT_DESC("f3", 1, "涨幅由高到低"),
    CHANGE_PCT_ASC("f3", 0, "回调跌幅由深到浅"),
    TURNOVER_RATE("f8", 1, "换手率由高到低"),
    PE_ASC("f9", 0, "低市盈率由低到高"),
    RANDOM("f6", 1, "全市场分层随机")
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
     * 全市场沪深 A 股筛选（单页快捷接口）。
     */
    suspend fun screenAShares(
        sortBy: MarketScreenSort = MarketScreenSort.TURNOVER,
        pageSize: Int = 80
    ): List<MarketCandidateStock> = emptyList()

    /**
     * 获取全市场活跃沪深 A 股快照池（带服务端 10 分钟共享缓存，供多策略 Arena 无重复抓取复用）。
     */
    suspend fun fetchActiveAShareUniverse(
        minTurnoverYi: Double = 0.5,
        forceRefresh: Boolean = false
    ): List<MarketCandidateStock> = screenAShares(MarketScreenSort.TURNOVER, pageSize = 100)

    /**
     * 行业板块活跃度与涨跌排行。
     */
    suspend fun getTopSectors(limit: Int = 12): List<SectorSnapshot> = emptyList()
}

/**
 * 单次 AnalysisRun 内的两级行情缓存（内存 RunScoped + 可选持久化 H2 MarketBarCacheStore）：
 * - 同一轮内重复调用直接 0ms 命中内存；
 * - 跨策略 / 次日复查持仓 / 历史回放时复用本地 H2 已收盘日线表，避免重复走网络拉取。
 */
class RunScopedMarketCache(
    private val delegate: MarketDataGateway,
    private val barCacheStore: MarketBarCacheStore? = null,
    private val closedTargetDate: String? = null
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
        val fetched = if (barCacheStore != null && !closedTargetDate.isNullOrBlank()) {
            barCacheStore.getClosedDailyBars(
                symbol = symbol,
                targetClosedDate = closedTargetDate,
                limit = limit,
                fqt = fqt,
                secIdHint = secIdHint,
                gateway = delegate
            ).bars
        } else {
            delegate.getDailyBars(symbol, maxOf(limit, 260), fqt, secIdHint)
        }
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

    override suspend fun screenAShares(
        sortBy: MarketScreenSort,
        pageSize: Int
    ): List<MarketCandidateStock> = delegate.screenAShares(sortBy, pageSize)

    override suspend fun fetchActiveAShareUniverse(
        minTurnoverYi: Double,
        forceRefresh: Boolean
    ): List<MarketCandidateStock> = delegate.fetchActiveAShareUniverse(minTurnoverYi, forceRefresh)

    override suspend fun getTopSectors(limit: Int): List<SectorSnapshot> = delegate.getTopSectors(limit)
}

/**
 * 多源高可用 A 股行情网关（腾讯财经 + 新浪财经主源 / 东方财富备用回退）：
 * - 规避东财 push2 / push2his 周期性 TLS 重协商断流（unexpected end of stream）；
 * - 严格保持 100% 真实市场数据语义（未复权 fqt=0 / 前复权 fqt=1 / 涨跌停价 / 成交手数 / 沪深300 基准）。
 */
class EastmoneyMarketGateway(
    private val httpClient: HttpClient = createDefaultHttpClient()
) : MarketDataGateway {

    private val logger = LoggerFactory.getLogger(EastmoneyMarketGateway::class.java)
    private val universeMutex = Mutex()

    private data class CachedUniverse(
        val fetchedAtMs: Long,
        val stocks: List<MarketCandidateStock>
    )

    @Volatile
    private var cachedUniverse: CachedUniverse? = null

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    override suspend fun getStockQuote(symbol: String, secIdHint: String): StockQuoteDetail? {
        // 1. 主源：腾讯财经实时五档/涨跌停报价（毫秒级响应，带断流短连接重试）
        for (secId in candidateSecIds(symbol, secIdHint)) {
            val tCode = secIdToTencentCode(secId) ?: continue
            repeat(2) { attempt ->
                val tQuote = runCatching {
                    val bytes = httpClient.get("$URL_TENCENT_QT=$tCode") {
                        header(HttpHeaders.Referrer, "https://gu.qq.com/")
                        if (attempt > 0) header(HttpHeaders.Connection, "close")
                    }.bodyAsBytes()
                    val text = String(bytes, GB18030)
                    parseTencentQuotePayload(text, tCode, secId)
                }.getOrNull()
                if (tQuote != null) return tQuote
                if (attempt == 0) delay(150L)
            }
        }

        // 2. 二源：新浪财经实时盘口（独立 CDN，与腾讯/东财完全隔离）
        for (secId in candidateSecIds(symbol, secIdHint)) {
            val sCode = secIdToTencentCode(secId) ?: continue
            val sQuote = runCatching {
                val bytes = httpClient.get("$URL_SINA_QUOTE$sCode") {
                    header(HttpHeaders.Referrer, "https://finance.sina.com.cn/")
                    header(HttpHeaders.Connection, "close")
                }.bodyAsBytes()
                val text = String(bytes, GB18030)
                parseSinaQuotePayload(text, sCode, secId)
            }.getOrNull()
            if (sQuote != null) return sQuote
        }

        // 3. 备用源：东方财富 stock/get（单次短连接兜底）
        for (secId in candidateSecIds(symbol, secIdHint)) {
            val raw = runCatching {
                getWithRetry(URL_STOCK_GET, maxAttempts = 1) {
                    header(HttpHeaders.Referrer, "https://quote.eastmoney.com/")
                    header(HttpHeaders.Connection, "close")
                    parameter("fltt", 2)
                    parameter("invt", 2)
                    parameter("fields", "f43,f44,f45,f46,f47,f48,f51,f52,f57,f58,f60,f86,f292")
                    parameter("secid", secId)
                }
            }.getOrNull() ?: continue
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
            val bars = fetchKlineBySecId(secId = secId, limit = limit, fqt = fqt, isIndex = false)
            if (bars.isNotEmpty()) {
                return maybeAppendTodaySettledCloseBar(
                    bars = bars,
                    symbol = symbol,
                    secId = secId,
                    fqt = fqt
                )
            }
        }
        return emptyList()
    }

    /**
     * 盘后 15:00–16:00 窗口内，部分日 K 线接口（如新浪日 K）当日收盘柱可能延迟 20~30 分钟才入库；
     * 若返回的不复权日 K 尚停留在前一交易日，但实时盘口（腾讯 qt / 新浪 hq）已经拿到当日 15:00 后的真实收盘 OHLCV，
     * 则将这份官方已收盘盘口精准补齐为当日 DailyBar，避免 15:05–15:30 误判数据缺失。
     */
    private suspend fun maybeAppendTodaySettledCloseBar(
        bars: List<DailyBar>,
        symbol: String,
        secId: String,
        fqt: Int
    ): List<DailyBar> {
        if (fqt != 0 || bars.isEmpty()) return bars
        val nowSh = ZonedDateTime.now(SHANGHAI_ZONE)
        val today = nowSh.toLocalDate()
        if (!com.atride.asm.server.domain.AShareTradingCalendar.isTradingDay(today)) return bars
        if (nowSh.toLocalTime().isBefore(LocalTime.of(15, 0))) return bars
        val todayStr = today.toString()
        if (bars.last().date >= todayStr) return bars

        val quote = runCatching { getStockQuote(symbol, secId) }.getOrNull() ?: return bars
        val settled = buildSettledCloseBarFromQuote(
            quote = quote,
            expectedTradeDate = todayStr,
            prevCloseFallback = bars.last().close
        ) ?: return bars
        return bars + settled
    }

    override suspend fun getBenchmarkBars(secId: String, limit: Int): List<DailyBar> =
        fetchKlineBySecId(secId = secId, limit = limit, fqt = 0, isIndex = true)

    override suspend fun screenAShares(
        sortBy: MarketScreenSort,
        pageSize: Int
    ): List<MarketCandidateStock> {
        val safeSize = pageSize.coerceIn(10, 100)

        // 1. 优先新浪财经全市场 A 股排行接口（UTF-8 JSON，稳定快速）
        val sinaResult = runCatching {
            val (sinaSort, asc) = when (sortBy) {
                MarketScreenSort.TURNOVER, MarketScreenSort.RANDOM -> "amount" to 0
                MarketScreenSort.MARKET_CAP -> "mktcap" to 0
                MarketScreenSort.VOLUME_RATIO -> "turnoverratio" to 0
                MarketScreenSort.CHANGE_PCT_DESC -> "changepercent" to 0
                MarketScreenSort.CHANGE_PCT_ASC -> "changepercent" to 1
                MarketScreenSort.TURNOVER_RATE -> "turnoverratio" to 0
                MarketScreenSort.PE_ASC -> "per" to 1
            }
            fetchSinaRankPage(page = 1, sort = sinaSort, asc = asc, num = safeSize)
        }.getOrNull()
        if (!sinaResult.isNullOrEmpty()) return sinaResult

        // 2. 备用源：东方财富 clist/get
        return fetchEastmoneyRankPage(page = 1, sortBy = sortBy, pageSize = safeSize)
    }

    /**
     * 拉取全市场活跃沪深 A 股快照池（约 1500~3500 只，覆盖成交额 >= minTurnoverYi 亿的全部主/创/科活跃股 + 当日涨跌前排）：
     * - 使用单飞 Mutex + 10 分钟内存缓存：多策略 Arena 同时启动时只拉 1 次全市场，零重复流量；
     * - 以 4 路并发分页温和扫取新浪行情（每批 4 页间隔 50ms），通常 3~5 秒完成；失败自动回退东财。
     */
    override suspend fun fetchActiveAShareUniverse(
        minTurnoverYi: Double,
        forceRefresh: Boolean
    ): List<MarketCandidateStock> {
        val nowMs = System.currentTimeMillis()
        if (!forceRefresh) {
            cachedUniverse?.takeIf {
                it.stocks.isNotEmpty() && (nowMs - it.fetchedAtMs) < UNIVERSE_CACHE_TTL_MS
            }?.let { return it.stocks }
        }

        return universeMutex.withLock {
            val lockedNow = System.currentTimeMillis()
            if (!forceRefresh) {
                cachedUniverse?.takeIf {
                    it.stocks.isNotEmpty() && (lockedNow - it.fetchedAtMs) < UNIVERSE_CACHE_TTL_MS
                }?.let { return@withLock it.stocks }
            }

            val t0 = System.currentTimeMillis()
            val safeMinTurnover = minTurnoverYi.coerceIn(0.1, 5.0)
            val merged = LinkedHashMap<String, MarketCandidateStock>(4096)

            // 1. 新浪分页扫全市场活跃成交额榜（至少扫前 15 页=1500只兼容早盘低成交期，最多 35 页=3500只覆盖至 ~0.5 亿）
            var page = 1
            var consecutiveFailures = 0
            while (page <= MAX_UNIVERSE_SINA_PAGES) {
                val batchEnd = (page + UNIVERSE_BATCH_CONCURRENCY - 1).coerceAtMost(MAX_UNIVERSE_SINA_PAGES)
                val pages = (page..batchEnd).toList()
                val batchResults = coroutineScope {
                    pages.map { p ->
                        async {
                            runCatching {
                                fetchSinaRankPage(page = p, sort = "amount", asc = 0, num = 100)
                            }.getOrNull()
                        }
                    }.awaitAll()
                }

                var anySucceeded = false
                var reachedMarketEnd = false
                var lowestTurnover = Double.MAX_VALUE

                for (rows in batchResults) {
                    if (rows == null) continue
                    anySucceeded = true
                    if (rows.size < 90) {
                        reachedMarketEnd = true
                    }
                    for (stock in rows) {
                        merged.putIfAbsent(stock.symbol, stock)
                        if (stock.turnoverYi < lowestTurnover) {
                            lowestTurnover = stock.turnoverYi
                        }
                    }
                }

                if (!anySucceeded) {
                    consecutiveFailures++
                    if (consecutiveFailures >= 2) break
                } else {
                    consecutiveFailures = 0
                }

                if (reachedMarketEnd) break
                if (batchEnd >= MIN_UNIVERSE_SINA_PAGES && lowestTurnover < safeMinTurnover) break

                page = batchEnd + 1
                if (page <= MAX_UNIVERSE_SINA_PAGES) {
                    delay(50L)
                }
            }

            // 2. 额外并入当日涨幅前 100 与跌幅前 100（确保盘中突发异动中小盘也在全池内）
            if (merged.isNotEmpty()) {
                val extra = coroutineScope {
                    listOf(
                        async { runCatching { fetchSinaRankPage(1, "changepercent", 0, 100) }.getOrDefault(emptyList()) },
                        async { runCatching { fetchSinaRankPage(1, "changepercent", 1, 100) }.getOrDefault(emptyList()) }
                    ).awaitAll()
                }
                for (rows in extra) {
                    for (stock in rows) {
                        merged.putIfAbsent(stock.symbol, stock)
                    }
                }
            }

            // 3. 若新浪异常导致全池不足 100 只，回退东方财富分页抓取
            if (merged.size < 100) {
                for (p in 1..5) {
                    val emRows = runCatching {
                        fetchEastmoneyRankPage(page = p, sortBy = MarketScreenSort.TURNOVER, pageSize = 100)
                    }.getOrDefault(emptyList())
                    if (emRows.isEmpty()) break
                    emRows.forEach { merged.putIfAbsent(it.symbol, it) }
                }
                listOf(MarketScreenSort.CHANGE_PCT_DESC, MarketScreenSort.CHANGE_PCT_ASC).forEach { s ->
                    runCatching { fetchEastmoneyRankPage(page = 1, sortBy = s, pageSize = 100) }
                        .getOrDefault(emptyList())
                        .forEach { merged.putIfAbsent(it.symbol, it) }
                }
            }

            val result = merged.values.toList()
            val elapsedMs = (System.currentTimeMillis() - t0).coerceAtLeast(0L)
            if (result.isNotEmpty()) {
                cachedUniverse = CachedUniverse(fetchedAtMs = System.currentTimeMillis(), stocks = result)
                val minAmt = result.minOfOrNull { it.turnoverYi } ?: 0.0
                logger.info("全市场活跃 A 股池刷新完成：共 {} 只（耗时 {}ms，最低成交额 {} 亿）", result.size, elapsedMs, minAmt)
            } else {
                // 若本次全源失败但有旧缓存，宁可降级返回旧缓存也不抛空
                cachedUniverse?.stocks?.takeIf { it.isNotEmpty() }?.let { stale ->
                    logger.warn("全市场快照刷新失败，降级复用上次缓存（{} 只）", stale.size)
                    return@withLock stale
                }
            }
            result
        }
    }

    private suspend fun fetchSinaRankPage(
        page: Int,
        sort: String,
        asc: Int,
        num: Int
    ): List<MarketCandidateStock> {
        val raw = getWithRetry(URL_SINA_RANK, maxAttempts = 2) {
            header(HttpHeaders.Referrer, "https://vip.stock.finance.sina.com.cn/")
            parameter("page", page)
            parameter("num", num)
            parameter("sort", sort)
            parameter("asc", asc)
            parameter("node", "hs_a")
        }
        return parseSinaMarketRankPayload(raw)
    }

    private suspend fun fetchEastmoneyRankPage(
        page: Int,
        sortBy: MarketScreenSort,
        pageSize: Int
    ): List<MarketCandidateStock> {
        val raw = getWithRetry(URL_MARKET_CLIST, maxAttempts = 1) {
            header(HttpHeaders.Referrer, "https://quote.eastmoney.com/")
            header(HttpHeaders.Connection, "close")
            parameter("pn", page)
            parameter("pz", pageSize)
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
                turnoverYi = round((turnoverYuan / 100_000_000.0) * 100.0) / 100.0,
                volumeRatio = obj["f10"].asDoubleOrNull(),
                peDynamic = obj["f9"].asDoubleOrNull(),
                pb = obj["f23"].asDoubleOrNull(),
                marketCapYi = marketCapYuan?.let { round((it / 100_000_000.0) * 10.0) / 10.0 },
                industry = obj["f100"].asStringOrEmpty()
            )
        }
    }

    override suspend fun getTopSectors(limit: Int): List<SectorSnapshot> {
        val safeLimit = limit.coerceIn(5, 30)

        // 1. 优先新浪财经行业板块行情接口
        val sinaSectors = runCatching {
            val bytes = httpClient.get(URL_SINA_SECTORS) {
                header(HttpHeaders.Referrer, "https://vip.stock.finance.sina.com.cn/")
            }.bodyAsBytes()
            val text = String(bytes, GB18030)
            parseSinaSectorsPayload(text, safeLimit)
        }.getOrNull()
        if (!sinaSectors.isNullOrEmpty()) return sinaSectors

        // 2. 备用源：东方财富板块 clist/get
        val raw = getWithRetry(URL_MARKET_CLIST, maxAttempts = 1) {
            header(HttpHeaders.Referrer, "https://quote.eastmoney.com/")
            header(HttpHeaders.Connection, "close")
            parameter("pn", 1)
            parameter("pz", safeLimit)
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
                turnoverYi = round((turnoverYuan / 100_000_000.0) * 10.0) / 10.0,
                upCount = obj["f104"].asIntOrZero(),
                downCount = obj["f105"].asIntOrZero(),
                leaderName = obj["f128"].asStringOrEmpty(),
                leaderSymbol = obj["f140"].asStringOrEmpty()
            )
        }
    }

    private suspend fun fetchKlineBySecId(
        secId: String,
        limit: Int,
        fqt: Int,
        isIndex: Boolean
    ): List<DailyBar> {
        val safeLimit = limit.coerceIn(1, 500)
        val errors = mutableListOf<String>()

        // 1. 主源：腾讯财经历史日 K 线
        //    - 不复权(fqt=0)与指数直连 kline/kline（无多余逗号，盘后 15:00 立即含当日收盘柱）
        //    - 复权(fqt=1/2)优先 proxy.finance.qq.com/newfqkline，异常再试 web.ifzq.gtimg.cn/fqkline
        val tencentCode = secIdToTencentCode(secId)
        if (tencentCode != null) {
            val fqPrefix = when {
                isIndex -> ""
                fqt == 1 -> "qfq"
                fqt == 2 -> "hfq"
                else -> ""
            }
            val tencentAttempts: List<Pair<String, String>> = if (isIndex || fqPrefix.isEmpty()) {
                listOf(
                    URL_TENCENT_INDEX_KLINE to "$tencentCode,day,,,$safeLimit",
                    URL_TENCENT_NEW_FQKLINE to "$tencentCode,day,,,$safeLimit,"
                )
            } else {
                listOf(
                    URL_TENCENT_NEW_FQKLINE to "$tencentCode,day,,,$safeLimit,$fqPrefix",
                    URL_TENCENT_FQKLINE to "$tencentCode,day,,,$safeLimit,$fqPrefix"
                )
            }
            for ((url, paramValue) in tencentAttempts) {
                try {
                    val raw = getWithRetry(url, maxAttempts = 2) {
                        header(HttpHeaders.Referrer, "https://gu.qq.com/")
                        parameter("param", paramValue)
                    }
                    val bars = parseTencentDailyBarsPayload(
                        rawJson = raw,
                        tencentCode = tencentCode,
                        fqPrefix = fqPrefix
                    )
                    if (bars.isNotEmpty()) return bars
                } catch (e: Exception) {
                    errors += "腾讯:${e.message ?: e::class.simpleName}"
                }
            }

            // 2. 二源：新浪财经历史日 K 线（完全独立线路，不依赖东财 push2his）
            try {
                val sinaRaw = getWithRetry(URL_SINA_KLINE) {
                    header(HttpHeaders.Referrer, "https://finance.sina.com.cn/")
                    header(HttpHeaders.Connection, "close")
                    parameter("symbol", tencentCode)
                    parameter("scale", 240)
                    parameter("ma", "no")
                    parameter("datalen", safeLimit)
                }
                val sinaBars = parseSinaDailyBarsPayload(sinaRaw)
                if (sinaBars.isNotEmpty()) return sinaBars
                errors += "新浪日K返回空"
            } catch (e: Exception) {
                errors += "新浪:${e.message ?: e::class.simpleName}"
            }
        }

        // 3. 备用源：东方财富 push2his（显式短连接，单次尝试兜底）
        try {
            val raw = getWithRetry(URL_KLINE, maxAttempts = 1) {
                header(HttpHeaders.Referrer, "https://quote.eastmoney.com/")
                header(HttpHeaders.Connection, "close")
                parameter("fields1", "f1,f2,f3,f4,f5,f6")
                parameter("fields2", "f51,f52,f53,f54,f55,f56,f57,f58,f59,f60,f61")
                parameter("klt", 101)
                parameter("fqt", fqt)
                parameter("end", "20500101")
                parameter("lmt", safeLimit)
                parameter("secid", secId)
            }
            val parsed = runCatching { json.decodeFromString<KlineEnvelope>(raw) }.getOrNull()
            val bars = parsed?.data?.klines.orEmpty().mapNotNull(::parseKlineCsv)
            if (bars.isNotEmpty()) return bars
        } catch (e: Exception) {
            errors += "东财:${e.message ?: e::class.simpleName}"
        }

        if (errors.isNotEmpty()) {
            throw IllegalStateException("日K三源均异常(${errors.distinct().joinToString(" | ")})")
        }
        return emptyList()
    }

    private suspend fun getWithRetry(
        url: String,
        maxAttempts: Int = 2,
        configure: io.ktor.client.request.HttpRequestBuilder.() -> Unit
    ): String {
        var lastErr: Exception? = null
        repeat(maxAttempts) { attempt ->
            try {
                return httpClient.get(url) {
                    configure()
                    if (attempt > 0) header(HttpHeaders.Connection, "close")
                }.bodyAsText()
            } catch (e: Exception) {
                lastErr = e
                if (attempt + 1 < maxAttempts) delay(200L)
            }
        }
        throw lastErr ?: IllegalStateException("行情接口请求失败")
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
        private val GB18030: Charset = Charset.forName("GB18030")
        private const val UNIVERSE_CACHE_TTL_MS = 10 * 60 * 1000L
        private const val MIN_UNIVERSE_SINA_PAGES = 15
        private const val MAX_UNIVERSE_SINA_PAGES = 35
        private const val UNIVERSE_BATCH_CONCURRENCY = 4
        private const val URL_STOCK_GET = "https://push2.eastmoney.com/api/qt/stock/get"
        private const val URL_KLINE = "https://push2his.eastmoney.com/api/qt/stock/kline/get"
        private const val URL_MARKET_CLIST = "https://push2.eastmoney.com/api/qt/clist/get"

        private const val URL_TENCENT_QT = "https://qt.gtimg.cn/q"
        private const val URL_TENCENT_FQKLINE = "https://web.ifzq.gtimg.cn/appstock/app/fqkline/get"
        private const val URL_TENCENT_NEW_FQKLINE = "https://proxy.finance.qq.com/ifzqgtimg/appstock/app/newfqkline/get"
        private const val URL_TENCENT_INDEX_KLINE = "https://web.ifzq.gtimg.cn/appstock/app/kline/kline"
        private const val URL_SINA_QUOTE = "https://hq.sinajs.cn/list="
        private const val URL_SINA_KLINE = "https://money.finance.sina.com.cn/quotes_service/api/json_v2.php/CN_MarketData.getKLineData"
        private const val URL_SINA_RANK = "https://vip.stock.finance.sina.com.cn/quotes_service/api/json_v2.php/Market_Center.getHQNodeData"
        private const val URL_SINA_SECTORS = "https://vip.stock.finance.sina.com.cn/q/view/newSinaHy.php"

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
                header(
                    HttpHeaders.UserAgent,
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
                )
                header(HttpHeaders.Accept, "*/*")
            }
        }
    }
}

private val marketParserJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
}

private val TENCENT_QT_TIME_FMT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss")
private val SHANGHAI_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")

internal fun secIdToTencentCode(secId: String): String? {
    val clean = secId.trim()
    if (!clean.contains('.')) return null
    val market = clean.substringBefore('.')
    val code = clean.substringAfter('.')
    return when (market) {
        "1" -> "sh$code"
        "0" -> if (code.startsWith("8") || code.startsWith("4") || code.startsWith("92")) "bj$code" else "sz$code"
        else -> null
    }
}

/**
 * 解析腾讯财经 `fqkline/get` 与 `kline/kline` 日线 JSON 响应。
 */
internal fun parseTencentDailyBarsPayload(
    rawJson: String,
    tencentCode: String,
    fqPrefix: String
): List<DailyBar> {
    val root = runCatching { marketParserJson.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return emptyList()
    val dataObj = root["data"] as? JsonObject ?: return emptyList()
    val stockObj = (dataObj[tencentCode] as? JsonObject)
        ?: dataObj.values.firstOrNull { it is JsonObject }?.jsonObject
        ?: return emptyList()

    val candidateKeys = buildList {
        if (fqPrefix.isNotBlank()) add("${fqPrefix}day")
        add("day")
        add("qfqday")
    }.distinct()

    val rows: JsonArray = candidateKeys.firstNotNullOfOrNull { key ->
        (stockObj[key] as? JsonArray)?.takeIf { it.isNotEmpty() }
    } ?: return emptyList()

    val initialPrevClose = (stockObj["prec"] as? JsonPrimitive)?.content?.toDoubleOrNull()
    val qtArr = (stockObj["qt"] as? JsonObject)?.get(tencentCode) as? JsonArray
    val latestQtTurnoverYi = (qtArr?.getOrNull(37) as? JsonPrimitive)?.content?.toDoubleOrNull()?.div(10_000.0)
    val latestQtTurnoverRate = (qtArr?.getOrNull(38) as? JsonPrimitive)?.content?.toDoubleOrNull()

    val rawBars = rows.mapNotNull { elem ->
        val arr = elem as? JsonArray ?: return@mapNotNull null
        if (arr.size < 6) return@mapNotNull null
        val date = (arr[0] as? JsonPrimitive)?.content?.trim().orEmpty()
        val open = (arr[1] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: return@mapNotNull null
        val close = (arr[2] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: return@mapNotNull null
        val high = (arr[3] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: return@mapNotNull null
        val low = (arr[4] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: return@mapNotNull null
        val volumeLots = (arr[5] as? JsonPrimitive)?.content?.toDoubleOrNull()?.toLong() ?: 0L
        if (date.isBlank() || close <= 0.0) return@mapNotNull null
        val approxTurnoverYi = round(((volumeLots * 100.0 * ((open + close) / 2.0)) / 100_000_000.0) * 100.0) / 100.0
        DailyBar(
            date = date,
            open = open,
            high = high,
            low = low,
            close = close,
            volume = volumeLots,
            turnoverYi = approxTurnoverYi,
            amplitudePct = null,
            changeRatePct = null,
            changeAmount = null,
            turnoverRatePct = null
        )
    }

    if (rawBars.isEmpty()) return emptyList()

    val sorted = rawBars.associateBy { it.date }.values.sortedBy { it.date }
    return sorted.mapIndexed { idx, bar ->
        val prevClose = if (idx == 0) {
            initialPrevClose?.takeIf { it > 0.0 } ?: bar.open
        } else {
            sorted[idx - 1].close
        }
        val delta = round((bar.close - prevClose) * 1000.0) / 1000.0
        val pct = if (prevClose > 0.0) round(((bar.close - prevClose) / prevClose) * 10000.0) / 100.0 else null
        val amp = if (prevClose > 0.0) round(((bar.high - bar.low) / prevClose) * 10000.0) / 100.0 else null
        val isLast = idx == sorted.lastIndex
        bar.copy(
            turnoverYi = if (isLast && latestQtTurnoverYi != null && latestQtTurnoverYi > 0.0) {
                round(latestQtTurnoverYi * 100.0) / 100.0
            } else {
                bar.turnoverYi
            },
            amplitudePct = amp,
            changeRatePct = pct,
            changeAmount = delta,
            turnoverRatePct = if (isLast) latestQtTurnoverRate else null
        )
    }
}

/**
 * 解析腾讯财经实时行情 `qt.gtimg.cn/q=sh600519` 响应（含精确涨跌停价、成交手数与时间戳）。
 */
internal fun parseTencentQuotePayload(
    rawText: String,
    tencentCode: String,
    secId: String
): StockQuoteDetail? {
    val startQuote = rawText.indexOf('"')
    val endQuote = rawText.lastIndexOf('"')
    if (startQuote < 0 || endQuote <= startQuote + 1) return null
    val body = rawText.substring(startQuote + 1, endQuote)
    val parts = body.split('~')
    if (parts.size < 35) return null

    val name = parts[1].trim()
    val code = parts[2].trim()
    if (code.isBlank()) return null

    val preClose = parts[4].toDoubleOrNull()
    val currentPrice = parts[3].toDoubleOrNull()?.takeIf { it > 0.0 } ?: preClose ?: return null
    val openPrice = parts[5].toDoubleOrNull()?.takeIf { it > 0.0 }
    val volumeLots = parts[6].toDoubleOrNull()?.toLong() ?: 0L
    val highPrice = parts.getOrNull(33)?.toDoubleOrNull()?.takeIf { it > 0.0 }
    val lowPrice = parts.getOrNull(34)?.toDoubleOrNull()?.takeIf { it > 0.0 }
    val upperLimit = parts.getOrNull(47)?.toDoubleOrNull()?.takeIf { it > 0.0 }
    val lowerLimit = parts.getOrNull(48)?.toDoubleOrNull()?.takeIf { it > 0.0 }
    val statusToken = parts.getOrNull(40)?.trim().orEmpty().uppercase(Locale.US)
    val tradingStatusCode = if (statusToken == "S" || statusToken == "TP" || statusToken.contains("停")) 4 else 0

    val quoteEpochSeconds = parts.getOrNull(30)?.trim()?.takeIf { it.length == 14 }?.let { ts ->
        runCatching {
            LocalDateTime.parse(ts, TENCENT_QT_TIME_FMT)
                .atZone(SHANGHAI_ZONE)
                .toEpochSecond()
        }.getOrNull()
    } ?: 0L

    val exchange = when {
        secId.startsWith("1.") || tencentCode.startsWith("sh") -> "SSE"
        secId.startsWith("0.") || tencentCode.startsWith("sz") -> "SZSE"
        else -> "CN_A"
    }

    return StockQuoteDetail(
        symbol = code,
        name = name.ifBlank { code },
        secId = secId,
        exchange = exchange,
        currentPrice = currentPrice,
        openPrice = openPrice,
        highPrice = highPrice,
        lowPrice = lowPrice,
        preClose = preClose,
        upperLimit = upperLimit,
        lowerLimit = lowerLimit,
        tradingStatusCode = tradingStatusCode,
        quoteEpochSeconds = quoteEpochSeconds,
        volumeLots = volumeLots
    )
}

/**
 * 解析新浪财经全市场 A 股筛选 JSON（Market_Center.getHQNodeData）。
 */
internal fun parseSinaMarketRankPayload(rawJson: String): List<MarketCandidateStock> {
    val arr = runCatching { marketParserJson.parseToJsonElement(rawJson).jsonArray }.getOrNull() ?: return emptyList()
    return arr.mapNotNull { elem ->
        val obj = elem as? JsonObject ?: return@mapNotNull null
        val fullSymbol = (obj["symbol"] as? JsonPrimitive)?.content?.trim()?.lowercase(Locale.US).orEmpty()
        val code = (obj["code"] as? JsonPrimitive)?.content?.trim().orEmpty()
        val name = (obj["name"] as? JsonPrimitive)?.content?.trim().orEmpty()
        val price = (obj["trade"] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: return@mapNotNull null
        if (code.length != 6 || price <= 0.0 || name.isBlank()) return@mapNotNull null

        val marketNum = if (fullSymbol.startsWith("sh") || code.startsWith("6")) 1 else 0
        val secId = "$marketNum.$code"
        val board = when {
            code.startsWith("688") || code.startsWith("689") -> "STAR"
            code.startsWith("300") || code.startsWith("301") -> "CHINEXT"
            else -> "MAIN_BOARD"
        }
        val changePct = (obj["changepercent"] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: 0.0
        val preClose = (obj["settlement"] as? JsonPrimitive)?.content?.toDoubleOrNull()
        val high = (obj["high"] as? JsonPrimitive)?.content?.toDoubleOrNull()
        val low = (obj["low"] as? JsonPrimitive)?.content?.toDoubleOrNull()
        val amplitudePct = if (preClose != null && preClose > 0.0 && high != null && low != null) {
            round(((high - low) / preClose) * 10000.0) / 100.0
        } else null
        val amountYuan = (obj["amount"] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: 0.0
        val mktcapWan = (obj["mktcap"] as? JsonPrimitive)?.content?.toDoubleOrNull()
        val pe = (obj["per"] as? JsonPrimitive)?.content?.toDoubleOrNull()
        val pb = (obj["pb"] as? JsonPrimitive)?.content?.toDoubleOrNull()
        val turnoverRate = (obj["turnoverratio"] as? JsonPrimitive)?.content?.toDoubleOrNull()

        MarketCandidateStock(
            symbol = code,
            name = name,
            secId = secId,
            board = board,
            price = price,
            changeRatePct = round(changePct * 100.0) / 100.0,
            amplitudePct = amplitudePct,
            turnoverRatePct = turnoverRate?.let { round(it * 100.0) / 100.0 },
            turnoverYi = round((amountYuan / 100_000_000.0) * 100.0) / 100.0,
            volumeRatio = null,
            peDynamic = pe?.let { round(it * 100.0) / 100.0 },
            pb = pb?.let { round(it * 100.0) / 100.0 },
            marketCapYi = mktcapWan?.let { round((it / 10_000.0) * 10.0) / 10.0 },
            industry = ""
        )
    }
}

/**
 * 解析新浪财经行业板块行情 `newSinaHy.php`（var S_Finance_bankuai_sinaindustry = {...}）。
 */
internal fun parseSinaSectorsPayload(rawText: String, limit: Int): List<SectorSnapshot> {
    val jsonStart = rawText.indexOf('{')
    val jsonEnd = rawText.lastIndexOf('}')
    if (jsonStart < 0 || jsonEnd <= jsonStart) return emptyList()
    val obj = runCatching {
        marketParserJson.parseToJsonElement(rawText.substring(jsonStart, jsonEnd + 1)).jsonObject
    }.getOrNull() ?: return emptyList()

    return obj.values.mapNotNull { elem ->
        val csv = (elem as? JsonPrimitive)?.content ?: return@mapNotNull null
        val parts = csv.split(',')
        if (parts.size < 13) return@mapNotNull null
        val code = parts[0].trim()
        val name = parts[1].trim()
        if (code.isBlank() || name.isBlank()) return@mapNotNull null
        val changePct = parts[5].toDoubleOrNull() ?: return@mapNotNull null
        val turnoverYuan = parts[7].toDoubleOrNull() ?: 0.0
        val leaderRaw = parts[8].trim()
        val leaderSymbol = leaderRaw.removePrefix("sh").removePrefix("sz").removePrefix("bj")
        val leaderName = parts[12].trim()
        SectorSnapshot(
            code = code,
            name = name,
            changeRatePct = round(changePct * 100.0) / 100.0,
            turnoverYi = round((turnoverYuan / 100_000_000.0) * 10.0) / 10.0,
            upCount = 0,
            downCount = 0,
            leaderName = leaderName,
            leaderSymbol = leaderSymbol
        )
    }.sortedByDescending { it.changeRatePct }.take(limit)
}

/**
 * 解析新浪财经历史日 K 线 `CN_MarketData.getKLineData` JSON 数组（volume 单位为股，换算为手 /100）。
 */
internal fun parseSinaDailyBarsPayload(rawJson: String): List<DailyBar> {
    val arr = runCatching { marketParserJson.parseToJsonElement(rawJson).jsonArray }.getOrNull() ?: return emptyList()
    val rawBars = arr.mapNotNull { elem ->
        val obj = elem as? JsonObject ?: return@mapNotNull null
        val date = (obj["day"] as? JsonPrimitive)?.content?.trim().orEmpty()
        val open = (obj["open"] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: return@mapNotNull null
        val high = (obj["high"] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: return@mapNotNull null
        val low = (obj["low"] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: return@mapNotNull null
        val close = (obj["close"] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: return@mapNotNull null
        val volumeLots = ((obj["volume"] as? JsonPrimitive)?.content?.toDoubleOrNull()?.toLong() ?: 0L) / 100L
        if (date.isBlank() || close <= 0.0) return@mapNotNull null
        val approxTurnoverYi = round(((volumeLots * 100.0 * ((open + close) / 2.0)) / 100_000_000.0) * 100.0) / 100.0
        DailyBar(
            date = date,
            open = open,
            high = high,
            low = low,
            close = close,
            volume = volumeLots,
            turnoverYi = approxTurnoverYi,
            amplitudePct = null,
            changeRatePct = null,
            changeAmount = null,
            turnoverRatePct = null
        )
    }
    if (rawBars.isEmpty()) return emptyList()
    val sorted = rawBars.associateBy { it.date }.values.sortedBy { it.date }
    return sorted.mapIndexed { idx, bar ->
        val prevClose = if (idx == 0) bar.open else sorted[idx - 1].close
        val delta = round((bar.close - prevClose) * 1000.0) / 1000.0
        val pct = if (prevClose > 0.0) round(((bar.close - prevClose) / prevClose) * 10000.0) / 100.0 else null
        val amp = if (prevClose > 0.0) round(((bar.high - bar.low) / prevClose) * 10000.0) / 100.0 else null
        bar.copy(amplitudePct = amp, changeRatePct = pct, changeAmount = delta)
    }
}

/**
 * 解析新浪财经实时盘口 `hq.sinajs.cn/list=sh601088` 响应。
 */
internal fun parseSinaQuotePayload(
    rawText: String,
    sinaCode: String,
    secId: String
): StockQuoteDetail? {
    val startQuote = rawText.indexOf('"')
    val endQuote = rawText.lastIndexOf('"')
    if (startQuote < 0 || endQuote <= startQuote + 1) return null
    val parts = rawText.substring(startQuote + 1, endQuote).split(',')
    if (parts.size < 32) return null

    val name = parts[0].trim()
    val code = sinaCode.removePrefix("sh").removePrefix("sz").removePrefix("bj")
    if (code.isBlank() || name.isBlank()) return null

    val open = parts[1].toDoubleOrNull()?.takeIf { it > 0.0 }
    val preClose = parts[2].toDoubleOrNull()?.takeIf { it > 0.0 }
    val current = parts[3].toDoubleOrNull()?.takeIf { it > 0.0 } ?: preClose ?: return null
    val high = parts[4].toDoubleOrNull()?.takeIf { it > 0.0 }
    val low = parts[5].toDoubleOrNull()?.takeIf { it > 0.0 }
    val volumeLots = (parts[8].toDoubleOrNull()?.toLong() ?: 0L) / 100L
    val dateStr = parts[30].trim()
    val timeStr = parts[31].trim()
    val statusFlag = parts.getOrNull(32)?.trim().orEmpty()
    val epochSeconds = runCatching {
        LocalDateTime.parse("${dateStr}T$timeStr").atZone(SHANGHAI_ZONE).toEpochSecond()
    }.getOrDefault(0L)

    val limitRatio = when {
        name.contains("ST", ignoreCase = true) -> 0.05
        code.startsWith("688") || code.startsWith("689") || code.startsWith("300") || code.startsWith("301") -> 0.20
        code.startsWith("8") || code.startsWith("4") || code.startsWith("92") -> 0.30
        else -> 0.10
    }
    val upperLimit = preClose?.let { round(it * (1.0 + limitRatio) * 100.0) / 100.0 }
    val lowerLimit = preClose?.let { round(it * (1.0 - limitRatio) * 100.0) / 100.0 }
    val tradingStatusCode = if (statusFlag == "03" || (open == null && volumeLots == 0L)) 4 else 0

    return StockQuoteDetail(
        symbol = code,
        name = name,
        secId = secId,
        exchange = if (secId.startsWith("1.") || code.startsWith("6")) "SSE" else "SZSE",
        currentPrice = current,
        openPrice = open,
        highPrice = high,
        lowPrice = low,
        preClose = preClose,
        upperLimit = upperLimit,
        lowerLimit = lowerLimit,
        tradingStatusCode = tradingStatusCode,
        quoteEpochSeconds = epochSeconds,
        volumeLots = volumeLots
    )
}

/**
 * 若实时盘口明确为目标交易日 15:00 之后的正常非停牌官方收盘报价，则构造当日真实不复权 DailyBar。
 */
internal fun buildSettledCloseBarFromQuote(
    quote: StockQuoteDetail,
    expectedTradeDate: String,
    prevCloseFallback: Double
): DailyBar? {
    if (quote.tradingStatusCode == 4) return null
    if (quote.currentPrice <= 0.0 || quote.volumeLots <= 0L) return null
    val open = quote.openPrice?.takeIf { it > 0.0 } ?: return null
    val high = quote.highPrice?.takeIf { it > 0.0 } ?: maxOf(open, quote.currentPrice)
    val low = quote.lowPrice?.takeIf { it > 0.0 } ?: minOf(open, quote.currentPrice)
    if (high < low) return null
    if (quote.quoteEpochSeconds <= 0L) return null
    val quoteZdt = java.time.Instant.ofEpochSecond(quote.quoteEpochSeconds).atZone(SHANGHAI_ZONE)
    if (quoteZdt.toLocalDate().toString() != expectedTradeDate) return null
    if (quoteZdt.toLocalTime().isBefore(LocalTime.of(15, 0))) return null

    val prevClose = quote.preClose?.takeIf { it > 0.0 } ?: prevCloseFallback
    val delta = round((quote.currentPrice - prevClose) * 1000.0) / 1000.0
    val pct = if (prevClose > 0.0) round(((quote.currentPrice - prevClose) / prevClose) * 10000.0) / 100.0 else null
    val amp = if (prevClose > 0.0) round(((high - low) / prevClose) * 10000.0) / 100.0 else null
    val approxTurnoverYi = round(((quote.volumeLots * 100.0 * ((open + quote.currentPrice) / 2.0)) / 100_000_000.0) * 100.0) / 100.0
    return DailyBar(
        date = expectedTradeDate,
        open = open,
        high = high,
        low = low,
        close = quote.currentPrice,
        volume = quote.volumeLots,
        turnoverYi = approxTurnoverYi,
        amplitudePct = amp,
        changeRatePct = pct,
        changeAmount = delta,
        turnoverRatePct = null
    )
}
