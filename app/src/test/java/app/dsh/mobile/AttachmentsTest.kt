package app.dsh.mobile

import app.dsh.mobile.data.Attachment
import app.dsh.mobile.data.AttachmentLabel
import app.dsh.mobile.data.ChatItem
import app.dsh.mobile.data.DshClient
import app.dsh.mobile.data.Transcript
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AttachmentsTest {
    private fun json(text: String) = Json.parseToJsonElement(text)

    private fun ref(text: String) = json(text) as JsonObject

    @Test
    fun `a prompt carries text, inline images and uploaded files in the order they were added`() {
        val photo = Attachment("cat.png", "image/png", byteArrayOf(1, 2, 3))
        val notes = Attachment("notes.pdf", "application/pdf", byteArrayOf(9))
        val content = DshClient.promptContent("look", listOf(photo, notes)) { "receipt-for-${it.name}" }
        assertEquals(
            json("""[
                {"type":"text","text":"look"},
                {"type":"image","mediaType":"image/png","data":"AQID","name":"cat.png"},
                {"type":"file","receiptId":"receipt-for-notes.pdf"}
            ]"""),
            content,
        )
    }

    @Test
    fun `attachments alone are a valid message and an unsupported image type is uploaded as a file`() {
        val heic = Attachment("shot.heic", "image/heic", byteArrayOf(7))
        val content = DshClient.promptContent("  ", listOf(heic)) { "r1" }
        assertEquals(json("""[{"type":"file","receiptId":"r1"}]"""), content)
    }

    @Test
    fun `a stored message shows its attachments by name and keeps each image's stored reference`() {
        val transcript = Transcript()
        transcript.event(
            json(
                """{"type":"user/message","seq":5,"data":{"id":"u","source":{"kind":"user"},"content":[
                    {"type":"text","text":"see these"},
                    {"type":"image","attachment":{"attachmentId":"a1","mediaType":"image/png","bytes":10,"name":"cat.png"}},
                    {"type":"file","attachment":{"attachmentId":"a2","name":"notes.pdf","bytes":20}},
                    {"type":"image","attachment":{"attachmentId":"a3","mediaType":"image/jpeg","bytes":30}}
                ]}}""",
            ) as JsonObject,
        )
        val message = transcript.render().items.single() as ChatItem.User
        assertEquals("see these", message.text)
        assertEquals(
            listOf(
                AttachmentLabel("cat.png", image = true, id = "a1", ref = ref("""{"attachmentId":"a1","mediaType":"image/png","bytes":10,"name":"cat.png"}""")),
                AttachmentLabel("notes.pdf", image = false),
                AttachmentLabel("Image", image = true, id = "a3", ref = ref("""{"attachmentId":"a3","mediaType":"image/jpeg","bytes":30}""")),
            ),
            message.attachments,
        )
    }

    @Test
    fun `an optimistic message keeps its attachments until the host echoes it`() {
        val transcript = Transcript()
        transcript.optimistic("req-1", "", listOf(AttachmentLabel("cat.png", image = true)))
        val sent = transcript.render()
        assertEquals(listOf(AttachmentLabel("cat.png", image = true)), (sent.items.single() as ChatItem.User).attachments)
        assertTrue(sent.running)
    }

    @Test
    fun `a sent photo keeps its local bytes once the host echoes it`() {
        val transcript = Transcript()
        val photo = Attachment("cat.png", "image/png", byteArrayOf(1))
        transcript.optimistic("req-1", "", listOf(photo.label))
        transcript.event(
            json(
                """{"type":"user/message","seq":5,"data":{"source":{"kind":"user","rpcId":"req-1"},"content":[
                    {"type":"image","attachment":{"attachmentId":"a1","name":"cat.png"}}
                ]}}""",
            ) as JsonObject,
        )
        // Later renders must keep it too, after the pending prompt is gone.
        repeat(2) {
            val message = transcript.render().items.single() as ChatItem.User
            val stored = ref("""{"attachmentId":"a1","name":"cat.png"}""")
            assertEquals(listOf(AttachmentLabel("cat.png", image = true, id = "a1", local = photo, ref = stored)), message.attachments)
        }
    }
}
