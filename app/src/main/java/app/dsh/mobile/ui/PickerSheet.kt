package app.dsh.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dsh.mobile.data.Folder
import app.dsh.mobile.data.SessionInfo
import java.text.DateFormat
import kotlin.random.Random
import java.util.Date

/**
 * The "+" flow: pick a folder, pick one of its sessions, name it.
 * `folders` is null while the host is still answering.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PickerSheet(
    folders: List<Folder>?,
    pinned: Set<String>,
    error: String?,
    onDismiss: () -> Unit,
    onPin: (SessionInfo, folderName: String, name: String, color: Int, face: Int) -> Unit,
) {
    var folder by remember { mutableStateOf<Folder?>(null) }
    var session by remember { mutableStateOf<SessionInfo?>(null) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Ink.Surface,
        contentColor = Ink.Text,
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.85f).navigationBarsPadding().imePadding()) {
            val picked = session
            val inFolder = folder
            SheetHeader(
                title = when {
                    picked != null -> "Name this chat"
                    inFolder != null -> inFolder.name
                    else -> "Choose a folder"
                },
                onBack = when {
                    picked != null -> ({ session = null })
                    inFolder != null -> ({ folder = null })
                    else -> null
                },
            )
            when {
                picked != null && inFolder != null -> NameStep(picked) { name, color, face ->
                    onPin(picked, inFolder.name, name, color, face)
                    onDismiss()
                }
                inFolder != null -> LazyColumn {
                    items(inFolder.sessions, key = { it.id }) { item ->
                        SessionRow(item, already = item.id in pinned) { session = item }
                    }
                }
                folders == null -> Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Ink.Muted, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
                }
                folders.isEmpty() -> Text(
                    error ?: "No sessions on this computer yet.",
                    color = if (error != null) Ink.Danger else Ink.Muted,
                    modifier = Modifier.padding(24.dp),
                )
                else -> LazyColumn {
                    items(folders, key = { it.path }) { item -> FolderRow(item) { folder = item } }
                }
            }
        }
    }
}

@Composable
private fun SheetHeader(title: String, onBack: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 20.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = "Back", onClick = onBack), contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back")
            }
        } else Spacer(Modifier.width(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun FolderRow(folder: Folder, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Folder, null, tint = Ink.Muted)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(folder.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(folder.path, color = Ink.Muted, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.StartEllipsis)
        }
        Text("${folder.sessions.size}", color = Ink.Muted, style = MaterialTheme.typography.bodyMedium)
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Ink.Faint)
    }
}

@Composable
private fun SessionRow(session: SessionInfo, already: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(enabled = !already, onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(session.title, color = if (already) Ink.Faint else Ink.Text, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                if (already) "Already in your list" else DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(session.updatedAt)),
                color = Ink.Muted,
                style = MaterialTheme.typography.labelMedium,
            )
        }
        if (session.running) Box(Modifier.size(8.dp).clip(CircleShape).background(Ink.Avatars[0]))
    }
}

@Composable
private fun NameStep(session: SessionInfo, onDone: (String, Int, Int) -> Unit) {
    var name by remember { mutableStateOf("") }
    // A fresh random face and colour each time; the dice rolls the face again.
    var color by remember { mutableIntStateOf(Random.nextInt(Ink.Avatars.size)) }
    var face by remember { mutableIntStateOf(Faces.random()) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Column(Modifier.padding(horizontal = 20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(56.dp).clip(RoundedCornerShape(18.dp)).clickable(onClickLabel = "Another face") { face = Faces.random() },
                contentAlignment = Alignment.Center,
            ) { Avatar(color, face, size = 56.dp) }
            Spacer(Modifier.width(16.dp))
            Box(Modifier.weight(1f).border(1.dp, Ink.Line, RoundedCornerShape(16.dp)).padding(16.dp)) {
                if (name.isEmpty()) Text(session.title, color = Ink.Faint, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                BasicTextField(
                    value = name,
                    onValueChange = { name = it.take(40) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = Ink.Text),
                    cursorBrush = SolidColor(Ink.Text),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { onDone(name, color, face) }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
            }
        }
        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Ink.Avatars.forEachIndexed { index, _ ->
                Box(
                    Modifier.size(36.dp).clip(CircleShape).clickable(onClickLabel = "Colour ${index + 1}") { color = index }
                        .then(if (index == color) Modifier.border(2.dp, Ink.Text, CircleShape) else Modifier),
                    contentAlignment = Alignment.Center,
                ) { Avatar(index, face, size = 24.dp) }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Another face") { face = Faces.random() }.padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Casino, null, tint = Ink.Muted, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Another face", color = Ink.Muted, style = MaterialTheme.typography.bodyMedium)
        }
        Spacer(Modifier.height(24.dp))
        Button(
            onClick = { onDone(name, color, face) },
            shape = RoundedCornerShape(28.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Ink.Action, contentColor = Ink.OnAction),
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) { Text("Add to list", style = MaterialTheme.typography.titleMedium) }
    }
}
