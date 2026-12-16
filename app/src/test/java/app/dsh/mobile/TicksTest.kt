package app.dsh.mobile

import app.dsh.mobile.data.CardTicks
import app.dsh.mobile.data.ChatItem
import app.dsh.mobile.data.DshClient
import app.dsh.mobile.data.Tick
import app.dsh.mobile.data.TickStore
import app.dsh.mobile.data.TickSync
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class TicksTest {
    private val disk = HashMap<String, String?>()
    private fun store() = TickStore(disk::get) { key, value -> disk[key] = value }
    private fun TickStore.shown(card: String = "a") = ticks.value["s"]?.get(card).orEmpty()

    /** The computer, keeping the change made last as the plugin's route does. */
    private class Computer {
        val held = HashMap<String, CardTicks>()
        var up = true
        var calls = 0
        suspend fun exchange(sessionId: String, cards: Map<String, CardTicks>): Map<String, CardTicks> {
            calls++
            if (!up) throw IOException("offline")
            cards.forEach { (card, changes) ->
                held[card] = held[card].orEmpty() + changes.filter { (item, tick) -> tick.at >= (held[card]?.get(item)?.at ?: 0) }
            }
            return cards.mapValues { (card, _) -> held.getValue(card) }
        }
    }

    @Test
    fun `a tick shows at once and lasts through a restart before the computer has it`() {
        store().tick("s", "a", "Рис", true, now = 10)
        val again = store()
        assertEquals(mapOf("Рис" to true), again.shown())
        assertEquals(mapOf("s" to setOf("a")), again.unsent())
        // Back to how the card was written: nothing is shown over it, but the computer still has to hear.
        again.tick("s", "a", "Рис", null, now = 5)
        assertEquals(emptyMap<String, Boolean>(), again.shown())
        assertEquals(mapOf("Рис" to Tick(null, 11)), again.pending("s", "a"))
    }

    @Test
    fun `the computer's answer replaces what was sent, not what was ticked since`() {
        val store = store()
        store.tick("s", "a", "Рис", true, now = 10)
        val sent = store.pending("s", "a")
        store.tick("s", "a", "Сыр", true, now = 12)
        // The computer had a later change to the rice, and one the phone never saw.
        store.confirm("s", "a", sent, mapOf("Рис" to Tick(false, 11), "Чай" to Tick(true, 3)))
        assertEquals(mapOf("Рис" to false, "Чай" to true, "Сыр" to true), store.shown())
        assertEquals(setOf("Сыр"), store.pending("s", "a").keys)
    }

    @Test
    fun `numbered ticks of the older version are given once`() {
        disk["ticks"] = """{"s":{"card:1":{"0":true,"3":false},"card:2":{"1":true}}}"""
        assertEquals(mapOf(0 to true, 3 to false), store().takeNumbered("s", "card:1"))
        assertEquals(emptyMap<Int, Boolean>(), store().takeNumbered("s", "card:1"))
        assertEquals(mapOf(1 to true), store().takeNumbered("s", "card:2"))
        assertNull(disk["ticks"])
    }

    @Test
    fun `a card on screen follows the computer and stops asking once it is gone`() = runTest {
        val computer = Computer()
        val store = store()
        val sync = TickSync(store, computer::exchange)
        backgroundScope.launch { sync.run() }
        val onScreen = backgroundScope.launch { sync.follow("s", "a") }
        runCurrent()
        assertEquals(1, computer.calls)
        computer.held["a"] = mapOf("Рис" to Tick(true, 1))
        advanceTimeBy(4_100)
        assertEquals(mapOf("Рис" to true), store.shown())
        sync.tick("s", "a", "Рис", false)
        runCurrent()
        assertEquals(false, computer.held["a"]!!["Рис"]!!.done)
        onScreen.cancel()
        runCurrent()
        advanceTimeBy(60_000)
        val quiet = computer.calls
        advanceTimeBy(600_000)
        assertEquals(quiet, computer.calls)
    }

    @Test
    fun `ticks made offline go out when the computer is back, card on screen or not`() = runTest {
        val computer = Computer().apply { up = false }
        val store = store()
        val sync = TickSync(store, computer::exchange)
        backgroundScope.launch { sync.run() }
        sync.tick("s", "a", "Рис", true)
        advanceTimeBy(600_000)
        assertTrue("retries slow down, got ${computer.calls}", computer.calls in 8..16)
        assertEquals(mapOf("Рис" to true), store.shown())
        computer.up = true
        advanceTimeBy(60_100)
        assertEquals(true, computer.held["a"]!!["Рис"]!!.done)
        assertEquals(emptyMap<String, Set<String>>(), store.unsent())
    }

    @Test
    fun `the request and the answer speak the plugin's format`() {
        val body = DshClient.ticksRequest("s", mapOf("~/a.html" to mapOf("Рис" to Tick(null, 5)), "call:1" to emptyMap()))
        assertEquals(Json.parseToJsonElement("""{"session":"s","cards":{"~/a.html":{"Рис":{"done":null,"at":5}},"call:1":{}}}"""), body)
        assertEquals(mapOf("a" to mapOf("Рис" to Tick(true, 7))), DshClient.ticksReply("""{"cards":{"a":{"Рис":{"done":true,"at":7}}}}"""))
        assertNull(DshClient.ticksReply("<html>"))
        assertNull(DshClient.ticksReply("""{"error":"no"}"""))
    }

    @Test
    fun `a card goes by its path, or by its call when it has none`() {
        fun card(meta: String) = ChatItem.Card("card:toolu_1", "T", false, null, Json.parseToJsonElement(meta) as JsonObject)
        assertEquals("~/a.html", card("""{"path":"~/a.html","fragment":"<ul class=\"viz-checklist\">"}""").key)
        assertTrue(card("""{"path":"~/a.html","fragment":"<ul class=\"viz-checklist\">"}""").hasChecklist)
        assertEquals("call:toolu_1", card("""{"path":"","fragment":"<p>"}""").key)
    }
}
