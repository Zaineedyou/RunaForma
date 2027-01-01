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
import com.bellatrixos.apps.open
import com.bellatrixos.linux.LinuxAppCatalog
import com.bellatrixos.storage.LauncherData
import com.bellatrixos.storage.PhoneFolders
import com.bellatrixos.taskbar.TaskBarStore
import com.bellatrixos.widgets.guestManaged
import com.bellatrixos.widgets.isApp
import com.bellatrixos.widgets.managed
import com.bellatrixos.widgets.runtime.loaded
import com.bellatrixos.widgets.start

/**
 * Opens [command] (or a shell) in a terminal named [name]. Each gets its own
 * foot app_id, so Recents shows "Grok" or "btop" rather than one "foot" per window.
 * An [agent] session gets the agent's logo and Recents entry whatever it's named.
 */
internal fun Runtime.terminal(
    command: String?,
    name: String,
    agent: Agent? = null,
) {
    if (!linux) {
        onLinuxUnavailable()
        return
    }
    // Drawer entries and OWL commands don't carry the Agent; infer it so every launch gets the
    // same service/daemon policy and the right taskbar icon, not a generic terminal one.
    val effectiveAgent = agent ?: inferAgent(command, name)
    // Per agent, so a Claude and a Grok "New app" don't share an app_id.
    val slug = if (effectiveAgent == null || effectiveAgent.name == name) name else "${effectiveAgent.bin} $name"
    val appId = "bellatrix." + slug.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
    launchedNames[appId] = name
    if (effectiveAgent != null) launchedAgents[appId] = effectiveAgent
    val script = command?.let { effectiveAgent?.prepared(it) ?: it }
    val args = script?.let { " -e bash -c " + shellQuote(it) }.orEmpty()
    launch("foot --app-id=$appId${terminalFont.optionFor(appId, command)}$args")
}

/** Opens a pinned app from the home screen. A Linux one runs its current desktop entry, which an update may have changed. */
internal fun Runtime.open(shortcut: Shortcut) {
    shortcut.linux?.let { pinned -> launch(linuxApps.apps.firstOrNull { it.id == pinned.id } ?: pinned) }
    shortcut.component?.let { c -> androidApps.pinned(c, shortcut.profile)?.let(androidApps::open) ?: androidApps.open(c, shortcut.profile) }
    shortcut.androidShortcut?.let { androidApps.open(it, shortcut.profile) }
    shortcut.owl?.let(::openOwlApp)
}

/** The home tile's "open in window" action, for owl and Linux apps in RunaForma's own window layer. */
internal fun Runtime.openInWindow(shortcut: Shortcut) {
    shortcut.linux?.let { pinned ->
        launch(linuxApps.apps.firstOrNull { it.id == pinned.id } ?: pinned)
        return
    }
    shortcut.owl?.let {
        openOwlAppInWindow(it)
        return
    }
}

internal fun Runtime.launch(app: LinuxApp) {
    // Our own Files app: open it directly rather than round-tripping through the guest.
    if (app.exec == FILES_COMMAND) return openFiles()
    if (app.exec == EDIT_COMMAND) return edit()
    if (app.exec == VOICE_COMMAND) return openVoice()
    // Cliamp's binary is a downloaded optional step. A missing one used to make foot
    // appear and vanish at once, so finish that step first and never open an empty window.
    if (app.id == "cliamp") {
        scope.launch {
            bootstrap.runBacklog()
            refreshApps()
            onAppsChanged?.invoke()
            terminal(
                // A Cliamp that stops with an error keeps its window, so the error can be read.
                "if command -v cliamp >/dev/null 2>&1; then cliamp; s=\$?; " +
                    "if [ \$s -ne 0 ]; then echo \"Cliamp stopped with code \$s; see the lines above.\"; exec bash; fi; " +
                    "else echo 'Cliamp is still not installed. Check Linux settings > process log.'; exec bash; fi",
                app.name,
            )
        }
        return
    }
    if (app.terminal) return terminal(app.command, app.name)
    // Like an Android icon: an app that already has a window comes back to it. Single-instance
    // apps would otherwise just exit on a second launch, showing nothing. Quickshell apps (App Finder)
    // all share the app_id org.quickshell, so their window title, which is their name, decides.
    wm.appWindows
        .firstOrNull { (it.appId.isNotEmpty() && app.matches(it.appId)) || it.title.equals(app.name, ignoreCase = true) }
        ?.let { existing ->
            // A window already hosted in home has no Android task to bring forward: ask the host to focus it.
            val handle = wm.handleOf(existing)
            if (handle != null && openFloatingWindow != null) {
                openFloatingWindow?.invoke(handle)
                return
            }
            if (bringToFront(existing)) return
        }
    launch(app.command)
}

/** The name to show for a Linux window: launch name, then .desktop entry, then its title. */
internal fun Runtime.displayName(
    appId: String,
    title: String,
): String {
    launchedNames[appId]?.let { return it }
    linuxApps.apps.firstOrNull { it.matches(appId) }?.let { return it.name }
    return title.ifEmpty { appId.ifEmpty { context.getString(R.string.home_linux_window) } }
}

/** The agent running in a Linux window: one started for it, or one named after it. */
internal fun Runtime.agentOf(
    appId: String,
    name: String?,
): Agent? = launchedAgents[appId] ?: AGENTS.firstOrNull { it.name == name }

/**
 * A floating terminal keeps the pinned Terminal button; a coding agent gets its own taskbar/
 * Recents entry so its logo and name show instead of a second generic Terminal.
 */
internal fun Runtime.floatingWindowTag(handle: String): String {
    val window = wm.windowByHandle(handle) ?: return com.bellatrixos.linux.UILinuxWindow.TAG
    val agent = agentOf(window.appId, displayName(window.appId, window.title))
    if (agent != null) return LINUX_AGENT_TAG_PREFIX + agent.bin
    // A GUI app (Vesktop, a browser...) is its own taskbar entry, not a second "Terminal".
    if (isTerminalWindow(window.appId)) return com.bellatrixos.linux.UILinuxWindow.TAG
    return LINUX_APP_TAG_PREFIX + window.appId.replace(Regex("\\s+"), "_")
}

/** The drawer icon of the app called [name] (an agent's logo, say); null until loaded, or if it has none. */
internal fun Runtime.iconNamed(name: String): ImageBitmap? = linuxApps.apps.firstOrNull { it.name == name }?.let { linuxApps.icons[it.id] }

/**
 * Opens RunaForma's one Settings window. [page] is a native nav id (3 personalize, 4 apps,
 * 14 home, 17 licenses, 71 permissions, 91 packages, …); null opens Settings itself.
 */
internal fun Runtime.showNativeSettings(page: String? = null) {
    val hook = openNativeSettings
    if (hook != null) {
        hook(page)
        return
    }
    val intent =
        Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    if (page != null) intent.putExtra(MainActivity.EXTRA_SETTINGS_PAGE, page)
    context.startActivity(intent)
}

/**
 * Coding Agents is a standalone page of RunaForma's Settings (nav id 10). A widget or
 * voice screen asks for it through here instead of opening a ported Compose screen.
 */
internal fun Runtime.showCodingAgents() {
    val hook = openCodingAgents
    if (hook != null) hook() else showNativeSettings("10")
}

/** Same for the Linux page (nav id 9), used when a guest command is attempted before install. */
internal fun Runtime.showLinuxSettings() {
    val hook = openLinuxSettings
    if (hook != null) hook() else showNativeSettings("9")
}

/** Licenses is a native page of RunaForma's Settings (nav id 17), never an Omalauncher screen. */
internal fun Runtime.showLicenses() {
    val hook = openLicenses
    if (hook != null) hook() else showNativeSettings("17")
}

/** Packages is a native page of RunaForma's Settings (nav id 91). */
internal fun Runtime.showPackages() {
    val hook = openPackages
    if (hook != null) hook() else showNativeSettings("91")
}

/** Permissions is a native page of RunaForma's Settings (nav id 71). */
internal fun Runtime.showPermissions() {
    val hook = openPermissions
    if (hook != null) hook() else showNativeSettings("71")
}

/** Opens the owl app in file [name] in its own task; nothing if it isn't running (removed, or broken). */
internal fun Runtime.openOwlApp(name: String) {
    if (widgets.isApp(name)) InstantActivity.startInstantly(context, OwlAppActivity.intent(context, name))
}

/** Opens an owl app in RunaForma's own floating window while home is up; full screen stays the default tap. */
internal fun Runtime.openOwlAppInWindow(name: String) {
    if (!widgets.isApp(name)) return
    val inHome = openOwlAppWindow
    if (inHome != null) inHome(name) else openOwlApp(name)
}

/** Opens voice in a RunaForma window while home is up; the old task is only a fallback away from home. */
internal fun Runtime.openVoice() {
    val inHome = openVoiceWindow
    if (inHome != null) {
        inHome()
        return
    }
    InstantActivity.startInstantly(context, Intent(context, VoiceActivity::class.java))
}

/** Opens the guest path in RunaForma's Explorer, at [path] if given. */
internal fun Runtime.openFiles(path: String? = null) {
    val inHome = openExplorer
    if (inHome != null) {
        inHome(path)
        return
    }
    InstantActivity.startInstantly(context, Intent(context, FilesActivity::class.java).putExtra(FilesActivity.EXTRA_PATH, path))
}

/** Edits the guest [path] in nano, in a terminal window; without a path, an empty nano. */
internal fun Runtime.edit(path: String? = null) {
    if (path.isNullOrEmpty()) return terminal("nano", "Nano")
    terminal("nano ${shellQuote(path)}", path.substringAfterLast('/'))
}

/** Starts a command inside the guest; its output goes to logcat. Returns at once; [onExit] runs on the launch thread. */
internal fun Runtime.launch(
    command: String,
    onExit: () -> Unit = {},
) {
    if (!linux) {
        onLinuxUnavailable()
        onExit()
        return
    }
    Log.i(Runtime.TAG, "launch: $command")
    thread(name = "guest-launch", isDaemon = true) {
        val code = runCatching { proot.run("exec $command") { Log.i(Runtime.TAG, "[${command.take(24)}] $it") } }.getOrElse { -1 }
        Log.i(Runtime.TAG, "exited $code: $command")
        // 137 is 128 + SIGKILL; not ours (see Proot.killAll) means Android's.
        if (code == Runtime.EXIT_SIGKILL && System.currentTimeMillis() - proot.killedAllAt > Runtime.OWN_KILL_WINDOW_MS) noteKill()
        onExit()
    }
}
