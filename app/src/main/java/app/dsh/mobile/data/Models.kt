package app.dsh.mobile.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/** A workspace folder on the host and the sessions stored in it. */
data class Folder(val path: String, val name: String, val sessions: List<SessionInfo>)

data class SessionInfo(
    val id: String,
    val title: String,
    val folderPath: String,
    val updatedAt: Long,
    val running: Boolean,
)

/** A session the user pinned to the home list under a name of their own. */
@Serializable
data class Agent(
    val sessionId: String,
    val name: String,
    val color: Int,
    val folderName: String = "",
    val preview: String = "",
    val lastActivity: Long = 0,
    val unread: Boolean = false,
    /** Which face the avatar draws ([app.dsh.mobile.ui.Faces]); -1 for chats pinned before faces existed. */
    val face: Int = -1,
    /** Agent mode: notify only when the agent pings or asks, not after every reply. */
    val agentMode: Boolean = false,
    /** The session's folder on the computer; relative image paths in replies start here. Empty until the folder list loads. */
    val folderPath: String = "",
)

/** A file or image picked for the next message, read into memory. */
class Attachment(val name: String, val mediaType: String, val bytes: ByteArray) {
    /** The host takes these four as inline images; anything else is uploaded as a file. */
    val isImage: Boolean get() = mediaType in IMAGE_TYPES

    val label: AttachmentLabel get() = AttachmentLabel(name, isImage, local = takeIf { isImage })

    companion object {
        val IMAGE_TYPES = setOf("image/png", "image/jpeg", "image/webp", "image/gif")

        /** Per-file ceiling. The bytes travel base64-encoded in one JSON request. */
        const val MAX_BYTES = 20 * 1024 * 1024

        const val MAX_PER_MESSAGE = 8
    }
}

/**
 * How an attachment shows in a message. An image's bytes come from [local]
 * when it was sent from here, from the file at [path] on the computer when a
 * reply shows one, else from the host's store by [ref], the image reference
 * the host stored in the message (its [id] is the `attachmentId` in it).
 */
data class AttachmentLabel(
    val name: String,
    val image: Boolean,
    val id: String? = null,
    val local: Attachment? = null,
    val path: String? = null,
    val ref: JsonObject? = null,
)

sealed interface ChatItem {
    val id: String

    data class User(override val id: String, val text: String, val attachments: List<AttachmentLabel> = emptyList()) : ChatItem
    data class Assistant(override val id: String, val text: String, val streaming: Boolean = false) : ChatItem
    data class Thinking(override val id: String, val text: String, val streaming: Boolean = false) : ChatItem
    data class Tool(override val id: String, val name: String, val detail: String, val state: ToolState) : ChatItem
    data class Notice(override val id: String, val text: String) : ChatItem

    /**
     * A card the agent drew with the host's `visualize` tool: a schedule, a
     * chart, a diagram. [meta] is the tool result's meta as the host sent it;
     * the host turns it into the document a web view shows. A [page] is built
     * for a full screen and opens there, with [summary] saying what it is for.
     */
    data class Card(override val id: String, val title: String, val page: Boolean, val summary: String?, val meta: JsonObject) : ChatItem {
        /**
         * What the plugin knows the card by on every device, for the ticks on
         * its checklists: its path, which a patched card keeps, else its call.
         */
        val key: String get() = meta["path"].str()?.takeIf(String::isNotEmpty) ?: "call:${id.removePrefix("card:")}"

        val hasChecklist: Boolean get() = "viz-checklist" in meta["fragment"].str().orEmpty()
    }
}

enum class ToolState { Running, Done, Failed }

/**
 * What the host reports about one session while it is followed; [model] is
 * where its next request goes. [turnSince] and [compactingSince] are the
 * computer's clock, null when no turn or compaction runs or its start is not loaded.
 */
data class ChatSnapshot(
    val items: List<ChatItem>,
    val running: Boolean,
    val hasEarlier: Boolean = false,
    val model: ModelSelection? = null,
    val turnSince: Long? = null,
    val compactingSince: Long? = null,
)

/** A run time such as `5s`, `2m 3s` or `1h 0m 7s`. */
fun duration(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val hours = total / 3600
    val minutes = total / 60 % 60
    return buildString {
        if (hours > 0) append("${hours}h ")
        if (total >= 60) append("${minutes}m ")
        append("${total % 60}s")
    }
}

enum class Link { Offline, Connecting, Online }
