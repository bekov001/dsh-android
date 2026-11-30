package app.dsh.mobile

import app.dsh.mobile.data.DshClient
import app.dsh.mobile.data.wire.SessionListValue
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class FoldersTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `keeps a forked session, drops subagent runs and blank sessions`() {
        val rows = json.decodeFromString(
            SessionListValue.serializer(),
            """{"items":[
              {"sessionId":"session-fork","updatedAt":30,"cwd":"/w/life","parentSessionId":"session-root","projections":{"kind":"sequenced","values":{"title":"Life","todos":null}}},
              {"sessionId":"session-root","updatedAt":10,"cwd":"/w/life","projections":{"values":{"title":"Root"}}},
              {"sessionId":"1f0e","updatedAt":40,"cwd":"/w/life","parentSessionId":"session-fork","origin":"subagent"},
              {"sessionId":"session-empty","updatedAt":50,"cwd":"/w/other","blank":true},
              {"sessionId":"session-untitled","updatedAt":20,"cwd":"/w/other/"}
            ]}""",
        ).items
        val folders = DshClient.foldersOf(rows)
        assertEquals(listOf("life", "other"), folders.map { it.name })
        assertEquals(listOf("Life", "Root"), folders[0].sessions.map { it.title })
        assertEquals(listOf("Untitled"), folders[1].sessions.map { it.title })
    }
}
