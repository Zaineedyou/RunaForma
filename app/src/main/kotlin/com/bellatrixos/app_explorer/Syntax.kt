package com.bellatrixos.app_explorer

/** What Explorer does with a file when it is tapped. */
object FileKinds {
    enum class Route {
        /** Text or code: the editor in the Explorer window. */
        EDITOR,

        /** Not text: another app (documents, archives, packages, fonts, databases, binaries). */
        EXTERNAL,

        /** An extension nobody knows: look inside, text goes to the editor and the rest to another app. */
        SNIFF,
    }

    private val EXTERNAL =
        words(
            "pdf doc docx xls xlsx ppt pptx odt ods odp rtf epub mobi zip rar 7z tar gz tgz bz2 xz zst lz4 cab jar war " +
                "apk apks xapk aab iso img dmg bin exe dll so dex class o a msi deb rpm ttf otf woff woff2 db sqlite " +
                "sqlite3 mdb realm psd ai flac opus wma aac m4a mp3 ogg wav mid midi avi flv wmv m4v mkv mp4 mov webm " +
                "3gp mpg mpeg bmp gif jpg jpeg png webp heic heif avif ico tif tiff raw",
        )

    private val byExtension: Map<String, Language> by lazy {
        val map = HashMap<String, Language>()
        for (language in Language.values()) for (ext in language.extensions) map[ext] = language
        map
    }

    private val byName =
        mapOf(
            "makefile" to Language.SHELL,
            "dockerfile" to Language.SHELL,
            "gemfile" to Language.RUBY,
            "rakefile" to Language.RUBY,
            "cmakelists.txt" to Language.PLAIN,
            "readme" to Language.PLAIN,
            "license" to Language.PLAIN,
        )

    private fun extensionOf(name: String) = name.substringAfterLast('.', "").lowercase()

    fun route(name: String): Route {
        val ext = extensionOf(name)
        return when {
            ext in byExtension -> Route.EDITOR
            ext in EXTERNAL -> Route.EXTERNAL
            name.lowercase() in byName -> Route.EDITOR
            else -> Route.SNIFF
        }
    }

    /** The language for [name], or for an unknown name the one its first line ([head]) gives away. */
    fun languageOf(
        name: String,
        head: String? = null,
    ): Language {
        byExtension[extensionOf(name)]?.let { return it }
        byName[name.lowercase()]?.let { return it }
        val line = head?.trimStart().orEmpty()
        return when {
            line.startsWith("#!") ->
                when {
                    "python" in line -> Language.PYTHON
                    "node" in line || "deno" in line -> Language.JAVASCRIPT
                    "ruby" in line -> Language.RUBY
                    "php" in line -> Language.PHP
                    "lua" in line -> Language.LUA
                    else -> Language.SHELL
                }
            line.startsWith("<?xml") || line.startsWith("<!doctype html", ignoreCase = true) ||
                line.startsWith("<html", ignoreCase = true) -> Language.MARKUP
            line.startsWith("{") || line.startsWith("[{") -> Language.JSON
            else -> Language.PLAIN
        }
    }
}

/** Colours text by splitting it into tokens; no Android types, so it can be tested. */
object SyntaxHighlighter {
    enum class Kind { KEYWORD, STRING, COMMENT, NUMBER, TYPE, KEY, TAG, ATTRIBUTE, HEADING, ADDED, REMOVED }

    class Token(
        val start: Int,
        val end: Int,
        val kind: Kind,
    )

    fun tokens(
        text: CharSequence,
        language: Language,
    ): List<Token> {
        val out = ArrayList<Token>()
        when (language.style) {
            SyntaxStyle.NONE -> {}
            SyntaxStyle.CODE -> language.spec?.let { scanCode(text, it, false, out) }
            SyntaxStyle.JSON -> language.spec?.let { scanCode(text, it, true, out) }
            SyntaxStyle.MARKUP -> scanMarkup(text, out)
            SyntaxStyle.KEY_VALUE -> scanKeyValue(text, yaml = false, out)
            SyntaxStyle.YAML -> scanKeyValue(text, yaml = true, out)
            SyntaxStyle.MARKDOWN -> scanMarkdown(text, out)
            SyntaxStyle.DIFF -> scanDiff(text, out)
        }
        return out
    }

    private fun startsWith(
        t: CharSequence,
        at: Int,
        prefix: String,
    ): Boolean {
        if (at + prefix.length > t.length) return false
        for (k in prefix.indices) if (t[at + k] != prefix[k]) return false
        return true
    }

    private fun lineEnd(
        t: CharSequence,
        from: Int,
    ): Int {
        var i = from
        while (i < t.length && t[i] != '\n') i++
        return i
    }

    private fun indexOf(
        t: CharSequence,
        needle: String,
        from: Int,
    ): Int {
        var i = from
        while (i + needle.length <= t.length) {
            if (startsWith(t, i, needle)) return i
            i++
        }
        return -1
    }

    /** The end of the string that opens at [at], [quote] being its opening character. */
    private fun stringEnd(
        t: CharSequence,
        at: Int,
        quote: Char,
        spec: LanguageSpec,
    ): Int {
        val n = t.length
        if (spec.tripleQuotes && startsWith(t, at, "$quote$quote$quote")) {
            val close = indexOf(t, "$quote$quote$quote", at + 3)
            return if (close < 0) n else close + 3
        }
        val multiline = spec.multilineQuotes.indexOf(quote) >= 0
        var j = at + 1
        while (j < n) {
            val ch = t[j]
            if (ch == '\\') {
                j += 2
                continue
            }
            if (ch == quote) return j + 1
            if (ch == '\n' && !multiline) return j
            j++
        }
        return n
    }

    private fun isWordStart(c: Char) = c.isLetter() || c == '_' || c == '$'

    private fun isWordPart(c: Char) = c.isLetterOrDigit() || c == '_' || c == '$'

    private fun scanCode(
        t: CharSequence,
        spec: LanguageSpec,
        jsonKeys: Boolean,
        out: MutableList<Token>,
    ) {
        val n = t.length
        var i = 0
        while (i < n) {
            val c = t[i]
            // A block comment is looked for first: Lua's `--[[` also starts with its line comment `--`.
            val block = spec.blockComment
            if (block != null && startsWith(t, i, block.first)) {
                val close = indexOf(t, block.second, i + block.first.length)
                val end = if (close < 0) n else close + block.second.length
                out.add(Token(i, end, Kind.COMMENT))
                i = end
                continue
            }
            val comment = spec.lineComments.firstOrNull { startsWith(t, i, it) }
            if (comment != null) {
                val end = lineEnd(t, i)
                out.add(Token(i, end, Kind.COMMENT))
                i = end
                continue
            }
            if (spec.quotes.indexOf(c) >= 0 || spec.multilineQuotes.indexOf(c) >= 0) {
                val end = stringEnd(t, i, c, spec)
                var after = end
                while (after < n && (t[after] == ' ' || t[after] == '\t')) after++
                val isKey = jsonKeys && after < n && t[after] == ':'
                out.add(Token(i, end, if (isKey) Kind.KEY else Kind.STRING))
                i = end
                continue
            }
            if (spec.hashColors && c == '#' && i + 1 < n && t[i + 1].isLetterOrDigit()) {
                var end = i + 1
                while (end < n && t[end].isLetterOrDigit()) end++
                out.add(Token(i, end, Kind.NUMBER))
                i = end
                continue
            }
            if (c.isDigit() || (c == '.' && i + 1 < n && t[i + 1].isDigit())) {
                var end = i + 1
                while (end < n && (t[end].isLetterOrDigit() || t[end] == '.' || t[end] == '_')) end++
                out.add(Token(i, end, Kind.NUMBER))
                i = end
                continue
            }
            if (isWordStart(c)) {
                var end = i + 1
                while (end < n && isWordPart(t[end])) end++
                val word = t.subSequence(i, end).toString()
                val key = if (spec.ignoreCase) word.lowercase() else word
                when {
                    key in spec.keywords -> out.add(Token(i, end, Kind.KEYWORD))
                    spec.types && word.length > 1 && word[0].isUpperCase() -> out.add(Token(i, end, Kind.TYPE))
                }
                i = end
                continue
            }
            i++
        }
    }

    private fun scanMarkup(
        t: CharSequence,
        out: MutableList<Token>,
    ) {
        val n = t.length
        var i = 0
        while (i < n) {
            if (startsWith(t, i, "<!--")) {
                val close = indexOf(t, "-->", i + 4)
                val end = if (close < 0) n else close + 3
                out.add(Token(i, end, Kind.COMMENT))
                i = end
                continue
            }
            val opensTag = t[i] == '<' && i + 1 < n && (t[i + 1].isLetter() || t[i + 1] == '/' || t[i + 1] == '!' || t[i + 1] == '?')
            if (!opensTag) {
                i++
                continue
            }
            var j = i + 1
            while (j < n && (t[j] == '/' || t[j] == '!' || t[j] == '?')) j++
            while (j < n && (t[j].isLetterOrDigit() || t[j] == '-' || t[j] == '_' || t[j] == ':' || t[j] == '.')) j++
            out.add(Token(i, j, Kind.TAG))
            // Attributes, up to the tag's closing bracket.
            while (j < n && t[j] != '>') {
                val ch = t[j]
                when {
                    ch == '"' || ch == '\'' -> {
                        var end = j + 1
                        while (end < n && t[end] != ch) end++
                        end = minOf(end + 1, n)
                        out.add(Token(j, end, Kind.STRING))
                        j = end
                    }
                    ch.isLetter() || ch == '_' || ch == ':' -> {
                        var end = j + 1
                        while (end < n && (t[end].isLetterOrDigit() || t[end] == '-' || t[end] == '_' || t[end] == ':' || t[end] == '.')) end++
                        out.add(Token(j, end, Kind.ATTRIBUTE))
                        j = end
                    }
                    else -> j++
                }
            }
            if (j < n) {
                val from = if (j > i && t[j - 1] == '/') j - 1 else j
                out.add(Token(from, j + 1, Kind.TAG))
                j++
            }
            i = j
        }
    }

    private fun scanKeyValue(
        t: CharSequence,
        yaml: Boolean,
        out: MutableList<Token>,
    ) {
        val n = t.length
        var lineStart = 0
        while (lineStart < n) {
            val end = lineEnd(t, lineStart)
            var i = lineStart
            while (i < end && (t[i] == ' ' || t[i] == '\t')) i++
            if (i < end) {
                val c = t[i]
                when {
                    c == '#' || (!yaml && c == ';') -> out.add(Token(i, end, Kind.COMMENT))
                    !yaml && c == '[' -> out.add(Token(i, end, Kind.HEADING))
                    else -> {
                        if (yaml && c == '-' && i + 1 < end && t[i + 1] == ' ') {
                            i += 2
                            while (i < end && t[i] == ' ') i++
                        }
                        var sep = i
                        val mark = if (yaml) ':' else '='
                        while (sep < end && t[sep] != mark && !(yaml && t[sep] == '#')) sep++
                        var valueFrom = i
                        if (sep < end && t[sep] == mark && sep > i) {
                            var keyEnd = sep
                            while (keyEnd > i && (t[keyEnd - 1] == ' ' || t[keyEnd - 1] == '\t')) keyEnd--
                            out.add(Token(i, keyEnd, Kind.KEY))
                            valueFrom = sep + 1
                        }
                        scanValue(t, valueFrom, end, out)
                    }
                }
            }
            lineStart = end + 1
        }
    }

    /** One line's value: quoted strings, numbers and the usual literals. */
    private fun scanValue(
        t: CharSequence,
        from: Int,
        end: Int,
        out: MutableList<Token>,
    ) {
        var i = from
        while (i < end) {
            val c = t[i]
            when {
                c == '"' || c == '\'' -> {
                    var close = i + 1
                    while (close < end && t[close] != c) close++
                    close = minOf(close + 1, end)
                    out.add(Token(i, close, Kind.STRING))
                    i = close
                }
                c == '#' && (i == from || t[i - 1] == ' ') -> {
                    out.add(Token(i, end, Kind.COMMENT))
                    i = end
                }
                c.isDigit() && (i == from || !t[i - 1].isLetterOrDigit()) -> {
                    var close = i + 1
                    while (close < end && (t[close].isLetterOrDigit() || t[close] == '.')) close++
                    out.add(Token(i, close, Kind.NUMBER))
                    i = close
                }
                c.isLetter() -> {
                    var close = i + 1
                    while (close < end && (t[close].isLetterOrDigit() || t[close] == '_')) close++
                    if (t.subSequence(i, close).toString().lowercase() in LITERALS) out.add(Token(i, close, Kind.KEYWORD))
                    i = close
                }
                else -> i++
            }
        }
    }

    private val LITERALS = setOf("true", "false", "null", "yes", "no", "on", "off", "none")

    private fun scanMarkdown(
        t: CharSequence,
        out: MutableList<Token>,
    ) {
        val n = t.length
        var lineStart = 0
        var fenced = false
        while (lineStart < n) {
            val end = lineEnd(t, lineStart)
            if (startsWith(t, lineStart, "```") || startsWith(t, lineStart, "~~~")) {
                out.add(Token(lineStart, end, Kind.STRING))
                fenced = !fenced
            } else if (fenced) {
                out.add(Token(lineStart, end, Kind.STRING))
            } else if (t[lineStart] == '#') {
                out.add(Token(lineStart, end, Kind.HEADING))
            } else if (t[lineStart] == '>') {
                out.add(Token(lineStart, end, Kind.COMMENT))
            } else {
                var i = lineStart
                while (i < end) {
                    if (t[i] == '`') {
                        val close = (i + 1 until end).firstOrNull { t[it] == '`' }
                        if (close != null) {
                            out.add(Token(i, close + 1, Kind.STRING))
                            i = close + 1
                            continue
                        }
                    }
                    i++
                }
            }
            lineStart = end + 1
        }
    }

    private fun scanDiff(
        t: CharSequence,
        out: MutableList<Token>,
    ) {
        val n = t.length
        var lineStart = 0
        while (lineStart < n) {
            val end = lineEnd(t, lineStart)
            val kind =
                when {
                    startsWith(t, lineStart, "+++") || startsWith(t, lineStart, "---") ||
                        startsWith(t, lineStart, "@@") || startsWith(t, lineStart, "diff ") ||
                        startsWith(t, lineStart, "index ") -> Kind.HEADING
                    t[lineStart] == '+' -> Kind.ADDED
                    t[lineStart] == '-' -> Kind.REMOVED
                    else -> null
                }
            if (kind != null) out.add(Token(lineStart, end, kind))
            lineStart = end + 1
        }
    }
}
