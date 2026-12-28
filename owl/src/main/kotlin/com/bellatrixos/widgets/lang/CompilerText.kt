package com.bellatrixos.widgets.lang

import com.bellatrixos.widgets.lang.Compiler.Ref
import com.bellatrixos.widgets.lang.Compiler.Scope
import java.util.Base64
import kotlin.reflect.KMutableProperty0

/**
 * `strings { en { ... } id { ... } }` as `str`: the set for the phone's language, with en's for any it lacks. A text
 * that takes values, `items: n => "${n} items"`, isn't in the map: `str.items(count)` applies it where it's called.
 */
internal fun Compiler.strings(d: Decl.Strings): Global {
    since(STRINGS_DECL, d.pos)
    val en = d.sets.firstOrNull { it.first == "en" }?.second ?: fail("strings needs en { }: every text in English, which shows where another language has none", d.pos)
    val english = en.associateBy { it.name }
    for ((lang, fields) in d.sets) {
        for (f in fields) {
            val e = english[f.name] ?: fail("$lang has ${f.name}, which en doesn't: en has every text, in English", f.pos)
            val n = (e.value as? Expr.Lambda)?.params?.size
            if ((f.value as? Expr.Lambda)?.params?.size != n) {
                fail(if (n == null) "${f.name} is text in en, so it is in $lang too" else "${f.name} takes $n value${if (n == 1) "" else "s"} in en, so it does in $lang too", f.pos)
            }
        }
        val missing = english.keys - fields.map { it.name }.toSet()
        if (missing.isNotEmpty()) {
            warnings += "${Source(src).lineCol(d.pos).let { "${it.first}:${it.second}" }}: $lang has no ${missing.joinToString()}, so those show in English"
        }
    }
    val mine = d.sets.firstOrNull { it.first == language }?.second.orEmpty().associateBy { it.name }
    val chosen = en.associate { it.name to (mine[it.name] ?: it).value }
    texts = chosen
    return Global.Let(d.name, ex(Expr.MapLit(chosen.filterValues { it !is Expr.Lambda }.toList(), d.pos), root))
}

/** Whether [e] is `str`, the file's [Decl.Strings], and not a local of that name. */
internal fun Compiler.isTexts(
    e: Expr,
    s: Scope,
) = texts != null && e is Expr.Name && e.name == STRINGS && lookup(STRINGS, s) is Ref.Slot

internal fun Compiler.text(
    name: String,
    pos: Int,
): Expr = texts!![name] ?: fail("strings has no $name; add it to en { }", pos)

/** `str.items(count)`: the text that takes values, applied to them. */
internal fun Compiler.textCall(
    e: Expr.Call,
    s: Scope,
): Ev {
    val f = text(e.name, e.pos) as? Expr.Lambda ?: fail("str.${e.name} is text; it takes no values: str.${e.name}", e.pos)
    val args = e.args.drop(1).map { ex(it, s) }
    val n = f.params.size
    if (args.size != n || e.named.isNotEmpty()) fail("str.${e.name} takes $n value${if (n == 1) "" else "s"}, like str.${e.name}(${f.params.joinToString()})", e.pos)
    val body = ex(f.body, Scope(root, f.params))
    return Ev(null) { env -> body(Env(env.host, env, Array(n) { args[it](env) })) }
}

internal fun Compiler.let(d: Decl.Let): Global {
    val v = d.value
    if (v is Expr.Call && v.name in setOf("history", "prev")) {
        val of = v.args.getOrNull(0) ?: fail("${v.name}(value) needs a value", v.pos)
        return if (v.name == "history") {
            val keep = v.args.getOrNull(1)?.let { constant(it, "history length").num()?.toInt() } ?: 60
            Global.Sampled(d.name, ex(of, root), keep.coerceIn(2, Builtins.MAX_LIST), prev = false, persist = d.persist)
        } else {
            if (d.persist) fail("only history(...) and state persist; prev(...) refills from the next sample", d.pos)
            Global.Sampled(d.name, ex(of, root), 2, prev = true)
        }
    }
    if (d.persist) fail("a let is recomputed from what it reads; persist a state or a history(...) instead", d.pos)
    return Global.Let(d.name, ex(v, root))
}
