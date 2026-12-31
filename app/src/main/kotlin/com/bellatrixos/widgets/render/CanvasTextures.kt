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

/**
 * Images as repeating shaders to texture with, kept by the bitmap they're of, for a Canvas's models and a Shader's
 * images. A texture is sampled as pixels, so an SVG is drawn into a bitmap first.
 */
internal class Textures(
    /** Whether a shader runs from 0 to 1 across its image, as a Shader samples it, rather than in its pixels. */
    private val unit: Boolean,
) {
    private val shaders = IdentityHashMap<android.graphics.Bitmap, android.graphics.BitmapShader>()
    private val svgs = IdentityHashMap<android.graphics.Picture, android.graphics.Bitmap>()

    /** [image]'s pixels; an SVG's drawn [SVG_TEXTURE_SIDE] on its longer side, null for one of no size. */
    fun bitmap(image: WidgetImage): android.graphics.Bitmap? =
        when (image) {
            is WidgetImage.Raster -> image.bitmap.asAndroidBitmap()
            is WidgetImage.Vector -> svgBitmap(image.picture)
        }

    /** [bitmap] as a shader that repeats it past its edges. */
    fun shader(bitmap: android.graphics.Bitmap): android.graphics.BitmapShader {
        if (shaders.size >= MAX_KEPT) shaders.clear()
        return shaders.getOrPut(bitmap) {
            android.graphics.BitmapShader(bitmap, android.graphics.Shader.TileMode.REPEAT, android.graphics.Shader.TileMode.REPEAT).apply {
                if (unit) setLocalMatrix(android.graphics.Matrix().apply { setScale(1f / bitmap.width, 1f / bitmap.height) })
            }
        }
    }

    private fun svgBitmap(picture: android.graphics.Picture): android.graphics.Bitmap? {
        svgs[picture]?.let { return it }
        if (picture.width <= 0 || picture.height <= 0) return null
        val scale = SVG_TEXTURE_SIDE.toFloat() / maxOf(picture.width, picture.height)
        val bitmap = android.graphics.Bitmap.createBitmap(maxOf(1, (picture.width * scale).toInt()), maxOf(1, (picture.height * scale).toInt()), android.graphics.Bitmap.Config.ARGB_8888)
        drawPicture(android.graphics.Canvas(bitmap), picture, 0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat())
        if (svgs.size >= MAX_KEPT) svgs.clear()
        svgs[picture] = bitmap
        return bitmap
    }
}

/** Declared for every shader; widget code must not declare them again. */
private const val SHADER_HEADER = "uniform float2 size;\nuniform float time;\n"

/** What an image uniform samples while it has no image: one clear pixel. */
private val CLEAR_PIXEL: android.graphics.Bitmap by lazy { android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888) }

/** [v]'s numbers in order, lists inside it flattened, at most 4096 of them. */
private fun flatFloats(v: Lst): FloatArray {
    // Filled in place: a list of boxed Floats would allocate one per number, every frame a Shader reads time.
    var out = FloatArray(16)
    var n = 0
    fun walk(x: Value) {
        if (n >= 4096) return
        if (x is Lst) {
            x.items.forEach(::walk)
        } else {
            if (n == out.size) out = out.copyOf(minOf(2 * n, 4096))
            out[n++] = x.num()?.toFloat() ?: 0f
        }
    }
    walk(v)
    return out.copyOf(n)
}

/** A full-bleed AGSL fragment shader: `half4 main(float2 fragCoord)`, redrawn every frame it reads time. */
@RequiresApi(33)
@Composable
internal fun ShaderNode(
    p: Props,
    modifier: Modifier,
) {
    val inst = p.inst
    val code = p.observe("code")?.toString().orEmpty()
    val shader =
        remember(code) {
            // Code that would hang the GPU isn't drawn: its frame would freeze the screen every time the page shows.
            ShaderCost.problem(code)?.let {
                inst.report("Shader: $it")
                return@remember null
            }
            runCatching { RuntimeShader(SHADER_HEADER + code) }.onFailure { inst.report("Shader: ${it.message}") }.getOrNull()
        }
    val fallback = p.color("fallback") { Palette.surface }
    if (shader == null) {
        Spacer(modifier.drawBehind { drawRect(fallback()) })
        return
    }
    val brush = remember(shader) { ShaderBrush(shader) }
    // `uniform shader name;`: images it samples, by name (owl 22).
    val images = remember(code) { Compiler.shaderImages(code) }
    // From 0 to 1 across each image, repeating past it, whatever its size in pixels.
    val textures = remember(shader) { Textures(unit = true) }
    // Reading time keeps the widget's frame clock running, so a shader that never uses it isn't redrawn every frame.
    val readsTime = remember(code) { Compiler.shaderReadsTime(code) }
    // One that doesn't is kept in its own layer, drawn again only when its uniforms change: otherwise every frame of
    // anything on the page, a swipe too, ran it over every pixel again (manga on a Galaxy Tab A8: 125 ms of GPU a frame).
    Spacer(
        (if (readsTime) modifier else modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }).drawBehind {
            val started = System.nanoTime()
            inst.drawing {
                shader.setFloatUniform("size", size.width, size.height)
                if (readsTime) shader.setFloatUniform("time", inst.time().toFloat())
                val uniforms = (p.now("uniforms") as? Obj)?.fields.orEmpty()
                // Every image needs a shader before drawing: one not given, or still loading, samples clear.
                for (name in images) {
                    val src = uniforms[name]?.takeIf { it != Null }?.toString()
                    val sampler = textures.shader(src?.let(inst::image)?.let(textures::bitmap) ?: CLEAR_PIXEL)
                    // The name was found by a regex, which also matches one in a comment: one the code doesn't declare throws.
                    try {
                        shader.setInputShader(name, sampler)
                    } catch (e: IllegalArgumentException) {
                        inst.report("Shader image '$name': ${e.message}")
                    }
                }
                uniforms.forEach { (name, v) ->
                    if (name in images) return@forEach
                    try {
                        when {
                            // Nested lists, like a list of [x, y, z], fill an array uniform in order.
                            v is Lst -> shader.setFloatUniform(name, flatFloats(v))
                            v.num() != null -> shader.setFloatUniform(name, v.num()!!.toFloat())
                            else ->
                                Builtins.argb(v, inst)?.let { c ->
                                    val col = androidx.compose.ui.graphics.Color(c)
                                    shader.setFloatUniform(name, col.red, col.green, col.blue, col.alpha)
                                }
                        }
                    } catch (e: IllegalArgumentException) {
                        inst.report("Shader uniform '$name': ${e.message}")
                    }
                }
            }
            drawRect(brush)
            inst.recordDraw(System.nanoTime() - started)
        },
    )
}
