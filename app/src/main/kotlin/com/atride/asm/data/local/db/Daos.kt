package com.atride.asm.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface AppMetaDao {
    @Query("SELECT value FROM app_meta WHERE `key` = :key LIMIT 1")
    suspend fun getValue(key: String): String?

    @Query("SELECT value FROM app_meta WHERE `key` = :key LIMIT 1")
    fun observeValue(key: String): Flow<String?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: AppMetaEntity)
}

@Dao
interface WatchlistDao {
    @Query("SELECT * FROM watched_stocks ORDER BY addedAt ASC")
    fun observeAll(): Flow<List<WatchedStockEntity>>

    @Query("SELECT EXISTS(SELECT 1 FROM watched_stocks WHERE symbol = :symbol)")
    fun observeIsWatched(symbol: String): Flow<Boolean>

    @Query("SELECT * FROM watched_stocks WHERE symbol = :symbol LIMIT 1")
    suspend fun findBySymbol(symbol: String): WatchedStockEntity?

    @Query("SELECT * FROM watched_stocks ORDER BY addedAt ASC")
    suspend fun getAllOnce(): List<WatchedStockEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: WatchedStockEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<WatchedStockEntity>)

    @Query("DELETE FROM watched_stocks WHERE symbol = :symbol")
    suspend fun deleteBySymbol(symbol: String)
}

@Dao
interface MonitorTaskDao {
    @Query("SELECT * FROM monitor_tasks ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<MonitorTaskEntity>>

    @Query("SELECT * FROM monitor_tasks ORDER BY createdAt DESC")
    suspend fun getAllOnce(): List<MonitorTaskEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: MonitorTaskEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<MonitorTaskEntity>)

    @Query("UPDATE monitor_tasks SET status = :status WHERE id = :id")
    suspend fun updateStatus(id: String, status: String)

    @Query("DELETE FROM monitor_tasks WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface MarketEventDao {
    @Query("SELECT * FROM market_events ORDER BY createdAt DESC LIMIT :limit")
    fun observeRecent(limit: Int = 100): Flow<List<MarketEventEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<MarketEventEntity>)

    @Query(
        "DELETE FROM market_events WHERE id NOT IN " +
            "(SELECT id FROM market_events ORDER BY createdAt DESC LIMIT :limit)"
    )
    suspend fun trimToLimit(limit: Int = 100)
}

@Dao
interface AnalysisMessageDao {
    @Query("SELECT * FROM analysis_messages ORDER BY createdAt ASC")
    fun observeAll(): Flow<List<AnalysisMessageEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: AnalysisMessageEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<AnalysisMessageEntity>)

    @Query("DELETE FROM analysis_messages")
    suspend fun deleteAll()
}

@Dao
interface StockDecisionDao {

    @Query("SELECT * FROM stock_decisions WHERE isLatestForDate = 1 ORDER BY decisionDate DESC, generatedEpochMs DESC")
    fun observeAllLatestForDate(): Flow<List<StockDecisionEntity>>

    @Query("SELECT * FROM stock_decisions WHERE symbol = :symbol ORDER BY decisionDate DESC, generatedEpochMs DESC")
    fun observeBySymbol(symbol: String): Flow<List<StockDecisionEntity>>

    @Query(
        "SELECT * FROM stock_decisions " +
            "WHERE symbol = :symbol AND decisionDate = :decisionDate " +
            "AND promptVersion = :promptVersion AND triggerType = :triggerType " +
            "AND validationStatus = 'VALID' " +
            "ORDER BY generatedEpochMs DESC LIMIT 1"
    )
    suspend fun findFormalDecision(
        symbol: String,
        decisionDate: String,
        promptVersion: String,
        triggerType: String
    ): StockDecisionEntity?

    @Query("UPDATE stock_decisions SET isLatestForDate = 0 WHERE symbol = :symbol AND decisionDate = :decisionDate")
    suspend fun clearLatestFlag(symbol: String, decisionDate: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: StockDecisionEntity)

    @Transaction
    suspend fun insertAsLatestForDate(entity: StockDecisionEntity) {
        clearLatestFlag(entity.symbol, entity.decisionDate)
        upsert(entity.copy(isLatestForDate = true))
    }
}
