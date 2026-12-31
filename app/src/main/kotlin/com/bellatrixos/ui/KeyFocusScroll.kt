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
 * Something keys move rather than press, like a slider or a drag handle: it takes focus once keys are in use, ringed
 * while it has it, and the arrows along it ([vertical] or not) call [onStep] with -1 or 1, and whether Shift asks for a
 * finer step, again as a held key repeats. Where [onStep] can't go further (false), the arrow moves focus on instead.
 */
@Composable
fun Modifier.keyStepped(
    vertical: Boolean,
    onStep: (by: Int, fine: Boolean) -> Boolean,
): Modifier {
    val inputMode = LocalInputModeManager.current
    var focused by remember { mutableStateOf(false) }
    return this
        .focusProperties { canFocus = inputMode.inputMode == InputMode.Keyboard }
        .onFocusChanged { focused = it.isFocused }
        .onKeyEvent { e ->
            val by =
                when (e.key) {
                    if (vertical) Key.DirectionUp else Key.DirectionLeft -> -1
                    if (vertical) Key.DirectionDown else Key.DirectionRight -> 1
                    else -> return@onKeyEvent false
                }
            e.type != KeyEventType.KeyDown || onStep(by, e.isShiftPressed)
        }.focusable()
        .drawWithContent {
            drawContent()
            if (focused) drawKeyFocus()
        }
}

/**
 * Long text keys read through, like a license or a file: it takes focus once keys are in use, ringed while it has it,
 * and while some of it is out of sight the arrows that way bring the next of it into view, Page Up and Page Down a
 * screenful, rather than moving on. Once it's all shown that way, they move focus on. Whatever it's in scrolls, so
 * after a horizontalScroll of its own, Left and Right read across too. Bare text has its ring [around] it, clear of
 * the letters.
 */
@Composable
fun Modifier.keyScrolled(around: Boolean = false): Modifier {
    val inputMode = LocalInputModeManager.current
    val scope = rememberCoroutineScope()
    val requester = remember { BringIntoViewRequester() }
    val step = with(LocalDensity.current) { 48.dp.toPx() }
    var focused by remember { mutableStateOf(false) }
    val laid = remember { arrayOfNulls<Laid>(1) }
    return this
        .bringIntoViewRequester(requester)
        .then(LaidElement(laid))
        .focusProperties { canFocus = inputMode.inputMode == InputMode.Keyboard }
        .onFocusChanged { focused = it.isFocused }
        .onKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
            val at = laid[0]?.coordinates() ?: return@onKeyEvent false
            // What shows of it, in its own coordinates: its bounds in the window are cut to what it's in.
            val seen = at.boundsInWindow().translate(-at.positionInWindow())
            if (seen.isEmpty) return@onKeyEvent false
            val page = (seen.height - step).coerceAtLeast(step)
            val next =
                when (e.key) {
                    Key.DirectionDown -> Rect(seen.left, seen.bottom, seen.right, seen.bottom + step)
                    Key.DirectionUp -> Rect(seen.left, seen.top - step, seen.right, seen.top)
                    Key.PageDown -> Rect(seen.left, seen.bottom, seen.right, seen.bottom + page)
                    Key.PageUp -> Rect(seen.left, seen.top - page, seen.right, seen.top)
                    Key.DirectionRight -> Rect(seen.right, seen.top, seen.right + step, seen.bottom)
                    Key.DirectionLeft -> Rect(seen.left - step, seen.top, seen.left, seen.bottom)
                    else -> return@onKeyEvent false
                }.intersect(Rect(Offset.Zero, at.size.toSize()))
            // Less than a pixel left that way: it's all been shown.
            if (next.width < 1f || next.height < 1f) return@onKeyEvent false
            scope.launch { requester.bringIntoView(next) }
            true
        }.focusable()
        .drawWithContent {
            drawContent()
            if (focused) {
                val out = if (around) -6.dp.toPx() else 0f
                inset(out) { drawKeyFocus() }
            }
        }
}

/**
 * Where what it's on is laid out, as a key asks: onGloballyPositioned would be told on each frame of a scroll around it.
 */
private class Laid : Modifier.Node() {
    fun coordinates(): LayoutCoordinates? = if (isAttached) runCatching { requireLayoutCoordinates() }.getOrNull() else null
}

private class LaidElement(
    private val into: Array<Laid?>,
) : ModifierNodeElement<Laid>() {
    override fun create() = Laid().also { into[0] = it }

    override fun update(node: Laid) {
        into[0] = node
    }

    override fun equals(other: Any?) = other is LaidElement && other.into === into

    override fun hashCode() = System.identityHashCode(into)
}
