package com.bellatrixos.widgets.lang

import java.net.URLEncoder
import java.text.DecimalFormatSymbols
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.temporal.ChronoField
import java.time.temporal.TemporalQueries
import java.util.Base64
import java.util.Collections
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.roundToLong
import kotlin.random.Random

internal inline fun Builtins.arithmetic(crossinline f: (Double, Double) -> Double): (Value, Value) -> Value =
    { a, b ->
        if (a is Num && b is Num) {
            Num(f(a.v, b.v))
        } else {
            val x = a.num()
            val y = b.num()
            if (x == null || y == null) Null else Num(f(x, y))
        }
    }

internal inline fun Builtins.comparison(crossinline f: (Int) -> Boolean): (Value, Value) -> Value =
    { a, b ->
        when {
            // Nothing compares with NaN ("NaN" is a number): compareTo puts it above everything.
            a is Num && b is Num -> if (a.v.isNaN() || b.v.isNaN()) FALSE else bool(f((a.v + 0.0).compareTo(b.v + 0.0)))
            a == Null || b == Null -> FALSE
            a.num()?.isNaN() == true || b.num()?.isNaN() == true -> FALSE
            else -> bool(f(compare(a, b)))
        }
    }

/** "5" == 5 is true: command output is text, and widgets compare it with numbers all the time. */
internal fun Builtins.equal(
    a: Value,
    b: Value,
): Boolean {
    if (a == b) return true
    if (a is Num && b is Str || a is Str && b is Num) return a.num() != null && a.num() == b.num()
    return false
}

/** `a.b` on objects, `list.0` on lists, `len` on anything. Missing is null, never an error. */
internal fun Builtins.member(
    v: Value,
    name: String,
): Value =
    when (v) {
        is Obj -> v.fields[name] ?: Null
        is Lst -> name.toIntOrNull()?.let { v.items.getOrNull(if (it < 0) v.items.size + it else it) } ?: if (name == "length") Num(v.items.size.toDouble()) else Null
        is Str -> if (name == "length") Num(v.v.length.toDouble()) else Null
        else -> Null
    }

internal fun interface Numeric1 {
    fun of(x: Double): Double
}

internal fun interface Numeric2 {
    fun of(
        x: Double,
        y: Double,
    ): Double
}

internal fun interface Numeric3 {
    fun of(
        x: Double,
        y: Double,
        z: Double,
    ): Double
}

/*
 * Number built-ins as functions of doubles, by arity, for the compiler's
 * fast path: for number arguments each gives exactly what its entry in
 * [all] gives, or NaN, and NaN in always gives NaN out (see Ev.fast).
 * min and max of several numbers the compiler does itself.
 */
private val numeric1Map: Map<String, Numeric1> =
    mapOf(
        "floor" to Numeric1 { floor(it) },
        "ceil" to Numeric1 { Math.ceil(it) },
        "abs" to Numeric1 { Math.abs(it) },
        "sqrt" to Numeric1 { Math.sqrt(it) },
        "sin" to Numeric1 { Math.sin(it) },
        "cos" to Numeric1 { Math.cos(it) },
        "tan" to Numeric1 { Math.tan(it) },
        "rad" to Numeric1 { Math.toRadians(it) },
        "deg" to Numeric1 { Math.toDegrees(it) },
        "sign" to Numeric1 { Math.signum(it) },
        "asin" to Numeric1 { Math.asin(it) },
        "acos" to Numeric1 { Math.acos(it) },
        // NaN can't round: the general path reports it.
        "round" to Numeric1 { roundTo(it, 0) },
    )

private val numeric2Map: Map<String, Numeric2> =
    mapOf(
        // pow(NaN, 0) is 1.
        "pow" to Numeric2 { x, y -> if (x.isNaN() || y.isNaN()) Double.NaN else Math.pow(x, y) },
        "atan2" to Numeric2 { x, y -> Math.atan2(x, y) },
        "round" to
            Numeric2 { x, d -> if (x.isNaN() || d.isNaN()) Double.NaN else roundTo(x, d.toInt()) },
    )

private val numeric3Map: Map<String, Numeric3> =
    mapOf(
        "clamp" to Numeric3 { x, lo, hi -> if (x.isNaN() || lo.isNaN() || hi.isNaN()) Double.NaN else x.coerceIn(lo, hi.coerceAtLeast(lo)) },
        "lerp" to Numeric3 { x, y, t -> x + (y - x) * t },
    )
val Builtins.numeric1: Map<String, Numeric1> get() = numeric1Map

val Builtins.numeric2: Map<String, Numeric2> get() = numeric2Map

val Builtins.numeric3: Map<String, Numeric3> get() = numeric3Map

internal fun Builtins.index(
    v: Value,
    i: Value,
): Value =
    when (v) {
        // Every xs[i] runs this: a Num index skips num()'s boxed Double?.
        is Lst -> {
            val k = if (i is Num) i.v.toInt() else i.num()?.toInt() ?: return Null
            v.items.getOrNull(if (k < 0) v.items.size + k else k) ?: Null
        }
        is Obj -> v.fields[i.toString()] ?: Null
        is Str -> i.num()?.toInt()?.let { v.v.getOrNull(if (it < 0) v.v.length + it else it)?.toString()?.let(::Str) } ?: Null
        else -> Null
    }

internal fun Builtins.binary(
    op: String,
    a: Value,
    b: Value,
): Value = operator(op)(a, b)

/**
 * The function for a binary operator, looked up once at compile time
 * rather than by name on every evaluation. Two numbers take a fast path
 * that doesn't box through [num]'s Double?.
 */
internal fun Builtins.operator(op: String): (Value, Value) -> Value =
    when (op) {
        "+" -> { a, b ->
            when {
                a is Num && b is Num -> Num(a.v + b.v)
                a is Lst && b is Lst -> lst(a.items + b.items)
                // Strings join as written ("- " + x keeps its space); only other values are formatted.
                a is Str || b is Str -> {
                    val x = if (a is Str) a.v else a.text()
                    val y = if (b is Str) b.v else b.text()
                    checkText(x.length + y.length)
                    Str(x + y)
                }
                else -> {
                    val x = a.num()
                    val y = b.num()
                    if (x != null && y != null) Num(x + y) else Null
                }
            }
        }
        "-" -> arithmetic { x, y -> x - y }
        "*" -> arithmetic { x, y -> x * y }
        "/" -> arithmetic { x, y -> if (y == 0.0) 0.0 else x / y }
        "%" -> arithmetic { x, y -> if (y == 0.0) 0.0 else ((x % y) + y) % y }
        "==" -> { a, b -> bool(equal(a, b)) }
        "!=" -> { a, b -> bool(!equal(a, b)) }
        "<" -> comparison { it < 0 }
        "<=" -> comparison { it <= 0 }
        ">" -> comparison { it > 0 }
        ">=" -> comparison { it >= 0 }
        else -> throw WidgetError("unknown operator $op")
    }
