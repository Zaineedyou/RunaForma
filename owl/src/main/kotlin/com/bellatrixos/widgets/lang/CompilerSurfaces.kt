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
