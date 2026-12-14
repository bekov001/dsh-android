package app.dsh.mobile.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * The ticks on one card's checklists: the number of an item, counted through
 * the card, to whether it is ticked. An item the user never touched is absent
 * and shows as the card was written.
 */
typealias Ticks = Map<Int, Boolean>

/** The ticks the user left on the cards of each chat, persisted in app-private preferences. */
class TickStore(context: Context) {
    private val prefs = context.getSharedPreferences("dsh", Context.MODE_PRIVATE)
    private val serializer = MapSerializer(String.serializer(), MapSerializer(String.serializer(), MapSerializer(Int.serializer(), Boolean.serializer())))

    private val state = MutableStateFlow(load())

    /** By chat, then by card. */
    val ticks: StateFlow<Map<String, Map<String, Ticks>>> = state

    fun set(sessionId: String, cardId: String, index: Int, done: Boolean) {
        state.update { all ->
            val chat = all[sessionId].orEmpty()
            all + (sessionId to chat + (cardId to chat[cardId].orEmpty() + (index to done)))
        }
        prefs.edit().putString(KEY, Json.encodeToString(serializer, state.value)).apply()
    }

    private fun load(): Map<String, Map<String, Ticks>> = runCatching {
        Json.decodeFromString(serializer, prefs.getString(KEY, null) ?: "{}")
    }.getOrDefault(emptyMap())

    private companion object {
        const val KEY = "ticks"
    }
}
