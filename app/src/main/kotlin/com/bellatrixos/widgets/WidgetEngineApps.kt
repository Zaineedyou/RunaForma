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
import com.bellatrixos.widgets.WidgetEngine.Companion.AGENT_PREFIX

internal fun WidgetEngine.agentWidgetFile(agent: Agent) = "$AGENT_PREFIX${agent.bin}.owl"

/** [agent]'s terminal tile is on the home screen. */
fun WidgetEngine.hasAgentWidget(agent: Agent) = specs.any { it.file.name == agentWidgetFile(agent) }

/** An agent's terminal tile, which [addAgentWidget] made. */
fun WidgetEngine.isAgentWidget(spec: WidgetSpec) = spec.file.name.startsWith(AGENT_PREFIX)

/** App files that compile and can run here, for the app drawer. */
fun WidgetEngine.apps(): List<WidgetSpec> = specs.filter { it.kind == OwlKind.App && it.program != null && !waitsForLinux(it) }

fun WidgetEngine.appStopped(name: String) {
    val n = (shownApps[name] ?: 0) - 1
    if (n > 0) shownApps[name] = n else shownApps.remove(name)
}

fun WidgetEngine.appStarted(name: String) {
    shownApps[name] = (shownApps[name] ?: 0) + 1
}

/** A running app with its spec, for its activity; null once it's removed or stops compiling. */
fun WidgetEngine.appInstance(name: String): Pair<WidgetSpec, WidgetInstance>? {
    val spec = specs.app(name) ?: return null
    return instances[name]?.takeIf { it.program.kind == OwlKind.App }?.let { spec to it }
}

/** [name] is a running app, which opens in its own task (OwlAppActivity). */
fun WidgetEngine.isApp(name: String) = instances[name]?.program?.kind == OwlKind.App
