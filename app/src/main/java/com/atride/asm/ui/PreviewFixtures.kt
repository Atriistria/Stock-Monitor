package com.atride.asm.ui

import com.atride.asm.core.model.AgentRunStatus
import com.atride.asm.core.model.AgentRunSummary
import com.atride.asm.core.model.AgentToolTraceItem
import com.atride.asm.core.model.AnalysisMessage
import com.atride.asm.core.model.AnalysisTriggerType
import com.atride.asm.core.model.ArenaPortfolioComparisonItem
import com.atride.asm.core.model.AutonomousCycleItem
import com.atride.asm.core.model.AutonomousCycleStatus
import com.atride.asm.core.model.CandleBar
import com.atride.asm.core.model.ConfidenceLabel
import com.atride.asm.core.model.DataQualityStatus
import com.atride.asm.core.model.DataSufficiency
import com.atride.asm.core.model.DecisionAction
import com.atride.asm.core.model.DecisionEntryPlan
import com.atride.asm.core.model.DecisionEvaluationItem
import com.atride.asm.core.model.DecisionEvaluationStatus
import com.atride.asm.core.model.DecisionValidationStatus
import com.atride.asm.core.model.DefensiveStance
import com.atride.asm.core.model.DiscoveredCandidateItem
import com.atride.asm.core.model.DiscoveryTraceItem
import com.atride.asm.core.model.EntryPlanType
import com.atride.asm.core.model.EventType
import com.atride.asm.core.model.HealthAlertItem
import com.atride.asm.core.model.HealthStatusLevel
import com.atride.asm.core.model.IndexRegimeBrief
import com.atride.asm.core.model.MarketEvent
import com.atride.asm.core.model.MarketIndex
import com.atride.asm.core.model.MarketOverview
import com.atride.asm.core.model.MarketRankType
import com.atride.asm.core.model.MarketRegimeLevel
import com.atride.asm.core.model.MarketRegimeSnapshot
import com.atride.asm.core.model.MarketType
import com.atride.asm.core.model.MonitorRule
import com.atride.asm.core.model.MonitorTask
import com.atride.asm.core.model.OrderDetailPayload
import com.atride.asm.core.model.OrderSide
import com.atride.asm.core.model.PaperFill
import com.atride.asm.core.model.PaperOrder
import com.atride.asm.core.model.PaperOrderEvent
import com.atride.asm.core.model.PaperOrderStatus
import com.atride.asm.core.model.PaperPortfolio
import com.atride.asm.core.model.PaperPosition
import com.atride.asm.core.model.PortfolioDailySnapshot
import com.atride.asm.core.model.PortfolioDashboard
import com.atride.asm.core.model.PortfolioHealthReport
import com.atride.asm.core.model.PortfolioMode
import com.atride.asm.core.model.PortfolioPerformanceReview
import com.atride.asm.core.model.PortfolioSelfReviewItem
import com.atride.asm.core.model.PositionHealthItem
import com.atride.asm.core.model.PromptProfileId
import com.atride.asm.core.model.RuleComparison
import com.atride.asm.core.model.RuleCondition
import com.atride.asm.core.model.RuleIndicator
import com.atride.asm.core.model.RuleLogic
import com.atride.asm.core.model.SchedulerStatusInfo
import com.atride.asm.core.model.SelfReviewHypothesisVerdictItem
import com.atride.asm.core.model.SelfReviewTradeNoteItem
import com.atride.asm.core.model.Stock
import com.atride.asm.core.model.StockDecision
import com.atride.asm.core.model.StockSearchCandidate
import com.atride.asm.core.model.StrategyHypothesisItem
import com.atride.asm.core.model.TaskStatus
import com.atride.asm.core.model.TrendPoint
import com.atride.asm.core.model.TrendSeries
import com.atride.asm.core.model.VersionPerformanceGroup
import com.atride.asm.core.model.withMovingAverages
import com.atride.asm.data.ai.AiProviderConfig
import com.atride.asm.feature.analysis.model.AnalysisUiState
import com.atride.asm.feature.detail.model.ChartPeriod
import com.atride.asm.feature.detail.model.StockDetailUiState
import com.atride.asm.feature.monitor.model.MonitorFeedTab
import com.atride.asm.feature.monitor.model.MonitorUiState
import com.atride.asm.feature.simulation.model.EquityRange
import com.atride.asm.feature.simulation.model.OrdersSectionMode
import com.atride.asm.feature.simulation.model.SimulationSubTab
import com.atride.asm.feature.simulation.model.SimulationUiState
import com.atride.asm.feature.tasks.model.TasksUiState
import com.atride.asm.feature.watchlist.model.RadarSignalStats
import com.atride.asm.feature.watchlist.model.WatchlistUiState
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * 确定性金融 UI 预览数据集：仅供 `@Preview` 使用（Release 构建由 R8 自动裁除）。
 */
internal object PreviewFixtures {

    val upSparkline: List<Float> = listOf(
        208.4f, 209.1f, 208.7f, 210.2f, 211.0f, 210.6f, 212.3f, 213.8f, 213.2f, 214.9f, 215.6f, 216.8f
    )
    val downSparkline: List<Float> = listOf(
        1475.0f, 1473.2f, 1470.5f, 1471.8f, 1468.4f, 1466.0f, 1467.2f, 1464.1f, 1462.5f, 1461.2f
    )
    val flatSparkline: List<Float> = listOf(
        289.4f, 289.8f, 289.2f, 289.5f, 289.1f, 289.6f, 289.4f, 289.3f, 289.5f, 289.4f
    )

    val sampleStocks: List<Stock> = listOf(
        Stock(
            symbol = "300750",
            name = "宁德时代",
            market = MarketType.A_SHARE,
            currentPrice = 216.80,
            changeAmount = 8.40,
            changeRate = 4.03,
            volume = 742_310L,
            turnover = 158.6,
            sparklinePoints = upSparkline,
            hasNewAiEvent = true,
            isMonitored = true,
            dataTime = "14:58:12",
            secId = "0.300750",
            openPrice = 209.20,
            highPrice = 218.10,
            lowPrice = 208.30,
            preClose = 208.40,
            turnoverRate = 1.92,
            amplitude = 4.70,
            volumeRatio = 1.64,
            peRatio = 19.8,
            upperLimit = 250.08,
            lowerLimit = 166.72
        ),
        Stock(
            symbol = "688981",
            name = "中芯国际",
            market = MarketType.A_SHARE,
            currentPrice = 96.45,
            changeAmount = 5.15,
            changeRate = 5.64,
            volume = 1_245_000L,
            turnover = 118.4,
            sparklinePoints = listOf(91.3f, 92.0f, 91.8f, 93.4f, 94.1f, 93.9f, 95.2f, 96.45f),
            hasNewAiEvent = true,
            isMonitored = true,
            dataTime = "14:58:12",
            secId = "1.688981",
            openPrice = 92.10,
            highPrice = 97.20,
            lowPrice = 91.40,
            preClose = 91.30,
            turnoverRate = 4.21,
            amplitude = 6.35,
            volumeRatio = 2.18,
            peRatio = 84.5
        ),
        Stock(
            symbol = "600519",
            name = "贵州茅台",
            market = MarketType.A_SHARE,
            currentPrice = 1461.20,
            changeAmount = -13.80,
            changeRate = -0.94,
            volume = 31_044L,
            turnover = 45.5,
            sparklinePoints = downSparkline,
            hasNewAiEvent = false,
            isMonitored = true,
            dataTime = "14:58:12",
            secId = "1.600519",
            openPrice = 1474.00,
            highPrice = 1476.50,
            lowPrice = 1458.10,
            preClose = 1475.00,
            turnoverRate = 0.25,
            amplitude = 1.25,
            volumeRatio = 0.88,
            peRatio = 21.6
        ),
        Stock(
            symbol = "002594",
            name = "比亚迪",
            market = MarketType.A_SHARE,
            currentPrice = 289.40,
            changeAmount = 0.00,
            changeRate = 0.00,
            volume = 42_100L,
            turnover = 12.2,
            sparklinePoints = flatSparkline,
            hasNewAiEvent = false,
            isMonitored = false,
            dataTime = "14:58:12",
            secId = "0.002594",
            preClose = 289.40
        ),
        Stock(
            symbol = "00700",
            name = "腾讯控股",
            market = MarketType.HK_SHARE,
            currentPrice = 412.60,
            changeAmount = 9.40,
            changeRate = 2.33,
            volume = 18_633_985L,
            turnover = 76.2,
            sparklinePoints = listOf(403.2f, 405.0f, 406.5f, 408.1f, 409.4f, 411.2f, 412.6f),
            hasNewAiEvent = false,
            isMonitored = false,
            dataTime = "14:58:12",
            secId = "116.00700",
            preClose = 403.20
        ),
        Stock(
            symbol = "NVDA",
            name = "英伟达",
            market = MarketType.US_SHARE,
            currentPrice = 144.85,
            changeAmount = -3.15,
            changeRate = -2.13,
            volume = 286_571_888L,
            turnover = 418.9,
            sparklinePoints = listOf(148.0f, 147.6f, 146.9f, 147.1f, 146.0f, 145.3f, 144.85f),
            hasNewAiEvent = false,
            isMonitored = true,
            dataTime = "盘后 05:00",
            secId = "105.NVDA",
            preClose = 148.00
        )
    )

    val marketOverview = MarketOverview(
        marketType = MarketType.A_SHARE,
        connectionStatus = "实时行情",
        isMarketOpen = true,
        lastUpdateTime = "14:58:12",
        indices = listOf(
            MarketIndex("上证指数", "000001", 3368.42, 24.18, 0.72),
            MarketIndex("深证成指", "399001", 10785.64, 134.92, 1.27),
            MarketIndex("创业板指", "399006", 2248.15, 42.36, 1.92),
            MarketIndex("沪深300", "000300", 3982.50, 31.40, 0.79)
        ),
        upCount = 3428,
        downCount = 1582,
        flatCount = 246,
        totalTurnover = "1.68万亿"
    )

    val marketEvents: List<MarketEvent> = listOf(
        MarketEvent(
            id = "ev_1",
            stockSymbol = "300750",
            stockName = "宁德时代",
            market = MarketType.A_SHARE,
            eventType = EventType.RULE_TRIGGER,
            timestamp = "14:52",
            factSummary = "放量突破 20 日均线且量比达 1.64，午后大单持续净流入",
            aiExplanation = "回踩 208 元平台后温和放量突破短期压力位，成交额同步放大至 158 亿，结构偏强但临近前高 220 元压力带。",
            dataSourceTime = "14:52:03",
            analysisGeneratedTime = "14:52:08",
            isRead = false
        ),
        MarketEvent(
            id = "ev_2",
            stockSymbol = "688981",
            stockName = "中芯国际",
            market = MarketType.A_SHARE,
            eventType = EventType.MARKET_ANOMALY,
            timestamp = "14:31",
            factSummary = "半导体板块领涨，中芯国际换手率攀升至 4.21%，涨幅 +5.64%",
            aiExplanation = "板块共振带动主升浪加速，KDJ 进入高位钝化区间，追高需防范次日分歧回踩。",
            dataSourceTime = "14:31:15",
            analysisGeneratedTime = "14:31:20",
            isRead = false
        ),
        MarketEvent(
            id = "ev_3",
            stockSymbol = "600519",
            stockName = "贵州茅台",
            market = MarketType.A_SHARE,
            eventType = EventType.AI_INSIGHT,
            timestamp = "13:45",
            factSummary = "缩量回踩 1460 元整数关口，量比 0.88 呈缩量整理格局",
            aiExplanation = "白酒板块承压但抛压有限，短线缺乏向上催化，维持观望等待放量信号。",
            dataSourceTime = "13:45:00",
            analysisGeneratedTime = "13:45:06",
            isRead = true
        )
    )

    val searchCandidates: List<StockSearchCandidate> = listOf(
        StockSearchCandidate("300750", "宁德时代", "0.300750", MarketType.A_SHARE, "创业板"),
        StockSearchCandidate("600036", "招商银行", "1.600036", MarketType.A_SHARE, "沪A"),
        StockSearchCandidate("01810", "小米集团-W", "116.01810", MarketType.HK_SHARE, "港股"),
        StockSearchCandidate("AAPL", "苹果", "105.AAPL", MarketType.US_SHARE, "美股")
    )

    val intradaySeries: TrendSeries = run {
        val preClose = 208.40
        val points = mutableListOf<TrendPoint>()
        var cumulativeValue = 0.0
        var cumulativeVol = 0L
        for (i in 0 until 150) {
            val totalMinutes = if (i < 120) 9 * 60 + 30 + i else 13 * 60 + (i - 120)
            val hh = totalMinutes / 60
            val mm = totalMinutes % 60
            val drift = i * 0.055
            val wave = sin(i * 0.16) * 1.45 + cos(i * 0.07) * 0.75
            val price = (preClose + drift + wave).coerceIn(205.5, 219.5)
            val vol = (1800 + (abs(sin(i * 0.35)) * 4200).toLong())
            cumulativeValue += price * vol
            cumulativeVol += vol
            val avgPrice = cumulativeValue / cumulativeVol
            points += TrendPoint(
                time = String.format(Locale.US, "%02d:%02d", hh, mm),
                price = price,
                avgPrice = avgPrice,
                volume = vol
            )
        }
        TrendSeries(preClose = preClose, points = points)
    }

    val dailyCandles: List<CandleBar> = run {
        val raw = mutableListOf<CandleBar>()
        var prevClose = 186.50
        for (i in 0 until 85) {
            val month = 8 + (i / 21)
            val day = 1 + (i % 21)
            val trend = 0.36
            val cycle = sin(i * 0.24) * 3.1 + cos(i * 0.11) * 1.6
            val open = prevClose + sin(i * 0.65) * 1.1
            val close = (prevClose + trend + cycle * 0.38).coerceAtLeast(165.0)
            val high = maxOf(open, close) + 1.4 + abs(sin(i * 0.9)) * 2.8
            val low = minOf(open, close) - 1.2 - abs(cos(i * 0.8)) * 2.4
            val vol = 420_000L + (abs(sin(i * 0.45)) * 520_000L).toLong() + if (close > open) 85_000L else 0L
            val changeAmt = close - prevClose
            val changePct = changeAmt / prevClose * 100.0
            raw += CandleBar(
                date = String.format(Locale.US, "2026-%02d-%02d", month.coerceAtMost(12), day),
                open = open,
                high = high,
                low = low,
                close = close,
                volume = vol,
                turnover = vol * close / 1e8,
                amplitude = (high - low) / prevClose * 100.0,
                changeRate = changePct,
                changeAmount = changeAmt,
                turnoverRate = 1.2 + abs(sin(i * 0.3)) * 2.1
            )
            prevClose = close
        }
        raw.withMovingAverages()
    }

    val sampleAgentRun = AgentRunSummary(
        id = "run_20261204_300750",
        symbol = "300750",
        stockName = "宁德时代",
        tradeDate = "2026-12-04",
        status = AgentRunStatus.COMPLETED,
        agentId = "StockResearchAgent",
        modelId = "deepseek-flash",
        promptVersion = "PROMPT_AUTONOMOUS_FREE_V2",
        toolSchemaVersion = "TOOLS_V2",
        strategyVersion = "STRATEGY_AUTONOMOUS_FREE_V2",
        startedAt = "2026-12-04 14:40:12+08:00",
        completedAt = "2026-12-04 14:40:19+08:00",
        durationMs = 6840L,
        iterationCount = 3,
        toolCallCount = 5,
        totalTokens = 3240,
        costEstimateCny = 0.0048,
        resultDecisionId = "dec_300750_01",
        toolTraces = listOf(
            AgentToolTraceItem(
                id = "tr_1",
                analysisRunId = "run_20261204_300750",
                sequence = 1,
                toolName = "get_market_snapshot",
                inputSummaryJson = "{\"symbol\":\"300750\"}",
                outputSummaryJson = "{\"close\":216.8,\"changeRate\":4.03,\"status\":\"NORMAL\"}",
                status = "SUCCESS",
                durationMs = 148L,
                dataAsOf = "2026-12-04 14:40",
                dataSource = "腾讯财经实时盘口"
            ),
            AgentToolTraceItem(
                id = "tr_2",
                analysisRunId = "run_20261204_300750",
                sequence = 2,
                toolName = "get_technical_indicators",
                inputSummaryJson = "{\"symbol\":\"300750\",\"bars\":120}",
                outputSummaryJson = "{\"ma20\":206.4,\"rsi14\":61.2,\"macdGoldenCross\":true}",
                status = "SUCCESS",
                durationMs = 186L,
                dataAsOf = "2026-12-04",
                dataSource = "本地指标引擎"
            ),
            AgentToolTraceItem(
                id = "tr_3",
                analysisRunId = "run_20261204_300750",
                sequence = 3,
                toolName = "get_performance_feedback",
                inputSummaryJson = "{\"portfolioId\":\"pf_auto_01\"}",
                outputSummaryJson = "{\"recentSelfReviews\":1,\"nextSessionRules\":2}",
                status = "SUCCESS",
                durationMs = 24L,
                dataAsOf = "2026-12-04",
                dataSource = "H2 账本记忆"
            )
        )
    )

    val sampleBuyDecision = StockDecision(
        id = "dec_300750_01",
        portfolioId = "pf_auto_01",
        symbol = "300750",
        stockName = "宁德时代",
        decisionDate = "2026-12-04",
        generatedAt = "2026-12-04 14:40:19",
        generatedEpochMs = 1_796_366_419_000L,
        dataAsOf = "2026-12-04 14:40",
        action = DecisionAction.BUY,
        summary = "回踩 MA20 缩量企稳后放量反包，MACD 零轴上方金叉，量价共振支持分批建仓。",
        referencePrice = 216.80,
        horizonMinDays = 5,
        horizonMaxDays = 20,
        entryPlan = DecisionEntryPlan(
            type = EntryPlanType.CONDITIONAL_LIMIT,
            limitPrice = 215.50,
            conditions = listOf("盘中回踩均价线附近低吸", "不追高突破 220 元压力位")
        ),
        invalidationConditions = listOf("有效跌破 20 日均线 206.40 元", "单日放量阴线吞没今日实体"),
        riskFactors = listOf("220 元前高区间存在套牢盘抛压", "当前仅基于技术量价面，不含财报公告"),
        suggestedMaxPositionRatio = 0.25,
        supportingEvidence = listOf(
            "收盘站稳 MA5/MA10/MA20 多头排列，MA20 斜率向上",
            "量比 1.64，成交额 158.6 亿较近 5 日均值放大 42%",
            "相对沪深 300 近 5 日超额收益 +3.18%"
        ),
        contradictingEvidence = listOf("RSI(6) 接近 74 短线略有超买", "临近 220 元密集成交区"),
        dataSufficiency = DataSufficiency.HIGH,
        dataStatus = DataQualityStatus.NORMAL,
        confidenceLabel = ConfidenceLabel.MEDIUM,
        confidenceExplanation = "量价结构清晰但临近压力位，采用贴近均线限价控制赔率。",
        modelId = "deepseek-flash",
        promptVersion = "PROMPT_AUTONOMOUS_FREE_V2",
        indicatorVersion = "IND_V2",
        tradingRuleVersion = "CN_A_2026_07",
        validationStatus = DecisionValidationStatus.VALID,
        triggerType = AnalysisTriggerType.USER_MANUAL,
        enteredSimulationFlow = true,
        analysisRunId = "run_20261204_300750",
        dataSourcesUsed = listOf("腾讯财经日K/实时盘口", "沪深300基准", "H2模拟账本")
    )

    val sampleWatchDecision = sampleBuyDecision.copy(
        id = "dec_600519_01",
        symbol = "600519",
        stockName = "贵州茅台",
        action = DecisionAction.WATCH,
        summary = "缩量震荡弱于大盘，缺乏明确右侧反转信号，维持观望。",
        referencePrice = 1461.20,
        entryPlan = DecisionEntryPlan(type = EntryPlanType.NONE),
        suggestedMaxPositionRatio = 0.0
    )

    val sampleHoldDecision = sampleBuyDecision.copy(
        id = "dec_688981_01",
        symbol = "688981",
        stockName = "中芯国际",
        action = DecisionAction.HOLD,
        summary = "主升趋势延续且浮盈垫厚，继续持有并上移移动止盈线至 91.50 元。",
        referencePrice = 96.45
    )

    val samplePortfolio = PaperPortfolio(
        id = "pf_auto_01",
        name = "自主探索型主账户",
        initialCash = 50_000.0,
        cashBalance = 18_420.50,
        frozenCash = 0.0,
        positionMarketValue = 33_970.00,
        totalAsset = 52_390.50,
        realizedPnl = 1_120.40,
        unrealizedPnl = 1_270.10,
        totalFeesPaid = 48.60,
        mode = PortfolioMode.AUTO_SIMULATION,
        promptProfileId = PromptProfileId.AUTONOMOUS_FREE,
        createdAt = "2026-11-18 09:30:00+08:00",
        updatedAt = "2026-12-04 15:10:00+08:00"
    )

    val defensivePortfolio = samplePortfolio.copy(
        id = "pf_def_02",
        name = "对照实验 - 保守防守型",
        cashBalance = 39_820.00,
        positionMarketValue = 10_860.00,
        totalAsset = 50_680.00,
        realizedPnl = 340.00,
        unrealizedPnl = 340.00,
        promptProfileId = PromptProfileId.DEFENSIVE_CONSERVATIVE
    )

    val samplePositions: List<PaperPosition> = listOf(
        PaperPosition(
            id = "pos_1",
            portfolioId = "pf_auto_01",
            symbol = "300750",
            stockName = "宁德时代",
            secId = "0.300750",
            quantity = 100,
            availableQuantity = 100,
            averageCost = 208.60,
            totalCost = 20_860.00,
            marketPrice = 216.80,
            marketValue = 21_680.00,
            unrealizedPnl = 820.00,
            unrealizedPnlPct = 3.93,
            weightRatio = 0.414,
            lastBuyTradeDate = "2026-12-02",
            lastPriceDate = "2026-12-04",
            latestAiAction = "HOLD",
            latestAiDecisionDate = "2026-12-04"
        ),
        PaperPosition(
            id = "pos_2",
            portfolioId = "pf_auto_01",
            symbol = "688981",
            stockName = "中芯国际",
            secId = "1.688981",
            quantity = 100,
            availableQuantity = 0,
            averageCost = 91.95,
            totalCost = 9_195.00,
            marketPrice = 96.45,
            marketValue = 9_645.00,
            unrealizedPnl = 450.10,
            unrealizedPnlPct = 4.89,
            weightRatio = 0.184,
            lastBuyTradeDate = "2026-12-04",
            lastPriceDate = "2026-12-04",
            latestAiAction = "BUY",
            latestAiDecisionDate = "2026-12-04"
        )
    )

    val sampleOrders: List<PaperOrder> = listOf(
        PaperOrder(
            id = "ord_01",
            portfolioId = "pf_auto_01",
            decisionId = "dec_01",
            symbol = "002594",
            stockName = "比亚迪",
            side = OrderSide.BUY,
            orderType = "LIMIT",
            decisionAction = "BUY",
            decisionDate = "2026-12-04",
            effectiveTradeDate = "2026-12-04",
            expireDate = "2026-12-08",
            requestedQuantity = 100,
            filledQuantity = 0,
            remainingQuantity = 100,
            referencePrice = 289.40,
            expectedPrice = 286.50,
            limitPrice = 286.50,
            frozenCashAmount = 28_662.0,
            status = PaperOrderStatus.PENDING,
            createdAt = "2026-12-04 10:15:00+08:00",
            updatedAt = "2026-12-04 10:15:00+08:00",
            modelId = "deepseek-flash",
            promptVersion = "PROMPT_AUTONOMOUS_FREE_V2"
        ),
        PaperOrder(
            id = "ord_02",
            portfolioId = "pf_auto_01",
            decisionId = "dec_02",
            symbol = "688981",
            stockName = "中芯国际",
            side = OrderSide.BUY,
            orderType = "LIVE_INTRADAY",
            decisionAction = "BUY",
            decisionDate = "2026-12-04",
            effectiveTradeDate = "2026-12-04",
            expireDate = "2026-12-04",
            requestedQuantity = 100,
            filledQuantity = 100,
            remainingQuantity = 0,
            referencePrice = 91.85,
            expectedPrice = 91.85,
            executedPrice = 91.95,
            status = PaperOrderStatus.FILLED,
            createdAt = "2026-12-04 09:42:00+08:00",
            updatedAt = "2026-12-04 09:42:01+08:00",
            modelId = "deepseek-flash",
            promptVersion = "PROMPT_AUTONOMOUS_FREE_V2"
        )
    )

    val sampleFills: List<PaperFill> = listOf(
        PaperFill(
            id = "fill_01",
            orderId = "ord_02",
            portfolioId = "pf_auto_01",
            decisionId = "dec_02",
            symbol = "688981",
            stockName = "中芯国际",
            side = OrderSide.BUY,
            filledQuantity = 100,
            fillPrice = 91.95,
            grossAmount = 9_195.0,
            commission = 5.0,
            stampDuty = 0.0,
            transferFee = 0.09,
            totalFees = 5.09,
            netCashChange = -9_200.09,
            realizedPnlDelta = 0.0,
            tradeDate = "2026-12-04",
            filledAt = "2026-12-04 09:42:01+08:00",
            modelId = "deepseek-flash"
        ),
        PaperFill(
            id = "fill_02",
            orderId = "ord_00",
            portfolioId = "pf_auto_01",
            decisionId = "dec_00",
            symbol = "600036",
            stockName = "招商银行",
            side = OrderSide.SELL,
            filledQuantity = 400,
            fillPrice = 39.40,
            grossAmount = 15_760.0,
            commission = 5.0,
            stampDuty = 7.88,
            transferFee = 0.16,
            totalFees = 13.04,
            netCashChange = 15_746.96,
            realizedPnlDelta = 1_120.40,
            holdingTradingDays = 6,
            tradeDate = "2026-12-02",
            filledAt = "2026-12-02 14:18:00+08:00",
            modelId = "deepseek-flash"
        )
    )

    val sampleOrderDetail = OrderDetailPayload(
        order = sampleOrders.first(),
        events = listOf(
            PaperOrderEvent(
                id = "oe_1",
                orderId = "ord_01",
                fromStatus = null,
                toStatus = PaperOrderStatus.CREATED,
                reason = "AI 决策 BUY 触发限价委托",
                createdAt = "2026-12-04 10:15:00"
            ),
            PaperOrderEvent(
                id = "oe_2",
                orderId = "ord_01",
                fromStatus = PaperOrderStatus.CREATED,
                toStatus = PaperOrderStatus.PENDING,
                reason = "风控校验通过，已冻结资金 ¥28,662.00",
                createdAt = "2026-12-04 10:15:00"
            )
        ),
        fills = emptyList()
    )

    val equitySnapshots: List<PortfolioDailySnapshot> = (0 until 15).map { idx ->
        val retPct = idx * 0.34 + sin(idx * 0.55) * 0.65
        val benchPct = idx * 0.14 + cos(idx * 0.45) * 0.52
        val total = 50_000.0 * (1.0 + retPct / 100.0)
        PortfolioDailySnapshot(
            id = "snap_$idx",
            portfolioId = "pf_auto_01",
            tradeDate = String.format(Locale.US, "2026-11-%02d", 16 + idx),
            cashBalance = 18_420.50,
            positionMarketValue = total - 18_420.50,
            totalAsset = total,
            dailyPnl = if (idx == 0) 0.0 else 185.0 * sin(idx * 0.7),
            dailyReturnPct = if (idx == 0) 0.0 else 0.37 * sin(idx * 0.7),
            cumulativePnl = total - 50_000.0,
            cumulativeReturnPct = retPct,
            benchmarkValue = 3900.0 * (1.0 + benchPct / 100.0),
            benchmarkReturnPct = benchPct,
            drawdownPct = if (idx in 5..7) 1.42 else 0.35
        )
    }

    val sampleSelfReviews: List<PortfolioSelfReviewItem> = listOf(
        PortfolioSelfReviewItem(
            id = "sr_20261204",
            portfolioId = "pf_auto_01",
            tradeDate = "2026-12-04",
            triggerSource = "POST_CLOSE_AUTO",
            selfScore = 78,
            headline = "半导体与新能源低吸节奏良好，但比亚迪限价偏低错失成交",
            pnlAttribution = "组合累计收益 +4.78%，跑赢沪深300基准 +2.68pct。主要收益来自宁德时代回踩 MA20 低吸与中芯国际早盘顺势介入；唯一执行瑕疵是比亚迪限价挂低 1.0%，盘中未击穿导致踏空。",
            whatWorkedWell = listOf(
                "回踩 20 日均线企稳后介入宁德时代，建仓即脱离成本区",
                "招商银行达到阶段目标后及时兑现 +1,120 元已实现利润"
            ),
            mistakesAndBlindSpots = listOf(
                "比亚迪条件限价设置偏低 1.0%，在强势震荡日中难以成交导致资金闲置"
            ),
            tradeReflections = listOf(
                SelfReviewTradeNoteItem(
                    symbol = "300750",
                    stockName = "宁德时代",
                    category = "HOLDING",
                    verdict = "节奏准确",
                    analysis = "208.60 元低吸后现价 216.80 元浮盈 +3.93%，放量站上所有短期均线。",
                    improvement = "临近 220 元压力位观察量能，若滞涨可分批兑现一半利润。"
                ),
                SelfReviewTradeNoteItem(
                    symbol = "002594",
                    stockName = "比亚迪",
                    category = "MISSED_ORDER",
                    verdict = "挂单偏紧",
                    analysis = "限价 286.50 元较现价压低约 1.0%，全天最低仅触及 287.80 元。",
                    improvement = "强趋势标的挂单贴近盘口均价线 0.3%~0.5% 内，避免过度压价。"
                )
            ),
            hypothesisVerdicts = listOf(
                SelfReviewHypothesisVerdictItem(
                    hypothesis = "回踩 MA20 缩量企稳后次日放量突破胜率高于追高",
                    verdict = "SUPPORTED",
                    evidence = "300750 买入后 2 日浮盈 +3.93%，最大回撤仅 -0.4%。"
                )
            ),
            nextSessionRules = listOf(
                "强势主线标的条件限价偏差控制在 0.5% 以内，避免反复踏空",
                "持仓浮盈超 5% 且量比萎缩时执行分批止盈保护"
            ),
            cumulativeReturnPct = 4.78,
            excessReturnPct = 2.68,
            openPositionCount = 2,
            completedTradeCount = 3,
            modelId = "deepseek-flash",
            promptVersion = "PROMPT_AUTONOMOUS_FREE_V2",
            createdAt = "2026-12-04 15:11:08+08:00"
        )
    )

    val sampleDashboard = PortfolioDashboard(
        portfolio = samplePortfolio,
        allActivePortfolios = listOf(samplePortfolio, defensivePortfolio),
        positions = samplePositions,
        orders = sampleOrders,
        fills = sampleFills,
        snapshots = equitySnapshots,
        review = PortfolioPerformanceReview(
            portfolioId = "pf_auto_01",
            initialCash = 50_000.0,
            currentTotalAsset = 52_390.50,
            cumulativePnlCny = 2_390.50,
            cumulativeReturnPct = 4.78,
            dailyPnlCny = 642.20,
            dailyReturnPct = 1.24,
            return1wPct = 2.85,
            return1mPct = 4.78,
            maxDrawdownPct = 1.42,
            benchmarkName = "沪深300",
            benchmarkReturnPct = 2.10,
            excessReturnPct = 2.68,
            benchmarkAvailable = true,
            realizedPnlCny = 1_120.40,
            unrealizedPnlCny = 1_270.10,
            totalFeesCny = 48.60,
            totalFillCount = 5,
            completedTradeCount = 3,
            winningTradeCount = 2,
            losingTradeCount = 1,
            winRatePct = 66.7,
            avgWinCny = 780.0,
            avgLossCny = -440.0,
            profitLossRatio = 1.77,
            avgHoldingTradingDays = 4.5,
            isSampleSizeLow = true,
            sampleSizeWarning = "样本较少（已完成 3 笔 < 20 笔），统计结果仅供参考",
            versionGroups = listOf(
                VersionPerformanceGroup(
                    versionKey = "deepseek-flash|PROMPT_AUTONOMOUS_FREE_V2",
                    modelId = "deepseek-flash",
                    promptVersion = "PROMPT_AUTONOMOUS_FREE_V2",
                    strategyVersion = "STRATEGY_AUTONOMOUS_FREE_V2",
                    decisionCount = 14,
                    evaluated5dCount = 6,
                    avg5dReturnPct = 3.12,
                    completedSellTrades = 3,
                    winTrades = 2,
                    realizedPnlCny = 1_120.40
                )
            )
        ),
        recentEvaluations = listOf(
            DecisionEvaluationItem(
                id = "eval_1",
                decisionId = "dec_300750_01",
                symbol = "300750",
                stockName = "宁德时代",
                decisionDate = "2026-12-01",
                decisionAction = "BUY",
                horizonTradingDays = 1,
                targetDate = "2026-12-02",
                referencePrice = 208.60,
                evaluatedPrice = 211.40,
                returnRatePct = 1.34,
                maxFavorableExcursionPct = 2.10,
                maxAdverseExcursionPct = -0.38,
                evaluationStatus = DecisionEvaluationStatus.EVALUATED
            ),
            DecisionEvaluationItem(
                id = "eval_2",
                decisionId = "dec_300750_01",
                symbol = "300750",
                stockName = "宁德时代",
                decisionDate = "2026-12-01",
                decisionAction = "BUY",
                horizonTradingDays = 5,
                targetDate = "2026-12-08",
                referencePrice = 208.60,
                evaluationStatus = DecisionEvaluationStatus.PENDING
            )
        ),
        recentAutonomousCycles = listOf(
            AutonomousCycleItem(
                id = "auto_01",
                portfolioId = "pf_auto_01",
                tradeDate = "2026-12-04",
                triggerType = "DAILY_AUTO",
                status = AutonomousCycleStatus.COMPLETED,
                defensiveStance = DefensiveStance.BALANCED_ACTIVE,
                marketRegimeSummary = "沪深 300 温和放量上行，半导体与新能源资金主线清晰，适合均衡参与。",
                holdingSymbolsChecked = listOf("300750", "688981"),
                candidates = listOf(
                    DiscoveredCandidateItem(
                        symbol = "002594",
                        stockName = "比亚迪",
                        screenedPrice = 289.40,
                        reason = "新能源车龙头缩量整理于 10 日线上方，具备补涨赔率。",
                        finalAction = "BUY",
                        orderStatus = "PENDING",
                        orderNote = "BUY 100股 (限价 ¥286.50)"
                    )
                ),
                discoveryTraces = listOf(
                    DiscoveryTraceItem(1, "get_market_regime", "{}", "UPTREND", 142L),
                    DiscoveryTraceItem(2, "get_top_sectors", "{}", "半导体/电池", 168L),
                    DiscoveryTraceItem(3, "screen_a_share_market", "{}", "18只候选", 230L)
                ),
                ordersCreatedCount = 1,
                startedAt = "2026-12-04 15:11:30",
                summaryMessage = "姿态【稳健参与】· 巡检持仓 2 只，自主选股 1 只 · 生成委托 1 笔",
                proposedHypothesisSummary = "强势板块回调至 10/20 日均线缩量企稳时挂近价限价成交效率更高"
            )
        ),
        strategyHypotheses = listOf(
            StrategyHypothesisItem(
                id = "hyp_1",
                portfolioId = "pf_auto_01",
                tradeDate = "2026-12-03",
                observation = "追高放量阳线次日易遇分歧回撤",
                hypothesis = "回踩 MA20 缩量企稳后低吸胜率显著高于追涨",
                expectedValidationSignal = "5 日平均收益转正且 MAE 控制在 -3% 以内",
                promptVersion = "PROMPT_AUTONOMOUS_FREE_V2"
            )
        ),
        selfReviews = sampleSelfReviews,
        arenaComparison = listOf(
            ArenaPortfolioComparisonItem(
                portfolioId = "pf_auto_01",
                name = "自主探索型主账户",
                promptProfileId = PromptProfileId.AUTONOMOUS_FREE,
                totalAsset = 52_390.50,
                cashBalance = 18_420.50,
                positionRatioPct = 64.8,
                cumulativeReturnPct = 4.78,
                maxDrawdownPct = 1.42,
                excessReturnPct = 2.68,
                openPositionCount = 2,
                pendingOrderCount = 1,
                completedTradeCount = 3,
                winRatePct = 66.7,
                hypothesisCount = 2
            ),
            ArenaPortfolioComparisonItem(
                portfolioId = "pf_def_02",
                name = "对照实验 - 保守防守型",
                promptProfileId = PromptProfileId.DEFENSIVE_CONSERVATIVE,
                totalAsset = 50_680.00,
                cashBalance = 39_820.00,
                positionRatioPct = 21.4,
                cumulativeReturnPct = 1.36,
                maxDrawdownPct = 0.48,
                excessReturnPct = -0.74,
                openPositionCount = 1,
                pendingOrderCount = 0,
                completedTradeCount = 1,
                winRatePct = 100.0,
                hypothesisCount = 1
            )
        ),
        scheduler = SchedulerStatusInfo(
            enabled = true,
            nowShanghai = "2026-12-04 15:12",
            isTradingDayToday = true,
            latestClosedTradeDate = "2026-12-04",
            syncedAShareWatchlistCount = 6,
            hasServerApiKey = true,
            unattendedLlmAutoRunReady = true,
            lastOpenSettlementDate = "2026-12-04",
            lastValuationDate = "2026-12-04",
            lastPostCloseBatchDate = "2026-12-04",
            lastSchedulerNote = "2026-12-04 盘后已完成估值、自动自我复盘与全账户自主研究"
        ),
        marketRegime = MarketRegimeSnapshot(
            tradeDate = "2026-12-08",
            regime = MarketRegimeLevel.RANGE_ROTATION,
            regimeLabel = "震荡轮动",
            trendScore = 58,
            volatility20dPct = 1.18,
            suggestedMaxPositionPct = 60,
            styleBias = "成长/中小盘占优",
            summary = "三大指数 2/3 个位于20日线上方（趋势分 58），成长/中小盘占优，以结构性轮动为主。",
            actionGuidance = "建议总仓位上限 60%，控仓高抛低吸，避免追高突破失败。",
            indices = listOf(
                IndexRegimeBrief(secId = "1.000300", name = "沪深300", tradeDate = "2026-12-08", close = 3994.11, changeRatePct = -0.32, return5dPct = -1.12, return20dPct = 1.45, aboveMa20 = true),
                IndexRegimeBrief(secId = "1.000001", name = "上证指数", tradeDate = "2026-12-08", close = 3412.50, changeRatePct = 0.18, return5dPct = 0.42, return20dPct = 2.08, aboveMa20 = true),
                IndexRegimeBrief(secId = "0.399006", name = "创业板指", tradeDate = "2026-12-08", close = 2286.40, changeRatePct = -0.84, return5dPct = -2.35, return20dPct = -1.60, aboveMa20 = false)
            )
        ),
        portfolioHealth = PortfolioHealthReport(
            overallScore = 84,
            status = HealthStatusLevel.HEALTHY,
            statusLabel = "健康",
            positionRatioPct = 52.8,
            suggestedMaxPositionPct = 60,
            maxSingleWeightPct = 34.2,
            top3WeightPct = 52.8,
            openPositionCount = 2,
            warningPositionCount = 0,
            summary = "持仓结构健康（2 只，总仓 52.8% / 环境上限 60%），暂无显著风险项。",
            alerts = listOf(
                HealthAlertItem(
                    code = "SINGLE_WEIGHT_HIGH",
                    severity = HealthStatusLevel.ATTENTION,
                    title = "第一大重仓占比偏高",
                    detail = "宁德时代 占比 34.2%，关注其波动对净值影响。",
                    symbol = "300750"
                )
            ),
            positionHealths = listOf(
                PositionHealthItem(
                    symbol = "300750",
                    stockName = "宁德时代",
                    status = HealthStatusLevel.ATTENTION,
                    healthScore = 82,
                    weightPct = 34.2,
                    unrealizedPnlPct = 6.18,
                    holdingTradingDays = 6,
                    tags = listOf("仓位集中"),
                    advice = "单票权重 34.2% 偏重，注意波动风险"
                ),
                PositionHealthItem(
                    symbol = "688981",
                    stockName = "中芯国际",
                    status = HealthStatusLevel.HEALTHY,
                    healthScore = 95,
                    weightPct = 18.6,
                    unrealizedPnlPct = 2.45,
                    holdingTradingDays = 4,
                    tags = listOf("结构健康"),
                    advice = "仓位与盈亏结构正常（持有 4 交易日），继续按既定纪律跟踪。"
                )
            )
        )
    )

    val monitorState = MonitorUiState(
        selectedMarket = MarketType.A_SHARE,
        marketOverview = marketOverview,
        events = marketEvents,
        activeFeedTab = MonitorFeedTab.EVENTS,
        selectedRankType = MarketRankType.TOP_GAINERS,
        rankingStocks = sampleStocks.filter { it.market == MarketType.A_SHARE },
        watchedSymbols = setOf("300750", "688981", "600519")
    )

    val sampleAnnouncementDigest = com.atride.asm.core.model.StockAnnouncementDigest(
        symbol = "300750",
        tradeDate = "2026-12-08",
        lookbackDays = 30,
        items = listOf(
            com.atride.asm.core.model.StockAnnouncementItem(
                id = "ann_1",
                symbol = "300750",
                title = "关于2026年度中期利润分配及股份回购进展公告",
                publishDate = "2026-12-05",
                category = "分红回购",
                riskLevel = com.atride.asm.core.model.AnnouncementRiskLevel.POSITIVE,
                riskTag = "股份回购",
                sourceName = "巨潮资讯",
                detailUrl = "https://static.cninfo.com.cn/finalpage/2026-12-05/demo.PDF"
            ),
            com.atride.asm.core.model.StockAnnouncementItem(
                id = "ann_2",
                symbol = "300750",
                title = "关于持股5%以上股东拟通过大宗交易减持部分股份预披露公告",
                publishDate = "2026-12-02",
                category = "股东减持",
                riskLevel = com.atride.asm.core.model.AnnouncementRiskLevel.WARNING,
                riskTag = "股东减持",
                sourceName = "巨潮资讯",
                detailUrl = "https://static.cninfo.com.cn/finalpage/2026-12-02/demo.PDF"
            ),
            com.atride.asm.core.model.StockAnnouncementItem(
                id = "ann_3",
                symbol = "300750",
                title = "第四届董事会第十八次会议决议公告",
                publishDate = "2026-11-28",
                category = "董事会决议",
                riskLevel = com.atride.asm.core.model.AnnouncementRiskLevel.NEUTRAL,
                riskTag = "",
                sourceName = "巨潮资讯",
                detailUrl = "https://static.cninfo.com.cn/finalpage/2026-11-28/demo.PDF"
            )
        ),
        highestRisk14d = com.atride.asm.core.model.AnnouncementRiskLevel.WARNING,
        highestRiskTag14d = "股东减持",
        warningAlerts14d = listOf("[2026-12-02 股东减持] 关于持股5%以上股东拟通过大宗交易减持部分股份预披露公告"),
        positiveHighlights14d = listOf("[2026-12-05 股份回购] 关于2026年度中期利润分配及股份回购进展公告"),
        earningsWindow = com.atride.asm.core.model.EarningsWindowInfo(
            hasRecentOrUpcoming = true,
            label = "近期财报/预告",
            latestReportDate = "2026-11-20",
            summary = "2026-11-20 披露《2026年第三季度业绩快报》"
        ),
        sourceUsed = "巨潮资讯(Cninfo)",
        fetchedAt = "2026-12-08 15:30:00"
    )

    val watchlistState = WatchlistUiState(
        stocks = sampleStocks,
        latestDecisions = mapOf(
            "300750" to sampleBuyDecision,
            "688981" to sampleHoldDecision,
            "600519" to sampleWatchDecision
        ),
        announcementRisks = mapOf(
            "300750" to com.atride.asm.feature.watchlist.model.AnnouncementRiskBadge(
                level = com.atride.asm.core.model.AnnouncementRiskLevel.WARNING,
                tag = "股东减持"
            )
        ),
        radarStats = RadarSignalStats(
            buyCount = 1,
            holdCount = 1,
            sellOrReduceCount = 0,
            watchCount = 1,
            insufficientCount = 0
        ),
        selectedStock = sampleStocks.first(),
        lastRadarRunMessage = "最新收盘雷达已完成 3 只 A 股扫描"
    )

    val stockDetailState = StockDetailUiState(
        symbol = "300750",
        stock = sampleStocks.first(),
        isLoading = false,
        isWatched = true,
        selectedPeriod = ChartPeriod.DAILY,
        trendSeries = intradaySeries,
        candles = dailyCandles,
        announcementsDigest = sampleAnnouncementDigest,
        latestDecision = sampleBuyDecision,
        decisionHistory = listOf(sampleBuyDecision),
        activeAgentRun = sampleAgentRun
    )

    fun simulationState(
        subTab: SimulationSubTab = SimulationSubTab.OVERVIEW,
        ordersMode: OrdersSectionMode = OrdersSectionMode.ORDERS
    ): SimulationUiState = SimulationUiState(
        dashboard = sampleDashboard,
        selectedPortfolioId = samplePortfolio.id,
        selectedSubTab = subTab,
        selectedRange = EquityRange.ALL,
        ordersSectionMode = ordersMode
    )

    val sampleRule = MonitorRule(
        symbol = "300750",
        logic = RuleLogic.AND,
        conditions = listOf(
            RuleCondition(RuleIndicator.LAST_PRICE, RuleComparison.GREATER_OR_EQUAL, 215.0),
            RuleCondition(RuleIndicator.VOLUME_RATIO, RuleComparison.GREATER_OR_EQUAL, 1.5)
        ),
        cooldownMinutes = 30
    )

    val sampleTasks: List<MonitorTask> = listOf(
        MonitorTask(
            id = "task_1",
            stockSymbol = "300750",
            stockName = "宁德时代",
            title = "宁德时代放量突破 215 元",
            naturalPrompt = "宁德时代站上215元且量比大于1.5时提醒我",
            structuredRuleSummary = sampleRule.summary,
            status = TaskStatus.TRIGGERED,
            triggerCount = 2,
            lastCheckedTime = "14:58:10",
            lastTriggeredTime = "14:52:03",
            rule = sampleRule
        ),
        MonitorTask(
            id = "task_2",
            stockSymbol = "688981",
            stockName = "中芯国际",
            title = "中芯国际回踩跌破 92 元防守预警",
            naturalPrompt = "中芯国际价格跌破92元时立即提醒",
            structuredRuleSummary = "最新价 <= 92",
            status = TaskStatus.RUNNING,
            triggerCount = 0,
            lastCheckedTime = "14:58:10"
        ),
        MonitorTask(
            id = "task_3",
            stockSymbol = "600519",
            stockName = "贵州茅台",
            title = "贵州茅台单日涨幅超 3% 异动",
            naturalPrompt = "贵州茅台涨幅超过3%时提醒",
            structuredRuleSummary = "涨跌幅% >= 3",
            status = TaskStatus.PAUSED,
            triggerCount = 1,
            lastCheckedTime = "14:30:00"
        )
    )

    val tasksState = TasksUiState(
        tasks = sampleTasks,
        selectedTask = sampleTasks.first()
    )

    val analysisState = AnalysisUiState(
        activeSymbol = "300750",
        aiConfig = AiProviderConfig(
            apiKey = "sk-preview-masked",
            model = "deepseek-flash",
            agentServerBaseUrl = "http://127.0.0.1:8080"
        ),
        messages = listOf(
            AnalysisMessage(
                id = "msg_1",
                isFromUser = true,
                content = "帮我看看宁德时代今天的量价结构，220元附近压力大吗？",
                timestamp = "14:50",
                stockSymbol = "300750"
            ),
            AnalysisMessage(
                id = "msg_2",
                isFromUser = false,
                content = "宁德时代今日收复 216.80 元（+4.03%），成交额放大至 158.6 亿、量比 1.64，属于典型的回踩 MA20 后放量反包走势。短线需留意 220 元前高平台附近可能出现获利回吐，建议依托均价线观察承接力度，不盲目追高。",
                timestamp = "14:50",
                stockSymbol = "300750",
                structuredFacts = listOf(
                    "最新价 ¥216.80 (+4.03%)，站稳 MA5/MA10/MA20 上方",
                    "量比 1.64，换手率 1.92%，资金活跃度高于近 5 日均值",
                    "前高压力区 219.50–221.00 元，下方关键防守位 MA20 (206.40)"
                ),
                evidenceSourceTime = "2026-12-04 14:50:12",
                uncertaintyNote = "当前分析仅基于实时量价与日线技术指标，未覆盖突发公司公告与基本面变动。"
            )
        )
    )
}
