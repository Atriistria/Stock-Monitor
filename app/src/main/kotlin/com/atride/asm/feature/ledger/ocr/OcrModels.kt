package com.atride.asm.feature.ledger.ocr

import androidx.compose.runtime.Immutable
import com.atride.asm.core.model.MarketType

enum class OcrRowConfidence {
    HIGH,
    MEDIUM,
    LOW
}

/**
 * 纯 Kotlin 2D 文本识别框（屏蔽 ML Kit Android Rect 依赖，使跨券商解析算法可 100% 在 JVM 单元测试）。
 */
@Immutable
data class OcrTextBox(
    val text: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = (right - left).coerceAtLeast(1f)
    val height: Float get() = (bottom - top).coerceAtLeast(1f)
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
}

@Immutable
data class ParsedHoldingDraftRow(
    val tempId: String,
    val rawName: String,
    val resolvedSymbol: String = "",
    val resolvedSecId: String = "",
    val resolvedName: String = rawName,
    val marketType: MarketType = MarketType.A_SHARE,
    val quantity: Int = 0,
    val availableQuantity: Int = 0,
    val averageCost: Double = 0.0,
    val detectedMarketPrice: Double? = null,
    val liveQuotePrice: Double? = null,
    val livePrevClose: Double? = null,
    val confidence: OcrRowConfidence = OcrRowConfidence.MEDIUM,
    val hint: String = ""
) {
    val isValidForImport: Boolean
        get() = resolvedSymbol.isNotBlank() && quantity > 0 && averageCost.isFinite() && averageCost > 0.0
}

@Immutable
data class ParsedLedgerDraft(
    val detectedCash: Double? = null,
    val rows: List<ParsedHoldingDraftRow> = emptyList(),
    val detectedLayoutHint: String = "",
    val warnings: List<String> = emptyList(),
    val rawTextPreview: String = ""
)
