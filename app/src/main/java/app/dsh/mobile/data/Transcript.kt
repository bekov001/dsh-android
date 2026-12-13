package app.dsh.mobile.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import java.util.Locale
import java.util.TreeMap

internal fun JsonElement?.obj(): JsonObject? = this as? JsonObject
internal fun JsonElement?.arr(): JsonArray? = this as? JsonArray
internal fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
internal fun JsonElement?.long(): Long? = (this as? JsonPrimitive)?.longOrNull
internal fun JsonElement?.bool(): Boolean? = (this as? JsonPrimitive)?.booleanOrNull

/**
 * One session's transcript, folded from what `session/follow` and
 * `session/page` deliver: durable events keyed by their dense `seq`, the
 * assistant attempt still streaming, and prompts sent but not yet echoed.
 * Only the event types the chat renders are kept; a snapshot is mostly
 * `request/header` records, which are dropped on arrival.
 */
class Transcript {
    private val events = TreeMap<Long, JsonObject>()

    /**
     * Seqs of the surface nodes in surface order. A `replace` names its range
     * by surface position, and surface order stops matching seq order once a
     * replacement node (with a high seq) stands in for older ones, so the
     * range cannot be read off [events].
     */
    private val surface = ArrayList<Long>()
    private var cursorSeq = 0L
    private var more = false
    private var live: Live? = null
    private var commitSeq: Long? = null
    private val pending = LinkedHashMap<String, Pending>()

    /** Attachments of prompts sent from here, by the seq of their echo: their photos need no download. */
    private val sent = HashMap<Long, List<AttachmentLabel>>()

    /** A prompt sent but not yet echoed, and the newest seq held when it went out. */
    private class Pending(val item: ChatItem.User, val afterSeq: Long)

    private class Live(val attemptId: String) {
        val blocks = TreeMap<Int, LiveBlock>()
    }

    private class LiveBlock(var type: String) {
        val text = StringBuilder()
        var name = ""
    }

    /** `throughSeq` for paging: the newest seq the host has confirmed. */
    val cursor: Long @Synchronized get() = cursorSeq

    /** Oldest seq held, the exclusive `beforeSeq` of the next older page. */
    val firstSeq: Long? @Synchronized get() = oldest

    private var oldest: Long? = null

    /** The first frame of a follow stream; also what a reopened stream starts with. */
    @Synchronized
    fun snapshot(frame: JsonObject) {
        cursorSeq = frame["cursor"].long() ?: cursorSeq
        val records = frame["records"].arr().orEmpty()
        val first = records.firstNotNullOfOrNull { it.obj()?.get("event").obj()?.get("seq").long() }
        // A snapshot that starts past what is held leaves a gap: restart from it.
        if (first != null && oldest != null && first > (events.lastKey0() ?: 0) + 1) {
            events.clear()
            surface.clear()
            oldest = null
        }
        if (oldest == null || (first != null && first <= oldest!!)) more = frame["hasMore"].bool() ?: false
        records.forEach { it.obj()?.get("event").obj()?.let(::store) }
        live = null
        commitSeq = null
        frame["assistantStream"].obj()?.get("activeAttempt").obj()?.let { attempt ->
            val started = Live(attempt["attemptId"].str().orEmpty())
            live = started
            attempt["stream"].arr().orEmpty().forEach { it.obj()?.let { record -> compact(started, record) } }
        }
    }

    @Synchronized
    fun event(event: JsonObject) {
        val seq = event["seq"].long() ?: return
        store(event)
        if (seq > cursorSeq) cursorSeq = seq
        if (commitSeq != null && seq >= commitSeq!!) {
            live = null
            commitSeq = null
        }
    }

    /** One `assistant-stream` frame of the attempt being generated. */
    @Synchronized
    fun stream(frame: JsonObject) {
        when (frame["type"].str()) {
            "start" -> {
                live = Live(frame["attemptId"].str().orEmpty())
                commitSeq = null
            }
            "chunk" -> frame["chunk"].obj()?.let { chunk -> (live ?: Live(frame["attemptId"].str().orEmpty()).also { live = it }).apply(chunk) }
            "end" -> {
                val outcome = frame["outcome"].obj()
                val seq = outcome?.get("seq").long()
                // The durable message may trail this frame; hold the buffer until it lands.
                if (outcome?.get("kind").str() == "committed" && seq != null && !events.containsKey(seq)) commitSeq = seq
                else live = null
            }
        }
    }

    /** An older page from `session/page`. */
    @Synchronized
    fun older(records: List<JsonObject>, hasMore: Boolean) {
        // The page precedes everything held, so its surface nodes go in front.
        val later = ArrayList(surface)
        surface.clear()
        records.forEach { it["event"].obj()?.let(::store) }
        surface.addAll(later)
        more = hasMore
    }

    @Synchronized
    fun optimistic(requestId: String, text: String, attachments: List<AttachmentLabel> = emptyList()) {
        pending[requestId] = Pending(ChatItem.User("sent:$requestId", text, attachments), cursorSeq)
    }

    @Synchronized
    fun dropOptimistic(requestId: String) {
        pending.remove(requestId)
    }

    private fun store(event: JsonObject) {
        val seq = event["seq"].long() ?: return
        if (oldest == null || seq < oldest!!) oldest = seq
        when (val op = event["surfaceOp"]) {
            null -> Unit
            is JsonObject -> if (op["op"].str() == "replace") replace(seq, op) else surface += seq
            else -> surface += seq
        }
        if (event["type"].str() in KEPT) events[seq] = event
    }

    /**
     * Put `seq` in place of the surface nodes from `startSeq` through
     * `endSeq`, both inclusive in surface order. When the start was never
     * loaded (it lies before the oldest page held), the range runs from the
     * oldest node held; when the end is missing too, nothing is shadowed.
     */
    private fun replace(seq: Long, op: JsonObject) {
        val end = surface.indexOf(op["endSeq"].long() ?: seq)
        val start = surface.indexOf(op["startSeq"].long() ?: seq).let { if (it < 0 && end >= 0) 0 else it }
        if (start < 0 || end < start) {
            surface += seq
            return
        }
        val shadowed = surface.subList(start, end + 1)
        shadowed.forEach { events.remove(it) }
        shadowed.clear()
        surface.add(start, seq)
    }

    private fun Live.apply(chunk: JsonObject) {
        val index = (chunk["index"].long() ?: 0).toInt()
        when (chunk["type"].str()) {
            "block-start" -> blocks[index] = LiveBlock(chunk["blockType"].str() ?: "text")
            "text-delta" -> blocks.getOrPut(index) { LiveBlock("text") }.text.append(chunk["text"].str().orEmpty())
            "reasoning-delta" -> blocks.getOrPut(index) { LiveBlock("reasoning") }.text.append(chunk["text"].str().orEmpty())
            "tool-call-delta" -> blocks.getOrPut(index) { LiveBlock("tool-call") }.let { block ->
                chunk["name"].str()?.let { block.name = it }
                block.text.append(chunk["argumentsDelta"].str().orEmpty())
            }
        }
    }

    /** The run-length form an attempt's stream takes in a snapshot. */
    private fun compact(target: Live, record: JsonObject) {
        val index = (record["index"].long() ?: 0).toInt()
        when (record["type"].str()) {
            "chunk" -> record["chunk"].obj()?.let { target.apply(it) }
            "text-chunks" -> target.blocks.getOrPut(index) { LiveBlock("text") }.text.append(record["texts"].joined())
            "reasoning-chunks" -> target.blocks.getOrPut(index) { LiveBlock("reasoning") }.text.append(record["texts"].joined())
            "tool-call-chunks" -> target.blocks.getOrPut(index) { LiveBlock("tool-call") }.let { block ->
                record["name"].str()?.let { block.name = it }
                block.text.append(record["args"].joined())
            }
        }
    }

    @Synchronized
    fun render(): ChatSnapshot {
        val items = ArrayList<ChatItem>()
        val tools = HashMap<String, Int>()
        val approvals = HashMap<String, Int>()
        val cards = HashMap<String, Int>()
        val replaced = HashSet<Int>()
        val unsent = LinkedHashMap(pending)
        var turnOpen = false
        var turnSeq = 0L
        var turnSince: Long? = null
        var compactingSince: Long? = null
        val summaries = HashMap<String, JsonObject>()
        fun tool(callId: String, name: String, arguments: String?) {
            if (callId in tools) return
            if (name == "notify_user") {
                // dsh-ping: show what the agent sent to the phone, not a tool row.
                tools[callId] = -1
                items += ChatItem.Notice("ping:$callId", "Pinged you: ${toolDetail(arguments)}")
                return
            }
            tools[callId] = items.size
            items += ChatItem.Tool("tool:$callId", name, toolDetail(arguments), ToolState.Running)
        }
        for ((seq, event) in events) {
            val data = event["data"].obj() ?: continue
            when (event["type"].str()) {
                "user/message" -> {
                    val source = data["source"].obj()
                    if (source?.get("kind").str() == "compact-checkpoint") {
                        items += ChatItem.Notice("compact:$seq", compactionText(summaries[source?.get("compactionId").str()]))
                    }
                    if (source?.get("kind").str() != "user") continue
                    source?.get("rpcId").str()?.let { rpcId ->
                        unsent.remove(rpcId)
                        pending.remove(rpcId)?.let { if (it.item.attachments.isNotEmpty()) sent[seq] = it.item.attachments }
                    }
                    val stored = contentAttachments(data["content"])
                    val local = sent[seq]?.takeIf { it.size == stored.size }
                    val attachments = if (local == null) stored else stored.zip(local) { file, mine -> file.copy(local = mine.local) }
                    items += ChatItem.User("user:$seq", contentText(data["content"]), attachments)
                }
                "assistant/message" -> {
                    val message = data["message"].obj() ?: continue
                    message["content"].arr().orEmpty().forEachIndexed { index, part ->
                        val block = part.obj() ?: return@forEachIndexed
                        val text = block["text"].str().orEmpty()
                        when (block["type"].str()) {
                            "text" -> if (text.isNotBlank()) items += ChatItem.Assistant("msg:$seq:$index", text)
                            "reasoning" -> if (text.isNotBlank()) items += ChatItem.Thinking("msg:$seq:$index", text)
                            "tool-call" -> tool(block["id"].str() ?: "$seq:$index", block["name"].str().orEmpty(), block["arguments"].str())
                        }
                    }
                }
                "tool/call" -> tool(data["callId"].str() ?: "$seq", data["name"].str().orEmpty(), data["arguments"].str())
                "tool/result" -> {
                    val message = data["message"].obj() ?: continue
                    val at = tools[message["toolCallId"].str()]?.takeIf { it >= 0 } ?: continue
                    val failed = message["isError"].bool() == true
                    val card = if (failed) null else card(items[at].id, data["meta"].obj())
                    if (card == null) {
                        items[at] = (items[at] as ChatItem.Tool).copy(state = if (failed) ToolState.Failed else ToolState.Done)
                        continue
                    }
                    // A patched card keeps its path: only its newest version is shown, where that call ran.
                    card.meta["path"].str()?.takeIf(String::isNotEmpty)?.let { path -> cards.put(path, at)?.let(replaced::add) }
                    items[at] = card
                }
                // The phone cannot answer an approval: the host only asks clients that hold its
                // event stream, and one that drops mid-request fails the approval. Say where to look.
                "approval/asked" -> {
                    val id = data["id"].str() ?: continue
                    approvals[id] = items.size
                    items += ChatItem.Notice("approval:$id", "Waiting for approval on your computer: ${data["toolName"].str() ?: "a tool"}")
                }
                "approval/decided" -> {
                    val at = approvals.remove(data["id"].str()) ?: continue
                    val outcome = when (data["outcome"].str()) {
                        "allowed-once" -> "allowed"
                        "rejected" -> "rejected"
                        else -> "not answered"
                    }
                    items[at] = ChatItem.Notice(items[at].id, (items[at] as ChatItem.Notice).text.replace("Waiting for approval on your computer", "Approval $outcome"))
                }
                "compaction/start" -> compactingSince = event["time"].long()
                "compaction/summary" -> data["compactionId"].str()?.let { summaries[it] = data }
                "compaction/end" -> compactingSince = null
                "turn/start" -> {
                    turnOpen = true
                    turnSeq = seq
                    turnSince = event["time"].long()
                    compactingSince = null
                }
                "turn/end" -> {
                    turnOpen = false
                    turnSince = null
                    // A host that died while compacting never wrote the end.
                    compactingSince = null
                    // A turn stopped before it wrote its prompt drops the prompt, so no
                    // user/message ever echoes it. Show it here instead of leaving it
                    // pending, which kept the chat looking busy.
                    val dropped = unsent.filterValues { it.afterSeq < turnSeq }.keys
                    dropped.forEach { items += unsent.remove(it)!!.item }
                    val reason = data["reason"].obj()
                    when (reason?.get("kind").str()) {
                        "error" -> items += ChatItem.Notice("end:$seq", reason?.get("error").obj()?.get("message").str() ?: "The turn failed")
                        "aborted" -> items += ChatItem.Notice("end:$seq", "Stopped")
                    }
                }
            }
        }
        if (replaced.isNotEmpty()) {
            val kept = items.filterIndexed { index, _ -> index !in replaced }
            items.clear()
            items += kept
        }
        live?.let { attempt ->
            for ((index, block) in attempt.blocks) {
                val id = "live:${attempt.attemptId}:$index"
                when (block.type) {
                    "text" -> if (block.text.isNotBlank()) items += ChatItem.Assistant(id, block.text.toString(), streaming = true)
                    "reasoning" -> if (block.text.isNotBlank()) items += ChatItem.Thinking(id, block.text.toString(), streaming = true)
                    "tool-call" -> items += ChatItem.Tool(id, block.name, toolDetail(block.text.toString()), ToolState.Running)
                }
            }
        }
        unsent.values.forEach { items += it.item }
        return ChatSnapshot(
            items,
            running = turnOpen || live != null || unsent.isNotEmpty(),
            hasEarlier = more,
            turnSince = turnSince,
            compactingSince = compactingSince,
        )
    }

    private companion object {
        val KEPT = setOf("user/message", "assistant/message", "tool/call", "tool/result", "turn/start", "turn/end", "approval/asked", "approval/decided", "compaction/start", "compaction/summary", "compaction/end")
        val lenient = Json { ignoreUnknownKeys = true }

        fun TreeMap<Long, JsonObject>.lastKey0(): Long? = if (isEmpty()) null else lastKey()

        fun JsonElement?.joined(): String = arr().orEmpty().joinToString("") { it.str().orEmpty() }

        fun contentText(content: JsonElement?): String = content.arr().orEmpty()
            .mapNotNull { part -> part.obj()?.takeIf { it["type"].str() == "text" }?.get("text").str() }
            .joinToString("\n").trim()

        /** Image and file parts of a message, by the name the host stored them under. */
        fun contentAttachments(content: JsonElement?): List<AttachmentLabel> = content.arr().orEmpty().mapNotNull { part ->
            val block = part.obj() ?: return@mapNotNull null
            val ref = block["attachment"].obj()
            val name = ref?.get("name").str()
            when (block["type"].str()) {
                "image" -> AttachmentLabel(name ?: "Image", image = true, id = ref?.get("attachmentId").str(), ref = ref)
                "file" -> AttachmentLabel(name ?: "File", image = false)
                else -> null
            }
        }

        /** What a compaction folded away, as far as its summary event is loaded. */
        fun compactionText(summary: JsonObject?): String {
            val count = summary?.get("shadowedSeqs").arr()?.size ?: return "Context compacted"
            val tokens = summary?.get("shadowedTokenCount").long() ?: return "Context compacted · $count items"
            return "Context compacted · $count items, ~${String.format(Locale.US, "%,d", tokens)} tokens"
        }

        /**
         * The card in a `visualize` result's meta, in place of its tool row [id];
         * null for any other result.
         */
        fun card(id: String, meta: JsonObject?): ChatItem.Card? {
            if (meta == null || meta["kind"].str() != "visualize") return null
            if (meta["fragment"].str().isNullOrBlank()) return null
            val mode = meta["mode"].str() ?: return null
            return ChatItem.Card(
                id = id.replaceFirst("tool:", "card:"),
                title = meta["title"].str().orEmpty().ifBlank { "Visualization" },
                page = mode == "page",
                summary = meta["summary"].str()?.takeIf(String::isNotBlank),
                meta = meta,
            )
        }

        /** A short human hint from a tool's JSON arguments: its first string value. */
        fun toolDetail(arguments: String?): String {
            if (arguments.isNullOrBlank()) return ""
            val parsed = runCatching { lenient.parseToJsonElement(arguments) }.getOrNull().obj() ?: return ""
            val first = parsed.values.firstNotNullOfOrNull { it.str()?.takeIf(String::isNotBlank) } ?: return ""
            return first.lineSequence().first().take(80)
        }
    }
}
