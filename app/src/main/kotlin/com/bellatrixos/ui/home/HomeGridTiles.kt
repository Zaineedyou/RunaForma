package com.bellatrixos.ui.home
import androidx.compose.runtime.CompositionLocalProvider
import com.bellatrixos.widgets.render.LocalHomeCovered
import com.bellatrixos.widgets.render.LocalLongPressClaim
import com.bellatrixos.widgets.render.LongPressClaim
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.foundation.pager.PagerState
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.zIndex
import com.bellatrixos.widgets.Cell
import com.bellatrixos.widgets.Folder
import com.bellatrixos.widgets.Shortcut
import com.bellatrixos.widgets.HomeItem
import com.bellatrixos.widgets.WidgetLayout
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import com.bellatrixos.R
import androidx.compose.ui.unit.toOffset
import kotlinx.coroutines.launch
import com.bellatrixos.ui.EdgeGap
import com.bellatrixos.ui.HomeGap
import com.bellatrixos.ui.Mono
import com.bellatrixos.ui.Palette
import com.bellatrixos.ui.glassBackground
import com.bellatrixos.ui.frame

/**
 * Where a carried tile would land on [page]. Its own scope: the preview follows the finger from cell to
 * cell, and reading it in the page would recompose every tile on it each time.
 */
@Composable
internal fun DropPreview(
    page: Int,
    grid: Grid,
    arrange: Arrange,
) {
    if (arrange.page != page) return
    val cell = arrange.preview ?: return
    val density = LocalDensity.current
    val r = grid.rect(cell)
    Box(
        Modifier
            .offset { IntOffset(r.left, r.top) }
            .size(with(density) { r.width.toDp() }, with(density) { r.height.toDp() })
            // Grouping fills more, so it reads as "into" rather than "in place of".
            .frame(2.dp, Palette.accent, Palette.accent.copy(alpha = if (arrange.grouping) 0.35f else 0.12f)),
    )
}

/** How long a carried tile rests against a side edge before the page turns. */
internal const val PAGE_TURN_MS = 600L

/** How long an app dragged in its open folder rests over another place before the apps make way; Launcher3's REORDER_DELAY. */
internal const val REORDER_MS = 250L

/** How long it rests outside the folder's panel before the folder closes; Launcher3's ON_EXIT_CLOSE_DELAY. */
internal const val FOLDER_EXIT_MS = 400L

/** One home page: its tiles, and while arranging the grid guides, drop preview and selection frame. */
@Composable
internal fun TiledPage(
    page: Int,
    items: List<HomeItem>,
    layout: WidgetLayout,
    grid: Grid,
    arrange: Arrange,
    selected: String?,
    render: @Composable (HomeItem, Modifier, Boolean) -> Unit,
    actions: @Composable (HomeItem) -> Unit,
    onNoRoom: (HomeItem) -> Unit,
    invite: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val carried = arrange.carry?.item?.key
    LaunchedEffect(items.map { it.key }, grid.cols, grid.rows) {
        layout.place(items, grid.cols, grid.rows).forEach(onNoRoom)
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val pageWidth = constraints.maxWidth
        // Faces are ordinary tiles on the one page, so they get the same grid guides as widgets.
        if (selected != null || (carried != null && arrange.folder == null)) {
            // Grid guides while arranging; not while sorting an open folder, which covers the grid.
            Canvas(Modifier.fillMaxSize()) {
                for (x in 0 until grid.cols) {
                    for (y in 0 until grid.rows) {
                        val r = grid.rect(Cell(x, y, 1, 1))
                        drawRect(
                            Palette.border.copy(alpha = 0.35f),
                            topLeft = Offset(r.left.toFloat(), r.top.toFloat()),
                            size = androidx.compose.ui.geometry.Size(r.width.toFloat(), r.height.toFloat()),
                            style = Stroke(1.dp.toPx()),
                        )
                    }
                }
            }
        }
        // One home page: an empty home invites a new widget tile; a carried tile always drops on this page.
        if (items.none { it.key != carried }) {
            if (carried == null) {
                invite()
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    BasicText(
                        stringResource(R.string.home_drop_here),
                        Modifier.glassBackground(Palette.card).padding(horizontal = 12.dp, vertical = 6.dp),
                        style = Mono,
                    )
                }
            }
        }
        if (carried != null) DropPreview(page, grid, arrange)
        val placed = layout.placed(items, grid)
        for ((item, cell) in placed) {
            // The carried tile is drawn above the pager instead.
            if (item.key == carried) continue
            val rect = grid.rect(item, cell)
            androidx.compose.runtime.key(item.key) {
                render(
                    item,
                    Modifier
                        .offset { IntOffset(rect.left, rect.top) }
                        .size(with(density) { rect.width.toDp() }, with(density) { rect.height.toDp() }),
                    selected == item.key || arrange.swapWith == item.key,
                )
            }
        }
        // Selection frame: handles on each edge for widgets, plus the action bar.
        val (sel, selCell) = placed.firstOrNull { it.first.key == selected } ?: (null to null)
        if (sel != null && selCell != null && carried == null) {
            val r = grid.rect(sel, selCell)
            val handle = with(density) { 14.dp.roundToPx() }
            if (sel.resizable) {
                Canvas(Modifier.fillMaxSize().zIndex(2f)) {
                    drawRect(
                        Palette.accent,
                        topLeft = Offset(r.left.toFloat(), r.top.toFloat()),
                        size = androidx.compose.ui.geometry.Size(r.width.toFloat(), r.height.toFloat()),
                        style = Stroke(3.dp.toPx()),
                    )
                    for (p in listOf(
                        Offset(r.center.x.toFloat(), r.top.toFloat()),
                        Offset(r.center.x.toFloat(), r.bottom.toFloat()),
                        Offset(r.left.toFloat(), r.center.y.toFloat()),
                        Offset(r.right.toFloat(), r.center.y.toFloat()),
                    )) {
                        drawCircle(Palette.background, handle / 2f + 2.dp.toPx(), p)
                        drawCircle(Palette.accent, handle / 2f, p)
                    }
                }
                // Keep the back gesture off the side handles, so a tile against the screen edge can be resized.
                // Android honours at most 200dp of exclusion per edge.
                val zoneW = with(density) { 48.dp.roundToPx() }
                val zoneH = minOf(r.height, with(density) { 160.dp.roundToPx() })
                for (x in listOf(r.left, r.right)) {
                    Box(
                        Modifier
                            .offset { IntOffset(x - zoneW / 2, r.center.y - zoneH / 2) }
                            .size(with(density) { zoneW.toDp() }, with(density) { zoneH.toDp() })
                            .systemGestureExclusion(),
                    )
                }
            }
            if (!arrange.holding) {
                // Above the tile, below the status bar, or below the tile when there's no room for it there: as tall as it turned out, since an
                // app's shortcuts stack above its bar. Lined up with the tile's left edge, pulled in by however wide
                // the bar turned out when that would run past the grid's edge, which keeps the gap tiles keep from the
                // screen: a lone "remove" for an app at the edge stays next to it. A tile with room on neither side (one
                // filling the page) gets it inside, centred below the top handle, where it covers no handle's grab zone;
                // below the grid it would sit under the strip and take the bottom handle's touches.
                val barGap = with(density) { 8.dp.roundToPx() }
                val inset = with(density) { 28.dp.roundToPx() }
                fun at(size: IntSize): IntOffset {
                    val above = r.top - size.height - barGap
                    val below = r.bottom + barGap
                    return when {
                        above >= grid.pad.top -> IntOffset(r.left.coerceAtMost(pageWidth - grid.pad.right - size.width).coerceAtLeast(grid.pad.left), above)
                        below + size.height <= grid.height - grid.pad.bottom + grid.gap -> IntOffset(r.left.coerceAtMost(pageWidth - grid.pad.right - size.width).coerceAtLeast(grid.pad.left), below)
                        else -> IntOffset(r.center.x - size.width / 2, r.top + inset)
                    }
                }
                DisposableEffect(Unit) { onDispose { arrange.bar = null } }
                Box(
                    Modifier
                        .zIndex(3f)
                        .layout { measurable, constraints ->
                            val bar = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                            layout(bar.width, bar.height) { bar.place(at(IntSize(bar.width, bar.height))) }
                        }
                        .onSizeChanged { arrange.bar = IntRect(at(it), it) },
                ) { actions(sel) }
            }
        }
    }
}

/**
 * A home tile's composition, which moves to wherever the tile is drawn. The pager keeps pages it scrolled away from for
 * reuse with their nodes deactivated, which detaches the tile's modifier node: such a tile is [setAside].
 */
internal class MovableTile(
    render: @Composable (MovableTile, HomeItem, Modifier, Boolean) -> Unit,
) {
    val content = movableContentOf { item: HomeItem, modifier: Modifier, selected: Boolean -> render(this, item, modifier, selected) }

    /** The node [TileAttached] put on the tile; null until it's first drawn. */
    var node: Modifier.Node? = null

    val setAside get() = node?.isAttached == false
}

internal class TileAttached(
    private val tile: MovableTile,
) : ModifierNodeElement<Modifier.Node>() {
    override fun create() = object : Modifier.Node() {}.also { tile.node = it }

    override fun update(node: Modifier.Node) {
        tile.node = node
    }

    override fun equals(other: Any?) = other is TileAttached && other.tile === tile

    override fun hashCode() = System.identityHashCode(tile)
}
