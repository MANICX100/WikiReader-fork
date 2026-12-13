package org.nsh07.wikireader.parser

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Typography
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.util.fastAny
import org.nsh07.wikireader.parser.ReferenceData.infoboxTemplates

private val imageLink = Regex(".*\\.(jpg|jpeg|png|svg|gif).*", RegexOption.IGNORE_CASE)
private val imageOption = Regex(
    "thumb|thumbnail|frame|frameless|border|baseline|class=.*|center|left|right|upright.*|.+px|alt=.*"
)

private fun imageBlock(link: String) = buildAnnotatedString {
    append("[[File:")
    append(link.substringAfter(':').substringBefore('|'))
    append('|')
    append(
        link.substringAfter('|').substringBeforeLast("]]").split('|')
            .filterNot(imageOption::matches).joinToString("|")
    )
    if ("class=skin-invert-image" in link) append("|invert")
}

/** Keep inline text in the source until a separate article block needs to be emitted. */
internal fun String.parseArticleSection(
    colorScheme: ColorScheme,
    typography: Typography,
    loadPage: (String) -> Unit,
    fontSize: Int,
    references: ArticleReferences,
    showRef: (String) -> Unit
): List<AnnotatedString> {
    val first = indexOfFirst { !it.isWhitespace() }
    val notes = startsWith("{{notelist", first, ignoreCase = true)
    if ((notes || startsWith("{{reflist", first, ignoreCase = true)) &&
        indexOf("}}", first).let { it >= 0 && it + 1 == indexOfLast { c -> !c.isWhitespace() } }
    ) {
        return references.rows(notes, fontSize) {
            toWikitextAnnotatedString(
                colorScheme, typography, loadPage, fontSize,
                references = references, depth = 1, showRef = showRef
            )
        }
    }
    val out = mutableListOf<AnnotatedString>()
    var start = 0
    var i = 0
    var depth = 0

    fun emitText() {
        out.add(
            substring(start, i).toWikitextAnnotatedString(
                colorScheme, typography, loadPage, fontSize, references = references, showRef = showRef
            )
        )
    }

    fun emitBlock(block: AnnotatedString, end: Int, skipNewline: Boolean = false) {
        emitText()
        out.add(block)
        i = if (skipNewline && getOrNull(end) == '\n') end + 1 else end
        start = i
    }

    while (i < length) {
        when (this[i]) {
            '<' -> {
                if (startsWith("<math", i, ignoreCase = true) &&
                    substring(i, minOf(length, i + 20)).substringBefore('>')
                        .contains("display", ignoreCase = true)
                ) {
                    val close = indexOf("</math>", i, ignoreCase = true)
                    if (close >= 0) {
                        val end = close + "</math>".length
                        emitBlock(AnnotatedString(substring(i, end)), end, skipNewline = true)
                        continue
                    }
                } else if (startsWith("<gallery", i)) {
                    val close = indexOf("</gallery>", i)
                    val end = if (close < 0) length else close + "</gallery>".length
                    val gallery = if (close < 0) substring(i) else substring(i, close)
                    emitBlock(AnnotatedString(gallery), end, skipNewline = true)
                    continue
                }
            }
            '[' -> if (depth == 0 && getOrNull(i + 1) == '[') {
                val link = substringMatchingParen('[', ']', i)
                if (':' in link && imageLink.matches(link)) {
                    emitBlock(imageBlock(link), i + link.length)
                    continue
                }
            }
            '{' -> {
                if (getOrNull(i + 1) == '|') {
                    val table = substringMatchingParen('{', '}', i)
                    val nested = table.indexOf("{|", 2)
                    val content = if (nested < 0) table
                        else table.substringMatchingParen('{', '}', nested)
                    emitBlock(AnnotatedString(content), i + table.length, skipNewline = true)
                    continue
                }
                if (depth == 0 && getOrNull(i + 1) == '{' &&
                    infoboxTemplates.fastAny { startsWith(it, i, ignoreCase = true) }
                ) {
                    val box = substringMatchingParen('{', '}', i)
                    emitBlock(AnnotatedString(box), i + box.length)
                    continue
                }
                // An emitted block already consumed its closing brace.
                depth++
            }
            '}' -> if (depth > 0) depth--
        }
        i++
    }
    emitText()
    return out
}
