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
import org.nsh07.wikireader.ui.homeScreen.viewModel.HomeSubscreen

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
        assertEquals(listOf("1.\t\tSource", "2.\t\tNext"), "{{reflist}}".render(first).map { it.text })
    }

    @Test
    fun explanatoryNotesReuseNamesAndPreserveNestedCitations() {
        val refs = ArticleReferences()
        val text = "{{efn|name=window}}{{efn|name = window |1=See [[A|B]]<ref>Source</ref>}}" +
            "{{efn|Another note}}{{efn|name=window}}<ref>Next</ref>"
        assertEquals("[a][a][b][a]2 ", text.render(refs).single().text)
        val notes = "{{Notelist|30em}}\n".render(refs)
        assertEquals(listOf("a.\t\tSee B1 ", "b.\t\tAnother note"), notes.map { it.text })
        assertEquals(2, notes.first().getLinkAnnotations(0, notes.first().length).size)
        assertEquals(listOf("1.\t\tSource", "2.\t\tNext"),
            "{{Reflist|30em}}".render(refs).map { it.text })
        assertTrue("{{Notelist}}".render().isEmpty())
    }

    @Test
    fun citationAndMagazineReferencesContainTheirTitles() {
        val refs = ArticleReferences()
        "<ref>{{citation |title=First}}</ref><ref>{{cite magazine |title=Second}}</ref>".render(refs)
        val rows = "{{Reflist|30em}}".render(refs)
        assertTrue("First" in rows[0].text)
        assertTrue("Second" in rows[1].text)
    }

    @Test
    fun expandedListsShiftOnlySubsequentHeadings() {
        val refs = ArticleReferences()
        "{{efn|Note}}<ref>A</ref><ref>B</ref>".render(refs)
        val article = HomeSubscreen.Article(
            extract = listOf(emptyList(), "Notes".render(), "{{notelist}}".render(refs),
                "References".render(), "{{reflist}}".render(refs), "After".render(), emptyList()),
            initiallyExpanded = true
        )
        assertEquals(2, article.headingIndex(2))
        assertEquals(4, article.headingIndex(3))
        assertEquals(7, article.headingIndex(4))
        article.expandedLists.remove(2)
        assertEquals(6, article.copy().headingIndex(4))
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
