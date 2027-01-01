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

class Args(
    val args: List<Value>,
    val host: Host?,
) {
    val size get() = args.size

    operator fun get(i: Int): Value = args.getOrElse(i) { Null }

    fun num(i: Int): Double = get(i).let { if (it is Num) it.v else it.num() ?: 0.0 }

    fun num(
        i: Int,
        default: Double,
    ): Double = if (i < args.size) get(i).let { if (it is Num) it.v else it.num() ?: default } else default

    fun int(
        i: Int,
        default: Int,
    ): Int = if (i < args.size) get(i).num()?.toInt() ?: default else default

    fun str(i: Int): String = get(i).let { if (it == Null) "" else it.toString() }

    fun list(i: Int): List<Value> =
        when (val v = get(i)) {
            is Lst -> v.items
            is Obj -> v.fields.values.toList()
            Null -> emptyList()
            else -> listOf(v)
        }

    fun fn(i: Int): Fn = get(i) as? Fn ?: throw WidgetError("argument ${i + 1} must be a function like x => x.name")

    fun tick(n: Int) = host?.budget?.tick(n)
}

class Builtin(
    val min: Int,
    val max: Int,
    /** Can be folded at compile time when all arguments are constant. */
    val pure: Boolean = true,
    val impl: (Args) -> Value,
) {
    /** Null in, null out: formatting a value that hasn't loaded yet shows "…", not "0". */
    fun strict() = Builtin(min, max, pure) { a -> if (a[0] == Null) Null else impl(a) }
}

// rank() and strongMatch() read a map by its name and alias, as the bar reads apps; a text matches as it is.
internal fun rankField(
    v: Value,
    name: String,
) = (v as? Obj)?.fields?.get(name)

internal fun rankName(v: Value) = (if (v is Obj) rankField(v, "name") else v).textOrNull().orEmpty()

internal fun rankAlias(v: Value) = rankField(v, "alias").textOrNull()

/** [s] in single quotes, each `'` in it closed, escaped and reopened: bash reads it back as one word, exactly [s]. */
fun shQuote(s: String) = "'" + s.replace("'", "'\\''") + "'"

/** [s] as one URL component, spaces as %20: what enc(...) gives. */
fun urlEncode(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

/** The phone's language as strings and lang() name it: its code, like en or id (Java's older in for Indonesian is id here). */
fun phoneLanguage(): String = Locale.getDefault().toLanguageTag().substringBefore('-').lowercase()
