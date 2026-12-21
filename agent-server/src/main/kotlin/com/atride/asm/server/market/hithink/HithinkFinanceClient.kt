package com.atride.asm.server.market.hithink

import com.atride.asm.server.domain.AShareTradingCalendar
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import org.slf4j.LoggerFactory
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

data class HithinkHttpResponse(
    val statusCode: Int,
    val body: String
)

fun interface HithinkHttpTransport {
    suspend fun get(url: String, apiKey: String): HithinkHttpResponse
}

/**
 * 同花顺金融数据服务（fuyao.aicubes.cn）公开 REST 客户端：
 * - 纯 GET + `X-api-key` 认证，严格校验 `{code, message, request_id, data}` 信封；
 * - 内置节流间隔与 `429 / code=4001 (daily_limited)` 当日熔断器，触发日限流后立即停止自动重试并退回基础行情源；
 * - 严守空值语义：上游 `null` 保留为 `null`，绝不补零。
 */
class HithinkFinanceClient(
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val minSpacingMs: Long = 350L,
    private val clockProvider: () -> ZonedDateTime = { AShareTradingCalendar.nowShanghai() },
    private val transport: HithinkHttpTransport = createDefaultTransport()
) {
    private val logger = LoggerFactory.getLogger(HithinkFinanceClient::class.java)
    private val paceMutex = Mutex()
    private var lastRequestAtMs: Long = 0L

    @Volatile
    private var dailyLimitedUntilEpochMs: Long = 0L

    @Volatile
    var lastErrorMessage: String? = null
        private set

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val isoFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ssXXX")

    fun isDailyLimited(): Boolean {
        val nowMs = clockProvider().toInstant().toEpochMilli()
        return dailyLimitedUntilEpochMs > nowMs
    }

    fun dailyLimitedUntilIso(): String? {
        if (!isDailyLimited()) return null
        return ZonedDateTime.ofInstant(
            java.time.Instant.ofEpochMilli(dailyLimitedUntilEpochMs),
            AShareTradingCalendar.ZONE_SHANGHAI
        ).format(isoFmt)
    }

    fun clearDailyLimitState() {
        dailyLimitedUntilEpochMs = 0L
        lastErrorMessage = null
    }

    /**
     * 最小有界连通性探针（严格遵守官方规范：不拉全市场，只查单只标的元信息）。
     */
    suspend fun verifyApiKey(apiKey: String): TestHithinkConfigResponse {
        val cleanKey = apiKey.trim()
        if (cleanKey.isBlank()) {
            return TestHithinkConfigResponse(ok = false, message = "请先填写同花顺 API Key")
        }
        val t0 = System.currentTimeMillis()
        val url = "${baseUrl.trimEnd('/')}/api/meta/tickers/search?q=600519&limit=1"
        return try {
            val resp = transport.get(url, cleanKey)
            val latency = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
            val parsed = parseEnvelope(resp)
            when (parsed) {
                is EnvelopeResult.Success -> {
                    clearDailyLimitState()
                    TestHithinkConfigResponse(
                        ok = true,
                        message = "同花顺金融数据 API 连接成功 (${latency}ms)",
                        latencyMs = latency
                    )
                }
                is EnvelopeResult.RateLimited -> {
                    if (parsed.isDaily) tripDailyBreaker()
                    TestHithinkConfigResponse(
                        ok = false,
                        message = if (parsed.isDaily) {
                            "Key 有效，但今日调用额度已达上限（daily_limited），明日自动恢复"
                        } else {
                            "请求过于频繁（rate_limited），请稍后再试"
                        },
                        latencyMs = latency,
                        dailyLimited = parsed.isDaily
                    )
                }
                is EnvelopeResult.Error -> {
                    lastErrorMessage = parsed.message
                    TestHithinkConfigResponse(
                        ok = false,
                        message = parsed.message,
                        latencyMs = latency
                    )
                }
            }
        } catch (e: Exception) {
            val latency = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
            val msg = "连接同花顺 API 失败：${e.message?.take(120) ?: e::class.simpleName}"
            lastErrorMessage = msg
            TestHithinkConfigResponse(ok = false, message = msg, latencyMs = latency)
        }
    }

    suspend fun fetchValuationsBatch(
        symbols: List<String>,
        apiKey: String
    ): Map<String, HithinkValuationItem> {
        val thsCodes = symbols.mapNotNull { toThsCode(it) }.distinct()
        if (thsCodes.isEmpty()) return emptyMap()
        val result = LinkedHashMap<String, HithinkValuationItem>()
        for (chunk in thsCodes.chunked(95)) {
            if (isDailyLimited()) break
            val query = encode(chunk.joinToString(","))
            val data = executeGetData("/api/a-share/valuations/snapshot?thscodes=$query", apiKey) ?: continue
            val ts = data["timestamp"]?.longOrNullSafe()
            val items = data["item"]?.arrayOrEmpty().orEmpty()
            for (el in items) {
                val obj = el as? JsonObject ?: continue
                val ths = obj.str("thscode") ?: continue
                val sym = obj.str("ticker") ?: extractSymbol(ths)
                if (sym.length != 6) continue
                result[sym] = HithinkValuationItem(
                    thscode = ths,
                    symbol = sym,
                    name = obj.str("name"),
                    peTtm = obj.dbl("pe_ttm"),
                    peMrq = obj.dbl("pe_mrq"),
                    pbMrq = obj.dbl("pb_mrq"),
                    psTtm = obj.dbl("ps_ttm"),
                    pcfTtm = obj.dbl("pcf_ttm"),
                    dataTimestampMs = ts
                )
            }
        }
        return result
    }

    suspend fun fetchFinancialIndicators(
        symbol: String,
        report: String,
        apiKey: String
    ): HithinkFinancialSummary? {
        val thsCode = toThsCode(symbol) ?: return null
        val data = executeGetData(
            "/api/a-share/financials/indicators?thscode=${encode(thsCode)}&report=${encode(report)}",
            apiKey
        ) ?: return null
        val abilities = data["abilities"]?.arrayOrEmpty().orEmpty()
        if (abilities.isEmpty()) return null

        val values = HashMap<String, Double>()
        for (abEl in abilities) {
            val abObj = abEl as? JsonObject ?: continue
            val indicators = abObj["indicators"]?.arrayOrEmpty().orEmpty()
            for (indEl in indicators) {
                val indObj = indEl as? JsonObject ?: continue
                val idxId = indObj.str("index_id") ?: continue
                val numVal = indObj.dbl("value") ?: continue
                values[idxId] = numVal
            }
        }
        if (values.isEmpty()) return null

        return HithinkFinancialSummary(
            thscode = data.str("thscode") ?: thsCode,
            symbol = extractSymbol(thsCode),
            report = data.str("report") ?: report,
            roeDeductPct = values["index_deduct_weighted_avg_roe"],
            roeWeightedPct = values["index_weighted_avg_roe"],
            netProfitYoyPct = values["net_profit_yoy_growth_ratio"],
            revenueYoyPct = values["operating_income_yoy_growth_ratio"],
            operatingProfitYoyPct = values["operating_profit_yoy_growth_ratio"],
            grossMarginPct = values["sale_gross_margin"],
            netMarginPct = values["sale_net_interest_ratio"],
            debtRatioPct = values["assets_debt_ratio"],
            currentRatio = values["current_ratio"],
            cashOperatingIndex = values["cash_operating_index"],
            fetchedAtEpochMs = clockProvider().toInstant().toEpochMilli()
        )
    }

    suspend fun fetchHotStockList(
        period: String = "day",
        limit: Int = 50,
        apiKey: String
    ): List<HithinkHotStockItem> {
        val data = executeGetData(
            "/api/a-share/special-data/hot-stock-list?period=${encode(period)}&limit=${limit.coerceIn(1, 100)}",
            apiKey
        ) ?: return emptyList()
        return parseHotListItems(data)
    }

    suspend fun fetchSkyrocketList(
        period: String = "day",
        limit: Int = 30,
        apiKey: String
    ): List<HithinkHotStockItem> {
        val data = executeGetData(
            "/api/a-share/special-data/skyrocket-list?period=${encode(period)}&limit=${limit.coerceIn(1, 100)}",
            apiKey
        ) ?: return emptyList()
        return parseHotListItems(data)
    }

    suspend fun fetchLimitUpPool(
        limit: Int = 50,
        apiKey: String
    ): Pair<Int, List<HithinkLimitPoolItem>> {
        val data = executeGetData(
            "/api/a-share/special-data/limit-up-pool?page=1&size=${limit.coerceIn(1, 100)}&sort_field=continue_day_cnt&sort_dir=desc",
            apiKey
        ) ?: return 0 to emptyList()
        val total = (data["pagination"] as? JsonObject)?.intVal("total")
            ?: data.intVal("total")
            ?: 0
        val items = parseLimitPoolItems(data)
        return maxOf(total, items.size) to items
    }

    suspend fun fetchLimitBreakSymbols(
        limit: Int = 80,
        apiKey: String
    ): Set<String> {
        val data = executeGetData(
            "/api/a-share/special-data/limit-break-pool?page=1&size=${limit.coerceIn(1, 100)}",
            apiKey
        ) ?: return emptySet()
        return parseLimitPoolItems(data).map { it.symbol }.toSet()
    }

    suspend fun fetchStockAnomalies(
        symbol: String,
        apiKey: String
    ): List<HithinkAnomalyItem> {
        val thsCode = toThsCode(symbol) ?: return emptyList()
        val data = executeGetData(
            "/api/a-share/special-data/anomaly-analysis-stock?thscodes=${encode(thsCode)}",
            apiKey
        ) ?: return emptyList()
        val rawList = data["item"]?.arrayOrEmpty()
            ?: data["items"]?.arrayOrEmpty()
            ?: data["list"]?.arrayOrEmpty()
            ?: emptyList()
        val out = mutableListOf<HithinkAnomalyItem>()
        for (el in rawList) {
            val obj = el as? JsonObject ?: continue
            val ths = obj.str("thscode") ?: thsCode
            val sym = obj.str("ticker") ?: extractSymbol(ths)
            val reason = obj.str("reason")
                ?: obj.str("anomaly_reason")
                ?: obj.str("analysis")
                ?: obj.str("content")
                ?: ""
            val type = obj.str("anomaly_type") ?: obj.str("type") ?: obj.str("tag") ?: ""
            val time = obj.str("time") ?: obj.str("date") ?: obj.str("ctime") ?: ""
            if (reason.isNotBlank() || type.isNotBlank()) {
                out += HithinkAnomalyItem(
                    thscode = ths,
                    symbol = sym,
                    name = obj.str("name").orEmpty(),
                    reason = reason.take(240),
                    anomalyType = type.take(60),
                    time = time.take(32)
                )
            }
        }
        return out.take(6)
    }

    suspend fun fetchStockNotices(
        symbol: String,
        limit: Int = 8,
        apiKey: String
    ): List<HithinkNoticeItem> {
        val thsCode = toThsCode(symbol) ?: return emptyList()
        val data = executeGetData(
            "/api/news/notice/list?thscode=${encode(thsCode)}&ctime=0&limit=${limit.coerceIn(1, 20)}&classify=all",
            apiKey
        ) ?: return emptyList()
        val items = data["items"]?.arrayOrEmpty().orEmpty()
        return items.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val seq = obj.str("seq") ?: return@mapNotNull null
            val title = obj.str("title") ?: return@mapNotNull null
            HithinkNoticeItem(
                seq = seq,
                title = title.take(180),
                date = obj.str("date"),
                pcUrl = obj.str("pc_url").orEmpty(),
                noteType = obj.str("note_type")
            )
        }
    }

    private suspend fun executeGetData(pathAndQuery: String, apiKey: String): JsonObject? {
        val cleanKey = apiKey.trim()
        if (cleanKey.isBlank() || isDailyLimited()) return null

        val url = "${baseUrl.trimEnd('/')}$pathAndQuery"
        repeat(2) { attempt ->
            paceMutex.withLock {
                val now = System.currentTimeMillis()
                val elapsed = now - lastRequestAtMs
                if (elapsed in 0 until minSpacingMs) {
                    delay(minSpacingMs - elapsed)
                }
                lastRequestAtMs = System.currentTimeMillis()
            }

            val resp = runCatching { transport.get(url, cleanKey) }.getOrElse { err ->
                lastErrorMessage = err.message?.take(120)
                if (attempt == 0) delay(400L)
                return@repeat
            }

            when (val parsed = parseEnvelope(resp)) {
                is EnvelopeResult.Success -> return parsed.data
                is EnvelopeResult.RateLimited -> {
                    if (parsed.isDaily) {
                        tripDailyBreaker()
                        logger.warn("Hithink API daily_limited triggered; circuit breaker opened until ${dailyLimitedUntilIso()}")
                        return null
                    }
                    lastErrorMessage = "Hithink rate_limited"
                    if (attempt == 0) delay(1_200L)
                }
                is EnvelopeResult.Error -> {
                    lastErrorMessage = parsed.message
                    if (parsed.retryable && attempt == 0) {
                        delay(500L)
                    } else {
                        return null
                    }
                }
            }
        }
        return null
    }

    private fun tripDailyBreaker() {
        val nextMidnight = clockProvider()
            .withZoneSameInstant(AShareTradingCalendar.ZONE_SHANGHAI)
            .toLocalDate()
            .plusDays(1)
            .atTime(0, 5)
            .atZone(AShareTradingCalendar.ZONE_SHANGHAI)
        dailyLimitedUntilEpochMs = nextMidnight.toInstant().toEpochMilli()
        lastErrorMessage = "今日额度已达上限（daily_limited），已自动降级至基础数据源"
    }

    private sealed interface EnvelopeResult {
        data class Success(val data: JsonObject) : EnvelopeResult
        data class RateLimited(val isDaily: Boolean) : EnvelopeResult
        data class Error(val message: String, val retryable: Boolean = false) : EnvelopeResult
    }

    private fun parseEnvelope(resp: HithinkHttpResponse): EnvelopeResult {
        val root = runCatching { json.parseToJsonElement(resp.body) as? JsonObject }.getOrNull()
        val code = root?.intVal("code")
        val msg = root?.str("message").orEmpty()
        val lowerMsg = msg.lowercase()

        if (resp.statusCode == 429 || code == 4001) {
            val isDaily = lowerMsg.contains("daily")
            return EnvelopeResult.RateLimited(isDaily = isDaily)
        }
        if (resp.statusCode == 401 || resp.statusCode == 403 || code == 2001 || code == 2003) {
            return EnvelopeResult.Error("API Key 无效或未授权（code=${code ?: resp.statusCode}）", retryable = false)
        }
        if (code == 2004) {
            return EnvelopeResult.Error("当前 Key 无该接口权限（code=2004）", retryable = false)
        }
        if (resp.statusCode !in 200..299 || root == null) {
            return EnvelopeResult.Error(
                "HTTP ${resp.statusCode}: ${msg.ifBlank { resp.body.take(100) }}",
                retryable = resp.statusCode >= 500
            )
        }
        if (code != 0) {
            return EnvelopeResult.Error(
                "业务错误 code=$code: $msg",
                retryable = code != null && code >= 5000
            )
        }
        val dataObj = root["data"] as? JsonObject
            ?: return EnvelopeResult.Error("接口未返回有效 data 对象", retryable = false)
        return EnvelopeResult.Success(dataObj)
    }

    private fun parseHotListItems(data: JsonObject): List<HithinkHotStockItem> {
        val items = data["item"]?.arrayOrEmpty().orEmpty()
        return items.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val ths = obj.str("thscode") ?: return@mapNotNull null
            val sym = obj.str("ticker") ?: extractSymbol(ths)
            if (sym.length != 6) return@mapNotNull null
            HithinkHotStockItem(
                thscode = ths,
                symbol = sym,
                name = obj.str("name").orEmpty(),
                rank = obj.intVal("rank") ?: return@mapNotNull null,
                heat = obj.str("heat").orEmpty(),
                rankChange = obj.intVal("rank_change"),
                rankTrend = obj.str("rank_trend") ?: "unknown"
            )
        }
    }

    private fun parseLimitPoolItems(data: JsonObject): List<HithinkLimitPoolItem> {
        val items = data["item"]?.arrayOrEmpty()
            ?: data["items"]?.arrayOrEmpty()
            ?: emptyList()
        return items.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val ths = obj.str("thscode") ?: return@mapNotNull null
            val sym = obj.str("ticker") ?: extractSymbol(ths)
            if (sym.length != 6) return@mapNotNull null
            HithinkLimitPoolItem(
                thscode = ths,
                symbol = sym,
                name = obj.str("name").orEmpty(),
                continueDayCnt = obj.intVal("continue_day_cnt") ?: obj.intVal("high_days"),
                sealMoneyCny = obj.dbl("seal_money") ?: obj.dbl("order_amount"),
                reason = obj.str("reason") ?: obj.str("limit_up_reason") ?: obj.str("reason_type"),
                limitUpTime = obj.str("limit_up_time") ?: obj.str("first_limit_up_time")
            )
        }
    }

    private fun JsonObject.str(key: String): String? {
        val el = this[key] ?: return null
        if (el is JsonNull) return null
        return (el as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun JsonObject.dbl(key: String): Double? {
        val el = this[key] ?: return null
        if (el is JsonNull) return null
        val prim = el as? JsonPrimitive ?: return null
        val d = prim.doubleOrNull ?: prim.contentOrNull?.trim()?.toDoubleOrNull() ?: return null
        return d.takeIf { !it.isNaN() && !it.isInfinite() }
    }

    private fun JsonObject.intVal(key: String): Int? {
        val el = this[key] ?: return null
        if (el is JsonNull) return null
        val prim = el as? JsonPrimitive ?: return null
        return prim.intOrNull ?: prim.contentOrNull?.trim()?.toIntOrNull()
    }

    private fun JsonElement.longOrNullSafe(): Long? {
        if (this is JsonNull) return null
        return (this as? JsonPrimitive)?.longOrNull
    }

    private fun JsonElement.arrayOrEmpty(): List<JsonElement>? =
        (this as? JsonArray)?.toList()

    companion object {
        const val DEFAULT_BASE_URL = "https://fuyao.aicubes.cn"

        fun toThsCode(rawSymbol: String): String? {
            val clean = rawSymbol.trim().uppercase()
            if (clean.matches(Regex("^\\d{6}\\.(SH|SZ|BJ)$"))) return clean
            val digits = clean.removePrefix("SH").removePrefix("SZ").removePrefix("BJ")
                .substringAfter(".")
                .filter { it.isDigit() }
            if (digits.length != 6) return null
            return when {
                digits.startsWith("6") -> "$digits.SH"
                digits.startsWith("0") || digits.startsWith("3") -> "$digits.SZ"
                digits.startsWith("4") || digits.startsWith("8") || digits.startsWith("9") -> "$digits.BJ"
                else -> null
            }
        }

        fun extractSymbol(thscode: String): String =
            thscode.substringBefore(".").filter { it.isDigit() }.take(6)

        private fun encode(raw: String): String = URLEncoder.encode(raw, StandardCharsets.UTF_8.name())

        fun createDefaultTransport(): HithinkHttpTransport {
            val client = HttpClient(OkHttp) {
                engine {
                    config {
                        connectTimeout(10, TimeUnit.SECONDS)
                        readTimeout(15, TimeUnit.SECONDS)
                        writeTimeout(10, TimeUnit.SECONDS)
                        retryOnConnectionFailure(true)
                    }
                }
                install(HttpTimeout) {
                    connectTimeoutMillis = 10_000
                    requestTimeoutMillis = 16_000
                    socketTimeoutMillis = 15_000
                }
            }
            return HithinkHttpTransport { url, apiKey ->
                val resp = client.get(url) {
                    header("X-api-key", apiKey)
                    header(HttpHeaders.Accept, "application/json")
                    header(HttpHeaders.UserAgent, "StockMonitor-Agent/1.0")
                }
                HithinkHttpResponse(
                    statusCode = resp.status.value,
                    body = resp.bodyAsText()
                )
            }
        }
    }
}
