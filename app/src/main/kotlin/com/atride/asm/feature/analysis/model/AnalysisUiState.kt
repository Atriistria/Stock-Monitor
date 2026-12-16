package com.atride.asm.feature.analysis.model

import androidx.compose.runtime.Immutable
import com.atride.asm.core.model.AnalysisMessage
import com.atride.asm.core.model.StockSearchCandidate
import com.atride.asm.core.mvi.UiState
import com.atride.asm.data.ai.AiProviderConfig

@Immutable
data class AnalysisUiState(
    val messages: List<AnalysisMessage> = emptyList(),
    val inputQuery: String = "",
    val isAnalyzing: Boolean = false,
    /** 从股票详情页或顶部选股带入的分析对象，后续追问都以它为上下文 */
    val activeSymbol: String? = null,
    val isStockSearchOpen: Boolean = false,
    val searchKeyword: String = "",
    val isSearching: Boolean = false,
    val searchResults: List<StockSearchCandidate> = emptyList(),
    val searchError: String? = null,
    val aiConfig: AiProviderConfig = AiProviderConfig(),
    val boundPortfolioNamesByProfileId: Map<String, List<String>> = emptyMap(),
    val isSettingsDialogOpen: Boolean = false,
    val isTestingConnection: Boolean = false,
    val connectionTestMessage: String? = null,
    val connectionTestSuccess: Boolean? = null,
    val quickQuestions: List<String> = listOf(
        "今天这只股票的量价表现有哪些核心特征？",
        "当前K线均线与近期高低点位置如何？",
        "帮我梳理当前盘面需要重点警惕哪些风险？",
        "当前大盘与我的自选股整体表现怎么样？"
    )
) : UiState
