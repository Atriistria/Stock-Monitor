package com.atride.asm.feature.glossary.data

import com.atride.asm.feature.glossary.model.GlossaryCategory
import com.atride.asm.feature.glossary.model.GlossaryTerm

/**
 * 本地离线金融与股票术语百科索引库（零网络延迟，完整中英双语）：
 * - 共 80 条高频实战词条，覆盖盘口、A股制度、做多/做空/做T/打板策略、K线指标、财务估值、公告排雷、ETF/期权期货、风控复盘；
 * - 支持中英文标题、简称徽章（如 MACD / PE / T+1 / MFE）与口语别名（如 做T / 割肉 / 破净 / 逼空）加权即时检索。
 */
object GlossaryCatalog {

    val allTerms: List<GlossaryTerm> = TRADING_GLOSSARY_TERMS + RESEARCH_GLOSSARY_TERMS

    private val byIdMap: Map<String, GlossaryTerm> = allTerms.associateBy { it.id }

    fun findById(id: String): GlossaryTerm? = byIdMap[id]

    fun countByCategory(category: GlossaryCategory): Int =
        allTerms.count { it.category == category }

    fun search(
        query: String,
        category: GlossaryCategory? = null
    ): List<GlossaryTerm> {
        val base = if (category == null) allTerms else allTerms.filter { it.category == category }
        val q = query.trim().lowercase()
        if (q.isEmpty()) return base

        return base
            .mapNotNull { term ->
                val score = matchScore(term, q)
                if (score > 0) term to score else null
            }
            .sortedByDescending { it.second }
            .map { it.first }
    }

    private fun matchScore(term: GlossaryTerm, q: String): Int {
        val titleZh = term.titleZh.lowercase()
        val titleEn = term.titleEn.lowercase()
        val badge = term.badge.lowercase()
        if (badge == q || titleZh == q || titleEn == q) return 100
        if (term.aliases.any { it.lowercase() == q }) return 95
        if (titleZh.contains(q) || titleEn.contains(q) || badge.contains(q)) return 80
        if (term.aliases.any { it.lowercase().contains(q) }) return 70
        if (term.oneLinerZh.lowercase().contains(q) || term.oneLinerEn.lowercase().contains(q)) return 45
        if (term.formulaOrRuleZh.lowercase().contains(q) || term.formulaOrRuleEn.lowercase().contains(q)) return 30
        if (term.exampleAndAppUsageZh.lowercase().contains(q) || term.exampleAndAppUsageEn.lowercase().contains(q)) return 20
        if (term.pitfallZh.lowercase().contains(q) || term.pitfallEn.lowercase().contains(q)) return 15
        return 0
    }
}
