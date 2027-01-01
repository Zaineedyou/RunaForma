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
import com.bellatrixos.apps.open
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
import com.bellatrixos.showCodingAgents
import com.bellatrixos.terminal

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

internal suspend fun WidgetServices.httpImpl(
    url: String,
    headers: Map<String, String>,
    timeoutSeconds: Int,
    body: ByteArray?,
    method: String,
    pin: String?,
): ShellResult =
    withContext(Dispatchers.IO) {
        if (!url.startsWith("https://") && !url.startsWith("http://")) return@withContext ShellResult("", "not an http(s) URL: $url", -1)
        val pinned =
            pin?.let {
                if (!url.startsWith("https://")) return@withContext ShellResult("", "pin: needs an https:// URL: $url", -1)
                Pins.normalize(it) ?: return@withContext ShellResult("", "pin: isn't a SHA-256 (64 hex digits): $it", -1)
            }
        try {
            var target = URL(url)
            var sendMethod = if (body != null) method else "GET"
            var sendBody = body
            // Followed here rather than by HttpURLConnection, which would take the widget's headers (an API key, a
            // secret) along to whatever server a redirect names: they go only to the server the widget wrote out.
            repeat(MAX_REDIRECTS + 1) {
                val connection = openHttp(target.toString(), timeoutSeconds * 1000, timeoutSeconds * 1000)
                try {
                    connection.instanceFollowRedirects = false
                    if (pinned != null) (connection as HttpsURLConnection).pin(pinned)
                    connection.setRequestProperty("User-Agent", "omarchy-widgets")
                    if (origin(target) == origin(URL(url))) headers.forEach { (k, v) -> connection.setRequestProperty(k, v) }
                    connection.requestMethod = sendMethod
                    // A DELETE usually has no body, and some servers refuse one.
                    if (sendBody != null && (sendMethod != "DELETE" || sendBody.isNotEmpty())) {
                        connection.doOutput = true
                        connection.setFixedLengthStreamingMode(sendBody.size)
                        connection.outputStream.use { it.write(sendBody) }
                    }
                    val code = connection.responseCode
                    val location = connection.getHeaderField("Location")
                    if (code in REDIRECTS && location != null) {
                        // The pin is for this one server; wherever else it points isn't known to be it.
                        if (pinned != null) return@withContext ShellResult("", "a pinned request was redirected (to $location), not followed", -1)
                        val next = redirect(code, target, URL(target, location), sendMethod, sendBody)
                        target = next.url
                        sendMethod = next.method
                        sendBody = next.body
                        return@repeat
                    }
                    val stream = if (code >= 400) connection.errorStream else connection.inputStream
                    // Widgets show a few values; a runaway response mustn't fill memory. One cut short would read as
                    // what the server said, or as broken JSON taken for text: it fails instead.
                    val bytes = stream?.use { it.readUpTo(MAX_HTTP_BYTES + 1) } ?: ByteArray(0)
                    if (bytes.size > MAX_HTTP_BYTES) return@withContext ShellResult("", HTTP_TOO_BIG, -1)
                    val text = String(bytes, Charsets.UTF_8)
                    return@withContext if (code in 200..299) ShellResult(text.trimEnd(), "", code) else ShellResult(text.trimEnd(), connection.responseMessage.orEmpty(), code)
                } finally {
                    connection.disconnect()
                }
            }
            ShellResult("", "too many redirects", -1)
        } catch (e: IOException) {
            ShellResult("", listOfNotNull(e.message ?: e.toString(), LocalNetwork.hint(context, url)).joinToString("; "), -1)
        }
    }

internal suspend fun WidgetServices.webSocketImpl(
    url: String,
    headers: Map<String, String>,
    pin: String?,
    opened: ((String) -> Boolean) -> Unit,
    onText: (String) -> Unit,
    onBinary: () -> Unit,
) {
    val pinned = pin?.let { Pins.normalize(it) ?: throw IOException("pin: isn't a SHA-256 (64 hex digits): $it") }
    // Each holds a thread and a connection the whole time its page shows.
    if (webSockets.incrementAndGet() > MAX_WEBSOCKETS) {
        webSockets.decrementAndGet()
        throw IOException("over $MAX_WEBSOCKETS WebSockets are open at once on the pages around this one")
    }
    try {
        connectWebSocket(url, headers, pinned, opened, onText, onBinary)
    } catch (e: IOException) {
        throw withContext(Dispatchers.IO) { LocalNetwork.hint(context, url) }?.let { IOException("${e.message}; $it", e) } ?: e
    } finally {
        webSockets.decrementAndGet()
    }
}

internal suspend fun WidgetServices.remoteFileImpl(url: String): File? {
    if (!url.startsWith("https://")) return null
    return fileLocks.getOrPut(url) { Mutex() }.withLock {
        withContext(Dispatchers.IO) {
            val file = File(fileCache, sha256Hex(url.toByteArray()))
            val kept = file.takeIf { it.isFile }
            if (kept != null && System.currentTimeMillis() - kept.lastModified() < FILE_FRESH_MS) return@withContext kept
            val failed = fileFailed[url]
            if (failed != null && SystemClock.elapsedRealtime() - failed < FILE_RETRY_MS) return@withContext kept
            val bytes = runCatching { download(url) }.getOrNull()
            if (bytes == null) {
                fileFailed[url] = SystemClock.elapsedRealtime()
                // An old copy beats none: it rarely changed, and the phone may be offline.
                return@withContext kept
            }
            fileFailed.remove(url)
            runCatching {
                writeAtomically(file, bytes)
                pruneFiles()
                file
            }.getOrNull()
        }
    }
}

/** A widget's request after a redirect. */
internal class Redirect(
    val url: URL,
    val method: String,
    val body: ByteArray?,
)

/** A URL's scheme, host and port: a redirect that keeps them keeps the widget's headers. */
internal fun origin(u: URL) = Triple(u.protocol, u.host.lowercase(), if (u.port == -1) u.defaultPort else u.port)

/**
 * The request a redirect [code] from [from] to [to] asks for, as browsers make it: 303 asks for a GET, as 301 and 302
 * do for a POST; the others send the same again. Throws when it isn't followed: from https down to http, or a body
 * (which may hold a secret, bound to the server the widget wrote out) to another server.
 */
internal fun redirect(
    code: Int,
    from: URL,
    to: URL,
    method: String,
    body: ByteArray?,
): Redirect {
    if (to.protocol != "https" && to.protocol != "http") throw IOException("redirected to a URL that isn't http(s), not followed")
    if (from.protocol == "https" && to.protocol == "http") throw IOException("redirected from https to http (${to.host}), not followed")
    if (code == 303 || (code == 301 || code == 302) && method == "POST") return Redirect(to, "GET", null)
    if (body != null && body.isNotEmpty() && origin(to) != origin(from)) throw IOException("redirected to another server (${to.host}), which would get the request's body: not followed")
    return Redirect(to, method, body)
}

/** An embedded sound, `asset x = base64"..."`, for MediaPlayer. */
internal class BytesSource(
    internal val bytes: ByteArray,
) : MediaDataSource() {
    override fun getSize() = bytes.size.toLong()

    override fun readAt(
        position: Long,
        buffer: ByteArray,
        offset: Int,
        size: Int,
    ): Int {
        if (position >= bytes.size) return -1
        val n = minOf(size, bytes.size - position.toInt())
        System.arraycopy(bytes, position.toInt(), buffer, offset, n)
        return n
    }

    override fun close() {}
}

