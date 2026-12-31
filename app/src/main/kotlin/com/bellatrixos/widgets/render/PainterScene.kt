package com.bellatrixos.widgets.render

import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import com.bellatrixos.ui.Palette
import com.bellatrixos.widgets.lang.Builtins
import com.bellatrixos.widgets.lang.Camera
import com.bellatrixos.widgets.lang.Env
import com.bellatrixos.widgets.lang.Mesh
import com.bellatrixos.widgets.lang.Null
import com.bellatrixos.widgets.lang.Value
import com.bellatrixos.widgets.lang.Vec
import com.bellatrixos.widgets.lang.WNode
import com.bellatrixos.widgets.lang.WidgetError
import com.bellatrixos.widgets.lang.num
import com.bellatrixos.widgets.lang.text
import com.bellatrixos.widgets.runtime.image

/**
 * A scene: its models, gathered from its body, turned into triangles sorted far to near and drawn with
 * one drawVertices call per image they're textured with.
 */
internal fun Painter.scene(
    scope: DrawScope,
    n: WNode.Draw,
    env: Env,
    camera: Value,
) {
    val named = NamedArgs(n.named, env)
    val s = kept.scene
    val light = named["light"]?.let { Vec.vec3(it, 0f, FloatArray(3)) } ?: DEFAULT_LIGHT
    s.begin(Camera.of(camera), width, height, light, named["ambient"]?.num()?.toFloat() ?: 0.35f, named["fog"]?.let { Builtins.argb(it, inst) })
    // Models are gathered, not drawn: nothing in here goes into runs of its own.
    keptInside = null
    scene = s
    try {
        scope.paint(n.children!!, env)
    } finally {
        scene = null
    }
    s.finish()
    if (s.triangles == 0) return
    scope.drawIntoCanvas { c ->
        val canvas = c.nativeCanvas
        val paint = kept.vertexPaint
        paint.alpha = (alpha * 255).toInt()
        for (b in 0 until s.batches) {
            val t = s.batchTexture[b]
            paint.shader = if (t >= 0) s.textures[t] as android.graphics.Shader else null
            val start = s.batchStart[b]
            canvas.drawVertices(
                android.graphics.Canvas.VertexMode.TRIANGLES,
                s.batchCount[b] * 6,
                s.verts,
                start * 6,
                // Always given, even untextured (no shader, so they're unused): hwui takes the texture pointer as
                // the array's plus the *vertex* offset, so a null array past the first triangle is a native crash.
                s.texs,
                start * 6,
                s.colors,
                start * 3,
                null,
                0,
                0,
                paint,
            )
        }
        paint.shader = null
    }
}

/** A model in the scene being painted: see [scene]. */
internal fun Painter.model(
    n: WNode.Draw,
    env: Env,
    first: Value,
) {
    val s = scene ?: return
    // A mesh still loading, from a file or the web, draws nothing yet.
    val mesh = first as? Mesh ?: if (first == Null) return else throw WidgetError("model(...) takes a mesh, like cube() or parseObj(text), not ${first.text().take(40)}")
    val named = NamedArgs(n.named, env)
    val color = named["color"]?.let { Builtins.argb(it, inst) } ?: Palette.foreground.toArgb()
    val palette = if (mesh.palette.isEmpty()) null else IntArray(mesh.palette.size) { Builtins.argb(mesh.palette[it], inst) ?: color }
    var shader: android.graphics.Shader? = null
    var tw = 0f
    var th = 0f
    named["image"]?.takeIf { it != Null }?.let { src ->
        texture(src.toString())?.let { (sh, bitmap) ->
            shader = sh
            tw = bitmap.width.toFloat()
            th = bitmap.height.toFloat()
        }
    }
    s.add(
        mesh,
        Vec.vec3(named["at"], 0f, at),
        Vec.vec3(named["turn"], 0f, turn),
        Vec.vec3(named["scale"], 1f, scale3),
        color,
        palette,
        named["ambient"]?.num()?.toFloat() ?: Float.NaN,
        named["smooth"]?.truthy ?: mesh.smooth,
        named["twoSided"]?.truthy == true,
        shader,
        tw,
        th,
    )
}

/** The image at [src] as a repeating shader for a model, and its bitmap; null while it loads. */
internal fun Painter.texture(src: String): Pair<android.graphics.BitmapShader, android.graphics.Bitmap>? {
    val bitmap = kept.textures.bitmap(inst.image(src) ?: return null) ?: return null
    return kept.textures.shader(bitmap) to bitmap
}
