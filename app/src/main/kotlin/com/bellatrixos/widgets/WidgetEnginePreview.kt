package com.bellatrixos.widgets

import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration
import android.os.FileObserver
import android.util.Log
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.bellatrixos.BuildConfig
import com.bellatrixos.R
import com.bellatrixos.Runtime
import com.bellatrixos.linux.Agent
import com.bellatrixos.linux.Distro
import com.bellatrixos.linux.Proot
import com.bellatrixos.linux.runJob
import com.bellatrixos.storage.LauncherData
import com.bellatrixos.system.AppLanguage
import com.bellatrixos.theme.Style
import com.bellatrixos.theme.StyleStore
import com.bellatrixos.ui.LauncherStyle
import com.bellatrixos.ui.Palette
import com.bellatrixos.ui.nativeui.NativeScript
import com.bellatrixos.ui.nativeui.NativeUiSpec
import com.bellatrixos.upgrade.Managed
import com.bellatrixos.upgrade.Policy
import com.bellatrixos.upgrade.writeAtomically
import com.bellatrixos.widgets.WidgetEngine.Companion.BAR_FILES
import com.bellatrixos.widgets.WidgetEngine.Companion.HOME_BAR
import com.bellatrixos.widgets.WidgetEngine.Companion.SCREEN_SETTLE_MS
import com.bellatrixos.widgets.WidgetEngine.Companion.SCREEN_STATE
import com.bellatrixos.widgets.WidgetEngine.Companion.TASKBAR_BAR
import com.bellatrixos.widgets.lang.CompileError
import com.bellatrixos.widgets.lang.Compiler
import com.bellatrixos.widgets.lang.Json
import com.bellatrixos.widgets.lang.OwlKind
import com.bellatrixos.widgets.lang.Program
import com.bellatrixos.widgets.lang.Source
import com.bellatrixos.widgets.lang.phoneLanguage
import com.bellatrixos.widgets.lang.sha256Hex
import com.bellatrixos.widgets.runtime.WidgetInstance
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import com.bellatrixos.widgets.runtime.loaded
import com.bellatrixos.widgets.runtime.setState

/**
 * Renders [name]'s tile to .preview/<file>.png once its sources have
 * loaded, at its size on the home screen, and notes it in its check file.
 */
internal suspend fun WidgetEngine.preview(name: String) {
    queued.remove(name)
    val spec = specs.firstOrNull { it.file.name == name } ?: return
    val program = spec.program ?: return
    val hash = hashes[name] ?: return
    val skip =
        when {
            program.terminal -> "Terminal tiles aren't previewed"
            program.browser -> "Browser tiles aren't previewed"
            waitsForLinux(spec) -> "it needs Linux, which isn't installed"
            !missing[name].isNullOrEmpty() -> "it needs ${missing[name]!!.joinToString(" ")}; install with ${Distro.active.installHint}"
            instance(spec) == null -> "it isn't running"
            else -> null
        }
    if (skip != null) {
        writeCheck(spec.file, hash, "ok", "preview-skipped $hash $skip")
        return
    }
    val inst = instance(spec)!!
    if (program.kind == OwlKind.App || program.kind == OwlKind.Panel || program.kind == OwlKind.Keybar) return previewView(spec, inst, hash)
    val cells = tileCells(spec)
    val (w, h) = if (spec.isFace) layout.pagePx(context.resources.displayMetrics) else layout.tilePx(cells, context.resources.displayMetrics)
    previewing += name
    val loaded = loadedOf(inst)
    var screen: String? = null
    val ok =
        try {
            previews.render(spec, inst, shownCells(cells), w, h, File(previewDir, "$name.png"), loaded).also {
                // The screen { } as it opens over home, at the phone's size.
                if (it && program.screen != null) {
                    val (pw, ph) = screenPreviewSize(spec)
                    if (previews.renderScreen(spec, inst, pw, ph, File(previewDir, "$name.screen.png"), loaded)) {
                        screen = "screen $hash ${pw}x$ph"
                    }
                }
            }
        } finally {
            previewing.remove(name)
        }
    // The file may have changed while this rendered; its own preview follows.
    if (hashes[name] != hash) return
    val line = if (ok) shownCells(cells).let { (c, r) -> "preview $hash ${c}x$r ${w}x$h" } else "preview-skipped $hash rendering failed"
    // Where home put the tile, which the file's size: only decides the first time.
    val home = if (spec.isFace) null else layout.cell(name)?.let { "home $hash ${it.x} ${it.y} ${it.w} ${it.h}" }
    writeCheck(spec.file, hash, "ok", listOfNotNull(line, screen, home).joinToString("\n"))
}

/** The tile's cells as it's laid out on home, else as the file sizes it; a face's are the whole grid. */
internal fun WidgetEngine.tileCells(spec: WidgetSpec) = (if (spec.isFace) layout.grid ?: (layout.columns to 12) else null) ?: layout.cell(spec.file.name)?.let { it.w to it.h } ?: spec.size?.let { (w, h) -> w.coerceIn(1, layout.columns) to h.coerceAtLeast(1) } ?: (3 to 3)

/**
 * The size `owl-check` should use for a screen preview. The two surface files are not full swipe
 * panels: `home.owl` fills the desktop area above the native taskbar and `taskbar.owl` fills that
 * taskbar, so their PNGs show the size they actually render at on the phone.
 */
internal fun WidgetEngine.screenPreviewSize(spec: WidgetSpec): Pair<Int, Int> {
    val res = context.resources
    val dm = res.displayMetrics
    return when (spec.file.name) {
        HOME_BAR -> {
            val bar = res.getDimensionPixelSize(R.dimen.taskbar_height)
            val bottom = res.getDimensionPixelSize(R.dimen.taskbar_margin_bottom)
            dm.widthPixels to (dm.heightPixels - bar - bottom).coerceAtLeast(1)
        }
        TASKBAR_BAR -> {
            val side = res.getDimensionPixelSize(R.dimen.taskbar_margin_horizontal)
            val bar = res.getDimensionPixelSize(R.dimen.taskbar_height)
            (dm.widthPixels - 2 * side).coerceAtLeast(1) to bar
        }
        else -> dm.widthPixels to dm.heightPixels
    }
}

/**
 * [cells] as home shows them, for `cols` and `rows`: on its side in landscape, like the tile on home. The preview
 * shares the tile's instance, so drawing it with the file's cells would put them in the tile on home too.
 */
internal fun WidgetEngine.shownCells(cells: Pair<Int, Int>) = if (layout.turned) cells.second to cells.first else cells

/** Waits until every source of [inst] has a value; what a preview draws after. */
internal fun WidgetEngine.loadedOf(inst: WidgetInstance): suspend () -> Unit = { snapshotFlow { inst.loaded() }.first { it } }

/** An app has no tile: its view is drawn at the phone's size, as it opens, and noted as its screen. */
internal suspend fun WidgetEngine.previewView(
    spec: WidgetSpec,
    inst: WidgetInstance,
    hash: String,
) {
    val name = spec.file.name
    val (pw, ph) = screenPreviewSize(spec)
    previewing += name
    val ok =
        try {
            previews.renderScreen(spec, inst, pw, ph, File(previewDir, "$name.screen.png"), loadedOf(inst))
        } finally {
            previewing.remove(name)
        }
    if (hashes[name] != hash) return
    val tile =
        "preview-skipped $hash " +
            when (spec.kind) {
                OwlKind.Panel -> "a panel has no tile"
                OwlKind.Keybar -> "the terminal key bar has no tile"
                else -> "an app has no tile"
            }
    writeCheck(spec.file, hash, "ok", if (ok) "$tile\nscreen $hash ${pw}x$ph" else "$tile; rendering its screen failed")
}

/**
 * Debug builds, for the widget store's per-theme previews (scripts/store-previews.sh): once
 * [name]'s sources have loaded, renders its tile in every bundled RunaForma theme to
 * .preview/themes/<theme>/<file>.png (an app: its view at the phone's size), then writes .preview/themes/<file>.done. Asked for by
 * writing .check/<file>.themes. The whole launcher takes each theme's colors while it runs.
 *
 * An app can be shown on several [screens], one per line of the .themes file: the states to set before it's drawn,
 * as `view = "watch"; openId = ""`, in order; `wait = 60` pauses that many seconds there. Each starts from the screen
 * before it. The first is <file>.png, the rest <file>.<n>.png.
 */
internal suspend fun WidgetEngine.previewThemes(
    name: String,
    screens: List<String> = emptyList(),
) {
    val spec = specs.firstOrNull { it.file.name == name } ?: return
    val inst = instance(spec) ?: return
    val cells = tileCells(spec)
    val (w, h) = if (spec.isFace) layout.pagePx(context.resources.displayMetrics) else layout.tilePx(cells, context.resources.displayMetrics)
    val themes = withContext(Dispatchers.IO) { runtime.themes.bundled }
    val before = Palette.current
    val dir = File(previewDir, "themes")
    previewing += name
    try {
        val loaded = loadedOf(inst)
        withTimeoutOrNull(30_000) { loaded() }
        val (pw, ph) = screenPreviewSize(spec)
        for ((n, screen) in screens.ifEmpty { listOf("") }.withIndex()) {
            for ((state, value) in assignments(screen)) {
                // wait = <seconds> pauses first, for an API that limits calls a minute.
                if (state == "wait") {
                    delay((value.toDoubleOrNull() ?: 0.0).coerceIn(0.0, 300.0).times(1000).toLong())
                    continue
                }
                inst.setState(state, Json.parseOrText(value))?.let { Log.w("widgets", "preview screen ${n + 1} of $name: $it") }
            }
            // What the new screen fetches starts now; give it time before the first theme is drawn.
            if (screen.isNotEmpty()) {
                delay(SCREEN_SETTLE_MS)
                withTimeoutOrNull(30_000) { loaded() }
            }
            // Waited for once a screen: a source that never loads would otherwise hold up every theme.
            val ready: suspend () -> Unit = {}
            for (theme in themes) {
                Palette.apply(theme.colors)
                val out = File(dir, "${theme.name}/$name${if (n > 0) ".${n + 1}" else ""}.png")
                if (spec.kind == OwlKind.App || spec.kind == OwlKind.Panel || spec.kind == OwlKind.Keybar) {
                    previews.renderScreen(spec, inst, pw, ph, out, ready)
                } else {
                    previews.render(spec, inst, shownCells(cells), w, h, out, ready)
                }
            }
        }
    } finally {
        Palette.restore(before)
        previewing.remove(name)
    }
    withContext(Dispatchers.IO) { File(dir, "$name.done").writeText("${cells.first}x${cells.second} ${w}x$h\n") }
}

/** A preview screen's `name = value; name = value` pairs; a value is JSON (a quoted string, a number, true) or plain text. */
internal fun WidgetEngine.assignments(screen: String) = SCREEN_STATE.findAll(screen).map { it.groupValues[1] to it.groupValues[2].trim() }.toList()

internal fun WidgetEngine.isLive(spec: WidgetSpec): Boolean {
    if (!missing[spec.file.name].isNullOrEmpty()) return false
    // A preview needs real values, even while the home screen is hidden behind the agent's terminal.
    if (spec.file.name in previewing) return true
    // An app in its own task: live while that's showing, whatever home does.
    if ((shownApps[spec.file.name] ?: 0) > 0) return true
    // Over a Linux window too, while home is hidden.
    if (spec.kind == OwlKind.Keybar) return keybarShown > 0
    if (!visible) return false
    // Declarative surfaces live for as long as home shows: they ARE drawn on home, not a page or a swipe panel.
    if (spec.file.name in BAR_FILES) return true
    // Its screen is open: it's on screen wherever the pages are.
    if (spec.file.name == openScreen) return true
    if (spec.kind == OwlKind.Panel) return spec.file.name in shownPanels || spec.file.name in gesturePanels()
    // Apps have no page to be near.
    if (!onHome(spec)) return false
    val pages = pages
    val here = pages.indexOf(activePage)
    val there = pages.indexOf(spec.page)
    return here < 0 || there < 0 || kotlin.math.abs(here - there) <= 1
}
