package com.atride.asm.data.repository

import com.atride.asm.core.model.AnalysisMessage
import com.atride.asm.data.ai.AiAnalysisService
import com.atride.asm.data.ai.AnalysisRequest
import com.atride.asm.data.local.db.AnalysisMessageDao
import com.atride.asm.data.local.db.AppMetaDao
import com.atride.asm.data.local.db.AppMetaEntity
import com.atride.asm.data.local.db.toDomain
import com.atride.asm.data.local.db.toEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

interface AnalysisRepository {
    fun getMessages(): Flow<List<AnalysisMessage>>
    suspend fun sendMessage(query: String, symbol: String? = null)
    suspend fun clearMessages() = Unit
}

class AnalysisRepositoryImpl(
    private val aiService: AiAnalysisService,
    private val messageDao: AnalysisMessageDao,
    private val appMetaDao: AppMetaDao
) : AnalysisRepository {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val seedMutex = Mutex()

    init {
        scope.launch { ensureSeeded() }
    }

    private suspend fun ensureSeeded() {
        seedMutex.withLock {
            if (appMetaDao.getValue(META_KEY_SEEDED) != null) return
            val baseTime = System.currentTimeMillis()
            val defaults = generateInitialConversation().mapIndexed { index, msg ->
                msg.toEntity(createdAt = baseTime + index)
            }
            messageDao.upsertAll(defaults)
            appMetaDao.upsert(AppMetaEntity(META_KEY_SEEDED, "1"))
        }
    }

    override fun getMessages(): Flow<List<AnalysisMessage>> =
        messageDao.observeAll().map { list -> list.map { it.toDomain() } }

    override suspend fun clearMessages() = withContext(Dispatchers.IO) {
        ensureSeeded()
        messageDao.deleteAll()
    }

    override suspend fun sendMessage(query: String, symbol: String?) = withContext(Dispatchers.IO) {
        ensureSeeded()
        val now = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
        val userTime = System.currentTimeMillis()
        val userMsg = AnalysisMessage(
            id = UUID.randomUUID().toString(),
            isFromUser = true,
            content = query,
            timestamp = now,
            stockSymbol = symbol
        )
        messageDao.upsert(userMsg.toEntity(createdAt = userTime))

        val response = aiService.analyze(
            AnalysisRequest(question = query, symbol = symbol)
        )
        val aiReply = AnalysisMessage(
            id = UUID.randomUUID().toString(),
            isFromUser = false,
            content = response.content,
            timestamp = now,
            stockSymbol = symbol,
            structuredFacts = response.structuredFacts,
            evidenceSourceTime = response.evidenceSourceTime,
            uncertaintyNote = response.uncertaintyNote
        )
        messageDao.upsert(aiReply.toEntity(createdAt = maxOf(System.currentTimeMillis(), userTime + 1)))
    }

    private fun generateInitialConversation(): List<AnalysisMessage> {
        return listOf(
            AnalysisMessage(
                id = "msg_1",
                isFromUser = false,
                content = "你好！我是你的 AI 盯盘助手。你可以向我追问今日异动原因、查询技术面异常背离，或直接用自然语言描述并创建监控条件。",
                timestamp = "09:30",
                structuredFacts = listOf(
                    "支持自然语言策略转化",
                    "行情异常归因结合量价与即时资讯",
                    "所有结论均提供数据依据与生成时间"
                )
            ),
            AnalysisMessage(
                id = "msg_2",
                isFromUser = true,
                content = "贵州茅台今天为什么突然放量上涨？",
                timestamp = "11:18"
            ),
            AnalysisMessage(
                id = "msg_3",
                isFromUser = false,
                content = "【异动归因分析】\n今日 11:10 起，贵州茅台（600519）突发放量拉升突破 1580 元。\n\n关键证据归纳：\n• 资金面：北向资金盘中净流入迅速扩大，特大单买入占比达 34%。\n• 板块效应：白酒及大消费权重指数同频异动，非个股孤立行为。\n• 情绪面：此前连续 4 个交易日缩量窄幅整固，存在短期技术反弹需求。",
                timestamp = "11:18",
                stockSymbol = "600519",
                structuredFacts = listOf(
                    "11:15 成交量放量达 20 日均值 2.3 倍",
                    "买卖五档大单净差 +1.85 亿",
                    "技术面站上 20 日均线 (1568.00)"
                ),
                evidenceSourceTime = "行情采集 11:15:00 / 分析生成 11:18:02",
                uncertaintyNote = "注意：目前尚无上市公司官方新公告披露，行情驱动力主要来源于资金轮动与估值修复。"
            )
        )
    }

    private companion object {
        const val META_KEY_SEEDED = "analysis_seeded"
    }
}
