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

internal fun Builtins.timeFormat(
    pattern: String,
    language: String,
): DateTimeFormatter {
    val default = Locale.getDefault()
    return synchronized(timeFormats) {
        if (default != timeFormatsLocale) {
            timeFormats.clear()
            timeFormatsLocale = default
        }
        timeFormats.getOrPut(if (language == "") pattern else "$pattern\u0000$language") {
            val locale = if (language == "") default else Locale.forLanguageTag(language)
            DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern(pattern).toFormatter(locale)
        }
    }
}

/** A time zone by name ("Europe/Berlin", "UTC") or offset ("+02:00"); null or "" is the phone's. */
internal fun Builtins.zone(v: Value): ZoneId =
    if (v == Null || v.toString() == "") {
        ZoneId.systemDefault()
    } else {
        runCatching { ZoneId.of(v.toString()) }.getOrElse { throw WidgetError("unknown time zone '$v'; use a name like \"Europe/Berlin\" or an offset like \"+02:00\"") }
    }

internal fun Builtins.fmtTime(
    seconds: Double,
    pattern: String,
    zone: ZoneId,
    language: String,
): String {
    val at = Instant.ofEpochMilli((seconds * 1000).toLong()).atZone(zone)
    return runCatching { timeFormat(pattern, language).format(at) }.getOrElse { throw WidgetError("bad time pattern '$pattern'") }
}

/**
 * Unix seconds for a date in text: ISO 8601, iCalendar's basic form or RFC 1123 (`Sat, 17 Oct 2026
 * 10:04:00 GMT`), or what a java.time [pattern] describes, in English. A date without a zone is a time in [zone];
 * a pattern without a date is today there, and one without a time is midnight. Null when it isn't one.
 */
internal fun Builtins.parseTime(
    text: String,
    pattern: String,
    zone: ZoneId,
): Value {
    val s = text.trim()
    if (pattern != "") {
        // Dates come from APIs and feeds, which name months and days in English whatever the phone's language.
        val f = runCatching { timeFormat(pattern, "en") }.getOrElse { throw WidgetError("bad time pattern '$pattern'") }
        val t = runCatching { f.parse(s) }.getOrNull() ?: return Null
        val today = LocalDate.now(zone)
        val date =
            t.query(TemporalQueries.localDate())
                ?: if (t.isSupported(ChronoField.MONTH_OF_YEAR) && t.isSupported(ChronoField.DAY_OF_MONTH)) {
                    runCatching { today.withMonth(t.get(ChronoField.MONTH_OF_YEAR)).withDayOfMonth(t.get(ChronoField.DAY_OF_MONTH)) }.getOrNull() ?: return Null
                } else {
                    today
                }
        val time = t.query(TemporalQueries.localTime()) ?: LocalTime.MIDNIGHT
        return epoch(ZonedDateTime.of(date, time, t.query(TemporalQueries.zone()) ?: zone))
    }
    val iso = isoTime.matchEntire(s)
    val m = iso ?: basicTime.matchEntire(s)
    if (m != null) {
        val g = m.groupValues
        fun part(i: Int) = g[i].toIntOrNull() ?: 0
        val nanos = if (iso != null && g[7] != "") g[7].padEnd(9, '0').toInt() else 0
        val offset = g.last().uppercase()
        val at = runCatching { LocalDateTime.of(part(1), part(2), part(3), part(4), part(5), part(6), nanos) }.getOrNull() ?: return Null
        // ZoneOffset reads Z, +02, +0200 and +02:00.
        // An offset past ±18:00 (+99:99) isn't one: null, like any text that isn't a date, rather than an error.
        return epoch(at.atZone(if (offset == "") zone else runCatching { ZoneOffset.of(offset) }.getOrNull() ?: return Null))
    }
    val named = s.substringAfterLast(' ')
    val rfc = rfc822Zones[named.uppercase()]?.let { s.dropLast(named.length) + it } ?: s
    return runCatching { epoch(ZonedDateTime.parse(rfc, DateTimeFormatter.RFC_1123_DATE_TIME)) }.getOrDefault(Null)
}

internal fun Builtins.epoch(t: ZonedDateTime) = n(t.toEpochSecond() + t.nano / 1e9)

/** How long ago [seconds] were, short: now, 5m, 3h, 2d, 6w, 1y; a time still to come is "in 5m". */
internal fun Builtins.fmtAgo(seconds: Double): String {
    val s = kotlin.math.abs(seconds)
    val short =
        when {
            s < 60 -> return "now"
            s < 3600 -> "${(s / 60).toLong()}m"
            s < 86400 -> "${(s / 3600).toLong()}h"
            s < 7 * 86400 -> "${(s / 86400).toLong()}d"
            s < 365 * 86400 -> "${(s / (7 * 86400)).toLong()}w"
            else -> "${(s / (365 * 86400)).toLong()}y"
        }
    return if (seconds < 0) "in $short" else short
}
