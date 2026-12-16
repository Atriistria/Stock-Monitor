package com.atride.asm.data.ai

import com.atride.asm.core.format.MarketFormatters
import com.atride.asm.core.model.AnnouncementRiskLevel
import com.atride.asm.core.model.CandleBar
import com.atride.asm.core.model.MarketOverview
import com.atride.asm.core.model.MarketType
import com.atride.asm.core.model.MonitorRule
import com.atride.asm.core.model.Stock
import com.atride.asm.core.model.StockAnnouncementDigest
import com.atride.asm.core.network.ApiResult
import com.atride.asm.core.network.StockApiService
import com.atride.asm.core.rule.AnnouncementRiskClassifier
import com.atride.asm.data.local.db.WatchlistDao
import com.atride.asm.data.local.db.toDomain
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 基于 DeepSeek OpenAI 兼容接口的真实 AI 分析与规则解析服务。
 *
 * 架构职责边界：
 * 1. 分析前先从东方财富拉取真实实时报价 + 近 10 日 K 线，把客观数据作为上下文注入，严禁模型编造价格/新闻；
 * 2. 强制要求模型返回 JSON，经 [DeepSeekParsers] 校验后再交给 UI，不直接渲染失控原始文本；
 * 3. 若用户尚未配置 API Key，平滑降级到 [LocalAiAnalysisService] 并提示前往右上角设置。
 */
class DeepSeekAiAnalysisService(
    private val httpClientProvider: Lazy<HttpClient>,
    private val configStore: AiConfigStore,
    private val stockApiService: StockApiService,
    private val watchlistDao: WatchlistDao,
    private val fallbackService: LocalAiAnalysisService = LocalAiAnalysisService()
) : AiAnalysisService {

    private val httpClient: HttpClient
        get() = httpClientProvider.value

    override suspend fun analyze(request: AnalysisRequest): AnalysisResponse =
        withContext(Dispatchers.IO) {
            val config = configStore.currentConfig()
            if (!config.isConfigured) {
                val local = fallbackService.analyze(request)
                return@withContext local.copy(
                    evidenceSourceTime = "${local.evidenceSourceTime}（本地演示模式）",
                    uncertaintyNote = "当前尚未配置 DeepSeek API Key，以上为本地示例回复；点击右上角设置图标配置 Key 后即可基于东方财富实时行情进行真实分析。"
                )
            }

            val marketContext = buildMarketContext(request)
            val nowTime = currentTimeString()
            val modeLabel = config.displayModeLabel
            val evidenceTime = buildString {
                if (marketContext.quoteTimestamp.isNotBlank()) {
                    append("行情基准 ${marketContext.quoteTimestamp} · ")
                }
                append("模型 $modeLabel · 生成 $nowTime")
            }

            val userPrompt = buildString {
                appendLine("【用户问题】")
                appendLine(request.question.trim())
                if (request.relatedFacts.isNotEmpty()) {
                    appendLine()
                    appendLine("【关联提示】")
                    request.relatedFacts.forEach { appendLine("- $it") }
                }
                appendLine()
                appendLine("【已采集的实时客观行情数据】")
                appendLine(marketContext.contextText)
                appendLine()
                appendLine("请严格基于上述客观数据，按系统要求的 JSON 格式输出分析结论。")
            }

            val completion = callChatCompletion(
                config = config,
                systemPrompt = buildAnalysisSystemPrompt(),
                userPrompt = userPrompt,
                temperature = 0.25,
                maxTokens = 1024,
                enableThinking = config.enableThinking && config.effectiveDialect.supportsThinking,
                requireJsonObject = true
            )

            completion.fold(
                onSuccess = { rawText ->
                    DeepSeekParsers.parseAnalysisResponse(
                        rawContent = rawText,
                        evidenceSourceTime = evidenceTime
                    )
                },
                onFailure = { err ->
                    AnalysisResponse(
                        content = "${config.effectiveDialect.displayName} 接口调用失败：${err.message ?: "网络或服务异常"}。\n请检查右上角 API Key、模型名称与网络连通性后重试。",
                        structuredFacts = marketContext.fallbackFacts,
                        evidenceSourceTime = evidenceTime,
                        uncertaintyNote = "本次未能完成在线 AI 归因，以上仅保留已采集的实时行情快照。"
                    )
                }
            )
        }

    override suspend fun parseRule(request: RuleParseRequest): MonitorRule =
        withContext(Dispatchers.IO) {
            val config = configStore.currentConfig()
            if (!config.isConfigured) {
                return@withContext fallbackService.parseRule(request)
            }

            val userPrompt = buildString {
                appendLine("目标股票代码（可为空）：${request.symbol.ifBlank { "未指定，请尽量从描述中提取6位A股或5位港股或美股代码，没有则留空" }}")
                appendLine("用户自然语言监控描述：${request.naturalPrompt.trim()}")
                appendLine("请输出严格 JSON 对象。")
            }

            val completion = callChatCompletion(
                config = config,
                systemPrompt = RULE_PARSE_SYSTEM_PROMPT,
                userPrompt = userPrompt,
                temperature = 0.1,
                maxTokens = 512,
                enableThinking = false,
                requireJsonObject = true
            )

            completion.fold(
                onSuccess = { rawText ->
                    val parsed = DeepSeekParsers.parseMonitorRule(
                        rawContent = rawText,
                        fallbackSymbol = request.symbol
                    )
                    if (parsed.isEmpty) {
                        fallbackService.parseRule(request)
                    } else {
                        parsed
                    }
                },
                onFailure = {
                    fallbackService.parseRule(request)
                }
            )
        }

    override suspend fun testConnection(config: AiProviderConfig): Result<String> =
        withContext(Dispatchers.IO) {
            if (!config.isConfigured) {
                return@withContext Result.failure(IllegalArgumentException("请先填写 DeepSeek API Key"))
            }
            callChatCompletion(
                config = config,
                systemPrompt = "你是一个连通性测试助手，请返回 JSON：{\"status\":\"ok\"}。",
                userPrompt = "ping",
                temperature = 0.0,
                maxTokens = 64,
                enableThinking = false,
                requireJsonObject = true
            ).map {
                "${config.effectiveDialect.displayName} 连接成功（${config.normalizedModel}）"
            }
        }

    override suspend fun fetchAvailableModels(
        apiKey: String,
        baseUrl: String,
        dialect: LlmProviderDialect
    ): Result<List<String>> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("请先填写 API Key 再拉取模型列表"))
        }
        val cleanBase = baseUrl.trim().trimEnd('/').ifBlank { dialect.defaultBaseUrl }
        if (cleanBase.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("请先填写接口 Base URL"))
        }
        val endpoint = "$cleanBase/models"
        try {
            val response = httpClient.get(endpoint) {
                timeout {
                    connectTimeoutMillis = 12_000
                    requestTimeoutMillis = 20_000
                    socketTimeoutMillis = 20_000
                }
                headers.remove(HttpHeaders.Referrer)
                header(HttpHeaders.Authorization, "Bearer $cleanKey")
                if (dialect == LlmProviderDialect.OPENROUTER) {
                    header("HTTP-Referer", "https://github.com/Atriistria/Stock-Monitor")
                    header("X-Title", "StockMonitor")
                }
            }
            val rawBody = response.bodyAsText()
            if (!response.status.isSuccess()) {
                val apiErrorMsg = runCatching {
                    DeepSeekParsers.json.decodeFromString<DeepSeekChatResponse>(rawBody).error?.message
                }.getOrNull()
                val friendly = when (response.status.value) {
                    401 -> "${dialect.displayName} API Key 无效或未授权 (HTTP 401)"
                    403 -> "${dialect.displayName} 无权访问模型列表 (HTTP 403)"
                    404 -> "${dialect.displayName} 端点不支持 /models 自动发现，可直接手动输入模型 ID"
                    else -> apiErrorMsg?.let { "HTTP ${response.status.value}: $it" } ?: "HTTP ${response.status.value}"
                }
                return@withContext Result.failure(IllegalStateException(friendly))
            }
            val parsed = parseOpenAiModelsList(rawBody)
            if (parsed.isEmpty()) {
                Result.failure(IllegalStateException("接口返回空模型列表，可直接手动输入模型 ID"))
            } else {
                Result.success(parsed)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun callChatCompletion(
        config: AiProviderConfig,
        systemPrompt: String,
        userPrompt: String,
        temperature: Double,
        maxTokens: Int,
        enableThinking: Boolean,
        requireJsonObject: Boolean
    ): Result<String> {
        val model = config.normalizedModel
        val dialect = config.effectiveDialect
        val endpoint = "${config.normalizedBaseUrl}/chat/completions"

        val payload = LlmDialectRequestBuilder.buildChatRequest(
            dialect = dialect,
            model = model,
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            temperature = temperature,
            nonThinkingMaxTokens = maxTokens,
            enableThinking = enableThinking && dialect.supportsThinking,
            reasoningEffort = config.normalizedReasoningEffort,
            requireJsonObject = requireJsonObject
        )

        return try {
            val requestBodyJson = DeepSeekParsers.json.encodeToString(payload)
            val response = httpClient.post(endpoint) {
                timeout {
                    connectTimeoutMillis = 15_000
                    requestTimeoutMillis = if (enableThinking) 180_000 else 60_000
                    socketTimeoutMillis = if (enableThinking) 180_000 else 60_000
                }
                headers.remove(HttpHeaders.Referrer)
                header(HttpHeaders.Authorization, "Bearer ${config.apiKey.trim()}")
                if (dialect == LlmProviderDialect.OPENROUTER) {
                    header("HTTP-Referer", "https://github.com/Atriistria/Stock-Monitor")
                    header("X-Title", "StockMonitor")
                }
                setBody(TextContent(requestBodyJson, ContentType.Application.Json))
            }

            val rawBody = response.bodyAsText()
            if (!response.status.isSuccess()) {
                val apiErrorMsg = runCatching {
                    DeepSeekParsers.json.decodeFromString<DeepSeekChatResponse>(rawBody).error?.message
                }.getOrNull()
                val friendlyError = when (response.status.value) {
                    401 -> "${dialect.displayName} API Key 无效或未授权 (HTTP 401)"
                    402 -> "${dialect.displayName} 账户余额不足 (HTTP 402)"
                    429 -> "${dialect.displayName} 请求过于频繁或触发限流，请稍后重试 (HTTP 429)"
                    500, 502, 503 -> "${dialect.displayName} 服务暂时繁忙 (HTTP ${response.status.value})"
                    else -> apiErrorMsg?.let { "HTTP ${response.status.value}: $it" }
                        ?: "HTTP ${response.status.value}"
                }
                return Result.failure(IllegalStateException(friendlyError))
            }

            val parsed = DeepSeekParsers.json.decodeFromString<DeepSeekChatResponse>(rawBody)
            val content = parsed.choices.firstOrNull()?.message?.content?.trim()
            if (content.isNullOrBlank()) {
                Result.failure(IllegalStateException("${dialect.displayName} 返回空内容"))
            } else {
                Result.success(content)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private data class MarketContextSnapshot(
        val contextText: String,
        val quoteTimestamp: String,
        val fallbackFacts: List<String>
    )

    private suspend fun buildMarketContext(request: AnalysisRequest): MarketContextSnapshot {
        val watchedStocks = runCatching {
            watchlistDao.getAllOnce().map { it.toDomain() }
        }.getOrDefault(emptyList())

        val target = resolveTargetStock(request, watchedStocks)
        if (target != null) {
            val (quoteResult, klineResult, announcementResult) = coroutineScope {
                val q = async { stockApiService.getStockQuote(target.symbol, target.secIdHint) }
                val k = async {
                    stockApiService.getKlines(
                        symbol = target.symbol,
                        klt = 101,
                        limit = 20,
                        secIdHint = target.secIdHint
                    )
                }
                val a = async {
                    if (AnnouncementRiskClassifier.isSupportedAShare(target.symbol)) {
                        runCatching {
                            stockApiService.getStockAnnouncements(
                                symbol = target.symbol,
                                lookbackDays = 30,
                                forceRefresh = false
                            )
                        }.getOrNull()
                    } else {
                        null
                    }
                }
                Triple(q.await(), k.await(), a.await())
            }

            val quote = (quoteResult as? ApiResult.Success)?.data
            val klines = (klineResult as? ApiResult.Success)?.data.orEmpty()
            val announcements = (announcementResult as? ApiResult.Success)?.data
            return formatSingleStockContext(target.symbol, quote, klines, announcements)
        }

        val overviewResult = stockApiService.getMarketOverview(MarketType.A_SHARE)
        val overview = (overviewResult as? ApiResult.Success)?.data
        return formatMarketOverviewContext(overview, watchedStocks)
    }

    private data class TargetHint(val symbol: String, val secIdHint: String = "")

    private fun resolveTargetStock(
        request: AnalysisRequest,
        watchedStocks: List<Stock>
    ): TargetHint? {
        val explicitSymbol = request.symbol?.trim().orEmpty()
        if (explicitSymbol.isNotBlank()) {
            val matched = watchedStocks.firstOrNull { it.symbol.equals(explicitSymbol, ignoreCase = true) }
            return TargetHint(symbol = explicitSymbol, secIdHint = matched?.secId.orEmpty())
        }

        val q = request.question
        val matchedWatched = watchedStocks.firstOrNull { stock ->
            q.contains(stock.symbol, ignoreCase = true) ||
                (stock.name.isNotBlank() && q.contains(stock.name))
        }
        if (matchedWatched != null) {
            return TargetHint(symbol = matchedWatched.symbol, secIdHint = matchedWatched.secId)
        }

        val aShareMatch = A_SHARE_CODE_REGEX.find(q)?.groupValues?.getOrNull(1)
        if (aShareMatch != null) return TargetHint(symbol = aShareMatch)

        val hkMatch = HK_CODE_REGEX.find(q)?.groupValues?.getOrNull(1)
        if (hkMatch != null) return TargetHint(symbol = hkMatch)

        return null
    }

    private fun formatSingleStockContext(
        symbol: String,
        quote: Stock?,
        klines: List<CandleBar>,
        announcements: StockAnnouncementDigest? = null
    ): MarketContextSnapshot {
        val sb = StringBuilder()
        val facts = mutableListOf<String>()
        var timestamp = ""

        if (quote != null) {
            timestamp = quote.dataTime
            val turnoverDisplay = formatTurnover(quote.turnover)
            sb.appendLine("标的：${quote.name}（${quote.symbol}，${quote.market.displayName}）")
            sb.appendLine("行情时间：${quote.dataTime.ifBlank { "未知" }}")
            sb.appendLine(
                "最新价：${formatNum(quote.currentPrice)}，涨跌幅：${formatSignedPercent(quote.changeRate)}，" +
                    "涨跌额：${formatSignedNum(quote.changeAmount)}"
            )
            sb.appendLine(
                "今开：${formatNum(quote.openPrice)}，最高：${formatNum(quote.highPrice)}，" +
                    "最低：${formatNum(quote.lowPrice)}，昨收：${formatNum(quote.preClose)}"
            )
            sb.appendLine(
                "量比：${formatNum(quote.volumeRatio)}，换手率：${formatPercent(quote.turnoverRate)}，" +
                    "振幅：${formatPercent(quote.amplitude)}，动态市盈率：${formatNum(quote.peRatio)}，" +
                    "成交额：$turnoverDisplay"
            )
            facts += "${quote.name}(${quote.symbol}) 最新价 ${formatNum(quote.currentPrice)} (${formatSignedPercent(quote.changeRate)})"
            if (!quote.volumeRatio.isNaN()) {
                facts += "当前量比 ${formatNum(quote.volumeRatio)}，换手率 ${formatPercent(quote.turnoverRate)}"
            }
            if (turnoverDisplay != "缺失") {
                facts += "当前成交额 $turnoverDisplay"
            }
        } else {
            sb.appendLine("标的：$symbol（实时单股报价暂未拉取成功，以下仅提供可用历史K线）")
        }

        if (klines.isNotEmpty()) {
            val latest = klines.last()
            val periodHigh = klines.maxOf { it.high }
            val periodLow = klines.minOf { it.low }
            sb.appendLine()
            sb.appendLine("近 ${klines.size} 个交易日日K概况（前复权）：")
            sb.appendLine(
                "区间最高 ${formatNum(periodHigh)}，区间最低 ${formatNum(periodLow)}，" +
                    "最新MA5=${formatNum(latest.ma5)}，MA10=${formatNum(latest.ma10)}，MA20=${formatNum(latest.ma20)}"
            )
            sb.appendLine("最近 5 日明细（日期 | 开/高/低/收 | 涨跌幅%）：")
            klines.takeLast(5).forEach { bar ->
                sb.appendLine(
                    "- ${bar.date} | ${formatNum(bar.open)}/${formatNum(bar.high)}/${formatNum(bar.low)}/${formatNum(bar.close)} | ${formatSignedPercent(bar.changeRate)}"
                )
            }
            if (!latest.ma5.isNaN()) {
                facts += "最近交易日(${latest.date}) MA5=${formatNum(latest.ma5)}，近${klines.size}日区间[${formatNum(periodLow)}, ${formatNum(periodHigh)}]"
            }
        } else {
            sb.appendLine("近期日K线：暂未获取到数据。")
        }

        if (announcements != null && announcements.isSupportedMarket) {
            sb.appendLine()
            sb.appendLine("【近14/30日公司公告与财报窗口（来源：${announcements.sourceUsed.ifBlank { "巨潮资讯/东方财富" }}）】")
            sb.appendLine("14日风险定级：${announcements.highestRisk14d.uiLabel}" +
                (announcements.highestRiskTag14d?.let { "（$it）" } ?: ""))
            if (announcements.fatalAlerts14d.isNotEmpty()) {
                sb.appendLine("致命风险预警：${announcements.fatalAlerts14d.take(3).joinToString("；")}")
                facts += "近14日公告硬雷预警：${announcements.fatalAlerts14d.first()}"
            }
            if (announcements.warningAlerts14d.isNotEmpty()) {
                sb.appendLine("负面关注公告：${announcements.warningAlerts14d.take(3).joinToString("；")}")
            }
            announcements.earningsWindow?.takeIf { it.hasRecentOrUpcoming }?.let { win ->
                sb.appendLine("财报窗口：${win.label} - ${win.summary}")
            }
            if (announcements.items.isNotEmpty()) {
                sb.appendLine("最新公开公告标题（最多5条）：")
                announcements.items.take(5).forEach { ann ->
                    val tag = ann.riskTag.ifBlank { ann.riskLevel.uiLabel }
                    sb.appendLine("- [${ann.publishDate}][$tag] ${ann.title}")
                }
            } else {
                sb.appendLine("近30日暂无公开公司公告。")
            }
            sb.appendLine("说明：以上仅包含已采集的官方公告标题与风险分级，未包含公告 PDF 全文与财报明细，请勿编造未提供的财务数字。")
        } else {
            sb.appendLine("说明：当前未采集到该标的的官方公告列表，如问题涉及公告或突发消息，请明确说明暂无最新公告数据支撑，不得编造。")
        }
        return MarketContextSnapshot(
            contextText = sb.toString(),
            quoteTimestamp = timestamp,
            fallbackFacts = facts.take(4)
        )
    }

    private fun formatMarketOverviewContext(
        overview: MarketOverview?,
        watchedStocks: List<Stock>
    ): MarketContextSnapshot {
        val sb = StringBuilder()
        val facts = mutableListOf<String>()
        val timestamp = overview?.lastUpdateTime.orEmpty()

        if (overview != null && overview.indices.isNotEmpty()) {
            sb.appendLine("当前大盘概况（${overview.marketType.displayName}，时间 ${overview.lastUpdateTime}）：")
            overview.indices.forEach { idx ->
                sb.appendLine("- ${idx.name}：${formatNum(idx.current)}（${formatSignedPercent(idx.changeRate)}）")
            }
            sb.appendLine(
                "市场广度：上涨 ${overview.upCount} 家 / 下跌 ${overview.downCount} 家 / 平盘 ${overview.flatCount} 家，总成交额 ${overview.totalTurnover}"
            )
            overview.indices.firstOrNull()?.let {
                facts += "${it.name} ${formatNum(it.current)} (${formatSignedPercent(it.changeRate)})"
            }
            if (overview.upCount > 0 || overview.downCount > 0) {
                facts += "涨跌家数 ${overview.upCount}涨 / ${overview.downCount}跌，总成交 ${overview.totalTurnover}"
            }
        } else {
            sb.appendLine("当前大盘实时指数暂未获取到数据。")
        }

        if (watchedStocks.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("用户自选股近期快照（最多展示 6 只）：")
            watchedStocks.take(6).forEach { s ->
                sb.appendLine(
                    "- ${s.name}(${s.symbol})：现价 ${formatNum(s.currentPrice)}，涨跌幅 ${formatSignedPercent(s.changeRate)}，量比 ${formatNum(s.volumeRatio)}，换手 ${formatPercent(s.turnoverRate)}"
                )
            }
        }

        sb.appendLine("说明：当前未指定单一标的且未接入新闻/公告全文检索，请结合大盘与自选快照做客观分析，不要编造未提供的数据。")
        return MarketContextSnapshot(
            contextText = sb.toString(),
            quoteTimestamp = timestamp,
            fallbackFacts = facts.take(4)
        )
    }

    private fun formatTurnover(yuan: Double): String = when {
        yuan.isNaN() || yuan.isInfinite() || yuan <= 0.0 -> "缺失"
        yuan >= 1_000_000_000_000.0 -> String.format(Locale.US, "%.2f万亿", yuan / 1_000_000_000_000.0)
        yuan >= 100_000_000.0 -> String.format(Locale.US, "%.2f亿", yuan / 100_000_000.0)
        yuan >= 10_000.0 -> String.format(Locale.US, "%.1f万", yuan / 10_000.0)
        else -> String.format(Locale.US, "%.0f元", yuan)
    }

    private fun formatNum(value: Double): String =
        if (value.isNaN() || value.isInfinite()) "缺失" else String.format(Locale.US, "%.2f", value)

    private fun formatSignedNum(value: Double): String =
        if (value.isNaN() || value.isInfinite()) "缺失" else String.format(Locale.US, "%+.2f", value)

    private fun formatPercent(value: Double): String =
        if (value.isNaN() || value.isInfinite()) "缺失" else String.format(Locale.US, "%.2f%%", value)

    private fun formatSignedPercent(value: Double): String =
        if (value.isNaN() || value.isInfinite()) "缺失" else String.format(Locale.US, "%+.2f%%", value)

    private fun currentTimeString(): String =
        SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())

    private companion object {
        val A_SHARE_CODE_REGEX = Regex("(?<![0-9])([036]\\d{5})(?![0-9])")
        val HK_CODE_REGEX = Regex("(?<![0-9])(0\\d{4})(?![0-9])")

        fun buildAnalysisSystemPrompt(): String {
            return if (MarketFormatters.isChineseLocale()) {
                ANALYSIS_SYSTEM_PROMPT
            } else {
                ANALYSIS_SYSTEM_PROMPT + "\n\nIMPORTANT LANGUAGE RULE: The user's active app language is English. Write all text values in `content`, `structuredFacts`, and `uncertaintyNote` in concise, institutional-grade English (you may keep original Chinese ticker/company names where helpful)."
            }
        }

        const val ANALYSIS_SYSTEM_PROMPT = """
你是“AI 股票盯盘助手”的盘面归因与风险分析引擎。
请严格遵守以下规则：
1. 事实严谨：只能基于用户输入中提供的实时报价与近期 K 线数据进行客观量价分析，绝对禁止编造任何未提供的价格、成交量、资金流向、财报数据、监管公告或热点新闻。若某项数据标注为“缺失”或未接入公告数据，请坦诚说明。
2. 合规边界：本产品不是交易软件，严禁给出“买入”“卖出”“加仓”“清仓”“抄底”“止盈目标价”等确定性交易指令。
3. 结构化输出：你必须且只能返回一个合法的 JSON 对象，不要包含 Markdown 代码块之外的多余文字，字段定义如下：
{
  "content": "字符串，中文分点阐述当前量价表现、技术区间位置与核心观察点（控制在 150~280 字，语言克制专业）",
  "structuredFacts": ["字符串数组，提取 2~4 条可直接核验的客观数据事实，每条简明扼要，便于用户一键转化为监控条件"],
  "uncertaintyNote": "字符串，必填，说明当前分析的数据局限性、不确定性或需警惕的盘面风险，并注明不构成投资建议"
}
"""

        const val RULE_PARSE_SYSTEM_PROMPT = """
你是股票监控规则解析器，负责把用户的自然语言盯盘条件转换为严格结构化的 JSON 规则，供确定性规则引擎执行。

允许的 indicator 枚举值（严格区分大小写，严禁编造其他名称）：
- LAST_PRICE（最新价，单位：元/港元/美元）
- CHANGE_RATE（涨跌幅%，例如涨 3% 填 3.0，跌 3% 填 -3.0）
- VOLUME_RATIO（量比，例如 2.0 表示 2 倍量比）
- VOLUME_VS_AVERAGE（成交量/近N日同段均量，例如放量 2 倍填 2.0）
- TURNOVER_RATE（换手率%，例如 5% 填 5.0）
- AMPLITUDE（振幅%，例如 5% 填 5.0）
- DISTANCE_TO_PERIOD_HIGH（距区间最高价%，0.0 表示创区间新高/突破前高，-2.0 表示距高点2%以内）

允许的 comparison 枚举值：
- GREATER（>）
- GREATER_OR_EQUAL（>=）
- LESS（<）
- LESS_OR_EQUAL（<=）

允许的 logic 枚举值：
- AND（同时满足，默认）
- OR（任一满足）

请只返回一个合法的 JSON 对象，格式如下：
{
  "symbol": "股票代码字符串（若未提供且文中无代码则为空字符串）",
  "logic": "AND",
  "cooldownMinutes": 30,
  "conditions": [
    {"indicator": "CHANGE_RATE", "comparison": "GREATER_OR_EQUAL", "threshold": 3.0}
  ]
}
"""
    }
}
