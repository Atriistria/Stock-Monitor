package com.atride.asm.ui.component

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EvidenceFormatterTest {

    @Test
    fun formatEvidenceForDisplay_convertsToolPrefixAndTechnicalFields() {
        val r1 = formatEvidenceForDisplay(
            "get_market_snapshot: 12/07收127.28(原始未复权)，跌-1.52%，交易状态正常isSuspended=false"
        )
        assertEquals("行情", r1.sourceTag)
        assertEquals("12/07收127.28(原始未复权)，跌-1.52%，交易状态正常，未停牌", r1.body)

        val r2 = formatEvidenceForDisplay(
            "get_technical_indicators: 收盘低于MA5(129.924)与MA10(128.473)，return5dPct=-6.19%，量比0.64萎缩"
        )
        assertEquals("技术", r2.sourceTag)
        assertEquals("收盘低于MA5(129.924)与MA10(128.473)，5日涨跌 -6.19%，量比0.64萎缩", r2.body)

        val r3 = formatEvidenceForDisplay(
            "get_benchmark_context: 沪深300收3994.11<MA20(4009.55)<MA60(4189.31)，return5d=-2.92%、return20d=-1.53%弱势"
        )
        assertEquals("大盘", r3.sourceTag)
        assertEquals(
            "沪深300收3994.11 < MA20(4009.55) < MA60(4189.31)，5日涨跌 -2.92%、20日涨跌 -1.53%弱势",
            r3.body
        )

        val r4 = formatEvidenceForDisplay(
            "get_technical_indicators: positionIn60dRangePct=71.89，仍在区间偏上位置"
        )
        assertEquals("技术", r4.sourceTag)
        assertEquals("60日区间分位 71.89，仍在区间偏上位置", r4.body)

        val plain = formatEvidenceForDisplay("RSI(6) 接近 74 短线略有超买")
        assertNull(plain.sourceTag)
        assertEquals("RSI(6) 接近 74 短线略有超买", plain.body)
    }

    @Test
    fun formatScopeAndSources_humanizesTechnicalLabels() {
        assertEquals("纯技术面", formatAnalysisScopeLabel("TECHNICAL_ONLY", isChinese = true))
        assertEquals("Technical Only", formatAnalysisScopeLabel("TECHNICAL_ONLY", isChinese = false))
        assertEquals("基本面", formatUnavailableSourceLabel("fundamentals", isChinese = true))
        assertEquals("Fundamentals", formatUnavailableSourceLabel("fundamentals", isChinese = false))
        assertEquals("公告", formatUnavailableSourceLabel("announcements", isChinese = true))
        assertEquals("Filings", formatUnavailableSourceLabel("announcements", isChinese = false))
        assertEquals("资讯", formatUnavailableSourceLabel("news", isChinese = true))
        assertEquals("News", formatUnavailableSourceLabel("news", isChinese = false))
    }
}
