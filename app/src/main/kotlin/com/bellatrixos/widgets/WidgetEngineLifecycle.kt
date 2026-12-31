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
import com.bellatrixos.widgets.WidgetEngine.Companion.STOCK_DRAWER
import com.bellatrixos.widgets.WidgetEngine.Companion.STOCK_KEYBAR

internal fun WidgetEngine.widgetFiles() = dir.listFiles { f -> (!f.name.startsWith(".") || f.name == STOCK_DRAWER || f.name == STOCK_KEYBAR) && f.extension == "owl" }.orEmpty().sortedBy { it.name }

fun WidgetEngine.start() {
    scope.launch {
        withContext(Dispatchers.IO) {
            dir.mkdirs()
            checkDir.mkdirs()
            // Requests from before this start have been given up on: owl-send waits a few seconds at most.
            // The guest can write here: a link in the inbox's place must not take what it points to with it.
            runCatching { LauncherData.deleteTree(inboxDir) }
            inboxDir.mkdirs()
            markets.forEach { it.load() }
        }
        // owl-check asks for a preview the launcher hasn't made yet by writing the file's hash to <file>.want.
        checkObserver =
            object : FileObserver(checkDir, CLOSE_WRITE or MOVED_TO) {
                override fun onEvent(
                    event: Int,
                    path: String?,
                ) {
                    if (path != null && path.endsWith(".themes") && BuildConfig.DEBUG) {
                        val file = File(checkDir, path)
                        val screens = runCatching { file.readLines() }.getOrDefault(emptyList()).map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() }
                        file.delete()
                        scope.launch { previewThemes(path.removeSuffix(".themes"), screens) }
                        return
                    }
                    if (path == null || !path.endsWith(".want")) return
                    val want = File(checkDir, path)
                    val hash = runCatching { want.readText().trim() }.getOrNull()
                    want.delete()
                    val name = path.removeSuffix(".want")
                    scope.launch { if (hash != null && hashes[name] == hash) requestPreview(name) }
                }
            }.also { it.startWatching() }
        launch { for (name in previewQueue) preview(name) }
        inboxObserver =
            object : FileObserver(inboxDir, CLOSE_WRITE or MOVED_TO) {
                override fun onEvent(
                    event: Int,
                    path: String?,
                ) {
                    if (path != null && path.endsWith(".req")) scope.launch { receive(path.removeSuffix(".req")) }
                }
            }.also { it.startWatching() }
        observer =
            object : FileObserver(dir, CLOSE_WRITE or MOVED_TO or MOVED_FROM or DELETE or CREATE) {
                override fun onEvent(
                    event: Int,
                    path: String?,
                ) {
                    if (path != null && path.endsWith(".owl")) changes.trySend(true)
                }
            }.also { it.startWatching() }
        launch {
            snapshotFlow { loaded }.first { it }
            snapshotFlow { runtime.style.style[Style.COLUMNS] }.collect { layout.regrid(it, itemsByPageOn(Screen.MAIN).values.toList()) }
        }
        launch {
            snapshotFlow { loaded }.first { it }
            snapshotFlow { runtime.style.style[Style.UNFOLDED_COLUMNS] }.collect { layout.regrid(it, itemsByPageOn(Screen.UNFOLDED).values.toList(), Screen.UNFOLDED) }
        }
        // A new phone language, or one picked in settings: files with strings { } or lang() compile anew for it.
        launch { AppLanguage.language.drop(1).collect { changes.trySend(false) } }
        context.registerComponentCallbacks(
            object : ComponentCallbacks {
                override fun onConfigurationChanged(newConfig: Configuration) {
                    if (phoneLanguage() != language) changes.trySend(false)
                }

                @Deprecated("Deprecated in Java")
                override fun onLowMemory() = Unit
            },
        )
        changes.trySend(false)
        for (written in changes) {
            // Editors write in several steps (truncate, write, rename); let them finish. Only then: home waits on the
            // first load, and on the one that starts the widgets that need Linux.
            if (written) delay(200)
            changes.tryReceive()
            reload(withContext(Dispatchers.IO) { widgetFiles() })
        }
    }
}

/** [spec] needs Linux, which isn't installed: it shows as a placeholder. */
fun WidgetEngine.waitsForLinux(spec: WidgetSpec) = !linux && spec.program?.needsLinux == true

/** Linux was installed or removed: starts or stops the widgets that need it; their cells stay theirs either way. */
fun WidgetEngine.linuxChanged(on: Boolean) {
    if (linux == on) return
    linux = on
    if (!on) {
        missing.clear()
        installs.clear()
    }
    // Through the reload loop, so it never runs alongside a reload for a file change.
    changes.trySend(false)
}

fun WidgetEngine.homeStopped() {
    started = (started - 1).coerceAtLeast(0)
}

fun WidgetEngine.homeStarted() {
    started++
}
