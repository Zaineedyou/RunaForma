package com.bellatrixos.widgets

import com.bellatrixos.system.copyText
import com.bellatrixos.system.registerNotExported
import com.bellatrixos.system.shareText
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.app.ActivityManager
import android.hardware.display.DisplayManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaDataSource
import android.media.MediaPlayer
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.view.Display
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.ImageBitmap
import com.bellatrixos.BuildConfig
import android.os.Process
import android.net.TrafficStats
import android.os.SystemClock
import android.os.UserHandle
import android.os.UserManager
import android.util.Log
import android.widget.Toast
import com.bellatrixos.R
import com.bellatrixos.system.postNotification
import com.bellatrixos.Runtime
import com.bellatrixos.linux.Agent
import com.bellatrixos.linux.LinuxState
import com.bellatrixos.linux.agentInvocation
import com.bellatrixos.linux.GuestShell
import com.bellatrixos.linux.Proot
import com.bellatrixos.linux.ShellPool
import com.bellatrixos.linux.ShellResult
import com.bellatrixos.widgets.runtime.SecretBox
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.resume
import kotlin.concurrent.thread
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.suspendCancellableCoroutine
import com.bellatrixos.net.WebSocket
import com.bellatrixos.net.LocalNetwork
import com.bellatrixos.net.openHttp
import com.bellatrixos.net.pin
import com.bellatrixos.system.openUrl
import com.bellatrixos.system.readUpTo
import com.bellatrixos.widgets.lang.sha256Hex
import com.bellatrixos.upgrade.writeAtomically
import com.bellatrixos.widgets.lang.Builtins
import com.bellatrixos.widgets.lang.KeyNames
import com.bellatrixos.widgets.lang.Lst
import com.bellatrixos.widgets.lang.Null
import com.bellatrixos.widgets.lang.Num
import androidx.compose.ui.graphics.toArgb
import com.bellatrixos.widgets.lang.Col
import com.bellatrixos.widgets.lang.Obj
import com.bellatrixos.widgets.lang.Pins
import com.bellatrixos.widgets.lang.Str
import com.bellatrixos.widgets.lang.Value
import com.bellatrixos.widgets.lang.WidgetError
import com.bellatrixos.widgets.lang.bool
import com.bellatrixos.apps.androidAppKey
import com.bellatrixos.apps.OfferedShortcut
import com.bellatrixos.ui.home.AppHandlers
import com.bellatrixos.ui.home.ShortcutMenu
import com.bellatrixos.ui.home.initials
import com.bellatrixos.ui.home.AppHit
import com.bellatrixos.ui.EmbeddedBrowser
import com.bellatrixos.ui.home.act
import com.bellatrixos.ui.home.actionWords
import com.bellatrixos.ui.home.kind
import com.bellatrixos.ui.home.profileKind
import com.bellatrixos.ui.LauncherStyle
import com.bellatrixos.ui.home.allApps
import com.bellatrixos.ui.home.appIconOf
import com.bellatrixos.ui.home.open
import com.bellatrixos.ui.home.recentApps
import com.bellatrixos.widgets.runtime.battery
import com.bellatrixos.widgets.runtime.AirPods
import com.bellatrixos.widgets.runtime.Alarm
import com.bellatrixos.widgets.runtime.AudioLevels
import com.bellatrixos.widgets.runtime.Media
import com.bellatrixos.widgets.runtime.Modes
import com.bellatrixos.widgets.runtime.Motion
import com.bellatrixos.widgets.runtime.Notifications
import com.bellatrixos.widgets.runtime.Services
import com.bellatrixos.widgets.runtime.Sim
import com.bellatrixos.widgets.runtime.Streams
import com.bellatrixos.widgets.runtime.SystemPanels
import com.bellatrixos.widgets.runtime.Volume
import com.bellatrixos.widgets.runtime.watchFile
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.HttpsURLConnection
import kotlin.math.abs
import kotlin.math.roundToInt
import com.bellatrixos.widgets.lang.textOrNull

internal const val MAX_HTTP_BYTES = 1 shl 20

/** WebSockets open at once; a widget's page and its neighbours are live together. */
internal const val MAX_WEBSOCKETS = 8

/** Why a request whose response is over [MAX_HTTP_BYTES] failed; it isn't tried again any sooner than its interval. */
internal const val HTTP_TOO_BIG = "the response is over 1 MB, more than a widget reads"

internal const val MAX_REDIRECTS = 5

internal val REDIRECTS = setOf(301, 302, 303, 307, 308)

/**
 * How often `android.drawer` changes at most. Icons load one at a time, and each changes `hasIcon`: without this a
 * cold start would rebuild the drawer, and everything a panel works out from it, once for every icon.
 */
internal const val DRAWER_EVERY_MS = 200L

/** How many shortcuts from shortcuts(...) stay openable by key: a few menus' worth. */
internal const val MAX_OFFERED = 64

/** Web images and sounds: largest download, how long a kept one is used without asking again, how long to wait after a failure, and the cache's size. */
internal const val MAX_FILE_BYTES = 8 shl 20
internal const val FILE_FRESH_MS = 24 * 3600_000L
internal const val FILE_RETRY_MS = 60_000L
internal const val FILE_CACHE_BYTES = 64L shl 20
internal const val NOTIFY_CHANNEL = "widgets"

/**
 * What widgets can reach: guest commands (in shared shells, never with
 * Android permissions), HTTP, a few Android facts and actions.
 */
class WidgetServices(
    internal val context: Context,
    internal val proot: Proot,
    internal val runtime: Runtime,
    internal val scope: CoroutineScope,
) : Services {
    /** Sources share a few shells, so one slow command doesn't stall the rest. */
    val shells = ShellPool(proot, 3)

    /** Actions get their own shell: a long run(...) never delays widget updates. */
    internal val actionShell = GuestShell(proot)
    internal val streams = Streams(proot, scope)

    /** What's playing on the phone. */
    val media = Media(context)
    internal val notifications = Notifications(context, media, this@WidgetServices::profileKind)
    internal val volume = Volume(context)
    internal val alarm = Alarm(context)
    internal val audio = AudioLevels(context)
    internal val modes = Modes(context)
    internal val sim = Sim(context)
    internal val motion = Motion(context)
    /** android.airpods and airpods(...); each activity that shows widgets lets it ask for Bluetooth while it's in front. */
    val airpods = AirPods(context, scope)
    internal val panels = SystemPanels(context)

    /** Opens launcher screens ("style" or "themes", "agents", "drawer"); set by the UI. */
    var launcherAction: ((String) -> Unit)? = null

    /** What the drawer's long-press menu does, for appAction(...); set by the UI. */
    internal var appHandlers: AppHandlers? = null

    /** The home screen's view, for haptic(): View haptics follow the user's touch feedback setting and need no permission; set by the UI. */
    var view: View? = null

    internal val recent = HashMap<String, Pair<Long, Deferred<ShellResult>>>()

    /** Identical commands from several widgets within a second run once. */
    override suspend fun cmd(
        command: String,
        timeoutSeconds: Int,
    ): ShellResult {
        val now = SystemClock.elapsedRealtime()
        val job =
            synchronized(recent) {
                if (recent.size > 64) recent.entries.removeAll { now - it.value.first > 1000 }
                recent[command]?.takeIf { now - it.first < 1000 }?.second
                    ?: scope.async(Dispatchers.IO) { shells.run(command, timeoutSeconds) }.also { recent[command] = now to it }
            }
        return job.await()
    }

    override suspend fun stream(
        command: String,
        onLine: (String) -> Unit,
    ) = streams.collect(command, onLine)

    override fun android(name: String): Value =
        when (name) {
            "battery" -> battery(context)
            "power" -> power()
            "device" -> device()
            "system" -> system()
            "network" -> network()
            "media" -> media.value()
            "notifications" -> notifications.value()
            "volume" -> volume.value()
            "alarm" -> alarm.value()
            "audio" -> audio.value()
            "modes" -> modes.value()
            "sim" -> sim.value()
            "airpods" -> airpods.value()
            "apps" -> apps()
            "agents" -> agents()
            "recent" -> recent()
            "drawer" -> drawer()
            "modifiers" -> modifiers()
            else -> throw WidgetError("unknown android source $name")
        }

    /** One flow per source, however many widgets read it: each built its own, so the drawer's list was made once for each. */
    internal val shared = HashMap<String, Flow<Value>?>()

    override fun androidUpdates(name: String): Flow<Value>? =
        shared.getOrPut(name) { updatesOf(name)?.shareIn(scope, SharingStarted.WhileSubscribed(0, 0), replay = 1) }

    override fun androidImage(src: String) = media.art(src)

    override fun speechUpdates(owner: Any) = runtime.dictation.updates(owner)

    override fun speech(
        owner: Any,
        word: String,
    ) = runtime.dictation.act(owner, word)

    override fun heard(owner: Any) = runtime.dictation.heard(owner)

    /** Apps by package, in the drawer's order: a widget listing every app asks for each one's icon, and a scan per icon was O(n²). */
    internal val appsByPackage by derivedStateOf { runtime.androidApps.apps.groupBy { it.component.packageName } }

    /**
     * An app's icon as the drawer shows it (its silhouette with monochrome icons), badge included. By package, the launcher's
     * own profile first; `pkg@work` and `pkg@clone` ask for the copy in a work profile or a clone profile, and nothing else.
     */
    override fun appIcon(pkg: String): ImageBitmap? {
        val apps = runtime.androidApps
        val copies = appsByPackage[pkg.substringBefore('@')] ?: return null
        val app =
            when (pkg.substringAfter('@', "")) {
                "work" -> copies.firstOrNull { it.work }
                "clone" -> copies.firstOrNull { it.clone }
                "" -> copies.firstOrNull { it.profile == null } ?: copies.first()
                else -> null
            } ?: return null
        val key = androidAppKey(app.component, app.profile)
        return if (LauncherStyle.monochromeIcons) apps.masks[key] else apps.icons[key]
    }

    override fun launcherIcon(key: String) =
        offered[key]?.let { (_, s) -> if (LauncherStyle.monochromeIcons) s.mask else s.icon } ?: appIconOf(runtime, key, LauncherStyle.monochromeIcons)

    /**
     * Shortcuts handed out by shortcuts(...), by the key they got ("x:3"): open(...), appAction("pin", ...) and
     * `icon:` take it. Each keeps the menu it came from, which opens and pins it as the drawer's own menu does.
     */
    internal val offered = ConcurrentHashMap<String, Pair<ShortcutMenu, OfferedShortcut>>()
    internal var offeredCount = 0

    override fun shortcuts(
        key: String,
        done: (Value) -> Unit,
    ) {
        val app = (hitOf(key) as? AppHit.Android)?.app
        val menu = app?.let { appHandlers?.shortcuts?.invoke(it) } ?: return done(Lst(emptyList()))
        scope.launch {
            val list = withContext(Dispatchers.IO) { runCatching { menu.load() }.getOrDefault(emptyList()) }
            // Only the latest few menus' keys stay: a key from a menu long closed opens nothing.
            if (offered.size > MAX_OFFERED) offered.clear()
            done(
                Lst(
                    list.map { s ->
                        val k = "x:" + offeredCount++
                        offered[k] = menu to s
                        Obj(mapOf("key" to Str(k), "name" to Str(s.label), "icon" to Str("icon:$k")))
                    },
                ),
            )
        }
    }

    override fun terminal(
        command: String?,
        fontSize: Double?,
    ) = runtime.terminals.create(command, fontSize)

    /** A page for a Browser node: the tile draws it, so nothing runs until it shows. */
    override fun browser(
        url: String?,
        js: Boolean,
        zoom: Double,
    ) = EmbeddedBrowser(runtime.terminals, url, js, zoom)

    // Resolved again for every read, so a folder swapped for a link out of Linux isn't followed.
    override fun fileUpdates(path: String) = watchFile { guestFile(path) }

    override fun guestFile(path: String): File? {
        val p = if (path.startsWith("~/")) Proot.GUEST_HOME + "/" + path.removePrefix("~/") else path
        return proot.guestFile(p)
    }

    /**
     * What a fetch shows about the phone, all from Android, so it works without Linux:
     * kernel, uptime, memory, storage, CPU, display, build, locale and the launcher itself.
     */
    /** Max clock over the cores in kHz, read once: it doesn't change, and system() runs every interval. Some phones don't let apps read it. */
    internal val maxFreq by lazy {
        (0 until java.lang.Runtime.getRuntime().availableProcessors()).mapNotNull { i ->
            runCatching { File("/sys/devices/system/cpu/cpu$i/cpufreq/cpuinfo_max_freq").readText().trim().toLong() }.getOrNull()
        }.maxOrNull()
    }

    /** Runs a widget action: terminal, app, run, url, launcher, media, volume, notification, ... */
    override fun act(
        name: String,
        args: List<Value>,
        done: () -> Unit,
    ) {
        // A value still loading (…) would otherwise open, copy or run the text "null".
        if (args.firstOrNull() == Null) return
        val arg = args.firstOrNull()?.toString().orEmpty()
        if (name == "run") return run(arg) { done() }
        // Keys go out as they're pressed, many a second while one repeats: nothing to refresh after them.
        when (name) {
            "pressKey" -> return KeyNames.combo(arg)?.let { runtime.keyboard.flush(); runtime.keyboard.press(it) } ?: Unit
            "typeText" -> return runtime.keyboard.run { flush(); type(arg) }
            "latch" -> return runtime.keyboard.latch(arg, args.getOrNull(1).textOrNull())
            "pickImages" -> return runtime.keyboard.pickImages()
            // Nothing to refresh: the source follows the grant itself.
            "location" -> return runtime.location.request()
            "calendar" ->
                return when {
                    arg == "request" -> runtime.calendar.request()
                    // An event still loading (…) would open today instead.
                    args.getOrNull(1) == Null -> Unit
                    else -> runtime.calendar.open(args.getOrNull(1))
                }
        }
        when (name) {
            // Named after the command (btop, dua, ...) unless the widget passes a name.
            "terminal" -> runtime.terminal("$arg; exec bash", args.getOrNull(1)?.toString() ?: arg.substringBefore(' '))
            "app" -> runtime.launch(arg)
            // Any scheme an app handles: tel:, geo:, mailto:, ... One nothing handles mustn't crash the launcher.
            "url" -> if (!context.openUrl(arg)) Toast.makeText(context, context.getString(R.string.widgets_no_app_opens, arg), Toast.LENGTH_SHORT).show()
            "launcher" -> launcherAction?.invoke(arg)
            "media" -> media.control(arg, args.getOrNull(1))
            "volume" -> volume.control(args[0], args.getOrNull(1).textOrNull())
            "notification" -> notifications.control(arg, args.getOrNull(1).textOrNull(), args.getOrNull(2))
            "settings" -> panels.open(arg, media.playingPackage())
            "androidApp" -> openAndroidApp(arg)
            "copy" -> copy(arg)
            "notify" -> notify(arg, args.getOrNull(1).textOrNull())
            "torch" -> modes.torch(args[0])
            "audio" -> audio.control(arg)
            "airpods" -> airpods.control(arg, args.getOrNull(1))
            // Notification access lets the launcher switch it; without it, the setting that grants it. Granted but not
            // bound yet: Android's own DND setting this time, while the listener binds again for the next tap.
            "dnd" ->
                when {
                    !media.granted -> media.openAccessSettings()
                    !modes.dnd(args[0]) { panels.open("dnd") } -> {
                        media.reconnect()
                        panels.open("dnd")
                    }
                }
            "share" -> share(arg)
            // Android's own touch feedback effects, so the user's setting still decides; a word from a value it doesn't
            // know is medium, as haptic() was before it took one.
            "haptic" ->
                view?.performHapticFeedback(
                    when (args.firstOrNull().textOrNull()) {
                        "light" -> HapticFeedbackConstants.CLOCK_TICK
                        "strong" -> HapticFeedbackConstants.LONG_PRESS
                        else -> HapticFeedbackConstants.VIRTUAL_KEY
                    },
                )
            "open" -> openApp(arg)
            "ask" -> ask(arg, args.getOrNull(1).textOrNull())
            "appAction" -> args.getOrNull(1).textOrNull()?.let { appAction(arg, it) }
            "workApps" -> workApps(arg)
        }
        // Anything the action changed should show up without waiting for the next interval.
        scope.launch {
            delay(500)
            done()
        }
    }

    override fun run(
        command: String,
        done: (ShellResult?) -> Unit,
    ) {
        // Never retried: a shell dying mid-command must not run a side effect twice.
        scope.launch { done(runCatching { actionShell.run(command, 30, retry = false) }.getOrNull()) }
    }

    override suspend fun http(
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

    override suspend fun webSocket(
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

    /** WebSocket connections open now, all widgets together. */
    internal val webSockets = AtomicInteger()

    override fun seal(plain: ByteArray) = SecretBox.seal(plain)

    override fun unseal(sealed: ByteArray) = SecretBox.unseal(sealed)

    /** Web images and sounds on disk, by the SHA-256 of their URL. */
    internal val fileCache by lazy { File(context.cacheDir, "owl-files") }

    /** One download per URL at a time: 48 thumbnails from one file ask for each image once. */
    internal val fileLocks = ConcurrentHashMap<String, Mutex>()

    /** When a URL last failed, in elapsed milliseconds, so a widget offline doesn't ask again on every update. */
    internal val fileFailed = ConcurrentHashMap<String, Long>()

    override suspend fun remoteFile(url: String): File? {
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

    /** What each widget is playing; main thread only. */
    internal val players = HashMap<Any, MediaPlayer>()

    /** Spoken or played like media: it follows the media volume, and other audio ducks under it. */
    internal val soundAttributes by lazy {
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    }
    internal val soundFocus by lazy {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(soundAttributes).build()
    }

    override fun sound(
        owner: Any,
        file: File?,
        bytes: ByteArray?,
        failed: (String) -> Unit,
    ) {
        scope.launch(Dispatchers.Main) {
            val audio = context.getSystemService(AudioManager::class.java)
            fun release(p: MediaPlayer) {
                if (players[owner] === p) players.remove(owner)
                p.release()
                if (players.isEmpty()) audio.abandonAudioFocusRequest(soundFocus)
            }
            players[owner]?.let(::release)
            if (file == null && bytes == null) return@launch
            val p = MediaPlayer()
            try {
                p.setAudioAttributes(soundAttributes)
                if (file != null) p.setDataSource(file.path) else p.setDataSource(BytesSource(bytes!!))
                p.setOnPreparedListener {
                    if (players[owner] !== it) return@setOnPreparedListener
                    audio.requestAudioFocus(soundFocus)
                    it.start()
                }
                p.setOnCompletionListener(::release)
                p.setOnErrorListener { mp, what, _ ->
                    failed("not a sound Android can play (error $what)")
                    release(mp)
                    true
                }
                players[owner] = p
                p.prepareAsync()
            } catch (e: Exception) {
                failed(e.message ?: e.toString())
                release(p)
            }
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
