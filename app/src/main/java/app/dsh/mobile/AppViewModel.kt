package app.dsh.mobile

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.dsh.mobile.data.Agent
import app.dsh.mobile.data.AgentStore
import app.dsh.mobile.data.Attachment
import app.dsh.mobile.data.AttachmentLabel
import app.dsh.mobile.data.ChatCache
import app.dsh.mobile.data.ChatItem
import app.dsh.mobile.data.ChatSnapshot
import app.dsh.mobile.data.DemoApi
import app.dsh.mobile.data.Link
import app.dsh.mobile.data.ModelCatalog
import app.dsh.mobile.data.ModelSelection
import app.dsh.mobile.data.PendingQuestion
import app.dsh.mobile.data.QuestionAnswer
import app.dsh.mobile.data.DshApi
import app.dsh.mobile.data.Folder
import app.dsh.mobile.data.SessionInfo
import app.dsh.mobile.data.TickSync
import app.dsh.mobile.data.Ticks
import app.dsh.mobile.data.Transcription
import app.dsh.mobile.data.previewOf
import app.dsh.mobile.data.wire.UnpairedException
import app.dsh.mobile.ui.Accent
import app.dsh.mobile.ui.Checklists
import app.dsh.mobile.ui.Files
import app.dsh.mobile.ui.ThemeMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed interface Screen {
    data object Connect : Screen
    data object Home : Screen
    data class Chat(val sessionId: String) : Screen
    data object Settings : Screen
}

data class UiState(
    val screen: Screen = Screen.Connect,
    val connecting: Boolean = false,
    val error: String? = null,
    val folders: List<Folder>? = null,
    val chat: ChatSnapshot? = null,
    /** [chat] came from the host; false while it shows the messages saved on the phone, or nothing yet. */
    val live: Boolean = false,
    val questions: List<PendingQuestion> = emptyList(),
    val demo: Boolean = false,
    val notifications: Boolean = false,
    /** The host's model list, for the chat header and the model sheet; null until first loaded. */
    val models: ModelCatalog? = null,
    /** The host runs dsh-voice, so the composer offers dictation. */
    val voice: Boolean = false,
)

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val real: DshApi = (app as DshApp).api
    private val demo: DshApi by lazy { DemoApi() }

    /** The host in use: the paired DSH, or the in-memory demo with its own pinned list. */
    private val host = MutableStateFlow(real)
    private val api: DshApi get() = host.value
    private val dsh = app as DshApp
    private val realStore = dsh.agents
    private val demoStore = dsh.demoAgents
    private val store: AgentStore get() = if (host.value === real) realStore else demoStore

    @OptIn(ExperimentalCoroutinesApi::class)
    val agents: StateFlow<List<Agent>> = host.flatMapLatest { if (it === real) realStore.agents else demoStore.agents }
        .stateIn(viewModelScope, SharingStarted.Eagerly, realStore.agents.value)

    @OptIn(ExperimentalCoroutinesApi::class)
    val link: StateFlow<Link> = host.flatMapLatest { it.link }.stateIn(viewModelScope, SharingStarted.Eagerly, real.link.value)

    /** One file write at a time, off the main thread; a write outlives the chat that asked for it. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val disk = Dispatchers.IO.limitedParallelism(1)

    private val ui = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = ui

    private val prefs = app.getSharedPreferences("dsh", android.content.Context.MODE_PRIVATE)
    private val theme = MutableStateFlow(
        runCatching { ThemeMode.valueOf(prefs.getString("theme", null) ?: "") }.getOrDefault(ThemeMode.System),
    )
    val themeMode: StateFlow<ThemeMode> = theme

    fun setTheme(mode: ThemeMode) {
        theme.value = mode
        prefs.edit().putString("theme", mode.name).apply()
    }

    private val accentChoice = MutableStateFlow(
        runCatching { Accent.valueOf(prefs.getString("accent", null) ?: "") }.getOrDefault(Accent.Mono),
    )
    val accent: StateFlow<Accent> = accentChoice

    fun setAccent(choice: Accent) {
        accentChoice.value = choice
        prefs.edit().putString("accent", choice.name).apply()
    }

    /** The paired computer, or the demo, as the settings screen names it. */
    val hostLabel: String? get() = api.hostLabel

    fun openSettings() = ui.update { it.copy(screen = Screen.Settings, error = null) }

    fun closeSettings() = ui.update { it.copy(screen = Screen.Home) }

    /** Agent mode for one chat: quiet after replies, notifications only for pings and questions. */
    fun setAgentMode(sessionId: String, on: Boolean) = store.update(sessionId) { it.copy(agentMode = on) }

    private var following: Job? = null

    init {
        if (real.paired) {
            ui.update { it.copy(screen = Screen.Home) }
            loadFolders()
            checkVoice()
        }
    }

    /** Ask the host quietly whether it runs dsh-voice. */
    private fun checkVoice() {
        val from = api
        viewModelScope.launch {
            val on = from.voiceAvailable()
            if (api === from) ui.update { it.copy(voice = on) }
        }
    }

    /** One dictation take as text, or null after showing why it failed. */
    suspend fun transcribe(audio: ByteArray, mimeType: String): Transcription? =
        runCatching { api.transcribe(audio, mimeType) }.onFailure(::fail).getOrNull()

    /** Documents of the cards shown last, so scrolling back to one does not ask the computer again. */
    private val cardDocuments = object : LinkedHashMap<String, String>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > 12
    }

    /**
     * The document that shows a card of the open chat: null when the computer
     * cannot build one. Throws when it cannot be reached; the card says so
     * itself, where a banner per card would be noise.
     */
    suspend fun card(item: ChatItem.Card, dark: Boolean, palette: Map<String, String>): String? {
        val chat = ui.value.screen as? Screen.Chat ?: return null
        val key = "${chat.sessionId} ${item.id} $dark ${palette.hashCode()}"
        synchronized(cardDocuments) { cardDocuments[key] }?.let { return it }
        return api.cardDocument(item.meta, dark, palette)?.also { synchronized(cardDocuments) { cardDocuments[key] = it } }
    }

    /** The ticks on the checklists of each chat's cards: by chat, then by card. */
    val ticks: StateFlow<Map<String, Map<String, Ticks>>> = dsh.ticks.ticks

    private val tickSync = TickSync(dsh.ticks) { sessionId, cards -> api.ticks(sessionId, cards) }
        .also { sync -> viewModelScope.launch { sync.run() } }

    /** The checklists of one chat's cards, as its screen uses them. */
    fun checklists(sessionId: String): Checklists = object : Checklists {
        override suspend fun follow(card: ChatItem.Card) = tickSync.follow(sessionId, card.key)
        override fun tick(card: ChatItem.Card, item: String, done: Boolean?) = tickSync.tick(sessionId, card.key, item, done)
        override fun takeNumbered(card: ChatItem.Card) = dsh.ticks.takeNumbered(sessionId, card.id)
    }

    /** The files one chat's replies link to, as its screen opens them. */
    fun files(sessionId: String): Files = object : Files {
        override suspend fun page(path: String, offset: Int) = api.textPage(sessionId, path, offset, Files.PAGE)
        override suspend fun folder(path: String) = api.folder(sessionId, path)

        override suspend fun fetch(path: String): File {
            val shelf = File(getApplication<Application>().cacheDir, "files")
            // Another app may still be reading a file opened a moment ago, so only old ones go.
            withContext(disk) { shelf.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 86_400_000 }?.forEach(File::deleteRecursively) }
            val copy = File(shelf, "${path.hashCode().toUInt()}-${System.currentTimeMillis()}/${path.substringAfterLast('/')}")
            copy.parentFile!!.mkdirs()
            return try {
                api.download(path, copy)
                copy
            } catch (e: Throwable) {
                copy.parentFile!!.deleteRecursively()
                throw e
            }
        }
    }

    /** An image of the open chat, or null when the host can't give it; the chat then shows a placeholder. */
    suspend fun image(file: AttachmentLabel): ByteArray? {
        val chat = ui.value.screen as? Screen.Chat ?: return null
        return try {
            file.path?.let { api.file(it) } ?: file.ref?.let { api.image(chat.sessionId, it) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    fun connect(url: String) {
        ui.update { it.copy(connecting = true, error = null) }
        viewModelScope.launch {
            runCatching { real.connect(url) }
                .onSuccess {
                    host.value = real
                    dsh.syncWatch()
                    ui.update { it.copy(connecting = false, screen = Screen.Home, demo = false, models = null, voice = false) }
                    loadFolders()
                    checkVoice()
                }
                .onFailure { e -> ui.update { it.copy(connecting = false, error = e.readable()) } }
        }
    }

    /** Turn background notifications on or off; the activity asks for the permission first when needed. */
    fun setNotifications(on: Boolean) {
        dsh.notificationsWanted = on
        dsh.syncWatch()
        refreshNotifications()
    }

    fun refreshNotifications() = ui.update { it.copy(notifications = dsh.notificationsWanted && Notifier.allowed(dsh)) }

    /** Explore the app against the built-in made-up host. */
    fun tryDemo() {
        following?.cancel()
        listing?.cancel()
        demoStore.replace(DemoApi.pinned())
        host.value = demo
        ui.value = UiState(screen = Screen.Home, demo = true)
        loadFolders()
        checkVoice()
    }

    /** Leave the demo, or forget the host. The pinned list stays: its sessions are still there after pairing again. */
    fun disconnect() {
        following?.cancel()
        listing?.cancel()
        if (host.value === real) real.disconnect() else host.value = real
        dsh.syncWatch()
        ui.value = UiState(screen = if (real.paired) Screen.Home else Screen.Connect)
        if (real.paired) {
            loadFolders()
            checkVoice()
        }
    }

    fun loadEarlier() {
        val chat = ui.value.screen as? Screen.Chat ?: return
        viewModelScope.launch { runCatching { api.loadEarlier(chat.sessionId) }.onFailure(::fail) }
    }

    /** Show a failure; a revoked pairing sends the user back to the connect screen. */
    private fun fail(e: Throwable) {
        if (e is UnpairedException) {
            following?.cancel()
            real.disconnect()
            dsh.syncWatch()
            ui.value = UiState(error = e.readable())
        } else ui.update { it.copy(error = e.readable()) }
    }

    private var listing: Job? = null

    /**
     * Refresh the folder list. The host answers with every session's full
     * state, megabytes over a tunnel, so the last list stays on screen while
     * a new one loads and the first load starts as soon as the app is paired.
     */
    fun loadFolders() {
        if (listing?.isActive == true) return
        ui.update { it.copy(error = null) }
        listing = viewModelScope.launch {
            runCatching { api.folders() }
                .onSuccess { folders ->
                    ui.update { it.copy(folders = folders) }
                    store.fillFolders(folders.flatMap { it.sessions }.associate { it.id to it.folderPath })
                }
                .onFailure { e ->
                    ui.update { it.copy(folders = it.folders ?: emptyList()) }
                    fail(e)
                }
        }
    }

    fun pin(session: SessionInfo, folderName: String, name: String, color: Int, face: Int) {
        store.add(
            Agent(
                sessionId = session.id,
                name = name.trim().ifEmpty { session.title },
                color = color,
                face = face,
                folderName = folderName,
                folderPath = session.folderPath,
                lastActivity = session.updatedAt,
            ),
        )
    }

    fun rename(sessionId: String, name: String) = store.update(sessionId) { it.copy(name = name.trim().ifEmpty { it.name }) }

    fun unpin(sessionId: String) {
        if (host.value === real) viewModelScope.launch(disk) { dsh.chats.remove(sessionId) }
        store.remove(sessionId)
    }

    fun open(sessionId: String) {
        following?.cancel()
        ui.update { it.copy(screen = Screen.Chat(sessionId), chat = null, live = false, questions = emptyList(), error = null) }
        // The demo's chats are made up on the spot, so only the paired host's are saved.
        val saving = host.value === real
        store.update(sessionId) { it.copy(unread = false) }
        dsh.openChat = sessionId
        Notifier.clear(dsh, sessionId)
        loadModels()
        // The plugin may have been installed since the last check.
        if (!ui.value.voice) checkVoice()
        following = viewModelScope.launch {
            // Show the saved messages at once; the host's transcript replaces them when it arrives.
            if (saving) launch {
                val saved = withContext(disk) { dsh.chats.load(sessionId) } ?: return@launch
                ui.update { if (it.screen == Screen.Chat(sessionId) && !it.live) it.copy(chat = saved) else it }
            }
            launch { api.questions(sessionId).collect { asked -> ui.update { it.copy(questions = asked) } } }
            // Keeps the shared control stream open while a chat is on screen, so new questions show up.
            launch { api.events.collect { } }
            var kept: List<ChatCache.Saved.Item>? = null
            api.follow(sessionId)
                .catch { e -> fail(e) }
                .collect { snapshot ->
                    ui.update { it.copy(chat = snapshot, live = true) }
                    // Most snapshots are a reply growing; the saved list changes only when a message is done.
                    val keep = ChatCache.keep(snapshot.items)
                    if (saving && keep.isNotEmpty() && keep != kept) {
                        kept = keep
                        viewModelScope.launch(disk) { dsh.chats.save(sessionId, keep) }
                    }
                    snapshot.items.lastOrNull { it is ChatItem.Assistant || it is ChatItem.User }?.let { last ->
                        val text = when (last) {
                            is ChatItem.Assistant -> last.text
                            is ChatItem.User -> last.text.ifBlank { last.attachments.joinToString { file -> if (file.image) "Photo" else file.name } }
                            else -> ""
                        }
                        store.update(sessionId) { it.copy(preview = previewOf(text)) }
                    }
                }
        }
    }

    /** Open a pinned chat from a notification; a chat no longer pinned leaves the home list showing. */
    fun openFromNotification(sessionId: String) {
        if (host.value !== real || realStore.agents.value.none { it.sessionId == sessionId }) return
        open(sessionId)
    }

    fun back() {
        following?.cancel()
        dsh.openChat = null
        ui.update { it.copy(screen = Screen.Home, chat = null, live = false, questions = emptyList(), error = null) }
    }

    fun send(text: String, attachments: List<Attachment> = emptyList()) {
        val chat = ui.value.screen as? Screen.Chat ?: return
        if (text.isBlank() && attachments.isEmpty()) return
        viewModelScope.launch {
            ui.update { it.copy(error = null) }
            runCatching { api.send(chat.sessionId, text.trim(), attachments) }.onFailure(::fail)
        }
    }

    /** Surface a problem the chat screen ran into, such as a file that is too large. */
    fun report(message: String) = ui.update { it.copy(error = message) }

    fun answer(callId: String, answers: List<QuestionAnswer>) {
        val chat = ui.value.screen as? Screen.Chat ?: return
        viewModelScope.launch { runCatching { api.answer(chat.sessionId, callId, answers) }.onFailure(::fail) }
    }

    /** Refresh the model list. The last one stays on screen while the host answers; a failure only leaves it stale. */
    fun loadModels() {
        val from = api
        viewModelScope.launch {
            runCatching { from.models() }.onSuccess { catalog -> if (api === from) ui.update { it.copy(models = catalog) } }
        }
    }

    /** Send the open chat's next requests to [selection]. */
    fun selectModel(selection: ModelSelection) {
        val chat = ui.value.screen as? Screen.Chat ?: return
        viewModelScope.launch {
            ui.update { it.copy(error = null) }
            runCatching { api.selectModel(chat.sessionId, selection) }.onFailure(::fail)
        }
    }

    fun stop() {
        val chat = ui.value.screen as? Screen.Chat ?: return
        viewModelScope.launch { runCatching { api.cancel(chat.sessionId) }.onFailure(::fail) }
    }

    fun dismissError() = ui.update { it.copy(error = null) }

    private fun Throwable.readable(): String = message?.takeIf { it.isNotBlank() } ?: javaClass.simpleName
}
