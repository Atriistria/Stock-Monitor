package com.atride.asm.data.decision

import com.atride.asm.core.calendar.AShareTradingCalendar
import com.atride.asm.core.model.AnalysisTriggerType
import com.atride.asm.core.model.CandleBar
import com.atride.asm.core.model.DecisionInputSnapshot
import com.atride.asm.core.model.DecisionValidationStatus
import com.atride.asm.core.model.MarketType
import com.atride.asm.core.model.Stock
import com.atride.asm.core.model.StockDecision
import com.atride.asm.core.network.ApiResult
import com.atride.asm.core.network.StockApiService
import com.atride.asm.data.ai.AiConfigStore
import com.atride.asm.data.ai.DeepSeekChatRequest
import com.atride.asm.data.ai.DeepSeekChatResponse
import com.atride.asm.data.ai.DeepSeekMessage
import com.atride.asm.data.ai.DeepSeekParsers
import com.atride.asm.data.ai.DeepSeekResponseFormat
import com.atride.asm.data.ai.DeepSeekThinking
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.content.TextContent
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import java.time.LocalDate
import java.time.ZonedDateTime

data class DecisionModelResponse(
    val modelId: String,
    val rawContent: String
)

interface DecisionModelClient {
    suspend fun requestDecision(
        systemPrompt: String,
        userPrompt: String
    ): Result<DecisionModelResponse>

    suspend fun activeModelId(): String
}

/**
 * 复用现有 [AiConfigStore] 与 Ktor HttpClient 的 DeepSeek 决策模型客户端。
 */
class DeepSeekDecisionModelClient(
    private val httpClientProvider: Lazy<HttpClient>,
    private val configStore: AiConfigStore
) : DecisionModelClient {

    private val httpClient: HttpClient
        get() = httpClientProvider.value

    override suspend fun activeModelId(): String = configStore.currentConfig().normalizedModel

    override suspend fun requestDecision(
        systemPrompt: String,
        userPrompt: String
    ): Result<DecisionModelResponse> = withContext(Dispatchers.IO) {
        val config = configStore.currentConfig()
        if (!config.isConfigured) {
            return@withContext Result.failure(
                IllegalStateException("未配置 DeepSeek API Key，请前往「AI分析」页右上角配置后再生成决策")
            )
        }

        val model = config.normalizedModel
        val endpoint = "${config.normalizedBaseUrl}/chat/completions"
        val enableThinking = config.enableThinking
        val reasoningEffort = config.normalizedReasoningEffort
        val useDeepSeekThinking = config.isDeepSeekEndpoint

        val payload = DeepSeekChatRequest(
            model = model,
            messages = listOf(
                DeepSeekMessage(role = "system", content = systemPrompt),
                DeepSeekMessage(role = "user", content = userPrompt)
            ),
            temperature = if (enableThinking) null else 0.15,
            maxTokens = if (enableThinking) {
                when (reasoningEffort) {
                    "max" -> 32_768
                    "high" -> 24_576
                    else -> 12_288
                }
            } else {
                1400
            },
            responseFormat = DeepSeekResponseFormat("json_object"),
            thinking = if (useDeepSeekThinking) {
                DeepSeekThinking(if (enableThinking) "enabled" else "disabled")
            } else {
                null
            },
            reasoningEffort = if (useDeepSeekThinking && enableThinking) reasoningEffort else null
        )

        try {
            val bodyJson = DeepSeekParsers.json.encodeToString(payload)
            val response = httpClient.post(endpoint) {
                timeout {
                    connectTimeoutMillis = 15_000
                    requestTimeoutMillis = if (enableThinking) 180_000 else 60_000
                    socketTimeoutMillis = if (enableThinking) 180_000 else 60_000
                }
                headers.remove(HttpHeaders.Referrer)
                header(HttpHeaders.Authorization, "Bearer ${config.apiKey.trim()}")
                setBody(TextContent(bodyJson, ContentType.Application.Json))
            }

            val rawBody = response.bodyAsText()
            if (!response.status.isSuccess()) {
                val apiErrorMsg = runCatching {
                    DeepSeekParsers.json.decodeFromString<DeepSeekChatResponse>(rawBody).error?.message
                }.getOrNull()
                val friendly = when (response.status.value) {
                    401 -> "API Key 无效或未授权 (HTTP 401)"
                    402 -> "DeepSeek 账户余额不足 (HTTP 402)"
                    429 -> "请求过于频繁，触发限流 (HTTP 429)"
                    500, 502, 503 -> "DeepSeek 服务暂时繁忙 (HTTP ${response.status.value})"
                    else -> apiErrorMsg?.let { "HTTP ${response.status.value}: $it" } ?: "HTTP ${response.status.value}"
                }
                return@withContext Result.failure(IllegalStateException(friendly))
            }

            val parsed = DeepSeekParsers.json.decodeFromString<DeepSeekChatResponse>(rawBody)
            val content = parsed.choices.firstOrNull()?.message?.content?.trim()
            if (content.isNullOrBlank()) {
                Result.failure(IllegalStateException("DeepSeek 返回空内容"))
            } else {
                Result.success(DecisionModelResponse(modelId = model, rawContent = content))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}

interface DecisionStore {
    suspend fun findFormalAutoDecision(
        symbol: String,
        decisionDate: String,
        promptVersion: String
    ): StockDecision?

    suspend fun saveDecisionAsLatestForDate(decision: StockDecision)
}

data class DecisionRunOutcome(
    val decision: StockDecision,
    val wasIdempotentHit: Boolean = false
)

/**
 * AI 日线投资决策引擎。
 *
 * 严格按流程执行：
 * 1. 幂等检查（同一标的 + 同一决策日 + 同一 Prompt 版本 + DAILY_AUTO 不重复调用与写入）；
 * 2. 拉取原始未复权 K 线 (`fqt=0`)、前复权 K 线 (`fqt=1`)、单股涨跌停/停牌状态、沪深300基准；
 * 3. 收盘与数据完整性校验 + 本地确定性指标计算；
 * 4. 构造结构化输入快照并调用 DeepSeek；
 * 5. 本地严格输出校验（枚举、参考价、合规措辞、缺失项强制声明）并持久化。
 */
class AiDecisionEngine(
    private val stockApiService: StockApiService,
    private val modelClient: DecisionModelClient,
    private val decisionStore: DecisionStore,
    private val promptVersion: String = DEFAULT_PROMPT_VERSION,
    private val tradingRuleVersion: String = DEFAULT_TRADING_RULE_VERSION,
    private val clockProvider: () -> ZonedDateTime = { AShareTradingCalendar.nowShanghai() }
) {
    suspend fun runForStock(
        stock: Stock,
        targetDate: LocalDate? = null,
        triggerType: AnalysisTriggerType = AnalysisTriggerType.DAILY_AUTO,
        rerunReason: String? = null,
        cachedBenchmarkBars: List<CandleBar>? = null
    ): DecisionRunOutcome = withContext(Dispatchers.IO) {
        val now = clockProvider()
        val decisionDate = targetDate ?: AShareTradingCalendar.latestClosedTradingDate(now)
        val decisionDateStr = decisionDate.toString()

        // 1. 幂等校验：自动日线任务在同一交易日 + 同一 Prompt 版本下已存在有效决策时，直接复用
        if (triggerType == AnalysisTriggerType.DAILY_AUTO) {
            val existing = decisionStore.findFormalAutoDecision(
                symbol = stock.symbol,
                decisionDate = decisionDateStr,
                promptVersion = promptVersion
            )
            if (existing != null) {
                return@withContext DecisionRunOutcome(decision = existing, wasIdempotentHit = true)
            }
        }

        val currentModel = runCatching { modelClient.activeModelId() }.getOrDefault("deepseek-flash")

        // 2. V1 范围检查：仅支持沪深 A 股普通股票进行正式日线决策与后续模拟交易
        if (stock.market != MarketType.A_SHARE) {
            val blocked = DecisionValidator.prepareAndValidateInput(
                symbol = stock.symbol,
                stockName = stock.name,
                exchange = stock.market.displayName,
                decisionDate = decisionDate,
                nowShanghai = now,
                rawUnadjustedBars = emptyList(),
                adjustedBars = emptyList()
            )
            val fallbackBlocked = if (blocked is InputCheckResult.Blocked) {
                blocked.copy(reason = "V1 日线决策与模拟交易仅支持沪深 A 股，当前标的属于${stock.market.displayName}。")
            } else {
                InputCheckResult.Blocked(
                    snapshot = (blocked as InputCheckResult.Ready).snapshot,
                    status = DecisionValidationStatus.DATA_INSUFFICIENT,
                    reason = "V1 日线决策仅支持沪深 A 股。"
                )
            }
            val decision = DecisionValidator.buildBlockedDecision(
                blocked = fallbackBlocked,
                modelId = currentModel,
                promptVersion = promptVersion,
                tradingRuleVersion = tradingRuleVersion,
                triggerType = triggerType,
                rerunReason = rerunReason,
                generatedAt = now
            )
            decisionStore.saveDecisionAsLatestForDate(decision)
            return@withContext DecisionRunOutcome(decision)
        }

        // 3. 收盘时间前置校验（未收盘则直接拦截，避免无意义拉取和调用 AI）
        if (!AShareTradingCalendar.isDailyDataClosed(decisionDate, now)) {
            val blocked = DecisionValidator.prepareAndValidateInput(
                symbol = stock.symbol,
                stockName = stock.name,
                exchange = resolveExchangeName(stock.symbol, stock.secId),
                decisionDate = decisionDate,
                nowShanghai = now,
                rawUnadjustedBars = emptyList(),
                adjustedBars = emptyList()
            ) as InputCheckResult.Blocked
            val decision = DecisionValidator.buildBlockedDecision(
                blocked = blocked,
                modelId = currentModel,
                promptVersion = promptVersion,
                tradingRuleVersion = tradingRuleVersion,
                triggerType = triggerType,
                rerunReason = rerunReason,
                generatedAt = now
            )
            decisionStore.saveDecisionAsLatestForDate(decision)
            return@withContext DecisionRunOutcome(decision)
        }

        // 4. 并发拉取：原始未复权日K(fqt=0)、前复权日K(fqt=1)、单股详情(涨跌停/停牌)、沪深300基准
        val (rawBars, adjBars, quote, benchBars) = coroutineScope {
            val rawDef = async {
                stockApiService.getKlines(
                    symbol = stock.symbol,
                    klt = 101,
                    limit = 260,
                    secIdHint = stock.secId,
                    fqt = 0
                )
            }
            val adjDef = async {
                stockApiService.getKlines(
                    symbol = stock.symbol,
                    klt = 101,
                    limit = 260,
                    secIdHint = stock.secId,
                    fqt = 1
                )
            }
            val quoteDef = async {
                stockApiService.getStockQuote(stock.symbol, stock.secId)
            }
            val benchDef = async {
                if (cachedBenchmarkBars != null) {
                    ApiResult.Success(cachedBenchmarkBars)
                } else {
                    stockApiService.getBenchmarkKlines(limit = 80)
                }
            }
            FetchBundle(
                rawBars = (rawDef.await() as? ApiResult.Success)?.data.orEmpty(),
                adjBars = (adjDef.await() as? ApiResult.Success)?.data.orEmpty(),
                quote = (quoteDef.await() as? ApiResult.Success)?.data,
                benchBars = (benchDef.await() as? ApiResult.Success)?.data.orEmpty()
            )
        }

        val inputCheck = DecisionValidator.prepareAndValidateInput(
            symbol = stock.symbol,
            stockName = quote?.name?.takeIf { it.isNotBlank() } ?: stock.name,
            exchange = resolveExchangeName(stock.symbol, stock.secId),
            decisionDate = decisionDate,
            nowShanghai = now,
            rawUnadjustedBars = rawBars,
            adjustedBars = adjBars,
            upperLimit = quote?.upperLimit ?: Double.NaN,
            lowerLimit = quote?.lowerLimit ?: Double.NaN,
            tradingStatusCode = quote?.tradingStatusCode ?: 0,
            benchmarkBars = benchBars
        )

        val snapshot = when (inputCheck) {
            is InputCheckResult.Blocked -> {
                val blockedDecision = DecisionValidator.buildBlockedDecision(
                    blocked = inputCheck,
                    modelId = currentModel,
                    promptVersion = promptVersion,
                    tradingRuleVersion = tradingRuleVersion,
                    triggerType = triggerType,
                    rerunReason = rerunReason,
                    generatedAt = now
                )
                decisionStore.saveDecisionAsLatestForDate(blockedDecision)
                return@withContext DecisionRunOutcome(blockedDecision)
            }
            is InputCheckResult.Ready -> inputCheck.snapshot
        }

        // 5. 组装结构化输入提示词并调用 AI
        val userPrompt = buildUserPrompt(snapshot)
        val aiResult = modelClient.requestDecision(
            systemPrompt = DECISION_SYSTEM_PROMPT,
            userPrompt = userPrompt
        )

        val finalDecision = aiResult.fold(
            onSuccess = { response ->
                DecisionValidator.validateAndBuildDecision(
                    rawAiOutput = response.rawContent,
                    snapshot = snapshot,
                    modelId = response.modelId,
                    promptVersion = promptVersion,
                    tradingRuleVersion = tradingRuleVersion,
                    triggerType = triggerType,
                    rerunReason = rerunReason,
                    generatedAt = now
                )
            },
            onFailure = { err ->
                DecisionValidator.buildRequestFailedDecision(
                    snapshot = snapshot,
                    errorReason = err.message ?: "网络或模型服务异常",
                    modelId = currentModel,
                    promptVersion = promptVersion,
                    tradingRuleVersion = tradingRuleVersion,
                    triggerType = triggerType,
                    rerunReason = rerunReason,
                    generatedAt = now
                )
            }
        )

        decisionStore.saveDecisionAsLatestForDate(finalDecision)
        DecisionRunOutcome(finalDecision)
    }

    private data class FetchBundle(
        val rawBars: List<CandleBar>,
        val adjBars: List<CandleBar>,
        val quote: Stock?,
        val benchBars: List<CandleBar>
    )

    private fun resolveExchangeName(symbol: String, secId: String): String = when {
        secId.startsWith("1.") || symbol.startsWith("6") -> "SSE"
        secId.startsWith("0.") || symbol.startsWith("0") || symbol.startsWith("3") -> "SZSE"
        else -> "CN_A"
    }

    private fun buildUserPrompt(snapshot: DecisionInputSnapshot): String {
        val snapshotJson = DeepSeekParsers.json.encodeToString(snapshot)
        return buildString {
            appendLine("请基于以下已校验的收盘行情与本地计算技术指标快照，生成严格符合 JSON Schema 的日线投资研究决策：")
            appendLine()
            appendLine(snapshotJson)
            appendLine()
            appendLine("重要提醒：")
            appendLine("1. referencePrice 必须严格等于 rawPrice.close（${snapshot.rawPrice?.close}），禁止编造或修改价格。")
            appendLine("2. 当前 fundamentals 与 newsAndAnnouncements 均为 null，严禁声称已做基本面或公告消息面分析。")
            appendLine("3. 空仓观望（WATCH）完全合法，不要为了交易而强行输出 BUY。")
        }
    }

    companion object {
        const val DEFAULT_PROMPT_VERSION = "DECISION_PROMPT_V1_2026_12"
        const val DEFAULT_TRADING_RULE_VERSION = "CN_A_2026_07"

        const val DECISION_SYSTEM_PROMPT = """
你是“AI 股票研究与模拟投资系统”的日线投资决策引擎（V1：技术面 + 市场环境分析）。
你必须严格遵守以下规范：
1. 事实严谨：所有分析必须严格基于输入 JSON 中的 rawPrice、indicators 与 benchmarkContext。绝对禁止编造任何未提供的价格、财务指标、公告、新闻或资金流向。
2. 动作白名单：action 只能是以下 6 个枚举值之一（严格大写）：
   - BUY（买入候选）
   - HOLD（持有/继续观察）
   - REDUCE（减仓）
   - SELL（卖出）
   - WATCH（观望，无足够交易理由时优先选择）
   - INSUFFICIENT_DATA（数据不足）
3. 禁止确定性承诺：严禁使用“强烈推荐”“稳赚”“必涨”“确定性买入”等措辞；严禁输出未经校准的百分比胜率（例如“80%概率上涨”）。
4. 反向证据必填：必须主动列出 1~4 条与当前结论相反的证据或风险因素（contradicting）。
5. 输出格式：必须且只能返回一个合法 JSON 对象，字段如下：
{
  "symbol": "股票代码",
  "decisionDate": "YYYY-MM-DD",
  "action": "BUY | HOLD | REDUCE | SELL | WATCH | INSUFFICIENT_DATA",
  "summary": "1~2句简明中文结论，客观克制",
  "timeHorizonTradingDays": {"min": 5, "max": 20},
  "referencePrice": 0.0,
  "entryPlan": {
    "type": "NEXT_SESSION_OPEN | CONDITIONAL_LIMIT | NONE",
    "limitPrice": null,
    "conditions": ["入场观察条件（如适用）"]
  },
  "riskPlan": {
    "invalidationConditions": ["判断失效条件1", "判断失效条件2"],
    "riskFactors": ["主要风险1", "主要风险2"],
    "suggestedMaxPositionRatio": 0.15
  },
  "evidence": {
    "supporting": ["基于输入指标的支持证据1", "支持证据2", "支持证据3"],
    "contradicting": ["反向证据或风险点1", "反向证据或风险点2"]
  },
  "dataAssessment": {
    "sufficiency": "MEDIUM | LOW | INSUFFICIENT",
    "missingData": ["财务基本面数据", "公司公告与新闻数据"],
    "limitations": ["当前仅为日线技术面与市场环境评估，非完整基本面研究"]
  },
  "confidenceLabel": "HIGH | MEDIUM | LOW",
  "confidenceExplanation": "说明为何给出该判断等级，并明确其不是统计概率"
}
"""
    }
}
