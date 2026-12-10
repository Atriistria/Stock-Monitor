package com.atride.asm.server.market

import com.atride.asm.server.domain.AShareTradingCalendar
import com.atride.asm.server.domain.AnnouncementRiskClassifier
import com.atride.asm.server.domain.StockAnnouncementDigest
import com.atride.asm.server.domain.StockAnnouncementRecord
import com.atride.asm.server.trading.AShareTradingRules
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.Parameters
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

interface AnnouncementSourceGateway {
    suspend fun fetchAnnouncements(
        symbol: String,
        asOfDate: LocalDate,
        lookbackDays: Int = 30
    ): Pair<String, List<StockAnnouncementRecord>>?
}

/**
 * 双源高可用沪深 A 股公告抓取网关（巨潮资讯 Cninfo 主源 + 东方财富公告中心备用回退）：
 * - 巨潮资讯（官方披露平台）：先查 topSearch 获取 orgId（内存永久缓存）再查 hisAnnouncement，直链官方 PDF；
 * - 东方财富（np-anotice-stock）：单跳 GET，自带官方公告分类栏目（columns），主源异常时自动无缝回退。
 */
class DualSourceAnnouncementGateway(
    private val httpClient: HttpClient = createDefaultHttpClient()
) : AnnouncementSourceGateway {

    private val orgIdCache = ConcurrentHashMap<String, String>()

    override suspend fun fetchAnnouncements(
        symbol: String,
        asOfDate: LocalDate,
        lookbackDays: Int
    ): Pair<String, List<StockAnnouncementRecord>>? {
        val clean = symbol.trim()
        if (!AShareTradingRules.isSupportedAShare(clean)) return null

        // 1. 主源：巨潮资讯官方披露（直链 PDF）
        val cninfoItems = runCatching {
            fetchFromCninfo(clean, asOfDate, lookbackDays)
        }.getOrNull()
        if (cninfoItems != null) {
            return "巨潮资讯(Cninfo)" to cninfoItems
        }

        // 2. 备用源：东方财富公告接口（单跳 GET）
        val emItems = runCatching {
            fetchFromEastmoney(clean)
        }.getOrNull()
        if (emItems != null) {
            return "东方财富公告" to emItems
        }

        return null
    }

    private suspend fun fetchFromCninfo(
        symbol: String,
        asOfDate: LocalDate,
        lookbackDays: Int
    ): List<StockAnnouncementRecord>? {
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
            header(HttpHeaders.Referrer, "https://www.cninfo.com.cn/new/disclosure/stock?stockCode=$symbol&orgId=$orgId")
            header("X-Requested-With", "XMLHttpRequest")
        }.bodyAsText()

        return parseCninfoAnnouncementsJson(raw, symbol)
    }

    private suspend fun resolveCninfoOrgId(symbol: String): String? {
        orgIdCache[symbol]?.let { return it }
        val raw = httpClient.post(URL_CNINFO_TOP_SEARCH) {
            header(HttpHeaders.Referrer, "https://www.cninfo.com.cn/new/index")
            parameter("keyWord", symbol)
            parameter("maxNum", 8)
        }.bodyAsText()
        val orgId = parseCninfoOrgId(raw, symbol)
        if (!orgId.isNullOrBlank()) {
            orgIdCache[symbol] = orgId
        }
        return orgId
    }

    private suspend fun fetchFromEastmoney(symbol: String): List<StockAnnouncementRecord>? {
        val raw = httpClient.get(URL_EASTMONEY_ANN) {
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
        return parseEastmoneyAnnouncementsJson(raw, symbol)
    }

    companion object {
        private const val URL_CNINFO_TOP_SEARCH = "https://www.cninfo.com.cn/new/information/topSearch/query"
        private const val URL_CNINFO_HIS_ANN = "https://www.cninfo.com.cn/new/hisAnnouncement/query"
        private const val URL_CNINFO_STATIC_PREFIX = "https://static.cninfo.com.cn/"
        private const val URL_EASTMONEY_ANN = "https://np-anotice-stock.eastmoney.com/api/security/ann"
        private const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

        private val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

        fun createDefaultHttpClient(): HttpClient = HttpClient(OkHttp) {
            engine {
                config {
                    connectTimeout(5, TimeUnit.SECONDS)
                    readTimeout(8, TimeUnit.SECONDS)
                    writeTimeout(5, TimeUnit.SECONDS)
                    retryOnConnectionFailure(true)
                }
            }
            install(HttpTimeout) {
                connectTimeoutMillis = 5_000
                requestTimeoutMillis = 9_000
                socketTimeoutMillis = 8_000
            }
            defaultRequest {
                header(HttpHeaders.UserAgent, USER_AGENT)
                header(HttpHeaders.Accept, "application/json, text/plain, */*")
            }
        }

        fun parseCninfoOrgId(rawJson: String, symbol: String): String? {
            val arr = runCatching { json.parseToJsonElement(rawJson).jsonArray }.getOrNull() ?: return null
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

        fun parseCninfoAnnouncementsJson(rawJson: String, symbol: String): List<StockAnnouncementRecord>? {
            val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return null
            if (!root.containsKey("announcements")) return null
            val arr = root["announcements"] as? JsonArray ?: return emptyList()
            val out = mutableListOf<StockAnnouncementRecord>()
            for (el in arr) {
                val obj = el as? JsonObject ?: continue
                val rawTitle = (obj["announcementTitle"] as? JsonPrimitive)?.content.orEmpty()
                val title = AnnouncementRiskClassifier.cleanTitle(rawTitle)
                if (title.isBlank()) continue

                val annTimeMs = (obj["announcementTime"] as? JsonPrimitive)?.longOrNull ?: continue
                val pubDate = Instant.ofEpochMilli(annTimeMs)
                    .atZone(AShareTradingCalendar.ZONE_SHANGHAI)
                    .toLocalDate()
                    .toString()
                val annId = (obj["announcementId"] as? JsonPrimitive)?.content?.trim().orEmpty()
                    .ifBlank { "${symbol}_${annTimeMs}_${title.hashCode()}" }
                val adjunctUrl = (obj["adjunctUrl"] as? JsonPrimitive)?.content?.trim().orEmpty()
                val detailUrl = if (adjunctUrl.isNotBlank()) {
                    if (adjunctUrl.startsWith("http")) adjunctUrl else URL_CNINFO_STATIC_PREFIX + adjunctUrl.trimStart('/')
                } else {
                    "https://www.cninfo.com.cn/new/disclosure/stock?stockCode=$symbol"
                }
                val category = (obj["announcementTypeName"] as? JsonPrimitive)?.content?.trim().orEmpty()
                val classified = AnnouncementRiskClassifier.classify(title, category)

                out += StockAnnouncementRecord(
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

        fun parseEastmoneyAnnouncementsJson(rawJson: String, symbol: String): List<StockAnnouncementRecord>? {
            val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return null
            val dataObj = root["data"] as? JsonObject ?: return null
            val arr = dataObj["list"] as? JsonArray ?: return emptyList()
            val out = mutableListOf<StockAnnouncementRecord>()
            for (el in arr) {
                val obj = el as? JsonObject ?: continue
                val rawTitle = (obj["title"] as? JsonPrimitive)?.content.orEmpty()
                val title = AnnouncementRiskClassifier.cleanTitle(rawTitle)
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

                out += StockAnnouncementRecord(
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
    }
}

/**
 * 服务端公告排雷与财报窗口缓存门面（30 分钟内存 TTL 缓存）：
 * - 供 `get_announcements` AI 工具、选股硬雷过滤、模拟交易买单硬拦截与持仓健康度诊断复用；
 * - 仅针对沪深 A 股（0/3/6 开头 6 位代码）有效；网关失败时返回 null（调用方诚实回退 TECHNICAL_ONLY，绝不阻塞主流程）。
 */
class AnnouncementRadarService(
    private val gateway: AnnouncementSourceGateway = DualSourceAnnouncementGateway(),
    private val clockProvider: () -> ZonedDateTime = { AShareTradingCalendar.nowShanghai() },
    private val cacheTtlMs: Long = 30 * 60_000L
) {
    private data class CachedEntry(
        val digest: StockAnnouncementDigest,
        val fetchedAtMs: Long
    )

    private val isoFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ssXXX")
    private val cache = ConcurrentHashMap<String, CachedEntry>()
    private val batchSemaphore = Semaphore(4)

    fun getCachedDigestOrNull(
        symbol: String,
        asOfDate: LocalDate? = null,
        lookbackDays: Int = 30
    ): StockAnnouncementDigest? {
        val clean = symbol.trim()
        val effectiveDate = asOfDate ?: clockProvider().withZoneSameInstant(AShareTradingCalendar.ZONE_SHANGHAI).toLocalDate()
        val key = "$clean|$effectiveDate|$lookbackDays"
        val hit = cache[key] ?: return null
        return if (System.currentTimeMillis() - hit.fetchedAtMs <= cacheTtlMs) hit.digest else null
    }

    suspend fun getDigest(
        symbol: String,
        asOfDate: LocalDate? = null,
        lookbackDays: Int = 30,
        forceRefresh: Boolean = false
    ): StockAnnouncementDigest? {
        val clean = symbol.trim()
        if (!AShareTradingRules.isSupportedAShare(clean)) return null
        val safeLookback = lookbackDays.coerceIn(7, 90)
        val nowSh = clockProvider().withZoneSameInstant(AShareTradingCalendar.ZONE_SHANGHAI)
        val effectiveDate = asOfDate ?: nowSh.toLocalDate()
        val key = "$clean|$effectiveDate|$safeLookback"

        if (!forceRefresh) {
            val hit = cache[key]
            if (hit != null && System.currentTimeMillis() - hit.fetchedAtMs <= cacheTtlMs) {
                return hit.digest
            }
        }

        val fetched = runCatching {
            gateway.fetchAnnouncements(clean, effectiveDate, safeLookback)
        }.getOrNull() ?: return null

        val digest = AnnouncementRiskClassifier.buildDigest(
            symbol = clean,
            asOfDate = effectiveDate,
            lookbackDays = safeLookback,
            rawItems = fetched.second,
            sourceUsed = fetched.first,
            fetchedAt = nowSh.format(isoFmt)
        )
        cache[key] = CachedEntry(digest, System.currentTimeMillis())
        return digest
    }

    /**
     * 批量并发获取持仓或候选股的公告摘要（带硬超时保护，确保看板与选股绝不被外部接口拖慢）。
     */
    suspend fun getDigestsBatch(
        symbols: Collection<String>,
        asOfDate: LocalDate? = null,
        lookbackDays: Int = 30,
        perSymbolTimeoutMs: Long = 2_000L
    ): Map<String, StockAnnouncementDigest> {
        val unique = symbols.map { it.trim() }
            .filter { AShareTradingRules.isSupportedAShare(it) }
            .distinct()
        if (unique.isEmpty()) return emptyMap()

        return coroutineScope {
            unique.map { sym ->
                async {
                    val digest = getCachedDigestOrNull(sym, asOfDate, lookbackDays)
                        ?: batchSemaphore.withPermit {
                            withTimeoutOrNull(perSymbolTimeoutMs) {
                                getDigest(sym, asOfDate, lookbackDays)
                            }
                        }
                    if (digest != null) sym to digest else null
                }
            }.awaitAll().filterNotNull().toMap()
        }
    }
}
