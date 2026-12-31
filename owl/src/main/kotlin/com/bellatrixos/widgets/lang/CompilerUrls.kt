package com.bellatrixos.widgets.lang

import com.bellatrixos.widgets.lang.Compiler.Companion.FIXED_HOST
import com.bellatrixos.widgets.lang.Compiler.Companion.MAX_SHAPES
import com.bellatrixos.widgets.lang.Compiler.Ref
import com.bellatrixos.widgets.lang.Compiler.Scope
import java.util.Base64
import kotlin.reflect.KMutableProperty0
import com.bellatrixos.widgets.lang.Compiler.Companion.VALUE
import com.bellatrixos.widgets.lang.Compiler.Companion.NUMBER

/** The slot of the ws(...) source [e] names, or null when it isn't one. */
internal fun Compiler.wsSlot(
    e: Expr,
    scope: Scope,
): Int? {
    val name = (e as? Expr.Name)?.name ?: return null
    val ref = lookup(name, scope) as? Ref.Slot ?: return null
    return ref.index.takeIf { (globals[it] as? Global.Source)?.kind == "ws" }
}

/** The URL the ws(...) source in [slot] is declared with, which a secret sent on it is bound to. */
internal fun Compiler.wsUrl(slot: Int): Expr {
    val name = globals[slot]!!.name
    return (ast.body.decls.first { it is Decl.Source && it.name == name } as Decl.Source).expr.let { (it as Expr.Call).args[0] }
}

/** Fails on a named argument of [call] other than [allowed]. */
internal fun Compiler.onlyNamed(
    call: Expr.Call,
    vararg allowed: String,
) {
    for ((k, v) in call.named) if (k !in allowed) fail("${call.name} takes ${allowed.joinToString(" and ") { "$it:" }}, and no other named arguments", v.pos)
}

/**
 * `pin: "…"` on [call], http(...), post(...) or ws(...): the SHA-256 of the one certificate its server
 * may show, as hex (colons allowed, as openssl prints it), checked here when it's a constant.
 */
internal fun Compiler.pin(
    call: Expr.Call,
    url: Ev,
    scope: Scope,
): Ev? {
    val e = call.named.firstOrNull { it.first == "pin" }?.second ?: return null
    since(HTTP_PIN, e.pos)
    (url.const as? Str)?.v?.let { if (!it.startsWith("https://") && !it.startsWith("wss://")) fail("pin: needs an https:// or wss:// URL", call.args[0].pos) }
    val pin = ex(e, scope)
    (pin.const as? Str)?.v?.let { if (Pins.normalize(it) == null) fail("pin: is a certificate's SHA-256 as 64 hex digits, like openssl x509 -noout -fingerprint -sha256 prints it", e.pos) }
    return pin
}

/** Lists an http URL for the reviewer, by shape when the host is fixed and each value in it is enc(...) or a number. */
internal fun Compiler.listUrl(
    what: String,
    e: Expr,
    url: Ev,
    scope: Scope,
) {
    val shapes = (url.const as? Str)?.let { listOf(it.v) } ?: shapes(e, scope, "enc")?.takeIf { it.isNotEmpty() && it.all { s -> FIXED_HOST.containsMatchIn(s) } }
    if (shapes == null) {
        commands += "$what (a URL built from widget values)"
        urlWarning(e, scope)?.let { (msg, pos) -> warnings += "${Source(src).lineCol(pos).let { "${it.first}:${it.second}" }}: $msg" }
    } else {
        shapes.forEach { commands += "$what $it" }
    }
}

/**
 * Why [e], an http URL, can't be listed for review, and where: the first value that isn't put
 * through enc() or a number, with the fix, or a server that comes from a value. Agents read it
 * from owl-check, so it names the change to make.
 */
internal fun Compiler.urlWarning(
    e: Expr,
    s: Scope,
): Pair<String, Int>? {
    // A value is the whole URL when it's reached through ternaries alone, not inside the text of one.
    var whole = false
    fun bad(
        p: Expr,
        top: Boolean,
    ): Expr? =
        when {
            constText(p, s) != null -> null
            p is Expr.Interp -> p.parts.firstNotNullOfOrNull { bad(it, false) }
            p is Expr.Binary && p.op == "+" -> bad(p.a, false) ?: bad(p.b, false)
            p is Expr.Cond -> bad(p.a, top) ?: bad(p.b, top)
            p is Expr.Call && (p.name == "enc" || p.name in NUMBERS) -> null
            reviewed(p, s) == Null -> null
            else -> p.also { whole = top }
        }
    val value = bad(e, true)
    if (value != null) {
        val code = snippet(value.pos)
        if (whole) {
            return "this URL is all a value ($code), so the store's review can't show where it goes: write it out here, " +
                "\"https://host/path?q=\${enc(v)}\", with only its values from state or a source" to value.pos
        }
        val inText = e is Expr.Interp && e.parts.any { it === value } || e is Expr.Cond
        val fix =
            when {
                value is Expr.Call && value.name == "sh" -> "enc(...) instead of sh(...): sh() is for commands"
                // Escaped by hand: enc() would escape the % again.
                value is Expr.Call && value.name == "replace" && code.contains("%") -> "enc(...) around the value itself and drop the replace(...): enc() does the escaping"
                inText -> "\${enc($code)}"
                else -> "enc($code)"
            }
        return "a value in this URL isn't put through enc(), so the store's review can't show where it goes: write $fix (a number can go through int(n) or fixed(n, 4) instead; a path with / in it can't, so write its fixed parts out and enc() only the values between them)" to value.pos
    }
    // Every value is encoded: so either the server comes from one, or the URL has too many ways to turn out to list.
    fun fixed(p: Expr): Boolean = if (p is Expr.Cond) fixed(p.a) && fixed(p.b) else reviewed(p, s) == Null || server(p, s) != null
    if (fixed(e)) {
        return "this URL can turn out more than $MAX_SHAPES ways, more than the store's review lists: write fewer ternaries into it, " +
            "or pass the parts that vary through enc() as one value" to e.pos
    }
    return "the server in this URL comes from a value: keep \"https://host/\" fixed text and put values after it" to e.pos
}

/** The code of the expression at [pos], as written: up to where it ends at its own depth. */
internal fun Compiler.snippet(pos: Int): String {
    var depth = 0
    var i = pos
    while (i < src.length) {
        val c = src[i]
        if (c == '(' || c == '[' || c == '{') depth++
        if (c == ')' || c == ']' || c == '}') {
            if (depth == 0) break
            depth--
        }
        if (depth == 0 && (c == ',' || c == ';' || c == '"' || c == '\n' || c == ' ' || c == '?' || c == ':')) break
        i++
    }
    return src.substring(pos, i).ifEmpty { "value" }.take(60)
}

internal fun Compiler.lookup(
    name: String,
    scope: Scope,
): Ref? {
    var s: Scope? = scope
    var depth = 0
    while (s != null) {
        val i = s.names.subList(0, s.visible).lastIndexOf(name)
        if (i >= 0) return Ref.Local(depth, i)
        depth++
        s = s.parent
    }
    return slots[name]?.let { Ref.Slot(it) }
}

internal fun Compiler.isSecret(
    e: Expr,
    s: Scope,
) = e is Expr.Name && e.name in secrets && lookup(e.name, s) is Ref.Slot

internal fun Compiler.isUnset(e: Expr) = e is Expr.Lit && (e.value == Null || e.value == Str(""))

/**
 * [e]'s constant as the store's review sees it: a let stays a value, as it did before lets folded, so
 * `sh(script)` is one value in a command and not the script's whole text, which would no longer be listable.
 */
internal fun Compiler.reviewed(
    e: Expr,
    s: Scope,
): Value? {
    val was = reviewing
    reviewing = true
    try {
        return ex(e, s).const
    } finally {
        reviewing = was
    }
}

/**
 * A Browser's url: a page from the web, at a host written out in the file, so the review can list it as
 * "browser GET <url>" the way it lists http(...). https only: file:, content:, javascript: and data: say
 * where a file is or run code, and http sends the page in the clear. Its values follow the same rule as a
 * URL's anywhere: enc() around each, and none of them the host.
 */
internal fun Compiler.browserUrl(
    e: Expr,
    ev: Ev,
    s: Scope,
) {
    // Each way it can turn out: url: ready ? "https://a.test/" : "https://a.test/start".
    if (e is Expr.Cond) return listOf(e.a, e.b).forEach { browserUrl(it, ex(it, s), s) }
    val whole = constText(e, s)
    val start = whole ?: constantStart(e, s)
    if (start.startsWith("http://")) fail("a Browser loads over https only", e.pos)
    if (start.isNotEmpty() && !start.startsWith("https://")) {
        fail("a Browser loads pages from the web, so https:// only: not file:, content:, javascript: or data:", e.pos)
    }
    // A page that's null loads nothing: nothing to check, and nothing to list.
    if (ev.const == Null) return
    val listed =
        whole?.let { listOf(it) }
            ?: shapes(e, s, "enc")?.takeIf { it.isNotEmpty() && it.all(FIXED_HOST::containsMatchIn) }
    if (listed == null) {
        val (msg, pos) = urlWarning(e, s) ?: ("a Browser's url is https:// at a host written in the file, with its values put through enc()" to e.pos)
        fail(msg, pos)
    }
    listed.forEach { commands += "browser GET $it" }
}

/**
 * What [e] can turn out as, one string per way, with each sh(...) as [VALUE] and each number as
 * [NUMBER]. Null when a value goes in any other way, or there are more than [MAX_SHAPES].
 */
internal fun Compiler.shapes(
    e: Expr,
    s: Scope,
    value: String = "sh",
): List<String>? {
    reviewed(e, s)?.let { c ->
        // A URL that's null pauses its source: no shape.
        return if (c is Str || c is Num) listOf(c.toString()) else if (c == Null && value == "enc") emptyList() else null
    }
    // Capped at each step: "${a ? "x" : "y"}" twenty times over would otherwise be millions of strings.
    fun capped(l: List<String>) = l.distinct().takeIf { it.size <= MAX_SHAPES }

    fun join(
        a: List<String>,
        b: List<String>,
    ) = capped(a.flatMap { x -> b.map { x + it } })
    val out =
        when (e) {
            is Expr.Interp -> e.parts.fold(listOf("")) { acc, p -> join(acc, shapes(p, s, value) ?: return null) ?: return null }
            is Expr.Binary -> if (e.op == "+") join(shapes(e.a, s, value) ?: return null, shapes(e.b, s, value) ?: return null) else null
            is Expr.Cond -> capped((shapes(e.a, s, value) ?: return null) + (shapes(e.b, s, value) ?: return null))
            is Expr.Call -> if (e.name == value) listOf(VALUE) else if (e.name in NUMBERS) listOf(NUMBER) else null
            // A top-level let that is fixed text: `let api = "https://..."` and then "${api}/x".
            is Expr.Name -> constText(e, s)?.let { listOf(it) }
            else -> null
        }
    return out?.let(::capped)
}
