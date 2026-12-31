package com.bellatrixos.widgets.render

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.bellatrixos.ui.LauncherStyle
import com.bellatrixos.ui.Palette
import com.bellatrixos.widgets.lang.Builtins
import com.bellatrixos.widgets.lang.Env
import com.bellatrixos.widgets.lang.Gradient
import com.bellatrixos.widgets.lang.Lst
import com.bellatrixos.widgets.lang.Num
import com.bellatrixos.widgets.lang.Str
import com.bellatrixos.widgets.lang.Value
import com.bellatrixos.widgets.lang.WNode
import com.bellatrixos.widgets.lang.num
import com.bellatrixos.widgets.runtime.WidgetInstance

/** Lengths past this, in dp, are clamped: in a scrolling Column a bigger one can't be represented and fails the layout. */
private const val MAX_DP = 4000.0

/** A padding in dp: Compose throws on a negative or NaN one. */
internal fun inset(n: Double) = (if (n >= 0) n.coerceAtMost(MAX_DP) else 0.0).dp

/** What a lazy Column or Grid lists: a node as it is, or a `for` directly inside, an item for each of its elements. */
private sealed interface Slice {
    class One(
        val node: WNode,
    ) : Slice

    class Many(
        val node: WNode.For,
        val items: List<Value>,
        val keys: List<String>,
    ) : Slice
}

/**
 * Keys for the `for` at [at] in a lazy list, from what its `key` gives each element: two the same would crash the
 * list, so the later ones get a number on top until they're unique. "$at:" keeps them apart from other slices' keys,
 * and from the plain "$at" of a node listed as it is.
 */
internal fun lazyKeys(
    at: Int,
    bases: List<String>,
): List<String> {
    val seen = HashSet<String>(bases.size * 2)
    return bases.map { b ->
        val base = "$at:$b"
        var k = base
        var n = 0
        while (!seen.add(k)) k = base + "#" + ++n
        k
    }
}

/**
 * A `for` inside a lazy Column or Grid: its elements, and a key for each that's unique in the list, as lazy lists need.
 * Both come from one derived state, so they always agree, and the keys are worked out again only when what they read changes.
 */
@Composable
private fun forSlice(
    node: WNode.For,
    at: Int,
    env: Env,
    inst: WidgetInstance,
): Slice.Many {
    val list = remember(node, env) { derivedStateOf(structuralEqualityPolicy()) { inst.eval(node.list, env, "for") } }
    val slice by remember(node, env, at) {
        derivedStateOf {
            val items = Builtins.iterable(list.value)
            val bases = items.mapIndexed { i, v -> node.key?.let { inst.eval(it, env.child(v, Num(i.toDouble())), "for key").toString() } ?: "$i" }
            Slice.Many(node, items, lazyKeys(at, bases))
        }
    }
    return slice
}

/** One element of a `for` in a lazy Column or Grid; a body of several nodes stacks them in a Column. */
@Composable
private fun ForItem(
    node: WNode.For,
    value: Value,
    index: Int,
    env: Env,
    inst: WidgetInstance,
) {
    val item = rememberUpdatedState(value)
    val i = rememberUpdatedState(index)
    val child = remember(env) { env.childLazy(arrayOf<() -> Value>({ item.value }, { Num(i.value.toDouble()) })) }
    if (node.body.size == 1) Node(node.body[0], child, inst, null) else Column { Nodes(node.body, child, inst, this) }
}

/**
 * A Column or Grid with `lazy: true`: it scrolls, and builds only what's in view, so hundreds of rows open as fast as a few.
 * With no height to fill, inside a scrolling Column, a lazy list can't be measured; there it builds everything, as without lazy.
 */
@Composable
internal fun LazyNodes(
    nodes: List<WNode>,
    env: Env,
    inst: WidgetInstance,
    modifier: Modifier,
    /** A Grid's; null for a Column. */
    columns: Int?,
    /** A Column's `justify`; null spaces them by [gap] from the start: the top, or the bottom with [reverse]. */
    justify: Arrangement.Vertical?,
    alignment: Alignment.Horizontal,
    gap: Dp,
    /** `reverse`: listed from the end, its first item at the bottom, as search results sit above a bar. */
    reverse: Boolean,
) {
    val arrangement = justify ?: Arrangement.spacedBy(gap, if (reverse) Alignment.Bottom else Alignment.Top)
    val slices = nodes.mapIndexed { at, n -> if (n is WNode.For) forSlice(n, at, env, inst) else Slice.One(n) }
    val listState = rememberLazyListState()
    val gridState = rememberLazyGridState()
    // A screen kept while hidden opens at the start of its lists again, as one composed anew does.
    val hidden = LocalScreenHidden.current
    LaunchedEffect(hidden) {
        snapshotFlow { hidden() }.collect {
            if (it) {
                listState.scrollToItem(0)
                gridState.scrollToItem(0)
            }
        }
    }
    // Listed from the end, it goes back there when its items change: new search results start at the bar, where the best one is.
    if (reverse) {
        // The slices' own key lists: the same lists while nothing changed, so comparing them is cheap.
        val keys = slices.map { (it as? Slice.Many)?.keys }
        LaunchedEffect(keys) {
            listState.scrollToItem(0)
            gridState.scrollToItem(0)
        }
    }
    BoxWithConstraints(modifier, propagateMinConstraints = true) {
        when {
            !constraints.hasBoundedHeight && columns == null ->
                Column(verticalArrangement = arrangement, horizontalAlignment = alignment) { Nodes(nodes, env, inst, this) }
            !constraints.hasBoundedHeight -> Grid(Modifier, columns!!, gap) { Nodes(nodes, env, inst, null) }
            columns == null ->
                LazyColumn(state = listState, verticalArrangement = arrangement, horizontalAlignment = alignment, reverseLayout = reverse) {
                    slices.forEachIndexed { at, slice ->
                        when (slice) {
                            is Slice.One -> item(key = "$at") { Node(slice.node, env, inst, null) }
                            is Slice.Many -> items(slice.items.size, key = { slice.keys[it] }) { i -> ForItem(slice.node, slice.items[i], i, env, inst) }
                        }
                    }
                }
            else ->
                LazyVerticalGrid(GridCells.Fixed(columns), state = gridState, verticalArrangement = arrangement, horizontalArrangement = Arrangement.spacedBy(gap), reverseLayout = reverse) {
                    slices.forEachIndexed { at, slice ->
                        when (slice) {
                            is Slice.One -> item(key = "$at") { Node(slice.node, env, inst, null) }
                            is Slice.Many -> items(slice.items.size, key = { slice.keys[it] }) { i -> ForItem(slice.node, slice.items[i], i, env, inst) }
                        }
                    }
                }
        }
    }
}

internal fun vertical(
    justify: String?,
    gap: Dp,
): Arrangement.Vertical =
    when (justify) {
        "center" -> Arrangement.spacedBy(gap, Alignment.CenterVertically)
        "end" -> Arrangement.spacedBy(gap, Alignment.Bottom)
        "spaceBetween" -> Arrangement.SpaceBetween
        "spaceAround" -> Arrangement.SpaceAround
        "spaceEvenly" -> Arrangement.SpaceEvenly
        else -> Arrangement.spacedBy(gap)
    }

internal fun horizontal(
    justify: String?,
    gap: Dp,
): Arrangement.Horizontal =
    when (justify) {
        "center" -> Arrangement.spacedBy(gap, Alignment.CenterHorizontally)
        "end" -> Arrangement.spacedBy(gap, Alignment.End)
        "spaceBetween" -> Arrangement.SpaceBetween
        "spaceAround" -> Arrangement.SpaceAround
        "spaceEvenly" -> Arrangement.SpaceEvenly
        else -> Arrangement.spacedBy(gap)
    }

internal fun boxAlign(a: String?) =
    when (a) {
        "center" -> Alignment.Center
        "top" -> Alignment.TopCenter
        "bottom" -> Alignment.BottomCenter
        "start" -> Alignment.CenterStart
        "end" -> Alignment.CenterEnd
        "topEnd" -> Alignment.TopEnd
        "bottomStart" -> Alignment.BottomStart
        "bottomEnd" -> Alignment.BottomEnd
        else -> Alignment.TopStart
    }

/**
 * A Column's `scroll: true`. Inside something that already scrolls up and down it has no limit to its height, and
 * Compose throws on a scroll measured so, which took home down (Play, 1.4.0). There it's as tall as its rows and
 * what it's in scrolls, as a `lazy:` one does.
 */
internal fun Modifier.scrolls(state: ScrollState): Modifier =
    layout { measurable, constraints ->
        val bounded =
            if (constraints.hasBoundedHeight) {
                constraints
            } else {
                Constraints.fitPrioritizingWidth(constraints.minWidth, constraints.maxWidth, constraints.minHeight, UNBOUNDED_HEIGHT_PX)
            }
        val placeable = measurable.measure(bounded)
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }.verticalScroll(state)

/** Taller than any Column gets, and small enough to fit a Constraints next to any screen's width. */
private const val UNBOUNDED_HEIGHT_PX = 1 shl 17

internal fun padding(v: Value?): PaddingValues? {
    val n = v?.num()
    if (n != null) return PaddingValues(inset(n))
    val l = (v as? Lst)?.items?.map { inset(it.num() ?: 0.0) } ?: return null
    return when (l.size) {
        2 -> PaddingValues(horizontal = l[0], vertical = l[1])
        4 -> PaddingValues(l[0], l[1], l[2], l[3])
        else -> null
    }
}

/**
 * Modifiers every node takes. Sizes are read in composition; offset in
 * placement; opacity, rotation, scale, background and border in drawing, so
 * changing them never recomposes.
 */
@Composable
internal fun common(
    p: Props,
    parent: Any?,
): Modifier {
    var m: Modifier = Modifier
    // While the node's own onDrag has the finger: an animated offset follows it rather than easing after it.
    val held = remember { mutableStateOf(false) }
    // owl 24: Waybar-style anchoring — a child of an Anchor/Box pins itself to an edge.
    if (parent is BoxScope) {
        p.observe("anchor")?.toString()?.let { a -> m = with(parent) { m.align(boxAlign(a)) } }
    }
    p.observe("weight")?.num()?.toFloat()?.takeIf { it > 0f }?.let { w ->
        m =
            when (parent) {
                is RowScope -> with(parent) { m.weight(w) }
                is ColumnScope -> with(parent) { m.weight(w) }
                else -> m
            }
    }
    when (val fill = p.observe("fill")) {
        null -> {}
        is Str -> m = if (fill.v == "height") m.fillMaxHeight() else m.fillMaxWidth()
        else -> if (fill.truthy) m = m.fillMaxSize()
    }
    p.observe("size")?.num()?.let { m = m.size(it.coerceAtMost(MAX_DP).dp) }
    p.observe("width")?.num()?.let { m = m.width(it.coerceAtMost(MAX_DP).dp) }
    p.observe("height")?.num()?.let { m = m.height(it.coerceAtMost(MAX_DP).dp) }
    if (p.has("offset")) {
        val offset = p.offset(held)
        m =
            m.offset {
                val o = offset()
                IntOffset((o.x * density).toInt(), (o.y * density).toInt())
            }
    }
    val hasLayer = p.has("opacity") || p.has("rotation") || p.has("scale") || p.has("clip")
    if (hasLayer) {
        val opacity = p.float("opacity", 1f)
        val rotation = p.float("rotation", 0f)
        val scale = p.float("scale", 1f)
        val clip = p.observe("clip")?.truthy == true
        // A shape with a negative or NaN corner throws when it's laid out, which took home down (Play, 0.13.0).
        val radius = p.observe("radius")?.num()?.takeIf { it > 0 }?.coerceAtMost(MAX_DP) ?: 0.0
        m =
            m.graphicsLayer {
                alpha = opacity().coerceIn(0f, 1f)
                rotationZ = rotation()
                scale().let {
                    scaleX = it
                    scaleY = it
                }
                if (clip) {
                    this.clip = true
                    shape = RoundedCornerShape(radius.dp)
                }
            }
    }
    // Under the background, which tints it.
    if (p.has("frost")) m = m.frost(p, p.float("radius", if (p.has("border")) 8f * LauncherStyle.cornerScale else 0f))
    if (p.has("background") || p.has("border")) {
        val bg = p.color("background") { Color.Transparent }
        val borderColor = p.color("borderColor") { Palette.border }
        val border = p.float("border", 0f)
        // Bordered elements (buttons, frames) follow the launcher's corner style unless they set a radius.
        val radius = p.float("radius", if (p.has("border")) 8f * LauncherStyle.cornerScale else 0f)
        // Since owl 10 a background can be a gradient. Read at draw time in place of the color, once; an
        // animated background stays a color, which is what animates.
        val gradients = p.inst.program.level >= 10 && p.has("background") && "background" !in p.el.animations
        m =
            m.drawBehind {
                val r = CornerRadius(radius().dp.toPx())
                if (gradients) {
                    when (val v = p.now("background")) {
                        is Gradient -> drawRoundRect(backgroundBrush(v, size, p.inst), cornerRadius = r)
                        else -> p.color(v)?.let { drawRoundRect(it, cornerRadius = r) }
                    }
                } else {
                    drawRoundRect(bg(), cornerRadius = r)
                }
                val w = border().dp.toPx()
                if (w > 0f) drawRoundRect(borderColor(), Offset(w / 2, w / 2), Size(size.width - w, size.height - w), r, style = Stroke(w))
            }
    }
    m = m.then(handlers(p, held))
    padding(p.observe("padding"))?.let { m = m.padding(it) }
    return m
}

/** Fixed-column grid: children fill cells left to right. */
@Composable
internal fun Grid(
    modifier: Modifier,
    columns: Int,
    gap: Dp,
    content: @Composable () -> Unit,
) {
    Layout(content, modifier) { measurables, constraints ->
        val g = gap.roundToPx()
        val cell = ((constraints.maxWidth - g * (columns - 1)) / columns).coerceAtLeast(0)
        val placeables = measurables.map { it.measure(Constraints(0, cell, 0, Constraints.Infinity)) }
        val rows = placeables.chunked(columns)
        val heights = rows.map { r -> r.maxOf { it.height } }
        val height = (heights.sum() + g * (rows.size - 1).coerceAtLeast(0)).coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(constraints.maxWidth, height) {
            var y = 0
            rows.forEachIndexed { ri, r ->
                r.forEachIndexed { ci, pl -> pl.place(ci * (cell + g), y) }
                y += heights[ri] + g
            }
        }
    }
}
