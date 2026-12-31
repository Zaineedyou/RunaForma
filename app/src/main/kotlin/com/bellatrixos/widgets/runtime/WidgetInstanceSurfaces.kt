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

fun WidgetInstance.terminal(
    node: Any,
    command: String?,
    fontSize: Double?,
): EmbeddedTerminal {
    terminals[node]?.let { if (it.command == command && it.fontSize == fontSize) return it else it.close() }
    return services.terminal(command, fontSize).also { terminals[node] = it }
}

fun WidgetInstance.browser(
    node: Any,
    url: String?,
    js: Boolean,
    zoom: Double,
): EmbeddedBrowser {
    browsers[node]?.let {
        if (it.url == url && it.js == js && it.zoom == zoom) return it
        it.close()
    }
    return services.browser(url, js, zoom).also { browsers[node] = it }
}

/** [term] is one of this widget's terminals. */
fun WidgetInstance.owns(term: EmbeddedTerminal?) = term != null && term in terminals.values

/** [b] is one of this widget's pages. */
fun WidgetInstance.owns(b: EmbeddedBrowser?) = b != null && b in browsers.values
