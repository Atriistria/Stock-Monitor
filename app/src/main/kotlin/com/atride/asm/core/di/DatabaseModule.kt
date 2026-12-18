package com.atride.asm.core.di

import androidx.room.Room
import com.atride.asm.data.local.db.StockMonitorDatabase
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

val databaseModule = module {
    single {
        Room.databaseBuilder(
            androidContext(),
            StockMonitorDatabase::class.java,
            "stock_monitor.db"
        )
            .addMigrations(
                StockMonitorDatabase.MIGRATION_1_2,
                StockMonitorDatabase.MIGRATION_2_3
            )
            .fallbackToDestructiveMigration(true)
            .build()
    }
    single { get<StockMonitorDatabase>().appMetaDao() }
    single { get<StockMonitorDatabase>().watchlistDao() }
    single { get<StockMonitorDatabase>().monitorTaskDao() }
    single { get<StockMonitorDatabase>().marketEventDao() }
    single { get<StockMonitorDatabase>().analysisMessageDao() }
    single { get<StockMonitorDatabase>().stockDecisionDao() }
    single { get<StockMonitorDatabase>().personalLedgerDao() }
}
