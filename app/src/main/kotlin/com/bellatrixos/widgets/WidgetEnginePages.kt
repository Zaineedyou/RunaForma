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
import com.bellatrixos.widgets.WidgetEngine.Companion.AGENT_PREFIX
import com.bellatrixos.widgets.WidgetEngine.Companion.STOCK_DRAWER
import com.bellatrixos.widgets.WidgetEngine.Companion.STOCK_KEYBAR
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

internal fun WidgetEngine.seedUnfoldedScreen() {
    val main = itemsByPageOn(Screen.MAIN).values.flatten()
    val minWidth = main.associate { it.key to it.minSize.first }
    val seed =
        seedUnfolded(
            main.map { Triple(it.key, it.page, layout.cell(it.key, Screen.MAIN)) },
            layout.columnsOf(Screen.MAIN),
            layout.columnsOf(Screen.UNFOLDED),
        ) { minWidth[it] ?: 1 }
    layout.seed(Screen.UNFOLDED, seed)
}

/** Every widget onto the page the layout has for it on the screen shown, else its file's. */
internal fun WidgetEngine.repage() {
    for (i in specs.indices) {
        val spec = specs[i]
        val page = layout.pageOn(spec.file.name, spec.page)
        if (spec.page != page) specs[i] = spec.onPage(page)
    }
}

internal fun WidgetEngine.agentWidgetFile(agent: Agent) = "$AGENT_PREFIX${agent.bin}.owl"

/** A widget file that's gone takes its place, page and saved values along, so a new file of that name starts fresh. */
internal fun WidgetEngine.forget(fileName: String) {
    layout.remove(fileName)
    File(stateDir, "$fileName.json").delete()
    File(stateDir, "$fileName.secret").delete()
    hashes.remove(fileName)
    File(checkDir, "$fileName.txt").delete()
    File(previewDir, "$fileName.png").delete()
    File(previewDir, "$fileName.screen.png").delete()
}

internal fun WidgetEngine.widgetFiles() = dir.listFiles { f -> (!f.name.startsWith(".") || f.name == STOCK_DRAWER || f.name == STOCK_KEYBAR) && f.extension == "owl" }.orEmpty().sortedBy { it.name }
