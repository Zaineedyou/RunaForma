package com.bellatrixos

import android.app.ActivityManager
import android.app.Application
import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration
import android.content.Intent
import android.net.Uri
import android.util.Log
import android.view.KeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import com.bellatrixos.adb.AdbBridge
import com.bellatrixos.linux.AGENTS
import com.bellatrixos.linux.Agent
import com.bellatrixos.linux.AgentStore
import com.bellatrixos.linux.AudioBridge
import com.bellatrixos.linux.Bootstrap
import com.bellatrixos.linux.EDIT_COMMAND
import com.bellatrixos.linux.FILES_COMMAND
import com.bellatrixos.linux.VOICE_COMMAND
import com.bellatrixos.linux.Gpu
import com.bellatrixos.linux.LinuxApp
import com.bellatrixos.linux.LinuxDns
import com.bellatrixos.linux.OpenBridge
import com.bellatrixos.linux.PhoneBridge
import com.bellatrixos.linux.Distro
import com.bellatrixos.linux.LegacyArch
import com.bellatrixos.linux.Packages
import com.bellatrixos.linux.Proot
import com.bellatrixos.linux.SystemUpdates
import com.bellatrixos.linux.LauncherFont
import com.bellatrixos.linux.LINUX_AGENT_TAG_PREFIX
import com.bellatrixos.linux.LINUX_APP_TAG_PREFIX
import com.bellatrixos.linux.TerminalFont
import com.bellatrixos.linux.TerminalText
import com.bellatrixos.linux.bundledIcons
import com.bellatrixos.linux.defaultApps
import com.bellatrixos.linux.matches
import com.bellatrixos.linux.run
import com.bellatrixos.linux.shellQuote
import com.bellatrixos.theme.Style
import com.bellatrixos.theme.StyleStore
import com.bellatrixos.theme.ThemeStore
import com.bellatrixos.ui.home.Gestures
import com.bellatrixos.ui.KeyboardBridge
import com.bellatrixos.ui.voice.Speaker
import com.bellatrixos.voice.VoiceSession
import com.bellatrixos.ui.home.TerminalTiles
import com.bellatrixos.ui.WindowManager
import com.bellatrixos.ui.bitmapMask
import com.bellatrixos.ui.Palette
import com.bellatrixos.ui.nativeui.GlobalKeys
import com.bellatrixos.ui.nativeui.NativeUiLook
import com.bellatrixos.ui.nativeui.NativeUiStore
import com.bellatrixos.windows.WindowSize
import com.bellatrixos.ui.decodeImageIcon
import com.bellatrixos.ui.decodeSvgIcon
import com.bellatrixos.upgrade.Provisioner
import com.bellatrixos.wayland.AndroidClipboard
import com.bellatrixos.wayland.GuestImages
import com.bellatrixos.wayland.OutputInfo
import com.bellatrixos.wayland.WaylandServer
import com.bellatrixos.wayland.XdgToplevel
import com.bellatrixos.widgets.Shortcut
import com.bellatrixos.widgets.WidgetEngine
import com.bellatrixos.widgets.WidgetSpec
import com.bellatrixos.widgets.app
import com.bellatrixos.widgets.lang.Program
import com.bellatrixos.widgets.runtime.Dictation
import com.bellatrixos.widgets.runtime.PhoneLocation
import com.bellatrixos.widgets.runtime.PhoneCalendar
import com.bellatrixos.widgets.runtime.NotificationDots
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread
import com.bellatrixos.apps.AndroidAppCatalog
import com.bellatrixos.apps.AppUsage
import com.bellatrixos.apps.androidAppKey
import com.bellatrixos.apps.androidShortcutKey
import com.bellatrixos.linux.LinuxAppCatalog
import com.bellatrixos.storage.LauncherData
import com.bellatrixos.storage.PhoneFolders
import com.bellatrixos.taskbar.TaskBarStore
import com.bellatrixos.Runtime.Companion.TAG
import com.bellatrixos.widgets.linuxChanged

/** Linux lifecycle: install, switch, retry, cancel, remove and GPU for [Runtime]. */
fun Runtime.installLinux(agents: List<Agent>) {
    val target = Distro.chosen
    if (target != Distro.active) {
        // Next to the system that runs: it gets its own folder and state, which only a fresh start picks up.
        // RunaForma keeps the pending distro in Distro itself; the selected agents are installed after the restart.
        Distro.setNext(proot.filesDir, target)
        restartLauncher(context, proot)
        return
    }
    runLinux { bootstrap.install(agents.map { it.pkg }) }
}

/** Runs another installed system from the next start; restarts the launcher now, since all of Linux's state follows the system. */
fun Runtime.switchLinux(distro: Distro) {
    if (distro == Distro.active) return
    Distro.setNext(proot.filesDir, distro)
    restartLauncher(context, proot)
}

/** Continues a failed install, or a failed update of an installed system. */
fun Runtime.retryLinux() = runLinux { bootstrap.run() }

/** Stops an install that hasn't completed, running or failed, and deletes what it downloaded and unpacked. */
fun Runtime.cancelLinux() {
    val install = linuxJob
    if (!bootstrap.cancel()) return
    linuxJob =
        scope.launch {
            install?.cancel()
            withContext(Dispatchers.IO) { proot.killAll() }
            install?.join()
            bootstrap.remove()
            setService(false)
            onStateChanged()
        }
}

/**
 * Deletes Linux: its apps, agents, packages and home. Themes, widgets and
 * the home screen stay; widgets that need Linux turn back into placeholders.
 */
fun Runtime.removeLinux() {
    if (!bootstrap.isInstalled || linuxJob?.isActive == true) return
    linuxJob =
        scope.launch {
            linux = false
            launcherFont.forget()
            widgets.linuxChanged(false)
            audio.stop()
            withContext(Dispatchers.IO) { proot.killAll() }
            bootstrap.remove()
            withContext(Dispatchers.IO) {
                updates.forget()
                agents.load()
            }
            gpu.turnOff()
            linuxApps.clear()
            setService(false)
            onStateChanged()
        }
}

/** Turns GPU acceleration on (installing and checking the driver) or off, for Linux apps started from then on. */
fun Runtime.setGpu(on: Boolean) {
    if (!linux) return
    if (on) scope.launch { gpu.turnOn() } else gpu.turnOff()
}

/** Runs [work] with the foreground service up, so it goes on outside the app; then starts Linux if it's installed. */
internal fun Runtime.runLinux(work: suspend () -> Unit) {
    if (linuxJob?.isActive == true) return
    linuxJob =
        scope.launch {
            setService(true)
            withContext(Dispatchers.IO) {
                if (!prepared) {
                    proot.prepare()
                    prepared = true
                }
            }
            work()
            if (bootstrap.isInstalled) onLinuxReady() else setService(false)
            onStateChanged()
        }
}

/** The foreground service keeps the process, and with it Linux, alive; only while Linux is installed or installing. */
internal fun Runtime.setService(on: Boolean) {
    // Android 12+ refuses a foreground service started from the background; the work then goes on without it.
    runCatching { LinuxService.set(context, on) }.onFailure { Log.w(TAG, "cannot start the service", it) }
}

internal fun Runtime.syncGuest() {
    if (!linux) return
    // Theme and agent changes often land together; let the last one write the whole set.
    guestSync?.cancel()
    guestSync =
        scope.launch {
            // A cancelled sync may be stuck in blocking file I/O; still never overlap writes.
            guestSyncMutex.withLock {
                withContext(Dispatchers.IO) { provisioner.sync() }
                refreshApps()
                onAppsChanged?.invoke()
            }
        }
}

internal suspend fun Runtime.onLinuxReady() {
    if (linux) return
    if (!servicesStarted) {
        servicesStarted = true
        updateOutput()
        val clipboard = AndroidClipboard(context, guestImages, server::clipboardChanged)
        synchronized(server) { server.selection.system = clipboard }
        context.registerComponentCallbacks(
            object : ComponentCallbacks {
                override fun onConfigurationChanged(newConfig: Configuration) = updateOutput()

                @Deprecated("Deprecated in Java")
                override fun onLowMemory() = Unit
            },
        )
        withContext(Dispatchers.IO) {
            server.start()
            proot.procShim.start()
            openBridge.start()
            phoneBridge.start()
            dns.start()
        }
    } else {
        // Linux installed again: its new home has no foot-font.ini yet.
        terminalFont.write()
    }
    linux = true
    // A font picked from Linux that wasn't remembered at start (or was installed since) loads now.
    scope.launch { launcherFont.apply() }
    // The recent apps strip on home lists Linux apps before the app list is ever opened.
    scope.launch { refreshApps() }
    // Themes picked without Linux are written into the guest now.
    themes.renderGuest()
    withContext(Dispatchers.IO) {
        provisioner.sync()
        audio.start()
        synchronized(server) { server.input.setKeymap(proot.keymap.path) }
        agents.load()
    }
    widgets.linuxChanged(true)
    refreshApps()
    withContext(Dispatchers.IO) { updates.load() }
    scope.launch {
        // Update steps that need the network; the home screen doesn't wait for them.
        bootstrap.runBacklog()
        updates.check()
    }
    // Apps render in software until the GPU passed its check on this system build.
    scope.launch { gpu.recheck() }
}

/**
 * Tells Wayland clients the screen's size and scale; they get it again on
 * rotation, a density change or a new Android font size, which also sizes
 * the terminal font.
 */
internal fun Runtime.updateOutput() {
    val metrics = context.resources.displayMetrics
    val mmPerPx = 25.4f / metrics.xdpi
    val scale = outputScale()
    server.updateOutput(
        OutputInfo(
            metrics.widthPixels,
            metrics.heightPixels,
            scale,
            (metrics.widthPixels * mmPerPx).toInt(),
            (metrics.heightPixels * mmPerPx).toInt(),
        ),
    )
    terminalFont.update(metrics.density, context.resources.configuration.fontScale, scale, metrics.widthPixels)
}

/** wl_output scales are integers, so the density rounds down (2.625 -> 2); [TerminalFont] makes up the rest. */
internal fun Runtime.outputScale() =
    context.resources.displayMetrics.density
        .toInt()
        .coerceIn(1, 4)

internal fun Runtime.drawOwlIcon(
    program: Program,
    accent: Int,
): Pair<ImageBitmap, ImageBitmap>? {
    val size = (52 * context.resources.displayMetrics.density).toInt()
    val image = program.iconImage
    val bmp = if (image != null) decodeImageIcon(image, size) else decodeSvgIcon(program.icon!!, size, accent)
    return bmp?.let { it.asImageBitmap() to bitmapMask(it).asImageBitmap() }
}

/** A pinned Android app's or shortcut's key in [androidApps]; null for a Linux app. */
internal fun Runtime.androidKeyOf(shortcut: Shortcut) =
    shortcut.component?.let { androidApps.pinned(it, shortcut.profile)?.key ?: androidAppKey(it, shortcut.profile) }
        ?: shortcut.androidShortcut?.let { androidShortcutKey(it, shortcut.profile) }
