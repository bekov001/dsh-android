package app.dsh.mobile.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer

/** Turns a content URI from a picker, a paste or the keyboard into an [Attachment]. */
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
     * Decode an image, scaled down to at most [maxSide]. ImageDecoder applies
     * the EXIF rotation, which a re-encoded JPEG does not carry.
     */
    fun decode(bytes: ByteArray, maxSide: Int): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val scale = maxSide.toFloat() / maxOf(info.size.width, info.size.height)
            if (scale < 1f) decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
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

        val fitted = try {
            decode(bytes, MAX_SIDE)
        } catch (e: IOException) {
            throw IOException("Can't read $name as an image.", e)
        }
        val out = ByteArrayOutputStream()
        fitted.compress(Bitmap.CompressFormat.JPEG, 90, out)
        return Attachment(name.substringBeforeLast('.', name) + ".jpg", "image/jpeg", out.toByteArray())
    }
}
