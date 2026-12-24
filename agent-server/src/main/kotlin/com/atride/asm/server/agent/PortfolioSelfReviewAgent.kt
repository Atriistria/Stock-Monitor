package com.atride.asm.server.agent

import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.message.MessagePart
import com.atride.asm.server.analytics.PortfolioAnalyticsService
import com.atride.asm.server.config.ServerConfig
import com.atride.asm.server.domain.AShareTradingCalendar
import com.atride.asm.server.domain.DecisionEvaluationStatus
import com.atride.asm.server.domain.OrderSide
import com.atride.asm.server.domain.PaperOrderStatus
import com.atride.asm.server.domain.PortfolioSelfReviewRecord
import com.atride.asm.server.domain.PromptProfileId
import com.atride.asm.server.domain.SelfReviewHypothesisVerdict
import com.atride.asm.server.domain.SelfReviewTradeNote
import com.atride.asm.server.storage.AgentRepository
import com.atride.asm.server.storage.PaperTradingRepository
import com.atride.asm.server.trading.AShareTradingRules
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import org.slf4j.LoggerFactory
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * 全自动 AI 自我复盘引擎（PortfolioSelfReviewAgent）：
 * - 零人工干预、零资金写权限：由 15:10 盘后调度与自主选股周期收尾自动触发；
 * - 严格基于 H2 唯一事实账本（持仓浮盈亏、原始买入理由、真实成交记录、限价踏空/拒单/撤单、1/5/10/20日 MFE/MAE 与旧策略假设）；
 * - 产出的结构化复盘报告持久落库，并自动通过 `get_performance_feedback` 回流给下一轮 AI 交易决策记忆。
 */
class PortfolioSelfReviewAgent(
    private val config: ServerConfig,
    private val agentRepo: AgentRepository,
    private val paperRepo: PaperTradingRepository,
    private val analyticsService: PortfolioAnalyticsService,
    private val llmClientFactory: LlmClientFactory = DeepSeekKoogLLMClient.defaultFactory(),
    private val clockProvider: () -> ZonedDateTime = { AShareTradingCalendar.nowShanghai() }
) {
    private val logger = LoggerFactory.getLogger(PortfolioSelfReviewAgent::class.java)
    private val isoFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ssXXX")
    private val inFlightPortfolios = ConcurrentHashMap.newKeySet<String>()
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    /**
     * 幂等自动复盘入口（支持手动强制复盘 `force = true`）：
     * - 账户没有任何真实活动（0 持仓、0 成交、0 委托、0 决策）时跳过，不空耗模型调用；
     * - 同一交易日若已复盘且自上次复盘后没有新增成交，则跳过（`POST_CLOSE_AUTO` 始终允许覆盖盘中旧复盘以记录收盘终局账本，`force = true` 绕过同日幂等跳过）。
     */
    suspend fun generateAutoReviewIfNeeded(
        portfolioId: String,
        tradeDate: String,
        triggerSource: String = "POST_CLOSE_AUTO",
        override: LlmRuntimeOverride = LlmRuntimeOverride(),
        force: Boolean = false
    ): PortfolioSelfReviewRecord? = executeReviewInternal(
        portfolioId = portfolioId,
        tradeDate = tradeDate,
        triggerSource = triggerSource,
        override = override,
        force = force,
        throwOnError = false
    )

    /**
     * 手动触发即时复盘：绕过同日幂等限制，并将缺失 Key、空账本、重复并发、上游模型错误或 JSON 解析异常原样抛出。
     */
    suspend fun generateManualReview(
        portfolioId: String,
        tradeDate: String,
        triggerSource: String = "USER_MANUAL",
        override: LlmRuntimeOverride = LlmRuntimeOverride()
    ): PortfolioSelfReviewRecord = executeReviewInternal(
        portfolioId = portfolioId,
        tradeDate = tradeDate,
        triggerSource = triggerSource,
        override = override,
        force = true,
        throwOnError = true
    ) ?: throw IllegalStateException("AI 复盘未返回有效结果")

    private suspend fun executeReviewInternal(
        portfolioId: String,
        tradeDate: String,
        triggerSource: String,
        override: LlmRuntimeOverride,
        force: Boolean,
        throwOnError: Boolean
    ): PortfolioSelfReviewRecord? {
        val portfolio = paperRepo.getPortfolio(portfolioId) ?: run {
            if (throwOnError) throw IllegalArgumentException("未找到模拟账户 $portfolioId")
            return null
        }
        if (portfolio.promptProfileId.isQuantRuleBased) {
            if (throwOnError) throw IllegalArgumentException("量化多因子账户由确定性数学规则驱动，无需大模型复盘")
            return null
        }
        val effectiveApiKey = if (config.allowClientKeyOverride) {
            override.apiKey?.trim()?.takeIf { it.isNotBlank() } ?: config.deepSeekApiKey
        } else {
            config.deepSeekApiKey
        }
        if (effectiveApiKey.isBlank()) {
            if (throwOnError) throw IllegalArgumentException("未配置 DeepSeek API Key，请在「AI 投研」右上角设置中填写 API Key")
            return null
        }
        val positions = paperRepo.listPositions(portfolio.id, includeZero = false)
        val orders = paperRepo.listOrders(portfolio.id, limit = 60)
        val fills = paperRepo.listFills(portfolio.id, limit = 60)
        val recentDecisions = agentRepo.listDecisionsForPortfolio(portfolio.id, limit = 120)
            .ifEmpty {
                agentRepo.listRecentDecisions(limit = 120).filter { it.portfolioId == portfolio.id }
            }

        if (positions.isEmpty() && orders.isEmpty() && fills.isEmpty() && recentDecisions.isEmpty()) {
            if (throwOnError) throw IllegalArgumentException("该模拟账户尚无持仓、委托、成交或历史决策记录，暂无需复盘")
            return null
        }

        val existingToday = paperRepo.findLatestSelfReviewForDate(portfolio.id, tradeDate)
        if (!force && existingToday != null) {
            val latestFillAt = fills.firstOrNull()?.filledAt.orEmpty()
            val hasNewFillSinceReview = latestFillAt.isNotBlank() && latestFillAt > existingToday.createdAt
            val isUpgradeToPostClose = triggerSource == "POST_CLOSE_AUTO" && existingToday.triggerSource != "POST_CLOSE_AUTO"
            if (!hasNewFillSinceReview && !isUpgradeToPostClose) {
                return existingToday
            }
        }

        if (!inFlightPortfolios.add(portfolio.id)) {
            if (throwOnError) throw IllegalStateException("该账户复盘正在生成中，请稍候刷新查看")
            return existingToday
        }

        return try {
            val snapshots = paperRepo.listDailySnapshots(portfolio.id)
            val evaluations = paperRepo.listDecisionEvaluationsForPortfolio(portfolio.id, limit = 120)
            val hypotheses = paperRepo.listStrategyHypotheses(portfolio.id, limit = 8)
            val previousReviews = paperRepo.listSelfReviews(portfolio.id, limit = 2)
            val perfReview = analyticsService.buildPerformanceReview(
                portfolio = portfolio,
                positions = positions,
                fills = fills,
                snapshots = snapshots,
                decisions = recentDecisions,
                evaluations = evaluations
            )
            val resolvedProfile = PromptProfileRegistry.resolve(
                profileId = portfolio.promptProfileId,
                customDirective = portfolio.customStrategyDirective
            )
            val effectiveBaseUrl = if (config.allowClientKeyOverride) {
                override.baseUrl?.trim()?.takeIf { it.isNotBlank() } ?: config.deepSeekBaseUrl
            } else {
                config.deepSeekBaseUrl
            }
            val effectiveModel = override.modelId?.trim()?.takeIf { it.isNotBlank() } ?: config.deepSeekModel
            val effectiveThinking = override.enableThinking ?: config.deepSeekThinking
            val effectiveReasoningEffort = DeepSeekKoogLLMClient.normalizeReasoningEffort(
                override.reasoningEffort ?: config.deepSeekReasoningEffort
            )

            val profileDesc = when (resolvedProfile.id) {
                PromptProfileId.AUTONOMOUS_FREE -> "方法论完全自主探索，在硬边界内追求长期风险调整正收益"
                PromptProfileId.DEFENSIVE_CONSERVATIVE -> "强调低回撤与本金安全，偏好确定性与严格防守"
                PromptProfileId.STRUCTURED_BALANCED -> "按结构化规则均衡平衡收益与回撤"
                PromptProfileId.QUANT_MULTIFACTOR -> "纯规则量化多因子模型"
            }

            val ledgerPrompt = buildLedgerDossierPrompt(
                portfolio = portfolio,
                profileName = resolvedProfile.displayName,
                profileDesc = profileDesc,
                tradeDate = tradeDate,
                triggerSource = triggerSource,
                perfReview = perfReview,
                positions = positions,
                orders = orders,
                fills = fills,
                decisions = recentDecisions,
                evaluations = evaluations,
                hypotheses = hypotheses,
                previousReviews = previousReviews
            )

            val (llmClient, llModel) = llmClientFactory.create(
                apiKey = effectiveApiKey,
                baseUrl = effectiveBaseUrl,
                modelId = effectiveModel,
                enableThinking = effectiveThinking,
                reasoningEffort = effectiveReasoningEffort,
                dialect = override.dialect
            )
            val koogPrompt = prompt("portfolio_self_review_${portfolio.id}") {
                system(SELF_REVIEW_SYSTEM_PROMPT)
                user(ledgerPrompt)
            }

            val reviewTimeoutMs = if (effectiveThinking) {
                when (effectiveReasoningEffort) {
                    "max" -> 240_000L
                    "high" -> 180_000L
                    else -> 120_000L
                }
            } else {
                60_000L
            }
            val assistantMsg = withTimeout(reviewTimeoutMs) {
                llmClient.execute(koogPrompt, llModel, emptyList())
            }
            val rawAssistantText = assistantMsg.parts
                .filterIsInstance<MessagePart.Text>()
                .joinToString("\n") { it.text }
            val nowIso = clockProvider().withZoneSameInstant(AShareTradingCalendar.ZONE_SHANGHAI).format(isoFmt)
            val record = parseSelfReviewJson(
                rawOutput = rawAssistantText,
                portfolioId = portfolio.id,
                tradeDate = tradeDate,
                triggerSource = triggerSource,
                cumulativeReturnPct = perfReview.cumulativeReturnPct,
                excessReturnPct = perfReview.excessReturnPct,
                openPositionCount = positions.size,
                completedTradeCount = perfReview.completedTradeCount,
                modelId = effectiveModel,
                promptVersion = resolvedProfile.promptVersion,
                createdAt = nowIso
            )
            paperRepo.saveSelfReview(record)
            logger.info("AI 自动复盘完成 [${portfolio.name}/${tradeDate}] 自评 ${record.selfScore}分: ${record.headline}")
            record
        } catch (e: Exception) {
            logger.warn("AI 自动复盘失败 [${portfolio.id}/$tradeDate]: ${e.message}", e)
            if (throwOnError) {
                throw IllegalStateException("AI 复盘失败：${e.message ?: e::class.simpleName}", e)
            }
            null
        } finally {
            inFlightPortfolios.remove(portfolio.id)
        }
    }

    private fun buildLedgerDossierPrompt(
        portfolio: com.atride.asm.server.domain.PaperPortfolioRecord,
        profileName: String,
        profileDesc: String,
        tradeDate: String,
        triggerSource: String,
        perfReview: com.atride.asm.server.domain.PortfolioPerformanceReview,
        positions: List<com.atride.asm.server.domain.PaperPositionRecord>,
        orders: List<com.atride.asm.server.domain.PaperOrderRecord>,
        fills: List<com.atride.asm.server.domain.PaperFillRecord>,
        decisions: List<com.atride.asm.server.domain.StockDecisionRecord>,
        evaluations: List<com.atride.asm.server.domain.DecisionEvaluationRecord>,
        hypotheses: List<com.atride.asm.server.domain.StrategyHypothesisRecord>,
        previousReviews: List<PortfolioSelfReviewRecord>
    ): String = buildString {
        val decBySymbol = decisions.groupBy { it.symbol }

        appendLine("【账户真实模拟交易账本（唯一事实来源，严禁编造账本外的代码、价格或盈亏）】")
        appendLine("- 账户名称：${portfolio.name} (${portfolio.id})")
        appendLine("- 策略人格：$profileName（$profileDesc）")
        appendLine("- 复盘交易日：$tradeDate · 触发源：$triggerSource")
        appendLine("- 总资产：¥${fmt2(portfolio.totalAsset)}（初始本金 ¥${fmt2(portfolio.initialCash)}，可用现金 ¥${fmt2(portfolio.cashBalance)}，冻结 ¥${fmt2(portfolio.frozenCash)}，持仓市值 ¥${fmt2(portfolio.positionMarketValue)}）")
        appendLine("- 累计收益：${fmtPct(perfReview.cumulativeReturnPct)}（已实现 ¥${fmtSigned(portfolio.realizedPnl)}，未实现 ¥${fmtSigned(portfolio.unrealizedPnl)}，累计费用 ¥${fmt2(portfolio.totalFeesPaid)}）")
        appendLine("- 沪深300同期：${perfReview.benchmarkReturnPct?.let(::fmtPct) ?: "暂缺"} · 超额收益：${perfReview.excessReturnPct?.let(::fmtPct) ?: "—"} · 最大回撤：${fmt2(perfReview.maxDrawdownPct)}%")
        appendLine("- 已平仓交易：${perfReview.completedTradeCount} 笔（盈利 ${perfReview.winningTradeCount} / 亏损 ${perfReview.losingTradeCount}，胜率 ${perfReview.winRatePct?.let { "${fmt1(it)}%" } ?: "尚无样本"}，盈亏比 ${perfReview.profitLossRatio?.let(::fmt2) ?: "—"}）")
        appendLine()

        appendLine("【1. 当前持仓（共 ${positions.size} 只）】")
        if (positions.isEmpty()) {
            appendLine("- 当前空仓。")
        } else {
            positions.forEach { pos ->
                val buyThesis = decBySymbol[pos.symbol]
                    ?.firstOrNull { it.action.name == "BUY" }
                    ?.summary
                    ?.take(120)
                    ?: "无原始摘要"
                appendLine(
                    "- ${pos.stockName}(${pos.symbol}): 持仓 ${pos.quantity}股(可卖 ${pos.availableQuantity}) | 成本 ¥${fmt2(pos.averageCost)} -> 现价 ¥${fmt2(pos.marketPrice)} | 浮盈亏 ¥${fmtSigned(pos.unrealizedPnl)} (${fmtPct(pos.unrealizedPnlPct)}) | 仓位 ${fmt1(pos.weightRatio * 100)}% | 买入日 ${pos.lastBuyTradeDate} | 原买入理由：$buyThesis"
                )
            }
        }
        appendLine()

        appendLine("【2. 近期模拟成交（最多 15 笔）】")
        if (fills.isEmpty()) {
            appendLine("- 暂无真实模拟成交。")
        } else {
            fills.take(15).forEach { f ->
                val pnlPart = if (f.side == OrderSide.SELL) {
                    " | 本笔已实现 ¥${fmtSigned(f.realizedPnlDelta)}" + (f.holdingTradingDays?.let { " (持有${it}日)" } ?: "")
                } else ""
                appendLine(
                    "- ${f.tradeDate} ${f.side.name} ${f.stockName}(${f.symbol}) ${f.filledQuantity}股 @ ¥${fmt2(f.fillPrice)} | 费用 ¥${fmt2(f.totalFees)}$pnlPart"
                )
            }
        }
        appendLine()

        val notableOrders = orders.filter {
            it.status != PaperOrderStatus.FILLED
        }.take(12)
        appendLine("【3. 未成交 / 撤单 / 过期 / 拒单记录（最多 12 笔）】")
        if (notableOrders.isEmpty()) {
            appendLine("- 暂无异常或未成交委托。")
        } else {
            notableOrders.forEach { o ->
                val limitPart = o.limitPrice?.let { "限价¥${fmt2(it)}" } ?: "参考¥${fmt2(o.referencePrice)}"
                appendLine(
                    "- ${o.decisionDate} ${o.side.name} ${o.stockName}(${o.symbol}) ${o.orderType.name} $limitPart | 状态 ${o.status.name} | 原因：${o.rejectReason ?: "待撮合/无特殊原因"}"
                )
            }
        }
        appendLine()

        val evaluated = evaluations.filter {
            it.evaluationStatus == DecisionEvaluationStatus.EVALUATED && it.returnRatePct != null
        }.take(12)
        appendLine("【4. 历史决策 1/5/10/20 日后验表现（MFE最大浮盈 / MAE最大浮亏）】")
        if (evaluated.isEmpty()) {
            appendLine("- 暂无已满 1/5/10/20 交易日的后验样本。")
        } else {
            evaluated.forEach { ev ->
                appendLine(
                    "- ${ev.decisionDate} ${ev.decisionAction.name} ${ev.stockName}(${ev.symbol}) @ ¥${fmt2(ev.referencePrice)} -> ${ev.horizonTradingDays}日后收益 ${fmtPct(ev.returnRatePct ?: 0.0)} (MFE ${ev.maxFavorableExcursionPct?.let(::fmtPct) ?: "—"}, MAE ${ev.maxAdverseExcursionPct?.let(::fmtPct) ?: "—"})"
                )
            }
        }
        appendLine()

        appendLine("【5. 历史策略假设（待验真）】")
        if (hypotheses.isEmpty()) {
            appendLine("- 暂无历史策略假设。")
        } else {
            hypotheses.forEach { h ->
                appendLine("- [${h.tradeDate}] 假设：${h.hypothesis}（观察：${h.observation}；预期信号：${h.expectedValidationSignal}）")
            }
        }
        appendLine()

        if (previousReviews.isNotEmpty()) {
            appendLine("【6. 你上一次自我复盘立下的纪律（作为软约束供核验与渐进微调，切忌因单日噪波全盘推翻）】")
            previousReviews.forEach { prev ->
                appendLine("- [${prev.tradeDate} 自评${prev.selfScore}分] ${prev.headline} | 纪律：${prev.nextSessionRules.joinToString("；")}")
            }
            appendLine()
        }

        appendLine("请以第一人称（「我」）冷静、客观、区分过程纪律与短期波动地剖析真实盈亏与操作得失，严格只输出一个合法 JSON 对象（不要包含 Markdown 代码块外多余文字）。")
    }

    internal fun parseSelfReviewJson(
        rawOutput: String,
        portfolioId: String,
        tradeDate: String,
        triggerSource: String,
        cumulativeReturnPct: Double,
        excessReturnPct: Double?,
        openPositionCount: Int,
        completedTradeCount: Int,
        modelId: String,
        promptVersion: String,
        createdAt: String
    ): PortfolioSelfReviewRecord {
        val extracted = extractJsonObject(rawOutput)
        val obj = json.parseToJsonElement(extracted).jsonObject

        val score = ((obj["selfScore"] as? JsonPrimitive)?.intOrNull
            ?: (obj["selfScore"] as? JsonPrimitive)?.content?.toDoubleOrNull()?.toInt()
            ?: 60).coerceIn(0, 100)

        val headline = (obj["headline"] as? JsonPrimitive)?.content?.trim().orEmpty()
            .ifBlank { "$tradeDate 自动复盘完成" }
            .take(120)

        val attribution = (obj["pnlAttribution"] as? JsonPrimitive)?.content?.trim().orEmpty()
            .ifBlank { "已完成当日账户账本与持仓盈亏复盘。" }
            .take(600)

        val worked = parseStringList(obj["whatWorkedWell"]).take(5)
        val mistakes = parseStringList(obj["mistakesAndBlindSpots"]).take(5)
        val nextRules = parseStringList(obj["nextSessionRules"]).take(3)

        val tradeNotes = (obj["tradeReflections"] as? JsonArray).orEmpty().mapNotNull { el ->
            val t = el as? JsonObject ?: return@mapNotNull null
            val sym = (t["symbol"] as? JsonPrimitive)?.content?.trim().orEmpty()
            if (sym.isBlank()) return@mapNotNull null
            SelfReviewTradeNote(
                symbol = sym.take(16),
                stockName = (t["stockName"] as? JsonPrimitive)?.content?.trim().orEmpty().take(32),
                category = normalizeCategory((t["category"] as? JsonPrimitive)?.content),
                verdict = (t["verdict"] as? JsonPrimitive)?.content?.trim().orEmpty().take(48),
                analysis = (t["analysis"] as? JsonPrimitive)?.content?.trim().orEmpty().take(240),
                improvement = (t["improvement"] as? JsonPrimitive)?.content?.trim().orEmpty().take(180)
            )
        }.take(6)

        val hypVerdicts = (obj["hypothesisVerdicts"] as? JsonArray).orEmpty().mapNotNull { el ->
            val h = el as? JsonObject ?: return@mapNotNull null
            val text = (h["hypothesis"] as? JsonPrimitive)?.content?.trim().orEmpty()
            if (text.isBlank()) return@mapNotNull null
            SelfReviewHypothesisVerdict(
                hypothesis = text.take(180),
                verdict = normalizeHypothesisVerdict((h["verdict"] as? JsonPrimitive)?.content),
                evidence = (h["evidence"] as? JsonPrimitive)?.content?.trim().orEmpty().take(200)
            )
        }.take(4)

        return PortfolioSelfReviewRecord(
            id = "srev_${portfolioId.takeLast(6)}_${tradeDate}_${UUID.randomUUID().toString().take(6)}",
            portfolioId = portfolioId,
            tradeDate = tradeDate,
            triggerSource = triggerSource,
            selfScore = score,
            headline = headline,
            pnlAttribution = attribution,
            whatWorkedWell = worked,
            mistakesAndBlindSpots = mistakes,
            tradeReflections = tradeNotes,
            hypothesisVerdicts = hypVerdicts,
            nextSessionRules = nextRules,
            cumulativeReturnPct = AShareTradingRules.round2(cumulativeReturnPct),
            excessReturnPct = excessReturnPct?.let { AShareTradingRules.round2(it) },
            openPositionCount = openPositionCount,
            completedTradeCount = completedTradeCount,
            modelId = modelId,
            promptVersion = promptVersion,
            createdAt = createdAt
        )
    }

    private fun parseStringList(el: kotlinx.serialization.json.JsonElement?): List<String> = when (el) {
        is JsonArray -> el.mapNotNull { (it as? JsonPrimitive)?.content?.trim()?.takeIf { s -> s.isNotEmpty() } }
        is JsonPrimitive -> el.content.trim().takeIf { it.isNotEmpty() }?.let { listOf(it) } ?: emptyList()
        else -> emptyList()
    }

    private fun normalizeCategory(raw: String?): String = when (raw?.trim()?.uppercase(Locale.US)) {
        "WIN", "PROFIT" -> "WIN"
        "LOSS" -> "LOSS"
        "MISSED_ORDER", "MISSED", "EXPIRED" -> "MISSED_ORDER"
        "REJECTED" -> "REJECTED"
        else -> "HOLDING"
    }

    private fun normalizeHypothesisVerdict(raw: String?): String = when (raw?.trim()?.uppercase(Locale.US)) {
        "SUPPORTED", "CONFIRMED" -> "SUPPORTED"
        "REFUTED", "REJECTED", "FALSIFIED" -> "REFUTED"
        else -> "INCONCLUSIVE"
    }

    private fun extractJsonObject(raw: String): String {
        val cleaned = raw.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val first = cleaned.indexOf('{')
        val last = cleaned.lastIndexOf('}')
        require(first >= 0 && last > first) { "自我复盘输出中未找到合法 JSON 对象" }
        return cleaned.substring(first, last + 1)
    }

    private fun fmt2(v: Double): String = String.format(Locale.US, "%.2f", v)
    private fun fmt1(v: Double): String = String.format(Locale.US, "%.1f", v)
    private fun fmtPct(v: Double): String = String.format(Locale.US, "%+.2f%%", v)
    private fun fmtSigned(v: Double): String = String.format(Locale.US, "%+.2f", v)

    companion object {
        private val SELF_REVIEW_SYSTEM_PROMPT = """
            你是一名理性、客观、懂 A 股交易实务的量化交易复盘官，正在对「你自己管理的模拟交易账户」进行收盘自我复盘。
            严格规则：
            1. 只能引用用户提供的真实账本中的股票代码、价格、盈亏、订单状态和日期，严禁编造任何账本里没有的交易或数据。
            2. 不要说空洞套话，聚焦真实可执行问题：买点质量、限价设置是否合理、止盈止损执行、仓位节奏与交易成本。
            3. 【严禁乱扣「纪律失守」帽子】必须严格区分以下两类情况：
               - 属于 A 股物理规则或正常波动（**不算**纪律失守）：T+1 当日买入不可卖出、涨跌停/停牌无法成交、最小 100/200 股申报单位约束、新开仓 1~2 个交易日内未破止损位的正常小幅震荡（如 ±2% 以内）、合理的限价耐心挂单未击穿；
               - 真正的操作失误（应如实指出）：明显无依据追高、跌破既定止损位仍拖延不卖、或无合理证据反复朝令夕改。
            4. 【过程纪律优先于单日运气】自我打分（selfScore: 0~100）应重点评估执行过程而非单日涨跌：
               - 逻辑清晰、止损明确、按计划执行的交易，即便短期正常小幅浮亏也应给予客观中等偏上分数（如 70~80）；
               - 盲目追高或违背自己既定计划且未说明破例依据的，即便侥幸浮盈也应扣分；合理空仓躲过大跌可给高分。
            5. 【纪律稳定演进，严禁朝令夕改】`nextSessionRules` 最多输出 **3 条**具体、可检验的原则；请基于上一次复盘的旧纪律做保留或渐进微调，切忌因单日涨跌情绪化地推翻昨日原则、天天换口号。
            6. 严格只输出如下 JSON 格式（不要输出任何额外解释）：
            {
              "selfScore": 74,
              "headline": "一句话高度凝练今日操作核心得失（25字以内）",
              "pnlAttribution": "整体盈亏归因与大盘对比的客观自评（80~180字）",
              "whatWorkedWell": ["做对的具体操作或纪律 1", "做对的点 2"],
              "mistakesAndBlindSpots": ["暴露的具体失误或可优化点 1", "优化点 2"],
              "tradeReflections": [
                {
                  "symbol": "600519",
                  "stockName": "贵州茅台",
                  "category": "WIN | LOSS | HOLDING | MISSED_ORDER | REJECTED",
                  "verdict": "简短定性（如：回踩买点准确 / 正常震荡持有 / 限价过严踏空 / 追高被套）",
                  "analysis": "结合真实成本、现价、原理由或MFE/MAE的具体归因",
                  "improvement": "重来一次如何改进执行"
                }
              ],
              "hypothesisVerdicts": [
                {
                  "hypothesis": "引用的旧策略假设",
                  "verdict": "SUPPORTED | REFUTED | INCONCLUSIVE",
                  "evidence": "基于真实盈亏/走势的验真依据"
                }
              ],
              "nextSessionRules": [
                "下一交易日继续保持或微调的稳定纪律 1",
                "下一交易日稳定纪律 2"
              ]
            }
        """.trimIndent()
    }
}
