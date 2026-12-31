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


/** Grid math for the home pager: cells, edges, the carried tile and arranging state. */
/**
 * Pixel geometry of the home grid: cells separated by RunaForma-style gaps, as many rows of
 * square-ish cells as fit, but never fewer than the [used] rows tiles were placed on. A layout
 * made on a tall screen keeps its arrangement on a squarer one (a foldable's inner screen) with
 * shorter cells, rather than tiles stacking. [turned] (landscape) lays portrait's grid on its
 * side: the same cells, [rows] of them across and [cols] down, so tiles keep their place and
 * shape. Everything else here works in those portrait cells.
 *
 * [per] pages stand side by side, each [width] wide (two on a foldable's inner screen); a page's
 * cells are in its own coordinates, [local] and [screen] convert.
 *
 * [gap] is between tiles; [pad] is around them on each side of a page: the gap to the screen's
 * edge, or the gap between tiles on the side the strip and the bar follow.
 */
@Immutable
internal class Grid(
    val width: Int,
    height: Int,
    val gap: Int,
    val pad: GridPad,
    val cols: Int,
    val turned: Boolean = false,
    portraitRows: Int? = null,
    used: Int = 0,
    val per: Int = 1,
) {
    val height = height

    /** The room the cells share across and down: a cell is a tile and the gap after it, so the last gap is the pad's. */
    private val across = width - pad.left - pad.right + gap
    private val down = height - pad.top - pad.bottom + gap

    val rows = maxOf(if (turned) portraitRows ?: squareRows(down, across, cols) else squareRows(across, down, cols), used)

    /** A screen cell's width and height, the gap after it included. */
    val cellW = across / (if (turned) rows else cols).toFloat()
    val cellH = down / (if (turned) cols else rows).toFloat()

    // Rounded, not truncated: rows * cellH can come out a hair under the grid's height, which would leave the
    // bottom row a pixel short of the strip below.
    fun rect(c: Cell) =
        if (turned) {
            rect(c.y, c.x, c.bottom, c.right)
        } else {
            rect(c.x, c.y, c.right, c.bottom)
        }

    /** One home page: every item, faces included, uses the native grid cell. */
    @Suppress("UNUSED_PARAMETER")
    fun rect(
        item: HomeItem,
        c: Cell,
    ) = rect(c)

    /** Screen cells [x0] to [x1] across and [y0] to [y1] down, less the gap after the last. */
    private fun rect(
        x0: Int,
        y0: Int,
        x1: Int,
        y1: Int,
    ) = IntRect(
        (pad.left + x0 * cellW).roundToInt(),
        (pad.top + y0 * cellH).roundToInt(),
        (pad.left + x1 * cellW - gap).roundToInt(),
        (pad.top + y1 * cellH - gap).roundToInt(),
    )

    /** A saved cell as shown on this grid; only affects display, the saved cell stays as it is. */
    fun fit(
        c: Cell,
        item: HomeItem,
    ): Cell {
        val w = if (item.resizable) c.w.coerceIn(1, cols) else 1
        val h = if (item.resizable) c.h.coerceIn(1, rows) else 1
        return Cell(c.x.coerceIn(0, cols - w), c.y.coerceIn(0, rows - h), w, h)
    }

    /** Nearest column line to a point on screen. */
    fun colLine(p: Offset) = (if (turned) line(p.y, pad.top, cellH) else line(p.x, pad.left, cellW)).coerceIn(0, cols)

    fun rowLine(p: Offset) = (if (turned) line(p.x, pad.left, cellW) else line(p.y, pad.top, cellH)).coerceIn(0, rows)

    /** Lines run down the middle of the gaps between cells. */
    private fun line(
        px: Float,
        start: Int,
        cell: Float,
    ) = ((px - start + gap / 2f) / cell).roundToInt()

    /** The tile edges under the screen edges a press grabbed. */
    fun edges(e: Edges) = if (turned) Edges(left = e.top, top = e.left, right = e.bottom, bottom = e.right) else e

    /** Which of the pages on screen, left to right, a point is over. */
    fun side(p: Offset) = (p.x / width).toInt().coerceIn(0, per - 1)

    /** A point on screen in the coordinates of the page at [side]. */
    fun local(
        p: Offset,
        side: Int,
    ) = p - Offset((side * width).toFloat(), 0f)

    /** A rect on the page at [side] in screen coordinates. */
    fun screen(
        r: IntRect,
        side: Int,
    ) = r.translate(side * width, 0)
}

/**
 * How many rows of square-ish cells fit [long] beside [cols] of them across [short]. A window narrower than
 * the gaps around it leaves no room across: one row then, and never more than [MAX_CELL_ASPECT] times [cols],
 * or a sliver would make millions of them.
 */
internal fun squareRows(
    short: Int,
    long: Int,
    cols: Int,
) = if (short <= 0) 1 else (long / (short / cols.toFloat())).toInt().coerceIn(1, MAX_CELL_ASPECT * cols)

/** Cells four times as tall as wide: far past any phone's shape (20:9 makes 13 rows of 6 columns). */
private const val MAX_CELL_ASPECT = 4

/** [items], one page's, with the cells they show at on [g]: a tile its saved cell, the face that owns the page every cell. */
internal fun WidgetLayout.placed(
    items: List<HomeItem>,
    g: Grid,
): List<Pair<HomeItem, Cell>> {
    val owner = owner(items)?.key
    return items.mapNotNull { item -> if (item.key == owner) item to Cell(0, 0, g.cols, g.rows) else cell(item.key)?.let { item to g.fit(it, item) } }
}

/** Room around a page's tiles, in pixels; see [Grid]. */
@Immutable
internal data class GridPad(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
)

internal fun IntRect.has(p: Offset) = p.x >= left && p.x < right && p.y >= top && p.y < bottom

/** Which edges of the selected tile a press grabs; a corner grabs two. */
internal data class Edges(
    val left: Boolean,
    val top: Boolean,
    val right: Boolean,
    val bottom: Boolean,
) {
    val any get() = left || top || right || bottom
}

/**
 * Edges within [grab] of the frame, inside or just outside it (the handles sit on the border).
 * Side edges reach [sideGrab] inward: at the screen edge there's no outside to grab, and the
 * system back gesture claims the outermost strip.
 */
internal fun edgesAt(
    rect: IntRect,
    p: Offset,
    grab: Int,
    sideGrab: Int,
): Edges {
    val inY = p.y > rect.top - grab && p.y < rect.bottom + grab
    val inX = p.x > rect.left - grab && p.x < rect.right + grab
    // Small tiles keep a movable middle: the grab zone reaches at most a third into the tile.
    val gx = minOf(sideGrab, rect.width / 3)
    val gy = minOf(grab, rect.height / 3)
    return Edges(
        left = inY && p.x > rect.left - grab && p.x < rect.left + gx,
        top = inX && p.y > rect.top - grab && p.y < rect.top + gy,
        right = inY && p.x < rect.right + grab && p.x > rect.right - gx,
        bottom = inX && p.y < rect.bottom + grab && p.y > rect.bottom - gy,
    )
}

/** A tile a finger is carrying, possibly across pages. [grab] is where the finger holds it, from its top-left corner. */
internal class Carry(
    val item: HomeItem,
    val from: Int,
    val cell: Cell,
    val grab: Offset,
)

/** Arranging state shared by the pages, since a carried tile outlives the page it came from. */
@Stable
internal class Arrange {
    var carry by mutableStateOf<Carry?>(null)

    /** The finger, in page coordinates. */
    var finger by mutableStateOf(Offset.Zero)

    /** The page the finger is over, where [preview] and [swapWith] apply. */
    var page by mutableStateOf(0)
    var preview by mutableStateOf<Cell?>(null)
    var swapWith by mutableStateOf<String?>(null)

    /** Dropping now puts the carried app into a folder with [swapWith], rather than swapping. */
    var grouping by mutableStateOf(false)

    /** The open folder's key; its panel covers the grid until a tap outside, Back, or an app lifted out of it. */
    var folder by mutableStateOf<String?>(null)

    /** The open folder's name is being typed, in its header. */
    var naming by mutableStateOf(false)

    /** Where the selected tile's action bar is, in page coordinates; taps there go to the bar, not the editor. */
    var bar by mutableStateOf<IntRect?>(null)

    /** A finger is holding a tile (lifted, dragging or resizing); the action bar waits for release. */
    var holding by mutableStateOf(false)

    fun drop() {
        carry = null
        preview = null
        swapWith = null
        grouping = false
    }
}
