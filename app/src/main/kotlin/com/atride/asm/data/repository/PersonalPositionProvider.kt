package com.atride.asm.data.repository

import com.atride.asm.core.model.StockHoldingOverlay

/**
 * 个人实盘账户持仓查询扩展点（为后续「我的 → 实盘账本」预留）：
 * - 当前默认绑定 [EmptyPersonalPositionProvider]；
 * - 后续接入本地 Room 个人账本后，只需在 DI 中替换为真实实现，个股详情成本条、K 线与分时图成本虚线将零改动自动生效，且自动优先于模拟盘显示。
 */
interface PersonalPositionProvider {
    suspend fun getHoldingsForSymbol(symbol: String): List<StockHoldingOverlay>
}

class EmptyPersonalPositionProvider : PersonalPositionProvider {
    override suspend fun getHoldingsForSymbol(symbol: String): List<StockHoldingOverlay> = emptyList()
}
