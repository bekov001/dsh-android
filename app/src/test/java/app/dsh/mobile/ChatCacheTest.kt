package app.dsh.mobile

import app.dsh.mobile.data.Attachment
import app.dsh.mobile.data.AttachmentLabel
import app.dsh.mobile.data.ChatCache
import app.dsh.mobile.data.ChatItem
import app.dsh.mobile.data.ToolState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ChatCacheTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `only finished user and assistant messages are kept, newest thirty`() {
        val items = buildList {
            repeat(40) { add(ChatItem.User("u$it", "question $it")); add(ChatItem.Assistant("a$it", "answer $it")) }
            add(ChatItem.Thinking("t", "hmm"))
            add(ChatItem.Tool("tool", "bash", "ls", ToolState.Done))
            add(ChatItem.Notice("n", "Stopped"))
            add(ChatItem.User("sent:r1", "not echoed yet"))
            add(ChatItem.Assistant("live", "half a reply", streaming = true))
        }
        val kept = ChatCache.keep(items)
        assertEquals(ChatCache.LIMIT, kept.size)
        assertEquals("u25", kept.first().id)
        assertEquals("a39", kept.last().id)
    }

    @Test
    fun `saved messages read back as the transcript, photos by reference only`() {
        val photo = Attachment("cat.jpg", "image/jpeg", byteArrayOf(1, 2, 3))
        val items = listOf(
            ChatItem.User("u1", "look", listOf(AttachmentLabel("cat.jpg", image = true, id = "att-1", local = photo))),
            ChatItem.Assistant("a1", "**a cat**"),
        )
        val cache = ChatCache(folder.root)
        cache.save("session-1", ChatCache.keep(items))

        val read = ChatCache(folder.root).load("session-1")!!
        assertFalse(read.running)
        assertFalse(read.hasEarlier)
        assertEquals(
            listOf(
                ChatItem.User("u1", "look", listOf(AttachmentLabel("cat.jpg", image = true, id = "att-1"))),
                ChatItem.Assistant("a1", "**a cat**"),
            ),
            read.items,
        )
    }

    @Test
    fun `a chat with nothing saved, a removed chat and a damaged file all read as none`() {
        val cache = ChatCache(folder.root)
        assertNull(cache.load("never-opened"))

        cache.save("gone", ChatCache.keep(listOf(ChatItem.User("u", "hi"))))
        cache.remove("gone")
        assertNull(cache.load("gone"))

        cache.save("broken", ChatCache.keep(listOf(ChatItem.User("u", "hi"))))
        folder.root.listFiles()!!.single().writeText("{not json")
        assertNull(cache.load("broken"))
    }

    @Test
    fun `a newer save replaces the older one and leaves no temporary file`() {
        val cache = ChatCache(folder.root)
        cache.save("s", ChatCache.keep(listOf(ChatItem.User("u1", "first"))))
        cache.save("s", ChatCache.keep(listOf(ChatItem.User("u1", "first"), ChatItem.Assistant("a1", "second"))))
        assertEquals(listOf("u1", "a1"), cache.load("s")!!.items.map { it.id })
        assertEquals(1, folder.root.listFiles()!!.size)
    }
}
