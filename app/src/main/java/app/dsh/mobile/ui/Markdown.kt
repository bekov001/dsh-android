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
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.dsh.mobile.data.texRuns

/** One block of a parsed markdown message. */
sealed interface Block {
    data class Paragraph(val text: String) : Block
    data class Heading(val level: Int, val text: String) : Block
    data class Code(val text: String) : Block
    data class Bullet(val marker: String, val depth: Int, val text: String) : Block
    data class Quote(val text: String) : Block
    data class Math(val tex: String) : Block
    data object Rule : Block
}

private val FENCE = Regex("^\\s*```")
private val HEADING = Regex("^(#{1,6})\\s+(.*)$")
private val LIST = Regex("^(\\s*)([-*+]|\\d+[.)])\\s+(.*)$")
private val RULE = Regex("^\\s*([-*_])(\\s*\\1){2,}\\s*$")
private val DISPLAY = mapOf("$$" to "$$", "\\[" to "\\]")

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
        val opener = DISPLAY.keys.firstOrNull { line.trimStart().startsWith(it) }
        if (opener != null) {
            flush()
            val closer = DISPLAY.getValue(opener)
            val tex = StringBuilder()
            var rest = line.trimStart().removePrefix(opener)
            while (true) {
                val end = rest.indexOf(closer)
                if (end >= 0) {
                    tex.append(rest, 0, end)
                    rest = rest.substring(end + closer.length)
                    break
                }
                tex.appendLine(rest)
                if (++i >= lines.size) {
                    rest = ""
                    break
                }
                rest = lines[i]
            }
            if (tex.isNotBlank()) blocks += Block.Math(tex.toString().trim())
            if (rest.isNotBlank()) paragraph.append(rest.trim()).append('\n')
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
        "|\\$\\$(.+?)\\$\\$" +
        "|\\\\\\[(.+?)\\\\]" +
        "|\\\\\\((.+?)\\\\\\)" +
        "|(?<![\\\\\\w$])\\$(?![\\s$])((?:\\\\.|[^$\\\\\\n])+?)(?<![\\s\\\\])\\$(?![\\w$])" +
        "|\\\\([\\\\`*_{}\\[\\]()#+\\-.!$|~<>])" +
        "|\\*\\*(.+?)\\*\\*" +
        "|(?<![\\w*])\\*(?!\\s)(.+?)(?<!\\s)\\*(?![\\w*])" +
        "|\\[([^\\]]+)]\\((https?://[^)\\s]+)\\)" +
        "|(https?://[^\\s<>)\\]]+)",
)

/**
 * Inline markdown as styled text: code, math (`$...$`, `\\(...\\)`), backslash
 * escapes, bold, italic, links and bare URLs. A `$` opens math only when a
 * non-space follows it and closes it only when no word character follows,
 * so prices like "$5 and $10" stay text.
 */
fun inlineMarkdown(text: String, palette: Palette = Palette.Dark): AnnotatedString = buildAnnotatedString {
    val link = TextLinkStyles(SpanStyle(color = palette.accent, textDecoration = TextDecoration.None))
    var at = 0
    for (match in INLINE.findAll(text)) {
        append(text, at, match.range.first)
        val group = match.groupValues
        val math = (2..5).firstNotNullOfOrNull { n -> group[n].takeIf { it.isNotEmpty() } }
        when {
            group[1].isNotEmpty() -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = palette.raised, fontSize = 14.sp)) { append(group[1]) }
            math != null -> appendTex(math)
            group[6].isNotEmpty() -> append(group[6])
            group[7].isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(inlineMarkdown(group[7], palette)) }
            group[8].isNotEmpty() -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(group[8]) }
            group[10].isNotEmpty() -> withLink(LinkAnnotation.Url(group[10], link)) { append(group[9]) }
            else -> withLink(LinkAnnotation.Url(group[11], link)) { append(group[11]) }
        }
        at = match.range.last + 1
    }
    append(text, at, text.length)
}

private val SUPERSCRIPT = SpanStyle(fontSize = 0.72.em, baselineShift = BaselineShift(0.42f))
private val SUBSCRIPT = SpanStyle(fontSize = 0.72.em, baselineShift = BaselineShift(-0.22f))

/** TeX math typeset inline: serif, italic variables, raised and lowered scripts. */
fun AnnotatedString.Builder.appendTex(tex: String) {
    withStyle(SpanStyle(fontFamily = FontFamily.Serif)) {
        for (run in texRuns(tex)) {
            var pushed = 0
            for (script in run.scripts) {
                pushStyle(if (script == '^') SUPERSCRIPT else SUBSCRIPT)
                pushed++
            }
            if (run.italic) pushStyle(SpanStyle(fontStyle = FontStyle.Italic)).also { pushed++ }
            if (run.bold) pushStyle(SpanStyle(fontWeight = FontWeight.Bold)).also { pushed++ }
            append(run.text)
            repeat(pushed) { pop() }
        }
    }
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
                is Block.Math -> Text(
                    buildAnnotatedString { appendTex(block.tex) },
                    fontSize = 18.sp,
                    lineHeight = 28.sp,
                    softWrap = false,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(vertical = 4.dp),
                )
                Block.Rule -> androidx.compose.material3.HorizontalDivider(color = Ink.Line)
            }
        }
    }
}
