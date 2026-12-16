package app.dsh.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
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
import app.dsh.mobile.data.FileLink
import app.dsh.mobile.data.fileLink
import app.dsh.mobile.data.localPath
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.dsh.mobile.data.texRuns

/** One block of a parsed markdown message. */
sealed interface Block {
    data class Paragraph(val text: String) : Block
    data class Heading(val level: Int, val text: String) : Block
    data class Code(val text: String, val language: String = "") : Block
    data class Bullet(val marker: String, val depth: Int, val text: String) : Block
    data class Quote(val text: String) : Block
    data class Math(val tex: String) : Block
    data class Table(val header: List<String>, val align: List<CellAlign>, val rows: List<List<String>>) : Block
    data class Image(val alt: String, val path: String) : Block
    data object Rule : Block
}

private val FENCE = Regex("^\\s*```")
private val FENCE_INFO = Regex("^\\s*```\\s*([^\\s`]*)")
private val HEADING = Regex("^(#{1,6})\\s+(.*)$")
private val LIST = Regex("^(\\s*)([-*+]|\\d+[.)])\\s+(.*)$")
private val RULE = Regex("^\\s*([-*_])(\\s*\\1){2,}\\s*$")
private val TABLE_RULE = Regex("^\\s*\\|?\\s*:?-+:?\\s*(\\|\\s*:?-+:?\\s*)*\\|?\\s*$")

enum class CellAlign { Start, Center, End }

/**
 * A table row's cells. Pipes inside `code` or escaped as `\\|` belong to the
 * cell; the outer pipes are optional.
 */
fun tableCells(line: String): List<String> {
    val cells = mutableListOf<String>()
    val cell = StringBuilder()
    var code = false
    var i = 0
    val row = line.trim()
    while (i < row.length) {
        val c = row[i]
        when {
            c == '\\' && row.getOrNull(i + 1) == '|' -> { cell.append('|'); i++ }
            c == '`' -> { code = !code; cell.append(c) }
            c == '|' && !code -> { cells += cell.toString().trim(); cell.clear() }
            else -> cell.append(c)
        }
        i++
    }
    cells += cell.toString().trim()
    if (row.startsWith("|")) cells.removeAt(0)
    if (row.endsWith("|") && !row.endsWith("\\|") && cells.isNotEmpty()) cells.removeAt(cells.lastIndex)
    return cells
}

private fun isTableStart(lines: List<String>, i: Int): Boolean {
    val rule = lines.getOrNull(i + 1) ?: return false
    if ('|' !in lines[i] || !TABLE_RULE.matches(rule) || ('|' !in rule && !rule.contains(':'))) return false
    return tableCells(lines[i]).size == tableCells(rule).size
}

/** Inline code, which is skipped, or an image. The path may be in `<>`. */
private val IMAGE = Regex("`[^`]*`|!\\[([^\\]]*)]\\(\\s*(?:<([^>\\n]+)>|([^)\\n]+?))(?:\\s+\"[^\"]*\")?\\s*\\)")

/**
 * Split text into its own runs and the local images between them. Images on
 * the web are not loaded, so a reply can't make the phone call other servers;
 * they stay in the text as links.
 */
private fun splitImages(text: String, base: String?, run: (String) -> Block): List<Block> {
    val blocks = mutableListOf<Block>()
    var at = 0
    for (match in IMAGE.findAll(text)) {
        val path = localPath(match.groupValues[2].ifEmpty { match.groupValues[3] }, base) ?: continue
        val before = text.substring(at, match.range.first).trim()
        if (before.isNotEmpty()) blocks += run(before)
        blocks += Block.Image(match.groupValues[1], path)
        at = match.range.last + 1
    }
    val rest = text.substring(at).trim()
    if (rest.isNotEmpty()) blocks += run(rest)
    return blocks
}

private val DISPLAY = mapOf("$$" to "$$", "\\[" to "\\]")

/**
 * Split a message into blocks. An unclosed fence at the end is still a code
 * block, so a reply renders sensibly while it streams. Relative image paths
 * are resolved against [base], the session's folder on the computer.
 */
fun parseMarkdown(source: String, base: String? = null): List<Block> {
    val blocks = mutableListOf<Block>()
    val paragraph = StringBuilder()
    fun flush() {
        blocks += splitImages(paragraph.toString(), base, Block::Paragraph)
        paragraph.clear()
    }
    val lines = source.lines()
    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        if (FENCE.containsMatchIn(line)) {
            flush()
            val language = FENCE_INFO.find(line)?.groupValues?.get(1).orEmpty()
            val code = StringBuilder()
            i++
            while (i < lines.size && !FENCE.containsMatchIn(lines[i])) code.appendLine(lines[i++])
            blocks += Block.Code(code.toString().trimEnd('\n'), language)
            i++
            continue
        }
        if (isTableStart(lines, i)) {
            flush()
            val header = tableCells(line)
            val align = tableCells(lines[i + 1]).map {
                when {
                    it.startsWith(':') && it.endsWith(':') -> CellAlign.Center
                    it.endsWith(':') -> CellAlign.End
                    else -> CellAlign.Start
                }
            }
            val rows = mutableListOf<List<String>>()
            i += 2
            while (i < lines.size && lines[i].isNotBlank() && '|' in lines[i] && !FENCE.containsMatchIn(lines[i])) {
                val cells = tableCells(lines[i++])
                rows += List(header.size) { cells.getOrElse(it) { "" } }
            }
            blocks += Block.Table(header, align, rows)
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
                blocks += splitImages(list.groupValues[3], base) { Block.Bullet(marker, list.groupValues[1].length / 2, it) }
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
        // A link: its text, then the target in `<>` or bare, with paired brackets. Agents also put
        // the line after the `>`, or leave the `>` out.
        "|!?\\[((?:\\\\.|[^\\]\\\\])+)]\\(\\s*(?:<([^<>\\n]+)>(:\\d+(?:-\\d+)?)?|<([^<>()\\n]+)|((?:[^()\\s<]|\\([^()\\s]*\\))+))(?:\\s+\"[^\"]*\")?\\s*\\)" +
        "|(https?://[^\\s<>)\\]]+)",
)

/** Targets the phone itself opens: a browser, a mail app, the dialer. */
private val OUTSIDE = Regex("^(?:https?://|mailto:|tel:)", RegexOption.IGNORE_CASE)

/** A bare word in brackets, as in `handlers[event](data)`, is code rather than a path, unless it is the link's text too. */
private fun looksLikePath(target: String) = target.any { it == '/' || it == '.' }

/**
 * Inline markdown as styled text: code, math (`$...$`, `\\(...\\)`), backslash
 * escapes, bold, italic, links and bare URLs. A `$` opens math only when a
 * non-space follows it and closes it only when no word character follows,
 * so prices like "$5 and $10" stay text.
 *
 * A link to a file on the computer, relative to [base] or absolute, reports
 * to [files] with its target as the tag. A link that leads nowhere the phone
 * can go is its text alone.
 */
fun inlineMarkdown(text: String, palette: Palette = Palette.Dark, base: String? = null, files: LinkInteractionListener? = null): AnnotatedString = buildAnnotatedString {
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
            group[7].isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(inlineMarkdown(group[7], palette, base, files)) }
            group[8].isNotEmpty() -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(inlineMarkdown(group[8], palette, base, files)) }
            group[14].isNotEmpty() -> withLink(LinkAnnotation.Url(group[14], link)) { append(group[14]) }
            else -> {
                val bare = group[13]
                val target = (group[10] + group[11]).ifEmpty { group[12] }.ifEmpty { bare }
                val label = linkLabel(group[9], palette)
                when {
                    OUTSIDE.containsMatchIn(target) -> withLink(LinkAnnotation.Url(target, link)) { append(label) }
                    bare.isNotEmpty() && !looksLikePath(bare) && bare != label.text && !bare.startsWith("#") -> append(match.value)
                    files != null && fileLink(target, base) != null -> withLink(LinkAnnotation.Clickable(target, link, files)) { append(label) }
                    else -> append(label)
                }
            }
        }
        at = match.range.last + 1
    }
    append(text, at, text.length)
}

/** A link's own text: styled like any other, but with no link inside the link. */
private fun linkLabel(text: String, palette: Palette): AnnotatedString =
    if ("://" in text) AnnotatedString(text) else AnnotatedString.Builder().apply {
        val styled = inlineMarkdown(text, palette)
        append(styled.text)
        styled.spanStyles.forEach { addStyle(it.item, it.start, it.end) }
    }.toAnnotatedString()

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
fun MarkdownText(source: String, modifier: Modifier = Modifier, base: String? = null, onFile: (FileLink) -> Unit, image: @Composable (Block.Image) -> Unit) {
    val blocks = remember(source, base) { parseMarkdown(source, base) }
    val palette = LocalPalette.current
    val open by rememberUpdatedState(onFile)
    // One listener for every link, so a text built again is equal to the last one.
    val files = remember(base) { LinkInteractionListener { link -> ((link as? LinkAnnotation.Clickable)?.let { fileLink(it.tag, base) })?.let { open(it) } } }
    fun inline(text: String) = inlineMarkdown(text, palette, base, files)
    SelectionContainer(modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (block in blocks) when (block) {
                is Block.Paragraph -> Text(inline(block.text), style = MaterialTheme.typography.bodyLarge)
                is Block.Heading -> Text(
                    inline(block.text),
                    style = if (block.level <= 2) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 4.dp),
                )
                is Block.Code -> CodeBlock(block)
                is Block.Bullet -> Row(Modifier.padding(start = (block.depth * 16).dp)) {
                    Text(block.marker, color = Ink.Muted, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.width(24.dp))
                    Text(inline(block.text), style = MaterialTheme.typography.bodyLarge)
                }
                is Block.Quote -> Text(
                    inline(block.text),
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
                is Block.Table -> TableBlock(block, palette, base, files)
                is Block.Image -> image(block)
                Block.Rule -> androidx.compose.material3.HorizontalDivider(color = Ink.Line)
            }
        }
    }
}

/** Where the grid lines go, found while measuring and used while drawing. */
private class TableGrid {
    var columns = IntArray(0)
    var rows = IntArray(0)
}

/**
 * A markdown table as a grid: columns as wide as their widest cell up to a
 * cap (longer cells wrap), every row as tall as its tallest cell, scrolling
 * sideways when it is wider than the screen.
 */
@Composable
private fun TableBlock(table: Block.Table, palette: Palette, base: String?, files: LinkInteractionListener) {
    val grid = remember { TableGrid() }
    val line = Ink.Line
    val head = palette.raised
    val count = table.header.size
    val cells = remember(table, palette, files) {
        table.header.map { inlineMarkdown(it, palette, base, files) to true } +
            table.rows.flatten().map { inlineMarkdown(it, palette, base, files) to false }
    }
    Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
        Layout(
            content = {
                cells.forEachIndexed { n, (text, header) ->
                    Text(
                        text,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (header) FontWeight.SemiBold else null,
                        textAlign = when (table.align[n % count]) {
                            CellAlign.Start -> TextAlign.Start
                            CellAlign.Center -> TextAlign.Center
                            CellAlign.End -> TextAlign.End
                        },
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            },
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .drawBehind {
                    val stroke = 1.dp.toPx()
                    if (grid.rows.size > 1) drawRect(head, size = Size(size.width, grid.rows[1].toFloat()))
                    for (x in grid.columns.drop(1).dropLast(1)) drawRect(line, Offset(x.toFloat(), 0f), Size(stroke, size.height))
                    for (y in grid.rows.drop(1).dropLast(1)) drawRect(line, Offset(0f, y.toFloat()), Size(size.width, stroke))
                    val corner = 12.dp.toPx() - stroke / 2
                    drawRoundRect(
                        line,
                        topLeft = Offset(stroke / 2, stroke / 2),
                        size = Size(size.width - stroke, size.height - stroke),
                        cornerRadius = CornerRadius(corner, corner),
                        style = Stroke(stroke),
                    )
                },
        ) { measurables, _ ->
            val stroke = 1.dp.roundToPx().coerceAtLeast(1)
            val cap = 280.dp.roundToPx()
            val widths = IntArray(count)
            measurables.forEachIndexed { n, cell ->
                val wanted = cell.maxIntrinsicWidth(Constraints.Infinity).coerceAtMost(cap)
                widths[n % count] = maxOf(widths[n % count], wanted)
            }
            val placed = measurables.mapIndexed { n, cell -> cell.measure(Constraints.fixedWidth(widths[n % count])) }
            val heights = placed.chunked(count).map { row -> row.maxOf { it.height } }
            grid.columns = IntArray(count + 1).also { xs ->
                for (c in 1..count) xs[c] = xs[c - 1] + stroke + widths[c - 1]
            }
            grid.rows = IntArray(heights.size + 1).also { ys ->
                for (r in 1..heights.size) ys[r] = ys[r - 1] + stroke + heights[r - 1]
            }
            layout(grid.columns.last() + stroke, grid.rows.last() + stroke) {
                placed.forEachIndexed { n, cell ->
                    cell.place(grid.columns[n % count] + stroke, grid.rows[n / count] + stroke)
                }
            }
        }
    }
}

/** A fenced code block: its language and a copy button above the code. */
@Composable
private fun CodeBlock(block: Block.Code) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Ink.Surface)) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(block.language, color = Ink.Faint, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
            CopyButton({ block.text }, "Copy code")
        }
        Text(
            block.text,
            fontFamily = FontFamily.Monospace,
            fontSize = 13.sp,
            lineHeight = 19.sp,
            softWrap = false,
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
        )
    }
}
