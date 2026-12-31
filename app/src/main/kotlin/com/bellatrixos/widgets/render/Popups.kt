package com.bellatrixos.widgets.render

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.bellatrixos.ui.Palette
import com.bellatrixos.ui.frame
import com.bellatrixos.ui.holdsKeys
import com.bellatrixos.widgets.lang.Env
import com.bellatrixos.widgets.lang.WNode
import com.bellatrixos.widgets.lang.num
import com.bellatrixos.widgets.runtime.WidgetInstance

/**
 * A Popup (owl 10): its children in a window over everything, the tile, the bar and other tiles, below the
 * node that holds it or above with `position: above`, kept on screen. Framed like the launcher's own menus
 * unless it has a background or border. A tap outside or Back runs onDismiss, which the compiler requires.
 */
/**
 * A Row, Column or Flow with a Popup among its children. A Popup takes no room, but these would put their gap before
 * it all the same: the moment one opened, the node holding it grew by a gap, and what's beside it moved. So its
 * Popups are held beside the others, in a Box the node's size, and open next to the same bounds. [content] lays out
 * the rest, with the modifier to use.
 */
@Composable
internal fun HoldingPopups(
    el: WNode.Element,
    mod: Modifier,
    env: Env,
    inst: WidgetInstance,
    content: @Composable (Modifier, List<WNode>) -> Unit,
) {
    val popups = el.children.filter { it is WNode.Element && it.kind == "Popup" }
    if (popups.isEmpty()) return content(mod, el.children)
    Box(mod, propagateMinConstraints = true) {
        content(Modifier, el.children - popups.toSet())
        Nodes(popups, env, inst, null)
    }
}

@Composable
internal fun PopupNode(
    el: WNode.Element,
    p: Props,
    mod: Modifier,
    env: Env,
    inst: WidgetInstance,
) {
    val above = p.observe("position")?.toString() == "above"
    val position = remember(above) { NextToAnchor(above) }
    val framed = p.has("background") || p.has("border")
    val opened = LocalMenuOpened.current
    LaunchedEffect(Unit) { opened() }
    Popup(
        popupPositionProvider = position,
        onDismissRequest = { el.handlers["onDismiss"]?.run(env, emptyList()) },
        properties = PopupProperties(focusable = true),
    ) {
        val gap = (p.observe("gap")?.num() ?: 4.0).dp
        val align =
            when (p.observe("align")?.toString()) {
                "center" -> Alignment.CenterHorizontally
                "end" -> Alignment.End
                else -> Alignment.Start
            }
        Column(
            (if (framed) mod else Modifier.frame(2.dp, Palette.accent, Palette.card).then(mod).then(if (p.has("padding")) Modifier else Modifier.padding(4.dp))).holdsKeys(),
            verticalArrangement = Arrangement.spacedBy(gap),
            horizontalAlignment = align,
        ) { Nodes(el.children, env, inst, this) }
    }
}

/** Below its anchor, or [above] it, at its start; on the other side when there's no room, and never off screen. */
private class NextToAnchor(
    val above: Boolean,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val h = popupContentSize.height
        val up = anchorBounds.top - h
        val down = anchorBounds.bottom
        val y = if (above) (if (up >= 0 || down + h > windowSize.height) up else down) else (if (down + h <= windowSize.height || up < 0) down else up)
        return IntOffset(
            anchorBounds.left.coerceAtMost(windowSize.width - popupContentSize.width).coerceAtLeast(0),
            y.coerceAtMost(windowSize.height - h).coerceAtLeast(0),
        )
    }
}
