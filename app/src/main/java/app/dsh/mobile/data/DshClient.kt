package app.dsh.mobile.data

import app.dsh.mobile.data.wire.Credential
import app.dsh.mobile.data.wire.CredentialVault
import app.dsh.mobile.data.wire.ImageValue
import app.dsh.mobile.data.wire.Mux
import app.dsh.mobile.data.wire.RelayRetry
import app.dsh.mobile.data.wire.RelayRetry.Companion.repeatable
import app.dsh.mobile.data.wire.RemoteException
import app.dsh.mobile.data.wire.Rpc
import app.dsh.mobile.data.wire.SessionListValue
import app.dsh.mobile.data.wire.SessionPageValue
import app.dsh.mobile.data.wire.SessionRow
import app.dsh.mobile.data.wire.UploadValue
import app.dsh.mobile.data.wire.UnpairedException
import app.dsh.mobile.data.wire.WireJson
import app.dsh.mobile.data.wire.execute
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.decodeFromStream
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.shareIn
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import java.io.File
import java.io.IOException
import java.util.Base64
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * The DSH host over its Typert wire: unary calls on `/api/<endpoint>` and
 * logical streams on the `/api/remote.mux` WebSocket, both under `/remote`
 * for a paired phone. The `$events` stream is deliberately not opened: a
 * client holding it must answer every approval waterfall, and one that does
 * not stalls tool approvals for every other client.
 */
class DshClient(
    private val vault: CredentialVault,
    private val deviceLabel: String = "DSH Android",
    http: OkHttpClient? = null,
) : DshApi {
    private val http = http ?: OkHttpClient.Builder()
        .followRedirects(false)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        // The host pings every 2 s and OkHttp answers; this catches a dead tunnel between its pings.
        .pingInterval(20, TimeUnit.SECONDS)
        .addInterceptor(RelayRetry())
        .build()

    @Volatile
    private var held: Credential? = vault.load()

    private val state = MutableStateFlow(if (held != null) Link.Connecting else Link.Offline)
    override val link: StateFlow<Link> = state
    override val paired: Boolean get() = held != null
    override val hostLabel: String? get() = held?.base?.substringAfter("://")

    private fun credential() = held ?: throw UnpairedException()
    private val rpc = Rpc(this.http, ::credential)
    private val mux = Mux(this.http, ::credential) { open -> state.value = if (open) Link.Online else Link.Offline }

    private val transcripts = ConcurrentHashMap<String, Transcript>()
    private val choices = ConcurrentHashMap<String, ModelFold>()
    private val watch = HostWatch()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, _ -> })

    /**
     * The `session/control` stream, opened while anything collects it. It is
     * read-only: unlike the `$events` stream it never makes the host wait on
     * this phone, so a dropped connection cannot stall an approval.
     */
    override val events: Flow<HostEvent> = flow {
        var attempt = 0
        while (true) {
            try {
                if (held == null) throw UnpairedException()
                mux.open("session/control", JsonObject(emptyMap())).collect { frame ->
                    attempt = 0
                    when (frame["type"].str()) {
                        "baseline" -> frame["value"].obj()?.let(watch::baseline)
                        "projection" -> watch.projection(frame).forEach { emit(it) }
                    }
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
            }
            delay(if (held == null) 30_000 else BACKOFF_MS[attempt.coerceAtMost(BACKOFF_MS.lastIndex)])
            attempt++
        }
    }.shareIn(scope, SharingStarted.WhileSubscribed(5_000))

    override fun questions(sessionId: String): Flow<List<PendingQuestion>> =
        watch.questions.map { it[sessionId].orEmpty() }.distinctUntilChanged()

    override suspend fun answer(sessionId: String, callId: String, answers: List<QuestionAnswer>) {
        val request = buildJsonObject {
            put("agentId", sessionId)
            put("callId", callId)
            put("answer", buildJsonObject { put("answers", WireJson.encodeToJsonElement(ListSerializer(QuestionAnswer.serializer()), answers)) })
        }
        online { rpc.call("userQuestions/answer", request) }
        watch.answered(sessionId, callId)
    }
    private val nudges = ConcurrentHashMap<String, MutableSharedFlow<Unit>>()

    private fun nudge(sessionId: String) =
        nudges.getOrPut(sessionId) { MutableSharedFlow(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST) }

    override suspend fun connect(url: String) {
        state.value = Link.Connecting
        try {
            val parsed = url.trim().toHttpUrlOrNull() ?: throw IllegalArgumentException("That is not a link. Paste the pairing link from Remote access.")
            val base = "${parsed.scheme}://${parsed.host}" + if (parsed.port != okhttp3.HttpUrl.defaultPort(parsed.scheme)) ":${parsed.port}" else ""
            val pair = parsed.queryParameter("pair")
            val token = parsed.queryParameter("token")
            val credential = when {
                pair != null -> pair(base, pair)
                token != null -> launch(parsed)
                else -> throw IllegalArgumentException("This link has no pairing code. Open Remote access on your computer and copy the pairing link.")
            }
            held = credential
            // Prove the credential before keeping it.
            rpc.call("session/canOpenWorkspacePath", JsonObject(emptyMap()))
            vault.save(credential)
            state.value = Link.Online
        } catch (e: Exception) {
            held = vault.load()
            state.value = Link.Offline
            throw e
        }
    }

    /** `POST /api/pair/accept`: trade the short-lived pairing token for a device id. */
    private suspend fun pair(base: String, token: String): Credential {
        val body = buildJsonObject { put("token", token) }.toString().toRequestBody("application/json".toMediaType())
        val request = Request.Builder().url("$base/api/pair/accept").post(body).header("User-Agent", deviceLabel).build()
        http.execute(request).use { response ->
            val answer = runCatching { WireJson.parseToJsonElement(response.body?.string().orEmpty()) }.getOrNull().obj()
            val device = answer?.get("deviceId").str()
            if (response.isSuccessful && device != null) return Credential(base, device = device)
            throw IOException(
                when (answer?.get("code").str()) {
                    "invalid" -> "This pairing link has expired. Refresh the QR code in Remote access and copy the new link."
                    "rate-limited" -> "Too many attempts. Wait half a minute and try again."
                    "forbidden" -> "The computer refused this address. Use the link exactly as Remote access shows it."
                    else -> "Pairing failed (${response.code})."
                },
            )
        }
    }

    /** A loopback launch link: `GET /?token=` answers 303 with the browser-session cookie. */
    private suspend fun launch(url: okhttp3.HttpUrl): Credential {
        http.execute(Request.Builder().url(url).build()).use { response ->
            val cookie = response.headers("Set-Cookie").firstOrNull { it.startsWith("dsh-auth-") }?.substringBefore(';')
                ?: throw IOException("The computer did not accept this link (${response.code}). It changes every time DSH restarts.")
            return Credential("${url.scheme}://${url.host}:${url.port}", cookie = cookie)
        }
    }

    override fun disconnect() {
        held = null
        vault.save(null)
        transcripts.clear()
        choices.clear()
        state.value = Link.Offline
    }

    override suspend fun folders(): List<Folder> = online {
        val rows = rpc.call("session/list", buildJsonObject { put("_request", JsonObject(emptyMap())) }, SessionListValue.serializer())?.items.orEmpty()
        foldersOf(rows)
    }

    override fun follow(sessionId: String): Flow<ChatSnapshot> {
        val transcript = transcripts.getOrPut(sessionId) { Transcript() }
        val choice = choices.getOrPut(sessionId) { ModelFold() }
        val request = buildJsonObject {
            put("request", buildJsonObject {
                put("address", address(sessionId))
                historyWindow()
                put("assistantStream", true)
            })
        }
        return channelFlow {
            launch { nudge(sessionId).collect { send(Unit) } }
            var attempt = 0
            while (true) {
                try {
                    mux.open("session/follow", request).collect { frame ->
                        attempt = 0
                        // A frame proves the link, even after a unary call failed meanwhile.
                        state.value = Link.Online
                        when (frame["type"].str()) {
                            "snapshot" -> {
                                transcript.snapshot(frame)
                                val projections = frame["projections"].obj()?.get("values").obj()
                                watch.snapshot(sessionId, projections)
                                choice.snapshot(projections?.get("modelSelection"))
                            }
                            "event" -> frame["event"].obj()?.let { event ->
                                transcript.event(event)
                                choice.event(event)
                            }
                            "assistant-stream" -> frame["frame"].obj()?.let(transcript::stream)
                        }
                        send(Unit)
                    }
                } catch (e: IOException) {
                    // Logical streams die with the socket; reopen and merge the new snapshot by seq.
                }
                delay(BACKOFF_MS[attempt.coerceAtMost(BACKOFF_MS.lastIndex)])
                attempt++
            }
        }.conflate().map { transcript.render().copy(model = choice.next) }
    }

    override suspend fun loadEarlier(sessionId: String) {
        val transcript = transcripts[sessionId] ?: return
        val before = transcript.firstSeq ?: return
        val request = buildJsonObject {
            put("request", buildJsonObject {
                put("address", address(sessionId))
                put("throughSeq", transcript.cursor)
                put("beforeSeq", before)
                historyWindow()
            })
        }
        val page = online { rpc.call("session/page", request, SessionPageValue.serializer()) } ?: return
        transcript.older(page.records, page.hasMore)
        nudge(sessionId).tryEmit(Unit)
    }

    override suspend fun send(sessionId: String, text: String, attachments: List<Attachment>) {
        val requestId = UUID.randomUUID().toString()
        val transcript = transcripts.getOrPut(sessionId) { Transcript() }
        transcript.optimistic(requestId, text, attachments.map { it.label })
        nudge(sessionId).tryEmit(Unit)
        try {
            online {
                // A file is staged on the host first; the prompt then names it by receipt.
                val receipts = attachments.filterNot { it.isImage }.associateWith { upload(sessionId, it) }
                val request = buildJsonObject {
                    put("request", buildJsonObject {
                        put("requestId", requestId)
                        put("sessionId", sessionId)
                        put("mode", "queue")
                        put("content", promptContent(text, attachments, receipts::getValue))
                        put("clientTimeZone", TimeZone.getDefault().id)
                    })
                }
                rpc.call("session/prompt", request)
            }
        } catch (e: Exception) {
            transcript.dropOptimistic(requestId)
            nudge(sessionId).tryEmit(Unit)
            throw when ((e as? RemoteException)?.code) {
                "session/model-unavailable" -> IOException("This chat's model is unavailable on the computer.")
                "session/attachment-invalid" -> IOException("The computer rejected an attachment: ${e.message}")
                else -> e
            }
        }
    }

    /** `fileUploads/upload`: stage one file for this session and get the receipt a prompt can cite. */
    private suspend fun upload(sessionId: String, file: Attachment): String {
        val request = buildJsonObject {
            put("agentId", sessionId)
            put("request", buildJsonObject {
                put("data", Base64.getEncoder().encodeToString(file.bytes))
                put("name", file.name)
            })
        }
        return rpc.call("fileUploads/upload", request, UploadValue.serializer())?.receiptId
            ?: throw IOException("The computer did not accept ${file.name}.")
    }

    /**
     * `session/attachment`. DSH 0.2.2 reads the image reference (`attachment`),
     * 0.2.0 only its `attachmentId`; both accept the other's field, so both go.
     */
    override suspend fun image(sessionId: String, ref: JsonObject): ByteArray {
        val request = buildJsonObject {
            put("request", buildJsonObject {
                put("sessionId", sessionId)
                ref["attachmentId"]?.let { put("attachmentId", it) }
                put("attachment", ref)
            })
        }
        val value = online { rpc.call("session/attachment", request, ImageValue.serializer()) } ?: throw IOException("The computer sent no image.")
        return withContext(Dispatchers.Default) { Base64.getDecoder().decode(value.data) }
    }

    /** `GET /api/file`, the route the web UI shows local images from. */
    override suspend fun file(path: String): ByteArray = fetchFile(path) { it.bytes() }

    override suspend fun download(path: String, into: File) = fetchFile(path) { body -> into.outputStream().use { body.byteStream().copyTo(it) }; Unit }

    /** `workspaceFiles/read` and `list`, which the web UI opens file links with. Files are read wherever the host may read them. */
    override suspend fun textPage(sessionId: String, path: String, offset: Int, limit: Int): TextPage {
        val args = buildJsonObject {
            put("workspaceFileScopeId", sessionId)
            put("path", path)
            put("range", buildJsonObject { put("offset", offset); put("limit", limit) })
        }
        return online { rpc.call("workspaceFiles/read", args, TextPage.serializer()) } ?: throw IOException("The computer sent no text.")
    }

    override suspend fun folder(sessionId: String, path: String): FolderPage {
        val args = buildJsonObject { put("workspaceFileScopeId", sessionId); put("path", path) }
        return online { rpc.call("workspaceFiles/list", args, FolderPage.serializer()) } ?: throw IOException("The computer sent no list.")
    }

    private suspend fun <T> fetchFile(path: String, read: (ResponseBody) -> T): T {
        val held = credential()
        val url = held.url("/api/file").toHttpUrl().newBuilder().addQueryParameter("path", path).build()
        return online { fetchFile(held, url, followVersion = true, read) }
    }

    /**
     * DSH 0.2.2 first redirects `/api/file` to the same route with the file's
     * version (`&v=`). Only that query-only redirect is followed, once, so the
     * credential headers never leave the route.
     */
    private suspend fun <T> fetchFile(held: Credential, url: HttpUrl, followVersion: Boolean, read: (ResponseBody) -> T): T {
        val versioned = http.execute(Request.Builder().url(url).signed(held).build()).use { response ->
            if (response.code == 401) throw UnpairedException()
            val next = response.header("Location")
                ?.takeIf { followVersion && response.isRedirect && it.startsWith("?") }
                ?.let { url.resolve(it) }
                ?.takeIf { it.host == url.host && it.port == url.port && it.encodedPath == url.encodedPath }
            if (next == null) {
                if (!response.isSuccessful) throw RemoteException("http-${response.code}", "The computer can't show this file (${response.code}).")
                return withContext(Dispatchers.IO) { read(response.body!!) }
            }
            next
        }
        return fetchFile(held, versioned, followVersion = false, read)
    }

    override suspend fun models(): ModelCatalog =
        online { rpc.call("session/modelCatalog", JsonObject(emptyMap()), ModelCatalog.serializer()) } ?: ModelCatalog()

    override suspend fun selectModel(sessionId: String, selection: ModelSelection): ModelSelection {
        val request = buildJsonObject {
            put("request", buildJsonObject {
                put("sessionId", sessionId)
                put("provider", selection.provider)
                put("model", selection.model)
                selection.reasoningEffort?.let { put("reasoningEffort", it) }
            })
        }
        val selected = try {
            online { rpc.call("session/selectModel", request, SelectedModel.serializer()) }?.selected ?: selection
        } catch (e: RemoteException) {
            throw when (e.code) {
                "session/model-unavailable" -> IOException("That model is not available on the computer right now.")
                "session/writer-held" -> IOException("Another DSH on the computer holds this chat. Quit the other one and try again.")
                else -> e
            }
        }
        // The follow stream echoes the choice as a `model/selection` event; show it now.
        choices[sessionId]?.chose(selected)
        nudge(sessionId).tryEmit(Unit)
        return selected
    }

    /** Voice clips can take a while on a local engine; dsh-voice itself gives up after two minutes. */
    private val voiceHttp by lazy { this.http.newBuilder().readTimeout(150, TimeUnit.SECONDS).build() }

    private fun Request.Builder.signed(held: Credential) = apply { held.headers.forEach { (name, value) -> header(name, value) } }

    @OptIn(ExperimentalSerializationApi::class)
    override suspend fun voiceAvailable(): Boolean = try {
        val held = credential()
        http.execute(Request.Builder().url(held.url("/dsh-voice/status")).signed(held).build()).use { response ->
            // A host without the plugin may answer with its web page, so only a JSON `ok` counts.
            response.isSuccessful && response.header("Content-Type")?.contains("json") == true &&
                withContext(Dispatchers.IO) { WireJson.decodeFromStream(VoiceStatus.serializer(), response.body!!.byteStream()).ok }
        }
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    override suspend fun transcribe(audio: ByteArray, mimeType: String): Transcription {
        val held = credential()
        val body = buildJsonObject {
            put("dataBase64", Base64.getEncoder().encodeToString(audio))
            put("mimeType", mimeType)
            put("mode", "dictation")
        }
        // A take is pure: sent twice it is only transcribed twice, so a dropped relay stream is retried.
        val request = Request.Builder().url(held.url("/dsh-voice/transcribe"))
            .post(body.toString().toRequestBody("application/json".toMediaType())).signed(held).repeatable().build()
        val (status, root) = online {
            voiceHttp.execute(request).use { response ->
                response.code to withContext(Dispatchers.IO) { runCatching { WireJson.parseToJsonElement(response.body?.string().orEmpty()).obj() }.getOrNull() }
            }
        }
        if (status == 401) throw UnpairedException()
        val reply = root?.let { runCatching { WireJson.decodeFromJsonElement(VoiceReply.serializer(), it) }.getOrNull() }
        if (reply?.ok == true) return Transcription(reply.text.orEmpty(), reply.action)
        // The /remote proxy reports in the RPC envelope, dsh-voice in its own `{ok, error}`, the relay in a flat `{ok, code}`.
        val code = (reply?.error?.code ?: root?.get("result").obj()?.get("error").obj()?.get("code").str() ?: root?.get("code").str()) ?: "http-$status"
        val message = reply?.error?.message ?: root?.get("result").obj()?.get("error").obj()?.get("message").str().orEmpty()
        throw when (code) {
            "unpaired" -> UnpairedException()
            "forbidden" -> RemoteException(code, "The computer refused voice input from this phone.")
            "too-large" -> RemoteException(code, "That recording is longer than the computer's voice settings allow.")
            "no-audio", "decode" -> RemoteException(code, "The recording came out empty. Try again.")
            "chain" -> RemoteException(code, if ("empty" in message) "No speech was heard. Try again closer to the mic." else "Speech to text failed on the computer: $message")
            in RelayRetry.RELAY_CODES -> RemoteException(code, "The relay lost the link to your computer while sending the recording. Try again.")
            else -> RemoteException(code, message.ifEmpty { "Voice input failed ($status)." })
        }
    }

    /**
     * `POST /api/dsh-visualize/frame`, the visualize plugin's route for native
     * clients. A host whose plugin has no such route answers with a 404 or a
     * page of its own, which reads as "cannot build one".
     */
    override suspend fun cardDocument(meta: JsonObject, dark: Boolean, palette: Map<String, String>): String? {
        val held = credential()
        // Building a document changes nothing on the computer, so a dropped relay stream is retried.
        val request = Request.Builder().url(held.url("/api/dsh-visualize/frame"))
            .post(cardRequest(meta, dark, palette).toString().toRequestBody("application/json".toMediaType())).signed(held).repeatable().build()
        return online {
            http.execute(request).use { response ->
                if (response.code == 401) throw UnpairedException()
                val json = response.header("Content-Type")?.contains("json") == true
                val root = if (json) withContext(Dispatchers.IO) { runCatching { WireJson.parseToJsonElement(response.body?.string().orEmpty()).obj() }.getOrNull() } else null
                root?.get("html").str()?.takeIf { response.isSuccessful && it.isNotEmpty() }
                    ?: if (root?.get("code").str() in RelayRetry.RELAY_CODES) throw IOException("The relay lost the link to your computer.") else null
            }
        }
    }

    /**
     * `POST /api/dsh-visualize/ticks`. It runs every few seconds behind an
     * open checklist, so a failure is the caller's to retry and leaves the
     * link state to the calls the user is waiting for.
     */
    override suspend fun ticks(sessionId: String, cards: Map<String, CardTicks>): Map<String, CardTicks>? {
        val held = credential()
        // The computer keeps the latest change of each item, so a second copy of a request changes nothing.
        val request = Request.Builder().url(held.url("/api/dsh-visualize/ticks"))
            .post(ticksRequest(sessionId, cards).toString().toRequestBody("application/json".toMediaType())).signed(held).repeatable().build()
        return http.execute(request).use { response ->
            val body = withContext(Dispatchers.IO) { response.body?.string().orEmpty() }
            if (response.isSuccessful) ticksReply(body) else null
        }
    }

    override suspend fun cancel(sessionId: String) {
        online { rpc.call("session/cancel", buildJsonObject { put("request", buildJsonObject { put("sessionId", sessionId) }) }) }
    }

    /** At least [PAGE] messages, reaching back to the start of a turn: a page cut inside a long turn would look idle. */
    private fun JsonObjectBuilder.historyWindow() {
        put("maxMessages", MAX_PAGE)
        put("turnWindow", buildJsonObject {
            put("minMessages", PAGE)
            put("minTurns", 1)
        })
    }

    private fun address(sessionId: String) = buildJsonObject { put("kind", "session"); put("sessionId", sessionId) }

    /** Run a call and let its outcome set the link state the home screen shows. */
    private suspend fun <T> online(block: suspend () -> T): T = try {
        block().also { state.value = Link.Online }
    } catch (e: IOException) {
        state.value = Link.Offline
        throw IOException("Can't reach your computer. Check that DSH is running and the tunnel is up.", e)
    }

    companion object {
        /**
         * The `content` of a prompt: the text if any, then each attachment in
         * the order it was added. Images are inline base64 parts; every other
         * file is a `file` part naming the receipt of its upload.
         */
        fun promptContent(text: String, attachments: List<Attachment>, receipt: (Attachment) -> String): JsonArray = buildJsonArray {
            if (text.isNotBlank()) add(buildJsonObject { put("type", "text"); put("text", text) })
            for (file in attachments) add(buildJsonObject {
                if (file.isImage) {
                    put("type", "image")
                    put("mediaType", file.mediaType)
                    put("data", Base64.getEncoder().encodeToString(file.bytes))
                    put("name", file.name)
                } else {
                    put("type", "file")
                    put("receiptId", receipt(file))
                }
            })
        }

        /**
         * Group the host's flat session list by working folder, newest first.
         * Only `origin: "subagent"` rows are dropped. A parent id alone does not
         * mark a subagent: a forked session keeps its parent and is a real chat.
         */
        fun foldersOf(rows: List<SessionRow>): List<Folder> = rows.asSequence()
            .filter { it.origin != "subagent" && !it.blank }
            .map { SessionInfo(it.sessionId, it.title?.takeIf(String::isNotBlank) ?: "Untitled", it.cwd, it.updatedAt, it.running) }
            .groupBy { it.folderPath }
            .map { (path, sessions) ->
                Folder(path, path.trimEnd('/').substringAfterLast('/').ifEmpty { path.ifEmpty { "No folder" } }, sessions.sortedByDescending { it.updatedAt })
            }
            .sortedByDescending { it.sessions.first().updatedAt }

        /** The body of a card document request: the result's meta as it came, the scheme, and the app's palette. */
        fun cardRequest(meta: JsonObject, dark: Boolean, palette: Map<String, String>): JsonObject = buildJsonObject {
            put("meta", meta)
            put("colorScheme", if (dark) "dark" else "light")
            put("themeVars", buildJsonObject { palette.forEach { (name, value) -> put(name, value) } })
            // The card's checklists tick by the plugin's own script and report here.
            put("tickable", true)
        }

        /** The body of a ticks request: the changes to each card on screen, none for a card that is only asked about. */
        fun ticksRequest(sessionId: String, cards: Map<String, CardTicks>): JsonObject = buildJsonObject {
            put("session", sessionId)
            put("cards", Json.encodeToJsonElement(CARDS, cards))
        }

        /** The ticks in the computer's answer, or null when it is not one. */
        fun ticksReply(body: String): Map<String, CardTicks>? = runCatching {
            WireJson.decodeFromJsonElement(CARDS, WireJson.parseToJsonElement(body).obj()!!.getValue("cards"))
        }.getOrNull()

        private val CARDS = MapSerializer(String.serializer(), MapSerializer(String.serializer(), Tick.serializer()))

        private const val PAGE = 40
        private const val MAX_PAGE = 500
        private val BACKOFF_MS = longArrayOf(500, 1000, 2000, 4000, 8000, 10000)
    }
}
