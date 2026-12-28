package com.bellatrixos.widgets

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaDataSource
import android.media.MediaPlayer
import android.net.TrafficStats
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.Process
import android.os.StatFs
import android.os.SystemClock
import android.os.UserHandle
import android.os.UserManager
import android.util.Log
import android.view.Display
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.Toast
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import com.bellatrixos.BuildConfig
import com.bellatrixos.R
import com.bellatrixos.Runtime
import com.bellatrixos.apps.OfferedShortcut
import com.bellatrixos.apps.androidAppKey
import com.bellatrixos.linux.Agent
import com.bellatrixos.linux.GuestShell
import com.bellatrixos.linux.LinuxState
import com.bellatrixos.linux.Proot
import com.bellatrixos.linux.ShellPool
import com.bellatrixos.linux.ShellResult
import com.bellatrixos.linux.agentInvocation
import com.bellatrixos.net.LocalNetwork
import com.bellatrixos.net.WebSocket
import com.bellatrixos.net.openHttp
import com.bellatrixos.net.pin
import com.bellatrixos.system.copyText
import com.bellatrixos.system.openUrl
import com.bellatrixos.system.postNotification
import com.bellatrixos.system.readUpTo
import com.bellatrixos.system.registerNotExported
import com.bellatrixos.system.shareText
import com.bellatrixos.ui.EmbeddedBrowser
import com.bellatrixos.ui.LauncherStyle
import com.bellatrixos.ui.home.AppHandlers
import com.bellatrixos.ui.home.AppHit
import com.bellatrixos.ui.home.ShortcutMenu
import com.bellatrixos.ui.home.act
import com.bellatrixos.ui.home.actionWords
import com.bellatrixos.ui.home.allApps
import com.bellatrixos.ui.home.appIconOf
import com.bellatrixos.ui.home.initials
import com.bellatrixos.ui.home.kind
import com.bellatrixos.ui.home.open
import com.bellatrixos.ui.home.profileKind
import com.bellatrixos.ui.home.recentApps
import com.bellatrixos.upgrade.writeAtomically
import com.bellatrixos.widgets.lang.Builtins
import com.bellatrixos.widgets.lang.Col
import com.bellatrixos.widgets.lang.KeyNames
import com.bellatrixos.widgets.lang.Lst
import com.bellatrixos.widgets.lang.Null
import com.bellatrixos.widgets.lang.Num
import com.bellatrixos.widgets.lang.Obj
import com.bellatrixos.widgets.lang.Pins
import com.bellatrixos.widgets.lang.Str
import com.bellatrixos.widgets.lang.Value
import com.bellatrixos.widgets.lang.WidgetError
import com.bellatrixos.widgets.lang.bool
import com.bellatrixos.widgets.lang.sha256Hex
import com.bellatrixos.widgets.lang.textOrNull
import com.bellatrixos.widgets.runtime.AirPods
import com.bellatrixos.widgets.runtime.Alarm
import com.bellatrixos.widgets.runtime.AudioLevels
import com.bellatrixos.widgets.runtime.Media
import com.bellatrixos.widgets.runtime.Modes
import com.bellatrixos.widgets.runtime.Motion
import com.bellatrixos.widgets.runtime.Notifications
import com.bellatrixos.widgets.runtime.SecretBox
import com.bellatrixos.widgets.runtime.Services
import com.bellatrixos.widgets.runtime.Sim
import com.bellatrixos.widgets.runtime.Streams
import com.bellatrixos.widgets.runtime.SystemPanels
import com.bellatrixos.widgets.runtime.Volume
import com.bellatrixos.widgets.runtime.battery
import com.bellatrixos.widgets.runtime.watchFile
import java.io.File
import java.io.IOException
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.HttpsURLConnection
import kotlin.concurrent.thread
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal suspend fun WidgetServices.connectWebSocket(
    url: String,
    headers: Map<String, String>,
    pinned: String?,
    opened: ((String) -> Boolean) -> Unit,
    onText: (String) -> Unit,
    onBinary: () -> Unit,
) {
    val socket = AtomicReference<WebSocket?>()
    val gone = AtomicBoolean()
    suspendCancellableCoroutine { cont ->
        // Leaving the page says goodbye; the socket's thread finishes the close handshake on its own.
        cont.invokeOnCancellation {
            gone.set(true)
            socket.get()?.close(1001)
        }
        // A thread of its own: the connection blocks it for as long as it's open.
        thread(name = "owl-ws", isDaemon = true) {
            try {
                val ws = WebSocket.connect(url, headers, pinned)
                socket.set(ws)
                if (gone.get()) return@thread ws.cancel()
                // Handlers send on the main thread; WebSocket writes on a thread of its own.
                opened(ws::send)
                val closed = ws.listen(onText) { onBinary() }
                // Going away (a server restarting) or no code is how a connection ends; anything else says why.
                if (closed.code !in setOf(1000, 1001, 1005)) {
                    throw IOException("the server closed it with ${closed.code}" + closed.reason.ifEmpty { null }?.let { ": $it" }.orEmpty())
                }
                cont.resume(Unit)
            } catch (e: Exception) {
                // Anything else thrown here would take the launcher down; the source reports it and connects again.
                cont.resumeWithException(e as? IOException ?: IOException(e.message ?: e.toString(), e))
            }
        }
    }
}

/** A file's bytes, or null for anything but a 2xx or a response over [MAX_FILE_BYTES]. */
internal fun WidgetServices.download(url: String): ByteArray? {
    val connection = openHttp(url, readTimeout = 20_000)
    try {
        connection.setRequestProperty("User-Agent", "omarchy-widgets")
        if (connection.responseCode !in 200..299) return null
        return connection.inputStream.use { it.readUpTo(MAX_FILE_BYTES + 1) }.takeIf { it.size <= MAX_FILE_BYTES }
    } finally {
        connection.disconnect()
    }
}

/** Deletes the longest-kept files until the cache is under [FILE_CACHE_BYTES]. */
internal fun WidgetServices.pruneFiles() {
    val files = fileCache.listFiles()?.filter { it.isFile }?.sortedBy { it.lastModified() } ?: return
    var total = files.sumOf { it.length() }
    for (f in files) {
        if (total <= FILE_CACHE_BYTES) break
        total -= f.length()
        f.delete()
    }
}

/**
 * By an `android.apps` key, which opens that copy in its own profile, or by package, the launcher's own profile's copy.
 * Counts like an open from the drawer, for the search's ranking and the recent apps.
 */
internal fun WidgetServices.openAndroidApp(arg: String) {
    val apps = runtime.androidApps
    val app = apps.apps.firstOrNull { it.key == arg } ?: apps.apps.firstOrNull { it.component.packageName == arg && it.profile == null }
    if (app != null) {
        runtime.usage.record("a:" + app.key)
        apps.open(app)
        return
    }
    context.packageManager.getLaunchIntentForPackage(arg)?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)) }
}

/**
 * open(key): an app from `android.recent` or `android.agents`, or an `android.apps` key, opened as from the drawer: the
 * drawer, or a panel open in its place or from the top, closes, and the bar's text goes.
 */
internal fun WidgetServices.openApp(key: String) {
    offered[key]?.let { (menu, s) -> return menu.open(s) }
    val hit = hitOf(key) ?: return
    appHandlers?.launch?.invoke(hit) ?: hit.open(runtime)
}

/** appAction(word, key): the drawer's long-press menu entry [word] for the app [key], as `android.drawer` lists them. */
internal fun WidgetServices.appAction(
    word: String,
    key: String,
) {
    val handlers = appHandlers ?: return
    // A shortcut from shortcuts(...): pinning is all its + in the drawer's menu does.
    offered[key]?.let { (menu, s) ->
        if (word == "pin") menu.pin(s)
        return
    }
    hitOf(key)?.act(word, handlers)
}

/** Linux as `android.drawer` says it: "installed", "installing" (the drawer's offer says so) or "missing". */
internal fun WidgetServices.linuxWord(state: LinuxState) =
    when (state) {
        LinuxState.Installed -> "installed"
        is LinuxState.Installing -> "installing"
        else -> "missing"
    }

/** The drawer's app with [key], as `android.drawer` and `android.recent` give it, or an `android.apps` key. */
internal fun WidgetServices.hitOf(key: String): AppHit? {
    val apps = allApps(runtime)
    return apps.firstOrNull { it.key == key } ?: apps.firstOrNull { it.key == "a:$key" }
}

/** workApps("pause"), workApps("resume") or workApps("toggle"): the drawer's switch for work apps. */
internal fun WidgetServices.workApps(word: String) {
    val apps = runtime.androidApps
    if (apps.workProfiles.isEmpty()) return
    apps.pauseWork(
        when (word) {
            "pause" -> true
            "resume" -> false
            else -> apps.workProfiles.none { apps.paused(it) }
        },
    )
}

/**
 * ask(text) or ask(text, bin): a terminal with the agent answering [prompt], as the prompt bar sends it: the
 * default agent, or the installed one called [bin]. With no agent installed, the agents settings instead.
 */
internal fun WidgetServices.ask(
    prompt: String,
    bin: String?,
) {
    val p = prompt.trim()
    if (p.isEmpty()) return
    val agents = runtime.agents
    val agent = bin?.let { b -> agents.installed.firstOrNull { it.bin == b } } ?: agents.default
    if (agent == null) return runtime.showCodingAgents()
    runtime.terminal("${agentInvocation(agent.bin, p)}; exec bash", agent.name, agent)
}

internal fun WidgetServices.copy(text: String) {
    context.copyText("widget", text)
    // Android 13+ confirms copies itself.
    if (Build.VERSION.SDK_INT < 33) Toast.makeText(context, R.string.widgets_copied, Toast.LENGTH_SHORT).show()
}

/** share(text): Android's share sheet, to send the text to any app. */
internal fun WidgetServices.share(text: String) {
    context.shareText(text)
}

/** notify(title, text): an Android notification that opens the home screen. Needs the notification permission. */
internal fun WidgetServices.notify(
    title: String,
    text: String?,
) {
    if (!context.postNotification(NOTIFY_CHANNEL, context.getString(R.string.widgets_notify_channel), title, text)) {
        Log.w("widgets", "notify: notifications are off for the launcher")
    }
}
