package com.bellatrixos.widgets.runtime

import android.graphics.Bitmap
import android.util.Log
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import com.bellatrixos.linux.ShellResult
import com.bellatrixos.theme.Setting
import com.bellatrixos.theme.Style
import com.bellatrixos.ui.EmbeddedBrowser
import com.bellatrixos.ui.LauncherStyle
import com.bellatrixos.ui.Palette
import com.bellatrixos.ui.home.EmbeddedTerminal
import com.bellatrixos.upgrade.writeAtomically
import com.bellatrixos.widgets.HTTP_TOO_BIG
import com.bellatrixos.widgets.lang.ASKS
import com.bellatrixos.widgets.lang.Budget
import com.bellatrixos.widgets.lang.Env
import com.bellatrixos.widgets.lang.Ev
import com.bellatrixos.widgets.lang.FALSE
import com.bellatrixos.widgets.lang.Global
import com.bellatrixos.widgets.lang.Host
import com.bellatrixos.widgets.lang.Json
import com.bellatrixos.widgets.lang.KeyNames
import com.bellatrixos.widgets.lang.Lst
import com.bellatrixos.widgets.lang.MAX_FPS
import com.bellatrixos.widgets.lang.MAX_TEXT
import com.bellatrixos.widgets.lang.Null
import com.bellatrixos.widgets.lang.Num
import com.bellatrixos.widgets.lang.Obj
import com.bellatrixos.widgets.lang.OwlKind
import com.bellatrixos.widgets.lang.PersistedValues
import com.bellatrixos.widgets.lang.Program
import com.bellatrixos.widgets.lang.SPEECH_ANYWHERE
import com.bellatrixos.widgets.lang.Sprite
import com.bellatrixos.widgets.lang.Str
import com.bellatrixos.widgets.lang.TRUE
import com.bellatrixos.widgets.lang.Trigger
import com.bellatrixos.widgets.lang.TriggerKind
import com.bellatrixos.widgets.lang.Value
import com.bellatrixos.widgets.lang.WidgetError
import com.bellatrixos.widgets.lang.bool
import com.bellatrixos.widgets.lang.num
import com.bellatrixos.widgets.lang.text
import com.bellatrixos.widgets.lang.textFields
import com.bellatrixos.widgets.lang.textOrNull
import com.bellatrixos.widgets.lang.urlEncode
import com.bellatrixos.widgets.runtime.WidgetInstance.Companion.MAX_EACH_RUNS
import com.bellatrixos.widgets.runtime.WidgetInstance.Companion.MAX_TRIGGER_RUNS
import com.bellatrixos.widgets.runtime.WidgetInstance.Companion.MAX_WS_QUEUE
import com.bellatrixos.widgets.runtime.WidgetInstance.Companion.MAX_WS_QUEUE_TEXT
import com.bellatrixos.widgets.runtime.WidgetInstance.Companion.WS_MAX_RETRY_MS
import com.bellatrixos.widgets.runtime.WidgetInstance.Companion.WS_RETRY_MS
import com.bellatrixos.widgets.runtime.WidgetInstance.Companion.WS_STEADY_MS
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Runs [block] until it ends or the page stops being live; true if it ended
 * on its own. Its failures are reported, never thrown.
 */
internal suspend fun WidgetInstance.untilPaused(
    active: () -> Boolean,
    g: Global.Source,
    block: suspend () -> Unit,
): Boolean {
    var ended = false
    coroutineScope {
        val reader =
            launch {
                try {
                    block()
                } catch (e: Exception) {
                    // Pausing cancels the listener; that's no error.
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    report("${g.name}: ${e.message ?: e}")
                }
                ended = true
            }
        val pause = launch { snapshotFlow { active() }.first { !it } }
        select {
            reader.onJoin {}
            pause.onJoin {}
        }
        reader.cancel()
        pause.cancel()
    }
    return ended
}

/**
 * A ws(...) source while its page is live: connected to what its URL, headers and pin say now, again
 * whenever they change, and again after the connection ends or breaks, waiting longer each time it
 * fails soon after connecting. A null URL keeps it closed. Each message becomes its value and runs its
 * `on … each` triggers, here on the main thread, in the order they came.
 */
internal suspend fun WidgetInstance.listen(
    slot: Int,
    g: Global.Source,
) {
    // {out, open, err} with status; out keeps the last message while it reconnects, and across a reload.
    var out: Value = (read(slot) as? Obj)?.fields?.get("out") ?: Null
    fun status(
        open: Boolean,
        err: String,
    ) {
        if (g.status) write(slot, Obj(mapOf("out" to out, "open" to bool(open), "err" to Str(err))))
    }
    val each = program.triggers.withIndex().filter { it.value.each == slot }
    snapshotFlow {
        val url = eval(g.arg!!, root, g.name)
        Triple(url, g.headers?.let { eval(it, root, g.name) }.textFields(), g.pin?.let { eval(it, root, g.name) }.textOrNull())
    }.collectLatest { (url, headers, pin) ->
        if (url == Null) return@collectLatest status(false, "")
        val job = currentCoroutineContext()[Job]
        var wait = WS_RETRY_MS
        while (true) {
            val began = System.currentTimeMillis()
            // The server ending it with 1000 isn't an error, though it may end each one at once.
            var err = ""
            // From the connection's thread: null once it's open, then each message, parsed there. A widget that
            // can't keep up loses the oldest, and hears so.
            val messages = WsInbox<Value?>(MAX_WS_QUEUE, MAX_WS_QUEUE_TEXT)
            // Binary messages aren't read; the first one wakes the loop to say so.
            val binary = java.util.concurrent.atomic.AtomicBoolean()
            try {
                coroutineScope {
                    launch {
                        var binaryTold = false
                        messages.take({ report("${g.name}: messages came faster than the widget took them; the oldest were skipped") }) { m ->
                            if (!binaryTold && binary.get()) {
                                binaryTold = true
                                report("${g.name}: the server sends binary messages, which ws(...) skips; only text ones become its value")
                            }
                            if (m == null) return@take status(true, "")
                            if (g.status) {
                                out = m
                                status(true, "")
                            } else {
                                write(slot, m)
                            }
                            sample(g)
                            for ((i, t) in each) fire(i, t, listOf(m, Null))
                        }
                    }
                    try {
                        openSocket(slot, g, url.toString(), headers, pin, job, messages, binary)
                    } finally {
                        // What came before it ended is still taken in.
                        messages.close()
                    }
                }
            } catch (e: java.io.IOException) {
                err = describeFailure(e, g)
                senders.remove(slot)
                // Closed as the page left too, so `when x.open` greets the next connection.
                status(false, err)
            }
            // A connection that held for a while starts the waits over; one that keeps failing waits up to a minute.
            wait = pauseBeforeRetry(began, wait)
        }
    }
}

private fun WidgetInstance.describeFailure(e: Throwable, g: Global.Source): String {
    val err = e.message ?: e.toString()
    if (!g.status) report("${g.name}: $err")
    return err
}

/** Waits before reconnecting and returns the next, doubled delay; a steady connection resets it. */
private suspend fun pauseBeforeRetry(began: Long, previous: Long): Long {
    val wait = if (System.currentTimeMillis() - began > WS_STEADY_MS) WS_RETRY_MS else previous
    delay(wait)
    return (wait * 2).coerceAtMost(WS_MAX_RETRY_MS)
}

private suspend fun WidgetInstance.openSocket(slot: Int, g: Global.Source, url: String, headers: Map<String, String>, pin: String?, job: kotlinx.coroutines.Job?, messages: WsInbox<Value?>, binary: java.util.concurrent.atomic.AtomicBoolean) {
    services.webSocket(
        url,
        headers,
        pin,
        opened = { send ->
            // A connection that opened just as the page left is already closing.
            if (job?.isActive != false) {
                senders[slot] = send
                messages.put(null, 0)
            }
        },
        onText = { text -> messages.put(if (g.json) Json.parseOrText(text) else Str(text), text.length) },
        onBinary = { if (binary.compareAndSet(false, true)) messages.put(null, 0) },
    )
}

/**
 * Runs the triggers. `every` ticks only while the page is live, like the
 * sources; `at`, `when` and `on` react whenever what they read changes.
 */
internal fun WidgetInstance.startTriggers(
    scope: CoroutineScope,
    active: () -> Boolean,
) {
    program.triggers.forEachIndexed { i, t ->
        // `on feed each` runs from feed's connection, for each message (see listen).
        if (t.each != null) return@forEachIndexed
        // `every frame` runs from the frame clock (see frame).
        if (t.kind == TriggerKind.FRAME) return@forEachIndexed
        jobs +=
            scope.launch {
                when (t.kind) {
                    TriggerKind.EVERY -> {
                        // At least a second, as the compiler means it to be: a NaN interval would spin the main thread.
                        val ms = (t.expr.const!!.num()!! * 1000).toLong().coerceAtLeast(1000)
                        while (isActive) {
                            snapshotFlow { active() }.first { it }
                            delay(ms)
                            if (active()) fire(i, t)
                        }
                    }
                    TriggerKind.AT ->
                        snapshotFlow { eval(t.expr, root, "at") }.collectLatest { v ->
                            val at = v.num()?.takeIf { it > 0 } ?: return@collectLatest
                            if (seen[i] == Num(at)) return@collectLatest
                            // In steps: the clock behind delay stops while the phone sleeps, so one long wait would end late.
                            while (true) {
                                val left = (at * 1000).toLong() - System.currentTimeMillis()
                                if (left <= 0) break
                                delay(left.coerceAtMost(30_000))
                            }
                            seen[i] = Num(at)
                            fire(i, t)
                        }
                    TriggerKind.WHEN ->
                        snapshotFlow { eval(t.expr, root, "when").truthy }.collect { now ->
                            val was = seen[i]?.truthy ?: false
                            seen[i] = bool(now)
                            if (now && !was) fire(i, t)
                        }
                    TriggerKind.FRAME -> Unit
                    TriggerKind.ON ->
                        snapshotFlow { eval(t.expr, root, "on") }.collect { v ->
                            // Null is "still loading": neither a change nor something to compare with.
                            if (v == Null) return@collect
                            val old = seen[i]
                            seen[i] = v
                            if (old != null && old != v) {
                                fire(i, t, listOf(v, old))
                            } else if (old == null && t.first) {
                                fire(i, t, listOf(v, Null))
                            }
                        }
                }
            }
    }
}

internal fun WidgetInstance.fire(
    i: Int,
    t: Trigger,
    values: List<Value> = emptyList(),
) {
    val each = t.each != null
    when ((if (each) eachRuns else triggerRuns).check(i, System.nanoTime() / 1_000_000)) {
        RunLimit.Verdict.RUN -> {}
        RunLimit.Verdict.JUST_HELD ->
            return report(
                if (each) {
                    "on … each ran over $MAX_EACH_RUNS times in a second; the messages past that were skipped"
                } else {
                    "${t.kind.word} ran over $MAX_TRIGGER_RUNS times in a second; does it change what it watches?"
                },
            )
        RunLimit.Verdict.HELD -> return
    }
    inTrigger = true
    // Only `on said.final`, marked so by the compiler, and only with the words this widget's dictation just heard.
    byDictation = t.dictation && (values.firstOrNull() as? Str)?.v?.let { it == services.heard(this) } == true
    try {
        t.action.run(root, values)
    } finally {
        inTrigger = false
        byDictation = false
    }
}

/**
 * Plays [src] (a URL, an asset or a guest file), or stops with "stop". A tile plays only when
 * tapped: a trigger plays only while the app or the widget's screen is showing, so nothing on
 * the home screen makes a sound on its own.
 */
internal fun WidgetInstance.sound(src: String) {
    val n = ++sounds
    if (src == "stop") return services.sound(this, null, null)
    if (inTrigger && !foreground()) return report("sound(...) in a trigger plays only while the app or screen is open")
    val scope = scope ?: return
    scope.launch {
        val (file, bytes) =
            withContext(Dispatchers.IO) {
                when {
                    src.startsWith("https://") -> services.remoteFile(src) to null
                    src.startsWith("asset:") -> null to program.asset(src.removePrefix("asset:"))
                    else -> services.guestFile(src)?.takeIf { it.isFile } to null
                }
            }
        if (n != sounds) return@launch
        if (file == null && bytes == null) return@launch report("sound '$src' couldn't be ${if (src.startsWith("https://")) "downloaded" else "found"}")
        services.sound(this@sound, file, bytes) { report("sound '$src' couldn't play: $it") }
    }
}

fun WidgetInstance.stop() {
    services.sound(this, null, null)
    jobs.forEach { it.cancel() }
    jobs.clear()
    terminals.values.forEach { it.close() }
    terminals.clear()
    browsers.values.forEach { it.close() }
    browsers.clear()
    // A change made during the write interval would otherwise be lost.
    if (persisted.isNotEmpty()) save(persisted.map { read(it) })
    if (secrets.isNotEmpty()) seal(secrets.map { read(it) })
}

/** Whether a source is fetching. Reads state, so it can be observed. */
fun WidgetInstance.fetching() = fetches > 0

/** Every source has a value; what a preview waits for. Reads state, so it can be observed. */
fun WidgetInstance.loaded() = program.globals.indices.all { program.globals[it] !is Global.Source || read(it) != Null || paused[it] == true }

/** Keeps values of sources and state across a reload of the same file, so saving doesn't flash "…". */
fun WidgetInstance.adopt(old: WidgetInstance) {
    program.globals.forEachIndexed { i, g ->
        if (g is Global.Source || g is Global.State || g is Global.Sampled) {
            val j = old.program.globals.indexOfFirst { it.name == g.name && it::class == g::class }
            // A secret only stays a secret, sent to the same servers; otherwise an edit could show it, or
            // a plain state set by owl-send could become one.
            val wasSecret = (old.program.globals.getOrNull(j) as? Global.State)?.secret == true
            val isSecret = (g as? Global.State)?.secret == true
            if ((wasSecret || isSecret) && (wasSecret != isSecret || old.program.secretHosts[g.name] != program.secretHosts[g.name])) return@forEachIndexed
            if (j < 0) return@forEachIndexed
            val v = old.read(j)
            // A ws(...) connects anew, so it's closed until then: `when x.open` greets the new connection too.
            val closed = (g as? Global.Source)?.takeIf { it.kind == "ws" && it.status }?.let { (v as? Obj)?.let { o -> Obj(o.fields + ("open" to FALSE)) } }
            write(i, closed ?: v)
        }
    }
    // What triggers last saw, so saving the file doesn't run a `when` again for a condition that was already true.
    program.triggers.forEachIndexed { i, t ->
        val o = old.program.triggers.getOrNull(i)
        if (o?.kind == t.kind) seen[i] = old.seen[i]
    }
}
