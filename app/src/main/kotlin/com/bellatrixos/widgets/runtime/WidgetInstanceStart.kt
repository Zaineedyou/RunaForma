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
import com.bellatrixos.widgets.runtime.WidgetInstance.Companion.MIN_RERUN_MS
import com.bellatrixos.widgets.runtime.WidgetInstance.Companion.PUSHED_RETRY_MS
import com.bellatrixos.widgets.runtime.WidgetInstance.Companion.RETRY_MS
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

internal fun WidgetInstance.startTimersAndListeners(scope: CoroutineScope,
        active: () -> Boolean,) {
    this.scope = scope
    images.scope = scope
    fonts.scope = scope
    // A sound stops with the app's window or the screen it played in.
    jobs +=
        scope.launch {
            var shown = foreground()
            snapshotFlow { foreground() }.collect { now ->
                if (shown && !now) services.sound(this@startTimersAndListeners, null, null)
                shown = now
            }
        }
    if (secrets.isNotEmpty() && secretFile != null) {
        jobs +=
            scope.launch {
                snapshotFlow { secrets.map { read(it) } }.collect { values -> withContext(Dispatchers.IO) { seal(values) } }
            }
    }
    if (persisted.isNotEmpty() && savedFile != null) {
        // At most one write every few seconds, however fast the sources sample.
        jobs +=
            scope.launch {
                snapshotFlow { persisted.map { read(it) } }.conflate().collect { values ->
                    withContext(Dispatchers.IO) { save(values) }
                    delay(5000)
                }
            }
    }
    startTriggers(scope, active)
    program.globals.forEachIndexed { slot, g ->
        if (g !is Global.Source) return@forEachIndexed
        jobs +=
            scope.launch {
                // The command or URL a cmd or http source last ran, and when; whether it must run again now.
                var last: Value? = null
                var lastAt = 0L
                var lastWait = 0L
                var due = true
                while (isActive) {
                    snapshotFlow { active() }.first { it }
                    if (g.optional && !linux()) {
                        // Waits for Linux, without a value; the widget reads `linux` to say why.
                        write(slot, Null)
                        snapshotFlow { linux() }.first { it }
                        continue
                    }
                    val pushed =
                        when {
                            g.kind == "android.speech" -> services.speechUpdates(this@startTimersAndListeners)
                            g.kind.startsWith("android.") -> services.androidUpdates(g.kind.removePrefix("android."))
                            else -> null
                        }
                    if (pushed != null) {
                        // Listens while on screen, like a stream, instead of polling. A source that
                        // fails or closes on its own waits before subscribing again, not in a tight loop.
                        val ended =
                            untilPaused(active, g) {
                                pushed.collect { v ->
                                    write(slot, v)
                                    sample(g)
                                }
                            }
                        if (ended) delay(PUSHED_RETRY_MS)
                        continue
                    }
                    when (g.kind) {
                        "stream" -> {
                            val command = eval(g.arg!!, root, g.name)
                            if (command == Null) {
                                // Built from a value still loading: it waits for it, rather than running "null".
                                untilPaused(active, g) { snapshotFlow { eval(g.arg!!, root, g.name) }.first { it != Null } }
                                continue
                            }
                            // Off screen: stop listening (the process stops once nobody listens). A command built from
                            // state starts anew when it changes, as a cmd's runs again: it kept printing for the old value.
                            val current = if (g.arg!!.const == null) ({ active() && eval(g.arg!!, root, g.name) == command }) else active
                            val ended = untilPaused(current, g) { services.stream(command.toString()) { line -> set(slot, g, line) } }
                            if (ended) delay(5000) // the command exited: restart it, but not in a tight loop
                        }
                        "ws" -> untilPaused(active, g) { listen(slot, g) }
                        "file" ->
                            untilPaused(active, g) {
                                // A path built from state is watched anew when it changes.
                                snapshotFlow { eval(g.arg!!, root, g.name) }.collectLatest { path ->
                                    if (path != Null) services.fileUpdates(path.toString()).collect { text -> set(slot, g, text) }
                                }
                            }
                        else -> {
                            val seen = refreshes.value
                            val built = g.arg?.takeIf { it.const == null }
                            val arg = built?.let { eval(it, root, g.name) }
                            if (arg == Null) {
                                // A null command or URL pauses the source, keeping its value, until it's something again.
                                paused[slot] = true
                                untilPaused(active, g) { snapshotFlow { eval(built, root, g.name) }.first { it != Null } }
                                paused.remove(slot)
                                due = false
                                continue
                            }
                            // An interval of NaN ("NaN" is a number) would be 0: a % by zero for a clock, a busy loop otherwise.
                            val wait = (g.every * 1000).toLong().coerceAtLeast(100)
                            // Back to what it last ran, within the interval (a tab shown again): its value still holds.
                            if (due || arg != last || System.currentTimeMillis() >= lastAt + lastWait) {
                                last = arg
                                lastAt = System.currentTimeMillis()
                                // A failed fetch (offline, or a server's rate limit) is tried again in half a minute.
                                fetches++
                                val fetched =
                                    try {
                                        update(slot, g)
                                    } finally {
                                        fetches--
                                    }
                                lastWait = if (fetched) wait else minOf(wait, RETRY_MS)
                            }
                            // Clocks tick on the second (or minute) boundary so displays change in step;
                            // other intervals count from the start of the update, however long it took.
                            val target = if (g.kind == "clock") wait - System.currentTimeMillis() % wait else (lastAt + lastWait - System.currentTimeMillis()).coerceAtLeast(0)
                            // Sleeps until the interval is up, a refresh() wakes it early, or what it runs changes
                            // (a coin tapped, a tab opened): then it runs at once, not at the next interval.
                            val changed = built?.let { snapshotFlow { eval(it, root, g.name) }.filter { v -> v != arg }.map { false } } ?: emptyFlow()
                            due = withTimeoutOrNull(target) { merge(refreshes.filter { it != seen }.map { true }, changed).first() } ?: true
                            // A command built from something that changes all the time runs at most once a second.
                            if (built != null && !due) delay((lastAt + MIN_RERUN_MS - System.currentTimeMillis()).coerceAtLeast(0))
                        }
                    }
                }
            }
    }
}

/**
 * Runs the sources while [active] is true (home screen showing this page or
 * a neighbour); otherwise they wait without polling.
 */
fun WidgetInstance.start(
    scope: CoroutineScope,
    active: () -> Boolean,
) {
    startTimersAndListeners(scope, active)
}
