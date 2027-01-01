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

/** Keeps a free rect inside the native home area. Overlaps are allowed; escaping the border is not. */
internal fun contained(
    rect: PixelRect,
    grid: NativeGrid,
    minW: Int,
    minH: Int,
): PixelRect {
    val w = rect.w.coerceIn(minW.coerceAtMost(grid.width), grid.width)
    val h = rect.h.coerceIn(minH.coerceAtMost(grid.height), grid.height)
    return rect.copy(
        x = rect.x.coerceIn(0, grid.width - w),
        y = rect.y.coerceIn(0, grid.height - h),
        w = w,
        h = h,
    )
}

internal fun moved(
    start: PixelRect,
    dx: Float,
    dy: Float,
    grid: NativeGrid,
): PixelRect =
    contained(
        start.copy(x = start.x + dx.roundToInt(), y = start.y + dy.roundToInt()),
        grid,
        start.w,
        start.h,
    )

/**
 * Only the bottom-right corner resizes. Dragging it left/up shrinks, right/down grows, within the
 * minimum size and the native home bounds. [p] is tile-local.
 */
internal fun bottomRightGrabbed(
    rect: PixelRect,
    p: Offset,
    grip: Int,
): Boolean {
    val gx = grip.coerceAtMost(maxOf(1, rect.w / 2))
    val gy = grip.coerceAtMost(maxOf(1, rect.h / 2))
    return p.x >= rect.w - gx && p.x <= rect.w && p.y >= rect.h - gy && p.y <= rect.h
}

internal fun resizedFromBottomRight(
    start: PixelRect,
    dx: Float,
    dy: Float,
    grid: NativeGrid,
    minW: Int,
    minH: Int,
): PixelRect {
    val right = (start.x + start.w + dx).roundToInt().coerceIn(start.x + minW, grid.width)
    val bottom = (start.y + start.h + dy).roundToInt().coerceIn(start.y + minH, grid.height)
    return contained(
        PixelRect(start.x, start.y, right - start.x, bottom - start.y),
        grid,
        minW,
        minH,
    )
}

internal fun legacyRect(
    cell: Cell?,
    grid: NativeGrid,
): PixelRect? =
    cell?.let {
        PixelRect(
            (grid.padLeft + it.x * grid.cellW).roundToInt(),
            (grid.padTop + it.y * grid.cellH).roundToInt(),
            (it.w * grid.cellW - grid.gapX).roundToInt(),
            (it.h * grid.cellH - grid.gapY).roundToInt(),
        )
    }

internal tailrec fun Context.findActivity(): MainActivity? =
    when (this) {
        is MainActivity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

/**
 * The real RunaForma context-menu PopupWindow, not a Compose imitation. Long-pressing a tile and
 * releasing without dragging opens this window with the same frame, icons and animation as the
 * desktop's own menus.
 */
internal fun showNativeWidgetMenu(
    context: Context,
    anchor: View,
    rect: PixelRect,
    locked: Boolean,
    editLabel: String,
    lockLabel: String,
    unlockLabel: String,
    removeLabel: String,
    onEdit: () -> Unit,
    onLock: (Boolean) -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    val activity = context.findActivity() ?: return
    UIContextMenu.f4743f?.dismiss()
    val menu = UIContextMenu(activity)
    menu.f4745d.clear()
    // The menu stays open while the user toggles it, so this local value follows each tap instead
    // of the stale composition value captured when the popup was first created.
    var currentLocked = locked

    val edit = UIMenuItem(0, 1, R.drawable.menu_ic_edit_20_regular, editLabel)
    edit.f4750f = true
    menu.f4745d.add(edit)
    menu.f4745d.add(UIMenuItem(1, 0, 0, ""))
    menu.f4745d.add(
        UIMenuItem(
            0,
            3,
            R.drawable.ic_lock_closed_24_regular,
            if (currentLocked) unlockLabel else lockLabel,
        ),
    )
    menu.f4745d.add(UIMenuItem(1, 0, 0, ""))
    menu.f4745d.add(UIMenuItem(0, 2, R.drawable.menu_ic_delete_20_regular, removeLabel))

    menu.c =
        UIContextMenu.OnMenuItemClickListener { _, id ->
            when (id) {
                1 -> {
                    onEdit()
                    menu.dismiss()
                }
                2 -> {
                    onRemove()
                    menu.dismiss()
                }
                3 -> {
                    // Keep the native menu open and swap its item in place, so Lock becomes Unlock
                    // and back again immediately instead of looking stale until the launcher restarts.
                    currentLocked = !currentLocked
                    onLock(currentLocked)
                    menu.f4745d[2] =
                        UIMenuItem(
                            0,
                            3,
                            R.drawable.ic_lock_closed_24_regular,
                            if (currentLocked) unlockLabel else lockLabel,
                        )
                    menu.a(0)
                    menu.c()
                }
            }
        }
    menu.setOnDismissListener { onDismiss() }
    menu.a(0)
    menu.c()

    val x = rect.x.coerceIn(0, (anchor.width - menu.width).coerceAtLeast(0))
    val below = rect.y + rect.h
    val y =
        if (below + menu.height <= anchor.height) {
            below
        } else {
            (rect.y - menu.height).coerceAtLeast(0)
        }
    menu.showAt(anchor, x, y)
}

/** Horizontal travel in px that turns a drag on empty home into a page change. */
internal const val PAGE_SWIPE_PX = 100f

internal fun finalRect(
    live: PixelRect?,
    saved: PixelRect,
) = live ?: saved
