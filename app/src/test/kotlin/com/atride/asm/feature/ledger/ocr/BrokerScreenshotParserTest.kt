package com.atride.asm.feature.ledger.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrokerScreenshotParserTest {

    private fun box(text: String, left: Float, top: Float, width: Float = 140f, height: Float = 32f) =
        OcrTextBox(text = text, left = left, top = top, right = left + width, bottom = top + height)

    @Test
    fun parseBoxes_tonghuashunEastmoneyStandardLayout_extractsCashAndHoldings() {
        // 同花顺 / 东方财富标准 4 列布局：名称市值 | 盈亏 | 持仓/可用 | 成本/现价
        val boxes = listOf(
            box("总资产", 40f, 80f), box("86,520.00", 40f, 125f),
            box("可用资金", 620f, 80f), box("24,820.50", 620f, 125f),
            // 表头
            box("市值/名称", 40f, 240f),
            box("盈亏/比例", 310f, 240f),
            box("持仓/可用", 580f, 240f),
            box("成本/现价", 840f, 240f),
            // 第 1 行：比亚迪 500 股，成本 73.20，现价 75.10，市值 37550，浮盈 +950
            box("比亚迪", 40f, 320f), box("37,550.00", 40f, 360f),
            box("+950.00", 310f, 320f), box("+2.60%", 310f, 360f),
            box("500", 580f, 320f), box("500", 580f, 360f),
            box("73.200", 840f, 320f), box("75.100", 840f, 360f),
            // 第 2 行：宁德时代 100 股，成本 250.00，现价 241.50，市值 24150，浮亏 -850
            box("宁德时代", 40f, 450f), box("24,150.00", 40f, 490f),
            box("-850.00", 310f, 450f), box("-3.40%", 310f, 490f),
            box("100", 580f, 450f), box("0", 580f, 490f),
            box("250.000", 840f, 450f), box("241.500", 840f, 490f)
        )

        val draft = BrokerScreenshotParser.parseBoxes(boxes, imageWidth = 1080f, imageHeight = 1920f)

        assertNotNull(draft.detectedCash)
        assertEquals(24_820.50, draft.detectedCash!!, 0.01)
        assertEquals(2, draft.rows.size)

        val byd = draft.rows[0]
        assertEquals("比亚迪", byd.rawName)
        assertEquals(500, byd.quantity)
        assertEquals(500, byd.availableQuantity)
        assertEquals(73.20, byd.averageCost, 0.001)
        assertEquals(75.10, byd.detectedMarketPrice!!, 0.001)
        assertEquals(OcrRowConfidence.HIGH, byd.confidence)

        val catl = draft.rows[1]
        assertEquals("宁德时代", catl.rawName)
        assertEquals(100, catl.quantity)
        assertEquals(0, catl.availableQuantity)
        assertEquals(250.0, catl.averageCost, 0.001)
        assertEquals(241.50, catl.detectedMarketPrice!!, 0.001)
        assertEquals(OcrRowConfidence.HIGH, catl.confidence)
    }

    @Test
    fun parseBoxes_huataiSwappedColumnsAndCiticReversedPriceOrder_calibratesAutomatically() {
        // 华泰/中信混搭难点：列顺序变为「名称市值 | 持仓/可用 | 现价/成本(现价在上!) | 盈亏」
        val boxes = listOf(
            box("可用", 40f, 100f, width = 90f), box("1.5万", 160f, 100f, width = 120f),
            // 表头：持仓在第二列，现价/成本在第三列且现价在上
            box("股票/市值", 40f, 220f),
            box("持仓/可用", 330f, 220f),
            box("现价/成本", 600f, 220f),
            box("参考盈亏", 860f, 220f),
            // 行：招商银行 1000 股，现价 38.50 在上，成本 36.20 在下，市值 38500
            box("招商银行", 40f, 310f), box("600036", 40f, 345f), box("38,500.00", 40f, 380f),
            box("1000", 330f, 310f), box("1000", 330f, 355f),
            box("38.50", 600f, 310f), box("36.20", 600f, 355f),
            box("+2,300.00", 860f, 310f), box("+6.35%", 860f, 355f)
        )

        val draft = BrokerScreenshotParser.parseBoxes(boxes, imageWidth = 1080f, imageHeight = 1920f)

        assertEquals(15_000.0, draft.detectedCash!!, 0.01)
        assertEquals(1, draft.rows.size)
        val cmb = draft.rows[0]
        assertEquals("600036", cmb.resolvedSymbol)
        assertEquals("招商银行", cmb.rawName)
        assertEquals(1000, cmb.quantity)
        assertEquals(36.20, cmb.averageCost, 0.001)
        assertEquals(38.50, cmb.detectedMarketPrice!!, 0.001)
        assertEquals(OcrRowConfidence.HIGH, cmb.confidence)
    }

    @Test
    fun verifyRowWithLivePrice_autoCorrectsFlippedCostAndMarketPrice() {
        // 模拟极端无表头截图导致成本与现价颠倒：原本误把现价 75.10 当成了成本，把成本 71.34 当成了现价
        val flipped = ParsedHoldingDraftRow(
            tempId = "t1",
            rawName = "比亚迪",
            resolvedSymbol = "002594",
            quantity = 500,
            availableQuantity = 500,
            averageCost = 75.10,
            detectedMarketPrice = 71.34,
            confidence = OcrRowConfidence.LOW
        )
        val fixed = BrokerScreenshotParser.verifyRowWithLivePrice(
            row = flipped,
            livePrice = 75.12,
            prevClose = 74.80
        )
        assertEquals(71.34, fixed.averageCost, 0.001)
        assertEquals(75.10, fixed.detectedMarketPrice!!, 0.001)
        assertEquals(OcrRowConfidence.HIGH, fixed.confidence)
    }

    @Test
    fun parsePlainText_supportsMixedTickerNameAndCashLines() {
        val raw = """
            可用现金 32000.50
            股票 股数 成本价
            002594 500 73.50
            贵州茅台, 100, 1480.00
            腾讯控股 00700 200 200 398.5
        """.trimIndent()

        val draft = BrokerScreenshotParser.parsePlainText(raw)
        assertEquals(32_000.50, draft.detectedCash!!, 0.01)
        assertEquals(3, draft.rows.size)
        assertEquals("002594", draft.rows[0].resolvedSymbol)
        assertEquals(500, draft.rows[0].quantity)
        assertEquals(73.50, draft.rows[0].averageCost, 0.001)

        assertEquals("贵州茅台", draft.rows[1].rawName)
        assertEquals(100, draft.rows[1].quantity)
        assertEquals(1480.0, draft.rows[1].averageCost, 0.001)

        assertEquals("00700", draft.rows[2].resolvedSymbol)
        assertEquals(200, draft.rows[2].quantity)
        assertEquals(398.5, draft.rows[2].averageCost, 0.001)
        assertTrue(draft.warnings.isEmpty())
    }
}
