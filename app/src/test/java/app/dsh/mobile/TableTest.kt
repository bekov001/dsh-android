package app.dsh.mobile

import app.dsh.mobile.data.plainText
import app.dsh.mobile.ui.Block
import app.dsh.mobile.ui.CellAlign
import app.dsh.mobile.ui.parseMarkdown
import app.dsh.mobile.ui.tableCells
import org.junit.Assert.assertEquals
import org.junit.Test

class TableTest {
    @Test
    fun `a pipe table becomes a table block`() {
        assertEquals(
            listOf(
                Block.Paragraph("Results:"),
                Block.Table(
                    listOf("Model", "Acc", "Note"),
                    listOf(CellAlign.Start, CellAlign.End, CellAlign.Center),
                    listOf(listOf("**MLP**", "0.86", "best"), listOf("Softmax", "0.79", "")),
                ),
                Block.Paragraph("after"),
            ),
            parseMarkdown("Results:\n| Model | Acc | Note |\n|---|--:|:-:|\n| **MLP** | 0.86 | best |\n| Softmax | 0.79 |\n\nafter"),
        )
    }

    @Test
    fun `outer pipes are optional and code or escaped pipes stay in the cell`() {
        assertEquals(listOf("a", "b"), tableCells("a | b"))
        assertEquals(listOf("`x|y`", "a|b"), tableCells("| `x|y` | a\\|b |"))
        assertEquals(
            listOf(Block.Table(listOf("a", "b"), listOf(CellAlign.Start, CellAlign.Start), listOf(listOf("1", "2")))),
            parseMarkdown("a | b\n--- | ---\n1 | 2"),
        )
    }

    @Test
    fun `a pipe without a rule line under it is just text`() {
        assertEquals(listOf(Block.Paragraph("use a | b\nfor pipes")), parseMarkdown("use a | b\nfor pipes"))
        assertEquals(listOf(Block.Paragraph("| a | b |"), Block.Rule), parseMarkdown("| a | b |\n\n---"))
    }

    @Test
    fun `previews read a table as text`() {
        assertEquals("Model · Acc MLP · 0.86", plainText("| Model | Acc |\n|---|---|\n| MLP | 0.86 |"))
    }
}
