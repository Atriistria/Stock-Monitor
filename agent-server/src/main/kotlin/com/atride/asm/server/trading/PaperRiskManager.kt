package com.atride.asm.server.trading

import com.atride.asm.server.domain.AShareTradingCalendar
import com.atride.asm.server.domain.DecisionAction
import com.atride.asm.server.domain.DecisionValidationStatus
import com.atride.asm.server.domain.EntryPlanType
import com.atride.asm.server.domain.ExperimentExecutionPolicy
import com.atride.asm.server.domain.OrderSide
import com.atride.asm.server.domain.OrderType
import com.atride.asm.server.domain.PaperOrderRecord
import com.atride.asm.server.domain.PaperOrderStatus
import com.atride.asm.server.domain.PaperPortfolioRecord
import com.atride.asm.server.domain.PaperPositionRecord
import com.atride.asm.server.domain.PortfolioMode
import com.atride.asm.server.domain.PortfolioStatus
import com.atride.asm.server.domain.StockDecisionRecord
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlin.math.min

sealed interface RiskEvaluationResult {
    data class Approved(
        val order: PaperOrderRecord,
        val freezeCashCny: Double
    ) : RiskEvaluationResult

    data class Rejected(
        val rejectedOrder: PaperOrderRecord
    ) : RiskEvaluationResult

    data class Skipped(
        val reason: String
    ) : RiskEvaluationResult
}

/**
 * 确定性模拟交易风控引擎（独立于 Agent）：
 * - 严格 1x 现金账户（禁止杠杆、禁止资金为负）
 * - 校验单股仓位上限、总仓位上限、最低现金预留、最大持仓只数、单笔订单上限
 * - 按 2026 A 股交易单位向下取整，不足最小申报单位时诚实拒绝，绝不提高金额绕过风控
 * - 落实 T+1 可卖数量与在途卖单占用扣减
 */
object PaperRiskManager {

    private val ISO_OFFSET_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ssXXX")

    private fun parseIsoOrNow(nowIso: String): ZonedDateTime =
        runCatching { ZonedDateTime.parse(nowIso, ISO_OFFSET_FMT) }
            .recoverCatching { ZonedDateTime.parse(nowIso) }
            .getOrElse { AShareTradingCalendar.nowShanghai() }

    data class ResolvedBuyLimitPlan(
        val isLimitOrder: Boolean,
        val aiRequestedLimitPrice: Double?,
        val effectiveLimitPrice: Double?,
        val limitAdjustmentNote: String? = null
    )

    /**
     * 供 PaperRiskManager 与 PaperTradingEngine(C1 同意图挂单保护) 共享的纯函数：
     * 严格保留 aiRequestedLimitPrice 审计字段，仅按当前实验臂的执行策略决定实际委托限价或市价路由。
     */
    fun resolveBuyLimitPlan(
        portfolio: PaperPortfolioRecord,
        decision: StockDecisionRecord,
        pricingReferencePrice: Double
    ): ResolvedBuyLimitPlan {
        val requestedLimitPrice = decision.entryPlan.limitPrice
            ?.takeIf { !it.isNaN() && !it.isInfinite() && it > 0.0 }
            ?.let { AShareTradingRules.round2(it) }
        val rawIsLimit = decision.entryPlan.type == EntryPlanType.CONDITIONAL_LIMIT && requestedLimitPrice != null
        val expCfg = portfolio.experimentConfig
        val execPolicy = expCfg?.executionPolicy ?: ExperimentExecutionPolicy.LEGACY_CLEAN

        return when (execPolicy) {
            ExperimentExecutionPolicy.C2_MARKET -> ResolvedBuyLimitPlan(
                isLimitOrder = false,
                aiRequestedLimitPrice = requestedLimitPrice,
                effectiveLimitPrice = null,
                limitAdjustmentNote = if (rawIsLimit) {
                    "C2市价实验臂：将AI原限价¥${AShareTradingRules.formatPrice(requestedLimitPrice)}路由为市价委托（同滑点/流动性/涨跌停/费率）"
                } else {
                    "C2市价实验臂：按市价委托执行（同滑点/流动性/涨跌停/费率）"
                }
            )

            ExperimentExecutionPolicy.C1_LIFECYCLE_GUARDRAIL -> {
                val maxDiscountPct = expCfg?.maxBuyLimitDiscountPct?.takeIf { it > 0.0 }
                if (rawIsLimit && maxDiscountPct != null && pricingReferencePrice > 0.0) {
                    val reqLim = requestedLimitPrice
                    val floorLimit = AShareTradingRules.round2(pricingReferencePrice * (1.0 - maxDiscountPct / 100.0))
                    if (reqLim < floorLimit) {
                        val rawDevPct = AShareTradingRules.round2(
                            (reqLim - pricingReferencePrice) / pricingReferencePrice * 100.0
                        )
                        ResolvedBuyLimitPlan(
                            isLimitOrder = true,
                            aiRequestedLimitPrice = reqLim,
                            effectiveLimitPrice = floorLimit,
                            limitAdjustmentNote = "C1b折价护栏生效：AI原限价¥${AShareTradingRules.formatPrice(reqLim)}(偏离${rawDevPct}%)低于-${maxDiscountPct}%护栏，委托限价调整为¥${AShareTradingRules.formatPrice(floorLimit)}"
                        )
                    } else {
                        ResolvedBuyLimitPlan(
                            isLimitOrder = true,
                            aiRequestedLimitPrice = reqLim,
                            effectiveLimitPrice = reqLim
                        )
                    }
                } else {
                    ResolvedBuyLimitPlan(
                        isLimitOrder = rawIsLimit,
                        aiRequestedLimitPrice = requestedLimitPrice,
                        effectiveLimitPrice = if (rawIsLimit) requestedLimitPrice else null
                    )
                }
            }

            ExperimentExecutionPolicy.LEGACY_CLEAN,
            ExperimentExecutionPolicy.C1_LIFECYCLE -> ResolvedBuyLimitPlan(
                isLimitOrder = rawIsLimit,
                aiRequestedLimitPrice = requestedLimitPrice,
                effectiveLimitPrice = if (rawIsLimit) requestedLimitPrice else null
            )
        }
    }

    fun evaluateDecision(
        portfolio: PaperPortfolioRecord,
        decision: StockDecisionRecord,
        positions: List<PaperPositionRecord>,
        pendingOrders: List<PaperOrderRecord>,
        nowIso: String,
        now: ZonedDateTime = parseIsoOrNow(nowIso),
        livePriceOverride: Double? = null,
        fatalAnnouncementReason: String? = null
    ): RiskEvaluationResult {
        if (portfolio.status != PortfolioStatus.ACTIVE) {
            return RiskEvaluationResult.Skipped("模拟账户状态为 ${portfolio.status}，跳过订单创建")
        }
        if (portfolio.mode != PortfolioMode.AUTO_SIMULATION) {
            return RiskEvaluationResult.Skipped("模拟账户处于「仅建议」模式，不创建模拟委托")
        }
        if (decision.validationStatus != DecisionValidationStatus.VALID) {
            return RiskEvaluationResult.Skipped("决策校验状态为 ${decision.validationStatus}，不可进入模拟交易")
        }

        val action = decision.action
        if (action == DecisionAction.WATCH || action == DecisionAction.HOLD || action == DecisionAction.INSUFFICIENT_DATA) {
            return RiskEvaluationResult.Skipped("AI 动作为 ${action.name}，不触发模拟委托")
        }

        val parsedDecisionDate = runCatching { LocalDate.parse(decision.decisionDate) }.getOrNull()
            ?: return RiskEvaluationResult.Skipped("决策日期格式非法：${decision.decisionDate}")

        val nowSh = now.withZoneSameInstant(AShareTradingCalendar.ZONE_SHANGHAI)
        val today = nowSh.toLocalDate()
        val session = AShareTradingCalendar.currentSession(nowSh)
        val latestClosed = AShareTradingCalendar.latestClosedTradingDate(nowSh)
        val validDays = portfolio.riskConfig.orderValidTradingDays.coerceIn(1, 10)

        // 贴近真实 A 股交易时段：
        // - 交易日盘中（09:30–11:30 / 13:00–15:00）及午间休市（11:30–13:00）针对当前最新收盘基准的决策 -> LIVE_INTRADAY（盘中按实时现价成交，绝不穿越回 09:30 开盘价）
        // - 盘前/盘后/休市日或历史回放 -> NEXT_SESSION_OPEN，且非历史回放时严禁早于下一尚未开盘交易日（如 15:02 不得穿越回今早 09:30）
        val isCurrentDayLiveOrder = parsedDecisionDate == latestClosed &&
            (session == AShareTradingCalendar.MarketSession.CONTINUOUS_AM ||
                session == AShareTradingCalendar.MarketSession.LUNCH_BREAK ||
                session == AShareTradingCalendar.MarketSession.CONTINUOUS_PM)

        // 支持 AI 自主决定限价单（CONDITIONAL_LIMIT + 合法 limitPrice）：
        // 仅在独立实验臂（C1b 可配置折价护栏 / C2 市价对照组）按明确实验配置处理，始终完整保留 aiRequestedLimitPrice 供审计。
        val pricingReferencePrice = livePriceOverride?.takeIf { it > 0.0 } ?: decision.referencePrice
        val requestedLimitPrice = decision.entryPlan.limitPrice
            ?.takeIf { !it.isNaN() && !it.isInfinite() && it > 0.0 }
            ?.let { AShareTradingRules.round2(it) }
        val resolvedPlan = if (action == DecisionAction.BUY) {
            resolveBuyLimitPlan(portfolio, decision, pricingReferencePrice)
        } else {
            val rawIsLimit = decision.entryPlan.type == EntryPlanType.CONDITIONAL_LIMIT && requestedLimitPrice != null
            ResolvedBuyLimitPlan(
                isLimitOrder = rawIsLimit,
                aiRequestedLimitPrice = requestedLimitPrice,
                effectiveLimitPrice = if (rawIsLimit) requestedLimitPrice else null
            )
        }
        val isLimitOrder = resolvedPlan.isLimitOrder

        val orderType: OrderType
        val effectiveTradeDate: String
        val expireDate: String
        if (isCurrentDayLiveOrder) {
            orderType = if (isLimitOrder) OrderType.LIMIT else OrderType.LIVE_INTRADAY
            effectiveTradeDate = today.toString()
            expireDate = AShareTradingCalendar.addTradingDays(parsedDecisionDate, validDays).toString()
        } else {
            orderType = if (isLimitOrder) OrderType.LIMIT else OrderType.NEXT_SESSION_OPEN
            val baseNextOpen = AShareTradingCalendar.nextTradingDay(parsedDecisionDate)
            val safeEffective = if (parsedDecisionDate == latestClosed) {
                val nextUnopened = AShareTradingCalendar.nextUnopenedTradingDay(nowSh)
                if (baseNextOpen.isBefore(nextUnopened)) nextUnopened else baseNextOpen
            } else {
                baseNextOpen
            }
            effectiveTradeDate = safeEffective.toString()
            expireDate = AShareTradingCalendar.addTradingDays(
                safeEffective,
                (validDays - 1).coerceAtLeast(0)
            ).toString()
        }
        val effectiveLimitPrice = if (orderType == OrderType.LIMIT) resolvedPlan.effectiveLimitPrice else null

        if (!AShareTradingRules.isSupportedAShare(decision.symbol) || pricingReferencePrice <= 0.0) {
            val side = if (action == DecisionAction.BUY) OrderSide.BUY else OrderSide.SELL
            return RiskEvaluationResult.Rejected(
                buildOrder(
                    portfolio = portfolio,
                    decision = decision,
                    side = side,
                    orderType = orderType,
                    effectiveTradeDate = effectiveTradeDate,
                    expireDate = expireDate,
                    requestedQty = 0,
                    referencePrice = pricingReferencePrice,
                    expectedPrice = effectiveLimitPrice ?: pricingReferencePrice,
                    limitPrice = effectiveLimitPrice,
                    aiRequestedLimitPrice = resolvedPlan.aiRequestedLimitPrice,
                    limitAdjustmentNote = resolvedPlan.limitAdjustmentNote,
                    freezeAmount = 0.0,
                    status = PaperOrderStatus.REJECTED_DATA,
                    rejectReason = "标的代码不受支持或参考价异常（$pricingReferencePrice）",
                    nowIso = nowIso
                )
            )
        }

        val activePositions = positions.filter { it.quantity > 0 }
        val currentPosition = activePositions.firstOrNull { it.symbol == decision.symbol }

        return when (action) {
            DecisionAction.BUY -> evaluateBuy(
                portfolio = portfolio,
                decision = decision,
                orderType = orderType,
                limitPrice = effectiveLimitPrice,
                aiRequestedLimitPrice = resolvedPlan.aiRequestedLimitPrice,
                limitAdjustmentNote = resolvedPlan.limitAdjustmentNote,
                pricingReferencePrice = pricingReferencePrice,
                activePositions = activePositions,
                currentPosition = currentPosition,
                pendingOrders = pendingOrders,
                effectiveTradeDate = effectiveTradeDate,
                expireDate = expireDate,
                nowIso = nowIso,
                fatalAnnouncementReason = fatalAnnouncementReason
            )
            DecisionAction.SELL, DecisionAction.REDUCE -> evaluateSell(
                portfolio = portfolio,
                decision = decision,
                orderType = orderType,
                limitPrice = effectiveLimitPrice,
                aiRequestedLimitPrice = resolvedPlan.aiRequestedLimitPrice,
                limitAdjustmentNote = resolvedPlan.limitAdjustmentNote,
                pricingReferencePrice = pricingReferencePrice,
                currentPosition = currentPosition,
                pendingOrders = pendingOrders,
                effectiveTradeDate = effectiveTradeDate,
                expireDate = expireDate,
                nowIso = nowIso
            )
            DecisionAction.WATCH, DecisionAction.HOLD, DecisionAction.INSUFFICIENT_DATA ->
                RiskEvaluationResult.Skipped("非交易动作")
        }
    }

    private fun isActiveOpenOrder(o: PaperOrderRecord): Boolean =
        o.status == PaperOrderStatus.PENDING || o.status == PaperOrderStatus.PARTIALLY_FILLED

    private fun evaluateBuy(
        portfolio: PaperPortfolioRecord,
        decision: StockDecisionRecord,
        orderType: OrderType,
        limitPrice: Double?,
        aiRequestedLimitPrice: Double?,
        limitAdjustmentNote: String?,
        pricingReferencePrice: Double,
        activePositions: List<PaperPositionRecord>,
        currentPosition: PaperPositionRecord?,
        pendingOrders: List<PaperOrderRecord>,
        effectiveTradeDate: String,
        expireDate: String,
        nowIso: String,
        fatalAnnouncementReason: String? = null
    ): RiskEvaluationResult {
        val risk = portfolio.riskConfig
        val feeCfg = portfolio.feeConfig
        val totalPositionValue = activePositions.sumOf { it.marketValue }
        val totalAsset = AShareTradingRules.round2(
            portfolio.cashBalance + portfolio.frozenCash + totalPositionValue
        )
        val expectedPrice = if (orderType == OrderType.LIMIT && limitPrice != null) {
            limitPrice
        } else {
            AShareTradingRules.round2(pricingReferencePrice * (1.0 + feeCfg.slippageRate))
        }

        fun reject(reason: String): RiskEvaluationResult.Rejected = RiskEvaluationResult.Rejected(
            buildOrder(
                portfolio = portfolio,
                decision = decision,
                side = OrderSide.BUY,
                orderType = orderType,
                effectiveTradeDate = effectiveTradeDate,
                expireDate = expireDate,
                requestedQty = 0,
                referencePrice = pricingReferencePrice,
                expectedPrice = expectedPrice,
                limitPrice = limitPrice,
                aiRequestedLimitPrice = aiRequestedLimitPrice,
                limitAdjustmentNote = limitAdjustmentNote,
                freezeAmount = 0.0,
                status = PaperOrderStatus.REJECTED_RISK,
                rejectReason = reason,
                nowIso = nowIso
            )
        )

        if (!fatalAnnouncementReason.isNullOrBlank()) {
            return reject(fatalAnnouncementReason)
        }

        val pendingBuySymbols = pendingOrders
            .filter { it.side == OrderSide.BUY && isActiveOpenOrder(it) }
            .map { it.symbol }
            .toSet()
        val distinctHoldingCount = (activePositions.map { it.symbol }.toSet() + pendingBuySymbols).size
        if (currentPosition == null && decision.symbol !in pendingBuySymbols && distinctHoldingCount >= risk.maxHoldingCount) {
            return reject("已达最大同时持仓只数上限（${risk.maxHoldingCount} 只）")
        }

        val minReserveCash = totalAsset * risk.minCashReserveRatio
        val cashAfterReserve = portfolio.cashBalance - minReserveCash
        if (cashAfterReserve <= 0.0) {
            return reject(
                "可用现金 ¥${AShareTradingRules.formatPrice(portfolio.cashBalance)} 不高于最低现金预留 ¥${AShareTradingRules.formatPrice(minReserveCash)}"
            )
        }

        val aiRequestedShares = decision.entryPlan.requestedShares?.takeIf { it > 0 }
        // 若 AI 显式指定了买入股数 requestedShares，则以账户硬边界与可用现金为上限（不被 suggestedMaxPositionRatio 反向压小）；
        // 若未指定股数，则按 AI 自主提出的 suggestedMaxPositionRatio 与账户单股上限取较小值
        val effectiveSingleRatio = if (aiRequestedShares != null) {
            risk.maxSingleStockRatio
        } else if (decision.suggestedMaxPositionRatio > 0.0) {
            min(risk.maxSingleStockRatio, decision.suggestedMaxPositionRatio)
        } else {
            risk.maxSingleStockRatio
        }

        val pendingSameSymbolFreeze = pendingOrders
            .filter { it.side == OrderSide.BUY && isActiveOpenOrder(it) && it.symbol == decision.symbol }
            .sumOf { it.frozenCashAmount }
        val currentStockExposure = (currentPosition?.marketValue ?: 0.0) + pendingSameSymbolFreeze
        val singleStockRemaining = totalAsset * effectiveSingleRatio - currentStockExposure

        val pendingAllBuyFreeze = pendingOrders
            .filter { it.side == OrderSide.BUY && isActiveOpenOrder(it) }
            .sumOf { it.frozenCashAmount }
        val totalPositionRemaining = totalAsset * risk.maxTotalPositionRatio - (totalPositionValue + pendingAllBuyFreeze)
        val singleOrderCap = totalAsset * risk.maxSingleOrderRatio

        val allowedAmount = min(
            min(cashAfterReserve, singleStockRemaining),
            min(totalPositionRemaining, singleOrderCap)
        )

        if (allowedAmount <= 0.0) {
            return reject(
                "触及资金/仓位边界上限（可用现金余量 ¥${AShareTradingRules.formatPrice(cashAfterReserve)}，单股剩余 ¥${AShareTradingRules.formatPrice(singleStockRemaining)}，总仓剩余 ¥${AShareTradingRules.formatPrice(totalPositionRemaining)}）"
            )
        }

        val maxAffordableShares = AShareTradingRules.computeMaxAffordableBuyShares(
            allowedTotalBudgetCny = allowedAmount,
            estimatedFillPrice = expectedPrice,
            symbol = decision.symbol,
            feeConfig = feeCfg
        )
        if (maxAffordableShares <= 0) {
            val board = AShareTradingRules.classifyBoard(decision.symbol)
            val minLotCost = AShareTradingRules.round2(
                board.minBuyUnit * expectedPrice + AShareTradingRules.calculateFees(
                    OrderSide.BUY,
                    board.minBuyUnit * expectedPrice,
                    feeCfg
                ).totalFees
            )
            val capSourceHint = if (aiRequestedShares == null &&
                decision.suggestedMaxPositionRatio > 0.0 &&
                decision.suggestedMaxPositionRatio < risk.maxSingleStockRatio &&
                singleStockRemaining <= cashAfterReserve
            ) {
                "AI 自主设定的仓位占比 ${AShareTradingRules.formatPrice(decision.suggestedMaxPositionRatio * 100)}%（约 ¥${AShareTradingRules.formatPrice(allowedAmount)}）"
            } else {
                "当前可用资金/边界允许金额 ¥${AShareTradingRules.formatPrice(allowedAmount)}"
            }
            return reject(
                "$capSourceHint 不足买入 1 个交易单位" +
                    "（${board.label} 最小 ${board.minBuyUnit} 股约需 ¥${AShareTradingRules.formatPrice(minLotCost)}），严禁绕过风控"
            )
        }

        // 支持 AI 自主申报买入股数（requestedShares），但严格受真实资金/风控上限与 A 股交易单位硬边界约束
        val buyShares = if (aiRequestedShares != null) {
            val alignedAi = AShareTradingRules.alignBuyQuantity(aiRequestedShares, decision.symbol)
            if (alignedAi <= 0) {
                val board = AShareTradingRules.classifyBoard(decision.symbol)
                return reject(
                    "AI 自主申报买入 $aiRequestedShares 股不足${board.label}最小申报单位（${board.minBuyUnit} 股），拒绝下单"
                )
            }
            min(alignedAi, maxAffordableShares)
        } else {
            maxAffordableShares
        }

        val estGross = AShareTradingRules.round2(buyShares * expectedPrice)
        val estFees = AShareTradingRules.calculateFees(OrderSide.BUY, estGross, feeCfg).totalFees
        val freezeAmount = AShareTradingRules.round2(min(portfolio.cashBalance, estGross + estFees))

        val order = buildOrder(
            portfolio = portfolio,
            decision = decision,
            side = OrderSide.BUY,
            orderType = orderType,
            effectiveTradeDate = effectiveTradeDate,
            expireDate = expireDate,
            requestedQty = buyShares,
            referencePrice = pricingReferencePrice,
            expectedPrice = expectedPrice,
            limitPrice = limitPrice,
            aiRequestedLimitPrice = aiRequestedLimitPrice,
            limitAdjustmentNote = limitAdjustmentNote,
            freezeAmount = freezeAmount,
            status = PaperOrderStatus.PENDING,
            rejectReason = null,
            nowIso = nowIso
        )
        return RiskEvaluationResult.Approved(order = order, freezeCashCny = freezeAmount)
    }

    private fun evaluateSell(
        portfolio: PaperPortfolioRecord,
        decision: StockDecisionRecord,
        orderType: OrderType,
        limitPrice: Double?,
        aiRequestedLimitPrice: Double?,
        limitAdjustmentNote: String?,
        pricingReferencePrice: Double,
        currentPosition: PaperPositionRecord?,
        pendingOrders: List<PaperOrderRecord>,
        effectiveTradeDate: String,
        expireDate: String,
        nowIso: String
    ): RiskEvaluationResult {
        // v1.0 明确要求：未持仓时 SELL / REDUCE 不生成卖单
        if (currentPosition == null || currentPosition.quantity <= 0) {
            return RiskEvaluationResult.Skipped("当前未持有 ${decision.symbol}，${decision.action.name} 不生成模拟卖单")
        }

        val feeCfg = portfolio.feeConfig
        val expectedPrice = if (orderType == OrderType.LIMIT && limitPrice != null) {
            limitPrice
        } else {
            AShareTradingRules.round2(pricingReferencePrice * (1.0 - feeCfg.slippageRate))
        }

        // 判断是否在有效成交日已过 T+1：
        // 若有效成交日 > lastBuyTradeDate，则全部持仓均为可卖；
        // 若当日买入当日尝试卖出（effectiveTradeDate <= lastBuyTradeDate），则严守 T+1 仅用 availableQuantity
        val t1AvailableAtEffectiveDate = if (
            currentPosition.lastBuyTradeDate.isNotBlank() &&
            effectiveTradeDate > currentPosition.lastBuyTradeDate
        ) {
            currentPosition.quantity
        } else {
            currentPosition.availableQuantity
        }

        val pendingSellQty = pendingOrders
            .filter { it.side == OrderSide.SELL && isActiveOpenOrder(it) && it.symbol == decision.symbol }
            .sumOf { it.remainingQuantity }

        val effectiveAvailable = (t1AvailableAtEffectiveDate - pendingSellQty).coerceAtLeast(0)
        if (effectiveAvailable <= 0) {
            return RiskEvaluationResult.Rejected(
                buildOrder(
                    portfolio = portfolio,
                    decision = decision,
                    side = OrderSide.SELL,
                    orderType = orderType,
                    effectiveTradeDate = effectiveTradeDate,
                    expireDate = expireDate,
                    requestedQty = 0,
                    referencePrice = pricingReferencePrice,
                    expectedPrice = expectedPrice,
                    limitPrice = limitPrice,
                    aiRequestedLimitPrice = aiRequestedLimitPrice,
                    limitAdjustmentNote = limitAdjustmentNote,
                    freezeAmount = 0.0,
                    status = PaperOrderStatus.REJECTED_RISK,
                    rejectReason = "可卖数量不足（总持仓 ${currentPosition.quantity} 股，T+1 可卖 $t1AvailableAtEffectiveDate 股，在途卖单占用 $pendingSellQty 股）",
                    nowIso = nowIso
                )
            )
        }

        val aiRequestedSell = decision.entryPlan.requestedShares
        val sellQty = if (aiRequestedSell != null && aiRequestedSell > 0) {
            when {
                aiRequestedSell >= effectiveAvailable -> effectiveAvailable
                effectiveAvailable <= 100 -> effectiveAvailable
                else -> ((aiRequestedSell / 100) * 100).coerceAtLeast(100).coerceAtMost(effectiveAvailable)
            }
        } else {
            val sellRatio = if (decision.action == DecisionAction.REDUCE) {
                portfolio.riskConfig.reduceSellRatio.coerceIn(0.1, 1.0)
            } else {
                1.0
            }
            AShareTradingRules.alignSellQuantity(effectiveAvailable, sellRatio)
        }
        if (sellQty <= 0) {
            return RiskEvaluationResult.Skipped("计算卖出数量为 0")
        }

        val order = buildOrder(
            portfolio = portfolio,
            decision = decision,
            side = OrderSide.SELL,
            orderType = orderType,
            effectiveTradeDate = effectiveTradeDate,
            expireDate = expireDate,
            requestedQty = sellQty,
            referencePrice = pricingReferencePrice,
            expectedPrice = expectedPrice,
            limitPrice = limitPrice,
            aiRequestedLimitPrice = aiRequestedLimitPrice,
            limitAdjustmentNote = limitAdjustmentNote,
            freezeAmount = 0.0,
            status = PaperOrderStatus.PENDING,
            rejectReason = null,
            nowIso = nowIso
        )
        return RiskEvaluationResult.Approved(order = order, freezeCashCny = 0.0)
    }

    private fun buildOrder(
        portfolio: PaperPortfolioRecord,
        decision: StockDecisionRecord,
        side: OrderSide,
        orderType: OrderType,
        effectiveTradeDate: String,
        expireDate: String,
        requestedQty: Int,
        referencePrice: Double,
        expectedPrice: Double,
        limitPrice: Double?,
        aiRequestedLimitPrice: Double? = limitPrice,
        limitAdjustmentNote: String? = null,
        freezeAmount: Double,
        status: PaperOrderStatus,
        rejectReason: String?,
        nowIso: String
    ): PaperOrderRecord = PaperOrderRecord(
        id = "ord_${decision.symbol}_${decision.decisionDate}_${UUID.randomUUID().toString().take(8)}",
        portfolioId = portfolio.id,
        decisionId = decision.id,
        analysisRunId = decision.analysisRunId,
        symbol = decision.symbol,
        stockName = decision.stockName,
        side = side,
        orderType = orderType,
        decisionAction = decision.action,
        decisionDate = decision.decisionDate,
        effectiveTradeDate = effectiveTradeDate,
        expireDate = expireDate,
        requestedQuantity = requestedQty,
        filledQuantity = 0,
        remainingQuantity = requestedQty,
        referencePrice = referencePrice,
        expectedPrice = expectedPrice,
        limitPrice = limitPrice,
        aiRequestedLimitPrice = aiRequestedLimitPrice,
        limitAdjustmentNote = limitAdjustmentNote,
        frozenCashAmount = freezeAmount,
        status = status,
        rejectReason = rejectReason,
        idempotencyKey = "${portfolio.id}:${decision.id}:${side.name}",
        createdAt = nowIso,
        updatedAt = nowIso,
        executionRuleVersion = portfolio.tradingRuleVersion,
        feeConfigVersion = portfolio.feeConfig.feeConfigVersion,
        slippageConfigVersion = portfolio.feeConfig.slippageConfigVersion,
        modelId = decision.modelId,
        promptVersion = decision.promptVersion,
        strategyVersion = decision.strategyVersion
    )
}
