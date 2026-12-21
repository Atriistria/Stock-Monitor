package com.atride.asm.server.market.hithink

import com.atride.asm.server.config.ServerConfig
import com.atride.asm.server.domain.AShareTradingCalendar
import com.atride.asm.server.storage.PaperTradingRepository
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap

/**
 * 同花顺金融数据增强服务（可选层，未配置 Key 时 100% 静默降级）：
 * - 统一解析 Key（App 配置落库 H2 KV 优先 > ServerConfig 环境变量）；
 * - 市场脉冲缓存 10 分钟、估值快照缓存 30 分钟、季报财务指标持久化 H2 缓存 7 天，极大降低配额消耗；
 * - 供量化多因子引擎与 AI 选股/个股深度研究工具共享复用。
 */
class HithinkEnrichmentService(
    private val config: ServerConfig,
    private val paperRepo: PaperTradingRepository,
    private val client: HithinkFinanceClient = HithinkFinanceClient(baseUrl = config.hithinkBaseUrl),
    private val clockProvider: () -> ZonedDateTime = { AShareTradingCalendar.nowShanghai() }
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val isoFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ssXXX")
    private val pulseMutex = Mutex()

    private data class TimedValue<T>(val fetchedAtMs: Long, val value: T)

    @Volatile
    private var cachedPulse: TimedValue<HithinkMarketPulse>? = null

    private val valuationCache = ConcurrentHashMap<String, TimedValue<HithinkValuationItem>>()
    private val anomalyCache = ConcurrentHashMap<String, TimedValue<List<HithinkAnomalyItem>>>()
    private val noticeCache = ConcurrentHashMap<String, TimedValue<List<HithinkNoticeItem>>>()

    private fun resolveActiveKeyWithSource(): Pair<String, String> {
        val kvKey = paperRepo.getKv(KV_HITHINK_API_KEY)?.trim().orEmpty()
        if (kvKey.isNotBlank()) return kvKey to "APP_CONFIG"
        val envKey = config.hithinkApiKey.trim()
        if (envKey.isNotBlank()) return envKey to "SERVER_ENV"
        return "" to "NONE"
    }

    fun isEnabled(): Boolean = resolveActiveKeyWithSource().first.isNotBlank() && !client.isDailyLimited()

    fun isConfigured(): Boolean = resolveActiveKeyWithSource().first.isNotBlank()

    fun getStatus(): HithinkIntegrationStatus {
        val (key, source) = resolveActiveKeyWithSource()
        return HithinkIntegrationStatus(
            configured = key.isNotBlank(),
            maskedKey = maskKey(key),
            keySource = source,
            dailyLimited = client.isDailyLimited(),
            dailyLimitedUntil = client.dailyLimitedUntilIso(),
            lastVerifiedAt = paperRepo.getKv(KV_HITHINK_LAST_VERIFIED_AT),
            lastError = client.lastErrorMessage
        )
    }

    fun updateApiKey(req: UpdateHithinkConfigRequest): HithinkIntegrationStatus {
        if (req.clearKey) {
            paperRepo.setKv(KV_HITHINK_API_KEY, "")
            client.clearDailyLimitState()
            cachedPulse = null
            valuationCache.clear()
        } else {
            val clean = req.apiKey.trim()
            if (clean.isNotBlank()) {
                paperRepo.setKv(KV_HITHINK_API_KEY, clean)
                client.clearDailyLimitState()
                cachedPulse = null
            }
        }
        return getStatus()
    }

    suspend fun testApiKey(candidateKey: String = ""): TestHithinkConfigResponse {
        val effective = candidateKey.trim().ifBlank { resolveActiveKeyWithSource().first }
        val res = client.verifyApiKey(effective)
        if (res.ok) {
            val nowStr = clockProvider().withZoneSameInstant(AShareTradingCalendar.ZONE_SHANGHAI).format(isoFmt)
            paperRepo.setKv(KV_HITHINK_LAST_VERIFIED_AT, nowStr)
        }
        return res
    }

    /**
     * 获取同花顺市场情绪脉冲（热股榜 + 飙升榜 + 涨停池 + 炸板池），10 分钟共享缓存。
     */
    suspend fun getMarketPulse(forceRefresh: Boolean = false): HithinkMarketPulse? {
        val key = resolveActiveKeyWithSource().first.takeIf { it.isNotBlank() } ?: return null
        if (client.isDailyLimited()) return null

        val nowMs = System.currentTimeMillis()
        if (!forceRefresh) {
            cachedPulse?.takeIf { nowMs - it.fetchedAtMs < PULSE_TTL_MS }?.let { return it.value }
        }

        return pulseMutex.withLock {
            val againMs = System.currentTimeMillis()
            if (!forceRefresh) {
                cachedPulse?.takeIf { againMs - it.fetchedAtMs < PULSE_TTL_MS }?.let { return@withLock it.value }
            }
            val hot = client.fetchHotStockList(period = "day", limit = 60, apiKey = key)
            val skyrocket = client.fetchSkyrocketList(period = "day", limit = 30, apiKey = key)
            val (limitUpTotal, limitUpTop) = client.fetchLimitUpPool(limit = 40, apiKey = key)
            val limitBreak = client.fetchLimitBreakSymbols(limit = 80, apiKey = key)

            if (hot.isEmpty() && skyrocket.isEmpty() && limitUpTop.isEmpty() && limitBreak.isEmpty()) {
                return@withLock null
            }
            val pulse = HithinkMarketPulse(
                fetchedAt = clockProvider().withZoneSameInstant(AShareTradingCalendar.ZONE_SHANGHAI).format(isoFmt),
                hotStocks = hot,
                skyrocketStocks = skyrocket,
                limitUpTotal = limitUpTotal,
                limitUpTop = limitUpTop,
                limitBreakSymbols = limitBreak
            )
            cachedPulse = TimedValue(System.currentTimeMillis(), pulse)
            pulse
        }
    }

    /**
     * 批量查询估值快照（PE_TTM / PB_MRQ / PS_TTM / PCF_TTM），30 分钟内存缓存，未命中批量合并 1 次请求。
     */
    suspend fun getValuationsBatch(symbols: List<String>): Map<String, HithinkValuationItem> {
        val key = resolveActiveKeyWithSource().first.takeIf { it.isNotBlank() } ?: return emptyMap()
        if (client.isDailyLimited()) return emptyMap()

        val nowMs = System.currentTimeMillis()
        val result = LinkedHashMap<String, HithinkValuationItem>()
        val missing = mutableListOf<String>()
        for (sym in symbols.distinct()) {
            val cached = valuationCache[sym]?.takeIf { nowMs - it.fetchedAtMs < VALUATION_TTL_MS }
            if (cached != null) {
                result[sym] = cached.value
            } else {
                missing += sym
            }
        }
        if (missing.isNotEmpty()) {
            val fetched = client.fetchValuationsBatch(missing, key)
            val ts = System.currentTimeMillis()
            for ((sym, item) in fetched) {
                valuationCache[sym] = TimedValue(ts, item)
                result[sym] = item
            }
        }
        return result
    }

    /**
     * 获取个股最新已披露季报五维财务指标（持久化到 H2 KV 缓存 7 天，避免重复查询）。
     */
    suspend fun getLatestFinancialSummary(
        symbol: String,
        asOfDate: LocalDate = clockProvider().toLocalDate()
    ): HithinkFinancialSummary? {
        val key = resolveActiveKeyWithSource().first.takeIf { it.isNotBlank() } ?: return null
        val kvKey = "hithink_fin_$symbol"
        val nowMs = clockProvider().toInstant().toEpochMilli()

        paperRepo.getKv(kvKey)?.let { raw ->
            val cached = runCatching { json.decodeFromString<HithinkFinancialSummary>(raw) }.getOrNull()
            if (cached != null && (nowMs - cached.fetchedAtEpochMs) in 0 until FINANCIAL_TTL_MS) {
                return cached
            }
        }

        if (client.isDailyLimited()) return null
        val candidates = candidateReportPeriods(asOfDate)
        for (report in candidates) {
            if (client.isDailyLimited()) break
            val fetched = client.fetchFinancialIndicators(symbol, report, key)
            if (fetched != null) {
                paperRepo.setKv(kvKey, json.encodeToString(fetched))
                return fetched
            }
        }
        return null
    }

    suspend fun getStockFundamentals(
        symbol: String,
        asOfDate: LocalDate = clockProvider().toLocalDate()
    ): HithinkStockFundamentals? {
        val key = resolveActiveKeyWithSource().first.takeIf { it.isNotBlank() } ?: return null
        if (client.isDailyLimited()) return null
        val thsCode = HithinkFinanceClient.toThsCode(symbol) ?: return null
        val nowMs = System.currentTimeMillis()

        val valuation = getValuationsBatch(listOf(symbol))[symbol]
        val financial = getLatestFinancialSummary(symbol, asOfDate)
        val anomalies = anomalyCache[symbol]?.takeIf { nowMs - it.fetchedAtMs < ANOMALY_TTL_MS }?.value
            ?: client.fetchStockAnomalies(symbol, key).also { anomalyCache[symbol] = TimedValue(nowMs, it) }
        val notices = noticeCache[symbol]?.takeIf { nowMs - it.fetchedAtMs < NOTICE_TTL_MS }?.value
            ?: client.fetchStockNotices(symbol, limit = 8, apiKey = key).also { noticeCache[symbol] = TimedValue(nowMs, it) }

        if (valuation == null && financial == null && anomalies.isEmpty() && notices.isEmpty()) {
            return null
        }
        return HithinkStockFundamentals(
            symbol = symbol,
            thscode = thsCode,
            valuation = valuation,
            financial = financial,
            anomalies = anomalies,
            recentNotices = notices
        )
    }

    internal fun candidateReportPeriods(asOfDate: LocalDate): List<String> {
        val y = asOfDate.year
        val m = asOfDate.monthValue
        // 按 A 股法定财报披露节奏从新到旧探测最多 3 个报告期
        return when {
            m >= 11 -> listOf("$y-3", "$y-2", "${y - 1}-4")
            m >= 9 -> listOf("$y-2", "$y-1", "${y - 1}-4")
            m >= 5 -> listOf("$y-1", "${y - 1}-4", "${y - 1}-3")
            else -> listOf("${y - 1}-4", "${y - 1}-3", "${y - 1}-2")
        }
    }

    companion object {
        const val KV_HITHINK_API_KEY = "hithink_finance_api_key"
        const val KV_HITHINK_LAST_VERIFIED_AT = "hithink_finance_last_verified_at"

        private const val PULSE_TTL_MS = 10 * 60 * 1000L
        private const val VALUATION_TTL_MS = 30 * 60 * 1000L
        private const val ANOMALY_TTL_MS = 15 * 60 * 1000L
        private const val NOTICE_TTL_MS = 30 * 60 * 1000L
        private const val FINANCIAL_TTL_MS = 7L * 24 * 60 * 60 * 1000L

        fun maskKey(raw: String): String {
            val clean = raw.trim()
            if (clean.isEmpty()) return ""
            return if (clean.length <= 8) "${clean.take(2)}****" else "${clean.take(4)}****${clean.takeLast(4)}"
        }
    }
}
