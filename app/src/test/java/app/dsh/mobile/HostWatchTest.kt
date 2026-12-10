package app.dsh.mobile

import app.dsh.mobile.data.ChatItem
import app.dsh.mobile.data.HostEvent
import app.dsh.mobile.data.HostWatch
import app.dsh.mobile.data.Transcript
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HostWatchTest {
    private fun json(text: String) = Json.parseToJsonElement(text) as JsonObject

    private fun outline(vararg responses: String) =
        responses.mapIndexed { i, r -> """{"turn":${i + 1},"seq":${i * 10},"prompt":"p$i","response":"$r"}""" }.joinToString(",", "[", "]")

    private fun frame(session: String, key: String, value: String) =
        json("""{"type":"projection","sessionId":"$session","key":"$key","value":$value,"seq":1}""")

    /** DSH 0.2.2 and later: one frame per committed event, listing every key it changed. */
    private fun changes(session: String, vararg changed: Pair<String, String>) =
        json("""{"type":"projection","sessionId":"$session","seq":1,"changes":[${changed.joinToString(",") { (k, v) -> """{"key":"$k","val":$v}""" }}]}""")

    private val question = """{"active":[{"callId":"c1","state":"open","questions":[
        {"id":"q1","question":"Which one?","header":"Pick","options":[{"label":"A","description":"first"},{"label":"B"}],"multiSelect":false,"extra":1}
    ]}],"settled":[]}"""

    @Test
    fun `a baseline records state without announcing anything`() {
        val watch = HostWatch()
        watch.baseline(json("""{"projections":{"s1":{"asOfSeq":5,"values":{"turnOutline":${outline("done")},"userQuestions":$question}}}}"""))
        assertEquals(listOf("c1"), watch.questions.value["s1"]!!.map { it.callId })
        assertEquals("A", watch.questions.value["s1"]!!.single().questions.single().options.first().label)
        // The same outline again is no news.
        assertTrue(watch.projection(frame("s1", "turnOutline", outline("done"))).isEmpty())
    }

    @Test
    fun `a turn is announced once, when its reply is committed`() {
        val watch = HostWatch()
        watch.baseline(json("""{"projections":{"s1":{"values":{"turnOutline":${outline("old")}}}}}"""))
        assertTrue(watch.projection(frame("s1", "turnOutline", outline("old", ""))).isEmpty())
        assertEquals(listOf(HostEvent.TurnFinished("s1", "new reply")), watch.projection(frame("s1", "turnOutline", outline("old", "new reply"))))
        assertTrue(watch.projection(frame("s1", "turnOutline", outline("old", "new reply"))).isEmpty())
        // A start and end that both happened while disconnected still count.
        assertEquals(1, watch.projection(frame("s1", "turnOutline", outline("old", "new reply", "third"))).size)
    }

    @Test
    fun `a session first seen mid-stream sets its state silently`() {
        val watch = HostWatch()
        watch.baseline(json("""{"projections":{}}"""))
        assertTrue(watch.projection(frame("s2", "turnOutline", outline("x"))).isEmpty())
    }

    @Test
    fun `a new question call is announced and an answered one disappears`() {
        val watch = HostWatch()
        watch.baseline(json("""{"projections":{"s1":{"values":{"userQuestions":{"active":[],"settled":[]}}}}}"""))
        assertEquals(listOf(HostEvent.QuestionAsked("s1", "c1", "Which one?")), watch.projection(frame("s1", "userQuestions", question)))
        assertTrue(watch.projection(frame("s1", "userQuestions", question)).isEmpty())
        watch.answered("s1", "c1")
        assertTrue(watch.questions.value["s1"]!!.isEmpty())
    }

    @Test
    fun `a follow snapshot fills in a session the control stream does not list`() {
        val watch = HostWatch()
        watch.snapshot("s9", json("""{"userQuestions":$question}"""))
        assertEquals("c1", watch.questions.value["s9"]!!.single().callId)
        watch.snapshot("s9", json("""{"title":"x"}"""))
        assertEquals(1, watch.questions.value["s9"]!!.size)
    }

    @Test
    fun `an approval shows as waiting on the computer, then as its outcome`() {
        val transcript = Transcript()
        transcript.event(json("""{"type":"approval/asked","seq":3,"data":{"id":"a1","toolName":"bash"}}"""))
        assertEquals("Waiting for approval on your computer: bash", (transcript.render().items.single() as ChatItem.Notice).text)
        transcript.event(json("""{"type":"approval/decided","seq":4,"data":{"id":"a1","outcome":"rejected"}}"""))
        assertEquals("Approval rejected: bash", (transcript.render().items.single() as ChatItem.Notice).text)
    }

    @Test
    fun `a rising ping count is announced with its message, a baseline is not`() {
        val watch = HostWatch()
        watch.baseline(json("""{"projections":{"s1":{"values":{"pings":{"count":2,"last":{"seq":5,"time":1,"message":"old"}}}}}}"""))
        assertTrue(watch.projection(frame("s1", "pings", "{\"count\":2,\"last\":{\"seq\":5,\"time\":1,\"message\":\"old\"}}")).isEmpty())
        assertEquals(
            listOf(HostEvent.Pinged("s1", "Build is green")),
            watch.projection(frame("s1", "pings", "{\"count\":3,\"last\":{\"seq\":9,\"time\":2,\"message\":\"Build is green\"}}")),
        )
        // A session that was not live at baseline and pings for the first time.
        assertEquals(1, watch.projection(frame("s2", "pings", "{\"count\":1,\"last\":{\"seq\":1,\"time\":1,\"message\":\"hi\"}}")).size)
    }

    @Test
    fun `a frame listing several changed keys announces each of them`() {
        val watch = HostWatch()
        watch.baseline(json("""{"projections":{"s1":{"values":{"turnOutline":${outline("old", "")},"pings":{"count":1,"last":null}}}}}"""))
        val events = watch.projection(
            changes(
                "s1",
                "title" to "\"Renamed\"",
                "turnOutline" to outline("old", "new reply"),
                "pings" to """{"count":2,"last":{"seq":9,"time":2,"message":"Build is green"}}""",
            ),
        )
        assertEquals(listOf(HostEvent.TurnFinished("s1", "new reply"), HostEvent.Pinged("s1", "Build is green")), events)
        // The same values again change nothing.
        assertTrue(watch.projection(changes("s1", "turnOutline" to outline("old", "new reply"))).isEmpty())
    }

    @Test
    fun `a question arriving in a change list is announced once`() {
        val watch = HostWatch()
        watch.baseline(json("""{"projections":{}}"""))
        assertEquals(listOf(HostEvent.QuestionAsked("s1", "c1", "Which one?")), watch.projection(changes("s1", "userQuestions" to question)))
        assertTrue(watch.projection(changes("s1", "userQuestions" to question)).isEmpty())
        assertEquals(1, watch.questions.value["s1"]?.size)
        // An empty or malformed change list is ignored.
        assertTrue(watch.projection(json("""{"type":"projection","sessionId":"s1","seq":2,"changes":[]}""")).isEmpty())
        assertTrue(watch.projection(json("""{"type":"projection","sessionId":"s1","seq":3,"changes":[1,{"key":"pings"}]}""")).isEmpty())
    }

    @Test
    fun `a notify_user call shows as a ping in the transcript`() {
        val transcript = Transcript()
        transcript.event(json("""{"type":"tool/call","seq":4,"data":{"callId":"c7","name":"notify_user","arguments":"{\"message\":\"Price dropped to 299\"}"}}"""))
        transcript.event(json("""{"type":"tool/result","seq":5,"data":{"message":{"toolCallId":"c7","isError":false,"content":[]}}}"""))
        assertEquals(listOf("Pinged you: Price dropped to 299"), transcript.render().items.map { (it as ChatItem.Notice).text })
    }
}
