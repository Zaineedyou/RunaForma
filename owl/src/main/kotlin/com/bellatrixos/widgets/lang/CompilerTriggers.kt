package com.bellatrixos.widgets.lang

import com.bellatrixos.widgets.lang.Compiler.Component
import com.bellatrixos.widgets.lang.Compiler.Scope
import java.util.Base64
import kotlin.reflect.KMutableProperty0

/** The names of the sources that read android.[name]. */
internal fun Compiler.androidSources(name: String) =
    ast.body.decls
        .filterIsInstance<Decl.Source>()
        .filter { (it.expr as? Expr.Member)?.let { m -> m.name == name && (m.e as? Expr.Name)?.name == "android" } == true }
        .map { it.name }
        .toSet()

internal fun Compiler.component(d: Decl.Component): Component {
    val body = d.body
    if (body.props.isNotEmpty() || body.handlers.isNotEmpty()) fail("a component's body holds nodes; put properties on a node inside it", d.pos)
    val scope = Scope(root, d.params.map { it.first })
    val defaults = d.params.map { (_, def) -> def?.let { ex(it, root) } }
    repeated++
    try {
        return Component(d.params.map { it.first }, defaults, items(body.items, scope, Children.UI))
    } finally {
        repeated--
    }
}

internal fun Compiler.items(
    list: List<Item>,
    scope: Scope,
    mode: Children,
): List<WNode> {
    val lets = list.filterIsInstance<Item.Let>()
    if (lets.isEmpty()) return list.map { item(it, scope, mode) }
    // Local lets share one frame; each sees only the ones before it.
    val frame = Scope(scope, lets.map { it.name }, visible = 0)
    val values =
        lets.map { l ->
            ex(l.value, frame).also { frame.visible++ }
        }
    val rest = list.filter { it !is Item.Let }.map { item(it, frame, mode) }
    return listOf(WNode.Lets(values, rest, lets[0].pos))
}

internal fun Compiler.noProps(
    body: Body,
    where: String,
) {
    body.props.firstOrNull()?.let { fail("properties can't go inside $where; use cond ? a : b on the property instead", it.pos) }
    body.handlers.firstOrNull()?.let { fail("handlers can't go inside $where", it.pos) }
    body.animations.firstOrNull()?.let { fail("animate can't go inside $where", it.pos) }
    body.decls.firstOrNull()?.let { fail("declarations belong at the top of the widget", it.pos) }
}
