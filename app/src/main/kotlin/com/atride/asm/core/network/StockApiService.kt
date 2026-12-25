package com.atride.asm.core.network

import com.atride.asm.core.model.AnnouncementDocumentContent
import com.atride.asm.core.model.CandleBar
import com.atride.asm.core.model.MarketOverview
import com.atride.asm.core.model.MarketRankType
import com.atride.asm.core.model.MarketType
import com.atride.asm.core.model.Stock
import com.atride.asm.core.model.StockAnnouncementDigest
import com.atride.asm.core.model.StockAnnouncementItem
import com.atride.asm.core.model.StockSearchCandidate
import com.atride.asm.core.model.TrendPoint
import com.atride.asm.core.model.TrendSeries
import com.atride.asm.core.model.withMovingAverages
import com.atride.asm.core.rule.AnnouncementRiskClassifier
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.timeout
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.Parameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.nio.charset.Charset
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.WeekFields
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException

interface StockApiService {
    suspend fun getMarketOverview(marketType: MarketType): ApiResult<MarketOverview>
    suspend fun getMarketRanking(
        marketType: MarketType,
        rankType: MarketRankType,
        pageSize: Int = 20
    ): ApiResult<List<Stock>>
    suspend fun getBatchQuotes(secIds: List<String>): ApiResult<List<Stock>>
    suspend fun getStockQuote(symbol: String, secIdHint: String = ""): ApiResult<Stock>
    suspend fun getIntradayTrends(symbol: String, ndays: Int = 1, secIdHint: String = ""): ApiResult<TrendSeries>
    suspend fun getKlines(
        symbol: String,
        klt: Int = 101,
        limit: Int = 120,
        secIdHint: String = "",
        fqt: Int = 1
    ): ApiResult<List<CandleBar>>
    suspend fun getBenchmarkKlines(
        secId: String = "1.000300",
        limit: Int = 120
    ): ApiResult<List<CandleBar>>
    suspend fun searchStocks(keyword: String): ApiResult<List<StockSearchCandidate>>
    suspend fun getStockAnnouncements(
        symbol: String,
        lookbackDays: Int = 30,
        forceRefresh: Boolean = false
    ): ApiResult<StockAnnouncementDigest> = ApiResult.Success(
        StockAnnouncementDigest(symbol = symbol, sourceUsed = "UNSUPPORTED_MARKET")
    )
    suspend fun loadAnnouncementDocument(
        item: StockAnnouncementItem,
        cacheDir: File
    ): ApiResult<AnnouncementDocumentContent> = ApiResult.Error(UnsupportedOperationException("不支持读取公告文档"))
}

class StockApiServiceImpl(
    private val httpClientProvider: Lazy<HttpClient>
) : StockApiService {

    private val httpClient: HttpClient
        get() = httpClientProvider.value

    private val cninfoOrgIdCache = ConcurrentHashMap<String, String>()
    private val announcementCache = ConcurrentHashMap<String, Pair<Long, StockAnnouncementDigest>>()

    override suspend fun getMarketOverview(marketType: MarketType): ApiResult<MarketOverview> {
        val secIds = when (marketType) {
            MarketType.A_SHARE -> "1.000001,0.399001,0.399006"
            MarketType.HK_SHARE -> "100.HSI,124.HSTECH"
            MarketType.US_SHARE -> "100.SPX,100.NDX"
        }
        return runSafe {
            val emResult = runCatching {
                val response = fetchEastmoneyListWithMirrorFallback(
                    urls = EASTMONEY_BATCH_URLS,
                    configure = {
                        parameter("fltt", 2)
                        parameter("invt", 2)
                        parameter("fields", "f2,f3,f4,f6,f12,f13,f14,f18,f104,f105,f106,f124")
                        parameter("secids", secIds)
                    }
                )
                val diff = response.data?.diff.orEmpty()
                if (diff.isEmpty()) error("东财指数行情为空")
                val indices = diff.map { it.toMarketIndex() }
                val latestTime = diff.maxOfOrNull { it.f124.asLongOrZero() }?.let(::formatEpochSeconds).orEmpty()

                val mainBoards = if (marketType == MarketType.A_SHARE) {
                    diff.filter { it.f12 == "000001" || it.f12 == "399001" }
                } else {
                    diff
                }

                val upCount = mainBoards.sumOf { it.f104.asIntOrZero() }
                val downCount = mainBoards.sumOf { it.f105.asIntOrZero() }
                val flatCount = mainBoards.sumOf { it.f106.asIntOrZero() }
                val totalTurnoverYuan = mainBoards
                    .map { it.f6.asDoubleOrNaN() }
                    .filterNot { it.isNaN() }
                    .sum()

                val turnoverText = when {
                    totalTurnoverYuan <= 0.0 -> "—"
                    totalTurnoverYuan >= 1_000_000_000_000.0 ->
                        String.format(Locale.US, "%.2f万亿", totalTurnoverYuan / 1_000_000_000_000.0)
                    else ->
                        String.format(Locale.US, "%.0f亿", totalTurnoverYuan / 100_000_000.0)
                }

                val (isOpen, sessionLabel) = com.atride.asm.core.calendar.AShareTradingCalendar
                    .marketSessionStatus(marketType)
                MarketOverview(
                    marketType = marketType,
                    connectionStatus = "东方财富实时行情",
                    isMarketOpen = isOpen,
                    sessionLabel = sessionLabel,
                    lastUpdateTime = latestTime.ifBlank { "—" },
                    indices = indices,
                    upCount = upCount,
                    downCount = downCount,
                    flatCount = flatCount,
                    totalTurnover = turnoverText
                )
            }
            emResult.getOrNull()?.let { return@runSafe it }

            // 东财节点异常时自动回退腾讯指数快照，避免大盘概览空白
            val fallbackSecIds = secIds.split(",").map { it.trim() }.filter { it.isNotBlank() }
            val tencentStocks = runCatching { fetchTencentQuotesForSecIds(fallbackSecIds) }.getOrDefault(emptyList())
            if (tencentStocks.isNotEmpty()) {
                val (isOpen, sessionLabel) = com.atride.asm.core.calendar.AShareTradingCalendar
                    .marketSessionStatus(marketType)
                val totalTurnoverYi = if (marketType == MarketType.A_SHARE) {
                    tencentStocks.filter { it.symbol == "000001" || it.symbol == "399001" }.sumOf { it.turnover }
                } else {
                    tencentStocks.sumOf { it.turnover }
                }
                val turnoverText = when {
                    totalTurnoverYi <= 0.0 -> "—"
                    totalTurnoverYi >= 10_000.0 -> String.format(Locale.US, "%.2f万亿", totalTurnoverYi / 10_000.0)
                    else -> String.format(Locale.US, "%.0f亿", totalTurnoverYi)
                }
                val latestTime = tencentStocks.firstNotNullOfOrNull { it.dataTime.takeIf { t -> t.isNotBlank() } } ?: "—"
                return@runSafe MarketOverview(
                    marketType = marketType,
                    connectionStatus = "腾讯实时行情",
                    isMarketOpen = isOpen,
                    sessionLabel = sessionLabel,
                    lastUpdateTime = latestTime,
                    indices = tencentStocks.map {
                        com.atride.asm.core.model.MarketIndex(
                            name = it.name,
                            code = it.symbol,
                            current = it.currentPrice,
                            changeAmount = it.changeAmount,
                            changeRate = it.changeRate
                        )
                    },
                    totalTurnover = turnoverText
                )
            }
            throw emResult.exceptionOrNull() ?: IllegalStateException("指数行情暂不可用")
        }
    }

    /**
     * 全市场实时榜多源高可用拉取（规避东财 push2.eastmoney.com TLS 断流/限流）：
     * - A 股：优先腾讯财经（涨幅/成交额/量比）+ 新浪财经（高换手与全榜二源），最后回退东财三节点短连接；
     * - 港股 / 美股：东财三镜像节点（push2 / 82.push2 / push2delay）短连接自动故障转移。
     */
    override suspend fun getMarketRanking(
        marketType: MarketType,
        rankType: MarketRankType,
        pageSize: Int
    ): ApiResult<List<Stock>> {
        val fs = when (marketType) {
            MarketType.A_SHARE -> "m:0+t:6,m:0+t:80,m:1+t:2,m:1+t:23"
            MarketType.HK_SHARE -> "m:116+t:3"
            MarketType.US_SHARE -> "m:105,m:106,m:107"
        }
        return runSafe {
            val errors = mutableListOf<String>()

            if (marketType == MarketType.A_SHARE) {
                // 1. 腾讯财经 A 股实时榜（支持真实涨幅、成交额、量比）
                val qqSort = when (rankType) {
                    MarketRankType.TOP_GAINERS -> "priceRatio"
                    MarketRankType.TOP_TURNOVER -> "turnover"
                    MarketRankType.VOLUME_RATIO -> "volumeRatio"
                    MarketRankType.TURNOVER_RATE -> null
                }
                if (qqSort != null) {
                    try {
                        val qqList = fetchTencentAShareRanking(sortType = qqSort, pageSize = pageSize)
                        if (qqList.isNotEmpty()) return@runSafe qqList
                        errors += "腾讯榜单为空"
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        errors += "腾讯:${e.message ?: e::class.simpleName}"
                    }
                }

                // 2. 新浪财经全市场 A 股排行（高换手主源 + 其他榜单独立二源）
                try {
                    val sinaSort = when (rankType) {
                        MarketRankType.TOP_GAINERS -> "changepercent"
                        MarketRankType.TOP_TURNOVER -> "amount"
                        MarketRankType.TURNOVER_RATE -> "turnoverratio"
                        MarketRankType.VOLUME_RATIO -> "turnoverratio"
                    }
                    val sinaList = fetchSinaAShareRanking(sort = sinaSort, pageSize = pageSize)
                    if (sinaList.isNotEmpty()) return@runSafe sinaList
                    errors += "新浪榜单为空"
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    errors += "新浪:${e.message ?: e::class.simpleName}"
                }
            }

            // 3. 东方财富多节点短连接回退（A股兜底 / 港美股主源）
            try {
                val response = fetchEastmoneyListWithMirrorFallback(
                    urls = EASTMONEY_RANK_URLS,
                    configure = {
                        parameter("pn", 1)
                        parameter("pz", pageSize)
                        parameter("po", 1)
                        parameter("np", 1)
                        parameter("fltt", 2)
                        parameter("invt", 2)
                        parameter("fid", rankType.fid)
                        parameter("fs", fs)
                        parameter("fields", "f2,f3,f4,f5,f6,f7,f8,f9,f10,f12,f13,f14,f15,f16,f17,f18,f124")
                    }
                )
                val emList = response.data?.diff.orEmpty()
                    .map { it.toStock() }
                    .filter { it.currentPrice > 0.0 && it.symbol.isNotBlank() }
                if (emList.isNotEmpty()) return@runSafe emList
                errors += "东财榜单为空"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errors += "东财:${e.message ?: e::class.simpleName}"
            }

            error(errors.joinToString(" | ").ifBlank { "全市场榜单暂不可用" })
        }
    }

    private suspend fun fetchEastmoneyListWithMirrorFallback(
        urls: List<String>,
        configure: io.ktor.client.request.HttpRequestBuilder.() -> Unit
    ): EastmoneyListResponse {
        var lastError: Exception? = null
        for (url in urls) {
            try {
                return httpClient.get(url) {
                    header(HttpHeaders.Connection, "close")
                    timeout {
                        requestTimeoutMillis = 8_000
                        socketTimeoutMillis = 8_000
                    }
                    configure()
                }.body()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IllegalStateException("东财行情节点全部不可用")
    }

    private suspend fun fetchTencentAShareRanking(
        sortType: String,
        pageSize: Int
    ): List<Stock> {
        val raw = httpClient.get(URL_TENCENT_A_RANK) {
            header(HttpHeaders.Referrer, "https://gu.qq.com/")
            header(HttpHeaders.Connection, "close")
            timeout {
                requestTimeoutMillis = 8_000
                socketTimeoutMillis = 8_000
            }
            parameter("_appver", "11.17.0")
            parameter("board_code", "aStock")
            parameter("sort_type", sortType)
            parameter("direct", "down")
            parameter("offset", 0)
            parameter("count", (pageSize * 2).coerceIn(20, 60))
        }.bodyAsText()
        return parseTencentBoardRankPayload(raw, pageSize)
    }

    private suspend fun fetchSinaAShareRanking(
        sort: String,
        pageSize: Int
    ): List<Stock> {
        val raw = httpClient.get(URL_SINA_RANK) {
            header(HttpHeaders.Referrer, "https://vip.stock.finance.sina.com.cn/")
            header(HttpHeaders.Connection, "close")
            timeout {
                requestTimeoutMillis = 8_000
                socketTimeoutMillis = 8_000
            }
            parameter("page", 1)
            parameter("num", (pageSize * 2).coerceIn(20, 60))
            parameter("sort", sort)
            parameter("asc", 0)
            parameter("node", "hs_a")
        }.bodyAsText()
        return parseSinaMarketRankPayload(raw, pageSize)
    }

    override suspend fun getBatchQuotes(secIds: List<String>): ApiResult<List<Stock>> {
        if (secIds.isEmpty()) return ApiResult.Success(emptyList())
        return runSafe {
            val cleaned = secIds.map { it.trim() }.filter { it.isNotBlank() }.distinct()
            val merged = linkedMapOf<String, Stock>()

            // 1. 优先腾讯财经批量报价（单次请求覆盖全部沪深/北交/港股，避免东财 push2 移动端 TLS 断流）
            val tencentHits = runCatching { fetchTencentQuotesForSecIds(cleaned) }.getOrDefault(emptyList())
            tencentHits.forEach { st ->
                if (st.secId.isNotBlank()) merged[st.secId] = st
            }

            // 2. 仅对腾讯未覆盖的标的（如美股或个别冷门标的）回退东财三节点短连接
            val missing = cleaned.filter { it !in merged }
            if (missing.isNotEmpty()) {
                val emResult = runCatching {
                    fetchEastmoneyListWithMirrorFallback(
                        urls = EASTMONEY_BATCH_URLS,
                        configure = {
                            parameter("fltt", 2)
                            parameter("invt", 2)
                            parameter("fields", "f2,f3,f4,f5,f6,f7,f8,f9,f10,f12,f13,f14,f15,f16,f17,f18,f124")
                            parameter("secids", missing.joinToString(","))
                        }
                    ).data?.diff.orEmpty().map { it.toStock() }
                }
                emResult.getOrNull()?.forEach { st ->
                    if (st.secId.isNotBlank() && st.secId !in merged) {
                        merged[st.secId] = st
                    }
                }
                if (merged.isEmpty()) {
                    throw emResult.exceptionOrNull() ?: IllegalStateException("批量行情暂不可用")
                }
            }

            cleaned.mapNotNull { merged[it] }.ifEmpty { merged.values.toList() }
        }
    }

    /**
     * 单股实时行情三源高可用拉取（彻底解决东财 push2.eastmoney.com TLS 断流导致详情页整页报错、无法加载 K 线的问题）：
     * 1. 主源：腾讯财经 qt.gtimg.cn（支持沪深/北交/港股/美股，GB18030 解码 + 断流短连接重试）；
     * 2. 二源：新浪财经 hq.sinajs.cn（独立 CDN，覆盖全部沪深 A 股）；
     * 3. 备源：东方财富 stock/get 三镜像节点（push2 / 82.push2 / push2delay）短连接兜底。
     */
    override suspend fun getStockQuote(symbol: String, secIdHint: String): ApiResult<Stock> {
        return runSafe {
            val errors = mutableListOf<String>()
            val candidateSecIds = SecIdResolver.candidateSecIds(symbol, secIdHint)

            // 1. 主源：腾讯财经实时报价
            val tencentCodes = candidateTencentCodes(symbol, secIdHint)
            if (tencentCodes.isNotEmpty()) {
                val secIdByCode = candidateSecIds.mapNotNull { sid ->
                    secIdToTencentCode(sid)?.let { it.lowercase(Locale.US) to sid }
                }.toMap()
                for (code in tencentCodes) {
                    repeat(2) { attempt ->
                        try {
                            val bytes = httpClient.get("$URL_TENCENT_QT=$code") {
                                headers.remove(HttpHeaders.Referrer)
                                header(HttpHeaders.Referrer, "https://gu.qq.com/")
                                if (attempt > 0) header(HttpHeaders.Connection, "close")
                                timeout {
                                    requestTimeoutMillis = 8_000
                                    socketTimeoutMillis = 8_000
                                }
                            }.bodyAsBytes()
                            val text = String(bytes, GB18030)
                            val parsed = parseTencentBatchQuotesPayload(text, secIdByCode).firstOrNull()
                            if (parsed != null) return@runSafe parsed
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            errors += "腾讯:${e.message ?: e::class.simpleName}"
                            if (attempt == 0) delay(150L)
                        }
                    }
                }
            }

            // 2. 二源：新浪财经实时盘口（独立线路，覆盖全部沪深 A 股）
            val sinaCodes = tencentCodes.filter {
                val l = it.lowercase(Locale.US)
                l.startsWith("sh") || l.startsWith("sz") || l.startsWith("bj")
            }
            for (sCode in sinaCodes) {
                try {
                    val bytes = httpClient.get("$URL_SINA_QUOTE$sCode") {
                        headers.remove(HttpHeaders.Referrer)
                        header(HttpHeaders.Referrer, "https://finance.sina.com.cn/")
                        header(HttpHeaders.Connection, "close")
                        timeout {
                            requestTimeoutMillis = 8_000
                            socketTimeoutMillis = 8_000
                        }
                    }.bodyAsBytes()
                    val text = String(bytes, GB18030)
                    val parsed = parseSinaStockQuoteLine(text, sCode, candidateSecIds.firstOrNull())
                    if (parsed != null) return@runSafe parsed
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    errors += "新浪:${e.message ?: e::class.simpleName}"
                }
            }

            // 3. 备源：东方财富 stock/get 三镜像短连接兜底
            for (candidateSecId in candidateSecIds) {
                for (url in EASTMONEY_STOCK_GET_URLS) {
                    try {
                        val response: EastmoneyStockGetResponse = httpClient.get(url) {
                            header(HttpHeaders.Connection, "close")
                            timeout {
                                requestTimeoutMillis = 8_000
                                socketTimeoutMillis = 8_000
                            }
                            parameter("fltt", 2)
                            parameter("invt", 2)
                            parameter("fields", "f43,f44,f45,f46,f47,f48,f50,f51,f52,f57,f58,f60,f86,f107,f162,f168,f169,f170,f171,f292")
                            parameter("secid", candidateSecId)
                        }.body()
                        val parsed = response.data?.toStockFromDetail(candidateSecId)
                        if (parsed != null) return@runSafe parsed
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        errors += "东财:${e.message ?: e::class.simpleName}"
                    }
                }
            }

            error("未找到 $symbol 的实时报价（${errors.distinct().take(3).joinToString(" | ")}）")
        }
    }

    private suspend fun fetchTencentQuotesForSecIds(secIds: List<String>): List<Stock> {
        val codeToSecId = linkedMapOf<String, String>()
        for (sid in secIds) {
            val code = secIdToTencentCode(sid) ?: continue
            // 腾讯美股代码支持 usNVDA / usNVDA.OQ，优先跳过带点后缀易返空的美股让东财兜底
            if (code.startsWith("us", ignoreCase = true) && code.contains('.')) continue
            codeToSecId[code.lowercase(Locale.US)] = sid
        }
        if (codeToSecId.isEmpty()) return emptyList()

        val result = mutableListOf<Stock>()
        for (chunk in codeToSecId.keys.chunked(30)) {
            val query = chunk.joinToString(",")
            var parsedChunk: List<Stock> = emptyList()
            repeat(2) { attempt ->
                if (parsedChunk.isNotEmpty()) return@repeat
                val fetched = runCatching {
                    val bytes = httpClient.get("$URL_TENCENT_QT=$query") {
                        headers.remove(HttpHeaders.Referrer)
                        header(HttpHeaders.Referrer, "https://gu.qq.com/")
                        if (attempt > 0) header(HttpHeaders.Connection, "close")
                        timeout {
                            requestTimeoutMillis = 8_000
                            socketTimeoutMillis = 8_000
                        }
                    }.bodyAsBytes()
                    val text = String(bytes, GB18030)
                    parseTencentBatchQuotesPayload(text, codeToSecId)
                }.getOrDefault(emptyList())
                if (fetched.isNotEmpty()) {
                    parsedChunk = fetched
                } else if (attempt == 0) {
                    delay(120L)
                }
            }
            result += parsedChunk
        }
        return result
    }

    /**
     * 分时 / 5日走势双数据源高可用拉取：
     * 1. 优先腾讯财经分时（minute/query）与 5日分时（day/query），免受东财 push2his TLS 断流影响；
     * 2. 腾讯源未覆盖（如部分海外标的）时自动回退东方财富 trends2 接口。
     */
    override suspend fun getIntradayTrends(symbol: String, ndays: Int, secIdHint: String): ApiResult<TrendSeries> {
        return runSafe {
            val errors = mutableListOf<String>()

            // 主源：腾讯财经单日分时 / 5日分时
            try {
                val tencentTrend = if (ndays >= 5) {
                    fetchTencentFiveDayTrends(symbol, secIdHint)
                } else {
                    fetchTencentMinuteTrends(symbol, secIdHint)
                }
                if (tencentTrend != null && tencentTrend.points.isNotEmpty()) {
                    return@runSafe tencentTrend
                }
                errors += "腾讯分时为空"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errors += "腾讯:${e.message ?: e::class.simpleName}"
            }

            // 备用源：东方财富 push2his trends2
            for (candidateSecId in SecIdResolver.candidateSecIds(symbol, secIdHint)) {
                try {
                    val response: EastmoneyTrendsResponse = httpClient.get(URL_TRENDS) {
                        header(HttpHeaders.Connection, "close")
                        parameter("fields1", "f1,f2,f3,f4,f5,f6,f7,f8,f9,f10,f11,f12,f13")
                        parameter("fields2", "f51,f52,f53,f54,f55,f56,f57,f58")
                        parameter("ndays", ndays)
                        parameter("iscr", 0)
                        parameter("secid", candidateSecId)
                    }.body()
                    val data = response.data
                    if (data != null && data.trends.isNotEmpty()) {
                        SecIdResolver.cache(symbol, candidateSecId)
                        val points = data.trends.mapNotNull(::parseTrendCsv)
                        val preClose = data.preClose.asDoubleOrNaN()
                            .let { if (it.isNaN()) points.firstOrNull()?.price ?: 0.0 else it }
                        return@runSafe TrendSeries(preClose = preClose, points = points)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    errors += "东财:${e.message ?: e::class.simpleName}"
                }
            }

            error("暂无 $symbol 分时数据（${errors.distinct().joinToString(" | ")}）")
        }
    }

    /**
     * K 线三数据源高可用拉取：
     * 1. 主源：腾讯财经历史 K 线（fqkline/get，清除多余 Referer + 断流短连接重试）；
     * 2. 二源：新浪财经历史 K 线（独立 CDN，日K直出 + 周K/月K精准聚合，彻底告别东财断流）；
     * 3. 备源：东方财富 push2his 接口（短连接兜底）。
     */
    override suspend fun getKlines(
        symbol: String,
        klt: Int,
        limit: Int,
        secIdHint: String,
        fqt: Int
    ): ApiResult<List<CandleBar>> {
        return runSafe {
            val errors = mutableListOf<String>()

            // 1. 主源：腾讯财经 K 线（带独立重试与短连接降级）
            try {
                val tencentBars = fetchTencentKlines(
                    symbol = symbol,
                    klt = klt,
                    limit = limit,
                    secIdHint = secIdHint,
                    fqt = fqt
                )
                if (tencentBars.isNotEmpty()) return@runSafe tencentBars
                errors += "腾讯返回空"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errors += "腾讯:${e.message ?: e::class.simpleName}"
            }

            // 2. 二源：新浪财经 K 线（完全独立线路，A 股日/周/月全支持）
            try {
                val sinaBars = fetchSinaKlines(
                    symbol = symbol,
                    klt = klt,
                    limit = limit,
                    secIdHint = secIdHint
                )
                if (sinaBars.isNotEmpty()) return@runSafe sinaBars
                errors += "新浪返回空"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errors += "新浪:${e.message ?: e::class.simpleName}"
            }

            // 3. 备用源：东方财富 push2his（显式短连接）
            for (candidateSecId in SecIdResolver.candidateSecIds(symbol, secIdHint)) {
                try {
                    val response: EastmoneyKlineResponse = httpClient.get(URL_KLINE) {
                        header(HttpHeaders.Connection, "close")
                        parameter("fields1", "f1,f2,f3,f4,f5,f6")
                        parameter("fields2", "f51,f52,f53,f54,f55,f56,f57,f58,f59,f60,f61")
                        parameter("klt", klt)
                        parameter("fqt", fqt)
                        parameter("end", "20500101")
                        parameter("lmt", limit)
                        parameter("secid", candidateSecId)
                    }.body()
                    val rawLines = response.data?.klines.orEmpty()
                    if (rawLines.isNotEmpty()) {
                        SecIdResolver.cache(symbol, candidateSecId)
                        return@runSafe rawLines.mapNotNull(::parseKlineCsv).withMovingAverages()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    errors += "东财:${e.message ?: e::class.simpleName}"
                }
            }

            error("K线三源均加载失败（${errors.distinct().joinToString(" | ")}）")
        }
    }

    override suspend fun getBenchmarkKlines(
        secId: String,
        limit: Int
    ): ApiResult<List<CandleBar>> {
        return runSafe {
            var lastError: Exception? = null

            // 优先腾讯财经指数 K 线（如 1.000300 -> sh000300）
            val tencentIndexCode = secIdToTencentCode(secId)
            if (tencentIndexCode != null) {
                try {
                    val raw = httpClient.get(URL_TENCENT_INDEX_KLINE) {
                        headers.remove(HttpHeaders.Referrer)
                        header(HttpHeaders.Referrer, "https://gu.qq.com/")
                        header(HttpHeaders.Connection, "close")
                        parameter("param", "$tencentIndexCode,day,,,$limit")
                    }.bodyAsText()
                    val bars = parseTencentKlinePayload(
                        rawJson = raw,
                        tencentCode = tencentIndexCode,
                        periodKey = "day",
                        fqPrefix = ""
                    )
                    if (bars.isNotEmpty()) return@runSafe bars
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastError = e
                }
            }

            // 备用源：东方财富 push2his
            try {
                val response: EastmoneyKlineResponse = httpClient.get(URL_KLINE) {
                    header(HttpHeaders.Connection, "close")
                    parameter("fields1", "f1,f2,f3,f4,f5,f6")
                    parameter("fields2", "f51,f52,f53,f54,f55,f56,f57,f58,f59,f60,f61")
                    parameter("klt", 101)
                    parameter("fqt", 0)
                    parameter("end", "20500101")
                    parameter("lmt", limit)
                    parameter("secid", secId)
                }.body()
                val rawLines = response.data?.klines.orEmpty()
                if (rawLines.isNotEmpty()) {
                    return@runSafe rawLines.mapNotNull(::parseKlineCsv).withMovingAverages()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            }

            if (lastError != null) throw lastError
            error("暂无基准指数 $secId 日线数据")
        }
    }

    override suspend fun searchStocks(keyword: String): ApiResult<List<StockSearchCandidate>> {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) return ApiResult.Success(emptyList())
        return runSafe {
            val response: EastmoneySuggestResponse = httpClient.get(URL_SUGGEST) {
                parameter("input", trimmed)
                parameter("type", 14)
                parameter("count", 15)
            }.body()
            response.quotationCodeTable?.data
                .orEmpty()
                .mapNotNull { it.toSearchCandidateOrNull() }
                .distinctBy { it.secId }
        }
    }

    private suspend fun fetchTencentKlines(
        symbol: String,
        klt: Int,
        limit: Int,
        secIdHint: String,
        fqt: Int
    ): List<CandleBar> {
        val periodKey = when (klt) {
            102 -> "week"
            103 -> "month"
            else -> "day"
        }
        val fqPrefix = when (fqt) {
            1 -> "qfq"
            2 -> "hfq"
            else -> ""
        }
        val candidates = candidateTencentCodes(symbol, secIdHint)
        val urls = listOf(URL_TENCENT_FQKLINE, URL_TENCENT_NEW_FQKLINE)
        var lastError: Exception? = null
        for (code in candidates) {
            val param = "$code,$periodKey,,,$limit,$fqPrefix"
            for (url in urls) {
                repeat(2) { attempt ->
                    try {
                        val raw = httpClient.get(url) {
                            headers.remove(HttpHeaders.Referrer)
                            header(HttpHeaders.Referrer, "https://gu.qq.com/")
                            if (attempt > 0 || url == URL_TENCENT_NEW_FQKLINE) {
                                header(HttpHeaders.Connection, "close")
                            }
                            timeout {
                                requestTimeoutMillis = 8_000
                                socketTimeoutMillis = 8_000
                            }
                            parameter("param", param)
                        }.bodyAsText()
                        val bars = parseTencentKlinePayload(
                            rawJson = raw,
                            tencentCode = code,
                            periodKey = periodKey,
                            fqPrefix = fqPrefix
                        )
                        if (bars.isNotEmpty()) return bars
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        lastError = e
                        if (attempt == 0) delay(150L)
                    }
                }
            }
        }
        if (lastError != null) throw lastError
        return emptyList()
    }

    private suspend fun fetchSinaKlines(
        symbol: String,
        klt: Int,
        limit: Int,
        secIdHint: String
    ): List<CandleBar> {
        val aShareCodes = candidateTencentCodes(symbol, secIdHint)
            .filter { it.startsWith("sh") || it.startsWith("sz") || it.startsWith("bj") }
        if (aShareCodes.isEmpty()) return emptyList()

        // 周K / 月K 拉取更多日线后在本地精准聚合成完整周期 K 线
        val requestLen = when (klt) {
            102 -> (limit * 5).coerceIn(300, 1023)
            103 -> 1023
            else -> limit.coerceIn(60, 500)
        }
        var lastError: Exception? = null
        for (code in aShareCodes) {
            try {
                val raw = httpClient.get(URL_SINA_KLINE) {
                    headers.remove(HttpHeaders.Referrer)
                    header(HttpHeaders.Referrer, "https://finance.sina.com.cn/")
                    header(HttpHeaders.Connection, "close")
                    parameter("symbol", code)
                    parameter("scale", 240)
                    parameter("ma", "no")
                    parameter("datalen", requestLen)
                }.bodyAsText()
                val daily = parseSinaKlinePayload(raw)
                if (daily.isNotEmpty()) {
                    return when (klt) {
                        102 -> aggregateBarsByPeriod(daily, isMonthly = false).takeLast(limit)
                        103 -> aggregateBarsByPeriod(daily, isMonthly = true).takeLast(limit)
                        else -> daily.takeLast(limit)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            }
        }
        if (lastError != null) throw lastError
        return emptyList()
    }

    private suspend fun fetchTencentMinuteTrends(symbol: String, secIdHint: String): TrendSeries? {
        for (code in candidateTencentCodes(symbol, secIdHint)) {
            repeat(2) { attempt ->
                val raw = runCatching {
                    httpClient.get(URL_TENCENT_MINUTE) {
                        headers.remove(HttpHeaders.Referrer)
                        header(HttpHeaders.Referrer, "https://gu.qq.com/")
                        if (attempt > 0) header(HttpHeaders.Connection, "close")
                        parameter("code", code)
                    }.bodyAsText()
                }.getOrNull() ?: return@repeat
                val parsed = parseTencentMinutePayload(raw, code)
                if (parsed != null && parsed.points.isNotEmpty()) return parsed
            }
        }
        return null
    }

    private suspend fun fetchTencentFiveDayTrends(symbol: String, secIdHint: String): TrendSeries? {
        for (code in candidateTencentCodes(symbol, secIdHint)) {
            repeat(2) { attempt ->
                val raw = runCatching {
                    httpClient.get(URL_TENCENT_FIVE_DAY) {
                        headers.remove(HttpHeaders.Referrer)
                        header(HttpHeaders.Referrer, "https://gu.qq.com/")
                        if (attempt > 0) header(HttpHeaders.Connection, "close")
                        parameter("code", code)
                    }.bodyAsText()
                }.getOrNull() ?: return@repeat
                val parsed = parseTencentFiveDayPayload(raw, code)
                if (parsed != null && parsed.points.isNotEmpty()) return parsed
            }
        }
        return null
    }

    override suspend fun getStockAnnouncements(
        symbol: String,
        lookbackDays: Int,
        forceRefresh: Boolean
    ): ApiResult<StockAnnouncementDigest> = runSafe {
        val clean = symbol.trim()
        val nowSh = ZonedDateTime.now(SHANGHAI_ZONE)
        val today = nowSh.toLocalDate()
        val safeLookback = lookbackDays.coerceIn(7, 90)
        if (!AnnouncementRiskClassifier.isSupportedAShare(clean)) {
            return@runSafe StockAnnouncementDigest(
                symbol = clean,
                tradeDate = today.toString(),
                lookbackDays = safeLookback,
                sourceUsed = "UNSUPPORTED_MARKET",
                fetchedAt = nowSh.format(ISO_TIME_FMT)
            )
        }

        val cacheKey = "$clean|$safeLookback"
        val nowMs = System.currentTimeMillis()
        if (!forceRefresh) {
            announcementCache[cacheKey]?.let { (ts, cached) ->
                if (nowMs - ts <= ANNOUNCEMENT_CACHE_TTL_MS) return@runSafe cached
            }
        }

        val cninfoItems = runCatching { fetchCninfoAnnouncements(clean, today, safeLookback) }.getOrNull()
        val (sourceUsed, rawItems) = if (cninfoItems != null) {
            "巨潮资讯(Cninfo)" to cninfoItems
        } else {
            val emItems = fetchEastmoneyAnnouncements(clean)
                ?: throw IllegalStateException("巨潮资讯与东方财富公告接口均暂不可用")
            "东方财富公告" to emItems
        }

        val digest = AnnouncementRiskClassifier.buildDigest(
            symbol = clean,
            asOfDate = today,
            lookbackDays = safeLookback,
            rawItems = rawItems,
            sourceUsed = sourceUsed,
            fetchedAt = nowSh.format(ISO_TIME_FMT)
        )
        announcementCache[cacheKey] = System.currentTimeMillis() to digest
        digest
    }

    private suspend fun fetchCninfoAnnouncements(
        symbol: String,
        asOfDate: LocalDate,
        lookbackDays: Int
    ): List<StockAnnouncementItem>? {
        val orgId = resolveCninfoOrgId(symbol) ?: return null
        val isShanghai = symbol.startsWith("6")
        val column = if (isShanghai) "sse" else "szse"
        val plate = if (isShanghai) "sh" else "sz"
        val startDate = asOfDate.minusDays(lookbackDays.toLong()).toString()
        val endDate = asOfDate.toString()

        val raw = httpClient.submitForm(
            url = URL_CNINFO_HIS_ANN,
            formParameters = Parameters.build {
                append("stock", "$symbol,$orgId")
                append("tabName", "fulltext")
                append("pageSize", "30")
                append("pageNum", "1")
                append("column", column)
                append("plate", plate)
                append("seDate", "$startDate~$endDate")
                append("isHLtitle", "true")
            }
        ) {
            headers.remove(HttpHeaders.Referrer)
            header(HttpHeaders.Referrer, "https://www.cninfo.com.cn/new/disclosure/stock?stockCode=$symbol&orgId=$orgId")
            header("X-Requested-With", "XMLHttpRequest")
        }.bodyAsText()
        return parseCninfoAnnouncementsPayload(raw, symbol)
    }

    private suspend fun resolveCninfoOrgId(symbol: String): String? {
        cninfoOrgIdCache[symbol]?.let { return it }
        val raw = httpClient.post(URL_CNINFO_TOP_SEARCH) {
            headers.remove(HttpHeaders.Referrer)
            header(HttpHeaders.Referrer, "https://www.cninfo.com.cn/new/index")
            parameter("keyWord", symbol)
            parameter("maxNum", 8)
        }.bodyAsText()
        val orgId = parseCninfoOrgIdPayload(raw, symbol)
        if (!orgId.isNullOrBlank()) {
            cninfoOrgIdCache[symbol] = orgId
        }
        return orgId
    }

    private suspend fun fetchEastmoneyAnnouncements(symbol: String): List<StockAnnouncementItem>? {
        val raw = httpClient.get(URL_EASTMONEY_ANN) {
            headers.remove(HttpHeaders.Referrer)
            header(HttpHeaders.Referrer, "https://data.eastmoney.com/")
            parameter("sr", -1)
            parameter("page_size", 30)
            parameter("page_index", 1)
            parameter("ann_type", "A")
            parameter("client_source", "web")
            parameter("stock_list", symbol)
            parameter("f_node", 0)
            parameter("s_node", 0)
        }.bodyAsText()
        return parseEastmoneyAnnouncementsPayload(raw, symbol)
    }

    override suspend fun loadAnnouncementDocument(
        item: StockAnnouncementItem,
        cacheDir: File
    ): ApiResult<AnnouncementDocumentContent> = runSafe {
        val rawUrl = item.detailUrl.trim()
        if (rawUrl.isBlank()) {
            throw IllegalStateException("该公告缺少原文链接")
        }

        val dir = File(cacheDir, "announcements").apply { mkdirs() }
        var resolvedPdfUrl: String? = rawUrl.takeIf { it.contains(".pdf", ignoreCase = true) }
        var fallbackTitle = item.title
        var fallbackBody: String? = null

        // 若链接不是直链 PDF（如东财 HTML 详情页），先查东财内容接口获取直链 PDF 与纯文本正文
        if (resolvedPdfUrl == null) {
            val artCode = extractEastmoneyArtCode(item.id, rawUrl)
            if (artCode != null) {
                val emDetail = runCatching { fetchEastmoneyAnnouncementDetail(artCode) }.getOrNull()
                if (emDetail != null) {
                    if (!emDetail.pdfUrl.isNullOrBlank()) resolvedPdfUrl = emDetail.pdfUrl
                    if (emDetail.title.isNotBlank()) fallbackTitle = emDetail.title
                    if (emDetail.content.isNotBlank()) fallbackBody = emDetail.content
                }
            }
        }

        if (resolvedPdfUrl != null) {
            val pdfResult = runCatching { downloadAndCachePdf(resolvedPdfUrl, item.id, dir) }.getOrNull()
            if (pdfResult != null) {
                return@runSafe AnnouncementDocumentContent.PdfFile(
                    filePath = pdfResult.absolutePath,
                    resolvedUrl = resolvedPdfUrl
                )
            }
        }

        if (!fallbackBody.isNullOrBlank()) {
            return@runSafe AnnouncementDocumentContent.PlainText(
                title = fallbackTitle,
                body = fallbackBody,
                resolvedUrl = rawUrl
            )
        }

        throw IllegalStateException("公告 PDF 下载或解析失败，可尝试使用外部浏览器打开")
    }

    private data class EastmoneyNoticeDetail(
        val title: String,
        val content: String,
        val pdfUrl: String?
    )

    private suspend fun fetchEastmoneyAnnouncementDetail(artCode: String): EastmoneyNoticeDetail? {
        val raw = httpClient.get(URL_EASTMONEY_ANN_CONTENT) {
            headers.remove(HttpHeaders.Referrer)
            header(HttpHeaders.Referrer, "https://data.eastmoney.com/")
            parameter("art_code", artCode)
            parameter("client_source", "web")
            parameter("page_index", 1)
        }.bodyAsText()
        val root = runCatching { tencentJson.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        val dataObj = root["data"] as? JsonObject ?: return null
        val title = (dataObj["notice_title"] as? JsonPrimitive)?.content?.trim().orEmpty()
        val content = (dataObj["notice_content"] as? JsonPrimitive)?.content?.trim().orEmpty()
        val attachUrl = (dataObj["attach_url"] as? JsonPrimitive)?.content?.trim()
            ?.takeIf { it.startsWith("http", ignoreCase = true) && it.contains(".pdf", ignoreCase = true) }
        return EastmoneyNoticeDetail(title = title, content = content, pdfUrl = attachUrl)
    }

    private suspend fun downloadAndCachePdf(
        pdfUrl: String,
        itemId: String,
        dir: File
    ): File {
        val safeKey = "${itemId}_${pdfUrl.hashCode().toUInt()}".replace(Regex("[^A-Za-z0-9_-]"), "_")
        val target = File(dir, "$safeKey.pdf")
        if (target.exists() && isValidPdfFile(target)) {
            target.setLastModified(System.currentTimeMillis())
            return target
        }

        val referer = if (pdfUrl.contains("cninfo.com.cn", ignoreCase = true)) {
            "https://www.cninfo.com.cn/"
        } else {
            "https://data.eastmoney.com/"
        }

        val bytes = httpClient.get(pdfUrl) {
            headers.remove(HttpHeaders.Referrer)
            header(HttpHeaders.Referrer, referer)
            timeout {
                requestTimeoutMillis = 25_000
                socketTimeoutMillis = 25_000
            }
        }.bodyAsBytes()

        if (bytes.size < 100 || !hasPdfMagicHeader(bytes)) {
            throw IllegalStateException("返回的不是有效 PDF 文档")
        }
        if (bytes.size > MAX_PDF_BYTES) {
            throw IllegalStateException("公告 PDF 超过 25MB，建议使用外部浏览器查看")
        }

        val tmp = File(dir, "$safeKey.tmp")
        tmp.writeBytes(bytes)
        if (target.exists()) target.delete()
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
        pruneOldPdfCache(dir, maxFiles = 20)
        return target
    }

    private fun extractEastmoneyArtCode(id: String, url: String): String? {
        if (id.startsWith("AN", ignoreCase = true) && id.length >= 10) return id
        val m = Regex("""/(AN[A-Za-z0-9]+)\.html""", RegexOption.IGNORE_CASE).find(url)
        return m?.groupValues?.getOrNull(1)
    }

    private fun hasPdfMagicHeader(bytes: ByteArray): Boolean {
        val limit = minOf(bytes.size, 64)
        val header = String(bytes, 0, limit, Charsets.US_ASCII)
        return header.contains("%PDF-")
    }

    private fun isValidPdfFile(file: File): Boolean {
        if (!file.isFile || file.length() < 100L) return false
        return runCatching {
            file.inputStream().use { ins ->
                val buf = ByteArray(64)
                val read = ins.read(buf)
                read >= 5 && hasPdfMagicHeader(buf.copyOf(read))
            }
        }.getOrDefault(false)
    }

    private fun pruneOldPdfCache(dir: File, maxFiles: Int) {
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".pdf") } ?: return
        if (files.size <= maxFiles) return
        files.sortedBy { it.lastModified() }
            .take(files.size - maxFiles)
            .forEach { runCatching { it.delete() } }
    }

    private suspend inline fun <T> runSafe(crossinline block: suspend () -> T): ApiResult<T> =
        withContext(Dispatchers.IO) {
            try {
                ApiResult.Success(block())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ApiResult.Error(e)
            }
        }

    private companion object {
        const val URL_BATCH_QUOTES = "https://push2.eastmoney.com/api/qt/ulist.np/get"
        const val URL_BATCH_QUOTES_MIRROR_1 = "https://82.push2.eastmoney.com/api/qt/ulist.np/get"
        const val URL_BATCH_QUOTES_MIRROR_2 = "https://push2delay.eastmoney.com/api/qt/ulist.np/get"
        val EASTMONEY_BATCH_URLS = listOf(URL_BATCH_QUOTES, URL_BATCH_QUOTES_MIRROR_1, URL_BATCH_QUOTES_MIRROR_2)

        const val URL_MARKET_RANK = "https://push2.eastmoney.com/api/qt/clist/get"
        const val URL_MARKET_RANK_MIRROR_1 = "https://82.push2.eastmoney.com/api/qt/clist/get"
        const val URL_MARKET_RANK_MIRROR_2 = "https://push2delay.eastmoney.com/api/qt/clist/get"
        val EASTMONEY_RANK_URLS = listOf(URL_MARKET_RANK, URL_MARKET_RANK_MIRROR_1, URL_MARKET_RANK_MIRROR_2)

        const val URL_STOCK_GET = "https://push2.eastmoney.com/api/qt/stock/get"
        const val URL_STOCK_GET_MIRROR_1 = "https://82.push2.eastmoney.com/api/qt/stock/get"
        const val URL_STOCK_GET_MIRROR_2 = "https://push2delay.eastmoney.com/api/qt/stock/get"
        val EASTMONEY_STOCK_GET_URLS = listOf(URL_STOCK_GET, URL_STOCK_GET_MIRROR_1, URL_STOCK_GET_MIRROR_2)

        const val URL_TRENDS = "https://push2his.eastmoney.com/api/qt/stock/trends2/get"
        const val URL_KLINE = "https://push2his.eastmoney.com/api/qt/stock/kline/get"
        const val URL_SUGGEST = "https://searchadapter.eastmoney.com/api/suggest/get"

        const val URL_TENCENT_QT = "https://qt.gtimg.cn/q"
        const val URL_TENCENT_A_RANK = "https://proxy.finance.qq.com/cgi/cgi-bin/rank/hs/getBoardRankList"
        const val URL_TENCENT_FQKLINE = "https://web.ifzq.gtimg.cn/appstock/app/fqkline/get"
        const val URL_TENCENT_NEW_FQKLINE = "https://proxy.finance.qq.com/ifzqgtimg/appstock/app/newfqkline/get"
        const val URL_TENCENT_INDEX_KLINE = "https://web.ifzq.gtimg.cn/appstock/app/kline/kline"
        const val URL_TENCENT_MINUTE = "https://web.ifzq.gtimg.cn/appstock/app/minute/query"
        const val URL_TENCENT_FIVE_DAY = "https://web.ifzq.gtimg.cn/appstock/app/day/query"
        const val URL_SINA_QUOTE = "https://hq.sinajs.cn/list="
        const val URL_SINA_RANK = "https://vip.stock.finance.sina.com.cn/quotes_service/api/json_v2.php/Market_Center.getHQNodeData"
        const val URL_SINA_KLINE = "https://money.finance.sina.com.cn/quotes_service/api/json_v2.php/CN_MarketData.getKLineData"
        const val URL_CNINFO_TOP_SEARCH = "https://www.cninfo.com.cn/new/information/topSearch/query"
        const val URL_CNINFO_HIS_ANN = "https://www.cninfo.com.cn/new/hisAnnouncement/query"
        const val URL_EASTMONEY_ANN = "https://np-anotice-stock.eastmoney.com/api/security/ann"
        const val URL_EASTMONEY_ANN_CONTENT = "https://np-cnotice-stock.eastmoney.com/api/content/ann"
        const val MAX_PDF_BYTES = 25 * 1024 * 1024
        const val ANNOUNCEMENT_CACHE_TTL_MS = 30 * 60_000L
        val GB18030: Charset = Charset.forName("GB18030")
        val SHANGHAI_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")
        val ISO_TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    }
}

private val tencentJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
}

internal fun secIdToTencentCode(secId: String): String? {
    val clean = secId.trim()
    if (!clean.contains('.')) return null
    val market = clean.substringBefore('.')
    val code = clean.substringAfter('.')
    return when (market) {
        "1" -> "sh$code"
        "0" -> if (code.startsWith("8") || code.startsWith("4") || code.startsWith("92")) "bj$code" else "sz$code"
        "116" -> "hk${code.padStart(5, '0')}"
        "105" -> "us${code.uppercase(Locale.US)}.OQ"
        "106" -> "us${code.uppercase(Locale.US)}.N"
        "107" -> "us${code.uppercase(Locale.US)}.AM"
        else -> null
    }
}

internal fun candidateTencentCodes(symbol: String, secIdHint: String = ""): List<String> = buildList {
    secIdToTencentCode(secIdHint)?.let { add(it) }
    val raw = symbol.trim()
    if (raw.isEmpty()) return@buildList
    val lower = raw.lowercase(Locale.US)
    if (lower.startsWith("sh") || lower.startsWith("sz") || lower.startsWith("bj") ||
        lower.startsWith("hk") || lower.startsWith("us")
    ) {
        add(raw)
        return@buildList
    }
    if (raw.all { it.isDigit() }) {
        when {
            raw.length == 6 && raw.startsWith("6") -> add("sh$raw")
            raw.length == 6 && (raw.startsWith("0") || raw.startsWith("3")) -> add("sz$raw")
            raw.length == 6 && (raw.startsWith("8") || raw.startsWith("4") || raw.startsWith("9")) -> {
                add("bj$raw")
                add("sz$raw")
            }
            raw.length <= 5 -> add("hk${raw.padStart(5, '0')}")
            else -> {
                add("sh$raw")
                add("sz$raw")
            }
        }
    } else {
        val upper = raw.uppercase(Locale.US)
        add("us$upper.OQ")
        add("us$upper.N")
        add("us$upper.AM")
        add("us$upper")
    }
}.distinct()

internal fun parseTencentKlinePayload(
    rawJson: String,
    tencentCode: String,
    periodKey: String,
    fqPrefix: String
): List<CandleBar> {
    val root = runCatching { tencentJson.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return emptyList()
    val dataObj = root["data"] as? JsonObject ?: return emptyList()
    val stockObj = (dataObj[tencentCode] as? JsonObject)
        ?: dataObj.values.firstOrNull { it is JsonObject }?.jsonObject
        ?: return emptyList()

    val candidateKeys = buildList {
        if (fqPrefix.isNotBlank()) add("$fqPrefix$periodKey")
        add(periodKey)
        add("qfq$periodKey")
    }.distinct()

    val rows: JsonArray = candidateKeys.firstNotNullOfOrNull { key ->
        (stockObj[key] as? JsonArray)?.takeIf { it.isNotEmpty() }
    } ?: return emptyList()

    val initialPrevClose = (stockObj["prec"] as? JsonPrimitive)?.content?.toDoubleOrNull()

    val rawBars = rows.mapNotNull { elem ->
        val arr = elem as? JsonArray ?: return@mapNotNull null
        if (arr.size < 6) return@mapNotNull null
        val date = (arr[0] as? JsonPrimitive)?.content?.trim().orEmpty()
        val open = (arr[1] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: return@mapNotNull null
        val close = (arr[2] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: return@mapNotNull null
        val high = (arr[3] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: return@mapNotNull null
        val low = (arr[4] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: return@mapNotNull null
        val vol = (arr[5] as? JsonPrimitive)?.content?.toDoubleOrNull()?.toLong() ?: 0L
        if (date.isBlank() || close <= 0.0) return@mapNotNull null
        CandleBar(
            date = date,
            open = open,
            high = high,
            low = low,
            close = close,
            volume = vol,
            turnover = Double.NaN,
            amplitude = Double.NaN,
            changeRate = Double.NaN,
            changeAmount = Double.NaN,
            turnoverRate = Double.NaN
        )
    }

    if (rawBars.isEmpty()) return emptyList()

    // 按日期去重并升序排列，再根据前一根收盘价精确补全涨跌额、涨跌幅、振幅及 MA5/10/20/60
    val sorted = rawBars.associateBy { it.date }.values.sortedBy { it.date }
    val enriched = sorted.mapIndexed { idx, bar ->
        val prevClose = if (idx == 0) {
            initialPrevClose?.takeIf { it > 0.0 } ?: bar.open
        } else {
            sorted[idx - 1].close
        }
        val delta = bar.close - prevClose
        val pct = if (prevClose > 0.0) (delta / prevClose) * 100.0 else Double.NaN
        val amp = if (prevClose > 0.0) ((bar.high - bar.low) / prevClose) * 100.0 else Double.NaN
        bar.copy(
            changeAmount = delta,
            changeRate = pct,
            amplitude = amp
        )
    }

    return enriched.withMovingAverages()
}

internal fun parseTencentMinutePayload(rawJson: String, tencentCode: String): TrendSeries? {
    val root = runCatching { tencentJson.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return null
    val dataObj = root["data"] as? JsonObject ?: return null
    val stockObj = (dataObj[tencentCode] as? JsonObject) ?: return null
    val innerData = stockObj["data"] as? JsonObject ?: return null
    val lines = innerData["data"] as? JsonArray ?: return null
    if (lines.isEmpty()) return null

    val qtObj = stockObj["qt"] as? JsonObject
    val qtArr = qtObj?.get(tencentCode) as? JsonArray
    val preCloseFromQt = (qtArr?.getOrNull(4) as? JsonPrimitive)?.content?.toDoubleOrNull()
    val dateStr = (innerData["date"] as? JsonPrimitive)?.content.orEmpty()
    val formattedDate = if (dateStr.length == 8) {
        "${dateStr.substring(0, 4)}-${dateStr.substring(4, 6)}-${dateStr.substring(6, 8)}"
    } else ""

    var prevCumVol = 0L
    val points = lines.mapNotNull { elem ->
        val text = (elem as? JsonPrimitive)?.content?.trim() ?: return@mapNotNull null
        val parts = text.split(' ')
        if (parts.size < 3) return@mapNotNull null
        val hhmm = parts[0]
        val timeText = if (hhmm.length == 4) {
            val hm = "${hhmm.substring(0, 2)}:${hhmm.substring(2, 4)}"
            if (formattedDate.isNotBlank()) "$formattedDate $hm" else hm
        } else hhmm
        val price = parts[1].toDoubleOrNull() ?: return@mapNotNull null
        val cumVol = parts[2].toDoubleOrNull()?.toLong() ?: prevCumVol
        val cumTurnover = parts.getOrNull(3)?.toDoubleOrNull() ?: 0.0
        val barVol = (cumVol - prevCumVol).coerceAtLeast(0L)
        prevCumVol = cumVol
        val avgPrice = if (cumVol > 0L && cumTurnover > 0.0 && (tencentCode.startsWith("sh") || tencentCode.startsWith("sz") || tencentCode.startsWith("bj"))) {
            (cumTurnover / (cumVol * 100.0)).takeIf { it > price * 0.5 && it < price * 1.5 } ?: price
        } else {
            price
        }
        TrendPoint(time = timeText, price = price, avgPrice = avgPrice, volume = barVol)
    }
    if (points.isEmpty()) return null
    val preClose = preCloseFromQt?.takeIf { it > 0.0 } ?: points.first().price
    return TrendSeries(preClose = preClose, points = points)
}

internal fun parseTencentFiveDayPayload(rawJson: String, tencentCode: String): TrendSeries? {
    val root = runCatching { tencentJson.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return null
    val dataObj = root["data"] as? JsonObject ?: return null
    val stockObj = (dataObj[tencentCode] as? JsonObject)
        ?: dataObj.values.firstOrNull { it is JsonObject }?.jsonObject
        ?: return null
    val daysArr = stockObj["data"] as? JsonArray ?: return null
    if (daysArr.isEmpty()) return null

    val dayObjects = daysArr.mapNotNull { it as? JsonObject }
        .sortedBy { (it["date"] as? JsonPrimitive)?.content.orEmpty() }
    if (dayObjects.isEmpty()) return null

    val isAShare = tencentCode.startsWith("sh") || tencentCode.startsWith("sz") || tencentCode.startsWith("bj")
    val firstDayPreClose = (dayObjects.first()["prec"] as? JsonPrimitive)?.content?.toDoubleOrNull()
    val allPoints = mutableListOf<TrendPoint>()

    for (dayObj in dayObjects) {
        val dateStr = (dayObj["date"] as? JsonPrimitive)?.content.orEmpty()
        val formattedDate = if (dateStr.length == 8) {
            "${dateStr.substring(0, 4)}-${dateStr.substring(4, 6)}-${dateStr.substring(6, 8)}"
        } else dateStr
        val lines = dayObj["data"] as? JsonArray ?: continue
        var prevCumVol = 0L
        for (elem in lines) {
            val text = (elem as? JsonPrimitive)?.content?.trim() ?: continue
            val parts = text.split(' ')
            if (parts.size < 3) continue
            val hhmm = parts[0]
            val timeText = if (hhmm.length == 4) {
                val hm = "${hhmm.substring(0, 2)}:${hhmm.substring(2, 4)}"
                if (formattedDate.isNotBlank()) "$formattedDate $hm" else hm
            } else hhmm
            val price = parts[1].toDoubleOrNull() ?: continue
            val cumVol = parts[2].toDoubleOrNull()?.toLong() ?: prevCumVol
            val cumTurnover = parts.getOrNull(3)?.toDoubleOrNull() ?: 0.0
            val barVol = (cumVol - prevCumVol).coerceAtLeast(0L)
            prevCumVol = cumVol
            val avgPrice = if (isAShare && cumVol > 0L && cumTurnover > 0.0) {
                (cumTurnover / (cumVol * 100.0)).takeIf { it > price * 0.5 && it < price * 1.5 } ?: price
            } else {
                price
            }
            allPoints += TrendPoint(time = timeText, price = price, avgPrice = avgPrice, volume = barVol)
        }
    }
    if (allPoints.isEmpty()) return null
    val preClose = firstDayPreClose?.takeIf { it > 0.0 } ?: allPoints.first().price
    return TrendSeries(preClose = preClose, points = allPoints)
}

internal fun parseSinaKlinePayload(rawJson: String): List<CandleBar> {
    val arr = runCatching { tencentJson.parseToJsonElement(rawJson).jsonArray }.getOrNull() ?: return emptyList()
    val rawBars = arr.mapNotNull { elem ->
        val obj = elem as? JsonObject ?: return@mapNotNull null
        val date = (obj["day"] as? JsonPrimitive)?.content?.trim().orEmpty()
        val open = (obj["open"] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: return@mapNotNull null
        val high = (obj["high"] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: return@mapNotNull null
        val low = (obj["low"] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: return@mapNotNull null
        val close = (obj["close"] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: return@mapNotNull null
        // 新浪财经 volume 单位为股，换算为手(/100) 与腾讯/东财统一
        val volLots = ((obj["volume"] as? JsonPrimitive)?.content?.toDoubleOrNull()?.toLong() ?: 0L) / 100L
        if (date.isBlank() || close <= 0.0) return@mapNotNull null
        CandleBar(
            date = date,
            open = open,
            high = high,
            low = low,
            close = close,
            volume = volLots,
            turnover = Double.NaN,
            amplitude = Double.NaN,
            changeRate = Double.NaN,
            changeAmount = Double.NaN,
            turnoverRate = Double.NaN
        )
    }
    return enrichCandleDerivedMetrics(rawBars)
}

internal fun aggregateBarsByPeriod(
    dailyBars: List<CandleBar>,
    isMonthly: Boolean
): List<CandleBar> {
    if (dailyBars.isEmpty()) return emptyList()
    val sorted = dailyBars.associateBy { it.date }.values.sortedBy { it.date }
    val weekFields = WeekFields.ISO
    val grouped = linkedMapOf<String, MutableList<CandleBar>>()

    for (bar in sorted) {
        val bucketKey = if (isMonthly) {
            bar.date.take(7)
        } else {
            val d = runCatching { LocalDate.parse(bar.date.take(10)) }.getOrNull()
            if (d != null) {
                "${d.get(weekFields.weekBasedYear())}-W${d.get(weekFields.weekOfWeekBasedYear())}"
            } else {
                bar.date
            }
        }
        grouped.getOrPut(bucketKey) { mutableListOf() }.add(bar)
    }

    val aggregated = grouped.values.map { chunk ->
        val first = chunk.first()
        val last = chunk.last()
        CandleBar(
            date = last.date,
            open = first.open,
            high = chunk.maxOf { it.high },
            low = chunk.minOf { it.low },
            close = last.close,
            volume = chunk.sumOf { it.volume },
            turnover = Double.NaN,
            amplitude = Double.NaN,
            changeRate = Double.NaN,
            changeAmount = Double.NaN,
            turnoverRate = Double.NaN
        )
    }
    return enrichCandleDerivedMetrics(aggregated)
}

private fun enrichCandleDerivedMetrics(
    rawBars: List<CandleBar>,
    initialPrevClose: Double? = null
): List<CandleBar> {
    if (rawBars.isEmpty()) return emptyList()
    val sorted = rawBars.associateBy { it.date }.values.sortedBy { it.date }
    val enriched = sorted.mapIndexed { idx, bar ->
        val prevClose = if (idx == 0) {
            initialPrevClose?.takeIf { it > 0.0 } ?: bar.open
        } else {
            sorted[idx - 1].close
        }
        val delta = bar.close - prevClose
        val pct = if (prevClose > 0.0) (delta / prevClose) * 100.0 else Double.NaN
        val amp = if (prevClose > 0.0) ((bar.high - bar.low) / prevClose) * 100.0 else Double.NaN
        bar.copy(
            changeAmount = delta,
            changeRate = pct,
            amplitude = amp
        )
    }
    return enriched.withMovingAverages()
}

internal fun parseCninfoOrgIdPayload(rawJson: String, symbol: String): String? {
    val arr = runCatching { tencentJson.parseToJsonElement(rawJson).jsonArray }.getOrNull() ?: return null
    for (el in arr) {
        val obj = el as? JsonObject ?: continue
        val code = (obj["code"] as? JsonPrimitive)?.content?.trim().orEmpty()
        if (code == symbol) {
            val orgId = (obj["orgId"] as? JsonPrimitive)?.content?.trim().orEmpty()
            if (orgId.isNotBlank()) return orgId
        }
    }
    return null
}

internal fun parseCninfoAnnouncementsPayload(rawJson: String, symbol: String): List<StockAnnouncementItem>? {
    val root = runCatching { tencentJson.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return null
    if (!root.containsKey("announcements")) return null
    val arr = root["announcements"] as? JsonArray ?: return emptyList()
    val shanghaiZone = ZoneId.of("Asia/Shanghai")
    val out = mutableListOf<StockAnnouncementItem>()
    for (el in arr) {
        val obj = el as? JsonObject ?: continue
        val title = AnnouncementRiskClassifier.cleanTitle((obj["announcementTitle"] as? JsonPrimitive)?.content.orEmpty())
        if (title.isBlank()) continue
        val annTimeMs = (obj["announcementTime"] as? JsonPrimitive)?.longOrNull ?: continue
        val pubDate = Instant.ofEpochMilli(annTimeMs).atZone(shanghaiZone).toLocalDate().toString()
        val annId = (obj["announcementId"] as? JsonPrimitive)?.content?.trim().orEmpty()
            .ifBlank { "${symbol}_${annTimeMs}_${title.hashCode()}" }
        val adjunctUrl = (obj["adjunctUrl"] as? JsonPrimitive)?.content?.trim().orEmpty()
        val detailUrl = if (adjunctUrl.isNotBlank()) {
            if (adjunctUrl.startsWith("http")) adjunctUrl else "https://static.cninfo.com.cn/${adjunctUrl.trimStart('/')}"
        } else {
            "https://www.cninfo.com.cn/new/disclosure/stock?stockCode=$symbol"
        }
        val category = (obj["announcementTypeName"] as? JsonPrimitive)?.content?.trim().orEmpty()
        val classified = AnnouncementRiskClassifier.classify(title, category)
        out += StockAnnouncementItem(
            id = annId,
            symbol = symbol,
            title = title,
            publishDate = pubDate,
            category = category,
            riskLevel = classified.level,
            riskTag = classified.tag,
            sourceName = "巨潮资讯",
            detailUrl = detailUrl
        )
    }
    return out
}

internal fun parseEastmoneyAnnouncementsPayload(rawJson: String, symbol: String): List<StockAnnouncementItem>? {
    val root = runCatching { tencentJson.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return null
    val dataObj = root["data"] as? JsonObject ?: return null
    val arr = dataObj["list"] as? JsonArray ?: return emptyList()
    val out = mutableListOf<StockAnnouncementItem>()
    for (el in arr) {
        val obj = el as? JsonObject ?: continue
        val title = AnnouncementRiskClassifier.cleanTitle((obj["title"] as? JsonPrimitive)?.content.orEmpty())
        if (title.isBlank()) continue
        val noticeDateRaw = (obj["notice_date"] as? JsonPrimitive)?.content?.trim().orEmpty()
        val pubDate = if (noticeDateRaw.length >= 10) noticeDateRaw.substring(0, 10) else continue
        val artCode = (obj["art_code"] as? JsonPrimitive)?.content?.trim().orEmpty()
        val cols = (obj["columns"] as? JsonArray).orEmpty().mapNotNull { c ->
            ((c as? JsonObject)?.get("column_name") as? JsonPrimitive)?.content?.trim()?.takeIf { it.isNotBlank() }
        }
        val category = cols.take(2).joinToString(" / ")
        val detailUrl = if (artCode.isNotBlank()) {
            "https://data.eastmoney.com/notices/detail/$symbol/$artCode.html"
        } else {
            "https://data.eastmoney.com/notices/stock/$symbol.html"
        }
        val classified = AnnouncementRiskClassifier.classify(title, category)
        out += StockAnnouncementItem(
            id = artCode.ifBlank { "${symbol}_${pubDate}_${title.hashCode()}" },
            symbol = symbol,
            title = title,
            publishDate = pubDate,
            category = category,
            riskLevel = classified.level,
            riskTag = classified.tag,
            sourceName = "东方财富",
            detailUrl = detailUrl
        )
    }
    return out
}

/**
 * 解析腾讯财经沪深 A 股实时排行（proxy.finance.qq.com/cgi/cgi-bin/rank/hs/getBoardRankList）。
 * - 优先保留沪深 A 股（sh/sz），与东财主创科口径一致；turnover 单位为万元，换算为亿元。
 */
internal fun parseTencentBoardRankPayload(rawJson: String, limit: Int = 20): List<Stock> {
    val root = runCatching { tencentJson.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return emptyList()
    val code = (root["code"] as? JsonPrimitive)?.content?.toIntOrNull() ?: -1
    if (code != 0) return emptyList()
    val dataObj = root["data"] as? JsonObject ?: return emptyList()
    val list = dataObj["rank_list"] as? JsonArray ?: return emptyList()

    val parsed = list.mapNotNull { el ->
        val obj = el as? JsonObject ?: return@mapNotNull null
        val fullCode = (obj["code"] as? JsonPrimitive)?.content?.trim()?.lowercase(Locale.US).orEmpty()
        if (!fullCode.startsWith("sh") && !fullCode.startsWith("sz")) return@mapNotNull null
        val symbol = fullCode.drop(2)
        if (symbol.length != 6) return@mapNotNull null
        val name = (obj["name"] as? JsonPrimitive)?.content?.trim().orEmpty()
        val price = (obj["zxj"] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: return@mapNotNull null
        if (name.isBlank() || price <= 0.0) return@mapNotNull null

        val mktNum = if (fullCode.startsWith("sh")) 1 else 0
        val secId = "$mktNum.$symbol"
        SecIdResolver.cache(symbol, secId)

        val changeAmount = (obj["zd"] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: 0.0
        val changeRate = (obj["zdf"] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: 0.0
        val turnoverWan = (obj["turnover"] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: 0.0
        val volumeLots = (obj["volume"] as? JsonPrimitive)?.content?.toDoubleOrNull()?.toLong() ?: 0L
        val turnoverRate = (obj["hsl"] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: Double.NaN
        val volumeRatio = (obj["lb"] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: Double.NaN
        val amplitude = (obj["zf"] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: Double.NaN
        val peRatio = (obj["pe_ttm"] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: Double.NaN
        val preClose = (price - changeAmount).takeIf { it > 0.0 } ?: Double.NaN

        Stock(
            symbol = symbol,
            name = name,
            market = MarketType.A_SHARE,
            currentPrice = price,
            changeAmount = changeAmount,
            changeRate = changeRate,
            volume = volumeLots,
            turnover = turnoverWan / 10_000.0,
            secId = secId,
            preClose = preClose,
            turnoverRate = turnoverRate,
            amplitude = amplitude,
            volumeRatio = volumeRatio,
            peRatio = peRatio
        )
    }
    return parsed.take(limit)
}

/**
 * 解析新浪财经全市场 A 股排行（Market_Center.getHQNodeData）。
 * - 优先保留沪深 A 股（sh/sz），amount 单位为元，换算为亿元；volume 单位为股，换算为手。
 */
internal fun parseSinaMarketRankPayload(rawJson: String, limit: Int = 20): List<Stock> {
    val arr = runCatching { tencentJson.parseToJsonElement(rawJson).jsonArray }.getOrNull() ?: return emptyList()
    val parsed = arr.mapNotNull { el ->
        val obj = el as? JsonObject ?: return@mapNotNull null
        val fullSymbol = (obj["symbol"] as? JsonPrimitive)?.content?.trim()?.lowercase(Locale.US).orEmpty()
        if (!fullSymbol.startsWith("sh") && !fullSymbol.startsWith("sz")) return@mapNotNull null
        val symbol = (obj["code"] as? JsonPrimitive)?.content?.trim().orEmpty().ifBlank { fullSymbol.drop(2) }
        if (symbol.length != 6) return@mapNotNull null
        val name = (obj["name"] as? JsonPrimitive)?.content?.trim().orEmpty()
        val price = (obj["trade"] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: return@mapNotNull null
        if (name.isBlank() || price <= 0.0) return@mapNotNull null

        val mktNum = if (fullSymbol.startsWith("sh") || symbol.startsWith("6")) 1 else 0
        val secId = "$mktNum.$symbol"
        SecIdResolver.cache(symbol, secId)

        val changeAmount = (obj["pricechange"] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: 0.0
        val changeRate = (obj["changepercent"] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: 0.0
        val open = (obj["open"] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: Double.NaN
        val high = (obj["high"] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: Double.NaN
        val low = (obj["low"] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: Double.NaN
        val preClose = (obj["settlement"] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: Double.NaN
        val amplitude = if (!preClose.isNaN() && preClose > 0.0 && !high.isNaN() && !low.isNaN()) {
            ((high - low) / preClose) * 100.0
        } else Double.NaN
        val volumeShares = (obj["volume"] as? JsonPrimitive)?.content?.toDoubleOrNull()?.toLong() ?: 0L
        val amountYuan = (obj["amount"] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: 0.0
        val turnoverRate = (obj["turnoverratio"] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: Double.NaN
        val peRatio = (obj["per"] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: Double.NaN

        Stock(
            symbol = symbol,
            name = name,
            market = MarketType.A_SHARE,
            currentPrice = price,
            changeAmount = changeAmount,
            changeRate = changeRate,
            volume = volumeShares / 100L,
            turnover = amountYuan / 100_000_000.0,
            secId = secId,
            openPrice = open,
            highPrice = high,
            lowPrice = low,
            preClose = preClose,
            turnoverRate = turnoverRate,
            amplitude = amplitude,
            peRatio = peRatio
        )
    }
    return parsed.take(limit)
}

private val TENCENT_QT_TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMddHHmmss")
private val TENCENT_HK_TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm:ss")
private val SINA_QUOTE_TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
private val QUOTE_SHANGHAI_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")

/**
 * 解析腾讯财经批量/单股实时行情 `qt.gtimg.cn/q=sz002193,sh600519` 响应：
 * - 自动识别 A 股（sh/sz/bj）、港股（hk）与美股（us），精确区分 A 股成交额（万元）与港股成交额（港元）；
 * - 避免将港股 52 周高低点误写入涨跌停字段。
 */
internal fun parseTencentBatchQuotesPayload(
    rawText: String,
    secIdByCode: Map<String, String> = emptyMap()
): List<Stock> {
    if (rawText.isBlank()) return emptyList()
    return rawText.split(';')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .mapNotNull { line ->
            val eqIdx = line.indexOf('=')
            val varCode = if (eqIdx > 2) line.substring(0, eqIdx).removePrefix("v_").trim().lowercase(Locale.US) else ""
            parseTencentStockQuoteLine(line, fallbackSecId = secIdByCode[varCode])
        }
}

internal fun parseTencentStockQuoteLine(
    line: String,
    fallbackSecId: String? = null
): Stock? {
    val eqIdx = line.indexOf('=')
    val varCode = if (eqIdx > 0) line.substring(0, eqIdx).removePrefix("v_").trim().lowercase(Locale.US) else ""
    val startQuote = line.indexOf('"')
    val endQuote = line.lastIndexOf('"')
    if (startQuote < 0 || endQuote <= startQuote + 1) return null
    val parts = line.substring(startQuote + 1, endQuote).split('~')
    if (parts.size < 35) return null

    val name = parts[1].trim()
    val rawCode = parts[2].trim()
    if (rawCode.isBlank()) return null

    val isHk = varCode.startsWith("hk")
    val isUs = varCode.startsWith("us")
    val isAShare = varCode.startsWith("sh") || varCode.startsWith("sz") || varCode.startsWith("bj")

    val market = when {
        isHk -> MarketType.HK_SHARE
        isUs -> MarketType.US_SHARE
        isAShare -> MarketType.A_SHARE
        else -> fallbackSecId?.substringBefore('.')?.toIntOrNull()?.let { SecIdResolver.marketFromMktNum(it, rawCode) }
            ?: MarketType.A_SHARE
    }
    val symbol = if (isUs) rawCode.substringBefore('.').uppercase(Locale.US) else rawCode
    val resolvedSecId = fallbackSecId?.takeIf { it.contains('.') } ?: when {
        varCode.startsWith("sh") -> "1.$symbol"
        varCode.startsWith("sz") || varCode.startsWith("bj") -> "0.$symbol"
        isHk -> "116.${symbol.padStart(5, '0')}"
        isUs -> SecIdResolver.resolve(symbol, MarketType.US_SHARE)
        else -> SecIdResolver.resolve(symbol, market)
    }
    SecIdResolver.cache(symbol, resolvedSecId)

    val preClose = parts[4].toDoubleOrNull() ?: Double.NaN
    val rawPrice = parts[3].toDoubleOrNull()?.takeIf { it > 0.0 }
    val currentPrice = rawPrice ?: preClose.takeIf { !it.isNaN() && it > 0.0 } ?: return null
    val openPrice = parts[5].toDoubleOrNull()?.takeIf { it > 0.0 } ?: Double.NaN
    val volume = parts[6].toDoubleOrNull()?.toLong() ?: 0L
    val changeAmount = parts.getOrNull(31)?.toDoubleOrNull()
        ?: if (!preClose.isNaN() && preClose > 0.0) currentPrice - preClose else 0.0
    val changeRate = parts.getOrNull(32)?.toDoubleOrNull()
        ?: if (!preClose.isNaN() && preClose > 0.0) (changeAmount / preClose) * 100.0 else 0.0
    val highPrice = parts.getOrNull(33)?.toDoubleOrNull()?.takeIf { it > 0.0 } ?: Double.NaN
    val lowPrice = parts.getOrNull(34)?.toDoubleOrNull()?.takeIf { it > 0.0 } ?: Double.NaN

    // 成交额统一换算为「亿元」：A股 [35] 第三段为元（精确），[37] 为万元；港股 [37] 为港元
    val turnoverYi = if (isAShare) {
        val exactYuan = parts.getOrNull(35)?.split('/')?.getOrNull(2)?.toDoubleOrNull()
        val wan = parts.getOrNull(37)?.toDoubleOrNull()
        when {
            exactYuan != null && exactYuan > 0.0 -> exactYuan / 100_000_000.0
            wan != null && wan > 0.0 -> wan / 10_000.0
            else -> 0.0
        }
    } else {
        val yuan = parts.getOrNull(37)?.toDoubleOrNull() ?: 0.0
        if (yuan > 0.0) yuan / 100_000_000.0 else 0.0
    }

    val turnoverRate = parts.getOrNull(38)?.toDoubleOrNull()?.takeIf { it > 0.0 || isAShare } ?: Double.NaN
    val peRatio = parts.getOrNull(39)?.toDoubleOrNull() ?: Double.NaN
    val amplitude = parts.getOrNull(43)?.toDoubleOrNull() ?: Double.NaN
    val upperLimit = if (isAShare) parts.getOrNull(47)?.toDoubleOrNull()?.takeIf { it > 0.0 } ?: Double.NaN else Double.NaN
    val lowerLimit = if (isAShare) parts.getOrNull(48)?.toDoubleOrNull()?.takeIf { it > 0.0 } ?: Double.NaN else Double.NaN
    val volumeRatio = if (isAShare) parts.getOrNull(49)?.toDoubleOrNull()?.takeIf { it >= 0.0 } ?: Double.NaN else Double.NaN
    val statusToken = parts.getOrNull(40)?.trim().orEmpty().uppercase(Locale.US)
    val tradingStatusCode = if (statusToken == "S" || statusToken == "TP" || statusToken.contains("停")) 4 else 0

    val rawTime = parts.getOrNull(30)?.trim().orEmpty()
    val epochSec = when {
        rawTime.length == 14 && rawTime.all { it.isDigit() } -> runCatching {
            LocalDateTime.parse(rawTime, TENCENT_QT_TIME_FMT).atZone(QUOTE_SHANGHAI_ZONE).toEpochSecond()
        }.getOrDefault(0L)
        rawTime.length == 19 && rawTime.contains('/') -> runCatching {
            LocalDateTime.parse(rawTime, TENCENT_HK_TIME_FMT).atZone(QUOTE_SHANGHAI_ZONE).toEpochSecond()
        }.getOrDefault(0L)
        else -> 0L
    }
    val dataTime = if (epochSec > 0L) formatEpochSeconds(epochSec) else rawTime.takeLast(8)

    return Stock(
        symbol = symbol,
        name = name.ifBlank { symbol },
        market = market,
        currentPrice = currentPrice,
        changeAmount = changeAmount,
        changeRate = changeRate,
        volume = volume,
        turnover = turnoverYi,
        dataTime = dataTime,
        secId = resolvedSecId,
        openPrice = openPrice,
        highPrice = highPrice,
        lowPrice = lowPrice,
        preClose = preClose,
        turnoverRate = turnoverRate,
        amplitude = amplitude,
        volumeRatio = volumeRatio,
        peRatio = peRatio,
        upperLimit = upperLimit,
        lowerLimit = lowerLimit,
        tradingStatusCode = tradingStatusCode,
        quoteEpochSeconds = epochSec
    )
}

/**
 * 解析新浪财经实时盘口 `hq.sinajs.cn/list=sz002193` 响应。
 */
internal fun parseSinaStockQuoteLine(
    rawText: String,
    sinaCode: String,
    fallbackSecId: String? = null
): Stock? {
    val startQuote = rawText.indexOf('"')
    val endQuote = rawText.lastIndexOf('"')
    if (startQuote < 0 || endQuote <= startQuote + 1) return null
    val parts = rawText.substring(startQuote + 1, endQuote).split(',')
    if (parts.size < 32) return null

    val lower = sinaCode.trim().lowercase(Locale.US)
    val symbol = lower.drop(2)
    if (symbol.length != 6) return null
    val secId = fallbackSecId?.takeIf { it.contains('.') } ?: if (lower.startsWith("sh")) "1.$symbol" else "0.$symbol"
    SecIdResolver.cache(symbol, secId)

    val name = parts[0].trim().ifBlank { symbol }
    val open = parts[1].toDoubleOrNull()?.takeIf { it > 0.0 } ?: Double.NaN
    val preClose = parts[2].toDoubleOrNull() ?: Double.NaN
    val currentPrice = parts[3].toDoubleOrNull()?.takeIf { it > 0.0 }
        ?: preClose.takeIf { !it.isNaN() && it > 0.0 }
        ?: return null
    val high = parts[4].toDoubleOrNull()?.takeIf { it > 0.0 } ?: Double.NaN
    val low = parts[5].toDoubleOrNull()?.takeIf { it > 0.0 } ?: Double.NaN
    val volumeLots = (parts[8].toDoubleOrNull()?.toLong() ?: 0L) / 100L
    val turnoverYi = (parts[9].toDoubleOrNull() ?: 0.0) / 100_000_000.0
    val changeAmount = if (!preClose.isNaN() && preClose > 0.0) currentPrice - preClose else 0.0
    val changeRate = if (!preClose.isNaN() && preClose > 0.0) (changeAmount / preClose) * 100.0 else 0.0
    val amplitude = if (!preClose.isNaN() && preClose > 0.0 && !high.isNaN() && !low.isNaN()) {
        ((high - low) / preClose) * 100.0
    } else Double.NaN

    val dateStr = parts.getOrNull(30)?.trim().orEmpty()
    val timeStr = parts.getOrNull(31)?.trim().orEmpty()
    val epochSec = if (dateStr.length == 10 && timeStr.length == 8) {
        runCatching {
            LocalDateTime.parse("$dateStr $timeStr", SINA_QUOTE_TIME_FMT)
                .atZone(QUOTE_SHANGHAI_ZONE)
                .toEpochSecond()
        }.getOrDefault(0L)
    } else 0L

    return Stock(
        symbol = symbol,
        name = name,
        market = MarketType.A_SHARE,
        currentPrice = currentPrice,
        changeAmount = changeAmount,
        changeRate = changeRate,
        volume = volumeLots,
        turnover = turnoverYi,
        dataTime = if (epochSec > 0L) formatEpochSeconds(epochSec) else timeStr,
        secId = secId,
        openPrice = open,
        highPrice = high,
        lowPrice = low,
        preClose = preClose,
        amplitude = amplitude,
        quoteEpochSeconds = epochSec
    )
}
