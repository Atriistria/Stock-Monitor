package com.atride.asm.feature.ledger.model

import android.net.Uri
import androidx.compose.runtime.Immutable
import com.atride.asm.core.model.LedgerImportMode
import com.atride.asm.core.model.MarketType
import com.atride.asm.core.model.PersonalFeeConfig
import com.atride.asm.core.model.PersonalLedgerSummary
import com.atride.asm.core.model.PersonalPosition
import com.atride.asm.core.model.PersonalTradeRecord
import com.atride.asm.core.model.StockSearchCandidate
import com.atride.asm.core.mvi.UiEffect
import com.atride.asm.core.mvi.UiIntent
import com.atride.asm.core.mvi.UiState
import com.atride.asm.feature.ledger.ocr.ParsedHoldingDraftRow
import com.atride.asm.feature.ledger.ocr.ParsedLedgerDraft

enum class LedgerDetailTab {
    POSITIONS,
    TRADES
}

enum class TradeDialogMode {
    BUY,
    SELL
}

@Immutable
data class PersonalLedgerUiState(
    val summary: PersonalLedgerSummary = PersonalLedgerSummary(),
    val trades: List<PersonalTradeRecord> = emptyList(),
    val isRefreshingQuotes: Boolean = false,
    val lastRefreshNote: String? = null,

    // 记一笔（买 / 卖）弹窗状态
    val isTradeDialogVisible: Boolean = false,
    val tradeDialogMode: TradeDialogMode = TradeDialogMode.BUY,
    val tradePresetPosition: PersonalPosition? = null,

    // 快速校准（现金 / 持仓）弹窗状态
    val isCashCalibrateVisible: Boolean = false,
    val calibratingPosition: PersonalPosition? = null,

    // 费率设置弹窗
    val isFeeConfigVisible: Boolean = false,

    // 截图 OCR / 文本粘贴导入弹窗状态
    val isImportDialogVisible: Boolean = false,
    val isParsingImport: Boolean = false,
    val importError: String? = null,
    val importDraft: ParsedLedgerDraft? = null,
    val importMode: LedgerImportMode = LedgerImportMode.REPLACE_ALL,

    // 通用股票搜索（供记一笔选股 & OCR 核对行补全股票代码复用）
    val searchKeyword: String = "",
    val isSearchingStock: Boolean = false,
    val searchResults: List<StockSearchCandidate> = emptyList(),
    val searchError: String? = null
) : UiState

sealed interface PersonalLedgerUiIntent : UiIntent {
    data object RefreshQuotes : PersonalLedgerUiIntent

    data class OpenTradeDialog(
        val mode: TradeDialogMode = TradeDialogMode.BUY,
        val presetPosition: PersonalPosition? = null
    ) : PersonalLedgerUiIntent
    data object CloseTradeDialog : PersonalLedgerUiIntent
    data class SubmitBuy(
        val symbol: String,
        val secId: String,
        val stockName: String,
        val marketType: MarketType,
        val quantity: Int,
        val price: Double,
        val feeOverride: Double?,
        val syncCash: Boolean,
        val isInitialSnapshot: Boolean,
        val note: String
    ) : PersonalLedgerUiIntent
    data class SubmitSell(
        val symbol: String,
        val quantity: Int,
        val price: Double,
        val feeOverride: Double?,
        val syncCash: Boolean,
        val note: String
    ) : PersonalLedgerUiIntent

    data object OpenCashCalibrate : PersonalLedgerUiIntent
    data object CloseCashCalibrate : PersonalLedgerUiIntent
    data class SubmitCashCalibrate(val cashBalance: Double, val note: String) : PersonalLedgerUiIntent

    data class OpenPositionCalibrate(val position: PersonalPosition) : PersonalLedgerUiIntent
    data object ClosePositionCalibrate : PersonalLedgerUiIntent
    data class SubmitPositionCalibrate(
        val position: PersonalPosition,
        val quantity: Int,
        val availableQuantity: Int,
        val averageCost: Double,
        val note: String
    ) : PersonalLedgerUiIntent

    data object OpenFeeConfig : PersonalLedgerUiIntent
    data object CloseFeeConfig : PersonalLedgerUiIntent
    data class SubmitFeeConfig(val accountName: String, val feeConfig: PersonalFeeConfig) : PersonalLedgerUiIntent

    data object OpenImportDialog : PersonalLedgerUiIntent
    data object CloseImportDialog : PersonalLedgerUiIntent
    data class RunOcrScreenshot(val imageUri: Uri) : PersonalLedgerUiIntent
    data class RunPlainTextParse(val rawText: String) : PersonalLedgerUiIntent
    data class UpdateImportMode(val mode: LedgerImportMode) : PersonalLedgerUiIntent
    data class UpdateDraftCash(val cash: Double?) : PersonalLedgerUiIntent
    data class UpdateDraftRow(val row: ParsedHoldingDraftRow) : PersonalLedgerUiIntent
    data class RemoveDraftRow(val tempId: String) : PersonalLedgerUiIntent
    data object AddEmptyDraftRow : PersonalLedgerUiIntent
    data object ConfirmImportDraft : PersonalLedgerUiIntent
    data object ClearImportDraft : PersonalLedgerUiIntent

    data class SearchStock(val keyword: String) : PersonalLedgerUiIntent
    data object ClearStockSearch : PersonalLedgerUiIntent

    data class DeleteTrade(val tradeId: String) : PersonalLedgerUiIntent
}

sealed interface PersonalLedgerUiEffect : UiEffect {
    data class ShowToast(val message: String) : PersonalLedgerUiEffect
}
