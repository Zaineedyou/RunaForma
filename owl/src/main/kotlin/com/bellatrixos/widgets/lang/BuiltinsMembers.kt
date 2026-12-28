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
