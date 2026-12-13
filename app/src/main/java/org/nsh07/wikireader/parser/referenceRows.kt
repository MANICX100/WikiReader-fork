package org.nsh07.wikireader.parser

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.sp

private object NoteParameters {
    init { System.loadLibrary("notes") }
    external fun ranges(template: String): IntArray
}

internal class Note(index: Int) {
    val label = buildString {
        var n = index
        do {
            append('a' + n % 26)
            n = n / 26 - 1
        } while (n >= 0)
        reverse()
    }
    var source = ""
    var rendered = AnnotatedString("")
}

internal fun AnnotatedString.Builder.appendNote(
    template: String,
    references: ArticleReferences,
    colors: ColorScheme,
    fontSize: Int,
    render: String.() -> AnnotatedString,
    showRef: (String) -> Unit
) {
    val (nameStart, nameEnd, bodyStart, bodyEnd) = NoteParameters.ranges(template)
    val name = template.substring(nameStart, nameEnd)
    val source = template.substring(bodyStart, bodyEnd)
    if (source.isEmpty() && name.isEmpty()) return

    val note = references.namedNotes[name] ?: Note(references.notes.size).also {
        references.notes.add(it)
        if (name.isNotEmpty()) references.namedNotes[name] = it
    }
    if (note.source.isEmpty() && source.isNotEmpty()) {
        note.source = source
        // Register nested citations once, in article order.
        note.rendered = source.render()
    }
    val styles = TextLinkStyles(SpanStyle(color = colors.primary))
    withLink(LinkAnnotation.Url("", styles) { showRef(note.source) }) {
        withStyle(SpanStyle(baselineShift = BaselineShift.Superscript, fontSize = (fontSize - 4).sp)) {
            append("[${note.label}]")
        }
    }
}

/** A dedicated list section can be laid out one entry at a time. */
internal class ReferenceRows : ArrayList<AnnotatedString>()

internal fun ArticleReferences.rows(
    explanatory: Boolean,
    fontSize: Int,
    render: String.() -> AnnotatedString
): ReferenceRows {
    val style = ParagraphStyle(
        textIndent = TextIndent(restLine = 27.sp),
        lineHeight = (24 * (fontSize / 16.0)).toInt().sp
    )
    val rows = ReferenceRows()
    val count = if (explanatory) notes.size else entries.size
    repeat(count) { i ->
        rows.add(buildAnnotatedString {
            withStyle(style) {
                if (explanatory) {
                    val note = notes[i]
                    append("${note.label}.\t\t")
                    append(note.rendered)
                } else {
                    append("${i + 1}.\t\t${entries[i]}".render())
                }
            }
        })
    }
    return rows
}
