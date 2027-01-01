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
import com.bellatrixos.widgets.runtime.adopt
import com.bellatrixos.widgets.runtime.refreshNow
import com.bellatrixos.widgets.runtime.setState
import com.bellatrixos.widgets.runtime.stop
import com.bellatrixos.widgets.runtime.start
import com.bellatrixos.drawOwlIcons

internal suspend fun WidgetEngine.reload(files: List<File>) {
    // Compiled for another language, a file's texts would stay in it.
    val relanguaged = phoneLanguage() != language
    language = phoneLanguage()
    val old = specs.associateBy { it.file.name }
    // Each file on its own thread: at startup every one compiles, and home waits for them all.
    val parsed =
        withContext(Dispatchers.IO) {
            files.map { f -> async { old[f.name]?.takeIf { !relanguaged && it.stamp == f.lastModified() } ?: compile(f, old[f.name]) } }.awaitAll()
        }
    // A new file that didn't compile was placed with no size: to go by; once it compiles, its page places it again, at its size.
    unsized.retainAll(parsed.mapTo(HashSet()) { it.file.name })
    clearBrokenWidgets(old, parsed)
    val changed = parsed.filter { old[it.file.name] !== it }.map { it.file.name }
    // A file's `page:` is where the tile starts; a page saved on the phone (or on the cover screen) wins.
    // Resolve it here, before sorting and before home wraps specs in tiles, so removal keeps the same object.
    val normalized =
        parsed.map { spec ->
            val page = layout.pageOn(spec.file.name, spec.page)
            if (page == spec.page) spec else spec.onPage(page)
        }
    specs.clear()
    specs += normalized.sortedWith(compareBy({ it.page }, { it.order }, { it.file.name }))
    // Unchanged files keep their running instance; changed ones start fresh but keep their values.
    val previous = HashMap(instances)
    instances.clear()
    for (spec in normalized) {
        val program = spec.program ?: continue
        // Stopped below with the other leftovers.
        if (program.needsLinux && !linux) continue
        val prev = previous.remove(spec.file.name)
        if (prev?.program === program) {
            instances[spec.file.name] = prev
            continue
        }
        prev?.stop()
        val name = spec.file.name
        val inst = createInstance(spec, program, name)
        prev?.let(inst::adopt)
        instances[spec.file.name] = inst
        // The spec as it is now, not as loaded: placing it again replaces it without a reload.
        inst.start(scope) { isLive(specs.firstOrNull { it.file.name == name } ?: spec) }
    }
    // A screen whose widget went away, stopped compiling or lost its screen { } closes.
    if (openScreen?.let { instances[it]?.program?.screen } == null) openScreen = null
    // Stopped first: stopping saves persisted values, which forget() then deletes.
    previous.values.forEach { it.stop() }
    // A file deleted outside the launcher (an agent, rm) frees its spot, so it doesn't come back on top of
    // whatever moved in. Only while running: an empty listing at startup must not wipe the layout.
    if (old.isNotEmpty() && files.isNotEmpty()) {
        for (name in old.keys - parsed.map { it.file.name }.toSet()) forget(name)
    }
    // Not at startup, when every file compiles: only what changed while the launcher runs, which is an agent at work.
    if (loaded) changed.forEach(this@reload::requestPreview)
    if (!loaded) {
        runtime.drawOwlIcons(parsed.filter { it.kind == OwlKind.App })
        loaded = true
        // Before faces, page 1 could be emptied by moving its last tile away, and home opens on page 1: the first page
        // of tiles becomes it again.
        val first = pages.firstOrNull { p -> itemsOn(p).any { !it.isFace } }
        if (first != null && first != 1) arrangePages(pages)
        home.loaded()
    }
    // A guest shell call: after home has its widgets rather than before.
    checkDependencies(parsed)
}

private fun WidgetEngine.createInstance(spec: WidgetSpec, program: com.bellatrixos.widgets.lang.Program, name: String): WidgetInstance {
    return WidgetInstance(
        program,
        services,
        { message -> writeError(spec.file, message, append = true) },
        File(stateDir, "$name.json"),
        File(stateDir, "$name.secret"),
        onScreen = { open ->
            when {
                program.kind == OwlKind.App -> if (!open) appCloses.tryEmit(name)
                program.kind == OwlKind.Panel -> if (!open) panelCloses.tryEmit(name)
                open -> openScreen = name
                openScreen == name -> openScreen = null
            }
        },
        linux = { linux },
        // Surfaces are drawn over home whenever home shows, so their triggers and sounds count as foreground too.
        foreground = { (shownApps[name] ?: 0) > 0 || openScreen == name || name in shownPanels || name in BAR_FILES },
    )
}

private fun WidgetEngine.clearBrokenWidgets(old: Map<String, WidgetSpec>, parsed: List<WidgetSpec>) {
    for (spec in parsed) {
        val name = spec.file.name
        if (spec.program == null) {
            if (old[name] == null && Screen.entries.none { layout.cell(name, it) != null }) unsized += name
        } else if (unsized.remove(name) && spec.size != null) {
            for (screen in Screen.entries) layout.clearCell(name, screen)
        }
    }
}

/**
 * Answers an `owl-send` request: lines of the widget's file name, the
 * command (set or refresh), and for set the state's name, then its value
 * to the end. The answer, `ok` or `error: ...`, goes to <id>.done.
 */
internal suspend fun WidgetEngine.receive(id: String) {
    val request = File(inboxDir, "$id.req")
    val text = withContext(Dispatchers.IO) { runCatching { request.readText() }.getOrNull().also { request.delete() } } ?: return
    val parts = text.split("\n", limit = 4)
    val name = parts[0]
    val spec = specs.firstOrNull { it.file.name == name }
    val inst = spec?.let(this@receive::instance)
    val reply =
        when {
            spec == null -> "error: the launcher hasn't loaded it"
            spec.program == null -> "error: it doesn't compile; run owl-check $name"
            inst == null -> "error: it isn't running" + if (waitsForLinux(spec)) ", because it needs Linux" else ""
            parts.getOrNull(1) == "refresh" -> "ok".also { inst.refreshNow() }
            parts.getOrNull(1) == "set" -> inst.setState(parts.getOrNull(2).orEmpty(), Json.parseOrText(parts.getOrNull(3).orEmpty()))?.let { "error: $it" } ?: "ok"
            else -> "error: unknown command '${parts.getOrNull(1).orEmpty()}'"
        }
    // The picture owl-check has is of the widget before this: without its preview line, the next check asks for a new one.
    if (reply == "ok") hashes[name]?.let { writeCheck(spec!!.file, it, "ok").join() }
    withContext(Dispatchers.IO) {
        runCatching { writeAtomically(File(inboxDir, "$id.done"), (reply + "\n").toByteArray()) }
    }
}

/** Main thread. */
internal fun WidgetEngine.requestPreview(name: String) {
    if (queued.add(name)) previewQueue.trySend(name)
}
