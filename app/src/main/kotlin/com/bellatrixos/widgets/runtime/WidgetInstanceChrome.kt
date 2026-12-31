package com.bellatrixos.widgets.runtime

import android.graphics.Bitmap
import android.util.Log
import com.bellatrixos.upgrade.writeAtomically
import com.bellatrixos.widgets.lang.MAX_FPS
import com.bellatrixos.widgets.lang.PersistedValues
import com.bellatrixos.widgets.lang.TriggerKind
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.graphics.toArgb
import com.bellatrixos.linux.ShellResult
import com.bellatrixos.theme.Setting
import com.bellatrixos.theme.Style
import com.bellatrixos.ui.home.EmbeddedTerminal
import com.bellatrixos.ui.EmbeddedBrowser
import com.bellatrixos.ui.LauncherStyle
import com.bellatrixos.ui.Palette
import com.bellatrixos.widgets.HTTP_TOO_BIG
import com.bellatrixos.widgets.lang.Budget
import com.bellatrixos.widgets.lang.Env
import com.bellatrixos.widgets.lang.Ev
import com.bellatrixos.widgets.lang.Global
import com.bellatrixos.widgets.lang.Host
import com.bellatrixos.widgets.lang.KeyNames
import com.bellatrixos.widgets.lang.Json
import com.bellatrixos.widgets.lang.Lst
import com.bellatrixos.widgets.lang.MAX_TEXT
import com.bellatrixos.widgets.lang.Null
import com.bellatrixos.widgets.lang.Num
import com.bellatrixos.widgets.lang.OwlKind
import com.bellatrixos.widgets.lang.Obj
import com.bellatrixos.widgets.lang.TRUE
import com.bellatrixos.widgets.lang.FALSE
import com.bellatrixos.widgets.lang.Program
import com.bellatrixos.widgets.lang.ASKS
import com.bellatrixos.widgets.lang.SPEECH_ANYWHERE
import com.bellatrixos.widgets.lang.Sprite
import com.bellatrixos.widgets.lang.Str
import com.bellatrixos.widgets.lang.text
import com.bellatrixos.widgets.lang.urlEncode
import com.bellatrixos.widgets.lang.Value
import com.bellatrixos.widgets.lang.Trigger
import com.bellatrixos.widgets.lang.WidgetError
import com.bellatrixos.widgets.lang.bool
import com.bellatrixos.widgets.lang.num
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.isActive
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import java.io.File
import com.bellatrixos.widgets.lang.textOrNull
import com.bellatrixos.widgets.lang.textFields

/** Whether a face or an app keeps the status bar over it now: its `statusBar`, true unless it says otherwise. */
fun WidgetInstance.showsStatusBar() = program.statusBar?.let { eval(it, root, "statusBar").truthy } ?: true

/**
 * How many frames a second the `time` animation gets now: its `fps`, kept from 1 to [MAX_FPS], else [MAX_FPS]. A
 * `time` in it doesn't count as a read, or a clock nothing else reads would never stop.
 */
fun WidgetInstance.frameRate(): Double {
    val ev = program.fps ?: return MAX_FPS.toDouble()
    val read = timeRead
    val n = (eval(ev, root, "fps") as? Num)?.v
    timeRead = read
    return if (n == null || n.isNaN()) MAX_FPS.toDouble() else n.coerceIn(1.0, MAX_FPS.toDouble())
}

/** Whether a widget or a face holds the home screen still now: its `lock`, false unless it says otherwise. */
fun WidgetInstance.holdsHome() = program.lock?.let { eval(it, root, "lock").truthy } == true

/** Whether an app's Back goes up a level inside it now, because its `back` holds. */
fun WidgetInstance.canGoUp() = program.back?.let { eval(it, root, "back").truthy } == true

/** Runs an app's onBack while its `back` holds; false when Back should leave the app instead. */
fun WidgetInstance.goUp(): Boolean {
    if (!canGoUp()) return false
    program.onBack?.run(root, emptyList())
    return true
}

/** What a panel's `enter` says Enter does now; null without one, "" for nothing to say. */
fun WidgetInstance.enterHint(): String? = program.enter?.let { eval(it, root, "enter").text() }

/** How much the backdrop behind a panel covers home, from its `opacity`: near-opaque without one, as home's widgets showing through make a drawer's icons hard to read. */
fun WidgetInstance.panelOpacity(): Float = program.opacity?.let { eval(it, root, "opacity").num()?.toFloat()?.coerceIn(0f, 1f) } ?: 0.97f

/** Runs a panel's onSubmit with [text] as `value`; false when it has none, and Enter does what the bar does. */
fun WidgetInstance.submit(text: String): Boolean {
    val action = program.onSubmit ?: return false
    action.run(root, listOf(Str(text)))
    return true
}

/** Runs a panel's onKey with [key] (up, down, tab, shift-tab) as `value`; false when it has none, and the bar moves its own highlight. */
fun WidgetInstance.onKey(key: String): Boolean {
    val action = program.onKey ?: return false
    action.run(root, listOf(Str(key)))
    return true
}

/** `owl-send <file> refresh`. */
fun WidgetInstance.refreshNow() = refresh()
