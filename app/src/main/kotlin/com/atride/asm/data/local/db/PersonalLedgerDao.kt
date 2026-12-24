package com.atride.asm.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface PersonalLedgerDao {

    @Query("SELECT * FROM personal_accounts WHERE id = :accountId LIMIT 1")
    fun observeAccount(accountId: String): Flow<PersonalAccountEntity?>

    @Query("SELECT * FROM personal_accounts WHERE id = :accountId LIMIT 1")
    suspend fun getAccount(accountId: String): PersonalAccountEntity?

    @Query("SELECT * FROM personal_accounts ORDER BY updatedAtEpochMs ASC")
    suspend fun listAllAccounts(): List<PersonalAccountEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAccount(entity: PersonalAccountEntity)

    @Query("SELECT * FROM personal_positions WHERE accountId = :accountId AND quantity > 0 ORDER BY (quantity * CASE WHEN lastPriceCache > 0 THEN lastPriceCache ELSE averageCost END) DESC, symbol ASC")
    fun observePositions(accountId: String): Flow<List<PersonalPositionEntity>>

    @Query("SELECT * FROM personal_positions WHERE accountId = :accountId AND quantity > 0 ORDER BY symbol ASC")
    suspend fun listPositions(accountId: String): List<PersonalPositionEntity>

    @Query("SELECT * FROM personal_positions WHERE symbol = :symbol AND quantity > 0")
    suspend fun findPositionsBySymbol(symbol: String): List<PersonalPositionEntity>

    @Query("SELECT * FROM personal_positions WHERE accountId = :accountId AND symbol = :symbol LIMIT 1")
    suspend fun getPosition(accountId: String, symbol: String): PersonalPositionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPosition(entity: PersonalPositionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPositions(entities: List<PersonalPositionEntity>)

    @Query("DELETE FROM personal_positions WHERE accountId = :accountId AND symbol = :symbol")
    suspend fun deletePosition(accountId: String, symbol: String)

    @Query("DELETE FROM personal_positions WHERE accountId = :accountId")
    suspend fun deleteAllPositionsForAccount(accountId: String)

    @Query("UPDATE personal_positions SET lastPriceCache = :lastPrice, prevCloseCache = :prevClose, updatedAtEpochMs = :updatedAt WHERE accountId = :accountId AND symbol = :symbol")
    suspend fun updateQuoteCache(
        accountId: String,
        symbol: String,
        lastPrice: Double,
        prevClose: Double,
        updatedAt: Long
    )

    @Query("SELECT * FROM personal_trades WHERE accountId = :accountId ORDER BY createdAtEpochMs DESC LIMIT :limit")
    fun observeRecentTrades(accountId: String, limit: Int = 100): Flow<List<PersonalTradeEntity>>

    @Query("SELECT * FROM personal_trades WHERE symbol = :symbol AND side IN ('BUY', 'SELL') ORDER BY tradeDate ASC, createdAtEpochMs ASC")
    suspend fun findTradesBySymbol(symbol: String): List<PersonalTradeEntity>

    @Query("SELECT COALESCE(SUM(realizedPnl), 0.0) FROM personal_trades WHERE accountId = :accountId")
    fun observeTotalRealizedPnl(accountId: String): Flow<Double>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTrade(entity: PersonalTradeEntity)

    @Query("DELETE FROM personal_trades WHERE id = :tradeId")
    suspend fun deleteTrade(tradeId: String)

    @Transaction
    suspend fun applyTradeTransaction(
        updatedAccount: PersonalAccountEntity,
        updatedPosition: PersonalPositionEntity?,
        removedSymbol: String?,
        tradeRecord: PersonalTradeEntity
    ) {
        upsertAccount(updatedAccount)
        if (updatedPosition != null) {
            upsertPosition(updatedPosition)
        } else if (!removedSymbol.isNullOrBlank()) {
            deletePosition(updatedAccount.id, removedSymbol)
        }
        insertTrade(tradeRecord)
    }

    @Transaction
    suspend fun replaceAllPositionsTransaction(
        updatedAccount: PersonalAccountEntity,
        newPositions: List<PersonalPositionEntity>,
        auditRecord: PersonalTradeEntity
    ) {
        upsertAccount(updatedAccount)
        deleteAllPositionsForAccount(updatedAccount.id)
        if (newPositions.isNotEmpty()) {
            upsertPositions(newPositions)
        }
        insertTrade(auditRecord)
    }

    @Transaction
    suspend fun mergePositionsTransaction(
        updatedAccount: PersonalAccountEntity,
        mergedPositions: List<PersonalPositionEntity>,
        auditRecord: PersonalTradeEntity
    ) {
        upsertAccount(updatedAccount)
        if (mergedPositions.isNotEmpty()) {
            upsertPositions(mergedPositions)
        }
        insertTrade(auditRecord)
    }
}
