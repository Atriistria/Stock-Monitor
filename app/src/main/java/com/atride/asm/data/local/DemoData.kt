package com.atride.asm.data.local

import com.atride.asm.core.model.MarketType
import com.atride.asm.core.model.Stock

/**
 * 初始种子股票目录（仅在首次启动尚未联网时占位，联网后由 [com.atride.asm.core.network.StockApiService] 刷新为真实盘口）。
 */
object DemoData {

    val stocks: List<Stock> = listOf(
        Stock(
            symbol = "600519",
            name = "贵州茅台",
            market = MarketType.A_SHARE,
            currentPrice = 1461.15,
            changeAmount = -13.69,
            changeRate = -0.93,
            volume = 31044L,
            turnover = 45.5,
            hasNewAiEvent = false,
            isMonitored = true,
            dataTime = "待刷新",
            secId = "1.600519"
        ),
        Stock(
            symbol = "300750",
            name = "宁德时代",
            market = MarketType.A_SHARE,
            currentPrice = 204.18,
            changeAmount = -4.24,
            changeRate = -2.03,
            volume = 636695L,
            turnover = 130.5,
            hasNewAiEvent = false,
            isMonitored = true,
            dataTime = "待刷新",
            secId = "0.300750"
        ),
        Stock(
            symbol = "002594",
            name = "比亚迪",
            market = MarketType.A_SHARE,
            currentPrice = 289.40,
            changeAmount = -2.10,
            changeRate = -0.72,
            volume = 42100L,
            turnover = 12.2,
            hasNewAiEvent = false,
            isMonitored = false,
            dataTime = "待刷新",
            secId = "0.002594"
        ),
        Stock(
            symbol = "688981",
            name = "中芯国际",
            market = MarketType.A_SHARE,
            currentPrice = 96.30,
            changeAmount = 4.10,
            changeRate = 4.45,
            volume = 120500L,
            turnover = 116.0,
            hasNewAiEvent = false,
            isMonitored = false,
            dataTime = "待刷新",
            secId = "1.688981"
        ),
        Stock(
            symbol = "00700",
            name = "腾讯控股",
            market = MarketType.HK_SHARE,
            currentPrice = 344.00,
            changeAmount = 6.60,
            changeRate = 1.96,
            volume = 18633985L,
            turnover = 64.0,
            hasNewAiEvent = false,
            isMonitored = false,
            dataTime = "待刷新",
            secId = "116.00700"
        ),
        Stock(
            symbol = "NVDA",
            name = "英伟达",
            market = MarketType.US_SHARE,
            currentPrice = 149.30,
            changeAmount = -6.08,
            changeRate = -3.91,
            volume = 366571888L,
            turnover = 533.2,
            hasNewAiEvent = false,
            isMonitored = true,
            dataTime = "待刷新",
            secId = "105.NVDA"
        )
    )

    fun findStock(symbol: String): Stock? = stocks.find { it.symbol == symbol }
}
