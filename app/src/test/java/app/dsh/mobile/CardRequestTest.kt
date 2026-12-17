package app.dsh.mobile

import app.dsh.mobile.data.DshClient
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

class CardRequestTest {
    private fun json(text: String) = Json.parseToJsonElement(text) as JsonObject

    @Test
    fun `a card document request sends the meta untouched, the scheme and the palette`() {
        val meta = json("""{"kind":"visualize","fragment":"<p class=\"x\">a &amp; b</p>","title":"T","mode":"inline","path":"~/a.html","style":"paper","images":[{"src":"a.png","id":"s/0.png","type":"image/png","bytes":3}]}""")
        val body = DshClient.cardRequest(meta, dark = true, palette = linkedMapOf("foreground" to "#F2F2F3", "card" to "#111113"))
        assertEquals(
            json("""{"meta":$meta,"colorScheme":"dark","themeVars":{"foreground":"#F2F2F3","card":"#111113"},"tickable":true}"""),
            body,
        )
        assertEquals("light", (DshClient.cardRequest(meta, dark = false, palette = emptyMap())["colorScheme"] as kotlinx.serialization.json.JsonPrimitive).content)
    }
}
