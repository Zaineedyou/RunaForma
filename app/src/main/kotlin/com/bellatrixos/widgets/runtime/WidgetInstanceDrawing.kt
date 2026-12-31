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
import com.bellatrixos.widgets.runtime.WidgetInstance.Companion.WARMUP_DRAWS
import com.bellatrixos.widgets.runtime.WidgetInstance.Companion.SLOW_DRAW_NANOS
import com.bellatrixos.widgets.runtime.WidgetInstance.Companion.MAX_SPRITES

/**
 * An app that asks for the top rate keeps it however long it draws: it has the screen to itself while it's used, and a
 * game at half rate lags behind the finger. Widgets, faces and panels on home keep the governor, which holds the home
 * screen smooth and the battery spared.
 */
internal fun WidgetInstance.keepsFullRate() = program.kind == OwlKind.App && program.fps != null && frameRate() >= MAX_FPS

internal fun WidgetInstance.refresh() = refreshes.update { it + 1 }

/** See [WidgetImages.image]. */
fun WidgetInstance.image(src: String): WidgetImage? = images.image(src)

/** An Image node showing [src] came on screen, or left it ([on] false); see [WidgetImages.show]. */
fun WidgetInstance.imageShown(
    src: String,
    on: Boolean,
) = if (on) images.show(src) else images.hide(src)

/** See [WidgetFonts.font]. */
fun WidgetInstance.font(src: String): androidx.compose.ui.text.font.FontFamily? = fonts.font(src)

fun WidgetInstance.recordDraw(nanos: Long) {
    val frame = nanos + tickNanos
    tickNanos = 0
    ticked = false
    if (draws < WARMUP_DRAWS) {
        draws++
        return
    }
    drawAverage = drawAverage * 0.9 + frame * 0.1
    if (!slow && drawAverage > SLOW_DRAW_NANOS && !keepsFullRate()) {
        slow = true
        // Once: a widget that hovers around the budget would otherwise report every time it crosses it.
        if (!reportedSlow) report("drawing takes %.1f ms per frame; animating at half rate".format(drawAverage / 1e6))
        reportedSlow = true
    } else if (slow && (drawAverage < SLOW_DRAW_NANOS / 2 || keepsFullRate())) {
        slow = false
    }
}

fun WidgetInstance.sprite(rows: Value): Sprite {
    sprites[rows]?.let { return it }
    // Art built anew each frame would otherwise pile up.
    if (sprites.size >= MAX_SPRITES) sprites.clear()
    return Sprite.parse(rows).also { sprites[rows] = it }
}
