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
 * What keys have focus on shows it: a ring in the accent color over a tint of it, with the launcher's corners. A line in
 * the background color inside the ring keeps it apart from what it's around, a button filled with the accent too.
 */
fun DrawScope.drawKeyFocus(radius: Float = 4f * LauncherStyle.cornerScale) {
    val ring = 3.dp.toPx()
    val gap = 2.dp.toPx()
    val r = radius.dp.toPx()
    drawRoundRect(Palette.accent.copy(alpha = 0.15f), cornerRadius = CornerRadius(r))
    drawRoundRect(Palette.accent, Offset(ring / 2, ring / 2), Size(size.width - ring, size.height - ring), CornerRadius(r), style = Stroke(ring))
    val inset = ring + gap / 2
    val inner = CornerRadius((r - ring).coerceAtLeast(0f))
    drawRoundRect(Palette.background, Offset(inset, inset), Size(size.width - 2 * inset, size.height - 2 * inset), inner, style = Stroke(gap))
}

/**
 * What a clickable shows: a press or a hover darkens it as Compose's own does, and keys' focus rings it
 * ([drawKeyFocus]) where Compose's barely tints it, so a keyboard or a gamepad can see where it is.
 */
private object KeyIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = Node(interactionSource)

    override fun equals(other: Any?) = other === this

    override fun hashCode() = 0

    private class Node(
        private val source: InteractionSource,
    ) : Modifier.Node(),
        DrawModifierNode,
        FocusRequesterModifierNode {
        private val refocus = { isAttached && requestFocus() }

        private var pressed = 0
        private var hovered = 0
        private var focused = 0

        override fun onAttach() {
            coroutineScope.launch {
                source.interactions.collect {
                    when (it) {
                        is PressInteraction.Press -> pressed++
                        is PressInteraction.Release, is PressInteraction.Cancel -> pressed--
                        is HoverInteraction.Enter -> hovered++
                        is HoverInteraction.Exit -> hovered--
                        is FocusInteraction.Focus -> {
                            focused++
                            lastFocused = java.lang.ref.WeakReference(refocus)
                        }
                        is FocusInteraction.Unfocus -> focused--
                    }
                    invalidateDraw()
                }
            }
        }

        override fun ContentDrawScope.draw() {
            drawContent()
            when {
                pressed > 0 -> drawRect(Color.Black.copy(alpha = 0.3f))
                hovered > 0 -> drawRect(Color.Black.copy(alpha = 0.1f))
            }
            if (focused > 0) drawKeyFocus()
        }
    }
}

/** The activity's window that [holdsKeys] are on, menus' and dialogs' own windows too. */
internal val LocalKeysScreen = staticCompositionLocalOf<View?> { null }

/** Gives every clickable in [content] the launcher's [KeyIndication], and its [holdsKeys] their activity's window. */
@Composable
fun KeyIndicated(content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalIndication provides KeyIndication, LocalKeysScreen provides LocalView.current.rootView, content = content)
