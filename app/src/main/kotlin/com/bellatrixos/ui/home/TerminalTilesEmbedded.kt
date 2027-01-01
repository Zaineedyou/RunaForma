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

/** One tile's terminal. Its foot starts when the tile first shows and runs until the widget goes away. */
class EmbeddedTerminal internal constructor(
    internal val tiles: TerminalTiles,
    val appId: String,
    val command: String?,
    val fontSize: Double?,
) {
    private val main = Handler(Looper.getMainLooper())

    var window by mutableStateOf<XdgToplevel?>(null)
        private set

    /** foot is starting or running. */
    var running by mutableStateOf(false)
        private set

    private var closed = false
    private var started = false

    /** Where the tile is, in window pixels, as if the home screen weren't lifted. */
    internal var bounds = Rect.Zero

    /** Paging a tile back into composition must not restart an exited terminal. */
    internal fun autoStart() {
        if (!started) start()
    }

    fun start() {
        if (running || closed) return
        started = true
        running = true
        tiles.launch(this) {
            main.post {
                running = false
                window = null
                if (closed) tiles.forget(this)
            }
        }
    }

    /**
     * Ends the terminal (the widget was removed or changed, or reloaded for a new language); foot closes its shell.
     * One still starting stays claimable until its window shows up, else that window would open as an app of its own.
     */
    fun close() {
        closed = true
        if (running && window == null) return
        tiles.forget(this)
        window?.let(tiles::close)
    }

    internal fun attach(w: XdgToplevel) {
        // Closed while foot was still starting: it goes as soon as it shows up.
        if (closed) {
            tiles.forget(this)
            tiles.close(w)
        } else {
            window = w
        }
    }

    internal fun detach() {
        window = null
    }
}

/** The tile's content: the terminal's pixels, and its input once it's tapped, if it's [interactive]. */
@Composable
fun TerminalView(
    term: EmbeddedTerminal,
    modifier: Modifier,
    interactive: Boolean = true,
) {
    val tiles = term.tiles
    val window = term.window
    val active = tiles.active === term
    LaunchedEffect(term) { term.autoStart() }
    // Keys that went into the terminal come back out to it as it lets the keyboard go, rather than to wherever
    // Android gives the window's focus.
    val back = remember { FocusRequester() }
    var keysIn by remember { mutableStateOf(false) }
    LaunchedEffect(active) {
        if (active || !keysIn) return@LaunchedEffect
        keysIn = false
        withFrameNanos {}
        back.requestFocus()
    }
    // The tile's tab went away (its visible turned false) or the node did: out of sight, the terminal mustn't keep the
    // keyboard, or the home screen lifted for a tile that no longer shows.
    DisposableEffect(term) { onDispose { if (tiles.active === term) tiles.deactivate() } }
    Box(modifier.onGloballyPositioned { term.bounds = it.boundsInWindow().translate(0f, tiles.lift) }) {
        AndroidView(
            factory = { EmbeddedWindowView(it, tiles) },
            update = { it.window = window },
            onRelease = { it.window = null },
            modifier = Modifier.fillMaxSize(),
        )
        // Keys reach the terminal inside its tile (Enter on the tile, or Right): Enter there types into it, as a tap
        // does, or restarts it once it has exited.
        when {
            window == null ->
                Box(
                    Modifier
                        .fillMaxSize()
                        .keyActivated({ term.start() }, null, ring = true)
                        .pointerInput(term) { detectTapGestures { term.start() } },
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(stringResource(if (term.running) R.string.home_terminal_starting else R.string.home_terminal_exited), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
                }
            active -> {
                // Over the TextureView, which Compose's pointer input doesn't reach.
                // A tap on the prompt line brings the keyboard back, as the ⌨ button does.
                Box(Modifier.fillMaxSize().linuxWindowInput(tiles.windowManager, window) { tiles.keyboard?.takeUnless { it.showing }?.show() })
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .size(32.dp)
                        .background(Palette.overlay, CircleShape)
                        .clickable { tiles.keyboard?.toggle() },
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText("⌨", style = Mono.copy(color = Palette.foreground))
                }
            }
            interactive ->
                Box(
                    Modifier
                        .fillMaxSize()
                        .focusRequester(back)
                        .keyActivated({
                            keysIn = true
                            tiles.activate(term)
                        }, null, ring = true)
                        .pointerInput(term) { detectTapGestures { tiles.activate(term) } },
                )
        }
    }
}

/**
 * Draws an embedded window with a [WindowRenderer], like LinuxWindowActivity's
 * SurfaceView, but into a TextureView: it moves, clips and lifts with the
 * Compose tile around it (a SurfaceView would stay behind on its own layer).
 */
private class EmbeddedWindowView(
    context: Context,
    private val tiles: TerminalTiles,
) : TextureView(context),
    TextureView.SurfaceTextureListener {
    private var surface: Surface? = null
    private var surfaceWidth = 0
    private var surfaceHeight = 0
    private var renderer: WindowRenderer? = null

    /**
     * Whether home is out of sight (its activity stopped): the renderer lets go of the surface, and with it the frames
     * it tells the terminal are done, so a busy one (`yes`, btop) stops drawing until home shows again. Its surface
     * stays meanwhile, and a busy tile kept the launcher drawing for it behind other apps.
     */
    private var stopped = false
    private val lifecycle =
        LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    stopped = true
                    renderer?.detach()
                }
                Lifecycle.Event.ON_START -> {
                    stopped = false
                    surface?.let(::attachSurface)
                }
                else -> Unit
            }
        }

    var window: XdgToplevel? = null
        set(value) {
            if (value === field) return
            unbind()
            field = value
            bind()
        }

    init {
        surfaceTextureListener = this
        // The tile's glass shows through where foot draws its default background, at glass.opacity.
        isOpaque = false
    }

    private fun bind() {
        val w = window ?: return
        if (renderer != null || !isAttachedToWindow) return
        val r = WindowRenderer(tiles.server, w, translucent = true).also { it.background = android.graphics.Color.TRANSPARENT }
        renderer = r
        showing.getOrPut(w) { ArrayList() } += r
        w.renderer = r
        surface?.let { attachSurface(it) }
    }

    private fun unbind() {
        val r = renderer ?: return
        window?.let { w ->
            val others = showing[w]?.apply { remove(r) }
            if (others.isNullOrEmpty()) showing -= w
            // A tile carried while arranging is drawn twice; the copy that stays takes over the frames.
            if (w.renderer === r) w.renderer = others?.lastOrNull()?.also { it.requestFrame() }
        }
        r.release()
        renderer = null
    }

    companion object {
        /** Views drawing each window, oldest first. */
        private val showing = HashMap<XdgToplevel, ArrayList<WindowRenderer>>()
    }

    private fun attachSurface(s: Surface) {
        if (!stopped) renderer?.attach(s, surfaceWidth, surfaceHeight)
        window?.let { tiles.windowManager.applyAppLayout(it, surfaceWidth, surfaceHeight) }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        findViewTreeLifecycleOwner()?.lifecycle?.let { stopped = !it.currentState.isAtLeast(Lifecycle.State.STARTED); it.addObserver(lifecycle) }
        bind()
    }

    override fun onDetachedFromWindow() {
        findViewTreeLifecycleOwner()?.lifecycle?.removeObserver(lifecycle)
        unbind()
        super.onDetachedFromWindow()
    }

    override fun onSurfaceTextureAvailable(
        st: SurfaceTexture,
        width: Int,
        height: Int,
    ) {
        surfaceWidth = width
        surfaceHeight = height
        attachSurface(Surface(st).also { surface = it })
    }

    override fun onSurfaceTextureSizeChanged(
        st: SurfaceTexture,
        width: Int,
        height: Int,
    ) {
        surfaceWidth = width
        surfaceHeight = height
        surface?.let(::attachSurface)
    }

    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
        renderer?.detach()
        surface?.release()
        surface = null
        return true
    }

    override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
}
