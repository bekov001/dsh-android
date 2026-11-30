package app.dsh.mobile.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dsh.mobile.data.Agent
import app.dsh.mobile.data.ChatItem
import app.dsh.mobile.data.ChatSnapshot
import app.dsh.mobile.data.ToolState

@Composable
fun ChatScreen(
    agent: Agent,
    chat: ChatSnapshot?,
    error: String?,
    onBack: () -> Unit,
    onSend: (String) -> Unit,
    onStop: () -> Unit,
    onLoadEarlier: () -> Unit,
) {
    Column(Modifier.fillMaxSize().background(Ink.Bg).systemBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = "Back", onClick = onBack), contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = Ink.Text)
            }
            Avatar(agent.color, size = 32.dp)
            Spacer(Modifier.width(10.dp))
            Text(agent.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                chat == null && error == null -> CircularProgressIndicator(
                    color = Ink.Muted, strokeWidth = 2.dp, modifier = Modifier.align(Alignment.Center).size(24.dp),
                )
                chat == null -> Text(error.orEmpty(), color = Ink.Danger, modifier = Modifier.align(Alignment.Center).padding(32.dp))
                else -> Transcript(chat, onLoadEarlier)
            }
        }
        if (chat != null && error != null) {
            Text(error, color = Ink.Danger, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        }
        Composer(placeholder = "Message ${agent.name}", running = chat?.running == true, onSend = onSend, onStop = onStop)
    }
}

@Composable
private fun Transcript(chat: ChatSnapshot, onLoadEarlier: () -> Unit) {
    val list = rememberLazyListState()
    // Stay pinned to the newest message until the reader scrolls away from it.
    // Growth alone must not unpin: a longer list can scroll forward again
    // before this runs, so the flag only changes while a finger moves it.
    var pinned by remember { mutableStateOf(true) }
    LaunchedEffect(list) {
        snapshotFlow { list.isScrollInProgress to !list.canScrollForward }.collect { (moving, atEnd) ->
            if (moving || atEnd) pinned = atEnd
        }
    }
    val tail = chat.items.lastOrNull()
    val tailSize = when (tail) {
        is ChatItem.Assistant -> tail.text.length
        is ChatItem.Thinking -> tail.text.length
        else -> 0
    }
    LaunchedEffect(chat.items.size, tailSize) {
        // A huge offset clamps to the end, so a tall last message shows its bottom.
        if (pinned && chat.items.isNotEmpty()) list.scrollToItem(list.layoutInfo.totalItemsCount - 1, Int.MAX_VALUE / 2)
    }
    LazyColumn(
        state = list,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (chat.hasEarlier) item(key = "earlier") {
            Text(
                "Load earlier messages",
                color = Ink.Muted,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onLoadEarlier).padding(vertical = 12.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
        items(chat.items, key = { it.id }) { item ->
            when (item) {
                is ChatItem.User -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                    SelectionContainer {
                        Text(
                            item.text,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.widthIn(max = 320.dp).clip(RoundedCornerShape(22.dp)).background(Ink.Raised).padding(horizontal = 16.dp, vertical = 10.dp),
                        )
                    }
                }
                is ChatItem.Assistant -> MarkdownText(item.text, Modifier.fillMaxWidth())
                is ChatItem.Thinking -> ThinkingRow(item)
                is ChatItem.Tool -> ToolRow(item)
                is ChatItem.Notice -> Text(item.text, color = Ink.Muted, style = MaterialTheme.typography.bodyMedium)
            }
        }
        item(key = "tail") {
            if (chat.running && tail !is ChatItem.Assistant) {
                CircularProgressIndicator(color = Ink.Muted, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
            } else Spacer(Modifier.size(1.dp))
        }
    }
}

@Composable
private fun ThinkingRow(item: ChatItem.Thinking) {
    var open by rememberSaveable(item.id) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().animateContentSize().clip(RoundedCornerShape(12.dp)).clickable { open = !open }.padding(vertical = 2.dp)) {
        Text(if (item.streaming) "Thinking…" else "Thought", color = Ink.Muted, style = MaterialTheme.typography.bodyMedium)
        if (open) Text(item.text, color = Ink.Muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun ToolRow(item: ChatItem.Tool) {
    Row(
        Modifier.clip(RoundedCornerShape(10.dp)).background(Ink.Surface).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val dot = when (item.state) {
            ToolState.Running -> Ink.Avatars[2]
            ToolState.Done -> Ink.Faint
            ToolState.Failed -> Ink.Danger
        }
        Box(Modifier.size(6.dp).clip(CircleShape).background(dot))
        Spacer(Modifier.width(8.dp))
        Text(item.name, fontFamily = FontFamily.Monospace, color = Ink.Muted, style = MaterialTheme.typography.labelMedium)
        if (item.detail.isNotEmpty()) {
            Spacer(Modifier.width(8.dp))
            Text(item.detail, color = Ink.Faint, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun Composer(placeholder: String, running: Boolean, onSend: (String) -> Unit, onStop: () -> Unit) {
    var draft by rememberSaveable { mutableStateOf("") }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)
            .border(1.dp, Ink.Line, RoundedCornerShape(26.dp)).clip(RoundedCornerShape(26.dp)).background(Ink.Surface)
            .padding(start = 18.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Box(Modifier.weight(1f).heightIn(min = 40.dp, max = 160.dp).padding(vertical = 8.dp), contentAlignment = Alignment.CenterStart) {
            if (draft.isEmpty()) Text(placeholder, color = Ink.Faint, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicTextField(
                value = draft,
                onValueChange = { draft = it },
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = Ink.Text),
                cursorBrush = SolidColor(Ink.Text),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        val canSend = draft.isNotBlank()
        val stop = running && !canSend
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(if (canSend || stop) Ink.Text else Ink.Raised)
                .clickable(enabled = canSend || stop, onClickLabel = if (stop) "Stop" else "Send") {
                    if (stop) onStop() else { onSend(draft); draft = "" }
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (stop) Icons.Rounded.Stop else Icons.Rounded.ArrowUpward,
                if (stop) "Stop" else "Send",
                tint = if (canSend || stop) Ink.Bg else Ink.Faint,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}
