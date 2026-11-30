package app.dsh.mobile

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.dsh.mobile.data.Agent
import app.dsh.mobile.data.AgentStore
import app.dsh.mobile.data.ChatItem
import app.dsh.mobile.data.ChatSnapshot
import app.dsh.mobile.data.DshApi
import app.dsh.mobile.data.Folder
import app.dsh.mobile.data.SessionInfo
import app.dsh.mobile.data.wire.UnpairedException
import kotlinx.coroutines.Job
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
)

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val store = AgentStore(app)
    val api: DshApi = (app as DshApp).api

    val agents: StateFlow<List<Agent>> = store.agents
    val link = api.link

    private val ui = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = ui

    private var following: Job? = null

    init {
        if (api.paired) {
            ui.update { it.copy(screen = Screen.Home) }
            loadFolders()
        }
    }

    fun connect(url: String) {
        ui.update { it.copy(connecting = true, error = null) }
        viewModelScope.launch {
            runCatching { api.connect(url) }
                .onSuccess {
                    ui.update { it.copy(connecting = false, screen = Screen.Home) }
                    loadFolders()
                }
                .onFailure { e -> ui.update { it.copy(connecting = false, error = e.readable()) } }
        }
    }

    /** Forget the host. The pinned list stays: its sessions are still there after pairing again. */
    fun disconnect() {
        following?.cancel()
        api.disconnect()
        ui.value = UiState()
    }

    fun loadEarlier() {
        val chat = ui.value.screen as? Screen.Chat ?: return
        viewModelScope.launch { runCatching { api.loadEarlier(chat.sessionId) }.onFailure(::fail) }
    }

    /** Show a failure; a revoked pairing sends the user back to the connect screen. */
    private fun fail(e: Throwable) {
        if (e is UnpairedException) {
            following?.cancel()
            api.disconnect()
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
                        val text = if (last is ChatItem.Assistant) last.text else (last as ChatItem.User).text
                        store.update(sessionId) { it.copy(preview = text.lineSequence().firstOrNull { l -> l.isNotBlank() }.orEmpty().take(120)) }
                    }
                }
        }
    }

    fun back() {
        following?.cancel()
        ui.update { it.copy(screen = Screen.Home, chat = null, error = null) }
    }

    fun send(text: String) {
        val chat = ui.value.screen as? Screen.Chat ?: return
        if (text.isBlank()) return
        viewModelScope.launch {
            ui.update { it.copy(error = null) }
            runCatching { api.send(chat.sessionId, text.trim()) }.onFailure(::fail)
        }
    }

    fun stop() {
        val chat = ui.value.screen as? Screen.Chat ?: return
        viewModelScope.launch { runCatching { api.cancel(chat.sessionId) }.onFailure(::fail) }
    }

    fun dismissError() = ui.update { it.copy(error = null) }

    private fun Throwable.readable(): String = message?.takeIf { it.isNotBlank() } ?: javaClass.simpleName
}
