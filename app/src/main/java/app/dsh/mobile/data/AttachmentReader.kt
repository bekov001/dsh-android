package app.dsh.mobile.data

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import java.io.ByteArrayOutputStream
import java.io.IOException

/** Turns what the picker, the clipboard or the keyboard hands over into [Attachment]s. */
object AttachmentReader {
    /** Longest image side sent as is; larger photos are scaled down to it. */
    private const val MAX_SIDE = 2048

    /**
     * Read one content URI fully into memory.
     * @throws IOException with a message for the user when it cannot be attached.
     */
    fun read(context: Context, uri: Uri): Attachment {
        val resolver = context.contentResolver
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "file"
        var size = -1L
        runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    cursor.getString(0)?.takeIf(String::isNotBlank)?.let { name = it }
                    if (!cursor.isNull(1)) size = cursor.getLong(1)
                }
            }
        }
        if (size > Attachment.MAX_BYTES) throw IOException("$name is larger than ${Attachment.MAX_BYTES / (1024 * 1024)} MB.")
        val type = resolver.getType(uri)
            ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase())
            ?: "application/octet-stream"
        val bytes = try {
            resolver.openInputStream(uri)?.use { it.readBytes() }
        } catch (e: Exception) {
            throw IOException("Can't read $name.", e)
        } ?: throw IOException("Can't read $name.")
        if (bytes.size > Attachment.MAX_BYTES) throw IOException("$name is larger than ${Attachment.MAX_BYTES / (1024 * 1024)} MB.")
        return if (type.startsWith("image/")) image(name, type, bytes) else Attachment(name, type, bytes)
    }

    /**
     * Keep an image the host accepts and that is not oversized; re-encode
     * anything else (HEIC, BMP, a 50 MP photo) as a JPEG of at most [MAX_SIDE].
     * An animated GIF is never re-encoded: that would drop its frames.
     */
    private fun image(name: String, type: String, bytes: ByteArray): Attachment {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        val accepted = type in Attachment.IMAGE_TYPES
        if (longest <= 0) return Attachment(name, if (accepted) type else "application/octet-stream", bytes)
        if (accepted && (longest <= MAX_SIDE || type == "image/gif")) return Attachment(name, type, bytes)

        var sample = 1
        while (longest / (sample * 2) >= MAX_SIDE) sample *= 2
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: throw IOException("Can't read $name as an image.")
        val scale = MAX_SIDE.toFloat() / maxOf(decoded.width, decoded.height)
        val fitted = if (scale < 1f) Bitmap.createScaledBitmap(decoded, (decoded.width * scale).toInt().coerceAtLeast(1), (decoded.height * scale).toInt().coerceAtLeast(1), true) else decoded
        val out = ByteArrayOutputStream()
        fitted.compress(Bitmap.CompressFormat.JPEG, 90, out)
        return Attachment(name.substringBeforeLast('.', name) + ".jpg", "image/jpeg", out.toByteArray())
    }

    /** What the system clipboard holds, split into attachable items and plain text. */
    class Pasted(val uris: List<Uri>, val text: String)

    fun clipboard(context: Context): Pasted {
        val clip: ClipData = (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip ?: return Pasted(emptyList(), "")
        val uris = ArrayList<Uri>()
        val text = StringBuilder()
        for (index in 0 until clip.itemCount) {
            val item = clip.getItemAt(index)
            item.uri?.let(uris::add) ?: item.text?.let { if (text.isNotEmpty()) text.append('\n'); text.append(it) }
        }
        return Pasted(uris, text.toString())
    }
}
