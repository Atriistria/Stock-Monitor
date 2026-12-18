package com.atride.asm.feature.ledger.ocr

import com.atride.asm.core.model.MarketType
import kotlin.math.abs

/**
 * 跨券商 App 持仓截图 2D 空间解析引擎 + 文本粘贴解析器（纯 Kotlin，零 Android/网络依赖）：
 *
 * 核心设计（抹平同花顺 / 东方财富 / 华泰涨乐 / 招商 / 中信 / 国泰君安 / 通达信等排版差异）：
 * 1. 资金栏识别：按 2D 相对位置（标签下方或右侧）提取「可用资金 / 现金」；
 * 2. 表头列标定：自动识别 4 列（名称市值 / 盈亏 / 持仓可用 / 成本现价）的 X 轴区间与「成本 vs 现价」上下顺序；
 * 3. 行聚类与过滤：以左列股票名称/代码框为锚点切分逻辑持仓行，过滤「沪A/深A/融/买入/卖出」等 UI 干扰词；
 * 4. 金融恒等式验算：即使无表头或列序颠倒，仍用 `市值 ≈ 股数 × 现价` 与 `浮盈 ≈ (现价 - 成本) × 股数` 自动校正并评定置信度。
 */
object BrokerScreenshotParser {

    private enum class TableColumn {
        NAME_MV,
        PNL,
        QTY,
        COST_PRICE
    }

    private data class ColumnSpec(
        val column: TableColumn,
        val centerX: Float
    )

    private data class HeaderCalibration(
        val headerBottomY: Float,
        val columns: List<ColumnSpec>,
        val costFirstInPriceCol: Boolean,
        val layoutDescription: String
    )

    private data class RowAnchor(
        val name: String,
        val ticker: String,
        val top: Float,
        val bottom: Float,
        val centerY: Float,
        val boxes: List<OcrTextBox>
    )

    private val TICKER_6_REGEX = Regex("\\b([035689]\\d{5})\\b")
    private val TICKER_5_HK_REGEX = Regex("\\b(0\\d{4})\\b")
    private val PURE_NUMBER_REGEX = Regex("^[+-]?\\d{1,3}(?:,\\d{3})*(?:\\.\\d+)?[万亿%]?$")
    private val SIMPLE_NUMBER_REGEX = Regex("^[+-]?\\d+(?:\\.\\d+)?[万亿%]?$")
    private val CJK_REGEX = Regex("[\\u4E00-\\u9FA5]")

    private val NOISE_EXACT_WORDS = setOf(
        "沪", "深", "创", "科", "北", "港", "美", "融", "通", "新", "持仓", "可用", "可卖",
        "沪A", "深A", "沪a", "深a", "深B", "沪B", "A股", "港股", "美股", "场内", "ETF",
        "买入", "卖出", "撤单", "查询", "委托", "成交", "资金", "转账", "银证", "新股", "打新",
        "清仓", "市价", "限价", "行情", "分时", "日K", "更多", "详情", "分析", "自选", "首页",
        "交易", "理财", "我的", "消息", "全部", "汇总", "合计", "总计", "明细", "历史", "当日",
        "国债", "逆回购", "一键", "打新", "融资", "融券", "担保", "资产", "参考", "市值", "盈亏",
        "成本", "现价", "市价", "均价", "数量", "股数", "比例", "仓位", "股票", "证券", "名称",
        "总资产", "总市值", "总盈亏", "当日盈亏", "今日盈亏", "持仓盈亏", "参考盈亏", "浮动盈亏",
        "可用资金", "可取资金", "可用金额", "可买金额", "参考市值", "证券市值", "持仓市值",
        "隐藏", "显示", "排序", "筛选", "刷新", "编辑", "导出", "普通账户", "信用账户", "股票持仓"
    )

    private val NOISE_CONTAINS = listOf(
        "总资产", "总市值", "可用资金", "可取资金", "可用金额", "持仓市值", "证券市值", "参考市值",
        "当日盈亏", "今日盈亏", "持仓盈亏", "参考盈亏", "浮动盈亏", "累计盈亏", "银证转账",
        "国债逆回购", "一键打新", "当日成交", "当日委托", "历史成交", "清仓股", "账户分析",
        "持仓/可用", "成本/现价", "现价/成本", "市值/名称", "名称/市值", "盈亏/比例", "股票/市值"
    )

    fun parseBoxes(
        rawBoxes: List<OcrTextBox>,
        imageWidth: Float = 0f,
        imageHeight: Float = 0f
    ): ParsedLedgerDraft {
        val boxes = rawBoxes
            .map { it.copy(text = normalizeToken(it.text)) }
            .filter { it.text.isNotBlank() }
        if (boxes.isEmpty()) {
            return ParsedLedgerDraft(
                warnings = listOf("未识别到文字，请确认截图清晰且包含持仓列表")
            )
        }

        val maxW = if (imageWidth > 1f) imageWidth else boxes.maxOf { it.right }.coerceAtLeast(100f)
        val maxH = if (imageHeight > 1f) imageHeight else boxes.maxOf { it.bottom }.coerceAtLeast(100f)
        val medianH = boxes.map { it.height }.sorted().let { it[it.size / 2] }.coerceIn(12f, 90f)

        val detectedCash = extractAvailableCash(boxes, medianH)
        val header = detectHeaderLayout(boxes, maxW, maxH, medianH)

        val warnings = mutableListOf<String>()
        if (header == null) {
            warnings += "未检测到完整表头，已启用金融公式自动推算列位，请核对股数与成本价"
        }

        val rows = extractHoldingRows(
            boxes = boxes,
            header = header,
            imageWidth = maxW,
            imageHeight = maxH,
            medianH = medianH
        )

        if (rows.isEmpty()) {
            warnings += "未能自动拆出持仓行，建议裁剪保留「表头 + 持仓列表」重试或改用文本粘贴"
        }

        val rawPreview = boxes
            .sortedWith(compareBy<OcrTextBox>({ (it.centerY / (medianH * 0.9f)).toInt() }, { it.left }))
            .joinToString(" ") { it.text }
            .take(500)

        return ParsedLedgerDraft(
            detectedCash = detectedCash,
            rows = rows,
            detectedLayoutHint = header?.layoutDescription ?: "无表头自适应推算",
            warnings = warnings,
            rawTextPreview = rawPreview
        )
    }

    /**
     * 文本 / CSV 粘贴导入解析：
     * 支持如下格式（空格、逗号、Tab、竖线均可）：
     * - `可用现金 25000`
     * - `002594 500 73.50`
     * - `比亚迪 500 73.50`
     * - `比亚迪,002594,500,500,73.50`
     */
    fun parsePlainText(rawText: String): ParsedLedgerDraft {
        val lines = rawText.lines().map { it.trim() }.filter { it.isNotBlank() }
        if (lines.isEmpty()) {
            return ParsedLedgerDraft(warnings = listOf("粘贴内容为空"))
        }

        var detectedCash: Double? = null
        val rows = mutableListOf<ParsedHoldingDraftRow>()
        val warnings = mutableListOf<String>()

        lines.forEachIndexed { idx, line ->
            val cleanLine = line
                .replace('，', ',')
                .replace('：', ' ')
                .replace(':', ' ')
                .replace('\t', ' ')
                .replace('|', ' ')
                .trim()

            // 识别现金行：如 "可用现金 25000" 或 "现金 12000.5"
            if ((cleanLine.contains("可用") || cleanLine.contains("现金") || cleanLine.contains("cash", ignoreCase = true)) &&
                !cleanLine.contains("股") && !TICKER_6_REGEX.containsMatchIn(cleanLine)
            ) {
                val tokens = cleanLine.split(Regex("[\\s,]+")).filter { it.isNotBlank() }
                val cashNum = tokens.mapNotNull { parseNumericValue(it, allowPercent = false) }.lastOrNull()
                if (cashNum != null && cashNum >= 0.0) {
                    detectedCash = cashNum
                    return@forEachIndexed
                }
            }

            // 跳过明显的表头行
            if (isHeaderLineText(cleanLine)) return@forEachIndexed

            val tokens = cleanLine.split(Regex("[\\s,]+")).filter { it.isNotBlank() }
            if (tokens.size < 3) return@forEachIndexed

            var symbol = ""
            var name = ""
            val numbers = mutableListOf<Double>()

            for (tok in tokens) {
                val t6 = TICKER_6_REGEX.find(tok)?.groupValues?.get(1)
                val t5 = if (t6 == null && tok.length == 5) TICKER_5_HK_REGEX.find(tok)?.groupValues?.get(1) else null
                when {
                    t6 != null && symbol.isEmpty() -> symbol = t6
                    t5 != null && symbol.isEmpty() -> symbol = t5
                    tok.matches(Regex("^[A-Za-z]{1,5}$")) && symbol.isEmpty() && name.isEmpty() -> {
                        symbol = tok.uppercase()
                    }
                    parseNumericValue(tok, allowPercent = false) != null -> {
                        parseNumericValue(tok, allowPercent = false)?.let { numbers += it }
                    }
                    CJK_REGEX.containsMatchIn(tok) && name.isEmpty() -> {
                        name = tok
                    }
                }
            }

            if ((symbol.isNotEmpty() || name.isNotEmpty()) && numbers.size >= 2) {
                val (qty, avail, cost) = interpretPlainNumbers(numbers)
                if (qty > 0 && cost > 0.0) {
                    val market = inferMarketType(symbol)
                    rows += ParsedHoldingDraftRow(
                        tempId = "txt_${idx}_${symbol.ifBlank { name }}",
                        rawName = name.ifBlank { symbol },
                        resolvedSymbol = symbol,
                        resolvedName = name.ifBlank { symbol },
                        marketType = market,
                        quantity = qty,
                        availableQuantity = avail,
                        averageCost = cost,
                        confidence = if (symbol.isNotBlank()) OcrRowConfidence.HIGH else OcrRowConfidence.MEDIUM,
                        hint = if (symbol.isBlank()) "待补全代码" else "文本解析"
                    )
                }
            }
        }

        if (rows.isEmpty() && detectedCash == null) {
            warnings += "未解析出有效持仓，请按「代码/名称 股数 成本价」每行一条粘贴"
        }

        return ParsedLedgerDraft(
            detectedCash = detectedCash,
            rows = rows,
            detectedLayoutHint = "文本批量导入",
            warnings = warnings,
            rawTextPreview = rawText.take(300)
        )
    }

    /**
     * 结合实时行情价对 OCR 识别结果进行二次反校验：
     * 若某行同时识别出了两个价格（成本/现价），用真实行情现价自动确认谁是现价、谁是成本价。
     */
    fun verifyRowWithLivePrice(
        row: ParsedHoldingDraftRow,
        livePrice: Double,
        prevClose: Double
    ): ParsedHoldingDraftRow {
        if (!livePrice.isFinite() || livePrice <= 0.0) return row
        val detMkt = row.detectedMarketPrice
        if (detMkt == null || !detMkt.isFinite() || detMkt <= 0.0 || row.averageCost <= 0.0) {
            return row.copy(liveQuotePrice = livePrice, livePrevClose = prevClose)
        }

        val errDirect = abs(detMkt - livePrice) / livePrice
        val errSwapped = abs(row.averageCost - livePrice) / livePrice

        // 若原本误判的 averageCost 几乎等于实时现价（误差<2.5%），而 detectedMarketPrice 明显偏离现价，自动纠正交换！
        return if (errSwapped < 0.025 && errDirect > 0.04) {
            row.copy(
                averageCost = detMkt,
                detectedMarketPrice = row.averageCost,
                liveQuotePrice = livePrice,
                livePrevClose = prevClose,
                confidence = OcrRowConfidence.HIGH,
                hint = "已按实时现价自动校正成本/现价"
            )
        } else if (errDirect < 0.04) {
            row.copy(
                liveQuotePrice = livePrice,
                livePrevClose = prevClose,
                confidence = OcrRowConfidence.HIGH,
                hint = row.hint.ifBlank { "现价与行情一致" }
            )
        } else {
            row.copy(
                liveQuotePrice = livePrice,
                livePrevClose = prevClose
            )
        }
    }

    private fun extractAvailableCash(boxes: List<OcrTextBox>, medianH: Float): Double? {
        val labelBoxes = boxes.filter { b ->
            val t = b.text
            (t.contains("可用资金") || t.contains("可用金额") || t.contains("可买金额") ||
                t == "可用" || t == "现金" || t.contains("现金余额")) &&
                !t.contains("持仓") && !t.contains("可卖") && !t.contains("股份")
        }.sortedBy { it.top }

        for (label in labelBoxes) {
            // 1. 优先找标签正下方数值框（东财 / 华泰 / 招商常见）
            val below = boxes
                .filter { b ->
                    b !== label &&
                        b.centerY > label.centerY + label.height * 0.2f &&
                        b.centerY - label.bottom <= medianH * 3.2f &&
                        abs(b.centerX - label.centerX) <= maxOf(label.width * 1.5f, medianH * 4.5f)
                }
                .mapNotNull { b -> parseNumericValue(b.text, allowPercent = false)?.let { b to it } }
                .filter { (_, v) -> v >= 0.0 }
                .minByOrNull { (b, _) -> abs(b.centerX - label.centerX) + (b.top - label.bottom).coerceAtLeast(0f) }

            if (below != null) return below.second

            // 2. 找标签右侧同行数值框（同花顺 / 通达信常见）
            val right = boxes
                .filter { b ->
                    b !== label &&
                        abs(b.centerY - label.centerY) <= medianH * 1.2f &&
                        b.left >= label.right - medianH * 0.3f &&
                        b.left - label.right <= medianH * 10f
                }
                .mapNotNull { b -> parseNumericValue(b.text, allowPercent = false)?.let { b to it } }
                .filter { (_, v) -> v >= 0.0 }
                .minByOrNull { (b, _) -> b.left - label.right }

            if (right != null) return right.second

            // 3. 同一框内紧跟数字（如 "可用资金 25,300.50"）
            val inlineNum = Regex("([\\d,]+(?:\\.\\d+)?[万亿]?)").find(label.text)?.groupValues?.get(1)
                ?.let { parseNumericValue(it, allowPercent = false) }
            if (inlineNum != null && inlineNum >= 0.0) return inlineNum
        }
        return null
    }

    private fun detectHeaderLayout(
        boxes: List<OcrTextBox>,
        imageWidth: Float,
        imageHeight: Float,
        medianH: Float
    ): HeaderCalibration? {
        val candidateBoxes = boxes.filter { it.top <= imageHeight * 0.78f }

        // 按 Y 轴聚成水平条带（允许表头跨相邻 2 行，如 "持仓" 上 "可用" 下）
        val bands = mutableListOf<MutableList<OcrTextBox>>()
        candidateBoxes.sortedBy { it.centerY }.forEach { box ->
            val target = bands.firstOrNull { band ->
                val avgY = band.map { it.centerY }.average().toFloat()
                abs(box.centerY - avgY) <= medianH * 1.35f
            }
            if (target != null) target += box else bands += mutableListOf(box)
        }

        // 检查单个条带或相邻两个条带是否构成持仓表头
        for (i in bands.indices) {
            val combined = mutableListOf<OcrTextBox>()
            combined += bands[i]
            if (i + 1 < bands.size) {
                val y1 = bands[i].maxOf { it.bottom }
                val y2 = bands[i + 1].minOf { it.top }
                if (y2 - y1 <= medianH * 1.3f) {
                    combined += bands[i + 1]
                }
            }

            val detectedCols = linkedMapOf<TableColumn, MutableList<OcrTextBox>>()
            for (b in combined) {
                val col = classifyHeaderToken(b.text, b.centerX, imageWidth) ?: continue
                detectedCols.getOrPut(col) { mutableListOf() } += b
            }

            // 至少识别出 QTY + COST_PRICE，或包含 >=3 种表头列
            val hasCoreCols = (TableColumn.QTY in detectedCols && TableColumn.COST_PRICE in detectedCols) ||
                detectedCols.size >= 3
            if (!hasCoreCols) continue

            val specs = detectedCols.map { (col, list) ->
                ColumnSpec(col, list.map { it.centerX }.average().toFloat())
            }.sortedBy { it.centerX }

            // 判断成本/现价列的上下顺序
            val costBoxes = detectedCols[TableColumn.COST_PRICE].orEmpty()
            val costFirst = inferCostBeforePriceOrder(costBoxes)
            val headerBottom = combined
                .filter { classifyHeaderToken(it.text, it.centerX, imageWidth) != null }
                .maxOf { it.bottom }

            val orderDesc = specs.joinToString(" | ") {
                when (it.column) {
                    TableColumn.NAME_MV -> "名称/市值"
                    TableColumn.PNL -> "盈亏"
                    TableColumn.QTY -> "持仓/可用"
                    TableColumn.COST_PRICE -> if (costFirst) "成本/现价" else "现价/成本"
                }
            }
            return HeaderCalibration(
                headerBottomY = headerBottom,
                columns = specs,
                costFirstInPriceCol = costFirst,
                layoutDescription = "已标定表头：$orderDesc"
            )
        }
        return null
    }

    private fun classifyHeaderToken(text: String, centerX: Float, imageWidth: Float): TableColumn? {
        val t = text.replace(" ", "")
        if (t.length > 10 || parseNumericValue(t, allowPercent = true) != null) return null
        return when {
            t.contains("成本") || t.contains("现价") || t.contains("市价") || t.contains("均价") || t.contains("最新价") ->
                TableColumn.COST_PRICE
            t.contains("持仓") || t.contains("可用") || t.contains("可卖") || t.contains("股数") || t.contains("数量") || t == "余额" ->
                if (t.contains("市值") && centerX < imageWidth * 0.35f) TableColumn.NAME_MV
                else if (t.contains("盈亏")) TableColumn.PNL
                else TableColumn.QTY
            t.contains("盈亏") || t.contains("浮盈") || t.contains("收益") ->
                TableColumn.PNL
            (t.contains("市值") || t.contains("名称") || t.contains("股票") || t.contains("证券") || t.contains("标的")) &&
                centerX < imageWidth * 0.45f ->
                TableColumn.NAME_MV
            else -> null
        }
    }

    private fun inferCostBeforePriceOrder(boxes: List<OcrTextBox>): Boolean {
        for (b in boxes) {
            val t = b.text
            val costIdx = listOf("成本", "均价").map { t.indexOf(it) }.filter { it >= 0 }.minOrNull()
            val priceIdx = listOf("现价", "市价", "最新").map { t.indexOf(it) }.filter { it >= 0 }.minOrNull()
            if (costIdx != null && priceIdx != null) {
                return costIdx < priceIdx
            }
        }
        val costBox = boxes.firstOrNull { it.text.contains("成本") || it.text.contains("均价") }
        val priceBox = boxes.firstOrNull { it.text.contains("现价") || it.text.contains("市价") || it.text.contains("最新") }
        if (costBox != null && priceBox != null) {
            return costBox.centerY <= priceBox.centerY
        }
        return true
    }

    private fun extractHoldingRows(
        boxes: List<OcrTextBox>,
        header: HeaderCalibration?,
        imageWidth: Float,
        imageHeight: Float,
        medianH: Float
    ): List<ParsedHoldingDraftRow> {
        val startY = header?.headerBottomY ?: (imageHeight * 0.18f)
        val bodyBoxes = boxes.filter { it.top >= startY - medianH * 0.25f }
        if (bodyBoxes.isEmpty()) return emptyList()

        // 1. 在左列识别股票名称 / 代码锚点
        val nameColLimitX = header?.columns
            ?.firstOrNull { it.column == TableColumn.NAME_MV }
            ?.let { it.centerX + imageWidth * 0.18f }
            ?: (imageWidth * 0.36f)

        val rawAnchorBoxes = bodyBoxes
            .filter { it.left < nameColLimitX && isLikelyStockAnchor(it.text) }
            .sortedBy { it.top }

        if (rawAnchorBoxes.isEmpty()) return emptyList()

        // 合并同一只股票上下堆叠的名称 + 代码（如上行"比亚迪"，下行"002594"）
        val anchors = mutableListOf<RowAnchor>()
        for (box in rawAnchorBoxes) {
            val tickerMatch = extractTicker(box.text)
            val prev = anchors.lastOrNull()
            val canMergeWithPrev = prev != null &&
                (box.top - prev.bottom) <= medianH * 1.9f &&
                (
                    (prev.ticker.isEmpty() && tickerMatch != null) ||
                        (prev.name.isEmpty() && CJK_REGEX.containsMatchIn(box.text))
                    )
            if (canMergeWithPrev) {
                val mergedName = prev!!.name.ifBlank { stripTicker(box.text) }
                val mergedTicker = prev.ticker.ifBlank { tickerMatch.orEmpty() }
                anchors[anchors.lastIndex] = prev.copy(
                    name = mergedName,
                    ticker = mergedTicker,
                    bottom = maxOf(prev.bottom, box.bottom),
                    centerY = (prev.top + maxOf(prev.bottom, box.bottom)) / 2f,
                    boxes = prev.boxes + box
                )
            } else {
                anchors += RowAnchor(
                    name = stripTicker(box.text),
                    ticker = tickerMatch.orEmpty(),
                    top = box.top,
                    bottom = box.bottom,
                    centerY = box.centerY,
                    boxes = listOf(box)
                )
            }
        }

        val anchorGaps = anchors.zipWithNext { a, b -> b.top - a.top }.filter { it > medianH * 1.2f }
        val typicalRowH = if (anchorGaps.isNotEmpty()) {
            anchorGaps.sorted()[anchorGaps.size / 2]
        } else {
            medianH * 3.8f
        }

        // 2. 为每只股票分配所属行区间并提取各列数值
        val result = mutableListOf<ParsedHoldingDraftRow>()
        for (idx in anchors.indices) {
            val anchor = anchors[idx]
            val bandTop = anchor.top - medianH * 0.65f
            val nextTop = anchors.getOrNull(idx + 1)?.top
            val bandBottom = if (nextTop != null) {
                minOf(nextTop - medianH * 0.35f, anchor.top + typicalRowH * 1.15f)
            } else {
                anchor.top + typicalRowH * 1.05f
            }

            val rowBoxes = bodyBoxes.filter { b ->
                b.centerY in bandTop..bandBottom && b !in anchor.boxes
            }

            val parsed = parseSingleRow(
                index = idx,
                anchor = anchor,
                rowBoxes = rowBoxes,
                header = header,
                imageWidth = imageWidth
            )
            if (parsed != null) {
                result += parsed
            }
        }
        return result
    }

    private fun parseSingleRow(
        index: Int,
        anchor: RowAnchor,
        rowBoxes: List<OcrTextBox>,
        header: HeaderCalibration?,
        imageWidth: Float
    ): ParsedHoldingDraftRow? {
        val numericBoxes = rowBoxes.mapNotNull { box ->
            val isPct = box.text.endsWith("%")
            val num = parseNumericValue(box.text, allowPercent = true) ?: return@mapNotNull null
            Triple(box, num, isPct)
        }
        if (numericBoxes.isEmpty()) return null

        val colMap = mutableMapOf<TableColumn, MutableList<Triple<OcrTextBox, Double, Boolean>>>()
        if (header != null && header.columns.isNotEmpty()) {
            for (item in numericBoxes) {
                val closest = header.columns.minByOrNull { abs(it.centerX - item.first.centerX) }!!.column
                colMap.getOrPut(closest) { mutableListOf() } += item
            }
        } else {
            // 无表头回退：按水平 4 等分粗分列，再交由金融恒等式验算
            for (item in numericBoxes) {
                val ratio = item.first.centerX / imageWidth
                val col = when {
                    ratio < 0.28f -> TableColumn.NAME_MV
                    ratio < 0.53f -> TableColumn.PNL
                    ratio < 0.76f -> TableColumn.QTY
                    else -> TableColumn.COST_PRICE
                }
                colMap.getOrPut(col) { mutableListOf() } += item
            }
        }

        // 1. 提取市值（左列非百分比正数）
        val marketValue = colMap[TableColumn.NAME_MV]
            ?.filter { !it.third && it.second > 0.0 }
            ?.sortedBy { it.first.centerY }
            ?.firstOrNull()?.second

        // 2. 提取盈亏金额（盈亏列非百分比数）
        val pnlAmount = colMap[TableColumn.PNL]
            ?.filter { !it.third }
            ?.sortedBy { it.first.centerY }
            ?.firstOrNull()?.second

        // 3. 提取股数 / 可卖（持仓列整数，上大下小或直接取整）
        val qtyCandidates = colMap[TableColumn.QTY]
            ?.filter { !it.third && it.second >= 0.0 && isNearInteger(it.second) }
            ?.sortedBy { it.first.centerY }
            ?.map { it.second.toInt() }
            .orEmpty()

        // 若表头缺失导致 QTY 列为空，尝试在其他非左列寻找合理的 100 整数倍持仓量
        val resolvedQtyList = if (qtyCandidates.isNotEmpty()) {
            qtyCandidates
        } else {
            numericBoxes
                .filter { !it.third && it.first.centerX > imageWidth * 0.28f && it.second >= 1.0 && isNearInteger(it.second) && !it.first.text.contains('.') }
                .sortedBy { it.first.centerY }
                .map { it.second.toInt() }
        }
        val quantity = resolvedQtyList.maxOrNull() ?: 0
        val availableQty = if (resolvedQtyList.size >= 2) {
            resolvedQtyList.minOrNull()?.coerceIn(0, quantity) ?: quantity
        } else {
            quantity
        }

        // 4. 提取成本价 / 现价
        val priceCandidates = colMap[TableColumn.COST_PRICE]
            ?.filter { !it.third && it.second > 0.0 }
            ?.sortedBy { it.first.centerY }
            ?.map { it.second }
            .orEmpty()

        val resolvedPrices = if (priceCandidates.isNotEmpty()) {
            priceCandidates
        } else {
            numericBoxes
                .filter { !it.third && it.first.centerX > imageWidth * 0.45f && it.second > 0.0 && it.first.text.contains('.') }
                .sortedBy { it.first.centerY }
                .map { it.second }
        }

        if (quantity <= 0 && resolvedPrices.isEmpty()) return null

        val costFirst = header?.costFirstInPriceCol ?: true
        var avgCost: Double
        var marketPrice: Double?
        var confidence = if (header != null) OcrRowConfidence.MEDIUM else OcrRowConfidence.LOW
        var hint = ""

        when {
            resolvedPrices.size >= 2 -> {
                val topPx = resolvedPrices[0]
                val botPx = resolvedPrices[1]
                avgCost = if (costFirst) topPx else botPx
                marketPrice = if (costFirst) botPx else topPx

                // 金融恒等式 1：市值 ≈ 股数 × 现价
                if (marketValue != null && marketValue > 0.0 && quantity > 0) {
                    val errIfBotIsMkt = abs(quantity * botPx - marketValue) / marketValue
                    val errIfTopIsMkt = abs(quantity * topPx - marketValue) / marketValue
                    val botValid = errIfBotIsMkt < 0.03
                    val topValid = errIfTopIsMkt < 0.03
                    when {
                        botValid && !topValid -> {
                            avgCost = topPx
                            marketPrice = botPx
                            confidence = OcrRowConfidence.HIGH
                            hint = "市值公式验算通过"
                        }
                        topValid && !botValid -> {
                            avgCost = botPx
                            marketPrice = topPx
                            confidence = OcrRowConfidence.HIGH
                            hint = "市值公式已校正现价/成本"
                        }
                        botValid && topValid -> {
                            // 现价和成本很接近，再结合盈亏符号与绝对误差验证
                            if (pnlAmount != null && abs(pnlAmount) >= 1.0 && abs(topPx - botPx) > 0.001) {
                                val botPnl = (botPx - topPx) * quantity
                                val topPnl = (topPx - botPx) * quantity
                                if (abs(botPnl - pnlAmount) <= abs(topPnl - pnlAmount)) {
                                    avgCost = topPx
                                    marketPrice = botPx
                                } else {
                                    avgCost = botPx
                                    marketPrice = topPx
                                }
                            } else if (errIfBotIsMkt + 0.005 < errIfTopIsMkt) {
                                avgCost = topPx
                                marketPrice = botPx
                            } else if (errIfTopIsMkt + 0.005 < errIfBotIsMkt) {
                                avgCost = botPx
                                marketPrice = topPx
                            }
                            confidence = OcrRowConfidence.HIGH
                            hint = "公式验算通过"
                        }
                    }
                } else if (pnlAmount != null && abs(pnlAmount) >= 1.0 && quantity > 0) {
                    // 金融恒等式 2：浮盈 ≈ (现价 - 成本) × 股数
                    val errBotMkt = abs((botPx - topPx) * quantity - pnlAmount) / abs(pnlAmount)
                    val errTopMkt = abs((topPx - botPx) * quantity - pnlAmount) / abs(pnlAmount)
                    if (errBotMkt < 0.08 && errTopMkt > 0.25) {
                        avgCost = topPx
                        marketPrice = botPx
                        confidence = OcrRowConfidence.HIGH
                        hint = "盈亏公式验算通过"
                    } else if (errTopMkt < 0.08 && errBotMkt > 0.25) {
                        avgCost = botPx
                        marketPrice = topPx
                        confidence = OcrRowConfidence.HIGH
                        hint = "盈亏公式已校正现价/成本"
                    }
                }
            }
            resolvedPrices.size == 1 -> {
                val onlyPx = resolvedPrices[0]
                // 仅识别出 1 个价格时，若同时有市值与盈亏则可反推成本价
                if (marketValue != null && pnlAmount != null && quantity > 0) {
                    val impliedCost = (marketValue - pnlAmount) / quantity
                    if (impliedCost > 0.0 && abs(onlyPx - marketValue / quantity) / onlyPx < 0.05) {
                        avgCost = (impliedCost * 1000.0).toLong() / 1000.0
                        marketPrice = onlyPx
                        hint = "由市值与盈亏反推成本"
                    } else {
                        avgCost = onlyPx
                        marketPrice = null
                        confidence = OcrRowConfidence.LOW
                        hint = "仅识别到 1 个价格，请确认是否为成本价"
                    }
                } else {
                    avgCost = onlyPx
                    marketPrice = null
                    confidence = OcrRowConfidence.LOW
                    hint = "仅识别到 1 个价格，请确认是否为成本价"
                }
            }
            else -> {
                // 没有识别出价格列但有市值和股数
                if (marketValue != null && quantity > 0) {
                    val estPrice = marketValue / quantity
                    val estCost = if (pnlAmount != null) ((marketValue - pnlAmount) / quantity).coerceAtLeast(0.01) else estPrice
                    avgCost = (estCost * 1000.0).toLong() / 1000.0
                    marketPrice = (estPrice * 1000.0).toLong() / 1000.0
                    confidence = OcrRowConfidence.LOW
                    hint = "按市值反推，请核对成本价"
                } else {
                    return null
                }
            }
        }

        val displayName = anchor.name.ifBlank { anchor.ticker }
        return ParsedHoldingDraftRow(
            tempId = "ocr_${index}_${anchor.ticker.ifBlank { displayName }}",
            rawName = displayName,
            resolvedSymbol = anchor.ticker,
            resolvedName = displayName,
            marketType = inferMarketType(anchor.ticker),
            quantity = quantity,
            availableQuantity = availableQty,
            averageCost = avgCost,
            detectedMarketPrice = marketPrice,
            confidence = confidence,
            hint = hint
        )
    }

    private fun isLikelyStockAnchor(text: String): Boolean {
        val clean = text.trim()
        if (clean.isBlank() || clean.length > 14) return false
        if (clean in NOISE_EXACT_WORDS) return false
        if (NOISE_CONTAINS.any { clean.contains(it) }) return false
        if (parseNumericValue(clean, allowPercent = true) != null) {
            // 纯 6 位 A 股或 5 位港股代码才允许作为纯数字锚点
            return extractTicker(clean) != null && !clean.contains('.') && !clean.contains(',')
        }
        if (extractTicker(clean) != null) return true
        val cjkCount = CJK_REGEX.findAll(clean).count()
        if (cjkCount in 2..8 && !clean.contains("。") && !clean.contains("，") && !clean.contains(":")) {
            return true
        }
        return false
    }

    private fun extractTicker(text: String): String? {
        val t6 = TICKER_6_REGEX.find(text)?.groupValues?.get(1)
        if (t6 != null) return t6
        val clean = text.trim()
        if (clean.length == 5) {
            val t5 = TICKER_5_HK_REGEX.find(clean)?.groupValues?.get(1)
            if (t5 != null) return t5
        }
        return null
    }

    private fun stripTicker(text: String): String = text
        .replace(TICKER_6_REGEX, "")
        .replace(Regex("^(SH|SZ|HK|sh|sz|hk)\\.?"), "")
        .trim()

    private fun normalizeToken(raw: String): String = raw
        .trim()
        .replace('，', ',')
        .replace('−', '-')
        .replace('—', '-')
        .replace("¥", "")
        .replace("￥", "")
        .trim()

    internal fun parseNumericValue(raw: String, allowPercent: Boolean): Double? {
        val t = normalizeToken(raw)
        if (t.isBlank()) return null
        if (!allowPercent && t.endsWith("%")) return null
        if (!PURE_NUMBER_REGEX.matches(t) && !SIMPLE_NUMBER_REGEX.matches(t)) return null

        val multiplier = when {
            t.endsWith("亿") -> 1e8
            t.endsWith("万") -> 1e4
            else -> 1.0
        }
        val stripped = t
            .removeSuffix("%")
            .removeSuffix("亿")
            .removeSuffix("万")
            .replace(",", "")
        val parsed = stripped.toDoubleOrNull() ?: return null
        return parsed * multiplier
    }

    private fun isNearInteger(v: Double): Boolean = abs(v - v.toLong().toDouble()) < 1e-4

    private fun isHeaderLineText(line: String): Boolean =
        (line.contains("股票") || line.contains("代码") || line.contains("名称")) &&
            (line.contains("股数") || line.contains("数量") || line.contains("持仓") || line.contains("成本"))

    private fun interpretPlainNumbers(nums: List<Double>): Triple<Int, Int, Double> {
        return when {
            nums.size >= 3 && isNearInteger(nums[0]) && isNearInteger(nums[1]) && nums[0] >= nums[1] -> {
                // 如：持仓500 可卖500 成本73.50
                Triple(nums[0].toInt(), nums[1].toInt(), nums[2])
            }
            isNearInteger(nums[0]) && nums[0] >= 1.0 -> {
                // 如：股数500 成本73.50
                Triple(nums[0].toInt(), nums[0].toInt(), nums[1])
            }
            isNearInteger(nums[1]) && nums[1] >= 1.0 -> {
                // 如：成本73.50 股数500
                Triple(nums[1].toInt(), nums[1].toInt(), nums[0])
            }
            else -> Triple(nums[0].toInt(), nums[0].toInt(), nums[1])
        }
    }

    private fun inferMarketType(symbol: String): MarketType = when {
        symbol.length == 5 && symbol.all { it.isDigit() } -> MarketType.HK_SHARE
        symbol.length == 6 && symbol.all { it.isDigit() } -> MarketType.A_SHARE
        symbol.isNotBlank() && symbol.all { it.isLetter() } -> MarketType.US_SHARE
        else -> MarketType.A_SHARE
    }
}
