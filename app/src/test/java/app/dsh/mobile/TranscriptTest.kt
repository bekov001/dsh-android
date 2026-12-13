package app.dsh.mobile

import app.dsh.mobile.data.ChatItem
import app.dsh.mobile.data.ToolState
import app.dsh.mobile.data.Transcript
import app.dsh.mobile.data.duration
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptTest {
    private fun json(text: String) = Json.parseToJsonElement(text) as JsonObject

    private fun user(seq: Int, text: String, kind: String = "user", rpcId: String = "r$seq") = json(
        """{"type":"user/message","seq":$seq,"data":{"id":"u$seq","role":"user","content":[{"type":"text","text":"$text"}],"source":{"kind":"$kind","rpcId":"$rpcId"}},"surfaceOp":"append"}""",
    )

    private fun assistant(seq: Int, vararg blocks: String) = json(
        """{"type":"assistant/message","seq":$seq,"data":{"turn":1,"step":1,"message":{"id":"a$seq","role":"assistant","content":[${blocks.joinToString(",")}]}}}""",
    )

    private fun snapshot(cursor: Int, vararg events: JsonObject, extra: String = "") = json(
        """{"type":"snapshot","cursor":$cursor,"hasMore":true,"records":[${events.joinToString(",") { """{"type":"event","event":$it}""" }}]$extra}""",
    )

    @Test
    fun `renders human prompts and drops injected context messages`() {
        val transcript = Transcript()
        transcript.snapshot(
            snapshot(
                4,
                json("""{"type":"request/header","seq":1,"data":{"tools":[]}}"""),
                user(2, "context", kind = "runtime-context"),
                user(3, "hello"),
                assistant(4, """{"type":"reasoning","text":"think"}""", """{"type":"text","text":"hi there"}"""),
            ),
        )
        val shot = transcript.render()
        assertEquals(listOf("hello", "think", "hi there"), shot.items.map {
            when (it) {
                is ChatItem.User -> it.text
                is ChatItem.Thinking -> it.text
                is ChatItem.Assistant -> it.text
                else -> "?"
            }
        })
        assertTrue(shot.hasEarlier)
        assertFalse(shot.running)
        assertEquals(1L, transcript.firstSeq)
        assertEquals(4L, transcript.cursor)
    }

    private fun call(seq: Int, callId: String, arguments: String = "{}") = json(
        """{"type":"tool/call","seq":$seq,"data":{"callId":"$callId","name":"visualize","arguments":"$arguments"}}""",
    )

    private fun result(seq: Int, callId: String, meta: String? = null, failed: Boolean = false) = json(
        """{"type":"tool/result","seq":$seq,"data":{"message":{"role":"tool","toolCallId":"$callId","isError":$failed,"content":[{"type":"text","text":"Rendered"}]}${meta?.let { ""","meta":$it""" } ?: ""}}}""",
    )

    private fun meta(fragment: String, path: String, mode: String = "inline", extra: String = "") =
        """{"kind":"visualize","fragment":"$fragment","title":"Day plan","mode":"$mode","path":"$path","style":"whale"$extra}"""

    @Test
    fun `a visualize result turns its tool row into a card carrying the meta as it came`() {
        val transcript = Transcript()
        transcript.event(call(5, "c1", """{\"title\":\"Day plan\"}"""))
        assertEquals(ChatItem.Tool("tool:c1", "visualize", "Day plan", ToolState.Running), transcript.render().items.single())

        transcript.event(result(6, "c1", meta("<ul class='viz-schedule'></ul>", "~/cards/a.html")))
        val card = transcript.render().items.single() as ChatItem.Card
        assertEquals("card:c1", card.id)
        assertEquals("Day plan", card.title)
        assertFalse(card.page)
        assertEquals(null, card.summary)
        assertEquals("<ul class='viz-schedule'></ul>", (card.meta["fragment"] as kotlinx.serialization.json.JsonPrimitive).content)
        assertEquals("whale", (card.meta["style"] as kotlinx.serialization.json.JsonPrimitive).content)
    }

    @Test
    fun `a page card keeps its summary and a failed or foreign result stays a tool row`() {
        val transcript = Transcript()
        transcript.event(call(1, "page"))
        transcript.event(result(2, "page", meta("<main></main>", "~/cards/p.html", mode = "page", extra = ""","summary":"Quiz on 58 questions"""")))
        transcript.event(call(3, "bad"))
        transcript.event(result(4, "bad", failed = true))
        transcript.event(call(5, "odd"))
        transcript.event(result(6, "odd", """{"kind":"something-else","fragment":"<p></p>","mode":"inline"}"""))
        transcript.event(call(7, "empty"))
        transcript.event(result(8, "empty", meta("", "~/cards/e.html")))
        val items = transcript.render().items
        val page = items[0] as ChatItem.Card
        assertTrue(page.page)
        assertEquals("Quiz on 58 questions", page.summary)
        assertEquals(
            listOf(ToolState.Failed, ToolState.Done, ToolState.Done),
            items.drop(1).map { (it as ChatItem.Tool).state },
        )
    }

    @Test
    fun `a patched card shows only its newest version, where the patch ran`() {
        val transcript = Transcript()
        transcript.event(call(1, "c1"))
        transcript.event(result(2, "c1", meta("<p>v1</p>", "~/cards/a.html")))
        transcript.event(assistant(3, """{"type":"text","text":"Fixing the title."}"""))
        transcript.event(call(4, "c2"))
        transcript.event(result(5, "c2", meta("<p>v2</p>", "~/cards/a.html")))
        transcript.event(call(6, "c3"))
        transcript.event(result(7, "c3", meta("<p>other</p>", "~/cards/b.html")))
        val items = transcript.render().items
        assertEquals(listOf("msg:3:0", "card:c2", "card:c3"), items.map { it.id })
        assertEquals("<p>v2</p>", ((items[1] as ChatItem.Card).meta["fragment"] as kotlinx.serialization.json.JsonPrimitive).content)
    }

    @Test
    fun `a tool call settles with its result and is not doubled by the tool-call event`() {
        val transcript = Transcript()
        transcript.event(assistant(5, """{"type":"tool-call","id":"c1","name":"bash","arguments":"{\"command\":\"ls -la\\nsecond\"}"}"""))
        transcript.event(json("""{"type":"tool/call","seq":6,"data":{"callId":"c1","name":"bash","arguments":"{}"}}"""))
        var tool = transcript.render().items.single() as ChatItem.Tool
        assertEquals(ToolState.Running, tool.state)
        assertEquals("ls -la", tool.detail)
        transcript.event(json("""{"type":"tool/result","seq":7,"data":{"message":{"toolCallId":"c1","isError":true,"content":[]}}}"""))
        tool = transcript.render().items.single() as ChatItem.Tool
        assertEquals(ToolState.Failed, tool.state)
    }

    @Test
    fun `streams a live attempt and swaps it for the committed message`() {
        val transcript = Transcript()
        transcript.event(json("""{"type":"turn/start","seq":10,"data":{"turn":2}}"""))
        transcript.stream(json("""{"type":"start","attemptId":"at","revision":1}"""))
        transcript.stream(json("""{"type":"chunk","attemptId":"at","chunk":{"type":"block-start","index":0,"blockType":"text"}}"""))
        transcript.stream(json("""{"type":"chunk","attemptId":"at","chunk":{"type":"text-delta","index":0,"text":"Hel"}}"""))
        transcript.stream(json("""{"type":"chunk","attemptId":"at","chunk":{"type":"text-delta","index":0,"text":"lo"}}"""))
        var shot = transcript.render()
        assertEquals("Hello", (shot.items.single() as ChatItem.Assistant).text)
        assertTrue((shot.items.single() as ChatItem.Assistant).streaming)
        assertTrue(shot.running)

        // The end frame can arrive before the durable event: the buffer stays until seq 11 lands.
        transcript.stream(json("""{"type":"end","attemptId":"at","outcome":{"kind":"committed","eventType":"assistant/message","seq":11}}"""))
        assertEquals(1, transcript.render().items.size)
        transcript.event(assistant(11, """{"type":"text","text":"Hello"}"""))
        transcript.event(json("""{"type":"turn/end","seq":12,"data":{"turn":2,"reason":{"kind":"completed"}}}"""))
        shot = transcript.render()
        assertEquals("Hello", (shot.items.single() as ChatItem.Assistant).text)
        assertFalse((shot.items.single() as ChatItem.Assistant).streaming)
        assertFalse(shot.running)
    }

    @Test
    fun `an abandoned attempt leaves nothing behind`() {
        val transcript = Transcript()
        transcript.stream(json("""{"type":"start","attemptId":"at"}"""))
        transcript.stream(json("""{"type":"chunk","chunk":{"type":"text-delta","index":0,"text":"partial"}}"""))
        transcript.stream(json("""{"type":"end","outcome":{"kind":"abandoned"}}"""))
        assertTrue(transcript.render().items.isEmpty())
    }

    @Test
    fun `a snapshot taken mid-turn restores the attempt from its compact stream`() {
        val transcript = Transcript()
        transcript.snapshot(
            snapshot(
                3, user(3, "go"),
                extra = ""","assistantStream":{"revision":7,"activeAttempt":{"attemptId":"at","stream":[
                    {"type":"reasoning-chunks","index":0,"texts":["a","b"]},
                    {"type":"text-chunks","index":1,"texts":["one ","two"]},
                    {"type":"tool-call-chunks","index":2,"id":"c9","name":"read","args":["{\"path\":","\"x.txt\"}"]}]}}""",
            ),
        )
        val items = transcript.render().items
        assertEquals("ab", (items[1] as ChatItem.Thinking).text)
        assertEquals("one two", (items[2] as ChatItem.Assistant).text)
        assertEquals("x.txt", (items[3] as ChatItem.Tool).detail)
        assertTrue(transcript.render().running)
    }

    @Test
    fun `an optimistic prompt is replaced by its echo, matched on the request id`() {
        val transcript = Transcript()
        transcript.optimistic("req-1", "hello")
        assertEquals("sent:req-1", transcript.render().items.single().id)
        assertTrue(transcript.render().running)
        transcript.event(user(20, "hello", rpcId = "req-1"))
        assertEquals("user:20", transcript.render().items.single().id)
    }

    @Test
    fun `a turn stopped before it wrote the prompt ends the wait and says Stopped`() {
        val transcript = Transcript()
        transcript.snapshot(snapshot(4, user(3, "earlier"), assistant(4, """{"type":"text","text":"ok"}""")))
        transcript.optimistic("req-9", "check mail")
        assertTrue(transcript.render().running)
        transcript.event(json("""{"type":"turn/start","seq":5,"data":{"turn":7}}"""))
        transcript.event(json("""{"type":"turn/end","seq":6,"data":{"turn":7,"reason":{"kind":"aborted","reason":{"kind":"user"}}}}"""))
        val shot = transcript.render()
        assertFalse(shot.running)
        assertEquals("check mail", (shot.items[2] as ChatItem.User).text)
        assertEquals("Stopped", (shot.items.last() as ChatItem.Notice).text)
    }

    @Test
    fun `a prompt queued behind a running turn stays pending when that turn ends`() {
        val transcript = Transcript()
        transcript.event(json("""{"type":"turn/start","seq":5,"data":{"turn":7}}"""))
        transcript.optimistic("req-9", "next")
        transcript.event(json("""{"type":"turn/end","seq":6,"data":{"turn":7,"reason":{"kind":"completed"}}}"""))
        val shot = transcript.render()
        assertTrue(shot.running)
        assertEquals("next", (shot.items.last() as ChatItem.User).text)
    }

    @Test
    fun `a replace surface op removes the range it supersedes`() {
        val transcript = Transcript()
        transcript.event(user(30, "old one"))
        transcript.event(user(31, "old two"))
        transcript.event(json("""{"type":"user/message","seq":32,"data":{"id":"u","content":[{"type":"text","text":"summary"}],"source":{"kind":"user"}},"surfaceOp":{"op":"replace","startSeq":30,"endSeq":31}}"""))
        assertEquals(listOf("summary"), transcript.render().items.map { (it as ChatItem.User).text })
    }

    private fun replacing(seq: Int, text: String, start: Int, end: Int) = json(
        """{"type":"user/message","seq":$seq,"data":{"id":"u$seq","content":[{"type":"text","text":"$text"}],"source":{"kind":"user"}},"surfaceOp":{"op":"replace","startSeq":$start,"endSeq":$end}}""",
    )

    @Test
    fun `a replace whose range runs backwards in seq order follows surface order instead of failing`() {
        // A compaction summary (seq 50) stands in for 10..20, so the surface reads 50, 30, 40.
        // The next compaction replaces 50 through 30: startSeq > endSeq, which once threw fromKey > toKey.
        val transcript = Transcript()
        transcript.event(user(10, "one"))
        transcript.event(user(20, "two"))
        transcript.event(user(30, "three"))
        transcript.event(user(40, "four"))
        transcript.event(replacing(50, "summary", start = 10, end = 20))
        assertEquals(listOf("three", "four", "summary"), transcript.render().items.map { (it as ChatItem.User).text })

        transcript.event(replacing(60, "summary two", start = 50, end = 30))
        assertEquals(listOf("four", "summary two"), transcript.render().items.map { (it as ChatItem.User).text })
    }

    @Test
    fun `a replace reaching before the loaded history shadows from the oldest node held`() {
        val transcript = Transcript()
        transcript.event(user(30, "three"))
        transcript.event(user(40, "four"))
        transcript.event(replacing(50, "summary", start = 5, end = 30))
        assertEquals(listOf("four", "summary"), transcript.render().items.map { (it as ChatItem.User).text })
    }

    @Test
    fun `a replace of nodes never loaded shadows nothing`() {
        val transcript = Transcript()
        transcript.event(user(30, "three"))
        transcript.event(replacing(50, "summary", start = 5, end = 6))
        assertEquals(listOf("three", "summary"), transcript.render().items.map { (it as ChatItem.User).text })
    }

    @Test
    fun `older pages prepend and a failed turn shows its error`() {
        val transcript = Transcript()
        transcript.snapshot(snapshot(9, user(8, "second"), json("""{"type":"turn/end","seq":9,"data":{"reason":{"kind":"error","error":{"message":"model down"}}}}""")))
        transcript.older(listOf(json("""{"type":"event","event":${user(2, "first")}}""")), hasMore = false)
        val shot = transcript.render()
        assertEquals(listOf("user:2", "user:8", "end:9"), shot.items.map { it.id })
        assertEquals("model down", (shot.items.last() as ChatItem.Notice).text)
        assertFalse(shot.hasEarlier)
        assertEquals(2L, transcript.firstSeq)
    }

    @Test
    fun `a compaction shows its start time while it runs and what it folded away after`() {
        val transcript = Transcript()
        transcript.event(json("""{"type":"turn/start","seq":1,"time":1000,"data":{"turn":1}}"""))
        transcript.event(json("""{"type":"compaction/start","seq":2,"time":5000,"data":{"compactionId":"c","turn":1}}"""))
        var shot = transcript.render()
        assertEquals(1000L, shot.turnSince)
        assertEquals(5000L, shot.compactingSince)

        transcript.event(json("""{"type":"compaction/summary","seq":3,"time":6000,"data":{"compactionId":"c","shadowedSeqs":[7,8,9],"shadowedTokenCount":91768}}"""))
        transcript.event(json("""{"type":"user/message","seq":4,"data":{"content":[],"source":{"kind":"compact-checkpoint","compactionId":"c"}},"surfaceOp":"append"}"""))
        transcript.event(json("""{"type":"compaction/end","seq":5,"time":7000,"data":{"compactionId":"c","turn":1}}"""))
        shot = transcript.render()
        assertEquals("Context compacted · 3 items, ~91,768 tokens", (shot.items.single() as ChatItem.Notice).text)
        assertEquals(null, shot.compactingSince)
        assertEquals(1000L, shot.turnSince)

        transcript.event(json("""{"type":"turn/end","seq":6,"time":8000,"data":{"turn":1,"reason":{"kind":"completed"}}}"""))
        assertEquals(null, transcript.render().turnSince)
    }

    @Test
    fun `durations read like the web UI`() {
        assertEquals(listOf("0s", "59s", "2m 3s", "1h 0m 7s"), listOf(-5L, 59_900L, 123_000L, 3_607_000L).map(::duration))
    }
}
