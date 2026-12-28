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

/**
 * [x] in the phone's language, its thousands grouped, with [digits] after the point. Compact
 * divides by thousands into k, M, B and T, with one digit under 10 and none above unless [digits]
 * says otherwise (a trailing .0 then goes); [sign] puts + before a number above zero.
 */
internal fun Builtins.fmtNum(
    x: Double,
    digits: Int?,
    compact: Boolean,
    sign: Boolean,
): String {
    if (x.isNaN() || x.isInfinite()) return Num(x).toString()
    val locale = Locale.getDefault()
    fun digitsFor(v: Double) = digits?.coerceIn(0, 10) ?: if (compact && kotlin.math.abs(v) < 10) 1 else 0

    fun shown(
        v: Double,
        d: Int,
    ) = Math.round(kotlin.math.abs(v) * Math.pow(10.0, d.toDouble())) / Math.pow(10.0, d.toDouble())
    var v = x
    var unit = 0
    var d = digitsFor(v)
    // 999.97 shows as 1000 at one digit: that's 1k.
    while (compact && unit < compactUnits.size - 1 && shown(v, d) >= 1000) {
        v /= 1000
        unit++
        d = digitsFor(v)
    }
    // No "-0" for a number that rounds to zero.
    if (kotlin.math.abs(v) < 0.5 / Math.pow(10.0, d.toDouble())) v = 0.0
    var s = String.format(locale, if (compact) "%.${d}f" else "%,.${d}f", v)
    if (compact && digits == null && d > 0) {
        // The locale's zero: Arabic writes ١٫٠.
        val symbols = DecimalFormatSymbols.getInstance(locale)
        s = s.trimEnd(symbols.zeroDigit).trimEnd(symbols.decimalSeparator)
    }
    return (if (sign && v > 0) "+" else "") + s + compactUnits[unit]
}

/** FNV-1a over the text of [values], mixed to spread nearby inputs apart (murmur3's finish), in [0, 1). */
internal fun Builtins.hash(values: List<Value>): Double {
    var h = 0x811c9dc5.toInt()
    values.forEachIndexed { i, v ->
        // A NUL between values: hash("ab", "c") isn't hash("a", "bc").
        if (i > 0) h *= 0x01000193
        for (c in v.toString()) h = (h xor c.code) * 0x01000193
    }
    h = h xor (h ushr 16)
    h *= 0x85ebca6b.toInt()
    h = h xor (h ushr 13)
    h *= 0xc2b2ae35.toInt()
    h = h xor (h ushr 16)
    return (h.toLong() and 0xffffffffL) / 4294967296.0
}

internal fun Builtins.flatten(
    items: List<Value>,
    depth: Int,
): List<Value> = if (depth <= 0) items else items.flatMap { if (it is Lst) flatten(it.items, depth - 1) else listOf(it) }

/**
 * [v] with [key] set to [to] (or removed, for null): a list by index, from the end when it's
 * negative, or a map by name. A list index that isn't in it changes nothing; null is an empty map.
 */
internal fun Builtins.edited(
    v: Value,
    key: Value,
    to: Value?,
): Value =
    when (v) {
        is Lst -> {
            val i = key.num()?.toInt()?.let { if (it < 0) v.items.size + it else it }
            if (i == null || i !in v.items.indices) {
                v
            } else if (to == null) {
                Lst(v.items.filterIndexed { j, _ -> j != i })
            } else {
                Lst(v.items.toMutableList().also { it[i] = to })
            }
        }
        is Obj -> Obj(LinkedHashMap(v.fields).also { if (to == null) it.remove(key.toString()) else it[key.toString()] = to })
        Null -> if (to == null) Null else Obj(mapOf(key.toString() to to))
        else -> v
    }

/** Fisher–Yates; [next] gives numbers in [0, 1). */
internal fun Builtins.shuffle(
    items: List<Value>,
    next: () -> Double,
): List<Value> {
    val out = items.toMutableList()
    for (i in out.size - 1 downTo 1) {
        val j = (next() * (i + 1)).toInt()
        out[i] = out[j].also { out[j] = out[i] }
    }
    return out
}

/** mulberry32, seeded from [seed]'s [hash]: the same seed shuffles the same way, here and in the Quickshell runtime. */
internal fun Builtins.seeded(seed: Value): () -> Double {
    var state = (hash(listOf(seed)) * 4294967296.0).toLong().toInt()
    return {
        state += 0x6d2b79f5
        var t = state
        t = (t xor (t ushr 15)) * (t or 1)
        t = t xor (t + (t xor (t ushr 7)) * (t or 61))
        ((t xor (t ushr 14)).toLong() and 0xffffffffL) / 4294967296.0
    }
}

/**
 * Omarchy's weather glyphs (Nerd Font nf-weather, drawn with `font: icon`) for a
 * wttr.in weatherCode. Same table as omarchy's weather panel Model.js.
 */
internal fun Builtins.weatherIcon(
    code: Int,
    night: Boolean,
): String =
    when (code) {
        113 -> if (night) "\ue32b" else "\ue30d"
        116 -> if (night) "\ue32e" else "\ue302"
        143, 248, 260 -> if (night) "\ue346" else "\ue313"
        176, 263, 353 -> if (night) "\ue333" else "\ue308"
        179, 227, 230, 323, 326, 368 -> if (night) "\ue327" else "\ue30a"
        182, 185, 281, 284, 311, 314, 317, 320, 350, 362, 365, 374, 377 -> "\ue3ad"
        200, 386, 389, 392, 395 -> "\ue31d"
        266, 293, 296, 299, 302, 305, 308, 356, 359 -> "\ue318"
        329, 332, 335, 338, 371 -> "\ue31a"
        else -> "\ue33d"
    }

internal fun Builtins.fixed(
    x: Double,
    digits: Int,
) = String.format(Locale.ROOT, "%.${digits.coerceIn(0, 10)}f", x)

// From 2^52 up a double has no fraction left to round, and roundToLong would
// stop at Long.MAX_VALUE: round(999998000001, 8) gave 92233720368.54776.
// NaN, also from 0 scaled by an infinite 10^digits, stays NaN.
internal fun Builtins.roundTo(
    x: Double,
    digits: Int,
): Double {
    val p = Math.pow(10.0, digits.toDouble())
    val v = x * p
    return if (v.isNaN()) Double.NaN else if (Math.abs(v) >= 4503599627370496.0) x else v.roundToLong() / p
}
