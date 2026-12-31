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
import com.bellatrixos.widgets.runtime.WidgetInstance.Companion.MAX_FRAME_DT

/** `owl-send <file> set name=value`: sets a state from outside; returns what went wrong, or null. */
fun WidgetInstance.setState(
    name: String,
    value: Value,
): String? {
    val i = program.globals.indexOfFirst { it.name == name }
    if (i < 0 || program.globals[i] !is Global.State) {
        val states = program.globals.filterIsInstance<Global.State>().joinToString { it.name }
        return if (i < 0) "no state '$name' (states: ${states.ifEmpty { "none" }})" else "'$name' isn't a state, so it can't be set (states: ${states.ifEmpty { "none" }})"
    }
    // Only typed in on the phone, so a script can't swap in a token of its own.
    if ((program.globals[i] as Global.State).secret) return "'$name' is a secret, so it can't be set from outside"
    write(i, value)
    refresh()
    return null
}

/**
 * Runs the `every frame` triggers, from the frame clock as it draws a frame: [dt] is the seconds since the last
 * one, at most [MAX_FRAME_DT], so a widget coming back on screen doesn't move things by the whole time it was away.
 * As often as the frames come, at most the widget's fps:, so no run limit.
 */
fun WidgetInstance.frame(dt: Double) {
    if (!runsEachFrame) return
    val values = listOf(Num(dt.coerceIn(0.0, MAX_FRAME_DT)))
    inTrigger = true
    try {
        for (t in program.triggers) if (t.kind == TriggerKind.FRAME) t.action.run(root, values)
    } finally {
        inTrigger = false
    }
}
