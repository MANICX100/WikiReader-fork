package org.nsh07.wikireader

import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.nsh07.wikireader.parser.ArticleReferences
import org.nsh07.wikireader.parser.buildRefList
import org.nsh07.wikireader.parser.parseArticleSection
import org.nsh07.wikireader.parser.splitNotInBraces

class ArticleSectionTest {
    private val colors = lightColorScheme()
    private val typography = Typography()

    private fun String.render(refs: ArticleReferences = buildRefList()) =
        parseArticleSection(colors, typography, {}, 16, refs, {})

    @Test
    fun consecutiveBlocksPreserveTextAndRecognizeImagesAfterInfoboxes() {
        val box = "{{Infobox planet|name={{lang|en|Earth}}}}"
        val table = "{|\n|-\n| cell\n|}"
        val math = "<math display=\"block\">x</math>"
        val input = "A$box[[File:Earth.jpg|thumb|Earth]]$table" +
            "B<gallery>Earth.png</gallery>C${math}D"
        assertEquals(
            listOf("A", box, "", "[[File:Earth.jpg|Earth", "", table, "B",
                "<gallery>Earth.png", "C", math, "D"),
            input.render().map { it.text }
        )
    }

    @Test
    fun referenceNumbersAreSharedAcrossSectionsAndIsolatedBetweenArticles() {
        val definition = "<ref name=\"a\">Source</ref>"
        val first = definition.buildRefList()
        val second = "<ref name=\"a\">Other</ref>".buildRefList()
        val use = "<ref name=\"a\"/>"
        val result = "See $use".render(first).single()
        assertEquals("See 1 ", result.text)
        assertEquals(BaselineShift.Superscript, result.spanStyles.single().item.baselineShift)
        assertEquals("1 ", use.render(second).single().text)
        assertEquals("1 2 ", "$definition<ref>Next</ref>".render(first).single().text)
        assertEquals("1.\t\tOther", "{{reflist}}".render(second).single().text)
        assertEquals("1.\t\tSource2.\t\tNext", "{{reflist}}".render(first).single().text)
    }

    @Test
    fun textRunsKeepInlineStylesAndLinkPositions() {
        val result = "地球 [[Earth|'''planet''']]<br/>and <small>moon</small>".render().single()
        assertEquals("地球 planet\nand moon", result.text)
        val link = result.getLinkAnnotations(0, result.length).single()
        assertEquals("planet", result.text.substring(link.start, link.end))
        assertTrue(result.spanStyles.any { it.item.fontWeight == FontWeight.Bold })
    }

    @Test
    fun malformedBlocksAndUnclosedTagsKeepTheirOwnTextOnly() {
        assertEquals(listOf("Before", "{|cell", ""), "Before{|cell".render().map { it.text })
        assertEquals("Beforetext", "Before<nowiki>text".render().single().text)
        assertEquals(listOf("", "[[a|b]]", "", "c"), "|[[a|b]]||c|".splitNotInBraces('|'))
    }
}
