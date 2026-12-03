package com.atride.asm.data.local.db

import com.atride.asm.core.model.AnalysisMessage
import com.atride.asm.core.model.AnalysisTriggerType
import com.atride.asm.core.model.ConfidenceLabel
import com.atride.asm.core.model.DataQualityStatus
import com.atride.asm.core.model.DataSufficiency
import com.atride.asm.core.model.DecisionAction
import com.atride.asm.core.model.DecisionEntryPlan
import com.atride.asm.core.model.DecisionValidationStatus
import com.atride.asm.core.model.EventType
import com.atride.asm.core.model.MarketEvent
import com.atride.asm.core.model.MarketType
import com.atride.asm.core.model.MonitorRule
import com.atride.asm.core.model.MonitorTask
import com.atride.asm.core.model.Stock
import com.atride.asm.core.model.StockDecision
import com.atride.asm.core.model.TaskStatus
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val mapperJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

private fun Double.nanToNull(): Double? = if (isNaN()) null else this
private fun Double?.nullToNaN(): Double = this ?: Double.NaN

private fun safeMarketType(name: String): MarketType =
    MarketType.entries.firstOrNull { it.name == name } ?: MarketType.A_SHARE

private fun safeTaskStatus(name: String): TaskStatus =
    TaskStatus.entries.firstOrNull { it.name == name } ?: TaskStatus.RUNNING

private fun safeEventType(name: String): EventType =
    EventType.entries.firstOrNull { it.name == name } ?: EventType.AI_INSIGHT

fun Stock.toEntity(addedAt: Long): WatchedStockEntity = WatchedStockEntity(
    symbol = symbol,
    name = name,
    secId = secId,
    market = market.name,
    currentPrice = currentPrice,
    changeAmount = changeAmount,
    changeRate = changeRate,
    volume = volume,
    turnover = turnover,
    sparklinePointsJson = mapperJson.encodeToString(sparklinePoints),
    hasNewAiEvent = hasNewAiEvent,
    isMonitored = isMonitored,
    dataTime = dataTime,
    openPrice = openPrice.nanToNull(),
    highPrice = highPrice.nanToNull(),
    lowPrice = lowPrice.nanToNull(),
    preClose = preClose.nanToNull(),
    turnoverRate = turnoverRate.nanToNull(),
    amplitude = amplitude.nanToNull(),
    volumeRatio = volumeRatio.nanToNull(),
    peRatio = peRatio.nanToNull(),
    addedAt = addedAt
)

fun WatchedStockEntity.toDomain(): Stock {
    val points = runCatching {
        mapperJson.decodeFromString<List<Float>>(sparklinePointsJson)
    }.getOrDefault(emptyList())

    return Stock(
        symbol = symbol,
        name = name,
        market = safeMarketType(market),
        currentPrice = currentPrice,
        changeAmount = changeAmount,
        changeRate = changeRate,
        volume = volume,
        turnover = turnover,
        sparklinePoints = points,
        hasNewAiEvent = hasNewAiEvent,
        isMonitored = isMonitored,
        dataTime = dataTime,
        secId = secId,
        openPrice = openPrice.nullToNaN(),
        highPrice = highPrice.nullToNaN(),
        lowPrice = lowPrice.nullToNaN(),
        preClose = preClose.nullToNaN(),
        turnoverRate = turnoverRate.nullToNaN(),
        amplitude = amplitude.nullToNaN(),
        volumeRatio = volumeRatio.nullToNaN(),
        peRatio = peRatio.nullToNaN()
    )
}

fun MonitorTask.toEntity(createdAt: Long): MonitorTaskEntity = MonitorTaskEntity(
    id = id,
    stockSymbol = stockSymbol,
    stockName = stockName,
    title = title,
    naturalPrompt = naturalPrompt,
    structuredRuleSummary = structuredRuleSummary,
    status = status.name,
    checkFrequency = checkFrequency,
    triggerCount = triggerCount,
    lastCheckedTime = lastCheckedTime,
    lastTriggeredTime = lastTriggeredTime,
    ruleJson = rule?.let { mapperJson.encodeToString(it) },
    createdAt = createdAt
)

fun MonitorTaskEntity.toDomain(): MonitorTask {
    val parsedRule = ruleJson?.let { raw ->
        runCatching { mapperJson.decodeFromString<MonitorRule>(raw) }.getOrNull()
    }
    return MonitorTask(
        id = id,
        stockSymbol = stockSymbol,
        stockName = stockName,
        title = title,
        naturalPrompt = naturalPrompt,
        structuredRuleSummary = structuredRuleSummary,
        status = safeTaskStatus(status),
        checkFrequency = checkFrequency,
        triggerCount = triggerCount,
        lastCheckedTime = lastCheckedTime,
        lastTriggeredTime = lastTriggeredTime,
        rule = parsedRule
    )
}

fun MarketEvent.toEntity(createdAt: Long): MarketEventEntity = MarketEventEntity(
    id = id,
    stockSymbol = stockSymbol,
    stockName = stockName,
    market = market.name,
    eventType = eventType.name,
    timestamp = timestamp,
    factSummary = factSummary,
    aiExplanation = aiExplanation,
    dataSourceTime = dataSourceTime,
    analysisGeneratedTime = analysisGeneratedTime,
    isRead = isRead,
    createdAt = createdAt
)

fun MarketEventEntity.toDomain(): MarketEvent = MarketEvent(
    id = id,
    stockSymbol = stockSymbol,
    stockName = stockName,
    market = safeMarketType(market),
    eventType = safeEventType(eventType),
    timestamp = timestamp,
    factSummary = factSummary,
    aiExplanation = aiExplanation,
    dataSourceTime = dataSourceTime,
    analysisGeneratedTime = analysisGeneratedTime,
    isRead = isRead
)

fun AnalysisMessage.toEntity(createdAt: Long): AnalysisMessageEntity = AnalysisMessageEntity(
    id = id,
    isFromUser = isFromUser,
    content = content,
    timestamp = timestamp,
    stockSymbol = stockSymbol,
    structuredFactsJson = mapperJson.encodeToString(structuredFacts),
    evidenceSourceTime = evidenceSourceTime,
    uncertaintyNote = uncertaintyNote,
    createdAt = createdAt
)

fun AnalysisMessageEntity.toDomain(): AnalysisMessage {
    val facts = runCatching {
        mapperJson.decodeFromString<List<String>>(structuredFactsJson)
    }.getOrDefault(emptyList())

    return AnalysisMessage(
        id = id,
        isFromUser = isFromUser,
        content = content,
        timestamp = timestamp,
        stockSymbol = stockSymbol,
        structuredFacts = facts,
        evidenceSourceTime = evidenceSourceTime,
        uncertaintyNote = uncertaintyNote
    )
}

fun StockDecision.toEntity(): StockDecisionEntity = StockDecisionEntity(
    id = id,
    portfolioId = portfolioId,
    symbol = symbol,
    stockName = stockName,
    decisionDate = decisionDate,
    generatedAt = generatedAt,
    generatedEpochMs = generatedEpochMs,
    dataAsOf = dataAsOf,
    action = action.name,
    summary = summary,
    referencePrice = referencePrice,
    horizonMinDays = horizonMinDays,
    horizonMaxDays = horizonMaxDays,
    entryPlanJson = mapperJson.encodeToString(entryPlan),
    invalidationConditionsJson = mapperJson.encodeToString(invalidationConditions),
    riskFactorsJson = mapperJson.encodeToString(riskFactors),
    suggestedMaxPositionRatio = suggestedMaxPositionRatio,
    supportingEvidenceJson = mapperJson.encodeToString(supportingEvidence),
    contradictingEvidenceJson = mapperJson.encodeToString(contradictingEvidence),
    dataSufficiency = dataSufficiency.name,
    missingDataJson = mapperJson.encodeToString(missingData),
    limitationsJson = mapperJson.encodeToString(limitations),
    dataStatus = dataStatus.name,
    confidenceLabel = confidenceLabel.name,
    confidenceExplanation = confidenceExplanation,
    modelId = modelId,
    promptVersion = promptVersion,
    indicatorVersion = indicatorVersion,
    tradingRuleVersion = tradingRuleVersion,
    inputSnapshotId = inputSnapshotId,
    inputSnapshotJson = inputSnapshotJson,
    rawOutputJson = rawOutputJson,
    validationStatus = validationStatus.name,
    errorMessage = errorMessage,
    triggerType = triggerType.name,
    isLatestForDate = isLatestForDate,
    rerunReason = rerunReason,
    enteredSimulationFlow = enteredSimulationFlow
)

fun StockDecisionEntity.toDomain(): StockDecision {
    fun decodeList(raw: String): List<String> = runCatching {
        mapperJson.decodeFromString<List<String>>(raw)
    }.getOrDefault(emptyList())

    val parsedEntryPlan = runCatching {
        mapperJson.decodeFromString<DecisionEntryPlan>(entryPlanJson)
    }.getOrDefault(DecisionEntryPlan())

    return StockDecision(
        id = id,
        portfolioId = portfolioId,
        symbol = symbol,
        stockName = stockName,
        decisionDate = decisionDate,
        generatedAt = generatedAt,
        generatedEpochMs = generatedEpochMs,
        dataAsOf = dataAsOf,
        action = DecisionAction.entries.firstOrNull { it.name == action } ?: DecisionAction.INSUFFICIENT_DATA,
        summary = summary,
        referencePrice = referencePrice,
        horizonMinDays = horizonMinDays,
        horizonMaxDays = horizonMaxDays,
        entryPlan = parsedEntryPlan,
        invalidationConditions = decodeList(invalidationConditionsJson),
        riskFactors = decodeList(riskFactorsJson),
        suggestedMaxPositionRatio = suggestedMaxPositionRatio,
        supportingEvidence = decodeList(supportingEvidenceJson),
        contradictingEvidence = decodeList(contradictingEvidenceJson),
        dataSufficiency = DataSufficiency.entries.firstOrNull { it.name == dataSufficiency } ?: DataSufficiency.INSUFFICIENT,
        missingData = decodeList(missingDataJson),
        limitations = decodeList(limitationsJson),
        dataStatus = DataQualityStatus.entries.firstOrNull { it.name == dataStatus } ?: DataQualityStatus.ABNORMAL,
        confidenceLabel = ConfidenceLabel.entries.firstOrNull { it.name == confidenceLabel } ?: ConfidenceLabel.LOW,
        confidenceExplanation = confidenceExplanation,
        modelId = modelId,
        promptVersion = promptVersion,
        indicatorVersion = indicatorVersion,
        tradingRuleVersion = tradingRuleVersion,
        inputSnapshotId = inputSnapshotId,
        inputSnapshotJson = inputSnapshotJson,
        rawOutputJson = rawOutputJson,
        validationStatus = DecisionValidationStatus.entries.firstOrNull { it.name == validationStatus }
            ?: DecisionValidationStatus.INVALID_FORMAT,
        errorMessage = errorMessage,
        triggerType = AnalysisTriggerType.entries.firstOrNull { it.name == triggerType }
            ?: AnalysisTriggerType.USER_MANUAL,
        isLatestForDate = isLatestForDate,
        rerunReason = rerunReason,
        enteredSimulationFlow = enteredSimulationFlow
    )
}
