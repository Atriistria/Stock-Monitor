package com.atride.asm.server.storage

import com.atride.asm.server.domain.AShareTradingCalendar
import com.atride.asm.server.domain.DailyBar
import com.atride.asm.server.market.MarketDataGateway
import java.sql.Connection
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/**
 * 轻量嵌入式 H2 本地日 K 增量缓存（借鉴 Financial-API marketdb 增量同步与复权一致性思路）：
 * - 严格只缓存已收盘交易日（bar.date <= targetClosedDate）的完整日线，绝不让盘中未收盘 K 线污染缓存；
 * - 命中本地缓存时零网络请求（<2ms）；落后 <= 7 个交易日时仅增量拉取近 25 根合并；
 * - 前复权（fqt=1）除权漂移自愈：若重叠锚点日收盘价偏差 > 0.5%，自动全量刷新该标的复权序列，防止除权日出现假跌破；
 * - 单标的单复权口径自动裁剪保留最近 260 个交易日，防止手机 Termux H2 文件膨胀。
 */
class MarketBarCacheStore(
    private val baseRepo: SqliteAgentRepository
) {
    private val isoFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ssXXX")

    init {
        initSchema()
    }

    private fun initSchema() = baseRepo.withConnection { conn ->
        conn.createStatement().use { st ->
            st.execute(
                """
                CREATE TABLE IF NOT EXISTS cached_daily_bars (
                    symbol VARCHAR(32) NOT NULL,
                    fqt INTEGER NOT NULL,
                    trade_date VARCHAR(16) NOT NULL,
                    open_price DOUBLE PRECISION NOT NULL,
                    high_price DOUBLE PRECISION NOT NULL,
                    low_price DOUBLE PRECISION NOT NULL,
                    close_price DOUBLE PRECISION NOT NULL,
                    volume BIGINT NOT NULL,
                    turnover_yi DOUBLE PRECISION NOT NULL,
                    amplitude_pct DOUBLE PRECISION,
                    change_rate_pct DOUBLE PRECISION,
                    change_amount DOUBLE PRECISION,
                    turnover_rate_pct DOUBLE PRECISION,
                    updated_at VARCHAR(64) NOT NULL,
                    PRIMARY KEY (symbol, fqt, trade_date)
                );
                """.trimIndent()
            )
            st.execute("CREATE INDEX IF NOT EXISTS idx_cached_bars_sym_fqt_date ON cached_daily_bars (symbol, fqt, trade_date);")
        }
    }

    data class CacheFetchStats(
        val bars: List<DailyBar>,
        val cacheHit: Boolean,
        val fullRefreshed: Boolean
    )

    suspend fun getClosedDailyBars(
        symbol: String,
        targetClosedDate: String,
        limit: Int = 90,
        fqt: Int = 1,
        secIdHint: String = "",
        gateway: MarketDataGateway
    ): CacheFetchStats = getClosedDailyBarsWithFetcher(
        symbol = symbol,
        targetClosedDate = targetClosedDate,
        limit = limit,
        fqt = fqt
    ) { fetchLimit ->
        gateway.getDailyBars(symbol = symbol, limit = fetchLimit, fqt = fqt, secIdHint = secIdHint)
    }

    suspend fun getClosedDailyBarsWithFetcher(
        symbol: String,
        targetClosedDate: String,
        limit: Int = 90,
        fqt: Int = 1,
        fetcher: suspend (fetchLimit: Int) -> List<DailyBar>
    ): CacheFetchStats {
        val safeLimit = limit.coerceIn(10, MAX_RETAINED_BARS)
        val cachedAll = readBars(symbol, fqt)
        val cachedUpToTarget = cachedAll.filter { it.date <= targetClosedDate }
        val latestCachedDate = cachedAll.lastOrNull()?.date

        // 1. 完整命中缓存：最新收盘日已覆盖且条数充足 -> 零网络请求
        if (latestCachedDate != null && latestCachedDate >= targetClosedDate && cachedUpToTarget.size >= safeLimit) {
            return CacheFetchStats(
                bars = cachedUpToTarget.takeLast(safeLimit),
                cacheHit = true,
                fullRefreshed = false
            )
        }

        val nowIso = AShareTradingCalendar.nowShanghai().format(isoFmt)
        val canTryIncremental = latestCachedDate != null &&
            cachedAll.size >= safeLimit &&
            isSmallCalendarGap(latestCachedDate, targetClosedDate)

        if (canTryIncremental) {
            val incRaw = runCatching { fetcher(INCREMENTAL_FETCH_LIMIT) }.getOrDefault(emptyList())
            val incClosed = incRaw.filter { it.date <= targetClosedDate }.sortedBy { it.date }
            if (incClosed.isNotEmpty()) {
                val driftDetected = fqt == 1 && hasForwardAdjustmentDrift(cachedAll, incClosed)
                if (!driftDetected) {
                    upsertBars(symbol, fqt, incClosed, nowIso, replaceAll = false)
                    val merged = readBars(symbol, fqt).filter { it.date <= targetClosedDate }
                    return CacheFetchStats(
                        bars = merged.takeLast(safeLimit),
                        cacheHit = false,
                        fullRefreshed = false
                    )
                }
            }
        }

        // 2. 全量刷新（首次建库、落后过久或检测到前复权除权漂移）
        val fullLimit = maxOf(safeLimit + 30, DEFAULT_FULL_FETCH_LIMIT).coerceAtMost(MAX_RETAINED_BARS)
        val fullRaw = runCatching { fetcher(fullLimit) }.getOrDefault(emptyList())
        val fullClosed = fullRaw.filter { it.date <= targetClosedDate }.sortedBy { it.date }
        if (fullClosed.isNotEmpty()) {
            upsertBars(symbol, fqt, fullClosed, nowIso, replaceAll = (fqt == 1))
            val latest = readBars(symbol, fqt).filter { it.date <= targetClosedDate }
            return CacheFetchStats(
                bars = latest.takeLast(safeLimit),
                cacheHit = false,
                fullRefreshed = true
            )
        }

        // 3. 远端全部失败时优雅降级返回本地已有历史
        return CacheFetchStats(
            bars = cachedUpToTarget.takeLast(safeLimit),
            cacheHit = cachedUpToTarget.isNotEmpty(),
            fullRefreshed = false
        )
    }

    fun readBars(symbol: String, fqt: Int): List<DailyBar> = baseRepo.withConnection { conn ->
        val list = mutableListOf<DailyBar>()
        conn.prepareStatement(
            """
            SELECT trade_date, open_price, high_price, low_price, close_price, volume, turnover_yi,
                   amplitude_pct, change_rate_pct, change_amount, turnover_rate_pct
            FROM cached_daily_bars
            WHERE symbol = ? AND fqt = ?
            ORDER BY trade_date ASC
            """.trimIndent()
        ).use { ps ->
            ps.setString(1, symbol)
            ps.setInt(2, fqt)
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    list += DailyBar(
                        date = rs.getString("trade_date"),
                        open = rs.getDouble("open_price"),
                        high = rs.getDouble("high_price"),
                        low = rs.getDouble("low_price"),
                        close = rs.getDouble("close_price"),
                        volume = rs.getLong("volume"),
                        turnoverYi = rs.getDouble("turnover_yi"),
                        amplitudePct = rs.getObject("amplitude_pct")?.let { (it as Number).toDouble() },
                        changeRatePct = rs.getObject("change_rate_pct")?.let { (it as Number).toDouble() },
                        changeAmount = rs.getObject("change_amount")?.let { (it as Number).toDouble() },
                        turnoverRatePct = rs.getObject("turnover_rate_pct")?.let { (it as Number).toDouble() }
                    )
                }
            }
        }
        list
    }

    private fun upsertBars(
        symbol: String,
        fqt: Int,
        bars: List<DailyBar>,
        nowIso: String,
        replaceAll: Boolean
    ) = baseRepo.withTransaction { conn ->
        if (replaceAll) {
            conn.prepareStatement("DELETE FROM cached_daily_bars WHERE symbol = ? AND fqt = ?").use { ps ->
                ps.setString(1, symbol)
                ps.setInt(2, fqt)
                ps.executeUpdate()
            }
        }
        conn.prepareStatement(
            """
            MERGE INTO cached_daily_bars (
                symbol, fqt, trade_date, open_price, high_price, low_price, close_price,
                volume, turnover_yi, amplitude_pct, change_rate_pct, change_amount, turnover_rate_pct, updated_at
            ) KEY (symbol, fqt, trade_date)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent()
        ).use { ps ->
            for (bar in bars) {
                ps.setString(1, symbol)
                ps.setInt(2, fqt)
                ps.setString(3, bar.date)
                ps.setDouble(4, bar.open)
                ps.setDouble(5, bar.high)
                ps.setDouble(6, bar.low)
                ps.setDouble(7, bar.close)
                ps.setLong(8, bar.volume)
                ps.setDouble(9, bar.turnoverYi)
                setNullableDouble(ps, 10, bar.amplitudePct)
                setNullableDouble(ps, 11, bar.changeRatePct)
                setNullableDouble(ps, 12, bar.changeAmount)
                setNullableDouble(ps, 13, bar.turnoverRatePct)
                ps.setString(14, nowIso)
                ps.addBatch()
            }
            ps.executeBatch()
        }
        trimOldBarsConn(conn, symbol, fqt)
    }

    private fun trimOldBarsConn(conn: Connection, symbol: String, fqt: Int) {
        val dates = mutableListOf<String>()
        conn.prepareStatement(
            "SELECT trade_date FROM cached_daily_bars WHERE symbol = ? AND fqt = ? ORDER BY trade_date DESC"
        ).use { ps ->
            ps.setString(1, symbol)
            ps.setInt(2, fqt)
            ps.executeQuery().use { rs ->
                while (rs.next()) dates += rs.getString(1)
            }
        }
        if (dates.size > MAX_RETAINED_BARS) {
            val cutoffDate = dates[MAX_RETAINED_BARS - 1]
            conn.prepareStatement(
                "DELETE FROM cached_daily_bars WHERE symbol = ? AND fqt = ? AND trade_date < ?"
            ).use { ps ->
                ps.setString(1, symbol)
                ps.setInt(2, fqt)
                ps.setString(3, cutoffDate)
                ps.executeUpdate()
            }
        }
    }

    private fun setNullableDouble(ps: java.sql.PreparedStatement, index: Int, value: Double?) {
        if (value == null || value.isNaN() || value.isInfinite()) {
            ps.setNull(index, java.sql.Types.DOUBLE)
        } else {
            ps.setDouble(index, value)
        }
    }

    internal fun hasForwardAdjustmentDrift(cached: List<DailyBar>, incoming: List<DailyBar>): Boolean {
        if (cached.isEmpty() || incoming.isEmpty()) return false
        val cachedByDate = cached.associateBy { it.date }
        val overlap = incoming.lastOrNull { it.date in cachedByDate } ?: return false
        val oldClose = cachedByDate[overlap.date]?.close ?: return false
        if (oldClose <= 0.0 || overlap.close <= 0.0) return false
        return abs(overlap.close - oldClose) / oldClose > FQT_DRIFT_THRESHOLD_RATIO
    }

    private fun isSmallCalendarGap(cachedDateStr: String, targetDateStr: String): Boolean {
        val cDate = runCatching { LocalDate.parse(cachedDateStr) }.getOrNull() ?: return false
        val tDate = runCatching { LocalDate.parse(targetDateStr) }.getOrNull() ?: return false
        val days = ChronoUnit.DAYS.between(cDate, tDate)
        return days in 0..MAX_INCREMENTAL_CALENDAR_DAYS
    }

    companion object {
        const val MAX_RETAINED_BARS = 260
        const val DEFAULT_FULL_FETCH_LIMIT = 140
        const val INCREMENTAL_FETCH_LIMIT = 25
        const val MAX_INCREMENTAL_CALENDAR_DAYS = 14L
        const val FQT_DRIFT_THRESHOLD_RATIO = 0.005
    }
}
