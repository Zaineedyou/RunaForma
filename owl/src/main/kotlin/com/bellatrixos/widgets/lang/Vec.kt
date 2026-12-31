package com.bellatrixos.widgets.lang

import kotlin.math.sqrt

/** Vector helpers and the vector builtins of the 3D language (owl 22): the math a game does with points. */
object Vec {
    private fun n(d: Double) = Num(d)

    private fun vec(v: List<Double>) = Lst(v.map(::Num))

    /** [v] as numbers: a list's, or a map's x, y and z. */
    fun numbers(v: Value): List<Double> =
        when (v) {
            is Lst -> v.items.map { it.num() ?: 0.0 }
            is Obj -> listOfNotNull(v.fields["x"], v.fields["y"], v.fields["z"]).map { it.num() ?: 0.0 }
            else -> emptyList()
        }

    /** [v] as x, y, z into [out], missing ones from [default]. */
    fun vec3(
        v: Value?,
        default: Float,
        out: FloatArray,
    ): FloatArray {
        out[0] = default
        out[1] = default
        out[2] = default
        when (v) {
            is Lst -> for (i in 0 until minOf(3, v.items.size)) out[i] = v.items[i].num()?.toFloat() ?: default
            is Obj -> {
                v.fields["x"]?.num()?.let { out[0] = it.toFloat() }
                v.fields["y"]?.num()?.let { out[1] = it.toFloat() }
                v.fields["z"]?.num()?.let { out[2] = it.toFloat() }
            }
            null, Null -> {}
            else -> v.num()?.toFloat()?.let { out.fill(it) }
        }
        return out
    }

    private fun xyz(v: Value): List<Double> = numbers(v).let { listOf(it.getOrElse(0) { 0.0 }, it.getOrElse(1) { 0.0 }, it.getOrElse(2) { 0.0 }) }

    val builtins: Map<String, Builtin> =
        mapOf(
            // project(point, camera, width, height): where a point shows on a Canvas of that size, as {x, y, depth}; null behind the camera.
            "project" to
                Builtin(4, 4) { a ->
                    val cam = Camera.of(a[1])
                    val p = vec3(a[0], 0f, FloatArray(3))
                    cam.project(p[0], p[1], p[2], a.num(2).toFloat(), a.num(3).toFloat())?.let { (x, y, d) ->
                        Obj(mapOf("x" to n(x.toDouble()), "y" to n(y.toDouble()), "depth" to n(d.toDouble())))
                    } ?: Null
                },
            // turn(v, [rx, ry, rz]): v turned as model(..., turn:) turns a model.
            "turn" to
                Builtin(2, 2) { a ->
                    val r = vec3(a[1], 0f, FloatArray(3))
                    val m = Meshes.rotation(r[0], r[1], r[2], FloatArray(9))
                    val v = xyz(a[0])
                    vec(List(3) { i -> m[3 * i] * v[0] + m[3 * i + 1] * v[1] + m[3 * i + 2] * v[2] })
                },
            "dot" to
                Builtin(2, 2) { a ->
                    val x = numbers(a[0])
                    val y = numbers(a[1])
                    n(x.indices.sumOf { i -> x[i] * (y.getOrNull(i) ?: 0.0) })
                },
            "cross" to
                Builtin(2, 2) { a ->
                    val x = xyz(a[0])
                    val y = xyz(a[1])
                    vec(listOf(x[1] * y[2] - x[2] * y[1], x[2] * y[0] - x[0] * y[2], x[0] * y[1] - x[1] * y[0]))
                },
            "norm" to
                Builtin(1, 1) { a ->
                    val x = numbers(a[0])
                    val l = sqrt(x.sumOf { it * it })
                    if (l == 0.0) vec(x) else vec(x.map { it / l })
                },
            // dist(a, b): how far apart two points are, in 2D or 3D; dist(v) is a vector's length.
            "dist" to
                Builtin(1, 2) { a ->
                    val x = numbers(a[0])
                    val y = if (a.size > 1) numbers(a[1]) else emptyList()
                    val k = maxOf(x.size, y.size)
                    n(sqrt((0 until k).sumOf { i -> ((x.getOrNull(i) ?: 0.0) - (y.getOrNull(i) ?: 0.0)).let { d -> d * d } }))
                },
        )
}
