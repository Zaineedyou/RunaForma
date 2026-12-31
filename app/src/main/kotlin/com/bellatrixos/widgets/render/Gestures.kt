package com.bellatrixos.widgets.render

import androidx.compose.foundation.gestures.PressGestureScope
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Velocity
import com.bellatrixos.ui.RepeatDelay
import com.bellatrixos.ui.RepeatInterval
import com.bellatrixos.ui.activateKeys
import com.bellatrixos.ui.keyActivated
import com.bellatrixos.ui.LauncherStyle
import com.bellatrixos.widgets.lang.Action
import com.bellatrixos.widgets.lang.Lst
import com.bellatrixos.widgets.lang.Num
import com.bellatrixos.widgets.lang.Obj
import com.bellatrixos.widgets.lang.Value
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import android.os.SystemClock

@Composable
internal fun handlers(
    p: Props,
    held: MutableState<Boolean>,
): Modifier {
    val el = p.el
    if (el.handlers.isEmpty()) return Modifier
    val density = LocalDensity.current.density
    var m: Modifier = Modifier
    fun fire(
        a: Action,
        vararg v: Float,
    ) = a.run(p.env, v.map { Num((it / density).toDouble()) })
    // One detector for both, so a long press isn't also a tap. Not on a tile, where long-press is the home screen's.
    val tap = el.handlers["onTap"]
    val long = el.handlers["onLongPress"]?.takeIf { LocalLongPress.current }
    val haptics = LocalHapticFeedback.current
    val claim = LocalLongPressClaim.current
    if (tap != null || long != null) {
        // A ripple where it's pressed, except on a widget's tile and in a key bar, and on a node with `ripple: false` (owl
        // 14) that shows its press itself.
        val presses = remember { MutableInteractionSource() }
        val ripple = LocalRipple.current && p.observe("ripple")?.truthy != false
        if (ripple) m = m.ripple(presses, p.float("radius", if (el.kind == "Button" || p.has("border")) 8f * LauncherStyle.cornerScale else 0f))
        m =
            m.pointerInput(el, p.env, long != null, ripple) {
                detectTapGestures(
                    onPress = { o -> if (ripple) press(presses, o) },
                    onLongPress =
                        long?.let { a ->
                            { o ->
                                claim?.claim()
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                fire(a, o.x, o.y)
                            }
                        },
                    onTap = tap?.let { a -> { o -> fire(a, o.x, o.y) } },
                )
            }.then(keyFocus(p, tap, long) { a, x, y -> fire(a, x, y) })
    }
    el.handlers["onDrag"]?.let { a ->
        val end = el.handlers["onDragEnd"]
        // drag: horizontal or vertical takes only moves along it, so the list around the node still scrolls the other way (owl 13).
        val axis = p.now("drag")?.toString()
        m =
            m.pointerInput(el, p.env, axis) {
                val velocity = VelocityTracker()
                // Where the drag has got to, from its moves: the node may move with the finger (offset: [dragX, 0]),
                // so the finger's place on it says nothing about its speed.
                var travelled = Offset.Zero
                var lastMove = 0L
                val start: (Offset) -> Unit = {
                    held.value = true
                    velocity.resetTracking()
                    travelled = Offset.Zero
                }
                fun move(
                    change: PointerInputChange,
                    dx: Float,
                    dy: Float,
                ) {
                    change.consume()
                    travelled += Offset(dx, dy)
                    lastMove = change.uptimeMillis
                    velocity.addPosition(change.uptimeMillis, travelled)
                    fire(a, dx, dy, change.position.x, change.position.y)
                }
                // A cancelled drag (the node went, another gesture took over) ends at rest, so nothing reads it as a flick.
                fun ended(cancelled: Boolean) {
                    // First, so what onDragEnd moves the node to animates there.
                    held.value = false
                    // A finger that stopped before it lifted lets go at rest, not at the speed it last moved: the tracker only
                    // sees moves.
                    val still = SystemClock.uptimeMillis() - lastMove > STOPPED_MS
                    val v = if (cancelled || still) Velocity.Zero else velocity.calculateVelocity()
                    end?.let { fire(it, v.x, v.y) }
                }
                when (axis) {
                    "horizontal" -> detectHorizontalDragGestures(start, { ended(false) }, { ended(true) }) { change, dx -> move(change, dx, 0f) }
                    "vertical" -> detectVerticalDragGestures(start, { ended(false) }, { ended(true) }) { change, dy -> move(change, 0f, dy) }
                    else -> detectDragGestures(start, { ended(false) }, { ended(true) }) { change, drag -> move(change, drag.x, drag.y) }
                }
            }
    }
    // Every finger at once, for a game's two thumbs (owl 22): the list of those down, on each change.
    el.handlers["onTouch"]?.let { a ->
        m =
            m.pointerInput(el, p.env) {
                val starts = HashMap<Long, Offset>()
                fun dp(v: Float) = Num((v / density).toDouble())
                try {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            val had = starts.isNotEmpty()
                            val touches = ArrayList<Value>(event.changes.size)
                            for (c in event.changes) {
                                if (!c.pressed) {
                                    starts.remove(c.id.value)
                                    continue
                                }
                                val start = starts.getOrPut(c.id.value) { c.position }
                                // Its moves are the game's: nothing around it scrolls or swipes with them.
                                if (c.positionChanged()) c.consume()
                                touches += Obj(mapOf("id" to Num(c.id.value.toDouble()), "x" to dp(c.position.x), "y" to dp(c.position.y), "startX" to dp(start.x), "startY" to dp(start.y)))
                            }
                            // A mouse moving over it with no button down changes nothing.
                            if (touches.isEmpty() && !had) continue
                            a.run(p.env, listOf(Lst(touches)))
                        }
                    }
                } finally {
                    // Gone while fingers were down: none are, any more.
                    if (starts.isNotEmpty()) a.run(p.env, listOf(Lst(emptyList())))
                }
            }
    }
    // As the finger goes down, not up: a key acts at once, and with `repeats` again while held, as a keyboard's
    // keys do (owl 12). Touches aren't consumed, so onTap and onLongPress on the same node still see them.
    val press = el.handlers["onPress"]
    val release = el.handlers["onRelease"]
    if (press != null || release != null) {
        // Keys press one with nothing to tap, like the terminal key bar's keys or a game's D-pad.
        if (tap == null && long == null) m = m.then(keyPressed(p, press, release))
        m =
            m.pointerInput(el, p.env) {
                coroutineScope {
                    val scope = this
                    awaitEachGesture {
                        val at = awaitFirstDown(requireUnconsumed = false).position
                        val repeating =
                            press?.let { a ->
                                fun run(n: Int) = a.run(p.env, listOf(Num((at.x / density).toDouble()), Num((at.y / density).toDouble()), Num(n.toDouble())))
                                run(0)
                                if (p.now("repeats")?.truthy != true) return@let null
                                scope.launch {
                                    delay(RepeatDelay)
                                    var n = 1
                                    while (true) {
                                        run(n++)
                                        delay(RepeatInterval)
                                    }
                                }
                            }
                        // Also when the node goes while it's held (the keyboard closes, the screen turns): a key's
                        // pressed look kept in state would otherwise stay on until the next touch.
                        try {
                            waitForUpOrCancellation()
                        } finally {
                            repeating?.cancel()
                            release?.run(p.env, emptyList())
                        }
                    }
                }
            }
    }
    return m
}

/**
 * Tells [presses] of a press at [at] and its end. A touch that turns into a scroll within [PRESS_DELAY_MS] shows
 * nothing, so a list doesn't flash under the finger; a tap quicker than that still shows the whole press.
 */
private suspend fun PressGestureScope.press(
    presses: MutableInteractionSource,
    at: Offset,
) {
    val early = withTimeoutOrNull(PRESS_DELAY_MS) { tryAwaitRelease() }
    if (early == false) return
    val press = PressInteraction.Press(at)
    presses.emit(press)
    val released = early ?: tryAwaitRelease()
    presses.emit(if (released) PressInteraction.Release(press) else PressInteraction.Cancel(press))
}

private const val PRESS_DELAY_MS = 64L

/** A finger still this long, in ms, before it lifts lets go at rest: onDragEnd's vx and vy are 0. */
private const val STOPPED_MS = 40L

/**
 * A node with onPress or onRelease and nothing to tap: keys reach it as one that takes taps ([keyFocus]), and Enter
 * presses it at its middle as it goes down, again as it repeats where it `repeats`, and lets it go as it lifts, or as
 * keys move off it while it's held.
 */
@Composable
private fun keyPressed(
    p: Props,
    press: Action?,
    release: Action?,
): Modifier {
    val density = LocalDensity.current.density
    val bounds = remember { mutableStateOf(IntSize.Zero) }
    val held = remember { booleanArrayOf(false, false) }
    fun run(n: Int) =
        press?.run(p.env, listOf(Num((bounds.value.width / 2f / density).toDouble()), Num((bounds.value.height / 2f / density).toDouble()), Num(n.toDouble())))
    fun letGo() {
        if (!held[1]) return
        held[1] = false
        release?.run(p.env, emptyList())
    }
    return Modifier
        .onSizeChanged { bounds.value = it }
        .onFocusChanged {
            held[0] = it.isFocused
            if (!it.isFocused) letGo()
        }.onPreviewKeyEvent { e ->
            if (e.key !in activateKeys || !held[0]) return@onPreviewKeyEvent false
            when (e.type) {
                KeyEventType.KeyDown -> {
                    val n = e.nativeKeyEvent.repeatCount
                    if (n == 0) {
                        held[1] = true
                        run(0)
                    } else if (held[1] && p.now("repeats")?.truthy == true) {
                        run(n)
                    }
                }
                KeyEventType.KeyUp -> letGo()
            }
            true
        }.then(keyFocus(p, null, null) { _, _, _ -> })
}

/**
 * Lets a keyboard or a gamepad reach a node that takes taps (see [keyActivated]), ringed in the accent color while it
 * has focus. A key taps it at its middle.
 */
@Composable
private fun keyFocus(
    p: Props,
    tap: Action?,
    long: Action?,
    fire: (Action, Float, Float) -> Unit,
): Modifier {
    val haptics = LocalHapticFeedback.current
    val claim = LocalLongPressClaim.current
    val bounds = remember { mutableStateOf(IntSize.Zero) }
    val radius = p.float("radius", (if (p.has("border")) 8f else 4f) * LauncherStyle.cornerScale)
    fun at(a: Action) = fire(a, bounds.value.width / 2f, bounds.value.height / 2f)
    return Modifier
        .onSizeChanged { bounds.value = it }
        .keyActivated(
            onTap = tap?.let { { at(it) } },
            onLongPress =
                long?.let {
                    {
                        claim?.claim()
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        at(it)
                    }
                },
            ring = true,
            radius = radius,
        )
}
