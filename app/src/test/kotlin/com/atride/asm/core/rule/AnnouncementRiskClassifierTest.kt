package com.atride.asm.core.rule

import com.atride.asm.core.model.AnnouncementRiskLevel
import com.atride.asm.core.network.parseCninfoAnnouncementsPayload
import com.atride.asm.core.network.parseCninfoOrgIdPayload
import com.atride.asm.core.network.parseEastmoneyAnnouncementsPayload
import com.atride.asm.ui.component.formatAnalysisScopeLabel
import com.atride.asm.ui.component.formatEvidenceForDisplay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class AnnouncementRiskClassifierTest {

    @Test
    fun classify_matchesServerRiskHierarchyAndReversals() {
        assertEquals(
            AnnouncementRiskLevel.FATAL,
            AnnouncementRiskClassifier.classify("关于收到中国证监会《立案告知书》的公告").level
        )
        assertEquals(
            AnnouncementRiskLevel.FATAL,
            AnnouncementRiskClassifier.classify("关于公司股票被实施退市风险警示的公告").level
        )
        assertEquals(
            AnnouncementRiskLevel.POSITIVE,
            AnnouncementRiskClassifier.classify("关于申请撤销退市风险警示及复牌提示公告").level
        )
        assertEquals(
            AnnouncementRiskLevel.WARNING,
            AnnouncementRiskClassifier.classify("关于股东拟减持股份的预披露公告").level
        )
        assertEquals(
            AnnouncementRiskLevel.POSITIVE,
            AnnouncementRiskClassifier.classify("关于股东提前终止减持计划的公告").level
        )
        assertTrue(AnnouncementRiskClassifier.isSupportedAShare("600519"))
        assertTrue(AnnouncementRiskClassifier.isSupportedAShare("300750"))
        assertFalse(AnnouncementRiskClassifier.isSupportedAShare("00700"))
        assertFalse(AnnouncementRiskClassifier.isSupportedAShare("NVDA"))
    }

    @Test
    fun parsersAndFormatter_parseDualSourcesAndHumanizeAnnouncementEvidence() {
        val orgId = parseCninfoOrgIdPayload("""[{"code":"600519","orgId":"gssh0600519"}]""", "600519")
        assertEquals("gssh0600519", orgId)

        val cninfoItems = parseCninfoAnnouncementsPayload(
            """{"announcements":[{"announcementId":"1","announcementTitle":"关于<em>2026年业绩预增</em>公告","announcementTime":1795795200000,"adjunctUrl":"finalpage/2026-11-28/1.PDF"}]}""",
            "600519"
        )
        assertNotNull(cninfoItems)
        assertEquals(1, cninfoItems!!.size)
        assertEquals("关于2026年业绩预增公告", cninfoItems[0].title)
        assertEquals(AnnouncementRiskLevel.POSITIVE, cninfoItems[0].riskLevel)

        val digest = AnnouncementRiskClassifier.buildDigest(
            symbol = "600519",
            asOfDate = LocalDate.of(2026, 12, 8),
            lookbackDays = 30,
            rawItems = cninfoItems,
            sourceUsed = "巨潮资讯",
            fetchedAt = "2026-12-08 16:00:00"
        )
        assertEquals(AnnouncementRiskLevel.POSITIVE, digest.highestRisk14d)
        assertTrue(digest.earningsWindow!!.hasRecentOrUpcoming)

        val emItems = parseEastmoneyAnnouncementsPayload(
            """{"data":{"list":[{"art_code":"AN001","notice_date":"2026-12-05 00:00:00","title":"关于收到交易所关注函的公告","columns":[{"column_name":"监管问询"}]}]}}""",
            "000001"
        )
        assertNotNull(emItems)
        assertEquals(AnnouncementRiskLevel.WARNING, emItems!![0].riskLevel)
        assertEquals("https://data.eastmoney.com/notices/detail/000001/AN001.html", emItems[0].detailUrl)

        val formatted = formatEvidenceForDisplay("get_announcements: 近14日无致命硬雷公告", isChinese = true)
        assertEquals("公告", formatted.sourceTag)
        assertEquals("近14日无致命硬雷公告", formatted.body)
        assertEquals("技术面+公告", formatAnalysisScopeLabel("TECH_AND_ANNOUNCEMENTS", isChinese = true))
        assertEquals("Technical + Filings", formatAnalysisScopeLabel("TECH_AND_ANNOUNCEMENTS", isChinese = false))
    }
}
