package com.bellatrixos.widgets.lang

import com.bellatrixos.widgets.lang.Compiler.Companion.MAX_BROWSERS
import com.bellatrixos.widgets.lang.Compiler.Companion.MAX_NODES
import com.bellatrixos.widgets.lang.Compiler.Companion.shaderReadsTime
import com.bellatrixos.widgets.lang.Compiler.Component
import com.bellatrixos.widgets.lang.Compiler.Scope
import java.util.Base64
import kotlin.reflect.KMutableProperty0

internal fun Compiler.item(
    it: Item,
    scope: Scope,
    mode: Children,
): WNode =
    when (it) {
        is Item.If -> {
            noProps(it.then, "if")
            it.orElse?.let { b -> noProps(b, "else") }
            WNode.If(ex(it.cond, scope), items(it.then.items, scope, mode), it.orElse?.let { b -> items(b.items, scope, mode) }.orEmpty(), it.pos)
        }
        is Item.For -> {
            noProps(it.body, "for")
            val list = ex(it.list, scope)
            val inner = Scope(scope, listOfNotNull(it.name, it.index ?: "\u0000index"))
            repeated++
            val body =
                try {
                    items(it.body.items, inner, mode)
                } finally {
                    repeated--
                }
            WNode.For(list, it.key?.let { k -> ex(k, inner) }, body, it.pos)
        }
        is Item.Let -> error("lets are gathered by items()")
        is Item.Call -> {
            if (mode != Children.DRAW) fail("${it.call.name}(...) draws, so it goes inside a Canvas", it.pos)
            draw(it, scope)
        }
        is Item.Node -> {
            if (mode == Children.DRAW) fail("a Canvas holds drawing calls like circle(...), not nodes", it.pos)
            element(it, scope)
        }
    }

internal fun Compiler.draw(
    it: Item.Call,
    scope: Scope,
): WNode.Draw {
    val c = it.call
    val op = DRAW[c.name] ?: fail("unknown drawing call '${c.name}' (${DRAW.keys.joinToString()})", c.pos)
    if (c.args.size !in op.arity) fail("${c.name} takes ${op.arity.first}${if (op.arity.last != op.arity.first) "-${op.arity.last}" else ""} values", c.pos)
    if (op.group && it.body == null) fail("${c.name}(...) wraps drawing calls: ${c.name}(...) { ... }", c.pos)
    if (!op.group && it.body != null) fail("${c.name}(...) takes no { } body", c.pos)
    for ((k, v) in c.named) if (k !in DRAW_NAMED) fail("unknown option '$k' (${DRAW_NAMED.joinToString()})", v.pos)
    // A scene's and a model's options are theirs alone, and theirs are only those.
    val own = if (c.name == "scene") SCENE_NAMED else if (c.name == "model") MODEL_NAMED else null
    for ((k, v) in c.named) {
        if (own != null && k !in own) fail("${c.name} takes ${own.joinToString()}, not '$k'", v.pos)
        if (own == null && k != "color" && (k in SCENE_NAMED || k in MODEL_NAMED)) fail("'$k' is an option of scene(...) or model(...)", v.pos)
    }
    when {
        c.name == "model" && !inScene -> fail("model(...) draws in 3D, so it goes inside scene(camera) { ... }", c.pos)
        c.name == "scene" && inScene -> fail("a scene can't hold another scene", c.pos)
        inScene && c.name != "model" -> fail("a scene holds model(...) calls; draw ${c.name}(...) on the Canvas after the scene, over it", c.pos)
    }
    since(c.name, c.pos)
    if (c.name == "image") webFile(c.args[0], scope, "image")
    if (c.name == "text" && c.named.any { it.first in TEXT_STYLE }) since(CANVAS_TEXT_STYLE, c.pos)
    c.named.firstOrNull { it.first == "font" }?.let { font(it.second, scope) }
    if (c.name == "text") c.args.firstOrNull()?.let { spanFonts(it, scope) }
    nodes++
    return WNode.Draw(
        c.name,
        c.args.map { a -> ex(a, scope) },
        c.named.associate { (k, v) -> k to (enumOrNull(k, v) ?: ex(v, scope)) },
        it.body?.let { b ->
            noProps(b, c.name)
            val scene = c.name == "scene"
            if (scene) inScene = true
            try {
                items(b.items, scope, Children.DRAW)
            } finally {
                if (scene) inScene = false
            }
        },
        it.pos,
    )
}

internal fun Compiler.element(
    n: Item.Node,
    scope: Scope,
): WNode {
    if (++nodes > maxNodes) fail("more than $maxNodes nodes; ${if (maxNodes == MAX_NODES) "widgets" else "screens and faces"} should stay small", n.pos)
    if (n.type == "screen") fail("screen { } goes at the top of the widget, next to its nodes", n.pos)
    val body = n.body
    body.decls.firstOrNull()?.let { fail("declarations belong at the top of the widget", it.pos) }
    components[n.type]?.let { return use(n, it, scope) }
    val kind = KINDS[n.type] ?: fail("unknown node '${n.type}' (${(KINDS.keys + components.keys).joinToString()})", n.pos)

    val props = HashMap<String, Ev>()
    for (p in body.props) {
        if (p.name !in kind.props && p.name !in COMMON) fail("${n.type} has no property '${p.name}' (${(kind.props + COMMON).joinToString()})", p.pos)
        if (p.name in props) fail("'${p.name}' is set twice", p.pos)
        // On a tile it would raise the keyboard whenever its page shows; in a component the launcher ignores it there.
        if (p.name == "focus" && inScreen == false) fail("focus only works in a screen { }", p.pos)
        since("${n.type}.${p.name}", p.pos)
        if (p.name == "reverse" && body.props.none { it.name == "lazy" }) fail("reverse lists a lazy ${n.type} from its end: add lazy: true", p.pos)
        if (p.name == "background" && gradient(p.value)) since(GRADIENT_BACKGROUND, p.pos)
        if (p.name == "frost") since("frost", p.pos)
        if (p.name == "drag") {
            since("drag", p.pos)
            val axes = ENUMS.getValue("drag")
            if ((p.value as? Expr.Name)?.name !in axes) fail("drag is ${axes.joinToString(" or ")}", p.pos)
            if (body.handlers.none { it.name == "onDrag" }) fail("drag picks the direction onDrag follows: add onDrag", p.pos)
        }
        if (p.name == "ripple") {
            since("ripple", p.pos)
            if (body.handlers.none { it.name == "onTap" || it.name == "onLongPress" }) fail("ripple is the press shown on a node that takes taps: add onTap", p.pos)
        }
        if (p.name == "repeats") {
            since("repeats", p.pos)
            if (body.handlers.none { it.name == "onPress" }) fail("repeats runs onPress again while the finger stays down: add onPress", p.pos)
        }
        if (p.name == "font") font(p.value, scope)
        if (p.name == "spans") spanFonts(p.value, scope)
        props[p.name] = if (n.type == "Image" && p.name == "src") whole { prop(p, scope) } else prop(p, scope)
    }
    val handlers =
        body.handlers.associate { h ->
            if (h.name !in HANDLER_PARAMS) fail("unknown handler '${h.name}' (${HANDLER_PARAMS.keys.joinToString()})", h.pos)
            if (h.name == "onKey") fail("onKey goes at the top of a panel, next to onSubmit", h.pos)
            if (h.name == "onDragEnd" && body.handlers.none { it.name == "onDrag" }) fail("onDragEnd runs when an onDrag drag ends: add onDrag", h.pos)
            HANDLER_KINDS[h.name]?.let { kinds -> if (n.type !in kinds) fail("${h.name} only works on ${kinds.joinToString(" and ")}", h.pos) }
            if (h.name == "onPull" && body.props.none { it.name == "lazy" || n.type == "Column" && it.name == "scroll" }) {
                fail("onPull runs when a list is pulled down past its top: add ${if (n.type == "Column") "scroll: true or " else ""}lazy: true", h.pos)
            }
            if (h.name == "onLongPress" && inScreen == false && !isFace) {
                fail("long-press on a tile belongs to the home screen, which lifts it to move and resize it; onLongPress works in faces, apps and a screen { }", h.pos)
            }
            since(h.name, h.pos)
            h.name to handler(h, scope)
        }
    val animations =
        body.animations.associate { a ->
            if (a.name !in ANIMATABLE) fail("'${a.name}' can't animate (${ANIMATABLE.joinToString()})", a.pos)
            if (a.name == "offset") since(ANIMATE_OFFSET, a.pos)
            a.name to ex(a.value, scope)
        }
    since(n.type, n.pos)
    // A tap outside or Back asks it to close; without a handler for that, nothing could.
    if (n.type == "Popup" && "onDismiss" !in handlers) fail("a Popup needs onDismiss, run when a tap outside it or Back closes it: onDismiss: open = false", n.pos)
    if (n.type == "Terminal") {
        terminal = true
        val command = props["command"]
        if (command == null) {
            commands += "a terminal running the login shell"
        } else {
            listCommand(body.props.first { it.name == "command" }.value, command, scope, "Terminal command")
        }
        guest = true
    }
    if (n.type == "Browser") {
        browser = true
        if (repeated > 0) fail("a Browser can't go inside a for or a component: its page is the node's, so each copy would close the others'; write it out, two at most", n.pos)
        // A home tile's or a face's only: elsewhere nothing gives its touches back to home or lets Back reach its history.
        if (inScreen != false || (ast.kind != OwlKind.Widget && ast.kind != OwlKind.Face)) {
            fail("a Browser goes on a widget's tile or a face, not in a screen { }, an app, a panel or the key bar", n.pos)
        }
        if (++browsers > MAX_BROWSERS) {
            fail("a widget has room for $MAX_BROWSERS Browsers, each a web view of its own: show another page by setting a Browser's url instead", n.pos)
        }
        val url = body.props.firstOrNull { it.name == "url" } ?: fail("a Browser needs a url: \"https://host/page\"", n.pos)
        browserUrl(url.value, props.getValue("url"), scope)
    }
    if (n.type == "Image") body.props.firstOrNull { it.name == "src" }?.let { webFile(it.value, scope, "image") }
    // A shader animates only if its code reads `time`; code that's worked out at run time might.
    if (n.type == "Shader") {
        val code = props["code"]?.const
        body.props.firstOrNull { it.name == "code" }?.let { p ->
            val texts = shaderTexts(p.value, scope)
            shaders += texts ?: listOf(null)
            // An image to sample, or an array uniform: older launchers pass neither.
            for (t in texts.orEmpty()) {
                if (SHADER_IMAGE_RE.containsMatchIn(t)) since(SHADER_IMAGE, p.pos)
                if (SHADER_ARRAY_RE.containsMatchIn(t)) since(SHADER_ARRAY, p.pos)
            }
        }
        if (code == null || shaderReadsTime(code.toString())) animated = true
    }
    if (kind.children == Children.NONE && body.items.isNotEmpty()) fail("${n.type} can't hold other nodes", body.items[0].pos)
    val children =
        when (kind.children) {
            Children.NONE -> emptyList()
            Children.UI -> items(body.items, scope, Children.UI)
            Children.DRAW -> items(body.items, Scope(scope, listOf("width", "height")), Children.DRAW)
        }
    return WNode.Element(n.type, props, handlers, animations, children, n.pos)
}

internal fun Compiler.use(
    n: Item.Node,
    c: Component,
    scope: Scope,
): WNode {
    val body = n.body
    if (body.items.isNotEmpty()) fail("${n.type} takes no child nodes", body.items[0].pos)
    if (body.handlers.isNotEmpty() || body.animations.isNotEmpty()) fail("put handlers and animate inside the component, or wrap it: Box { onTap: …; ${n.type} { … } }", n.pos)
    val given = body.props.associateBy { it.name }
    for (p in body.props) if (p.name !in c.params && p.name !in COMMON) fail("${n.type} has no parameter '${p.name}' (${c.params.joinToString()})", p.pos)
    val args =
        c.params.mapIndexed { i, name ->
            given[name]?.let { ex(it.value, scope) } ?: c.defaults[i] ?: fail("${n.type} needs '$name'", n.pos)
        }
    val wrapper = body.props.filter { it.name !in c.params }.associate { it.name to prop(it, scope) }
    body.props.firstOrNull { it.name == "frost" && it.name !in c.params }?.let { since("frost", it.pos) }
    body.props.firstOrNull { it.name == "drag" && it.name !in c.params }?.let { fail("drag goes on the node inside ${n.type} that has onDrag", it.pos) }
    body.props.firstOrNull { it.name == "ripple" && it.name !in c.params }?.let { fail("ripple goes on the node inside ${n.type} that has onTap", it.pos) }
    return WNode.Use(n.type, args, wrapper, c.body, n.pos)
}

/** Whether a background is written as a gradient, `linear(...)` or `radial(...)`, or chooses one: they need owl 10 there. */
internal fun Compiler.gradient(e: Expr): Boolean =
    when (e) {
        is Expr.Call -> e.name == "linear" || e.name == "radial"
        is Expr.Cond -> gradient(e.a) || gradient(e.b)
        is Expr.Binary -> e.op == "??" && (gradient(e.a) || gradient(e.b))
        else -> false
    }

internal fun Compiler.enumOrNull(
    name: String,
    e: Expr,
): Ev? {
    val options = ENUMS[name] ?: return null
    // The word, even when a let, state, source or parameter has its name: `align: top` beside
    // `source top` aligns rows instead of reading (and stringifying) the source in every one.
    if (e is Expr.Name && e.name in options) return Ev.of(Str(e.name))
    return null
}
