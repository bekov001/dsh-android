package app.dsh.mobile

import app.dsh.mobile.ui.Faces
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class FacesTest {
    @Test
    fun `every face number decodes to a distinct shape, eyes and mouth`() {
        val seen = (0 until Faces.COUNT).map { Triple(Faces.shape(it), Faces.eyes(it), Faces.mouth(it)) }.toSet()
        assertEquals(Faces.COUNT, seen.size)
        assertTrue(seen.all { (s, e, m) -> s in 0 until Faces.SHAPES && e in 0 until Faces.EYES && m in 0 until Faces.MOUTHS })
    }

    @Test
    fun `random faces cover the range and old chats get a stable face`() {
        val random = Random(42)
        val drawn = (0 until 2000).map { Faces.random(random) }.toSet()
        assertTrue(drawn.size > Faces.COUNT * 0.9)
        assertEquals(Faces.of(-1, "session-a"), Faces.of(-1, "session-a"))
        assertEquals(17, Faces.of(17, "session-a"))
    }
}
