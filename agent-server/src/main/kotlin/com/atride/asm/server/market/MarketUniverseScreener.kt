package com.atride.asm.server.market

import com.atride.asm.server.trading.AShareTradingRules
import java.util.Locale
import kotlin.random.Random

/**
 * 全市场活跃 A 股本地内存筛查与宽幅分桶探索引擎（零额外外部 API 流量）：
 * - 在服务端内存池（1500~3500 只活跃股）上做硬边界过滤、多条件查询、翻页和分层随机抽样；
 * - 构造「涨幅靠前（非涨停）+ 跌幅靠前（非跌停）+ 池外按大/中/小盘分层随机探索」三桶宽幅截面；
 * - 输出极简管道符紧凑行（~20 tokens/只），260 只候选仅占 ~5k tokens，兼顾视野宽度与低成本。
 */
object MarketUniverseScreener {

    const val COMPACT_COLUMNS = "code|name|board(M/CY/KC)|price|chg%|turn%|amtYi|capYi|pe"

    data class BroadBucketsResult(
        val rawUniverseCount: Int,
        val investableCount: Int,
        val liquidPoolCount: Int,
        val effectiveMinTurnoverYi: Double,
        val gainers: List<MarketCandidateStock>,
        val losers: List<MarketCandidateStock>,
        val randomExplore: List<MarketCandidateStock>
    ) {
        val allCandidates: List<MarketCandidateStock>
            get() = gainers + losers + randomExplore
    }

    data class PoolQueryParams(
        val sortBy: MarketScreenSort = MarketScreenSort.TURNOVER,
        val maxPrice: Double = 0.0,
        val minTurnoverYi: Double = 1.0,
        val minChangePct: Double = -19.5,
        val maxChangePct: Double = 19.5,
        val minMarketCapYi: Double = 0.0,
        val maxMarketCapYi: Double = 0.0,
        val minTurnoverRatePct: Double = 0.0,
        val maxPe: Double = 0.0,
        val page: Int = 1,
        val limit: Int = 30
    )

    data class PoolQueryResult(
        val totalMatched: Int,
        val page: Int,
        val candidates: List<MarketCandidateStock>
    )

    /**
     * 过滤出当前账户真实可买的合规 A 股池（自动剔除 ST/退市/新股 N·C/已持仓/买不起 1 手/封涨停/封跌停）。
     */
    fun filterInvestable(
        raw: List<MarketCandidateStock>,
        heldSymbols: Set<String>,
        singleOrderBudget: Double,
        minCommissionCny: Double,
        excludeLimitDown: Boolean = true
    ): List<MarketCandidateStock> {
        val dedup = LinkedHashMap<String, MarketCandidateStock>(raw.size)
        for (cand in raw) {
            if (cand.symbol in dedup) continue
            val cleanName = cand.name.uppercase(Locale.US)
            val isRiskyName = cleanName.contains("ST") ||
                cleanName.contains("退") ||
                cleanName.startsWith("N") ||
                cleanName.startsWith("C")
            if (isRiskyName) continue
            if (!AShareTradingRules.isSupportedAShare(cand.symbol)) continue
            if (cand.symbol in heldSymbols) continue
            if (cand.price <= 0.0) continue

            val board = AShareTradingRules.classifyBoard(cand.symbol)
            val minLotCost = cand.price * board.minBuyUnit * 1.015 + minCommissionCny
            if (singleOrderBudget > 0.0 && minLotCost > singleOrderBudget) continue

            val limitPct = board.priceLimitRatio * 100.0
            if (cand.changeRatePct >= limitPct - 0.5) continue
            if (excludeLimitDown && cand.changeRatePct <= -(limitPct - 0.5)) continue

            dedup[cand.symbol] = cand
        }
        return dedup.values.toList()
    }

    /**
     * 构造「涨幅靠前 N 只 + 跌幅靠前 M 只 + 池外分层随机 K 只」宽幅全市场截面。
     * - 池外随机桶严格排除已进入涨/跌桶的股票，并按大盘(>=300亿)/中盘(80~300亿)/小盘(<80亿)均衡抽样；
     * - 每个实验账户传入独立 seed（如 portfolioId + tradeDate 哈希），天然降低多策略同质扎堆。
     */
    fun buildBroadBuckets(
        rawUniverseCount: Int,
        investable: List<MarketCandidateStock>,
        minTurnoverYi: Double = 0.8,
        gainersCount: Int = 100,
        losersCount: Int = 100,
        randomCount: Int = 60,
        seed: Long = 0L
    ): BroadBucketsResult {
        val safeGainers = gainersCount.coerceIn(0, 100)
        val safeLosers = losersCount.coerceIn(0, 100)
        val safeRandom = randomCount.coerceIn(0, 80)
        val desiredTotal = safeGainers + safeLosers + safeRandom

        // 自适应流动性门槛：早盘或测试小样本时若满足 minTurnoverYi 的标的太少，逐级放宽保证不空桶
        val (effectiveThreshold, liquidPool) = when {
            investable.count { it.turnoverYi >= minTurnoverYi } >= desiredTotal.coerceAtMost(investable.size) ->
                minTurnoverYi to investable.filter { it.turnoverYi >= minTurnoverYi }
            minTurnoverYi > 0.3 && investable.count { it.turnoverYi >= 0.3 } >= (desiredTotal / 2).coerceAtMost(investable.size) ->
                0.3 to investable.filter { it.turnoverYi >= 0.3 }
            else ->
                0.0 to investable
        }

        // 1. 涨幅靠前（非涨停、正向走强）
        val gainers = liquidPool
            .asSequence()
            .filter { it.changeRatePct > 0.0 }
            .sortedWith(compareByDescending<MarketCandidateStock> { it.changeRatePct }.thenByDescending { it.turnoverYi })
            .take(safeGainers)
            .toList()

        val taken = HashSet<String>(gainers.size + safeLosers + safeRandom)
        gainers.forEach { taken += it.symbol }

        // 2. 跌幅靠前（非跌停、活跃回调低吸）
        val losers = liquidPool
            .asSequence()
            .filter { it.changeRatePct < 0.0 && it.symbol !in taken }
            .sortedWith(compareBy<MarketCandidateStock> { it.changeRatePct }.thenByDescending { it.turnoverYi })
            .take(safeLosers)
            .toList()
        losers.forEach { taken += it.symbol }

        // 3. 池外分层随机探索（严格从涨/跌桶之外的活跃潜伏股按市值分层抽样）
        val remaining = liquidPool.filter { it.symbol !in taken }
        val randomExplore = stratifiedRandomSample(
            pool = remaining,
            count = safeRandom,
            seed = seed
        )

        return BroadBucketsResult(
            rawUniverseCount = rawUniverseCount,
            investableCount = investable.size,
            liquidPoolCount = liquidPool.size,
            effectiveMinTurnoverYi = effectiveThreshold,
            gainers = gainers,
            losers = losers,
            randomExplore = randomExplore
        )
    }

    /**
     * 对全市场活跃池执行多维条件筛选、排序与翻页查询。
     */
    fun queryPool(
        investable: List<MarketCandidateStock>,
        params: PoolQueryParams,
        seed: Long = 0L
    ): PoolQueryResult {
        val safeLimit = params.limit.coerceIn(5, 60)
        val safePage = params.page.coerceAtLeast(1)

        val matched = investable.filter { cand ->
            val withinMaxPrice = params.maxPrice <= 0.0 || cand.price <= params.maxPrice
            val liquidEnough = cand.turnoverYi >= params.minTurnoverYi
            val chgOk = cand.changeRatePct in params.minChangePct..params.maxChangePct
            val cap = cand.marketCapYi
            val minCapOk = params.minMarketCapYi <= 0.0 || (cap != null && cap >= params.minMarketCapYi)
            val maxCapOk = params.maxMarketCapYi <= 0.0 || (cap != null && cap <= params.maxMarketCapYi)
            val turnRateOk = params.minTurnoverRatePct <= 0.0 ||
                ((cand.turnoverRatePct ?: 0.0) >= params.minTurnoverRatePct)
            val peOk = params.maxPe <= 0.0 ||
                (cand.peDynamic != null && cand.peDynamic > 0.0 && cand.peDynamic <= params.maxPe)

            withinMaxPrice && liquidEnough && chgOk && minCapOk && maxCapOk && turnRateOk && peOk
        }

        val ordered = when (params.sortBy) {
            MarketScreenSort.TURNOVER ->
                matched.sortedByDescending { it.turnoverYi }
            MarketScreenSort.MARKET_CAP ->
                matched.sortedByDescending { it.marketCapYi ?: 0.0 }
            MarketScreenSort.VOLUME_RATIO ->
                matched.sortedWith(
                    compareByDescending<MarketCandidateStock> { it.volumeRatio ?: it.turnoverRatePct ?: 0.0 }
                        .thenByDescending { it.turnoverYi }
                )
            MarketScreenSort.CHANGE_PCT_DESC ->
                matched.sortedWith(
                    compareByDescending<MarketCandidateStock> { it.changeRatePct }
                        .thenByDescending { it.turnoverYi }
                )
            MarketScreenSort.CHANGE_PCT_ASC ->
                matched.sortedWith(
                    compareBy<MarketCandidateStock> { it.changeRatePct }
                        .thenByDescending { it.turnoverYi }
                )
            MarketScreenSort.TURNOVER_RATE ->
                matched.sortedWith(
                    compareByDescending<MarketCandidateStock> { it.turnoverRatePct ?: 0.0 }
                        .thenByDescending { it.turnoverYi }
                )
            MarketScreenSort.PE_ASC ->
                matched
                    .filter { (it.peDynamic ?: -1.0) > 0.0 }
                    .sortedWith(
                        compareBy<MarketCandidateStock> { it.peDynamic ?: Double.MAX_VALUE }
                            .thenByDescending { it.turnoverYi }
                    )
            MarketScreenSort.RANDOM ->
                stratifiedRandomSample(matched, matched.size, seed)
        }

        val fromIdx = (safePage - 1) * safeLimit
        val sliced = if (fromIdx >= ordered.size) {
            emptyList()
        } else {
            ordered.subList(fromIdx, (fromIdx + safeLimit).coerceAtMost(ordered.size))
        }

        return PoolQueryResult(
            totalMatched = ordered.size,
            page = safePage,
            candidates = sliced
        )
    }

    /**
     * 按大盘(>=300亿) 30% / 中盘(80~300亿) 40% / 小盘(<80亿) 30% 做分层无放回随机抽样。
     */
    fun stratifiedRandomSample(
        pool: List<MarketCandidateStock>,
        count: Int,
        seed: Long
    ): List<MarketCandidateStock> {
        if (count <= 0 || pool.isEmpty()) return emptyList()
        if (pool.size <= count) return pool.shuffled(Random(seed))

        val rng = Random(seed)
        val large = pool.filter { (it.marketCapYi ?: 0.0) >= 300.0 }.shuffled(rng)
        val mid = pool.filter { (it.marketCapYi ?: 0.0) in 80.0..<300.0 }.shuffled(rng)
        val small = pool.filter { (it.marketCapYi ?: 0.0) < 80.0 }.shuffled(rng)

        val largeQuota = (count * 0.30).toInt()
        val midQuota = (count * 0.40).toInt()
        val smallQuota = (count - largeQuota - midQuota).coerceAtLeast(0)

        val picked = ArrayList<MarketCandidateStock>(count)
        val pickedSymbols = HashSet<String>(count * 2)

        val lTake = large.take(largeQuota)
        val mTake = mid.take(midQuota)
        val sTake = small.take(smallQuota)
        (lTake + mTake + sTake).forEach {
            if (picked.size < count && pickedSymbols.add(it.symbol)) {
                picked += it
            }
        }

        if (picked.size < count) {
            val leftovers = (large.drop(lTake.size) + mid.drop(mTake.size) + small.drop(sTake.size)).shuffled(rng)
            for (item in leftovers) {
                if (picked.size >= count) break
                if (pickedSymbols.add(item.symbol)) {
                    picked += item
                }
            }
        }

        return picked
    }

    /**
     * 单行极简紧凑编码（~20 tokens/只）：code|name|board|price|chg%|turn%|amtYi|capYi|pe[|industry]
     */
    fun toCompactRow(stock: MarketCandidateStock): String {
        val boardTag = when (stock.board) {
            "CHINEXT" -> "CY"
            "STAR" -> "KC"
            else -> "M"
        }
        val priceStr = String.format(Locale.US, "%.2f", stock.price)
        val chgStr = String.format(Locale.US, "%+.2f%%", stock.changeRatePct)
        val turnStr = stock.turnoverRatePct?.let { String.format(Locale.US, "%.1f%%", it) } ?: "-"
        val amtStr = String.format(Locale.US, "%.1f", stock.turnoverYi)
        val capStr = stock.marketCapYi?.let { String.format(Locale.US, "%.0f", it) } ?: "-"
        val peStr = stock.peDynamic?.let { String.format(Locale.US, "%.1f", it) } ?: "-"
        val base = "${stock.symbol}|${stock.name}|$boardTag|$priceStr|$chgStr|$turnStr|$amtStr|$capStr|$peStr"
        return if (stock.industry.isNotBlank()) "$base|${stock.industry}" else base
    }
}
