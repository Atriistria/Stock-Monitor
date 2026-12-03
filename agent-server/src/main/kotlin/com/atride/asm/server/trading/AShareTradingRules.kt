package com.atride.asm.server.trading

import com.atride.asm.server.domain.AgentVersions
import com.atride.asm.server.domain.DailyBar
import com.atride.asm.server.domain.FeeAndSlippageConfig
import com.atride.asm.server.domain.OrderSide
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

enum class SecurityBoard(
    val label: String,
    val priceLimitRatio: Double,
    val minBuyUnit: Int,
    val buyStepUnit: Int
) {
    /**
     * 沪深主板（含 2026-07-06 起生效的新规：主板 ST 及 *ST 涨跌幅同样为 10%）。
     */
    MAIN_BOARD("沪深主板", 0.10, 100, 100),

    /**
     * 创业板（300/301 开头）：涨跌幅 20%，买入 100 股整数倍。
     */
    CHINEXT("创业板", 0.20, 100, 100),

    /**
     * 科创板（688 开头）：涨跌幅 20%，单笔买入申报不少于 200 股，超过 200 股可按 1 股递增。
     */
    STAR("科创板", 0.20, 200, 1)
}

data class CalculatedFees(
    val commission: Double,
    val stampDuty: Double,
    val transferFee: Double,
    val otherFees: Double = 0.0
) {
    val totalFees: Double get() = AShareTradingRules.round2(commission + stampDuty + transferFee + otherFees)
}

sealed interface ExecutionCheckResult {
    data class Fillable(
        val fillPrice: Double,
        val upperLimit: Double?,
        val lowerLimit: Double?,
        val maxFillQuantity: Int? = null,
        val executionNote: String = ""
    ) : ExecutionCheckResult

    data class Blocked(
        val reason: String,
        val isDataMissing: Boolean = false
    ) : ExecutionCheckResult
}

/**
 * 沪深 A 股确定性交易规则层（版本：CN_A_2026_07，遵循 2026-07-06 施行之上交所/深交所交易规则修订版）。
 * 所有规则独立于 AI Prompt 与 UI，可按证券类别和费率配置版本追溯。
 */
object AShareTradingRules {

    const val RULE_VERSION: String = AgentVersions.TRADING_RULE_VERSION
    const val PRICE_TICK: Double = 0.01

    private val SUPPORTED_A_SHARE = Regex("^[036]\\d{5}$")

    fun isSupportedAShare(symbol: String): Boolean = SUPPORTED_A_SHARE.matches(symbol.trim())

    fun classifyBoard(symbol: String): SecurityBoard {
        val clean = symbol.trim()
        return when {
            clean.startsWith("688") || clean.startsWith("689") -> SecurityBoard.STAR
            clean.startsWith("300") || clean.startsWith("301") -> SecurityBoard.CHINEXT
            else -> SecurityBoard.MAIN_BOARD
        }
    }

    /**
     * 按证券类别买入申报单位向下取整。
     * 主板/创业板：100 股整数倍；科创板：>= 200 股（不足 200 股返回 0）。
     */
    fun alignBuyQuantity(rawShares: Int, symbol: String): Int {
        if (rawShares <= 0) return 0
        val board = classifyBoard(symbol)
        if (rawShares < board.minBuyUnit) return 0
        return if (board.buyStepUnit == 1) {
            rawShares
        } else {
            (rawShares / board.buyStepUnit) * board.buyStepUnit
        }
    }

    /**
     * 按允许总金额（含估算买入手续费）反推合法最大买入股数，严禁超预算绕过风控。
     */
    fun computeMaxAffordableBuyShares(
        allowedTotalBudgetCny: Double,
        estimatedFillPrice: Double,
        symbol: String,
        feeConfig: FeeAndSlippageConfig
    ): Int {
        if (allowedTotalBudgetCny <= 0.0 || estimatedFillPrice <= 0.0) return 0
        val roughMax = floor(allowedTotalBudgetCny / estimatedFillPrice).toInt()
        var candidate = alignBuyQuantity(roughMax, symbol)
        val board = classifyBoard(symbol)
        while (candidate >= board.minBuyUnit) {
            val gross = round2(candidate * estimatedFillPrice)
            val fees = calculateFees(OrderSide.BUY, gross, feeConfig).totalFees
            if (gross + fees <= allowedTotalBudgetCny + 1e-6) {
                return candidate
            }
            candidate = if (board.buyStepUnit == 1) candidate - 1 else candidate - board.buyStepUnit
        }
        return 0
    }

    /**
     * 按 2026 A 股规则对齐减仓/卖出股数（卖出零股须一次性卖完，不超过 availableQuantity）。
     */
    fun alignSellQuantity(
        availableQuantity: Int,
        targetRatio: Double
    ): Int {
        if (availableQuantity <= 0 || targetRatio <= 0.0) return 0
        if (targetRatio >= 0.999) return availableQuantity
        if (availableQuantity <= 100) return availableQuantity
        val raw = floor(availableQuantity * targetRatio).toInt()
        val aligned = (raw / 100) * 100
        return when {
            aligned <= 0 -> minOf(100, availableQuantity)
            availableQuantity - aligned in 1..99 -> availableQuantity // 避免留下不足 1 手且仍需清仓的碎片
            else -> aligned.coerceAtMost(availableQuantity)
        }
    }

    fun calculateFees(
        side: OrderSide,
        grossAmount: Double,
        feeConfig: FeeAndSlippageConfig
    ): CalculatedFees {
        if (grossAmount <= 0.0) return CalculatedFees(0.0, 0.0, 0.0)
        val rawComm = grossAmount * feeConfig.commissionRate
        val commission = round2(max(rawComm, feeConfig.minCommissionCny))
        val stampDuty = if (side == OrderSide.SELL) round2(grossAmount * feeConfig.stampDutyRate) else 0.0
        val transferFee = round2(grossAmount * feeConfig.transferFeeRate)
        return CalculatedFees(
            commission = commission,
            stampDuty = stampDuty,
            transferFee = transferFee
        )
    }

    /**
     * V1 流动性参与率约束：基于市场真实成交量（volumeLots 单位为「手」，1 手 = 100 股）计算单日/单次允许成交的最大合法股数。
     * - 当可成交上限 >= remainingQuantity 时返回全量；
     * - 当可成交上限 < remainingQuantity 时按 A 股交易单位向下取整触发真实部分成交（PARTIALLY_FILLED）；
     * - 若连最小申报单位都不足则返回 0（保守不成交，绝不放宽条件）。
     */
    fun computeVolumeCappedFillQuantity(
        symbol: String,
        side: OrderSide,
        remainingQuantity: Int,
        volumeLots: Long,
        maxParticipationRate: Double
    ): Int {
        if (remainingQuantity <= 0 || volumeLots <= 0L) return 0
        val safeRate = maxParticipationRate.coerceIn(0.001, 1.0)
        val marketShares = volumeLots.toDouble() * 100.0
        val capShares = floor(marketShares * safeRate).toLong().coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        if (capShares >= remainingQuantity) return remainingQuantity
        return when (side) {
            OrderSide.BUY -> alignBuyQuantity(capShares, symbol)
            OrderSide.SELL -> {
                if (remainingQuantity < 100) {
                    // A 股不足 100 股的零股必须一次性卖出
                    if (capShares >= remainingQuantity) remainingQuantity else 0
                } else {
                    (capShares / 100) * 100
                }
            }
        }
    }

    /**
     * 计算次日开盘模拟成交价并严格校验停牌、行情完整性、一字涨跌停与 V1 流动性参与率。
     * 严禁使用复权价，必须传入 fqt=0 原始未复权日线！
     */
    fun evaluateNextOpenExecution(
        symbol: String,
        side: OrderSide,
        bar: DailyBar?,
        previousClose: Double?,
        explicitUpperLimit: Double?,
        explicitLowerLimit: Double?,
        isSuspended: Boolean,
        feeConfig: FeeAndSlippageConfig,
        remainingQuantity: Int? = null
    ): ExecutionCheckResult {
        if (!isSupportedAShare(symbol)) {
            return ExecutionCheckResult.Blocked("标的 $symbol 不在 V1 沪深 A 股支持范围内")
        }
        if (bar == null) {
            return ExecutionCheckResult.Blocked("下一交易日原始开盘行情暂未就绪或缺失", isDataMissing = true)
        }
        if (isSuspended || bar.volume <= 0L) {
            return ExecutionCheckResult.Blocked("标的 ${bar.date} 停牌或零成交，无法模拟成交")
        }
        if (bar.open <= 0.0 || bar.high <= 0.0 || bar.low <= 0.0 || bar.close <= 0.0 || bar.high < bar.low) {
            return ExecutionCheckResult.Blocked("标的 ${bar.date} OHLC 行情异常，保守拒绝成交", isDataMissing = true)
        }

        val board = classifyBoard(symbol)
        val upperLimit = explicitUpperLimit?.takeIf { it > 0.0 }
            ?: previousClose?.takeIf { it > 0.0 }?.let { round2(it * (1.0 + board.priceLimitRatio)) }
        val lowerLimit = explicitLowerLimit?.takeIf { it > 0.0 }
            ?: previousClose?.takeIf { it > 0.0 }?.let { round2(it * (1.0 - board.priceLimitRatio)) }

        val isFlatDay = abs(bar.high - bar.low) <= 0.005

        if (side == OrderSide.BUY && upperLimit != null) {
            val isOneWordLimitUp = isFlatDay && bar.open >= upperLimit - 0.005
            if (isOneWordLimitUp) {
                return ExecutionCheckResult.Blocked(
                    "${bar.date} 一字涨停（开=高=低≈涨停价 ${formatPrice(upperLimit)}），日线无法判断排队成交，保守不成交"
                )
            }
            if (bar.open >= upperLimit - 0.005) {
                return ExecutionCheckResult.Blocked(
                    "${bar.date} 开盘价 ${formatPrice(bar.open)} 已达涨停价 ${formatPrice(upperLimit)}，买入无法可靠成交"
                )
            }
        }

        if (side == OrderSide.SELL && lowerLimit != null) {
            val isOneWordLimitDown = isFlatDay && bar.open <= lowerLimit + 0.005
            if (isOneWordLimitDown) {
                return ExecutionCheckResult.Blocked(
                    "${bar.date} 一字跌停（开=高=低≈跌停价 ${formatPrice(lowerLimit)}），日线无法判断排队成交，保守不成交"
                )
            }
            if (bar.open <= lowerLimit + 0.005) {
                return ExecutionCheckResult.Blocked(
                    "${bar.date} 开盘价 ${formatPrice(bar.open)} 已达跌停价 ${formatPrice(lowerLimit)}，卖出无法可靠成交"
                )
            }
        }

        val rawFillPrice = when (side) {
            OrderSide.BUY -> round2(bar.open * (1.0 + feeConfig.slippageRate))
            OrderSide.SELL -> round2(bar.open * (1.0 - feeConfig.slippageRate))
        }

        if (side == OrderSide.BUY && upperLimit != null && rawFillPrice > upperLimit + 0.001) {
            return ExecutionCheckResult.Blocked(
                "含滑点买入价 ${formatPrice(rawFillPrice)} 超过当日涨停价 ${formatPrice(upperLimit)}，阻止成交"
            )
        }
        if (side == OrderSide.SELL && lowerLimit != null && rawFillPrice < lowerLimit - 0.001) {
            return ExecutionCheckResult.Blocked(
                "含滑点卖出价 ${formatPrice(rawFillPrice)} 低于当日跌停价 ${formatPrice(lowerLimit)}，阻止成交"
            )
        }

        val cappedQty = remainingQuantity?.takeIf { it > 0 }?.let { rem ->
            val q = computeVolumeCappedFillQuantity(
                symbol = symbol,
                side = side,
                remainingQuantity = rem,
                volumeLots = bar.volume,
                maxParticipationRate = feeConfig.maxVolumeParticipationRate
            )
            if (q <= 0) {
                return ExecutionCheckResult.Blocked(
                    "${bar.date} 流动性不足（成交 ${bar.volume} 手 × 参与率 ${formatPrice(feeConfig.maxVolumeParticipationRate * 100)}% 不足最小成交单位），保守暂不成交"
                )
            }
            q
        }

        return ExecutionCheckResult.Fillable(
            fillPrice = rawFillPrice,
            upperLimit = upperLimit,
            lowerLimit = lowerLimit,
            maxFillQuantity = cappedQty
        )
    }

    /**
     * V1 日线严格限价撮合（保守触价原则 + 流动性参与率部分成交）：
     * - 买入限价 L：仅当开盘价严格低于 L（按 min(L, open*(1+滑点)) 成交）或当日最低价严格跌破 L（low < L，按 L 成交）才确认成交；
     *   若 low == L 仅触价未击穿，默认 conservativeLimitTouch=true 时保守不成交！
     * - 卖出限价 L：仅当开盘价严格高于 L（按 max(L, open*(1-滑点)) 成交）或当日最高价严格突破 L（high > L，按 L 成交）才确认成交；
     *   若 high == L 仅触价未突破，默认保守不成交！
     * - 严守涨跌停、停牌与成交量参与率限制，绝不为 AI 盈利放宽条件。
     */
    fun evaluateLimitOrderExecution(
        symbol: String,
        side: OrderSide,
        limitPrice: Double,
        remainingQuantity: Int,
        bar: DailyBar?,
        previousClose: Double?,
        explicitUpperLimit: Double?,
        explicitLowerLimit: Double?,
        isSuspended: Boolean,
        feeConfig: FeeAndSlippageConfig
    ): ExecutionCheckResult {
        if (!isSupportedAShare(symbol)) {
            return ExecutionCheckResult.Blocked("标的 $symbol 不在 V1 沪深 A 股支持范围内")
        }
        val alignedLimit = round2(limitPrice)
        if (alignedLimit <= 0.0) {
            return ExecutionCheckResult.Blocked("限价金额非法（$limitPrice）")
        }
        if (bar == null) {
            return ExecutionCheckResult.Blocked("交易日原始日线行情暂未就绪或缺失", isDataMissing = true)
        }
        if (isSuspended || bar.volume <= 0L) {
            return ExecutionCheckResult.Blocked("标的 ${bar.date} 停牌或零成交，限价单无法成交")
        }
        if (bar.open <= 0.0 || bar.high <= 0.0 || bar.low <= 0.0 || bar.close <= 0.0 || bar.high < bar.low) {
            return ExecutionCheckResult.Blocked("标的 ${bar.date} OHLC 行情异常，保守拒绝成交", isDataMissing = true)
        }

        val board = classifyBoard(symbol)
        val upperLimit = explicitUpperLimit?.takeIf { it > 0.0 }
            ?: previousClose?.takeIf { it > 0.0 }?.let { round2(it * (1.0 + board.priceLimitRatio)) }
        val lowerLimit = explicitLowerLimit?.takeIf { it > 0.0 }
            ?: previousClose?.takeIf { it > 0.0 }?.let { round2(it * (1.0 - board.priceLimitRatio)) }

        val isFlatDay = abs(bar.high - bar.low) <= 0.005
        if (side == OrderSide.BUY && upperLimit != null && isFlatDay && bar.open >= upperLimit - 0.005) {
            return ExecutionCheckResult.Blocked("${bar.date} 一字涨停，买入限价单无法排队成交")
        }
        if (side == OrderSide.SELL && lowerLimit != null && isFlatDay && bar.open <= lowerLimit + 0.005) {
            return ExecutionCheckResult.Blocked("${bar.date} 一字跌停，卖出限价单无法排队成交")
        }

        val (fillPrice, note) = when (side) {
            OrderSide.BUY -> {
                if (lowerLimit != null && alignedLimit < lowerLimit - 0.005) {
                    return ExecutionCheckResult.Blocked(
                        "${bar.date} 买入限价 ¥${formatPrice(alignedLimit)} 低于当日跌停价 ¥${formatPrice(lowerLimit)}，当日未触价"
                    )
                }
                when {
                    bar.open < alignedLimit - 0.001 -> {
                        if (upperLimit != null && bar.open >= upperLimit - 0.005) {
                            return ExecutionCheckResult.Blocked("${bar.date} 开盘即涨停，无法确认买入成交")
                        }
                        val px = min(alignedLimit, round2(bar.open * (1.0 + feeConfig.slippageRate)))
                        px to "开盘价 ¥${formatPrice(bar.open)} 优于买入限价 ¥${formatPrice(alignedLimit)}，按开盘+滑点成交"
                    }
                    bar.low < alignedLimit - 0.001 -> {
                        alignedLimit to "最低价 ¥${formatPrice(bar.low)} 严格击穿买入限价 ¥${formatPrice(alignedLimit)}，按限价成交"
                    }
                    abs(bar.low - alignedLimit) <= 0.001 -> {
                        if (feeConfig.conservativeLimitTouch) {
                            return ExecutionCheckResult.Blocked(
                                "${bar.date} 最低价 ¥${formatPrice(bar.low)} 仅触及买入限价 ¥${formatPrice(alignedLimit)} 但未击穿，按保守成交原则不确认成交"
                            )
                        }
                        alignedLimit to "触及买入限价 ¥${formatPrice(alignedLimit)} 成交"
                    }
                    else -> {
                        return ExecutionCheckResult.Blocked(
                            "${bar.date} 最低价 ¥${formatPrice(bar.low)} 高于买入限价 ¥${formatPrice(alignedLimit)}，未触价"
                        )
                    }
                }
            }

            OrderSide.SELL -> {
                if (upperLimit != null && alignedLimit > upperLimit + 0.005) {
                    return ExecutionCheckResult.Blocked(
                        "${bar.date} 卖出限价 ¥${formatPrice(alignedLimit)} 高于当日涨停价 ¥${formatPrice(upperLimit)}，当日未触价"
                    )
                }
                when {
                    bar.open > alignedLimit + 0.001 -> {
                        if (lowerLimit != null && bar.open <= lowerLimit + 0.005) {
                            return ExecutionCheckResult.Blocked("${bar.date} 开盘即跌停，无法确认卖出成交")
                        }
                        val px = max(alignedLimit, round2(bar.open * (1.0 - feeConfig.slippageRate)))
                        px to "开盘价 ¥${formatPrice(bar.open)} 优于卖出限价 ¥${formatPrice(alignedLimit)}，按开盘-滑点成交"
                    }
                    bar.high > alignedLimit + 0.001 -> {
                        alignedLimit to "最高价 ¥${formatPrice(bar.high)} 严格突破卖出限价 ¥${formatPrice(alignedLimit)}，按限价成交"
                    }
                    abs(bar.high - alignedLimit) <= 0.001 -> {
                        if (feeConfig.conservativeLimitTouch) {
                            return ExecutionCheckResult.Blocked(
                                "${bar.date} 最高价 ¥${formatPrice(bar.high)} 仅触及卖出限价 ¥${formatPrice(alignedLimit)} 但未突破，按保守成交原则不确认成交"
                            )
                        }
                        alignedLimit to "触及卖出限价 ¥${formatPrice(alignedLimit)} 成交"
                    }
                    else -> {
                        return ExecutionCheckResult.Blocked(
                            "${bar.date} 最高价 ¥${formatPrice(bar.high)} 低于卖出限价 ¥${formatPrice(alignedLimit)}，未触价"
                        )
                    }
                }
            }
        }

        val cappedQty = computeVolumeCappedFillQuantity(
            symbol = symbol,
            side = side,
            remainingQuantity = remainingQuantity,
            volumeLots = bar.volume,
            maxParticipationRate = feeConfig.maxVolumeParticipationRate
        )
        if (cappedQty <= 0) {
            return ExecutionCheckResult.Blocked(
                "${bar.date} 流动性不足（成交 ${bar.volume} 手 × 参与率 ${formatPrice(feeConfig.maxVolumeParticipationRate * 100)}% 不足最小成交单位），保守暂不成交"
            )
        }

        return ExecutionCheckResult.Fillable(
            fillPrice = fillPrice,
            upperLimit = upperLimit,
            lowerLimit = lowerLimit,
            maxFillQuantity = cappedQty,
            executionNote = note
        )
    }

    /**
     * 盘中实时现价市价撮合校验（09:30–11:30 / 13:00–15:00）：
     * - 严格按此刻实时最新价 currentPrice ± 滑点成交，绝不回溯 09:30 开盘价；
     * - 校验停牌、实时封涨停/封跌停与流动性参与率。
     */
    fun evaluateLiveIntradayExecution(
        symbol: String,
        side: OrderSide,
        currentPrice: Double,
        previousClose: Double?,
        explicitUpperLimit: Double?,
        explicitLowerLimit: Double?,
        isSuspended: Boolean,
        feeConfig: FeeAndSlippageConfig,
        remainingQuantity: Int? = null,
        volumeLots: Long = 0L
    ): ExecutionCheckResult {
        if (!isSupportedAShare(symbol)) {
            return ExecutionCheckResult.Blocked("标的 $symbol 不在 V1 沪深 A 股支持范围内")
        }
        if (isSuspended) {
            return ExecutionCheckResult.Blocked("标的当前处于停牌状态，盘中无法成交")
        }
        if (currentPrice <= 0.0 || currentPrice.isNaN() || currentPrice.isInfinite()) {
            return ExecutionCheckResult.Blocked("实时行情价格缺失或异常，暂不成交", isDataMissing = true)
        }

        val board = classifyBoard(symbol)
        val upperLimit = explicitUpperLimit?.takeIf { it > 0.0 }
            ?: previousClose?.takeIf { it > 0.0 }?.let { round2(it * (1.0 + board.priceLimitRatio)) }
        val lowerLimit = explicitLowerLimit?.takeIf { it > 0.0 }
            ?: previousClose?.takeIf { it > 0.0 }?.let { round2(it * (1.0 - board.priceLimitRatio)) }

        if (side == OrderSide.BUY && upperLimit != null && currentPrice >= upperLimit - 0.005) {
            return ExecutionCheckResult.Blocked(
                "盘中已封涨停（实时价 ¥${formatPrice(currentPrice)} ≈ 涨停价 ¥${formatPrice(upperLimit)}），无法排队买入"
            )
        }
        if (side == OrderSide.SELL && lowerLimit != null && currentPrice <= lowerLimit + 0.005) {
            return ExecutionCheckResult.Blocked(
                "盘中已封跌停（实时价 ¥${formatPrice(currentPrice)} ≈ 跌停价 ¥${formatPrice(lowerLimit)}），无法排队卖出"
            )
        }

        val rawFillPrice = when (side) {
            OrderSide.BUY -> round2(currentPrice * (1.0 + feeConfig.slippageRate))
            OrderSide.SELL -> round2(currentPrice * (1.0 - feeConfig.slippageRate))
        }
        val clampedFillPrice = when {
            side == OrderSide.BUY && upperLimit != null && rawFillPrice > upperLimit -> upperLimit
            side == OrderSide.SELL && lowerLimit != null && rawFillPrice < lowerLimit -> lowerLimit
            else -> rawFillPrice
        }

        val cappedQty = if (remainingQuantity != null && remainingQuantity > 0 && volumeLots > 0L) {
            val q = computeVolumeCappedFillQuantity(
                symbol = symbol,
                side = side,
                remainingQuantity = remainingQuantity,
                volumeLots = volumeLots,
                maxParticipationRate = feeConfig.maxVolumeParticipationRate
            )
            if (q <= 0) {
                return ExecutionCheckResult.Blocked(
                    "盘中累计成交量不足（${volumeLots} 手 × 参与率 ${formatPrice(feeConfig.maxVolumeParticipationRate * 100)}% 不足最小成交单位），保守暂不成交"
                )
            }
            q
        } else {
            remainingQuantity
        }

        return ExecutionCheckResult.Fillable(
            fillPrice = clampedFillPrice,
            upperLimit = upperLimit,
            lowerLimit = lowerLimit,
            maxFillQuantity = cappedQty
        )
    }

    /**
     * 盘中实时限价撮合校验（严格只看此刻实时现价 currentPrice，绝不回溯下单前已经发生过的日内高低点！）：
     * - 买入限价 L：仅当 currentPrice < L 时确认成交，currentPrice == L 按保守原则暂不成交；
     * - 卖出限价 L：仅当 currentPrice > L 时确认成交，currentPrice == L 按保守原则暂不成交。
     */
    fun evaluateLiveLimitOrderExecution(
        symbol: String,
        side: OrderSide,
        limitPrice: Double,
        remainingQuantity: Int,
        currentPrice: Double,
        previousClose: Double?,
        explicitUpperLimit: Double?,
        explicitLowerLimit: Double?,
        isSuspended: Boolean,
        feeConfig: FeeAndSlippageConfig,
        volumeLots: Long = 0L
    ): ExecutionCheckResult {
        if (!isSupportedAShare(symbol)) {
            return ExecutionCheckResult.Blocked("标的 $symbol 不在 V1 沪深 A 股支持范围内")
        }
        val alignedLimit = round2(limitPrice)
        if (alignedLimit <= 0.0) {
            return ExecutionCheckResult.Blocked("限价金额非法（$limitPrice）")
        }
        if (isSuspended) {
            return ExecutionCheckResult.Blocked("标的当前处于停牌状态，盘中无法成交")
        }
        if (currentPrice <= 0.0 || currentPrice.isNaN() || currentPrice.isInfinite()) {
            return ExecutionCheckResult.Blocked("实时行情价格缺失或异常，暂不成交", isDataMissing = true)
        }

        val board = classifyBoard(symbol)
        val upperLimit = explicitUpperLimit?.takeIf { it > 0.0 }
            ?: previousClose?.takeIf { it > 0.0 }?.let { round2(it * (1.0 + board.priceLimitRatio)) }
        val lowerLimit = explicitLowerLimit?.takeIf { it > 0.0 }
            ?: previousClose?.takeIf { it > 0.0 }?.let { round2(it * (1.0 - board.priceLimitRatio)) }

        if (side == OrderSide.BUY && upperLimit != null && currentPrice >= upperLimit - 0.005) {
            return ExecutionCheckResult.Blocked("盘中已封涨停，买入限价单无法排队成交")
        }
        if (side == OrderSide.SELL && lowerLimit != null && currentPrice <= lowerLimit + 0.005) {
            return ExecutionCheckResult.Blocked("盘中已封跌停，卖出限价单无法排队成交")
        }

        val (fillPrice, note) = when (side) {
            OrderSide.BUY -> when {
                currentPrice < alignedLimit - 0.001 -> {
                    val px = min(alignedLimit, round2(currentPrice * (1.0 + feeConfig.slippageRate)))
                    px to "盘中实时价 ¥${formatPrice(currentPrice)} 低于买入限价 ¥${formatPrice(alignedLimit)}，按实时+滑点成交"
                }
                abs(currentPrice - alignedLimit) <= 0.001 -> {
                    if (feeConfig.conservativeLimitTouch) {
                        return ExecutionCheckResult.Blocked(
                            "盘中实时价 ¥${formatPrice(currentPrice)} 仅触及买入限价 ¥${formatPrice(alignedLimit)} 未击穿，按保守原则暂不成交"
                        )
                    }
                    alignedLimit to "盘中触及买入限价 ¥${formatPrice(alignedLimit)} 成交"
                }
                else -> return ExecutionCheckResult.Blocked(
                    "盘中实时价 ¥${formatPrice(currentPrice)} 高于买入限价 ¥${formatPrice(alignedLimit)}，限价挂单等待回落"
                )
            }

            OrderSide.SELL -> when {
                currentPrice > alignedLimit + 0.001 -> {
                    val px = max(alignedLimit, round2(currentPrice * (1.0 - feeConfig.slippageRate)))
                    px to "盘中实时价 ¥${formatPrice(currentPrice)} 高于卖出限价 ¥${formatPrice(alignedLimit)}，按实时-滑点成交"
                }
                abs(currentPrice - alignedLimit) <= 0.001 -> {
                    if (feeConfig.conservativeLimitTouch) {
                        return ExecutionCheckResult.Blocked(
                            "盘中实时价 ¥${formatPrice(currentPrice)} 仅触及卖出限价 ¥${formatPrice(alignedLimit)} 未突破，按保守原则暂不成交"
                        )
                    }
                    alignedLimit to "盘中触及卖出限价 ¥${formatPrice(alignedLimit)} 成交"
                }
                else -> return ExecutionCheckResult.Blocked(
                    "盘中实时价 ¥${formatPrice(currentPrice)} 低于卖出限价 ¥${formatPrice(alignedLimit)}，限价挂单等待触价"
                )
            }
        }

        val cappedQty = if (volumeLots > 0L) {
            val q = computeVolumeCappedFillQuantity(
                symbol = symbol,
                side = side,
                remainingQuantity = remainingQuantity,
                volumeLots = volumeLots,
                maxParticipationRate = feeConfig.maxVolumeParticipationRate
            )
            if (q <= 0) {
                return ExecutionCheckResult.Blocked(
                    "盘中累计成交量不足（${volumeLots} 手 × 参与率 ${formatPrice(feeConfig.maxVolumeParticipationRate * 100)}% 不足最小成交单位），保守暂不成交"
                )
            }
            q
        } else {
            remainingQuantity
        }

        return ExecutionCheckResult.Fillable(
            fillPrice = fillPrice,
            upperLimit = upperLimit,
            lowerLimit = lowerLimit,
            maxFillQuantity = cappedQty,
            executionNote = note
        )
    }

    fun round2(value: Double): Double = round(value * 100.0) / 100.0

    fun formatPrice(value: Double): String = String.format("%.2f", value)
}
