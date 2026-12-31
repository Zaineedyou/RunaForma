package com.bellatrixos.widgets.render

import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bellatrixos.ui.BrowserView
import com.bellatrixos.ui.LauncherStyle
import com.bellatrixos.ui.Palette
import com.bellatrixos.ui.home.TerminalView
import com.bellatrixos.widgets.lang.Builtins
import com.bellatrixos.widgets.lang.Env
import com.bellatrixos.widgets.lang.Num
import com.bellatrixos.widgets.lang.Null
import com.bellatrixos.widgets.lang.Str
import com.bellatrixos.widgets.lang.WNode
import com.bellatrixos.widgets.lang.num
import com.bellatrixos.widgets.lang.text
import com.bellatrixos.widgets.lang.textOrNull
import com.bellatrixos.widgets.runtime.PicturePainter
import com.bellatrixos.widgets.runtime.WidgetImage
import com.bellatrixos.widgets.runtime.WidgetInstance
import kotlin.math.min
import com.bellatrixos.widgets.runtime.browser
import com.bellatrixos.widgets.runtime.image
import com.bellatrixos.widgets.runtime.imageShown
import com.bellatrixos.widgets.runtime.terminal

private val SIZING = setOf("width", "height", "size", "fill", "weight")

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Element(
    el: WNode.Element,
    env: Env,
    inst: WidgetInstance,
    parent: Any?,
) {
    val p = remember(el, env) { Props(el, env, inst) }
    if (p.has("visible") && p.observe("visible")?.truthy == false) return
    // A Popup's size and weight are its menu's, in a window of its own: the layout it's in doesn't hold it.
    val mod = common(p, if (el.kind == "Popup") null else parent)
    val sized = SIZING.any { p.has(it) }
    // A list pulled down past its top runs it (owl 17); only Columns and Grids that scroll have one.
    val pull = el.handlers["onPull"]?.let { pullToRefresh(it, env, inst) } ?: Modifier
    when (el.kind) {
        "Column" -> {
            val gap = (p.observe("gap")?.num() ?: 4.0).dp
            val arrangement = vertical(p.observe("justify")?.toString(), gap)
            val alignment =
                when (p.observe("align")?.toString()) {
                    "center" -> Alignment.CenterHorizontally
                    "end" -> Alignment.End
                    else -> Alignment.Start
                }
            if (p.observe("lazy")?.truthy == true) {
                LazyNodes(el.children, env, inst, mod.then(pull), null, arrangement.takeIf { p.has("justify") }, alignment, gap, p.observe("reverse")?.truthy == true)
            } else {
                val hug = columnHugs(inst.program.level, sized, parent is RowScope, parent is ColumnScope && LocalHug.current)
                HoldingPopups(el, mod, env, inst) { m, children ->
                    Column(
                        m.then(pull).then(if (p.observe("scroll")?.truthy == true) Modifier.scrolls(rememberScrollState()) else Modifier),
                        verticalArrangement = arrangement,
                        horizontalAlignment = alignment,
                    ) { CompositionLocalProvider(LocalHug provides hug) { Nodes(children, env, inst, this) } }
                }
            }
        }
        "Row", "Flow", "Flex" -> {
            val gap = (p.observe("gap")?.num() ?: 8.0).dp
            val vertical =
                when (p.observe("align")?.toString()) {
                    "top", "start" -> Alignment.Top
                    "bottom", "end" -> Alignment.Bottom
                    else -> Alignment.CenterVertically
                }
            val arr = horizontal(p.observe("justify")?.toString(), gap)
            HoldingPopups(el, mod, env, inst) { m, children ->
                if (el.kind == "Flow" || el.kind == "Flex" || p.observe("wrap")?.truthy == true) {
                    FlowRow(m, horizontalArrangement = arr, verticalArrangement = Arrangement.spacedBy(gap), itemVerticalAlignment = vertical) {
                        Nodes(children, env, inst, this)
                    }
                } else {
                    Row(m, horizontalArrangement = arr, verticalAlignment = vertical) { Nodes(children, env, inst, this) }
                }
            }
        }
        "Box", "Anchor" -> Box(mod, contentAlignment = boxAlign(p.observe("align")?.toString())) { Nodes(el.children, env, inst, this) }
        "Popup" -> PopupNode(el, p, mod, env, inst)
        "Grid" -> {
            val columns = (p.observe("columns")?.num() ?: 2.0).toInt().coerceIn(1, 12)
            val gap = (p.observe("gap")?.num() ?: 6.0).dp
            if (p.observe("lazy")?.truthy == true) {
                LazyNodes(el.children, env, inst, mod.then(pull), columns, null, Alignment.Start, gap, p.observe("reverse")?.truthy == true)
            } else {
                Grid(mod, columns, gap) { Nodes(el.children, env, inst, null) }
            }
        }
        // Since owl 10 a Text in a Row or Flow is as wide as its text; before, it took the whole width unless sized.
        "Text" -> TextNode(p, mod, parent is RowScope && inst.program.level >= 10 || parent is ColumnScope && LocalHug.current)
        "Button" -> {
            val color = p.color("color") { Palette.accent }
            val radius = p.float("radius", 8f * LauncherStyle.cornerScale)
            Box(
                mod
                    .drawBehind {
                        val w = 1.dp.toPx()
                        val r = CornerRadius(radius().dp.toPx())
                        drawRoundRect(color(), Offset(w / 2, w / 2), Size(size.width - w, size.height - w), r, style = Stroke(w))
                    }.padding(horizontal = 10.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(p.observe("text")?.text().orEmpty(), style = WidgetMono, maxLines = 1, overflow = TextOverflow.Ellipsis, color = ColorProducer { color() })
            }
        }
        "Progress" -> {
            val value = p.float("value", 0f)
            val max = p.float("max", 100f)
            val color = p.color("color") { Palette.accent }
            val track = p.color("track") { Palette.surface }
            Spacer(
                mod.then(if (sized) Modifier else Modifier.fillMaxWidth().height(8.dp)).drawBehind {
                    drawRect(track())
                    val f = (value() / max().coerceAtLeast(1e-6f)).coerceIn(0f, 1f)
                    drawRect(color(), size = Size(size.width * f, size.height))
                },
            )
        }
        "Ring" -> {
            val value = p.float("value", 0f)
            val max = p.float("max", 1f)
            val thickness = p.float("thickness", 6f)
            val start = p.float("start", 0f)
            val sweep = p.float("sweep", 360f)
            val color = p.color("color") { Palette.accent }
            val track = p.color("track") { Palette.surface }
            Spacer(
                mod.then(if (sized) Modifier else Modifier.size(64.dp)).drawBehind {
                    val t = thickness().dp.toPx()
                    val d = min(size.width, size.height) - t
                    val topLeft = Offset((size.width - d) / 2, (size.height - d) / 2)
                    val arc = Size(d, d)
                    drawArc(track(), start() - 90f, sweep(), false, topLeft, arc, style = Stroke(t, cap = StrokeCap.Round))
                    val f = (value() / max().coerceAtLeast(1e-6f)).coerceIn(0f, 1f)
                    if (f > 0f) drawArc(color(), start() - 90f, sweep() * f, false, topLeft, arc, style = Stroke(t, cap = StrokeCap.Round))
                },
            )
        }
        "Sparkline" -> {
            val color = p.color("color") { Palette.accent }
            val thickness = p.float("thickness", 2f)
            Spacer(
                mod.then(if (sized) Modifier else Modifier.fillMaxWidth().height(48.dp)).drawBehind {
                    val points = Builtins.iterable(p.now("values") ?: return@drawBehind).mapNotNull { it.num()?.toFloat() }
                    if (points.size < 2) return@drawBehind
                    val lo = p.now("min")?.num()?.toFloat() ?: 0f
                    // Auto-scaled lines get headroom so the peak isn't glued to the top edge.
                    val hi = p.now("max")?.num()?.toFloat() ?: (lo + (points.max() - lo) * 1.15f).coerceAtLeast(lo + 1f)
                    val path = Path()
                    points.forEachIndexed { i, v ->
                        val x = size.width * i / (points.size - 1)
                        val y = size.height * (1 - ((v - lo) / (hi - lo)).coerceIn(0f, 1f))
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    val c = color()
                    val fill = p.now("area")
                    if (fill != null && fill.truthy) {
                        val area = Path().apply {
                            addPath(path)
                            lineTo(size.width, size.height)
                            lineTo(0f, size.height)
                            close()
                        }
                        drawPath(area, p.color(fill) ?: c.copy(alpha = 0.2f))
                    }
                    drawPath(path, c, style = Stroke(thickness().dp.toPx(), cap = StrokeCap.Round))
                },
            )
        }
        "Image" -> {
            // A src still loading is no image yet, not one named "null".
            val src = p.observe("src").textOrNull().orEmpty()
            // Images on show are kept before others when there are more than a widget keeps.
            DisposableEffect(inst, src) {
                inst.imageShown(src, true)
                onDispose { inst.imageShown(src, false) }
            }
            val image =
                if (src.startsWith("media:")) {
                    // Album art isn't a file to watch: look again whenever a source (the media one) updates,
                    // but recompose only when the art itself changed, not on every tick of every source.
                    remember(src) {
                        derivedStateOf(referentialEqualityPolicy()) {
                            inst.updates.intValue
                            inst.image(src)
                        }
                    }.value
                } else {
                    inst.image(src)
                }
            val scale =
                when (p.observe("fit")?.toString()) {
                    "cover" -> ContentScale.Crop
                    "fill" -> ContentScale.FillBounds
                    else -> ContentScale.Fit
                }
            when (image) {
                is WidgetImage.Raster -> {
                    val bitmap = image.bitmap
                    // An alpha-only image (an app icon's silhouette, with monochrome icons) needs a color to show.
                    val tint = p.observe("tint")?.let { p.color(it) } ?: Palette.foreground.takeIf { bitmap.config == ImageBitmapConfig.Alpha8 }
                    Image(bitmap, p.observe("label")?.toString(), mod, contentScale = scale, colorFilter = tint?.let { ColorFilter.tint(it) })
                }
                is WidgetImage.Vector -> {
                    val tint = p.observe("tint")?.let { p.color(it) }
                    Image(remember(image) { PicturePainter(image.picture) }, p.observe("label")?.toString(), mod, contentScale = scale, colorFilter = tint?.let { ColorFilter.tint(it) })
                }
                null -> {}
            }
        }
        "Canvas" -> CanvasNode(p, mod.then(if (sized) Modifier else Modifier.fillMaxSize()))
        "Shader" -> {
            val m = mod.then(if (sized) Modifier else Modifier.fillMaxSize())
            if (Build.VERSION.SDK_INT >= 33) {
                ShaderNode(p, m)
            } else {
                val fallback = p.color("fallback") { Palette.surface }
                Spacer(m.drawBehind { drawRect(fallback()) })
            }
        }
        "Spacer" -> Spacer(mod)
        "Slider" -> SliderNode(p, mod, sized)
        "Input" -> InputNode(p, mod, sized)
        "Terminal" -> {
            val command = p.observe("command")
            val fontSize = p.observe("fontSize")?.num()
            // A command built from a value still loading waits for it, rather than starting a shell and restarting.
            if (command != Null) {
                val term = remember(el, command, fontSize) { inst.terminal(el, command?.toString(), fontSize) }
                TerminalView(term, mod.then(if (sized) Modifier else Modifier.fillMaxSize()))
            }
        }
        "Browser" -> {
            val url = p.observe("url")?.takeIf { it != Null }?.toString()
            // Script off unless the node asks: it's what makes a page able to do anything on its own.
            val js = p.observe("js")?.truthy == true
            // A NaN or negative zoom would throw as the page's text size is worked out; 1 is the page's own.
            val zoom = p.observe("zoom")?.num()?.takeIf { it.isFinite() && it > 0 } ?: 1.0
            // A URL built from a value still loading waits for it, rather than loading about:blank first.
            if (url != null) {
                val page = remember(el, url, js, zoom) { inst.browser(el, url, js, zoom) }
                BrowserView(
                    page,
                    mod.then(if (sized) Modifier else Modifier.fillMaxSize()),
                    onTitle = el.handlers["onTitle"]?.let { a -> { v: String -> a.run(p.env, listOf(Str(v))) } },
                    onNavigate = el.handlers["onNavigate"]?.let { a -> { v: String -> a.run(p.env, listOf(Str(v))) } },
                    onProgress = el.handlers["onProgress"]?.let { a -> { v: Double -> a.run(p.env, listOf(Num(v))) } },
                )
            }
        }
    }
}
