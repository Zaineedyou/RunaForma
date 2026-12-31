package com.bellatrixos.ui
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusRequesterModifierNode
import androidx.compose.ui.focus.requestFocus
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.toSize

/**
 * What a focused node holds of a key on it: whether its press was seen here, and whether holding it long-pressed. And
 * whether keys' focus is on it ([self]) or on it or something inside it ([within]).
 */
private class KeyHold {
    var down = false
    var longed = false
    var self = false
    var within = false
}

/** Keys that tap a focused node: a gamepad's A comes as itself, or as the D-pad's center where nothing takes it. */
internal val activateKeys = setOf(Key.Enter, Key.NumPadEnter, Key.DirectionCenter, Key.Spacebar, Key.ButtonA)

/**
 * Lets a keyboard or a gamepad reach something that takes taps: it takes focus once keys are in use (not while
 * touching, like Compose's clickable), so Tab and the arrows move to it. Enter, Space, A or the D-pad's center taps it
 * as the key lifts; holding one, or Menu (a gamepad's Select), long-presses it. With [ring] it's ringed while it has
 * focus, at [radius]; without, [onFocus] follows its focus, for it to show that its own way.
 *
 * What takes taps inside it, like a widget's buttons on a home tile, is reached with the arrow along the reading
 * direction (Right, in English): Compose's arrows only move between neighbors, never into one. The arrow back from the
 * first thing inside comes out to it again, and [inside] gives focus to what's inside, as Enter on a tile with no tap
 * of its own does.
 */
@Composable
fun Modifier.keyActivated(
    onTap: (() -> Unit)?,
    onLongPress: (() -> Unit)?,
    inside: FocusRequester = remember { FocusRequester() },
    ring: Boolean = false,
    radius: () -> Float = { 4f * LauncherStyle.cornerScale },
    onFocus: (FocusState) -> Unit = {},
): Modifier {
    val inputMode = LocalInputModeManager.current
    val focusManager = LocalFocusManager.current
    val ltr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val hold = remember { KeyHold() }
    var ringed by remember { mutableStateOf(false) }
    val self = remember { FocusRequester() }
    val refocus = remember { { self.requestFocus() } }
    return this
        .focusProperties { canFocus = inputMode.inputMode == InputMode.Keyboard }
        .onFocusChanged {
            if (!it.isFocused) hold.down = false
            hold.self = it.isFocused
            if (it.isFocused) lastFocused = java.lang.ref.WeakReference(refocus)
            hold.within = it.hasFocus
            if (ring) ringed = it.isFocused
            onFocus(it)
        }.onKeyEvent { e ->
            when {
                e.key in activateKeys && hold.self ->
                    when (e.type) {
                        KeyEventType.KeyDown -> {
                            if (e.nativeKeyEvent.repeatCount == 0) {
                                hold.down = true
                                hold.longed = false
                            } else if (hold.down && !hold.longed && onLongPress != null && onTap != null) {
                                hold.longed = true
                                onLongPress()
                            }
                            true
                        }
                        KeyEventType.KeyUp -> {
                            // Only a press that started here: Enter that opened this screen lifts on it.
                            val ours = hold.down
                            if (ours && !hold.longed) (onTap ?: onLongPress)?.invoke()
                            hold.down = false
                            ours
                        }
                        else -> false
                    }
                e.key == Key.Menu && onLongPress != null -> {
                    if (e.type == KeyEventType.KeyUp) onLongPress()
                    true
                }
                e.key == (if (ltr) Key.DirectionRight else Key.DirectionLeft) && hold.self ->
                    e.type == KeyEventType.KeyDown && inside.requestFocus(if (ltr) FocusDirection.Right else FocusDirection.Left)
                // Back past the first thing inside: here, rather than on to the neighbor beyond.
                e.key == (if (ltr) Key.DirectionLeft else Key.DirectionRight) && hold.within && !hold.self -> {
                    if (e.type == KeyEventType.KeyDown) {
                        if (!focusManager.moveFocus(if (ltr) FocusDirection.Left else FocusDirection.Right) || !hold.within) self.requestFocus()
                    }
                    true
                }
                else -> false
            }
        }.focusRequester(self)
        .focusable()
        .focusRequester(inside)
        .focusGroup()
        .drawWithContent {
            drawContent()
            if (ringed) drawKeyFocus(radius())
        }
}

/**
 * Menu (a gamepad's Select) long-presses a combinedClickable, as it does what [keyActivated] makes take keys: Compose's
 * own only long-presses as Enter is held.
 */
fun Modifier.menuLongPresses(onLongPress: () -> Unit): Modifier =
    onKeyEvent { e ->
        if (e.key != Key.Menu) return@onKeyEvent false
        if (e.type == KeyEventType.KeyUp) onLongPress()
        true
    }
