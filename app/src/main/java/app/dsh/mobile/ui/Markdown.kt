package app.dsh.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** One block of a parsed markdown message. */
sealed interface Block {
    data class Paragraph(val text: String) : Block
    data class Heading(val level: Int, val text: String) : Block
    data class Code(val text: String) : Block
    data class Bullet(val marker: String, val depth: Int, val text: String) : Block
    data class Quote(val text: String) : Block
    data object Rule : Block
}

private val FENCE = Regex("^\\s*```")
private val HEADING = Regex("^(#{1,6})\\s+(.*)$")
private val LIST = Regex("^(\\s*)([-*+]|\\d+[.)])\\s+(.*)$")
private val RULE = Regex("^\\s*([-*_])(\\s*\\1){2,}\\s*$")

/**
 * Split a message into blocks. An unclosed fence at the end is still a code
 * block, so a reply renders sensibly while it streams.
 */
fun parseMarkdown(source: String): List<Block> {
    val blocks = mutableListOf<Block>()
    val paragraph = StringBuilder()
    fun flush() {
        if (paragraph.isNotBlank()) blocks += Block.Paragraph(paragraph.toString().trim())
        paragraph.clear()
    }
    val lines = source.lines()
    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        if (FENCE.containsMatchIn(line)) {
            flush()
            val code = StringBuilder()
            i++
            while (i < lines.size && !FENCE.containsMatchIn(lines[i])) code.appendLine(lines[i++])
            blocks += Block.Code(code.toString().trimEnd('\n'))
            i++
            continue
        }
        val heading = HEADING.find(line)
        val list = LIST.find(line)
        when {
            line.isBlank() -> flush()
            RULE.matches(line) -> { flush(); blocks += Block.Rule }
            heading != null -> { flush(); blocks += Block.Heading(heading.groupValues[1].length, heading.groupValues[2]) }
            list != null -> {
                flush()
                val marker = list.groupValues[2].let { if (it.first().isDigit()) it.dropLast(1) + "." else "•" }
                blocks += Block.Bullet(marker, list.groupValues[1].length / 2, list.groupValues[3])
            }
            line.trimStart().startsWith(">") -> { flush(); blocks += Block.Quote(line.trimStart().removePrefix(">").trim()) }
            else -> paragraph.append(line).append('\n')
        }
        i++
    }
    flush()
    return blocks
}

private val INLINE = Regex(
    "`([^`]+)`" +
        "|\\*\\*(.+?)\\*\\*" +
        "|(?<![\\w*])\\*(?!\\s)(.+?)(?<!\\s)\\*(?![\\w*])" +
        "|\\[([^\\]]+)]\\((https?://[^)\\s]+)\\)" +
        "|(https?://[^\\s<>)\\]]+)",
)

/** Inline markdown as styled text: code, bold, italic, links and bare URLs. */
fun inlineMarkdown(text: String, palette: Palette = Palette.Dark): AnnotatedString = buildAnnotatedString {
    val link = TextLinkStyles(SpanStyle(color = palette.accent, textDecoration = TextDecoration.None))
    var at = 0
    for (match in INLINE.findAll(text)) {
        append(text, at, match.range.first)
        val (code, bold, italic, label, href, bare) = match.destructured
        when {
            code.isNotEmpty() -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = palette.raised, fontSize = 14.sp)) { append(code) }
            bold.isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(inlineMarkdown(bold, palette)) }
            italic.isNotEmpty() -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(italic) }
            href.isNotEmpty() -> withLink(LinkAnnotation.Url(href, link)) { append(label) }
            else -> withLink(LinkAnnotation.Url(bare, link)) { append(bare) }
        }
        at = match.range.last + 1
    }
    append(text, at, text.length)
}

@Composable
fun MarkdownText(source: String, modifier: Modifier = Modifier) {
    val blocks = remember(source) { parseMarkdown(source) }
    val palette = LocalPalette.current
    SelectionContainer(modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (block in blocks) when (block) {
                is Block.Paragraph -> Text(inlineMarkdown(block.text, palette), style = MaterialTheme.typography.bodyLarge)
                is Block.Heading -> Text(
                    inlineMarkdown(block.text, palette),
                    style = if (block.level <= 2) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 4.dp),
                )
                is Block.Code -> Text(
                    block.text,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    softWrap = false,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Ink.Surface)
                        .horizontalScroll(rememberScrollState())
                        .padding(12.dp),
                )
                is Block.Bullet -> Row(Modifier.padding(start = (block.depth * 16).dp)) {
                    Text(block.marker, color = Ink.Muted, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.width(24.dp))
                    Text(inlineMarkdown(block.text, palette), style = MaterialTheme.typography.bodyLarge)
                }
                is Block.Quote -> Text(
                    inlineMarkdown(block.text, palette),
                    color = Ink.Muted,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(start = 12.dp),
                )
                Block.Rule -> androidx.compose.material3.HorizontalDivider(color = Ink.Line)
            }
        }
    }
}
