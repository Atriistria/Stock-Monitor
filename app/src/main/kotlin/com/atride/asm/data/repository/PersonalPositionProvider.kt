package com.atride.asm.data.repository

import com.atride.asm.core.model.StockHoldingOverlay
import com.atride.asm.core.model.StockTradeMark

/**
 * 个人实盘账户持仓与历史买卖记录查询扩展点：
 * - 接入本地 Room 个人账本后，个股详情成本条、K 线成本虚线与 B/S/T 买卖点打点自动生效。
 */
interface PersonalPositionProvider {
    suspend fun getHoldingsForSymbol(symbol: String): List<StockHoldingOverlay>
    suspend fun getTradesForSymbol(symbol: String): List<StockTradeMark> = emptyList()
}

class EmptyPersonalPositionProvider : PersonalPositionProvider {
    override suspend fun getHoldingsForSymbol(symbol: String): List<StockHoldingOverlay> = emptyList()
}
