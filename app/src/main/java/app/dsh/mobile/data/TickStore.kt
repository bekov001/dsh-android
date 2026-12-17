package app.dsh.mobile.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * What a card's checklists show: an item, by its text, to whether it is
 * ticked. An item as the card was written is absent.
 */
typealias Ticks = Map<String, Boolean>

/** One change to one item: ticked, unticked, or null for back to how the card was written. [at] is in epoch milliseconds. */
@Serializable
data class Tick(val done: Boolean?, val at: Long)

/** The changes to one card's items, by the items' text. */
typealias CardTicks = Map<String, Tick>

/**
 * The ticks on the checklists of each chat's cards. The computer holds them
 * for every device; this is the phone's copy, with the changes the computer
 * has not confirmed yet, so ticking works and lasts without a connection.
 * Kept in app-private preferences.
 */
class TickStore(private val read: (key: String) -> String?, private val write: (key: String, value: String?) -> Unit) {
    constructor(context: Context) : this(context.getSharedPreferences("dsh", Context.MODE_PRIVATE))

    private constructor(prefs: android.content.SharedPreferences) : this(
        { prefs.getString(it, null) },
        { key, value -> prefs.edit().putString(key, value).apply() },
    )

    @Serializable
    private data class Held(val confirmed: CardTicks = emptyMap(), val pending: CardTicks = emptyMap()) {
        val shown: Ticks get() = (confirmed + pending).mapNotNull { (item, tick) -> tick.done?.let { item to it } }.toMap()
    }

    /** By chat, then by card. */
    private var held: Map<String, Map<String, Held>> = load(KEY, byChat(Held.serializer()))
    private val state = MutableStateFlow(held.mapValues { (_, cards) -> cards.mapValues { it.value.shown } })

    /** What to show, by chat, then by card ([ChatItem.Card.key]). */
    val ticks: StateFlow<Map<String, Map<String, Ticks>>> = state

    /** Record the user's change; it stays pending until [confirm]. */
    fun tick(sessionId: String, card: String, item: String, done: Boolean?, now: Long = System.currentTimeMillis()) = change(sessionId, card) { was ->
        // Later than what it replaces, even when that was made by a clock ahead of this one.
        val at = maxOf(now, (was.pending[item]?.at ?: 0) + 1, (was.confirmed[item]?.at ?: 0) + 1)
        was.copy(pending = was.pending + (item to Tick(done, at)))
    }

    /** The changes to a card the computer has not confirmed. */
    fun pending(sessionId: String, card: String): CardTicks = held[sessionId]?.get(card)?.pending.orEmpty()

    /** The cards of every chat with changes to send. */
    fun unsent(): Map<String, Set<String>> = held.mapValues { (_, cards) -> cards.filterValues { it.pending.isNotEmpty() }.keys }.filterValues { it.isNotEmpty() }

    /** Take the computer's answer for a card after it was sent [sent]. A change made since then stays pending. */
    fun confirm(sessionId: String, card: String, sent: CardTicks, answer: CardTicks) = change(sessionId, card) { was ->
        Held(answer, was.pending.filter { (item, tick) -> sent[item] != tick })
    }

    private fun change(sessionId: String, card: String, next: (Held) -> Held) {
        val was = held[sessionId]?.get(card) ?: Held()
        val now = next(was)
        if (now == was) return
        held = held + (sessionId to held[sessionId].orEmpty() + (card to now))
        write(KEY, Json.encodeToString(byChat(Held.serializer()), held))
        state.update { all -> all + (sessionId to all[sessionId].orEmpty() + (card to now.shown)) }
    }

    /**
     * The ticks version 0.7.2 kept for a card, by the item's number on it.
     * They are given once: the card's page turns them into ticks by text.
     */
    fun takeNumbered(sessionId: String, cardId: String): Map<Int, Boolean> {
        val serializer = byChat(MapSerializer(Int.serializer(), Boolean.serializer()))
        val all = load(NUMBERED_KEY, serializer)
        val found = all[sessionId]?.get(cardId) ?: return emptyMap()
        val left = all.mapValues { (chat, cards) -> if (chat == sessionId) cards - cardId else cards }.filterValues { it.isNotEmpty() }
        write(NUMBERED_KEY, if (left.isEmpty()) null else Json.encodeToString(serializer, left))
        return found
    }

    private fun <T> byChat(of: KSerializer<T>) = MapSerializer(String.serializer(), MapSerializer(String.serializer(), of))

    private fun <T> load(key: String, serializer: KSerializer<Map<String, T>>): Map<String, T> =
        read(key)?.let { runCatching { Json.decodeFromString(serializer, it) }.getOrNull() } ?: emptyMap()

    private companion object {
        const val KEY = "shared-ticks"
        const val NUMBERED_KEY = "ticks"
    }
}
