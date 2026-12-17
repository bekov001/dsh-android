package app.dsh.mobile.data

import kotlinx.serialization.Serializable
import java.net.URLDecoder

/** A file or folder on the computer that a reply links to, with the [lines] it points at, if any. */
data class FileLink(val path: String, val lines: IntRange? = null) {
    val name: String get() = path.substringAfterLast('/')
    val extension: String get() = name.substringAfterLast('.', "").lowercase()
    val folder: String get() = path.substringBeforeLast('/').ifEmpty { "/" }
}

/** One page of a text file, from the 1-based line [offset]. [lines] tells an empty line from no line at all. */
@Serializable
data class TextPage(val offset: Int, val text: String, val lines: Int, val eof: Boolean)

/** What a folder holds, cut short by the computer when [truncated]. */
@Serializable
data class FolderPage(val entries: List<Entry>, val truncated: Boolean = false) {
    /** [type] is `file`, `directory` or `other`. */
    @Serializable
    data class Entry(val name: String, val type: String, val size: Long? = null)
}

/** A URL scheme such as `https:` or `data:`. */
private val SCHEME = Regex("^[A-Za-z][A-Za-z0-9+.-]*:")

/** The lines a link points at: `#L54`, `#L54-L60`, `:54`, `:54-60`, or an editor's `:54:3`. */
private val LINES = Regex("(?:#L(\\d{1,7})(?:-L?(\\d{1,7}))?|:(\\d{1,7})(?:-(\\d{1,7})|:\\d{1,7})?)$")

/** The home folder a session's folder lies in. */
private val HOME = Regex("^(?:/Users/[^/]+|/home/[^/]+|/root)(?=/|$)")

/**
 * The file a link or an image names on the computer, else null. A relative
 * path is resolved against [base], the folder the session runs in, and `~`
 * against the home folder [base] lies in; without one such a path stays text.
 */
internal fun localPath(target: String, base: String?): String? {
    val decoded = target.removePrefix("file://").let { path ->
        if ('%' !in path) path
        else runCatching { URLDecoder.decode(path.replace("+", "%2B"), "UTF-8") }.getOrDefault(path)
    }
    if (decoded.startsWith("//")) return null
    if (decoded.startsWith("/")) return normalized(decoded)
    if (target.startsWith("file:") || base.isNullOrBlank() || !base.startsWith("/")) return null
    if (decoded.startsWith("~/")) return HOME.find(base)?.let { normalized(it.value + decoded.drop(1)) }
    if (decoded.isBlank() || decoded.startsWith("#") || decoded.startsWith("~") || SCHEME.containsMatchIn(decoded)) return null
    return normalized("$base/$decoded")
}

/** The path without empty, `.` and `..` parts. */
private fun normalized(path: String): String {
    val parts = mutableListOf<String>()
    for (part in path.split('/')) when (part) {
        "", "." -> Unit
        ".." -> parts.removeLastOrNull()
        else -> parts += part
    }
    return parts.joinToString("/", prefix = "/")
}

/** The file a link's [target] names, with the lines it points at; null when it names none. */
internal fun fileLink(target: String, base: String?): FileLink? {
    val mark = LINES.find(target)
    val path = localPath(if (mark == null) target else target.substring(0, mark.range.first), base) ?: return null
    val numbers = mark?.groupValues?.drop(1)?.mapNotNull(String::toIntOrNull).orEmpty()
    val first = numbers.firstOrNull()?.coerceAtLeast(1) ?: return FileLink(path)
    return FileLink(path, first..(numbers.getOrNull(1) ?: first).coerceAtLeast(first))
}
