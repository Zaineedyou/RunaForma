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

/** Runs [g] and writes its value; false when an http fetch failed, so it's tried again soon. */
internal suspend fun WidgetInstance.update(
    slot: Int,
    g: Global.Source,
): Boolean {
    var fetched = true
    val value: Value =
        when (g.kind) {
            "clock" -> Num(Math.floor(System.currentTimeMillis() / 1000.0))
            "cmd", "http" -> {
                val target = eval(g.arg!!, root, g.name).toString()
                try {
                    val r =
                        if (g.kind == "http") {
                            val headers = g.headers?.let { eval(it, root, g.name) }.textFields()
                            val pin = g.pin?.let { eval(it, root, g.name) }.textOrNull()
                            services.http(target, headers, g.timeout, pin = pin)
                        } else {
                            services.cmd(target, g.timeout)
                        }
                    // Up to a megabyte of JSON: parsed off the main thread.
                    val out = if (g.json) withContext(Dispatchers.Default) { Json.parseOrText(r.out) } else Str(r.out)
                    // A response too big now is as big in 30 seconds.
                    fetched = g.kind != "http" || ok(g, r) || r.err == HTTP_TOO_BIG
                    if (g.status) {
                        Obj(mapOf("out" to out, "err" to Str(r.err), "code" to Num(r.code.toDouble()), "ok" to bool(ok(g, r))))
                    } else {
                        reportFailure(g, r)
                        out
                    }
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    report("${g.name}: ${e.message}")
                    return g.kind != "http"
                }
            }
            else ->
                try {
                    services.android(g.kind.removePrefix("android."))
                } catch (e: RuntimeException) {
                    report("${g.name}: ${e.message ?: e}")
                    return true
                }
        }
    write(slot, value)
    sample(g)
    return fetched
}

/**
 * A timeout, or a non-zero exit that printed to stderr. A quiet non-zero
 * exit is normal (grep finding nothing, xbps-install -un with no updates).
 */
internal fun WidgetInstance.ok(
    g: Global.Source,
    r: ShellResult,
) = if (g.kind == "http") r.code in 200..299 else r.code == 0

internal fun WidgetInstance.reportFailure(
    g: Global.Source,
    r: ShellResult,
) {
    when {
        g.kind == "http" -> if (!ok(g, r)) report("${g.name}: ${httpFailure(r)}")
        r.timedOut -> report("${g.name}: timed out after ${g.timeout}s; add `timeout 30s` to the source if it needs longer")
        r.code != 0 && r.err.isNotBlank() -> report("${g.name}: ${commandFailure(r)}")
    }
}

internal fun WidgetInstance.set(
    slot: Int,
    g: Global.Source,
    line: String,
) {
    write(slot, if (g.json) Json.parseOrText(line) else Str(line))
    sample(g)
}

/** history()/prev() lets take a sample whenever any source changes. */
internal fun WidgetInstance.sample(g: Global.Source) {
    updates.intValue++
    images.recheck(g.kind)
    program.globals.forEachIndexed { i, g ->
        if (g !is Global.Sampled) return@forEachIndexed
        val v = eval(g.of, root, g.name)
        if (v == Null) return@forEachIndexed
        if (g.prev) {
            val last = lastSample[i]
            if (last != v) {
                write(i, last ?: Null)
                lastSample[i] = v
            }
        } else {
            val list = (read(i) as? Lst)?.items.orEmpty()
            write(i, Lst((list + v).takeLast(g.keep)))
        }
    }
}
