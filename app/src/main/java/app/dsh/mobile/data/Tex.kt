package app.dsh.mobile.data

/**
 * A piece of typeset TeX: its text and how it is set. [scripts] lists the
 * nested `^` and `_` it sits in, outermost first.
 */
data class TexRun(
    val text: String,
    val italic: Boolean = false,
    val bold: Boolean = false,
    val scripts: String = "",
)

/**
 * TeX math as text runs: commands become Unicode symbols, `^` and `_` become
 * script runs, `\frac{a}{b}` becomes `a/b`. Spacing follows TeX, not the
 * source: spaces around relations and binary operators, a thin space after
 * functions. All of it is non-breaking, so an inline formula wraps as one
 * word. Stacked layouts (matrices, tall fractions) come out on one line.
 */
fun texRuns(tex: String): List<TexRun> = TexReader(tex.trim()).read().merged().trimmed()

/** TeX math as plain text, for previews and notifications. */
fun texPlain(tex: String): String =
    texRuns(tex).joinToString("") { it.text }.replace(Regex("[   ]"), " ")

private const val SPACE = " "
private const val THIN = " "

/** TeX's atom classes, as far as spacing needs them. */
private enum class Atom { None, Ord, Op, Bin, Rel, Open, Punct }

private fun List<TexRun>.merged(): List<TexRun> {
    val out = ArrayList<TexRun>(size)
    for (run in this) {
        val last = out.lastOrNull()
        if (last != null && last.copy(text = "") == run.copy(text = "")) {
            out[out.lastIndex] = last.copy(text = last.text + run.text)
        } else if (run.text.isNotEmpty()) {
            out += run
        }
    }
    return out
}

private class TexReader(
    private val src: String,
    private val scripts: String = "",
    private val bold: Boolean = false,
    private val upright: Boolean = false,
) {
    private val runs = mutableListOf<TexRun>()
    private var i = 0
    private var last = Atom.None
    private var thinNext = false

    fun read(): List<TexRun> {
        while (i < src.length) atom()
        return runs
    }

    private fun emit(text: String, italic: Boolean = false) {
        runs += TexRun(text, italic && !upright && !bold, bold, scripts)
    }

    /** Set an atom with the space its class calls for before it. */
    private fun put(text: String, kind: Atom, italic: Boolean = false) {
        when (kind) {
            Atom.Bin -> if (last == Atom.Ord) emit(SPACE + text + SPACE) else emit(text)
            Atom.Rel -> emit(SPACE + text + SPACE)
            else -> {
                if (thinNext && (kind == Atom.Ord || kind == Atom.Op)) emit(THIN)
                emit(text, italic)
            }
        }
        thinNext = kind == Atom.Op || (kind == Atom.Punct && text == ",")
        // A unary minus binds to what follows, like an opening bracket.
        last = if (kind == Atom.Bin && last != Atom.Ord) Atom.Open else kind
    }

    /** Set whatever [body] emits as one ordinary atom. */
    private inline fun ord(body: () -> Unit) {
        if (thinNext) emit(THIN)
        body()
        thinNext = false
        last = Atom.Ord
    }

    private fun nested(
        source: String,
        scripts: String = this.scripts,
        bold: Boolean = this.bold,
        upright: Boolean = this.upright,
    ) = TexReader(source, scripts, bold, upright).read()

    private fun atom() {
        val c = src[i]
        when {
            c == '\\' -> command()
            c == '{' -> {
                val inner = group()
                ord { runs += nested(inner) }
            }
            // Scripts attach to the atom before them and leave its class as is.
            c == '^' || c == '_' -> {
                i++
                runs += nested(arg(), scripts = scripts + c)
            }
            c.isWhitespace() -> i++
            else -> {
                i++
                when (c) {
                    '}' -> Unit
                    '&', '~' -> emit(SPACE)
                    '-' -> put("−", Atom.Bin)
                    '+' -> put("+", Atom.Bin)
                    '*' -> put("∗", Atom.Bin)
                    '=', '<', '>', ':' -> put(c.toString(), Atom.Rel)
                    ',' -> {
                        // 1,000 stays a number; a, b gets its thin space.
                        val number = runs.lastOrNull()?.text?.lastOrNull()?.isDigit() == true &&
                            src.getOrNull(i)?.isDigit() == true
                        put(",", if (number) Atom.Ord else Atom.Punct)
                    }
                    ';' -> put(";", Atom.Punct)
                    '(', '[' -> put(c.toString(), Atom.Open)
                    '\'' -> put("′", Atom.Ord)
                    in 'a'..'z', in 'A'..'Z' -> put(c.toString(), Atom.Ord, italic = true)
                    else -> put(c.toString(), Atom.Ord)
                }
            }
        }
    }

    /** The inside of the `{...}` group at [i], moving past its closing brace. */
    private fun group(): String {
        val start = ++i
        var depth = 1
        while (i < src.length) {
            when (src[i]) {
                '\\' -> i++
                '{' -> depth++
                '}' -> if (--depth == 0) return src.substring(start, i++)
            }
            i++
        }
        return src.substring(start, src.length.coerceAtLeast(start))
    }

    /** One argument: a group, a command, or a single character. */
    private fun arg(): String {
        while (i < src.length && src[i].isWhitespace()) i++
        if (i >= src.length) return ""
        return when (src[i]) {
            '{' -> group()
            '\\' -> {
                val start = i++
                if (i < src.length && src[i].isLetter()) {
                    while (i < src.length && src[i].isLetter()) i++
                } else {
                    i++
                }
                src.substring(start, i.coerceAtMost(src.length))
            }
            else -> src.substring(i, ++i)
        }
    }

    private fun command() {
        i++
        if (i >= src.length) return put("\\", Atom.Ord)
        val c = src[i]
        if (!c.isLetter()) {
            i++
            return when (c) {
                ',', ':', '>', ';' -> emit(THIN)
                ' ' -> emit(SPACE)
                '!' -> Unit
                '\\' -> {
                    emit("\n")
                    last = Atom.None
                    thinNext = false
                }
                '|' -> put("‖", Atom.Ord)
                '{' -> put("{", Atom.Open)
                else -> put(c.toString(), Atom.Ord)
            }
        }
        val start = i
        while (i < src.length && src[i].isLetter()) i++
        when (val name = src.substring(start, i)) {
            in SYMBOLS -> put(SYMBOLS.getValue(name), atomOf(name), italic = name in GREEK_ITALIC)
            in FUNCTIONS -> put(name, Atom.Op)
            "text", "textrm", "textup", "textnormal", "mbox", "hbox" -> {
                val text = arg().replace(Regex("\\\\([%$#&_{} ])"), "$1")
                ord { emit(text) }
            }
            "mathrm", "operatorname", "mathsf", "mathtt" -> {
                val inner = nested(arg(), upright = true)
                if (name == "operatorname") put(inner.joinToString("") { it.text }, Atom.Op) else ord { runs += inner }
            }
            "mathbf", "textbf", "boldsymbol", "bm", "pmb" -> {
                val inner = nested(arg(), bold = true)
                ord { runs += inner }
            }
            "mathit", "textit", "emph", "mathcal", "mathscr", "mathfrak", "underline", "boxed", "displaystyle" -> {
                val inner = nested(arg())
                ord { runs += inner }
            }
            "mathbb" -> {
                val letters = arg().map { BLACKBOARD[it] ?: it }.joinToString("")
                ord { emit(letters) }
            }
            "frac", "dfrac", "tfrac", "cfrac" -> {
                val numerator = nested(arg())
                val denominator = nested(arg())
                ord {
                    wrapped(numerator)
                    emit("/")
                    wrapped(denominator)
                }
            }
            "binom", "dbinom", "tbinom" -> {
                val n = nested(arg())
                val k = nested(arg())
                ord {
                    emit("C(")
                    runs += n
                    emit("," + THIN)
                    runs += k
                    emit(")")
                }
            }
            "sqrt" -> {
                val index = if (src.getOrNull(i) == '[') {
                    val end = src.indexOf(']', i).takeIf { it >= 0 } ?: src.length
                    nested(src.substring(i + 1, end), scripts = scripts + '^').also { i = (end + 1).coerceAtMost(src.length) }
                } else {
                    emptyList()
                }
                val radicand = nested(arg())
                ord {
                    runs += index
                    emit("√")
                    wrapped(radicand)
                }
            }
            in ACCENTS -> {
                val inner = nested(arg())
                ord { accent(inner, ACCENTS.getValue(name), each = name == "bar" || name == "overline") }
            }
            "not" -> {
                val negated = nested(arg()).joinToString("") { it.text }.trim()
                put(negated + "̸", Atom.Rel)
            }
            "pmod" -> {
                val inner = nested(arg())
                ord {
                    emit("$SPACE(mod$SPACE")
                    runs += inner
                    emit(")")
                }
            }
            "bmod", "mod" -> put("mod", Atom.Bin)
            "quad" -> emit(" ")
            "qquad" -> emit("  ")
            "left", "right", "middle", "big", "Big", "bigg", "Bigg", "bigl", "bigr", "Bigl", "Bigr", "biggl", "biggr" -> {
                while (i < src.length && src[i].isWhitespace()) i++
                if (src.getOrNull(i) == '.') i++ else if (i < src.length) atom()
            }
            "begin", "end", "label", "color", "phantom", "hphantom", "vphantom" -> arg()
            "textcolor" -> {
                arg()
                val inner = nested(arg())
                ord { runs += inner }
            }
            "tag" -> {
                val inner = nested(arg())
                emit(" (")
                runs += inner
                emit(")")
            }
            in SILENT -> Unit
            else -> put(name, Atom.Ord)
        }
    }

    /** A fraction part: parenthesised when it is more than one symbol. */
    private fun wrapped(part: List<TexRun>) {
        val text = part.joinToString("") { it.text }.trim()
        val simple = text.length <= 1 || text.all { it.isLetterOrDigit() || it == '.' || it == ',' }
        if (!simple) emit("(")
        runs += part.trimmed()
        if (!simple) emit(")")
    }

    private fun accent(part: List<TexRun>, mark: Char, each: Boolean) {
        val trimmed = part.trimmed()
        runs += if (each) {
            trimmed.map { run -> run.copy(text = run.text.map { "$it$mark" }.joinToString("")) }
        } else {
            trimmed.mapIndexed { n, run -> if (n == trimmed.lastIndex) run.copy(text = run.text + mark) else run }
        }
    }
}

private fun atomOf(name: String): Atom = when (name) {
    in BINARY -> Atom.Bin
    in RELATIONS -> Atom.Rel
    in BIG_OPERATORS -> Atom.Op
    in OPENING -> Atom.Open
    "colon" -> Atom.Punct
    else -> Atom.Ord
}

private val BINARY = setOf(
    "times", "cdot", "div", "pm", "mp", "odot", "otimes", "oplus", "ominus", "circ", "bullet", "ast", "star",
    "setminus", "cup", "cap", "wedge", "land", "vee", "lor", "sqcup", "sqcap", "dagger",
)

private val RELATIONS = setOf(
    "le", "leq", "leqslant", "ge", "geq", "geqslant", "ne", "neq", "approx", "sim", "simeq", "cong", "equiv",
    "propto", "ll", "gg", "lt", "gt", "in", "notin", "ni", "subset", "subseteq", "supset", "supseteq", "perp",
    "parallel", "mid", "models", "vdash", "coloneqq", "triangleq", "doteq", "to", "rightarrow", "leftarrow",
    "gets", "leftrightarrow", "Rightarrow", "Leftarrow", "Leftrightarrow", "implies", "impliedby", "iff",
    "mapsto", "longrightarrow", "longleftarrow", "longmapsto", "uparrow", "downarrow", "nearrow", "searrow",
    "hookrightarrow", "rightleftharpoons",
)

private val BIG_OPERATORS = setOf(
    "sum", "prod", "coprod", "int", "iint", "iiint", "oint", "bigcup", "bigcap", "bigoplus", "bigotimes",
)

private val OPENING = setOf("langle", "lceil", "lfloor", "lbrace")

private fun List<TexRun>.trimmed(): List<TexRun> = mapIndexedNotNull { n, run ->
    var text = run.text
    if (n == 0) text = text.trimStart()
    if (n == lastIndex) text = text.trimEnd()
    if (text.isEmpty()) null else run.copy(text = text)
}

private val GREEK = mapOf(
    "alpha" to "α", "beta" to "β", "gamma" to "γ", "delta" to "δ", "epsilon" to "ε", "varepsilon" to "ε",
    "zeta" to "ζ", "eta" to "η", "theta" to "θ", "vartheta" to "ϑ", "iota" to "ι", "kappa" to "κ",
    "lambda" to "λ", "mu" to "μ", "nu" to "ν", "xi" to "ξ", "omicron" to "ο", "pi" to "π", "varpi" to "ϖ",
    "rho" to "ρ", "varrho" to "ϱ", "sigma" to "σ", "varsigma" to "ς", "tau" to "τ", "upsilon" to "υ",
    "phi" to "φ", "varphi" to "φ", "chi" to "χ", "psi" to "ψ", "omega" to "ω",
    "Gamma" to "Γ", "Delta" to "Δ", "Theta" to "Θ", "Lambda" to "Λ", "Xi" to "Ξ", "Pi" to "Π",
    "Sigma" to "Σ", "Upsilon" to "Υ", "Phi" to "Φ", "Psi" to "Ψ", "Omega" to "Ω",
)

private val GREEK_ITALIC = GREEK.keys.filter { it.first().isLowerCase() }.toSet()

private val SYMBOLS: Map<String, String> = GREEK + mapOf(
    // binary operators
    "times" to "×", "cdot" to "·", "div" to "÷", "pm" to "±", "mp" to "∓", "odot" to "⊙", "otimes" to "⊗",
    "oplus" to "⊕", "ominus" to "⊖", "circ" to "∘", "bullet" to "•", "ast" to "∗", "star" to "⋆",
    "setminus" to "∖", "cup" to "∪", "cap" to "∩", "wedge" to "∧", "land" to "∧", "vee" to "∨", "lor" to "∨",
    "sqcup" to "⊔", "sqcap" to "⊓", "dagger" to "†",
    // relations and arrows
    "le" to "≤", "leq" to "≤", "leqslant" to "⩽", "ge" to "≥", "geq" to "≥", "geqslant" to "⩾",
    "ne" to "≠", "neq" to "≠", "approx" to "≈", "sim" to "∼", "simeq" to "≃", "cong" to "≅",
    "equiv" to "≡", "propto" to "∝", "ll" to "≪", "gg" to "≫", "lt" to "<", "gt" to ">",
    "in" to "∈", "notin" to "∉", "ni" to "∋", "subset" to "⊂", "subseteq" to "⊆", "supset" to "⊃",
    "supseteq" to "⊇", "perp" to "⊥", "parallel" to "∥", "mid" to "∣", "models" to "⊨", "vdash" to "⊢",
    "coloneqq" to "≔", "triangleq" to "≜", "doteq" to "≐",
    "to" to "→", "rightarrow" to "→", "leftarrow" to "←", "gets" to "←", "leftrightarrow" to "↔",
    "Rightarrow" to "⇒", "Leftarrow" to "⇐", "Leftrightarrow" to "⇔", "implies" to "⟹", "impliedby" to "⟸",
    "iff" to "⟺", "mapsto" to "↦", "longrightarrow" to "⟶", "longleftarrow" to "⟵", "longmapsto" to "⟼",
    "uparrow" to "↑", "downarrow" to "↓", "nearrow" to "↗", "searrow" to "↘", "hookrightarrow" to "↪",
    "rightleftharpoons" to "⇌",
    // ordinary symbols
    "infty" to "∞", "partial" to "∂", "nabla" to "∇", "forall" to "∀", "exists" to "∃", "nexists" to "∄",
    "neg" to "¬", "lnot" to "¬", "emptyset" to "∅", "varnothing" to "∅", "ell" to "ℓ", "hbar" to "ℏ",
    "Re" to "ℜ", "Im" to "ℑ", "aleph" to "ℵ", "wp" to "℘", "angle" to "∠", "triangle" to "△",
    "prime" to "′", "degree" to "°", "checkmark" to "✓", "top" to "⊤", "bot" to "⊥", "square" to "□",
    "dots" to "…", "ldots" to "…", "cdots" to "⋯", "vdots" to "⋮", "ddots" to "⋱", "therefore" to "∴",
    "because" to "∵", "sum" to "∑", "prod" to "∏", "coprod" to "∐", "int" to "∫", "iint" to "∬",
    "iiint" to "∭", "oint" to "∮", "bigcup" to "⋃", "bigcap" to "⋂", "bigoplus" to "⨁", "bigotimes" to "⨂",
    "langle" to "⟨", "rangle" to "⟩", "lceil" to "⌈", "rceil" to "⌉", "lfloor" to "⌊", "rfloor" to "⌋",
    "lvert" to "|", "rvert" to "|", "vert" to "|", "lVert" to "‖", "rVert" to "‖", "Vert" to "‖",
    "lbrace" to "{", "rbrace" to "}", "backslash" to "\\", "colon" to ":", "surd" to "√",
    "S" to "§", "P" to "¶", "copyright" to "©", "euro" to "€", "pounds" to "£",
)

private val FUNCTIONS = setOf(
    "log", "ln", "lg", "exp", "max", "min", "sup", "inf", "lim", "liminf", "limsup", "arg", "argmax",
    "argmin", "det", "dim", "deg", "gcd", "hom", "ker", "Pr", "sin", "cos", "tan", "cot", "sec", "csc",
    "arcsin", "arccos", "arctan", "sinh", "cosh", "tanh", "coth", "sgn", "tr", "Tr", "rank", "diag", "softmax",
)

private val ACCENTS = mapOf(
    "hat" to '̂', "widehat" to '̂', "check" to '̌', "tilde" to '̃', "widetilde" to '̃',
    "bar" to '̅', "overline" to '̅', "vec" to '⃗', "overrightarrow" to '⃗',
    "dot" to '̇', "ddot" to '̈', "breve" to '̆', "acute" to '́', "grave" to '̀',
)

private val BLACKBOARD = mapOf(
    'R' to 'ℝ', 'N' to 'ℕ', 'Z' to 'ℤ', 'Q' to 'ℚ', 'C' to 'ℂ', 'P' to 'ℙ', 'H' to 'ℍ',
)

private val SILENT = setOf(
    "limits", "nolimits", "textstyle", "scriptstyle", "scriptscriptstyle", "nonumber", "notag",
    "displaylimits", "strut",
)
