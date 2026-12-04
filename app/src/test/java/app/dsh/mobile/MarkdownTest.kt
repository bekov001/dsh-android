package app.dsh.mobile

import app.dsh.mobile.ui.Block
import app.dsh.mobile.ui.inlineMarkdown
import app.dsh.mobile.ui.parseMarkdown
import org.junit.Assert.assertEquals
import org.junit.Test

class MarkdownTest {
    @Test
    fun `splits paragraphs, headings, lists, quotes, rules and fences`() {
        val blocks = parseMarkdown("# Title\nfirst line\nsame paragraph\n\n- a\n  - nested\n1. one\n> quoted\n---\n```kotlin\nval x = 1\n\nval y = 2\n```\ntail")
        assertEquals(
            listOf(
                Block.Heading(1, "Title"),
                Block.Paragraph("first line\nsame paragraph"),
                Block.Bullet("•", 0, "a"),
                Block.Bullet("•", 1, "nested"),
                Block.Bullet("1.", 0, "one"),
                Block.Quote("quoted"),
                Block.Rule,
                Block.Code("val x = 1\n\nval y = 2", "kotlin"),
                Block.Paragraph("tail"),
            ),
            blocks,
        )
    }

    @Test
    fun `an unclosed fence is still code, so a streaming reply renders`() {
        assertEquals(listOf(Block.Paragraph("see"), Block.Code("partial")), parseMarkdown("see\n```\npartial"))
    }

    @Test
    fun `local images become blocks, web images stay links and code is left alone`() {
        assertEquals(
            listOf(
                Block.Paragraph("Before"),
                Block.Image("Module A", "/Users/me/My docs/a (1).png"),
                Block.Paragraph("after"),
                Block.Bullet("•", 0, "shot"),
                Block.Image("", "/tmp/b c.png"),
            ),
            parseMarkdown("Before\n![Module A](</Users/me/My docs/a (1).png>)\nafter\n- shot ![](file:///tmp/b%20c.png)"),
        )
        val kept = "`![x](/a.png)` ![web](https://e.com/a.png) ![rel](docs/a.png)"
        assertEquals(listOf(Block.Paragraph(kept)), parseMarkdown(kept))
        assertEquals("web", inlineMarkdown("![web](https://e.com/a.png)").text)
    }
}
