package com.atride.asm.server.storage

import com.atride.asm.server.domain.AShareTradingCalendar
import com.atride.asm.server.domain.AnalysisBatchRecord
import com.atride.asm.server.domain.AnalysisTriggerType
import com.atride.asm.server.domain.AutonomousCycleRecord
import com.atride.asm.server.domain.BatchRunStatus
import com.atride.asm.server.domain.DataQualityStatus
import com.atride.asm.server.domain.DecisionAction
import com.atride.asm.server.domain.DecisionEvaluationRecord
import com.atride.asm.server.domain.DecisionEvaluationStatus
import com.atride.asm.server.domain.ExperimentArmConfig
import com.atride.asm.server.domain.FeeAndSlippageConfig
import com.atride.asm.server.domain.LlmProviderDialect
import com.atride.asm.server.domain.LlmProviderProfileRecord
import com.atride.asm.server.domain.OrderCancelReason
import com.atride.asm.server.domain.OrderSide
import com.atride.asm.server.domain.OrderType
import com.atride.asm.server.domain.PaperFillRecord
import com.atride.asm.server.domain.PaperOrderEventRecord
import com.atride.asm.server.domain.PaperOrderRecord
import com.atride.asm.server.domain.PaperOrderStatus
import com.atride.asm.server.domain.PaperPortfolioRecord
import com.atride.asm.server.domain.PaperPositionRecord
import com.atride.asm.server.domain.PaperRiskConfig
import com.atride.asm.server.domain.PortfolioDailySnapshotRecord
import com.atride.asm.server.domain.PortfolioMode
import com.atride.asm.server.domain.PortfolioSelfReviewRecord
import com.atride.asm.server.domain.PortfolioStatus
import com.atride.asm.server.domain.PromptProfileId
import com.atride.asm.server.domain.QuantStrategyConfig
import com.atride.asm.server.domain.StrategyHypothesisRecord
import com.atride.asm.server.domain.WatchlistStockRecord
import com.atride.asm.server.trading.AShareTradingRules
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.sql.Connection
import java.sql.ResultSet
import java.time.format.DateTimeFormatter
import java.util.UUID

/**
 * 服务端 Phase 2/3/4 嵌入式 H2 仓储（唯一事实来源 SSOT）：
 * 与 [SqliteAgentRepository] 共用同一 H2 文件和互斥锁，确保订单成交、现金变更、
 * 持仓更新、状态事件与成交记录全部在同一 ACID 数据库事务中原子落库。
 */
class PaperTradingRepository(
    private val baseRepo: SqliteAgentRepository
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val isoFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ssXXX")

    init {
        initSchema()
    }

    private fun initSchema() = baseRepo.withConnection { conn ->
        conn.createStatement().use { st ->
            st.execute(
                """
                CREATE TABLE IF NOT EXISTS server_watchlist (
                    symbol VARCHAR(32) PRIMARY KEY,
                    stock_name VARCHAR(128) NOT NULL,
                    sec_id VARCHAR(32) NOT NULL DEFAULT '',
                    market VARCHAR(32) NOT NULL DEFAULT 'A_SHARE',
                    enabled INTEGER NOT NULL DEFAULT 1,
                    updated_at VARCHAR(64) NOT NULL
                );
                """.trimIndent()
            )

            st.execute(
                """
                CREATE TABLE IF NOT EXISTS analysis_batches (
                    id VARCHAR(128) PRIMARY KEY,
                    trade_date VARCHAR(32) NOT NULL,
                    trigger_type VARCHAR(64) NOT NULL,
                    status VARCHAR(64) NOT NULL,
                    total_target_count INTEGER NOT NULL DEFAULT 0,
                    skipped_non_a_share_count INTEGER NOT NULL DEFAULT 0,
                    run_ids_json VARCHAR NOT NULL,
                    started_at VARCHAR(64) NOT NULL,
                    completed_at VARCHAR(64),
                    summary_message VARCHAR
                );
                """.trimIndent()
            )

            st.execute(
                """
                CREATE TABLE IF NOT EXISTS paper_portfolios (
                    id VARCHAR(128) PRIMARY KEY,
                    name VARCHAR(128) NOT NULL,
                    base_currency VARCHAR(16) NOT NULL DEFAULT 'CNY',
                    initial_cash DOUBLE PRECISION NOT NULL,
                    cash_balance DOUBLE PRECISION NOT NULL,
                    frozen_cash DOUBLE PRECISION NOT NULL DEFAULT 0.0,
                    position_market_value DOUBLE PRECISION NOT NULL DEFAULT 0.0,
                    total_asset DOUBLE PRECISION NOT NULL,
                    realized_pnl DOUBLE PRECISION NOT NULL DEFAULT 0.0,
                    unrealized_pnl DOUBLE PRECISION NOT NULL DEFAULT 0.0,
                    total_fees_paid DOUBLE PRECISION NOT NULL DEFAULT 0.0,
                    mode VARCHAR(32) NOT NULL,
                    status VARCHAR(32) NOT NULL,
                    prompt_profile_id VARCHAR(64) NOT NULL DEFAULT 'AUTONOMOUS_FREE',
                    custom_strategy_directive VARCHAR NOT NULL DEFAULT '',
                    risk_config_json VARCHAR NOT NULL,
                    fee_config_json VARCHAR NOT NULL,
                    trading_rule_version VARCHAR(64) NOT NULL,
                    created_at VARCHAR(64) NOT NULL,
                    updated_at VARCHAR(64) NOT NULL,
                    reset_at VARCHAR(64)
                );
                """.trimIndent()
            )
            // 兼容旧版 Termux H2 库无损迁移新增策略配置与多模型绑定列
            st.execute("ALTER TABLE paper_portfolios ADD COLUMN IF NOT EXISTS prompt_profile_id VARCHAR(64) NOT NULL DEFAULT 'AUTONOMOUS_FREE';")
            st.execute("ALTER TABLE paper_portfolios ADD COLUMN IF NOT EXISTS custom_strategy_directive VARCHAR NOT NULL DEFAULT '';")
            st.execute("ALTER TABLE paper_portfolios ADD COLUMN IF NOT EXISTS llm_profile_id VARCHAR(128);")
            st.execute("ALTER TABLE paper_portfolios ADD COLUMN IF NOT EXISTS quant_config_json VARCHAR;")
            st.execute("ALTER TABLE paper_portfolios ADD COLUMN IF NOT EXISTS is_experiment_shadow INTEGER NOT NULL DEFAULT 0;")
            st.execute("ALTER TABLE paper_portfolios ADD COLUMN IF NOT EXISTS experiment_group_id VARCHAR(128);")
            st.execute("ALTER TABLE paper_portfolios ADD COLUMN IF NOT EXISTS experiment_config_json VARCHAR;")
            st.execute("CREATE INDEX IF NOT EXISTS idx_portfolios_experiment ON paper_portfolios (is_experiment_shadow, experiment_group_id, status);")

            st.execute(
                """
                CREATE TABLE IF NOT EXISTS llm_provider_profiles (
                    id VARCHAR(128) PRIMARY KEY,
                    name VARCHAR(128) NOT NULL,
                    dialect VARCHAR(64) NOT NULL DEFAULT 'DEEPSEEK',
                    base_url VARCHAR(512) NOT NULL,
                    api_key VARCHAR(512) NOT NULL DEFAULT '',
                    model_id VARCHAR(128) NOT NULL,
                    enable_thinking INTEGER NOT NULL DEFAULT 1,
                    reasoning_effort VARCHAR(32) NOT NULL DEFAULT 'high',
                    is_default INTEGER NOT NULL DEFAULT 0,
                    updated_at VARCHAR(64) NOT NULL
                );
                """.trimIndent()
            )

            st.execute(
                """
                CREATE TABLE IF NOT EXISTS paper_positions (
                    id VARCHAR(128) PRIMARY KEY,
                    portfolio_id VARCHAR(128) NOT NULL,
                    symbol VARCHAR(32) NOT NULL,
                    stock_name VARCHAR(128) NOT NULL,
                    sec_id VARCHAR(32) NOT NULL DEFAULT '',
                    quantity INTEGER NOT NULL,
                    available_quantity INTEGER NOT NULL,
                    average_cost DOUBLE PRECISION NOT NULL,
                    total_cost DOUBLE PRECISION NOT NULL,
                    market_price DOUBLE PRECISION NOT NULL,
                    market_value DOUBLE PRECISION NOT NULL,
                    realized_pnl DOUBLE PRECISION NOT NULL DEFAULT 0.0,
                    unrealized_pnl DOUBLE PRECISION NOT NULL DEFAULT 0.0,
                    unrealized_pnl_pct DOUBLE PRECISION NOT NULL DEFAULT 0.0,
                    weight_ratio DOUBLE PRECISION NOT NULL DEFAULT 0.0,
                    last_buy_trade_date VARCHAR(32) NOT NULL DEFAULT '',
                    price_data_status VARCHAR(32) NOT NULL DEFAULT 'NORMAL',
                    last_price_date VARCHAR(32) NOT NULL DEFAULT '',
                    latest_ai_action VARCHAR(32),
                    latest_ai_decision_date VARCHAR(32),
                    opened_at VARCHAR(64) NOT NULL,
                    updated_at VARCHAR(64) NOT NULL
                );
                """.trimIndent()
            )
            st.execute("CREATE UNIQUE INDEX IF NOT EXISTS idx_positions_portfolio_symbol ON paper_positions (portfolio_id, symbol);")

            st.execute(
                """
                CREATE TABLE IF NOT EXISTS paper_orders (
                    id VARCHAR(128) PRIMARY KEY,
                    portfolio_id VARCHAR(128) NOT NULL,
                    decision_id VARCHAR(128) NOT NULL,
                    analysis_run_id VARCHAR(128) NOT NULL DEFAULT '',
                    symbol VARCHAR(32) NOT NULL,
                    stock_name VARCHAR(128) NOT NULL,
                    side VARCHAR(16) NOT NULL,
                    order_type VARCHAR(32) NOT NULL,
                    decision_action VARCHAR(32) NOT NULL,
                    decision_date VARCHAR(32) NOT NULL,
                    effective_trade_date VARCHAR(32) NOT NULL,
                    expire_date VARCHAR(32) NOT NULL,
                    requested_quantity INTEGER NOT NULL,
                    filled_quantity INTEGER NOT NULL DEFAULT 0,
                    remaining_quantity INTEGER NOT NULL,
                    reference_price DOUBLE PRECISION NOT NULL,
                    expected_price DOUBLE PRECISION NOT NULL,
                    limit_price DOUBLE PRECISION,
                    executed_price DOUBLE PRECISION,
                    frozen_cash_amount DOUBLE PRECISION NOT NULL DEFAULT 0.0,
                    last_fill_trade_date VARCHAR(32),
                    status VARCHAR(32) NOT NULL,
                    reject_reason VARCHAR,
                    idempotency_key VARCHAR(256) NOT NULL,
                    created_at VARCHAR(64) NOT NULL,
                    updated_at VARCHAR(64) NOT NULL,
                    execution_rule_version VARCHAR(64) NOT NULL,
                    fee_config_version VARCHAR(64) NOT NULL,
                    slippage_config_version VARCHAR(64) NOT NULL,
                    model_id VARCHAR(128) NOT NULL DEFAULT '',
                    prompt_version VARCHAR(128) NOT NULL DEFAULT '',
                    strategy_version VARCHAR(128) NOT NULL DEFAULT ''
                );
                """.trimIndent()
            )
            st.execute("CREATE UNIQUE INDEX IF NOT EXISTS idx_orders_idempotency ON paper_orders (idempotency_key);")
            st.execute("CREATE INDEX IF NOT EXISTS idx_orders_portfolio_status ON paper_orders (portfolio_id, status);")
            // 兼容老版本 Termux H2 库升级：幂等补齐限价、部分成交日期、AI原限价与结构化撤单码列
            st.execute("ALTER TABLE paper_orders ADD COLUMN IF NOT EXISTS limit_price DOUBLE PRECISION;")
            st.execute("ALTER TABLE paper_orders ADD COLUMN IF NOT EXISTS last_fill_trade_date VARCHAR(32);")
            st.execute("ALTER TABLE paper_orders ADD COLUMN IF NOT EXISTS ai_requested_limit_price DOUBLE PRECISION;")
            st.execute("ALTER TABLE paper_orders ADD COLUMN IF NOT EXISTS limit_adjustment_note VARCHAR;")
            st.execute("ALTER TABLE paper_orders ADD COLUMN IF NOT EXISTS cancel_reason_code VARCHAR(64);")

            st.execute(
                """
                CREATE TABLE IF NOT EXISTS paper_order_events (
                    id VARCHAR(128) PRIMARY KEY,
                    order_id VARCHAR(128) NOT NULL,
                    from_status VARCHAR(32),
                    to_status VARCHAR(32) NOT NULL,
                    reason VARCHAR NOT NULL,
                    detail_json VARCHAR,
                    created_at VARCHAR(64) NOT NULL
                );
                """.trimIndent()
            )
            st.execute("CREATE INDEX IF NOT EXISTS idx_order_events_order ON paper_order_events (order_id, created_at);")

            st.execute(
                """
                CREATE TABLE IF NOT EXISTS paper_fills (
                    id VARCHAR(128) PRIMARY KEY,
                    order_id VARCHAR(128) NOT NULL,
                    portfolio_id VARCHAR(128) NOT NULL,
                    decision_id VARCHAR(128) NOT NULL DEFAULT '',
                    symbol VARCHAR(32) NOT NULL,
                    stock_name VARCHAR(128) NOT NULL,
                    side VARCHAR(16) NOT NULL,
                    filled_quantity INTEGER NOT NULL,
                    fill_price DOUBLE PRECISION NOT NULL,
                    gross_amount DOUBLE PRECISION NOT NULL,
                    commission DOUBLE PRECISION NOT NULL,
                    stamp_duty DOUBLE PRECISION NOT NULL,
                    transfer_fee DOUBLE PRECISION NOT NULL,
                    other_fees DOUBLE PRECISION NOT NULL DEFAULT 0.0,
                    total_fees DOUBLE PRECISION NOT NULL,
                    net_cash_change DOUBLE PRECISION NOT NULL,
                    realized_pnl_delta DOUBLE PRECISION NOT NULL DEFAULT 0.0,
                    holding_trading_days INTEGER,
                    trade_date VARCHAR(32) NOT NULL,
                    filled_at VARCHAR(64) NOT NULL,
                    market_data_snapshot_id VARCHAR(128) NOT NULL,
                    slippage_rate_used DOUBLE PRECISION NOT NULL,
                    execution_rule_version VARCHAR(64) NOT NULL,
                    fee_config_version VARCHAR(64) NOT NULL,
                    model_id VARCHAR(128) NOT NULL DEFAULT '',
                    prompt_version VARCHAR(128) NOT NULL DEFAULT '',
                    strategy_version VARCHAR(128) NOT NULL DEFAULT ''
                );
                """.trimIndent()
            )
            st.execute("CREATE INDEX IF NOT EXISTS idx_fills_portfolio_date ON paper_fills (portfolio_id, trade_date);")

            st.execute(
                """
                CREATE TABLE IF NOT EXISTS portfolio_daily_snapshots (
                    id VARCHAR(128) PRIMARY KEY,
                    portfolio_id VARCHAR(128) NOT NULL,
                    trade_date VARCHAR(32) NOT NULL,
                    cash_balance DOUBLE PRECISION NOT NULL,
                    frozen_cash DOUBLE PRECISION NOT NULL,
                    position_market_value DOUBLE PRECISION NOT NULL,
                    total_asset DOUBLE PRECISION NOT NULL,
                    daily_pnl DOUBLE PRECISION NOT NULL,
                    daily_return_pct DOUBLE PRECISION NOT NULL,
                    cumulative_pnl DOUBLE PRECISION NOT NULL,
                    cumulative_return_pct DOUBLE PRECISION NOT NULL,
                    benchmark_value DOUBLE PRECISION,
                    benchmark_return_pct DOUBLE PRECISION,
                    drawdown_pct DOUBLE PRECISION NOT NULL DEFAULT 0.0,
                    data_status VARCHAR(32) NOT NULL DEFAULT 'NORMAL',
                    data_status_note VARCHAR,
                    created_at VARCHAR(64) NOT NULL
                );
                """.trimIndent()
            )
            st.execute("CREATE UNIQUE INDEX IF NOT EXISTS idx_snapshots_portfolio_date ON portfolio_daily_snapshots (portfolio_id, trade_date);")

            st.execute(
                """
                CREATE TABLE IF NOT EXISTS decision_evaluations (
                    id VARCHAR(128) PRIMARY KEY,
                    decision_id VARCHAR(128) NOT NULL,
                    symbol VARCHAR(32) NOT NULL,
                    stock_name VARCHAR(128) NOT NULL,
                    decision_date VARCHAR(32) NOT NULL,
                    decision_action VARCHAR(32) NOT NULL,
                    model_id VARCHAR(128) NOT NULL,
                    prompt_version VARCHAR(128) NOT NULL,
                    strategy_version VARCHAR(128) NOT NULL,
                    horizon_trading_days INTEGER NOT NULL,
                    target_date VARCHAR(32) NOT NULL,
                    reference_price DOUBLE PRECISION NOT NULL,
                    evaluated_price DOUBLE PRECISION,
                    return_rate_pct DOUBLE PRECISION,
                    max_favorable_excursion_pct DOUBLE PRECISION,
                    max_adverse_excursion_pct DOUBLE PRECISION,
                    evaluation_status VARCHAR(32) NOT NULL,
                    data_as_of VARCHAR(64),
                    evaluated_at VARCHAR(64) NOT NULL
                );
                """.trimIndent()
            )
            st.execute("CREATE UNIQUE INDEX IF NOT EXISTS idx_eval_decision_horizon ON decision_evaluations (decision_id, horizon_trading_days);")
            st.execute("ALTER TABLE decision_evaluations ADD COLUMN IF NOT EXISTS portfolio_id VARCHAR(128);")
            st.execute("CREATE INDEX IF NOT EXISTS idx_eval_portfolio_date ON decision_evaluations (portfolio_id, decision_date, horizon_trading_days);")
            // 幂等回填历史 decision_evaluations.portfolio_id，根除跨账户决策评估串台污染
            st.execute(
                """
                UPDATE decision_evaluations e
                SET portfolio_id = COALESCE(
                    (SELECT d.portfolio_id FROM stock_decisions d WHERE d.id = e.decision_id),
                    (SELECT r.portfolio_id FROM analysis_runs r
                     INNER JOIN stock_decisions d2 ON d2.analysis_run_id = r.id
                     WHERE d2.id = e.decision_id)
                )
                WHERE e.portfolio_id IS NULL OR e.portfolio_id = '';
                """.trimIndent()
            )

            st.execute(
                """
                CREATE TABLE IF NOT EXISTS autonomous_cycles (
                    id VARCHAR(128) PRIMARY KEY,
                    portfolio_id VARCHAR(128) NOT NULL,
                    trade_date VARCHAR(32) NOT NULL,
                    status VARCHAR(32) NOT NULL,
                    started_at VARCHAR(64) NOT NULL,
                    payload_json VARCHAR NOT NULL
                );
                """.trimIndent()
            )
            st.execute("CREATE INDEX IF NOT EXISTS idx_auto_cycles_pf_time ON autonomous_cycles (portfolio_id, started_at);")

            st.execute(
                """
                CREATE TABLE IF NOT EXISTS strategy_hypotheses (
                    id VARCHAR(128) PRIMARY KEY,
                    portfolio_id VARCHAR(128) NOT NULL,
                    cycle_id VARCHAR(128) NOT NULL DEFAULT '',
                    trade_date VARCHAR(32) NOT NULL,
                    observation VARCHAR NOT NULL,
                    hypothesis VARCHAR NOT NULL,
                    expected_validation_signal VARCHAR NOT NULL DEFAULT '',
                    model_id VARCHAR(128) NOT NULL DEFAULT '',
                    prompt_version VARCHAR(128) NOT NULL DEFAULT '',
                    created_at VARCHAR(64) NOT NULL
                );
                """.trimIndent()
            )
            st.execute("CREATE INDEX IF NOT EXISTS idx_hypotheses_pf_time ON strategy_hypotheses (portfolio_id, created_at);")

            st.execute(
                """
                CREATE TABLE IF NOT EXISTS portfolio_self_reviews (
                    id VARCHAR(128) PRIMARY KEY,
                    portfolio_id VARCHAR(128) NOT NULL,
                    trade_date VARCHAR(32) NOT NULL,
                    trigger_source VARCHAR(32) NOT NULL,
                    created_at VARCHAR(64) NOT NULL,
                    payload_json VARCHAR NOT NULL
                );
                """.trimIndent()
            )
            st.execute("CREATE INDEX IF NOT EXISTS idx_self_reviews_pf_time ON portfolio_self_reviews (portfolio_id, created_at);")

            st.execute(
                """
                CREATE TABLE IF NOT EXISTS server_kv_store (
                    k VARCHAR(128) PRIMARY KEY,
                    v VARCHAR NOT NULL,
                    updated_at VARCHAR(64) NOT NULL
                );
                """.trimIndent()
            )
        }

        // 幂等升级：将老版默认 20%/90%/10%/5只 人为仓位限制的活跃账户平滑放宽为「纯资金与交易规则边界」
        baseRepo.withTransaction { conn ->
            val oldPortfolios = mutableListOf<Pair<String, PaperRiskConfig>>()
            conn.prepareStatement("SELECT id, risk_config_json FROM paper_portfolios WHERE status = 'ACTIVE'").use { ps ->
                ps.executeQuery().use { rs ->
                    while (rs.next()) {
                        val id = rs.getString("id")
                        val raw = rs.getString("risk_config_json")
                        val cfg = runCatching { json.decodeFromString<PaperRiskConfig>(raw) }.getOrNull() ?: continue
                        if (cfg.configVersion == "RISK_V1_2026_12" &&
                            cfg.maxSingleStockRatio == 0.20 &&
                            cfg.maxTotalPositionRatio == 0.90 &&
                            cfg.minCashReserveRatio == 0.10 &&
                            cfg.maxHoldingCount == 5
                        ) {
                            oldPortfolios += id to PaperRiskConfig()
                        }
                    }
                }
            }
            if (oldPortfolios.isNotEmpty()) {
                conn.prepareStatement("UPDATE paper_portfolios SET risk_config_json = ? WHERE id = ?").use { ps ->
                    for ((id, newCfg) in oldPortfolios) {
                        ps.setString(1, json.encodeToString(newCfg))
                        ps.setString(2, id)
                        ps.executeUpdate()
                    }
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // Server KV Store (调度幂等检查点 & 同步运行期 LLM 配置)
    // -------------------------------------------------------------------------

    fun setKv(
        key: String,
        value: String,
        nowIso: String = AShareTradingCalendar.nowShanghai().format(isoFmt)
    ) = baseRepo.withConnection { conn ->
        conn.prepareStatement(
            "MERGE INTO server_kv_store (k, v, updated_at) KEY (k) VALUES (?, ?, ?)"
        ).use { ps ->
            ps.setString(1, key)
            ps.setString(2, value)
            ps.setString(3, nowIso)
            ps.executeUpdate()
        }
    }

    fun getKv(key: String): String? = baseRepo.withConnection { conn ->
        conn.prepareStatement("SELECT v FROM server_kv_store WHERE k = ? LIMIT 1").use { ps ->
            ps.setString(1, key)
            ps.executeQuery().use { rs ->
                if (rs.next()) rs.getString("v") else null
            }
        }
    }

    // -------------------------------------------------------------------------
    // Watchlist & Batches
    // -------------------------------------------------------------------------

    fun replaceWatchlist(stocks: List<WatchlistStockRecord>, nowIso: String): List<WatchlistStockRecord> =
        baseRepo.withTransaction { conn ->
            conn.createStatement().use { it.execute("DELETE FROM server_watchlist") }
            val normalized = stocks.distinctBy { it.symbol.trim() }.map {
                it.copy(
                    symbol = it.symbol.trim(),
                    stockName = it.stockName.trim().ifBlank { it.symbol.trim() },
                    secId = it.secId.trim(),
                    updatedAt = nowIso
                )
            }
            conn.prepareStatement(
                """
                MERGE INTO server_watchlist (symbol, stock_name, sec_id, market, enabled, updated_at)
                KEY (symbol) VALUES (?, ?, ?, ?, ?, ?)
                """.trimIndent()
            ).use { ps ->
                for (item in normalized) {
                    ps.setString(1, item.symbol)
                    ps.setString(2, item.stockName)
                    ps.setString(3, item.secId)
                    ps.setString(4, item.market)
                    ps.setInt(5, if (item.enabled) 1 else 0)
                    ps.setString(6, item.updatedAt)
                    ps.executeUpdate()
                }
            }
            normalized
        }

    fun listWatchlist(): List<WatchlistStockRecord> = baseRepo.withConnection { conn ->
        val list = mutableListOf<WatchlistStockRecord>()
        conn.prepareStatement("SELECT * FROM server_watchlist WHERE enabled = 1 ORDER BY symbol ASC").use { ps ->
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    list += WatchlistStockRecord(
                        symbol = rs.getString("symbol"),
                        stockName = rs.getString("stock_name"),
                        secId = rs.getString("sec_id"),
                        market = rs.getString("market"),
                        enabled = rs.getInt("enabled") == 1,
                        updatedAt = rs.getString("updated_at")
                    )
                }
            }
        }
        list
    }

    fun saveBatch(batch: AnalysisBatchRecord) = baseRepo.withConnection { conn ->
        conn.prepareStatement(
            """
            MERGE INTO analysis_batches (
                id, trade_date, trigger_type, status, total_target_count, skipped_non_a_share_count,
                run_ids_json, started_at, completed_at, summary_message
            ) KEY (id) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent()
        ).use { ps ->
            ps.setString(1, batch.id)
            ps.setString(2, batch.tradeDate)
            ps.setString(3, batch.triggerType.name)
            ps.setString(4, batch.status.name)
            ps.setInt(5, batch.totalTargetCount)
            ps.setInt(6, batch.skippedNonAShareCount)
            ps.setString(7, json.encodeToString(batch.runIds))
            ps.setString(8, batch.startedAt)
            ps.setString(9, batch.completedAt)
            ps.setString(10, batch.summaryMessage)
            ps.executeUpdate()
        }
        Unit
    }

    fun getBatch(batchId: String): AnalysisBatchRecord? = baseRepo.withConnection { conn ->
        conn.prepareStatement("SELECT * FROM analysis_batches WHERE id = ? LIMIT 1").use { ps ->
            ps.setString(1, batchId)
            ps.executeQuery().use { rs ->
                if (!rs.next()) return@withConnection null
                AnalysisBatchRecord(
                    id = rs.getString("id"),
                    tradeDate = rs.getString("trade_date"),
                    triggerType = AnalysisTriggerType.entries.firstOrNull { it.name == rs.getString("trigger_type") }
                        ?: AnalysisTriggerType.DAILY_AUTO,
                    status = BatchRunStatus.entries.firstOrNull { it.name == rs.getString("status") }
                        ?: BatchRunStatus.RUNNING,
                    totalTargetCount = rs.getInt("total_target_count"),
                    skippedNonAShareCount = rs.getInt("skipped_non_a_share_count"),
                    runIds = runCatching { json.decodeFromString<List<String>>(rs.getString("run_ids_json")) }
                        .getOrDefault(emptyList()),
                    startedAt = rs.getString("started_at"),
                    completedAt = rs.getString("completed_at"),
                    summaryMessage = rs.getString("summary_message")
                )
            }
        }
    }

    // -------------------------------------------------------------------------
    // Portfolios
    // -------------------------------------------------------------------------

    fun getOrCreateActivePortfolio(
        defaultInitialCash: Double = 50_000.0,
        nowIso: String = AShareTradingCalendar.nowShanghai().format(isoFmt)
    ): PaperPortfolioRecord = baseRepo.withTransaction { conn ->
        findActivePortfolioConn(conn)?.let { return@withTransaction it }
        val fresh = PaperPortfolioRecord(
            id = "pf_${UUID.randomUUID().toString().take(8)}",
            name = "AI 模拟账户（默认 5 万元）",
            initialCash = AShareTradingRules.round2(defaultInitialCash),
            cashBalance = AShareTradingRules.round2(defaultInitialCash),
            frozenCash = 0.0,
            positionMarketValue = 0.0,
            totalAsset = AShareTradingRules.round2(defaultInitialCash),
            mode = PortfolioMode.AUTO_SIMULATION,
            status = PortfolioStatus.ACTIVE,
            riskConfig = PaperRiskConfig(),
            feeConfig = FeeAndSlippageConfig(),
            tradingRuleVersion = AShareTradingRules.RULE_VERSION,
            createdAt = nowIso,
            updatedAt = nowIso
        )
        upsertPortfolioConn(conn, fresh)
        fresh
    }

    fun listActivePortfolios(includeExperiments: Boolean = false): List<PaperPortfolioRecord> = baseRepo.withConnection { conn ->
        val list = mutableListOf<PaperPortfolioRecord>()
        val sql = if (includeExperiments) {
            "SELECT * FROM paper_portfolios WHERE status = 'ACTIVE' ORDER BY is_experiment_shadow ASC, created_at ASC"
        } else {
            "SELECT * FROM paper_portfolios WHERE status = 'ACTIVE' AND is_experiment_shadow = 0 ORDER BY created_at ASC"
        }
        conn.prepareStatement(sql).use { ps ->
            ps.executeQuery().use { rs -> while (rs.next()) list += rs.toPortfolio() }
        }
        list
    }

    fun listExperimentPortfolios(groupId: String? = null, activeOnly: Boolean = true): List<PaperPortfolioRecord> =
        baseRepo.withConnection { conn ->
            val list = mutableListOf<PaperPortfolioRecord>()
            val sql = buildString {
                append("SELECT * FROM paper_portfolios WHERE is_experiment_shadow = 1")
                if (activeOnly) append(" AND status = 'ACTIVE'")
                if (!groupId.isNullOrBlank()) append(" AND experiment_group_id = ?")
                append(" ORDER BY created_at ASC")
            }
            conn.prepareStatement(sql).use { ps ->
                if (!groupId.isNullOrBlank()) ps.setString(1, groupId.trim())
                ps.executeQuery().use { rs -> while (rs.next()) list += rs.toPortfolio() }
            }
            list
        }

    fun listExperimentGroupIds(activeOnly: Boolean = true): List<String> = baseRepo.withConnection { conn ->
        val list = mutableListOf<String>()
        val sql = if (activeOnly) {
            "SELECT DISTINCT experiment_group_id FROM paper_portfolios WHERE is_experiment_shadow = 1 AND status = 'ACTIVE' AND experiment_group_id IS NOT NULL ORDER BY experiment_group_id DESC"
        } else {
            "SELECT DISTINCT experiment_group_id FROM paper_portfolios WHERE is_experiment_shadow = 1 AND experiment_group_id IS NOT NULL ORDER BY experiment_group_id DESC"
        }
        conn.prepareStatement(sql).use { ps ->
            ps.executeQuery().use { rs ->
                while (rs.next()) rs.getString(1)?.takeIf { it.isNotBlank() }?.let { list += it }
            }
        }
        list
    }

    fun createPortfolio(
        name: String,
        initialCash: Double = 50_000.0,
        promptProfileId: PromptProfileId = PromptProfileId.AUTONOMOUS_FREE,
        customStrategyDirective: String = "",
        llmProfileId: String? = null,
        quantConfig: QuantStrategyConfig? = null,
        mode: PortfolioMode = PortfolioMode.AUTO_SIMULATION,
        riskConfig: PaperRiskConfig = PaperRiskConfig(),
        feeConfig: FeeAndSlippageConfig = FeeAndSlippageConfig(),
        isExperimentShadow: Boolean = false,
        experimentGroupId: String? = null,
        experimentConfig: ExperimentArmConfig? = null,
        nowIso: String = AShareTradingCalendar.nowShanghai().format(isoFmt)
    ): PaperPortfolioRecord = baseRepo.withTransaction { conn ->
        val cleanCash = AShareTradingRules.round2(initialCash.coerceIn(1_000.0, 10_000_000.0))
        val idPrefix = if (isExperimentShadow) "exp_" else "pf_"
        val created = PaperPortfolioRecord(
            id = "$idPrefix${UUID.randomUUID().toString().take(8)}",
            name = name.trim().ifBlank { promptProfileId.displayName },
            initialCash = cleanCash,
            cashBalance = cleanCash,
            frozenCash = 0.0,
            positionMarketValue = 0.0,
            totalAsset = cleanCash,
            mode = mode,
            status = PortfolioStatus.ACTIVE,
            promptProfileId = promptProfileId,
            customStrategyDirective = customStrategyDirective.trim(),
            llmProfileId = if (promptProfileId.isQuantRuleBased || experimentConfig?.isCashBenchmark == true) null else llmProfileId?.trim()?.takeIf { it.isNotBlank() },
            quantConfig = (quantConfig ?: QuantStrategyConfig()).normalized(),
            riskConfig = riskConfig,
            feeConfig = feeConfig,
            tradingRuleVersion = AShareTradingRules.RULE_VERSION,
            createdAt = nowIso,
            updatedAt = nowIso,
            isExperimentShadow = isExperimentShadow,
            experimentGroupId = experimentGroupId?.trim()?.takeIf { it.isNotBlank() },
            experimentConfig = experimentConfig
        )
        upsertPortfolioConn(conn, created)
        created
    }

    fun getPortfolio(portfolioId: String): PaperPortfolioRecord? = baseRepo.withConnection { conn ->
        getPortfolioConn(conn, portfolioId)
    }

    fun savePortfolio(portfolio: PaperPortfolioRecord) = baseRepo.withConnection { conn ->
        upsertPortfolioConn(conn, portfolio)
    }

    fun resetPortfolio(
        portfolioId: String,
        newInitialCash: Double,
        newName: String?,
        nowIso: String
    ): PaperPortfolioRecord = baseRepo.withTransaction { conn ->
        val old = getPortfolioConn(conn, portfolioId)
        if (old != null) {
            // 取消原账户所有在途挂单并归档原账户（绝不篡改已成交历史）
            val pending = listOrdersConn(conn, portfolioId).filter { it.status == PaperOrderStatus.PENDING }
            for (ord in pending) {
                val cancelled = ord.copy(
                    status = PaperOrderStatus.CANCELLED,
                    rejectReason = "用户显式重置模拟账户，自动撤销未成交委托",
                    cancelReasonCode = OrderCancelReason.PORTFOLIO_RESET,
                    frozenCashAmount = 0.0,
                    updatedAt = nowIso
                )
                upsertOrderConn(conn, cancelled)
                insertOrderEventConn(
                    conn,
                    PaperOrderEventRecord(
                        id = "oe_${UUID.randomUUID().toString().take(10)}",
                        orderId = ord.id,
                        fromStatus = PaperOrderStatus.PENDING,
                        toStatus = PaperOrderStatus.CANCELLED,
                        reason = "账户重置自动撤销",
                        createdAt = nowIso
                    )
                )
            }
            upsertPortfolioConn(
                conn,
                old.copy(
                    status = PortfolioStatus.RESET,
                    updatedAt = nowIso,
                    resetAt = nowIso
                )
            )
        }
        val cleanCash = AShareTradingRules.round2(newInitialCash.coerceIn(1_000.0, 10_000_000.0))
        val created = PaperPortfolioRecord(
            id = "pf_${UUID.randomUUID().toString().take(8)}",
            name = newName?.trim()?.takeIf { it.isNotBlank() } ?: (old?.name ?: "AI 模拟账户"),
            initialCash = cleanCash,
            cashBalance = cleanCash,
            frozenCash = 0.0,
            positionMarketValue = 0.0,
            totalAsset = cleanCash,
            mode = old?.mode ?: PortfolioMode.AUTO_SIMULATION,
            status = PortfolioStatus.ACTIVE,
            promptProfileId = old?.promptProfileId ?: PromptProfileId.AUTONOMOUS_FREE,
            customStrategyDirective = old?.customStrategyDirective.orEmpty(),
            llmProfileId = old?.llmProfileId,
            quantConfig = old?.quantConfig ?: QuantStrategyConfig(),
            riskConfig = old?.riskConfig ?: PaperRiskConfig(),
            feeConfig = old?.feeConfig ?: FeeAndSlippageConfig(),
            tradingRuleVersion = AShareTradingRules.RULE_VERSION,
            createdAt = nowIso,
            updatedAt = nowIso
        )
        upsertPortfolioConn(conn, created)
        created
    }

    // -------------------------------------------------------------------------
    // Positions, Orders, Events, Fills
    // -------------------------------------------------------------------------

    fun listPositions(portfolioId: String, includeZero: Boolean = false): List<PaperPositionRecord> =
        baseRepo.withConnection { conn -> listPositionsConn(conn, portfolioId, includeZero) }

    fun getPosition(portfolioId: String, symbol: String): PaperPositionRecord? =
        baseRepo.withConnection { conn -> getPositionConn(conn, portfolioId, symbol) }

    fun listOrders(portfolioId: String, limit: Int = 100): List<PaperOrderRecord> =
        baseRepo.withConnection { conn -> listOrdersConn(conn, portfolioId, limit) }

    fun getOrder(orderId: String): PaperOrderRecord? = baseRepo.withConnection { conn ->
        getOrderConn(conn, orderId)
    }

    fun findOrderByIdempotencyKey(key: String): PaperOrderRecord? = baseRepo.withConnection { conn ->
        findOrderByIdempotencyConn(conn, key)
    }

    fun listOrderEvents(orderId: String): List<PaperOrderEventRecord> = baseRepo.withConnection { conn ->
        val list = mutableListOf<PaperOrderEventRecord>()
        conn.prepareStatement("SELECT * FROM paper_order_events WHERE order_id = ? ORDER BY created_at ASC").use { ps ->
            ps.setString(1, orderId)
            ps.executeQuery().use { rs ->
                while (rs.next()) list += rs.toOrderEvent()
            }
        }
        list
    }

    fun listFills(portfolioId: String, limit: Int = 200): List<PaperFillRecord> = baseRepo.withConnection { conn ->
        val list = mutableListOf<PaperFillRecord>()
        conn.prepareStatement(
            "SELECT * FROM paper_fills WHERE portfolio_id = ? ORDER BY trade_date DESC, filled_at DESC LIMIT ?"
        ).use { ps ->
            ps.setString(1, portfolioId)
            ps.setInt(2, limit.coerceIn(1, 500))
            ps.executeQuery().use { rs ->
                while (rs.next()) list += rs.toFill()
            }
        }
        list
    }

    fun listFillsForOrder(orderId: String): List<PaperFillRecord> = baseRepo.withConnection { conn ->
        val list = mutableListOf<PaperFillRecord>()
        conn.prepareStatement("SELECT * FROM paper_fills WHERE order_id = ? ORDER BY filled_at ASC").use { ps ->
            ps.setString(1, orderId)
            ps.executeQuery().use { rs ->
                while (rs.next()) list += rs.toFill()
            }
        }
        list
    }

    /**
     * 原子事务接口：供 PaperTradingEngine 在单事务内执行下单冻结、撮合成交、撤单解冻、过期解冻、估值更新。
     */
    fun <T> runAtomicTransaction(block: (TxContext) -> T): T = baseRepo.withTransaction { conn ->
        block(TxContext(conn))
    }

    inner class TxContext internal constructor(private val conn: Connection) {
        fun getPortfolio(portfolioId: String): PaperPortfolioRecord? = getPortfolioConn(conn, portfolioId)
        fun savePortfolio(portfolio: PaperPortfolioRecord) = upsertPortfolioConn(conn, portfolio)
        fun listPositions(portfolioId: String, includeZero: Boolean = false): List<PaperPositionRecord> =
            listPositionsConn(conn, portfolioId, includeZero)
        fun getPosition(portfolioId: String, symbol: String): PaperPositionRecord? =
            getPositionConn(conn, portfolioId, symbol)
        fun savePosition(position: PaperPositionRecord) = upsertPositionConn(conn, position)
        fun listOrders(portfolioId: String, limit: Int = 200): List<PaperOrderRecord> =
            listOrdersConn(conn, portfolioId, limit)
        fun getOrder(orderId: String): PaperOrderRecord? = getOrderConn(conn, orderId)
        fun findOrderByIdempotencyKey(key: String): PaperOrderRecord? = findOrderByIdempotencyConn(conn, key)
        fun saveOrder(order: PaperOrderRecord) = upsertOrderConn(conn, order)
        fun appendOrderEvent(event: PaperOrderEventRecord) = insertOrderEventConn(conn, event)
        fun insertFill(fill: PaperFillRecord) = insertFillConn(conn, fill)
        fun markDecisionEnteredSimulation(decisionId: String, portfolioId: String) {
            conn.prepareStatement(
                "UPDATE stock_decisions SET entered_simulation_flow = 1, portfolio_id = ? WHERE id = ?"
            ).use { ps ->
                ps.setString(1, portfolioId)
                ps.setString(2, decisionId)
                ps.executeUpdate()
            }
        }
    }

    // -------------------------------------------------------------------------
    // Daily Snapshots & Decision Evaluations
    // -------------------------------------------------------------------------

    fun saveDailySnapshot(snapshot: PortfolioDailySnapshotRecord) = baseRepo.withConnection { conn ->
        conn.prepareStatement(
            """
            MERGE INTO portfolio_daily_snapshots (
                id, portfolio_id, trade_date, cash_balance, frozen_cash, position_market_value,
                total_asset, daily_pnl, daily_return_pct, cumulative_pnl, cumulative_return_pct,
                benchmark_value, benchmark_return_pct, drawdown_pct, data_status, data_status_note, created_at
            ) KEY (portfolio_id, trade_date) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent()
        ).use { ps ->
            ps.setString(1, snapshot.id)
            ps.setString(2, snapshot.portfolioId)
            ps.setString(3, snapshot.tradeDate)
            ps.setDouble(4, snapshot.cashBalance)
            ps.setDouble(5, snapshot.frozenCash)
            ps.setDouble(6, snapshot.positionMarketValue)
            ps.setDouble(7, snapshot.totalAsset)
            ps.setDouble(8, snapshot.dailyPnl)
            ps.setDouble(9, snapshot.dailyReturnPct)
            ps.setDouble(10, snapshot.cumulativePnl)
            ps.setDouble(11, snapshot.cumulativeReturnPct)
            if (snapshot.benchmarkValue != null) ps.setDouble(12, snapshot.benchmarkValue) else ps.setNull(12, java.sql.Types.DOUBLE)
            if (snapshot.benchmarkReturnPct != null) ps.setDouble(13, snapshot.benchmarkReturnPct) else ps.setNull(13, java.sql.Types.DOUBLE)
            ps.setDouble(14, snapshot.drawdownPct)
            ps.setString(15, snapshot.dataStatus.name)
            ps.setString(16, snapshot.dataStatusNote)
            ps.setString(17, snapshot.createdAt)
            ps.executeUpdate()
        }
        Unit
    }

    fun listDailySnapshots(portfolioId: String): List<PortfolioDailySnapshotRecord> = baseRepo.withConnection { conn ->
        val list = mutableListOf<PortfolioDailySnapshotRecord>()
        conn.prepareStatement(
            "SELECT * FROM portfolio_daily_snapshots WHERE portfolio_id = ? ORDER BY trade_date ASC"
        ).use { ps ->
            ps.setString(1, portfolioId)
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    list += PortfolioDailySnapshotRecord(
                        id = rs.getString("id"),
                        portfolioId = rs.getString("portfolio_id"),
                        tradeDate = rs.getString("trade_date"),
                        cashBalance = rs.getDouble("cash_balance"),
                        frozenCash = rs.getDouble("frozen_cash"),
                        positionMarketValue = rs.getDouble("position_market_value"),
                        totalAsset = rs.getDouble("total_asset"),
                        dailyPnl = rs.getDouble("daily_pnl"),
                        dailyReturnPct = rs.getDouble("daily_return_pct"),
                        cumulativePnl = rs.getDouble("cumulative_pnl"),
                        cumulativeReturnPct = rs.getDouble("cumulative_return_pct"),
                        benchmarkValue = rs.getObject("benchmark_value")?.let { (it as Number).toDouble() },
                        benchmarkReturnPct = rs.getObject("benchmark_return_pct")?.let { (it as Number).toDouble() },
                        drawdownPct = rs.getDouble("drawdown_pct"),
                        dataStatus = DataQualityStatus.entries.firstOrNull { it.name == rs.getString("data_status") }
                            ?: DataQualityStatus.NORMAL,
                        dataStatusNote = rs.getString("data_status_note"),
                        createdAt = rs.getString("created_at")
                    )
                }
            }
        }
        list
    }

    fun saveDecisionEvaluation(eval: DecisionEvaluationRecord) = baseRepo.withConnection { conn ->
        conn.prepareStatement(
            """
            MERGE INTO decision_evaluations (
                id, decision_id, portfolio_id, symbol, stock_name, decision_date, decision_action,
                model_id, prompt_version, strategy_version, horizon_trading_days, target_date,
                reference_price, evaluated_price, return_rate_pct, max_favorable_excursion_pct,
                max_adverse_excursion_pct, evaluation_status, data_as_of, evaluated_at
            ) KEY (decision_id, horizon_trading_days)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent()
        ).use { ps ->
            ps.setString(1, eval.id)
            ps.setString(2, eval.decisionId)
            ps.setString(3, eval.portfolioId)
            ps.setString(4, eval.symbol)
            ps.setString(5, eval.stockName)
            ps.setString(6, eval.decisionDate)
            ps.setString(7, eval.decisionAction.name)
            ps.setString(8, eval.modelId)
            ps.setString(9, eval.promptVersion)
            ps.setString(10, eval.strategyVersion)
            ps.setInt(11, eval.horizonTradingDays)
            ps.setString(12, eval.targetDate)
            ps.setDouble(13, eval.referencePrice)
            if (eval.evaluatedPrice != null) ps.setDouble(14, eval.evaluatedPrice) else ps.setNull(14, java.sql.Types.DOUBLE)
            if (eval.returnRatePct != null) ps.setDouble(15, eval.returnRatePct) else ps.setNull(15, java.sql.Types.DOUBLE)
            if (eval.maxFavorableExcursionPct != null) ps.setDouble(16, eval.maxFavorableExcursionPct) else ps.setNull(16, java.sql.Types.DOUBLE)
            if (eval.maxAdverseExcursionPct != null) ps.setDouble(17, eval.maxAdverseExcursionPct) else ps.setNull(17, java.sql.Types.DOUBLE)
            ps.setString(18, eval.evaluationStatus.name)
            ps.setString(19, eval.dataAsOf)
            ps.setString(20, eval.evaluatedAt)
            ps.executeUpdate()
        }
        Unit
    }

    fun listDecisionEvaluations(limit: Int = 200): List<DecisionEvaluationRecord> = baseRepo.withConnection { conn ->
        val list = mutableListOf<DecisionEvaluationRecord>()
        conn.prepareStatement(
            "SELECT * FROM decision_evaluations ORDER BY decision_date DESC, horizon_trading_days ASC LIMIT ?"
        ).use { ps ->
            ps.setInt(1, limit.coerceIn(1, 500))
            ps.executeQuery().use { rs ->
                while (rs.next()) list += rs.toDecisionEvaluation()
            }
        }
        list
    }

    fun listDecisionEvaluationsForPortfolio(portfolioId: String, limit: Int = 200): List<DecisionEvaluationRecord> =
        baseRepo.withConnection { conn ->
            val list = mutableListOf<DecisionEvaluationRecord>()
            conn.prepareStatement(
                "SELECT * FROM decision_evaluations WHERE portfolio_id = ? ORDER BY decision_date DESC, horizon_trading_days ASC LIMIT ?"
            ).use { ps ->
                ps.setString(1, portfolioId)
                ps.setInt(2, limit.coerceIn(1, 500))
                ps.executeQuery().use { rs ->
                    while (rs.next()) list += rs.toDecisionEvaluation()
                }
            }
            list
        }

    private fun ResultSet.toDecisionEvaluation(): DecisionEvaluationRecord = DecisionEvaluationRecord(
        id = getString("id"),
        decisionId = getString("decision_id"),
        portfolioId = runCatching { getString("portfolio_id") }.getOrNull()?.takeIf { it.isNotBlank() },
        symbol = getString("symbol"),
        stockName = getString("stock_name"),
        decisionDate = getString("decision_date"),
        decisionAction = DecisionAction.entries.firstOrNull { it.name == getString("decision_action") }
            ?: DecisionAction.WATCH,
        modelId = getString("model_id"),
        promptVersion = getString("prompt_version"),
        strategyVersion = getString("strategy_version"),
        horizonTradingDays = getInt("horizon_trading_days"),
        targetDate = getString("target_date"),
        referencePrice = getDouble("reference_price"),
        evaluatedPrice = getObject("evaluated_price")?.let { (it as Number).toDouble() },
        returnRatePct = getObject("return_rate_pct")?.let { (it as Number).toDouble() },
        maxFavorableExcursionPct = getObject("max_favorable_excursion_pct")?.let { (it as Number).toDouble() },
        maxAdverseExcursionPct = getObject("max_adverse_excursion_pct")?.let { (it as Number).toDouble() },
        evaluationStatus = DecisionEvaluationStatus.entries.firstOrNull { it.name == getString("evaluation_status") }
            ?: DecisionEvaluationStatus.PENDING,
        dataAsOf = getString("data_as_of"),
        evaluatedAt = getString("evaluated_at")
    )

    // -------------------------------------------------------------------------
    // Autonomous Discovery Cycles
    // -------------------------------------------------------------------------

    fun saveAutonomousCycle(cycle: AutonomousCycleRecord) = baseRepo.withConnection { conn ->
        conn.prepareStatement(
            """
            MERGE INTO autonomous_cycles (id, portfolio_id, trade_date, status, started_at, payload_json)
            KEY (id) VALUES (?, ?, ?, ?, ?, ?)
            """.trimIndent()
        ).use { ps ->
            ps.setString(1, cycle.id)
            ps.setString(2, cycle.portfolioId)
            ps.setString(3, cycle.tradeDate)
            ps.setString(4, cycle.status.name)
            ps.setString(5, cycle.startedAt)
            ps.setString(6, json.encodeToString(cycle))
            ps.executeUpdate()
        }
        Unit
    }

    fun getAutonomousCycle(cycleId: String): AutonomousCycleRecord? = baseRepo.withConnection { conn ->
        conn.prepareStatement("SELECT payload_json FROM autonomous_cycles WHERE id = ? LIMIT 1").use { ps ->
            ps.setString(1, cycleId)
            ps.executeQuery().use { rs ->
                if (rs.next()) runCatching { json.decodeFromString<AutonomousCycleRecord>(rs.getString("payload_json")) }.getOrNull()
                else null
            }
        }
    }

    fun listAutonomousCycles(portfolioId: String, limit: Int = 20): List<AutonomousCycleRecord> =
        baseRepo.withConnection { conn ->
            val list = mutableListOf<AutonomousCycleRecord>()
            conn.prepareStatement(
                "SELECT payload_json FROM autonomous_cycles WHERE portfolio_id = ? ORDER BY started_at DESC LIMIT ?"
            ).use { ps ->
                ps.setString(1, portfolioId)
                ps.setInt(2, limit.coerceIn(1, 50))
                ps.executeQuery().use { rs ->
                    while (rs.next()) {
                        runCatching { json.decodeFromString<AutonomousCycleRecord>(rs.getString("payload_json")) }
                            .getOrNull()?.let { list += it }
                    }
                }
            }
            list
        }

    // -------------------------------------------------------------------------
    // Strategy Hypotheses Journal
    // -------------------------------------------------------------------------

    fun saveStrategyHypothesis(record: StrategyHypothesisRecord) = baseRepo.withConnection { conn ->
        conn.prepareStatement(
            """
            MERGE INTO strategy_hypotheses (
                id, portfolio_id, cycle_id, trade_date, observation, hypothesis,
                expected_validation_signal, model_id, prompt_version, created_at
            ) KEY (id) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent()
        ).use { ps ->
            ps.setString(1, record.id)
            ps.setString(2, record.portfolioId)
            ps.setString(3, record.cycleId)
            ps.setString(4, record.tradeDate)
            ps.setString(5, record.observation)
            ps.setString(6, record.hypothesis)
            ps.setString(7, record.expectedValidationSignal)
            ps.setString(8, record.modelId)
            ps.setString(9, record.promptVersion)
            ps.setString(10, record.createdAt)
            ps.executeUpdate()
        }
        Unit
    }

    fun listStrategyHypotheses(portfolioId: String, limit: Int = 20): List<StrategyHypothesisRecord> =
        baseRepo.withConnection { conn ->
            val list = mutableListOf<StrategyHypothesisRecord>()
            conn.prepareStatement(
                "SELECT * FROM strategy_hypotheses WHERE portfolio_id = ? ORDER BY created_at DESC LIMIT ?"
            ).use { ps ->
                ps.setString(1, portfolioId)
                ps.setInt(2, limit.coerceIn(1, 100))
                ps.executeQuery().use { rs ->
                    while (rs.next()) {
                        list += StrategyHypothesisRecord(
                            id = rs.getString("id"),
                            portfolioId = rs.getString("portfolio_id"),
                            cycleId = rs.getString("cycle_id"),
                            tradeDate = rs.getString("trade_date"),
                            observation = rs.getString("observation"),
                            hypothesis = rs.getString("hypothesis"),
                            expectedValidationSignal = rs.getString("expected_validation_signal"),
                            modelId = rs.getString("model_id"),
                            promptVersion = rs.getString("prompt_version"),
                            createdAt = rs.getString("created_at")
                        )
                    }
                }
            }
            list
        }

    // -------------------------------------------------------------------------
    // Autonomous AI Self-Review Journal
    // -------------------------------------------------------------------------

    fun saveSelfReview(record: PortfolioSelfReviewRecord) = baseRepo.withConnection { conn ->
        conn.prepareStatement(
            """
            MERGE INTO portfolio_self_reviews (id, portfolio_id, trade_date, trigger_source, created_at, payload_json)
            KEY (id) VALUES (?, ?, ?, ?, ?, ?)
            """.trimIndent()
        ).use { ps ->
            ps.setString(1, record.id)
            ps.setString(2, record.portfolioId)
            ps.setString(3, record.tradeDate)
            ps.setString(4, record.triggerSource)
            ps.setString(5, record.createdAt)
            ps.setString(6, json.encodeToString(record))
            ps.executeUpdate()
        }
        Unit
    }

    fun listSelfReviews(portfolioId: String, limit: Int = 15): List<PortfolioSelfReviewRecord> =
        baseRepo.withConnection { conn ->
            val list = mutableListOf<PortfolioSelfReviewRecord>()
            conn.prepareStatement(
                "SELECT payload_json FROM portfolio_self_reviews WHERE portfolio_id = ? ORDER BY created_at DESC LIMIT ?"
            ).use { ps ->
                ps.setString(1, portfolioId)
                ps.setInt(2, limit.coerceIn(1, 50))
                ps.executeQuery().use { rs ->
                    while (rs.next()) {
                        runCatching { json.decodeFromString<PortfolioSelfReviewRecord>(rs.getString("payload_json")) }
                            .getOrNull()?.let { list += it }
                    }
                }
            }
            list
        }

    fun findLatestSelfReviewForDate(portfolioId: String, tradeDate: String): PortfolioSelfReviewRecord? =
        baseRepo.withConnection { conn ->
            conn.prepareStatement(
                "SELECT payload_json FROM portfolio_self_reviews WHERE portfolio_id = ? AND trade_date = ? ORDER BY created_at DESC LIMIT 1"
            ).use { ps ->
                ps.setString(1, portfolioId)
                ps.setString(2, tradeDate)
                ps.executeQuery().use { rs ->
                    if (rs.next()) {
                        runCatching { json.decodeFromString<PortfolioSelfReviewRecord>(rs.getString("payload_json")) }
                            .getOrNull()
                    } else {
                        null
                    }
                }
            }
        }

    // -------------------------------------------------------------------------
    // L3 多模型方案配置（llm_provider_profiles）与账户自动解绑回退
    // -------------------------------------------------------------------------

    fun listLlmProfiles(): List<LlmProviderProfileRecord> = baseRepo.withConnection { conn ->
        val list = mutableListOf<LlmProviderProfileRecord>()
        conn.prepareStatement(
            "SELECT * FROM llm_provider_profiles ORDER BY is_default DESC, updated_at DESC, id ASC"
        ).use { ps ->
            ps.executeQuery().use { rs -> while (rs.next()) list += rs.toLlmProfile() }
        }
        list
    }

    fun getLlmProfile(profileId: String): LlmProviderProfileRecord? = baseRepo.withConnection { conn ->
        conn.prepareStatement("SELECT * FROM llm_provider_profiles WHERE id = ? LIMIT 1").use { ps ->
            ps.setString(1, profileId)
            ps.executeQuery().use { rs -> if (rs.next()) rs.toLlmProfile() else null }
        }
    }

    fun getDefaultLlmProfile(): LlmProviderProfileRecord? = baseRepo.withConnection { conn ->
        conn.prepareStatement(
            "SELECT * FROM llm_provider_profiles ORDER BY is_default DESC, updated_at DESC LIMIT 1"
        ).use { ps ->
            ps.executeQuery().use { rs -> if (rs.next()) rs.toLlmProfile() else null }
        }
    }

    /**
     * 原子全量同步 App 端维护的模型方案列表；
     * 若被移除的方案仍有模拟账户绑定，自动将这些账户的 `llm_profile_id` 回退为 NULL（跟随全局默认）。
     */
    fun replaceLlmProfiles(
        profiles: List<LlmProviderProfileRecord>,
        activeProfileId: String? = null,
        nowIso: String = AShareTradingCalendar.nowShanghai().format(isoFmt)
    ): Pair<List<LlmProviderProfileRecord>, List<String>> = baseRepo.withTransaction { conn ->
        val existingById = mutableMapOf<String, LlmProviderProfileRecord>()
        conn.prepareStatement("SELECT * FROM llm_provider_profiles").use { ps ->
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    val rec = rs.toLlmProfile()
                    existingById[rec.id] = rec
                }
            }
        }

        val sanitized = profiles.mapNotNull { raw ->
            val id = raw.id.trim().ifBlank { return@mapNotNull null }
            val prior = existingById[id]
            val effectiveKey = raw.apiKey.trim().ifBlank { prior?.apiKey.orEmpty() }
            raw.copy(
                id = id,
                name = raw.name.trim().ifBlank { raw.dialect.displayName },
                baseUrl = raw.normalizedBaseUrl,
                apiKey = effectiveKey,
                modelId = raw.normalizedModelId,
                reasoningEffort = raw.reasoningEffort.trim().lowercase().ifBlank { "high" },
                updatedAt = nowIso
            )
        }.distinctBy { it.id }

        val targetDefaultId = activeProfileId?.trim()?.takeIf { id -> sanitized.any { it.id == id } }
            ?: sanitized.firstOrNull { it.isDefault }?.id
            ?: sanitized.firstOrNull()?.id

        val normalized = sanitized.map { p ->
            p.copy(isDefault = (p.id == targetDefaultId))
        }

        conn.prepareStatement("DELETE FROM llm_provider_profiles").use { it.executeUpdate() }
        for (p in normalized) {
            upsertLlmProfileConn(conn, p)
        }

        val validIds = normalized.map { it.id }.toSet()
        val unboundPortfolioIds = mutableListOf<String>()
        conn.prepareStatement(
            "SELECT id, llm_profile_id FROM paper_portfolios WHERE llm_profile_id IS NOT NULL AND llm_profile_id <> ''"
        ).use { ps ->
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    val pfId = rs.getString("id")
                    val boundId = rs.getString("llm_profile_id")
                    if (boundId != null && boundId !in validIds) {
                        unboundPortfolioIds += pfId
                    }
                }
            }
        }
        if (unboundPortfolioIds.isNotEmpty()) {
            conn.prepareStatement("UPDATE paper_portfolios SET llm_profile_id = NULL, updated_at = ? WHERE id = ?").use { ps ->
                for (pfId in unboundPortfolioIds) {
                    ps.setString(1, nowIso)
                    ps.setString(2, pfId)
                    ps.executeUpdate()
                }
            }
        }
        normalized to unboundPortfolioIds
    }

    /**
     * 删除单个模型方案（方式 A）：自动将引用该方案的模拟账户回退为「跟随全局默认」。
     */
    fun deleteLlmProfile(
        profileId: String,
        nowIso: String = AShareTradingCalendar.nowShanghai().format(isoFmt)
    ): List<String> = baseRepo.withTransaction { conn ->
        val fallbackIds = mutableListOf<String>()
        conn.prepareStatement("SELECT id FROM paper_portfolios WHERE llm_profile_id = ?").use { ps ->
            ps.setString(1, profileId)
            ps.executeQuery().use { rs -> while (rs.next()) fallbackIds += rs.getString("id") }
        }
        if (fallbackIds.isNotEmpty()) {
            conn.prepareStatement("UPDATE paper_portfolios SET llm_profile_id = NULL, updated_at = ? WHERE llm_profile_id = ?").use { ps ->
                ps.setString(1, nowIso)
                ps.setString(2, profileId)
                ps.executeUpdate()
            }
        }
        conn.prepareStatement("DELETE FROM llm_provider_profiles WHERE id = ?").use { ps ->
            ps.setString(1, profileId)
            ps.executeUpdate()
        }
        // 若删掉了默认方案，自动指定剩余最新方案为默认
        var hasDefault = false
        var firstRemainingId: String? = null
        conn.prepareStatement("SELECT id, is_default FROM llm_provider_profiles ORDER BY updated_at DESC").use { ps ->
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    if (firstRemainingId == null) firstRemainingId = rs.getString("id")
                    if (rs.getInt("is_default") == 1) hasDefault = true
                }
            }
        }
        if (!hasDefault && firstRemainingId != null) {
            conn.prepareStatement("UPDATE llm_provider_profiles SET is_default = 1 WHERE id = ?").use { ps ->
                ps.setString(1, firstRemainingId)
                ps.executeUpdate()
            }
        }
        fallbackIds
    }

    private fun upsertLlmProfileConn(conn: Connection, p: LlmProviderProfileRecord) {
        conn.prepareStatement(
            """
            MERGE INTO llm_provider_profiles (
                id, name, dialect, base_url, api_key, model_id,
                enable_thinking, reasoning_effort, is_default, updated_at
            ) KEY (id) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent()
        ).use { ps ->
            ps.setString(1, p.id)
            ps.setString(2, p.name)
            ps.setString(3, p.dialect.name)
            ps.setString(4, p.normalizedBaseUrl)
            ps.setString(5, p.apiKey)
            ps.setString(6, p.normalizedModelId)
            ps.setInt(7, if (p.enableThinking) 1 else 0)
            ps.setString(8, p.reasoningEffort)
            ps.setInt(9, if (p.isDefault) 1 else 0)
            ps.setString(10, p.updatedAt)
            ps.executeUpdate()
        }
    }

    private fun ResultSet.toLlmProfile(): LlmProviderProfileRecord = LlmProviderProfileRecord(
        id = getString("id"),
        name = getString("name"),
        dialect = LlmProviderDialect.fromWireName(getString("dialect")) ?: LlmProviderDialect.DEEPSEEK,
        baseUrl = getString("base_url").orEmpty(),
        apiKey = getString("api_key").orEmpty(),
        modelId = getString("model_id").orEmpty(),
        enableThinking = getInt("enable_thinking") == 1,
        reasoningEffort = getString("reasoning_effort").orEmpty().ifBlank { "high" },
        isDefault = getInt("is_default") == 1,
        updatedAt = getString("updated_at").orEmpty()
    )

    // -------------------------------------------------------------------------
    // Internal Connection Helpers
    // -------------------------------------------------------------------------

    private fun findActivePortfolioConn(conn: Connection): PaperPortfolioRecord? {
        // 默认活跃账户优先选择非量化、非影子实验的主 AI 账户
        conn.prepareStatement(
            "SELECT * FROM paper_portfolios WHERE status = 'ACTIVE' AND is_experiment_shadow = 0 AND prompt_profile_id <> 'QUANT_MULTIFACTOR' ORDER BY created_at ASC LIMIT 1"
        ).use { ps ->
            ps.executeQuery().use { rs -> if (rs.next()) return rs.toPortfolio() }
        }
        conn.prepareStatement(
            "SELECT * FROM paper_portfolios WHERE status = 'ACTIVE' AND is_experiment_shadow = 0 ORDER BY created_at DESC LIMIT 1"
        ).use { ps ->
            ps.executeQuery().use { rs -> return if (rs.next()) rs.toPortfolio() else null }
        }
    }

    private fun getPortfolioConn(conn: Connection, id: String): PaperPortfolioRecord? {
        conn.prepareStatement("SELECT * FROM paper_portfolios WHERE id = ? LIMIT 1").use { ps ->
            ps.setString(1, id)
            ps.executeQuery().use { rs -> return if (rs.next()) rs.toPortfolio() else null }
        }
    }

    private fun upsertPortfolioConn(conn: Connection, p: PaperPortfolioRecord) {
        conn.prepareStatement(
            """
            MERGE INTO paper_portfolios (
                id, name, base_currency, initial_cash, cash_balance, frozen_cash,
                position_market_value, total_asset, realized_pnl, unrealized_pnl, total_fees_paid,
                mode, status, prompt_profile_id, custom_strategy_directive, llm_profile_id, quant_config_json,
                risk_config_json, fee_config_json, trading_rule_version, created_at, updated_at, reset_at,
                is_experiment_shadow, experiment_group_id, experiment_config_json
            ) KEY (id) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent()
        ).use { ps ->
            ps.setString(1, p.id)
            ps.setString(2, p.name)
            ps.setString(3, p.baseCurrency)
            ps.setDouble(4, p.initialCash)
            ps.setDouble(5, p.cashBalance)
            ps.setDouble(6, p.frozenCash)
            ps.setDouble(7, p.positionMarketValue)
            ps.setDouble(8, p.totalAsset)
            ps.setDouble(9, p.realizedPnl)
            ps.setDouble(10, p.unrealizedPnl)
            ps.setDouble(11, p.totalFeesPaid)
            ps.setString(12, p.mode.name)
            ps.setString(13, p.status.name)
            ps.setString(14, p.promptProfileId.name)
            ps.setString(15, p.customStrategyDirective)
            ps.setString(16, p.llmProfileId?.trim()?.takeIf { it.isNotBlank() })
            ps.setString(17, json.encodeToString(p.quantConfig.normalized()))
            ps.setString(18, json.encodeToString(p.riskConfig))
            ps.setString(19, json.encodeToString(p.feeConfig))
            ps.setString(20, p.tradingRuleVersion)
            ps.setString(21, p.createdAt)
            ps.setString(22, p.updatedAt)
            ps.setString(23, p.resetAt)
            ps.setInt(24, if (p.isExperimentShadow) 1 else 0)
            ps.setString(25, p.experimentGroupId)
            ps.setString(26, p.experimentConfig?.let { json.encodeToString(it) })
            ps.executeUpdate()
        }
    }

    private fun listPositionsConn(
        conn: Connection,
        portfolioId: String,
        includeZero: Boolean
    ): List<PaperPositionRecord> {
        val list = mutableListOf<PaperPositionRecord>()
        val sql = if (includeZero) {
            "SELECT * FROM paper_positions WHERE portfolio_id = ? ORDER BY market_value DESC, symbol ASC"
        } else {
            "SELECT * FROM paper_positions WHERE portfolio_id = ? AND quantity > 0 ORDER BY market_value DESC, symbol ASC"
        }
        conn.prepareStatement(sql).use { ps ->
            ps.setString(1, portfolioId)
            ps.executeQuery().use { rs -> while (rs.next()) list += rs.toPosition() }
        }
        return list
    }

    private fun getPositionConn(conn: Connection, portfolioId: String, symbol: String): PaperPositionRecord? {
        conn.prepareStatement(
            "SELECT * FROM paper_positions WHERE portfolio_id = ? AND symbol = ? LIMIT 1"
        ).use { ps ->
            ps.setString(1, portfolioId)
            ps.setString(2, symbol)
            ps.executeQuery().use { rs -> return if (rs.next()) rs.toPosition() else null }
        }
    }

    private fun upsertPositionConn(conn: Connection, pos: PaperPositionRecord) {
        conn.prepareStatement(
            """
            MERGE INTO paper_positions (
                id, portfolio_id, symbol, stock_name, sec_id, quantity, available_quantity,
                average_cost, total_cost, market_price, market_value, realized_pnl,
                unrealized_pnl, unrealized_pnl_pct, weight_ratio, last_buy_trade_date,
                price_data_status, last_price_date, latest_ai_action, latest_ai_decision_date,
                opened_at, updated_at
            ) KEY (portfolio_id, symbol)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent()
        ).use { ps ->
            ps.setString(1, pos.id)
            ps.setString(2, pos.portfolioId)
            ps.setString(3, pos.symbol)
            ps.setString(4, pos.stockName)
            ps.setString(5, pos.secId)
            ps.setInt(6, pos.quantity)
            ps.setInt(7, pos.availableQuantity)
            ps.setDouble(8, pos.averageCost)
            ps.setDouble(9, pos.totalCost)
            ps.setDouble(10, pos.marketPrice)
            ps.setDouble(11, pos.marketValue)
            ps.setDouble(12, pos.realizedPnl)
            ps.setDouble(13, pos.unrealizedPnl)
            ps.setDouble(14, pos.unrealizedPnlPct)
            ps.setDouble(15, pos.weightRatio)
            ps.setString(16, pos.lastBuyTradeDate)
            ps.setString(17, pos.priceDataStatus.name)
            ps.setString(18, pos.lastPriceDate)
            ps.setString(19, pos.latestAiAction)
            ps.setString(20, pos.latestAiDecisionDate)
            ps.setString(21, pos.openedAt)
            ps.setString(22, pos.updatedAt)
            ps.executeUpdate()
        }
    }

    private fun listOrdersConn(conn: Connection, portfolioId: String, limit: Int = 200): List<PaperOrderRecord> {
        val list = mutableListOf<PaperOrderRecord>()
        conn.prepareStatement(
            "SELECT * FROM paper_orders WHERE portfolio_id = ? ORDER BY created_at DESC LIMIT ?"
        ).use { ps ->
            ps.setString(1, portfolioId)
            ps.setInt(2, limit.coerceIn(1, 500))
            ps.executeQuery().use { rs -> while (rs.next()) list += rs.toOrder() }
        }
        return list
    }

    private fun getOrderConn(conn: Connection, orderId: String): PaperOrderRecord? {
        conn.prepareStatement("SELECT * FROM paper_orders WHERE id = ? LIMIT 1").use { ps ->
            ps.setString(1, orderId)
            ps.executeQuery().use { rs -> return if (rs.next()) rs.toOrder() else null }
        }
    }

    private fun findOrderByIdempotencyConn(conn: Connection, key: String): PaperOrderRecord? {
        conn.prepareStatement("SELECT * FROM paper_orders WHERE idempotency_key = ? LIMIT 1").use { ps ->
            ps.setString(1, key)
            ps.executeQuery().use { rs -> return if (rs.next()) rs.toOrder() else null }
        }
    }

    private fun upsertOrderConn(conn: Connection, o: PaperOrderRecord) {
        conn.prepareStatement(
            """
            MERGE INTO paper_orders (
                id, portfolio_id, decision_id, analysis_run_id, symbol, stock_name, side, order_type,
                decision_action, decision_date, effective_trade_date, expire_date,
                requested_quantity, filled_quantity, remaining_quantity, reference_price,
                expected_price, limit_price, ai_requested_limit_price, limit_adjustment_note,
                executed_price, frozen_cash_amount, last_fill_trade_date,
                status, reject_reason, cancel_reason_code, idempotency_key, created_at, updated_at, execution_rule_version,
                fee_config_version, slippage_config_version, model_id, prompt_version, strategy_version
            ) KEY (id) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
            """.trimIndent()
        ).use { ps ->
            ps.setString(1, o.id)
            ps.setString(2, o.portfolioId)
            ps.setString(3, o.decisionId)
            ps.setString(4, o.analysisRunId)
            ps.setString(5, o.symbol)
            ps.setString(6, o.stockName)
            ps.setString(7, o.side.name)
            ps.setString(8, o.orderType.name)
            ps.setString(9, o.decisionAction.name)
            ps.setString(10, o.decisionDate)
            ps.setString(11, o.effectiveTradeDate)
            ps.setString(12, o.expireDate)
            ps.setInt(13, o.requestedQuantity)
            ps.setInt(14, o.filledQuantity)
            ps.setInt(15, o.remainingQuantity)
            ps.setDouble(16, o.referencePrice)
            ps.setDouble(17, o.expectedPrice)
            if (o.limitPrice != null) ps.setDouble(18, o.limitPrice) else ps.setNull(18, java.sql.Types.DOUBLE)
            if (o.aiRequestedLimitPrice != null) ps.setDouble(19, o.aiRequestedLimitPrice) else ps.setNull(19, java.sql.Types.DOUBLE)
            ps.setString(20, o.limitAdjustmentNote)
            if (o.executedPrice != null) ps.setDouble(21, o.executedPrice) else ps.setNull(21, java.sql.Types.DOUBLE)
            ps.setDouble(22, o.frozenCashAmount)
            ps.setString(23, o.lastFillTradeDate)
            ps.setString(24, o.status.name)
            ps.setString(25, o.rejectReason)
            ps.setString(26, o.cancelReasonCode?.name)
            ps.setString(27, o.idempotencyKey)
            ps.setString(28, o.createdAt)
            ps.setString(29, o.updatedAt)
            ps.setString(30, o.executionRuleVersion)
            ps.setString(31, o.feeConfigVersion)
            ps.setString(32, o.slippageConfigVersion)
            ps.setString(33, o.modelId)
            ps.setString(34, o.promptVersion)
            ps.setString(35, o.strategyVersion)
            ps.executeUpdate()
        }
    }

    private fun insertOrderEventConn(conn: Connection, ev: PaperOrderEventRecord) {
        conn.prepareStatement(
            """
            MERGE INTO paper_order_events (id, order_id, from_status, to_status, reason, detail_json, created_at)
            KEY (id) VALUES (?, ?, ?, ?, ?, ?, ?)
            """.trimIndent()
        ).use { ps ->
            ps.setString(1, ev.id)
            ps.setString(2, ev.orderId)
            ps.setString(3, ev.fromStatus?.name)
            ps.setString(4, ev.toStatus.name)
            ps.setString(5, ev.reason)
            ps.setString(6, ev.detailJson)
            ps.setString(7, ev.createdAt)
            ps.executeUpdate()
        }
    }

    private fun insertFillConn(conn: Connection, f: PaperFillRecord) {
        conn.prepareStatement(
            """
            MERGE INTO paper_fills (
                id, order_id, portfolio_id, decision_id, symbol, stock_name, side, filled_quantity,
                fill_price, gross_amount, commission, stamp_duty, transfer_fee, other_fees,
                total_fees, net_cash_change, realized_pnl_delta, holding_trading_days, trade_date,
                filled_at, market_data_snapshot_id, slippage_rate_used, execution_rule_version,
                fee_config_version, model_id, prompt_version, strategy_version
            ) KEY (id) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
            """.trimIndent()
        ).use { ps ->
            ps.setString(1, f.id)
            ps.setString(2, f.orderId)
            ps.setString(3, f.portfolioId)
            ps.setString(4, f.decisionId)
            ps.setString(5, f.symbol)
            ps.setString(6, f.stockName)
            ps.setString(7, f.side.name)
            ps.setInt(8, f.filledQuantity)
            ps.setDouble(9, f.fillPrice)
            ps.setDouble(10, f.grossAmount)
            ps.setDouble(11, f.commission)
            ps.setDouble(12, f.stampDuty)
            ps.setDouble(13, f.transferFee)
            ps.setDouble(14, f.otherFees)
            ps.setDouble(15, f.totalFees)
            ps.setDouble(16, f.netCashChange)
            ps.setDouble(17, f.realizedPnlDelta)
            if (f.holdingTradingDays != null) ps.setInt(18, f.holdingTradingDays) else ps.setNull(18, java.sql.Types.INTEGER)
            ps.setString(19, f.tradeDate)
            ps.setString(20, f.filledAt)
            ps.setString(21, f.marketDataSnapshotId)
            ps.setDouble(22, f.slippageRateUsed)
            ps.setString(23, f.executionRuleVersion)
            ps.setString(24, f.feeConfigVersion)
            ps.setString(25, f.modelId)
            ps.setString(26, f.promptVersion)
            ps.setString(27, f.strategyVersion)
            ps.executeUpdate()
        }
    }

    // -------------------------------------------------------------------------
    // Row Mappers
    // -------------------------------------------------------------------------

    private fun ResultSet.toPortfolio(): PaperPortfolioRecord = PaperPortfolioRecord(
        id = getString("id"),
        name = getString("name"),
        baseCurrency = getString("base_currency"),
        initialCash = getDouble("initial_cash"),
        cashBalance = getDouble("cash_balance"),
        frozenCash = getDouble("frozen_cash"),
        positionMarketValue = getDouble("position_market_value"),
        totalAsset = getDouble("total_asset"),
        realizedPnl = getDouble("realized_pnl"),
        unrealizedPnl = getDouble("unrealized_pnl"),
        totalFeesPaid = getDouble("total_fees_paid"),
        mode = PortfolioMode.entries.firstOrNull { it.name == getString("mode") } ?: PortfolioMode.AUTO_SIMULATION,
        status = PortfolioStatus.entries.firstOrNull { it.name == getString("status") } ?: PortfolioStatus.ACTIVE,
        promptProfileId = PromptProfileId.entries.firstOrNull { it.name == getString("prompt_profile_id") }
            ?: PromptProfileId.AUTONOMOUS_FREE,
        customStrategyDirective = getString("custom_strategy_directive").orEmpty(),
        llmProfileId = getString("llm_profile_id")?.trim()?.takeIf { it.isNotBlank() },
        quantConfig = runCatching {
            getString("quant_config_json")?.takeIf { it.isNotBlank() }?.let { json.decodeFromString<QuantStrategyConfig>(it) }
        }.getOrNull()?.normalized() ?: QuantStrategyConfig(),
        riskConfig = runCatching { json.decodeFromString<PaperRiskConfig>(getString("risk_config_json")) }
            .getOrDefault(PaperRiskConfig()),
        feeConfig = runCatching { json.decodeFromString<FeeAndSlippageConfig>(getString("fee_config_json")) }
            .getOrDefault(FeeAndSlippageConfig()),
        tradingRuleVersion = getString("trading_rule_version"),
        createdAt = getString("created_at"),
        updatedAt = getString("updated_at"),
        resetAt = getString("reset_at"),
        isExperimentShadow = runCatching { getInt("is_experiment_shadow") == 1 }.getOrDefault(false),
        experimentGroupId = runCatching { getString("experiment_group_id") }.getOrNull()?.takeIf { it.isNotBlank() },
        experimentConfig = runCatching {
            getString("experiment_config_json")?.takeIf { it.isNotBlank() }?.let { json.decodeFromString<ExperimentArmConfig>(it) }
        }.getOrNull()
    )

    private fun ResultSet.toPosition(): PaperPositionRecord = PaperPositionRecord(
        id = getString("id"),
        portfolioId = getString("portfolio_id"),
        symbol = getString("symbol"),
        stockName = getString("stock_name"),
        secId = getString("sec_id"),
        quantity = getInt("quantity"),
        availableQuantity = getInt("available_quantity"),
        averageCost = getDouble("average_cost"),
        totalCost = getDouble("total_cost"),
        marketPrice = getDouble("market_price"),
        marketValue = getDouble("market_value"),
        realizedPnl = getDouble("realized_pnl"),
        unrealizedPnl = getDouble("unrealized_pnl"),
        unrealizedPnlPct = getDouble("unrealized_pnl_pct"),
        weightRatio = getDouble("weight_ratio"),
        lastBuyTradeDate = getString("last_buy_trade_date"),
        priceDataStatus = DataQualityStatus.entries.firstOrNull { it.name == getString("price_data_status") }
            ?: DataQualityStatus.NORMAL,
        lastPriceDate = getString("last_price_date"),
        latestAiAction = getString("latest_ai_action"),
        latestAiDecisionDate = getString("latest_ai_decision_date"),
        openedAt = getString("opened_at"),
        updatedAt = getString("updated_at")
    )

    private fun ResultSet.toOrder(): PaperOrderRecord = PaperOrderRecord(
        id = getString("id"),
        portfolioId = getString("portfolio_id"),
        decisionId = getString("decision_id"),
        analysisRunId = getString("analysis_run_id"),
        symbol = getString("symbol"),
        stockName = getString("stock_name"),
        side = OrderSide.entries.firstOrNull { it.name == getString("side") } ?: OrderSide.BUY,
        orderType = OrderType.entries.firstOrNull { it.name == getString("order_type") } ?: OrderType.NEXT_SESSION_OPEN,
        decisionAction = DecisionAction.entries.firstOrNull { it.name == getString("decision_action") }
            ?: DecisionAction.BUY,
        decisionDate = getString("decision_date"),
        effectiveTradeDate = getString("effective_trade_date"),
        expireDate = getString("expire_date"),
        requestedQuantity = getInt("requested_quantity"),
        filledQuantity = getInt("filled_quantity"),
        remainingQuantity = getInt("remaining_quantity"),
        referencePrice = getDouble("reference_price"),
        expectedPrice = getDouble("expected_price"),
        limitPrice = getObject("limit_price")?.let { (it as Number).toDouble() },
        aiRequestedLimitPrice = runCatching { getObject("ai_requested_limit_price")?.let { (it as Number).toDouble() } }.getOrNull(),
        limitAdjustmentNote = runCatching { getString("limit_adjustment_note") }.getOrNull(),
        executedPrice = getObject("executed_price")?.let { (it as Number).toDouble() },
        frozenCashAmount = getDouble("frozen_cash_amount"),
        lastFillTradeDate = getString("last_fill_trade_date"),
        status = PaperOrderStatus.entries.firstOrNull { it.name == getString("status") } ?: PaperOrderStatus.PENDING,
        rejectReason = getString("reject_reason"),
        cancelReasonCode = runCatching {
            getString("cancel_reason_code")?.let { s -> OrderCancelReason.entries.firstOrNull { it.name == s } }
        }.getOrNull(),
        idempotencyKey = getString("idempotency_key"),
        createdAt = getString("created_at"),
        updatedAt = getString("updated_at"),
        executionRuleVersion = getString("execution_rule_version"),
        feeConfigVersion = getString("fee_config_version"),
        slippageConfigVersion = getString("slippage_config_version"),
        modelId = getString("model_id"),
        promptVersion = getString("prompt_version"),
        strategyVersion = getString("strategy_version")
    )

    private fun ResultSet.toOrderEvent(): PaperOrderEventRecord = PaperOrderEventRecord(
        id = getString("id"),
        orderId = getString("order_id"),
        fromStatus = getString("from_status")?.let { s -> PaperOrderStatus.entries.firstOrNull { it.name == s } },
        toStatus = PaperOrderStatus.entries.firstOrNull { it.name == getString("to_status") }
            ?: PaperOrderStatus.CREATED,
        reason = getString("reason"),
        detailJson = getString("detail_json"),
        createdAt = getString("created_at")
    )

    private fun ResultSet.toFill(): PaperFillRecord = PaperFillRecord(
        id = getString("id"),
        orderId = getString("order_id"),
        portfolioId = getString("portfolio_id"),
        decisionId = getString("decision_id"),
        symbol = getString("symbol"),
        stockName = getString("stock_name"),
        side = OrderSide.entries.firstOrNull { it.name == getString("side") } ?: OrderSide.BUY,
        filledQuantity = getInt("filled_quantity"),
        fillPrice = getDouble("fill_price"),
        grossAmount = getDouble("gross_amount"),
        commission = getDouble("commission"),
        stampDuty = getDouble("stamp_duty"),
        transferFee = getDouble("transfer_fee"),
        otherFees = getDouble("other_fees"),
        totalFees = getDouble("total_fees"),
        netCashChange = getDouble("net_cash_change"),
        realizedPnlDelta = getDouble("realized_pnl_delta"),
        holdingTradingDays = getObject("holding_trading_days")?.let { (it as Number).toInt() },
        tradeDate = getString("trade_date"),
        filledAt = getString("filled_at"),
        marketDataSnapshotId = getString("market_data_snapshot_id"),
        slippageRateUsed = getDouble("slippage_rate_used"),
        executionRuleVersion = getString("execution_rule_version"),
        feeConfigVersion = getString("fee_config_version"),
        modelId = getString("model_id"),
        promptVersion = getString("prompt_version"),
        strategyVersion = getString("strategy_version")
    )
}
