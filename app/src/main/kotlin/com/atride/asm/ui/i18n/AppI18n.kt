package com.atride.asm.ui.i18n

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalConfiguration
import com.atride.asm.core.format.MarketFormatters
import com.atride.asm.core.model.AgentRunStatus
import com.atride.asm.core.model.AnalysisTriggerType
import com.atride.asm.core.model.AnnouncementRiskLevel
import com.atride.asm.core.model.AutonomousCycleStatus
import com.atride.asm.core.model.ConfidenceLabel
import com.atride.asm.core.model.DataQualityStatus
import com.atride.asm.core.model.DataSufficiency
import com.atride.asm.core.model.DecisionAction
import com.atride.asm.core.model.DecisionEvaluationStatus
import com.atride.asm.core.model.DecisionValidationStatus
import com.atride.asm.core.model.DefensiveStance
import com.atride.asm.core.model.EntryPlanType
import com.atride.asm.core.model.EventType
import com.atride.asm.core.model.HealthStatusLevel
import com.atride.asm.core.model.MarketRankType
import com.atride.asm.core.model.MarketRegimeLevel
import com.atride.asm.core.model.MarketType
import com.atride.asm.core.model.OrderSide
import com.atride.asm.core.model.PaperOrderStatus
import com.atride.asm.core.model.PortfolioMode
import com.atride.asm.core.model.PortfolioStatus
import com.atride.asm.core.model.PromptProfileId
import com.atride.asm.core.model.QuantStrategyPreset
import com.atride.asm.core.model.RuleCheckTrigger
import com.atride.asm.core.model.RuleIndicator
import com.atride.asm.core.model.RuleLogic
import com.atride.asm.core.model.TaskStatus
import com.atride.asm.feature.simulation.model.EquityRange
import com.atride.asm.feature.simulation.model.FillPnlFilter
import com.atride.asm.feature.simulation.model.OrderStatusFilter
import com.atride.asm.feature.simulation.model.OrdersSectionMode
import com.atride.asm.feature.simulation.model.TradeSideFilter
import com.atride.asm.feature.watchlist.model.RadarSignalFilter

/**
 * 响应式判断当前 Compose 界面语言是否为中文（直接订阅 LocalConfiguration，切语言实时重组）。
 */
@Composable
@ReadOnlyComposable
fun isChineseUi(): Boolean {
    val locales = LocalConfiguration.current.locales
    val active = if (!locales.isEmpty) locales[0] else null
    return active?.language?.equals("zh", ignoreCase = true) ?: MarketFormatters.isChineseLocale()
}

/**
 * Composable 内双语直出辅助：自动随系统/应用语言切换。
 */
@Composable
@ReadOnlyComposable
fun tr(zh: String, en: String): String = if (isChineseUi()) zh else en

/**
 * ViewModel / 非 Composable 逻辑层双语辅助（依赖与 Activity Configuration 同步的 Locale.getDefault）。
 */
fun trRuntime(zh: String, en: String): String =
    if (MarketFormatters.isChineseLocale()) zh else en

@Composable
@ReadOnlyComposable
fun DecisionAction.localizedLabel(): String = when (this) {
    DecisionAction.BUY -> tr("买入候选", "Buy")
    DecisionAction.HOLD -> tr("持有", "Hold")
    DecisionAction.REDUCE -> tr("减仓", "Reduce")
    DecisionAction.SELL -> tr("卖出", "Sell")
    DecisionAction.WATCH -> tr("观望", "Watch")
    DecisionAction.INSUFFICIENT_DATA -> tr("数据不足", "No Data")
}

@Composable
@ReadOnlyComposable
fun EntryPlanType.localizedLabel(): String = when (this) {
    EntryPlanType.NEXT_SESSION_OPEN -> tr("下一交易日开盘", "Next Open")
    EntryPlanType.CONDITIONAL_LIMIT -> tr("条件限价观察", "Conditional Limit")
    EntryPlanType.NONE -> tr("不适用", "N/A")
}

@Composable
@ReadOnlyComposable
fun DataSufficiency.localizedLabel(): String = when (this) {
    DataSufficiency.HIGH -> tr("充分", "High")
    DataSufficiency.MEDIUM -> tr("中等", "Medium")
    DataSufficiency.LOW -> tr("偏少", "Low")
    DataSufficiency.INSUFFICIENT -> tr("不足", "Insufficient")
}

@Composable
@ReadOnlyComposable
fun ConfidenceLabel.localizedLabel(): String = when (this) {
    ConfidenceLabel.HIGH -> tr("高（非统计概率）", "High (Non-probabilistic)")
    ConfidenceLabel.MEDIUM -> tr("中（非统计概率）", "Medium (Non-probabilistic)")
    ConfidenceLabel.LOW -> tr("低（非统计概率）", "Low (Non-probabilistic)")
}

@Composable
@ReadOnlyComposable
fun DataQualityStatus.localizedLabel(): String = when (this) {
    DataQualityStatus.NORMAL -> tr("正常", "Normal")
    DataQualityStatus.DELAYED -> tr("延迟", "Delayed")
    DataQualityStatus.MISSING -> tr("缺失", "Missing")
    DataQualityStatus.ABNORMAL -> tr("异常", "Abnormal")
}

@Composable
@ReadOnlyComposable
fun AnalysisTriggerType.localizedLabel(): String = when (this) {
    AnalysisTriggerType.DAILY_AUTO -> tr("每日收盘自动", "Daily Auto")
    AnalysisTriggerType.USER_MANUAL -> tr("手动触发", "Manual")
    AnalysisTriggerType.BACKFILL -> tr("历史补算", "Backfill")
}

@Composable
@ReadOnlyComposable
fun DecisionValidationStatus.localizedLabel(): String = when (this) {
    DecisionValidationStatus.VALID -> tr("校验通过", "Validated")
    DecisionValidationStatus.MARKET_NOT_CLOSED -> tr("行情尚未收盘", "Market Open")
    DecisionValidationStatus.DATA_INSUFFICIENT -> tr("数据不足", "Insufficient Data")
    DecisionValidationStatus.AI_REQUEST_FAILED -> tr("AI 请求失败", "AI Failed")
    DecisionValidationStatus.INVALID_FORMAT -> tr("AI 输出格式异常", "Invalid Format")
    DecisionValidationStatus.INVALID_REFERENCE_PRICE -> tr("参考价核验失败", "Price Check Failed")
    DecisionValidationStatus.TOOL_EVIDENCE_MISSING -> tr("缺少工具核验证据", "Missing Evidence")
}

@Composable
@ReadOnlyComposable
fun AgentRunStatus.localizedLabel(): String = when (this) {
    AgentRunStatus.PENDING -> tr("排队中", "Queued")
    AgentRunStatus.RUNNING -> tr("Agent 分析中", "Running")
    AgentRunStatus.COMPLETED -> tr("已完成", "Completed")
    AgentRunStatus.FAILED -> tr("执行失败", "Failed")
    AgentRunStatus.INCOMPLETE -> tr("未完成/超时", "Timeout")
    AgentRunStatus.LIMIT_EXCEEDED -> tr("超出预算上限", "Limit Exceeded")
}

@Composable
@ReadOnlyComposable
fun PortfolioMode.localizedLabel(): String = when (this) {
    PortfolioMode.AUTO_SIMULATION -> tr("自动模拟", "Auto Paper")
    PortfolioMode.ADVICE_ONLY -> tr("仅建议", "Advice Only")
}

@Composable
@ReadOnlyComposable
fun PortfolioStatus.localizedLabel(): String = when (this) {
    PortfolioStatus.ACTIVE -> tr("运行中", "Active")
    PortfolioStatus.PAUSED -> tr("已暂停", "Paused")
    PortfolioStatus.RESET -> tr("已归档重置", "Reset")
}

@Composable
@ReadOnlyComposable
fun PromptProfileId.localizedLabel(): String = when (this) {
    PromptProfileId.AUTONOMOUS_FREE -> tr("自主探索型", "Autonomous Free")
    PromptProfileId.DEFENSIVE_CONSERVATIVE -> tr("保守防守型", "Defensive")
    PromptProfileId.STRUCTURED_BALANCED -> tr("结构化均衡型", "Balanced")
    PromptProfileId.QUANT_MULTIFACTOR -> tr("量化多因子型", "Quant Multi-Factor")
}

@Composable
@ReadOnlyComposable
fun PromptProfileId.localizedDesc(): String = when (this) {
    PromptProfileId.AUTONOMOUS_FREE -> tr(
        "只给长期正收益目标与硬边界，明确允许正常亏损，不预设具体指标规则，支持自主提策略假设",
        "Goal-driven autonomous style with hard cash boundaries; proposes and tests its own strategy hypotheses."
    )
    PromptProfileId.DEFENSIVE_CONSERVATIVE -> tr(
        "对照组：严格低回撤导向，弱势环境高度倾向空仓观望",
        "Control group: strict drawdown control, strongly favors cash in weak regimes."
    )
    PromptProfileId.STRUCTURED_BALANCED -> tr(
        "对照组：明确趋势/动量/量价分析框架与轻仓试探纪律",
        "Control group: structured trend/momentum/volume framework with scaled entry discipline."
    )
    PromptProfileId.QUANT_MULTIFACTOR -> tr(
        "纯规则数学打分（0 Token），大盘控仓 + 多因子排名 + 止损止盈，参数随时可调",
        "Deterministic 0-token multi-factor quant baseline with regime exposure control and adjustable stops."
    )
}

@Composable
@ReadOnlyComposable
fun QuantStrategyPreset.localizedLabel(): String = when (this) {
    QuantStrategyPreset.CONSERVATIVE -> tr("稳健低换手", "Conservative")
    QuantStrategyPreset.BALANCED -> tr("均衡默认", "Balanced")
    QuantStrategyPreset.RESPONSIVE -> tr("灵敏趋势", "Responsive")
}

@Composable
@ReadOnlyComposable
fun OrderSide.localizedLabel(): String = when (this) {
    OrderSide.BUY -> tr("买入", "Buy")
    OrderSide.SELL -> tr("卖出", "Sell")
}

@Composable
@ReadOnlyComposable
fun PaperOrderStatus.localizedLabel(): String = when (this) {
    PaperOrderStatus.CREATED -> tr("已创建", "Created")
    PaperOrderStatus.PENDING -> tr("待执行", "Pending")
    PaperOrderStatus.PARTIALLY_FILLED -> tr("部分成交", "Partial")
    PaperOrderStatus.FILLED -> tr("全部成交", "Filled")
    PaperOrderStatus.EXPIRED -> tr("已过期", "Expired")
    PaperOrderStatus.CANCELLED -> tr("已撤销", "Cancelled")
    PaperOrderStatus.REJECTED_RISK -> tr("风控拒绝", "Risk Rejected")
    PaperOrderStatus.REJECTED_DATA -> tr("数据异常拒绝", "Data Rejected")
    PaperOrderStatus.REJECTED_EXECUTION -> tr("撮合拒绝", "Exec Rejected")
}

@Composable
@ReadOnlyComposable
fun DecisionEvaluationStatus.localizedLabel(): String = when (this) {
    DecisionEvaluationStatus.PENDING -> tr("待到期", "Pending")
    DecisionEvaluationStatus.EVALUATED -> tr("已评估", "Evaluated")
    DecisionEvaluationStatus.DATA_MISSING -> tr("行情缺失", "No Data")
}

@Composable
@ReadOnlyComposable
fun AutonomousCycleStatus.localizedLabel(): String = when (this) {
    AutonomousCycleStatus.DISCOVERING -> tr("全市场选股中", "Screening")
    AutonomousCycleStatus.RESEARCHING -> tr("深度研究中", "Researching")
    AutonomousCycleStatus.COMPLETED -> tr("已完成", "Completed")
    AutonomousCycleStatus.PARTIAL_FAILED -> tr("部分失败", "Partial")
    AutonomousCycleStatus.FAILED -> tr("失败", "Failed")
}

@Composable
@ReadOnlyComposable
fun DefensiveStance.localizedLabel(): String = when (this) {
    DefensiveStance.DEFENSIVE_CASH -> tr("空仓防守", "Cash Defense")
    DefensiveStance.SELECTIVE_CAUTIOUS -> tr("谨慎精选", "Selective")
    DefensiveStance.BALANCED_ACTIVE -> tr("稳健参与", "Balanced")
}

@Composable
@ReadOnlyComposable
fun MarketRegimeLevel.localizedLabel(): String = when (this) {
    MarketRegimeLevel.BULL_OFFENSIVE -> tr("多头进攻", "Bullish")
    MarketRegimeLevel.RANGE_ROTATION -> tr("震荡轮动", "Range")
    MarketRegimeLevel.WEAK_DEFENSIVE -> tr("弱势防守", "Defensive")
    MarketRegimeLevel.EXTREME_RISK_OFF -> tr("极端避险", "Risk-Off")
    MarketRegimeLevel.UNKNOWN -> tr("环境待确认", "Pending")
}

@Composable
@ReadOnlyComposable
fun HealthStatusLevel.localizedLabel(): String = when (this) {
    HealthStatusLevel.HEALTHY -> tr("健康", "Healthy")
    HealthStatusLevel.ATTENTION -> tr("关注", "Watch")
    HealthStatusLevel.WARNING -> tr("预警", "Warning")
}

@Composable
@ReadOnlyComposable
fun AnnouncementRiskLevel.localizedLabel(): String = when (this) {
    AnnouncementRiskLevel.FATAL -> tr("致命硬雷", "Critical")
    AnnouncementRiskLevel.WARNING -> tr("负面关注", "Caution")
    AnnouncementRiskLevel.POSITIVE -> tr("利好催化", "Positive")
    AnnouncementRiskLevel.NEUTRAL -> tr("常规", "Routine")
}

@Composable
@ReadOnlyComposable
fun TaskStatus.localizedLabel(): String = when (this) {
    TaskStatus.RUNNING -> tr("运行中", "Running")
    TaskStatus.PAUSED -> tr("已暂停", "Paused")
    TaskStatus.TRIGGERED -> tr("已触发", "Triggered")
    TaskStatus.ARCHIVED -> tr("已归档", "Archived")
}

@Composable
@ReadOnlyComposable
fun EventType.localizedLabel(): String = when (this) {
    EventType.RULE_TRIGGER -> tr("规则触发", "Rule Alert")
    EventType.AI_INSIGHT -> tr("AI 洞察", "AI Insight")
    EventType.MARKET_ANOMALY -> tr("行情异动", "Anomaly")
    EventType.NEWS_EVENT -> tr("新闻事件", "News")
}

@Composable
@ReadOnlyComposable
fun MarketRankType.localizedLabel(): String = when (this) {
    MarketRankType.TOP_GAINERS -> tr("涨幅榜", "Gainers")
    MarketRankType.TOP_TURNOVER -> tr("成交额", "Turnover")
    MarketRankType.VOLUME_RATIO -> tr("量比异动", "Vol Ratio")
    MarketRankType.TURNOVER_RATE -> tr("高换手", "Turn %")
}

@Composable
@ReadOnlyComposable
fun MarketType.localizedLabel(): String = when (this) {
    MarketType.A_SHARE -> tr("A股", "A-Share")
    MarketType.HK_SHARE -> tr("港股", "HK")
    MarketType.US_SHARE -> tr("美股", "US")
}

@Composable
@ReadOnlyComposable
fun RuleIndicator.localizedLabel(): String = when (this) {
    RuleIndicator.LAST_PRICE -> tr("最新价", "Last Price")
    RuleIndicator.CHANGE_RATE -> tr("涨跌幅%", "Chg %")
    RuleIndicator.VOLUME_RATIO -> tr("量比", "Vol Ratio")
    RuleIndicator.VOLUME_VS_AVERAGE -> tr("成交量/均量", "Vol vs Avg")
    RuleIndicator.TURNOVER_RATE -> tr("换手率%", "Turnover %")
    RuleIndicator.AMPLITUDE -> tr("振幅%", "Amplitude %")
    RuleIndicator.DISTANCE_TO_PERIOD_HIGH -> tr("距区间高点%", "From High %")
}

@Composable
@ReadOnlyComposable
fun RuleLogic.localizedLabel(): String = when (this) {
    RuleLogic.AND -> tr("同时满足", "ALL")
    RuleLogic.OR -> tr("任一满足", "ANY")
}

@Composable
@ReadOnlyComposable
fun RuleCheckTrigger.localizedLabel(): String = when (this) {
    RuleCheckTrigger.QUOTE_TICK -> tr("收到新行情数据后检查", "On Quote Tick")
    RuleCheckTrigger.SCHEDULED -> tr("按固定周期检查", "Scheduled")
}

@Composable
@ReadOnlyComposable
fun EquityRange.localizedLabel(): String = when (this) {
    EquityRange.ONE_WEEK -> tr("1周", "1W")
    EquityRange.ONE_MONTH -> tr("1月", "1M")
    EquityRange.THREE_MONTHS -> tr("3月", "3M")
    EquityRange.ALL -> tr("全部", "ALL")
}

@Composable
@ReadOnlyComposable
fun OrdersSectionMode.localizedLabel(): String = when (this) {
    OrdersSectionMode.ORDERS -> tr("模拟委托", "Orders")
    OrdersSectionMode.FILLS -> tr("成交明细", "Fills")
}

@Composable
@ReadOnlyComposable
fun TradeSideFilter.localizedLabel(): String = when (this) {
    TradeSideFilter.ALL -> tr("全部方向", "All Sides")
    TradeSideFilter.BUY -> tr("买入", "Buy")
    TradeSideFilter.SELL -> tr("卖出", "Sell")
}

@Composable
@ReadOnlyComposable
fun OrderStatusFilter.localizedLabel(): String = when (this) {
    OrderStatusFilter.ALL -> tr("全部状态", "All Status")
    OrderStatusFilter.ACTIVE -> tr("待成交", "Pending")
    OrderStatusFilter.FILLED -> tr("已成交", "Filled")
    OrderStatusFilter.EXCEPTION -> tr("撤单/拒单", "Cancelled / Rejected")
}

@Composable
@ReadOnlyComposable
fun FillPnlFilter.localizedLabel(): String = when (this) {
    FillPnlFilter.ALL -> tr("全部盈亏", "All P&L")
    FillPnlFilter.PROFIT -> tr("盈利", "Profit")
    FillPnlFilter.LOSS -> tr("亏损", "Loss")
}

@Composable
@ReadOnlyComposable
fun RadarSignalFilter.localizedLabel(): String = when (this) {
    RadarSignalFilter.ALL -> tr("全部信号", "All")
    RadarSignalFilter.BUY -> tr("买入候选", "Buy")
    RadarSignalFilter.HOLD -> tr("持有", "Hold")
    RadarSignalFilter.SELL_OR_REDUCE -> tr("减仓/卖出", "Sell / Reduce")
    RadarSignalFilter.WATCH -> tr("观望", "Watch")
    RadarSignalFilter.INSUFFICIENT_DATA -> tr("数据不足", "No Data")
}

@Composable
@ReadOnlyComposable
fun localizedWatchlistGroup(raw: String): String = when (raw) {
    "全部" -> tr("全部", "All")
    "A股" -> tr("A股", "A-Share")
    "港美股" -> tr("港美股", "HK / US")
    "重点监控" -> tr("重点监控", "Pinned")
    else -> raw
}
