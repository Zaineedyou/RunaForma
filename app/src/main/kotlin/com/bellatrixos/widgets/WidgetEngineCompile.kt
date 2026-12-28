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

internal fun WidgetEngine.compile(
    file: File,
    previous: WidgetSpec?,
): WidgetSpec {
    val stamp = file.lastModified()
    val bytes = runCatching { file.readBytes() }.getOrElse { return broken(file, previous, stamp, it.message ?: "can't read", "") }
    val text = String(bytes)
    val hash = sha256Hex(bytes)
    hashes[file.name] = hash
    return try {
        val p = Compiler.compile(text)
        writeError(file, null)
        // Advice, after the clear and before the check result, so owl-check prints it with the rest.
        for (w in p.warnings) writeError(file, "warning: $w", append = true)
        writeCheck(file, hash, "ok")
        WidgetSpec(file, p.name, layout.pageOn(file.name, p.page), p.order, p, null, p.size, p.minSize, stamp, p.kind)
    } catch (e: CompileError) {
        broken(file, previous, stamp, Source(text).format(e), hash, OwlKind.of(text))
    } catch (e: RuntimeException) {
        broken(file, previous, stamp, e.toString(), hash, OwlKind.of(text))
    }
}

/** A widget that doesn't compile stays where it was, so fixing it doesn't reshuffle the page. */
internal fun WidgetEngine.broken(
    file: File,
    previous: WidgetSpec?,
    stamp: Long,
    error: String,
    hash: String,
    kind: OwlKind = previous?.kind ?: OwlKind.Widget,
): WidgetSpec {
    writeError(file, error)
    writeCheck(file, hash, "error")
    return WidgetSpec(file, file.nameWithoutExtension, layout.pageOn(file.name, 1), previous?.order ?: 999, null, error, previous?.size, previous?.minSize ?: (1 to 1), stamp, kind)
}

/**
 * Errors also go to .errors/<file>.txt, so an agent editing widgets in the
 * guest can read what went wrong without seeing the phone.
 */
internal fun WidgetEngine.writeError(
    file: File,
    error: String?,
    append: Boolean = false,
) {
    val target = File(errorDir, file.name + ".txt")
    scope.launch(errorWriter) {
        runCatching {
            when {
                error == null -> target.delete()
                append -> {
                    errorDir.mkdirs()
                    if (target.length() < 64 shl 10) target.appendText("runtime: $error\n")
                }
                else -> {
                    errorDir.mkdirs()
                    target.writeText(error + "\n")
                }
            }
        }
    }
}

/**
 * Writes .check/<file>.txt for `owl-check`: `sha256 <hash>`, `result ok` or
 * `result error`, and once rendered, `preview <hash> <cells> <pixels>` or
 * `preview-skipped <hash> <why>`, then `screen <hash> <pixels>` for a screen { } and `home <hash> <x> <y> <w> <h>`
 * for a tile's cell on home. After the error file, in the same order,
 * so a check that sees the hash also sees that version's errors.
 */
internal fun WidgetEngine.writeCheck(
    file: File,
    hash: String,
    result: String,
    preview: String? = null,
): Job {
    val text = "sha256 $hash\nresult $result\n" + (preview?.let { "$it\n" } ?: "")
    return scope.launch(errorWriter) {
        runCatching { writeAtomically(File(checkDir, "${file.name}.txt"), text.toByteArray()) }
    }
}

/**
 * Checks, in one guest shell call, which declared pacman packages are
 * missing and which programs the commands use that aren't installed. A
 * program that's missing and undeclared is reported, so the author adds it
 * to `requires`.
 */
internal suspend fun WidgetEngine.checkDependencies(specs: List<WidgetSpec>) {
    if (!linux) return
    val programs = specs.mapNotNull { it.program }
    val packages = programs.flatMap { DependencyCheck.declared(it.requires) }.distinct()
    val bins = programs.flatMap { it.programs }.distinct()
    if (packages.isEmpty() && bins.isEmpty()) {
        missing.clear()
        return
    }
    val out = runCatching { services.shells.run(DependencyCheck.script(packages, bins), 20).out }.getOrElse { return }
    val found = DependencyCheck.parse(out)
    val missingPkgs = found.packages
    val missingBins = found.programs
    for (spec in specs) {
        val p = spec.program ?: continue
        val need = DependencyCheck.declared(p.requires).filter { it in missingPkgs }
        if (need.isEmpty()) missing.remove(spec.file.name) else missing[spec.file.name] = need
        if (need.isNotEmpty() && autoInstall.remove(spec.file.name)) installDependencies(spec)
        // With declared packages still missing, their programs are expected to be absent.
        val undeclared = if (need.isEmpty()) p.programs.filter { it in missingBins } else emptyList()
        for (bin in undeclared) {
            if (warned.add("${spec.file.name}:${spec.stamp}:$bin")) {
                writeError(spec.file, "warning: runs `$bin`, which isn't installed; add its package to requires { ${Distro.active.manager}: [...] }", append = true)
            }
        }
    }
}
