package com.bellatrixos.widgets.lang

import com.bellatrixos.widgets.lang.Compiler.Companion.FIXED_HOST
import com.bellatrixos.widgets.lang.Compiler.Companion.MAX_SHAPES
import com.bellatrixos.widgets.lang.Compiler.Ref
import com.bellatrixos.widgets.lang.Compiler.Scope
import java.util.Base64
import kotlin.reflect.KMutableProperty0
import com.bellatrixos.widgets.lang.Compiler.Companion.MAX_SCREEN_NODES
import com.bellatrixos.widgets.lang.Compiler.Companion.MAX_ICON_CHARS

/**
 * An app: the file is a screen of its own, opened from the app drawer, so its nodes are the screen's and
 * there's no tile, no place on a page, and no screen { } inside it.
 */
internal fun Compiler.app(
    body: Body,
    meta: Map<String, Value>,
    level: Int,
    requires: Map<String, List<String>>,
    globals: List<Global>,
    triggers: List<Trigger>,
): Program {
    since("app \"…\" { }", 0)
    for (p in body.props) if (p.name !in setOf("title", "icon", "back", "edge", "statusBar", "fps")) fail("an app only takes title, icon, back, edge, statusBar and fps (no size or page: it isn't a tile)", p.pos)
    // Whether the status bar stays over the app, read as it changes, as on a face.
    val statusBar = body.props.firstOrNull { it.name == "statusBar" }?.let { since(APP_STATUS_BAR, it.pos); ex(it.value, root) }
    // Drawn under the navigation bar: fixed in the file, since the whole view moves when it changes.
    val edge =
        body.props.firstOrNull { it.name == "edge" }?.let { p ->
            ((p.value as? Expr.Lit)?.value as? Bool)?.v ?: fail("edge is true or false, not an expression", p.pos)
        } ?: false
    // The drawer draws it before the app runs, so it's fixed in the file, not an expression: an SVG, or an asset's image.
    val iconProp = body.props.firstOrNull { it.name == "icon" }
    val iconImage =
        (iconProp?.value as? Expr.Name)?.let { n ->
            (globals.firstOrNull { it is Global.Asset && it.name == n.name } as? Global.Asset)?.bytes
                ?: fail("icon names an asset: asset logo = base64\"...\" and icon: logo", n.pos)
        }
    val icon = iconProp?.takeIf { iconImage == null }?.let { svgIconOf(it) }
    body.handlers.firstOrNull { it.name != "onBack" }?.let { fail("handlers go on the nodes inside an app; only onBack goes at its top", it.pos) }
    // Back goes up a level inside the app while `back` is true, and closes it otherwise.
    val backProp = body.props.firstOrNull { it.name == "back" }
    val onBackHandler = body.handlers.firstOrNull { it.name == "onBack" }
    if ((backProp == null) != (onBackHandler == null)) {
        fail("back and onBack go together: back: view != \"list\" says when Back goes up a level, onBack: view = \"list\" does it", (backProp?.pos ?: onBackHandler!!.pos))
    }
    body.items.firstOrNull { it is Item.Node && it.type == "screen" }?.let { fail("an app is a screen already: put its nodes at the top, without screen { }", it.pos) }
    nodes = 0
    maxNodes = MAX_SCREEN_NODES
    inScreen = true
    val tree = items(body.items, root, Children.UI)
    if (tree.isEmpty()) fail("an app needs at least one node, like Text { text: \"hi\" }", 0)
    openScreen?.let { fail("screen() opens a widget's screen { }; an app is open already, and close() closes it", it) }
    // Before the level check, which counts what they use.
    val title = body.props.firstOrNull { it.name == "title" }?.let { ex(it.value, root) }
    val back = backProp?.let { ex(it.value, root) }
    val onBack = onBackHandler?.let { handler(it, root) }
    val fps = body.props.firstOrNull { it.name == "fps" }?.let(::frameRate)
    finish(level)
    return Program(
        name = ast.name ?: "app",
        meta = meta,
        level = level,
        globals = globals,
        screen = tree,
        screenTitle = title,
        back = back,
        onBack = onBack,
        edge = edge,
        statusBar = statusBar,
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
        browser = browser,
        shaders = shaders,
        nodeCount = nodes,
        kind = ast.kind,
        icon = icon,
        iconImage = iconImage,
    )
}

private fun Compiler.svgIconOf(p: Prop): String {
        val svg = ((p.value as? Expr.Lit)?.value as? Str)?.v?.trim()
            ?: fail("icon is an SVG in a string (icon: \"\"\"<svg ...>...</svg>\"\"\") or an asset's name (icon: logo)", p.pos)
        if (!svg.startsWith("<svg") || !svg.endsWith("</svg>")) fail("icon should be one <svg>...</svg> element", p.pos)
        if (svg.length > MAX_ICON_CHARS) fail("icon is over ${MAX_ICON_CHARS / 1024} KB; keep it a simple shape, or use a PNG asset", p.pos)
        return svg
}
