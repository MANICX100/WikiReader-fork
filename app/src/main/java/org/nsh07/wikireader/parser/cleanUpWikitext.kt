package org.nsh07.wikireader.parser

private val comments = Regex("<!--.+?-->")
private val onlyInclude = Regex("</?onlyinclude>", RegexOption.IGNORE_CASE)
private val noInclude = Regex("</?noinclude>", RegexOption.IGNORE_CASE)
private val section = Regex("""<section\s+(?:begin|end)\s*=.*?/>""", RegexOption.IGNORE_CASE)
private val indentedMath = Regex("""^:+\s*<math(?![^>]*display)""", RegexOption.MULTILINE)
private val nobilityTable = Regex(
    """\{\{nobility table header.*?\}\}""",
    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
)

/** Remove or simplify markup before splitting an article into sections. */
fun cleanUpWikitext(wikitext: String): String {
    var text = if ("{{" in wikitext) expandEpisodeTables(wikitext) else wikitext
    if ('<' in text) {
        if ("<!--" in text) text = text.replace(comments, "")
        if (text.contains("include>", ignoreCase = true)) {
            text = text.replace(onlyInclude, "").replace(noInclude, "")
        }
        text = text.replace(section, "")
    }
    text = text.replace("== \n", "==\n")
    if ("<math" in text) text = text.replace(indentedMath, "<math display=\"block\"")
    if ("{{" in text) text = text.replace(nobilityTable, "{| class=\"wikitable\"\n")
    return text
}

/**
 * Converts [Episode table](https://en.wikipedia.org/wiki/Template:Episode_table) templates (used
 * on television season pages) into standard wikitables that the app can render.
 */
private fun expandEpisodeTables(wikitext: String): String {
    var result = wikitext
    var start = result.indexOf("{{Episode table", ignoreCase = true)

    while (start >= 0) {
        val template = result.substringMatchingParen('{', '}', start)
        if (!template.endsWith("}}")) break

        val table = buildString {
            append("{| class=\"wikitable\"\n")
            append("! No. !! Title !! Directed by !! Written by !! Original air date\n")

            var episodeStart = template.indexOf("{{Episode list", ignoreCase = true)
            while (episodeStart >= 0) {
                val episode = template.substringMatchingParen('{', '}', episodeStart)
                if (!episode.endsWith("}}")) break

                val params = episode.removePrefix("{{").removeSuffix("}}")
                    .splitTemplateParameters()
                    .mapNotNull {
                        val parts = it.split('=', limit = 2)
                        if (parts.size == 2) parts[0].trim().lowercase() to parts[1].trim()
                        else null
                    }
                    .toMap()

                val overall = params["episodenumber"] ?: ""
                val inSeason = params["episodenumber2"] ?: ""
                val number =
                    if (inSeason.isNotEmpty() && inSeason != overall) "$overall ($inSeason)"
                    else overall
                val title = params["title"] ?: ""

                append("|-\n")
                append("| $number\n")
                append("| ${if (title.isNotEmpty()) "\"$title\"" else ""}\n")
                append("| ${params["directedby"] ?: ""}\n")
                append("| ${params["writtenby"] ?: ""}\n")
                append("| ${params["originalairdate"] ?: ""}\n")

                episodeStart = template.indexOf(
                    "{{Episode list",
                    episodeStart + episode.length,
                    ignoreCase = true
                )
            }
            append("|}")
        }
        result = result.replaceRange(start, start + template.length, table)
        start = result.indexOf("{{Episode table", start + table.length, ignoreCase = true)
    }

    return result
}

/**
 * Splits template parameters on `|`, ignoring pipes nested in `{{...}}` templates and
 * `[[...]]` links.
 */
private fun String.splitTemplateParameters(): List<String> {
    val out = mutableListOf<String>()
    var braceDepth = 0
    var bracketDepth = 0
    var curr = StringBuilder()

    for (c in this) {
        when (c) {
            '{' -> braceDepth++
            '}' -> braceDepth--
            '[' -> bracketDepth++
            ']' -> bracketDepth--
        }
        if (c == '|' && braceDepth == 0 && bracketDepth == 0) {
            out.add(curr.toString())
            curr = StringBuilder()
        } else curr.append(c)
    }
    if (curr.isNotEmpty()) out.add(curr.toString())

    return out
}
