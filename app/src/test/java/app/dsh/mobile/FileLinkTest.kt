package app.dsh.mobile

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import app.dsh.mobile.data.FileLink
import app.dsh.mobile.data.fileLink
import app.dsh.mobile.data.plainText
import app.dsh.mobile.ui.inlineMarkdown
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FileLinkTest {
    private val base = "/Users/me/site"
    private val files = LinkInteractionListener { }

    private fun render(markdown: String, from: String? = base): AnnotatedString = inlineMarkdown(markdown, base = from, files = files)

    /** Each link's text to where it leads: a file on the computer or a URL. */
    private fun links(markdown: String, from: String? = base): List<Pair<String, Any?>> = render(markdown, from).let { text ->
        text.getLinkAnnotations(0, text.length).map { range ->
            text.substring(range.start, range.end) to when (val link = range.item) {
                is LinkAnnotation.Clickable -> fileLink(link.tag, from)
                is LinkAnnotation.Url -> link.url
                else -> null
            }
        }
    }

    @Test
    fun `every form a reply writes a file in is a link`() {
        val css = FileLink("/Users/me/site/css/style.css")
        assertEquals(listOf("style.css" to css), links("See [style.css](css/style.css)."))
        assertEquals("See style.css.", render("See [style.css](css/style.css).").text)
        assertEquals(listOf("style.css" to css), links("[style.css](</Users/me/site/css/style.css>)"))
        assertEquals(listOf("style.css" to css), links("[`style.css`](./css/../css/style.css \"The styles\")"))
        assertEquals("style.css", render("[`style.css`](css/style.css)").text)
        assertEquals(listOf("style.css" to css), links("**[style.css](css/style.css)** and *plain*"))
        assertEquals(listOf("style.css" to css), links("*[style.css](css/style.css)*"))
        assertEquals(listOf("Мой отчёт" to FileLink("/Users/me/site/Мой отчёт (1).pdf")), links("[Мой отчёт](<Мой отчёт (1).pdf>)"))
        assertEquals(listOf("report" to FileLink("/Users/me/site/My report (1).pdf")), links("[report](My%20report%20(1).pdf)"))
        assertEquals(listOf("notes" to FileLink("/Users/me/Desktop/notes.md")), links("[notes](~/Desktop/notes.md)"))
        assertEquals(listOf("img" to FileLink("/Users/me/site/img")), links("[img](<img>)"))
        // A folder named by its own name, and a target whose closing bracket was left out.
        assertEquals(listOf("booking" to FileLink("/Users/me/site/booking")), links("[booking](booking)"))
        assertEquals(
            listOf("a.html:6-7" to FileLink("/Users/me/a.html", 6..7), "b.html" to FileLink("/Users/me/b.html")),
            links("[a.html:6-7](</Users/me/a.html#L6-L7), [b.html](</Users/me/b.html>)"),
        )
        assertEquals(2, links("- [a.js](js/a.js), [b.js](js/b.js#L3)").size)
    }

    @Test
    fun `a link keeps the lines it points at`() {
        fun lines(target: String) = fileLink(target, base)
        val main = "/Users/me/site/js/main.js"
        assertEquals(FileLink(main, 54..54), lines("js/main.js#L54"))
        assertEquals(FileLink(main, 54..60), lines("js/main.js#L54-L60"))
        assertEquals(FileLink(main, 54..60), lines("js/main.js#L54-60"))
        assertEquals(FileLink(main, 54..60), lines("js/main.js:54-60"))
        assertEquals(FileLink(main, 54..54), lines("js/main.js:54:3"))
        assertEquals(FileLink(main, 60..60), lines("js/main.js#L60-L54"))
        assertEquals(FileLink(main), lines("js/main.js"))
        // Some replies close the brackets before the line.
        assertEquals(listOf("card" to FileLink("/Users/me/card.md", 28..28)), links("[card](</Users/me/card.md>:28)"))
    }

    @Test
    fun `web, mail and phone links go to the phone, the rest is never raw brackets`() {
        assertEquals(
            listOf("site" to "https://e.com/a_(b)", "mail" to "mailto:a@e.com", "call" to "tel:+420541141115", "https://e.com" to "https://e.com"),
            links("[site](https://e.com/a_(b)) [mail](mailto:a@e.com) [call](tel:+420541141115) https://e.com"),
        )
        // The address as its own text is one link, not a link inside a link.
        assertEquals(listOf("https://e.com/a" to "https://e.com/a"), links("[https://e.com/a](https://e.com/a)"))
        assertEquals("top", render("[top](#top)").text)
        // Without the chat's folder a relative path leads nowhere, and says so by not being a link.
        assertEquals(emptyList<Any>(), links("[style.css](css/style.css)", from = null))
        assertEquals("style.css", render("[style.css](css/style.css)", from = null).text)
        assertNull(fileLink("javascript:alert(1)", base))
    }

    @Test
    fun `code that only looks like a link stays as written`() {
        assertEquals("handlers[event](data) and `[a](b.js)`".replace("`", ""), render("handlers[event](data) and `[a](b.js)`").text)
        assertEquals(emptyList<Any>(), links("handlers[event](data) and `[a](b.js)`"))
        assertEquals("[style.css](css/sty", render("[style.css](css/sty").text)
    }

    @Test
    fun `a preview shows a link's text`() {
        assertEquals("See report (1).pdf now", plainText("See [report (1).pdf](</Users/me/report (1).pdf>) now"))
    }
}
