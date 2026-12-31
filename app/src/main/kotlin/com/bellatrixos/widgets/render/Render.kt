package com.bellatrixos.widgets.render

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.sp
import com.bellatrixos.ui.Mono
import com.bellatrixos.ui.home.TerminalTiles
import com.bellatrixos.widgets.lang.Builtins
import com.bellatrixos.widgets.lang.Gradient
import com.bellatrixos.widgets.lang.MAX_FPS
import com.bellatrixos.widgets.runtime.WidgetInstance
import kotlinx.coroutines.flow.first
import kotlin.math.max
import com.bellatrixos.widgets.runtime.frame
import com.bellatrixos.widgets.runtime.frameRate
import com.bellatrixos.widgets.runtime.setScreen
import com.bellatrixos.widgets.runtime.setTile

/** Whether the home screen is hidden (drawer, full-screen panel); animated widgets stop ticking while it is. */
val LocalHomeCovered = staticCompositionLocalOf<() -> Boolean> { { false } }

/** Whether a widget screen kept composed is out of sight (see [WidgetScreen]). */
internal val LocalScreenHidden = staticCompositionLocalOf<() -> Boolean> { { false } }

/** Whether an Input's `focus` may take focus: only on a screen the user opened, never on a tile or in a preview. */
val LocalInputFocus = staticCompositionLocalOf { false }

/**
 * Told when a Popup opens: in the drawer's place, the prompt bar lets go of the keyboard for good then. A menu's window
 * takes focus, which hides the keyboard; without this it would come back as the menu closes, only to go again as the
 * drawer does.
 */
val LocalMenuOpened = staticCompositionLocalOf<() -> Unit> { {} }

/** On home's tiles: an Input there that takes the keyboard tells these, so its tile lifts above it like a terminal's. */
val LocalHomeTiles = staticCompositionLocalOf<TerminalTiles?> { null }

/** The widget's content inside its tile: padding, optional background, and the node tree. */
@Composable
fun WidgetContent(
    inst: WidgetInstance,
    modifier: Modifier = Modifier,
    /** The tile's size in grid cells, for `cols` and `rows`. */
    cells: Pair<Int, Int>? = null,
    /** What the nodes keep clear of, inside the background: a face's, the camera cutout. */
    insets: WindowInsets? = null,
) {
    val program = inst.program
    SideEffect { inst.setTile(cells?.first, cells?.second, null, null) }
    val density = LocalDensity.current.density
    if (program.animated) FrameClock(inst, LocalHomeCovered.current)
    val bg = program.background
    Column(
        modifier
            .onSizeChanged { inst.setTile(null, null, (it.width / density).toDouble(), (it.height / density).toDouble()) }
            .then(
                if (bg != null) {
                    Modifier.drawBehind {
                        when (val v = inst.eval(bg, inst.root, "background")) {
                            is Gradient -> if (program.level >= 10) drawRect(backgroundBrush(v, size, inst))
                            else -> Builtins.argb(v, inst)?.let { drawRect(Color(it)) }
                        }
                    }
                } else {
                    Modifier
                },
            )
            .then(if (insets != null) Modifier.windowInsetsPadding(insets) else Modifier)
            .padding(inset(program.padding)),
    ) {
        CompositionLocalProvider(LocalLongPress provides program.isFace, LocalRipple provides program.isFace) {
            Nodes(program.root, inst.root, inst, this)
        }
    }
}

/** Whether nodes here take long presses: in screens, apps and faces, not on a tile, where the home screen has them. */
val LocalLongPress = staticCompositionLocalOf { false }

/** Whether nodes that take taps ripple: in screens, apps, panels and faces, not on a widget's tile or in a key bar. */
internal val LocalRipple = staticCompositionLocalOf { false }

/** Whether the Column around these nodes is as wide as its content, so its Texts are as wide as their text (see [columnHugs]). */
internal val LocalHug = staticCompositionLocalOf { false }

/**
 * Since owl 11 a Column in a Row or Flow without `width`, `weight` or `fill` is as wide as its content: its Texts are
 * as wide as their text, as they are in the Row, and so is a Column like it inside. Before, its first Text took all
 * the width the Row had left, and a row of icon-over-label cells showed only the first.
 */
internal fun columnHugs(
    level: Int,
    sized: Boolean,
    inRow: Boolean,
    inHuggingColumn: Boolean,
) = level >= 11 && !sized && (inRow || inHuggingColumn)

/**
 * Where a node's onLongPress says it took a long press, so the home screen around a face knows not to open its menu
 * for the same one; see [com.bellatrixos.ui.home.HomeGrid].
 */
class LongPressClaim {
    /** When the last long press was taken, in uptime milliseconds. */
    @Volatile var at = 0L
        private set

    fun claim() {
        at = android.os.SystemClock.uptimeMillis()
    }
}

val LocalLongPressClaim = staticCompositionLocalOf<LongPressClaim?> { null }

/** Widget text, 13sp as widgets were made for, whatever size the launcher's own text is. */
internal val WidgetMono get() = Mono.copy(fontSize = 13.sp)

/** The widget's screen { } block, filling [modifier]; `screenWidth` and `screenHeight` follow its size. */
@Composable
fun WidgetScreen(
    inst: WidgetInstance,
    modifier: Modifier = Modifier,
    /** Kept while out of sight, as the closed drawer is: its frame clock stops, and its lists go back to their start. */
    hidden: () -> Boolean = { false },
) = CompositionLocalProvider(LocalScreenHidden provides hidden) { ScreenNodes(inst, modifier, Modifier.fillMaxSize(), ripple = true) }

/** Extra keys (`keybar "…" { }`): their nodes over the soft keyboard, as wide as there's room for and as tall as they are. */
@Composable
fun WidgetKeybar(
    inst: WidgetInstance,
    modifier: Modifier = Modifier,
) = ScreenNodes(inst, modifier, Modifier.fillMaxWidth(), ripple = false)

@Composable
private fun ScreenNodes(
    inst: WidgetInstance,
    modifier: Modifier,
    column: Modifier,
    ripple: Boolean,
) {
    val nodes = inst.program.screen ?: return
    if (inst.program.animated) FrameClock(inst, LocalScreenHidden.current)
    BoxWithConstraints(modifier) {
        // Set before the nodes compose, so the first frame already has the size instead of null.
        inst.setScreen(maxWidth.value.toDouble(), maxHeight.value.toDouble())
        Column(column) {
            CompositionLocalProvider(LocalLongPress provides true, LocalRipple provides ripple) {
                Nodes(nodes, inst.root, inst, this)
            }
        }
    }
}

/**
 * A frame clock for widgets that read `time`, only while they're on screen ([covered] is false)
 * and something still reads it: a `time` under an `if` that's false, like a backdrop drawn only
 * while music plays, stops it after a few frames, and the next read starts it again. At most
 * [MAX_FPS] frames a second, whatever the screen's rate (on a 120 Hz screen, twice it costs twice the battery for
 * motion that looks the same), or fewer as the widget's `fps:` asks.
 */
@Composable
private fun FrameClock(
    inst: WidgetInstance,
    covered: () -> Boolean,
) {
    LaunchedEffect(inst, covered) {
        val start = withFrameNanos { it }
        var frame = 0L
        var unread = 0
        // When the next tick is due. A frame up to a quarter of a tick early takes it, so a 60 Hz screen ticks on each
        // frame, 90 Hz on two in three and 120 Hz on every other one.
        var due = start
        var last = start
        while (true) {
            if (covered()) snapshotFlow { covered() }.first { !it }
            // An `every frame` widget moves things each frame, whether or not anything reads `time`.
            if (unread >= 3 && !inst.runsEachFrame) {
                inst.awaitTimeRead(start)
                unread = 0
            }
            // As often as the widget's fps: asks for now, at most MAX_FPS.
            val tick = (1e9 / inst.frameRate()).toLong()
            withFrameNanos { now ->
                if (now < due - tick / 4) return@withFrameNanos
                // Behind by more than a tick (covered, or a long frame): the next one is a tick from now.
                due = if (now - due > tick) now + tick else due + tick
                // Widgets that draw slowly get half the frame rate instead of stalling the home screen.
                if (inst.slow && frame++ % 2 != 0L) return@withFrameNanos
                unread = if (inst.timeRead) 0 else unread + 1
                inst.timeRead = false
                inst.time = (now - start) / 1e9
                inst.frame((now - last) / 1e9)
                last = now
            }
        }
    }
}

/**
 * A gradient behind a node or a face. Its points are fractions of the size, 0 to 1 across and down, and a
 * radial one's radius a fraction of the longer side, so it fits whatever size the node turns out to be.
 */
internal fun backgroundBrush(
    g: Gradient,
    size: Size,
    inst: WidgetInstance,
): Brush {
    val colors = g.colors.map { Color(Builtins.argb(it, inst) ?: 0) }
    val c = g.coords
    return if (g.radial) {
        Brush.radialGradient(colors, Offset(c[0] * size.width, c[1] * size.height), (c[2] * max(size.width, size.height)).coerceAtLeast(0.01f))
    } else {
        Brush.linearGradient(colors, Offset(c[0] * size.width, c[1] * size.height), Offset(c[2] * size.width, c[3] * size.height))
    }
}
