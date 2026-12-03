package com.atride.asm.server

import com.atride.asm.server.agent.LlmRuntimeOverride
import com.atride.asm.server.agent.StockResearchAgentRunner
import com.atride.asm.server.config.ServerConfig
import com.atride.asm.server.domain.AgentVersions
import com.atride.asm.server.domain.AnalysisRunStatus
import com.atride.asm.server.domain.AnalysisTriggerType
import com.atride.asm.server.domain.CreateAnalysisRunRequest
import com.atride.asm.server.domain.DecisionValidationStatus
import com.atride.asm.server.market.EastmoneyMarketGateway
import com.atride.asm.server.storage.SqliteAgentRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Test
import java.io.File

/**
 * 真实 DeepSeek API + 真实东方财富行情端到端集成测试。
 *
 * 运行方式：设置环境变量 DEEPSEEK_API_KEY 或在项目根目录 local.properties 写入 DEEPSEEK_API_KEY=sk-...，
 * 然后在 agent-server 目录执行 `..\gradlew.bat test --tests *DeepSeekLiveIntegrationTest*`。
 */
class DeepSeekLiveIntegrationTest {

    @Test
    fun liveDeepSeekFlash_multiTurnToolCallingEndToEnd() = runBlocking {
        val config = ServerConfig.load()
        Assume.assumeTrue("未配置 DEEPSEEK_API_KEY，跳过在线集成测试", config.deepSeekApiKey.isNotBlank())

        val db = File.createTempFile("live_flash_", ".db").apply { deleteOnExit() }
        val repo = SqliteAgentRepository(db.absolutePath)
        val runner = StockResearchAgentRunner(
            config = config,
            marketGateway = EastmoneyMarketGateway(),
            repository = repo
        )

        val detail = runner.executeSyncForTest(
            CreateAnalysisRunRequest(
                symbol = "600519",
                stockName = "贵州茅台",
                secId = "1.600519",
                triggerType = AnalysisTriggerType.USER_MANUAL,
                rerunReason = "live_integration_test_deepseek_flash"
            ),
            override = LlmRuntimeOverride(modelId = "deepseek-flash", enableThinking = false)
        )

        println("LIVE FLASH RUN: status=${detail.run.status}, iterations=${detail.run.iterationCount}, tools=${detail.toolTraces.map { it.toolName }}, action=${detail.decision?.action}")
        assertEquals(AnalysisRunStatus.COMPLETED, detail.run.status)
        assertTrue("Agent 应至少自主调用 2 个工具", detail.toolTraces.size >= 2)
        assertTrue("应优先调用 get_market_snapshot", detail.toolTraces.any { it.toolName == "get_market_snapshot" })
        assertNotNull(detail.decision)
        assertEquals(DecisionValidationStatus.VALID, detail.decision!!.validationStatus)
        assertEquals(AgentVersions.PHASE1_ANALYSIS_SCOPE, detail.decision!!.analysisScope)
    }

    @Test
    fun liveDeepSeekFlashThinking_preservesReasoningContentAcrossToolTurns() = runBlocking {
        val config = ServerConfig.load()
        Assume.assumeTrue("未配置 DEEPSEEK_API_KEY，跳过在线集成测试", config.deepSeekApiKey.isNotBlank())

        val db = File.createTempFile("live_thinking_", ".db").apply { deleteOnExit() }
        val repo = SqliteAgentRepository(db.absolutePath)
        val runner = StockResearchAgentRunner(
            config = config,
            marketGateway = EastmoneyMarketGateway(),
            repository = repo
        )

        val detail = runner.executeSyncForTest(
            CreateAnalysisRunRequest(
                symbol = "600519",
                stockName = "贵州茅台",
                secId = "1.600519",
                triggerType = AnalysisTriggerType.USER_MANUAL,
                rerunReason = "live_integration_test_thinking"
            ),
            override = LlmRuntimeOverride(modelId = "deepseek-flash", enableThinking = true)
        )

        println("LIVE THINKING RUN: status=${detail.run.status}, iterations=${detail.run.iterationCount}, tools=${detail.toolTraces.map { it.toolName }}, action=${detail.decision?.action}")
        assertEquals(AnalysisRunStatus.COMPLETED, detail.run.status)
        assertTrue(detail.toolTraces.size >= 2)
        assertEquals(DecisionValidationStatus.VALID, detail.decision!!.validationStatus)
    }
}
