package com.atride.asm.core.network

import com.atride.asm.core.model.CandleBar
import com.atride.asm.core.model.MarketOverview
import com.atride.asm.core.model.MarketRankType
import com.atride.asm.core.model.MarketType
import com.atride.asm.core.model.Stock
import com.atride.asm.core.model.StockSearchCandidate
import com.atride.asm.core.model.TrendSeries
import com.atride.asm.core.model.withMovingAverages
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
}

class StockApiServiceImpl(
    private val httpClientProvider: Lazy<HttpClient>
) : StockApiService {

    private val httpClient: HttpClient
        get() = httpClientProvider.value

    override suspend fun getMarketOverview(marketType: MarketType): ApiResult<MarketOverview> {
        val secIds = when (marketType) {
            MarketType.A_SHARE -> "1.000001,0.399001,0.399006"
            MarketType.HK_SHARE -> "100.HSI,124.HSTECH"
            MarketType.US_SHARE -> "100.SPX,100.NDX"
        }
        return runSafe {
            val response: EastmoneyListResponse = httpClient.get(URL_BATCH_QUOTES) {
                parameter("fltt", 2)
                parameter("invt", 2)
                parameter("fields", "f2,f3,f4,f6,f12,f13,f14,f18,f104,f105,f106,f124")
                parameter("secids", secIds)
            }.body()

            val diff = response.data?.diff.orEmpty()
            val indices = diff.map { it.toMarketIndex() }
            val latestTime = diff.maxOfOrNull { it.f124.asLongOrZero() }?.let(::formatEpochSeconds).orEmpty()

            // 上证(000001) + 深证(399001) 代表沪深两市总成交额与涨跌家数（创业板包含在深证成指中不重复累加）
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
                    String.format("%.2f万亿", totalTurnoverYuan / 1_000_000_000_000.0)
                else ->
                    String.format("%.0f亿", totalTurnoverYuan / 100_000_000.0)
            }

            MarketOverview(
                marketType = marketType,
                connectionStatus = if (indices.isNotEmpty()) "东方财富实时行情" else "暂未获取到指数数据",
                isMarketOpen = true,
                lastUpdateTime = latestTime.ifBlank { "—" },
                indices = indices,
                upCount = upCount,
                downCount = downCount,
                flatCount = flatCount,
                totalTurnover = turnoverText
            )
        }
    }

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
            val response: EastmoneyListResponse = httpClient.get(URL_MARKET_RANK) {
                parameter("pn", 1)
                parameter("pz", pageSize)
                parameter("po", 1)
                parameter("np", 1)
                parameter("fltt", 2)
                parameter("invt", 2)
                parameter("fid", rankType.fid)
                parameter("fs", fs)
                parameter("fields", "f2,f3,f4,f5,f6,f7,f8,f9,f10,f12,f13,f14,f15,f16,f17,f18,f124")
            }.body()
            response.data?.diff.orEmpty()
                .map { it.toStock() }
                .filter { it.currentPrice > 0.0 && it.symbol.isNotBlank() }
        }
    }

    override suspend fun getBatchQuotes(secIds: List<String>): ApiResult<List<Stock>> {
        if (secIds.isEmpty()) return ApiResult.Success(emptyList())
        return runSafe {
            val response: EastmoneyListResponse = httpClient.get(URL_BATCH_QUOTES) {
                parameter("fltt", 2)
                parameter("invt", 2)
                parameter("fields", "f2,f3,f4,f5,f6,f7,f8,f9,f10,f12,f13,f14,f15,f16,f17,f18,f124")
                parameter("secids", secIds.joinToString(","))
            }.body()
            response.data?.diff.orEmpty().map { it.toStock() }
        }
    }

    override suspend fun getStockQuote(symbol: String, secIdHint: String): ApiResult<Stock> {
        return runSafe {
            for (candidateSecId in SecIdResolver.candidateSecIds(symbol, secIdHint)) {
                val response: EastmoneyStockGetResponse = httpClient.get(URL_STOCK_GET) {
                    parameter("fltt", 2)
                    parameter("invt", 2)
                    parameter("fields", "f43,f44,f45,f46,f47,f48,f50,f51,f52,f57,f58,f60,f86,f107,f162,f168,f169,f170,f171,f292")
                    parameter("secid", candidateSecId)
                }.body()
                val parsed = response.data?.toStockFromDetail(candidateSecId)
                if (parsed != null) return@runSafe parsed
            }
            error("未找到 $symbol 的实时报价")
        }
    }

    override suspend fun getIntradayTrends(symbol: String, ndays: Int, secIdHint: String): ApiResult<TrendSeries> {
        return runSafe {
            for (candidateSecId in SecIdResolver.candidateSecIds(symbol, secIdHint)) {
                val response: EastmoneyTrendsResponse = httpClient.get(URL_TRENDS) {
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
            }
            error("暂无 $symbol 分时数据")
        }
    }

    override suspend fun getKlines(
        symbol: String,
        klt: Int,
        limit: Int,
        secIdHint: String,
        fqt: Int
    ): ApiResult<List<CandleBar>> {
        return runSafe {
            for (candidateSecId in SecIdResolver.candidateSecIds(symbol, secIdHint)) {
                val response: EastmoneyKlineResponse = httpClient.get(URL_KLINE) {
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
            }
            error("暂无 $symbol K线数据")
        }
    }

    override suspend fun getBenchmarkKlines(
        secId: String,
        limit: Int
    ): ApiResult<List<CandleBar>> {
        return runSafe {
            val response: EastmoneyKlineResponse = httpClient.get(URL_KLINE) {
                parameter("fields1", "f1,f2,f3,f4,f5,f6")
                parameter("fields2", "f51,f52,f53,f54,f55,f56,f57,f58,f59,f60,f61")
                parameter("klt", 101)
                parameter("fqt", 0)
                parameter("end", "20500101")
                parameter("lmt", limit)
                parameter("secid", secId)
            }.body()
            val rawLines = response.data?.klines.orEmpty()
            if (rawLines.isEmpty()) error("暂无基准指数 $secId 日线数据")
            rawLines.mapNotNull(::parseKlineCsv).withMovingAverages()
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
        const val URL_MARKET_RANK = "https://push2.eastmoney.com/api/qt/clist/get"
        const val URL_STOCK_GET = "https://push2.eastmoney.com/api/qt/stock/get"
        const val URL_TRENDS = "https://push2his.eastmoney.com/api/qt/stock/trends2/get"
        const val URL_KLINE = "https://push2his.eastmoney.com/api/qt/stock/kline/get"
        const val URL_SUGGEST = "https://searchadapter.eastmoney.com/api/suggest/get"
    }
}
