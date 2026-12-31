package com.bellatrixos.widgets.render

import android.graphics.RuntimeShader
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.SnapshotStateObserver
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.DrawStyle
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.bellatrixos.ui.LauncherStyle
import com.bellatrixos.ui.Palette
import com.bellatrixos.widgets.lang.Builtins
import com.bellatrixos.widgets.lang.Scene3d
import com.bellatrixos.widgets.lang.Compiler
import com.bellatrixos.widgets.lang.Env
import com.bellatrixos.widgets.lang.Gradient
import com.bellatrixos.widgets.lang.Lst
import com.bellatrixos.widgets.lang.Null
import com.bellatrixos.widgets.lang.Num
import com.bellatrixos.widgets.lang.Obj
import com.bellatrixos.widgets.lang.ShaderCost
import com.bellatrixos.widgets.lang.Value
import com.bellatrixos.widgets.lang.WNode
import com.bellatrixos.widgets.lang.WidgetError
import com.bellatrixos.widgets.lang.num
import com.bellatrixos.widgets.lang.text
import com.bellatrixos.widgets.runtime.WidgetImage
import com.bellatrixos.widgets.runtime.WidgetInstance
import com.bellatrixos.widgets.runtime.drawPicture
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.asAndroidBitmap
import java.util.IdentityHashMap
import com.bellatrixos.widgets.runtime.image
import com.bellatrixos.widgets.runtime.recordDraw
import com.bellatrixos.widgets.runtime.sprite

/** Drawing calls per frame; beyond this a Canvas stops and reports. */
private const val MAX_OPS = 2000

/** The most arguments a drawing call takes. */
private const val MAX_ARGS = 8

/** Plain-color brushes a Canvas keeps between frames. */
private const val MAX_SOLIDS = 256

/** Paths and sprite palettes a Canvas keeps between frames. */
private const val MAX_KEPT = 256

/**
 * What a Canvas keeps between frames. Paths and palettes are kept by the identity of the
 * list or map they're made from: a top-level let's art is the same value until what it
 * reads changes, and comparing its contents would cost as much as building it again.
 */

internal class Kept {
    /** Plain-color brushes by ARGB: most ops fill with one of a few colors. */
    val solids = HashMap<Int, SolidColor>()
    val paths = IdentityHashMap<Value, Path>()
    val closedPaths = IdentityHashMap<Value, Path>()
    /** A sprite palette's brushes by letter; they follow the theme, so they're dropped when it changes. */
    val palettes = IdentityHashMap<Obj, HashMap<Char, Brush?>>()
    var theme: Any? = null

    /** A scene's triangles, its arrays reused from frame to frame; see [Scene3d]. */
    val scene by lazy { Scene3d() }

    /** Images models are textured with. */
    val textures = Textures(unit = false)

    /** A layer's paint: saveLayer copies it, so one serves every layer, nested ones too. */
    val layerPaint by lazy { Paint() }
    val vertexPaint by lazy { android.graphics.Paint().apply { isFilterBitmap = true } }
}

/** The side of the bitmap an SVG texture is drawn into. */
internal const val SVG_TEXTURE_SIDE = 256

/** Where a scene's light comes from without `light:`: above, a little right and in front. */
internal val DEFAULT_LIGHT = floatArrayOf(0.4f, 1f, 0.6f)

/** How many frames an op that read `time` is drawn as it is before it's tried in a run again. */
private const val MOVING_FRAMES = 60L

/** A run recorded again on this many frames in a row is drawn as it is for a while: what it reads changes every frame. */
internal const val CHURN_FRAMES = 3

/**
 * Ops of an animated Canvas that don't read `time`, side by side in the same list,
 * recorded into a layer once and replayed every frame until something they read
 * changes. A scene that never moves under its sprites costs nothing to draw again.
 */
internal class Run(
    val layer: GraphicsLayer,
) {
    /** The ops it holds: from its start up to here. */
    var end = -1

    /** How many drawing calls it holds; a replay counts them toward MAX_OPS as drawing them would. */
    var ops = 0

    @Volatile var stale = true

    /** The frame it was last recorded on, and on how many frames in a row before that. */
    var recorded = -1L
    var streak = 0

    /** The frame it was last drawn on; one that wasn't drawn on a frame is let go. */
    var used = -1L

    /** True while its layer records it; a layer can also run its block again by itself, after the system trims memory. */
    var recording = false
}

/** A Canvas's runs, by the list their ops are in and where they start in it; see [Run]. */
internal class Runs(
    val graphics: GraphicsContext,
) {
    /** Bumped when a run goes stale, so the canvas draws again even if nothing it read itself changed. */
    val version = mutableIntStateOf(0)

    val onStale: (Run) -> Unit = { run ->
        run.stale = true
        version.intValue++
    }

    /** What each run read as it was recorded; runs straight away, on whichever thread a change is applied. */
    val observer = SnapshotStateObserver { it() }
    private val runs = IdentityHashMap<List<WNode>, HashMap<Int, Run>>()

    /** Ops that read `time`, and the frame they're tried in a run again on. */
    private val moving = IdentityHashMap<WNode, Long>()
    var frame = 0L

    /** Whether the last frame read `time`. A Canvas that doesn't only draws when what it reads changes, so runs would only add work. */
    var animating = false
    private var props: Props? = null
    private var size = Size.Zero
    private var density = 0f

    /** Starts a frame; runs recorded for another size, density or node are let go. */
    fun begin(
        p: Props,
        size: Size,
        density: Float,
    ) {
        frame++
        if (p !== props || size != this.size || density != this.density) {
            clear()
            props = p
            this.size = size
            this.density = density
        }
    }

    /** Lets go of the runs this frame didn't draw: the other side of an if, or ops that started reading time. */
    fun end() {
        val lists = runs.values.iterator()
        while (lists.hasNext()) {
            val starts = lists.next()
            val each = starts.values.iterator()
            while (each.hasNext()) {
                val run = each.next()
                if (run.used != frame) {
                    release(run)
                    each.remove()
                }
            }
            if (starts.isEmpty()) lists.remove()
        }
    }

    fun isMoving(n: WNode): Boolean {
        val until = moving[n] ?: return false
        if (until > frame) return true
        moving.remove(n)
        return false
    }

    fun moved(n: WNode) {
        moving[n] = frame + MOVING_FRAMES
    }

    fun run(
        nodes: List<WNode>,
        start: Int,
    ): Run = runs.getOrPut(nodes) { HashMap() }.getOrPut(start) { Run(graphics.createGraphicsLayer()) }.also { it.used = frame }

    private fun release(run: Run) {
        observer.clear(run)
        graphics.releaseGraphicsLayer(run.layer)
    }

    fun clear() {
        for (starts in runs.values) for (run in starts.values) release(run)
        runs.clear()
        moving.clear()
        animating = false
    }
}

/**
 * Runs a Canvas's drawing calls in the draw phase only: values they read
 * trigger a redraw, never a recomposition. Coordinates are in dp.
 */
@Composable
internal fun CanvasNode(
    p: Props,
    modifier: Modifier,
) {
    // Room for every glyph of an animated text effect (a matrix rain cycles through ~60): a smaller cache misses each frame.
    val measurer = rememberTextMeasurer(256)
    val inst = p.inst
    val kept = remember { Kept() }
    val graphics = LocalGraphicsContext.current
    val runs = remember(graphics) { Runs(graphics) }
    DisposableEffect(runs) {
        runs.observer.start()
        onDispose {
            runs.observer.stop()
            runs.clear()
        }
    }
    // Its own layer: the drawing is replayed when something around it redraws, and only re-run when what it reads changes.
    Canvas(modifier.graphicsLayer()) {
        // A run gone stale draws the canvas again.
        runs.version.intValue
        val d = density
        val env = p.env.child(Num((size.width / d).toDouble()), Num((size.height / d).toDouble()))
        runs.begin(p, size, d)
        // Only an animated canvas keeps runs: one that isn't is only drawn when something it reads changes.
        val keeping = runs.animating
        val painter = Painter(inst, measurer, this, d, kept, if (keeping) runs else null, size.width / d, size.height / d)
        val reads = inst.timeReads
        val started = System.nanoTime()
        inst.drawing {
            inst.guarded("Canvas") {
                inst.budget.run {
                    scale(d, d, pivot = Offset.Zero) {
                        with(painter) { if (keeping) paintKept(p.el.children, env) { env } else paint(p.el.children, env) }
                    }
                }
            }
        }
        runs.animating = inst.timeReads != reads
        if (keeping) runs.end() else if (!runs.animating) runs.clear()
        inst.recordDraw(System.nanoTime() - started)
    }
}

