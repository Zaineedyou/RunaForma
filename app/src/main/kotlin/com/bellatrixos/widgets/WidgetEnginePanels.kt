package com.bellatrixos.widgets

import com.bellatrixos.widgets.lang.sha256Hex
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
import com.bellatrixos.system.AppLanguage
import com.bellatrixos.BuildConfig
import com.bellatrixos.R
import com.bellatrixos.storage.LauncherData
import com.bellatrixos.Runtime
import com.bellatrixos.linux.Agent
import com.bellatrixos.linux.Proot
import com.bellatrixos.linux.Distro
import com.bellatrixos.linux.runJob
import com.bellatrixos.ui.Palette
import com.bellatrixos.theme.Style
import com.bellatrixos.theme.StyleStore
import com.bellatrixos.ui.nativeui.NativeScript
import com.bellatrixos.ui.nativeui.NativeUiSpec
import com.bellatrixos.ui.LauncherStyle
import com.bellatrixos.upgrade.Managed
import com.bellatrixos.upgrade.Policy
import com.bellatrixos.upgrade.writeAtomically
import com.bellatrixos.widgets.lang.CompileError
import com.bellatrixos.widgets.lang.Compiler
import com.bellatrixos.widgets.lang.Json
import com.bellatrixos.widgets.lang.OwlKind
import com.bellatrixos.widgets.lang.Program
import com.bellatrixos.widgets.lang.Source
import com.bellatrixos.widgets.lang.phoneLanguage
import com.bellatrixos.widgets.runtime.WidgetInstance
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
import java.io.File
import com.bellatrixos.widgets.WidgetEngine.Companion.DRAWER
import com.bellatrixos.widgets.WidgetEngine.Companion.STOCK_DRAWER
import com.bellatrixos.widgets.WidgetEngine.Companion.KEYBAR
import com.bellatrixos.widgets.WidgetEngine.Companion.STOCK_KEYBAR
import com.bellatrixos.widgets.WidgetEngine.Companion.HOME_BAR
import com.bellatrixos.widgets.WidgetEngine.Companion.TASKBAR_BAR

/** The running widget whose screen is open, with its spec (for the title fallback). */
fun WidgetEngine.screenInstance(): Pair<WidgetSpec, WidgetInstance>? {
    val name = openScreen ?: return null
    val spec = specs.firstOrNull { it.file.name == name } ?: return null
    return instance(spec)?.takeIf { it.program.screen != null }?.let { spec to it }
}

/** On a home page: a widget's tile, or a face; not an app, a panel or the extra keys. */
fun WidgetEngine.onHome(spec: WidgetSpec) = spec.kind == OwlKind.Widget || spec.kind == OwlKind.Face

fun WidgetEngine.keybarShown(shown: Boolean) {
    keybarShown += if (shown) 1 else -1
}

/**
 * The extra keys over the soft keyboard: keybar.owl, else the stock ones, so keys that are gone or broken never leave a
 * terminal without esc or the arrows. Null until one runs.
 */
fun WidgetEngine.keybarInstance(): WidgetInstance? =
    // Through specs, which are snapshot state, so the keys on screen follow a reload.
    listOf(KEYBAR, STOCK_KEYBAR).firstNotNullOfOrNull { name -> specs.firstOrNull { it.file.name == name && it.kind == OwlKind.Keybar }?.let(::instance) }

/** The panels gestures open: kept live while home shows, so one is ready the moment a swipe starts. */
internal fun WidgetEngine.gesturePanels() = setOfNotNull(drawerPanel(), LauncherStyle.style[Style.SWIPE_DOWN])

/** The running panel [name] with its spec, for home to show; null if it's gone, doesn't compile or can't run here. */
fun WidgetEngine.panelInstance(name: String): Pair<WidgetSpec, WidgetInstance>? {
    // Surfaces belong over the native home/taskbar views, never in a swipe panel, even if style.toml names one by hand.
    if (name in BAR_FILES) return null
    val spec = specs.firstOrNull { it.file.name == name && it.kind == OwlKind.Panel } ?: return null
    if (waitsForLinux(spec)) return null
    return instances[name]?.takeIf { it.program.kind == OwlKind.Panel }?.let { spec to it }
}

/**
 * The panel the drawer shows above the prompt bar: the one picked for swiping up, else drawer.owl, else the stock
 * drawer, so a drawer that's gone or broken never leaves the apps out of reach. Null until one runs.
 */
fun WidgetEngine.drawerPanel(): String? = listOf(LauncherStyle.style[Style.SWIPE_UP], DRAWER, STOCK_DRAWER).firstOrNull { panelInstance(it) != null }

/**
 * A declarative surface file: a panel-kind OWL file drawn over a native RunaForma view rather than swiped open.
 * [HOME_BAR] fills the home area above the taskbar; [TASKBAR_BAR] fills the taskbar itself. Both use
 * Flex/Box/Anchor layout (owl 24), so they can tint or cover the native look without a second launcher screen
 * or a second engine.
 */
fun WidgetEngine.barInstance(name: String): WidgetInstance? {
    val spec = specs.firstOrNull { it.file.name == name && it.kind == OwlKind.Panel } ?: return null
    if (waitsForLinux(spec)) return null
    return instances[name]?.takeIf { it.program.kind == OwlKind.Panel }
}

/**
 * Panel files, which gesture settings offer for swiping up and down; ones that don't compile too, to say so.
 * The stock drawer and the two declarative surface files aren't swipe panels: [HOME_BAR] and [TASKBAR_BAR]
 * draw over RunaForma's own home and taskbar, so offering them as a gesture target would open them as a
 * separate full screen.
 */
fun WidgetEngine.panels(): List<WidgetSpec> = specs.filter { spec ->
    spec.kind == OwlKind.Panel && spec.file.name !in setOf(STOCK_DRAWER, HOME_BAR, TASKBAR_BAR)
}
