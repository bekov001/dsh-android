package app.dsh.mobile.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Keeps the phone's ticks and the computer's the same. A tick goes out at
 * once. While a checklist is on screen the computer is asked again every few
 * seconds, so a tick made there shows here; it has no way to push one. What
 * could not be sent is tried again, ever more seldom, until it goes through.
 *
 * Every call comes from one thread, the app's main one.
 */
class TickSync(
    private val store: TickStore,
    /** Sends a chat's changes by card and returns what the computer holds for those cards; null when it keeps no ticks. */
    private val exchange: suspend (sessionId: String, cards: Map<String, CardTicks>) -> Map<String, CardTicks>?,
) {
    private val wake = Channel<Unit>(Channel.CONFLATED)

    /** The cards on screen by chat, once per place that shows one: the chat and the full screen. */
    private val watched = ArrayList<Pair<String, String>>()

    /** Keep a card current until the caller is cancelled. */
    suspend fun follow(sessionId: String, card: String): Nothing {
        val place = sessionId to card
        watched += place
        wake.trySend(Unit)
        try {
            awaitCancellation()
        } finally {
            watched -= place
        }
    }

    fun tick(sessionId: String, card: String, item: String, done: Boolean?) {
        store.tick(sessionId, card, item, done)
        wake.trySend(Unit)
    }

    /** Runs the exchange until cancelled. */
    suspend fun run(): Nothing {
        var failures = 0
        while (true) {
            val due = HashMap<String, MutableSet<String>>()
            watched.forEach { (chat, card) -> due.getOrPut(chat, ::HashSet) += card }
            store.unsent().forEach { (chat, cards) -> due.getOrPut(chat, ::HashSet) += cards }
            if (due.isEmpty()) {
                wake.receive()
                continue
            }
            failures = if (due.all { (chat, cards) -> sync(chat, cards) }) 0 else failures + 1
            withTimeoutOrNull((INTERVAL_MS shl failures.coerceAtMost(5)).coerceAtMost(RETRY_MAX_MS)) { wake.receive() }
        }
    }

    private suspend fun sync(chat: String, cards: Set<String>): Boolean {
        val sent = cards.associateWith { store.pending(chat, it) }
        val answer = try {
            exchange(chat, sent)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: return false
        cards.forEach { store.confirm(chat, it, sent.getValue(it), answer[it].orEmpty()) }
        return true
    }

    private companion object {
        const val INTERVAL_MS = 4_000L
        const val RETRY_MAX_MS = 60_000L
    }
}
