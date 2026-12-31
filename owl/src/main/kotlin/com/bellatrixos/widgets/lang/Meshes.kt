package com.bellatrixos.widgets.lang

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The 3D mesh builtins (owl 22): the shapes model() draws, and OBJ files; vector math lives in [Vec]. */
object Meshes {
    /** What an OBJ line's fields are split on. */
    private val WHITESPACE = Regex("\\s+")

    private fun segments(
        a: Args,
        i: Int,
        default: Int,
    ) = a.int(i, default).coerceIn(3, 128)

    fun cube(): Mesh {
        val b = MeshBuilder()
        // Each face's outward normal, and right and up on it as seen from outside (right x up = normal).
        val faces =
            arrayOf(
                floatArrayOf(0f, 0f, 1f, 1f, 0f, 0f, 0f, 1f, 0f),
                floatArrayOf(0f, 0f, -1f, -1f, 0f, 0f, 0f, 1f, 0f),
                floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 1f, 0f),
                floatArrayOf(-1f, 0f, 0f, 0f, 0f, 1f, 0f, 1f, 0f),
                floatArrayOf(0f, 1f, 0f, 1f, 0f, 0f, 0f, 0f, -1f),
                floatArrayOf(0f, -1f, 0f, 1f, 0f, 0f, 0f, 0f, 1f),
            )
        for (f in faces) {
            fun corner(
                r: Float,
                u: Float,
            ) = b.point(
                (f[0] + r * f[3] + u * f[6]) / 2,
                (f[1] + r * f[4] + u * f[7]) / 2,
                (f[2] + r * f[5] + u * f[8]) / 2,
            )
            val bl = corner(-1f, -1f)
            val br = corner(1f, -1f)
            val tr = corner(1f, 1f)
            val tl = corner(-1f, 1f)
            b.tri(bl, br, tr, floatArrayOf(0f, 1f, 1f, 1f, 1f, 0f))
            b.tri(bl, tr, tl, floatArrayOf(0f, 1f, 1f, 0f, 0f, 0f))
        }
        return b.build(smooth = false, orient = true)
    }

    /** A square of n x n cells on the ground (y 0, facing up), one unit across; an image repeats once per cell. */
    fun plane(cells: Int): Mesh {
        val b = MeshBuilder()
        val n = cells.coerceIn(1, 128)
        for (i in 0..n) for (j in 0..n) b.point(j.toFloat() / n - 0.5f, 0f, i.toFloat() / n - 0.5f)
        for (i in 0 until n) {
            for (j in 0 until n) {
                val a = i * (n + 1) + j
                val c = a + n + 2
                b.tri(a, a + n + 1, c, floatArrayOf(0f, 0f, 0f, 1f, 1f, 1f))
                b.tri(a, c, a + 1, floatArrayOf(0f, 0f, 1f, 1f, 1f, 0f))
            }
        }
        return b.build(smooth = false, up = true)
    }

    /** A sphere one unit across, of [n] segments around and n / 2 rings. */
    fun sphere(n: Int): Mesh {
        val b = MeshBuilder()
        val rings = maxOf(2, n / 2)
        for (i in 0..rings) {
            val th = PI * i / rings
            for (j in 0..n) {
                val ph = 2 * PI * j / n
                b.point((sin(th) * cos(ph) / 2).toFloat(), (cos(th) / 2).toFloat(), (sin(th) * sin(ph) / 2).toFloat())
            }
        }
        for (i in 0 until rings) {
            for (j in 0 until n) {
                val a = i * (n + 1) + j
                val d = a + 1
                val bb = a + n + 1
                val c = bb + 1
                val u0 = j.toFloat() / n
                val u1 = (j + 1f) / n
                val v0 = i.toFloat() / rings
                val v1 = (i + 1f) / rings
                if (i < rings - 1) b.tri(a, bb, c, floatArrayOf(u0, v0, u0, v1, u1, v1))
                if (i > 0) b.tri(a, c, d, floatArrayOf(u0, v0, u1, v1, u1, v0))
            }
        }
        return b.build(smooth = true, orient = true)
    }

    /** A cylinder one unit across and one high, standing on y; [cone] narrows it to a point at the top. */
    fun cylinder(
        n: Int,
        cone: Boolean,
    ): Mesh {
        val b = MeshBuilder()
        val ring = { y: Float, r: Float -> IntArray(n + 1) { j -> b.point((cos(2 * PI * j / n) * r).toFloat(), y, (sin(2 * PI * j / n) * r).toFloat()) } }
        val bottom = ring(-0.5f, 0.5f)
        if (cone) {
            for (j in 0 until n) {
                // A tip of its own per side: the side's light then follows its own slope up to the tip.
                val tip = b.point(0f, 0.5f, 0f)
                val u0 = j.toFloat() / n
                val u1 = (j + 1f) / n
                b.tri(bottom[j], tip, bottom[j + 1], floatArrayOf(u0, 1f, (u0 + u1) / 2, 0f, u1, 1f))
            }
        } else {
            val top = ring(0.5f, 0.5f)
            for (j in 0 until n) {
                val u0 = j.toFloat() / n
                val u1 = (j + 1f) / n
                b.tri(bottom[j], top[j], top[j + 1], floatArrayOf(u0, 1f, u0, 0f, u1, 0f))
                b.tri(bottom[j], top[j + 1], bottom[j + 1], floatArrayOf(u0, 1f, u1, 0f, u1, 1f))
            }
        }
        // Caps of their own points, so their edge stays sharp.
        val caps = if (cone) listOf(-0.5f) else listOf(-0.5f, 0.5f)
        for (y in caps) {
            val c = b.point(0f, y, 0f)
            val r = ring(y, 0.5f)
            for (j in 0 until n) {
                val a0 = 2 * PI * j / n
                val a1 = 2 * PI * (j + 1) / n
                b.tri(
                    c,
                    r[j],
                    r[j + 1],
                    floatArrayOf(0.5f, 0.5f, (0.5 + cos(a0) / 2).toFloat(), (0.5 + sin(a0) / 2).toFloat(), (0.5 + cos(a1) / 2).toFloat(), (0.5 + sin(a1) / 2).toFloat()),
                )
            }
        }
        return b.build(smooth = true, orient = true)
    }

    /**
     * Ground from a grid of heights, rows of numbers: one unit between points, centered on the origin, the first
     * row at the back (-z). [colors] are the cells', rows of one fewer each way; an image repeats once per cell.
     */
    fun terrain(
        heights: Value,
        colors: Value,
    ): Mesh {
        val rows = (heights as? Lst)?.items?.map { r -> (r as? Lst)?.items ?: emptyList() } ?: throw WidgetError("terrain takes rows of heights, like [[0, 1], [1, 2]]")
        if (rows.size < 2 || rows.any { it.size != rows[0].size } || rows[0].size < 2) throw WidgetError("terrain takes at least two rows of the same length, two or more heights each")
        val r = rows.size
        val c = rows[0].size
        if (2L * (r - 1) * (c - 1) > MAX_MESH_TRIANGLES) throw WidgetError("a terrain of more than $MAX_MESH_TRIANGLES triangles")
        val b = MeshBuilder()
        for (i in 0 until r) for (j in 0 until c) b.point(j - (c - 1) / 2f, rows[i][j].num()?.toFloat() ?: 0f, i - (r - 1) / 2f)
        val cells = (colors as? Lst)?.items
        for (i in 0 until r - 1) {
            val row = (cells?.getOrNull(i) as? Lst)?.items
            for (j in 0 until c - 1) {
                val color = b.color(row?.getOrNull(j))
                val a = i * c + j
                b.tri(a, a + c, a + c + 1, floatArrayOf(0f, 0f, 0f, 1f, 1f, 1f), color)
                b.tri(a, a + c + 1, a + 1, floatArrayOf(0f, 0f, 1f, 1f, 1f, 0f), color)
            }
        }
        return b.build(smooth = true, up = true)
    }

    /** A mesh of [points] ([x, y, z] or {x, y, z}) and [faces], lists of three or more point indices, counterclockwise seen from outside. */
    fun mesh(
        points: Value,
        faces: Value,
        colors: Value,
    ): Mesh {
        val b = MeshBuilder()
        for (p in (points as? Lst)?.items ?: throw WidgetError("mesh takes a list of points, like [[0, 0, 0], [1, 0, 0], [0, 1, 0]]")) {
            val v = Vec.numbers(p)
            b.point(v.getOrElse(0) { 0.0 }.toFloat(), v.getOrElse(1) { 0.0 }.toFloat(), v.getOrElse(2) { 0.0 }.toFloat())
        }
        val cs = (colors as? Lst)?.items
        ((faces as? Lst)?.items ?: throw WidgetError("mesh takes a list of faces, like [[0, 1, 2]]")).forEachIndexed { i, f ->
            val idx = Vec.numbers(f).map { it.toInt() }
            val color = b.color(cs?.getOrNull(i))
            for (k in 1 until idx.size - 1) b.tri(idx[0], idx[k], idx[k + 1], color = color)
        }
        return b.build(smooth = false)
    }

    /**
     * A Wavefront OBJ model: its points (`v`), texture places (`vt`) and faces (`f`), with each face colored
     * by [materials], a map from its `usemtl` name to a color. Smooth where the file turns smoothing on (`s 1`).
     */
    fun parseObj(
        text: String,
        materials: Value,
    ): Mesh {
        val b = MeshBuilder()
        val vt = ArrayList<Float>()
        var color = -1
        var smooth = false
        val mats = (materials as? Obj)?.fields
        // Faces whose corners all have a texture place carry it; a file with none has no uvs at all.
        val faces = ArrayList<Pair<IntArray, IntArray?>>()
        val faceColors = ArrayList<Int>()
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty() || line[0] == '#') continue
            val parts = line.split(WHITESPACE)
            when (parts[0]) {
                "v" -> b.point(parts.getOrNull(1)?.toFloatOrNull() ?: 0f, parts.getOrNull(2)?.toFloatOrNull() ?: 0f, parts.getOrNull(3)?.toFloatOrNull() ?: 0f)
                "vt" -> {
                    vt += parts.getOrNull(1)?.toFloatOrNull() ?: 0f
                    vt += parts.getOrNull(2)?.toFloatOrNull() ?: 0f
                }
                "usemtl" -> color = b.color(mats?.get(parts.getOrNull(1) ?: ""))
                "s" -> smooth = smooth || parts.getOrNull(1).let { it != null && it != "off" && it != "0" }
                "f" -> {
                    val corners = parts.drop(1)
                    if (corners.size < 3) continue
                    val pts = IntArray(corners.size)
                    var tex: IntArray? = IntArray(corners.size)
                    corners.forEachIndexed { k, c ->
                        val bits = c.split('/')
                        val p = bits[0].toIntOrNull() ?: throw WidgetError("parseObj: a face corner '$c' isn't a point number")
                        pts[k] = if (p < 0) b.pointCount + p else p - 1
                        val t = bits.getOrNull(1)?.toIntOrNull()
                        if (t == null) tex = null else tex?.set(k, if (t < 0) vt.size / 2 + t else t - 1)
                    }
                    faces += pts to tex
                    faceColors += color
                }
            }
        }
        val uv = FloatArray(6)
        val anyTex = faces.isNotEmpty() && faces.all { it.second != null }
        faces.forEachIndexed { i, (pts, tex) ->
            for (k in 1 until pts.size - 1) {
                if (anyTex) {
                    val corner = intArrayOf(0, k, k + 1)
                    for (m in 0..2) {
                        val t = tex!![corner[m]]
                        uv[2 * m] = vt.getOrElse(2 * t) { 0f }
                        uv[2 * m + 1] = 1f - vt.getOrElse(2 * t + 1) { 0f }
                    }
                }
                b.tri(pts[0], pts[k], pts[k + 1], if (anyTex) uv else null, faceColors[i])
            }
        }
        return b.build(smooth)
    }

    /** turn(...)'s rotation as a 3x3 matrix, row by row: around z, then x, then y, each counterclockwise seen from its positive end. */
    fun rotation(
        rx: Float,
        ry: Float,
        rz: Float,
        out: FloatArray,
    ): FloatArray {
        val a = Math.toRadians(rx.toDouble())
        val b = Math.toRadians(ry.toDouble())
        val c = Math.toRadians(rz.toDouble())
        val cx = cos(a).toFloat()
        val sx = sin(a).toFloat()
        val cy = cos(b).toFloat()
        val sy = sin(b).toFloat()
        val cz = cos(c).toFloat()
        val sz = sin(c).toFloat()
        // Ry * Rx * Rz
        out[0] = cy * cz + sy * sx * sz
        out[1] = -cy * sz + sy * sx * cz
        out[2] = sy * cx
        out[3] = cx * sz
        out[4] = cx * cz
        out[5] = -sx
        out[6] = -sy * cz + cy * sx * sz
        out[7] = sy * sz + cy * sx * cz
        out[8] = cy * cx
        return out
    }

    private fun mesh(
        a: Args,
        build: () -> Mesh,
    ): Mesh = build().also { a.tick(it.triangles / 16) }

    val builtins: Map<String, Builtin> =
        mapOf(
            "cube" to Builtin(0, 0) { a -> mesh(a) { cube() } },
            "plane" to Builtin(0, 1) { a -> mesh(a) { plane(a.int(0, 1)) } },
            "sphere" to Builtin(0, 1) { a -> mesh(a) { sphere(segments(a, 0, 16)) } },
            "cylinder" to Builtin(0, 1) { a -> mesh(a) { cylinder(segments(a, 0, 16), cone = false) } },
            "cone" to Builtin(0, 1) { a -> mesh(a) { cylinder(segments(a, 0, 16), cone = true) } },
            "terrain" to Builtin(1, 2) { a -> mesh(a) { terrain(a[0], a[1]) } },
            "mesh" to Builtin(2, 3) { a -> mesh(a) { mesh(a[0], a[1], a[2]) } },
            "parseObj" to Builtin(1, 2) { a -> a.tick(a.str(0).length / 64); mesh(a) { parseObj(a.str(0), a[1]) } },
        ) + Vec.builtins
}
