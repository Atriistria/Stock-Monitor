package com.atride.asm.server.storage

import com.atride.asm.server.domain.AgentToolTraceRecord
import com.atride.asm.server.domain.AnalysisRunRecord
import com.atride.asm.server.domain.AnalysisRunStatus
import com.atride.asm.server.domain.AnalysisTriggerType
import com.atride.asm.server.domain.ConfidenceLabel
import com.atride.asm.server.domain.DataQualityStatus
import com.atride.asm.server.domain.DataSufficiency
import com.atride.asm.server.domain.DecisionAction
import com.atride.asm.server.domain.DecisionEntryPlan
import com.atride.asm.server.domain.DecisionInputSnapshotRecord
import com.atride.asm.server.domain.DecisionValidationStatus
import com.atride.asm.server.domain.StockDecisionRecord
import com.atride.asm.server.domain.ToolTraceStatus
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.sql.ResultSet

interface AgentRepository {
    fun saveRun(run: AnalysisRunRecord)
    fun getRun(runId: String): AnalysisRunRecord?
    fun findCompletedRunByIdempotencyKey(key: String): AnalysisRunRecord?
    fun appendToolTrace(trace: AgentToolTraceRecord)
    fun listToolTraces(runId: String): List<AgentToolTraceRecord>
    fun saveInputSnapshot(snapshot: DecisionInputSnapshotRecord)
    fun getInputSnapshot(snapshotId: String): DecisionInputSnapshotRecord?
    fun saveDecisionAsLatestForDate(decision: StockDecisionRecord)
    fun getDecision(decisionId: String): StockDecisionRecord?
    fun listDecisionsForSymbol(symbol: String, limit: Int = 20): List<StockDecisionRecord>
    fun listDecisionsForPortfolio(portfolioId: String, limit: Int = 500): List<StockDecisionRecord> = emptyList()
    fun listRunsForPortfolio(portfolioId: String, limit: Int = 500): List<AnalysisRunRecord> = emptyList()
    fun listLatestDecisionsBySymbol(): Map<String, StockDecisionRecord>
    fun listRecentDecisions(limit: Int = 200): List<StockDecisionRecord>
    fun markDecisionEnteredSimulation(decisionId: String, portfolioId: String)
}

/**
 * Server 嵌入式 SQL SSOT（唯一事实来源）：
 * 基于纯 Java H2 文件数据库（零原生 .so/.dll 依赖，完美兼容手机 Termux ARM64 / Linux / Windows）。
 * 持久化 analysis_runs、agent_tool_traces、decision_input_snapshots、stock_decisions。
 * Android Room 仅作为展示缓存，不独立篡改正式决策与运行轨迹。
 */
class SqliteAgentRepository(dbPath: String) : AgentRepository {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    internal val jdbcUrl: String
    internal val dbLock = Any()

    init {
        val cleanPath = dbPath.removeSuffix(".db").removeSuffix(".mv.db")
        val dbFile = File(cleanPath)
        dbFile.parentFile?.mkdirs()
        // 使用 H2 纯 Java 嵌入式文件模式 + DB_CLOSE_DELAY=-1 保持高频轮询低延迟
        jdbcUrl = "jdbc:h2:file:${dbFile.absolutePath};DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
        Class.forName("org.h2.Driver")
        initSchema()
    }

    internal fun <T> withConnection(block: (Connection) -> T): T = synchronized(dbLock) {
        DriverManager.getConnection(jdbcUrl, "sa", "").use { conn ->
            block(conn)
        }
    }

    internal fun <T> withTransaction(block: (Connection) -> T): T = synchronized(dbLock) {
        DriverManager.getConnection(jdbcUrl, "sa", "").use { conn ->
            conn.autoCommit = false
            try {
                val res = block(conn)
                conn.commit()
                res
            } catch (e: Exception) {
                runCatching { conn.rollback() }
                throw e
            } finally {
                runCatching { conn.autoCommit = true }
            }
        }
    }

    private fun initSchema() = withConnection { conn ->
        conn.createStatement().use { st ->
            st.execute(
                """
                CREATE TABLE IF NOT EXISTS analysis_runs (
                    id VARCHAR(128) PRIMARY KEY,
                    symbol VARCHAR(32) NOT NULL,
                    stock_name VARCHAR(128) NOT NULL,
                    trade_date VARCHAR(32) NOT NULL,
                    portfolio_id VARCHAR(128),
                    trigger_type VARCHAR(64) NOT NULL,
                    status VARCHAR(64) NOT NULL,
                    agent_id VARCHAR(128) NOT NULL,
                    model_id VARCHAR(128) NOT NULL,
                    prompt_version VARCHAR(128) NOT NULL,
                    tool_schema_version VARCHAR(128) NOT NULL,
                    strategy_version VARCHAR(128) NOT NULL,
                    started_at VARCHAR(64) NOT NULL,
                    completed_at VARCHAR(64),
                    duration_ms BIGINT NOT NULL DEFAULT 0,
                    iteration_count INTEGER NOT NULL DEFAULT 0,
                    tool_call_count INTEGER NOT NULL DEFAULT 0,
                    input_tokens INTEGER NOT NULL DEFAULT 0,
                    output_tokens INTEGER NOT NULL DEFAULT 0,
                    total_tokens INTEGER NOT NULL DEFAULT 0,
                    cost_estimate_cny DOUBLE PRECISION NOT NULL DEFAULT 0.0,
                    result_decision_id VARCHAR(128),
                    error_code VARCHAR(128),
                    error_message VARCHAR,
                    idempotency_key VARCHAR(256) NOT NULL,
                    rerun_reason VARCHAR
                );
                """.trimIndent()
            )
            st.execute("ALTER TABLE analysis_runs ADD COLUMN IF NOT EXISTS cost_estimate_usd DOUBLE PRECISION NOT NULL DEFAULT 0.0;")
            st.execute("ALTER TABLE analysis_runs ADD COLUMN IF NOT EXISTS enable_thinking INTEGER;")
            st.execute("ALTER TABLE analysis_runs ADD COLUMN IF NOT EXISTS reasoning_effort VARCHAR(32);")
            st.execute("ALTER TABLE analysis_runs ADD COLUMN IF NOT EXISTS resolved_model_id VARCHAR(128);")
            st.execute("ALTER TABLE analysis_runs ADD COLUMN IF NOT EXISTS experiment_group_id VARCHAR(128);")
            st.execute("ALTER TABLE analysis_runs ADD COLUMN IF NOT EXISTS experiment_arm VARCHAR(64);")
            st.execute("CREATE INDEX IF NOT EXISTS idx_runs_idempotency ON analysis_runs (idempotency_key, status);")
            st.execute("CREATE INDEX IF NOT EXISTS idx_runs_symbol_date ON analysis_runs (symbol, trade_date);")
            st.execute("CREATE INDEX IF NOT EXISTS idx_runs_portfolio ON analysis_runs (portfolio_id, started_at);")

            st.execute(
                """
                CREATE TABLE IF NOT EXISTS agent_tool_traces (
                    id VARCHAR(128) PRIMARY KEY,
                    analysis_run_id VARCHAR(128) NOT NULL,
                    sequence INTEGER NOT NULL,
                    tool_name VARCHAR(128) NOT NULL,
                    input_summary_json VARCHAR NOT NULL,
                    output_summary_json VARCHAR,
                    status VARCHAR(64) NOT NULL,
                    started_at VARCHAR(64) NOT NULL,
                    completed_at VARCHAR(64),
                    duration_ms BIGINT NOT NULL DEFAULT 0,
                    error_code VARCHAR(128),
                    data_as_of VARCHAR(64),
                    data_source VARCHAR(128)
                );
                """.trimIndent()
            )
            st.execute("CREATE INDEX IF NOT EXISTS idx_traces_run_seq ON agent_tool_traces (analysis_run_id, sequence);")

            st.execute(
                """
                CREATE TABLE IF NOT EXISTS decision_input_snapshots (
                    id VARCHAR(128) PRIMARY KEY,
                    analysis_run_id VARCHAR(128) NOT NULL,
                    symbol VARCHAR(32) NOT NULL,
                    trade_date VARCHAR(32) NOT NULL,
                    data_as_of VARCHAR(64) NOT NULL,
                    fetched_at VARCHAR(64) NOT NULL,
                    raw_market_snapshot_json VARCHAR,
                    daily_bars_range VARCHAR(128),
                    indicator_snapshot_json VARCHAR,
                    benchmark_snapshot_json VARCHAR,
                    data_sources_used_json VARCHAR NOT NULL,
                    unavailable_sources_json VARCHAR NOT NULL,
                    data_quality_json VARCHAR NOT NULL,
                    created_at VARCHAR(64) NOT NULL
                );
                """.trimIndent()
            )

            st.execute(
                """
                CREATE TABLE IF NOT EXISTS stock_decisions (
                    id VARCHAR(128) PRIMARY KEY,
                    analysis_run_id VARCHAR(128) NOT NULL,
                    portfolio_id VARCHAR(128),
                    symbol VARCHAR(32) NOT NULL,
                    stock_name VARCHAR(128) NOT NULL,
                    decision_date VARCHAR(32) NOT NULL,
                    generated_at VARCHAR(64) NOT NULL,
                    generated_epoch_ms BIGINT NOT NULL,
                    data_as_of VARCHAR(64) NOT NULL,
                    action VARCHAR(64) NOT NULL,
                    summary VARCHAR NOT NULL,
                    reference_price DOUBLE PRECISION NOT NULL,
                    horizon_min_days INTEGER NOT NULL,
                    horizon_max_days INTEGER NOT NULL,
                    entry_plan_json VARCHAR NOT NULL,
                    invalidation_conditions_json VARCHAR NOT NULL,
                    risk_factors_json VARCHAR NOT NULL,
                    suggested_max_position_ratio DOUBLE PRECISION NOT NULL,
                    supporting_evidence_json VARCHAR NOT NULL,
                    contradicting_evidence_json VARCHAR NOT NULL,
                    data_sufficiency VARCHAR(64) NOT NULL,
                    missing_data_json VARCHAR NOT NULL,
                    limitations_json VARCHAR NOT NULL,
                    data_status VARCHAR(64) NOT NULL,
                    confidence_label VARCHAR(64) NOT NULL,
                    confidence_explanation VARCHAR NOT NULL,
                    model_id VARCHAR(128) NOT NULL,
                    prompt_version VARCHAR(128) NOT NULL,
                    indicator_version VARCHAR(128) NOT NULL,
                    tool_schema_version VARCHAR(128) NOT NULL,
                    strategy_version VARCHAR(128) NOT NULL,
                    trading_rule_version VARCHAR(128) NOT NULL,
                    input_snapshot_id VARCHAR(128) NOT NULL,
                    raw_output_json VARCHAR NOT NULL,
                    validation_status VARCHAR(64) NOT NULL,
                    error_message VARCHAR,
                    trigger_type VARCHAR(64) NOT NULL,
                    is_latest_for_date INTEGER NOT NULL,
                    rerun_reason VARCHAR,
                    entered_simulation_flow INTEGER NOT NULL,
                    tool_trace_ids_json VARCHAR NOT NULL,
                    data_sources_used_json VARCHAR NOT NULL,
                    unavailable_sources_json VARCHAR NOT NULL,
                    analysis_scope VARCHAR(64) NOT NULL,
                    completion_status VARCHAR(64) NOT NULL
                );
                """.trimIndent()
            )
            st.execute("ALTER TABLE stock_decisions ADD COLUMN IF NOT EXISTS enable_thinking INTEGER;")
            st.execute("ALTER TABLE stock_decisions ADD COLUMN IF NOT EXISTS reasoning_effort VARCHAR(32);")
            st.execute("ALTER TABLE stock_decisions ADD COLUMN IF NOT EXISTS resolved_model_id VARCHAR(128);")
            st.execute("ALTER TABLE stock_decisions ADD COLUMN IF NOT EXISTS experiment_group_id VARCHAR(128);")
            st.execute("ALTER TABLE stock_decisions ADD COLUMN IF NOT EXISTS experiment_arm VARCHAR(64);")
            st.execute("CREATE INDEX IF NOT EXISTS idx_decisions_symbol_date ON stock_decisions (symbol, decision_date, generated_epoch_ms);")
            st.execute("CREATE INDEX IF NOT EXISTS idx_decisions_latest ON stock_decisions (is_latest_for_date, decision_date, generated_epoch_ms);")
            st.execute("CREATE INDEX IF NOT EXISTS idx_decisions_portfolio ON stock_decisions (portfolio_id, decision_date, generated_epoch_ms);")
        }
    }

    override fun saveRun(run: AnalysisRunRecord) = withConnection { conn ->
        conn.prepareStatement(
            """
            MERGE INTO analysis_runs (
                id, symbol, stock_name, trade_date, portfolio_id, trigger_type, status,
                agent_id, model_id, prompt_version, tool_schema_version, strategy_version,
                started_at, completed_at, duration_ms, iteration_count, tool_call_count,
                input_tokens, output_tokens, total_tokens, cost_estimate_cny, cost_estimate_usd,
                result_decision_id, error_code, error_message, idempotency_key, rerun_reason,
                enable_thinking, reasoning_effort, resolved_model_id, experiment_group_id, experiment_arm
            ) KEY (id) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent()
        ).use { ps ->
            ps.setString(1, run.id)
            ps.setString(2, run.symbol)
            ps.setString(3, run.stockName)
            ps.setString(4, run.tradeDate)
            ps.setString(5, run.portfolioId)
            ps.setString(6, run.triggerType.name)
            ps.setString(7, run.status.name)
            ps.setString(8, run.agentId)
            ps.setString(9, run.modelId)
            ps.setString(10, run.promptVersion)
            ps.setString(11, run.toolSchemaVersion)
            ps.setString(12, run.strategyVersion)
            ps.setString(13, run.startedAt)
            ps.setString(14, run.completedAt)
            ps.setLong(15, run.durationMs)
            ps.setInt(16, run.iterationCount)
            ps.setInt(17, run.toolCallCount)
            ps.setInt(18, run.inputTokens)
            ps.setInt(19, run.outputTokens)
            ps.setInt(20, run.totalTokens)
            ps.setDouble(21, run.costEstimateCny)
            ps.setDouble(22, run.costEstimateUsd)
            ps.setString(23, run.resultDecisionId)
            ps.setString(24, run.errorCode)
            ps.setString(25, run.errorMessage)
            ps.setString(26, run.idempotencyKey)
            ps.setString(27, run.rerunReason)
            if (run.enableThinking != null) ps.setInt(28, if (run.enableThinking) 1 else 0) else ps.setNull(28, java.sql.Types.INTEGER)
            ps.setString(29, run.reasoningEffort)
            ps.setString(30, run.resolvedModelId)
            ps.setString(31, run.experimentGroupId)
            ps.setString(32, run.experimentArm)
            ps.executeUpdate()
        }
        Unit
    }

    override fun getRun(runId: String): AnalysisRunRecord? = withConnection { conn ->
        conn.prepareStatement("SELECT * FROM analysis_runs WHERE id = ? LIMIT 1").use { ps ->
            ps.setString(1, runId)
            ps.executeQuery().use { rs -> if (rs.next()) rs.toRun() else null }
        }
    }

    override fun findCompletedRunByIdempotencyKey(key: String): AnalysisRunRecord? = withConnection { conn ->
        conn.prepareStatement(
            "SELECT * FROM analysis_runs WHERE idempotency_key = ? AND status = 'COMPLETED' ORDER BY started_at DESC LIMIT 1"
        ).use { ps ->
            ps.setString(1, key)
            ps.executeQuery().use { rs -> if (rs.next()) rs.toRun() else null }
        }
    }

    override fun appendToolTrace(trace: AgentToolTraceRecord) = withConnection { conn ->
        conn.prepareStatement(
            """
            MERGE INTO agent_tool_traces (
                id, analysis_run_id, sequence, tool_name, input_summary_json, output_summary_json,
                status, started_at, completed_at, duration_ms, error_code, data_as_of, data_source
            ) KEY (id) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent()
        ).use { ps ->
            ps.setString(1, trace.id)
            ps.setString(2, trace.analysisRunId)
            ps.setInt(3, trace.sequence)
            ps.setString(4, trace.toolName)
            ps.setString(5, trace.inputSummaryJson)
            ps.setString(6, trace.outputSummaryJson)
            ps.setString(7, trace.status.name)
            ps.setString(8, trace.startedAt)
            ps.setString(9, trace.completedAt)
            ps.setLong(10, trace.durationMs)
            ps.setString(11, trace.errorCode)
            ps.setString(12, trace.dataAsOf)
            ps.setString(13, trace.dataSource)
            ps.executeUpdate()
        }
        Unit
    }

    override fun listToolTraces(runId: String): List<AgentToolTraceRecord> = withConnection { conn ->
        val list = mutableListOf<AgentToolTraceRecord>()
        conn.prepareStatement("SELECT * FROM agent_tool_traces WHERE analysis_run_id = ? ORDER BY sequence ASC").use { ps ->
            ps.setString(1, runId)
            ps.executeQuery().use { rs ->
                while (rs.next()) list += rs.toTrace()
            }
        }
        list
    }

    override fun saveInputSnapshot(snapshot: DecisionInputSnapshotRecord) = withConnection { conn ->
        conn.prepareStatement(
            """
            MERGE INTO decision_input_snapshots (
                id, analysis_run_id, symbol, trade_date, data_as_of, fetched_at,
                raw_market_snapshot_json, daily_bars_range, indicator_snapshot_json,
                benchmark_snapshot_json, data_sources_used_json, unavailable_sources_json,
                data_quality_json, created_at
            ) KEY (id) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent()
        ).use { ps ->
            ps.setString(1, snapshot.id)
            ps.setString(2, snapshot.analysisRunId)
            ps.setString(3, snapshot.symbol)
            ps.setString(4, snapshot.tradeDate)
            ps.setString(5, snapshot.dataAsOf)
            ps.setString(6, snapshot.fetchedAt)
            ps.setString(7, snapshot.rawMarketSnapshotJson)
            ps.setString(8, snapshot.dailyBarsRange)
            ps.setString(9, snapshot.indicatorSnapshotJson)
            ps.setString(10, snapshot.benchmarkSnapshotJson)
            ps.setString(11, json.encodeToString(snapshot.dataSourcesUsed))
            ps.setString(12, json.encodeToString(snapshot.unavailableSources))
            ps.setString(13, snapshot.dataQualityJson)
            ps.setString(14, snapshot.createdAt)
            ps.executeUpdate()
        }
        Unit
    }

    override fun getInputSnapshot(snapshotId: String): DecisionInputSnapshotRecord? = withConnection { conn ->
        conn.prepareStatement("SELECT * FROM decision_input_snapshots WHERE id = ? LIMIT 1").use { ps ->
            ps.setString(1, snapshotId)
            ps.executeQuery().use { rs -> if (rs.next()) rs.toSnapshot() else null }
        }
    }

    override fun saveDecisionAsLatestForDate(decision: StockDecisionRecord) = withConnection { conn ->
        conn.autoCommit = false
        try {
            val isShadowExperiment = !decision.experimentGroupId.isNullOrBlank()
            // 影子实验决策绝不覆盖生产自选股的 is_latest_for_date，保证与生产界面 100% 隔离
            if (!isShadowExperiment) {
                conn.prepareStatement(
                    "UPDATE stock_decisions SET is_latest_for_date = 0 WHERE symbol = ? AND decision_date = ? AND (experiment_group_id IS NULL OR experiment_group_id = '')"
                ).use { ps ->
                    ps.setString(1, decision.symbol)
                    ps.setString(2, decision.decisionDate)
                    ps.executeUpdate()
                }
            }
            conn.prepareStatement(
                """
                MERGE INTO stock_decisions (
                    id, analysis_run_id, portfolio_id, symbol, stock_name, decision_date, generated_at,
                    generated_epoch_ms, data_as_of, action, summary, reference_price,
                    horizon_min_days, horizon_max_days, entry_plan_json, invalidation_conditions_json,
                    risk_factors_json, suggested_max_position_ratio, supporting_evidence_json,
                    contradicting_evidence_json, data_sufficiency, missing_data_json, limitations_json,
                    data_status, confidence_label, confidence_explanation, model_id, prompt_version,
                    indicator_version, tool_schema_version, strategy_version, trading_rule_version,
                    input_snapshot_id, raw_output_json, validation_status, error_message, trigger_type,
                    is_latest_for_date, rerun_reason, entered_simulation_flow, tool_trace_ids_json,
                    data_sources_used_json, unavailable_sources_json, analysis_scope, completion_status,
                    enable_thinking, reasoning_effort, resolved_model_id, experiment_group_id, experiment_arm
                ) KEY (id) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                """.trimIndent()
            ).use { ps ->
                ps.setString(1, decision.id)
                ps.setString(2, decision.analysisRunId)
                ps.setString(3, decision.portfolioId)
                ps.setString(4, decision.symbol)
                ps.setString(5, decision.stockName)
                ps.setString(6, decision.decisionDate)
                ps.setString(7, decision.generatedAt)
                ps.setLong(8, decision.generatedEpochMs)
                ps.setString(9, decision.dataAsOf)
                ps.setString(10, decision.action.name)
                ps.setString(11, decision.summary)
                ps.setDouble(12, decision.referencePrice)
                ps.setInt(13, decision.horizonMinDays)
                ps.setInt(14, decision.horizonMaxDays)
                ps.setString(15, json.encodeToString(decision.entryPlan))
                ps.setString(16, json.encodeToString(decision.invalidationConditions))
                ps.setString(17, json.encodeToString(decision.riskFactors))
                ps.setDouble(18, decision.suggestedMaxPositionRatio)
                ps.setString(19, json.encodeToString(decision.supportingEvidence))
                ps.setString(20, json.encodeToString(decision.contradictingEvidence))
                ps.setString(21, decision.dataSufficiency.name)
                ps.setString(22, json.encodeToString(decision.missingData))
                ps.setString(23, json.encodeToString(decision.limitations))
                ps.setString(24, decision.dataStatus.name)
                ps.setString(25, decision.confidenceLabel.name)
                ps.setString(26, decision.confidenceExplanation)
                ps.setString(27, decision.modelId)
                ps.setString(28, decision.promptVersion)
                ps.setString(29, decision.indicatorVersion)
                ps.setString(30, decision.toolSchemaVersion)
                ps.setString(31, decision.strategyVersion)
                ps.setString(32, decision.tradingRuleVersion)
                ps.setString(33, decision.inputSnapshotId)
                ps.setString(34, decision.rawOutputJson)
                ps.setString(35, decision.validationStatus.name)
                ps.setString(36, decision.errorMessage)
                ps.setString(37, decision.triggerType.name)
                ps.setInt(38, if (isShadowExperiment) 0 else 1)
                ps.setString(39, decision.rerunReason)
                ps.setInt(40, if (decision.enteredSimulationFlow) 1 else 0)
                ps.setString(41, json.encodeToString(decision.toolTraceIds))
                ps.setString(42, json.encodeToString(decision.dataSourcesUsed))
                ps.setString(43, json.encodeToString(decision.unavailableSources))
                ps.setString(44, decision.analysisScope)
                ps.setString(45, decision.completionStatus)
                if (decision.enableThinking != null) ps.setInt(46, if (decision.enableThinking) 1 else 0) else ps.setNull(46, java.sql.Types.INTEGER)
                ps.setString(47, decision.reasoningEffort)
                ps.setString(48, decision.resolvedModelId)
                ps.setString(49, decision.experimentGroupId)
                ps.setString(50, decision.experimentArm)
                ps.executeUpdate()
            }
            conn.commit()
        } catch (e: Exception) {
            conn.rollback()
            throw e
        } finally {
            conn.autoCommit = true
        }
    }

    override fun getDecision(decisionId: String): StockDecisionRecord? = withConnection { conn ->
        conn.prepareStatement("SELECT * FROM stock_decisions WHERE id = ? LIMIT 1").use { ps ->
            ps.setString(1, decisionId)
            ps.executeQuery().use { rs -> if (rs.next()) rs.toDecision() else null }
        }
    }

    override fun listDecisionsForSymbol(symbol: String, limit: Int): List<StockDecisionRecord> = withConnection { conn ->
        val list = mutableListOf<StockDecisionRecord>()
        conn.prepareStatement(
            "SELECT * FROM stock_decisions WHERE symbol = ? AND (experiment_group_id IS NULL OR experiment_group_id = '') ORDER BY decision_date DESC, generated_epoch_ms DESC LIMIT ?"
        ).use { ps ->
            ps.setString(1, symbol)
            ps.setInt(2, limit.coerceIn(1, 100))
            ps.executeQuery().use { rs ->
                while (rs.next()) list += rs.toDecision()
            }
        }
        list
    }

    override fun listDecisionsForPortfolio(portfolioId: String, limit: Int): List<StockDecisionRecord> = withConnection { conn ->
        val list = mutableListOf<StockDecisionRecord>()
        conn.prepareStatement(
            "SELECT * FROM stock_decisions WHERE portfolio_id = ? ORDER BY decision_date DESC, generated_epoch_ms DESC LIMIT ?"
        ).use { ps ->
            ps.setString(1, portfolioId)
            ps.setInt(2, limit.coerceIn(1, 1000))
            ps.executeQuery().use { rs ->
                while (rs.next()) list += rs.toDecision()
            }
        }
        list
    }

    override fun listRunsForPortfolio(portfolioId: String, limit: Int): List<AnalysisRunRecord> = withConnection { conn ->
        val list = mutableListOf<AnalysisRunRecord>()
        conn.prepareStatement(
            "SELECT * FROM analysis_runs WHERE portfolio_id = ? ORDER BY started_at DESC LIMIT ?"
        ).use { ps ->
            ps.setString(1, portfolioId)
            ps.setInt(2, limit.coerceIn(1, 1000))
            ps.executeQuery().use { rs ->
                while (rs.next()) list += rs.toRun()
            }
        }
        list
    }

    override fun listLatestDecisionsBySymbol(): Map<String, StockDecisionRecord> = withConnection { conn ->
        val map = LinkedHashMap<String, StockDecisionRecord>()
        conn.prepareStatement(
            "SELECT * FROM stock_decisions WHERE is_latest_for_date = 1 AND (experiment_group_id IS NULL OR experiment_group_id = '') ORDER BY decision_date DESC, generated_epoch_ms DESC"
        ).use { ps ->
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    val d = rs.toDecision()
                    if (!map.containsKey(d.symbol)) map[d.symbol] = d
                }
            }
        }
        map
    }

    override fun listRecentDecisions(limit: Int): List<StockDecisionRecord> = withConnection { conn ->
        val list = mutableListOf<StockDecisionRecord>()
        conn.prepareStatement(
            "SELECT * FROM stock_decisions ORDER BY decision_date DESC, generated_epoch_ms DESC LIMIT ?"
        ).use { ps ->
            ps.setInt(1, limit.coerceIn(1, 500))
            ps.executeQuery().use { rs ->
                while (rs.next()) list += rs.toDecision()
            }
        }
        list
    }

    override fun markDecisionEnteredSimulation(decisionId: String, portfolioId: String) = withConnection { conn ->
        conn.prepareStatement(
            "UPDATE stock_decisions SET entered_simulation_flow = 1, portfolio_id = ? WHERE id = ?"
        ).use { ps ->
            ps.setString(1, portfolioId)
            ps.setString(2, decisionId)
            ps.executeUpdate()
        }
        Unit
    }

    private fun ResultSet.toRun(): AnalysisRunRecord = AnalysisRunRecord(
        id = getString("id"),
        symbol = getString("symbol"),
        stockName = getString("stock_name"),
        tradeDate = getString("trade_date"),
        portfolioId = getString("portfolio_id"),
        triggerType = AnalysisTriggerType.entries.firstOrNull { it.name == getString("trigger_type") }
            ?: AnalysisTriggerType.USER_MANUAL,
        status = AnalysisRunStatus.entries.firstOrNull { it.name == getString("status") }
            ?: AnalysisRunStatus.FAILED,
        agentId = getString("agent_id"),
        modelId = getString("model_id"),
        promptVersion = getString("prompt_version"),
        toolSchemaVersion = getString("tool_schema_version"),
        strategyVersion = getString("strategy_version"),
        startedAt = getString("started_at"),
        completedAt = getString("completed_at"),
        durationMs = getLong("duration_ms"),
        iterationCount = getInt("iteration_count"),
        toolCallCount = getInt("tool_call_count"),
        inputTokens = getInt("input_tokens"),
        outputTokens = getInt("output_tokens"),
        totalTokens = getInt("total_tokens"),
        costEstimateCny = getDouble("cost_estimate_cny"),
        costEstimateUsd = runCatching { getDouble("cost_estimate_usd") }.getOrDefault(0.0),
        resultDecisionId = getString("result_decision_id"),
        errorCode = getString("error_code"),
        errorMessage = getString("error_message"),
        idempotencyKey = getString("idempotency_key"),
        rerunReason = getString("rerun_reason"),
        enableThinking = runCatching { getObject("enable_thinking")?.let { (it as Number).toInt() == 1 } }.getOrNull(),
        reasoningEffort = runCatching { getString("reasoning_effort") }.getOrNull(),
        resolvedModelId = runCatching { getString("resolved_model_id") }.getOrNull(),
        experimentGroupId = runCatching { getString("experiment_group_id") }.getOrNull(),
        experimentArm = runCatching { getString("experiment_arm") }.getOrNull()
    )

    private fun ResultSet.toTrace(): AgentToolTraceRecord = AgentToolTraceRecord(
        id = getString("id"),
        analysisRunId = getString("analysis_run_id"),
        sequence = getInt("sequence"),
        toolName = getString("tool_name"),
        inputSummaryJson = getString("input_summary_json"),
        outputSummaryJson = getString("output_summary_json"),
        status = ToolTraceStatus.entries.firstOrNull { it.name == getString("status") } ?: ToolTraceStatus.FAILED,
        startedAt = getString("started_at"),
        completedAt = getString("completed_at"),
        durationMs = getLong("duration_ms"),
        errorCode = getString("error_code"),
        dataAsOf = getString("data_as_of"),
        dataSource = getString("data_source")
    )

    private fun ResultSet.toSnapshot(): DecisionInputSnapshotRecord = DecisionInputSnapshotRecord(
        id = getString("id"),
        analysisRunId = getString("analysis_run_id"),
        symbol = getString("symbol"),
        tradeDate = getString("trade_date"),
        dataAsOf = getString("data_as_of"),
        fetchedAt = getString("fetched_at"),
        rawMarketSnapshotJson = getString("raw_market_snapshot_json"),
        dailyBarsRange = getString("daily_bars_range"),
        indicatorSnapshotJson = getString("indicator_snapshot_json"),
        benchmarkSnapshotJson = getString("benchmark_snapshot_json"),
        dataSourcesUsed = decodeList(getString("data_sources_used_json")),
        unavailableSources = decodeList(getString("unavailable_sources_json")),
        dataQualityJson = getString("data_quality_json"),
        createdAt = getString("created_at")
    )

    private fun ResultSet.toDecision(): StockDecisionRecord = StockDecisionRecord(
        id = getString("id"),
        analysisRunId = getString("analysis_run_id"),
        portfolioId = getString("portfolio_id"),
        symbol = getString("symbol"),
        stockName = getString("stock_name"),
        decisionDate = getString("decision_date"),
        generatedAt = getString("generated_at"),
        generatedEpochMs = getLong("generated_epoch_ms"),
        dataAsOf = getString("data_as_of"),
        action = DecisionAction.entries.firstOrNull { it.name == getString("action") } ?: DecisionAction.INSUFFICIENT_DATA,
        summary = getString("summary"),
        referencePrice = getDouble("reference_price"),
        horizonMinDays = getInt("horizon_min_days"),
        horizonMaxDays = getInt("horizon_max_days"),
        entryPlan = runCatching { json.decodeFromString<DecisionEntryPlan>(getString("entry_plan_json")) }
            .getOrDefault(DecisionEntryPlan()),
        invalidationConditions = decodeList(getString("invalidation_conditions_json")),
        riskFactors = decodeList(getString("risk_factors_json")),
        suggestedMaxPositionRatio = getDouble("suggested_max_position_ratio"),
        supportingEvidence = decodeList(getString("supporting_evidence_json")),
        contradictingEvidence = decodeList(getString("contradicting_evidence_json")),
        dataSufficiency = DataSufficiency.entries.firstOrNull { it.name == getString("data_sufficiency") }
            ?: DataSufficiency.INSUFFICIENT,
        missingData = decodeList(getString("missing_data_json")),
        limitations = decodeList(getString("limitations_json")),
        dataStatus = DataQualityStatus.entries.firstOrNull { it.name == getString("data_status") }
            ?: DataQualityStatus.ABNORMAL,
        confidenceLabel = ConfidenceLabel.entries.firstOrNull { it.name == getString("confidence_label") }
            ?: ConfidenceLabel.LOW,
        confidenceExplanation = getString("confidence_explanation"),
        modelId = getString("model_id"),
        promptVersion = getString("prompt_version"),
        indicatorVersion = getString("indicator_version"),
        toolSchemaVersion = getString("tool_schema_version"),
        strategyVersion = getString("strategy_version"),
        tradingRuleVersion = getString("trading_rule_version"),
        inputSnapshotId = getString("input_snapshot_id"),
        rawOutputJson = getString("raw_output_json"),
        validationStatus = DecisionValidationStatus.entries.firstOrNull { it.name == getString("validation_status") }
            ?: DecisionValidationStatus.INVALID_FORMAT,
        errorMessage = getString("error_message"),
        triggerType = AnalysisTriggerType.entries.firstOrNull { it.name == getString("trigger_type") }
            ?: AnalysisTriggerType.USER_MANUAL,
        isLatestForDate = getInt("is_latest_for_date") == 1,
        rerunReason = getString("rerun_reason"),
        enteredSimulationFlow = getInt("entered_simulation_flow") == 1,
        toolTraceIds = decodeList(getString("tool_trace_ids_json")),
        dataSourcesUsed = decodeList(getString("data_sources_used_json")),
        unavailableSources = decodeList(getString("unavailable_sources_json")),
        analysisScope = getString("analysis_scope"),
        completionStatus = getString("completion_status"),
        enableThinking = runCatching { getObject("enable_thinking")?.let { (it as Number).toInt() == 1 } }.getOrNull(),
        reasoningEffort = runCatching { getString("reasoning_effort") }.getOrNull(),
        resolvedModelId = runCatching { getString("resolved_model_id") }.getOrNull(),
        experimentGroupId = runCatching { getString("experiment_group_id") }.getOrNull(),
        experimentArm = runCatching { getString("experiment_arm") }.getOrNull()
    )

    private fun decodeList(raw: String?): List<String> = if (raw.isNullOrBlank()) {
        emptyList()
    } else {
        runCatching { json.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())
    }
}
