package com.bellatrixos.widgets.lang

import com.bellatrixos.widgets.lang.Compiler.Companion.IF_LINUX
import com.bellatrixos.widgets.lang.Compiler.Companion.MAX_ASSET_BYTES
import com.bellatrixos.widgets.lang.Compiler.Ref
import com.bellatrixos.widgets.lang.Compiler.Scope
import java.util.Base64
import kotlin.reflect.KMutableProperty0
import com.bellatrixos.widgets.lang.Compiler.Companion.MAX_SHADER_TEXTS

/**
 * An image src or a sound that is, or starts as, an https URL: it needs owl 8, and it's listed like
 * http(...), as "[what] GET <url>", or the fixed start of it and "…" when the rest comes from widget
 * values. A URL that is all a value (one from a source's JSON) can't be known here.
 */
internal fun Compiler.webFile(
    e: Expr,
    s: Scope,
    what: String,
) {
    // Each way it can turn out: sound(voice ? "https://..." : null) plays that URL.
    if (e is Expr.Cond) return listOf(e.a, e.b).forEach { webFile(it, s, what) }
    val whole = constText(e, s)
    val start = whole ?: constantStart(e, s)
    if (start.startsWith("http://")) fail("${what}s load over https only", e.pos)
    if (!start.startsWith("https://")) return
    if (what == "image") since(WEB_IMAGE, e.pos)
    commands += "$what GET " + (whole ?: "$start…")
}

/**
 * A `font` that isn't one of the words names a font file: an asset, a file in this system or a URL (owl 10).
 * One only known at run time, a state's or a source's, needs no level: widgets from before owl 10 pick a
 * word that way, and below 10 one that turns out to be a file draws in the launcher's font.
 */
internal fun Compiler.font(
    e: Expr,
    s: Scope,
) {
    if (e is Expr.Cond) return listOf(e.a, e.b).forEach { font(it, s) }
    val words = ENUMS.getValue("font")
    if (e is Expr.Name && e.name in words) return
    val text = constText(e, s)
    if (text in words) return
    val asset = e is Expr.Name && globals.any { it is Global.Asset && it.name == e.name }
    if (text != null || asset || e is Expr.Interp) since(FONT_FILE, e.pos)
    webFile(e, s, "font")
}

/**
 * The fonts named in a Text's or a Canvas text's spans, `[{text: "a", font: "https://…"}]`: listed and level-checked
 * like a `font:`. They loaded without either, so a font from any server went unseen in the review.
 */
internal fun Compiler.spanFonts(
    e: Expr,
    s: Scope,
) {
    when (e) {
        is Expr.ListLit -> e.items.forEach { spanFonts(it, s) }
        is Expr.MapLit -> e.entries.firstOrNull { it.first == "font" }?.let { font(it.second, s) }
        is Expr.Cond -> listOf(e.a, e.b).forEach { spanFonts(it, s) }
        else -> {}
    }
}

/** The text [e] starts with whatever its values turn out to be: "https://x.test/" for "https://x.test/${id}.svg". */
internal fun Compiler.constantStart(
    e: Expr,
    s: Scope,
): String =
    when (e) {
        is Expr.Interp -> {
            val out = StringBuilder()
            for (p in e.parts) {
                val c = constText(p, s) ?: return out.append(constantStart(p, s)).toString()
                out.append(c)
            }
            out.toString()
        }
        is Expr.Binary -> if (e.op == "+") constText(e.a, s)?.let { it + constantStart(e.b, s) } ?: constantStart(e.a, s) else ""
        else -> constText(e, s).orEmpty()
    }

/** [e]'s text if it's fixed: a literal, a name for a top-level let that is one (`let base = "https://..."`), or "${base}a.svg". */
internal fun Compiler.constText(
    e: Expr,
    s: Scope,
): String? {
    if (e is Expr.Interp) return e.parts.map { constText(it, s) ?: return null }.joinToString("")
    val c = reviewed(e, s) ?: (e as? Expr.Name)?.let { n -> (lookup(n.name, s) as? Ref.Slot)?.let { (globals[it.index] as? Global.Let)?.value?.const } }
    return if (c is Str || c is Num) c.toString() else null
}

internal fun Compiler.constant(
    e: Expr,
    what: String,
): Value = ex(e, root).const ?: fail("$what must be constant", e.pos)

internal fun Compiler.constInt(p: Prop) = constant(p.value, p.name).num()?.toInt() ?: fail("${p.name} must be a number", p.pos)

internal fun Compiler.cells(p: Prop): Pair<Int, Int> {
    val v = constant(p.value, p.name) as? Lst
    val w = v?.items?.getOrNull(0)?.num()?.toInt()
    val h = v?.items?.getOrNull(1)?.num()?.toInt()
    if (v?.items?.size != 2 || w == null || h == null) fail("${p.name} is columns x rows, like 3x2", p.pos)
    return w.coerceAtLeast(1) to h.coerceAtLeast(1)
}

internal fun Compiler.source(d: Decl.Source): Global.Source {
    val e = d.expr
    if (d.status && !(e is Expr.Call && e.name in setOf("cmd", "http", "ws"))) fail("status only works on cmd(...), http(...) and ws(...)", d.pos)
    if (d.optional) {
        if (!(e is Expr.Call && e.name in setOf("cmd", "stream", "file"))) fail("optional only works on cmd(...), stream(...) and file(...), which need Linux", d.pos)
        since("optional", d.pos)
    }
    // An optional source's command is listed as one, and doesn't make the widget need Linux.
    val listed = if (d.optional) IF_LINUX else ""
    // NaN would poll without pause (and a clock would divide by its zero interval).
    val every = d.every?.let { constant(it, "every").num() }?.takeIf { !it.isNaN() }
    val timeout = d.timeout?.let { constant(it, "timeout").num()?.toInt() } ?: 10
    return when {
        e is Expr.Call && e.name == "http" -> {
            if (e.args.size !in 1..2) fail("http(\"https://...\") takes a URL and optionally a map of headers", e.pos)
            onlyNamed(e, "pin")
            request(e.args[0], root) {
                val url = requestUrl("http GET", "http", e.args[0], root)
                val headers = e.args.getOrNull(1)?.let { withSecrets { ex(it, root) } }
                Global.Source(d.name, "http", url, (every ?: 60.0).coerceAtLeast(5.0), d.json, timeout.coerceIn(1, 300), d.status, headers, pin = pin(e, url, root))
            }
        }
        e is Expr.Call && e.name == "ws" -> {
            if (e.args.size !in 1..2) fail("ws(\"wss://...\") takes a URL and optionally a map of headers", e.pos)
            if (d.every != null || d.timeout != null) fail("ws(...) listens for messages; it takes no every or timeout", d.pos)
            onlyNamed(e, "pin")
            since("ws", e.pos)
            request(e.args[0], root) {
                val url = requestUrl("websocket", "ws", e.args[0], root)
                val headers = e.args.getOrNull(1)?.let { withSecrets { ex(it, root) } }
                Global.Source(d.name, "ws", url, 0.0, d.json, 0, d.status, headers, pin = pin(e, url, root))
            }
        }
        e is Expr.Call && e.name in setOf("cmd", "stream") -> {
            if (e.args.size != 1 || e.named.isNotEmpty()) fail("${e.name}(\"command\") takes one command", e.pos)
            val arg = whole { ex(e.args[0], root) }
            listCommand(e.args[0], arg, root, "${e.name}(…)", listed)
            if (!d.optional) guest = true
            Global.Source(d.name, e.name, arg, (every ?: 60.0).coerceAtLeast(1.0), d.json, timeout.coerceIn(1, 300), d.status, optional = d.optional)
        }
        e is Expr.Call && e.name == "file" -> {
            if (e.args.size != 1 || e.named.isNotEmpty()) fail("file(\"~/path\") takes one path", e.pos)
            if (d.every != null || d.timeout != null) fail("file(...) updates when the file changes; it takes no every or timeout", d.pos)
            val path = whole { ex(e.args[0], root) }
            (path.const as? Str)?.v?.let { if (!it.startsWith("/") && !it.startsWith("~/")) fail("file takes a path starting with / or ~/", e.args[0].pos) }
            commands += listed + "read file " + ((path.const as? Str)?.v ?: "(a path built from widget values)")
            since("file", e.pos)
            if (!d.optional) guest = true
            Global.Source(d.name, "file", path, 0.0, d.json, 0, optional = d.optional)
        }
        e is Expr.Name && e.name == "clock" -> Global.Source(d.name, "clock", null, (every ?: 1.0).coerceAtLeast(0.1), false, 0)
        e is Expr.Member && (e.e as? Expr.Name)?.name == "android" -> {
            if (e.name !in ANDROID) fail("unknown android source '${e.name}' (${ANDROID.joinToString()})", e.pos)
            since("android.${e.name}", e.pos)
            // Listed with the commands, so the store shows it before anyone installs the widget.
            noteAndroidAccess(e.name)
            Global.Source(d.name, "android.${e.name}", null, (every ?: 60.0).coerceAtLeast(1.0), false, 0)
        }
        else -> fail("a source is cmd(\"...\"), stream(\"...\"), http(\"...\"), file(\"...\"), clock, or android.${ANDROID.joinToString("/")}", e.pos)
    }
}

private fun Compiler.noteAndroidAccess(name: String) {
    if (name == "notifications") commands += "read Android notifications (apps, titles and text)"
    if (name == "apps") commands += "read installed Android apps (names, packages and icons)"
    if (name == "audio") commands += "analyse the audio other apps play, as levels per band (nothing is recorded or saved)"
    if (name == "recent") commands += "read the recently opened apps"
    if (name == "drawer") commands += "read the launcher's apps (names and icons)"
    if (name == "speech") commands += "listen through the microphone after a tap, and read what you say"
    if (name == "location") commands += "read the phone's approximate location, once you allow it"
    if (name == "calendar") commands += "read events in the phone's calendars, once you allow it"
    if (name == "airpods") commands += AIRPODS_COMMAND
    if (name == "motion") commands += "read how the phone is tilted while it shows"
}

internal fun Compiler.requires(fields: List<Prop>): Map<String, List<String>> {
    val out = LinkedHashMap<String, MutableList<String>>()
    for (f in fields) {
        val valid = MANAGERS[f.name] ?: fail("unknown package manager '${f.name}' (${MANAGERS.keys.joinToString()})", f.pos)
        val names =
            when (val v = constant(f.value, "requires")) {
                is Str -> listOf(v.v)
                is Lst -> v.items.map { (it as? Str)?.v ?: fail("package names are strings, like \"jq\"", f.value.pos) }
                else -> fail("${f.name} takes a list of package names, like [\"jq\", \"curl\"]", f.value.pos)
            }
        for (n in names) if (!valid.matches(n)) fail("'$n' isn't a valid ${f.name} package name", f.value.pos)
        out.getOrPut(f.name) { mutableListOf() }.addAll(names.filter { it !in out[f.name].orEmpty() })
    }
    // `pacman: []` asks for nothing, so it mustn't make the widget need Linux.
    return out.filterValues { it.isNotEmpty() }
}

internal fun Compiler.asset(d: Decl.Asset): Global.Asset {
    val bytes = runCatching { Base64.getDecoder().decode(d.base64) }.getOrElse { fail("asset '${d.name}' isn't valid base64", d.pos) }
    if (bytes.size > MAX_ASSET_BYTES) fail("asset '${d.name}' is over 2 MB", d.pos)
    return Global.Asset(d.name, bytes)
}

/**
 * Every text a Shader's code can be, when each is fixed: a literal or a top-level let (`code: print`), joined
 * (`lib + city`) or picked (`night ? dark : day`); null when any is worked out while the widget runs.
 */
internal fun Compiler.shaderTexts(
    e: Expr,
    s: Scope,
): List<String>? =
    when {
        e is Expr.Cond -> (shaderTexts(e.a, s) ?: return null) + (shaderTexts(e.b, s) ?: return null)
        e is Expr.Binary && e.op == "+" -> {
            val a = shaderTexts(e.a, s) ?: return null
            val b = shaderTexts(e.b, s) ?: return null
            a.flatMap { x -> b.map { x + it } }.take(MAX_SHADER_TEXTS)
        }
        else -> constText(e, s)?.let(::listOf)
    }
