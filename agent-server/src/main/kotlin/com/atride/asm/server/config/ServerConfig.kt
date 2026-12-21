package com.atride.asm.server.config

import java.io.File
import java.util.Properties

data class ServerConfig(
    val host: String = "127.0.0.1",
    val port: Int = 8080,
    val dbPath: String = "data/agent_server",
    val deepSeekApiKey: String = "",
    val deepSeekBaseUrl: String = "https://api.deepseek.com",
    val deepSeekModel: String = "deepseek-flash",
    val deepSeekThinking: Boolean = true,
    val deepSeekReasoningEffort: String = "high",
    val allowClientKeyOverride: Boolean = true,
    val maxToolCalls: Int = 16,
    val maxIterations: Int = 20,
    val runTimeoutMs: Long = 240_000L,
    val toolTimeoutMs: Long = 15_000L,
    val maxConcurrentRuns: Int = 2,
    val maxTotalTokens: Int = 128_000,
    val schedulerEnabled: Boolean = true,
    val hithinkApiKey: String = "",
    val hithinkBaseUrl: String = "https://fuyao.aicubes.cn"
) {
    companion object {
        fun load(): ServerConfig {
            val localProps = loadLocalProperties()
            fun prop(name: String, default: String): String =
                System.getenv(name)?.trim()?.takeIf { it.isNotEmpty() }
                    ?: System.getProperty(name)?.trim()?.takeIf { it.isNotEmpty() }
                    ?: localProps.getProperty(name)?.trim()?.takeIf { it.isNotEmpty() }
                    ?: default

            return ServerConfig(
                host = prop("AGENT_SERVER_HOST", "127.0.0.1"),
                port = prop("AGENT_SERVER_PORT", "8080").toIntOrNull() ?: 8080,
                dbPath = prop("AGENT_DB_PATH", "data/agent_server"),
                deepSeekApiKey = prop("DEEPSEEK_API_KEY", ""),
                deepSeekBaseUrl = prop("DEEPSEEK_BASE_URL", "https://api.deepseek.com").trimEnd('/'),
                deepSeekModel = prop("DEEPSEEK_MODEL", "deepseek-flash"),
                deepSeekThinking = prop("DEEPSEEK_THINKING", "true").equals("true", ignoreCase = true),
                deepSeekReasoningEffort = when (prop("DEEPSEEK_REASONING_EFFORT", "high").lowercase()) {
                    "minimal", "low" -> "low"
                    "max", "ultra" -> "max"
                    else -> "high"
                },
                allowClientKeyOverride = prop("ALLOW_CLIENT_KEY_OVERRIDE", "true").equals("true", ignoreCase = true),
                maxToolCalls = prop("AGENT_MAX_TOOL_CALLS", "16").toIntOrNull()?.coerceIn(1, 30) ?: 16,
                maxIterations = prop("AGENT_MAX_ITERATIONS", "20").toIntOrNull()?.coerceIn(2, 30) ?: 20,
                runTimeoutMs = prop("AGENT_RUN_TIMEOUT_MS", "240000").toLongOrNull()?.coerceIn(15_000L, 600_000L)
                    ?: 240_000L,
                toolTimeoutMs = prop("AGENT_TOOL_TIMEOUT_MS", "15000").toLongOrNull()?.coerceIn(3_000L, 60_000L)
                    ?: 15_000L,
                maxConcurrentRuns = prop("AGENT_MAX_CONCURRENCY", "2").toIntOrNull()?.coerceIn(1, 8) ?: 2,
                maxTotalTokens = prop("AGENT_MAX_TOKENS", "128000").toIntOrNull()?.coerceIn(4_000, 512_000) ?: 128_000,
                schedulerEnabled = prop("AGENT_SCHEDULER_ENABLED", "true").equals("true", ignoreCase = true),
                hithinkApiKey = prop("HITHINK_FINANCE_API_KEY", ""),
                hithinkBaseUrl = prop("HITHINK_FINANCE_BASE_URL", "https://fuyao.aicubes.cn").trimEnd('/')
            )
        }

        private fun loadLocalProperties(): Properties {
            val props = Properties()
            val candidates = listOf(
                File("local.properties"),
                File("../local.properties")
            )
            for (file in candidates) {
                if (file.exists() && file.isFile) {
                    runCatching { file.inputStream().use { props.load(it) } }
                }
            }
            return props
        }
    }
}
