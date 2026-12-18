package com.atride.asm.core.di

import com.atride.asm.feature.analysis.AnalysisViewModel
import com.atride.asm.feature.detail.StockDetailViewModel
import com.atride.asm.feature.ledger.PersonalLedgerViewModel
import com.atride.asm.feature.monitor.MonitorViewModel
import com.atride.asm.feature.profile.ProfileViewModel
import com.atride.asm.feature.simulation.SimulationViewModel
import com.atride.asm.feature.tasks.TasksViewModel
import com.atride.asm.feature.watchlist.WatchlistViewModel
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val viewModelModule = module {
    viewModel { MonitorViewModel(get(), get()) }
    viewModel { WatchlistViewModel(get(), get(), get()) }
    viewModel { SimulationViewModel(get(), get(), get(), get(), get()) }
    viewModel { TasksViewModel(get(), get(), get()) }
    viewModel { AnalysisViewModel(get(), get(), get(), get(), get()) }
    viewModel { StockDetailViewModel(get(), get(), get(), get(), get()) }
    viewModel { ProfileViewModel(get(), get(), get(), get(), get(), get(), get()) }
    viewModel { PersonalLedgerViewModel(get(), get()) }
}
