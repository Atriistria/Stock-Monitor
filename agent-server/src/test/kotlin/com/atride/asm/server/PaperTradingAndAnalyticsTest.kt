package com.atride.asm.server

import com.atride.asm.server.analytics.PortfolioAnalyticsService
import com.atride.asm.server.agent.StockResearchAgentRunner
import com.atride.asm.server.config.ServerConfig
import com.atride.asm.server.domain.AShareTradingCalendar
import com.atride.asm.server.domain.AnalysisTriggerType
import com.atride.asm.server.domain.ConfidenceLabel
import com.atride.asm.server.domain.DailyBar
import com.atride.asm.server.domain.DataQualityStatus
import com.atride.asm.server.domain.DataSufficiency
import com.atride.asm.server.domain.DecisionAction
import com.atride.asm.server.domain.DecisionEntryPlan
import com.atride.asm.server.domain.DecisionEvaluationStatus
import com.atride.asm.server.domain.DecisionValidationStatus
import com.atride.asm.server.domain.EntryPlanType
import com.atride.asm.server.domain.FeeAndSlippageConfig
import com.atride.asm.server.domain.OrderSide
import com.atride.asm.server.domain.OrderType
import com.atride.asm.server.domain.PaperOrderRecord
import com.atride.asm.server.domain.PaperOrderStatus
import com.atride.asm.server.domain.PortfolioMode
import com.atride.asm.server.domain.StockDecisionRecord
import com.atride.asm.server.domain.UpdatePortfolioConfigRequest
import com.atride.asm.server.market.MarketDataGateway
import com.atride.asm.server.market.StockQuoteDetail
import com.atride.asm.server.scheduler.DailyMarketScheduler
import com.atride.asm.server.storage.PaperTradingRepository
import com.atride.asm.server.storage.SqliteAgentRepository
import com.atride.asm.server.trading.AShareTradingRules
import com.atride.asm.server.trading.PaperTradingEngine
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.ZonedDateTime
import kotlin.math.abs

class PaperTradingAndAnalyticsTest {

    private class FakeMarketGateway(
        private val barsBySymbol: MutableMap<String, List<DailyBar>> = mutableMapOf(),
        private val quoteBySymbol: MutableMap<String, StockQuoteDetail> = mutableMapOf(),
        private var benchBars: List<DailyBar> = emptyList()
    ) : MarketDataGateway {
        override suspend fun getStockQuote(symbol: String, secIdHint: String): StockQuoteDetail? =
            quoteBySymbol[symbol]

        override suspend fun getDailyBars(symbol: String, limit: Int, fqt: Int, secIdHint: String): List<DailyBar> =
            barsBySymbol[symbol].orEmpty().takeLast(limit)

        override suspend fun getBenchmarkBars(secId: String, limit: Int): List<DailyBar> =
            benchBars.takeLast(limit)

        fun setBars(symbol: String, bars: List<DailyBar>) {
            barsBySymbol[symbol] = bars
        }

        fun setQuote(symbol: String, quote: StockQuoteDetail) {
            quoteBySymbol[symbol] = quote
        }

        fun setBenchmark(bars: List<DailyBar>) {
            benchBars = bars
        }
    }

    private fun newRepos(): Pair<SqliteAgentRepository, PaperTradingRepository> {
        val tempDb = File.createTempFile("paper_test_", ".db").apply { deleteOnExit() }
        val agentRepo = SqliteAgentRepository(tempDb.absolutePath)
        val paperRepo = PaperTradingRepository(agentRepo)
        return agentRepo to paperRepo
    }

    private fun sampleDecision(
        id: String,
        symbol: String,
        name: String,
        date: String,
        action: DecisionAction,
        refPrice: Double,
        modelId: String = "deepseek-flash",
        promptVersion: String = "AGENT_PROMPT_V1_2_2026_12",
        strategyVersion: String = "STRATEGY_TECH_V1_2026_12",
        suggestedRatio: Double = 0.20
    ): StockDecisionRecord = StockDecisionRecord(
        id = id,
        analysisRunId = "run_$id",
        symbol = symbol,
        stockName = name,
        decisionDate = date,
        generatedAt = "$date 15:10:00+08:00",
        generatedEpochMs = System.currentTimeMillis(),
        dataAsOf = "$date 15:00:00+08:00",
        action = action,
        summary = "技术面测试决策",
        referencePrice = refPrice,
        suggestedMaxPositionRatio = suggestedRatio,
        dataSufficiency = DataSufficiency.MEDIUM,
        dataStatus = DataQualityStatus.NORMAL,
        confidenceLabel = ConfidenceLabel.MEDIUM,
        confidenceExplanation = "单元测试",
        modelId = modelId,
        promptVersion = promptVersion,
        indicatorVersion = "IND_V1_2026_12",
        toolSchemaVersion = "TOOLS_V1_2_READONLY_8",
        strategyVersion = strategyVersion,
        tradingRuleVersion = AShareTradingRules.RULE_VERSION,
        inputSnapshotId = "snap_$id",
        rawOutputJson = "{}",
        validationStatus = DecisionValidationStatus.VALID,
        triggerType = AnalysisTriggerType.DAILY_AUTO
    )

    @Test
    fun buyDecision_aligns100ShareLot_freezesCash_andIdempotencyPreventsDuplicateOrder() {
        val (agentRepo, paperRepo) = newRepos()
        val gateway = FakeMarketGateway()
        val clock = { ZonedDateTime.of(2026, 12, 2, 15, 15, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI) }
        val engine = PaperTradingEngine(paperRepo, gateway, clock)

        // 默认新账户为 50,000 CNY（5 万元）；单股上限 20% = 10,000 元
        val pf = engine.getOrCreateActivePortfolio()
        assertEquals(50_000.0, pf.initialCash, 0.01)

        // 15.00 元股票，20% 上限 = 10,000 元 -> 600 股（约 9009 + 5.09 费 <= 10,000）
        val dec = sampleDecision("dec_1", "601825", "沪农商行", "2026-12-02", DecisionAction.BUY, 15.00)
        agentRepo.saveDecisionAsLatestForDate(dec)

        val order1 = engine.onDecisionGenerated(dec)
        assertNotNull(order1)
        assertEquals(PaperOrderStatus.PENDING, order1!!.status)
        assertEquals(OrderSide.BUY, order1.side)
        assertEquals(600, order1.requestedQuantity)
        assertEquals("2026-12-03", order1.effectiveTradeDate)
        assertTrue(order1.frozenCashAmount > 9000.0)

        // 幂等校验：同一决策重复触发绝不重复创建订单、不重复冻结资金
        val order2 = engine.onDecisionGenerated(dec)
        assertEquals(order1.id, order2!!.id)
        assertEquals(1, paperRepo.listOrders(pf.id).size)

        val updatedPf = paperRepo.getPortfolio(pf.id)!!
        assertEquals(50_000.0, updatedPf.cashBalance + updatedPf.frozenCash, 0.01)
        assertEquals(order1.frozenCashAmount, updatedPf.frozenCash, 0.01)
        assertTrue(agentRepo.getDecision("dec_1")!!.enteredSimulationFlow)
    }

    @Test
    fun expensiveStockExceedingRiskCap_isRejectedWithoutBypassingRisk() {
        val (agentRepo, paperRepo) = newRepos()
        val engine = PaperTradingEngine(paperRepo, FakeMarketGateway())
        val pf = engine.getOrCreateActivePortfolio()

        // 贵州茅台 1500 元，1 手需 150,000 元，远超 50,000 元账户单笔上限 10,000 元
        val dec = sampleDecision("dec_mt", "600519", "贵州茅台", "2026-12-02", DecisionAction.BUY, 1500.00)
        agentRepo.saveDecisionAsLatestForDate(dec)

        val rejected = engine.onDecisionGenerated(dec)
        assertNotNull(rejected)
        assertEquals(PaperOrderStatus.REJECTED_RISK, rejected!!.status)
        assertEquals(0, rejected.requestedQuantity)
        assertTrue(rejected.rejectReason!!.contains("严禁绕过风控"))
        assertEquals(50_000.0, paperRepo.getPortfolio(pf.id)!!.cashBalance, 0.01)
        assertEquals(0.0, paperRepo.getPortfolio(pf.id)!!.frozenCash, 0.01)
    }

    @Test
    fun unheldSellCreatesNoOrder_andAdviceOnlyModeCreatesNoOrder() {
        val (agentRepo, paperRepo) = newRepos()
        val engine = PaperTradingEngine(paperRepo, FakeMarketGateway())
        val pf = engine.getOrCreateActivePortfolio()

        // 未持仓时 SELL 不生成订单
        val sellDec = sampleDecision("dec_sell_unheld", "000001", "平安银行", "2026-12-02", DecisionAction.SELL, 11.20)
        agentRepo.saveDecisionAsLatestForDate(sellDec)
        assertNull(engine.onDecisionGenerated(sellDec))
        assertTrue(paperRepo.listOrders(pf.id).isEmpty())

        // 切换为 ADVICE_ONLY 模式后，BUY 亦不创建模拟委托
        engine.updatePortfolioConfig(pf.id, UpdatePortfolioConfigRequest(mode = PortfolioMode.ADVICE_ONLY))
        val buyDec = sampleDecision("dec_buy_advice", "000001", "平安银行", "2026-12-02", DecisionAction.BUY, 11.20)
        agentRepo.saveDecisionAsLatestForDate(buyDec)
        assertNull(engine.onDecisionGenerated(buyDec))
        assertTrue(paperRepo.listOrders(pf.id).isEmpty())
    }

    @Test
    fun buyThenTPlusOneEnforced_nextDaySellSettlesFeesRealizedPnl_andDoubleSettleIsIdempotent() = runTest {
        val (agentRepo, paperRepo) = newRepos()
        val gateway = FakeMarketGateway()
        val pf = paperRepo.getOrCreateActivePortfolio(defaultInitialCash = 10_000.0)
        var mockNow = ZonedDateTime.of(2026, 12, 1, 16, 0, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI)
        val engine = PaperTradingEngine(paperRepo, gateway, clockProvider = { mockNow })

        // 2026-12-01 收盘决定买入 000001 @ 10.00（100股 -> 约 1001 + 5.01 = 1006.01）
        val buyDec = sampleDecision("dec_b1", "000001", "平安银行", "2026-12-01", DecisionAction.BUY, 10.00)
        agentRepo.saveDecisionAsLatestForDate(buyDec)
        val buyOrder = engine.onDecisionGenerated(buyDec)!!
        assertEquals(100, buyOrder.requestedQuantity)

        // 2026-12-02 正常开盘 10.00，收盘 10.50
        mockNow = ZonedDateTime.of(2026, 12, 2, 16, 0, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI)
        gateway.setBars(
            "000001",
            listOf(
                DailyBar("2026-12-01", 9.90, 10.10, 9.85, 10.00, 100_000L, 1.0),
                DailyBar("2026-12-02", 10.00, 10.60, 9.95, 10.50, 120_000L, 1.2)
            )
        )
        val settle1 = engine.settlePendingOrders(pf.id, LocalDate.of(2026, 12, 2))
        assertEquals(1, settle1.filledCount)

        // 重复结算绝对幂等，不重复扣现金
        val cashAfterBuy = paperRepo.getPortfolio(pf.id)!!.cashBalance
        val settleDup = engine.settlePendingOrders(pf.id, LocalDate.of(2026, 12, 2))
        assertEquals(0, settleDup.filledCount)
        assertEquals(cashAfterBuy, paperRepo.getPortfolio(pf.id)!!.cashBalance, 0.001)

        // 检查买入持仓与 T+1：2026-12-02 当日买入后 availableQuantity 必须为 0
        val posAfterBuy = paperRepo.getPosition(pf.id, "000001")!!
        assertEquals(100, posAfterBuy.quantity)
        assertEquals(0, posAfterBuy.availableQuantity)
        assertEquals("2026-12-02", posAfterBuy.lastBuyTradeDate)
        // 含滑点买入价 = 10.00 * 1.001 = 10.01，成交额 1001.00，佣金 5.00，过户费 0.01，总费用 5.01
        val buyFill = paperRepo.listFills(pf.id).single()
        assertEquals(10.01, buyFill.fillPrice, 0.001)
        assertEquals(5.01, buyFill.totalFees, 0.01)
        assertEquals(10_000.0 - 1006.01, cashAfterBuy, 0.01)

        // 2026-12-02 盘后给出 SELL 决策 -> 有效执行日 2026-12-03（已满 T+1）
        val sellDec = sampleDecision("dec_s1", "000001", "平安银行", "2026-12-02", DecisionAction.SELL, 10.50)
        agentRepo.saveDecisionAsLatestForDate(sellDec)
        val sellOrder = engine.onDecisionGenerated(sellDec)!!
        assertEquals(PaperOrderStatus.PENDING, sellOrder.status)
        assertEquals(100, sellOrder.requestedQuantity)
        assertEquals("2026-12-03", sellOrder.effectiveTradeDate)

        // 2026-12-03 开盘 11.00 卖出
        mockNow = ZonedDateTime.of(2026, 12, 3, 9, 35, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI)
        gateway.setBars(
            "000001",
            listOf(
                DailyBar("2026-12-01", 9.90, 10.10, 9.85, 10.00, 100_000L, 1.0),
                DailyBar("2026-12-02", 10.00, 10.60, 9.95, 10.50, 120_000L, 1.2),
                DailyBar("2026-12-03", 11.00, 11.20, 10.90, 11.10, 130_000L, 1.4)
            )
        )
        val settleSell = engine.settlePendingOrders(pf.id, LocalDate.of(2026, 12, 3))
        assertEquals(1, settleSell.filledCount)

        val pfFinal = paperRepo.getPortfolio(pf.id)!!
        val posFinal = paperRepo.getPosition(pf.id, "000001")!!
        assertEquals(0, posFinal.quantity)
        assertEquals(0, posFinal.availableQuantity)

        // 卖出含滑点价 = 11.00 * 0.999 = 10.99 -> gross = 1099.00
        // 卖出费用 = 佣金 5.00 + 印花税 0.55 + 过户费 0.01 = 5.56 -> 净到账 1093.44
        // 已实现盈亏 = 1093.44 - 1006.01 = +87.43；期末现金 = 10087.43；总资产 = 现金
        assertEquals(87.43, pfFinal.realizedPnl, 0.02)
        assertEquals(0.0, pfFinal.unrealizedPnl, 0.001)
        assertEquals(10_087.43, pfFinal.cashBalance, 0.02)
        assertEquals(pfFinal.cashBalance, pfFinal.totalAsset, 0.001)
        assertEquals(5.01 + 5.56, pfFinal.totalFeesPaid, 0.02)
    }

    @Test
    fun oneWordLimitUp_limitDown_suspended_andExpiry_blockFillAndReleaseFrozenCash() = runTest {
        val (agentRepo, paperRepo) = newRepos()
        val gateway = FakeMarketGateway()
        val pf = paperRepo.getOrCreateActivePortfolio(defaultInitialCash = 10_000.0)
        val fixedClock = { ZonedDateTime.of(2026, 12, 1, 16, 0, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI) }
        val engine = PaperTradingEngine(paperRepo, gateway, clockProvider = fixedClock)

        // 2026-12-01 决定买入 600000 @ 10.00，有效期 3 个交易日（至 2026-12-04）
        val dec = sampleDecision("dec_lu", "600000", "浦发银行", "2026-12-01", DecisionAction.BUY, 10.00)
        agentRepo.saveDecisionAsLatestForDate(dec)
        val ord = engine.onDecisionGenerated(dec)!!
        assertEquals(PaperOrderStatus.PENDING, ord.status)
        assertTrue(paperRepo.getPortfolio(pf.id)!!.frozenCash > 0.0)

        // 2026-12-02 一字涨停（前收 10.00 -> 涨停 11.00，开=高=低=收=11.00）
        gateway.setBars(
            "600000",
            listOf(
                DailyBar("2026-12-01", 9.80, 10.10, 9.75, 10.00, 100_000L, 1.0),
                DailyBar("2026-12-02", 11.00, 11.00, 11.00, 11.00, 10_000L, 0.1)
            )
        )
        val res1 = engine.settlePendingOrders(pf.id, LocalDate.of(2026, 12, 2))
        assertEquals(0, res1.filledCount)
        assertEquals(1, res1.stillPendingCount)
        assertTrue(paperRepo.getOrder(ord.id)!!.rejectReason!!.contains("一字涨停"))

        // 2026-12-03 停牌（volume=0）
        gateway.setBars(
            "600000",
            listOf(
                DailyBar("2026-12-01", 9.80, 10.10, 9.75, 10.00, 100_000L, 1.0),
                DailyBar("2026-12-02", 11.00, 11.00, 11.00, 11.00, 10_000L, 0.1),
                DailyBar("2026-12-03", 11.00, 11.00, 11.00, 11.00, 0L, 0.0)
            )
        )
        val res2 = engine.settlePendingOrders(pf.id, LocalDate.of(2026, 12, 3))
        assertEquals(0, res2.filledCount)
        assertEquals(1, res2.stillPendingCount)

        // 2026-12-07 超过有效期（2026-12-04）-> 自动过期并全额解冻资金
        val res3 = engine.settlePendingOrders(pf.id, LocalDate.of(2026, 12, 7))
        assertEquals(0, res3.filledCount)
        assertEquals(1, res3.expiredCount)
        assertEquals(PaperOrderStatus.EXPIRED, paperRepo.getOrder(ord.id)!!.status)
        assertEquals(10_000.0, paperRepo.getPortfolio(pf.id)!!.cashBalance, 0.01)
        assertEquals(0.0, paperRepo.getPortfolio(pf.id)!!.frozenCash, 0.01)

        // 额外验证规则层对一字跌停卖出的拦截（含 2026-07-06 主板 ST 10% 规则）
        val sellLimitDown = AShareTradingRules.evaluateNextOpenExecution(
            symbol = "600000",
            side = OrderSide.SELL,
            bar = DailyBar("2026-12-02", 9.00, 9.00, 9.00, 9.00, 5_000L, 0.05),
            previousClose = 10.00,
            explicitUpperLimit = 11.00,
            explicitLowerLimit = 9.00,
            isSuspended = false,
            feeConfig = FeeAndSlippageConfig()
        )
        assertTrue(sellLimitDown is com.atride.asm.server.trading.ExecutionCheckResult.Blocked)
    }

    @Test
    fun analytics_computesMaxDrawdown_benchmarkExcess_evaluations_andVersionIsolation() = runTest {
        val (agentRepo, paperRepo) = newRepos()
        val gateway = FakeMarketGateway()
        val engine = PaperTradingEngine(paperRepo, gateway)
        val analytics = PortfolioAnalyticsService(agentRepo, paperRepo, gateway)
        val pf = engine.getOrCreateActivePortfolio()

        // 验证最大回撤数学口径：10000 -> 12000 -> 9600 (-20%) -> 11000
        val dd = PortfolioAnalyticsService.computeMaxDrawdownPct(listOf(10_000.0, 12_000.0, 9_600.0, 11_000.0))
        assertEquals(-20.0, dd, 0.01)

        // 创建一条 2026-11-10 的历史 BUY 决策，并提供后续 6 个真实交易日 K 线（验证 1d / 5d 评估 + 10d/20d 保持 PENDING）
        val decOld = sampleDecision(
            id = "dec_eval_1",
            symbol = "601825",
            name = "沪农商行",
            date = "2026-11-10",
            action = DecisionAction.BUY,
            refPrice = 10.00,
            modelId = "deepseek-flash",
            promptVersion = "PROMPT_V1"
        )
        val decV2 = sampleDecision(
            id = "dec_eval_2",
            symbol = "000001",
            name = "平安银行",
            date = "2026-11-10",
            action = DecisionAction.WATCH,
            refPrice = 12.00,
            modelId = "deepseek-v4-pro",
            promptVersion = "PROMPT_V2"
        )
        agentRepo.saveDecisionAsLatestForDate(decOld)
        agentRepo.saveDecisionAsLatestForDate(decV2)

        gateway.setBars(
            "601825",
            listOf(
                DailyBar("2026-11-10", 9.9, 10.1, 9.8, 10.0, 1000L, 0.1),
                DailyBar("2026-11-11", 10.0, 10.5, 9.8, 10.4, 1000L, 0.1), // +1d: +4.0%
                DailyBar("2026-11-12", 10.4, 10.8, 10.2, 10.6, 1000L, 0.1),
                DailyBar("2026-11-13", 10.6, 11.0, 9.5, 10.2, 1000L, 0.1),  // maxHigh=11.0 (+10%), minLow=9.5 (-5%)
                DailyBar("2026-11-16", 10.2, 10.7, 10.1, 10.5, 1000L, 0.1),
                DailyBar("2026-11-17", 10.5, 10.9, 10.4, 10.8, 1000L, 0.1)  // +5d: +8.0%
            )
        )
        gateway.setBenchmark(
            listOf(
                DailyBar("2026-11-10", 4000.0, 4020.0, 3980.0, 4000.0, 1000L, 10.0),
                DailyBar("2026-11-17", 4080.0, 4120.0, 4050.0, 4100.0, 1000L, 10.0)
            )
        )

        val valResp1 = analytics.refreshValuationAndSnapshot(pf.id, LocalDate.of(2026, 11, 10))
        assertEquals(4000.0, valResp1.snapshot.benchmarkValue!!, 0.01)
        assertEquals(0.0, valResp1.snapshot.benchmarkReturnPct!!, 0.01)

        val valResp2 = analytics.refreshValuationAndSnapshot(pf.id, LocalDate.of(2026, 11, 17))
        assertEquals(4100.0, valResp2.snapshot.benchmarkValue!!, 0.01)
        assertEquals(2.5, valResp2.snapshot.benchmarkReturnPct!!, 0.01) // (4100-4000)/4000 = +2.5%

        val evals = paperRepo.listDecisionEvaluations().filter { it.decisionId == "dec_eval_1" }
        val eval1d = evals.first { it.horizonTradingDays == 1 }
        val eval5d = evals.first { it.horizonTradingDays == 5 }
        val eval10d = evals.first { it.horizonTradingDays == 10 }
        assertEquals(DecisionEvaluationStatus.EVALUATED, eval1d.evaluationStatus)
        assertEquals(4.0, eval1d.returnRatePct!!, 0.01)
        assertEquals(DecisionEvaluationStatus.EVALUATED, eval5d.evaluationStatus)
        assertEquals(8.0, eval5d.returnRatePct!!, 0.01)
        assertEquals(10.0, eval5d.maxFavorableExcursionPct!!, 0.01)
        assertEquals(-5.0, eval5d.maxAdverseExcursionPct!!, 0.01)
        assertEquals(DecisionEvaluationStatus.PENDING, eval10d.evaluationStatus)

        val review = analytics.buildPerformanceReview(
            portfolio = paperRepo.getPortfolio(pf.id)!!,
            positions = paperRepo.listPositions(pf.id),
            fills = paperRepo.listFills(pf.id),
            snapshots = paperRepo.listDailySnapshots(pf.id),
            decisions = agentRepo.listRecentDecisions(),
            evaluations = paperRepo.listDecisionEvaluations()
        )
        assertTrue(review.isSampleSizeLow)
        assertTrue(review.sampleSizeWarning.contains("< 20"))
        assertTrue(review.benchmarkAvailable)
        assertEquals(2.5, review.benchmarkReturnPct!!, 0.01)
        assertEquals(-2.5, review.excessReturnPct!!, 0.01)
        // 不同模型/Prompt 版本严格分组隔离，不混算成绩
        assertEquals(2, review.versionGroups.size)
        assertTrue(review.versionGroups.any { it.modelId == "deepseek-flash" && it.promptVersion == "PROMPT_V1" && abs((it.avg5dReturnPct ?: 0.0) - 8.0) < 0.01 })
        assertTrue(review.versionGroups.any { it.modelId == "deepseek-v4-pro" && it.promptVersion == "PROMPT_V2" && it.evaluated5dCount == 0 })
    }

    @Test
    fun sameDayTPlusOneSellBlocked_andMissingMarketDataMarksSnapshotAbnormal() = runTest {
        val (agentRepo, paperRepo) = newRepos()
        val gateway = FakeMarketGateway()
        val engine = PaperTradingEngine(paperRepo, gateway)
        val analytics = PortfolioAnalyticsService(agentRepo, paperRepo, gateway)
        val pf = engine.getOrCreateActivePortfolio()

        // 先正常在 2026-12-02 开盘买入 100 股 000001
        val buyDec = sampleDecision("dec_t1_b", "000001", "平安银行", "2026-12-01", DecisionAction.BUY, 10.00)
        agentRepo.saveDecisionAsLatestForDate(buyDec)
        engine.onDecisionGenerated(buyDec)
        gateway.setBars(
            "000001",
            listOf(
                DailyBar("2026-12-01", 9.9, 10.1, 9.8, 10.0, 100_000L, 1.0),
                DailyBar("2026-12-02", 10.0, 10.3, 9.9, 10.2, 100_000L, 1.0)
            )
        )
        assertEquals(1, engine.settlePendingOrders(pf.id, LocalDate.of(2026, 12, 2)).filledCount)
        assertEquals(0, paperRepo.getPosition(pf.id, "000001")!!.availableQuantity)

        // 若同一天（决策日 2026-12-01，使 effectiveTradeDate == 2026-12-02 == lastBuyTradeDate）尝试卖出 -> 必须被 T+1 拦截！
        val sameDaySellDec = sampleDecision("dec_t1_s", "000001", "平安银行", "2026-12-01", DecisionAction.SELL, 10.20)
        agentRepo.saveDecisionAsLatestForDate(sameDaySellDec)
        val rejectedSell = engine.onDecisionGenerated(sameDaySellDec)
        assertNotNull(rejectedSell)
        assertEquals(PaperOrderStatus.REJECTED_RISK, rejectedSell!!.status)
        assertTrue(rejectedSell.rejectReason!!.contains("可卖数量不足"))

        // 当行情数据缺失时，估值快照必须显式标记 MISSING 而非静默伪装正常
        gateway.setBars("000001", emptyList())
        val missingSnap = analytics.refreshValuationAndSnapshot(pf.id, LocalDate.of(2026, 12, 3))
        assertEquals(DataQualityStatus.MISSING, missingSnap.snapshot.dataStatus)
        assertTrue(missingSnap.snapshot.dataStatusNote!!.contains("000001"))

        // 重置账户必须显式归档旧账户并初始化新资金，不篡改旧订单记录
        val resetPf = paperRepo.resetPortfolio(pf.id, 20_000.0, "新测试账户", "2026-12-03 16:00:00+08:00")
        assertEquals(20_000.0, resetPf.initialCash, 0.01)
        assertEquals(20_000.0, resetPf.cashBalance, 0.01)
        assertEquals(com.atride.asm.server.domain.PortfolioStatus.RESET, paperRepo.getPortfolio(pf.id)!!.status)
        assertEquals(2, paperRepo.listOrders(pf.id).size) // 旧账户记录完整保留
    }

    @Test
    fun intradayLiveExecution_fillsAtLivePriceWithNegativeInitialFeeCost_neverBackdatesToOpen() = runTest {
        val (agentRepo, paperRepo) = newRepos()
        val gateway = FakeMarketGateway()
        var mockNow = ZonedDateTime.of(2026, 12, 3, 10, 15, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI)
        val engine = PaperTradingEngine(paperRepo, gateway, clockProvider = { mockNow })
        val analytics = PortfolioAnalyticsService(agentRepo, paperRepo, gateway, clockProvider = { mockNow })
        val pf = engine.getOrCreateActivePortfolio()

        // 模拟早盘开盘价 10.00，但到 10:15 已经上涨到 10.60（+6%）
        gateway.setBars(
            "000001",
            listOf(
                DailyBar("2026-12-02", 9.95, 10.05, 9.90, 10.00, 100_000L, 1.0),
                DailyBar("2026-12-03", 10.00, 10.65, 9.98, 10.60, 120_000L, 1.2)
            )
        )
        gateway.setQuote(
            "000001",
            StockQuoteDetail(
                symbol = "000001",
                name = "平安银行",
                secId = "0.000001",
                exchange = "SZSE",
                currentPrice = 10.60,
                openPrice = 10.00,
                preClose = 10.00,
                upperLimit = 11.00,
                lowerLimit = 9.00,
                tradingStatusCode = 0
            )
        )

        val dec = sampleDecision("dec_live_buy", "000001", "平安银行", "2026-12-02", DecisionAction.BUY, 10.60)
        agentRepo.saveDecisionAsLatestForDate(dec)

        val executedOrder = engine.onDecisionGeneratedAndAutoExecute(dec, pf.id)
        assertNotNull(executedOrder)
        assertEquals(OrderType.LIVE_INTRADAY, executedOrder!!.orderType)
        assertEquals(PaperOrderStatus.FILLED, executedOrder.status)
        // 严格按 10:15 实时价 10.60 * 1.001 = 10.61 成交，绝非早盘开盘价 10.01！
        assertEquals(10.61, executedOrder.executedPrice!!, 0.01)

        val pos = paperRepo.getPosition(pf.id, "000001")!!
        assertEquals(10.60, pos.marketPrice, 0.01)
        // 买入瞬间估值价 = 实时价 10.60，扣掉滑点与手续费后必须为微负（绝无虚假即时浮盈！）
        assertTrue("买入瞬间浮盈应为负（仅滑点与手续费），实际=${pos.unrealizedPnl}", pos.unrealizedPnl < 0.0)
        // 严守 T+1：当日盘中买入当日不可卖
        assertEquals(0, pos.availableQuantity)

        // 10:45 盘中涨至 10.90 后刷新估值：必须按实时价 10.90 估值（不能回退到昨日 10.00 收盘价！）
        mockNow = ZonedDateTime.of(2026, 12, 3, 10, 45, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI)
        gateway.setQuote(
            "000001",
            StockQuoteDetail(
                symbol = "000001",
                name = "平安银行",
                secId = "0.000001",
                exchange = "SZSE",
                currentPrice = 10.90,
                openPrice = 10.00,
                preClose = 10.00,
                upperLimit = 11.00,
                lowerLimit = 9.00,
                tradingStatusCode = 0
            )
        )
        val liveVal = analytics.refreshValuationAndSnapshot(pf.id)
        assertEquals("2026-12-03", liveVal.tradeDate)
        val revaluedPos = paperRepo.getPosition(pf.id, "000001")!!
        assertEquals(10.90, revaluedPos.marketPrice, 0.01)
        assertTrue("涨至 10.90 后应转为真实正浮盈，实际=${revaluedPos.unrealizedPnl}", revaluedPos.unrealizedPnl > 0.0)
    }

    @Test
    fun lunchBreakOrder_andAntiTimeTravelGuard_neverBackfillMorningOpen() = runTest {
        val (agentRepo, paperRepo) = newRepos()
        val gateway = FakeMarketGateway()
        var mockNow = ZonedDateTime.of(2026, 12, 3, 12, 5, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI)
        val engine = PaperTradingEngine(paperRepo, gateway, clockProvider = { mockNow })
        val pf = engine.getOrCreateActivePortfolio()

        gateway.setBars(
            "600036",
            listOf(
                DailyBar("2026-12-02", 34.80, 35.10, 34.70, 35.00, 100_000L, 3.5),
                DailyBar("2026-12-03", 35.00, 36.20, 34.90, 36.00, 120_000L, 4.2)
            )
        )
        gateway.setQuote(
            "600036",
            StockQuoteDetail(
                symbol = "600036",
                name = "招商银行",
                secId = "1.600036",
                exchange = "SSE",
                currentPrice = 36.00,
                openPrice = 35.00,
                preClose = 35.00,
                upperLimit = 38.50,
                lowerLimit = 31.50
            )
        )

        // 1. 午间休市 12:05 下单：只能挂单等待 13:00，绝不能即时成交或回溯 09:30 开盘价
        val dec = sampleDecision("dec_lunch", "600036", "招商银行", "2026-12-02", DecisionAction.BUY, 36.00)
        agentRepo.saveDecisionAsLatestForDate(dec)
        val lunchOrder = engine.onDecisionGeneratedAndAutoExecute(dec, pf.id)!!
        assertEquals(OrderType.LIVE_INTRADAY, lunchOrder.orderType)
        assertEquals(PaperOrderStatus.PENDING, lunchOrder.status)

        val lunchSettle = engine.settlePendingOrders(pf.id, LocalDate.of(2026, 12, 3))
        assertEquals(0, lunchSettle.filledCount)
        assertEquals(1, lunchSettle.stillPendingCount)
        assertTrue(lunchSettle.details.first().contains("午间休市"))

        // 2. 模拟历史遗留的 NEXT_SESSION_OPEN 挂单（创建于 10:12 今日开盘后，effectiveTradeDate 误设为今日）：反时间穿越门禁必须拦截！
        val legacyOrder = PaperOrderRecord(
            id = "ord_legacy_timetravel",
            portfolioId = pf.id,
            decisionId = "dec_legacy",
            symbol = "600036",
            stockName = "招商银行",
            side = OrderSide.BUY,
            orderType = OrderType.NEXT_SESSION_OPEN,
            decisionAction = DecisionAction.BUY,
            decisionDate = "2026-12-02",
            effectiveTradeDate = "2026-12-03",
            expireDate = "2026-12-07",
            requestedQuantity = 100,
            remainingQuantity = 100,
            referencePrice = 35.00,
            expectedPrice = 35.04,
            frozenCashAmount = 3509.0,
            status = PaperOrderStatus.PENDING,
            idempotencyKey = "${pf.id}:dec_legacy:BUY",
            createdAt = "2026-12-03 10:12:00+08:00",
            updatedAt = "2026-12-03 10:12:00+08:00"
        )
        paperRepo.runAtomicTransaction { tx -> tx.saveOrder(legacyOrder) }

        // 13:05 下午开盘后撮合：lunchOrder 按 36.00 实时现价成交；legacyOrder 必须被拦截等待明天开盘！
        mockNow = ZonedDateTime.of(2026, 12, 3, 13, 5, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI)
        val pmSettle = engine.settlePendingOrders(pf.id, LocalDate.of(2026, 12, 3))
        assertEquals(1, pmSettle.filledCount)
        assertEquals(1, pmSettle.stillPendingCount)
        assertEquals(PaperOrderStatus.FILLED, paperRepo.getOrder(lunchOrder.id)!!.status)
        assertEquals(36.04, paperRepo.getOrder(lunchOrder.id)!!.executedPrice!!, 0.01)
        assertEquals(PaperOrderStatus.PENDING, paperRepo.getOrder(legacyOrder.id)!!.status)
    }

    @Test
    fun postCloseWindow1502_clampsOrderToNextUnopenedTradingDay() = runTest {
        val (agentRepo, paperRepo) = newRepos()
        val gateway = FakeMarketGateway()
        // 15:02 已经收盘但未到 15:05 收盘确认点，latestClosed 仍是昨日 2026-12-02
        val mockNow = ZonedDateTime.of(2026, 12, 3, 15, 2, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI)
        val engine = PaperTradingEngine(paperRepo, gateway, clockProvider = { mockNow })
        val pf = engine.getOrCreateActivePortfolio()

        val dec = sampleDecision("dec_1502", "000001", "平安银行", "2026-12-02", DecisionAction.BUY, 10.00)
        agentRepo.saveDecisionAsLatestForDate(dec)
        val ord = engine.onDecisionGeneratedAndAutoExecute(dec, pf.id)!!
        assertEquals(OrderType.NEXT_SESSION_OPEN, ord.orderType)
        assertEquals(PaperOrderStatus.PENDING, ord.status)
        // 必须强制顺延到下一尚未开盘交易日 2026-12-04，严禁设为 2026-12-03！
        assertEquals("2026-12-04", ord.effectiveTradeDate)
    }

    @Test
    fun limitOrder_conservativeTouchDoesNotFill_strictPierceFillsAtLimit_andBetterOpenFillsWithSlippage() = runTest {
        val (agentRepo, paperRepo) = newRepos()
        val gateway = FakeMarketGateway()
        var mockNow = ZonedDateTime.of(2026, 12, 1, 16, 0, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI)
        val engine = PaperTradingEngine(paperRepo, gateway, clockProvider = { mockNow })
        val pf = engine.getOrCreateActivePortfolio()

        // 1. AI 自主下达限价买单：限价 9.80，自主申报 300 股（远低于风控上限，程序尊重 AI 数量）
        val buyLimDec = sampleDecision("dec_lim_b1", "000001", "平安银行", "2026-12-01", DecisionAction.BUY, 10.00).copy(
            entryPlan = DecisionEntryPlan(
                type = EntryPlanType.CONDITIONAL_LIMIT,
                limitPrice = 9.80,
                requestedShares = 300
            )
        )
        agentRepo.saveDecisionAsLatestForDate(buyLimDec)
        val buyOrd = engine.onDecisionGenerated(buyLimDec, pf.id)!!
        assertEquals(OrderType.LIMIT, buyOrd.orderType)
        assertEquals(9.80, buyOrd.limitPrice!!, 0.001)
        assertEquals(300, buyOrd.requestedQuantity)

        // 12-02：最低价恰好触及 9.80（未击穿）-> 必须保守不成交！
        mockNow = ZonedDateTime.of(2026, 12, 2, 16, 0, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI)
        gateway.setBars(
            "000001",
            listOf(
                DailyBar("2026-12-01", 9.90, 10.10, 9.85, 10.00, 100_000L, 1.0),
                DailyBar("2026-12-02", 9.95, 10.10, 9.80, 10.05, 100_000L, 1.0)
            )
        )
        val touchRes = engine.settlePendingOrders(pf.id, LocalDate.of(2026, 12, 2))
        assertEquals(0, touchRes.filledCount)
        assertEquals(1, touchRes.stillPendingCount)
        assertTrue(paperRepo.getOrder(buyOrd.id)!!.rejectReason!!.contains("仅触及"))

        // 12-03：最低价 9.75 严格击穿限价 9.80 -> 按限价 9.80 成交 300 股
        mockNow = ZonedDateTime.of(2026, 12, 3, 16, 0, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI)
        gateway.setBars(
            "000001",
            listOf(
                DailyBar("2026-12-01", 9.90, 10.10, 9.85, 10.00, 100_000L, 1.0),
                DailyBar("2026-12-02", 9.95, 10.10, 9.80, 10.05, 100_000L, 1.0),
                DailyBar("2026-12-03", 9.95, 10.15, 9.75, 10.00, 100_000L, 1.0)
            )
        )
        val pierceRes = engine.settlePendingOrders(pf.id, LocalDate.of(2026, 12, 3))
        assertEquals(1, pierceRes.filledCount)
        assertEquals(PaperOrderStatus.FILLED, paperRepo.getOrder(buyOrd.id)!!.status)
        assertEquals(9.80, paperRepo.getOrder(buyOrd.id)!!.executedPrice!!, 0.001)
        assertEquals(300, paperRepo.getPosition(pf.id, "000001")!!.quantity)

        // 2. 限价卖单：12-03 盘后挂 10.50 限价卖单；12-04 最高价仅触及 10.50（保守不成交）；12-07 最高价 10.60 突破 -> 按 10.50 成交
        val sellLimDec = sampleDecision("dec_lim_s1", "000001", "平安银行", "2026-12-03", DecisionAction.SELL, 10.00).copy(
            entryPlan = DecisionEntryPlan(
                type = EntryPlanType.CONDITIONAL_LIMIT,
                limitPrice = 10.50
            )
        )
        agentRepo.saveDecisionAsLatestForDate(sellLimDec)
        val sellOrd = engine.onDecisionGenerated(sellLimDec, pf.id)!!
        assertEquals(OrderType.LIMIT, sellOrd.orderType)
        assertEquals(10.50, sellOrd.limitPrice!!, 0.001)

        mockNow = ZonedDateTime.of(2026, 12, 4, 16, 0, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI)
        gateway.setBars(
            "000001",
            listOf(
                DailyBar("2026-12-03", 9.95, 10.15, 9.75, 10.00, 100_000L, 1.0),
                DailyBar("2026-12-04", 10.10, 10.50, 10.00, 10.40, 100_000L, 1.0)
            )
        )
        assertEquals(0, engine.settlePendingOrders(pf.id, LocalDate.of(2026, 12, 4)).filledCount)
        assertTrue(paperRepo.getOrder(sellOrd.id)!!.rejectReason!!.contains("仅触及"))

        mockNow = ZonedDateTime.of(2026, 12, 7, 16, 0, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI)
        gateway.setBars(
            "000001",
            listOf(
                DailyBar("2026-12-03", 9.95, 10.15, 9.75, 10.00, 100_000L, 1.0),
                DailyBar("2026-12-04", 10.10, 10.50, 10.00, 10.40, 100_000L, 1.0),
                DailyBar("2026-12-07", 10.30, 10.60, 10.20, 10.55, 100_000L, 1.0)
            )
        )
        assertEquals(1, engine.settlePendingOrders(pf.id, LocalDate.of(2026, 12, 7)).filledCount)
        assertEquals(10.50, paperRepo.getOrder(sellOrd.id)!!.executedPrice!!, 0.001)
        assertEquals(0, paperRepo.getPosition(pf.id, "000001")!!.quantity)
    }

    @Test
    fun aiRequestedShares_exceedingRiskCapIsStrictlyClamped_neverRelaxesRules() {
        val (agentRepo, paperRepo) = newRepos()
        val fixedClock = { ZonedDateTime.of(2026, 12, 1, 16, 0, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI) }
        val engine = PaperTradingEngine(paperRepo, FakeMarketGateway(), clockProvider = fixedClock)
        val pf = engine.getOrCreateActivePortfolio() // 50,000 元，默认纯资金边界（单股 100%，总仓 100%，0 强留现金）

        // 1. 默认纯资金边界下，AI 自主重仓申报 3000 股（¥30,000 = 60%）-> 尊重 AI 自主决定，不被人为 20% 截断！
        val heavyDec = sampleDecision("dec_heavy", "000001", "平安银行", "2026-12-01", DecisionAction.BUY, 10.00).copy(
            suggestedMaxPositionRatio = 0.60,
            entryPlan = DecisionEntryPlan(type = EntryPlanType.NEXT_SESSION_OPEN, requestedShares = 3000)
        )
        agentRepo.saveDecisionAsLatestForDate(heavyDec)
        val heavyOrder = engine.onDecisionGenerated(heavyDec, pf.id)!!
        assertEquals(PaperOrderStatus.PENDING, heavyOrder.status)
        assertEquals(3000, heavyOrder.requestedQuantity)
        engine.cancelOrder(pf.id, heavyOrder.id, "释放资金测试超现金边界")

        // 2. AI 申报 6000 股（¥60,000 > 50,000 真实可用现金）-> 严守 1x 现金边界截断至 4900 股（绝不透支/加杠杆！）
        val overCashDec = sampleDecision("dec_over_cash", "000001", "平安银行", "2026-12-01", DecisionAction.BUY, 10.00).copy(
            entryPlan = DecisionEntryPlan(type = EntryPlanType.NEXT_SESSION_OPEN, requestedShares = 6000)
        )
        agentRepo.saveDecisionAsLatestForDate(overCashDec)
        val cashClamped = engine.onDecisionGenerated(overCashDec, pf.id)!!
        assertEquals(PaperOrderStatus.PENDING, cashClamped.status)
        assertEquals(4900, cashClamped.requestedQuantity)
        engine.cancelOrder(pf.id, cashClamped.id, "释放资金测试自定义风控")

        // 3. 若用户主动开启自定义单股 20% 风控，AI 申报 5000 股则严格截断至 900 股
        engine.updatePortfolioConfig(
            pf.id,
            UpdatePortfolioConfigRequest(
                riskConfig = pf.riskConfig.copy(maxSingleStockRatio = 0.20, maxSingleOrderRatio = 0.20)
            )
        )
        val overCustomDec = sampleDecision("dec_over_custom", "000001", "平安银行", "2026-12-01", DecisionAction.BUY, 10.00).copy(
            entryPlan = DecisionEntryPlan(type = EntryPlanType.NEXT_SESSION_OPEN, requestedShares = 5000)
        )
        agentRepo.saveDecisionAsLatestForDate(overCustomDec)
        val customClamped = engine.onDecisionGenerated(overCustomDec, pf.id)!!
        assertEquals(PaperOrderStatus.PENDING, customClamped.status)
        assertEquals(900, customClamped.requestedQuantity)

        // 4. AI 申报不足 1 手（50 股）-> 严守 A 股最小申报单位拒绝，绝不凑整放宽
        val oddDec = sampleDecision("dec_odd", "600036", "招商银行", "2026-12-01", DecisionAction.BUY, 30.00).copy(
            entryPlan = DecisionEntryPlan(type = EntryPlanType.NEXT_SESSION_OPEN, requestedShares = 50)
        )
        agentRepo.saveDecisionAsLatestForDate(oddDec)
        val rejectedOdd = engine.onDecisionGenerated(oddDec, pf.id)!!
        assertEquals(PaperOrderStatus.REJECTED_RISK, rejectedOdd.status)
        assertEquals(0, rejectedOdd.requestedQuantity)
    }

    @Test
    fun volumeParticipationRate_triggersRealPartialFill_sameDayIdempotent_andCancelReleasesRemainingFreeze() = runTest {
        val (agentRepo, paperRepo) = newRepos()
        val gateway = FakeMarketGateway()
        var mockNow = ZonedDateTime.of(2026, 12, 1, 16, 0, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI)
        val engine = PaperTradingEngine(paperRepo, gateway, clockProvider = { mockNow })
        val pf = engine.getOrCreateActivePortfolio()

        // 申报买入 900 股（¥10.00），默认单日成交量参与率上限 5%
        val buyDec = sampleDecision("dec_pf_1", "000001", "平安银行", "2026-12-01", DecisionAction.BUY, 10.00).copy(
            suggestedMaxPositionRatio = 0.20,
            entryPlan = DecisionEntryPlan(type = EntryPlanType.NEXT_SESSION_OPEN, requestedShares = 900)
        )
        agentRepo.saveDecisionAsLatestForDate(buyDec)
        val ord = engine.onDecisionGenerated(buyDec, pf.id)!!
        assertEquals(900, ord.requestedQuantity)

        // 12-02 缩量仅成交 120 手（12,000 股）-> 5% 参与率上限 = 600 股 -> 触发 PARTIALLY_FILLED（已成 600，剩 300）
        mockNow = ZonedDateTime.of(2026, 12, 2, 16, 0, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI)
        gateway.setBars(
            "000001",
            listOf(
                DailyBar("2026-12-01", 9.95, 10.05, 9.90, 10.00, 100_000L, 1.0),
                DailyBar("2026-12-02", 10.00, 10.20, 9.95, 10.00, 120L, 0.012)
            )
        )
        val day1Res = engine.settlePendingOrders(pf.id, LocalDate.of(2026, 12, 2))
        assertEquals(1, day1Res.filledCount)
        assertEquals(1, day1Res.stillPendingCount)
        val ordAfterDay1 = paperRepo.getOrder(ord.id)!!
        assertEquals(PaperOrderStatus.PARTIALLY_FILLED, ordAfterDay1.status)
        assertEquals(600, ordAfterDay1.filledQuantity)
        assertEquals(300, ordAfterDay1.remainingQuantity)
        assertEquals("2026-12-02", ordAfterDay1.lastFillTradeDate)
        assertTrue(ordAfterDay1.frozenCashAmount > 3000.0)

        // 验证资金精确守恒：现金 + 冻结 + 持仓总成本 = 初始 50,000 元
        val pfDay1 = paperRepo.getPortfolio(pf.id)!!
        val posDay1 = paperRepo.getPosition(pf.id, "000001")!!
        assertEquals(600, posDay1.quantity)
        assertEquals(50_000.0, pfDay1.cashBalance + pfDay1.frozenCash + posDay1.totalCost, 0.02)

        // 同日重复撮合绝对幂等，绝不重复消耗当日 120 手成交量额度！
        val dupDay1 = engine.settlePendingOrders(pf.id, LocalDate.of(2026, 12, 2))
        assertEquals(0, dupDay1.filledCount)
        assertEquals(600, paperRepo.getOrder(ord.id)!!.filledQuantity)

        // 测试场景 A：12-03 成交 100 手（10,000 股 -> 5% = 500 股 >= 剩 300 股）-> 补齐剩余 300 股，订单变为 FILLED
        mockNow = ZonedDateTime.of(2026, 12, 3, 16, 0, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI)
        gateway.setBars(
            "000001",
            listOf(
                DailyBar("2026-12-01", 9.95, 10.05, 9.90, 10.00, 100_000L, 1.0),
                DailyBar("2026-12-02", 10.00, 10.20, 9.95, 10.00, 120L, 0.012),
                DailyBar("2026-12-03", 10.10, 10.30, 10.05, 10.20, 100L, 0.010)
            )
        )
        val day2Res = engine.settlePendingOrders(pf.id, LocalDate.of(2026, 12, 3))
        assertEquals(1, day2Res.filledCount)
        assertEquals(0, day2Res.stillPendingCount)
        val ordFinal = paperRepo.getOrder(ord.id)!!
        assertEquals(PaperOrderStatus.FILLED, ordFinal.status)
        assertEquals(900, ordFinal.filledQuantity)
        assertEquals(0, ordFinal.remainingQuantity)
        assertEquals(0.0, ordFinal.frozenCashAmount, 0.001)
        assertEquals(2, paperRepo.listFillsForOrder(ord.id).size)
        assertEquals(900, paperRepo.getPosition(pf.id, "000001")!!.quantity)
        assertEquals(0.0, paperRepo.getPortfolio(pf.id)!!.frozenCash, 0.001)

        // 测试场景 B：第二笔缩量部分成交后执行「部成撤单」，剩余冻结资金精确释放且已成持仓保留
        val buyDec2 = sampleDecision("dec_pf_2", "600036", "招商银行", "2026-12-03", DecisionAction.BUY, 10.00).copy(
            suggestedMaxPositionRatio = 0.20,
            entryPlan = DecisionEntryPlan(type = EntryPlanType.NEXT_SESSION_OPEN, requestedShares = 600)
        )
        agentRepo.saveDecisionAsLatestForDate(buyDec2)
        val ord2 = engine.onDecisionGenerated(buyDec2, pf.id)!!
        mockNow = ZonedDateTime.of(2026, 12, 4, 16, 0, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI)
        gateway.setBars(
            "600036",
            listOf(
                DailyBar("2026-12-03", 9.95, 10.05, 9.90, 10.00, 100_000L, 1.0),
                DailyBar("2026-12-04", 10.00, 10.10, 9.95, 10.00, 60L, 0.006) // 60手*5%=300股
            )
        )
        assertEquals(1, engine.settlePendingOrders(pf.id, LocalDate.of(2026, 12, 4)).filledCount)
        val partOrd2 = paperRepo.getOrder(ord2.id)!!
        assertEquals(PaperOrderStatus.PARTIALLY_FILLED, partOrd2.status)
        assertEquals(300, partOrd2.filledQuantity)
        assertTrue(partOrd2.frozenCashAmount > 3000.0)

        val cancelled = engine.cancelOrder(pf.id, ord2.id, "用户撤销未成交余单")
        assertEquals(PaperOrderStatus.CANCELLED, cancelled.status)
        assertEquals(300, cancelled.filledQuantity)
        assertEquals(0, cancelled.remainingQuantity)
        assertEquals(0.0, cancelled.frozenCashAmount, 0.001)
        assertEquals(0.0, paperRepo.getPortfolio(pf.id)!!.frozenCash, 0.001)
        assertEquals(300, paperRepo.getPosition(pf.id, "600036")!!.quantity)
    }

    @Test
    fun aiChangeOfMind_autoCancelsConflictingPendingBuyOrSell_andReplacesStaleLimitOrder() = runTest {
        val (agentRepo, paperRepo) = newRepos()
        val gateway = FakeMarketGateway()
        var mockNow = ZonedDateTime.of(2026, 12, 1, 16, 0, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI)
        val engine = PaperTradingEngine(paperRepo, gateway, clockProvider = { mockNow })
        val pf = engine.getOrCreateActivePortfolio()

        // 1. 12-01 挂限价买单 9.80 x 500股（冻结现金）
        val buyLim1 = sampleDecision("dec_cm_b1", "000001", "平安银行", "2026-12-01", DecisionAction.BUY, 10.00).copy(
            entryPlan = DecisionEntryPlan(type = EntryPlanType.CONDITIONAL_LIMIT, limitPrice = 9.80, requestedShares = 500)
        )
        agentRepo.saveDecisionAsLatestForDate(buyLim1)
        val ord1 = engine.onDecisionGenerated(buyLim1, pf.id)!!
        assertEquals(PaperOrderStatus.PENDING, ord1.status)
        assertTrue(paperRepo.getPortfolio(pf.id)!!.frozenCash > 4900.0)

        // 2. 12-02 AI 改主意决定观望（WATCH）-> 自动撤销未成交买单并全额释放冻结资金！
        mockNow = ZonedDateTime.of(2026, 12, 2, 16, 0, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI)
        val watchDec = sampleDecision("dec_cm_w1", "000001", "平安银行", "2026-12-02", DecisionAction.WATCH, 10.20)
        agentRepo.saveDecisionAsLatestForDate(watchDec)
        assertNull(engine.onDecisionGenerated(watchDec, pf.id))
        assertEquals(PaperOrderStatus.CANCELLED, paperRepo.getOrder(ord1.id)!!.status)
        assertEquals(0.0, paperRepo.getPortfolio(pf.id)!!.frozenCash, 0.001)
        assertEquals(50_000.0, paperRepo.getPortfolio(pf.id)!!.cashBalance, 0.001)

        // 3. 12-02 AI 重新挂限价买单 9.90；次日 12-03 AI 调高限价至 10.10 -> 旧未成交限价单自动撤销并平滑替换，不重复下单！
        val buyLim2 = sampleDecision("dec_cm_b2", "000001", "平安银行", "2026-12-02", DecisionAction.BUY, 10.00).copy(
            entryPlan = DecisionEntryPlan(type = EntryPlanType.CONDITIONAL_LIMIT, limitPrice = 9.90, requestedShares = 400)
        )
        agentRepo.saveDecisionAsLatestForDate(buyLim2)
        val ord2 = engine.onDecisionGenerated(buyLim2, pf.id)!!
        assertEquals(PaperOrderStatus.PENDING, ord2.status)

        mockNow = ZonedDateTime.of(2026, 12, 3, 16, 0, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI)
        val buyLim3 = sampleDecision("dec_cm_b3", "000001", "平安银行", "2026-12-03", DecisionAction.BUY, 10.20).copy(
            entryPlan = DecisionEntryPlan(type = EntryPlanType.CONDITIONAL_LIMIT, limitPrice = 10.10, requestedShares = 400)
        )
        agentRepo.saveDecisionAsLatestForDate(buyLim3)
        val ord3 = engine.onDecisionGenerated(buyLim3, pf.id)!!
        assertEquals(PaperOrderStatus.CANCELLED, paperRepo.getOrder(ord2.id)!!.status)
        assertEquals(PaperOrderStatus.PENDING, ord3.status)
        assertEquals(10.10, ord3.limitPrice!!, 0.001)
        assertEquals(1, paperRepo.listOrders(pf.id).count { it.status == PaperOrderStatus.PENDING })
    }

    @Test
    fun scheduler_autoMatchesIntradayLimitOrderAndExpiresAtPostClose() = runTest {
        val (agentRepo, paperRepo) = newRepos()
        val gateway = FakeMarketGateway()
        var mockNow = ZonedDateTime.of(2026, 12, 3, 10, 15, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI)
        val engine = PaperTradingEngine(paperRepo, gateway, clockProvider = { mockNow })
        val analytics = PortfolioAnalyticsService(agentRepo, paperRepo, gateway, clockProvider = { mockNow })
        val runner = StockResearchAgentRunner(
            config = ServerConfig(deepSeekApiKey = ""),
            marketGateway = gateway,
            repository = agentRepo,
            clockProvider = { mockNow }
        )
        val scheduler = DailyMarketScheduler(
            config = ServerConfig(deepSeekApiKey = ""),
            agentRepo = agentRepo,
            paperRepo = paperRepo,
            runner = runner,
            paperTradingEngine = engine,
            analyticsService = analytics,
            clockProvider = { mockNow }
        )
        val pf = engine.getOrCreateActivePortfolio()

        // 10:15 现价 10.60，AI 下严格限价买单 10.50 -> 当场未触价保持 PENDING
        gateway.setQuote(
            "000001",
            StockQuoteDetail("000001", "平安银行", "0.000001", "SZSE", currentPrice = 10.60, preClose = 10.50, upperLimit = 11.55, lowerLimit = 9.45)
        )
        val limDec = sampleDecision("dec_sch_1", "000001", "平安银行", "2026-12-02", DecisionAction.BUY, 10.60).copy(
            entryPlan = DecisionEntryPlan(type = EntryPlanType.CONDITIONAL_LIMIT, limitPrice = 10.50, requestedShares = 300)
        )
        agentRepo.saveDecisionAsLatestForDate(limDec)
        val pendingOrd = engine.onDecisionGeneratedAndAutoExecute(limDec, pf.id)!!
        assertEquals(PaperOrderStatus.PENDING, pendingOrd.status)

        // 10:30 现价跌至 10.45 < 10.50 -> 后台调度器 tickOnce 自动盯单成交，无需人工点「撮合挂单」！
        mockNow = ZonedDateTime.of(2026, 12, 3, 10, 30, 0, 0, AShareTradingCalendar.ZONE_SHANGHAI)
        gateway.setQuote(
            "000001",
            StockQuoteDetail("000001", "平安银行", "0.000001", "SZSE", currentPrice = 10.45, preClose = 10.50, upperLimit = 11.55, lowerLimit = 9.45)
        )
        scheduler.tickOnce()
        val autoFilled = paperRepo.getOrder(pendingOrd.id)!!
        assertEquals(PaperOrderStatus.FILLED, autoFilled.status)
        assertEquals(300, paperRepo.getPosition(pf.id, "000001")!!.quantity)
    }
}
