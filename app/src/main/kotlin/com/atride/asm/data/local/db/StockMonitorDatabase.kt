package com.atride.asm.data.local.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        AppMetaEntity::class,
        WatchedStockEntity::class,
        MonitorTaskEntity::class,
        MarketEventEntity::class,
        AnalysisMessageEntity::class,
        StockDecisionEntity::class,
        PersonalAccountEntity::class,
        PersonalPositionEntity::class,
        PersonalTradeEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class StockMonitorDatabase : RoomDatabase() {
    abstract fun appMetaDao(): AppMetaDao
    abstract fun watchlistDao(): WatchlistDao
    abstract fun monitorTaskDao(): MonitorTaskDao
    abstract fun marketEventDao(): MarketEventDao
    abstract fun analysisMessageDao(): AnalysisMessageDao
    abstract fun stockDecisionDao(): StockDecisionDao
    abstract fun personalLedgerDao(): PersonalLedgerDao

    companion object {
        /**
         * v1 -> v2：增量创建 stock_decisions 表及索引，完整保留既有自选股、监控任务、事件与对话数据。
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `stock_decisions` (
                        `id` TEXT NOT NULL,
                        `portfolioId` TEXT,
                        `symbol` TEXT NOT NULL,
                        `stockName` TEXT NOT NULL,
                        `decisionDate` TEXT NOT NULL,
                        `generatedAt` TEXT NOT NULL,
                        `generatedEpochMs` INTEGER NOT NULL,
                        `dataAsOf` TEXT NOT NULL,
                        `action` TEXT NOT NULL,
                        `summary` TEXT NOT NULL,
                        `referencePrice` REAL NOT NULL,
                        `horizonMinDays` INTEGER NOT NULL,
                        `horizonMaxDays` INTEGER NOT NULL,
                        `entryPlanJson` TEXT NOT NULL,
                        `invalidationConditionsJson` TEXT NOT NULL,
                        `riskFactorsJson` TEXT NOT NULL,
                        `suggestedMaxPositionRatio` REAL NOT NULL,
                        `supportingEvidenceJson` TEXT NOT NULL,
                        `contradictingEvidenceJson` TEXT NOT NULL,
                        `dataSufficiency` TEXT NOT NULL,
                        `missingDataJson` TEXT NOT NULL,
                        `limitationsJson` TEXT NOT NULL,
                        `dataStatus` TEXT NOT NULL,
                        `confidenceLabel` TEXT NOT NULL,
                        `confidenceExplanation` TEXT NOT NULL,
                        `modelId` TEXT NOT NULL,
                        `promptVersion` TEXT NOT NULL,
                        `indicatorVersion` TEXT NOT NULL,
                        `tradingRuleVersion` TEXT NOT NULL,
                        `inputSnapshotId` TEXT NOT NULL,
                        `inputSnapshotJson` TEXT NOT NULL,
                        `rawOutputJson` TEXT NOT NULL,
                        `validationStatus` TEXT NOT NULL,
                        `errorMessage` TEXT,
                        `triggerType` TEXT NOT NULL,
                        `isLatestForDate` INTEGER NOT NULL,
                        `rerunReason` TEXT,
                        `enteredSimulationFlow` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_stock_decisions_symbol_decisionDate` " +
                        "ON `stock_decisions` (`symbol`, `decisionDate`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_stock_decisions_symbol_isLatestForDate` " +
                        "ON `stock_decisions` (`symbol`, `isLatestForDate`)"
                )
            }
        }

        /**
         * v2 -> v3：增量创建个人实盘账本 3 张表（personal_accounts / personal_positions / personal_trades），
         * 完整保留既有自选股、监控任务、市场事件、对话与历史决策数据。
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `personal_accounts` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `cashBalance` REAL NOT NULL,
                        `initialCapital` REAL NOT NULL,
                        `commissionRate` REAL NOT NULL,
                        `minCommission` REAL NOT NULL,
                        `stampDutyRate` REAL NOT NULL,
                        `transferFeeRate` REAL NOT NULL,
                        `updatedAtEpochMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `personal_positions` (
                        `accountId` TEXT NOT NULL,
                        `symbol` TEXT NOT NULL,
                        `secId` TEXT NOT NULL,
                        `stockName` TEXT NOT NULL,
                        `marketType` TEXT NOT NULL,
                        `quantity` INTEGER NOT NULL,
                        `availableQuantity` INTEGER NOT NULL,
                        `averageCost` REAL NOT NULL,
                        `lastBuyDate` TEXT NOT NULL,
                        `lastPriceCache` REAL NOT NULL,
                        `prevCloseCache` REAL NOT NULL,
                        `updatedAtEpochMs` INTEGER NOT NULL,
                        PRIMARY KEY(`accountId`, `symbol`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `personal_trades` (
                        `id` TEXT NOT NULL,
                        `accountId` TEXT NOT NULL,
                        `symbol` TEXT NOT NULL,
                        `stockName` TEXT NOT NULL,
                        `side` TEXT NOT NULL,
                        `quantity` INTEGER NOT NULL,
                        `price` REAL NOT NULL,
                        `fee` REAL NOT NULL,
                        `realizedPnl` REAL NOT NULL,
                        `note` TEXT NOT NULL,
                        `tradeDate` TEXT NOT NULL,
                        `createdAtEpochMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_personal_trades_accountId_createdAtEpochMs` " +
                        "ON `personal_trades` (`accountId`, `createdAtEpochMs`)"
                )
            }
        }
    }
}
