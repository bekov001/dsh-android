package app.dsh.mobile

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.dsh.mobile.data.Agent
import app.dsh.mobile.data.AgentStore
import app.dsh.mobile.data.Attachment
import app.dsh.mobile.data.ChatItem
import app.dsh.mobile.data.ChatSnapshot
import app.dsh.mobile.data.DemoApi
import app.dsh.mobile.data.Link
import app.dsh.mobile.data.DshApi
import app.dsh.mobile.data.Folder
import app.dsh.mobile.data.SessionInfo
import app.dsh.mobile.data.wire.UnpairedException
import app.dsh.mobile.ui.ThemeMode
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

sealed interface Screen {
    data object Connect : Screen
    data object Home : Screen
    data class Chat(val sessionId: String) : Screen
}

data class UiState(
    val screen: Screen = Screen.Connect,
    val connecting: Boolean = false,
    val error: String? = null,
    val folders: List<Folder>? = null,
    val chat: ChatSnapshot? = null,
    val demo: Boolean = false,
)

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val real: DshApi = (app as DshApp).api
    private val demo: DshApi by lazy { DemoApi() }

    /** The host in use: the paired DSH, or the in-memory demo with its own pinned list. */
    private val host = MutableStateFlow(real)
    private val api: DshApi get() = host.value
    private val realStore = AgentStore(app)
    private val demoStore = AgentStore(app, "demo-agents")
    private val store: AgentStore get() = if (host.value === real) realStore else demoStore

    @OptIn(ExperimentalCoroutinesApi::class)
    val agents: StateFlow<List<Agent>> = host.flatMapLatest { if (it === real) realStore.agents else demoStore.agents }
        .stateIn(viewModelScope, SharingStarted.Eagerly, realStore.agents.value)

    @OptIn(ExperimentalCoroutinesApi::class)
    val link: StateFlow<Link> = host.flatMapLatest { it.link }.stateIn(viewModelScope, SharingStarted.Eagerly, real.link.value)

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

    private var following: Job? = null

    init {
        if (real.paired) {
            ui.update { it.copy(screen = Screen.Home) }
            loadFolders()
        }
    }

    fun connect(url: String) {
        ui.update { it.copy(connecting = true, error = null) }
        viewModelScope.launch {
            runCatching { real.connect(url) }
                .onSuccess {
                    host.value = real
                    ui.update { it.copy(connecting = false, screen = Screen.Home, demo = false) }
                    loadFolders()
                }
                .onFailure { e -> ui.update { it.copy(connecting = false, error = e.readable()) } }
        }
    }

    /** Explore the app against the built-in made-up host. */
    fun tryDemo() {
        following?.cancel()
        listing?.cancel()
        demoStore.replace(DemoApi.pinned())
        host.value = demo
        ui.value = UiState(screen = Screen.Home, demo = true)
        loadFolders()
    }

    /** Leave the demo, or forget the host. The pinned list stays: its sessions are still there after pairing again. */
    fun disconnect() {
        following?.cancel()
        listing?.cancel()
        if (host.value === real) real.disconnect() else host.value = real
        ui.value = UiState(screen = if (real.paired) Screen.Home else Screen.Connect)
        if (real.paired) loadFolders()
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
                .onSuccess { folders -> ui.update { it.copy(folders = folders) } }
                .onFailure { e ->
                    ui.update { it.copy(folders = it.folders ?: emptyList()) }
                    fail(e)
                }
        }
    }

    fun pin(session: SessionInfo, folderName: String, name: String, color: Int) {
        store.add(
            Agent(
                sessionId = session.id,
                name = name.trim().ifEmpty { session.title },
                color = color,
                folderName = folderName,
                lastActivity = session.updatedAt,
            ),
        )
    }

    fun rename(sessionId: String, name: String) = store.update(sessionId) { it.copy(name = name.trim().ifEmpty { it.name }) }

    fun unpin(sessionId: String) = store.remove(sessionId)

    fun open(sessionId: String) {
        following?.cancel()
        ui.update { it.copy(screen = Screen.Chat(sessionId), chat = null, error = null) }
        store.update(sessionId) { it.copy(unread = false) }
        following = viewModelScope.launch {
            api.follow(sessionId)
                .catch { e -> fail(e) }
                .collect { snapshot ->
                    ui.update { it.copy(chat = snapshot) }
                    snapshot.items.lastOrNull { it is ChatItem.Assistant || it is ChatItem.User }?.let { last ->
                        val text = when (last) {
                            is ChatItem.Assistant -> last.text
                            is ChatItem.User -> last.text.ifBlank { last.attachments.joinToString { file -> file.name } }
                            else -> ""
                        }
                        store.update(sessionId) { it.copy(preview = text.lineSequence().firstOrNull { l -> l.isNotBlank() }.orEmpty().take(120)) }
                    }
                }
        }
    }

    fun back() {
        following?.cancel()
        ui.update { it.copy(screen = Screen.Home, chat = null, error = null) }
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

    fun stop() {
        val chat = ui.value.screen as? Screen.Chat ?: return
        viewModelScope.launch { runCatching { api.cancel(chat.sessionId) }.onFailure(::fail) }
    }

    fun dismissError() = ui.update { it.copy(error = null) }

    private fun Throwable.readable(): String = message?.takeIf { it.isNotBlank() } ?: javaClass.simpleName
}
