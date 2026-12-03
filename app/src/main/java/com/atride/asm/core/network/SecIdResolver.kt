package com.atride.asm.core.network

import com.atride.asm.core.model.MarketType
import java.util.concurrent.ConcurrentHashMap

/**
 * 东方财富证券唯一标识 `secid` 解析与缓存工具。
 *
 * 东财行情接口统一通过 `{mktNum}.{code}` 定位标的：
 * - `1.600519`：上交所 / 科创板（6/5/9 开头）
 * - `0.300750`：深交所 / 创业板 / 北交所
 * - `116.00700`：港股（5 位数字）
 * - `105.NVDA` / `106.BABA` / `107.xxx`：美股（纳斯达克 105 / 纽交所 106 / 美交所 107）
 */
object SecIdResolver {

    private val cache = ConcurrentHashMap<String, String>()

    fun cache(symbol: String, secId: String) {
        if (symbol.isNotBlank() && secId.contains('.')) {
            cache[symbol.uppercase()] = secId
        }
    }

    fun resolve(
        symbol: String,
        market: MarketType? = null,
        secIdHint: String = ""
    ): String {
        if (secIdHint.contains('.')) {
            cache(symbol, secIdHint)
            return secIdHint
        }
        val normalized = symbol.trim()
        cache[normalized.uppercase()]?.let { return it }

        return when {
            market == MarketType.HK_SHARE || (normalized.length == 5 && normalized.all { it.isDigit() }) ->
                "116.${normalized.padStart(5, '0')}"

            market == MarketType.A_SHARE || (normalized.length == 6 && normalized.all { it.isDigit() }) -> {
                val mkt = if (normalized.startsWith("6") || normalized.startsWith("5") || normalized.startsWith("9")) {
                    "1"
                } else {
                    "0"
                }
                "$mkt.$normalized"
            }

            else -> "105.${normalized.uppercase()}"
        }
    }

    /**
     * 对于美股，105(纳斯达克) 查不到时依次回退 106(纽交所) 与 107(美交所)。
     */
    fun candidateSecIds(symbol: String, secIdHint: String = ""): List<String> {
        val primary = resolve(symbol, secIdHint = secIdHint)
        val upper = symbol.trim().uppercase()
        if (!primary.startsWith("105.") && !primary.startsWith("106.") && !primary.startsWith("107.")) {
            return listOf(primary)
        }
        return listOf(primary, "105.$upper", "106.$upper", "107.$upper").distinct()
    }

    fun marketFromMktNum(mktNum: Int, symbol: String = ""): MarketType = when (mktNum) {
        0, 1 -> MarketType.A_SHARE
        116, 124, 128 -> MarketType.HK_SHARE
        105, 106, 107 -> MarketType.US_SHARE
        100 -> if (symbol.equals("HSI", ignoreCase = true)) MarketType.HK_SHARE else MarketType.US_SHARE
        else -> if (symbol.all { it.isDigit() } && symbol.length == 5) MarketType.HK_SHARE
        else if (symbol.all { it.isDigit() }) MarketType.A_SHARE
        else MarketType.US_SHARE
    }
}
