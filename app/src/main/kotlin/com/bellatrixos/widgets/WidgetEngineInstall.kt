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
import com.bellatrixos.widgets.WidgetEngine.Install
import com.bellatrixos.widgets.runtime.stop

/** Agents look for AGENTS.md / CLAUDE.md in the guest home; these point them at the widget docs. */
fun WidgetEngine.guestManaged(): List<Managed> = WidgetEngine.guestManaged(context, proot)

/**
 * The widget docs, examples and default widgets. Defaults are the user's
 * once edited or removed; the docs always match this app's language, as
 * reference for agents. Examples aren't loaded until moved up into [dir].
 */
fun WidgetEngine.managed(): List<Managed> {
    fun asset(
        path: String,
        target: File,
        policy: Policy,
    ) = Managed.asset(context, path, target, policy)

    val assets = context.assets
    return buildList {
        add(asset("widgets/README.md", File(dir, "README.md"), Policy.Owned))
        for (name in assets.list("widgets/docs").orEmpty()) add(asset("widgets/docs/$name", File(dir, "docs/$name"), Policy.Owned))
        for (name in assets.list("widgets/examples").orEmpty()) add(asset("widgets/examples/$name", File(dir, "examples/$name"), Policy.Seeded))
        for (name in assets.list("widgets").orEmpty().filter { it.endsWith(".owl") }) add(asset("widgets/$name", File(dir, name), Policy.Seeded))
        // The Flex/Box/Anchor examples on RunaForma's native bar, there from the first install so they can be tested.
        add(Managed.text(File(dir, HOME_BAR), Policy.Seeded) { OwlBars.homeTemplate })
        add(Managed.text(File(dir, TASKBAR_BAR), Policy.Seeded) { OwlBars.taskbarTemplate })
        // Always as this launcher ships them, whatever became of drawer.owl and keybar.owl.
        add(asset("widgets/$DRAWER", File(dir, STOCK_DRAWER), Policy.Owned))
        add(asset("widgets/$KEYBAR", File(dir, STOCK_KEYBAR), Policy.Owned))
    }
}

/** Installs a widget's missing packages the way the bootstrap does: a full sync, so no partial upgrades. */
fun WidgetEngine.installDependencies(spec: WidgetSpec) {
    val name = spec.file.name
    val packages = missing[name].orEmpty()
    if (packages.isEmpty() || installs[name] == Install.Running) return
    installs[name] = Install.Running
    scope.launch {
        val (ok, tail) = runtime.packages.lock.withLock { withContext(Dispatchers.IO) { proot.runJob(Distro.active.installCommand(packages)) } }
        if (ok) installs.remove(name) else installs[name] = Install.Failed(tail.toString())
        // Other widgets may have been waiting on the same packages.
        checkDependencies(specs.toList())
    }
}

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

/**
 * Takes a widget off the home screen, or an app out of the drawer (and its icon off home). Its file moves to
 * .removed/ rather than being deleted: it may be an agent's work, and this is easy to undo by hand.
 */
fun WidgetEngine.removeWidget(spec: WidgetSpec) {
    val trash = File(dir, ".removed").apply { mkdirs() }
    spec.file.renameTo(File(trash, spec.file.name))
    instances.remove(spec.file.name)?.stop()
    if (openScreen == spec.file.name) openScreen = null
    shortcuts.removeOwl(spec)
    specs.remove(spec)
    forget(spec.file.name)
}

fun WidgetEngine.installDependenciesWhenLoaded(fileName: String) {
    autoInstall += fileName
}
