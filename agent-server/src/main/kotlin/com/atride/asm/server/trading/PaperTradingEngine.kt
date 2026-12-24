package com.atride.asm.server.trading

import com.atride.asm.server.domain.AShareTradingCalendar
import com.atride.asm.server.domain.AnnouncementRiskLevel
import com.atride.asm.server.domain.DataQualityStatus
import com.atride.asm.server.domain.DecisionAction
import com.atride.asm.server.domain.ExperimentExecutionPolicy
import com.atride.asm.server.domain.OrderCancelReason
import com.atride.asm.server.domain.OrderSide
import com.atride.asm.server.domain.OrderType
import com.atride.asm.server.domain.PaperFillRecord
import com.atride.asm.server.domain.PaperOrderEventRecord
import com.atride.asm.server.domain.PaperOrderRecord
import com.atride.asm.server.domain.PaperOrderStatus
import com.atride.asm.server.domain.PaperPortfolioRecord
import com.atride.asm.server.domain.PaperPositionRecord
import com.atride.asm.server.domain.SettleOrdersResponse
import com.atride.asm.server.domain.StockDecisionRecord
import com.atride.asm.server.domain.UpdatePortfolioConfigRequest
import com.atride.asm.server.market.AnnouncementRadarService
import com.atride.asm.server.market.MarketDataGateway
import com.atride.asm.server.market.StockQuoteDetail
import com.atride.asm.server.storage.PaperTradingRepository
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID

/**
 * 确定性模拟交易引擎（独立于 Agent Runtime，拥有唯一账户资金/持仓/订单/成交写权限）：
 * - 响应已校验通过的 StockDecision，经 PaperRiskManager 风控后幂等创建 PENDING 或 REJECTED 委托；
 * - 在下一交易日按真实原始未复权（fqt=0）开盘价 + 滑点执行撮合，严守 2026 A 股涨跌停/停牌/T+1 约束；
 * - 所有订单状态迁移、冻结/解冻资金、持仓更新、成交记录均在单 ACID H2 事务中完成。
 */
class PaperTradingEngine(
    private val paperRepo: PaperTradingRepository,
    private val marketGateway: MarketDataGateway,
    private val clockProvider: () -> ZonedDateTime = { AShareTradingCalendar.nowShanghai() },
    private val announcementService: AnnouncementRadarService? = null
) {
    private val isoFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ssXXX")

    private fun nowIso(): String =
        clockProvider().withZoneSameInstant(AShareTradingCalendar.ZONE_SHANGHAI).format(isoFmt)

    fun getOrCreateActivePortfolio(): PaperPortfolioRecord =
        paperRepo.getOrCreateActivePortfolio(nowIso = nowIso())

    fun updatePortfolioConfig(
        portfolioId: String,
        req: UpdatePortfolioConfigRequest
    ): PaperPortfolioRecord = paperRepo.runAtomicTransaction { tx ->
        val existing = tx.getPortfolio(portfolioId)
            ?: throw IllegalArgumentException("未找到模拟账户 $portfolioId")
        val now = nowIso()
        val nextProfile = req.promptProfileId ?: existing.promptProfileId
        val updated = existing.copy(
            name = req.name?.trim()?.takeIf { it.isNotBlank() } ?: existing.name,
            mode = req.mode ?: existing.mode,
            promptProfileId = nextProfile,
            customStrategyDirective = req.customStrategyDirective?.trim() ?: existing.customStrategyDirective,
            llmProfileId = when {
                nextProfile.isQuantRuleBased -> null
                req.clearLlmProfileBinding -> null
                req.llmProfileId != null -> req.llmProfileId.trim().takeIf { it.isNotBlank() }
                else -> existing.llmProfileId
            },
            quantConfig = req.quantConfig?.normalized() ?: existing.quantConfig,
            riskConfig = req.riskConfig?.let {
                if (it.configVersion == "RISK_V1_2026_12") it.copy(configVersion = "RISK_CUSTOM") else it
            } ?: existing.riskConfig,
            feeConfig = req.feeConfig ?: existing.feeConfig,
            updatedAt = now
        )
        tx.savePortfolio(updated)
        updated
    }

    /**
     * 决策通过后置校验后由外层业务服务调用（绝不从 Agent 工具内直接调用）。
     * 幂等保证：同一 portfolioId + decisionId + side 最多创建一笔订单。
     */
    fun onDecisionGenerated(
        decision: StockDecisionRecord,
        portfolioId: String? = null,
        livePriceOverride: Double? = null,
        fatalAnnouncementReason: String? = null
    ): PaperOrderRecord? {
        val activePortfolio = if (!portfolioId.isNullOrBlank()) {
            paperRepo.getPortfolio(portfolioId) ?: getOrCreateActivePortfolio()
        } else {
            getOrCreateActivePortfolio()
        }

        val effectiveFatalReason = fatalAnnouncementReason
            ?: if (decision.action == DecisionAction.BUY) {
                val asOf = runCatching { LocalDate.parse(decision.decisionDate) }.getOrNull()
                announcementService?.getCachedDigestOrNull(decision.symbol, asOfDate = asOf)
                    ?.takeIf { it.highestRisk14d == AnnouncementRiskLevel.FATAL }
                    ?.let { digest ->
                        val alert = digest.fatalAlerts14d.firstOrNull() ?: digest.highestRiskTag14d ?: "高危公告"
                        "触发公告致命硬雷拦截（近14日：$alert），禁止新建买单"
                    }
            } else {
                null
            }

        return paperRepo.runAtomicTransaction { tx ->
            var portfolio = tx.getPortfolio(activePortfolio.id) ?: return@runAtomicTransaction null
            val nowZdt = clockProvider()
            val now = nowZdt.withZoneSameInstant(AShareTradingCalendar.ZONE_SHANGHAI).format(isoFmt)

            // AI 改主意自动撤单闭环（确定性执行，AI 零写权限）：
            // - WATCH / SELL / REDUCE -> 自动撤销该标的历史未成交 BUY 挂单并立即释放冻结资金；
            // - HOLD / BUY -> 自动撤销该标的历史未成交 SELL 挂单；
            // - 在 C1a/C1b 实验臂下，同一 BUY 意图保留原在途限价挂单（仅在条件失效、切换市价或价位变动达到替换阈值时撤销并记录结构化撤单原因）；
            // - 在 LEGACY_CLEAN / 生产默认路径下，维持原行为并打标 SAME_INTENT_REDUNDANT_LEGACY 供对照分析。
            val cancelOutcome = autoCancelConflictingOrdersInTx(
                tx = tx,
                portfolio = portfolio,
                decision = decision,
                now = now,
                livePriceOverride = livePriceOverride,
                fatalAnnouncementReason = effectiveFatalReason
            )
            portfolio = cancelOutcome.portfolio

            if (decision.action == DecisionAction.BUY && cancelOutcome.preservedActiveBuyOrder != null) {
                tx.markDecisionEnteredSimulation(decision.id, portfolio.id)
                return@runAtomicTransaction cancelOutcome.preservedActiveBuyOrder
            }

            val sideHint = when (decision.action) {
                DecisionAction.BUY -> OrderSide.BUY
                DecisionAction.SELL,
                DecisionAction.REDUCE -> OrderSide.SELL
                else -> null
            } ?: return@runAtomicTransaction null

            val idempotencyKey = "${portfolio.id}:${decision.id}:${sideHint.name}"
            tx.findOrderByIdempotencyKey(idempotencyKey)?.let { existingOrder ->
                return@runAtomicTransaction existingOrder
            }

            val positions = tx.listPositions(portfolio.id, includeZero = false)
            val pendingOrders = tx.listOrders(portfolio.id, limit = 200)
                .filter { isActiveOrder(it.status) }

            when (
                val res = PaperRiskManager.evaluateDecision(
                    portfolio = portfolio,
                    decision = decision,
                    positions = positions,
                    pendingOrders = pendingOrders,
                    nowIso = now,
                    now = nowZdt,
                    livePriceOverride = livePriceOverride,
                    fatalAnnouncementReason = effectiveFatalReason
                )
            ) {
                is RiskEvaluationResult.Skipped -> null

                is RiskEvaluationResult.Rejected -> {
                    val ord = res.rejectedOrder
                    tx.saveOrder(ord)
                    tx.appendOrderEvent(
                        PaperOrderEventRecord(
                            id = "oe_${UUID.randomUUID().toString().take(10)}",
                            orderId = ord.id,
                            fromStatus = PaperOrderStatus.CREATED,
                            toStatus = ord.status,
                            reason = ord.rejectReason ?: "风控拒绝",
                            createdAt = now
                        )
                    )
                    tx.markDecisionEnteredSimulation(decision.id, portfolio.id)
                    ord
                }

                is RiskEvaluationResult.Approved -> {
                    val ord = res.order
                    tx.saveOrder(ord)
                    val modeLabel = when (ord.orderType) {
                        OrderType.LIVE_INTRADAY -> "盘中实时现价模拟委托"
                        OrderType.LIMIT -> "严格限价模拟委托（限价 ¥${AShareTradingRules.formatPrice(ord.limitPrice ?: ord.expectedPrice)}，生效 ${ord.effectiveTradeDate}）"
                        OrderType.NEXT_SESSION_OPEN -> "下一开盘（${ord.effectiveTradeDate} 09:30）模拟委托"
                    }
                    val adjustSuffix = ord.limitAdjustmentNote?.takeIf { it.isNotBlank() }?.let { "；$it" }.orEmpty()
                    tx.appendOrderEvent(
                        PaperOrderEventRecord(
                            id = "oe_${UUID.randomUUID().toString().take(10)}",
                            orderId = ord.id,
                            fromStatus = PaperOrderStatus.CREATED,
                            toStatus = PaperOrderStatus.PENDING,
                            reason = "通过风控校验，创建$modeLabel（数量 ${ord.requestedQuantity} 股，预计价 ¥${AShareTradingRules.formatPrice(ord.expectedPrice)}）$adjustSuffix",
                            createdAt = now
                        )
                    )
                    if (res.freezeCashCny > 0.0) {
                        val updatedCash = AShareTradingRules.round2((portfolio.cashBalance - res.freezeCashCny).coerceAtLeast(0.0))
                        val updatedFrozen = AShareTradingRules.round2(portfolio.frozenCash + res.freezeCashCny)
                        val updatedTotal = AShareTradingRules.round2(updatedCash + updatedFrozen + portfolio.positionMarketValue)
                        tx.savePortfolio(
                            portfolio.copy(
                                cashBalance = updatedCash,
                                frozenCash = updatedFrozen,
                                totalAsset = updatedTotal,
                                updatedAt = now
                            )
                        )
                    }
                    tx.markDecisionEnteredSimulation(decision.id, portfolio.id)
                    ord
                }
            }
        }
    }

    /**
     * 贴近真实 A 股炒股行为的决策落地入口：
     * - 若当前正处于盘中连续交易时段（09:30–11:30 / 13:00–15:00）且为当日实时决策：
     *   拉取此刻最新实时报价 -> 创建 LIVE_INTRADAY 委托 -> 当场按实时现价 ± 滑点原子撮合成交（初始浮盈严格为 -滑点-手续费，绝不穿越早盘开盘价）；
     * - 若处于午间休市、盘前、盘后或休市日：仅创建 PENDING 挂单，等待下一开盘时段撮合。
     */
    suspend fun onDecisionGeneratedAndAutoExecute(
        decision: StockDecisionRecord,
        portfolioId: String? = null
    ): PaperOrderRecord? {
        val nowSh = clockProvider().withZoneSameInstant(AShareTradingCalendar.ZONE_SHANGHAI)
        val isLiveSession = AShareTradingCalendar.isLiveTradingSession(nowSh)
        val isCurrentDecision = decision.decisionDate == AShareTradingCalendar.latestClosedTradingDate(nowSh).toString()

        // 新建 BUY 委托前执行确定性公告致命硬雷核查（仅拦截新建买单，绝不阻塞既有持仓止损卖出）
        val fatalAnnouncementReason = if (decision.action == DecisionAction.BUY && announcementService != null) {
            val asOf = runCatching { LocalDate.parse(decision.decisionDate) }.getOrNull()
            val digest = withTimeoutOrNull(2_500L) {
                runCatching { announcementService.getDigest(decision.symbol, asOfDate = asOf) }.getOrNull()
            }
            if (digest != null && digest.highestRisk14d == AnnouncementRiskLevel.FATAL) {
                val alert = digest.fatalAlerts14d.firstOrNull() ?: digest.highestRiskTag14d ?: "高危公告"
                "触发公告致命硬雷拦截（近14日：$alert），禁止新建买单"
            } else {
                null
            }
        } else {
            null
        }

        if (!isLiveSession || !isCurrentDecision) {
            return onDecisionGenerated(
                decision = decision,
                portfolioId = portfolioId,
                fatalAnnouncementReason = fatalAnnouncementReason
            )
        }

        val liveQuote = runCatching { marketGateway.getStockQuote(decision.symbol) }.getOrNull()
        val created = onDecisionGenerated(
            decision = decision,
            portfolioId = portfolioId,
            livePriceOverride = liveQuote?.currentPrice?.takeIf { it > 0.0 },
            fatalAnnouncementReason = fatalAnnouncementReason
        ) ?: return null

        if (created.status == PaperOrderStatus.PENDING &&
            (created.orderType == OrderType.LIVE_INTRADAY || created.orderType == OrderType.LIMIT)
        ) {
            val todayStr = nowSh.toLocalDate().toString()
            unlockTPlusOnePositions(created.portfolioId, todayStr)
            settleLiveIntradayOrderAtomic(
                orderId = created.id,
                tradeDateStr = todayStr,
                quote = liveQuote
            )
            return paperRepo.getOrder(created.id) ?: created
        }
        return created
    }

    private fun isActiveOrder(status: PaperOrderStatus): Boolean =
        status == PaperOrderStatus.PENDING || status == PaperOrderStatus.PARTIALLY_FILLED

    private data class AutoCancelOutcome(
        val portfolio: PaperPortfolioRecord,
        val preservedActiveBuyOrder: PaperOrderRecord? = null
    )

    private fun autoCancelConflictingOrdersInTx(
        tx: PaperTradingRepository.TxContext,
        portfolio: PaperPortfolioRecord,
        decision: StockDecisionRecord,
        now: String,
        livePriceOverride: Double? = null,
        fatalAnnouncementReason: String? = null
    ): AutoCancelOutcome {
        if (portfolio.status != com.atride.asm.server.domain.PortfolioStatus.ACTIVE) return AutoCancelOutcome(portfolio)
        if (portfolio.mode != com.atride.asm.server.domain.PortfolioMode.AUTO_SIMULATION) return AutoCancelOutcome(portfolio)
        if (decision.validationStatus != com.atride.asm.server.domain.DecisionValidationStatus.VALID) return AutoCancelOutcome(portfolio)
        if (decision.action == com.atride.asm.server.domain.DecisionAction.INSUFFICIENT_DATA) return AutoCancelOutcome(portfolio)

        val activeForSymbol = tx.listOrders(portfolio.id, limit = 200).filter { ord ->
            ord.symbol == decision.symbol &&
                isActiveOrder(ord.status) &&
                ord.decisionId != decision.id
        }
        if (activeForSymbol.isEmpty()) return AutoCancelOutcome(portfolio)

        var currentPortfolio = portfolio
        var preservedActiveBuyOrder: PaperOrderRecord? = null
        val newLimit = decision.entryPlan.limitPrice?.takeIf { it > 0.0 }?.let { AShareTradingRules.round2(it) }
        val isNewLimit = decision.entryPlan.type == com.atride.asm.server.domain.EntryPlanType.CONDITIONAL_LIMIT && newLimit != null
        val expCfg = portfolio.experimentConfig
        val execPolicy = expCfg?.executionPolicy ?: ExperimentExecutionPolicy.LEGACY_CLEAN
        val isC1Lifecycle = execPolicy == ExperimentExecutionPolicy.C1_LIFECYCLE ||
            execPolicy == ExperimentExecutionPolicy.C1_LIFECYCLE_GUARDRAIL
        val pricingRef = livePriceOverride?.takeIf { it > 0.0 } ?: decision.referencePrice
        val resolvedBuyPlan = if (decision.action == DecisionAction.BUY) {
            PaperRiskManager.resolveBuyLimitPlan(portfolio, decision, pricingRef)
        } else {
            null
        }

        for (ord in activeForSymbol) {
            val cancelPair: Pair<OrderCancelReason, String>? = when (decision.action) {
                com.atride.asm.server.domain.DecisionAction.WATCH -> {
                    if (ord.side == OrderSide.BUY) {
                        OrderCancelReason.VIEW_FLIPPED_WATCH to
                            "AI 最新决策（${decision.decisionDate}）转为 WATCH，自动撤销未成交买单"
                    } else if (
                        ord.side == OrderSide.SELL &&
                        ord.orderType == OrderType.LIMIT &&
                        ord.filledQuantity == 0 &&
                        ord.decisionDate < decision.decisionDate &&
                        (!isNewLimit || ord.limitPrice != newLimit)
                    ) {
                        OrderCancelReason.EXPLICIT_PRICE_REPLACE to
                            "AI 新交易日（${decision.decisionDate}）调整卖出方案，自动撤销旧未成交限价卖单"
                    } else {
                        null
                    }
                }

                com.atride.asm.server.domain.DecisionAction.SELL,
                com.atride.asm.server.domain.DecisionAction.REDUCE -> {
                    if (ord.side == OrderSide.BUY) {
                        OrderCancelReason.VIEW_FLIPPED_SELL_REDUCE to
                            "AI 最新决策（${decision.decisionDate}）转为 ${decision.action.name}，自动撤销未成交买单"
                    } else if (
                        ord.side == OrderSide.SELL &&
                        ord.orderType == OrderType.LIMIT &&
                        ord.filledQuantity == 0 &&
                        ord.decisionDate < decision.decisionDate &&
                        (!isNewLimit || ord.limitPrice != newLimit)
                    ) {
                        OrderCancelReason.EXPLICIT_PRICE_REPLACE to
                            "AI 新交易日（${decision.decisionDate}）调整卖出方案，自动撤销旧未成交限价卖单"
                    } else {
                        null
                    }
                }

                com.atride.asm.server.domain.DecisionAction.HOLD -> {
                    if (ord.side == OrderSide.SELL) {
                        OrderCancelReason.VIEW_FLIPPED_WATCH to
                            "AI 最新决策（${decision.decisionDate}）转为 HOLD，自动撤销未成交卖单"
                    } else {
                        null
                    }
                }

                com.atride.asm.server.domain.DecisionAction.BUY -> {
                    if (ord.side == OrderSide.SELL) {
                        OrderCancelReason.EXPLICIT_PRICE_REPLACE to
                            "AI 最新决策（${decision.decisionDate}）转为 BUY，自动撤销未成交卖单"
                    } else if (ord.side == OrderSide.BUY && !fatalAnnouncementReason.isNullOrBlank()) {
                        OrderCancelReason.CONDITION_INVALIDATED to
                            "交易条件失效（$fatalAnnouncementReason），自动撤销在途买单"
                    } else if (ord.side == OrderSide.BUY && isC1Lifecycle) {
                        if (ord.orderType == OrderType.LIMIT && ord.limitPrice != null && ord.limitPrice > 0.0) {
                            val targetIsLimit = resolvedBuyPlan?.isLimitOrder == true
                            val targetLimit = resolvedBuyPlan?.effectiveLimitPrice
                            if (!targetIsLimit) {
                                if (ord.filledQuantity == 0) {
                                    OrderCancelReason.EXPLICIT_PRICE_REPLACE to
                                        "C1执行策略：AI 明确切换为市价委托，撤销旧未成交限价买单"
                                } else {
                                    preservedActiveBuyOrder = ord
                                    null
                                }
                            } else if (targetLimit != null) {
                                val pctDiff = kotlin.math.abs(targetLimit - ord.limitPrice) / ord.limitPrice * 100.0
                                val threshold = (expCfg?.limitReplaceThresholdPct ?: 1.5).coerceIn(0.2, 10.0)
                                if (ord.filledQuantity == 0 && pctDiff >= threshold) {
                                    OrderCancelReason.EXPLICIT_PRICE_REPLACE to
                                        "C1执行策略：新目标限价 ¥${AShareTradingRules.formatPrice(targetLimit)} 较旧限价 ¥${AShareTradingRules.formatPrice(ord.limitPrice)} 变动 ${AShareTradingRules.round2(pctDiff)}% ≥ ${threshold}%，明确替换旧挂单"
                                } else {
                                    preservedActiveBuyOrder = ord
                                    tx.appendOrderEvent(
                                        PaperOrderEventRecord(
                                            id = "oe_${UUID.randomUUID().toString().take(10)}",
                                            orderId = ord.id,
                                            fromStatus = ord.status,
                                            toStatus = ord.status,
                                            reason = "C1同意图挂单保护：新 BUY 决策（${decision.decisionDate}，目标限价 ¥${AShareTradingRules.formatPrice(targetLimit)}）与在途挂单限价 ¥${AShareTradingRules.formatPrice(ord.limitPrice)} 变动 ${AShareTradingRules.round2(pctDiff)}% < ${threshold}%，保留原挂单继续等待成交",
                                            createdAt = now
                                        )
                                    )
                                    null
                                }
                            } else {
                                preservedActiveBuyOrder = ord
                                null
                            }
                        } else {
                            // 已有在途非限价买单时，同一 BUY 意图不重复下单
                            preservedActiveBuyOrder = ord
                            null
                        }
                    } else if (
                        ord.side == OrderSide.BUY &&
                        ord.orderType == OrderType.LIMIT &&
                        ord.filledQuantity == 0 &&
                        ord.decisionDate < decision.decisionDate &&
                        (!isNewLimit || ord.limitPrice != newLimit)
                    ) {
                        OrderCancelReason.SAME_INTENT_REDUNDANT_LEGACY to
                            "AI 新交易日（${decision.decisionDate}）调整买入方案，自动撤销旧未成交限价买单"
                    } else {
                        null
                    }
                }

                com.atride.asm.server.domain.DecisionAction.INSUFFICIENT_DATA -> null
            }

            if (cancelPair == null) continue
            val (reasonCode, cancelReason) = cancelPair

            val release = ord.frozenCashAmount
            val fullReason = if (ord.status == PaperOrderStatus.PARTIALLY_FILLED) {
                "$cancelReason（保留已成交 ${ord.filledQuantity} 股，撤销剩余 ${ord.remainingQuantity} 股并释放冻结资金 ¥${AShareTradingRules.formatPrice(release)}）"
            } else if (release > 0.0) {
                "$cancelReason（释放冻结资金 ¥${AShareTradingRules.formatPrice(release)}）"
            } else {
                cancelReason
            }

            tx.saveOrder(
                ord.copy(
                    status = PaperOrderStatus.CANCELLED,
                    remainingQuantity = 0,
                    rejectReason = fullReason,
                    cancelReasonCode = reasonCode,
                    frozenCashAmount = 0.0,
                    updatedAt = now
                )
            )
            tx.appendOrderEvent(
                PaperOrderEventRecord(
                    id = "oe_${UUID.randomUUID().toString().take(10)}",
                    orderId = ord.id,
                    fromStatus = ord.status,
                    toStatus = PaperOrderStatus.CANCELLED,
                    reason = fullReason,
                    createdAt = now
                )
            )
            if (release > 0.0) {
                val newCash = AShareTradingRules.round2(currentPortfolio.cashBalance + release)
                val newFrozen = AShareTradingRules.round2((currentPortfolio.frozenCash - release).coerceAtLeast(0.0))
                val newTotal = AShareTradingRules.round2(newCash + newFrozen + currentPortfolio.positionMarketValue)
                currentPortfolio = currentPortfolio.copy(
                    cashBalance = newCash,
                    frozenCash = newFrozen,
                    totalAsset = newTotal,
                    updatedAt = now
                )
                tx.savePortfolio(currentPortfolio)
            }
        }
        return AutoCancelOutcome(
            portfolio = currentPortfolio,
            preservedActiveBuyOrder = preservedActiveBuyOrder
        )
    }

    /**
     * 手动撤销待执行或部分成交（部成撤单）委托，并原子释放剩余冻结资金。
     */
    fun cancelOrder(
        portfolioId: String,
        orderId: String,
        reason: String = "用户手动撤销委托"
    ): PaperOrderRecord = paperRepo.runAtomicTransaction { tx ->
        val order = tx.getOrder(orderId) ?: throw IllegalArgumentException("未找到委托 $orderId")
        if (order.portfolioId != portfolioId) {
            throw IllegalArgumentException("委托 $orderId 不属于账户 $portfolioId")
        }
        if (!isActiveOrder(order.status)) {
            throw IllegalStateException("仅待执行（PENDING）或部分成交（PARTIALLY_FILLED）委托允许撤销，当前状态为 ${order.status}")
        }
        val now = nowIso()
        val portfolio = tx.getPortfolio(portfolioId)
            ?: throw IllegalArgumentException("未找到账户 $portfolioId")

        val release = order.frozenCashAmount
        val cancelNote = if (order.status == PaperOrderStatus.PARTIALLY_FILLED) {
            "$reason（已成交 ${order.filledQuantity} 股保留，撤销剩余 ${order.remainingQuantity} 股并解冻资金 ¥${AShareTradingRules.formatPrice(release)}）"
        } else {
            reason
        }
        val updatedOrder = order.copy(
            status = PaperOrderStatus.CANCELLED,
            remainingQuantity = 0,
            rejectReason = cancelNote,
            cancelReasonCode = OrderCancelReason.USER_MANUAL,
            frozenCashAmount = 0.0,
            updatedAt = now
        )
        tx.saveOrder(updatedOrder)
        tx.appendOrderEvent(
            PaperOrderEventRecord(
                id = "oe_${UUID.randomUUID().toString().take(10)}",
                orderId = order.id,
                fromStatus = order.status,
                toStatus = PaperOrderStatus.CANCELLED,
                reason = cancelNote,
                createdAt = now
            )
        )
        if (release > 0.0) {
            val newCash = AShareTradingRules.round2(portfolio.cashBalance + release)
            val newFrozen = AShareTradingRules.round2((portfolio.frozenCash - release).coerceAtLeast(0.0))
            val newTotal = AShareTradingRules.round2(newCash + newFrozen + portfolio.positionMarketValue)
            tx.savePortfolio(
                portfolio.copy(
                    cashBalance = newCash,
                    frozenCash = newFrozen,
                    totalAsset = newTotal,
                    updatedAt = now
                )
            )
        }
        updatedOrder
    }

    /**
     * 结算所有到期的 PENDING / PARTIALLY_FILLED 模拟委托（V1 成交模型）：
     * - 支持次日开盘市价、盘中实时市价、严格限价单（触价未击穿保守不成交）与成交量参与率部分成交；
     * - 单笔委托在单个 ACID H2 事务中原子更新资金、冻结余额、持仓、成交记录与状态，严守反时间穿越与同日幂等。
     */
    suspend fun settlePendingOrders(
        portfolioId: String,
        asOfDate: LocalDate = clockProvider().withZoneSameInstant(AShareTradingCalendar.ZONE_SHANGHAI).toLocalDate()
    ): SettleOrdersResponse {
        val asOfStr = asOfDate.toString()
        val allPending = paperRepo.listOrders(portfolioId, limit = 200)
            .filter { isActiveOrder(it.status) }
            .sortedBy { it.createdAt }

        // 先对所有跨日持仓做 T+1 可卖数量解锁（幂等）
        unlockTPlusOnePositions(portfolioId, asOfStr)

        if (allPending.isEmpty()) {
            return SettleOrdersResponse(
                portfolioId = portfolioId,
                tradeDate = asOfStr,
                checkedPendingCount = 0,
                filledCount = 0,
                expiredCount = 0,
                stillPendingCount = 0,
                details = listOf("当前无待执行模拟委托")
            )
        }

        // 在 DB 事务外按标的批量拉取真实 fqt=0 日K与报价，避免长锁 H2
        val symbols = allPending.map { it.symbol }.distinct()
        val barsBySymbol = mutableMapOf<String, List<com.atride.asm.server.domain.DailyBar>>()
        val quoteBySymbol = mutableMapOf<String, StockQuoteDetail?>()
        for (sym in symbols) {
            barsBySymbol[sym] = runCatching { marketGateway.getDailyBars(sym, limit = 30, fqt = 0) }
                .getOrDefault(emptyList())
            quoteBySymbol[sym] = runCatching { marketGateway.getStockQuote(sym) }.getOrNull()
        }

        var filled = 0
        var expired = 0
        var stillPending = 0
        val details = mutableListOf<String>()

        for (orderSnapshot in allPending) {
            val outcome = settleSingleOrderAtomic(
                orderId = orderSnapshot.id,
                asOfStr = asOfStr,
                rawBars = barsBySymbol[orderSnapshot.symbol].orEmpty(),
                quote = quoteBySymbol[orderSnapshot.symbol]
            )
            if (outcome.filledSharesThisCall > 0) filled++
            when (outcome.finalStatus) {
                PaperOrderStatus.EXPIRED, PaperOrderStatus.REJECTED_EXECUTION -> expired++
                PaperOrderStatus.PENDING, PaperOrderStatus.PARTIALLY_FILLED -> stillPending++
                else -> Unit
            }
            details += outcome.message
        }

        return SettleOrdersResponse(
            portfolioId = portfolioId,
            tradeDate = asOfStr,
            checkedPendingCount = allPending.size,
            filledCount = filled,
            expiredCount = expired,
            stillPendingCount = stillPending,
            details = details
        )
    }

    private fun unlockTPlusOnePositions(portfolioId: String, currentTradeDate: String) {
        val now = nowIso()
        paperRepo.runAtomicTransaction { tx ->
            val positions = tx.listPositions(portfolioId, includeZero = false)
            for (pos in positions) {
                if (pos.availableQuantity < pos.quantity &&
                    pos.lastBuyTradeDate.isNotBlank() &&
                    currentTradeDate > pos.lastBuyTradeDate
                ) {
                    tx.savePosition(
                        pos.copy(
                            availableQuantity = pos.quantity,
                            updatedAt = now
                        )
                    )
                }
            }
        }
    }

    private data class SingleSettlementOutcome(
        val finalStatus: PaperOrderStatus,
        val message: String,
        val filledSharesThisCall: Int = 0
    )

    private fun parseOrderCreatedAt(createdAt: String): ZonedDateTime? =
        runCatching { ZonedDateTime.parse(createdAt, isoFmt) }
            .recoverCatching { ZonedDateTime.parse(createdAt) }
            .getOrNull()
            ?.withZoneSameInstant(AShareTradingCalendar.ZONE_SHANGHAI)

    private fun settleLiveIntradayOrderAtomic(
        orderId: String,
        tradeDateStr: String,
        quote: StockQuoteDetail?
    ): SingleSettlementOutcome = paperRepo.runAtomicTransaction { tx ->
        val order = tx.getOrder(orderId)
            ?: return@runAtomicTransaction SingleSettlementOutcome(PaperOrderStatus.CANCELLED, "委托 $orderId 不存在")
        if (!isActiveOrder(order.status)) {
            return@runAtomicTransaction SingleSettlementOutcome(order.status, "${order.symbol} 已处于 ${order.status}（幂等跳过）")
        }
        if (order.lastFillTradeDate != null && tradeDateStr <= order.lastFillTradeDate) {
            return@runAtomicTransaction SingleSettlementOutcome(
                order.status,
                "${order.symbol} 今日已完成部分成交（${order.filledQuantity}/${order.requestedQuantity} 股），剩余 ${order.remainingQuantity} 股待下一交易日继续撮合"
            )
        }
        val portfolio = tx.getPortfolio(order.portfolioId)
            ?: return@runAtomicTransaction SingleSettlementOutcome(PaperOrderStatus.REJECTED_EXECUTION, "账户不存在")
        val now = nowIso()
        executeLiveQuoteInTx(
            tx = tx,
            portfolio = portfolio,
            order = order,
            tradeDateStr = tradeDateStr,
            quote = quote,
            now = now
        )
    }

    private fun executeLiveQuoteInTx(
        tx: PaperTradingRepository.TxContext,
        portfolio: PaperPortfolioRecord,
        order: PaperOrderRecord,
        tradeDateStr: String,
        quote: StockQuoteDetail?,
        now: String
    ): SingleSettlementOutcome {
        val currentPrice = quote?.currentPrice ?: 0.0
        val isSuspended = quote?.tradingStatusCode == 4
        val volumeLots = quote?.volumeLots ?: 0L
        val execCheck = if (order.orderType == OrderType.LIMIT && order.limitPrice != null) {
            AShareTradingRules.evaluateLiveLimitOrderExecution(
                symbol = order.symbol,
                side = order.side,
                limitPrice = order.limitPrice,
                remainingQuantity = order.remainingQuantity,
                currentPrice = currentPrice,
                previousClose = quote?.preClose ?: order.referencePrice,
                explicitUpperLimit = quote?.upperLimit,
                explicitLowerLimit = quote?.lowerLimit,
                isSuspended = isSuspended,
                feeConfig = portfolio.feeConfig,
                volumeLots = volumeLots
            )
        } else {
            AShareTradingRules.evaluateLiveIntradayExecution(
                symbol = order.symbol,
                side = order.side,
                currentPrice = currentPrice,
                previousClose = quote?.preClose ?: order.referencePrice,
                explicitUpperLimit = quote?.upperLimit,
                explicitLowerLimit = quote?.lowerLimit,
                isSuspended = isSuspended,
                feeConfig = portfolio.feeConfig,
                remainingQuantity = order.remainingQuantity,
                volumeLots = volumeLots
            )
        }
        return when (execCheck) {
            is ExecutionCheckResult.Blocked -> {
                if (order.rejectReason != execCheck.reason) {
                    tx.saveOrder(order.copy(rejectReason = execCheck.reason, updatedAt = now))
                    tx.appendOrderEvent(
                        PaperOrderEventRecord(
                            id = "oe_${UUID.randomUUID().toString().take(10)}",
                            orderId = order.id,
                            fromStatus = order.status,
                            toStatus = order.status,
                            reason = "盘中暂未成交，保留挂单等待至 ${order.expireDate}：${execCheck.reason}",
                            createdAt = now
                        )
                    )
                }
                SingleSettlementOutcome(order.status, "${order.symbol} 盘中暂未成交：${execCheck.reason}")
            }

            is ExecutionCheckResult.Fillable -> {
                val fillQty = (execCheck.maxFillQuantity ?: order.remainingQuantity).coerceIn(1, order.remainingQuantity)
                val snapTag = if (order.orderType == OrderType.LIMIT) "live_limit" else "live"
                val snapId = "mkt_${order.symbol}_${tradeDateStr}_${snapTag}_${AShareTradingRules.formatPrice(currentPrice)}"
                val priceLabel = if (execCheck.executionNote.isNotBlank()) {
                    "$tradeDateStr ${execCheck.executionNote}"
                } else {
                    "$tradeDateStr 盘中实时价 ¥${AShareTradingRules.formatPrice(currentPrice)}"
                }
                executeFillInTx(
                    tx = tx,
                    portfolio = portfolio,
                    order = order,
                    tradeDate = tradeDateStr,
                    fillQty = fillQty,
                    fillPrice = execCheck.fillPrice,
                    markPrice = currentPrice,
                    marketSnapId = snapId,
                    priceBasisLabel = priceLabel,
                    now = now
                )
            }
        }
    }

    private fun settleSingleOrderAtomic(
        orderId: String,
        asOfStr: String,
        rawBars: List<com.atride.asm.server.domain.DailyBar>,
        quote: StockQuoteDetail?
    ): SingleSettlementOutcome = paperRepo.runAtomicTransaction { tx ->
        val order = tx.getOrder(orderId)
            ?: return@runAtomicTransaction SingleSettlementOutcome(PaperOrderStatus.CANCELLED, "委托 $orderId 不存在")
        if (!isActiveOrder(order.status)) {
            return@runAtomicTransaction SingleSettlementOutcome(order.status, "${order.symbol} 已处于 ${order.status}（幂等跳过）")
        }
        val portfolio = tx.getPortfolio(order.portfolioId)
            ?: return@runAtomicTransaction SingleSettlementOutcome(PaperOrderStatus.REJECTED_EXECUTION, "账户不存在")
        val nowSh = clockProvider().withZoneSameInstant(AShareTradingCalendar.ZONE_SHANGHAI)
        val todayStr = nowSh.toLocalDate().toString()
        val now = nowSh.format(isoFmt)

        if (asOfStr < order.effectiveTradeDate) {
            return@runAtomicTransaction SingleSettlementOutcome(
                order.status,
                "${order.symbol} 等待交易日（${order.effectiveTradeDate}）开盘"
            )
        }

        // 同日部分成交幂等门禁：同一交易日只允许消耗一次流动性参与率额度，防重复点击重复成交
        if (order.lastFillTradeDate != null && asOfStr <= order.lastFillTradeDate) {
            return@runAtomicTransaction SingleSettlementOutcome(
                order.status,
                "${order.symbol} 今日已按流动性参与率部分成交（累计 ${order.filledQuantity}/${order.requestedQuantity} 股），剩余 ${order.remainingQuantity} 股待下一交易日撮合"
            )
        }

        val createdSh = parseOrderCreatedAt(order.createdAt)
        val createdDateStr = createdSh?.toLocalDate()?.toString()
        val createdAtOrAfterOpen = createdSh != null && !createdSh.toLocalTime().isBefore(AShareTradingCalendar.MARKET_OPEN_AM)

        // 1. 盘中实时委托（LIVE_INTRADAY）或有效期内当日实时限价单（LIMIT）在交易时段内：
        // 严守只用此刻实时现价，绝不穿越早盘高低点/开盘价，同时确保多日限价单在有效期内（含到期日）盘中都能正常盯单成交。
        val isLiveDayWindow = (asOfStr == order.effectiveTradeDate && order.orderType == OrderType.LIVE_INTRADAY) ||
            (order.orderType == OrderType.LIMIT &&
                asOfStr == todayStr &&
                asOfStr >= order.effectiveTradeDate &&
                asOfStr <= order.expireDate &&
                (AShareTradingCalendar.isLiveTradingSession(nowSh) ||
                    AShareTradingCalendar.currentSession(nowSh) == AShareTradingCalendar.MarketSession.LUNCH_BREAK ||
                    AShareTradingCalendar.currentSession(nowSh) == AShareTradingCalendar.MarketSession.PRE_MARKET))

        if (isLiveDayWindow) {
            if (asOfStr == todayStr) {
                return@runAtomicTransaction when (AShareTradingCalendar.currentSession(nowSh)) {
                    AShareTradingCalendar.MarketSession.CONTINUOUS_AM,
                    AShareTradingCalendar.MarketSession.CONTINUOUS_PM -> executeLiveQuoteInTx(
                        tx = tx,
                        portfolio = portfolio,
                        order = order,
                        tradeDateStr = asOfStr,
                        quote = quote,
                        now = now
                    )

                    AShareTradingCalendar.MarketSession.LUNCH_BREAK -> SingleSettlementOutcome(
                        order.status,
                        "${order.symbol} 午间休市（11:30–13:00），等待 13:00 下午开盘按实时现价校验成交"
                    )

                    AShareTradingCalendar.MarketSession.PRE_MARKET -> SingleSettlementOutcome(
                        order.status,
                        "${order.symbol} 尚未开盘（09:30），等待开盘成交"
                    )

                    AShareTradingCalendar.MarketSession.POST_CLOSE,
                    AShareTradingCalendar.MarketSession.NON_TRADING_DAY -> {
                        if (asOfStr >= order.expireDate) {
                            val expMsg = if (order.filledQuantity > 0) {
                                "已成交 ${order.filledQuantity} 股，剩余 ${order.remainingQuantity} 股因今日休市且达有效期（${order.expireDate}）自动过期"
                            } else {
                                "今日已休市且已达委托有效期（${order.expireDate}），自动过期"
                            }
                            expireOrderInTx(tx, portfolio, order, expMsg, now)
                            SingleSettlementOutcome(PaperOrderStatus.EXPIRED, "${order.symbol} $expMsg")
                        } else {
                            SingleSettlementOutcome(
                                order.status,
                                "${order.symbol} 今日已收盘，委托顺延至下一交易日 09:30 开盘撮合（禁止回溯早盘开盘价）"
                            )
                        }
                    }
                }
            } else if (order.orderType == OrderType.LIVE_INTRADAY) {
                return@runAtomicTransaction if (quote != null && quote.currentPrice > 0.0) {
                    executeLiveQuoteInTx(
                        tx = tx,
                        portfolio = portfolio,
                        order = order,
                        tradeDateStr = asOfStr,
                        quote = quote,
                        now = now
                    )
                } else {
                    SingleSettlementOutcome(
                        order.status,
                        "${order.symbol} 等待实时行情就绪或顺延下一交易日开盘成交"
                    )
                }
            }
        }

        // 2. 日线撮合（NEXT_SESSION_OPEN、盘后/历史 LIMIT、或跨日顺延的 LIVE_INTRADAY）：
        // 严守反时间穿越铁律 + 已部分成交日不可重复吃量铁律！
        val minEligibleDate = if (order.orderType == OrderType.LIVE_INTRADAY) {
            AShareTradingCalendar.nextTradingDay(LocalDate.parse(order.effectiveTradeDate)).toString()
        } else {
            order.effectiveTradeDate
        }

        val upperWindow = minOf(asOfStr, order.expireDate)
        val sortedBars = rawBars.sortedBy { it.date }
        var blockedByAntiTimeTravel = false
        val candidateBars = sortedBars.filter { bar ->
            if (bar.date < minEligibleDate || bar.date > upperWindow) return@filter false
            if (order.lastFillTradeDate != null && bar.date <= order.lastFillTradeDate) return@filter false
            if (createdAtOrAfterOpen && createdDateStr != null && bar.date == createdDateStr) {
                blockedByAntiTimeTravel = true
                return@filter false
            }
            if (bar.date == todayStr && nowSh.toLocalTime().isBefore(AShareTradingCalendar.MARKET_OPEN_AM)) {
                return@filter false
            }
            true
        }

        if (candidateBars.isEmpty()) {
            if (asOfStr > order.expireDate) {
                val expMsg = if (order.filledQuantity > 0) {
                    "已成交 ${order.filledQuantity} 股，剩余 ${order.remainingQuantity} 股超过有效期（${order.expireDate}）自动过期"
                } else {
                    "超过委托有效期（${order.expireDate}）且无有效开盘行情，已过期"
                }
                expireOrderInTx(tx, portfolio, order, expMsg, now)
                return@runAtomicTransaction SingleSettlementOutcome(
                    PaperOrderStatus.EXPIRED,
                    "${order.symbol} $expMsg"
                )
            }
            val waitHint = if (blockedByAntiTimeTravel) {
                "${order.symbol} 委托创建于今日开盘后，等待下一交易日 09:30 开盘撮合（已拦截回溯今早开盘/低点）"
            } else {
                "${order.symbol} 等待 $minEligibleDate 09:30 开盘行情就绪"
            }
            return@runAtomicTransaction SingleSettlementOutcome(order.status, waitHint)
        }

        var currentOrder = order
        var currentPortfolio = portfolio
        var totalFilledThisCall = 0
        var lastOutcomeMsg = ""
        var lastBlockReason = "未能成交"

        for (bar in candidateBars) {
            if (!isActiveOrder(currentOrder.status) || currentOrder.remainingQuantity <= 0) break

            val barIdx = sortedBars.indexOfFirst { it.date == bar.date }
            val prevClose = if (barIdx > 0) sortedBars[barIdx - 1].close else currentOrder.referencePrice
            val isSameDateAsQuote = quote != null && bar.date == asOfStr
            val explicitUpper = if (isSameDateAsQuote) quote.upperLimit else null
            val explicitLower = if (isSameDateAsQuote) quote.lowerLimit else null
            val isSuspended = (isSameDateAsQuote && quote.tradingStatusCode == 4) || bar.volume <= 0L

            val execCheck = if (currentOrder.orderType == OrderType.LIMIT && currentOrder.limitPrice != null) {
                AShareTradingRules.evaluateLimitOrderExecution(
                    symbol = currentOrder.symbol,
                    side = currentOrder.side,
                    limitPrice = currentOrder.limitPrice,
                    remainingQuantity = currentOrder.remainingQuantity,
                    bar = bar,
                    previousClose = prevClose,
                    explicitUpperLimit = explicitUpper,
                    explicitLowerLimit = explicitLower,
                    isSuspended = isSuspended,
                    feeConfig = currentPortfolio.feeConfig
                )
            } else {
                AShareTradingRules.evaluateNextOpenExecution(
                    symbol = currentOrder.symbol,
                    side = currentOrder.side,
                    bar = bar,
                    previousClose = prevClose,
                    explicitUpperLimit = explicitUpper,
                    explicitLowerLimit = explicitLower,
                    isSuspended = isSuspended,
                    feeConfig = currentPortfolio.feeConfig,
                    remainingQuantity = currentOrder.remainingQuantity
                )
            }

            when (execCheck) {
                is ExecutionCheckResult.Blocked -> {
                    lastBlockReason = execCheck.reason
                    continue
                }

                is ExecutionCheckResult.Fillable -> {
                    val fillQty = (execCheck.maxFillQuantity ?: currentOrder.remainingQuantity)
                        .coerceIn(1, currentOrder.remainingQuantity)
                    val markPrice = if (bar.date == todayStr && quote != null && quote.currentPrice > 0.0) {
                        quote.currentPrice
                    } else if (bar.close > 0.0) {
                        bar.close
                    } else {
                        execCheck.fillPrice
                    }
                    val snapTag = if (currentOrder.orderType == OrderType.LIMIT) "limit" else "open"
                    val snapId = "mkt_${currentOrder.symbol}_${bar.date}_${snapTag}_${AShareTradingRules.formatPrice(execCheck.fillPrice)}"
                    val priceLabel = if (execCheck.executionNote.isNotBlank()) {
                        "${bar.date} ${execCheck.executionNote}"
                    } else {
                        "${bar.date} 开盘价 ¥${AShareTradingRules.formatPrice(bar.open)}"
                    }
                    val stepOutcome = executeFillInTx(
                        tx = tx,
                        portfolio = currentPortfolio,
                        order = currentOrder,
                        tradeDate = bar.date,
                        fillQty = fillQty,
                        fillPrice = execCheck.fillPrice,
                        markPrice = markPrice,
                        marketSnapId = snapId,
                        priceBasisLabel = priceLabel,
                        now = now
                    )
                    totalFilledThisCall += stepOutcome.filledSharesThisCall
                    lastOutcomeMsg = stepOutcome.message
                    currentOrder = tx.getOrder(currentOrder.id) ?: break
                    currentPortfolio = tx.getPortfolio(currentPortfolio.id) ?: break
                    if (currentOrder.status == PaperOrderStatus.FILLED || currentOrder.status == PaperOrderStatus.REJECTED_EXECUTION) {
                        return@runAtomicTransaction SingleSettlementOutcome(
                            finalStatus = currentOrder.status,
                            message = lastOutcomeMsg,
                            filledSharesThisCall = totalFilledThisCall
                        )
                    }
                }
            }
        }

        // 到期日完整交易日保护（Clean Baseline 修复）：
        // 仅当结算日严格晚于 expireDate，或（结算日 == expireDate 且该日已收盘/历史回放）才允许判定过期，
        // 严禁在 expireDate 当日 09:31 盘中提前把跨日限价单判为过期。
        val expireDateClosedOrPassed = asOfStr > currentOrder.expireDate ||
            (asOfStr == currentOrder.expireDate &&
                (asOfStr < todayStr || !nowSh.toLocalTime().isBefore(AShareTradingCalendar.POST_CLOSE_CONFIRM_TIME)))

        // 若本轮发生了部分成交但仍有剩余股数：检查是否已达有效期，未过期则保持 PARTIALLY_FILLED 等待后续交易日
        if (totalFilledThisCall > 0) {
            if (expireDateClosedOrPassed && currentOrder.remainingQuantity > 0) {
                val expMsg = "累计成交 ${currentOrder.filledQuantity} 股，剩余 ${currentOrder.remainingQuantity} 股已达有效期（${currentOrder.expireDate}）自动过期并释放剩余冻结资金"
                expireOrderInTx(tx, currentPortfolio, currentOrder, expMsg, now)
                return@runAtomicTransaction SingleSettlementOutcome(
                    finalStatus = PaperOrderStatus.EXPIRED,
                    message = "${currentOrder.symbol} $expMsg",
                    filledSharesThisCall = totalFilledThisCall
                )
            }
            return@runAtomicTransaction SingleSettlementOutcome(
                finalStatus = currentOrder.status,
                message = lastOutcomeMsg,
                filledSharesThisCall = totalFilledThisCall
            )
        }

        // 所有候选交易日均未触发成交（未触价 / 触价未击穿 / 一字涨跌停 / 停牌 / 流动性不足）
        if (expireDateClosedOrPassed) {
            val expMsg = if (currentOrder.filledQuantity > 0) {
                "累计成交 ${currentOrder.filledQuantity} 股，剩余 ${currentOrder.remainingQuantity} 股因「$lastBlockReason」且达有效期（${currentOrder.expireDate}）自动过期"
            } else {
                "$lastBlockReason；委托已达有效期（${currentOrder.expireDate}）自动过期"
            }
            expireOrderInTx(tx, currentPortfolio, currentOrder, expMsg, now)
            return@runAtomicTransaction SingleSettlementOutcome(
                PaperOrderStatus.EXPIRED,
                "${currentOrder.symbol} $expMsg"
            )
        }

        if (currentOrder.rejectReason != lastBlockReason) {
            tx.saveOrder(currentOrder.copy(rejectReason = lastBlockReason, updatedAt = now))
            tx.appendOrderEvent(
                PaperOrderEventRecord(
                    id = "oe_${UUID.randomUUID().toString().take(10)}",
                    orderId = currentOrder.id,
                    fromStatus = currentOrder.status,
                    toStatus = currentOrder.status,
                    reason = "暂未成交，保留等待至 ${currentOrder.expireDate}：$lastBlockReason",
                    createdAt = now
                )
            )
        }
        SingleSettlementOutcome(currentOrder.status, "${currentOrder.symbol} 暂未成交：$lastBlockReason")
    }

    private fun executeFillInTx(
        tx: PaperTradingRepository.TxContext,
        portfolio: PaperPortfolioRecord,
        order: PaperOrderRecord,
        tradeDate: String,
        fillQty: Int,
        fillPrice: Double,
        markPrice: Double,
        marketSnapId: String,
        priceBasisLabel: String,
        now: String
    ): SingleSettlementOutcome {
        val qty = fillQty.coerceIn(1, order.remainingQuantity)
        val newOrderFilledQty = order.filledQuantity + qty
        val newOrderRemainingQty = (order.remainingQuantity - qty).coerceAtLeast(0)
        val isFullyFilled = newOrderRemainingQty == 0
        val nextOrderStatus = if (isFullyFilled) PaperOrderStatus.FILLED else PaperOrderStatus.PARTIALLY_FILLED
        val prevFilledNotional = (order.executedPrice ?: 0.0) * order.filledQuantity
        val weightedAvgExecPrice = AShareTradingRules.round2((prevFilledNotional + fillPrice * qty) / newOrderFilledQty)

        val gross = AShareTradingRules.round2(qty * fillPrice)
        val fees = AShareTradingRules.calculateFees(order.side, gross, portfolio.feeConfig)

        return when (order.side) {
            OrderSide.BUY -> {
                val totalNeeded = AShareTradingRules.round2(gross + fees.totalFees)
                val availableBudget = AShareTradingRules.round2(portfolio.cashBalance + order.frozenCashAmount)
                if (totalNeeded > availableBudget + 1e-6) {
                    val reason = "$priceBasisLabel 导致资金不足（需 ¥${AShareTradingRules.formatPrice(totalNeeded)}，可用 ¥${AShareTradingRules.formatPrice(availableBudget)}），拒绝成交并解冻资金"
                    rejectExecutionInTx(tx, portfolio, order, reason, now)
                    return SingleSettlementOutcome(PaperOrderStatus.REJECTED_EXECUTION, "${order.symbol} $reason")
                }

                // 严格资金守恒：已成交扣减 totalNeeded，若为部分成交仅保留剩余股数所需冻结资金，多余立刻释放回现金
                val cashPoolAfterFill = AShareTradingRules.round2(availableBudget - totalNeeded)
                val targetRemainingFreeze = if (isFullyFilled) {
                    0.0
                } else {
                    val remGross = AShareTradingRules.round2(newOrderRemainingQty * order.expectedPrice)
                    val remFees = AShareTradingRules.calculateFees(OrderSide.BUY, remGross, portfolio.feeConfig).totalFees
                    AShareTradingRules.round2(remGross + remFees)
                }
                val nextOrderFreeze = if (isFullyFilled) 0.0 else AShareTradingRules.round2(minOf(targetRemainingFreeze, cashPoolAfterFill.coerceAtLeast(0.0)))
                val newCash = AShareTradingRules.round2((cashPoolAfterFill - nextOrderFreeze).coerceAtLeast(0.0))
                val newPortfolioFrozen = AShareTradingRules.round2((portfolio.frozenCash - order.frozenCashAmount + nextOrderFreeze).coerceAtLeast(0.0))

                val existingPos = tx.getPosition(portfolio.id, order.symbol)
                val prevQty = existingPos?.quantity ?: 0
                val prevAvailable = if (existingPos != null && existingPos.lastBuyTradeDate.isNotBlank() && tradeDate > existingPos.lastBuyTradeDate) {
                    existingPos.quantity
                } else {
                    existingPos?.availableQuantity ?: 0
                }
                val newQty = prevQty + qty
                val newTotalCost = AShareTradingRules.round2((existingPos?.totalCost ?: 0.0) + totalNeeded)
                val newAvgCost = AShareTradingRules.round2(newTotalCost / newQty)
                val effectiveMark = if (markPrice > 0.0) markPrice else fillPrice
                val newMarketValue = AShareTradingRules.round2(newQty * effectiveMark)
                val newUnrealized = AShareTradingRules.round2(newMarketValue - newTotalCost)
                val newUnrealizedPct = if (newTotalCost > 0.0) AShareTradingRules.round2(newUnrealized / newTotalCost * 100.0) else 0.0

                val updatedPos = PaperPositionRecord(
                    id = existingPos?.id ?: "pos_${portfolio.id.takeLast(6)}_${order.symbol}",
                    portfolioId = portfolio.id,
                    symbol = order.symbol,
                    stockName = order.stockName,
                    secId = existingPos?.secId.orEmpty(),
                    quantity = newQty,
                    availableQuantity = prevAvailable, // T+1：当日新买入股数当日不可卖！
                    averageCost = newAvgCost,
                    totalCost = newTotalCost,
                    marketPrice = effectiveMark,
                    marketValue = newMarketValue,
                    realizedPnl = existingPos?.realizedPnl ?: 0.0,
                    unrealizedPnl = newUnrealized,
                    unrealizedPnlPct = newUnrealizedPct,
                    lastBuyTradeDate = tradeDate,
                    priceDataStatus = DataQualityStatus.NORMAL,
                    lastPriceDate = tradeDate,
                    latestAiAction = order.decisionAction.name,
                    latestAiDecisionDate = order.decisionDate,
                    openedAt = if (prevQty > 0 && existingPos != null) existingPos.openedAt else now,
                    updatedAt = now
                )
                tx.savePosition(updatedPos)

                val fill = PaperFillRecord(
                    id = "fill_${UUID.randomUUID().toString().take(10)}",
                    orderId = order.id,
                    portfolioId = portfolio.id,
                    decisionId = order.decisionId,
                    symbol = order.symbol,
                    stockName = order.stockName,
                    side = OrderSide.BUY,
                    filledQuantity = qty,
                    fillPrice = fillPrice,
                    grossAmount = gross,
                    commission = fees.commission,
                    stampDuty = fees.stampDuty,
                    transferFee = fees.transferFee,
                    totalFees = fees.totalFees,
                    netCashChange = -totalNeeded,
                    realizedPnlDelta = 0.0,
                    tradeDate = tradeDate,
                    filledAt = now,
                    marketDataSnapshotId = marketSnapId,
                    slippageRateUsed = portfolio.feeConfig.slippageRate,
                    executionRuleVersion = order.executionRuleVersion,
                    feeConfigVersion = order.feeConfigVersion,
                    modelId = order.modelId,
                    promptVersion = order.promptVersion,
                    strategyVersion = order.strategyVersion
                )
                tx.insertFill(fill)

                val partialHint = if (!isFullyFilled) {
                    "受流动性参与率限制部分成交（已成 $newOrderFilledQty/${order.requestedQuantity} 股，剩余 $newOrderRemainingQty 股排队等待至 ${order.expireDate}）"
                } else {
                    null
                }
                tx.saveOrder(
                    order.copy(
                        filledQuantity = newOrderFilledQty,
                        remainingQuantity = newOrderRemainingQty,
                        executedPrice = weightedAvgExecPrice,
                        frozenCashAmount = nextOrderFreeze,
                        lastFillTradeDate = tradeDate,
                        status = nextOrderStatus,
                        rejectReason = partialHint,
                        updatedAt = now
                    )
                )
                val fillKindLabel = if (isFullyFilled) "买入成交" else "买入部分成交"
                tx.appendOrderEvent(
                    PaperOrderEventRecord(
                        id = "oe_${UUID.randomUUID().toString().take(10)}",
                        orderId = order.id,
                        fromStatus = order.status,
                        toStatus = nextOrderStatus,
                        reason = "$priceBasisLabel：$fillKindLabel $qty 股 @ ¥${AShareTradingRules.formatPrice(fillPrice)}（费用 ¥${AShareTradingRules.formatPrice(fees.totalFees)}，累计 $newOrderFilledQty/${order.requestedQuantity} 股）",
                        createdAt = now
                    )
                )

                recomputeAndSavePortfolio(
                    tx = tx,
                    portfolio = portfolio.copy(
                        cashBalance = newCash,
                        frozenCash = newPortfolioFrozen,
                        totalFeesPaid = AShareTradingRules.round2(portfolio.totalFeesPaid + fees.totalFees),
                        updatedAt = now
                    ),
                    now = now
                )
                SingleSettlementOutcome(
                    finalStatus = nextOrderStatus,
                    message = "$fillKindLabel：${order.stockName}(${order.symbol}) $qty 股 @ ¥${AShareTradingRules.formatPrice(fillPrice)}" +
                        if (!isFullyFilled) "（剩余 $newOrderRemainingQty 股待成）" else "",
                    filledSharesThisCall = qty
                )
            }

            OrderSide.SELL -> {
                val existingPos = tx.getPosition(portfolio.id, order.symbol)
                if (existingPos == null || existingPos.quantity <= 0) {
                    val reason = "持仓已清空，无法执行卖出委托"
                    rejectExecutionInTx(tx, portfolio, order, reason, now)
                    return SingleSettlementOutcome(PaperOrderStatus.REJECTED_EXECUTION, "${order.symbol} $reason")
                }

                // T+1 强校验：买入当日 tradeDate <= lastBuyTradeDate 严禁卖出当日买入部分
                val t1Available = if (existingPos.lastBuyTradeDate.isNotBlank() && tradeDate > existingPos.lastBuyTradeDate) {
                    existingPos.quantity
                } else {
                    existingPos.availableQuantity
                }
                if (t1Available < qty) {
                    val reason = "T+1 限制：$tradeDate 可卖数量 $t1Available 股小于成交卖出数量 $qty 股，拒绝卖出"
                    rejectExecutionInTx(tx, portfolio, order, reason, now)
                    return SingleSettlementOutcome(PaperOrderStatus.REJECTED_EXECUTION, "${order.symbol} $reason")
                }

                val netCashIn = AShareTradingRules.round2(gross - fees.totalFees)
                val costBasisSold = if (qty >= existingPos.quantity) {
                    existingPos.totalCost
                } else {
                    AShareTradingRules.round2(existingPos.averageCost * qty)
                }
                val realizedDelta = AShareTradingRules.round2(netCashIn - costBasisSold)
                val holdingDays = runCatching {
                    val openDate = LocalDate.parse(existingPos.openedAt.take(10))
                    AShareTradingCalendar.tradingDaysBetween(openDate, LocalDate.parse(tradeDate)).coerceAtLeast(1)
                }.getOrNull()

                val newQty = (existingPos.quantity - qty).coerceAtLeast(0)
                val newAvailable = (t1Available - qty).coerceAtLeast(0)
                val newTotalCost = if (newQty == 0) 0.0 else AShareTradingRules.round2((existingPos.totalCost - costBasisSold).coerceAtLeast(0.0))
                val newAvgCost = if (newQty == 0) 0.0 else AShareTradingRules.round2(newTotalCost / newQty)
                val effectiveMark = if (markPrice > 0.0) markPrice else fillPrice
                val newMarketValue = if (newQty == 0) 0.0 else AShareTradingRules.round2(newQty * effectiveMark)
                val newUnrealized = if (newQty == 0) 0.0 else AShareTradingRules.round2(newMarketValue - newTotalCost)
                val newUnrealizedPct = if (newTotalCost > 0.0) AShareTradingRules.round2(newUnrealized / newTotalCost * 100.0) else 0.0

                tx.savePosition(
                    existingPos.copy(
                        quantity = newQty,
                        availableQuantity = newAvailable,
                        averageCost = newAvgCost,
                        totalCost = newTotalCost,
                        marketPrice = effectiveMark,
                        marketValue = newMarketValue,
                        realizedPnl = AShareTradingRules.round2(existingPos.realizedPnl + realizedDelta),
                        unrealizedPnl = newUnrealized,
                        unrealizedPnlPct = newUnrealizedPct,
                        priceDataStatus = DataQualityStatus.NORMAL,
                        lastPriceDate = tradeDate,
                        latestAiAction = order.decisionAction.name,
                        latestAiDecisionDate = order.decisionDate,
                        updatedAt = now
                    )
                )

                val fill = PaperFillRecord(
                    id = "fill_${UUID.randomUUID().toString().take(10)}",
                    orderId = order.id,
                    portfolioId = portfolio.id,
                    decisionId = order.decisionId,
                    symbol = order.symbol,
                    stockName = order.stockName,
                    side = OrderSide.SELL,
                    filledQuantity = qty,
                    fillPrice = fillPrice,
                    grossAmount = gross,
                    commission = fees.commission,
                    stampDuty = fees.stampDuty,
                    transferFee = fees.transferFee,
                    totalFees = fees.totalFees,
                    netCashChange = netCashIn,
                    realizedPnlDelta = realizedDelta,
                    holdingTradingDays = holdingDays,
                    tradeDate = tradeDate,
                    filledAt = now,
                    marketDataSnapshotId = marketSnapId,
                    slippageRateUsed = portfolio.feeConfig.slippageRate,
                    executionRuleVersion = order.executionRuleVersion,
                    feeConfigVersion = order.feeConfigVersion,
                    modelId = order.modelId,
                    promptVersion = order.promptVersion,
                    strategyVersion = order.strategyVersion
                )
                tx.insertFill(fill)

                val partialHint = if (!isFullyFilled) {
                    "受流动性参与率限制部分成交（已卖 $newOrderFilledQty/${order.requestedQuantity} 股，剩余 $newOrderRemainingQty 股排队等待至 ${order.expireDate}）"
                } else {
                    null
                }
                tx.saveOrder(
                    order.copy(
                        filledQuantity = newOrderFilledQty,
                        remainingQuantity = newOrderRemainingQty,
                        executedPrice = weightedAvgExecPrice,
                        lastFillTradeDate = tradeDate,
                        status = nextOrderStatus,
                        rejectReason = partialHint,
                        updatedAt = now
                    )
                )
                val fillKindLabel = if (isFullyFilled) "卖出成交" else "卖出部分成交"
                tx.appendOrderEvent(
                    PaperOrderEventRecord(
                        id = "oe_${UUID.randomUUID().toString().take(10)}",
                        orderId = order.id,
                        fromStatus = order.status,
                        toStatus = nextOrderStatus,
                        reason = "$priceBasisLabel：$fillKindLabel $qty 股 @ ¥${AShareTradingRules.formatPrice(fillPrice)}（费用 ¥${AShareTradingRules.formatPrice(fees.totalFees)}，已实现盈亏 ¥${AShareTradingRules.formatPrice(realizedDelta)}，累计 $newOrderFilledQty/${order.requestedQuantity} 股）",
                        createdAt = now
                    )
                )

                recomputeAndSavePortfolio(
                    tx = tx,
                    portfolio = portfolio.copy(
                        cashBalance = AShareTradingRules.round2(portfolio.cashBalance + netCashIn),
                        realizedPnl = AShareTradingRules.round2(portfolio.realizedPnl + realizedDelta),
                        totalFeesPaid = AShareTradingRules.round2(portfolio.totalFeesPaid + fees.totalFees),
                        updatedAt = now
                    ),
                    now = now
                )
                SingleSettlementOutcome(
                    finalStatus = nextOrderStatus,
                    message = "$fillKindLabel：${order.stockName}(${order.symbol}) $qty 股 @ ¥${AShareTradingRules.formatPrice(fillPrice)}（盈亏 ¥${AShareTradingRules.formatPrice(realizedDelta)}）" +
                        if (!isFullyFilled) "（剩余 $newOrderRemainingQty 股待成）" else "",
                    filledSharesThisCall = qty
                )
            }
        }
    }

    private fun expireOrderInTx(
        tx: PaperTradingRepository.TxContext,
        portfolio: PaperPortfolioRecord,
        order: PaperOrderRecord,
        reason: String,
        now: String
    ) {
        val release = order.frozenCashAmount
        tx.saveOrder(
            order.copy(
                status = PaperOrderStatus.EXPIRED,
                remainingQuantity = 0,
                rejectReason = reason,
                frozenCashAmount = 0.0,
                updatedAt = now
            )
        )
        tx.appendOrderEvent(
            PaperOrderEventRecord(
                id = "oe_${UUID.randomUUID().toString().take(10)}",
                orderId = order.id,
                fromStatus = order.status,
                toStatus = PaperOrderStatus.EXPIRED,
                reason = reason,
                createdAt = now
            )
        )
        if (release > 0.0) {
            recomputeAndSavePortfolio(
                tx = tx,
                portfolio = portfolio.copy(
                    cashBalance = AShareTradingRules.round2(portfolio.cashBalance + release),
                    frozenCash = AShareTradingRules.round2((portfolio.frozenCash - release).coerceAtLeast(0.0)),
                    updatedAt = now
                ),
                now = now
            )
        }
    }

    private fun rejectExecutionInTx(
        tx: PaperTradingRepository.TxContext,
        portfolio: PaperPortfolioRecord,
        order: PaperOrderRecord,
        reason: String,
        now: String
    ) {
        val release = order.frozenCashAmount
        tx.saveOrder(
            order.copy(
                status = PaperOrderStatus.REJECTED_EXECUTION,
                rejectReason = reason,
                frozenCashAmount = 0.0,
                updatedAt = now
            )
        )
        tx.appendOrderEvent(
            PaperOrderEventRecord(
                id = "oe_${UUID.randomUUID().toString().take(10)}",
                orderId = order.id,
                fromStatus = PaperOrderStatus.PENDING,
                toStatus = PaperOrderStatus.REJECTED_EXECUTION,
                reason = reason,
                createdAt = now
            )
        )
        if (release > 0.0) {
            recomputeAndSavePortfolio(
                tx = tx,
                portfolio = portfolio.copy(
                    cashBalance = AShareTradingRules.round2(portfolio.cashBalance + release),
                    frozenCash = AShareTradingRules.round2((portfolio.frozenCash - release).coerceAtLeast(0.0)),
                    updatedAt = now
                ),
                now = now
            )
        }
    }

    private fun recomputeAndSavePortfolio(
        tx: PaperTradingRepository.TxContext,
        portfolio: PaperPortfolioRecord,
        now: String
    ) {
        val openPositions = tx.listPositions(portfolio.id, includeZero = false)
        val totalPosValue = AShareTradingRules.round2(openPositions.sumOf { it.marketValue })
        val totalUnrealized = AShareTradingRules.round2(openPositions.sumOf { it.unrealizedPnl })
        val totalAsset = AShareTradingRules.round2(portfolio.cashBalance + portfolio.frozenCash + totalPosValue)

        // 更新单只持仓权重占比
        for (pos in openPositions) {
            val weight = if (totalAsset > 0.0) AShareTradingRules.round2(pos.marketValue / totalAsset * 10000.0) / 10000.0 else 0.0
            if (weight != pos.weightRatio) {
                tx.savePosition(pos.copy(weightRatio = weight, updatedAt = now))
            }
        }

        tx.savePortfolio(
            portfolio.copy(
                positionMarketValue = totalPosValue,
                unrealizedPnl = totalUnrealized,
                totalAsset = totalAsset,
                updatedAt = now
            )
        )
    }
}
