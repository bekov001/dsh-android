package app.dsh.mobile.data

/** Markdown as one line of plain text, for notifications and the home list. */
fun plainText(markdown: String): String = markdown
    .replace(Regex("(?m)^\\s{0,3}(#{1,6}|>|[-*+]|\\d+[.)])\\s+"), "")
    .replace(Regex("\\*\\*|__|`"), "")
    .replace(Regex("\\[([^\\]]+)]\\([^)]*\\)"), "$1")
    .replace(Regex("\\s+"), " ")
    .trim()

/** The home-list line for a message: its first non-blank line as plain text. */
fun previewOf(text: String): String =
    plainText(text.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()).take(120)
