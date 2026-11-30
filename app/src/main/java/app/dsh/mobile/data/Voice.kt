package app.dsh.mobile.data

import app.dsh.mobile.data.wire.WireError
import kotlinx.serialization.Serializable

/**
 * What the host's dsh-voice made of one recording. [action] is a spoken
 * command it recognised and cut from the text ("send", "cancel", "clear",
 * "newline", "undo_chunk"), or null.
 */
data class Transcription(val text: String, val action: String? = null)

/** A draft after a take: its new text, and whether the take asked to send it. */
data class Dictation(val draft: String, val send: Boolean)

/**
 * Put a take into the draft. Text is appended with one space between takes;
 * "cancel" drops the take, "clear" empties the draft, "newline" adds a line
 * break and "send" asks for the message to go out.
 */
fun Transcription.into(draft: String): Dictation {
    when (action) {
        "cancel" -> return Dictation(draft, send = false)
        "clear" -> return Dictation("", send = false)
    }
    val said = text.trim()
    val joined = when {
        said.isEmpty() -> draft
        draft.isEmpty() || draft.last().isWhitespace() -> draft + said
        else -> "$draft $said"
    }
    return Dictation(if (action == "newline") joined + "\n" else joined, send = action == "send")
}

@Serializable
internal class VoiceStatus(val ok: Boolean = false)

@Serializable
internal class VoiceReply(
    val ok: Boolean = false,
    val text: String? = null,
    val action: String? = null,
    val error: WireError? = null,
)
