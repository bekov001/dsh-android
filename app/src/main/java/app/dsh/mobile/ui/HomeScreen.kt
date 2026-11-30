package app.dsh.mobile.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dsh.mobile.data.Agent
import app.dsh.mobile.data.Link

@Composable
fun HomeScreen(
    agents: List<Agent>,
    link: Link,
    demo: Boolean,
    theme: ThemeMode,
    onTheme: (ThemeMode) -> Unit,
    notifications: Boolean,
    onNotifications: (Boolean) -> Unit,
    onOpen: (Agent) -> Unit,
    onAdd: () -> Unit,
    onRename: (Agent) -> Unit,
    onRemove: (Agent) -> Unit,
    onDisconnect: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val shown = remember(agents, query) {
        agents.filter { query.isBlank() || it.name.contains(query, ignoreCase = true) }.sortedByDescending { it.lastActivity }
    }
    Column(Modifier.fillMaxSize().background(Ink.Bg).systemBarsPadding()) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(22.dp)).background(Ink.Surface).padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Search, null, tint = Ink.Muted, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Text("Search", color = Ink.Muted, style = MaterialTheme.typography.bodyLarge)
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = Ink.Text),
                        cursorBrush = SolidColor(Ink.Text),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            Box(
                Modifier.padding(start = 4.dp).size(48.dp).clip(CircleShape).clickable(onClickLabel = "Add chat", onClick = onAdd),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Add, "Add chat", tint = Ink.Text) }
        }
        if (agents.isEmpty()) {
            Column(
                Modifier.weight(1f).fillMaxWidth().padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("No chats yet", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text("Tap + to pick a session from your folders and give it a name.", color = Ink.Muted, style = MaterialTheme.typography.bodyMedium)
            }
        } else {
            LazyColumn(Modifier.weight(1f)) {
                items(shown, key = { it.sessionId }) { agent ->
                    AgentRow(agent, onOpen = { onOpen(agent) }, onRename = { onRename(agent) }, onRemove = { onRemove(agent) })
                }
            }
        }
        StatusRow(link, demo, theme, onTheme, notifications, onNotifications, onDisconnect)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AgentRow(agent: Agent, onOpen: () -> Unit, onRename: () -> Unit, onRemove: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.fillMaxWidth().combinedClickable(onClick = onOpen, onLongClick = { menu = true }).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Avatar(agent.color)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(agent.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (agent.folderName.isNotEmpty()) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            agent.folderName,
                            color = Ink.Muted,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Ink.Raised).padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
                if (agent.preview.isNotEmpty()) {
                    Text(agent.preview, color = Ink.Muted, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (agent.unread) Box(Modifier.padding(start = 10.dp).size(8.dp).clip(CircleShape).background(Ink.Accent))
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = Ink.Raised) {
            DropdownMenuItem(text = { Text("Rename") }, onClick = { menu = false; onRename() })
            DropdownMenuItem(text = { Text("Remove from list", color = Ink.Danger) }, onClick = { menu = false; onRemove() })
        }
    }
}

@Composable
private fun StatusRow(
    link: Link,
    demo: Boolean,
    theme: ThemeMode,
    onTheme: (ThemeMode) -> Unit,
    notifications: Boolean,
    onNotifications: (Boolean) -> Unit,
    onDisconnect: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.fillMaxWidth().clickable { menu = true }.padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val (dot, label) = if (demo) Ink.Accent to "Demo" else when (link) {
                Link.Online -> Ink.Avatars[0] to "Connected"
                Link.Connecting -> Ink.Avatars[2] to "Connecting…"
                Link.Offline -> Ink.Danger to "Offline"
            }
            Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
            Spacer(Modifier.width(10.dp))
            Text(label, color = Ink.Muted, style = MaterialTheme.typography.bodyMedium)
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = Ink.Raised) {
            for ((mode, label) in listOf(ThemeMode.System to "Theme: system", ThemeMode.Light to "Theme: light", ThemeMode.Dark to "Theme: dark")) {
                DropdownMenuItem(
                    text = { Text(label) },
                    trailingIcon = { if (mode == theme) Icon(Icons.Rounded.Check, "Selected", tint = Ink.Text, modifier = Modifier.size(18.dp)) },
                    onClick = { menu = false; onTheme(mode) },
                )
            }
            HorizontalDivider(color = Ink.Line)
            if (!demo) DropdownMenuItem(
                text = { Text(if (notifications) "Turn off notifications" else "Turn on notifications") },
                onClick = { menu = false; onNotifications(!notifications) },
            )
            DropdownMenuItem(text = { Text(if (demo) "Exit demo" else "Disconnect", color = Ink.Danger) }, onClick = { menu = false; onDisconnect() })
        }
    }
}
