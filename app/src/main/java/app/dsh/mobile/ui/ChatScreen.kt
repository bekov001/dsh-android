package app.dsh.mobile.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.net.Uri
import android.os.SystemClock
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import app.dsh.mobile.data.Transcription
import app.dsh.mobile.data.VoiceRecorder
import app.dsh.mobile.data.into
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.content.consume
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import app.dsh.mobile.data.Attachment
import app.dsh.mobile.data.AttachmentLabel
import app.dsh.mobile.data.AttachmentReader
import app.dsh.mobile.data.ModelCatalog
import app.dsh.mobile.data.ModelSelection
import app.dsh.mobile.data.duration
import app.dsh.mobile.data.modelLabel
import app.dsh.mobile.data.PendingQuestion
import app.dsh.mobile.data.QuestionAnswer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import app.dsh.mobile.data.Agent
import app.dsh.mobile.data.ChatItem
import app.dsh.mobile.data.ChatSnapshot
import app.dsh.mobile.data.Link
import app.dsh.mobile.data.FileLink
import app.dsh.mobile.data.Ticks
import app.dsh.mobile.data.ToolState
import java.io.File

@Composable
fun ChatScreen(
    agent: Agent,
    chat: ChatSnapshot?,
    error: String?,
    onBack: () -> Unit,
    onSend: (String, List<Attachment>) -> Unit,
    onStop: () -> Unit,
    onLoadEarlier: () -> Unit,
    onProblem: (String) -> Unit,
    questions: List<PendingQuestion> = emptyList(),
    onAnswer: (String, List<QuestionAnswer>) -> Unit = { _, _ -> },
    onAgentMode: (Boolean) -> Unit = {},
    models: ModelCatalog? = null,
    onModels: () -> Unit = {},
    onSelectModel: (ModelSelection) -> Unit = {},
    voice: Boolean = false,
    onTranscribe: suspend (ByteArray, String) -> Transcription? = { _, _ -> null },
    onImage: ImageLoader = { null },
    onCard: CardLoader = { _, _, _ -> null },
    ticks: Map<String, Ticks> = emptyMap(),
    checklists: Checklists = Checklists.None,
    files: Files = Files.None,
    live: Boolean = true,
    link: Link = Link.Online,
) {
    val model = chat?.model
    val modelText = model?.let { modelLabel(it, models) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var viewing by remember { mutableStateOf<AttachmentLabel?>(null) }
    viewing?.let { photo -> PhotoViewer(photo, onImage, onClose = { viewing = null }) }
    var card by remember { mutableStateOf<ChatItem.Card?>(null) }
    card?.let { open -> CardViewer(open, onCard, ticks[open.key].orEmpty(), checklists, onClose = { card = null }) }
    // Links lead from one file to the next; closing one goes back to the last.
    val opened = remember { mutableStateListOf<FileLink>() }
    val openFile = { link: FileLink ->
        if (link.isImage) viewing = AttachmentLabel(link.name, image = true, id = "${System.nanoTime()}", path = link.path) else opened += link
    }
    opened.lastOrNull()?.let { link -> key(opened.size) { FileViewer(link, files, onImage, openFile, onClose = { opened.removeAt(opened.lastIndex) }) } }
    Column(Modifier.fillMaxSize().background(Ink.Bg).systemBarsPadding().imePadding()) {
        // Back and ⋮ sit the same distance from their edges.
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = "Back", onClick = onBack), contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = Ink.Text)
            }
            Avatar(agent.color, Faces.of(agent.face, agent.sessionId), size = 36.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(agent.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (agent.agentMode) {
                        Spacer(Modifier.width(8.dp))
                        AgentBadge()
                    }
                }
                if (modelText != null) {
                    Text(modelText, color = Ink.Muted, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.width(8.dp))
            var menu by remember { mutableStateOf(false) }
            Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = "Chat menu") { menu = true }, contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.MoreVert, "Chat menu", tint = Ink.Text)
                ChatMenu(
                    expanded = menu,
                    onDismiss = { menu = false },
                    modelLabel = modelText,
                    onModel = { onModels(); picking = true },
                    agentMode = agent.agentMode,
                    onAgentMode = onAgentMode,
                )
            }
        }
        if (chat != null) linkNotice(live, link)?.let { (dot, text) ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
                Spacer(Modifier.width(10.dp))
                Text(text, color = Ink.Muted, style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (picking) {
            ModelSheet(catalog = models, current = model, onPick = onSelectModel, onDismiss = { picking = false })
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                chat == null && error == null -> Column(
                    Modifier.align(Alignment.Center).padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    CircularProgressIndicator(color = Ink.Muted, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
                    Text(
                        if (link == Link.Offline) "Can't reach your computer. Retrying…" else "Connecting to your computer…",
                        color = Ink.Muted,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                chat == null -> Text(error.orEmpty(), color = Ink.Danger, modifier = Modifier.align(Alignment.Center).padding(32.dp))
                else -> Transcript(chat, agent.folderPath, onLoadEarlier, onImage, onView = { viewing = it }, onCard = onCard, ticks = ticks, checklists = checklists, onOpenCard = { card = it }, onFile = openFile)
            }
        }
        if (chat != null && error != null) {
            Text(error, color = Ink.Danger, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        }
        // Hidden only on this phone; the question stays answerable on the computer.
        var hidden by remember { mutableStateOf(emptySet<String>()) }
        questions.firstOrNull { it.callId !in hidden }?.let { pending ->
            QuestionCard(pending, onAnswer = { onAnswer(pending.callId, it) }, onClose = { hidden = hidden + pending.callId })
        }
        Composer(
            placeholder = if (agent.agentMode) "Give ${agent.name} a task" else "Message ${agent.name}",
            running = chat?.running == true,
            onSend = onSend,
            onStop = onStop,
            onProblem = onProblem,
            voice = voice,
            onTranscribe = onTranscribe,
            onView = { viewing = it },
        )
    }
}

@Composable
private fun Transcript(
    chat: ChatSnapshot,
    folder: String,
    onLoadEarlier: () -> Unit,
    onImage: ImageLoader,
    onView: (AttachmentLabel) -> Unit,
    onCard: CardLoader,
    ticks: Map<String, Ticks>,
    checklists: Checklists,
    onOpenCard: (ChatItem.Card) -> Unit,
    onFile: (FileLink) -> Unit,
) {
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
    val replies = remember(chat.items, chat.running) { replyTexts(chat.items, chat.running) }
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
                is ChatItem.User -> Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val (photos, files) = item.attachments.partition { it.image }
                    for (row in photos.chunked(2)) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (photo in row) PhotoThumbnail(photo, if (photos.size == 1) 220.dp else 140.dp, onImage) { onView(photo) }
                    }
                    for (file in files) AttachmentChip(file)
                    if (item.text.isNotEmpty()) SelectionContainer {
                        Text(
                            item.text,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.widthIn(max = 320.dp).clip(RoundedCornerShape(22.dp)).background(Ink.Raised).padding(horizontal = 16.dp, vertical = 10.dp),
                        )
                    }
                }
                is ChatItem.Assistant -> Column(Modifier.fillMaxWidth()) {
                    MarkdownText(item.text, Modifier.fillMaxWidth(), base = folder, onFile = onFile) { image ->
                        // The message is part of the id: an agent may write a new picture to the same path.
                        val file = AttachmentLabel(image.alt, image = true, id = "${item.id} ${image.path}", path = image.path)
                        ReplyImage(file, onImage) { onView(file) }
                    }
                    replies[item.id]?.let { reply -> CopyButton({ reply }, "Copy message", Modifier.offset(x = (-8).dp)) }
                }
                is ChatItem.Thinking -> ThinkingRow(item)
                is ChatItem.Tool -> ToolRow(item)
                // A host that cannot build the card's document leaves it as the tool row it was.
                is ChatItem.Card -> CardRow(item, onCard, ticks[item.key].orEmpty(), checklists, onOpenCard) { ToolRow(ChatItem.Tool(item.id, "visualize", item.title, ToolState.Done)) }
                is ChatItem.Notice -> Text(item.text, color = Ink.Muted, style = MaterialTheme.typography.bodyMedium)
            }
        }
        item(key = "tail") {
            if (chat.running || chat.compactingSince != null) WorkingRow(chat) else Spacer(Modifier.size(1.dp))
        }
    }
}

/** Why the chat on screen may be out of date, with its status dot colour; null while it is live. */
@Composable
private fun linkNotice(live: Boolean, link: Link): Pair<Color, String>? = when {
    link == Link.Offline -> Ink.Danger to if (live) "Can't reach your computer. Retrying…" else "Offline. Showing saved messages."
    !live -> Ink.Avatars[2] to "Connecting… Showing saved messages."
    else -> null
}

/** What the agent is busy with and for how long, under the newest message. */
@Composable
private fun WorkingRow(chat: ChatSnapshot) {
    val compacting = chat.compactingSince != null
    val since = chat.compactingSince ?: chat.turnSince
    var now by remember(since) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(since) {
        while (since != null) {
            delay(1000)
            now = System.currentTimeMillis()
        }
    }
    val time = since?.let { duration(now - it) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        CircularProgressIndicator(color = Ink.Muted, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
        Text(
            (if (compacting) "Compacting context" else "Working") + (if (time == null) "…" else " for $time"),
            color = Ink.Muted,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/**
 * The whole reply to each prompt, keyed by its last text item: every assistant
 * text between two user messages, joined. A reply still being written has none.
 */
private fun replyTexts(items: List<ChatItem>, running: Boolean): Map<String, String> {
    val replies = HashMap<String, String>()
    val run = ArrayList<ChatItem.Assistant>()
    fun close() {
        run.lastOrNull()?.let { last -> replies[last.id] = run.joinToString("\n\n") { it.text } }
        run.clear()
    }
    for (item in items) when (item) {
        is ChatItem.User -> close()
        is ChatItem.Assistant -> run += item
        else -> Unit
    }
    if (!running && run.none { it.streaming }) close()
    return replies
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

/** A photo above the draft, with a button to take it out. */
@Composable
private fun DraftPhoto(file: AttachmentLabel, onOpen: () -> Unit, onRemove: () -> Unit) {
    Box {
        PhotoThumbnail(file, 80.dp, load = { null }, onOpen = onOpen)
        Box(
            Modifier.align(Alignment.TopEnd).size(36.dp).clip(CircleShape).clickable(onClickLabel = "Remove ${file.name}", onClick = onRemove),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(22.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Close, "Remove ${file.name}", tint = Color.White, modifier = Modifier.size(14.dp))
            }
        }
    }
}

/** One attachment as a pill: in a sent bubble, or removable above the draft. */
@Composable
private fun AttachmentChip(file: AttachmentLabel, onRemove: (() -> Unit)? = null) {
    Row(
        Modifier.widthIn(max = 260.dp).clip(RoundedCornerShape(14.dp)).background(Ink.Raised).padding(start = 10.dp, end = if (onRemove == null) 12.dp else 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (file.image) Icons.Rounded.Image else Icons.AutoMirrored.Rounded.InsertDriveFile, null, tint = Ink.Muted, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            file.name,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.MiddleEllipsis,
            modifier = Modifier.weight(1f, fill = false).padding(vertical = 9.dp),
        )
        if (onRemove != null) {
            Box(Modifier.size(36.dp).clip(CircleShape).clickable(onClickLabel = "Remove ${file.name}", onClick = onRemove), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Close, "Remove ${file.name}", tint = Ink.Muted, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Composer(
    placeholder: String,
    running: Boolean,
    onSend: (String, List<Attachment>) -> Unit,
    onStop: () -> Unit,
    onProblem: (String) -> Unit,
    voice: Boolean,
    onTranscribe: suspend (ByteArray, String) -> Transcription?,
    onView: (AttachmentLabel) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val draft = rememberTextFieldState()
    // Bytes are held in memory, so the picked files do not survive process death.
    val attachments = remember { mutableStateListOf<Attachment>() }
    var menu by remember { mutableStateOf(false) }

    fun send() {
        onSend(draft.text.toString(), attachments.toList())
        draft.clearText()
        attachments.clear()
    }

    // Dictation: record on the phone, turn into text on the computer's dsh-voice, land in the draft.
    val haptics = LocalHapticFeedback.current
    val recorder = remember { VoiceRecorder(context) }
    DisposableEffect(recorder) { onDispose { recorder.cancel() } }
    var take by remember { mutableStateOf(Take.Idle) }
    var transcribing by remember { mutableStateOf<Job?>(null) }
    val levels = remember { mutableStateListOf<Float>() }
    var seconds by remember { mutableLongStateOf(0L) }

    fun record() {
        runCatching { recorder.start() }
            .onSuccess {
                levels.clear()
                seconds = 0
                take = Take.Recording
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            }
            .onFailure { onProblem("Can't use the microphone: ${it.message ?: it.javaClass.simpleName}") }
    }

    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) record() else onProblem("Allow the microphone for DSH in Android settings to dictate.")
    }

    fun dictate() {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) record()
        else micPermission.launch(Manifest.permission.RECORD_AUDIO)
    }

    fun finishTake() {
        val audio = recorder.stop()
        if (audio == null) {
            take = Take.Idle
            return
        }
        take = Take.Transcribing
        transcribing = scope.launch {
            val heard = onTranscribe(audio, VoiceRecorder.MIME)
            take = Take.Idle
            if (heard != null) {
                val result = heard.into(draft.text.toString())
                draft.setTextAndPlaceCursorAtEnd(result.draft)
                if (result.send && (result.draft.isNotBlank() || attachments.isNotEmpty())) send()
            }
        }
    }

    fun cancelTake() {
        transcribing?.cancel()
        recorder.cancel()
        take = Take.Idle
    }

    LaunchedEffect(take) {
        if (take != Take.Recording) return@LaunchedEffect
        val start = SystemClock.elapsedRealtime()
        while (true) {
            levels.add(recorder.level())
            if (levels.size > 200) levels.removeAt(0)
            seconds = (SystemClock.elapsedRealtime() - start) / 1000
            if (seconds >= MAX_TAKE_SECONDS) {
                finishTake()
                break
            }
            delay(50)
        }
    }

    fun add(file: Attachment) {
        if (attachments.size >= Attachment.MAX_PER_MESSAGE) onProblem("A message takes at most ${Attachment.MAX_PER_MESSAGE} attachments.")
        else attachments += file
    }

    /** Read picked or pasted URIs off the main thread; each failure is reported, the rest still attach. */
    fun attach(uris: List<Uri>): Job = scope.launch {
        for (uri in uris) {
            runCatching { withContext(Dispatchers.IO) { AttachmentReader.read(context, uri) } }
                .onSuccess(::add)
                .onFailure { onProblem(it.message ?: "Can't attach this file.") }
        }
    }

    val files = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris -> attach(uris) }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(Attachment.MAX_PER_MESSAGE)) { uris -> attach(uris) }

    // The camera app writes the photo into our cache. The path is saved because
    // Android may kill this app while the camera is in front.
    var photoPath by rememberSaveable { mutableStateOf<String?>(null) }
    fun photoUri(photo: File): Uri = FileProvider.getUriForFile(context, "${context.packageName}.files", photo)
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        val photo = photoPath?.let(::File) ?: return@rememberLauncherForActivityResult
        photoPath = null
        if (taken) attach(listOf(photoUri(photo))).invokeOnCompletion { photo.delete() } else photo.delete()
    }

    fun takePhoto() {
        val photo = File(File(context.cacheDir, "camera").apply { mkdirs() }, "photo-${System.currentTimeMillis()}.jpg")
        photoPath = photo.path
        try {
            camera.launch(photoUri(photo))
        } catch (_: ActivityNotFoundException) {
            photoPath = null
            onProblem("No camera app found.")
        }
    }

    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)
            .border(1.dp, Ink.Line, RoundedCornerShape(26.dp)).clip(RoundedCornerShape(26.dp)).background(Ink.Surface),
    ) {
        if (attachments.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 10.dp, end = 10.dp, top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                attachments.forEach { file ->
                    if (file.isImage) DraftPhoto(file.label, onOpen = { onView(file.label) }, onRemove = { attachments.remove(file) })
                    else AttachmentChip(file.label) { attachments.remove(file) }
                }
            }
        }
        if (take != Take.Idle) {
            RecordingRow(levels, seconds, transcribing = take == Take.Transcribing, onCancel = ::cancelTake, onDone = ::finishTake)
            return@Column
        }
        Row(Modifier.fillMaxWidth().padding(6.dp), verticalAlignment = Alignment.Bottom) {
            Box {
                Box(
                    Modifier.size(40.dp).clip(CircleShape).clickable(onClickLabel = "Attach") { menu = true },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Add, "Attach", tint = Ink.Muted, modifier = Modifier.size(22.dp)) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = Ink.Raised) {
                    DropdownMenuItem(text = { Text("Add files") }, onClick = { menu = false; files.launch("*/*") })
                    DropdownMenuItem(text = { Text("Add from gallery") }, onClick = {
                        menu = false
                        gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                    })
                    DropdownMenuItem(text = { Text("Take photo") }, onClick = { menu = false; takePhoto() })
                }
            }
            Box(Modifier.weight(1f).heightIn(min = 40.dp, max = 160.dp).padding(start = 6.dp, top = 8.dp, bottom = 8.dp), contentAlignment = Alignment.CenterStart) {
                if (draft.text.isEmpty()) Text(placeholder, color = Ink.Faint, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                BasicTextField(
                    state = draft,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = Ink.Text),
                    cursorBrush = SolidColor(Ink.Text),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    // Images and files pasted or inserted by the keyboard become attachments; text falls through to the field.
                    // They are read here, synchronously: the keyboard's permission for its URI ends with this callback.
                    modifier = Modifier.fillMaxWidth().contentReceiver { content ->
                        content.consume { item ->
                            val uri = item.uri ?: return@consume false
                            runCatching { AttachmentReader.read(context, uri) }
                                .onSuccess(::add)
                                .onFailure { onProblem(it.message ?: "Can't attach this file.") }
                            true
                        }
                    },
                )
            }
            val canSend = draft.text.isNotBlank() || attachments.isNotEmpty()
            val stop = running && !canSend
            // Send turns into Stop under the finger as soon as the turn starts, so a
            // double tap on Send used to cancel the message it had just sent. Stop
            // only answers once it has been on screen for a moment.
            val stopShownAt = remember(stop) { SystemClock.uptimeMillis() }
            // An empty field offers the mic; typing or dictating brings back send.
            val mic = voice && draft.text.isBlank()
            if (mic) MicButton(::dictate)
            if (mic && (canSend || stop)) Spacer(Modifier.width(6.dp))
            if (!mic || canSend || stop) Box(
                Modifier.size(40.dp).clip(CircleShape).background(if (canSend || stop) Ink.Action else Ink.Raised)
                    .clickable(enabled = canSend || stop, onClickLabel = if (stop) "Stop" else "Send") {
                        if (!stop) send() else if (SystemClock.uptimeMillis() - stopShownAt >= STOP_ARM_MS) onStop()
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (stop) Icons.Rounded.Stop else Icons.Rounded.ArrowUpward,
                    if (stop) "Stop" else "Send",
                    tint = if (canSend || stop) Ink.OnAction else Ink.Faint,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}

private enum class Take { Idle, Recording, Transcribing }

/** dsh-voice takes 25 MB by default; five minutes of this AAC is about 1.2 MB. */
private const val MAX_TAKE_SECONDS = 300L

/** How long Stop must be on screen before a tap on it cancels the turn. */
private const val STOP_ARM_MS = 800L
