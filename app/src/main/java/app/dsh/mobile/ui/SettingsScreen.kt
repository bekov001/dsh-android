package app.dsh.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.dsh.mobile.BuildConfig
import app.dsh.mobile.data.Link

@Composable
fun SettingsScreen(
    theme: ThemeMode,
    onTheme: (ThemeMode) -> Unit,
    accent: Accent,
    onAccent: (Accent) -> Unit,
    demo: Boolean,
    notifications: Boolean,
    onNotifications: (Boolean) -> Unit,
    host: String?,
    link: Link,
    onDisconnect: () -> Unit,
    onBack: () -> Unit,
) {
    val uri = LocalUriHandler.current
    Column(Modifier.fillMaxSize().background(Ink.Bg).systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = "Back", onClick = onBack), contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = Ink.Text)
            }
            Text("Settings", style = MaterialTheme.typography.titleMedium)
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
            Section("Appearance") {
                Label("Theme")
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Ink.Surface).padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    for ((mode, label) in listOf(ThemeMode.System to "System", ThemeMode.Light to "Light", ThemeMode.Dark to "Dark")) {
                        val selected = mode == theme
                        Text(
                            label,
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (selected) Ink.Text else Ink.Muted,
                            modifier = Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                                .background(if (selected) Ink.Raised else androidx.compose.ui.graphics.Color.Transparent)
                                .clickable(onClickLabel = "$label theme") { onTheme(mode) }.padding(vertical = 10.dp),
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                Label("Colour")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    for (choice in Accent.entries) {
                        val fill = choice.color ?: Ink.Text
                        Box(
                            Modifier.size(34.dp).clip(CircleShape).background(fill)
                                .then(if (choice == accent) Modifier.border(3.dp, Ink.Bg, CircleShape) else Modifier)
                                .clickable(onClickLabel = "${choice.label} colour") { onAccent(choice) },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (choice == accent) Icon(Icons.Rounded.Check, "Selected", tint = if (choice.color == null) Ink.Bg else androidx.compose.ui.graphics.Color.White, modifier = Modifier.size(18.dp))
                        }
                    }
                }
                Text(
                    "Buttons, selections and links take this colour. Mono keeps them black and white.",
                    color = Ink.Muted,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 10.dp),
                )
            }
            if (!demo) Section("Notifications") {
                Row(Modifier.fillMaxWidth().clickable { onNotifications(!notifications) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Notify me", style = MaterialTheme.typography.bodyLarge)
                        Text("Replies, questions and pings from your pinned chats, also when the app is closed.", color = Ink.Muted, style = MaterialTheme.typography.bodyMedium)
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = notifications,
                        onCheckedChange = onNotifications,
                        colors = SwitchDefaults.colors(checkedTrackColor = Ink.Action, checkedThumbColor = Ink.OnAction),
                    )
                }
                Text(
                    "Agent mode: in a chat, open the menu and turn on Agent mode. That chat then stays quiet after each reply " +
                        "and only notifies you when the agent pings you or asks something. Tell it what to watch, for example " +
                        "“check the build every 10 minutes and ping me when it is green”.",
                    color = Ink.Muted,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
            Section("Computer") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val (dot, status) = if (demo) Ink.Accent to "Demo" else when (link) {
                        Link.Online -> Ink.Avatars[0] to "Connected"
                        Link.Connecting -> Ink.Avatars[2] to "Connecting…"
                        Link.Offline -> Ink.Danger to "Offline"
                    }
                    Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(status, style = MaterialTheme.typography.bodyLarge)
                        if (host != null) Text(host, color = Ink.Muted, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    if (demo) "Exit demo" else "Disconnect",
                    color = Ink.Danger,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onDisconnect).padding(vertical = 10.dp),
                )
            }
            Section("About") {
                Text("DSH for Android ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyLarge)
                Text(
                    "Source code on GitHub",
                    color = Ink.Accent,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { uri.openUri("https://github.com/bekov001/dsh-android") }.padding(vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column {
        Text(title.uppercase(), color = Ink.Muted, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Ink.Surface).padding(16.dp)) { content() }
    }
}

@Composable
private fun Label(text: String) = Text(text, color = Ink.Muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 8.dp))
