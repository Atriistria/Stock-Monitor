package com.atride.asm.feature.monitor

import androidx.lifecycle.viewModelScope
import com.atride.asm.core.model.MarketRankType
import com.atride.asm.core.model.MarketType
import com.atride.asm.core.mvi.BaseViewModel
import com.atride.asm.core.network.ApiResult
import com.atride.asm.core.network.SecIdResolver
import com.atride.asm.data.repository.MarketRepository
import com.atride.asm.data.repository.WatchlistRepository
import com.atride.asm.feature.monitor.model.MonitorUiEffect
import com.atride.asm.feature.monitor.model.MonitorUiIntent
import com.atride.asm.feature.monitor.model.MonitorUiState
import com.atride.asm.ui.i18n.trRuntime
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

class MonitorViewModel(
    private val marketRepository: MarketRepository,
    private val watchlistRepository: WatchlistRepository
) : BaseViewModel<MonitorUiState, MonitorUiIntent, MonitorUiEffect>(MonitorUiState()) {

    private var overviewJob: Job? = null
    private var rankingJob: Job? = null
    private var searchJob: Job? = null

    init {
        observeMarketData(currentState.selectedMarket)
        observeEvents()
        observeWatchedSymbols()
        loadRanking(currentState.selectedMarket, currentState.selectedRankType)
    }

    override suspend fun handleIntent(intent: MonitorUiIntent) {
        when (intent) {
            is MonitorUiIntent.SelectMarket -> {
                if (currentState.selectedMarket == intent.marketType) return
                setState { copy(selectedMarket = intent.marketType) }
                observeMarketData(intent.marketType)
                loadRanking(intent.marketType, currentState.selectedRankType)
            }
            is MonitorUiIntent.SelectFeedTab -> {
                setState { copy(activeFeedTab = intent.tab) }
            }
            is MonitorUiIntent.SelectRankType -> {
                if (currentState.selectedRankType == intent.rankType && currentState.rankingStocks.isNotEmpty()) {
                    return
                }
                setState { copy(selectedRankType = intent.rankType) }
                loadRanking(currentState.selectedMarket, intent.rankType)
            }
            is MonitorUiIntent.Refresh -> {
                setState { copy(isLoading = true) }
                marketRepository.refreshMarketOverview(currentState.selectedMarket)
                loadRanking(currentState.selectedMarket, currentState.selectedRankType)
                marketRepository.refreshEvents()
                setState { copy(isLoading = false) }
            }
            is MonitorUiIntent.EventClicked -> {
                val event = currentState.events.find { it.id == intent.eventId }
                if (event != null) {
                    sendEffect(MonitorUiEffect.NavigateToStockDetail(event.stockSymbol))
                }
            }
            is MonitorUiIntent.StockClicked -> {
                SecIdResolver.cache(intent.stock.symbol, intent.stock.secId)
                sendEffect(MonitorUiEffect.NavigateToStockDetail(intent.stock.symbol))
            }
            is MonitorUiIntent.CreateTaskFromEvent -> {
                sendEffect(MonitorUiEffect.NavigateToCreateTask(intent.stockSymbol))
            }
            MonitorUiIntent.OpenSearchDialog -> {
                setState {
                    copy(
                        isSearchDialogVisible = true,
                        searchKeyword = "",
                        searchResults = emptyList(),
                        searchError = null
                    )
                }
            }
            MonitorUiIntent.CloseSearchDialog -> {
                searchJob?.cancel()
                setState {
                    copy(
                        isSearchDialogVisible = false,
                        isSearching = false,
                        searchError = null
                    )
                }
            }
            is MonitorUiIntent.UpdateSearchKeyword -> {
                setState { copy(searchKeyword = intent.keyword, searchError = null) }
                triggerSearch(intent.keyword)
            }
            is MonitorUiIntent.OpenSearchCandidateDetail -> {
                SecIdResolver.cache(intent.candidate.symbol, intent.candidate.secId)
                searchJob?.cancel()
                setState { copy(isSearchDialogVisible = false, isSearching = false) }
                sendEffect(MonitorUiEffect.NavigateToStockDetail(intent.candidate.symbol))
            }
            is MonitorUiIntent.AddSearchCandidate -> {
                when (val res = watchlistRepository.addStockFromCandidate(intent.candidate)) {
                    is ApiResult.Success -> {
                        sendEffect(
                            MonitorUiEffect.ShowToast(
                                trRuntime("已加入自选：${intent.candidate.name}（${intent.candidate.symbol}）", "Added to watchlist: ${intent.candidate.name} (${intent.candidate.symbol})")
                            )
                        )
                    }
                    is ApiResult.Error -> {
                        sendEffect(MonitorUiEffect.ShowToast(trRuntime("添加失败：${res.message}", "Failed to add: ${res.message}")))
                    }
                    ApiResult.Loading -> Unit
                }
            }
        }
    }

    private fun observeMarketData(marketType: MarketType) {
        overviewJob?.cancel()
        overviewJob = marketRepository.getMarketOverview(marketType)
            .onEach { overview ->
                setState { copy(marketOverview = overview) }
            }
            .launchIn(viewModelScope)
    }

    private fun observeEvents() {
        marketRepository.getMarketEvents()
            .onEach { events ->
                setState { copy(events = events) }
            }
            .launchIn(viewModelScope)
    }

    private fun observeWatchedSymbols() {
        watchlistRepository.getWatchlist()
            .onEach { list ->
                setState { copy(watchedSymbols = list.map { it.symbol }.toSet()) }
            }
            .launchIn(viewModelScope)
    }

    private fun loadRanking(marketType: MarketType, rankType: MarketRankType) {
        rankingJob?.cancel()
        rankingJob = viewModelScope.launch {
            setState { copy(isRankingLoading = true, rankingError = null) }
            when (val res = marketRepository.getMarketRanking(marketType, rankType, pageSize = 20)) {
                is ApiResult.Success -> setState {
                    copy(isRankingLoading = false, rankingStocks = res.data, rankingError = null)
                }
                is ApiResult.Error -> setState {
                    copy(isRankingLoading = false, rankingError = res.message)
                }
                ApiResult.Loading -> Unit
            }
        }
    }

    private fun triggerSearch(keyword: String) {
        searchJob?.cancel()
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) {
            setState { copy(isSearching = false, searchResults = emptyList(), searchError = null) }
            return
        }
        searchJob = viewModelScope.launch {
            delay(320)
            setState { copy(isSearching = true, searchError = null) }
            when (val result = watchlistRepository.searchStocks(trimmed)) {
                is ApiResult.Success -> setState {
                    copy(isSearching = false, searchResults = result.data, searchError = null)
                }
                is ApiResult.Error -> setState {
                    copy(isSearching = false, searchResults = emptyList(), searchError = result.message)
                }
                ApiResult.Loading -> Unit
            }
        }
    }
}
