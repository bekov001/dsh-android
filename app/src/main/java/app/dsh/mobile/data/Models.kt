package app.dsh.mobile.data

import kotlinx.serialization.Serializable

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
)

sealed interface ChatItem {
    val id: String

    data class User(override val id: String, val text: String) : ChatItem
    data class Assistant(override val id: String, val text: String, val streaming: Boolean = false) : ChatItem
    data class Thinking(override val id: String, val text: String, val streaming: Boolean = false) : ChatItem
    data class Tool(override val id: String, val name: String, val detail: String, val state: ToolState) : ChatItem
    data class Notice(override val id: String, val text: String) : ChatItem
}

enum class ToolState { Running, Done, Failed }

/** What the host reports about one session while it is followed. */
data class ChatSnapshot(val items: List<ChatItem>, val running: Boolean, val hasEarlier: Boolean = false)

enum class Link { Offline, Connecting, Online }
