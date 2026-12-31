package com.bellatrixos.widgets.lang

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Where a scene is seen from: a map {eye, look, up, fov, near, far}. `eye` is where the camera is, `look` the
 * point it looks at, `fov` how many degrees it sees from the top of the canvas to the bottom.
 */
class Camera(
    val ex: Float,
    val ey: Float,
    val ez: Float,
    /** Right, up and forward, unit vectors; a point's camera coordinates are its offset from the eye along them. */
    val r: FloatArray,
    val u: FloatArray,
    val f: FloatArray,
    val fov: Float,
    val near: Float,
    val far: Float,
) {
    /** The focal length on a canvas [height] high: how far one unit ahead, a unit to the side shows. */
    fun focal(height: Float) = (height / 2) / tan(Math.toRadians(fov / 2.0)).toFloat()

    /** Where world point x, y, z shows on a canvas [w] by [h], and how far ahead it is; null nearer than [near]. */
    fun project(
        x: Float,
        y: Float,
        z: Float,
        w: Float,
        h: Float,
    ): Triple<Float, Float, Float>? {
        val qx = x - ex
        val qy = y - ey
        val qz = z - ez
        val d = qx * f[0] + qy * f[1] + qz * f[2]
        if (d < near) return null
        val s = focal(h) / d
        return Triple(w / 2 + (qx * r[0] + qy * r[1] + qz * r[2]) * s, h / 2 - (qx * u[0] + qy * u[1] + qz * u[2]) * s, d)
    }

    companion object {
        fun of(v: Value): Camera {
            val o = (v as? Obj)?.fields ?: emptyMap()
            val eye = Vec.vec3(o["eye"], 0f, FloatArray(3))
            if (o["eye"] == null) eye[2] = 5f
            val look = Vec.vec3(o["look"], 0f, FloatArray(3))
            val up = Vec.vec3(o["up"] ?: Lst(listOf(Num(0.0), Num(1.0), Num(0.0))), 0f, FloatArray(3))
            val f = unit(look[0] - eye[0], look[1] - eye[1], look[2] - eye[2]) ?: floatArrayOf(0f, 0f, -1f)
            // right = forward x up; straight up or down, any right will do.
            val r = unit(f[1] * up[2] - f[2] * up[1], f[2] * up[0] - f[0] * up[2], f[0] * up[1] - f[1] * up[0]) ?: if (abs(f[0]) < 0.9f) unit(0f, -f[2], f[1])!! else unit(f[2], 0f, -f[0])!!
            val u = floatArrayOf(r[1] * f[2] - r[2] * f[1], r[2] * f[0] - r[0] * f[2], r[0] * f[1] - r[1] * f[0])
            val fov = (o["fov"]?.num() ?: 60.0).toFloat().coerceIn(1f, 170f)
            val near = (o["near"]?.num() ?: 0.1).toFloat().coerceAtLeast(0.001f)
            val far = max(near * 2, (o["far"]?.num() ?: 1000.0).toFloat())
            return Camera(eye[0], eye[1], eye[2], r, u, f, fov, near, far)
        }

        private fun unit(
            x: Float,
            y: Float,
            z: Float,
        ): FloatArray? {
            val l = sqrt(x * x + y * y + z * z)
            return if (l < 1e-6f) null else floatArrayOf(x / l, y / l, z / l)
        }
    }
}

/**
 * Turns a scene's models into 2D triangles, ready for one drawVertices call per texture: each model is moved
 * into the camera's view, skipped whole when it's out of view, its faces turned away dropped, the rest lit,
 * fogged, cut at the near plane and projected; then every triangle of the scene is sorted far to near, so the
 * near ones are painted over the far ones (a painter's algorithm: there's no depth buffer). Within a model that
 * can hide part of itself, its [Bsp] decides the order instead, which is right from any side.
 *
 * Kept by a Canvas between frames: its arrays grow to the largest scene and are reused.
 */
class Scene3d {
    private lateinit var cam: Camera
    private var w = 0f
    private var h = 0f
    private var focal = 0f
    private var tx = 0f
    private var ty = 0f

    /** Unit vector toward the light, in camera coordinates. */
    private var lx = 0f
    private var ly = 0f
    private var lz = 0f
    private var ambient = 0.35f
    private var fog = false
    private var fogR = 0f
    private var fogG = 0f
    private var fogB = 0f
    private var fogFrom = 0f

    /** Staged triangles: screen x, y of each corner, their colors and uvs, depth and texture. */
    private var n = 0
    private var sxy = FloatArray(6 * 256)
    private var cols = IntArray(3 * 256)
    private var uv = FloatArray(6 * 256)
    private var depth = FloatArray(256)
    private var tex = IntArray(256)
    private var keys = LongArray(256)

    /** The textures models were drawn with, by index; what they are is the renderer's business. */
    val textures = ArrayList<Any?>()
    private val texSizes = ArrayList<Float>()

    /** A model's points in camera coordinates. */
    private var px = FloatArray(256)
    private var py = FloatArray(256)
    private var pz = FloatArray(256)

    /** Output, in drawing order: two floats per vertex, a color per vertex (room for one per float), texture coordinates in image pixels. */
    var verts = FloatArray(0)
        private set
    var colors = IntArray(0)
        private set
    var texs = FloatArray(0)
        private set

    /** Runs of triangles with one texture each: the first triangle, how many, and the index into [textures] (-1 for none). */
    var batches = 0
        private set
    var batchStart = IntArray(16)
        private set
    var batchCount = IntArray(16)
        private set
    var batchTexture = IntArray(16)
        private set

    /** Triangles to draw, after [finish]. */
    val triangles get() = n

    private val rot = FloatArray(9)
    private val tmp = FloatArray(3)

    /** A model's faces in its tree's order. */
    private var order = IntArray(256)

    /** Polygon cut at the near plane: up to 4 corners of x, y, d, r, g, b, a, u, v. */
    private val poly = FloatArray(9 * 4)
    private val corner = FloatArray(9 * 3)

    /**
     * Starts a frame's scene on a canvas [width] by [height]. [light] is the direction toward the light, in
     * the world; [ambient] how bright faces turned from it still are, 0 to 1; [fog] an ARGB color that faces
     * fade into as they near the camera's far end, from halfway there, or null.
     */
    fun begin(
        camera: Camera,
        width: Float,
        height: Float,
        light: FloatArray,
        ambient: Float,
        fog: Int?,
    ) {
        cam = camera
        w = width
        h = height
        focal = camera.focal(height)
        tx = (width / 2) / focal
        ty = (height / 2) / focal
        val l = sqrt(light[0] * light[0] + light[1] * light[1] + light[2] * light[2]).takeIf { it > 0f } ?: 1f
        lx = (light[0] * cam.r[0] + light[1] * cam.r[1] + light[2] * cam.r[2]) / l
        ly = (light[0] * cam.u[0] + light[1] * cam.u[1] + light[2] * cam.u[2]) / l
        lz = (light[0] * cam.f[0] + light[1] * cam.f[1] + light[2] * cam.f[2]) / l
        this.ambient = ambient.coerceIn(0f, 1f)
        this.fog = fog != null
        if (fog != null) {
            fogR = ((fog ushr 16) and 0xff).toFloat()
            fogG = ((fog ushr 8) and 0xff).toFloat()
            fogB = (fog and 0xff).toFloat()
        }
        fogFrom = camera.far / 2
        n = 0
        batches = 0
        textures.clear()
        texSizes.clear()
    }

    /**
     * Adds [mesh] at [at], turned by [turn] (degrees around x, y, z) and scaled by [scale], each face its own
     * color from [palette] (ARGB by the mesh's palette index) or [color]. [ambient] NaN takes the scene's.
     * [texture] is an image the mesh's uvs map onto, [texW] by [texH] pixels, or null.
     */
    fun add(
        mesh: Mesh,
        at: FloatArray,
        turn: FloatArray,
        scale: FloatArray,
        color: Int,
        palette: IntArray?,
        ambient: Float,
        smooth: Boolean,
        twoSided: Boolean,
        texture: Any?,
        texW: Float,
        texH: Float,
    ) {
        if (mesh.triangles == 0) return
        val first = n
        val amb = if (ambient.isNaN()) this.ambient else ambient.coerceIn(0f, 1f)
        val r = Meshes.rotation(turn[0], turn[1], turn[2], rot)
        val sx = scale[0]
        val sy = scale[1]
        val sz = scale[2]
        val cr = cam.r
        val cu = cam.u
        val cf = cam.f
        // C = V * R * S, the mesh's points to camera coordinates; o = V * (at - eye).
        val c00 = (cr[0] * r[0] + cr[1] * r[3] + cr[2] * r[6]) * sx
        val c01 = (cr[0] * r[1] + cr[1] * r[4] + cr[2] * r[7]) * sy
        val c02 = (cr[0] * r[2] + cr[1] * r[5] + cr[2] * r[8]) * sz
        val c10 = (cu[0] * r[0] + cu[1] * r[3] + cu[2] * r[6]) * sx
        val c11 = (cu[0] * r[1] + cu[1] * r[4] + cu[2] * r[7]) * sy
        val c12 = (cu[0] * r[2] + cu[1] * r[5] + cu[2] * r[8]) * sz
        val c20 = (cf[0] * r[0] + cf[1] * r[3] + cf[2] * r[6]) * sx
        val c21 = (cf[0] * r[1] + cf[1] * r[4] + cf[2] * r[7]) * sy
        val c22 = (cf[0] * r[2] + cf[1] * r[5] + cf[2] * r[8]) * sz
        val qx = at[0] - cam.ex
        val qy = at[1] - cam.ey
        val qz = at[2] - cam.ez
        val ox = cr[0] * qx + cr[1] * qy + cr[2] * qz
        val oy = cu[0] * qx + cu[1] * qy + cu[2] * qz
        val oz = cf[0] * qx + cf[1] * qy + cf[2] * qz
        // The whole model out of view: nothing to do.
        val mcx = c00 * mesh.cx + c01 * mesh.cy + c02 * mesh.cz + ox
        val mcy = c10 * mesh.cx + c11 * mesh.cy + c12 * mesh.cz + oy
        val mcz = c20 * mesh.cx + c21 * mesh.cy + c22 * mesh.cz + oz
        val mr = mesh.radius * maxOf(abs(sx), abs(sy), abs(sz))
        if (mcz + mr < cam.near || mcz - mr > cam.far) return
        if ((mcx - tx * mcz) > mr * sqrt(1 + tx * tx) || (-mcx - tx * mcz) > mr * sqrt(1 + tx * tx)) return
        if ((mcy - ty * mcz) > mr * sqrt(1 + ty * ty) || (-mcy - ty * mcz) > mr * sqrt(1 + ty * ty)) return
        // Normals: N = V * R * S^-1, normalized after.
        val isx = if (sx != 0f) 1 / sx else 0f
        val isy = if (sy != 0f) 1 / sy else 0f
        val isz = if (sz != 0f) 1 / sz else 0f
        val n00 = c00 * isx * isx
        val n01 = c01 * isy * isy
        val n02 = c02 * isz * isz
        val n10 = c10 * isx * isx
        val n11 = c11 * isy * isy
        val n12 = c12 * isz * isz
        val n20 = c20 * isx * isx
        val n21 = c21 * isy * isy
        val n22 = c22 * isz * isz

        // A model that can hide part of itself draws its cut mesh, far to near from where the eye is in the model's own
        // space (a point's side of a plane doesn't change when the model is moved, turned or stretched).
        val bsp = if (sx != 0f && sy != 0f && sz != 0f) mesh.bsp else null
        val drawn = bsp?.mesh ?: mesh
        if (bsp != null) {
            if (order.size < drawn.triangles) order = IntArray(drawn.triangles)
            // The eye from the model: -(at - eye), turned back (the transpose) and unstretched.
            bsp.order(-(r[0] * qx + r[3] * qy + r[6] * qz) / sx, -(r[1] * qx + r[4] * qy + r[7] * qz) / sy, -(r[2] * qx + r[5] * qy + r[8] * qz) / sz, order)
        }
        val count = drawn.points.size / 3
        if (px.size < count) {
            px = FloatArray(count)
            py = FloatArray(count)
            pz = FloatArray(count)
        }
        val pts = drawn.points
        for (i in 0 until count) {
            val x = pts[3 * i]
            val y = pts[3 * i + 1]
            val z = pts[3 * i + 2]
            px[i] = c00 * x + c01 * y + c02 * z + ox
            py[i] = c10 * x + c11 * y + c12 * z + oy
            pz[i] = c20 * x + c21 * y + c22 * z + oz
        }
        val texIndex =
            if (texture != null && drawn.uvs != null) {
                // One index per image, so models that share it draw in one batch.
                textures.indexOfFirst { it === texture }.takeIf { it >= 0 } ?: run {
                    textures += texture
                    texSizes += texW
                    texSizes += texH
                    textures.size - 1
                }
            } else {
                -1
            }
        val fn = drawn.faceNormals
        val cn = if (smooth) drawn.cornerNormals else null
        val tris = drawn.tris
        val uvs = drawn.uvs
        val ci = drawn.colorIndex
        val near = cam.near
        val far = cam.far
        for (q in 0 until drawn.triangles) {
            val t = if (bsp != null) order[q] else q
            val a = tris[3 * t]
            val b = tris[3 * t + 1]
            val c = tris[3 * t + 2]
            val da = pz[a]
            val db = pz[b]
            val dc = pz[c]
            if (da < near && db < near && dc < near) continue
            if (da > far && db > far && dc > far) continue
            // All on the outside of one side of the view.
            if (px[a] > tx * da && px[b] > tx * db && px[c] > tx * dc) continue
            if (-px[a] > tx * da && -px[b] > tx * db && -px[c] > tx * dc) continue
            if (py[a] > ty * da && py[b] > ty * db && py[c] > ty * dc) continue
            if (-py[a] > ty * da && -py[b] > ty * db && -py[c] > ty * dc) continue
            var fx = n00 * fn[3 * t] + n01 * fn[3 * t + 1] + n02 * fn[3 * t + 2]
            var fy = n10 * fn[3 * t] + n11 * fn[3 * t + 1] + n12 * fn[3 * t + 2]
            var fz = n20 * fn[3 * t] + n21 * fn[3 * t + 1] + n22 * fn[3 * t + 2]
            // Turned away from the eye, which is at the camera's origin: its back shows, or nothing.
            val back = fx * px[a] + fy * py[a] + fz * pz[a] >= 0f
            if (back && !twoSided) continue
            val flip = if (back) -1f else 1f
            // Without nullable Ints: a boxed color per triangle is garbage every frame.
            val pi = if (ci != null) ci[t] else -1
            val base = if (pi >= 0 && palette != null && pi < palette.size) palette[pi] else color
            val alpha = ((base ushr 24) and 0xff).toFloat()
            val br = ((base ushr 16) and 0xff).toFloat()
            val bg = ((base ushr 8) and 0xff).toFloat()
            val bb = (base and 0xff).toFloat()
            var light = 0f
            if (cn == null) {
                val l = sqrt(fx * fx + fy * fy + fz * fz).takeIf { it > 0f } ?: 1f
                fx *= flip / l
                fy *= flip / l
                fz *= flip / l
                light = amb + (1 - amb) * maxOf(0f, fx * lx + fy * ly + fz * lz)
            }
            for (k in 0..2) {
                val p = tris[3 * t + k]
                val o = 9 * k
                corner[o] = px[p]
                corner[o + 1] = py[p]
                corner[o + 2] = pz[p]
                var lit = light
                if (cn != null) {
                    val j = 9 * t + 3 * k
                    val nx = n00 * cn[j] + n01 * cn[j + 1] + n02 * cn[j + 2]
                    val ny = n10 * cn[j] + n11 * cn[j + 1] + n12 * cn[j + 2]
                    val nz = n20 * cn[j] + n21 * cn[j + 1] + n22 * cn[j + 2]
                    val l = sqrt(nx * nx + ny * ny + nz * nz).takeIf { it > 0f } ?: 1f
                    lit = amb + (1 - amb) * maxOf(0f, (nx * lx + ny * ly + nz * lz) * flip / l)
                }
                var rr = br * lit
                var gg = bg * lit
                var bl = bb * lit
                if (fog) {
                    val f = ((pz[p] - fogFrom) / (far - fogFrom)).coerceIn(0f, 1f)
                    rr += (fogR - rr) * f
                    gg += (fogG - gg) * f
                    bl += (fogB - bl) * f
                }
                corner[o + 3] = rr
                corner[o + 4] = gg
                corner[o + 5] = bl
                corner[o + 6] = alpha
                if (uvs != null && texIndex >= 0) {
                    corner[o + 7] = uvs[6 * t + 2 * k]
                    corner[o + 8] = uvs[6 * t + 2 * k + 1]
                }
            }
            if (da >= near && db >= near && dc >= near) {
                stage(corner, 0, 1, 2, texIndex)
            } else {
                // Cut at the near plane: what's left is a triangle or a quad.
                var m = 0
                for (k in 0..2) {
                    val i = 9 * k
                    val j = 9 * ((k + 1) % 3)
                    val ina = corner[i + 2] >= near
                    val inb = corner[j + 2] >= near
                    if (ina) {
                        System.arraycopy(corner, i, poly, 9 * m, 9)
                        m++
                    }
                    if (ina != inb) {
                        val s = (near - corner[i + 2]) / (corner[j + 2] - corner[i + 2])
                        for (q in 0 until 9) poly[9 * m + q] = corner[i + q] + (corner[j + q] - corner[i + q]) * s
                        m++
                    }
                }
                if (m >= 3) stage(poly, 0, 1, 2, texIndex)
                if (m == 4) stage(poly, 0, 2, 3, texIndex)
            }
        }
        // The tree's order stands within the model: its faces take the depths they would have had, nearest last, so
        // across models the scene still sorts by depth.
        if (bsp != null && n - first > 1) {
            java.util.Arrays.sort(depth, first, n)
            var lo = first
            var hi = n - 1
            while (lo < hi) {
                val d = depth[lo]
                depth[lo++] = depth[hi]
                depth[hi--] = d
            }
        }
    }

    /** Projects corners [a], [b], [c] of [src] (9 floats each) and stages the triangle. */
    private fun stage(
        src: FloatArray,
        a: Int,
        b: Int,
        c: Int,
        texIndex: Int,
    ) {
        if (n >= MAX_SCENE_TRIANGLES) throw WidgetError("more than $MAX_SCENE_TRIANGLES triangles in one scene")
        if (n == depth.size) grow()
        val tw = if (texIndex >= 0) texSizes[2 * texIndex] else 0f
        val th = if (texIndex >= 0) texSizes[2 * texIndex + 1] else 0f
        project(src, a, 0, tw, th)
        project(src, b, 1, tw, th)
        project(src, c, 2, tw, th)
        val d = src[9 * a + 2] + src[9 * b + 2] + src[9 * c + 2]
        depth[n] = d / 3
        tex[n] = texIndex
        n++
    }

    private fun project(
        src: FloatArray,
        i: Int,
        k: Int,
        tw: Float,
        th: Float,
    ) {
        val o = 9 * i
        val s = focal / src[o + 2]
        sxy[6 * n + 2 * k] = w / 2 + src[o] * s
        sxy[6 * n + 2 * k + 1] = h / 2 - src[o + 1] * s
        cols[3 * n + k] = (channel(src[o + 6]) shl 24) or (channel(src[o + 3]) shl 16) or (channel(src[o + 4]) shl 8) or channel(src[o + 5])
        uv[6 * n + 2 * k] = src[o + 7] * tw
        uv[6 * n + 2 * k + 1] = src[o + 8] * th
    }

    private fun channel(v: Float) = (v + 0.5f).toInt().coerceIn(0, 255)

    private fun grow() {
        val size = depth.size * 2
        sxy = sxy.copyOf(6 * size)
        cols = cols.copyOf(3 * size)
        uv = uv.copyOf(6 * size)
        depth = depth.copyOf(size)
        tex = tex.copyOf(size)
    }

    /** Sorts the staged triangles far to near into [verts], [colors] and [texs], in [batches] by texture. */
    fun finish() {
        if (keys.size < n) keys = LongArray(depth.size)
        // Depths are positive, so their float bits sort as they do; ties keep the order the models came in.
        for (i in 0 until n) keys[i] = (java.lang.Float.floatToRawIntBits(depth[i]).toLong() shl 32) or (n - i).toLong()
        java.util.Arrays.sort(keys, 0, n)
        if (verts.size < 6 * n) {
            val size = maxOf(6 * n, verts.size * 2)
            verts = FloatArray(size)
            texs = FloatArray(size)
            colors = IntArray(size)
        }
        batches = 0
        var last = Int.MIN_VALUE
        for (k in 0 until n) {
            val i = n - (keys[n - 1 - k] and 0xffffffffL).toInt()
            System.arraycopy(sxy, 6 * i, verts, 6 * k, 6)
            System.arraycopy(uv, 6 * i, texs, 6 * k, 6)
            System.arraycopy(cols, 3 * i, colors, 3 * k, 3)
            if (tex[i] != last) {
                if (batches == batchStart.size) {
                    batchStart = batchStart.copyOf(batches * 2)
                    batchCount = batchCount.copyOf(batches * 2)
                    batchTexture = batchTexture.copyOf(batches * 2)
                }
                batchStart[batches] = k
                batchCount[batches] = 0
                batchTexture[batches] = tex[i]
                batches++
                last = tex[i]
            }
            batchCount[batches - 1]++
        }
    }
}
