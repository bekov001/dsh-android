package app.dsh.mobile

import app.dsh.mobile.data.TexRun
import app.dsh.mobile.data.plainText
import app.dsh.mobile.data.texPlain
import app.dsh.mobile.data.texRuns
import app.dsh.mobile.ui.Block
import app.dsh.mobile.ui.inlineMarkdown
import app.dsh.mobile.ui.parseMarkdown
import org.junit.Assert.assertEquals
import org.junit.Test

class TexTest {
    /** Formula spaces are non-breaking; compare them as plain spaces. */
    private fun spaced(text: String) = text.replace('\u00A0', ' ').replace('\u202F', ' ')

    @Test
    fun `spacing follows TeX, not the source`() {
        assertEquals("B = 9", texPlain("B=9"))
        assertEquals("‖a‖ ‖b‖", texPlain("\\lVert a \\rVert \\, \\lVert b \\rVert"))
        assertEquals("−6 + x", texPlain("-6+x"))
        assertEquals("1,000", texPlain("1,000"))
        assertEquals("d = 1 − cos θ", texPlain("d = 1 - \\cos\\theta"))
        assertEquals("log ∑j exp(zj − max z)", texPlain("\\log \\sum_j \\exp(z_j - \\max z)"))
        assertEquals(false, texRuns("a = b").joinToString("") { it.text }.contains(' '))
    }

    @Test
    fun `symbols, functions and spacing read like the formula`() {
        assertEquals("28 × 28", texPlain("28 \\times 28"))
        assertEquals("19.5%", texPlain("19.5\\%"))
        assertEquals("k = 1…K", texPlain("k = 1 \\dots K"))
        assertEquals("log(softmax)", texPlain("\\log(\\text{softmax})"))
        assertEquals("ε = 10−6", texPlain("\\epsilon = 10^{-6}"))
        assertEquals("∇aKL = (p − yonehot)/B", texPlain("\\nabla_{a_K} L = \\frac{p - y_{\\text{onehot}}}{B}"))
        assertEquals("max(ak, 0)", texPlain("\\max(a_k, 0)"))
        assertEquals("√(x + 1)", texPlain("\\sqrt{x + 1}"))
        assertEquals("|x|", texPlain("\\left| x \\right|"))
        assertEquals("x̂", texPlain("\\hat{x}"))
    }

    @Test
    fun `scripts nest and letters are italic`() {
        assertEquals(
            listOf(
                TexRun("h", italic = true),
                TexRun("k", italic = true, scripts = "_"),
                TexRun("\u00A0−\u00A01", scripts = "_"),
                TexRun("T", italic = true, scripts = "^"),
            ),
            texRuns("h_{k-1}^T"),
        )
        assertEquals(
            listOf(TexRun("e", italic = true), TexRun("x", italic = true, scripts = "^"), TexRun("2", scripts = "^^")),
            texRuns("e^{x^2}"),
        )
    }

    @Test
    fun `inline math is typeset and prices stay text`() {
        assertEquals("Val Acc 0.8189, Bal 0.8026", spaced(inlineMarkdown("Val Acc $0.8189$, Bal $0.8026$").text))
        assertEquals("Test 0.7954 here", spaced(inlineMarkdown("Test **$0.7954$** here").text))
        assertEquals("from (28, 28, 3) to 2352-dim", spaced(inlineMarkdown("from $(28, 28, 3)$ to $2352$-dim").text))
        assertEquals("costs \$5 and \$10", spaced(inlineMarkdown("costs \$5 and \$10").text))
        assertEquals("\$200k × 10 = \$2M", spaced(inlineMarkdown("\$200k × 10 = \$2M").text))
        assertEquals("echo \$HOME", spaced(inlineMarkdown("echo \$HOME").text))
        assertEquals("a ≤ b and c", spaced(inlineMarkdown("\\(a \\le b\\) and c").text))
        assertEquals("1 * 2 \$ done", spaced(inlineMarkdown("1 \\* 2 \\\$ done").text))
    }

    @Test
    fun `code spans keep dollars`() {
        assertEquals("id \${i+1}", spaced(inlineMarkdown("id `\${i+1}`").text))
    }

    @Test
    fun `display math becomes its own block, on one line or several`() {
        assertEquals(
            listOf(
                Block.Paragraph("Gradient:"),
                Block.Math("\\nabla_{b_k} L = \\sum_j x"),
                Block.Bullet("•", 0, "next"),
            ),
            parseMarkdown("Gradient:\n      \$\$\\nabla_{b_k} L = \\sum_j x\$\$\n- next"),
        )
        assertEquals(
            listOf(Block.Math("a = b \\\\\nc = d"), Block.Paragraph("after")),
            parseMarkdown("\$\$\na = b \\\\\nc = d\n\$\$\nafter"),
        )
        assertEquals(listOf(Block.Math("x^2")), parseMarkdown("\\[ x^2 \\]"))
        assertEquals(listOf(Block.Paragraph("see"), Block.Math("x +")), parseMarkdown("see\n\$\$\nx +"))
    }

    @Test
    fun `previews show math as text`() {
        assertEquals("Test Accuracy 0.7954 (19.5%)", plainText("Test Accuracy **\$0.7954\$** (\$19.5\\%\$)"))
    }
}
