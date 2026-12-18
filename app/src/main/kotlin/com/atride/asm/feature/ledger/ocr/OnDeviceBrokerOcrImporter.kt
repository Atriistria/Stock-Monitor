package com.atride.asm.feature.ledger.ocr

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import com.atride.asm.core.model.StockSearchCandidate
import com.atride.asm.core.network.ApiResult
import com.atride.asm.core.network.SecIdResolver
import com.atride.asm.core.network.StockApiService
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/**
 * 本地离线中文 OCR 截图导入器：
 * 1. 使用内置 ML Kit 中文模型在设备本地提取全部文字与 2D 坐标框（绝不上传图片到云端，无需 GMS）；
 * 2. 对同一水平行内跨列的大间距元素自动切分，避免多列黏连；
 * 3. 调用 [BrokerScreenshotParser] 解析结构后，并发用 [StockApiService] 补全 6 位股票代码并用实时现价反校验成本/现价顺序。
 */
class OnDeviceBrokerOcrImporter(
    private val context: Context,
    private val apiService: StockApiService
) {

    suspend fun importFromScreenshotUri(uri: Uri): Result<ParsedLedgerDraft> = withContext(Dispatchers.IO) {
        runCatching {
            val (imgWidth, imgHeight) = readImageBounds(uri)
            val inputImage = InputImage.fromFilePath(context, uri)
            val recognizer = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
            val visionText = try {
                recognizer.process(inputImage).await()
            } finally {
                runCatching { recognizer.close() }
            }

            val boxes = extractColumnAwareBoxes(visionText)
            val initialDraft = BrokerScreenshotParser.parseBoxes(
                rawBoxes = boxes,
                imageWidth = imgWidth.toFloat(),
                imageHeight = imgHeight.toFloat()
            )
            enrichAndVerifyDraft(initialDraft)
        }
    }

    suspend fun importFromPlainText(rawText: String): ParsedLedgerDraft = withContext(Dispatchers.IO) {
        val initialDraft = BrokerScreenshotParser.parsePlainText(rawText)
        enrichAndVerifyDraft(initialDraft)
    }

    /**
     * 补齐股票代码 / secId，并用实时现价反向校验「成本 vs 现价」列顺序。
     */
    private suspend fun enrichAndVerifyDraft(draft: ParsedLedgerDraft): ParsedLedgerDraft {
        if (draft.rows.isEmpty()) return draft

        val resolvedRows = coroutineScope {
            draft.rows.map { row ->
                async { resolveSymbolIfNeeded(row) }
            }.awaitAll()
        }

        val secIdBySymbol = resolvedRows
            .filter { it.resolvedSymbol.isNotBlank() }
            .associate { row ->
                row.resolvedSymbol.uppercase() to SecIdResolver.resolve(
                    symbol = row.resolvedSymbol,
                    market = row.marketType,
                    secIdHint = row.resolvedSecId
                )
            }

        if (secIdBySymbol.isEmpty()) {
            return draft.copy(rows = resolvedRows)
        }

        val quoteRes = runCatching {
            apiService.getBatchQuotes(secIdBySymbol.values.distinct())
        }.getOrNull()

        val quotesBySymbol = if (quoteRes is ApiResult.Success) {
            quoteRes.data.associateBy { it.symbol.uppercase() }
        } else {
            emptyMap()
        }

        val verifiedRows = resolvedRows.map { row ->
            val quote = quotesBySymbol[row.resolvedSymbol.uppercase()]
            if (quote != null && quote.currentPrice > 0.0) {
                val prevClose = if (quote.preClose.isFinite() && quote.preClose > 0.0) quote.preClose else quote.currentPrice
                BrokerScreenshotParser.verifyRowWithLivePrice(
                    row = row.copy(
                        resolvedName = quote.name.ifBlank { row.resolvedName },
                        resolvedSecId = quote.secId.ifBlank { row.resolvedSecId }
                    ),
                    livePrice = quote.currentPrice,
                    prevClose = prevClose
                )
            } else {
                row
            }
        }

        return draft.copy(rows = verifiedRows)
    }

    private suspend fun resolveSymbolIfNeeded(row: ParsedHoldingDraftRow): ParsedHoldingDraftRow {
        if (row.resolvedSymbol.isNotBlank()) {
            val secId = SecIdResolver.resolve(row.resolvedSymbol, row.marketType, row.resolvedSecId)
            return row.copy(resolvedSecId = secId)
        }
        val query = row.rawName.trim()
        if (query.isBlank()) return row

        val res = runCatching { apiService.searchStocks(query) }.getOrNull()
        val best: StockSearchCandidate? = if (res is ApiResult.Success) {
            res.data.firstOrNull { it.name.equals(query, ignoreCase = true) }
                ?: res.data.firstOrNull { it.name.contains(query, ignoreCase = true) || query.contains(it.name, ignoreCase = true) }
                ?: res.data.firstOrNull()
        } else {
            null
        }

        return if (best != null) {
            row.copy(
                resolvedSymbol = best.symbol,
                resolvedSecId = best.secId,
                resolvedName = best.name.ifBlank { row.rawName },
                marketType = best.market
            )
        } else {
            row.copy(
                confidence = OcrRowConfidence.LOW,
                hint = "未匹配到股票代码，请点击行手动搜索选择"
            )
        }
    }

    /**
     * 按水平元素间距拆分被 ML Kit 合并在同一行的多列文字，保证 4 列持仓表不会横向黏连。
     */
    private fun extractColumnAwareBoxes(visionText: Text): List<OcrTextBox> {
        val boxes = mutableListOf<OcrTextBox>()
        for (block in visionText.textBlocks) {
            for (line in block.lines) {
                val lineRect = line.boundingBox ?: continue
                val lineH = lineRect.height().coerceAtLeast(8).toFloat()
                val elements = line.elements.filter { it.boundingBox != null && it.text.isNotBlank() }
                if (elements.size <= 1) {
                    boxes += OcrTextBox(
                        text = line.text,
                        left = lineRect.left.toFloat(),
                        top = lineRect.top.toFloat(),
                        right = lineRect.right.toFloat(),
                        bottom = lineRect.bottom.toFloat()
                    )
                    continue
                }

                val sorted = elements.sortedBy { it.boundingBox!!.left }
                val gapThreshold = lineH * 1.15f
                var cluster = mutableListOf(sorted.first())

                fun flushCluster() {
                    if (cluster.isEmpty()) return
                    val left = cluster.minOf { it.boundingBox!!.left }.toFloat()
                    val top = cluster.minOf { it.boundingBox!!.top }.toFloat()
                    val right = cluster.maxOf { it.boundingBox!!.right }.toFloat()
                    val bottom = cluster.maxOf { it.boundingBox!!.bottom }.toFloat()
                    val joined = cluster.joinToString("") { it.text }
                    boxes += OcrTextBox(joined, left, top, right, bottom)
                }

                for (i in 1 until sorted.size) {
                    val prevRect = sorted[i - 1].boundingBox!!
                    val curRect = sorted[i].boundingBox!!
                    val gap = (curRect.left - prevRect.right).toFloat()
                    if (gap > gapThreshold) {
                        flushCluster()
                        cluster = mutableListOf(sorted[i])
                    } else {
                        cluster += sorted[i]
                    }
                }
                flushCluster()
            }
        }
        return boxes
    }

    private fun readImageBounds(uri: Uri): Pair<Int, Int> {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, opts)
        }
        return (opts.outWidth.coerceAtLeast(0)) to (opts.outHeight.coerceAtLeast(0))
    }
}
