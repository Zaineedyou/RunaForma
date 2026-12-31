package com.bellatrixos.widgets

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.setValue
import com.bellatrixos.upgrade.Versioned
import com.bellatrixos.upgrade.mapEntries
import org.json.JSONObject

/** A widget's free-form rectangle on RunaForma's native home, in device pixels. */
data class PixelRect(
    val x: Int,
    val y: Int,
    val w: Int,
    val h: Int,
)

/** A widget's place on its page's grid, in cells. */
data class Cell(
    val x: Int,
    val y: Int,
    val w: Int,
    val h: Int,
) {
    val right get() = x + w
    val bottom get() = y + h

    fun overlaps(o: Cell) = x < o.right && o.x < right && y < o.bottom && o.y < bottom

    /**
     * This cell, placed on a grid of [from] columns, moved onto one of [to]: its left edge and width scale down
     * to whole cells, and it stays at least [minWidth] wide, or the whole width, by moving left.
     */
    fun rescaled(
        from: Int,
        to: Int,
        minWidth: Int = 1,
    ): Cell {
        if (from == to) return this
        val x = x * to / from
        // A tile in layout.toml can start past its own columns, so x can be at or past the new edge.
        val w = maxOf((w * to / from).coerceIn(1, (to - x).coerceAtLeast(1)), minWidth.coerceAtMost(to))
        return copy(x = x.coerceAtMost(to - w), w = w)
    }
}

/**
 * Deprecated: RunaForma home is hard-coded to one page, so no face page exists. Kept so old saved data and callers
 * still compile; every tile, faces included, is on page 1.
 */
const val FACE_PAGE = 0

/** Deprecated: always false on RunaForma's one home page. */
@Suppress("UNUSED_PARAMETER")
fun isFacePage(page: Int) = false

/** The home grid's columns before they could be set: a saved layout that doesn't say has this many. */
const val CLASSIC_COLUMNS = 6

/**
 * A screen home has a layout of its own: the phone's, a foldable's cover screen, where a layout made
 * for the inner screen would squeeze every tile into a third of its height, or a Fold's unfolded inner
 * screen, where it would stretch them over twice the width. [key] names it in saved data and
 * layout.toml's `[cover]` and `[unfolded]` sections; [MAIN] is the top of the file, as before there were
 * two. [ownColumns]: the screen's grid has a column count of its own (home.unfolded-columns) rather than
 * home.columns.
 */
enum class Screen(
    val key: String,
    val ownColumns: Boolean = false,
) {
    MAIN("main"),
    COVER("cover"),
    UNFOLDED("unfolded", ownColumns = true),
    ;

    /** A page number is the same on every screen; a saved layout keeps the page its items were on. */
    fun fromMain(page: Int) = page.coerceAtLeast(1)
}

/**
 * Where tiles start on an unfolded screen the first time it shows: the same one home page, with each of [main]'s
 * cells (key, old page number, cell) rescaled from [mainColumns] to the unfolded grid's [columns]. Faces are tiles
 * with their own cells now. A tile that would land on one already there loses its cell (null), so the page places
 * it afresh at the least crowded spot. The old page number is ignored.
 */
fun seedUnfolded(
    main: List<Triple<String, Int, Cell?>>,
    mainColumns: Int,
    columns: Int,
    minWidth: (String) -> Int,
): Map<String, Pair<Int, Cell?>> {
    val kept = HashMap<Int, MutableList<Cell>>()
    return main.associate { (key, page, cell) ->
        val spots = kept.getOrPut(page) { ArrayList() }
        val placed =
            cell
                ?.rescaled(mainColumns, columns, minWidth(key))
                ?.takeIf { c -> spots.none { it.overlaps(c) } }
                ?.also { spots += it }
        key to (page to placed)
    }
}
