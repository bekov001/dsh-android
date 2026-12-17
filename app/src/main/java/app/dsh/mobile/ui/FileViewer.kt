package app.dsh.mobile.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.text.format.Formatter
import android.webkit.MimeTypeMap
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import app.dsh.mobile.data.AttachmentLabel
import app.dsh.mobile.data.FileLink
import app.dsh.mobile.data.FolderPage
import app.dsh.mobile.data.TextPage
import app.dsh.mobile.data.wire.RemoteException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException

/** Reads the files a chat's replies link to from the computer. Every call throws with a readable message. */
interface Files {
    /** A page of text of at most [PAGE] lines, from the 1-based line [offset]. */
    suspend fun page(path: String, offset: Int): TextPage
    suspend fun folder(path: String): FolderPage

    /** A copy of the file on the phone, for another app to open. */
    suspend fun fetch(path: String): File

    object None : Files {
        override suspend fun page(path: String, offset: Int) = throw IOException("No files here.")
        override suspend fun folder(path: String) = throw IOException("No files here.")
        override suspend fun fetch(path: String) = throw IOException("No files here.")
    }

    companion object {
        const val PAGE = 1000
    }
}

/** Pictures the photo viewer decodes. */
internal val FileLink.isImage: Boolean get() = extension in setOf("png", "jpg", "jpeg", "webp", "gif", "bmp", "heic")

/** Files no text page can show; another app opens them at once. The computer tells for every other kind. */
private val FileLink.isForeign: Boolean
    get() = extension in setOf(
        "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "ods", "odp", "epub",
        "zip", "gz", "tgz", "7z", "rar", "apk", "mp4", "mov", "mkv", "webm", "mp3", "m4a", "ogg", "opus", "wav", "flac",
    )

private sealed interface Shown {
    data object Loading : Shown
    data class Lines(val lines: List<String>, val eof: Boolean) : Shown
    data class Folder(val page: FolderPage) : Shown

    /** Nothing to draw here: another app shows it. */
    data object Foreign : Shown
    data class Problem(val text: String) : Shown
}

/** What a failure to read [link] means to the person who tapped it. */
private fun problem(link: FileLink, e: Exception): Shown.Problem = Shown.Problem(
    when ((e as? RemoteException)?.code) {
        "workspace-file/not-found", "http-404" -> "${link.name} is no longer on your computer."
        "workspace-file/outside-workspace" -> "Your computer lists only folders inside this chat's own folder."
        "workspace-file/too-large", "http-413" -> "${link.name} is too large to send to the phone."
        "http-403" -> "Your computer does not let this file be read."
        else -> e.message ?: "Can't open ${link.name}."
    },
)

/**
 * A file on the computer over the whole screen. Text scrolls to the lines the
 * link points at and loads as it is read; markdown is laid out like a reply; a
 * folder is a list to walk. Anything else is copied to the phone and handed to
 * the app that opens its kind, as the two buttons do for every file.
 */
@Composable
fun FileViewer(link: FileLink, files: Files, loadImage: ImageLoader, onOpen: (FileLink) -> Unit, onClose: () -> Unit) {
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val palette = LocalPalette.current
        val view = LocalView.current
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.let { WindowCompat.getInsetsController(it, view).isAppearanceLightStatusBars = !palette.dark }
        }
        var shown by remember { mutableStateOf<Shown>(Shown.Loading) }
        var attempt by remember { mutableIntStateOf(0) }
        var copy by remember { mutableStateOf<File?>(null) }
        var copying by remember { mutableStateOf(false) }
        var note by remember { mutableStateOf<String?>(null) }

        /** Copy the file here if it is not yet, then hand it on. */
        suspend fun handOver(intent: (Context, File) -> Intent) {
            if (copying) return
            copying = true
            note = null
            try {
                val file = copy ?: files.fetch(link.path).also { copy = it }
                context.startActivity(intent(context, file))
            } catch (e: CancellationException) {
                throw e
            } catch (_: ActivityNotFoundException) {
                note = "No app on this phone opens ${if (link.extension.isEmpty()) "this file" else ".${link.extension} files"}. You can still share it."
            } catch (e: Exception) {
                note = problem(link, e).text
            } finally {
                copying = false
            }
        }

        LaunchedEffect(attempt) {
            shown = Shown.Loading
            shown = if (link.isForeign) Shown.Foreign else try {
                firstLines(link, files)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                when ((e as? RemoteException)?.code) {
                    "workspace-file/not-text", "workspace-file/too-large" -> Shown.Foreign
                    "workspace-file/not-regular-file" -> try {
                        Shown.Folder(files.folder(link.path))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // A link to a file is neither text nor a folder to the host, but its bytes can be read.
                        if ((e as? RemoteException)?.code == "workspace-file/not-directory") Shown.Foreign else problem(link, e)
                    }
                    else -> problem(link, e)
                }
            }
            if (shown == Shown.Foreign) handOver(::viewing)
        }

        Column(Modifier.fillMaxSize().background(Ink.Bg).systemBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                BarButton(Icons.Rounded.Close, "Close the file", onClick = onClose)
                Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                    Text(link.name.ifEmpty { "/" }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                    Text(link.folder, color = Ink.Muted, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.StartEllipsis)
                }
                if (shown !is Shown.Folder && shown !is Shown.Problem) {
                    if (copying && shown != Shown.Foreign) Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Ink.Muted, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    }
                    BarButton(Icons.AutoMirrored.Rounded.OpenInNew, "Open in another app") { scope.launch { handOver(::viewing) } }
                    BarButton(Icons.Rounded.Share, "Share the file") { scope.launch { handOver(::sharing) } }
                }
            }
            note?.takeIf { shown != Shown.Foreign }?.let { Text(it, color = Ink.Danger, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                when (val now = shown) {
                    Shown.Loading -> CircularProgressIndicator(color = Ink.Muted, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
                    is Shown.Lines ->
                        if (link.extension == "md" && link.lines == null && now.eof) Page(link, now.lines, loadImage, onOpen)
                        else Lines(link, now, onMore = {
                            try {
                                val page = files.page(link.path, now.lines.size + 1)
                                shown = Shown.Lines(now.lines + page.split(), page.eof)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                note = problem(link, e).text
                                // What is loaded stays; the rest is not asked for again.
                                shown = now.copy(eof = true)
                            }
                        })
                    is Shown.Folder -> Entries(link, now.page, onOpen)
                    Shown.Foreign -> Column(Modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (copying) CircularProgressIndicator(color = Ink.Muted, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
                        Text(
                            if (copying) "Copying ${link.name} to the phone…" else note ?: "${link.name} opened in another app.",
                            color = Ink.Muted,
                            textAlign = TextAlign.Center,
                        )
                    }
                    is Shown.Problem -> Column(Modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(now.text, color = Ink.Muted, textAlign = TextAlign.Center)
                        Text("Try again", color = Ink.Accent, modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { attempt++ }.padding(12.dp))
                    }
                }
            }
        }
    }
}

private fun TextPage.split(): List<String> = if (lines == 0) emptyList() else text.split('\n')

/** The text from its start through the page that holds the lines the link points at. */
private suspend fun firstLines(link: FileLink, files: Files): Shown.Lines {
    val lines = ArrayList<String>()
    while (true) {
        val page = files.page(link.path, lines.size + 1)
        lines += page.split()
        if (page.eof || page.lines == 0 || lines.size >= (link.lines?.last ?: 1).coerceAtMost(MAX_JUMP)) return Shown.Lines(lines, page.eof || page.lines == 0)
    }
}

@Composable
private fun BarButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = Ink.Text, modifier = Modifier.size(20.dp))
    }
}

/** A text file line by line, wrapped to the screen. Code gets line numbers; the linked lines are marked. */
@Composable
private fun Lines(link: FileLink, shown: Shown.Lines, onMore: suspend () -> Unit) {
    val marked = link.lines ?: IntRange.EMPTY
    val numbered = link.extension !in setOf("txt", "md", "")
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (marked.first - 4).coerceIn(0, shown.lines.lastIndex.coerceAtLeast(0)).takeIf { link.lines != null } ?: 0)
    val gutter = (shown.lines.size.toString().length * 8 + 8).dp
    val column = with(LocalDensity.current) { 7.8.sp.toDp() }
    if (shown.lines.isEmpty()) return Text("This file is empty.", color = Ink.Muted)
    SelectionContainer {
        LazyColumn(state = list, contentPadding = PaddingValues(vertical = 8.dp), modifier = Modifier.fillMaxSize()) {
            itemsIndexed(shown.lines) { index, line ->
                Row(
                    Modifier.fillMaxWidth().background(if (index + 1 in marked) Ink.Accent.copy(alpha = 0.16f) else Ink.Bg).padding(start = if (numbered) 8.dp else 16.dp, end = 16.dp),
                ) {
                    if (numbered) DisableSelection {
                        Text("${index + 1}", color = Ink.Faint, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 19.sp, textAlign = TextAlign.End, modifier = Modifier.width(gutter).padding(end = 10.dp))
                    }
                    val text = if (line.length > MAX_LINE) line.take(MAX_LINE) + "…" else line
                    // Indented as a block, so the rest of a wrapped line stays under its start.
                    if (numbered) Text(text.trimStart(), fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(start = column * indentOf(text)))
                    else Text(text, style = MaterialTheme.typography.bodyLarge)
                }
            }
            if (!shown.eof) item(key = "more") {
                LaunchedEffect(shown.lines.size) { onMore() }
                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Ink.Muted, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

/** How many columns a line of code starts in, a tab being two; deep nesting stops short of the far edge. */
private fun indentOf(line: String): Int = line.takeWhile { it == ' ' || it == '\t' }.sumOf { if (it == '\t') 2L else 1L }.coerceAtMost(20).toInt()

/** A markdown file laid out like a reply; its own links and pictures are relative to its folder. */
@Composable
private fun Page(link: FileLink, lines: List<String>, loadImage: ImageLoader, onOpen: (FileLink) -> Unit) {
    val source = remember(lines) { lines.joinToString("\n") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp)) {
        MarkdownText(source, Modifier.fillMaxWidth(), base = link.folder, onFile = onOpen) { image ->
            ReplyImage(AttachmentLabel(image.alt, image = true, id = "${link.path} ${image.path}", path = image.path), loadImage) { onOpen(FileLink(image.path)) }
        }
    }
}

/** What a folder holds: folders first, each row opens. */
@Composable
private fun Entries(link: FileLink, page: FolderPage, onOpen: (FileLink) -> Unit) {
    val context = LocalContext.current
    val entries = remember(page) { page.entries.sortedWith(compareBy({ it.type != "directory" }, { it.name.lowercase() })) }
    if (entries.isEmpty()) return Text("This folder is empty.", color = Ink.Muted)
    LazyColumn(contentPadding = PaddingValues(vertical = 4.dp), modifier = Modifier.fillMaxSize()) {
        items(entries, key = { it.name }) { entry ->
            Row(
                Modifier.fillMaxWidth().clickable { onOpen(FileLink("${link.path.trimEnd('/')}/${entry.name}")) }.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(if (entry.type == "directory") Icons.Rounded.Folder else Icons.AutoMirrored.Rounded.InsertDriveFile, null, tint = Ink.Muted, modifier = Modifier.size(20.dp))
                Text(entry.name, maxLines = 1, overflow = TextOverflow.MiddleEllipsis, modifier = Modifier.weight(1f))
                entry.size?.let { Text(Formatter.formatShortFileSize(context, it), color = Ink.Faint, style = MaterialTheme.typography.labelMedium) }
            }
        }
        if (page.truncated) item { Text("Your computer sent only the first ${page.entries.size}.", color = Ink.Muted, modifier = Modifier.padding(16.dp)) }
    }
}

private fun mimeOf(file: File): String =
    MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "application/octet-stream"

private fun uriOf(context: Context, file: File) = FileProvider.getUriForFile(context, "${context.packageName}.files", file)

private fun viewing(context: Context, file: File): Intent =
    Intent(Intent.ACTION_VIEW).setDataAndType(uriOf(context, file), mimeOf(file)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

private fun sharing(context: Context, file: File): Intent {
    val send = Intent(Intent.ACTION_SEND).setType(mimeOf(file)).putExtra(Intent.EXTRA_STREAM, uriOf(context, file)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    // The chooser hands the permission on only for what its own intent carries.
    send.clipData = android.content.ClipData.newRawUri(null, uriOf(context, file))
    return Intent.createChooser(send, file.name)
}

/** A longer line is cut: a minified file is one line no text layout survives. */
private const val MAX_LINE = 4000

/** How far into a file a link jumps; past it the file opens at its start and loads on. */
private const val MAX_JUMP = 20_000
