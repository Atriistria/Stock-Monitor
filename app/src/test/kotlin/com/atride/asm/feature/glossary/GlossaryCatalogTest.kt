package com.atride.asm.feature.glossary

import androidx.compose.ui.graphics.Color
import com.atride.asm.feature.glossary.data.GlossaryCatalog
import com.atride.asm.feature.glossary.model.GlossaryCategory
import com.atride.asm.feature.glossary.ui.formatGlossaryRichText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GlossaryCatalogTest {

    @Test
    fun catalog_has80UniqueBilingualTermsCoveringAllCategories() {
        val terms = GlossaryCatalog.allTerms
        assertEquals(80, terms.size)

        val uniqueIds = terms.map { it.id }.toSet()
        assertEquals("Duplicate glossary term IDs detected", terms.size, uniqueIds.size)

        var categorySum = 0
        GlossaryCategory.entries.forEach { category ->
            val count = GlossaryCatalog.countByCategory(category)
            assertTrue("Category $category should contain at least 5 terms", count >= 5)
            categorySum += count
        }
        assertEquals(terms.size, categorySum)

        terms.forEach { term ->
            assertTrue("Blank id", term.id.isNotBlank())
            assertTrue("Blank badge for ${term.id}", term.badge.isNotBlank())
            assertTrue("Blank titleZh for ${term.id}", term.titleZh.isNotBlank())
            assertTrue("Blank titleEn for ${term.id}", term.titleEn.isNotBlank())
            assertTrue("Blank oneLinerZh for ${term.id}", term.oneLinerZh.isNotBlank())
            assertTrue("Blank oneLinerEn for ${term.id}", term.oneLinerEn.isNotBlank())
            assertTrue("Blank formulaOrRuleZh for ${term.id}", term.formulaOrRuleZh.isNotBlank())
            assertTrue("Blank formulaOrRuleEn for ${term.id}", term.formulaOrRuleEn.isNotBlank())
            assertTrue("Blank exampleAndAppUsageZh for ${term.id}", term.exampleAndAppUsageZh.isNotBlank())
            assertTrue("Blank exampleAndAppUsageEn for ${term.id}", term.exampleAndAppUsageEn.isNotBlank())
            assertTrue("Blank pitfallZh for ${term.id}", term.pitfallZh.isNotBlank())
            assertTrue("Blank pitfallEn for ${term.id}", term.pitfallEn.isNotBlank())
        }
    }

    @Test
    fun catalog_allRelatedIdsResolveAndNeverSelfReference() {
        GlossaryCatalog.allTerms.forEach { term ->
            term.relatedIds.forEach { relatedId ->
                assertFalse("Term ${term.id} self-references itself", relatedId == term.id)
                assertNotNull(
                    "Term ${term.id} references missing relatedId '$relatedId'",
                    GlossaryCatalog.findById(relatedId)
                )
            }
        }
    }

    @Test
    fun catalog_allInlineRichTextMarkersAreBalanced() {
        GlossaryCatalog.allTerms.forEach { term ->
            listOf(
                term.oneLinerZh,
                term.oneLinerEn,
                term.formulaOrRuleZh,
                term.formulaOrRuleEn,
                term.exampleAndAppUsageZh,
                term.exampleAndAppUsageEn,
                term.pitfallZh,
                term.pitfallEn
            ).forEach { field ->
                val boldCount = Regex("\\*\\*").findAll(field).count()
                assertEquals(
                    "Unbalanced ** bold marker in term ${term.id}: $field",
                    0,
                    boldCount % 2
                )
                val codeCount = field.count { it == '`' }
                assertEquals(
                    "Unbalanced ` code marker in term ${term.id}: $field",
                    0,
                    codeCount % 2
                )
            }
        }
    }

    @Test
    fun search_prioritizesExactTitlesBadgesAndColloquialAliases() {
        assertEquals("day_trading_t", GlossaryCatalog.search("做T").firstOrNull()?.id)
        assertEquals("day_trading_t", GlossaryCatalog.search("做t").firstOrNull()?.id)
        assertEquals("long_vs_short", GlossaryCatalog.search("做空").firstOrNull()?.id)
        assertEquals("long_vs_short", GlossaryCatalog.search("做多").firstOrNull()?.id)
        assertEquals("long_vs_short", GlossaryCatalog.search("short").firstOrNull()?.id)
        assertEquals("macd_indicator", GlossaryCatalog.search("MACD").firstOrNull()?.id)
        assertEquals("mfe_mae", GlossaryCatalog.search("MFE").firstOrNull()?.id)
        assertEquals("pe_ratio", GlossaryCatalog.search("PE").firstOrNull()?.id)
        assertEquals("st_delisting_risk", GlossaryCatalog.search("ST").firstOrNull()?.id)
        assertEquals("etf_basics", GlossaryCatalog.search("ETF").firstOrNull()?.id)
        assertEquals("slippage_liquidity", GlossaryCatalog.search("滑点").firstOrNull()?.id)

        val categoryOnly = GlossaryCatalog.search("", GlossaryCategory.TRADING_STRATEGIES)
        assertTrue(categoryOnly.isNotEmpty())
        assertTrue(categoryOnly.all { it.category == GlossaryCategory.TRADING_STRATEGIES })
    }

    @Test
    fun formatGlossaryRichText_parsesBoldAndInlineCodeSpans() {
        val formatted = formatGlossaryRichText(
            raw = "卖出**原有底仓**并核验 `RSI14 < 72` 条件",
            boldColor = Color.White,
            codeBg = Color.DarkGray,
            codeColor = Color.Cyan
        )
        assertEquals("卖出原有底仓并核验  RSI14 < 72  条件", formatted.text)
        assertEquals(2, formatted.spanStyles.size)
        assertFalse(formatted.text.contains("**"))
        assertFalse(formatted.text.contains("`"))
    }
}
