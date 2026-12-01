package app.dsh.mobile

import app.dsh.mobile.data.Dictation
import app.dsh.mobile.data.Transcription
import app.dsh.mobile.data.into
import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceTest {
    @Test
    fun `a take fills an empty draft and joins a typed one with one space`() {
        assertEquals(Dictation("Book a table", send = false), Transcription("  Book a table ").into(""))
        assertEquals(Dictation("Hi. Book a table", send = false), Transcription("Book a table").into("Hi."))
        assertEquals(Dictation("Hi.\nBook a table", send = false), Transcription("Book a table").into("Hi.\n"))
    }

    @Test
    fun `spoken commands the host cut out act on the draft`() {
        assertEquals(Dictation("Call the bank", send = true), Transcription("Call the bank", "send").into(""))
        assertEquals(Dictation("draft", send = false), Transcription("", "cancel").into("draft"))
        assertEquals(Dictation("", send = false), Transcription("", "clear").into("draft"))
        assertEquals(Dictation("First line\n", send = false), Transcription("First line", "newline").into(""))
        // An action the app has no use for leaves only the text.
        assertEquals(Dictation("draft", send = false), Transcription("", "undo_chunk").into("draft"))
    }
}
