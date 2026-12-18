package com.atride.asm.core.format

import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs

/**
 * 国际化金融数字、成交额、成交量与双币种 AI 费用格式化工具。
 */
object MarketFormatters {

    const val MASKED_AMOUNT = "••••••"

    fun isChineseLocale(locale: Locale = Locale.getDefault()): Boolean =
        locale.language.equals("zh", ignoreCase = true)

    fun formatCompactAmount(amount: Double, isChinese: Boolean): String {
        val absVal = abs(amount)
        val sign = if (amount < 0) "-" else ""
        return if (isChinese) {
            when {
                absVal >= 1e8 -> String.format(Locale.US, "%s%.2f亿", sign, absVal / 1e8)
                absVal >= 1e4 -> String.format(Locale.US, "%s%.1f万", sign, absVal / 1e4)
                else -> String.format(Locale.US, "%s%.0f", sign, absVal)
            }
        } else {
            when {
                absVal >= 1e9 -> String.format(Locale.US, "%s%.2fB", sign, absVal / 1e9)
                absVal >= 1e6 -> String.format(Locale.US, "%s%.2fM", sign, absVal / 1e6)
                absVal >= 1e3 -> String.format(Locale.US, "%s%.1fK", sign, absVal / 1e3)
                else -> String.format(Locale.US, "%s%.0f", sign, absVal)
            }
        }
    }

    fun formatCompactVolume(shares: Long, isChinese: Boolean): String {
        val lots = shares / 100.0
        val absLots = abs(lots)
        return if (isChinese) {
            when {
                absLots >= 1e4 -> String.format(Locale.US, "%.2f万手", lots / 1e4)
                absLots >= 1.0 -> String.format(Locale.US, "%.0f手", lots)
                else -> "$shares"
            }
        } else {
            when {
                shares >= 1_000_000_000L -> String.format(Locale.US, "%.2fB", shares / 1e9)
                shares >= 1_000_000L -> String.format(Locale.US, "%.2fM", shares / 1e6)
                shares >= 1_000L -> String.format(Locale.US, "%.1fK", shares / 1e3)
                else -> "$shares"
            }
        }
    }

    fun formatMoney(
        amount: Double,
        currencySymbol: String = "¥",
        signed: Boolean = false,
        hideBalance: Boolean = false
    ): String {
        if (hideBalance) return MASKED_AMOUNT
        val formatter = NumberFormat.getNumberInstance(Locale.US).apply {
            minimumFractionDigits = 2
            maximumFractionDigits = 2
        }
        val formattedAbs = formatter.format(abs(amount))
        return when {
            amount < -0.004 -> "-$currencySymbol$formattedAbs"
            signed && amount > 0.004 -> "+$currencySymbol$formattedAbs"
            else -> "$currencySymbol$formattedAbs"
        }
    }

    fun formatSignedMoney(
        amount: Double,
        currencySymbol: String = "¥",
        hideBalance: Boolean = false
    ): String = formatMoney(
        amount = amount,
        currencySymbol = currencySymbol,
        signed = true,
        hideBalance = hideBalance
    )

    fun formatPercent(pct: Double, signed: Boolean = true): String {
        if (abs(pct) < 0.005) return "0.00%"
        return if (signed && pct > 0.0) {
            String.format(Locale.US, "+%.2f%%", pct)
        } else {
            String.format(Locale.US, "%.2f%%", pct)
        }
    }

    /**
     * 双币种 AI 估算费用：中文展示 CNY（¥），英文展示 USD（$）；
     * 未知自定义模型价格均为 0 时返回 "--" 避免误导。
     */
    fun formatAiCost(costCny: Double, costUsd: Double, isChinese: Boolean): String {
        return if (isChinese) {
            when {
                costCny > 0.0 -> String.format(Locale.US, "¥%.4f", costCny)
                costUsd > 0.0 -> String.format(Locale.US, "$%.4f", costUsd)
                else -> "--"
            }
        } else {
            when {
                costUsd > 0.0 -> String.format(Locale.US, "$%.4f", costUsd)
                costCny > 0.0 -> String.format(Locale.US, "¥%.4f", costCny)
                else -> "--"
            }
        }
    }
}
