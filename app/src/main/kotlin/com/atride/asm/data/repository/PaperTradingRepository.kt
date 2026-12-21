package com.atride.asm.data.repository

import com.atride.asm.core.model.ArenaRunAllResult
import com.atride.asm.core.model.AutonomousCycleItem
import com.atride.asm.core.model.FeeAndSlippageConfig
import com.atride.asm.core.model.OrderDetailPayload
import com.atride.asm.core.model.PaperOrder
import com.atride.asm.core.model.PaperPortfolio
import com.atride.asm.core.model.PaperRiskConfig
import com.atride.asm.core.model.PortfolioDashboard
import com.atride.asm.core.model.PortfolioMode
import com.atride.asm.core.model.PortfolioSelfReviewItem
import com.atride.asm.core.model.PromptProfileId
import com.atride.asm.core.model.QuantStrategyConfig
import com.atride.asm.core.model.RefreshValuationResult
import com.atride.asm.core.model.SettleOrdersResult
import com.atride.asm.core.model.Stock
import com.atride.asm.core.network.AgentServerApiClient
import com.atride.asm.core.network.ApiResult
import com.atride.asm.core.network.CreatePortfolioReqDto
import com.atride.asm.core.network.UpdatePortfolioConfigReqDto
import com.atride.asm.data.ai.LlmProviderProfile

/**
 * 模拟交易仓储（严格遵守 v1.1 数据归属原则）：
 * - 服务端 H2 数据库为模拟账户、持仓、委托、成交与绩效的唯一事实来源（SSOT）；
 * - Android 端只通过 HTTP API 读取与触发受控指令，绝不在本地私自修改资金或成交数据。
 */
interface PaperTradingRepository {
    suspend fun loadDashboard(portfolioId: String? = null): ApiResult<PortfolioDashboard>
    suspend fun syncWatchlist(stocks: List<Stock>): ApiResult<Unit>
    suspend fun createPortfolio(
        name: String,
        initialCash: Double,
        promptProfileId: PromptProfileId,
        customStrategyDirective: String = "",
        llmProfileId: String? = null,
        quantConfig: QuantStrategyConfig? = null
    ): ApiResult<PaperPortfolio>

    suspend fun updateConfig(
        portfolioId: String,
        name: String? = null,
        mode: PortfolioMode? = null,
        promptProfileId: PromptProfileId? = null,
        customStrategyDirective: String? = null,
        llmProfileId: String? = null,
        clearLlmProfileBinding: Boolean = false,
        quantConfig: QuantStrategyConfig? = null,
        riskConfig: PaperRiskConfig? = null,
        feeConfig: FeeAndSlippageConfig? = null
    ): ApiResult<PaperPortfolio>

    suspend fun syncLlmProfiles(
        profiles: List<LlmProviderProfile>,
        activeProfileId: String
    ): ApiResult<List<String>>

    suspend fun deleteLlmProfileOnServer(profileId: String): ApiResult<List<String>>

    suspend fun resetPortfolio(
        portfolioId: String,
        initialCash: Double,
        name: String? = null
    ): ApiResult<PaperPortfolio>

    suspend fun settlePendingOrders(portfolioId: String): ApiResult<SettleOrdersResult>
    suspend fun refreshValuation(portfolioId: String): ApiResult<RefreshValuationResult>
    suspend fun getOrderDetail(portfolioId: String, orderId: String): ApiResult<OrderDetailPayload>
    suspend fun cancelOrder(portfolioId: String, orderId: String): ApiResult<PaperOrder>
    suspend fun startAutonomousCycle(portfolioId: String? = null, maxCandidates: Int = 4): ApiResult<AutonomousCycleItem>
    suspend fun getAutonomousCycle(cycleId: String): ApiResult<AutonomousCycleItem>
    suspend fun runArenaAllPortfolios(maxCandidates: Int = 4): ApiResult<ArenaRunAllResult>
    suspend fun triggerManualSelfReview(portfolioId: String): ApiResult<PortfolioSelfReviewItem>
}

class PaperTradingRepositoryImpl(
    private val agentServerApiClient: AgentServerApiClient
) : PaperTradingRepository {

    override suspend fun loadDashboard(portfolioId: String?): ApiResult<PortfolioDashboard> =
        agentServerApiClient.getActivePortfolioDashboard(portfolioId)

    override suspend fun syncWatchlist(stocks: List<Stock>): ApiResult<Unit> =
        agentServerApiClient.syncWatchlistToServer(stocks)

    override suspend fun createPortfolio(
        name: String,
        initialCash: Double,
        promptProfileId: PromptProfileId,
        customStrategyDirective: String,
        llmProfileId: String?,
        quantConfig: QuantStrategyConfig?
    ): ApiResult<PaperPortfolio> = agentServerApiClient.createPortfolio(
        CreatePortfolioReqDto(
            name = name,
            initialCash = initialCash,
            promptProfileId = promptProfileId,
            customStrategyDirective = customStrategyDirective,
            llmProfileId = llmProfileId,
            quantConfig = quantConfig
        )
    )

    override suspend fun updateConfig(
        portfolioId: String,
        name: String?,
        mode: PortfolioMode?,
        promptProfileId: PromptProfileId?,
        customStrategyDirective: String?,
        llmProfileId: String?,
        clearLlmProfileBinding: Boolean,
        quantConfig: QuantStrategyConfig?,
        riskConfig: PaperRiskConfig?,
        feeConfig: FeeAndSlippageConfig?
    ): ApiResult<PaperPortfolio> = agentServerApiClient.updatePortfolioConfig(
        portfolioId = portfolioId,
        req = UpdatePortfolioConfigReqDto(
            name = name,
            mode = mode,
            promptProfileId = promptProfileId,
            customStrategyDirective = customStrategyDirective,
            llmProfileId = llmProfileId,
            clearLlmProfileBinding = clearLlmProfileBinding,
            quantConfig = quantConfig,
            riskConfig = riskConfig,
            feeConfig = feeConfig
        )
    )

    override suspend fun syncLlmProfiles(
        profiles: List<LlmProviderProfile>,
        activeProfileId: String
    ): ApiResult<List<String>> = agentServerApiClient.syncLlmProfiles(profiles, activeProfileId)

    override suspend fun deleteLlmProfileOnServer(profileId: String): ApiResult<List<String>> =
        agentServerApiClient.deleteLlmProfileOnServer(profileId)

    override suspend fun resetPortfolio(
        portfolioId: String,
        initialCash: Double,
        name: String?
    ): ApiResult<PaperPortfolio> = agentServerApiClient.resetPortfolio(
        portfolioId = portfolioId,
        initialCash = initialCash,
        name = name
    )

    override suspend fun settlePendingOrders(portfolioId: String): ApiResult<SettleOrdersResult> =
        agentServerApiClient.settlePendingOrders(portfolioId)

    override suspend fun refreshValuation(portfolioId: String): ApiResult<RefreshValuationResult> =
        agentServerApiClient.refreshValuation(portfolioId)

    override suspend fun getOrderDetail(portfolioId: String, orderId: String): ApiResult<OrderDetailPayload> =
        agentServerApiClient.getOrderDetail(portfolioId, orderId)

    override suspend fun cancelOrder(portfolioId: String, orderId: String): ApiResult<PaperOrder> =
        agentServerApiClient.cancelOrder(portfolioId, orderId)

    override suspend fun startAutonomousCycle(portfolioId: String?, maxCandidates: Int): ApiResult<AutonomousCycleItem> =
        agentServerApiClient.createAutonomousCycle(portfolioId, maxCandidates)

    override suspend fun getAutonomousCycle(cycleId: String): ApiResult<AutonomousCycleItem> =
        agentServerApiClient.getAutonomousCycle(cycleId)

    override suspend fun runArenaAllPortfolios(maxCandidates: Int): ApiResult<ArenaRunAllResult> =
        agentServerApiClient.runArenaAllPortfolios(maxCandidates)

    override suspend fun triggerManualSelfReview(portfolioId: String): ApiResult<PortfolioSelfReviewItem> =
        agentServerApiClient.triggerManualSelfReview(portfolioId)
}
