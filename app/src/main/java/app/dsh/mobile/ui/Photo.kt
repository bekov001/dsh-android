package app.dsh.mobile.ui

import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import app.dsh.mobile.data.AttachmentLabel
import app.dsh.mobile.data.AttachmentReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/** Fetches an image's bytes from the host; null when it can't give them. */
typealias ImageLoader = suspend (AttachmentLabel) -> ByteArray?

/** Decoded thumbnails, so a photo scrolled back into view shows at once. */
private val thumbnails = object : LruCache<Any, ImageBitmap>((Runtime.getRuntime().maxMemory() / 8).toInt()) {
    override fun sizeOf(key: Any, value: ImageBitmap) = value.width * value.height * 4
}

/** The bytes held on this phone win over the id, so a photo keeps its thumbnail once the host stores it. */
private val AttachmentLabel.cacheKey: Any? get() = local ?: id

private suspend fun AttachmentLabel.decode(load: ImageLoader, maxSide: Int): ImageBitmap? {
    val bytes = local?.bytes ?: load(this) ?: return null
    return withContext(Dispatchers.Default) {
        try {
            AttachmentReader.decode(bytes, maxSide).asImageBitmap()
        } catch (_: IOException) {
            null
        }
    }
}

/** A square, cropped photo. */
@Composable
fun PhotoThumbnail(file: AttachmentLabel, size: Dp, load: ImageLoader, onOpen: () -> Unit) =
    Thumbnail(file, Modifier.size(size), ContentScale.Crop, load, onOpen)

/** An image inside a reply: the whole picture, as wide as the text. */
@Composable
fun ReplyImage(file: AttachmentLabel, load: ImageLoader, onOpen: () -> Unit) =
    Thumbnail(file, Modifier.fillMaxWidth().height(220.dp), ContentScale.Fit, load, onOpen)

/** [modifier] fixes the size, so the chat does not jump when the image arrives. */
@Composable
private fun Thumbnail(file: AttachmentLabel, modifier: Modifier, scale: ContentScale, load: ImageLoader, onOpen: () -> Unit) {
    val key = file.cacheKey
    var image by remember(key) { mutableStateOf(key?.let(thumbnails::get)) }
    LaunchedEffect(key) {
        if (image == null && key != null) image = file.decode(load, THUMBNAIL_SIDE)?.also { thumbnails.put(key, it) }
    }
    Box(
        modifier.clip(RoundedCornerShape(16.dp)).background(Ink.Raised).clickable(onClickLabel = "Open photo", onClick = onOpen),
        contentAlignment = Alignment.Center,
    ) {
        image?.let { Image(it, file.name, Modifier.fillMaxSize(), contentScale = scale) }
            ?: Icon(Icons.Rounded.Image, file.name, tint = Ink.Faint, modifier = Modifier.size(24.dp))
    }
}

/** One photo over the whole screen: pinch or double tap to zoom, drag to move. */
@Composable
fun PhotoViewer(file: AttachmentLabel, load: ImageLoader, onClose: () -> Unit) {
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        // The backdrop is black in both themes, so the status bar needs light icons.
        val view = LocalView.current
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.let { WindowCompat.getInsetsController(it, view).isAppearanceLightStatusBars = false }
        }
        // The thumbnail stands in until the full image is decoded.
        var image by remember { mutableStateOf(file.cacheKey?.let(thumbnails::get)) }
        var loading by remember { mutableStateOf(true) }
        LaunchedEffect(Unit) {
            file.decode(load, FULL_SIDE)?.let { image = it }
            loading = false
        }
        var scale by remember { mutableFloatStateOf(1f) }
        var offset by remember { mutableStateOf(Offset.Zero) }
        /** Zoom to [next] keeping the point under [at] in place, and keep the photo on screen. */
        fun zoom(box: Size, next: Float, at: Offset, pan: Offset = Offset.Zero) {
            val from = at - box.center
            val moved = from - (from - offset) * (next / scale) + pan
            val limit = box * ((next - 1) / 2)
            offset = Offset(moved.x.coerceIn(-limit.width, limit.width), moved.y.coerceIn(-limit.height, limit.height))
            scale = next
        }
        Box(
            Modifier.fillMaxSize().background(Color.Black)
                .pointerInput(Unit) { detectTapGestures(onDoubleTap = { zoom(size.toSize(), if (scale > 1f) 1f else 2.5f, it) }) }
                .pointerInput(Unit) { detectTransformGestures { at, pan, by, _ -> zoom(size.toSize(), (scale * by).coerceIn(1f, 6f), at, pan) } },
            contentAlignment = Alignment.Center,
        ) {
            val shown = image
            when {
                shown != null -> Image(
                    shown, file.name,
                    Modifier.fillMaxSize().graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    },
                    contentScale = ContentScale.Fit,
                )
                loading -> CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
                else -> Text("Can't load this photo.", color = Color.White)
            }
            Box(
                Modifier.align(Alignment.TopStart).systemBarsPadding().padding(8.dp).size(44.dp).clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.5f)).clickable(onClickLabel = "Close photo", onClick = onClose),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Close, "Close photo", tint = Color.White, modifier = Modifier.size(22.dp)) }
        }
    }
}

private const val THUMBNAIL_SIDE = 900
private const val FULL_SIDE = 2048
