package app.dsh.mobile

import app.dsh.mobile.data.DshClient
import app.dsh.mobile.data.HostEvent
import app.dsh.mobile.data.Link
import app.dsh.mobile.data.ModelSelection
import app.dsh.mobile.data.wire.Credential
import app.dsh.mobile.data.wire.CredentialVault
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * One full turn the way a paired phone runs it: pairing, `/remote` calls, the
 * `remote.mux` control stream and its projection frames. It selects a model and
 * sends a prompt, so it is meant for a staging host with a mock model:
 * `DSH_LIVE_TURN=1 DSH_LIVE_PAIR=<pairing link> DSH_LIVE_MODEL=<provider>/<model>`.
 * Nothing runs unless all three are set.
 */
class LiveTurnTest {
    private class MemoryVault : CredentialVault {
        var held: Credential? = null
        override fun load() = held
        override fun save(credential: Credential?) { held = credential }
    }

    @Test
    fun `a paired client sees its turn finish through the control stream`() = runBlocking {
        assumeTrue(System.getenv("DSH_LIVE_TURN") == "1")
        val link = System.getenv("DSH_LIVE_PAIR")
        val route = System.getenv("DSH_LIVE_MODEL")?.split('/', limit = 2)
        assumeTrue("set DSH_LIVE_PAIR and DSH_LIVE_MODEL", link != null && route?.size == 2)

        val vault = MemoryVault()
        val client = DshClient(vault)
        client.connect(link!!)
        assertNotNull("pairing gives a device id", vault.held?.device)
        assertEquals(Link.Online, client.link.value)

        val session = client.folders().flatMap { it.sessions }.maxBy { it.updatedAt }
        val selection = ModelSelection(route!![0], route[1])
        assertEquals(selection.model, client.selectModel(session.id, selection).model)

        // Subscribe first, so the baseline is in before the turn starts.
        val finished = async {
            withTimeout(90_000) {
                client.events.filterIsInstance<HostEvent.TurnFinished>().filter { it.sessionId == session.id }.first()
            }
        }
        withTimeout(20_000) { client.questions(session.id).first() }
        delay(1_000)
        client.send(session.id, "Reply with one short sentence.", emptyList())

        val event = finished.await()
        println("turn finished through the control stream; reply chars=${event.preview.length}")
        assertTrue(event.preview.isNotBlank())
        val shot = withTimeout(30_000) { client.follow(session.id).first { !it.running && it.items.isNotEmpty() } }
        println("snapshot after the turn items=${shot.items.size}")
    }
}
