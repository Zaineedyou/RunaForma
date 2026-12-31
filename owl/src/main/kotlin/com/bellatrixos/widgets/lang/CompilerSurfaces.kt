package com.bellatrixos.widgets.lang

import com.bellatrixos.widgets.lang.Compiler.Companion.MAX_SCREEN_NODES
import java.util.Base64
import kotlin.reflect.KMutableProperty0

/** The screen { } block: its nodes, and its title if it sets one. */
internal fun Compiler.screen(n: Item.Node): Pair<List<WNode>, Ev?> {
    since("screen", n.pos)
    val body = n.body
    for (p in body.props) if (p.name != "title") fail("a screen only takes title (its nodes go inside it)", p.pos)
    body.handlers.firstOrNull()?.let { fail("handlers go on the nodes inside a screen", it.pos) }
    body.animations.firstOrNull()?.let { fail("animate belongs inside a node", it.pos) }
    nodes = 0
    maxNodes = MAX_SCREEN_NODES
    inScreen = true
    val tree = items(body.items, root, Children.UI)
    if (tree.isEmpty()) fail("a screen needs at least one node", n.pos)
    return tree to body.props.firstOrNull()?.let { ex(it.value, root) }
}

internal fun Compiler.reserve(
    name: String,
    pos: Int,
): Int {
    if (name in Builtins.theme || name in Builtins.constants || name == "time") fail("'$name' is a built-in name", pos)
    slots[name] = globals.size
    globals += null
    return globals.size - 1
}

/**
 * The extra keys: the bar over the soft keyboard while typing in a terminal, as tall as its nodes. The launcher
 * puts it there, and keeps it from taking focus, so the keyboard stays up; `pressKey(...)` and `latch(...)` reach the
 * terminal.
 */
internal fun Compiler.keybar(
    body: Body,
    meta: Map<String, Value>,
    level: Int,
    requires: Map<String, List<String>>,
    globals: List<Global>,
    triggers: List<Trigger>,
): Program {
    since(KEYBAR_FILE, 0)
    body.props.firstOrNull()?.let { fail("a key bar takes no properties; the launcher puts it over the keyboard, as tall as its nodes", it.pos) }
    body.handlers.firstOrNull()?.let { fail("handlers go on the keys inside, like onPress: pressKey(\"esc\")", it.pos) }
    body.items.firstOrNull { it is Item.Node && it.type == "screen" }?.let { fail("a key bar has no screen { }: its nodes are the bar", it.pos) }
    nodes = 0
    maxNodes = MAX_SCREEN_NODES
    inScreen = true
    val tree = items(body.items, root, Children.UI)
    if (tree.isEmpty()) fail("a key bar needs at least one node, like Button { text: \"esc\"; onPress: pressKey(\"esc\") }", 0)
    (screenAction ?: openScreen)?.let { fail("screen() and close() open and close a widget's screen { }; the key bar comes and goes with the keyboard", it) }
    finish(level)
    return Program(
        name = ast.name ?: "keybar",
        meta = meta,
        level = level,
        globals = globals,
        screen = tree,
        triggers = triggers,
        commands = commands.toList(),
        secretHosts = secretHosts.mapValues { it.value.sorted() },
        warnings = warnings.toList(),
        requires = requires,
        needsLinux = guest || requires.isNotEmpty(),
        programs = scripts.flatMap(ShellWords::programs).toSortedSet(),
        animated = animated,
        terminal = terminal,
        nodeCount = nodes,
        kind = ast.kind,
    )
}

/**
 * A panel: the file is a view of its own, which a swipe up (the app drawer) or down on home opens, picked in
 * gesture settings. The launcher draws the backdrop and moves it with the finger; the prompt bar stays under a
 * panel opened by swiping up, and `query` is its text. No title, icon or frame: its nodes are the whole of it.
 */
internal fun Compiler.panel(
    body: Body,
    meta: Map<String, Value>,
    level: Int,
    requires: Map<String, List<String>>,
    globals: List<Global>,
    triggers: List<Trigger>,
): Program {
    since(PANEL_FILE, 0)
    body.props.firstOrNull { it.name !in setOf("enter", "opacity", "keyboard", "fps") }?.let {
        fail("a panel only takes enter (what the prompt bar says Enter does), opacity (how much it covers home), keyboard (whether the keyboard comes up as it opens) and fps (how often it animates); the launcher frames it, and gesture settings pick which swipe opens it", it.pos)
    }
    body.handlers.firstOrNull { it.name != "onSubmit" && it.name != "onKey" }?.let {
        fail("handlers go on the nodes inside a panel; only onSubmit (Enter in the prompt bar) and onKey (its arrow and Tab keys) go at its top", it.pos)
    }
    body.items.firstOrNull { it is Item.Node && it.type == "screen" }?.let { fail("a panel is a screen already: put its nodes at the top, without screen { }", it.pos) }
    nodes = 0
    maxNodes = MAX_SCREEN_NODES
    inScreen = true
    val tree = items(body.items, root, Children.UI)
    if (tree.isEmpty()) fail("a panel needs at least one node, like Text { text: \"hi\" }", 0)
    openScreen?.let { fail("screen() opens a widget's screen { }; a panel is open already, and close() closes it", it) }
    val onSubmit = body.handlers.firstOrNull { it.name == "onSubmit" }?.let { handler(it, root) }
    val onKey = body.handlers.firstOrNull { it.name == "onKey" }?.let { since("onKey", it.pos); handler(it, root) }
    // Before the level check, which counts what it uses.
    val enter = body.props.firstOrNull { it.name == "enter" }?.let { ex(it.value, root) }
    val opacity =
        body.props.firstOrNull { it.name == "opacity" }?.let {
            since(PANEL_OPACITY, it.pos)
            val e = ex(it.value, root)
            val n = e.const?.let { c -> (c as? Num)?.v ?: Double.NaN }
            if (n != null && n !in 0.0..1.0) fail("a panel's opacity is from 0 (home shows through) to 1 (solid)", it.pos)
            e
        }
    // Whether opening the drawer raises the keyboard, so search is ready; fixed in the file, like a face's edge.
    val keyboard =
        body.props.firstOrNull { it.name == "keyboard" }?.let {
            since(PANEL_KEYBOARD, it.pos)
            ((it.value as? Expr.Lit)?.value as? Bool)?.v ?: fail("keyboard is true or false, not an expression", it.pos)
        } ?: true
    val fps = body.props.firstOrNull { it.name == "fps" }?.let(::frameRate)
    finish(level)
    return Program(
        name = ast.name ?: "panel",
        meta = meta,
        level = level,
        globals = globals,
        screen = tree,
        onSubmit = onSubmit,
        onKey = onKey,
        enter = enter,
        opacity = opacity,
        keyboard = keyboard,
        fps = fps,
        triggers = triggers,
        commands = commands.toList(),
        secretHosts = secretHosts.mapValues { it.value.sorted() },
        warnings = warnings.toList(),
        requires = requires,
        needsLinux = guest || requires.isNotEmpty(),
        programs = scripts.flatMap(ShellWords::programs).toSortedSet(),
        animated = animated,
        terminal = terminal,
        nodeCount = nodes,
        kind = ast.kind,
    )
}
