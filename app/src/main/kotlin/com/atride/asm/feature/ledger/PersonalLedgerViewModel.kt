package com.atride.asm.feature.ledger

import android.net.Uri
import androidx.lifecycle.viewModelScope
import com.atride.asm.core.model.DEFAULT_PERSONAL_ACCOUNT_ID
import com.atride.asm.core.model.LedgerImportMode
import com.atride.asm.core.mvi.BaseViewModel
import com.atride.asm.core.network.ApiResult
import com.atride.asm.data.repository.LedgerImportPositionInput
import com.atride.asm.data.repository.PersonalLedgerRepository
import com.atride.asm.feature.ledger.model.PersonalLedgerUiEffect
import com.atride.asm.feature.ledger.model.PersonalLedgerUiIntent
import com.atride.asm.feature.ledger.model.PersonalLedgerUiState
import com.atride.asm.feature.ledger.ocr.OcrRowConfidence
import com.atride.asm.feature.ledger.ocr.OnDeviceBrokerOcrImporter
import com.atride.asm.feature.ledger.ocr.ParsedHoldingDraftRow
import com.atride.asm.feature.ledger.ocr.ParsedLedgerDraft
import com.atride.asm.ui.i18n.trRuntime
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID

class PersonalLedgerViewModel(
    private val repository: PersonalLedgerRepository,
    private val ocrImporter: OnDeviceBrokerOcrImporter
) : BaseViewModel<PersonalLedgerUiState, PersonalLedgerUiIntent, PersonalLedgerUiEffect>(PersonalLedgerUiState()) {

    private var searchJob: Job? = null
    private var importJob: Job? = null

    init {
        viewModelScope.launch {
            repository.ensureDefaultAccount()
        }
        viewModelScope.launch {
            repository.observeLedgerSummary(DEFAULT_PERSONAL_ACCOUNT_ID).collect { summary ->
                setState { copy(summary = summary) }
            }
        }
        viewModelScope.launch {
            repository.observeRecentTrades(DEFAULT_PERSONAL_ACCOUNT_ID, limit = 100).collect { trades ->
                setState { copy(trades = trades) }
            }
        }
        refreshQuotes(silent = true)
    }

    override suspend fun handleIntent(intent: PersonalLedgerUiIntent) {
        when (intent) {
            PersonalLedgerUiIntent.RefreshQuotes -> refreshQuotes(silent = false)

            is PersonalLedgerUiIntent.OpenTradeDialog -> setState {
                copy(
                    isTradeDialogVisible = true,
                    tradeDialogMode = intent.mode,
                    tradePresetPosition = intent.presetPosition,
                    searchKeyword = "",
                    searchResults = emptyList(),
                    searchError = null
                )
            }
            PersonalLedgerUiIntent.CloseTradeDialog -> setState {
                copy(
                    isTradeDialogVisible = false,
                    tradePresetPosition = null,
                    searchKeyword = "",
                    searchResults = emptyList()
                )
            }
            is PersonalLedgerUiIntent.SubmitBuy -> submitBuy(intent)
            is PersonalLedgerUiIntent.SubmitSell -> submitSell(intent)

            PersonalLedgerUiIntent.OpenCashCalibrate -> setState { copy(isCashCalibrateVisible = true) }
            PersonalLedgerUiIntent.CloseCashCalibrate -> setState { copy(isCashCalibrateVisible = false) }
            is PersonalLedgerUiIntent.SubmitCashCalibrate -> {
                repository.calibrateCash(intent.cashBalance, intent.note)
                    .onSuccess {
                        setState { copy(isCashCalibrateVisible = false) }
                        sendEffect(PersonalLedgerUiEffect.ShowToast(trRuntime("可用现金已校准", "Available cash updated")))
                    }
                    .onFailure {
                        sendEffect(PersonalLedgerUiEffect.ShowToast(it.message ?: trRuntime("校准失败", "Update failed")))
                    }
            }

            is PersonalLedgerUiIntent.OpenPositionCalibrate -> setState {
                copy(calibratingPosition = intent.position)
            }
            PersonalLedgerUiIntent.ClosePositionCalibrate -> setState {
                copy(calibratingPosition = null)
            }
            is PersonalLedgerUiIntent.SubmitPositionCalibrate -> {
                repository.calibratePosition(
                    symbol = intent.position.symbol,
                    secId = intent.position.secId,
                    stockName = intent.position.stockName,
                    marketType = intent.position.marketType,
                    quantity = intent.quantity,
                    availableQuantity = intent.availableQuantity,
                    averageCost = intent.averageCost,
                    note = intent.note
                ).onSuccess {
                    setState { copy(calibratingPosition = null) }
                    sendEffect(
                        PersonalLedgerUiEffect.ShowToast(
                            if (intent.quantity == 0) {
                                trRuntime("已清空 ${intent.position.stockName} 持仓", "Cleared ${intent.position.stockName}")
                            } else {
                                trRuntime("${intent.position.stockName} 持仓已校准", "Position calibrated")
                            }
                        )
                    )
                }.onFailure {
                    sendEffect(PersonalLedgerUiEffect.ShowToast(it.message ?: trRuntime("校准失败", "Calibration failed")))
                }
            }

            PersonalLedgerUiIntent.OpenFeeConfig -> setState { copy(isFeeConfigVisible = true) }
            PersonalLedgerUiIntent.CloseFeeConfig -> setState { copy(isFeeConfigVisible = false) }
            is PersonalLedgerUiIntent.SubmitFeeConfig -> {
                repository.updateFeeConfig(intent.feeConfig, intent.accountName)
                    .onSuccess {
                        setState { copy(isFeeConfigVisible = false) }
                        sendEffect(PersonalLedgerUiEffect.ShowToast(trRuntime("账本费率设置已保存", "Fee config saved")))
                    }
                    .onFailure {
                        sendEffect(PersonalLedgerUiEffect.ShowToast(it.message ?: trRuntime("保存失败", "Save failed")))
                    }
            }

            PersonalLedgerUiIntent.OpenImportDialog -> setState {
                copy(
                    isImportDialogVisible = true,
                    importError = null,
                    searchKeyword = "",
                    searchResults = emptyList()
                )
            }
            PersonalLedgerUiIntent.CloseImportDialog -> {
                importJob?.cancel()
                setState {
                    copy(
                        isImportDialogVisible = false,
                        isParsingImport = false,
                        importError = null
                    )
                }
            }
            is PersonalLedgerUiIntent.RunOcrScreenshot -> runOcrScreenshot(intent.imageUri)
            is PersonalLedgerUiIntent.RunPlainTextParse -> runPlainTextParse(intent.rawText)
            is PersonalLedgerUiIntent.UpdateImportMode -> setState { copy(importMode = intent.mode) }
            is PersonalLedgerUiIntent.UpdateDraftCash -> setState {
                val draft = importDraft ?: ParsedLedgerDraft()
                copy(importDraft = draft.copy(detectedCash = intent.cash))
            }
            is PersonalLedgerUiIntent.UpdateDraftRow -> setState {
                val draft = importDraft ?: return@setState this
                copy(
                    importDraft = draft.copy(
                        rows = draft.rows.map { if (it.tempId == intent.row.tempId) intent.row else it }
                    )
                )
            }
            is PersonalLedgerUiIntent.RemoveDraftRow -> setState {
                val draft = importDraft ?: return@setState this
                copy(
                    importDraft = draft.copy(rows = draft.rows.filterNot { it.tempId == intent.tempId })
                )
            }
            PersonalLedgerUiIntent.AddEmptyDraftRow -> setState {
                val draft = importDraft ?: ParsedLedgerDraft()
                val newRow = ParsedHoldingDraftRow(
                    tempId = "manual_${UUID.randomUUID().toString().take(8)}",
                    rawName = "",
                    resolvedName = "",
                    quantity = 100,
                    availableQuantity = 100,
                    averageCost = 0.0,
                    confidence = OcrRowConfidence.LOW,
                    hint = trRuntime("手动补充行", "Manual row")
                )
                copy(importDraft = draft.copy(rows = draft.rows + newRow))
            }
            PersonalLedgerUiIntent.ClearImportDraft -> setState {
                copy(importDraft = null, importError = null)
            }
            PersonalLedgerUiIntent.ConfirmImportDraft -> confirmImportDraft()

            is PersonalLedgerUiIntent.SearchStock -> searchStockDebounced(intent.keyword)
            PersonalLedgerUiIntent.ClearStockSearch -> {
                searchJob?.cancel()
                setState { copy(searchKeyword = "", isSearchingStock = false, searchResults = emptyList(), searchError = null) }
            }

            is PersonalLedgerUiIntent.DeleteTrade -> {
                repository.deleteTradeRecord(intent.tradeId)
                sendEffect(PersonalLedgerUiEffect.ShowToast(trRuntime("已删除该条流水记录", "Trade record deleted")))
            }
        }
    }

    private fun refreshQuotes(silent: Boolean) {
        viewModelScope.launch {
            setState { copy(isRefreshingQuotes = true) }
            when (val res = repository.refreshLiveQuotes(DEFAULT_PERSONAL_ACCOUNT_ID)) {
                is ApiResult.Success -> {
                    setState {
                        copy(
                            isRefreshingQuotes = false,
                            lastRefreshNote = if (res.data > 0) {
                                trRuntime("已更新 ${res.data} 只持仓实时行情", "Updated ${res.data} live quotes")
                            } else {
                                null
                            }
                        )
                    }
                    if (!silent && res.data > 0) {
                        sendEffect(PersonalLedgerUiEffect.ShowToast(trRuntime("实盘持仓行情已刷新", "Live quotes refreshed")))
                    }
                }
                is ApiResult.Error -> {
                    setState { copy(isRefreshingQuotes = false) }
                    if (!silent) {
                        sendEffect(PersonalLedgerUiEffect.ShowToast(res.message))
                    }
                }
                ApiResult.Loading -> Unit
            }
        }
    }

    private suspend fun submitBuy(intent: PersonalLedgerUiIntent.SubmitBuy) {
        val result = repository.recordBuy(
            symbol = intent.symbol,
            secId = intent.secId,
            stockName = intent.stockName,
            marketType = intent.marketType,
            quantity = intent.quantity,
            price = intent.price,
            feeOverride = intent.feeOverride,
            syncCash = intent.syncCash,
            isInitialSnapshot = intent.isInitialSnapshot,
            note = intent.note
        )
        result.onSuccess {
            setState { copy(isTradeDialogVisible = false, tradePresetPosition = null) }
            sendEffect(
                PersonalLedgerUiEffect.ShowToast(
                    if (intent.isInitialSnapshot) {
                        trRuntime("已录入 ${intent.stockName} 初始持仓", "Recorded ${intent.stockName} position")
                    } else {
                        trRuntime("已记录买入 ${intent.stockName} ${intent.quantity}股", "Recorded BUY ${intent.stockName}")
                    }
                )
            )
            refreshQuotes(silent = true)
        }.onFailure {
            sendEffect(PersonalLedgerUiEffect.ShowToast(it.message ?: trRuntime("记录买入失败", "Failed to record buy")))
        }
    }

    private suspend fun submitSell(intent: PersonalLedgerUiIntent.SubmitSell) {
        val result = repository.recordSell(
            symbol = intent.symbol,
            quantity = intent.quantity,
            price = intent.price,
            feeOverride = intent.feeOverride,
            syncCash = intent.syncCash,
            note = intent.note
        )
        result.onSuccess { rec ->
            setState { copy(isTradeDialogVisible = false, tradePresetPosition = null) }
            val pnlStr = String.format(java.util.Locale.US, "%+.2f", rec.realizedPnl)
            sendEffect(
                PersonalLedgerUiEffect.ShowToast(
                    trRuntime("已记录卖出 ${rec.stockName} · 盈亏 $pnlStr", "Recorded SELL ${rec.stockName} · P&L $pnlStr")
                )
            )
        }.onFailure {
            sendEffect(PersonalLedgerUiEffect.ShowToast(it.message ?: trRuntime("记录卖出失败", "Failed to record sell")))
        }
    }

    private fun runOcrScreenshot(uri: Uri) {
        importJob?.cancel()
        importJob = viewModelScope.launch {
            setState { copy(isParsingImport = true, importError = null) }
            ocrImporter.importFromScreenshotUri(uri)
                .onSuccess { draft ->
                    setState {
                        copy(
                            isParsingImport = false,
                            importDraft = draft,
                            importMode = if (summary.positions.isEmpty()) {
                                LedgerImportMode.REPLACE_ALL
                            } else {
                                importMode
                            },
                            importError = if (draft.rows.isEmpty() && draft.detectedCash == null) {
                                draft.warnings.firstOrNull()
                            } else {
                                null
                            }
                        )
                    }
                }
                .onFailure { err ->
                    setState {
                        copy(
                            isParsingImport = false,
                            importError = err.message ?: trRuntime("本地 OCR 识别失败，请换一张更清晰的持仓截图", "Local OCR failed")
                        )
                    }
                }
        }
    }

    private fun runPlainTextParse(rawText: String) {
        importJob?.cancel()
        importJob = viewModelScope.launch {
            setState { copy(isParsingImport = true, importError = null) }
            val draft = ocrImporter.importFromPlainText(rawText)
            setState {
                copy(
                    isParsingImport = false,
                    importDraft = draft,
                    importError = if (draft.rows.isEmpty() && draft.detectedCash == null) {
                        draft.warnings.firstOrNull()
                    } else {
                        null
                    }
                )
            }
        }
    }

    private suspend fun confirmImportDraft() {
        val draft = currentState.importDraft ?: return
        val validRows = draft.rows.filter { it.isValidForImport }
        if (validRows.isEmpty() && draft.detectedCash == null) {
            sendEffect(
                PersonalLedgerUiEffect.ShowToast(
                    trRuntime("请至少核对出 1 条含代码、股数和成本价的有效持仓，或填写可用现金", "Need at least 1 valid holding or cash")
                )
            )
            return
        }

        val inputs = validRows.map { row ->
            LedgerImportPositionInput(
                symbol = row.resolvedSymbol,
                secId = row.resolvedSecId,
                stockName = row.resolvedName.ifBlank { row.rawName },
                marketType = row.marketType,
                quantity = row.quantity,
                availableQuantity = row.availableQuantity.coerceIn(0, row.quantity),
                averageCost = row.averageCost,
                livePrice = row.liveQuotePrice ?: row.detectedMarketPrice ?: row.averageCost,
                prevClose = row.livePrevClose ?: row.liveQuotePrice ?: row.averageCost
            )
        }

        val note = draft.detectedLayoutHint.ifBlank { "OCR 截图同步" }
        repository.applyBatchImport(
            mode = currentState.importMode,
            detectedCash = draft.detectedCash,
            positions = inputs,
            note = note
        ).onSuccess { count ->
            setState {
                copy(
                    isImportDialogVisible = false,
                    importDraft = null,
                    importError = null
                )
            }
            sendEffect(
                PersonalLedgerUiEffect.ShowToast(
                    trRuntime("实盘账本已同步（$count 只持仓）", "Synced $count holdings to live ledger")
                )
            )
            refreshQuotes(silent = true)
        }.onFailure { err ->
            sendEffect(PersonalLedgerUiEffect.ShowToast(err.message ?: trRuntime("同步失败", "Import failed")))
        }
    }

    private fun searchStockDebounced(keyword: String) {
        setState { copy(searchKeyword = keyword, searchError = null) }
        searchJob?.cancel()
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) {
            setState { copy(isSearchingStock = false, searchResults = emptyList(), searchError = null) }
            return
        }
        searchJob = viewModelScope.launch {
            setState { copy(isSearchingStock = true) }
            delay(220L)
            when (val res = repository.searchStocks(trimmed)) {
                is ApiResult.Success -> setState {
                    copy(isSearchingStock = false, searchResults = res.data, searchError = null)
                }
                is ApiResult.Error -> setState {
                    copy(isSearchingStock = false, searchError = res.message)
                }
                ApiResult.Loading -> Unit
            }
        }
    }
}
