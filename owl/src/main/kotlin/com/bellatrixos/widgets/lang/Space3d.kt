package com.bellatrixos.widgets.lang

import kotlin.math.sqrt

/** The most triangles one mesh may have. */
const val MAX_MESH_TRIANGLES = 65_536

/** The most triangles one scene draws in a frame, after culling. */
const val MAX_SCENE_TRIANGLES = 60_000

/**
 * Triangle [t]'s normal, counterclockwise seen from outside, into [out]: the cross product of its edges, not made unit.
 * Returns its length, which is twice the triangle's area.
 */
private fun faceCross(
    points: FloatArray,
    tris: IntArray,
    t: Int,
    out: FloatArray,
): Float {
    val a = 3 * tris[3 * t]
    val b = 3 * tris[3 * t + 1]
    val c = 3 * tris[3 * t + 2]
    val ux = points[b] - points[a]
    val uy = points[b + 1] - points[a + 1]
    val uz = points[b + 2] - points[a + 2]
    val vx = points[c] - points[a]
    val vy = points[c + 1] - points[a + 1]
    val vz = points[c + 2] - points[a + 2]
    out[0] = uy * vz - uz * vy
    out[1] = uz * vx - ux * vz
    out[2] = ux * vy - uy * vx
    return sqrt(out[0] * out[0] + out[1] * out[1] + out[2] * out[2])
}

/**
 * A 3D model for a Canvas's `scene(camera) { model(mesh, ...) }` (owl 22): points, triangles and what colors
 * them, built once by cube(), sphere(), parseObj() and the like and drawn many times. Opaque to widgets, and not
 * a list, so it isn't held to MAX_LIST's 1000 items. Compared by identity: the same let gives the same mesh until
 * what it reads changes.
 *
 * Space is right-handed, as in OBJ files and OpenGL: x right, y up, z toward the viewer of the default camera.
 */
class Mesh internal constructor(
    /** x, y, z of each point. */
    val points: FloatArray,
    /** Three point indices per triangle, counterclockwise seen from outside. */
    val tris: IntArray,
    /** u, v of each triangle's corners, six per triangle, 0 to 1 across an image with v down; null without. */
    val uvs: FloatArray?,
    /** Each triangle's own color as an index into [palette], -1 for the model's; null when none has one. */
    val colorIndex: IntArray?,
    /** The face colors, as values: a theme name follows the theme, resolved as the mesh is drawn. */
    val palette: List<Value>,
    /** Whether light shades it smoothly across neighbouring faces, as on a sphere, rather than face by face. */
    val smooth: Boolean,
) : Value {
    val triangles get() = tris.size / 3

    /** The unit normal of each triangle, three per triangle; zero for a degenerate one. */
    val faceNormals = FloatArray(tris.size)

    /** Each triangle's size, for weighing its normal in [cornerNormals]: twice its area. */
    private val areas = FloatArray(triangles)

    /** The bounding sphere, for skipping a model that's out of view. */
    val cx: Float
    val cy: Float
    val cz: Float
    val radius: Float

    init {
        val n = FloatArray(3)
        for (t in 0 until triangles) {
            val l = faceCross(points, tris, t, n)
            areas[t] = l
            if (l > 0f) {
                faceNormals[3 * t] = n[0] / l
                faceNormals[3 * t + 1] = n[1] / l
                faceNormals[3 * t + 2] = n[2] / l
            }
        }
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var minZ = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        var maxZ = -Float.MAX_VALUE
        for (i in 0 until points.size / 3) {
            minX = minOf(minX, points[3 * i])
            maxX = maxOf(maxX, points[3 * i])
            minY = minOf(minY, points[3 * i + 1])
            maxY = maxOf(maxY, points[3 * i + 1])
            minZ = minOf(minZ, points[3 * i + 2])
            maxZ = maxOf(maxZ, points[3 * i + 2])
        }
        if (points.isEmpty()) {
            cx = 0f
            cy = 0f
            cz = 0f
            radius = 0f
        } else {
            cx = (minX + maxX) / 2
            cy = (minY + maxY) / 2
            cz = (minZ + maxZ) / 2
            var r = 0f
            for (i in 0 until points.size / 3) {
                val dx = points[3 * i] - cx
                val dy = points[3 * i + 1] - cy
                val dz = points[3 * i + 2] - cz
                r = maxOf(r, dx * dx + dy * dy + dz * dz)
            }
            radius = sqrt(r)
        }
    }

    /**
     * Normals at each triangle's corners, nine per triangle, for smooth light: the faces that meet at a corner's
     * point (by position, so seams of a texture don't show), averaged by area, leaving out those turned over 60
     * degrees from the corner's own face, so a cylinder's rim and a cube's edges stay sharp.
     */
    val cornerNormals: FloatArray by lazy {
        val out = FloatArray(tris.size * 3)
        val at = HashMap<Position, MutableList<Int>>()
        fun key(p: Int) = Position(points[3 * p], points[3 * p + 1], points[3 * p + 2])
        for (t in 0 until triangles) for (k in 0..2) at.getOrPut(key(tris[3 * t + k])) { ArrayList(6) } += t
        for (t in 0 until triangles) {
            for (k in 0..2) {
                var nx = 0f
                var ny = 0f
                var nz = 0f
                for (o in at.getValue(key(tris[3 * t + k]))) {
                    val d = faceNormals[3 * o] * faceNormals[3 * t] + faceNormals[3 * o + 1] * faceNormals[3 * t + 1] + faceNormals[3 * o + 2] * faceNormals[3 * t + 2]
                    if (d < 0.5f) continue
                    val w = areas[o]
                    nx += faceNormals[3 * o] * w
                    ny += faceNormals[3 * o + 1] * w
                    nz += faceNormals[3 * o + 2] * w
                }
                val l = sqrt(nx * nx + ny * ny + nz * nz)
                val j = 9 * t + 3 * k
                if (l > 0f) {
                    out[j] = nx / l
                    out[j + 1] = ny / l
                    out[j + 2] = nz / l
                } else {
                    out[j] = faceNormals[3 * t]
                    out[j + 1] = faceNormals[3 * t + 1]
                    out[j + 2] = faceNormals[3 * t + 2]
                }
            }
        }
        out
    }

    /** The mesh cut into a tree that orders its faces from any side, or null when it needs none; built on first draw. */
    val bsp: Bsp? by lazy { Bsp.build(this) }

    override fun toString() = "<mesh of $triangles triangles>"

    private data class Position(
        val x: Float,
        val y: Float,
        val z: Float,
    )
}

/** Collects a mesh's points and triangles; see the builders in [Meshes]. */
internal class MeshBuilder {
    private var points = FloatArray(96)
    private var np = 0
    private var tris = IntArray(96)
    private var nt = 0
    private var uvs: FloatArray? = null
    private var colors: IntArray? = null
    val palette = ArrayList<Value>()
    private val paletteIndex = HashMap<Value, Int>()

    val pointCount get() = np

    fun point(
        x: Float,
        y: Float,
        z: Float,
    ): Int {
        if (3 * np + 3 > points.size) points = points.copyOf(points.size * 2)
        if (!x.isFinite() || !y.isFinite() || !z.isFinite()) throw WidgetError("a point of a mesh isn't a number")
        points[3 * np] = x
        points[3 * np + 1] = y
        points[3 * np + 2] = z
        return np++
    }

    /** The palette index of [color], -1 for none. */
    fun color(color: Value?): Int {
        if (color == null || color == Null) return -1
        return paletteIndex.getOrPut(color) { palette.size.also { palette += color } }
    }

    fun tri(
        a: Int,
        b: Int,
        c: Int,
        uv: FloatArray? = null,
        color: Int = -1,
    ) {
        if (nt >= MAX_MESH_TRIANGLES) throw WidgetError("a mesh of more than $MAX_MESH_TRIANGLES triangles")
        if (a !in 0 until np || b !in 0 until np || c !in 0 until np) throw WidgetError("a face names point ${listOf(a, b, c).first { it !in 0 until np }}, but the mesh has ${np} points")
        if (3 * nt + 3 > tris.size) tris = tris.copyOf(tris.size * 2)
        tris[3 * nt] = a
        tris[3 * nt + 1] = b
        tris[3 * nt + 2] = c
        if (uv != null) {
            val u = uvs ?: FloatArray(tris.size * 2).also { uvs = it }
            if (6 * nt + 6 > u.size) uvs = u.copyOf(tris.size * 2)
            System.arraycopy(uv, 0, uvs!!, 6 * nt, 6)
        }
        if (color >= 0 || colors != null) {
            val cs = colors ?: IntArray(tris.size / 3).also { it.fill(-1); colors = it }
            if (nt >= cs.size) colors = cs.copyOf(tris.size / 3).also { it.fill(-1, cs.size) }
            colors!![nt] = color
        }
        nt++
    }

    /**
     * The mesh. With [orient] each triangle is turned to face away from the origin (a convex shape around it),
     * or with [up] to face up; the builders below use it so a mistake in one can't turn a face inside out.
     */
    fun build(
        smooth: Boolean,
        orient: Boolean = false,
        up: Boolean = false,
    ): Mesh {
        val t = tris.copyOf(3 * nt)
        val uv = uvs?.let { u -> FloatArray(6 * nt).also { System.arraycopy(u, 0, it, 0, minOf(u.size, 6 * nt)) } }
        if (orient || up) {
            val n = FloatArray(3)
            for (i in 0 until nt) {
                val a = 3 * t[3 * i]
                val b = 3 * t[3 * i + 1]
                val c = 3 * t[3 * i + 2]
                faceCross(points, t, i, n)
                val facing = if (up) n[1] else n[0] * (points[a] + points[b] + points[c]) + n[1] * (points[a + 1] + points[b + 1] + points[c + 1]) + n[2] * (points[a + 2] + points[b + 2] + points[c + 2])
                if (facing < 0f) {
                    val s = t[3 * i + 1]
                    t[3 * i + 1] = t[3 * i + 2]
                    t[3 * i + 2] = s
                    if (uv != null) {
                        val su = uv[6 * i + 2]
                        val sv = uv[6 * i + 3]
                        uv[6 * i + 2] = uv[6 * i + 4]
                        uv[6 * i + 3] = uv[6 * i + 5]
                        uv[6 * i + 4] = su
                        uv[6 * i + 5] = sv
                    }
                }
            }
        }
        return Mesh(points.copyOf(3 * np), t, uv, colors?.copyOf(nt), palette.toList(), smooth)
    }
}
