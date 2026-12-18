package com.atride.asm.core.di

import com.atride.asm.data.repository.AnalysisRepository
import com.atride.asm.data.repository.AnalysisRepositoryImpl
import com.atride.asm.data.repository.DecisionRepository
import com.atride.asm.data.repository.DecisionRepositoryImpl
import com.atride.asm.data.repository.MarketRepository
import com.atride.asm.data.repository.MarketRepositoryImpl
import com.atride.asm.data.repository.MonitorTaskRepository
import com.atride.asm.data.repository.MonitorTaskRepositoryImpl
import com.atride.asm.data.repository.PaperTradingRepository
import com.atride.asm.data.repository.PaperTradingRepositoryImpl
import com.atride.asm.data.repository.PersonalLedgerRepository
import com.atride.asm.data.repository.PersonalLedgerRepositoryImpl
import com.atride.asm.data.repository.PersonalPositionProvider
import com.atride.asm.data.repository.RoomPersonalPositionProvider
import com.atride.asm.data.repository.WatchlistRepository
import com.atride.asm.data.repository.WatchlistRepositoryImpl
import org.koin.dsl.module

val repositoryModule = module {
    single<WatchlistRepository> { WatchlistRepositoryImpl(get(), get(), get()) }
    single<MonitorTaskRepository> { MonitorTaskRepositoryImpl(get(), get()) }
    single<MarketRepository> { MarketRepositoryImpl(get(), get(), get(), get()) }
    single<AnalysisRepository> { AnalysisRepositoryImpl(get(), get(), get()) }
    single<DecisionRepository> { DecisionRepositoryImpl(get(), get()) }
    single<PaperTradingRepository> { PaperTradingRepositoryImpl(get()) }
    single<PersonalLedgerRepository> { PersonalLedgerRepositoryImpl(get(), get()) }
    single<PersonalPositionProvider> { RoomPersonalPositionProvider(get()) }
}
