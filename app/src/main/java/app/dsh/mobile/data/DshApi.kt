package app.dsh.mobile.data

import app.dsh.mobile.data.wire.RemoteException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.JsonObject
import java.io.File

/** The host as the UI sees it; [DshClient] speaks the DSH wire protocol. */
interface DshApi {
    val link: StateFlow<Link>

    /** Whether a credential from an earlier launch is held. */
    val paired: Boolean

    /** The paired computer's address as the user would recognise it, or null when not paired. */
    val hostLabel: String?

    /** Pair with the host named by a pairing link (or a loopback launch link). Throws with a readable message. */
    suspend fun connect(url: String)

    /** Forget the host. */
    fun disconnect()

    /** Sessions grouped by the folder they run in, newest first. */
    suspend fun folders(): List<Folder>

    /** The session's transcript, kept current until the collector stops. */
    fun follow(sessionId: String): Flow<ChatSnapshot>

    /** Load the page before the oldest message held; the follow flow emits the result. */
    suspend fun loadEarlier(sessionId: String)

    /** Send a prompt. Images go inline, other files are uploaded first; either may be the whole message. */
    suspend fun send(sessionId: String, text: String, attachments: List<Attachment> = emptyList())

    /** The bytes of an image this session's messages refer to, by the image reference stored in the message. */
    suspend fun image(sessionId: String, ref: JsonObject): ByteArray

    /** The bytes of the file at an absolute [path] on the computer. */
    suspend fun file(path: String): ByteArray

    /** Copy the file at an absolute [path] on the computer to [into] on the phone. */
    suspend fun download(path: String, into: File)

    /**
     * A page of the text file at [path], from the 1-based line [offset].
     * Throws a [RemoteException] whose code says why there is none: the file
     * is gone, is not text, or is a folder.
     */
    suspend fun textPage(sessionId: String, path: String, offset: Int, limit: Int): TextPage

    /** What the folder at [path] holds. The computer lists only folders inside the session's own. */
    suspend fun folder(sessionId: String, path: String): FolderPage

    /**
     * The web document that shows a card: the host's visualize plugin builds
     * it from the card's [meta], in the dark or light scheme and with
     * [palette] (the plugin's theme token names, CSS colours) so it matches
     * the app. Null when the host cannot build one, as with a plugin too old
     * to know phones; the card then stays a tool row.
     */
    suspend fun cardDocument(meta: JsonObject, dark: Boolean, palette: Map<String, String>): String?

    /**
     * Send the changes made here to the ticks on this session's [cards] and
     * get back what the computer holds for those cards, the ticks made on
     * other devices included. Null when the computer keeps no ticks.
     */
    suspend fun ticks(sessionId: String, cards: Map<String, CardTicks>): Map<String, CardTicks>?

    suspend fun cancel(sessionId: String)

    /**
     * Turn ends and new questions across every live session on the host. One
     * subscription is shared by all collectors and kept open while any collects.
     */
    val events: Flow<HostEvent>

    /** The questions this session's agent waits on, kept current while [events] is collected or the chat is followed. */
    fun questions(sessionId: String): Flow<List<PendingQuestion>>

    /** Answer one pending question call. */
    suspend fun answer(sessionId: String, callId: String, answers: List<QuestionAnswer>)

    /** Every model the host can route to now, grouped by provider. */
    suspend fun models(): ModelCatalog

    /**
     * Send this session's next requests to another model. A turn already
     * running keeps the model it started with. Returns what the host settled on.
     */
    suspend fun selectModel(sessionId: String, selection: ModelSelection): ModelSelection

    /**
     * Whether the host runs the dsh-voice plugin, which keeps the
     * speech-to-text keys and engines on the computer. Never throws: any
     * failure reads as no voice.
     */
    suspend fun voiceAvailable(): Boolean

    /** Turn one recorded clip into text with dsh-voice's dictation chain. */
    suspend fun transcribe(audio: ByteArray, mimeType: String): Transcription
}
