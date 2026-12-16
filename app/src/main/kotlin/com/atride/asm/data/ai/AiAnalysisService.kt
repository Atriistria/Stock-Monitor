package com.atride.asm.data.ai

import com.atride.asm.core.model.MonitorRule
import com.atride.asm.core.model.RuleComparison
import com.atride.asm.core.model.RuleCondition
import com.atride.asm.core.model.RuleIndicator

data class AnalysisRequest(
    val question: String,
    val symbol: String? = null,
    val relatedFacts: List<String> = emptyList()
)

/**
 * 已做结构化的模型输出。UI 只渲染这里定义的字段，不直接消费原始文本。
 */
data class AnalysisResponse(
    val content: String,
    val structuredFacts: List<String> = emptyList(),
    val evidenceSourceTime: String = "",
    val uncertaintyNote: String? = null
)

data class RuleParseRequest(
    val naturalPrompt: String,
    val symbol: String
)

/**
 * AI 能力的唯一入口：解释异动、把自然语言解析成规则。
 *
 * 当前只有本地桩实现；接入真实模型时替换实现即可，调用方不需要改。
 * 注意它只负责"理解与解释"，条件判定由
 * [com.atride.asm.core.rule.RuleEngine] 完成。
 */
interface AiAnalysisService {

    suspend fun analyze(request: AnalysisRequest): AnalysisResponse

    suspend fun parseRule(request: RuleParseRequest): MonitorRule

    suspend fun testConnection(config: AiProviderConfig): Result<String> =
        Result.failure(UnsupportedOperationException("当前模式不支持在线连通性测试"))

    suspend fun fetchAvailableModels(
        apiKey: String,
        baseUrl: String,
        dialect: LlmProviderDialect
    ): Result<List<String>> =
        Result.failure(UnsupportedOperationException("当前模式不支持在线拉取模型列表"))
}

class LocalAiAnalysisService : AiAnalysisService {

    override suspend fun analyze(request: AnalysisRequest): AnalysisResponse {
        val scope = request.symbol?.let { "（$it）" }.orEmpty()
        return AnalysisResponse(
            content = "针对“${request.question}”$scope，系统调取了最近 3 个交易日盘面量价与公开行业资讯：\n" +
                "1. 成交量在 10:30-11:15 出现阶梯式放大，与大盘指数形成共振。\n" +
                "2. 盘面主买力量集中在前五大特大单席位，暂未监测到突发监管问询或负面公告。\n" +
                "3. 当前处于突破前高阻力位测试阶段，关注后续换手率能否维持在 3% 以上。",
            structuredFacts = listOf(
                "近15分钟成交量均值比达 2.3 倍",
                "主力大单资金净流入超 3.2 亿元",
                "所属板块领涨指数达到 +2.4%"
            ),
            evidenceSourceTime = "行情基准 11:30:00 / 资讯基准 11:20:00",
            uncertaintyNote = "注意：午后若成交量显著萎缩，可能存在假突破冲高回落风险，需结合午盘资金动向综合研判。"
        )
    }

    /**
     * 本地关键词解析。真实实现应交给模型输出结构化 JSON 后再校验，
     * 这里保证返回的一定是 [MonitorRule] 允许的指标与比较符。
     */
    override suspend fun parseRule(request: RuleParseRequest): MonitorRule {
        val text = request.naturalPrompt
        val conditions = buildList {
            if (text.contains("放量") || text.contains("成交量") || text.contains("量比")) {
                add(RuleCondition(RuleIndicator.VOLUME_VS_AVERAGE, RuleComparison.GREATER_OR_EQUAL, 2.0))
            }
            if (text.contains("突破") || text.contains("新高")) {
                add(RuleCondition(RuleIndicator.DISTANCE_TO_PERIOD_HIGH, RuleComparison.GREATER_OR_EQUAL, 0.0))
            }
            if (text.contains("跌破") || text.contains("回撤") || text.contains("下跌")) {
                add(RuleCondition(RuleIndicator.CHANGE_RATE, RuleComparison.LESS, -3.0))
            }
            if (text.contains("振幅") || text.contains("波动")) {
                add(RuleCondition(RuleIndicator.AMPLITUDE, RuleComparison.GREATER_OR_EQUAL, 5.0))
            }
        }
        return MonitorRule(symbol = request.symbol, conditions = conditions)
    }
}
