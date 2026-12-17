package app.dsh.mobile.data

private val MATH = Regex("\\$\\$(.+?)\\$\\$|\\\\[\\[(](.+?)\\\\[\\])]|(?<![\\\\\\w$])\\$(?![\\s$])((?:\\\\.|[^$\\\\\\n])+?)(?<![\\s\\\\])\\$(?![\\w$])")

/** Markdown as one line of plain text, for notifications and the home list. */
fun plainText(markdown: String): String = markdown
    .replace(MATH) { match -> texPlain(match.groupValues.drop(1).first { it.isNotEmpty() }) }
    .replace(Regex("(?m)^[ \\t]*\\|?[ \\t]*:?-+:?[ \\t]*(\\|[ \\t]*:?-+:?[ \\t]*)+\\|?[ \\t]*$"), "")
    .replace(Regex("(?m)^[ \\t]*\\|(.*?)\\|?[ \\t]*$")) { row -> row.groupValues[1].split('|').joinToString(" · ") { it.trim() } }
    .replace(Regex("(?m)^\\s{0,3}(#{1,6}|>|[-*+]|\\d+[.)])\\s+"), "")
    .replace(Regex("\\*\\*|__|`"), "")
    .replace(Regex("!?\\[([^\\]]+)]\\((?:<[^>]*>)?[^)]*\\)"), "$1")
    .replace(Regex("\\\\([\\\\`*_{}\\[\\]()#+\\-.!$|~<>])"), "$1")
    .replace(Regex("\\s+"), " ")
    .trim()

/** The home-list line for a message: its first non-blank line as plain text. */
fun previewOf(text: String): String =
    plainText(text.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()).take(120)
