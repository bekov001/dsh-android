package app.dsh.mobile.ui

import android.Manifest
import android.content.Context
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import app.dsh.mobile.Notifier
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.border
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.dsh.mobile.AppViewModel
import app.dsh.mobile.Screen
import app.dsh.mobile.data.Agent

@Composable
fun App(model: AppViewModel = viewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    val agents by model.agents.collectAsStateWithLifecycle()
    val link by model.link.collectAsStateWithLifecycle()
    val ticks by model.ticks.collectAsStateWithLifecycle()
    var picking by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<Agent?>(null) }
    val focus = LocalFocusManager.current
    val context = LocalContext.current
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        model.setNotifications(granted)
    }
    // Ask once, the first time the paired home list shows; the menu can ask again later.
    val prefs = remember { context.getSharedPreferences("dsh", Context.MODE_PRIVATE) }
    LaunchedEffect(state.screen, state.demo) {
        if (state.screen == Screen.Home && !state.demo && Build.VERSION.SDK_INT >= 33 && !Notifier.allowed(context) && !prefs.getBoolean("asked-notify", false)) {
            prefs.edit().putBoolean("asked-notify", true).apply()
            askPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    val keyboard = LocalSoftwareKeyboardController.current

    val theme by model.themeMode.collectAsStateWithLifecycle()
    val accent by model.accent.collectAsStateWithLifecycle()
    DshTheme(theme, accent) {
        when (val screen = state.screen) {
            Screen.Connect -> ConnectScreen(state.connecting, state.error, model::connect, model::tryDemo)
            Screen.Home -> HomeScreen(
                agents = agents,
                link = link,
                demo = state.demo,
                onSettings = model::openSettings,
                onOpen = { model.open(it.sessionId) },
                onAdd = { picking = true },
                onRename = { renaming = it },
                onRemove = { model.unpin(it.sessionId) },
            )
            Screen.Settings -> {
                BackHandler(onBack = model::closeSettings)
                SettingsScreen(
                    theme = theme,
                    onTheme = model::setTheme,
                    accent = accent,
                    onAccent = model::setAccent,
                    demo = state.demo,
                    notifications = state.notifications,
                    onNotifications = { on ->
                        if (on && Build.VERSION.SDK_INT >= 33 && !Notifier.allowed(context)) askPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        else model.setNotifications(on)
                    },
                    host = model.hostLabel,
                    link = link,
                    onDisconnect = model::disconnect,
                    onBack = model::closeSettings,
                )
            }
            is Screen.Chat -> {
                BackHandler(onBack = model::back)
                val agent = agents.firstOrNull { it.sessionId == screen.sessionId }
                if (agent == null) LaunchedEffect(Unit) { model.back() }
                else ChatScreen(
                    agent, state.chat, state.error, model::back, model::send, model::stop, model::loadEarlier, model::report, state.questions, model::answer,
                    onAgentMode = { on -> model.setAgentMode(agent.sessionId, on) },
                    models = state.models,
                    onModels = model::loadModels,
                    onSelectModel = model::selectModel,
                    voice = state.voice,
                    onTranscribe = model::transcribe,
                    onImage = model::image,
                    onCard = model::card,
                    ticks = ticks[screen.sessionId].orEmpty(),
                    files = remember(model, screen.sessionId) { model.files(screen.sessionId) },
                    checklists = remember(model, screen.sessionId) { model.checklists(screen.sessionId) },
                    live = state.live,
                    link = link,
                )
            }
        }
        if (picking) {
            LaunchedEffect(Unit) { model.loadFolders() }
            PickerSheet(
                folders = state.folders,
                pinned = agents.mapTo(HashSet()) { it.sessionId },
                error = state.error,
                // Without this, focus falls back to the search field and the keyboard stays up.
                onDismiss = { picking = false; focus.clearFocus(); keyboard?.hide(); model.dismissError() },
                onPin = model::pin,
            )
        }
        renaming?.let { agent ->
            var name by remember(agent.sessionId) { mutableStateOf(agent.name) }
            AlertDialog(
                onDismissRequest = { renaming = null },
                containerColor = Ink.Surface,
                title = { Text("Rename chat") },
                text = {
                    Box(Modifier.fillMaxWidth().border(1.dp, Ink.Line, RoundedCornerShape(14.dp)).padding(14.dp)) {
                        BasicTextField(
                            value = name,
                            onValueChange = { name = it.take(40) },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(color = Ink.Text),
                            cursorBrush = SolidColor(Ink.Text),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                },
                confirmButton = { TextButton(onClick = { model.rename(agent.sessionId, name); renaming = null }) { Text("Save") } },
                dismissButton = { TextButton(onClick = { renaming = null }) { Text("Cancel", color = Ink.Muted) } },
            )
        }
    }
}
