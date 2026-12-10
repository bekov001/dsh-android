package app.dsh.mobile.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** The pinned list, persisted in app-private preferences. */
class AgentStore(context: Context, private val key: String = "agents") {
    private val prefs = context.getSharedPreferences("dsh", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(Agent.serializer())

    private val state = MutableStateFlow(load())
    val agents: StateFlow<List<Agent>> = state

    fun add(agent: Agent) = change { list -> list.filterNot { it.sessionId == agent.sessionId } + agent }

    fun replace(agents: List<Agent>) = change { agents }

    fun remove(sessionId: String) = change { list -> list.filterNot { it.sessionId == sessionId } }

    fun update(sessionId: String, transform: (Agent) -> Agent) =
        change { list -> list.map { if (it.sessionId == sessionId) transform(it) else it } }

    /** Fill in the folder of chats pinned before agents kept it. */
    fun fillFolders(paths: Map<String, String>) {
        if (state.value.none { it.folderPath.isEmpty() && !paths[it.sessionId].isNullOrEmpty() }) return
        change { list -> list.map { if (it.folderPath.isEmpty()) it.copy(folderPath = paths[it.sessionId].orEmpty()) else it } }
    }

    private fun change(transform: (List<Agent>) -> List<Agent>) {
        state.update(transform)
        prefs.edit().putString(key, json.encodeToString(serializer, state.value)).apply()
    }

    private fun load(): List<Agent> = runCatching {
        json.decodeFromString(serializer, prefs.getString(key, null) ?: "[]")
    }.getOrDefault(emptyList())
}
