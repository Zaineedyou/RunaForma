package com.bellatrixos

import android.app.ActivityManager
import android.app.Application
import android.content.ComponentCallbacks
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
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
import com.bellatrixos.apps.AndroidAppCatalog
import com.bellatrixos.apps.AppUsage
import com.bellatrixos.apps.androidAppKey
import com.bellatrixos.apps.androidShortcutKey
import com.bellatrixos.linux.AGENTS
import com.bellatrixos.linux.Agent
import com.bellatrixos.linux.AgentStore
import com.bellatrixos.linux.AudioBridge
import com.bellatrixos.linux.Bootstrap
import com.bellatrixos.linux.Distro
import com.bellatrixos.linux.EDIT_COMMAND
import com.bellatrixos.linux.FILES_COMMAND
import com.bellatrixos.linux.Gpu
import com.bellatrixos.linux.LINUX_AGENT_TAG_PREFIX
import com.bellatrixos.linux.LINUX_APP_TAG_PREFIX
import com.bellatrixos.linux.LauncherFont
import com.bellatrixos.linux.LegacyArch
import com.bellatrixos.linux.LinuxApp
import com.bellatrixos.linux.LinuxAppCatalog
import com.bellatrixos.linux.LinuxDns
import com.bellatrixos.linux.OpenBridge
import com.bellatrixos.linux.Packages
import com.bellatrixos.linux.PhoneBridge
import com.bellatrixos.linux.Proot
import com.bellatrixos.linux.SystemUpdates
import com.bellatrixos.linux.TerminalFont
import com.bellatrixos.linux.TerminalText
import com.bellatrixos.linux.VOICE_COMMAND
import com.bellatrixos.linux.bundledIcons
import com.bellatrixos.linux.defaultApps
import com.bellatrixos.linux.matches
import com.bellatrixos.linux.run
import com.bellatrixos.linux.shellQuote
import com.bellatrixos.storage.LauncherData
import com.bellatrixos.storage.PhoneFolders
import com.bellatrixos.taskbar.TaskBarStore
import com.bellatrixos.theme.Style
import com.bellatrixos.theme.StyleStore
import com.bellatrixos.theme.ThemeStore
import com.bellatrixos.ui.KeyboardBridge
import com.bellatrixos.ui.Palette
import com.bellatrixos.ui.WindowManager
import com.bellatrixos.ui.bitmapMask
import com.bellatrixos.ui.decodeImageIcon
import com.bellatrixos.ui.decodeSvgIcon
import com.bellatrixos.ui.home.Gestures
import com.bellatrixos.ui.home.TerminalTiles
import com.bellatrixos.ui.nativeui.GlobalKeys
import com.bellatrixos.ui.nativeui.NativeUiLook
import com.bellatrixos.ui.nativeui.NativeUiStore
import com.bellatrixos.ui.voice.Speaker
import com.bellatrixos.upgrade.Provisioner
import com.bellatrixos.voice.VoiceSession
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
import com.bellatrixos.widgets.runtime.NotificationDots
import com.bellatrixos.widgets.runtime.PhoneCalendar
import com.bellatrixos.widgets.runtime.PhoneLocation
import com.bellatrixos.windows.WindowSize
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Whether a window's foot takes its size from foot.ini, as its own terminals, plain foot and most tiles do. */
internal fun Runtime.followsTerminalFont(appId: String) =
    when {
        appId == "foot" -> true
        launchedNames.containsKey(appId) -> !terminalFont.hasOwnSize(appId)
        appId.startsWith(TerminalTiles.APP_ID_PREFIX) -> !terminals.hasOwnFont(appId)
        else -> false
    }

/** Moves [window]'s Android task to the front; false if it has none (yet). */
internal fun Runtime.bringToFront(window: XdgToplevel): Boolean {
    val handle = wm.handleOf(window) ?: return false
    val task =
        context.getSystemService(ActivityManager::class.java).appTasks.firstOrNull {
            runCatching { it.taskInfo?.baseIntent?.data?.lastPathSegment }.getOrNull() == handle
        } ?: return false
    // The task may have gone since it was listed.
    return runCatching { task.moveToFront() }.isSuccess
}

/** Recovers the agent from a drawer command (plain, with arguments or prompt) or an exact window name. */
internal fun Runtime.inferAgent(
    command: String?,
    name: String,
): Agent? {
    if (command.isNullOrBlank()) return null
    val commandBin = command.trimStart().substringBefore(' ')
    return AGENTS.firstOrNull { it.bin == commandBin || it.command == command.trim() || command.trimStart().startsWith(it.bin + " ") }
        ?: AGENTS.firstOrNull { it.name == name }
}

/** Whether a Wayland app_id is a foot terminal: plain foot, one we started with [terminal], or a home tile's. */
internal fun Runtime.isTerminalWindow(appId: String) =
    appId.isEmpty() || appId == "foot" || launchedNames.containsKey(appId) || appId.startsWith(TerminalTiles.APP_ID_PREFIX)
