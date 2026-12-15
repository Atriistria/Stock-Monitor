package com.atride.asm.data.repository

import com.atride.asm.core.model.Stock
import com.atride.asm.core.model.StockSearchCandidate
import com.atride.asm.core.network.ApiResult
import com.atride.asm.core.network.SecIdResolver
import com.atride.asm.core.network.StockApiService
import com.atride.asm.data.local.DemoData
import com.atride.asm.data.local.db.AppMetaDao
import com.atride.asm.data.local.db.AppMetaEntity
import com.atride.asm.data.local.db.WatchlistDao
import com.atride.asm.data.local.db.toDomain
import com.atride.asm.data.local.db.toEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.abs

interface WatchlistRepository {
    fun getWatchlist(): Flow<List<Stock>>
    fun isWatched(symbol: String): Flow<Boolean>
    fun observePinnedSymbols(): Flow<Set<String>> = kotlinx.coroutines.flow.flowOf(emptySet())
    suspend fun togglePinSymbol(symbol: String): Boolean = false
    suspend fun findStock(symbol: String): Stock?
    suspend fun addStock(stock: Stock)
    suspend fun removeStock(symbol: String)
    suspend fun refreshQuotes(): ApiResult<List<Stock>>
    suspend fun searchStocks(keyword: String): ApiResult<List<StockSearchCandidate>>
    suspend fun addStockFromCandidate(candidate: StockSearchCandidate): ApiResult<Stock>
}

class WatchlistRepositoryImpl(
    private val apiService: StockApiService,
    private val watchlistDao: WatchlistDao,
    private val appMetaDao: AppMetaDao
) : WatchlistRepository {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val seedMutex = Mutex()
    private val refreshMutex = Mutex()

    @Volatile
    private var lastSuccessRefreshMs: Long = 0L

    init {
        DemoData.stocks.forEach { SecIdResolver.cache(it.symbol, it.secId) }
        scope.launch {
            ensureSeeded()
            refreshQuotes()
        }
    }

    private suspend fun ensureSeeded() {
        seedMutex.withLock {
            if (appMetaDao.getValue(META_KEY_SEEDED) != null) return
            if (watchlistDao.getAllOnce().isEmpty()) {
                val baseTime = System.currentTimeMillis()
                val seedEntities = DemoData.stocks.mapIndexed { index, stock ->
                    stock.toEntity(addedAt = baseTime + index)
                }
                watchlistDao.upsertAll(seedEntities)
            }
            appMetaDao.upsert(AppMetaEntity(META_KEY_SEEDED, "1"))
        }
    }

    override fun getWatchlist(): Flow<List<Stock>> =
        watchlistDao.observeAll().map { entities ->
            entities.map { entity ->
                SecIdResolver.cache(entity.symbol, entity.secId)
                entity.toDomain()
            }
        }

    override fun isWatched(symbol: String): Flow<Boolean> =
        watchlistDao.observeIsWatched(symbol)

    override fun observePinnedSymbols(): Flow<Set<String>> =
        appMetaDao.observeValue(META_KEY_PINNED).map { raw ->
            parsePinnedSet(raw)
        }

    override suspend fun togglePinSymbol(symbol: String): Boolean = withContext(Dispatchers.IO) {
        val current = parsePinnedSet(appMetaDao.getValue(META_KEY_PINNED)).toMutableSet()
        val nowPinned = if (current.contains(symbol)) {
            current.remove(symbol)
            false
        } else {
            current.add(symbol)
            true
        }
        appMetaDao.upsert(AppMetaEntity(META_KEY_PINNED, current.joinToString(",")))
        nowPinned
    }

    private fun parsePinnedSet(raw: String?): Set<String> =
        raw.orEmpty()
            .split(",")
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .toSet()

    override suspend fun findStock(symbol: String): Stock? = withContext(Dispatchers.IO) {
        ensureSeeded()
        watchlistDao.findBySymbol(symbol)?.toDomain()
    }

    override suspend fun addStock(stock: Stock) = withContext(Dispatchers.IO) {
        ensureSeeded()
        val existing = watchlistDao.findBySymbol(stock.symbol)
        val addedAt = existing?.addedAt ?: System.currentTimeMillis()
        watchlistDao.upsert(stock.toEntity(addedAt = addedAt))
    }

    override suspend fun removeStock(symbol: String) = withContext(Dispatchers.IO) {
        ensureSeeded()
        watchlistDao.deleteBySymbol(symbol)
        val pinned = parsePinnedSet(appMetaDao.getValue(META_KEY_PINNED))
        if (symbol in pinned) {
            appMetaDao.upsert(AppMetaEntity(META_KEY_PINNED, (pinned - symbol).joinToString(",")))
        }
    }

    override suspend fun searchStocks(keyword: String): ApiResult<List<StockSearchCandidate>> =
        apiService.searchStocks(keyword)

    override suspend fun addStockFromCandidate(candidate: StockSearchCandidate): ApiResult<Stock> =
        withContext(Dispatchers.IO) {
            ensureSeeded()
            SecIdResolver.cache(candidate.symbol, candidate.secId)
            val quoteResult = apiService.getStockQuote(candidate.symbol, candidate.secId)
            val stockToAdd = when (quoteResult) {
                is ApiResult.Success -> quoteResult.data.copy(
                    sparklinePoints = fetchSparkline(candidate.symbol, candidate.secId)
                )
                is ApiResult.Error -> Stock(
                    symbol = candidate.symbol,
                    name = candidate.name,
                    market = candidate.market,
                    currentPrice = 0.0,
                    changeAmount = 0.0,
                    changeRate = 0.0,
                    secId = candidate.secId
                )
                ApiResult.Loading -> return@withContext ApiResult.Loading
            }
            addStock(stockToAdd)
            ApiResult.Success(stockToAdd)
        }

    override suspend fun refreshQuotes(): ApiResult<List<Stock>> = withContext(Dispatchers.IO) {
        ensureSeeded()
        refreshMutex.withLock {
            val existingEntities = watchlistDao.getAllOnce()
            val currentList = existingEntities.map { it.toDomain() }
            if (currentList.isEmpty()) return@withLock ApiResult.Success(emptyList())

            val now = System.currentTimeMillis()
            if (now - lastSuccessRefreshMs < 2_000L && currentList.all { it.sparklinePoints.isNotEmpty() }) {
                return@withLock ApiResult.Success(currentList)
            }

            val secIds = currentList.map { stock ->
                SecIdResolver.resolve(stock.symbol, stock.market, stock.secId)
            }
            val batchResult = apiService.getBatchQuotes(secIds)
            if (batchResult !is ApiResult.Success) return@withLock batchResult

            val quoteMap = batchResult.data.associateBy { it.symbol }

            val missingSparkStocks = currentList.filter { it.sparklinePoints.isEmpty() }
            val sparklineMap = if (missingSparkStocks.isNotEmpty()) {
                coroutineScope {
                    missingSparkStocks.map { stock ->
                        async {
                            val secId = SecIdResolver.resolve(stock.symbol, stock.market, stock.secId)
                            stock.symbol to fetchSparkline(stock.symbol, secId)
                        }
                    }.awaitAll().toMap()
                }
            } else {
                emptyMap()
            }

            val addedAtMap = existingEntities.associate { it.symbol to it.addedAt }
            val updatedStocks = currentList.map { old ->
                val fresh = quoteMap[old.symbol]
                val spark = sparklineMap[old.symbol].orEmpty()
                if (fresh != null) {
                    fresh.copy(
                        isMonitored = old.isMonitored,
                        hasNewAiEvent = abs(fresh.changeRate) >= 2.0 ||
                            (!fresh.volumeRatio.isNaN() && fresh.volumeRatio >= 1.5),
                        sparklinePoints = old.sparklinePoints.ifEmpty { spark }
                    )
                } else {
                    old.copy(sparklinePoints = old.sparklinePoints.ifEmpty { spark })
                }
            }

            val updatedEntities = updatedStocks.mapIndexed { index, stock ->
                stock.toEntity(addedAt = addedAtMap[stock.symbol] ?: (now + index))
            }
            watchlistDao.upsertAll(updatedEntities)
            lastSuccessRefreshMs = System.currentTimeMillis()
            ApiResult.Success(updatedStocks)
        }
    }

    private suspend fun fetchSparkline(symbol: String, secId: String): List<Float> {
        val trendsResult = apiService.getIntradayTrends(symbol, ndays = 1, secIdHint = secId)
        if (trendsResult is ApiResult.Success && trendsResult.data.points.isNotEmpty()) {
            return downsample(trendsResult.data.points.map { it.price.toFloat() }, maxPoints = 28)
        }
        val klineResult = apiService.getKlines(symbol, klt = 101, limit = 20, secIdHint = secId)
        if (klineResult is ApiResult.Success && klineResult.data.isNotEmpty()) {
            return klineResult.data.map { it.close.toFloat() }
        }
        return emptyList()
    }

    private fun downsample(values: List<Float>, maxPoints: Int): List<Float> {
        if (values.size <= maxPoints) return values
        val step = (values.size - 1).toFloat() / (maxPoints - 1)
        return List(maxPoints) { i ->
            values[(i * step).toInt().coerceIn(values.indices)]
        }
    }

    private companion object {
        const val META_KEY_SEEDED = "watchlist_seeded"
        const val META_KEY_PINNED = "watchlist_pinned_symbols"
    }
}
