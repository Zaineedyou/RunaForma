package com.bellatrixos.ui.home

import android.content.Context
import android.content.ContextWrapper
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.bellatrixos.MainActivity
import com.bellatrixos.R
import com.bellatrixos.Runtime
import com.bellatrixos.context_menu.UIContextMenu
import com.bellatrixos.context_menu.UIMenuItem
import com.bellatrixos.ui.Mono
import com.bellatrixos.ui.Palette
import com.bellatrixos.ui.TextSize
import com.bellatrixos.widgets.Cell
import com.bellatrixos.widgets.OwlTileGeometry
import com.bellatrixos.widgets.PixelRect
import com.bellatrixos.widgets.WidgetItem
import com.bellatrixos.widgets.editWidgetCommand
import com.bellatrixos.widgets.render.WidgetContent
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.withTimeoutOrNull
import com.bellatrixos.widgets.onHome
import com.bellatrixos.widgets.removeWidget
import com.bellatrixos.showCodingAgents
import com.bellatrixos.terminal

/**
 * Geometry of RunaForma's real desktop area, measured from `R.id.desktop_icons`.
 * The home OWL surface is constrained to the same bounds, so these pixels are already in its coordinates.
 */
internal data class NativeGrid(
    val width: Int,
    val height: Int,
    val cols: Int,
    val rows: Int,
    val cellW: Float,
    val cellH: Float,
    /** Space after a cell: used for OWL's `cols`/`rows` preview globals, not for tile placement. */
    val gapX: Float,
    val gapY: Float,
    val padLeft: Int,
    val padTop: Int,
)

/**
 * Declarative OWL tiles on RunaForma's native home.
 *
 * A tile's starting rectangle comes from its root `Box`/`Flex`/`Anchor` props (`width`, `height`,
 * `size`, `fill`, `offset`, `anchor`), not from a grid. Hold a tile, then drag its body to move. The
 * bottom-right resize area is invisible: pressing it resizes immediately in any direction, with no
 * visible box or handle. A quick swipe never moves a tile, so taps keep working. Swiping empty home
 * moves between workspaces. Holding and releasing opens RunaForma's own native popup window with Edit,
 * Lock/Unlock and Remove; the lock item swaps in place while the menu is open. A locked tile still
 * opens on tap but cannot move or resize. Tiles may overlap. Geometry is clipped to the native home
 * view, with no visible boundary line.
 */
@Composable
internal fun OwlHomeTiles(
    runtime: Runtime,
    grid: NativeGrid,
) {
    // The desktop is measured after the first layout pass. During an early composition (notably a
    // relaunch on Android 13) it can still be empty; tile geometry needs a positive area.
    if (grid.width <= 0 || grid.height <= 0) return
    val engine = runtime.widgets
    val layout = engine.layout
    val context = LocalContext.current
    val anchor = LocalView.current
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val editLabel = stringResource(R.string.home_edit)
    val lockLabel = stringResource(R.string.home_lock)
    val unlockLabel = stringResource(R.string.home_unlock)
    val removeLabel = stringResource(R.string.home_remove)
    var selected by remember { mutableStateOf<String?>(null) }

    val pages = engine.pages
    val page = engine.activePage.takeIf { it in pages } ?: pages.firstOrNull() ?: 1
    // One page of widgets at a time; the native desktop icons stay where Android's launcher put them.
    val items = engine.specs.filter(engine::onHome).map(::WidgetItem).filter { it.page == page }
    layout.geometry = Triple(grid.cellW, grid.cellH, grid.gapX.toInt())
    layout.pageSize = null
    layout.setGrid(grid.cols, grid.rows)

    val grip = with(LocalDensity.current) { 32.dp.toPx() }.roundToInt()
    val absoluteMin = with(LocalDensity.current) { 56.dp.toPx() }.roundToInt()

    // No visible border: clipToBounds is the hard guarantee that no tile escapes into the taskbar.
    // This Box must not carry a pointerInput of its own: the ComposeView sits over the whole native desktop,
    // and a full-size pointer handler makes Compose swallow every touch, so the desktop icons underneath
    // never get a tap or a long press. Page swipes are read from the native desktop (OwlNativeSurfaces).
    Box(
        Modifier
            .fillMaxSize()
            .clipToBounds(),
    ) {
        for (item in items) {
            val spec = item.spec
            val instance = engine.instance(spec)
            val saved = layout.nativeRect(item.key)
            val locked = layout.locked(item.key)
            val raw =
                saved
                    ?: if (instance != null) {
                        OwlTileGeometry.initialRect(spec, instance, grid, density.density)
                    } else {
                        legacyRect(layout.cell(item.key), grid)
                            ?: OwlTileGeometry.initialRect(spec, null, grid, density.density)
                    }
            val minW = max(absoluteMin, (item.minSize.first * grid.cellW).roundToInt()).coerceAtMost(grid.width)
            val minH = max(absoluteMin, (item.minSize.second * grid.cellH).roundToInt()).coerceAtMost(grid.height)
            val at = contained(raw, grid, minW, minH)
            key(item.key) {
                val current = rememberUpdatedState(at)
                // Live drag geometry. Position is read only in the offset (placement) phase, and
                // size through a derived state that only changes on resize. A pure move therefore
                // invalidates placement alone instead of remeasuring the whole OWL tile each frame.
                val live = remember { mutableStateOf<PixelRect?>(null) }
                val liveSize =
                    remember {
                        derivedStateOf {
                            live.value?.let { IntSize(it.w, it.h) }
                                ?: IntSize(current.value.w, current.value.h)
                        }
                    }
                val isSelected = selected == item.key

                LaunchedEffect(saved) {
                    if (live.value != null && live.value == saved) live.value = null
                }

                Box(
                    Modifier
                        .layout { measurable, _ ->
                            val size = liveSize.value
                            val placeable = measurable.measure(Constraints.fixed(size.width, size.height))
                            layout(size.width, size.height) { placeable.place(0, 0) }
                        }
                        .offset {
                            val r = live.value ?: current.value
                            IntOffset(r.x, r.y)
                        }
                        .zIndex(if (isSelected) 2f else 0f)
                        .systemGestureExclusion()
                        .pointerInput("owl-tile-${item.key}-locked-$locked") {
                            // A finger can wander a little while waiting for the hold without cancelling it.
                            val holdSlop = viewConfiguration.touchSlop * 2
                            awaitEachGesture {
                                val down =
                                    awaitFirstDown(
                                        requireUnconsumed = false,
                                        pass = PointerEventPass.Initial,
                                    )
                                val id = down.id
                                val start = down.position
                                var last = start
                                var cancelled = false
                                val origin = live.value ?: current.value
                                // down.position is already tile-local; subtracting the screen origin made
                                // the grip miss unless the tile sat at 0,0. The dedicated grip resizes
                                // right away; only dragging the body needs the deliberate hold.
                                val resizing = !locked && bottomRightGrabbed(origin, start, grip)

                                // A quick tap on the body opens the widget. Moving before the hold
                                // finishes only cancels; a swipe can never turn into a move.
                                val longPressed =
                                    if (resizing) {
                                        true
                                    } else {
                                        withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                                            while (true) {
                                                val change =
                                                    awaitPointerEvent(PointerEventPass.Initial)
                                                        .changes
                                                        .firstOrNull { it.id == id }
                                                        ?: return@withTimeoutOrNull false
                                                if (!change.pressed) return@withTimeoutOrNull false
                                                last = change.position
                                                if ((last - start).getDistance() > holdSlop) {
                                                    cancelled = true
                                                    change.consume()
                                                    return@withTimeoutOrNull false
                                                }
                                            }
                                            false
                                        } == null
                                    }

                                if (cancelled) return@awaitEachGesture

                                if (!longPressed) {
                                    if (selected == item.key) selected = null else engine.tap(spec)
                                    return@awaitEachGesture
                                }

                                selected = item.key
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)

                                var total = Offset.Zero
                                var didDrag = false

                                fun apply(dx: Float, dy: Float) {
                                    val next =
                                        if (resizing) {
                                            resizedFromBottomRight(origin, dx, dy, grid, minW, minH)
                                        } else {
                                            moved(origin, dx, dy, grid)
                                        }
                                    live.value = next
                                }

                                while (true) {
                                    val change =
                                        awaitPointerEvent(PointerEventPass.Initial)
                                            .changes
                                            .firstOrNull { it.id == id }
                                            ?: break
                                    if (!change.pressed) break
                                    if (locked) {
                                        change.consume()
                                        continue
                                    }
                                    // Read Compose's own per-event delta before consuming. Unlike a
                                    // manually stored position it stays correct while the tile itself
                                    // is being moved by this same gesture, so the tile follows the finger.
                                    val step = change.positionChange()
                                    if (!didDrag && (total + step).getDistance() <= viewConfiguration.touchSlop) {
                                        continue
                                    }
                                    change.consume()
                                    didDrag = true
                                    total += step
                                    apply(total.x, total.y)
                                }

                                if (didDrag) {
                                    val final = live.value ?: origin
                                    layout.setNativeRect(item.key, final)
                                    layout.saveNativeRects()
                                } else {
                                    showNativeWidgetMenu(
                                        context = context,
                                        anchor = anchor,
                                        rect = finalRect(live.value, current.value),
                                        locked = locked,
                                        editLabel = editLabel,
                                        lockLabel = lockLabel,
                                        unlockLabel = unlockLabel,
                                        removeLabel = removeLabel,
                                        onEdit = {
                                            val agent = runtime.agents.default
                                            if (agent == null) {
                                                runtime.showCodingAgents()
                                            } else {
                                                runtime.terminal(
                                                    editWidgetCommand(agent.bin, spec),
                                                    "Edit ${spec.name}",
                                                    agent,
                                                )
                                            }
                                        },
                                        onLock = { value -> layout.setLocked(item.key, value) },
                                        onRemove = { engine.removeWidget(spec) },
                                        onDismiss = { selected = null },
                                    )
                                }
                            }
                        },
                ) {
                    if (instance != null) {
                        val cols = (at.w / grid.cellW).roundToInt().coerceAtLeast(1)
                        val rows = (at.h / grid.cellH).roundToInt().coerceAtLeast(1)
                        WidgetContent(instance, Modifier.fillMaxSize(), cells = cols to rows)
                    }
                    spec.error?.let { error ->
                        BasicText(error, style = Mono.copy(color = Palette.red, fontSize = TextSize.Small))
                    }

                    if (isSelected) Box(Modifier.fillMaxSize().border(1.dp, Palette.accent))
                }
            }
        }
        if (pages.size > 1) {
            Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp)) {
                for (candidate in pages) {
                    Box(
                        Modifier
                            .padding(horizontal = 3.dp)
                            .size(if (candidate == page) 8.dp else 5.dp)
                            .background(Palette.accent.copy(alpha = if (candidate == page) 1f else 0.35f)),
                    )
                }
            }
        }
    }
}
