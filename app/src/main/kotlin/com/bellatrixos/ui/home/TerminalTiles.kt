package com.bellatrixos.ui.home

import android.content.Context
import android.graphics.SurfaceTexture
import android.os.Handler
import android.os.Looper
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import com.bellatrixos.R
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.findViewTreeLifecycleOwner
import com.bellatrixos.Runtime
import com.bellatrixos.linux.TerminalFont
import com.bellatrixos.linux.shellQuote
import com.bellatrixos.wayland.WindowRenderer
import com.bellatrixos.wayland.XdgToplevel
import com.bellatrixos.widgets.runtime.WidgetInstance
import java.util.Collections
import java.util.WeakHashMap
import com.bellatrixos.ui.EmbeddedBrowser
import com.bellatrixos.ui.KeyboardSink
import com.bellatrixos.ui.Mono
import com.bellatrixos.ui.Palette
import com.bellatrixos.ui.TextSize
import com.bellatrixos.ui.keyActivated
import com.bellatrixos.ui.linuxWindowInput
import com.bellatrixos.widgets.runtime.owns
import com.bellatrixos.launch

/**
 * Terminals that live inside home-screen tiles (the widgets' `Terminal` node)
 * instead of their own Android task. Each runs its own foot with a unique
 * app_id, and the window manager hands that toplevel to the tile rather than
 * opening an activity for it.
 *
 * A tile is inert until tapped; RunaForma has one home page, so there is no page swipe to handle, and the drawer
 * opens from its own gesture. Tapping gives the tile the keyboard and its touches, until a tap outside, Back, or
 * the tile losing focus. A widget's own text field (an Input) that takes the keyboard is treated the same way: its
 * tile lifts above the keyboard and lets go on the same tap outside or Back. A Browser tile's page too:
 * a WebView would take every touch meant for a long press, so its tile is
 * inert until tapped and, once tapped, the page is the one lifted and the one that lets go. The
 * lock lives here too, beside focus and the lift: a widget showing whose `lock:` holds keeps the
 * whole home screen still (see [holdWidgets]). Main thread only.
 */
class TerminalTiles(
    private val runtime: Runtime,
) {
    private val wm get() = runtime.wm
    private val sessions = mutableStateListOf<EmbeddedTerminal>()
    private var nextId = 1

    /** The home screen's soft-keyboard owner; set while the home screen is up. */
    var keyboard: KeyboardSink? = null

    /** Where the extra-keys row sits, in window coordinates, while it shows; pressing it isn't leaving the tile. */
    var extraKeys: Rect? = null

    /** How tall the extra keys measured, in pixels: keybar.owl decides it. 0 until they've shown. */
    var extraKeysHeight by mutableFloatStateOf(0f)

    /** How far the home screen is lifted so the active tile clears the soft keyboard, in pixels. */
    var lift = 0f
        private set

    /** How much of the active tile the keyboard still covers once its top reaches the status bar: the tile gives that up. */
    var cut by mutableFloatStateOf(0f)
        private set

    /** The soft keyboard is closing on its own (Back) and the active tile lets go once it's gone; home shows its bar meanwhile. */
    var keyboardLeaving by mutableStateOf(false)

    /** The typing tile's whole tile, before the [cut], in window pixels as if the home screen weren't lifted. */
    var tile: Rect? = null

    /** The widget text field that has the keyboard, if any; Compose raises the keyboard for it, not [keyboard]. */
    var field by mutableStateOf<TileField?>(null)
        private set

    /** The page that has the touches, if any; a page's own fields raise the WebView's keyboard, not [keyboard]. */
    var browser by mutableStateOf<EmbeddedBrowser?>(null)
        private set

    /** A tile has the keyboard: its terminal ([active]), one of its widget's text fields ([field]) or its page ([browser]). */
    val typing get() = active != null || field != null || browser != null

    /** The widgets holding the home screen still; see [HomeLock]. */
    private val holds = HomeLock()

    /** Home is being edited (a tile selected, a folder open): a focused page doesn't hold it still, so it can be moved. */
    var editing by mutableStateOf(false)

    /**
     * Something holds the home screen still: the pages, the swipe up and the long press wait until it lets go. A widget
     * showing whose `lock:` holds, or a page that has the tile, so a swipe that starts beside the page turns nothing and a
     * long press lifts nothing; editing lets go of the page's, since a locked screen can't be rearranged.
     */
    val locked get() = holds.locked || (browser != null && !editing)

    /** The widgets showing, and those of them whose `lock:` holds now; see [HomeLock.widgets]. */
    fun holdWidgets(
        showing: Set<Any>,
        holding: Set<Any>,
    ) = holds.widgets(showing, holding)

    /**
     * Back or the cue's button: the tile lets go first (a page that kept it would only hold the screen again), then every
     * widget's hold does, until its lock turns false.
     */
    fun unlock() {
        deactivate()
        holds.unlockAll()
    }

    /** [instance]'s tile has the keyboard or the touches: its terminal, one of its text fields or one of its pages. */
    fun typingIn(instance: WidgetInstance) = instance.owns(active) || instance.owns(browser) || field?.widget === instance

    init {
        wm.claim = { window -> sessions.firstOrNull { it.appId == window.appId }?.attach(window) != null }
        wm.release = { window -> sessions.firstOrNull { it.window === window }?.detach() }
    }

    /** Whether [appId] is a tile's terminal at a size of the widget's own, which foot.ini's doesn't change. */
    fun hasOwnFont(appId: String) = sessions.any { it.appId == appId && it.fontSize != null }

    /** The tile that has the keyboard, if any. */
    val active: EmbeddedTerminal?
        get() {
            val focused = wm.focused ?: return null
            return sessions.firstOrNull { it.window === focused }
        }

    fun create(
        command: String?,
        fontSize: Double?,
    ): EmbeddedTerminal = EmbeddedTerminal(this, "$APP_ID_PREFIX${nextId++}", command, fontSize).also { sessions += it }

    internal fun forget(term: EmbeddedTerminal) {
        sessions -= term
    }

    fun activate(term: EmbeddedTerminal) {
        val window = term.window ?: return
        tile = null
        // Unfolded, two pages of home show at once: the tile tapped is the one that takes the keyboard and the touches.
        releaseBrowser()
        wm.focus(window)
        keyboard?.show()
    }

    /**
     * Gives [window] the keyboard back once an Android screen that covered it is gone, like the photo picker: a tile's
     * terminal takes it as a tap would, a Linux app's window as its activity resumes. False if the window is gone.
     */
    fun refocus(window: XdgToplevel): Boolean {
        sessions.firstOrNull { it.window === window }?.let {
            activate(it)
            return true
        }
        if (window !in wm.appWindows) return false
        if (wm.focused !== window) wm.focus(window)
        return true
    }

    fun deactivate() {
        if (active != null) {
            // Keys still down, like the Super of Super+Esc, would stay held for the terminal.
            runtime.keyboard.releaseHeld()
            wm.focus(null)
        }
        tile = null
        keyboard?.hide()
        field?.release()
        field = null
        releaseBrowser()
    }

    /** [f] took focus, and with it the keyboard. */
    fun focused(f: TileField) {
        if (active != null) wm.focus(null)
        keyboard?.hide()
        tile = null
        // A page on another tile showing beside this one lets go.
        releaseBrowser()
        field = f
    }

    /** [f] lost focus. */
    fun unfocused(f: TileField) {
        if (field === f) field = null
    }

    /** The tile's [b] was tapped: it takes the page's own touches, and a terminal or a field that had them lets go. */
    fun focused(b: EmbeddedBrowser) {
        if (active != null) wm.focus(null)
        keyboard?.hide()
        tile = null
        field?.release()
        field = null
        browser = b
    }

    /** [b] let go: its page closed, or the tile went away with it. */
    fun unfocused(b: EmbeddedBrowser) {
        if (browser === b) browser = null
    }

    /** The page that has the touches lets go of them, and its field of the keyboard. */
    private fun releaseBrowser() {
        browser?.clearFocus()
        browser = null
    }

    /** What the typing tile shows: its page or its terminal, measured in the window. */
    private val surfaceBounds get() = browser?.bounds ?: active?.bounds

    /**
     * A press at window point [p]: outside the typing tile, it gives the home screen its touches back. The whole tile,
     * not only its terminal: a widget's own keys beside its Terminal press keys in it rather than taking the keyboard away.
     */
    fun pressAt(p: Offset) {
        val bounds = typingBounds(field != null, tile, surfaceBounds) ?: return
        if (extraKeys?.contains(p) == true) return
        if (!bounds.translate(0f, -lift).contains(p)) deactivate()
    }

    /**
     * The lift that keeps the typing tile's bottom above a soft keyboard of
     * [imeHeight] in a window [windowHeight] tall, but its top below [top] (the
     * status bar); read while drawing, so it follows the keyboard's animation
     * without recomposing. A tile too tall for both gives up the rest at its
     * bottom ([cut]), kept from the keyboard's [imeTarget] so foot resizes once, not on
     * every frame of the animation, and never below [minHeight].
     */
    fun liftFor(
        imeHeight: Int,
        imeTarget: Int,
        windowHeight: Int,
        margin: Float,
        top: Float,
        minHeight: Float,
    ): Float {
        val bounds = typingBounds(field != null, tile, surfaceBounds)
        val (l, c) = bounds?.let { liftAndCut(it, imeHeight, imeTarget, windowHeight, margin, top, minHeight) } ?: (0f to 0f)
        lift = l
        cut = c
        return lift
    }

    internal fun launch(
        term: EmbeddedTerminal,
        onExit: () -> Unit,
    ) {
        val font = term.fontSize?.let { " -o " + shellQuote("main.font=${runtime.terminalFont.family}:size=${TerminalFont.format(it)}") }.orEmpty()
        val command = term.command?.let { " -e bash -c " + shellQuote(it) }.orEmpty()
        // The tile's glass is the background: foot's own shows through, as cells colored by an app don't.
        runtime.launch("foot --app-id=${term.appId} -o colors-dark.alpha=0$font$command", onExit)
    }

    internal fun close(window: XdgToplevel) = wm.close(window)

    internal val server get() = runtime.server
    internal val windowManager get() = wm

    companion object {
        /** Tiles' foot app_ids, numbered on. */
        const val APP_ID_PREFIX = "bellatrix.tile-"

        /**
         * What the lift keeps clear: the typing tile's whole tile, so its frame clears the keys too, measured before the
         * cut, which would otherwise feed back into it. A focused field's tile counts once it's measured, never a
         * terminal's bounds in its place; a terminal falls back to its own until its tile is. A page falls back to its
         * own bounds the same way: it is what its tile shows, and a page's field raises the WebView's keyboard.
         */
        internal fun typingBounds(
            fieldFocused: Boolean,
            tile: Rect?,
            surface: Rect?,
        ): Rect? = if (fieldFocused) tile else surface?.let { tile ?: it }

        /** The lift and cut for [bounds], see [liftFor]. */
        internal fun liftAndCut(
            bounds: Rect,
            imeHeight: Int,
            imeTarget: Int,
            windowHeight: Int,
            margin: Float,
            top: Float,
            minHeight: Float,
        ): Pair<Float, Float> {
            fun overlap(ime: Int) = if (ime == 0) 0f else (bounds.bottom + margin - (windowHeight - ime)).coerceAtLeast(0f)
            val room = (bounds.top - top).coerceAtLeast(0f)
            return minOf(overlap(imeHeight), room) to (overlap(imeTarget) - room).coerceIn(0f, (bounds.height - minHeight).coerceAtLeast(0f))
        }
    }
}

/**
 * The widgets holding the home screen still, from their `lock:`. A set, since two can hold it at once and one letting go
 * must not free the screen the other holds. Never saved, so a restart comes up unlocked. Main thread only.
 */
internal class HomeLock {
    // mutableStateSetOf doesn't exist; a map with unit values is the same thing, and recomposes what reads it.
    private val widgets = mutableStateMapOf<Any, Unit>()

    /**
     * Widgets whose hold Back or the cue let go of. Their `lock:` still says true, but the person said otherwise: they
     * stay let go until it's seen false, so the next game, not this one, holds the screen again. A page turned away from
     * and back doesn't count as false. Weak, so a widget removed while let go isn't kept for it.
     */
    private val released: MutableSet<Any> = Collections.newSetFromMap(WeakHashMap())

    /** Something holds the home screen still. */
    val locked get() = widgets.isNotEmpty()

    /**
     * The widgets [showing], and those of them whose `lock:` [holding] now, in place of the ones before: a widget whose
     * lock turned false, or that went out of sight (its page turned away, it was removed or reloaded), lets go.
     */
    fun widgets(
        showing: Set<Any>,
        holding: Set<Any>,
    ) {
        released.removeAll { it in showing && it !in holding }
        val now = holding - released
        widgets.keys.retainAll(now)
        now.forEach { widgets[it] = Unit }
    }

    /** Back or the cue's button: everything lets go, and the widgets' locks stay let go until they turn false. */
    fun unlockAll() {
        released.addAll(widgets.keys)
        widgets.clear()
    }
}

/** A text field on a home tile's widget, which has the keyboard while it's [TerminalTiles.field]; [release] takes its focus away. */
class TileField(
    /** Its widget's instance, to tell which tile lifts. */
    val widget: Any,
    val release: () -> Unit,
)
