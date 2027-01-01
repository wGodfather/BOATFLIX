package com.nuvio.app.features.updater

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.TvMode

internal enum class ReleaseNoteKind { Heading, Bullet, Paragraph }

internal data class ReleaseNoteSpan(val text: String, val bold: Boolean = false)

internal data class ReleaseNoteBlock(val kind: ReleaseNoteKind, val spans: List<ReleaseNoteSpan>) {
    val text: String get() = spans.joinToString("") { it.text }
}

private val headingLine = Regex("#{1,6}\\s+(.+?)\\s*#*")
private val bulletLine = Regex("[-*+]\\s+(.+)")
private val ruleLine = Regex("([-*_])(\\s*\\1){2,}")
private val tableRuleCell = Regex(":?-+:?")
private val image = Regex("!\\[[^\\]]*\\]\\([^)]*\\)")
private val link = Regex("\\[([^\\]]+)\\]\\([^)]*\\)")
private val htmlTag = Regex("</?[A-Za-z][^>]*>|<!--.*?-->")
private val boldText = Regex("\\*\\*(.+?)\\*\\*|__(.+?)__")

/**
 * The part of Markdown the release notes use, as blocks of plain text: headings, bullets, paragraphs, bold
 * text; links and code keep their text. A table row becomes the line "first cell: other cells", which stays
 * readable on a narrow screen.
 */
internal fun parseReleaseNotes(markdown: String): List<ReleaseNoteBlock> {
    val blocks = mutableListOf<ReleaseNoteBlock>()
    val paragraph = mutableListOf<String>()
    fun add(kind: ReleaseNoteKind, text: String) {
        val spans = releaseNoteSpans(text)
        if (spans.any { it.text.isNotBlank() }) blocks += ReleaseNoteBlock(kind, spans)
    }
    fun endParagraph() {
        if (paragraph.isNotEmpty()) add(ReleaseNoteKind.Paragraph, paragraph.joinToString(" "))
        paragraph.clear()
    }

    var inCode = false
    for (rawLine in markdown.lineSequence()) {
        val line = rawLine.trim().removePrefix(">").trim()
        if (line.startsWith("```")) {
            endParagraph()
            inCode = !inCode
            continue
        }
        val heading = headingLine.matchEntire(line)
        val bullet = bulletLine.matchEntire(line)
        when {
            line.isEmpty() -> endParagraph()
            inCode -> {
                endParagraph()
                blocks += ReleaseNoteBlock(ReleaseNoteKind.Paragraph, listOf(ReleaseNoteSpan(line)))
            }
            ruleLine.matches(line) -> endParagraph()
            heading != null -> {
                endParagraph()
                add(ReleaseNoteKind.Heading, heading.groupValues[1])
            }
            line.startsWith("|") -> {
                endParagraph()
                val cells = line.trim('|').split('|').map { it.trim() }
                if (!cells.all(tableRuleCell::matches)) {
                    val filled = cells.filter { it.isNotEmpty() }
                    val rest = filled.drop(1).joinToString(" · ")
                    add(ReleaseNoteKind.Bullet, if (rest.isEmpty()) filled.joinToString() else "${filled.first()}: $rest")
                }
            }
            bullet != null -> {
                endParagraph()
                add(ReleaseNoteKind.Bullet, bullet.groupValues[1])
            }
            else -> paragraph += line
        }
    }
    endParagraph()
    return blocks
}

private fun releaseNoteSpans(text: String): List<ReleaseNoteSpan> {
    val plain = text.replace(image, "").replace(link, "$1").replace(htmlTag, "")
    val spans = mutableListOf<ReleaseNoteSpan>()
    fun add(part: String, bold: Boolean) {
        val shown = part.replace("`", "")
        if (shown.isNotEmpty()) spans += ReleaseNoteSpan(shown, bold)
    }
    var end = 0
    for (match in boldText.findAll(plain)) {
        add(plain.substring(end, match.range.first), bold = false)
        add(match.groupValues[1] + match.groupValues[2], bold = true)
        end = match.range.last + 1
    }
    add(plain.substring(end), bold = false)
    return spans
}

/** On a TV every block takes the focus in turn, which is what scrolls the list with a remote. */
@Composable
internal fun ReleaseNotesText(notes: String, modifier: Modifier = Modifier) {
    val blocks = remember(notes) { parseReleaseNotes(notes) }
    LazyColumn(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items(blocks) { block ->
            val heading = block.kind == ReleaseNoteKind.Heading
            Text(
                text = block.toAnnotatedString(),
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (TvMode.isTv) Modifier.focusable() else Modifier)
                    .padding(top = if (heading) 8.dp else 0.dp),
                style = if (heading) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
                color = if (heading) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = if (heading) FontWeight.SemiBold else null,
            )
        }
    }
}

private fun ReleaseNoteBlock.toAnnotatedString(): AnnotatedString = buildAnnotatedString {
    if (kind == ReleaseNoteKind.Bullet) append("• ")
    spans.forEach { span ->
        if (span.bold) withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(span.text) } else append(span.text)
    }
}
