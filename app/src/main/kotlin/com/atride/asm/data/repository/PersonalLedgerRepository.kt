package com.atride.asm.data.repository

import com.atride.asm.core.model.DEFAULT_PERSONAL_ACCOUNT_ID
import com.atride.asm.core.model.HoldingAccountType
import com.atride.asm.core.model.LedgerImportMode
import com.atride.asm.core.model.MarketType
import com.atride.asm.core.model.PersonalAccount
import com.atride.asm.core.model.PersonalFeeConfig
import com.atride.asm.core.model.PersonalLedgerSummary
import com.atride.asm.core.model.PersonalPosition
import com.atride.asm.core.model.PersonalTradeRecord
import com.atride.asm.core.model.PersonalTradeSide
import com.atride.asm.core.model.StockHoldingOverlay
import com.atride.asm.core.model.StockSearchCandidate
import com.atride.asm.core.model.StockTradeMark
import com.atride.asm.core.model.TradeMarkerSide
import com.atride.asm.core.model.toLiveHoldingOverlay
import com.atride.asm.core.network.ApiResult
import com.atride.asm.core.network.SecIdResolver
import com.atride.asm.core.network.StockApiService
import com.atride.asm.data.local.db.PersonalAccountEntity
import com.atride.asm.data.local.db.PersonalLedgerDao
import com.atride.asm.data.local.db.PersonalPositionEntity
import com.atride.asm.data.local.db.PersonalTradeEntity
import com.atride.asm.feature.ledger.domain.PersonalLedgerCalculator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.util.UUID

data class LedgerImportPositionInput(
    val symbol: String,
    val secId: String = "",
    val stockName: String,
    val marketType: MarketType = MarketType.A_SHARE,
    val quantity: Int,
    val availableQuantity: Int = quantity,
    val averageCost: Double,
    val livePrice: Double = averageCost,
    val prevClose: Double = averageCost
)

interface PersonalLedgerRepository {
    fun observeLedgerSummary(accountId: String = DEFAULT_PERSONAL_ACCOUNT_ID): Flow<PersonalLedgerSummary>
    fun observeRecentTrades(accountId: String = DEFAULT_PERSONAL_ACCOUNT_ID, limit: Int = 80): Flow<List<PersonalTradeRecord>>
    suspend fun ensureDefaultAccount(): PersonalAccount
    suspend fun searchStocks(keyword: String): ApiResult<List<StockSearchCandidate>>
    suspend fun refreshLiveQuotes(accountId: String = DEFAULT_PERSONAL_ACCOUNT_ID): ApiResult<Int>

    suspend fun recordBuy(
        symbol: String,
        secId: String,
        stockName: String,
        marketType: MarketType,
        quantity: Int,
        price: Double,
        feeOverride: Double? = null,
        syncCash: Boolean = true,
        isInitialSnapshot: Boolean = false,
        note: String = "",
        accountId: String = DEFAULT_PERSONAL_ACCOUNT_ID
    ): Result<PersonalTradeRecord>

    suspend fun recordSell(
        symbol: String,
        quantity: Int,
        price: Double,
        feeOverride: Double? = null,
        syncCash: Boolean = true,
        note: String = "",
        accountId: String = DEFAULT_PERSONAL_ACCOUNT_ID
    ): Result<PersonalTradeRecord>

    suspend fun calibratePosition(
        symbol: String,
        secId: String,
        stockName: String,
        marketType: MarketType,
        quantity: Int,
        availableQuantity: Int,
        averageCost: Double,
        note: String = "",
        accountId: String = DEFAULT_PERSONAL_ACCOUNT_ID
    ): Result<Unit>

    suspend fun calibrateCash(
        cashBalance: Double,
        note: String = "",
        accountId: String = DEFAULT_PERSONAL_ACCOUNT_ID
    ): Result<Unit>

    suspend fun updateFeeConfig(
        feeConfig: PersonalFeeConfig,
        accountName: String? = null,
        accountId: String = DEFAULT_PERSONAL_ACCOUNT_ID
    ): Result<Unit>

    suspend fun applyBatchImport(
        mode: LedgerImportMode,
        detectedCash: Double?,
        positions: List<LedgerImportPositionInput>,
        note: String = "OCR 持仓截图同步",
        accountId: String = DEFAULT_PERSONAL_ACCOUNT_ID
    ): Result<Int>

    suspend fun deleteTradeRecord(tradeId: String)
}

class PersonalLedgerRepositoryImpl(
    private val dao: PersonalLedgerDao,
    private val apiService: StockApiService
) : PersonalLedgerRepository {

    override fun observeLedgerSummary(accountId: String): Flow<PersonalLedgerSummary> = combine(
        dao.observeAccount(accountId),
        dao.observePositions(accountId),
        dao.observeTotalRealizedPnl(accountId)
    ) { accountEntity, posEntities, realizedPnl ->
        val account = accountEntity?.toDomain() ?: PersonalAccount(id = accountId)
        val positions = posEntities.map { it.toDomain() }
        PersonalLedgerCalculator.summarize(
            account = account,
            positions = positions,
            totalRealizedPnl = realizedPnl
        )
    }

    override fun observeRecentTrades(accountId: String, limit: Int): Flow<List<PersonalTradeRecord>> =
        dao.observeRecentTrades(accountId, limit).map { list -> list.map { it.toDomain() } }

    override suspend fun ensureDefaultAccount(): PersonalAccount = withContext(Dispatchers.IO) {
        val existing = dao.getAccount(DEFAULT_PERSONAL_ACCOUNT_ID)
        if (existing != null) return@withContext existing.toDomain()
        val initial = PersonalAccount(
            id = DEFAULT_PERSONAL_ACCOUNT_ID,
            name = "我的实盘",
            cashBalance = 0.0,
            initialCapital = 0.0,
            feeConfig = PersonalFeeConfig(),
            updatedAtEpochMs = 0L
        )
        dao.upsertAccount(initial.toEntity())
        initial
    }

    override suspend fun searchStocks(keyword: String): ApiResult<List<StockSearchCandidate>> =
        withContext(Dispatchers.IO) {
            apiService.searchStocks(keyword)
        }

    override suspend fun refreshLiveQuotes(accountId: String): ApiResult<Int> = withContext(Dispatchers.IO) {
        val positions = dao.listPositions(accountId)
        if (positions.isEmpty()) return@withContext ApiResult.Success(0)

        val secIdBySymbol = positions.associate { pos ->
            val resolved = SecIdResolver.resolve(
                symbol = pos.symbol,
                market = parseMarketType(pos.marketType),
                secIdHint = pos.secId
            )
            pos.symbol to resolved
        }
        val secIds = secIdBySymbol.values.distinct()
        when (val res = apiService.getBatchQuotes(secIds)) {
            is ApiResult.Success -> {
                val now = System.currentTimeMillis()
                val bySymbol = res.data.associateBy { it.symbol.uppercase() }
                var updated = 0
                positions.forEach { pos ->
                    val quote = bySymbol[pos.symbol.uppercase()]
                    if (quote != null && quote.currentPrice > 0.0) {
                        val prevClose = if (quote.preClose.isFinite() && quote.preClose > 0.0) quote.preClose else quote.currentPrice
                        dao.updateQuoteCache(
                            accountId = accountId,
                            symbol = pos.symbol,
                            lastPrice = quote.currentPrice,
                            prevClose = prevClose,
                            updatedAt = now
                        )
                        updated++
                    }
                }
                ApiResult.Success(updated)
            }
            is ApiResult.Error -> res
            ApiResult.Loading -> ApiResult.Success(0)
        }
    }

    override suspend fun recordBuy(
        symbol: String,
        secId: String,
        stockName: String,
        marketType: MarketType,
        quantity: Int,
        price: Double,
        feeOverride: Double?,
        syncCash: Boolean,
        isInitialSnapshot: Boolean,
        note: String,
        accountId: String
    ): Result<PersonalTradeRecord> = withContext(Dispatchers.IO) {
        runCatching {
            val account = dao.getAccount(accountId)?.toDomain() ?: ensureDefaultAccount()
            val cleanSym = symbol.trim().uppercase()
            val existing = dao.getPosition(accountId, cleanSym)?.toDomain()
            val resolvedSecId = SecIdResolver.resolve(cleanSym, marketType, secId)
            val mutation = PersonalLedgerCalculator.applyBuy(
                account = account,
                existingPosition = existing,
                symbol = cleanSym,
                secId = resolvedSecId,
                stockName = stockName.ifBlank { existing?.stockName ?: cleanSym },
                marketType = marketType,
                buyQuantity = quantity,
                buyPrice = price,
                feeOverride = feeOverride,
                syncCash = syncCash,
                isInitialSnapshot = isInitialSnapshot,
                note = note
            )
            dao.applyTradeTransaction(
                updatedAccount = mutation.updatedAccount.toEntity(),
                updatedPosition = mutation.updatedPosition?.toEntity(),
                removedSymbol = mutation.removedSymbol,
                tradeRecord = mutation.tradeRecord.toEntity()
            )
            mutation.tradeRecord
        }
    }

    override suspend fun recordSell(
        symbol: String,
        quantity: Int,
        price: Double,
        feeOverride: Double?,
        syncCash: Boolean,
        note: String,
        accountId: String
    ): Result<PersonalTradeRecord> = withContext(Dispatchers.IO) {
        runCatching {
            val account = dao.getAccount(accountId)?.toDomain() ?: ensureDefaultAccount()
            val cleanSym = symbol.trim().uppercase()
            val existing = dao.getPosition(accountId, cleanSym)?.toDomain()
                ?: error("未找到 $cleanSym 的实盘持仓")
            val mutation = PersonalLedgerCalculator.applySell(
                account = account,
                existingPosition = existing,
                sellQuantity = quantity,
                sellPrice = price,
                feeOverride = feeOverride,
                syncCash = syncCash,
                note = note
            )
            dao.applyTradeTransaction(
                updatedAccount = mutation.updatedAccount.toEntity(),
                updatedPosition = mutation.updatedPosition?.toEntity(),
                removedSymbol = mutation.removedSymbol,
                tradeRecord = mutation.tradeRecord.toEntity()
            )
            mutation.tradeRecord
        }
    }

    override suspend fun calibratePosition(
        symbol: String,
        secId: String,
        stockName: String,
        marketType: MarketType,
        quantity: Int,
        availableQuantity: Int,
        averageCost: Double,
        note: String,
        accountId: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val account = dao.getAccount(accountId)?.toDomain() ?: ensureDefaultAccount()
            val cleanSym = symbol.trim().uppercase()
            val existing = dao.getPosition(accountId, cleanSym)?.toDomain()
            val resolvedSecId = SecIdResolver.resolve(cleanSym, marketType, secId.ifBlank { existing?.secId.orEmpty() })
            val mutation = PersonalLedgerCalculator.applyPositionCalibration(
                account = account,
                symbol = cleanSym,
                secId = resolvedSecId,
                stockName = stockName.ifBlank { existing?.stockName ?: cleanSym },
                marketType = marketType,
                newQuantity = quantity,
                newAvailableQuantity = availableQuantity,
                newAverageCost = averageCost,
                existingPrice = existing?.lastPrice ?: averageCost,
                existingPrevClose = existing?.prevClose ?: averageCost,
                note = note
            )
            dao.applyTradeTransaction(
                updatedAccount = mutation.updatedAccount.toEntity(),
                updatedPosition = mutation.updatedPosition?.toEntity(),
                removedSymbol = mutation.removedSymbol,
                tradeRecord = mutation.tradeRecord.toEntity()
            )
        }
    }

    override suspend fun calibrateCash(
        cashBalance: Double,
        note: String,
        accountId: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val account = dao.getAccount(accountId)?.toDomain() ?: ensureDefaultAccount()
            val mutation = PersonalLedgerCalculator.applyCashCalibration(
                account = account,
                newCashBalance = cashBalance,
                note = note
            )
            dao.applyTradeTransaction(
                updatedAccount = mutation.updatedAccount.toEntity(),
                updatedPosition = null,
                removedSymbol = null,
                tradeRecord = mutation.tradeRecord.toEntity()
            )
        }
    }

    override suspend fun updateFeeConfig(
        feeConfig: PersonalFeeConfig,
        accountName: String?,
        accountId: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val account = dao.getAccount(accountId)?.toDomain() ?: ensureDefaultAccount()
            val next = account.copy(
                name = accountName?.trim()?.takeIf { it.isNotBlank() } ?: account.name,
                feeConfig = feeConfig,
                updatedAtEpochMs = System.currentTimeMillis()
            )
            dao.upsertAccount(next.toEntity())
        }
    }

    override suspend fun applyBatchImport(
        mode: LedgerImportMode,
        detectedCash: Double?,
        positions: List<LedgerImportPositionInput>,
        note: String,
        accountId: String
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val account = dao.getAccount(accountId)?.toDomain() ?: ensureDefaultAccount()
            val now = System.currentTimeMillis()
            val today = PersonalLedgerCalculator.todayDateShanghai()

            val validRows = positions
                .filter { it.symbol.isNotBlank() && it.quantity > 0 && it.averageCost.isFinite() && it.averageCost > 0.0 }
                .associateBy { it.symbol.trim().uppercase() }
                .values
                .toList()

            val nextAccount = account.copy(
                cashBalance = detectedCash?.takeIf { it.isFinite() && it >= 0.0 }
                    ?.let(PersonalLedgerCalculator::round2)
                    ?: account.cashBalance,
                updatedAtEpochMs = now
            )

            val entities = validRows.map { row ->
                val cleanSym = row.symbol.trim().uppercase()
                val resolvedSecId = SecIdResolver.resolve(cleanSym, row.marketType, row.secId)
                PersonalPositionEntity(
                    accountId = accountId,
                    symbol = cleanSym,
                    secId = resolvedSecId,
                    stockName = row.stockName.trim().ifBlank { cleanSym },
                    marketType = row.marketType.name,
                    quantity = row.quantity,
                    availableQuantity = row.availableQuantity.coerceIn(0, row.quantity),
                    averageCost = PersonalLedgerCalculator.round4(row.averageCost),
                    lastBuyDate = "",
                    lastPriceCache = row.livePrice.takeIf { it.isFinite() && it > 0.0 } ?: row.averageCost,
                    prevCloseCache = row.prevClose.takeIf { it.isFinite() && it > 0.0 } ?: row.averageCost,
                    updatedAtEpochMs = now
                )
            }

            val audit = PersonalTradeEntity(
                id = "pt_${UUID.randomUUID().toString().take(12)}",
                accountId = accountId,
                symbol = if (validRows.size == 1) validRows.first().symbol.uppercase() else "BATCH",
                stockName = if (mode == LedgerImportMode.REPLACE_ALL) "全量对齐 (${entities.size}只)" else "增量同步 (${entities.size}只)",
                side = PersonalTradeSide.CALIBRATE.name,
                quantity = entities.size,
                price = nextAccount.cashBalance,
                fee = 0.0,
                realizedPnl = 0.0,
                note = note.trim(),
                tradeDate = today,
                createdAtEpochMs = now
            )

            when (mode) {
                LedgerImportMode.REPLACE_ALL -> dao.replaceAllPositionsTransaction(
                    updatedAccount = nextAccount.toEntity(),
                    newPositions = entities,
                    auditRecord = audit
                )
                LedgerImportMode.MERGE_UPDATE -> dao.mergePositionsTransaction(
                    updatedAccount = nextAccount.toEntity(),
                    mergedPositions = entities,
                    auditRecord = audit
                )
            }
            entities.size
        }
    }

    override suspend fun deleteTradeRecord(tradeId: String) = withContext(Dispatchers.IO) {
        dao.deleteTrade(tradeId)
    }
}

/**
 * 将本地 Room 个人实盘账本接入个股详情页「持仓成本叠加」扩展点：
 * - 个股详情页 K 线、分时图与顶部成本条自动优先显示品牌蓝「实盘持仓 / 实盘成本」。
 */
class RoomPersonalPositionProvider(
    private val dao: PersonalLedgerDao
) : PersonalPositionProvider {

    override suspend fun getHoldingsForSymbol(symbol: String): List<StockHoldingOverlay> =
        withContext(Dispatchers.IO) {
            val clean = symbol.trim().uppercase()
            if (clean.isBlank()) return@withContext emptyList()
            val entities = dao.findPositionsBySymbol(clean)
            if (entities.isEmpty()) return@withContext emptyList()

            val accountNames = dao.listAllAccounts().associate { it.id to it.name }
            entities.map { entity ->
                val unlocked = PersonalLedgerCalculator.unlockTPlusOneIfNeeded(entity.toDomain())
                val accName = accountNames[entity.accountId]?.takeIf { it.isNotBlank() } ?: "我的实盘"
                unlocked.toLiveHoldingOverlay(accountName = accName)
            }
        }

    override suspend fun getTradesForSymbol(symbol: String): List<StockTradeMark> =
        withContext(Dispatchers.IO) {
            val clean = symbol.trim().uppercase()
            if (clean.isBlank()) return@withContext emptyList()
            val trades = dao.findTradesBySymbol(clean)
            if (trades.isEmpty()) return@withContext emptyList()

            val accountNames = dao.listAllAccounts().associate { it.id to it.name }
            trades.mapNotNull { entity ->
                val side = when (entity.side.uppercase()) {
                    PersonalTradeSide.BUY.name -> TradeMarkerSide.BUY
                    PersonalTradeSide.SELL.name -> TradeMarkerSide.SELL
                    else -> null
                } ?: return@mapNotNull null
                val cleanDate = entity.tradeDate.trim().take(10)
                if (cleanDate.length < 10 || entity.quantity <= 0 || !entity.price.isFinite() || entity.price <= 0.0) {
                    return@mapNotNull null
                }
                val accName = accountNames[entity.accountId]?.takeIf { it.isNotBlank() } ?: "我的实盘"
                StockTradeMark(
                    id = entity.id,
                    accountId = entity.accountId,
                    accountName = accName,
                    accountType = HoldingAccountType.PERSONAL_LIVE,
                    symbol = entity.symbol,
                    side = side,
                    tradeDate = cleanDate,
                    fillPrice = entity.price,
                    quantity = entity.quantity,
                    realizedPnl = entity.realizedPnl
                )
            }
        }
}

private fun parseMarketType(raw: String): MarketType =
    MarketType.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: MarketType.A_SHARE

private fun parseTradeSide(raw: String): PersonalTradeSide =
    PersonalTradeSide.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: PersonalTradeSide.CALIBRATE

private fun PersonalAccountEntity.toDomain(): PersonalAccount = PersonalAccount(
    id = id,
    name = name,
    cashBalance = cashBalance,
    initialCapital = initialCapital,
    feeConfig = PersonalFeeConfig(
        commissionRate = commissionRate,
        minCommission = minCommission,
        stampDutyRate = stampDutyRate,
        transferFeeRate = transferFeeRate
    ),
    updatedAtEpochMs = updatedAtEpochMs
)

private fun PersonalAccount.toEntity(): PersonalAccountEntity = PersonalAccountEntity(
    id = id,
    name = name,
    cashBalance = cashBalance,
    initialCapital = initialCapital,
    commissionRate = feeConfig.commissionRate,
    minCommission = feeConfig.minCommission,
    stampDutyRate = feeConfig.stampDutyRate,
    transferFeeRate = feeConfig.transferFeeRate,
    updatedAtEpochMs = updatedAtEpochMs
)

private fun PersonalPositionEntity.toDomain(): PersonalPosition = PersonalPosition(
    accountId = accountId,
    symbol = symbol,
    secId = secId,
    stockName = stockName,
    marketType = parseMarketType(marketType),
    quantity = quantity,
    availableQuantity = availableQuantity,
    averageCost = averageCost,
    lastBuyDate = lastBuyDate,
    lastPrice = lastPriceCache,
    prevClose = prevCloseCache,
    updatedAtEpochMs = updatedAtEpochMs
)

private fun PersonalPosition.toEntity(): PersonalPositionEntity = PersonalPositionEntity(
    accountId = accountId,
    symbol = symbol,
    secId = secId,
    stockName = stockName,
    marketType = marketType.name,
    quantity = quantity,
    availableQuantity = availableQuantity,
    averageCost = averageCost,
    lastBuyDate = lastBuyDate,
    lastPriceCache = lastPrice,
    prevCloseCache = prevClose,
    updatedAtEpochMs = updatedAtEpochMs
)

private fun PersonalTradeEntity.toDomain(): PersonalTradeRecord = PersonalTradeRecord(
    id = id,
    accountId = accountId,
    symbol = symbol,
    stockName = stockName,
    side = parseTradeSide(side),
    quantity = quantity,
    price = price,
    fee = fee,
    realizedPnl = realizedPnl,
    note = note,
    tradeDate = tradeDate,
    createdAtEpochMs = createdAtEpochMs
)

private fun PersonalTradeRecord.toEntity(): PersonalTradeEntity = PersonalTradeEntity(
    id = id,
    accountId = accountId,
    symbol = symbol,
    stockName = stockName,
    side = side.name,
    quantity = quantity,
    price = price,
    fee = fee,
    realizedPnl = realizedPnl,
    note = note,
    tradeDate = tradeDate,
    createdAtEpochMs = createdAtEpochMs
)
