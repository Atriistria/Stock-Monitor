package com.atride.asm.server

import com.atride.asm.server.analytics.PortfolioHealthEngine
import com.atride.asm.server.domain.AShareTradingCalendar
import com.atride.asm.server.domain.AgentDecisionValidator
import com.atride.asm.server.domain.AgentVersions
import com.atride.asm.server.domain.AnalysisTriggerType
import com.atride.asm.server.domain.AnnouncementRiskClassifier
import com.atride.asm.server.domain.AnnouncementRiskLevel
import com.atride.asm.server.domain.ConfidenceLabel
import com.atride.asm.server.domain.DailyBar
import com.atride.asm.server.domain.DataQualityStatus
import com.atride.asm.server.domain.DataSufficiency
import com.atride.asm.server.domain.DecisionAction
import com.atride.asm.server.domain.DecisionEntryPlan
import com.atride.asm.server.domain.DecisionValidationStatus
import com.atride.asm.server.domain.EntryPlanType
import com.atride.asm.server.domain.HealthStatusLevel
import com.atride.asm.server.domain.MarketSnapshotData
import com.atride.asm.server.domain.OrderSide
import com.atride.asm.server.domain.PaperFillRecord
import com.atride.asm.server.domain.PaperOrderStatus
import com.atride.asm.server.domain.PaperPortfolioRecord
import com.atride.asm.server.domain.PaperPositionRecord
import com.atride.asm.server.domain.PortfolioMode
import com.atride.asm.server.domain.PortfolioPerformanceReview
import com.atride.asm.server.domain.PortfolioStatus
import com.atride.asm.server.domain.StockAnnouncementRecord
import com.atride.asm.server.domain.StockDecisionRecord
import com.atride.asm.server.market.AnnouncementRadarService
import com.atride.asm.server.market.AnnouncementSourceGateway
import com.atride.asm.server.market.DualSourceAnnouncementGateway
import com.atride.asm.server.market.MarketDataGateway
import com.atride.asm.server.market.StockQuoteDetail
import com.atride.asm.server.storage.PaperTradingRepository
import com.atride.asm.server.storage.SqliteAgentRepository
import com.atride.asm.server.trading.PaperTradingEngine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.ZonedDateTime
import java.util.concurrent.atomic.AtomicInteger

class AnnouncementRadarTest {

    @Test
    fun classifier_handlesFatalWarningPositiveAndPositiveReversalsAccurately() {
        // 致命硬雷
        val c1 = AnnouncementRiskClassifier.classify("关于收到中国证监会《立案告知书》的公告")
        assertEquals(AnnouncementRiskLevel.FATAL, c1.level)
        assertEquals("立案调查", c1.tag)

        val c2 = AnnouncementRiskClassifier.classify("关于公司股票被实施退市风险警示暨停牌的公告")
        assertEquals(AnnouncementRiskLevel.FATAL, c2.level)
        assertEquals("退市风险", c2.tag)

        // 正向反转绝不可误杀成 FATAL 或 WARNING
        val rev1 = AnnouncementRiskClassifier.classify("关于申请撤销退市风险警示及股票复牌的提示性公告")
        assertEquals(AnnouncementRiskLevel.POSITIVE, rev1.level)
        assertEquals("摘星脱帽", rev1.tag)

        val rev2 = AnnouncementRiskClassifier.classify("关于控股股东提前终止减持计划并承诺未来12个月不减持的公告")
        assertEquals(AnnouncementRiskLevel.POSITIVE, rev2.level)
        assertEquals("不减持", rev2.tag)

        // 负面关注
        val w1 = AnnouncementRiskClassifier.classify("关于持股5%以上股东集中竞价减持股份计划公告")
        assertEquals(AnnouncementRiskLevel.WARNING, w1.level)
        assertEquals("股东减持", w1.tag)

        val w2 = AnnouncementRiskClassifier.classify("2026年半年度业绩预告：预计净利润同比亏损")
        assertEquals(AnnouncementRiskLevel.WARNING, w2.level)
        assertEquals("业绩预亏", w2.tag)

        val w3 = AnnouncementRiskClassifier.classify("关于收到深圳证券交易所监管问询函的公告")
        assertEquals(AnnouncementRiskLevel.WARNING, w3.level)
        assertEquals("监管警示", w3.tag)

        // 利好催化
        val p1 = AnnouncementRiskClassifier.classify("2026年年度业绩预增公告")
        assertEquals(AnnouncementRiskLevel.POSITIVE, p1.level)
        assertEquals("业绩预增", p1.tag)

        val p2 = AnnouncementRiskClassifier.classify("关于以集中竞价交易方式回购股份方案的公告")
        assertEquals(AnnouncementRiskLevel.POSITIVE, p2.level)
        assertEquals("股份回购", p2.tag)
    }

    @Test
    fun parsers_parseCninfoAndEastmoneyPayloadsCleanly() {
        val cninfoSearch = """[{"code":"600519","orgId":"gssh0600519","zwjc":"贵州茅台"}]"""
        assertEquals("gssh0600519", DualSourceAnnouncementGateway.parseCninfoOrgId(cninfoSearch, "600519"))

        val cninfoList = """
            {
              "announcements": [
                {
                  "announcementId": "1225692814",
                  "announcementTitle": "贵州茅台<em>2026年中期利润分配</em>方案公告",
                  "announcementTime": 1795795200000,
                  "adjunctUrl": "finalpage/2026-11-28/1225692814.PDF",
                  "announcementTypeName": "权益分派"
                }
              ]
            }
        """.trimIndent()
        val parsedCninfo = DualSourceAnnouncementGateway.parseCninfoAnnouncementsJson(cninfoList, "600519")
        assertNotNull(parsedCninfo)
        assertEquals(1, parsedCninfo!!.size)
        assertEquals("贵州茅台2026年中期利润分配方案公告", parsedCninfo[0].title)
        assertEquals("https://static.cninfo.com.cn/finalpage/2026-11-28/1225692814.PDF", parsedCninfo[0].detailUrl)
        assertEquals(AnnouncementRiskLevel.POSITIVE, parsedCninfo[0].riskLevel)
        assertEquals("分红派息", parsedCninfo[0].riskTag)

        val emList = """
            {
              "data": {
                "list": [
                  {
                    "art_code": "AN202611271832113732",
                    "notice_date": "2026-11-28 00:00:00",
                    "title": "关于股东拟减持股份的预披露公告",
                    "columns": [{"column_name": "股东减持"}]
                  }
                ]
              }
            }
        """.trimIndent()
        val parsedEm = DualSourceAnnouncementGateway.parseEastmoneyAnnouncementsJson(emList, "600519")
        assertNotNull(parsedEm)
        assertEquals(1, parsedEm!!.size)
        assertEquals("2026-11-28", parsedEm[0].publishDate)
        assertEquals("https://data.eastmoney.com/notices/detail/600519/AN202611271832113732.html", parsedEm[0].detailUrl)
        assertEquals(AnnouncementRiskLevel.WARNING, parsedEm[0].riskLevel)
        assertEquals("股东减持", parsedEm[0].riskTag)
    }

    @Test
    fun radarService_caches30MinutesAndValidatorUpgradesScopeWhenObserved() = runBlocking {
        val calls = AtomicInteger(0)
        val fakeGateway = object : AnnouncementSourceGateway {
            override suspend fun fetchAnnouncements(
                symbol: String,
                asOfDate: LocalDate,
                lookbackDays: Int
            ): Pair<String, List<StockAnnouncementRecord>> {
                calls.incrementAndGet()
                return "巨潮资讯(Mock)" to listOf(
                    StockAnnouncementRecord(
                        id = "a1",
                        symbol = symbol,
                        title = "关于2026年三季度业绩预增公告",
                        publishDate = asOfDate.minusDays(2).toString(),
                        riskLevel = AnnouncementRiskLevel.POSITIVE,
                        riskTag = "业绩预增",
                        sourceName = "巨潮资讯",
                        detailUrl = "https://static.cninfo.com.cn/demo.pdf"
                    )
                )
            }
        }
        val fixedClock = ZonedDateTime.of(2026, 12, 8, 16, 0, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI)
        val service = AnnouncementRadarService(
            gateway = fakeGateway,
            clockProvider = { fixedClock },
            cacheTtlMs = 30 * 60_000L
        )

        val d1 = service.getDigest("600519", asOfDate = LocalDate.of(2026, 12, 8))
        val d2 = service.getDigest("600519", asOfDate = LocalDate.of(2026, 12, 8))
        assertNotNull(d1)
        assertNotNull(d2)
        assertEquals(1, calls.get())
        assertEquals(AnnouncementRiskLevel.POSITIVE, d1!!.highestRisk14d)
        assertTrue(d1.earningsWindow!!.hasRecentOrUpcoming)

        // 验证 Validator 在有 observedAnnouncements 时升级 analysisScope 并移除 unavailableSources 中的 announcements
        val market = MarketSnapshotData(
            symbol = "600519", name = "贵州茅台", exchange = "SSE", tradeDate = "2026-12-08",
            open = 1480.0, high = 1490.0, low = 1470.0, close = 1481.78,
            volume = 35_000L, turnoverYi = 51.0, dataAsOf = "2026-12-08 15:00:00+08:00",
            fetchedAt = "2026-12-08 16:00:00+08:00"
        )
        val rawJson = """
            {
              "symbol": "600519",
              "decisionDate": "2026-12-08",
              "action": "BUY",
              "summary": "均线转强且近期发布业绩预增公告。",
              "referencePrice": 1481.78,
              "evidence": {"supporting": ["业绩预增"], "contradicting": ["短期获利盘"]}
            }
        """.trimIndent()
        val withAnn = AgentDecisionValidator.validateAndBuild(
            rawOutput = rawJson, runId = "r1", symbol = "600519", stockName = "贵州茅台", tradeDate = "2026-12-08",
            observedMarket = market, observedIndicators = null, observedBenchmark = null,
            inputSnapshotId = "s1", toolTraceIds = emptyList(), dataSourcesUsed = listOf("announcements-cninfo"),
            modelId = "deepseek-flash", promptVersion = "p", toolSchemaVersion = "t", strategyVersion = "st",
            triggerType = AnalysisTriggerType.USER_MANUAL, rerunReason = null, now = fixedClock,
            observedAnnouncements = d1
        )
        assertEquals(DecisionValidationStatus.VALID, withAnn.validationStatus)
        assertEquals(AgentVersions.PHASE2_ANALYSIS_SCOPE_WITH_ANNOUNCEMENTS, withAnn.analysisScope)
        assertFalse(withAnn.unavailableSources.contains("announcements"))
        assertTrue(withAnn.unavailableSources.contains("fundamentals"))
    }

    @Test
    fun paperTradingEngine_blocksNewBuyOnFatalAnnouncementButAllowsSellOnExistingPosition() = runBlocking {
        val db = File.createTempFile("ann_guard_", ".db").apply { deleteOnExit() }
        val agentRepo = SqliteAgentRepository(db.absolutePath)
        val paperRepo = PaperTradingRepository(agentRepo)
        val fixedClock = ZonedDateTime.of(2026, 12, 8, 16, 0, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI)

        val fatalGateway = object : AnnouncementSourceGateway {
            override suspend fun fetchAnnouncements(
                symbol: String,
                asOfDate: LocalDate,
                lookbackDays: Int
            ): Pair<String, List<StockAnnouncementRecord>> = "巨潮资讯(Mock)" to listOf(
                StockAnnouncementRecord(
                    id = "fatal1",
                    symbol = symbol,
                    title = "关于收到中国证监会立案告知书的公告",
                    publishDate = asOfDate.minusDays(3).toString(),
                    riskLevel = AnnouncementRiskLevel.FATAL,
                    riskTag = "立案调查",
                    sourceName = "巨潮资讯",
                    detailUrl = "https://static.cninfo.com.cn/fatal.pdf"
                )
            )
        }
        val annService = AnnouncementRadarService(gateway = fatalGateway, clockProvider = { fixedClock })
        val dummyMarket = object : MarketDataGateway {
            override suspend fun getStockQuote(symbol: String, secIdHint: String): StockQuoteDetail? = null
            override suspend fun getDailyBars(symbol: String, limit: Int, fqt: Int, secIdHint: String): List<DailyBar> = emptyList()
            override suspend fun getBenchmarkBars(secId: String, limit: Int): List<DailyBar> = emptyList()
        }
        val engine = PaperTradingEngine(
            paperRepo = paperRepo,
            marketGateway = dummyMarket,
            clockProvider = { fixedClock },
            announcementService = annService
        )
        val pf = engine.getOrCreateActivePortfolio()

        // 1. 新建 BUY 必须被硬雷拦截为 REJECTED_RISK
        val buyDecision = sampleDecision(id = "dec_buy_1", action = DecisionAction.BUY, symbol = "000001")
        val buyOrder = engine.onDecisionGeneratedAndAutoExecute(buyDecision, pf.id)
        assertNotNull(buyOrder)
        assertEquals(PaperOrderStatus.REJECTED_RISK, buyOrder!!.status)
        assertTrue(buyOrder.rejectReason!!.contains("公告致命硬雷拦截"))

        // 2. 给账户写入已有可卖持仓，SELL 绝不能被公告硬雷拦截（允许止损离场！）
        paperRepo.runAtomicTransaction { tx ->
            tx.savePosition(
                PaperPositionRecord(
                    id = "pos_1",
                    portfolioId = pf.id,
                    symbol = "000001",
                    stockName = "平安银行",
                    quantity = 500,
                    availableQuantity = 500,
                    averageCost = 11.0,
                    totalCost = 5500.0,
                    marketPrice = 10.5,
                    marketValue = 5250.0,
                    lastBuyTradeDate = "2026-12-01",
                    openedAt = "2026-12-01 09:30:00+08:00",
                    updatedAt = "2026-12-08 16:00:00+08:00"
                )
            )
        }
        val sellDecision = sampleDecision(id = "dec_sell_1", action = DecisionAction.SELL, symbol = "000001")
        val sellOrder = engine.onDecisionGeneratedAndAutoExecute(sellDecision, pf.id)
        assertNotNull(sellOrder)
        assertEquals(PaperOrderStatus.PENDING, sellOrder!!.status)
        assertEquals(OrderSide.SELL, sellOrder.side)
        assertEquals(500, sellOrder.requestedQuantity)
    }

    @Test
    fun portfolioHealthEngine_flagsFatalAndWarningAnnouncementsOnPositions() {
        val pf = PaperPortfolioRecord(
            id = "pf_1",
            initialCash = 50_000.0,
            cashBalance = 30_000.0,
            positionMarketValue = 20_000.0,
            totalAsset = 50_000.0,
            mode = PortfolioMode.AUTO_SIMULATION,
            status = PortfolioStatus.ACTIVE,
            createdAt = "2026-12-01 09:00:00+08:00",
            updatedAt = "2026-12-08 16:00:00+08:00"
        )
        val posFatal = PaperPositionRecord(
            id = "p1", portfolioId = pf.id, symbol = "000001", stockName = "测试硬雷股",
            quantity = 1000, availableQuantity = 1000, averageCost = 10.0, totalCost = 10_000.0,
            marketPrice = 10.0, marketValue = 10_000.0, unrealizedPnl = 0.0, unrealizedPnlPct = 0.0,
            weightRatio = 0.20, openedAt = "2026-12-01 09:30:00+08:00", updatedAt = "2026-12-08 16:00:00+08:00"
        )
        val posWarn = PaperPositionRecord(
            id = "p2", portfolioId = pf.id, symbol = "600036", stockName = "测试减持股",
            quantity = 200, availableQuantity = 200, averageCost = 50.0, totalCost = 10_000.0,
            marketPrice = 50.0, marketValue = 10_000.0, unrealizedPnl = 0.0, unrealizedPnlPct = 0.0,
            weightRatio = 0.20, openedAt = "2026-12-01 09:30:00+08:00", updatedAt = "2026-12-08 16:00:00+08:00"
        )
        val asOf = LocalDate.of(2026, 12, 8)
        val fatalDigest = AnnouncementRiskClassifier.buildDigest(
            symbol = "000001", asOfDate = asOf, lookbackDays = 30,
            rawItems = listOf(
                StockAnnouncementRecord(
                    id = "f1", symbol = "000001", title = "关于收到证监会立案调查告知书的公告",
                    publishDate = "2026-12-06", riskLevel = AnnouncementRiskLevel.FATAL, riskTag = "立案调查"
                )
            ),
            sourceUsed = "巨潮资讯", fetchedAt = "2026-12-08 16:00:00+08:00"
        )
        val warnDigest = AnnouncementRiskClassifier.buildDigest(
            symbol = "600036", asOfDate = asOf, lookbackDays = 30,
            rawItems = listOf(
                StockAnnouncementRecord(
                    id = "w1", symbol = "600036", title = "关于股东拟减持股份计划公告",
                    publishDate = "2026-12-07", riskLevel = AnnouncementRiskLevel.WARNING, riskTag = "股东减持"
                )
            ),
            sourceUsed = "东方财富", fetchedAt = "2026-12-08 16:00:00+08:00"
        )

        val report = PortfolioHealthEngine.evaluate(
            portfolio = pf,
            positions = listOf(posFatal, posWarn),
            fills = emptyList<PaperFillRecord>(),
            review = PortfolioPerformanceReview(
                portfolioId = pf.id,
                initialCash = 50_000.0,
                currentTotalAsset = 50_000.0,
                cumulativePnlCny = 0.0,
                cumulativeReturnPct = 0.0,
                dailyPnlCny = 0.0,
                dailyReturnPct = 0.0,
                maxDrawdownPct = 0.0,
                realizedPnlCny = 0.0,
                unrealizedPnlCny = 0.0,
                totalFeesCny = 0.0,
                totalFillCount = 0,
                completedTradeCount = 0,
                winningTradeCount = 0,
                losingTradeCount = 0
            ),
            marketRegime = null,
            asOfDate = asOf,
            announcementDigestsBySymbol = mapOf("000001" to fatalDigest, "600036" to warnDigest)
        )

        val hFatal = report.positionHealths.first { it.symbol == "000001" }
        assertEquals(HealthStatusLevel.WARNING, hFatal.status)
        assertEquals(AnnouncementRiskLevel.FATAL, hFatal.announcementRiskLevel)
        assertEquals("立案调查", hFatal.announcementRiskTag)
        assertTrue(hFatal.tags.any { it.contains("立案调查") })
        assertTrue(report.alerts.any { it.code == "ANNOUNCEMENT_FATAL_000001" })

        val hWarn = report.positionHealths.first { it.symbol == "600036" }
        assertEquals(HealthStatusLevel.ATTENTION, hWarn.status)
        assertEquals(AnnouncementRiskLevel.WARNING, hWarn.announcementRiskLevel)
        assertEquals("股东减持", hWarn.announcementRiskTag)
    }

    private fun sampleDecision(id: String, action: DecisionAction, symbol: String): StockDecisionRecord =
        StockDecisionRecord(
            id = id,
            analysisRunId = "run_$id",
            symbol = symbol,
            stockName = "平安银行",
            decisionDate = "2026-12-08",
            generatedAt = "2026-12-08 16:00:00+08:00",
            generatedEpochMs = 1_796_716_800_000L,
            dataAsOf = "2026-12-08 15:00:00+08:00",
            action = action,
            summary = "测试决策",
            referencePrice = 10.50,
            entryPlan = DecisionEntryPlan(type = EntryPlanType.NEXT_SESSION_OPEN),
            dataSufficiency = DataSufficiency.MEDIUM,
            dataStatus = DataQualityStatus.NORMAL,
            confidenceLabel = ConfidenceLabel.MEDIUM,
            confidenceExplanation = "测试",
            modelId = "deepseek-flash",
            promptVersion = "p1",
            indicatorVersion = "i1",
            toolSchemaVersion = "t1",
            strategyVersion = "s1",
            inputSnapshotId = "snap1",
            rawOutputJson = "{}",
            validationStatus = DecisionValidationStatus.VALID,
            triggerType = AnalysisTriggerType.USER_MANUAL
        )
}
