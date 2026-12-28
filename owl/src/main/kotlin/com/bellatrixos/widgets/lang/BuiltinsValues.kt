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

internal fun Builtins.compare(
    a: Value,
    b: Value,
): Int {
    // Numeric text compares as numbers: command output is always text.
    val x = a.num()
    val y = b.num()
    // + 0.0 makes -0.0 zero: Double.compareTo orders it below 0, so -(a - b) < 0 held for a == b.
    return if (x != null && y != null) (x + 0.0).compareTo(y + 0.0) else a.toString().compareTo(b.toString())
}

internal fun Builtins.rgb(
    r: Double,
    g: Double,
    b: Double,
    a: Double,
): Col {
    fun c(x: Double) = (x.coerceIn(0.0, 255.0) + 0.5).toInt()
    return Col(null, (c(a * 255) shl 24) or (c(r) shl 16) or (c(g) shl 8) or c(b))
}

internal fun Builtins.hsl(
    h: Double,
    s: Double,
    l: Double,
    a: Double,
): Col {
    val hh = ((h % 360) + 360) % 360 / 60
    val c = (1 - kotlin.math.abs(2 * l - 1)) * s
    val x = c * (1 - kotlin.math.abs(hh % 2 - 1))
    val (r, g, b) =
        when (hh.toInt()) {
            0 -> Triple(c, x, 0.0)
            1 -> Triple(x, c, 0.0)
            2 -> Triple(0.0, c, x)
            3 -> Triple(0.0, x, c)
            4 -> Triple(x, 0.0, c)
            else -> Triple(c, 0.0, x)
        }
    val m = l - c / 2
    return rgb((r + m) * 255, (g + m) * 255, (b + m) * 255, a)
}

internal fun Builtins.gradient(
    radial: Boolean,
    a: Args,
    coords: Int,
): Gradient {
    val colors = a.list(coords).mapNotNull { color(it, a.host) }
    if (colors.size < 2) throw WidgetError("a gradient needs at least two colors")
    return Gradient(radial, (0 until coords).map { a.num(it).toFloat() }, colors)
}

/** Patterns built from changing values would fill the cache without end. */
internal fun Builtins.regex(p: String) =
    synchronized(regexCache) {
        if (regexCache.size >= 256) regexCache.clear()
        regexCache.getOrPut(p) { Regex(p) }
    }

/** Each match waits [REGEX_MS] at most, and all of one evaluation's together what's left of its [budget]. */
internal fun <T> Builtins.matching(
    p: String,
    budget: Budget?,
    block: (Regex) -> T,
): T {
    val slow = "the pattern \"$p\" takes too long: a repeated group with a repeat inside, like (a+)+ or (.*x){5}, or .* " +
        "several times over long text, tries ever more ways to match; it's off until the launcher restarts"
    val many = "match() and matchAll() take too long in all in one update; match fewer or shorter texts"
    if (p in slowPatterns) throw WidgetError(slow)
    val own = TimeUnit.MILLISECONDS.toNanos(REGEX_MS)
    val wait = minOf(own, budget?.regexLeft() ?: own)
    if (wait <= 0) throw WidgetError(many)
    val r = regex(p)
    val started = System.nanoTime()
    val task = regexThreads.submit(Callable { block(r) })
    try {
        return task.get(wait, TimeUnit.NANOSECONDS)
    } catch (e: TimeoutException) {
        // Cut short by the others' time, the pattern itself may be fine.
        if (wait < own) throw WidgetError(many)
        slowPatterns.add(p)
        throw WidgetError(slow)
    } catch (e: ExecutionException) {
        throw e.cause ?: e
    } finally {
        budget?.regexSpent(System.nanoTime() - started)
    }
}
