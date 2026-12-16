package app.dsh.mobile

import app.dsh.mobile.data.ChatItem
import app.dsh.mobile.data.DshClient
import app.dsh.mobile.data.Link
import app.dsh.mobile.data.wire.Credential
import app.dsh.mobile.data.wire.CredentialVault
import app.dsh.mobile.data.wire.RemoteException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Read-only run of the real client against the DSH host on this machine:
 * `DSH_LIVE=1 ./gradlew :app:testDebugUnitTest --tests '*LiveHostTest*'`.
 * It never sends a prompt. Output is counts only; no session text, no secrets.
 */
class LiveHostTest {
    private class MemoryVault : CredentialVault {
        var held: Credential? = null
        override fun load() = held
        override fun save(credential: Credential?) { held = credential }
    }

    /** The launch link `dsh web` printed last; it changes on every restart. DSH_LIVE_LINK targets another host, e.g. a staging one. */
    private fun launchLink(): String? = System.getenv("DSH_LIVE_LINK") ?: File(System.getProperty("user.home"), ".dsh/dsh-web.log").takeIf { it.exists() }
        ?.useLines { lines -> lines.mapNotNull { Regex("""https?://127\.0\.0\.1:\d+\S*[?&]token=\S+""").find(it)?.value }.lastOrNull() }

    @Test
    fun `lists folders, follows a session and pages its history`() = runBlocking {
        assumeTrue(System.getenv("DSH_LIVE") == "1")
        val link = launchLink()
        assumeTrue("no launch link in the DSH log", link != null)

        val vault = MemoryVault()
        val client = DshClient(vault)
        client.connect(link!!)
        assertNotNull(vault.held?.cookie)
        assertEquals(Link.Online, client.link.value)

        val folders = client.folders()
        val sessions = folders.flatMap { it.sessions }
        println("folders=${folders.size} sessions=${sessions.size} running=${sessions.count { it.running }}")
        assertTrue(sessions.isNotEmpty())
        assertTrue(sessions.none { !it.id.startsWith("session-") })

        // Following a cold session makes the host load its agent, so only the three newest are tried.
        val candidates = System.getenv("DSH_LIVE_SESSION")?.let(::listOf) ?: sessions.sortedByDescending { it.updatedAt }.take(3).map { it.id }
        var paged = false
        for (target in candidates) {
            val shot = withTimeout(30_000) { client.follow(target).first { it.items.isNotEmpty() } }
            println("snapshot items=${shot.items.size} kinds=${shot.items.groupingBy { it::class.simpleName }.eachCount()} running=${shot.running} hasEarlier=${shot.hasEarlier}")
            if (!shot.hasEarlier) continue
            client.loadEarlier(target)
            val more = withTimeout(30_000) { client.follow(target).first { it.items.size > shot.items.size } }
            println("after paging items=${more.items.size} hasEarlier=${more.hasEarlier}")
            assertEquals(shot.items.map { it.id }, more.items.map { it.id }.takeLast(shot.items.size))
            paged = true
            break
        }
        println("paging exercised=$paged")

        // The follow snapshot carries the session's model; the catalog names it. Nothing is selected.
        val catalog = client.models()
        val model = withTimeout(30_000) { client.follow(candidates.first()).first { it.items.isNotEmpty() } }.model
        println("catalog providers=${catalog.groups.size} models=${catalog.groups.sumOf { it.models.size }} sessionModel=${model != null} inCatalog=${model?.let { catalog.find(it) != null }}")
        assertTrue(catalog.groups.isNotEmpty())
        assertNotNull(model)

        // DSH_LIVE_DEEP=1 pages one session all the way back: compacted history carries the replace ranges.
        if (System.getenv("DSH_LIVE_DEEP") == "1") {
            val target = candidates.first()
            var shot = withTimeout(30_000) { client.follow(target).first { it.items.isNotEmpty() } }
            var pages = 0
            while (shot.hasEarlier && pages < 200) {
                client.loadEarlier(target)
                shot = withTimeout(30_000) { client.follow(target).first() }
                pages++
            }
            println("deep paging pages=$pages items=${shot.items.size} hasEarlier=${shot.hasEarlier}")
            assertTrue(!shot.hasEarlier || pages == 200)
        }

        // Photos in history are fetched by id; only their size is printed.
        for (target in candidates) {
            val shot = withTimeout(30_000) { client.follow(target).first { it.items.isNotEmpty() } }
            val photo = shot.items.filterIsInstance<ChatItem.User>().flatMap { it.attachments }.lastOrNull { it.image } ?: continue
            val bytes = client.image(target, photo.ref!!)
            println("photo bytes=${bytes.size}")
            assertTrue(bytes.isNotEmpty())
            break
        }

        // A reply's images are read from the computer by path.
        val picture = File("../docs/hero.png").canonicalFile
        assertArrayEquals(picture.readBytes(), client.file(picture.path))

        // A linked file opens by page, is copied whole, and says why when it can't.
        val session = candidates.first()
        val readme = File("../README.md").canonicalFile
        val page = client.textPage(session, readme.path, offset = 3, limit = 5)
        assertEquals(readme.readLines().subList(2, 7).joinToString("\n"), page.text)
        assertEquals(listOf(3, 5, false), listOf(page.offset, page.lines, page.eof))
        val copy = File.createTempFile("dsh", ".png").apply { deleteOnExit() }
        client.download(picture.path, copy)
        assertArrayEquals(picture.readBytes(), copy.readBytes())
        suspend fun refusal(read: suspend () -> Unit) = try { read(); null } catch (e: RemoteException) { e.code }
        assertEquals("workspace-file/not-found", refusal { client.textPage(session, readme.path + ".gone", 1, 5) })
        assertEquals("workspace-file/not-text", refusal { client.textPage(session, picture.path, 1, 5) })
        assertEquals("workspace-file/not-regular-file", refusal { client.textPage(session, readme.parent!!, 1, 5) })
        assertEquals("http-404", refusal { client.download(readme.path + ".gone", copy) })
        val root = folders.first { folder -> folder.sessions.any { it.id == session } }.sessions.first { it.id == session }.folderPath
        println("session folder entries=${client.folder(session, root).entries.size} outside=${refusal { client.folder(session, "/usr") }}")

        // dsh-voice answers its status probe when the plugin is installed. A clip is sent only
        // when DSH_LIVE_VOICE names an audio file: that spends one call on the host's STT chain.
        println("voice=${client.voiceAvailable()}")
        System.getenv("DSH_LIVE_VOICE")?.let { path ->
            val heard = client.transcribe(File(path).readBytes(), "audio/mp4")
            println("transcribed chars=${heard.text.length} action=${heard.action}")
            assertTrue(heard.text.isNotBlank())
        }

        // A card's document comes from the visualize plugin when it serves native clients; a host without the route answers null.
        val fragment = """<ul class="viz-schedule"><li class="c-red"><time>09:00</time><span>Live check</span></li></ul>"""
        val meta = kotlinx.serialization.json.buildJsonObject {
            put("kind", kotlinx.serialization.json.JsonPrimitive("visualize"))
            put("fragment", kotlinx.serialization.json.JsonPrimitive(fragment))
            put("title", kotlinx.serialization.json.JsonPrimitive("Live check"))
            put("mode", kotlinx.serialization.json.JsonPrimitive("inline"))
        }
        val document = client.cardDocument(meta, dark = true, palette = mapOf("foreground" to "#F2F2F3"))
        println("card document chars=${document?.length} supported=${document != null}")
        if (document != null) {
            assertTrue(document.startsWith("<!doctype html>"))
            assertTrue(fragment in document)
            assertTrue("color-scheme: dark" in document)
            assertTrue("--dsh-viz-foreground: #F2F2F3;" in document)
        }

        // The control stream opens read-only and fills the question state of live sessions.
        val events = launch { client.events.collect { } }
        val live = withTimeout(20_000) { client.questions(sessions.maxBy { it.updatedAt }.id).first() }
        println("control stream up; newest session has ${live.size} pending question calls")
        events.cancel()

        // A second client holding only the stored credential must work without the link.
        assertTrue(DshClient(vault).folders().isNotEmpty())
    }
}
