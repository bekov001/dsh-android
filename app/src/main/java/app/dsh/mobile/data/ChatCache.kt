package app.dsh.mobile.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

/**
 * The last [LIMIT] messages of each pinned chat, kept on the phone so a chat
 * opens at once and still reads with no connection to the computer. Only
 * finished user and assistant messages are kept: tool rows, thinking and a
 * reply still being written are left to the live transcript. Photos keep
 * their reference, not their bytes, so they load again once online.
 */
class ChatCache(private val dir: File) {
    private val json = Json { ignoreUnknownKeys = true }

    /** The saved messages as a transcript to show until the host answers, or null when none are saved. */
    fun load(sessionId: String): ChatSnapshot? = runCatching {
        val saved = json.decodeFromString(Saved.serializer(), file(sessionId).readText())
        ChatSnapshot(saved.items.map { it.item() }, running = false)
    }.getOrNull()?.takeIf { it.items.isNotEmpty() }

    /** Save what [keep] picks from [items]. Writes go through a temporary file, so a crash never leaves half a chat. */
    fun save(sessionId: String, items: List<Saved.Item>) {
        dir.mkdirs()
        val target = file(sessionId)
        val partial = File(dir, target.name + ".tmp")
        partial.writeText(json.encodeToString(Saved.serializer(), Saved(items)))
        if (!partial.renameTo(target)) {
            target.delete()
            partial.renameTo(target)
        }
    }

    fun remove(sessionId: String) {
        file(sessionId).delete()
    }

    /** Session ids come from the host, so the file name is their hash rather than the id itself. */
    private fun file(sessionId: String): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(sessionId.toByteArray())
        return File(dir, digest.joinToString("") { "%02x".format(it) }.take(32) + ".json")
    }

    @Serializable
    class Saved(val items: List<Item>, val version: Int = 1) {
        @Serializable
        data class Item(val id: String, val user: Boolean, val text: String, val files: List<SavedFile> = emptyList()) {
            fun item(): ChatItem = if (user) {
                ChatItem.User(id, text, files.map { AttachmentLabel(it.name, it.image, id = it.id, path = it.path) })
            } else ChatItem.Assistant(id, text)
        }

        @Serializable
        data class SavedFile(val name: String, val image: Boolean, val id: String? = null, val path: String? = null)
    }

    companion object {
        const val LIMIT = 30

        /**
         * The newest [LIMIT] finished messages of [items], oldest first. A
         * message this phone sent that the host has not echoed yet is left
         * out: it may never arrive.
         */
        fun keep(items: List<ChatItem>): List<Saved.Item> = items.mapNotNull { item ->
            when {
                item is ChatItem.User && !item.id.startsWith("sent:") ->
                    Saved.Item(item.id, user = true, item.text, item.attachments.map { Saved.SavedFile(it.name, it.image, it.id, it.path) })
                item is ChatItem.Assistant && !item.streaming && item.text.isNotBlank() ->
                    Saved.Item(item.id, user = false, item.text)
                else -> null
            }
        }.takeLast(LIMIT)
    }
}
