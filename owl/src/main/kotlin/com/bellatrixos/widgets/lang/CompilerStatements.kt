package com.bellatrixos.widgets.lang

import com.bellatrixos.widgets.lang.Compiler.Ref
import com.bellatrixos.widgets.lang.Compiler.Scope
import java.util.Base64
import kotlin.reflect.KMutableProperty0
import com.bellatrixos.widgets.lang.Compiler.Companion.VALUE
import com.bellatrixos.widgets.lang.Compiler.Companion.NUMBER

internal fun Compiler.prop(
    p: Prop,
    scope: Scope,
): Ev = enumOrNull(p.name, p.value) ?: ex(p.value, scope)

internal fun Compiler.handler(
    h: Handler,
    scope: Scope,
    params: List<String> = HANDLER_PARAMS[h.name].orEmpty(),
): Action {
    val inner = Scope(scope, params)
    val outer = handlerName
    handlerName = h.name
    val run =
        try {
            chancy { block(h.stmts, inner) }
        } finally {
            handlerName = outer
        }
    return Action(params) { env, values ->
        val e = if (params.isEmpty()) env else env.child(*Array(params.size) { values.getOrElse(it) { Null } })
        // Handlers run from touch events: a failure is reported, never thrown into the UI.
        try {
            env.host.budget.run { run(e) }
        } catch (x: RuntimeException) {
            env.host.report("${h.name}: ${x.message ?: x}")
        }
    }
}

/** Handler statements, in order. A `let` opens a frame that the statements after it in its block see. */
internal fun Compiler.block(
    stmts: List<Stmt>,
    scope: Scope,
): (Env) -> Unit {
    val steps = ArrayList<(Env) -> Env>()
    var s = scope
    for (st in stmts) {
        when (st) {
            is Stmt.Let -> {
                since(HANDLER_LET, st.pos)
                // One name, one meaning: a let named like a state would read as the let but assign the state.
                if (st.name in slots || lookup(st.name, s) != null) fail("'${st.name}' is already a name here; give the let a name of its own", st.pos)
                val v = ex(st.value, s)
                s = Scope(s, listOf(st.name))
                steps += { env -> env.child(v(env)) }
            }
            is Stmt.If -> {
                since(HANDLER_IF, st.pos)
                val cond = ex(st.cond, s)
                val then = block(st.then, s)
                val orElse = block(st.orElse, s)
                steps += { env ->
                    if (cond(env).truthy) then(env) else orElse(env)
                    env
                }
            }
            else -> {
                val run = statement(st, s)
                steps += { env ->
                    run(env)
                    env
                }
            }
        }
    }
    return { env -> steps.fold(env) { e, step -> step(e) } }
}

/** An assignment or an action. */
internal fun Compiler.statement(
    s: Stmt,
    scope: Scope,
): (Env) -> Unit {
    return when (s) {
        is Stmt.Assign -> {
            val slot = slots[s.name]
            // A state wins, even with a local of its name in reach (onChange: value = value): widgets did that before owl 9.
            if (s.name !in states && lookup(s.name, scope) is Ref.Local) fail("'${s.name}' is a let or a value given to the handler, not a state, so it can't be assigned", s.pos)
            if (slot == null || s.name !in states) {
                fail(if (slot == null) "unknown state '${s.name}'; declare it with: state ${s.name} = ..." else "'${s.name}' isn't a state and can't be assigned", s.pos)
            }
            val call = s.value as? Expr.Call
            if (call?.name == "run") {
                // result = run("..."): the output arrives later, when the command finishes.
                if (call.args.size != 1 || call.named.isNotEmpty()) fail("run takes one command", call.pos)
                val command = ex(call.args[0], scope)
                listCommand(call.args[0], command, scope, "run(…)")
                guest = true
                val run: (Env) -> Unit = { env -> env.host.runInto(command(env).toString(), slot) }
                run
            } else if (call?.name == "post") {
                post(call, scope, slot)
            } else if (call?.name == "shortcuts") {
                // s = shortcuts(key): they load off the main thread, and arrive in the state.
                if (call.args.size != 1 || call.named.isNotEmpty()) fail("shortcuts takes an app's key", call.pos)
                since("shortcuts", call.pos)
                val key = ex(call.args[0], scope)
                commands += "read an app's shortcuts (the actions its long-press menu offers)"
                val run: (Env) -> Unit = { env -> env.host.shortcutsInto(key(env).toString(), slot) }
                run
            } else {
                val v = ex(s.value, scope)
                val run: (Env) -> Unit = { env -> env.host.write(slot, v(env)) }
                run
            }
        }
        is Stmt.Do -> {
            val call = s.call as Expr.Call
            if (call.name == "post") return post(call, scope, null)
            if (call.name == "send") return send(call, scope)
            if (call.name == "shortcuts") fail("shortcuts(...) puts an app's shortcuts into a state, when they've loaded: menuShortcuts = shortcuts(a.key)", call.pos)
            val arity = Builtins.actions[call.name] ?: fail("'${call.name}' isn't an action (${Builtins.actions.keys.joinToString()})", call.pos)
            if (call.args.size !in arity) fail("${call.name} takes ${arity.first}-${arity.last} values", call.pos)
            val args = call.args.map { ex(it, scope) }
            ACTION_WORDS[call.name]?.let { w ->
                val c = (args.firstOrNull()?.const as? Str)?.v
                if (c != null && c !in w.words && !(w.numbers && c.toDoubleOrNull() != null)) fail(w.message, call.pos)
                w.forms[c]?.let { (arity, usage) -> if (call.args.size !in arity) fail("it's $usage", call.pos) }
                // A word newer than its action, like notification("reply"), needs the level it came with.
                if ("${call.name}(\"$c\")" in SINCE) since("${call.name}(\"$c\")", call.pos)
            }
            since(call.name, call.pos)
            if (call.name == "web" && webAt == null) webAt = call.pos
            // notification(...) with one value or three is a word from owl 13, even when the word isn't written out.
            if (call.name == "notification" && call.args.size != 2) since("notification(\"action\")", call.pos)
            // A written-out brightness; one from a value, like a Slider's, can't be told from on and off here.
            if (call.name == "torch" && (args[0].const is Num || (args[0].const as? Str)?.v?.toDoubleOrNull() != null)) since(TORCH_LEVEL, call.pos)
            // One from a value counts too: it couldn't run on an older launcher.
            if (call.name == "haptic" && call.args.isNotEmpty()) since(HAPTIC_STRENGTH, call.pos)
            if (call.name == "volume" && call.args.size == 2) {
                (args[1].const as? Str)?.v?.let { if (it !in VOLUME_STREAMS) fail("volume's stream is ${VOLUME_STREAMS.joinToString()}", call.args[1].pos) }
                since(VOLUME_STREAM, call.pos)
            }
            // Both act as the user in other apps: the reviewer sees which a widget does, and with what text.
            if (call.name == "notification") {
                when ((args[0].const as? Str)?.v) {
                    "reply" -> commands += "reply to notifications as you: " + ((args[2].const as? Str)?.v ?: "text built from widget values")
                    "action" -> commands += "press the buttons on notifications"
                    null -> if (call.args.size == 3) commands += "press the buttons on notifications, or reply to them as you with text built from widget values"
                }
            }
            if (call.name == "sound") webFile(call.args[0], scope, "sound")
            if (call.name == "pressKey") {
                (args[0].const as? Str)?.v?.let { if (KeyNames.combo(it) == null) fail(KeyNames.help, call.args[0].pos) }
                commands += "press keys in the Linux window you're typing in: " + ((args[0].const as? Str)?.v ?: "keys built from widget values")
            }
            if (call.name == "typeText") commands += "type into the Linux window you're typing in: " + ((args[0].const as? Str)?.v ?: "text built from widget values")
            if (call.name == "pickImages") {
                // The picker would cover the node before the finger lifts: home then sees a long press under it.
                if (handlerName == "onPress" || handlerName == "onRelease") fail("pickImages() opens Android's photo picker over the widget, before the finger lifts: put it in onTap", call.pos)
                commands += "paste images you pick on Android into the Linux window you're typing in"
            }
            if (call.name == "speech") {
                // It hands what's heard to the source, not back to the handler.
                if (speechSources.isEmpty()) {
                    fail("speech(...) needs a source to hear with: source said = android.speech, then said.text, or on said.final { ... }", call.pos)
                }
                // Starting may ask for the microphone, over the widget before the finger lifts: home then sees a long press.
                val word = (args[0].const as? Str)?.v
                if ((handlerName == "onPress" || handlerName == "onRelease") && word !in SPEECH_ANYWHERE) {
                    fail("speech(\"${word ?: "…"}\") may ask for the microphone over the widget before the finger lifts: start it in onTap", call.pos)
                }
                // The microphone opens only for a touch, never on a timer or a fetched value.
                if (TriggerKind.entries.any { it.word == handlerName } && word != null && word !in SPEECH_ANYWHERE) fail("speech(\"$word\") works in onTap, not in a trigger; stop and cancel work anywhere", call.pos)
            }
            if (call.name == "airpods") commands += AIRPODS_COMMAND
            if (call.name in ASKS && (args.getOrNull(0)?.const as? Str)?.v == "request") {
                val ask = "${call.name}(\"request\")"
                // Asking for what nothing reads: what it allows is only in the source.
                if (androidSources(call.name).isEmpty()) fail("$ask asks for what source x = android.${call.name} reads: declare it, then x.granted says whether it's allowed", call.pos)
                // The permission dialog covers the widget before the finger lifts, and comes only for a touch.
                if (handlerName == "onPress" || handlerName == "onRelease") fail("$ask opens Android's permission dialog over the widget before the finger lifts: put it in onTap", call.pos)
                if (TriggerKind.entries.any { it.word == handlerName }) fail("$ask works in onTap, not in a trigger: Android asks only when you tap", call.pos)
            }
            if (call.name == "latch") (args.getOrNull(1)?.const as? Str)?.v?.let { if (it !in KeyNames.hows) fail("latch's second value is ${KeyNames.hows.joinToString()}", call.args[1].pos) }
            if (call.name == "screen" || call.name == "close") screenAction = screenAction ?: call.pos
            if (call.name == "screen") openScreen = openScreen ?: call.pos
            // The reviewer sees what a widget would ask, as it sees a command.
            // Uninstalling and removing take apps away: the reviewer sees which entries a widget uses.
            if (call.name == "appAction") commands += "act on an app from the drawer's menu: " + ((args[0].const as? Str)?.v ?: "any of its entries")
            if (call.name == "ask") commands += (args[0].const as? Str)?.v?.let { "ask the agent: $it" } ?: "ask the agent something built from widget values"
            if (call.name in setOf("run", "terminal", "app")) {
                listCommand(call.args[0], args[0], scope, "${call.name}(…)")
                // A tap on terminal(...) or app(...) without Linux offers to install it; run(...) would fail unseen.
                if (call.name == "run") guest = true
            }
            val run: (Env) -> Unit = { env -> env.host.act(call.name, args.map { it(env) }) }
            run
        }
        // block() takes the others.
        is Stmt.If, is Stmt.Let -> throw IllegalStateException("not a single statement")
    }
}

/**
 * `post(url, body, headers)`, or `x = post(...)` to get the answer into the state [slot]: an HTTP POST
 * (or `method:`'s PUT, PATCH or DELETE) from Android. Its URLs are listed like http(...)'s, as "http POST <url>".
 */
internal fun Compiler.post(
    call: Expr.Call,
    scope: Scope,
    slot: Int?,
): (Env) -> Unit {
    if (call.args.size !in 1..3) fail("post(\"https://...\", body, headers) takes a URL, optionally a body and a map of headers", call.pos)
    onlyNamed(call, "pin", "method")
    since("post", call.pos)
    // A constant, so the reviewer reads what it does: "http DELETE https://…".
    val method =
        call.named.firstOrNull { it.first == "method" }?.second?.let { m ->
            since(POST_METHOD, m.pos)
            (constant(m, "method") as? Str)?.v?.uppercase()?.takeIf { it in POST_METHODS }
                ?: fail("method: is one of ${POST_METHODS.joinToString { "\"$it\"" }}", m.pos)
        } ?: "POST"
    val (url, body, headers) =
        request(call.args[0], scope) {
            Triple(
                requestUrl("http $method", "post", call.args[0], scope),
                call.args.getOrNull(1)?.let { withSecrets { ex(it, scope) } },
                call.args.getOrNull(2)?.let { withSecrets { ex(it, scope) } },
            )
        }
    val pin = pin(call, url, scope)
    return { env ->
        val target = url(env)
        // Like any action whose value hasn't loaded: a null URL sends nothing.
        if (target != Null) {
            env.host.post(target.toString(), body?.invoke(env) ?: Null, headers?.invoke(env).textFields(), slot, method, pin?.invoke(env).textOrNull())
        }
    }
}

/**
 * `send(source, message)`: a message on a ws(...) source's connection, a map or list as JSON. A secret may go
 * into it, as into a request's body, bound to the servers the source connects to.
 */
internal fun Compiler.send(
    call: Expr.Call,
    scope: Scope,
): (Env) -> Unit {
    if (call.args.size != 2 || call.named.isNotEmpty()) fail("send(source, message) takes a ws(...) source and a message", call.pos)
    since("send", call.pos)
    val slot = wsSlot(call.args[0], scope) ?: fail("send's first value is a ws(...) source, by its name: send(feed, {type: \"hello\"})", call.args[0].pos)
    val url = wsUrl(slot)
    val message = request(url, root) { withSecrets { ex(call.args[1], scope) } }
    return { env -> env.host.send(slot, message(env)) }
}

/**
 * Lists a command for the reviewer, and its text for [scripts]. Fixed text as it is; put together while
 * the widget runs, its [shapes] when every value goes in through sh(...) where quoting holds, and
 * "[what] built from widget values" when one doesn't: then it could run anything.
 */
internal fun Compiler.listCommand(
    e: Expr,
    ev: Ev,
    s: Scope,
    what: String,
    prefix: String = "",
) {
    (reviewed(e, s) as? Str)?.v?.let {
        scripts += it
        commands += prefix + it
        return
    }
    val shapes = shapes(e, s)?.takeIf { it.all(ShellWords::quotable) }
    if (shapes == null) {
        commands += "$prefix$what built from widget values"
        return
    }
    for (shape in shapes) {
        // For ShellWords, a value is a word it skips, like a variable.
        scripts += shape.replace(VALUE, "\"\$v\"").replace(NUMBER, "0")
        commands += prefix + shape
    }
}
