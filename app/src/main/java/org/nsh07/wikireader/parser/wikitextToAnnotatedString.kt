package org.nsh07.wikireader.parser

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Typography
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastAny
import androidx.compose.ui.util.fastFilter
import androidx.compose.ui.util.fastForEach
import androidx.compose.ui.util.fastForEachIndexed
import androidx.compose.ui.util.fastMap
import com.github.tomtung.latex2unicode.LaTeX2Unicode
import org.nsh07.wikireader.data.LanguageData.alpha3CodeToAlpha2CodeMap
import org.nsh07.wikireader.data.LanguageData.countryNameToAlpha2CodeMap
import org.nsh07.wikireader.data.LanguageData.fifaCodeToAlpha3CodeMap
import org.nsh07.wikireader.data.countryFlag
import org.nsh07.wikireader.data.formatToHumanReadable
import org.nsh07.wikireader.data.langCodeToName
import org.nsh07.wikireader.parser.ReferenceData.refTemplates
import kotlin.math.min
import kotlin.text.Typography.bullet
import kotlin.text.Typography.mdash
import kotlin.text.Typography.nbsp
import kotlin.text.Typography.ndash

private const val MAGIC_SEP = "{{!}}"
private const val MAX_WIKITEXT_RECURSION_DEPTH = 64
private val NUMBERED_PARAMETER = "^\\s*\\d+\\s*=\\s*".toRegex()

private fun String.linkArgument(): String =
    if ('=' in this) replaceFirst(NUMBERED_PARAMETER, "").trim() else trim()

private val HATNOTE_LABEL =
    "^l(\\d+)\\s*=\\s*(.*)$".toRegex(setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
private val NAMED_PARAMETER =
    "^[a-zA-Z][\\w-]*\\s*=.*$".toRegex(RegexOption.DOT_MATCHES_ALL)
private val monthNames = listOf(
    "January", "February", "March", "April", "May", "June",
    "July", "August", "September", "October", "November", "December"
)

/**
 * Resolves hatnote template parameters into (target, label) links, supporting `lN=` display
 * labels (e.g. `{{main|Reacher season 1|l1=''Reacher'' season 1}}`).
 */
private fun hatnoteLinks(params: List<String>): List<Pair<String, String>> {
    val labels = mutableMapOf<Int, String>()
    val targets = mutableListOf<String>()

    params.forEach { param ->
        val label = HATNOTE_LABEL.find(param.trim())
        if (label != null) {
            labels[label.groupValues[1].toInt()] = label.groupValues[2].trim()
        } else {
            val target = param.linkArgument()
            if (target.isNotEmpty() && !target.matches(NAMED_PARAMETER)) targets.add(target)
        }
    }

    return targets.mapIndexed { index, target ->
        target.substringBefore(MAGIC_SEP) to
                (labels[index + 1] ?: target.substringAfter(MAGIC_SEP))
    }
}

/**
 * Converts Wikitext source code into an [AnnotatedString] that can be rendered by [androidx.compose.material3.Text]
 */
fun String.toWikitextAnnotatedString(
    colorScheme: ColorScheme,
    typography: Typography,
    loadPage: (String) -> Unit,
    fontSize: Int,
    newLine: Boolean = true,
    inIndentCode: Boolean = false,
    references: ArticleReferences = ArticleReferences(),
    depth: Int = 0,
    showRef: (String) -> Unit,
): AnnotatedString {
    if (isEmpty() || depth >= MAX_WIKITEXT_RECURSION_DEPTH) {
        // Fallback: avoid runaway recursion on pathological or malformed wikitext
        return AnnotatedString(this)
    }

    val hrChar = '─'
    val input = this
    var i = 0
    var number = 1 // Count for numbered lists

    var italic = false
    var bold = false

    val twas: String.() -> AnnotatedString = {
        this.toWikitextAnnotatedString(
            colorScheme,
            typography,
            loadPage,
            fontSize,
            references = references,
            depth = depth + 1,
            showRef = showRef
        )
    }

    val twasNoNewline: String.() -> AnnotatedString = {
        this.toWikitextAnnotatedString(
            colorScheme,
            typography,
            loadPage,
            fontSize,
            newLine = false,
            references = references,
            depth = depth + 1,
            showRef = showRef
        )
    }

    return buildAnnotatedString {
        while (i < input.length) {
            if (input[i] != '#') number = 1
            when (input[i]) {
                ' ' ->
                    if ((getOrNull(i - 1) == '\n' || i == 0) && !inIndentCode) {
                        val curr = input.sliceBefore(i + 1, '\n')
                        withStyle(
                            SpanStyle(
                                fontFamily = FontFamily.Monospace,
                                color = colorScheme.onSurfaceVariant
                            )
                        ) {
                            append(
                                curr.toWikitextAnnotatedString(
                                    colorScheme,
                                    typography,
                                    loadPage,
                                    fontSize,
                                    inIndentCode = true,
                                    references = references,
                                    depth = depth + 1,
                                    showRef = showRef
                                )
                            )
                        }
                        i += curr.length
                    } else append(input[i])

                '<' -> {
                    when {
                        input.startsWith("<nowiki>", i) -> {
                            val curr =
                                input.tagContent(i, "</nowiki>")
                            append(curr)
                            i += 8 + curr.length + 8
                        }

                        input.startsWith("<ref", i, ignoreCase = true) -> {
                            val open = input.substringMatchingParen('<', '>', i)
                            val citation: String
                            val index: Int
                            if (open.getOrNull(4) == '>') {
                                citation = input.tagContent(i, "</ref>")
                                index = references.add(citation)
                                i += 5 + citation.length + 5
                            } else {
                                val name = open.substringAfter("name=").removeSuffix(">")
                                    .trim(' ', '"', '/')
                                citation = references.named[name].orEmpty()
                                index = references.numberFor(citation)
                                i = if (open.endsWith("/>")) i + open.length - 1
                                else input.endBefore("</ref>", i) + 5
                            }
                            withLink(
                                LinkAnnotation.Url(
                                    "",
                                    TextLinkStyles(SpanStyle(color = colorScheme.primary))
                                ) { showRef(citation) }
                            ) {
                                withStyle(
                                    SpanStyle(
                                        baselineShift = BaselineShift.Superscript,
                                        fontSize = (fontSize - 4).sp
                                    )
                                ) { append("$index ") }
                            }
                        }

                        input.startsWith("<br", i, ignoreCase = true) -> {
                            append('\n')
                            i = input.endBefore(">", i)
                        }

                        input.startsWith("<hr", i, ignoreCase = true) -> {
                            append('\n')
                            repeat(5) { append(hrChar) }
                            append('\n')
                            i = input.endBefore(">", i)
                        }

                        input.startsWith("<u>", i) -> {
                            val curr = input.tagContent(i, "</u>")
                            withStyle(SpanStyle(textDecoration = TextDecoration.Underline)) {
                                append(curr.twasNoNewline())
                            }
                            i += 3 + curr.length + 3
                        }

                        input.startsWith("<div", i) -> {
                            val divTag = input.sliceBefore(i, ">")
                            val curr = input.tagContent(i, "</div>")
                            append(
                                curr.twasNoNewline()
                            )
                            i += divTag.length + 1 + curr.length + 5
                        }

                        input.startsWith("<section", i) -> {
                            val curr = input.sliceBefore(i, ">")
                            i += curr.length
                        }

                        input.startsWith("<noinclude>", i) -> {
                            val curr =
                                input.tagContent(i, "</noinclude>")
                            append(curr.twasNoNewline())
                            i += 11 + curr.length + 11
                        }

                        input.startsWith("<code>", i) -> {
                            val curr = input.tagContent(i, "</code>")
                            withStyle(
                                SpanStyle(
                                    fontFamily = FontFamily.Monospace,
                                    color = colorScheme.onSurfaceVariant
                                )
                            ) { append(curr.twasNoNewline()) }
                            i += 6 + curr.length + 6
                        }

                        input.startsWith("<syntaxhighlight", i) -> {
                            val curr =
                                input.tagContent(i, "</syntaxhighlight>")
                            withStyle(
                                SpanStyle(
                                    fontFamily = FontFamily.Monospace,
                                    color = colorScheme.onSurfaceVariant
                                )
                            ) { append(curr) }
                            i = input.endBefore(">", i) + curr.length + 18
                        }

                        input.startsWith("<sub>", i) -> {
                            val curr = input.tagContent(i, "</sub>")
                            withStyle(
                                SpanStyle(
                                    baselineShift = BaselineShift.Subscript,
                                    fontSize = (fontSize - 4).sp
                                )
                            ) { append(curr.twasNoNewline()) }
                            i += 5 + curr.length + 5
                        }

                        input.startsWith("<var>", i) -> {
                            val curr = input.tagContent(i, "</var>")
                            append("''$curr''".twasNoNewline())
                            i += 5 + curr.length + 5
                        }

                        input.startsWith("<sup>", i) -> {
                            val curr = input.tagContent(i, "</sup>")
                            withStyle(
                                SpanStyle(
                                    baselineShift = BaselineShift.Superscript,
                                    fontSize = (fontSize - 4).sp
                                )
                            ) { append(curr.twasNoNewline()) }
                            i += 5 + curr.length + 5
                        }

                        input.startsWith("<small>", i) -> {
                            val curr = input.tagContent(i, "</small>")
                            withStyle(SpanStyle(fontSize = (fontSize - 4).sp)) {
                                append(curr.twasNoNewline())
                            }
                            i += 7 + curr.length + 7
                        }

                        input.startsWith("<math", i, ignoreCase = true) -> {
                            val closeIndex = input.indexOf("</math>", i, ignoreCase = true)
                            val openEnd = input.indexOf('>', i)
                            if (openEnd in i until closeIndex) {
                                val content = input.substring(openEnd + 1, closeIndex)
                                val isDisplay = input.substring(i, openEnd).contains("display", true)

                                if (isDisplay) {
                                    append("\t\t")
                                }
                                
                                val converted = try {
                                    LaTeX2Unicode.convert(content).replace(' ', nbsp)
                                } catch (e: Exception) {
                                    content // Fallback to raw LaTeX if conversion fails
                                }
                                
                                withStyle(SpanStyle(fontFamily = FontFamily.Serif)) {
                                    append(converted)
                                }
                                i = closeIndex + 6 // +6 because loop will add +1
                            } else {
                                append(input[i])
                            }
                        }

                        input.startsWith("<blockquote", i) -> {
                            val curr =
                                input.tagContent(i, "</blockquote>")
                            withStyle(
                                ParagraphStyle(
                                    textIndent = TextIndent(
                                        firstLine = 16.sp,
                                        restLine = 16.sp
                                    )
                                )
                            ) {
                                withStyle(SpanStyle(color = colorScheme.onSurfaceVariant)) {
                                    append('\n')
                                    append(curr.twas())
                                    append('\n')
                                }
                            }
                            i += 12 + curr.length + 13
                        }

                        input.startsWith("<!--", i) -> {
                            val curr = input.substringMatchingParen('<', '>', i)
                            i += curr.length - 1
                        }

                        else -> {
                            append(input[i])
                        }
                    }
                }

                '{' ->
                    if (input.getOrNull(i + 1) == '{') {
                        val currSubstring =
                            substringMatchingParen('{', '}', i).substringBeforeLast("}}")
                        val refTemplate = refTemplates.firstOrNull { currSubstring.startsWith(it, true) }
                        when {
                            refTemplate != null -> {
                                val text =
                                    if (currSubstring.startsWith("$refTemplate book", true)) {
                                        val params = mutableMapOf<String, String>()

                                        // Extract inside of {{Cite book ...}}
                                        val content =
                                            currSubstring.substringAfter('|').trim()

                                        // Split by pipes, then split each param by '='
                                        val parts = content.split("|")
                                        for (part in parts) {
                                            val (key, value) = part.split("=", limit = 2)
                                                .map { it.trim() }.let {
                                                    if (it.size == 2) it[0] to it[1] else return@let null
                                                } ?: continue
                                            params[key.lowercase()] = value
                                        }

                                        // Build citation text
                                        val first = params["first"]
                                        val last = params["last"]
                                        val author =
                                            listOfNotNull(last, first).joinToString().trim()
                                        if (params["script-title"] != null) params["title"] =
                                            params["script-title"] ?: ""
                                        val title =
                                            if (params["title"] != null)
                                                "''${params["title"]}''" + if (params["edition"] != null) {
                                                    " (" + params["edition"]!! + " ed.)"
                                                } else ""
                                            else null

                                        listOfNotNull(
                                            "$author (${
                                                listOfNotNull(
                                                    params["date"],
                                                    params["year"]
                                                ).joinToString()
                                            })",
                                            title,
                                            params["publisher"],
                                            params["isbn"]?.let { "[[ISBN]] $it" }
                                        )
                                            .fastFilter { it.isNotBlank() }
                                            .joinToString(". ")
                                            .plus(".")
                                            .trim()
                                            .twas()
                                    } else if (
                                        currSubstring.startsWith("$refTemplate web", true) ||
                                        currSubstring.startsWith("$refTemplate news", true) ||
                                        currSubstring.startsWith("$refTemplate AV media", true) ||
                                        currSubstring.startsWith("$refTemplate press release", true)
                                    ) {
                                        val params = mutableMapOf<String, String>()

                                        // Extract inside of {{Cite ...}}
                                        val content =
                                            currSubstring.substringAfter('|').trim()

                                        // Split by pipes, then split each param by '='
                                        val parts = content.split("|")
                                        for (part in parts) {
                                            val (key, value) = part.split("=", limit = 2)
                                                .map { it.trim() }.let {
                                                    if (it.size == 2) it[0] to it[1] else return@let null
                                                } ?: continue
                                            params[key.lowercase()] = value
                                        }

                                        // Build citation text
                                        val first = params["first"]
                                        val last = params["last"]
                                        val author =
                                            listOfNotNull(last, first).joinToString().trim()
                                        if (params["script-title"] != null) params["title"] =
                                            params["script-title"] ?: ""
                                        var title =
                                            if (params["title"] != null)
                                                "''${params["title"]}''" + if (params["edition"] != null) {
                                                    " (" + params["edition"]!! + " ed.)"
                                                } else ""
                                            else null
                                        if (params["trans-title"] != null) title += " [${params["trans-title"]}]"

                                        listOfNotNull(
                                            "$author (${
                                                listOfNotNull(
                                                    params["date"],
                                                    params["year"]
                                                ).joinToString()
                                            })".takeIf { it.trim('(', ')').isNotBlank() },
                                            if (params["url"] == null) title.takeIf {
                                                it?.trim('"')?.isNotBlank() == true
                                            }
                                            else "[${params["url"]} $title]".takeIf {
                                                it.trim('"').isNotBlank()
                                            },
                                            params["website"],
                                            "''${params["work"] ?: ""}''".takeIf {
                                                it.trim('\'').isNotBlank()
                                            },
                                            params["publisher"],
                                            "[${params["archive-url"]} Archived] ${params["archive-date"]}".takeIf { params["archive-url"] != null },
                                            "via ${params["via"]}".takeIf { params["via"] != null }
                                        )
                                            .fastFilter { it.isNotBlank() }
                                            .joinToString(". ")
                                            .plus(".")
                                            .trim()
                                            .twas()
                                    } else if (currSubstring.startsWith(
                                            "$refTemplate journal",
                                            true
                                        )
                                    ) {
                                        val params = mutableMapOf<String, String>()

                                        // Extract inside of {{Cite journal ...}}
                                        val content =
                                            currSubstring.substringAfter('|').trim()

                                        // Split by pipes, then split each param by '='
                                        val parts = content.split("|")
                                        for (part in parts) {
                                            val (key, value) = part.split("=", limit = 2)
                                                .map { it.trim() }.let {
                                                    if (it.size == 2) it[0] to it[1] else return@let null
                                                } ?: continue
                                            params[key.lowercase()] = value
                                        }

                                        // Build citation text
                                        val first = params["first"]
                                        val last = params["last"]
                                        val author =
                                            listOfNotNull(last, first).joinToString().trim()
                                        if (params["script-title"] != null) params["title"] =
                                            params["script-title"] ?: ""
                                        val title =
                                            if (params["title"] != null)
                                                "''${params["title"]}''" + if (params["edition"] != null) {
                                                    " (" + params["edition"]!! + " ed.)"
                                                } else ""
                                            else null
                                        val volume =
                                            "'''${params["volume"]}'''${" (${params["issue"]})".takeIf { params["issue"] != null } ?: ""}${": ${params["pages"]}".takeIf { params["pages"] != null } ?: ""}".takeIf { params["volume"] != null }

                                        listOfNotNull(
                                            "$author (${
                                                listOfNotNull(
                                                    params["date"],
                                                    params["year"]
                                                ).joinToString()
                                            })",
                                            if (params["url"] == null) title.takeIf {
                                                it?.trim('"')?.isNotBlank() == true
                                            }
                                            else "[${params["url"]} $title]".takeIf {
                                                it.trim('"').isNotBlank()
                                            },
                                            "''${params["journal"]}''".takeIf { params["journal"] != null },
                                            volume,
                                            params["publisher"],
                                            "[[ISSN]] ${params["issn"]}".takeIf { params["issn"] != null },
                                            "[[Bibcode]]:${params["bibcode"]}".takeIf { params["bibcode"] != null },
                                            "[[Doi_(identifier)|doi]]:${params["doi"]}".takeIf { params["doi"] != null },
                                            "[[PMC]]:${params["PMC"]}".takeIf { params["PMC"] != null },
                                            "[[PMID]]:${params["PMID"]}".takeIf { params["PMID"] != null },
                                        )
                                            .fastFilter { it.isNotBlank() }
                                            .joinToString(". ")
                                            .plus(".")
                                            .trim()
                                            .twas()
                                    } else AnnotatedString(currSubstring)
                                append(text)
                            }

                            currSubstring.startsWith("{{abbr", ignoreCase = true) -> {
                                val curr = currSubstring.substringAfter('|', "").substringBefore('|')
                                append(curr.twas())
                            }

                            currSubstring.startsWith("{{TableTBA", ignoreCase = true) -> {
                                append("<small>TBA</small>".twas())
                            }

                            currSubstring.startsWith("{{efn", ignoreCase = true) -> {
                                val curr = currSubstring.substringAfter('|', "")
                                curr.twas()
                            }

                            currSubstring.startsWith("{{convert", ignoreCase = true) ||
                                    currSubstring.startsWith("{{cvt", ignoreCase = true)
                                -> {
                                val curr = currSubstring.substringAfter('|')
                                val currSplit = curr.split('|')
                                var toAdd = ""
                                toAdd += currSplit[0]
                                toAdd += if (currSplit[1] in listOf("-", "to", "and")) {
                                    " " + currSplit[1] + " " + currSplit[2] + " " + currSplit[3]
                                } else {
                                    " " + currSplit[1]
                                }
                                append(toAdd)
                            }

                            currSubstring.startsWith("{{mono|", ignoreCase = true) -> {
                                val curr = currSubstring.substringAfter('|')
                                withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) {
                                    append(curr.twas())
                                }
                            }

                            currSubstring.startsWith("{{math", ignoreCase = true) ||
                                    currSubstring.startsWith("{{mvar", ignoreCase = true)
                                -> {
                                val curr = currSubstring.substringAfter('|', "").removePrefix("1=")
                                withStyle(SpanStyle(fontFamily = FontFamily.Serif)) {
                                    append(curr.replace(' ', nbsp).twas())
                                }
                            }

                            currSubstring.startsWith("{{val", ignoreCase = true) -> {
                                val curr = currSubstring.substringAfter('|', "").substringBefore('|')
                                append(curr.twas())
                            }

                            currSubstring.startsWith("{{var", ignoreCase = true) -> {
                                val curr = currSubstring.substringAfter('|', "")
                                append("''$curr''".twas())
                            }

                            arrayOf("{{small", "{{smaller", "{{petit", "{{hw-small", "{{sma").any {
                                currSubstring.startsWith(it, ignoreCase = true)
                            } -> {
                                val curr = currSubstring.substringAfter('|', "")
                                withStyle(SpanStyle(fontSize = (fontSize - 2).sp)) {
                                    append(curr.twas())
                                }
                            }

                            currSubstring.startsWith("{{main", ignoreCase = true) -> {
                                val links =
                                    hatnoteLinks(currSubstring.substringAfter('|').split('|'))
                                withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                                    append("Main article")
                                    if (links.size > 1) append("s: ")
                                    else append(": ")
                                    links.fastForEachIndexed { index, (target, label) ->
                                        append(
                                            "[[$target|${label.replace("#", " § ")}]]".twas()
                                        )
                                        if (index == links.size - 2 && links.size > 1) append(
                                            ", and "
                                        )
                                        else if (index < links.size - 1) append(", ")
                                    }
                                }
                                append('\n')
                            }

                            currSubstring.startsWith("{{see also", ignoreCase = true) -> {
                                val links = hatnoteLinks(
                                    currSubstring.substringAfter('|').split('|')
                                        .filterNot { it.startsWith('#') }
                                )
                                withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                                    append("See also: ")
                                    links.fastForEachIndexed { index, (target, label) ->
                                        append(
                                            "[[$target|${label.replace("#", " § ")}]]".twas()
                                        )
                                        if (index == links.size - 2 && links.size > 1) append(
                                            ", and "
                                        )
                                        else if (index < links.size - 1) append(", ")
                                    }
                                }
                            }

                            currSubstring.startsWith("{{date", ignoreCase = true) -> {
                                val curr = currSubstring.substringAfter('|')
                                val splitList = curr.split('|')
                                if (splitList.size < 3) {
                                    append(splitList[0])
                                } else {
                                    append(splitList[0])
                                    append(' ')
                                    append(splitList[1])
                                    append(' ')
                                    append(splitList[2])
                                }
                            }

                            currSubstring.startsWith("{{dfn", true) -> {
                                val curr = currSubstring.substringAfter('|', "")
                                append("'''$curr'''".twas())
                            }

                            currSubstring.startsWith("{{distinguish", ignoreCase = true) -> {
                                val textSpecified =
                                    currSubstring.contains("text=") || currSubstring.contains("text =")
                                val curr =
                                    if (textSpecified) currSubstring.substringAfter('=').trim()
                                    else currSubstring.substringAfter('|')
                                val splitList =
                                    if (textSpecified) listOf(curr)
                                    else curr.split('|')
                                withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                                    append("Not to be confused with ")
                                    if (!textSpecified) splitList.fastForEachIndexed { index, it ->
                                        append(
                                            "[[${it.substringBefore(MAGIC_SEP)}|${
                                                it.substringAfter(
                                                    MAGIC_SEP
                                                ).replace("#", " § ")
                                            }]]".twas()
                                        )
                                        if (index == splitList.size - 2 && splitList.size > 1) append(
                                            ", or "
                                        )
                                        else if (index < splitList.size - 1) append(", ")
                                    } else append(splitList[0].twas())
                                    append('.')
                                }
                            }

                            currSubstring.startsWith("{{redirect-distinguish", true) -> {
                                val splitList = currSubstring.substringAfter('|').split('|')
                                append("\"${splitList.getOrNull(0)}\" redirects here; not to be confused with ")
                                splitList.subList(1, splitList.size)
                                    .fastForEachIndexed { index: Int, it: String ->
                                        append(
                                            "[[${it.substringBefore(MAGIC_SEP)}|${
                                                it.substringAfter(
                                                    MAGIC_SEP
                                                )
                                            }]]".twas()
                                        )

                                        if (index == splitList.size - 2 && splitList.size > 2) append(
                                            ", or "
                                        )
                                        else if (index < splitList.size - 2) append(", ")
                                    }
                                append('.')
                            }

                            currSubstring.startsWith("{{format price", true) -> {
                                val curr =
                                    currSubstring.substringAfter('|', "").substringBefore('|')
                                append(
                                    if (curr.contains('.')) curr.toDoubleOrNull()
                                        ?.formatToHumanReadable() ?: curr.twas()
                                    else curr.toLongOrNull()?.formatToHumanReadable() ?: curr.twas()
                                )
                            }

                            currSubstring.startsWith("{{for", true) -> {
                                val splitList = currSubstring.substringAfter('|').split('|')
                                    .fastFilter { !it.contains('=') }
                                if (splitList.size > 1) {
                                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                                        append("For ${splitList[0]}, see ")
                                        splitList.subList(1, splitList.size)
                                            .fastForEachIndexed { index: Int, it: String ->
                                                append(
                                                    "[[${it.substringBefore(MAGIC_SEP)}|${
                                                        it.substringAfter(
                                                            MAGIC_SEP
                                                        )
                                                    }]]".twas()
                                                )

                                                if (index == splitList.size - 2 && splitList.size > 2) append(
                                                    ", and "
                                                )
                                                else if (index < splitList.size - 2) append(", ")
                                            }
                                        append('.')
                                    }
                                }
                            }

                            currSubstring.startsWith("{{about", true) -> {
                                val splitList = currSubstring.substringAfter('|').split('|')
                                withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                                    when {
                                        currSubstring.matches("\\{\\{[Aa]bout\\|\\|[^|]+\\|[^|]+".toRegex()) -> {
                                            append(
                                                "''For ${splitList[1]}, see [[${
                                                    splitList[2].replace(
                                                        MAGIC_SEP,
                                                        "|"
                                                    )
                                                }]]''".twas()
                                            )
                                        }

                                        currSubstring.matches("\\{\\{[Aa]bout\\|\\|\\|[^|]+".toRegex()) -> {
                                            append(
                                                "''For other uses, see [[${
                                                    splitList.last().replace(MAGIC_SEP, "|")
                                                }]]''".twas()
                                            )
                                        }

                                        currSubstring.matches("\\{\\{[Aa]bout\\|[^|]+\\|\\|[^|]+".toRegex()) -> {
                                            append(
                                                "''This article is about ${splitList[0]}. For other uses, see [[${
                                                    splitList[2].replace(
                                                        MAGIC_SEP,
                                                        "|"
                                                    )
                                                }]]''".twas()
                                            )
                                        }

                                        currSubstring.matches("\\{\\{[Aa]bout\\|[^|]+\\|\\|[^|]+\\|and\\|[^|]+".toRegex()) -> {
                                            append(
                                                "''This article is about ${splitList[0]}. For other uses, see [[${
                                                    splitList[2].replace(
                                                        MAGIC_SEP,
                                                        "|"
                                                    )
                                                }]] and [[${
                                                    splitList[4].replace(
                                                        MAGIC_SEP,
                                                        "|"
                                                    )
                                                }]].''".twas()
                                            )
                                        }

                                        currSubstring.matches("\\{\\{[Aa]bout\\|[^|]+\\|[^|]+\\|[^|]+".toRegex()) -> {
                                            append(
                                                "''This article is about ${splitList[0]}. For ${splitList[1]}, see [[${
                                                    splitList[2].replace(
                                                        MAGIC_SEP,
                                                        "|"
                                                    )
                                                }]].''".twas()
                                            )
                                        }

                                        currSubstring.matches("\\{\\{[Aa]bout\\|[^|]+\\|[^|]+\\|[^|]+\\|and\\|[^|]+".toRegex()) -> {
                                            append(
                                                "''This article is about ${splitList[0]}. For ${splitList[1]}, see [[${
                                                    splitList[2].replace(
                                                        MAGIC_SEP,
                                                        "|"
                                                    )
                                                }]] and [[${
                                                    splitList[4].replace(
                                                        MAGIC_SEP,
                                                        "|"
                                                    )
                                                }]].''".twas()
                                            )
                                        }

                                        currSubstring.matches("\\{\\{[Aa]bout\\|[^|]+\\|[^|]+\\|[^|]+\\|[^|]+\\|[^|]+".toRegex()) -> {
                                            append(
                                                "''This article is about ${splitList[0]}. For ${splitList[1]}, see [[${
                                                    splitList[2].replace(
                                                        MAGIC_SEP,
                                                        "|"
                                                    )
                                                }]]. For ${splitList[3]}, see [[${
                                                    splitList[4].replace(
                                                        MAGIC_SEP,
                                                        "|"
                                                    )
                                                }]].''".twas()
                                            )
                                        }
                                    }
                                }
                            }

                            currSubstring.startsWith("{{US$", true) -> {
                                if (currSubstring.contains('|')) {
                                    val curr = currSubstring.substringAfter('|', "")
                                    append("US$${curr.twas()}")
                                } else append("US$")
                            }

                            currSubstring.startsWith("{{USD", true) -> {
                                val amount = currSubstring.substringAfter('|', "").substringBefore('|')
                                append("\$$amount")
                            }

                            currSubstring.startsWith("{{Euro", true) -> {
                                val amount = currSubstring.substringAfter('|', "").substringBefore('|')
                                append("€$amount")
                            }

                            currSubstring.startsWith("{{JPY", true) -> {
                                val amount = currSubstring.substringAfter('|', "").substringBefore('|')
                                append("¥$amount")
                            }

                            currSubstring.startsWith("{{GBP", true) -> {
                                val amount = currSubstring.substringAfter('|', "").substringBefore('|')
                                append("£$amount")
                            }

                            listOf("{{start date", "{{end date").fastAny {
                                currSubstring.startsWith(it, true)
                            } -> {
                                val params = currSubstring.substringAfter('|', "")
                                    .splitNotInBraces('|', '{', '}')
                                    .fastMap { it.trim() }
                                    .fastFilter { it.isNotEmpty() && !it.contains('=') }
                                val year = params.getOrNull(0)
                                val month = params.getOrNull(1)?.toIntOrNull()
                                val day = params.getOrNull(2)?.toIntOrNull()
                                when {
                                    year != null && month != null && month in 1..12 && day != null ->
                                        append("${monthNames[month - 1]} $day, $year")

                                    year != null && month != null && month in 1..12 ->
                                        append("${monthNames[month - 1]} $year")

                                    year != null -> append(year)
                                }
                            }

                            currSubstring.startsWith("{{hatnote", ignoreCase = true) -> {
                                val curr = currSubstring.substringAfter('|', "").replace('\n', ' ')
                                append("''$curr''".twas())
                            }

                            currSubstring.startsWith("{{IPAc-en", ignoreCase = true) -> {
                                val curr = currSubstring.substringAfter('|').split('|')
                                    .filterNot { it.contains('=') }.joinToString("")
                                append("/${curr.replace(' ', nbsp)}/")
                            }

                            currSubstring.startsWith("{{langx", ignoreCase = true) -> {
                                val lang = langCodeToName(
                                    currSubstring.substringAfter('|').substringBefore('|').trim()
                                )
                                val text =
                                    currSubstring.substringAfter('|').substringAfter('|').split('|')
                                        .filterNot { it.contains('=') }.joinToString()
                                append("[[$lang|$lang]]: ".twas())
                                withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                                    append(
                                        text.twas()
                                    )
                                }
                            }

                            currSubstring.startsWith("{{lang|", ignoreCase = true) -> {
                                val curr = currSubstring.substringAfter('|')
                                withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                                    append(curr.substringAfter('|').substringBefore('|').twas())
                                }
                            }

                            currSubstring.startsWith("{{transliteration", true) -> {
                                val curr = currSubstring.substringAfterLast('|', "")
                                withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                                    append(curr.twas())
                                }
                            }

                            currSubstring.startsWith("{{IPA", ignoreCase = true) -> {
                                val curr = currSubstring.substringAfter('|')
                                withStyle(SpanStyle(fontSize = (fontSize - 2).sp)) {
                                    append("${langCodeToName(curr.substringBefore('|'))}: ")
                                }
                                append(
                                    "[${
                                        curr.substringAfter('|').substringBefore("|")
                                            .replace("|", "").replace(' ', nbsp)
                                    }]"
                                )
                            }

                            currSubstring.startsWith("{{respell", ignoreCase = true) -> {
                                val curr = currSubstring.substringAfter('|')
                                withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                                    append(curr.replace('|', '-'))
                                }
                            }

                            currSubstring.startsWith("{{BCE", ignoreCase = true) -> {
                                val curr = currSubstring.substringAfter('|').substringBefore('|')
                                append(curr)
                                append(nbsp)
                                append("BCE")
                            }

                            currSubstring.startsWith("{{blockquote", ignoreCase = true) -> {
                                val curr = currSubstring.substringAfter('|')
                                withStyle(
                                    ParagraphStyle(
                                        textIndent = TextIndent(
                                            firstLine = 16.sp,
                                            restLine = 16.sp
                                        )
                                    )
                                ) {
                                    withStyle(SpanStyle(color = colorScheme.onSurfaceVariant)) {
                                        append('\n')
                                        append(
                                            curr.substringAfter("text=")
                                                .substringBefore('=')
                                                .substringBeforeLast('|')
                                                .twas()
                                        )
                                        append('\n')
                                    }
                                }
                            }

                            currSubstring.startsWith("{{further", ignoreCase = true) -> {
                                val curr = currSubstring.substringAfter('|')
                                val splitList = curr.split('|').fastFilter { !it.contains('=') }
                                val topic = curr.substringAfter("topic=", "").substringBefore('|')
                                withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                                    append("Further")
                                    if (topic.isNotEmpty()) {
                                        append(" information on $topic")
                                        append(
                                            ": [[${
                                                curr.substringAfter('|').substringBefore('|')
                                                    .substringBefore('#')
                                            }]]\n".twas()
                                        )
                                    } else {
                                        append(" reading")
                                        append(
                                            ": [[${splitList.getOrNull(0)}]]\n".twas()
                                        )
                                    }
                                }
                            }

                            currSubstring.startsWith("{{rp", true) -> {
                                val curr = currSubstring.substringAfter('|', "")
                                append("<sup>:$curr </sup>".twas())
                            }

                            currSubstring.startsWith("{{isbn", true) -> {
                                val curr = currSubstring.substringAfter('|', "").split('|')
                                    .filterNot { it.contains('=') }.joinToString()
                                append("[[ISBN]] $curr".twas())
                            }

                            currSubstring.startsWith("{{sfrac") -> {
                                val curr = currSubstring.substringAfter('|', "")
                                val splitList = curr.split('|')
                                when (splitList.size) {
                                    3 -> append("${splitList[0]}<sup>${splitList[1]}</sup>/<sub>${splitList[2]}</sub>".twas())
                                    2 -> append("<sup>${splitList[0]}</sup>/<sub>${splitList[1]}</sub>".twas())
                                    1 -> append("<sup>1</sup>/<sub>${splitList[0]}</sub>".twas())
                                }
                            }

                            currSubstring.startsWith("{{as of", ignoreCase = true) -> {
                                val curr = currSubstring.substringAfter("{{")
                                append(curr.substringBefore('|'))
                                append(' ')
                                var date = ""
                                curr.substringAfter('|').split('|').fastForEach {
                                    if (it.toIntOrNull() != null) {
                                        date += it
                                        date += '/'
                                    }
                                }
                                append(date.trim('/'))
                            }

                            currSubstring.startsWith("{{unichar", ignoreCase = true) -> {
                                val curr =
                                    currSubstring.substringAfter('|', "").substringBefore('|')
                                append("<code>U+$curr</code> ".twas())
                                try {
                                    append(Character.toString(curr.toInt(16)))
                                } catch (_: Exception) {
                                }
                            }

                            currSubstring.startsWith("{{char", ignoreCase = true) -> {
                                append(currSubstring.substringAfter('|', "").twas())
                            }

                            currSubstring.startsWith("{{Nihongo", ignoreCase = true) -> {
                                val curr = currSubstring.substringAfter('|').split('|')
                                    .filterNot { it.contains('=') }.joinToString("|")
                                append(curr.twas())
                            }

                            currSubstring.startsWith("{{flagg", ignoreCase = true) -> {
                                val curr = currSubstring.substringAfter('|').substringAfter('|')
                                    .substringBefore('|')

                                when (curr.length) {
                                    3 -> append(
                                        countryFlag(alpha3CodeToAlpha2CodeMap[curr] ?: "")
                                                + ' '
                                    )

                                    else -> append(
                                        countryFlag(countryNameToAlpha2CodeMap[curr] ?: "")
                                                + ' '
                                    )
                                }
                                append(curr.twas())
                            }

                            currSubstring.startsWith("{{noflag", ignoreCase = true) -> {
                                val curr = currSubstring.substringAfter('|', "")
                                append(curr.twas())
                            }

                            listOf("{{nowrap", "{{nobr", "{{nobreak", "{{nwr", "{{nbr").fastAny {
                                currSubstring.startsWith(it, ignoreCase = true)
                            } -> {
                                val curr = currSubstring.substringAfter('|', "")
                                append(curr.replace(' ', nbsp).twas())
                            }

                            currSubstring.startsWith(
                                "{{spaced en dash",
                                ignoreCase = true
                            ) || currSubstring.startsWith("{{snd", ignoreCase = true)
                                -> {
                                append(nbsp)
                                append(ndash)
                                append(' ')
                            }

                            currSubstring.startsWith("{{empty section", ignoreCase = true) -> {
                                withStyle(
                                    SpanStyle(
                                        fontStyle = FontStyle.Italic,
                                        color = colorScheme.onSurfaceVariant
                                    )
                                ) {
                                    append("This section is empty. You can help by adding to it on Wikipedia.")
                                }
                            }

                            currSubstring.startsWith("{{\"|") -> {
                                val curr = currSubstring.substringAfter('|')
                                withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                                    append(curr.twas())
                                }
                            }

                            listOf("{{birth date", "{{death date").fastAny {
                                currSubstring.startsWith(it)
                            } -> {
                                val splitList = currSubstring
                                    .substringAfter('|')
                                    .splitNotInBraces('|')
                                    .fastFilter { !it.contains("df|mf".toRegex()) }
                                    .fastMap { it.substringAfter('=').trim() }

                                append(
                                    splitList
                                        .take(min(splitList.size, 3))
                                        .joinToString("/")
                                        .twas()
                                )
                            }

                            currSubstring.startsWith("{{unbulleted list", true) -> {
                                val splitList = currSubstring
                                    .substringAfter('|', "")
                                    .splitNotInBraces('|', '{', '}')
                                    .fastFilter { !it.trim().matches("[a-zA-Z_-]+\\s*=.*".toRegex()) }
                                    .fastMap { it.trim() }
                                    .joinToString("\n")

                                append(splitList.twas())
                            }

                            listOf(
                                "{{bulleted list",
                                "{{ulist",
                                "{{blist",
                                "{{bulleted",
                                "{{unordered list"
                            ).fastAny {
                                currSubstring.startsWith(it, true)
                            } -> {
                                val splitList = currSubstring
                                    .substringAfter('|', "")
                                    .splitNotInBraces('|')
                                    .fastMap {
                                        if (it.trim()
                                                .matches("\\d+=.+".toRegex(RegexOption.DOT_MATCHES_ALL))
                                        )
                                            it.substringAfter('=').trim()
                                        else it.trim()
                                    }
                                    .joinToString("\n* ")

                                append("* $splitList".twas())
                            }

                            currSubstring.startsWith("{{Transcluded section", true) -> {
                                val title =
                                    currSubstring.split('|').filter { it.contains("source=") }
                                        .joinToString().substringAfter('=')
                                append("''This section is transcluded from [[$title]]''".twas())
                            }

                            currSubstring.startsWith("{{fb", true) -> {
                                val country = currSubstring.substringAfter('|').substringBefore('|')

                                when (country.length) {
                                    3 -> append(
                                        countryFlag(
                                            alpha3CodeToAlpha2CodeMap[fifaCodeToAlpha3CodeMap[country.uppercase()]
                                                ?: country] ?: ""
                                        ) + " $country"
                                    )

                                    else -> append(
                                        countryFlag(
                                            countryNameToAlpha2CodeMap[country] ?: ""
                                        ) + " $country"
                                    )
                                }
                            }

                            currSubstring.startsWith("{{citation needed", true) -> {
                                append("<sup>[citation needed]</sup>".twas())
                            }

                            currSubstring.startsWith("{{url", true) -> {
                                val curr = currSubstring.substringAfter('|', "")
                                if (curr.matches(".+://.+".toRegex()))
                                    append("[$curr ${curr.substringAfter("//")}]".twas())
                                else append("[https://$curr $curr]".twas())
                            }

                            currSubstring.startsWith("{{Starbox begin", ignoreCase = true) -> {
                                val templateLength = currSubstring.length
                                i = input.indexOf(
                                    "{{starbox end}}",
                                    i,
                                    ignoreCase = true
                                ) - templateLength + 15
                            }

                            currSubstring.startsWith(
                                "{{lahirmati",
                                true
                            ) -> { // Indonesian template for date of birth and death
                                val curr =
                                    currSubstring.substringAfter('|').substringAfter('|').split('|')
                                if (curr.size <= 3) {
                                    append("lahir " + curr.joinToString("/").twas())
                                } else append(
                                    "${
                                        curr.subList(0, min(curr.size, 3)).joinToString("/").twas()
                                    } $ndash ${curr.subList(3, curr.size).joinToString("/")}"
                                )
                            }

                            listOf("{{siglo", "{{segle").fastAny {
                                currSubstring.startsWith(it, true)
                            } -> {
                                // Spanish/Catalan template for century
                                val first = currSubstring.substringAfter("{{").substringBefore('|')
                                val second = currSubstring.substringAfter('|').substringBefore('|')
                                append("$first <small>$second</small>".twas())
                            }

                            currSubstring.startsWith("{{romanes", true) -> {
                                // Spanish/Catalan template for roman numerals
                                val second = currSubstring.substringAfter('|').substringBefore('|')
                                append("<small>$second</small>".twas())
                            }

                            currSubstring.startsWith("{{tracce", true) -> {
                                // Italian template for music track lists
                                val splitList = currSubstring.substringAfter('|')
                                    .split('|')
                                    .fastMap { it.substringAfter('=').trim() }
                                    .chunked(2)

                                withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                                    splitList.fastForEach {
                                        append("${it.getOrNull(0)} $mdash ${it.getOrNull(1)}\n")
                                    }
                                }
                            }

                            currSubstring.startsWith("{{reflist", true) -> {
                                for (n in references.entries.indices) {
                                    val entry = references.entries[n]
                                    withStyle(
                                        ParagraphStyle(
                                            textIndent = TextIndent(restLine = 27.sp),
                                            lineHeight = (24 * (fontSize / 16.0)).toInt().sp,
                                            lineHeightStyle = LineHeightStyle(
                                                alignment = LineHeightStyle.Alignment.Center,
                                                trim = LineHeightStyle.Trim.None
                                            )
                                        )
                                    ) { append("${n + 1}.\t\t$entry".twas()) }
                                }
                            }

                            else -> {
                                val curr = input.getOrNull(i + 1 + currSubstring.length + 1)
                                if (curr == '\n') i++
                            }
                        }
                        i += currSubstring.length + 1
                    } else append(input[i])

                '&' ->
                    if (input.substring(i, min(i + 10, input.length)).contains(';')) {
                        val curr = input.substring(i, input.indexOf(';', i) + 1)
                        append(AnnotatedString.fromHtml(curr))
                        i += curr.length - 1
                    } else append(input[i])

                '*' ->
                    if ((i == 0 || input.getOrNull(i - 1) == '\n') && newLine) {
                        val bulletCount =
                            input.sliceBefore(i, ' ').count { it == '*' }
                        val curr = input.sliceBefore(i, '\n')
                        withStyle(
                            ParagraphStyle(
                                textIndent = TextIndent(restLine = (12 * bulletCount).sp),
                                lineHeight = (24 * (fontSize / 16.0)).toInt().sp,
                                lineHeightStyle = LineHeightStyle(
                                    alignment = LineHeightStyle.Alignment.Center,
                                    trim = LineHeightStyle.Trim.None
                                )
                            )
                        ) {
                            append("\t\t".repeat(bulletCount - 1))
                            append(bullet)
                            append("\t\t")
                            append(curr.substringAfterLast('*').trim().twas())
                        }
                        i += curr.length
                    } else append(input[i])

                '#' ->
                    if ((i == 0 || input.getOrNull(i - 1) == '\n') && newLine) {
                        val bulletCount =
                            input.sliceBefore(i, ' ').count { it == '#' }
                        val curr = input.sliceBefore(i, '\n')
                        withStyle(
                            ParagraphStyle(
                                textIndent = TextIndent(restLine = (27 * bulletCount).sp),
                                lineHeight = (24 * (fontSize / 16.0)).toInt().sp,
                                lineHeightStyle = LineHeightStyle(
                                    alignment = LineHeightStyle.Alignment.Center,
                                    trim = LineHeightStyle.Trim.None
                                )
                            )
                        ) {
                            append("\t\t".repeat(bulletCount - 1))
                            append("$number.")
                            append("\t\t")
                            append(curr.substringAfterLast('#').trim().twas())
                        }
                        i += curr.length
                        number++
                    } else append(input[i])

                '=' ->
                    if (input.getOrNull(i + 1) == '=' && input.getOrNull(i + 2) == '=') {
                        if (input.getOrNull(i + 3) == '=') {
                            if (input.getOrNull(i + 4) == '=') { // h5
                                val curr = input.sliceBefore(i + 5, "=====")
                                withStyle(typography.titleMedium.toSpanStyle()) {
                                    append(curr.trim().twas())
                                }
                                i += 4 + curr.length + 5
                            } else { // h4
                                val curr = input.sliceBefore(i + 4, "====")
                                withStyle(typography.titleLarge.toSpanStyle()) {
                                    append("${curr.trim()}\n".twas())
                                }
                                i += 3 + curr.length + 4
                            }
                        } else { // h3
                            val curr = input.sliceBefore(i + 3, "===")
                            withStyle(typography.headlineSmall.toSpanStyle()) {
                                append("${curr.trim()}\n".twas())
                            }
                            i += 2 + curr.length + 3
                        }
                    } else append(input[i])

                '\'' ->
                    if (input.getOrNull(i + 1) == '\'' && input.getOrNull(i + 2) == '\'') {
                        if (!bold) {
                            pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                            bold = true
                        } else {
                            pop()
                            bold = false
                        }
                        i += 2
                    } else if (input.getOrNull(i + 1) == '\'') {
                        if (!italic) {
                            pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                            italic = true
                        } else {
                            pop()
                            italic = false
                        }
                        i += 1
                    } else append(input[i])

                '[' ->
                    if (input.getOrNull(i + 1) == '[') {
                        val curr = input.sliceBefore(i + 2, "]]")
                        if (!curr.startsWith("File:", ignoreCase = true)) {
                            val rawTarget = curr.substringBefore('|')
                            val target = rawTarget.linkArgument().removePrefix(":")
                            val label = if ('|' in curr) curr.substringAfter('|').linkArgument()
                            else rawTarget
                            withLink(
                                LinkAnnotation.Url(
                                    "",
                                    TextLinkStyles(
                                        SpanStyle(color = colorScheme.primary)
                                    )
                                ) {
                                    loadPage(target.substringBefore('#'))
                                }
                            ) {
                                if (label.startsWith(' ') || label.any { it in "<{&*#='[\n" }) {
                                    append(label.twas())
                                } else append(label)
                            }
                            i += 1 + curr.length + 2
                        } else i += substringMatchingParen('[', ']', i).length - 1
                    } else if (input.getOrNull(i + 1) == 'h') {
                        val linkText = input.substringMatchingParen('[', ']', i)
                        withLink(
                            LinkAnnotation.Url(
                                "",
                                TextLinkStyles(
                                    SpanStyle(color = colorScheme.primary)
                                )
                            ) {
                                showRef(linkText.substringBefore(' ').removePrefix("["))
                            }
                        ) {
                            append(
                                (linkText.substringAfter(' ').removeSuffix("]")
                                    .trim() + " \uD83D\uDD17")
                            )
                        }
                        i += linkText.length - 1
                    } else append(input[i])

                else -> {
                    val start = i
                    while (i + 1 < input.length) {
                        when (input[i + 1]) {
                            '<', '{', '&', '*', '#', '=', '\'', '[' -> break
                            ' ' -> if (input[i] == '\n') break
                        }
                        i++
                    }
                    append(input, start, i + 1)
                }
            }
            i++
        }
    }
}

fun String.substringMatchingParen(
    openingParen: Char,
    closingParen: Char,
    startIndex: Int = 0
): String {
    var i = startIndex
    var stack = 0
    while (i < length) {
        if (this[i] == openingParen) stack++
        else if (this[i] == closingParen) stack--

        if (stack == 0) break

        i++
    }

    return if (i < length) this.substring(startIndex, i + 1)
    else substring(startIndex)
}

private fun String.endBefore(delimiter: String, start: Int): Int =
    indexOf(delimiter, start).let { if (it < 0) length else it }

private fun String.sliceBefore(start: Int, delimiter: String): String =
    substring(start, endBefore(delimiter, start))

private fun String.sliceBefore(start: Int, delimiter: Char): String =
    substring(start, indexOf(delimiter, start).let { if (it < 0) length else it })

private fun String.tagContent(start: Int, closingTag: String): String {
    val end = endBefore(closingTag, start)
    val openEnd = indexOf('>', start)
    return substring(if (openEnd in start until end) openEnd + 1 else start, end)
}

fun String.buildRefList(): ArticleReferences {
    val references = ArticleReferences()
    var i = indexOf("<ref name")
    while (i >= 0) {
        val open = substringMatchingParen('<', '>', i)
        if (!open.endsWith("/>")) {
            val refName = open.substringAfter("name=").removeSuffix(">").trim('"', ' ')
            references.named[refName] = tagContent(i, "</ref>")
        }
        i = indexOf("<ref name", i + 9)
    }
    return references
}

fun String.splitNotInBraces(delimiter: Char, open: Char = '[', close: Char = ']'): List<String> {
    var stack = 0
    val out = mutableListOf<String>()
    var start = 0
    for (i in indices) {
        val c = this[i]
        if (c == open) stack++
        else if (c == close) stack--

        if (c == delimiter && stack == 0) {
            out.add(substring(start, i))
            start = i + 1
        }
    }
    if (start < length) out.add(substring(start))
    return out
}

/** One instance per article, shared by its sections and nested markup only. */
class ArticleReferences {
    internal val named = mutableMapOf<String, String>()
    internal val entries = mutableListOf<String>()
    private val numbers = mutableMapOf<String, Int>()

    internal fun add(text: String): Int {
        entries.add(text)
        return entries.size
    }

    internal fun numberFor(text: String) = numbers.getOrPut(text) { add(text) }
}

object ReferenceData {
    val refTemplates = listOf("{{cite", "{{lien", "{{cita|")
    val infoboxTemplates = listOf("{{infobox", "{{taxobox", "{{Automatic taxobox", "{{Картка")
}
