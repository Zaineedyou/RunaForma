package com.bellatrixos.widgets.lang

import com.bellatrixos.widgets.lang.Compiler.Companion.LINUX
import com.bellatrixos.widgets.lang.Compiler.Companion.compile
import com.bellatrixos.widgets.lang.Compiler.Ref
import com.bellatrixos.widgets.lang.Compiler.Scope
import java.util.Base64
import kotlin.reflect.KMutableProperty0

internal fun Compiler.ex(
    e: Expr,
    s: Scope,
): Ev =
    when (e) {
        is Expr.Lit -> Ev.of(e.value)
        is Expr.Name -> name(e, s)
        is Expr.Interp -> {
            val parts = e.parts.map { ex(it, s) }
            // Values are trimmed (command output ends in newlines); the literal text around them isn't.
            val literal = BooleanArray(e.parts.size) { e.parts[it].let { p -> p is Expr.Lit && p.value is Str } }
            val whole = wholeOnly
            fold(parts) { env ->
                val sb = StringBuilder()
                for (i in parts.indices) {
                    val v = parts[i](env)
                    if (whole && v == Null) return@fold Null
                    sb.append(if (literal[i]) v.toString() else v.text())
                    checkText(sb.length)
                }
                Str(sb.toString())
            }
        }
        is Expr.ListLit -> {
            val items = e.items.map { ex(it, s) }
            fold(items) { env -> Lst(items.map { it(env) }) }
        }
        is Expr.MapLit -> {
            val keys = e.entries.map { it.first }
            val vals = e.entries.map { ex(it.second, s) }
            fold(vals) { env -> Obj(LinkedHashMap<String, Value>().apply { keys.forEachIndexed { i, k -> put(k, vals[i](env)) } }) }
        }
        is Expr.Unary -> {
            val a = ex(e.e, s)
            if (e.op == "!") {
                fold(listOf(a)) { env -> bool(!a(env).truthy) }
            } else {
                val slow = fold(listOf(a)) { env -> a(env).num()?.let { Num(-it) } ?: Null }
                if (numberish(a)) fastOf(a).let { x -> numeric(slow) { env -> -x.of(env) } } else slow
            }
        }
        is Expr.Binary -> {
            // `token == null` says whether it's set, which a widget shows (sign in, or the data).
            val check = (e.op == "==" || e.op == "!=") && (isSecret(e.a, s) && isUnset(e.b) || isSecret(e.b, s) && isUnset(e.a))
            val (a, b) = if (check) checking { ex(e.a, s) to ex(e.b, s) } else ex(e.a, s) to ex(e.b, s)
            when (e.op) {
                // Like JS: `x || "none"` gives x when it's set.
                "&&" -> fold(listOf(a, b)) { env -> a(env).let { if (!it.truthy) it else b(env) } }
                "||" -> fold(listOf(a, b)) { env -> a(env).let { if (it.truthy) it else b(env) } }
                "??" -> fold(listOf(a, b)) { env -> a(env).let { if (it != Null) it else b(env) } }
                else -> {
                    val op = Builtins.operator(e.op)
                    arithmetic(e.op, a, b, fold(listOf(a, b)) { env -> op(a(env), b(env)) })
                }
            }
        }
        is Expr.Cond -> {
            val c = ex(e.c, s)
            val a = ex(e.a, s)
            val b = ex(e.b, s)
            when {
                c.const != null -> if (c.const.truthy) a else b
                // `(j < 3 ? 2 : 1) * p` stays on the fast path: each branch is already a boundary of its own.
                numberish(a) && numberish(b) -> {
                    val x = fastOf(a)
                    val y = fastOf(b)
                    Ev(null, { env -> if (c(env).truthy) a(env) else b(env) }, Fast { env -> if (c(env).truthy) x.of(env) else y.of(env) })
                }
                else -> Ev(null) { env -> if (c(env).truthy) a(env) else b(env) }
            }
        }
        is Expr.Member -> {
            if (isTexts(e.e, s) && text(e.name, e.pos) is Expr.Lambda) {
                val n = (text(e.name, e.pos) as Expr.Lambda).params.size
                fail("str.${e.name} takes $n value${if (n == 1) "" else "s"}: str.${e.name}(…)", e.pos)
            }
            val o = ex(e.e, s)
            fold(listOf(o)) { env -> Builtins.member(o(env), e.name) }
        }
        is Expr.Index -> {
            val o = ex(e.e, s)
            val i = ex(e.index, s)
            fold(listOf(o, i)) { env -> Builtins.index(o(env), i(env)) }
        }
        is Expr.Call -> call(e, s)
        is Expr.Lambda -> {
            val inner = Scope(s, e.params)
            val body = ex(e.body, inner)
            val n = e.params.size
            Ev(null) { env ->
                Fn(n) { args ->
                    env.host.budget.tick()
                    // Not env.child(*...): spreading would copy the array.
                    body(Env(env.host, env, Array<Value>(n) { args.getOrElse(it) { Null } }))
                }
            }
        }
    }

internal fun Compiler.name(
    e: Expr.Name,
    s: Scope,
): Ev {
    when (val ref = lookup(e.name, s)) {
        is Ref.Local -> return Ev(null) { env -> env.local(ref.depth, ref.index) }
        is Ref.Slot -> {
            // Never shown, run or copied: on screen or in Linux, it would be out.
            if (e.name in secrets) sent?.add(e.name)
            if (e.name in secrets && !secretOk) {
                fail(
                    "${e.name} is a secret: it goes only into http(...)'s and post(...)'s headers and body, written out in them, not through a let " +
                        "({Authorization: \"Bearer \${${e.name}}\"}), into their URL as enc(${e.name}), or into ${e.name} == null, != null or != \"\"",
                    e.pos,
                )
            }
            // A let folded to a constant (`let C = 32`, `let BOX = cube()`) and an asset (a fixed name) read as their
            // value: no read through the host, which in the app goes through Compose's state on every use, and what
            // uses them folds too.
            if (!reviewing) {
                when (val g = globals.getOrNull(ref.index)) {
                    is Global.Let -> g.value.const?.let { return Ev.of(it) }
                    is Global.Asset -> return Ev.of(g.value)
                    else -> {}
                }
            }
            return Ev(null) { env -> env.host.read(ref.index) }
        }
        null -> {}
    }
    Builtins.constants[e.name]?.let { return Ev.of(it) }
    if (e.name in Builtins.theme) return Ev.of(Col(e.name, 0xff888888.toInt()))
    if (e.name == "time") {
        animated = true
        return Ev(null, { env -> Num(env.host.time()) }, Fast { env -> env.host.time() })
    }
    // A widget's screen always ends above the navigation bar; only an app with `edge` runs under it.
    if (e.name == "screenInset" && ast.kind != OwlKind.App && !(isFace && inScreen != true)) {
        fail("screenInset is for apps with edge: true and faces; a widget's screen ends above the navigation bar", e.pos)
    }
    // Only an app with statusBar: false and a face with edge: true run up to the top edge; a widget's screen stays clear of it.
    if (e.name == "screenTop" && ast.kind != OwlKind.App && !(edgeFace && inScreen != true)) {
        fail("screenTop is for apps with statusBar: false and faces with edge: true; anything else starts below the status bar", e.pos)
    }
    // Only a face with edge: true runs under a cutout or navigation bar at the side.
    if ((e.name == "screenLeft" || e.name == "screenRight") && !(edgeFace && inScreen != true)) {
        fail("${e.name} is for faces with edge: true, which run under a camera cutout or navigation bar at the side", e.pos)
    }
    // Not reserved: widgets that already declare `rows` or `cols` keep their own.
    if (e.name in TILE || e.name == LINUX) {
        since(e.name, e.pos)
        return Ev(null) { env -> env.host.tile(e.name) }
    }
    if (e.name == QUERY) {
        if (ast.kind != OwlKind.Panel) fail("query is the prompt bar's text, which only a panel has", e.pos)
        since(QUERY, e.pos)
        return Ev(null) { env -> env.host.tile(QUERY) }
    }
    ENUMS.entries.firstOrNull { e.name in it.value }?.let { (prop, _) ->
        fail("'${e.name}' isn't a value here: a word like it stands alone, as in $prop: ${e.name}; in an expression, quote it: x ? \"${e.name}\" : …", e.pos)
    }
    fail("unknown name '${e.name}'" + (letHint(e.name, s)?.let { ": $it" } ?: ""), e.pos)
}

/** Why a let by this name can't be read from here, when there is one. */
internal fun Compiler.letHint(
    name: String,
    scope: Scope,
): String? {
    val below = "it's declared below; a let reads only the lets above it, so move it up"
    var f: Scope? = scope
    while (f != null) {
        if (name in f.names.subList(f.visible, f.names.size)) return below
        f = f.parent
    }
    if (ast.body.decls.any { it is Decl.Let && it.name == name }) return below
    if (name in nodeLets) {
        return "it's a let inside a node, which only the nodes inside that one see, not the node's own properties or anything outside it; put the let on the parent"
    }
    return null
}

/** Evaluates at compile time when every input is constant. */
internal fun Compiler.fold(
    inputs: List<Ev>,
    f: (Env) -> Value,
): Ev {
    if (inputs.all { it.const != null }) {
        return runCatching { Ev.of(f(Env.root(constHost))) }.getOrElse { Ev(null, f) }
    }
    return Ev(null, f)
}

internal fun Compiler.call(
    e: Expr.Call,
    s: Scope,
): Ev {
    // str.count(n) is a text that takes values; get(str, key) and the like are the built-ins they are.
    if (e.args.isNotEmpty() && isTexts(e.args[0], s) && (e.name in texts!! || e.name !in Builtins.all)) return textCall(e, s)
    if (e.name == "speech") fail("speech(...) is an action and gives nothing back: tap with onTap: speech(\"toggle\"), and read what's heard from source said = android.speech", e.pos)
    if (e.name in Builtins.actions) fail("${e.name}(...) is an action; use it in a handler like onTap", e.pos)
    if (e.name in setOf("history", "prev")) fail("${e.name}(...) keeps samples over time, so it only works as: let x = ${e.name}(...)", e.pos)
    if (e.name in setOf("cmd", "stream", "http", "file")) fail("${e.name}(...) is a source: source x = ${e.name}(\"...\")", e.pos)
    val b =
        Builtins.all[e.name] ?: run {
            val isLet = ast.body.decls.any { it is Decl.Let && it.name == e.name } || e.name in nodeLets || lookup(e.name, s) is Ref.Local
            val hint = if (isLet) ": '${e.name}' is a let, and a let can't be called; write the expression out where it's used, or make a component for nodes you repeat" else ""
            fail("unknown function '${e.name}'$hint", e.pos)
        }
    since(e.name, e.pos)
    if (e.name == "fmtTime" && e.args.size > 2) since(FMT_TIME_ZONE, e.pos)
    if (e.name == "flatten" && e.args.size > 1) since(FLATTEN_DEPTH, e.pos)
    if ((e.name == "random" || e.name == "shuffle" && e.args.size == 1) && !chance) {
        fail(
            if (e.name == "random") {
                "random() gives a new number each time it's read; set a state with it in a handler, like onTap: roll = random(1, 6), or use hash(seed, i) in a let"
            } else {
                "shuffle(list) shuffles anew each time it's read; give it a seed, shuffle(list, seed), with the seed a state set to random(1000000) in a handler"
            },
            e.pos,
        )
    }
    if (e.named.isNotEmpty()) fail("${e.name} takes no named arguments", e.named[0].second.pos)
    if (e.args.size < b.min || e.args.size > b.max) {
        fail("${e.name} takes ${if (b.min == b.max) "${b.min}" else "${b.min}-${b.max}"} arguments, not ${e.args.size}", e.pos)
    }
    // The language the file is compiled for, the one strings picks: a launcher recompiles when the phone's changes.
    if (e.name == "lang") return Ev.of(Str(language))
    // A secret in a request's URL, as enc(token): see [requestUrl].
    val urlSecret = (e.args.singleOrNull() as? Expr.Name)?.takeIf { e.name == "enc" && inUrl && isSecret(it, s) }
    val args = if (urlSecret != null) listOf(withSecrets { ex(urlSecret, s) }) else e.args.map { ex(it, s) }
    val impl = b.impl
    val run: (Env) -> Value = { env ->
        env.host.budget.tick()
        try {
            impl(Args(List(args.size) { args[it](env) }, env.host))
        } catch (x: WidgetError) {
            throw x
        } catch (x: RuntimeException) {
            throw WidgetError("${e.name}: ${x.message}")
        }
    }
    if (b.pure && args.all { it.const != null }) {
        return runCatching { Ev.of(run(Env.root(constHost))) }.getOrElse { x -> fail(x.message ?: "can't evaluate", e.pos) }
    }
    return numericCall(e.name, args, Ev(null, run))
}
