package com.atride.asm.core.network

import com.atride.asm.core.format.MarketFormatters
import com.atride.asm.core.model.AgentRunStatus
import com.atride.asm.core.model.AgentRunSummary
import com.atride.asm.core.model.AgentToolTraceItem
import com.atride.asm.core.model.AnalysisTriggerType
import com.atride.asm.core.model.ArenaRunAllResult
import com.atride.asm.core.model.AutonomousCycleItem
import com.atride.asm.core.model.ConfidenceLabel
import com.atride.asm.core.model.DataQualityStatus
import com.atride.asm.core.model.DataSufficiency
import com.atride.asm.core.model.DecisionAction
import com.atride.asm.core.model.DecisionEntryPlan
import com.atride.asm.core.model.DecisionValidationStatus
import com.atride.asm.core.model.FeeAndSlippageConfig
import com.atride.asm.core.model.HithinkIntegrationStatus
import com.atride.asm.core.model.HithinkTestResult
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
import com.atride.asm.core.model.StockDecision
import com.atride.asm.data.ai.AiConfigStore
import com.atride.asm.data.ai.LlmProviderProfile
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.content.TextContent
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class CreateAgentRunDto(
    val symbol: String,
    val stockName: String = "",
    val secId: String = "",
    val tradeDate: String? = null,
    val triggerType: String = "USER_MANUAL",
    val rerunReason: String? = null
)

@Serializable
data class ServerRunDto(
    val id: String,
    val symbol: String,
    val stockName: String = "",
    val tradeDate: String = "",
    val status: String = "PENDING",
    val agentId: String = "",
    val modelId: String = "",
    val promptVersion: String = "",
    val toolSchemaVersion: String = "",
    val strategyVersion: String = "",
    val startedAt: String = "",
    val completedAt: String? = null,
    val durationMs: Long = 0L,
    val iterationCount: Int = 0,
    val toolCallCount: Int = 0,
    val totalTokens: Int = 0,
    val costEstimateCny: Double = 0.0,
    val costEstimateUsd: Double = 0.0,
    val resultDecisionId: String? = null,
    val errorCode: String? = null,
    val errorMessage: String? = null
)

@Serializable
data class ServerSnapshotDto(
    val id: String = "",
    val analysisRunId: String = "",
    val symbol: String = "",
    val tradeDate: String = "",
    val dataAsOf: String = "",
    val fetchedAt: String = "",
    val rawMarketSnapshotJson: String? = null,
    val dailyBarsRange: String? = null,
    val indicatorSnapshotJson: String? = null,
    val benchmarkSnapshotJson: String? = null,
    val dataSourcesUsed: List<String> = emptyList(),
    val unavailableSources: List<String> = emptyList(),
    val dataQualityJson: String = "{}"
)

@Serializable
data class ServerDecisionDto(
    val id: String,
    val analysisRunId: String = "",
    val portfolioId: String? = null,
    val symbol: String,
    val stockName: String = "",
    val decisionDate: String = "",
    val generatedAt: String = "",
    val generatedEpochMs: Long = 0L,
    val dataAsOf: String = "",
    val action: String = "INSUFFICIENT_DATA",
    val summary: String = "",
    val referencePrice: Double = 0.0,
    val horizonMinDays: Int = 5,
    val horizonMaxDays: Int = 20,
    val entryPlan: DecisionEntryPlan = DecisionEntryPlan(),
    val invalidationConditions: List<String> = emptyList(),
    val riskFactors: List<String> = emptyList(),
    val suggestedMaxPositionRatio: Double = 0.0,
    val supportingEvidence: List<String> = emptyList(),
    val contradictingEvidence: List<String> = emptyList(),
    val dataSufficiency: String = "INSUFFICIENT",
    val missingData: List<String> = emptyList(),
    val limitations: List<String> = emptyList(),
    val dataStatus: String = "NORMAL",
    val confidenceLabel: String = "LOW",
    val confidenceExplanation: String = "",
    val modelId: String = "",
    val promptVersion: String = "",
    val indicatorVersion: String = "",
    val toolSchemaVersion: String = "",
    val strategyVersion: String = "",
    val tradingRuleVersion: String = "",
    val inputSnapshotId: String = "",
    val rawOutputJson: String = "",
    val validationStatus: String = "VALID",
    val errorMessage: String? = null,
    val triggerType: String = "USER_MANUAL",
    val isLatestForDate: Boolean = true,
    val rerunReason: String? = null,
    val enteredSimulationFlow: Boolean = false,
    val toolTraceIds: List<String> = emptyList(),
    val dataSourcesUsed: List<String> = emptyList(),
    val unavailableSources: List<String> = listOf("fundamentals", "announcements", "news"),
    val analysisScope: String = "TECHNICAL_ONLY",
    val completionStatus: String = "COMPLETED"
)

@Serializable
data class ServerRunDetailDto(
    val run: ServerRunDto,
    val toolTraces: List<AgentToolTraceItem> = emptyList(),
    val decision: ServerDecisionDto? = null,
    val inputSnapshot: ServerSnapshotDto? = null,
    val wasIdempotentHit: Boolean = false
)

@Serializable
data class ServerSymbolDecisionsDto(
    val symbol: String,
    val decisions: List<ServerDecisionDto> = emptyList(),
    val latestRun: ServerRunDetailDto? = null
)

@Serializable
data class ServerLatestDecisionsDto(
    val decisions: Map<String, ServerDecisionDto> = emptyMap()
)

@Serializable
data class ServerHealthDto(
    val status: String = "",
    val runtime: String = "",
    val analysisScope: String = "",
    val registeredTools: List<String> = emptyList(),
    val hasServerApiKey: Boolean = false,
    val defaultModel: String = ""
)

@Serializable
data class ServerWatchlistStockDto(
    val symbol: String,
    val stockName: String,
    val secId: String = "",
    val market: String = "A_SHARE",
    val enabled: Boolean = true
)

@Serializable
data class SyncWatchlistReqDto(
    val stocks: List<ServerWatchlistStockDto>
)

@Serializable
data class CreateBatchReqDto(
    val stocks: List<ServerWatchlistStockDto> = emptyList(),
    val triggerType: String = "DAILY_AUTO"
)

@Serializable
data class ServerBatchDto(
    val id: String,
    val tradeDate: String = "",
    val triggerType: String = "DAILY_AUTO",
    val status: String = "RUNNING",
    val totalTargetCount: Int = 0,
    val skippedNonAShareCount: Int = 0,
    val runIds: List<String> = emptyList(),
    val startedAt: String = "",
    val completedAt: String? = null,
    val summaryMessage: String? = null
)

@Serializable
data class ServerBatchDetailDto(
    val batch: ServerBatchDto,
    val runs: List<ServerRunDto> = emptyList(),
    val completedCount: Int = 0,
    val runningOrPendingCount: Int = 0,
    val failedCount: Int = 0,
    val idempotentCount: Int = 0,
    val signalBreakdown: Map<String, Int> = emptyMap()
)

@Serializable
data class UpdatePortfolioConfigReqDto(
    val name: String? = null,
    val mode: PortfolioMode? = null,
    val promptProfileId: PromptProfileId? = null,
    val customStrategyDirective: String? = null,
    val llmProfileId: String? = null,
    val clearLlmProfileBinding: Boolean = false,
    val quantConfig: QuantStrategyConfig? = null,
    val riskConfig: PaperRiskConfig? = null,
    val feeConfig: FeeAndSlippageConfig? = null
)

@Serializable
data class CreatePortfolioReqDto(
    val name: String,
    val initialCash: Double = 50_000.0,
    val promptProfileId: PromptProfileId = PromptProfileId.AUTONOMOUS_FREE,
    val customStrategyDirective: String = "",
    val llmProfileId: String? = null,
    val quantConfig: QuantStrategyConfig? = null,
    val mode: PortfolioMode = PortfolioMode.AUTO_SIMULATION
)

@Serializable
private data class UpdateHithinkConfigReqDto(
    val apiKey: String = "",
    val clearKey: Boolean = false
)

@Serializable
private data class TestHithinkConfigReqDto(
    val apiKey: String = ""
)

@Serializable
data class SyncLlmProfileItemDto(
    val id: String,
    val name: String,
    val dialect: String,
    val baseUrl: String,
    val apiKey: String,
    val modelId: String,
    val enableThinking: Boolean,
    val reasoningEffort: String,
    val isDefault: Boolean
)

@Serializable
data class SyncLlmProfilesReqDto(
    val profiles: List<SyncLlmProfileItemDto>,
    val activeProfileId: String? = null
)

@Serializable
data class SyncLlmProfilesRespDto(
    val unboundPortfolioIds: List<String> = emptyList()
)

@Serializable
data class DeleteLlmProfileRespDto(
    val deletedProfileId: String = "",
    val fallbackPortfolioIds: List<String> = emptyList()
)

@Serializable
data class ResetPortfolioReqDto(
    val confirmReset: Boolean = true,
    val initialCash: Double = 50_000.0,
    val name: String? = null
)

@Serializable
data class CreateAutonomousCycleReqDto(
    val portfolioId: String? = null,
    val maxCandidates: Int = 4,
    val triggerType: String = "USER_MANUAL"
)

@Serializable
data class ArenaRunAllReqDto(
    val maxCandidates: Int = 4
)

data class AgentRunPollPayload(
    val run: AgentRunSummary,
    val decision: StockDecision?
)

data class SymbolSyncPayload(
    val decisions: List<StockDecision>,
    val latestRun: AgentRunSummary?
)

/**
 * Android 客户端调用独立 Kotlin/JVM Agent Server 的异步 HTTP 客户端。
 * - POST /api/v1/analysis-runs 立即返回 runId，绝不阻塞长连接；
 * - GET /api/v1/analysis-runs/{runId} 轮询状态与实时工具执行轨迹；
 * - GET /api/v1/decisions/{symbol} 与 /latest 同步服务端 SQLite SSOT 到本地只读展示缓存。
 */
class AgentServerApiClient(
    private val httpClientProvider: Lazy<HttpClient>,
    private val configStore: AiConfigStore
) {
    private val httpClient: HttpClient
        get() = httpClientProvider.value

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
    }

    suspend fun checkHealth(): ApiResult<ServerHealthDto> = runSafe {
        val cfg = configStore.currentConfig()
        val baseUrl = cfg.normalizedAgentServerUrl
        val resp = httpClient.get("$baseUrl/health") {
            timeout {
                connectTimeoutMillis = 5_000
                requestTimeoutMillis = 8_000
            }
            headers.remove(HttpHeaders.Referrer)
            header(HttpHeaders.AcceptLanguage, if (MarketFormatters.isChineseLocale()) "zh-CN" else "en-US")
            if (cfg.apiKey.isNotBlank()) {
                header("X-DeepSeek-Api-Key", cfg.apiKey.trim())
                header("X-DeepSeek-Base-Url", cfg.normalizedBaseUrl)
                header("X-DeepSeek-Model", cfg.normalizedModel)
                header("X-DeepSeek-Thinking", cfg.enableThinking.toString())
                header("X-DeepSeek-Reasoning-Effort", cfg.reasoningEffortHeaderValue)
                header("X-LLM-Dialect", cfg.effectiveDialect.name)
                header("X-LLM-Profile-Id", cfg.activeProfileId)
            }
        }
        val body = resp.bodyAsText()
        if (!resp.status.isSuccess()) error("Agent Server 状态异常 (HTTP ${resp.status.value})")
        json.decodeFromString<ServerHealthDto>(body)
    }

    suspend fun createAnalysisRun(
        symbol: String,
        stockName: String,
        secId: String,
        triggerType: AnalysisTriggerType,
        rerunReason: String? = null
    ): ApiResult<AgentRunPollPayload> = runSafe {
        val cfg = configStore.currentConfig()
        val baseUrl = cfg.normalizedAgentServerUrl
        val reqBody = json.encodeToString(
            CreateAgentRunDto(
                symbol = symbol,
                stockName = stockName,
                secId = secId,
                triggerType = triggerType.name,
                rerunReason = rerunReason
            )
        )
        val resp = httpClient.post("$baseUrl/api/v1/analysis-runs") {
            timeout {
                connectTimeoutMillis = 8_000
                requestTimeoutMillis = 15_000
            }
            headers.remove(HttpHeaders.Referrer)
            header(HttpHeaders.AcceptLanguage, if (MarketFormatters.isChineseLocale()) "zh-CN" else "en-US")
            if (cfg.apiKey.isNotBlank()) {
                header("X-DeepSeek-Api-Key", cfg.apiKey.trim())
            }
            header("X-DeepSeek-Base-Url", cfg.normalizedBaseUrl)
            header("X-DeepSeek-Model", cfg.normalizedModel)
            header("X-DeepSeek-Thinking", cfg.enableThinking.toString())
            header("X-DeepSeek-Reasoning-Effort", cfg.reasoningEffortHeaderValue)
            header("X-LLM-Dialect", cfg.effectiveDialect.name)
            header("X-LLM-Profile-Id", cfg.activeProfileId)
            setBody(TextContent(reqBody, ContentType.Application.Json))
        }
        val raw = resp.bodyAsText()
        if (!resp.status.isSuccess()) {
            error("创建 Agent 任务失败 (HTTP ${resp.status.value}): $raw")
        }
        val dto = json.decodeFromString<ServerRunDetailDto>(raw)
        dto.toDomainPayload()
    }

    suspend fun getAnalysisRun(runId: String): ApiResult<AgentRunPollPayload> = runSafe {
        val baseUrl = configStore.currentConfig().normalizedAgentServerUrl
        val resp = httpClient.get("$baseUrl/api/v1/analysis-runs/$runId") {
            timeout {
                connectTimeoutMillis = 5_000
                requestTimeoutMillis = 10_000
            }
            headers.remove(HttpHeaders.Referrer)
        }
        val raw = resp.bodyAsText()
        if (!resp.status.isSuccess()) {
            error("查询任务状态失败 (HTTP ${resp.status.value})")
        }
        json.decodeFromString<ServerRunDetailDto>(raw).toDomainPayload()
    }

    suspend fun syncSymbolDecisions(symbol: String, limit: Int = 20): ApiResult<SymbolSyncPayload> = runSafe {
        val baseUrl = configStore.currentConfig().normalizedAgentServerUrl
        val resp = httpClient.get("$baseUrl/api/v1/decisions/$symbol") {
            timeout {
                connectTimeoutMillis = 5_000
                requestTimeoutMillis = 10_000
            }
            headers.remove(HttpHeaders.Referrer)
            parameter("limit", limit)
        }
        val raw = resp.bodyAsText()
        if (!resp.status.isSuccess()) error("同步历史决策失败 (HTTP ${resp.status.value})")
        val dto = json.decodeFromString<ServerSymbolDecisionsDto>(raw)
        val latestRunPayload = dto.latestRun?.toDomainPayload()
        SymbolSyncPayload(
            decisions = dto.decisions.map { d ->
                d.toDomain(snapshotJson = dto.latestRun?.takeIf { it.decision?.id == d.id }?.inputSnapshot?.let { json.encodeToString(it) }.orEmpty())
            },
            latestRun = latestRunPayload?.run
        )
    }

    suspend fun syncLatestDecisions(): ApiResult<Map<String, StockDecision>> = runSafe {
        val baseUrl = configStore.currentConfig().normalizedAgentServerUrl
        val resp = httpClient.get("$baseUrl/api/v1/decisions/latest") {
            timeout {
                connectTimeoutMillis = 5_000
                requestTimeoutMillis = 10_000
            }
            headers.remove(HttpHeaders.Referrer)
        }
        val raw = resp.bodyAsText()
        if (!resp.status.isSuccess()) error("同步最新信号失败 (HTTP ${resp.status.value})")
        val dto = json.decodeFromString<ServerLatestDecisionsDto>(raw)
        dto.decisions.mapValues { (_, v) -> v.toDomain() }
    }

    // -------------------------------------------------------------------------
    // Phase 2: 服务端自选股同步 & 全自选并发批量任务
    // -------------------------------------------------------------------------

    suspend fun syncWatchlistToServer(stocks: List<Stock>): ApiResult<Unit> = runSafe {
        val baseUrl = configStore.currentConfig().normalizedAgentServerUrl
        val body = json.encodeToString(
            SyncWatchlistReqDto(
                stocks = stocks.map {
                    ServerWatchlistStockDto(
                        symbol = it.symbol,
                        stockName = it.name,
                        secId = it.secId,
                        market = it.market.name
                    )
                }
            )
        )
        val resp = httpClient.put("$baseUrl/api/v1/watchlist") {
            timeout {
                connectTimeoutMillis = 5_000
                requestTimeoutMillis = 10_000
            }
            headers.remove(HttpHeaders.Referrer)
            setBody(TextContent(body, ContentType.Application.Json))
        }
        if (!resp.status.isSuccess()) error("同步自选股到服务端失败 (HTTP ${resp.status.value})")
    }

    suspend fun createDailyBatch(
        stocks: List<Stock>,
        triggerType: AnalysisTriggerType = AnalysisTriggerType.DAILY_AUTO
    ): ApiResult<ServerBatchDetailDto> = runSafe {
        val cfg = configStore.currentConfig()
        val baseUrl = cfg.normalizedAgentServerUrl
        val body = json.encodeToString(
            CreateBatchReqDto(
                stocks = stocks.map {
                    ServerWatchlistStockDto(
                        symbol = it.symbol,
                        stockName = it.name,
                        secId = it.secId,
                        market = it.market.name
                    )
                },
                triggerType = triggerType.name
            )
        )
        val resp = httpClient.post("$baseUrl/api/v1/batches/daily") {
            timeout {
                connectTimeoutMillis = 8_000
                requestTimeoutMillis = 15_000
            }
            headers.remove(HttpHeaders.Referrer)
            if (cfg.apiKey.isNotBlank()) header("X-DeepSeek-Api-Key", cfg.apiKey.trim())
            header("X-DeepSeek-Base-Url", cfg.normalizedBaseUrl)
            header("X-DeepSeek-Model", cfg.normalizedModel)
            header("X-DeepSeek-Thinking", cfg.enableThinking.toString())
            header("X-DeepSeek-Reasoning-Effort", cfg.reasoningEffortHeaderValue)
            header("X-LLM-Dialect", cfg.effectiveDialect.name)
            header("X-LLM-Profile-Id", cfg.activeProfileId)
            setBody(TextContent(body, ContentType.Application.Json))
        }
        val raw = resp.bodyAsText()
        if (!resp.status.isSuccess()) error("创建全自选批量任务失败 (HTTP ${resp.status.value}): $raw")
        json.decodeFromString<ServerBatchDetailDto>(raw)
    }

    suspend fun getBatchDetail(batchId: String): ApiResult<ServerBatchDetailDto> = runSafe {
        val baseUrl = configStore.currentConfig().normalizedAgentServerUrl
        val resp = httpClient.get("$baseUrl/api/v1/batches/$batchId") {
            timeout {
                connectTimeoutMillis = 5_000
                requestTimeoutMillis = 10_000
            }
            headers.remove(HttpHeaders.Referrer)
        }
        val raw = resp.bodyAsText()
        if (!resp.status.isSuccess()) error("查询批量进度失败 (HTTP ${resp.status.value})")
        json.decodeFromString<ServerBatchDetailDto>(raw)
    }

    // -------------------------------------------------------------------------
    // Phase 3 & 4: 模拟账户看板、配置/重置、撮合结算、估值快照与订单追踪
    // -------------------------------------------------------------------------

    suspend fun getActivePortfolioDashboard(portfolioId: String? = null): ApiResult<PortfolioDashboard> = runSafe {
        val cfg = configStore.currentConfig()
        val baseUrl = cfg.normalizedAgentServerUrl
        val resp = httpClient.get("$baseUrl/api/v1/portfolios/active/dashboard") {
            timeout {
                connectTimeoutMillis = 6_000
                requestTimeoutMillis = 12_000
            }
            headers.remove(HttpHeaders.Referrer)
            header(HttpHeaders.AcceptLanguage, if (MarketFormatters.isChineseLocale()) "zh-CN" else "en-US")
            if (cfg.apiKey.isNotBlank()) {
                header("X-DeepSeek-Api-Key", cfg.apiKey.trim())
                header("X-DeepSeek-Base-Url", cfg.normalizedBaseUrl)
                header("X-DeepSeek-Model", cfg.normalizedModel)
                header("X-DeepSeek-Thinking", cfg.enableThinking.toString())
                header("X-DeepSeek-Reasoning-Effort", cfg.reasoningEffortHeaderValue)
                header("X-LLM-Dialect", cfg.effectiveDialect.name)
                header("X-LLM-Profile-Id", cfg.activeProfileId)
            }
            if (!portfolioId.isNullOrBlank()) parameter("portfolioId", portfolioId)
        }
        val raw = resp.bodyAsText()
        if (!resp.status.isSuccess()) error("获取模拟账户看板失败 (HTTP ${resp.status.value})")
        json.decodeFromString<PortfolioDashboard>(raw)
    }

    suspend fun createPortfolio(req: CreatePortfolioReqDto): ApiResult<PaperPortfolio> = runSafe {
        val baseUrl = configStore.currentConfig().normalizedAgentServerUrl
        val resp = httpClient.post("$baseUrl/api/v1/portfolios") {
            timeout {
                connectTimeoutMillis = 6_000
                requestTimeoutMillis = 12_000
            }
            headers.remove(HttpHeaders.Referrer)
            setBody(TextContent(json.encodeToString(req), ContentType.Application.Json))
        }
        val raw = resp.bodyAsText()
        if (!resp.status.isSuccess()) error("创建实验账户失败 (HTTP ${resp.status.value}): $raw")
        json.decodeFromString<PaperPortfolio>(raw)
    }

    suspend fun updatePortfolioConfig(
        portfolioId: String,
        req: UpdatePortfolioConfigReqDto
    ): ApiResult<PaperPortfolio> = runSafe {
        val baseUrl = configStore.currentConfig().normalizedAgentServerUrl
        val resp = httpClient.patch("$baseUrl/api/v1/portfolios/$portfolioId/config") {
            timeout {
                connectTimeoutMillis = 6_000
                requestTimeoutMillis = 12_000
            }
            headers.remove(HttpHeaders.Referrer)
            setBody(TextContent(json.encodeToString(req), ContentType.Application.Json))
        }
        val raw = resp.bodyAsText()
        if (!resp.status.isSuccess()) error("保存模拟账户配置失败 (HTTP ${resp.status.value}): $raw")
        json.decodeFromString<PaperPortfolio>(raw)
    }

    suspend fun resetPortfolio(
        portfolioId: String,
        initialCash: Double,
        name: String? = null
    ): ApiResult<PaperPortfolio> = runSafe {
        val baseUrl = configStore.currentConfig().normalizedAgentServerUrl
        val resp = httpClient.post("$baseUrl/api/v1/portfolios/$portfolioId/reset") {
            timeout {
                connectTimeoutMillis = 6_000
                requestTimeoutMillis = 15_000
            }
            headers.remove(HttpHeaders.Referrer)
            setBody(
                TextContent(
                    json.encodeToString(ResetPortfolioReqDto(confirmReset = true, initialCash = initialCash, name = name)),
                    ContentType.Application.Json
                )
            )
        }
        val raw = resp.bodyAsText()
        if (!resp.status.isSuccess()) error("重置模拟账户失败 (HTTP ${resp.status.value}): $raw")
        json.decodeFromString<PaperPortfolio>(raw)
    }

    suspend fun settlePendingOrders(portfolioId: String): ApiResult<SettleOrdersResult> = runSafe {
        val baseUrl = configStore.currentConfig().normalizedAgentServerUrl
        val resp = httpClient.post("$baseUrl/api/v1/portfolios/$portfolioId/settle-orders") {
            timeout {
                connectTimeoutMillis = 8_000
                requestTimeoutMillis = 30_000
            }
            headers.remove(HttpHeaders.Referrer)
        }
        val raw = resp.bodyAsText()
        if (!resp.status.isSuccess()) error("执行委托撮合失败 (HTTP ${resp.status.value}): $raw")
        json.decodeFromString<SettleOrdersResult>(raw)
    }

    suspend fun refreshValuation(portfolioId: String): ApiResult<RefreshValuationResult> = runSafe {
        val baseUrl = configStore.currentConfig().normalizedAgentServerUrl
        val resp = httpClient.post("$baseUrl/api/v1/portfolios/$portfolioId/refresh-valuation") {
            timeout {
                connectTimeoutMillis = 8_000
                requestTimeoutMillis = 45_000
            }
            headers.remove(HttpHeaders.Referrer)
        }
        val raw = resp.bodyAsText()
        if (!resp.status.isSuccess()) error("刷新持仓估值与评估失败 (HTTP ${resp.status.value}): $raw")
        json.decodeFromString<RefreshValuationResult>(raw)
    }

    suspend fun getOrderDetail(portfolioId: String, orderId: String): ApiResult<OrderDetailPayload> = runSafe {
        val baseUrl = configStore.currentConfig().normalizedAgentServerUrl
        val resp = httpClient.get("$baseUrl/api/v1/portfolios/$portfolioId/orders/$orderId") {
            timeout {
                connectTimeoutMillis = 5_000
                requestTimeoutMillis = 10_000
            }
            headers.remove(HttpHeaders.Referrer)
        }
        val raw = resp.bodyAsText()
        if (!resp.status.isSuccess()) error("获取委托轨迹失败 (HTTP ${resp.status.value})")
        json.decodeFromString<OrderDetailPayload>(raw)
    }

    suspend fun cancelOrder(portfolioId: String, orderId: String): ApiResult<PaperOrder> = runSafe {
        val baseUrl = configStore.currentConfig().normalizedAgentServerUrl
        val resp = httpClient.post("$baseUrl/api/v1/portfolios/$portfolioId/orders/$orderId/cancel") {
            timeout {
                connectTimeoutMillis = 5_000
                requestTimeoutMillis = 10_000
            }
            headers.remove(HttpHeaders.Referrer)
        }
        val raw = resp.bodyAsText()
        if (!resp.status.isSuccess()) error("撤销委托失败 (HTTP ${resp.status.value}): $raw")
        json.decodeFromString<PaperOrder>(raw)
    }

    // -------------------------------------------------------------------------
    // Phase 5A: AI 全市场自主选股 + 持仓自动巡检
    // -------------------------------------------------------------------------

    suspend fun createAutonomousCycle(
        portfolioId: String? = null,
        maxCandidates: Int = 4
    ): ApiResult<AutonomousCycleItem> = runSafe {
        val cfg = configStore.currentConfig()
        val baseUrl = cfg.normalizedAgentServerUrl
        val body = json.encodeToString(
            CreateAutonomousCycleReqDto(
                portfolioId = portfolioId,
                maxCandidates = maxCandidates.coerceIn(1, 5)
            )
        )
        val resp = httpClient.post("$baseUrl/api/v1/autonomous-cycles") {
            timeout {
                connectTimeoutMillis = 8_000
                requestTimeoutMillis = 15_000
            }
            headers.remove(HttpHeaders.Referrer)
            if (cfg.apiKey.isNotBlank()) header("X-DeepSeek-Api-Key", cfg.apiKey.trim())
            header("X-DeepSeek-Base-Url", cfg.normalizedBaseUrl)
            header("X-DeepSeek-Model", cfg.normalizedModel)
            header("X-DeepSeek-Thinking", cfg.enableThinking.toString())
            header("X-DeepSeek-Reasoning-Effort", cfg.reasoningEffortHeaderValue)
            header("X-LLM-Dialect", cfg.effectiveDialect.name)
            header("X-LLM-Profile-Id", cfg.activeProfileId)
            setBody(TextContent(body, ContentType.Application.Json))
        }
        val raw = resp.bodyAsText()
        if (!resp.status.isSuccess()) error("启动 AI 自主选股失败 (HTTP ${resp.status.value}): $raw")
        json.decodeFromString<AutonomousCycleItem>(raw)
    }

    suspend fun runArenaAllPortfolios(maxCandidates: Int = 4): ApiResult<ArenaRunAllResult> = runSafe {
        val cfg = configStore.currentConfig()
        val baseUrl = cfg.normalizedAgentServerUrl
        val body = json.encodeToString(ArenaRunAllReqDto(maxCandidates = maxCandidates.coerceIn(1, 5)))
        val resp = httpClient.post("$baseUrl/api/v1/arena/run-all") {
            timeout {
                connectTimeoutMillis = 8_000
                requestTimeoutMillis = 15_000
            }
            headers.remove(HttpHeaders.Referrer)
            if (cfg.apiKey.isNotBlank()) header("X-DeepSeek-Api-Key", cfg.apiKey.trim())
            header("X-DeepSeek-Base-Url", cfg.normalizedBaseUrl)
            header("X-DeepSeek-Model", cfg.normalizedModel)
            header("X-DeepSeek-Thinking", cfg.enableThinking.toString())
            header("X-DeepSeek-Reasoning-Effort", cfg.reasoningEffortHeaderValue)
            header("X-LLM-Dialect", cfg.effectiveDialect.name)
            header("X-LLM-Profile-Id", cfg.activeProfileId)
            setBody(TextContent(body, ContentType.Application.Json))
        }
        val raw = resp.bodyAsText()
        if (!resp.status.isSuccess()) error("启动全策略同步对照失败 (HTTP ${resp.status.value}): $raw")
        json.decodeFromString<ArenaRunAllResult>(raw)
    }

    suspend fun getAutonomousCycle(cycleId: String): ApiResult<AutonomousCycleItem> = runSafe {
        val baseUrl = configStore.currentConfig().normalizedAgentServerUrl
        val resp = httpClient.get("$baseUrl/api/v1/autonomous-cycles/$cycleId") {
            timeout {
                connectTimeoutMillis = 5_000
                requestTimeoutMillis = 10_000
            }
            headers.remove(HttpHeaders.Referrer)
        }
        val raw = resp.bodyAsText()
        if (!resp.status.isSuccess()) error("查询自主选股状态失败 (HTTP ${resp.status.value})")
        json.decodeFromString<AutonomousCycleItem>(raw)
    }

    suspend fun triggerManualSelfReview(portfolioId: String): ApiResult<PortfolioSelfReviewItem> = runSafe {
        val cfg = configStore.currentConfig()
        val baseUrl = cfg.normalizedAgentServerUrl
        val resp = httpClient.post("$baseUrl/api/v1/portfolios/$portfolioId/self-review") {
            timeout {
                connectTimeoutMillis = 8_000
                requestTimeoutMillis = 200_000
                socketTimeoutMillis = 200_000
            }
            headers.remove(HttpHeaders.Referrer)
            if (cfg.apiKey.isNotBlank()) header("X-DeepSeek-Api-Key", cfg.apiKey.trim())
            header("X-DeepSeek-Base-Url", cfg.normalizedBaseUrl)
            header("X-DeepSeek-Model", cfg.normalizedModel)
            header("X-DeepSeek-Thinking", cfg.enableThinking.toString())
            header("X-DeepSeek-Reasoning-Effort", cfg.reasoningEffortHeaderValue)
            header("X-LLM-Dialect", cfg.effectiveDialect.name)
            header("X-LLM-Profile-Id", cfg.activeProfileId)
        }
        val raw = resp.bodyAsText()
        if (!resp.status.isSuccess()) {
            val serverMsg = runCatching {
                json.parseToJsonElement(raw).let { el ->
                    (el as? kotlinx.serialization.json.JsonObject)?.get("message")
                        ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
                }
            }.getOrNull()?.takeIf { it.isNotBlank() }
            error(serverMsg ?: "HTTP ${resp.status.value}: $raw")
        }
        json.decodeFromString<PortfolioSelfReviewItem>(raw)
    }

    suspend fun syncLlmProfiles(
        profiles: List<LlmProviderProfile>,
        activeProfileId: String
    ): ApiResult<List<String>> = runSafe {
        val baseUrl = configStore.currentConfig().normalizedAgentServerUrl
        val payload = SyncLlmProfilesReqDto(
            profiles = profiles.map { p ->
                SyncLlmProfileItemDto(
                    id = p.id,
                    name = p.name,
                    dialect = p.dialect.name,
                    baseUrl = p.normalizedBaseUrl,
                    apiKey = p.apiKey.trim(),
                    modelId = p.normalizedModel,
                    enableThinking = p.enableThinking && p.dialect.supportsThinking,
                    reasoningEffort = p.normalizedReasoningEffort,
                    isDefault = p.id == activeProfileId
                )
            },
            activeProfileId = activeProfileId
        )
        val resp = httpClient.put("$baseUrl/api/v1/llm-profiles") {
            timeout {
                connectTimeoutMillis = 5_000
                requestTimeoutMillis = 10_000
            }
            headers.remove(HttpHeaders.Referrer)
            setBody(TextContent(json.encodeToString(payload), ContentType.Application.Json))
        }
        val raw = resp.bodyAsText()
        if (!resp.status.isSuccess()) error("同步多模型方案至后端失败 (HTTP ${resp.status.value}): $raw")
        runCatching { json.decodeFromString<SyncLlmProfilesRespDto>(raw).unboundPortfolioIds }.getOrDefault(emptyList())
    }

    suspend fun deleteLlmProfileOnServer(profileId: String): ApiResult<List<String>> = runSafe {
        val baseUrl = configStore.currentConfig().normalizedAgentServerUrl
        val resp = httpClient.delete("$baseUrl/api/v1/llm-profiles/$profileId") {
            timeout {
                connectTimeoutMillis = 5_000
                requestTimeoutMillis = 10_000
            }
            headers.remove(HttpHeaders.Referrer)
        }
        val raw = resp.bodyAsText()
        if (!resp.status.isSuccess()) error("删除服务端模型方案失败 (HTTP ${resp.status.value}): $raw")
        runCatching { json.decodeFromString<DeleteLlmProfileRespDto>(raw).fallbackPortfolioIds }.getOrDefault(emptyList())
    }

    suspend fun getHithinkStatus(): ApiResult<HithinkIntegrationStatus> = runSafe {
        val baseUrl = configStore.currentConfig().normalizedAgentServerUrl
        val resp = httpClient.get("$baseUrl/api/v1/integrations/hithink") {
            timeout {
                connectTimeoutMillis = 5_000
                requestTimeoutMillis = 8_000
            }
            headers.remove(HttpHeaders.Referrer)
        }
        val raw = resp.bodyAsText()
        if (!resp.status.isSuccess()) error("获取同花顺数据集成状态失败 (HTTP ${resp.status.value})")
        json.decodeFromString<HithinkIntegrationStatus>(raw)
    }

    suspend fun updateHithinkApiKey(
        apiKey: String,
        clearKey: Boolean = false
    ): ApiResult<HithinkIntegrationStatus> = runSafe {
        val baseUrl = configStore.currentConfig().normalizedAgentServerUrl
        val resp = httpClient.put("$baseUrl/api/v1/integrations/hithink") {
            timeout {
                connectTimeoutMillis = 5_000
                requestTimeoutMillis = 10_000
            }
            headers.remove(HttpHeaders.Referrer)
            setBody(
                TextContent(
                    json.encodeToString(UpdateHithinkConfigReqDto(apiKey = apiKey.trim(), clearKey = clearKey)),
                    ContentType.Application.Json
                )
            )
        }
        val raw = resp.bodyAsText()
        if (!resp.status.isSuccess()) error("保存同花顺 Key 失败 (HTTP ${resp.status.value}): $raw")
        json.decodeFromString<HithinkIntegrationStatus>(raw)
    }

    suspend fun testHithinkApiKey(apiKey: String = ""): ApiResult<HithinkTestResult> = runSafe {
        val baseUrl = configStore.currentConfig().normalizedAgentServerUrl
        val resp = httpClient.post("$baseUrl/api/v1/integrations/hithink/test") {
            timeout {
                connectTimeoutMillis = 6_000
                requestTimeoutMillis = 15_000
            }
            headers.remove(HttpHeaders.Referrer)
            setBody(
                TextContent(
                    json.encodeToString(TestHithinkConfigReqDto(apiKey = apiKey.trim())),
                    ContentType.Application.Json
                )
            )
        }
        val raw = resp.bodyAsText()
        if (!resp.status.isSuccess()) error("测试同花顺 Key 失败 (HTTP ${resp.status.value}): $raw")
        json.decodeFromString<HithinkTestResult>(raw)
    }

    private fun ServerRunDetailDto.toDomainPayload(): AgentRunPollPayload {
        val snapshotJson = inputSnapshot?.let { json.encodeToString(it) }.orEmpty()
        val runSummary = AgentRunSummary(
            id = run.id,
            symbol = run.symbol,
            stockName = run.stockName,
            tradeDate = run.tradeDate,
            status = AgentRunStatus.entries.firstOrNull { it.name == run.status } ?: AgentRunStatus.FAILED,
            agentId = run.agentId,
            modelId = run.modelId,
            promptVersion = run.promptVersion,
            toolSchemaVersion = run.toolSchemaVersion,
            strategyVersion = run.strategyVersion,
            startedAt = run.startedAt,
            completedAt = run.completedAt,
            durationMs = run.durationMs,
            iterationCount = run.iterationCount,
            toolCallCount = run.toolCallCount,
            totalTokens = run.totalTokens,
            costEstimateCny = run.costEstimateCny,
            costEstimateUsd = run.costEstimateUsd,
            resultDecisionId = run.resultDecisionId,
            errorCode = run.errorCode,
            errorMessage = run.errorMessage,
            toolTraces = toolTraces,
            wasIdempotentHit = wasIdempotentHit
        )
        return AgentRunPollPayload(
            run = runSummary,
            decision = decision?.toDomain(snapshotJson = snapshotJson)
        )
    }

    private fun ServerDecisionDto.toDomain(snapshotJson: String = ""): StockDecision = StockDecision(
        id = id,
        portfolioId = portfolioId,
        symbol = symbol,
        stockName = stockName.ifBlank { symbol },
        decisionDate = decisionDate,
        generatedAt = generatedAt,
        generatedEpochMs = generatedEpochMs,
        dataAsOf = dataAsOf,
        action = DecisionAction.entries.firstOrNull { it.name == action } ?: DecisionAction.INSUFFICIENT_DATA,
        summary = summary,
        referencePrice = referencePrice,
        horizonMinDays = horizonMinDays,
        horizonMaxDays = horizonMaxDays,
        entryPlan = entryPlan,
        invalidationConditions = invalidationConditions,
        riskFactors = riskFactors,
        suggestedMaxPositionRatio = suggestedMaxPositionRatio,
        supportingEvidence = supportingEvidence,
        contradictingEvidence = contradictingEvidence,
        dataSufficiency = DataSufficiency.entries.firstOrNull { it.name == dataSufficiency }
            ?: DataSufficiency.INSUFFICIENT,
        missingData = missingData,
        limitations = limitations,
        dataStatus = DataQualityStatus.entries.firstOrNull { it.name == dataStatus } ?: DataQualityStatus.NORMAL,
        confidenceLabel = ConfidenceLabel.entries.firstOrNull { it.name == confidenceLabel } ?: ConfidenceLabel.LOW,
        confidenceExplanation = confidenceExplanation,
        modelId = modelId,
        promptVersion = promptVersion,
        indicatorVersion = indicatorVersion,
        tradingRuleVersion = tradingRuleVersion,
        inputSnapshotId = inputSnapshotId,
        inputSnapshotJson = snapshotJson,
        rawOutputJson = rawOutputJson,
        validationStatus = DecisionValidationStatus.entries.firstOrNull { it.name == validationStatus }
            ?: DecisionValidationStatus.INVALID_FORMAT,
        errorMessage = errorMessage,
        triggerType = AnalysisTriggerType.entries.firstOrNull { it.name == triggerType }
            ?: AnalysisTriggerType.USER_MANUAL,
        isLatestForDate = isLatestForDate,
        rerunReason = rerunReason,
        enteredSimulationFlow = enteredSimulationFlow,
        analysisRunId = analysisRunId,
        toolTraceIds = toolTraceIds,
        dataSourcesUsed = dataSourcesUsed,
        unavailableSources = unavailableSources,
        analysisScope = analysisScope,
        completionStatus = completionStatus,
        toolSchemaVersion = toolSchemaVersion,
        strategyVersion = strategyVersion
    )

    private suspend inline fun <T> runSafe(crossinline block: suspend () -> T): ApiResult<T> =
        withContext(Dispatchers.IO) {
            try {
                ApiResult.Success(block())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ApiResult.Error(e)
            }
        }
}
