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

/** The style setting [tile]'s gapsIn, gapsOut or borderWidth reads: the widgets', but the extra keys' own gapsOut and borderWidth in a keybar. */
internal fun WidgetInstance.frameSetting(name: String): Setting.Number {
    val keybar = program.kind == OwlKind.Keybar
    return when (name) {
        "gapsIn" -> Style.GAPS_IN
        "gapsOut" -> if (keybar) Style.KEYBAR_GAPS_OUT else Style.GAPS_OUT
        else -> if (keybar) Style.KEYBAR_BORDER_WIDTH else Style.TILE_BORDER_WIDTH
    }
}

fun WidgetInstance.setScreenSides(
    left: Double,
    right: Double,
) {
    screenLeft.doubleValue = left
    screenRight.doubleValue = right
}

fun WidgetInstance.setScreenTop(dp: Double) {
    screenTop.doubleValue = dp
}

fun WidgetInstance.setScreenInset(dp: Double) {
    screenInset.doubleValue = dp
}

fun WidgetInstance.setScreen(
    widthDp: Double,
    heightDp: Double,
) {
    screenSize.value = listOf(widthDp, heightDp)
}

fun WidgetInstance.setTile(
    cols: Int?,
    rows: Int?,
    widthDp: Double?,
    heightDp: Double?,
) {
    val old = tileSize.value
    tileSize.value = listOf(cols?.toDouble() ?: old[0], rows?.toDouble() ?: old[1], widthDp ?: old[2], heightDp ?: old[3])
}
