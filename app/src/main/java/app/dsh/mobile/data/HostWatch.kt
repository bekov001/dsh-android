package app.dsh.mobile.data

import app.dsh.mobile.data.wire.WireJson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * Folds the `session/control` stream into what the app cares about: which
 * question calls each session waits on, and when a turn ends.
 *
 * The stream opens with a `baseline` of every live session's projections and
 * then sends `projection` frames: DSH 0.2.2 lists every key one event changed
 * in `changes` (`{key, val}`), older hosts send one `key`/`value` per frame. A turn's end shows in the
 * `turnOutline` projection: its newest entry gets its `response` when
 * `turn/end` commits. A baseline only records state, so reconnecting never
 * repeats a notification.
 */
class HostWatch {
    private class Outline(val turns: Int, val response: String)

    private val outlines = HashMap<String, Outline>()
    private val known = HashMap<String, Set<String>>()
    private val pings = HashMap<String, Int>()
    private val state = MutableStateFlow<Map<String, List<PendingQuestion>>>(emptyMap())

    /** Active question calls per session id. */
    val questions: StateFlow<Map<String, List<PendingQuestion>>> = state

    @Synchronized
    fun baseline(value: JsonObject) {
        outlines.clear()
        known.clear()
        pings.clear()
        val sessions = value["projections"].obj().orEmpty()
        val next = HashMap(state.value)
        for ((sessionId, entry) in sessions) {
            val values = entry.obj()?.get("values").obj() ?: continue
            values["turnOutline"]?.let { outlines[sessionId] = outline(it) }
            values["pings"]?.let { pings[sessionId] = pingsOf(it).count }
            if ("userQuestions" in values) {
                val active = active(values["userQuestions"])
                known[sessionId] = active.mapTo(HashSet()) { it.callId }
                next[sessionId] = active
            }
        }
        state.value = next
    }

    /** One `projection` frame; returns what the user should hear about. */
    @Synchronized
    fun projection(frame: JsonObject): List<HostEvent> {
        val sessionId = frame["sessionId"].str() ?: return emptyList()
        val changes = frame["changes"].arr()
            ?: return change(sessionId, frame["key"].str(), frame["value"])
        return changes.flatMap { entry ->
            val item = entry.obj() ?: return@flatMap emptyList()
            change(sessionId, item["key"].str(), item["val"])
        }
    }

    /** One changed projection key of one session. */
    private fun change(sessionId: String, key: String?, value: JsonElement?): List<HostEvent> {
        return when (key) {
            "turnOutline" -> {
                val now = outline(value)
                val before = outlines.put(sessionId, now)
                val finished = before != null && now.response.isNotEmpty() &&
                    (now.turns > before.turns || before.response.isEmpty())
                if (finished) listOf(HostEvent.TurnFinished(sessionId, now.response)) else emptyList()
            }
            "pings" -> {
                val now = pingsOf(value)
                val before = pings.put(sessionId, now.count)
                // A session first seen here pinged just now: its count only rises when a ping is sent.
                if (now.count > (before ?: 0) && now.last != null) listOf(HostEvent.Pinged(sessionId, now.last.message)) else emptyList()
            }
            "userQuestions" -> {
                val active = active(value)
                state.update { it + (sessionId to active) }
                val before = known.put(sessionId, active.mapTo(HashSet()) { it.callId }).orEmpty()
                active.filter { it.callId !in before }.map { call ->
                    HostEvent.QuestionAsked(sessionId, call.callId, call.questions.firstOrNull()?.question.orEmpty())
                }
            }
            else -> emptyList()
        }
    }

    /** The questions a follow snapshot carried for one session. */
    @Synchronized
    fun snapshot(sessionId: String, projections: JsonObject?) {
        val value = projections?.get("userQuestions") ?: return
        val active = active(value)
        known[sessionId] = active.mapTo(HashSet()) { it.callId }
        state.update { it + (sessionId to active) }
    }

    /** Drop a call the user just answered, before the host confirms it. */
    @Synchronized
    fun answered(sessionId: String, callId: String) {
        state.update { all -> all + (sessionId to all[sessionId].orEmpty().filterNot { it.callId == callId }) }
    }

    private fun outline(value: JsonElement?): Outline {
        val turns = value.arr().orEmpty()
        return Outline(turns.size, turns.lastOrNull().obj()?.get("response").str().orEmpty())
    }

    private fun pingsOf(value: JsonElement?): PingsProjection = runCatching {
        WireJson.decodeFromJsonElement(PingsProjection.serializer(), value ?: return PingsProjection())
    }.getOrDefault(PingsProjection())

    private fun active(value: JsonElement?): List<PendingQuestion> = runCatching {
        WireJson.decodeFromJsonElement(QuestionsProjection.serializer(), value ?: return emptyList()).active
    }.getOrDefault(emptyList())
}
