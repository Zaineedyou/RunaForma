package com.bellatrixos.widgets.lang

import com.bellatrixos.widgets.lang.Compiler.Companion.FIXED_HOST
import com.bellatrixos.widgets.lang.Compiler.Scope
import java.util.Base64
import kotlin.reflect.KMutableProperty0

/** Compiles [f] with [flag] set, as it was again after. */
internal inline fun <T> Compiler.setting(
    flag: KMutableProperty0<Boolean>,
    f: () -> T,
): T {
    val was = flag.get()
    flag.set(true)
    try {
        return f()
    } finally {
        flag.set(was)
    }
}

/** Compiles [f] with secrets readable, but not sent: `token == null` only says whether it's set. */
internal fun <T> Compiler.checking(f: () -> T): T {
    val was = sent
    sent = null
    try {
        return withSecrets(f)
    } finally {
        sent = was
    }
}

/**
 * Compiles a request's URL, headers and body in [f], and binds the secrets they send to the servers written out at
 * the start of its [url], so an edit that sends a secret elsewhere loses it (see [Program.secretHosts]).
 */
internal fun <T> Compiler.request(
    url: Expr,
    scope: Scope,
    f: () -> T,
): T {
    val was = sent
    val names = HashSet<String>()
    sent = names
    try {
        val out = f()
        if (names.isNotEmpty()) {
            val hosts = inRequestUrl { servers(url, scope, names.first()) }
            for (n in names) secretHosts.getOrPut(n) { HashSet() } += hosts
        }
        return out
    } finally {
        sent = was
    }
}

/** The servers a request to [e] goes to, each written out at the start of a way it can turn out, for the secret [name]. */
internal fun Compiler.servers(
    e: Expr,
    s: Scope,
    name: String,
): List<String> {
    if (e is Expr.Cond) return servers(e.a, s, name) + servers(e.b, s, name)
    // A URL that's null pauses its source: it goes nowhere.
    if (reviewed(e, s) == Null) return emptyList()
    val host = server(e, s) ?: fail("$name is a secret, so the server it goes to is written out: \"https://api.example.com/…\", not a value", e.pos)
    if (host.startsWith("http://")) fail("$name is a secret, so it goes only to an https:// server, where nothing on the way can read it", e.pos)
    if (host.startsWith("ws://")) fail("$name is a secret, so it goes only to a wss:// server, where nothing on the way can read it", e.pos)
    return listOf(host)
}

/** The scheme, host and port [e] starts with as fixed text ([FIXED_HOST]); null when a value can change them. */
internal fun Compiler.server(
    e: Expr,
    s: Scope,
): String? {
    val whole = constText(e, s)
    val start = whole ?: constantStart(e, s)
    // Where the text gives way to a value, the host has to have ended first: "https://api.x${v}" could go anywhere.
    return FIXED_HOST.find(start)?.takeIf { whole != null || it.range.last + 1 < start.length }?.value?.lowercase()
}

/**
 * A request's URL, checked and listed for review as "[what] <url>". A secret may go into it only as `enc(token)`,
 * for an API that takes its key in the query.
 */
internal fun Compiler.requestUrl(
    what: String,
    name: String,
    e: Expr,
    scope: Scope,
): Ev =
    inRequestUrl {
        val url = whole { ex(e, scope) }
        val schemes = if (name == "ws") listOf("ws://", "wss://") else listOf("http://", "https://")
        (url.const as? Str)?.v?.let { v -> if (schemes.none { v.startsWith(it) }) fail("$name takes a ${schemes.joinToString(" or ")} URL", e.pos) }
        // Like a command's sh(...) values: listed by shape when the host is fixed and each value is enc(...) or a number.
        listUrl(what, e, url, scope)
        url
    }
