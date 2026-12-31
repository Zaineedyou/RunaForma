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

    override fun android(name: String): Value = androidImpl(name)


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
    override fun appIcon(pkg: String): ImageBitmap? = appIconImpl(pkg)

    override fun launcherIcon(key: String) = launcherIconImpl(key)



    /**
     * Shortcuts handed out by shortcuts(...), by the key they got ("x:3"): open(...), appAction("pin", ...) and
     * `icon:` take it. Each keeps the menu it came from, which opens and pins it as the drawer's own menu does.
     */
    internal val offered = ConcurrentHashMap<String, Pair<ShortcutMenu, OfferedShortcut>>()
    internal var offeredCount = 0

    override fun shortcuts(
        key: String,
        done: (Value) -> Unit,
    ) = shortcutsImpl(key, done)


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
    ) = actImpl(name, args, done)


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
    ): ShellResult = httpImpl(url, headers, timeoutSeconds, body, method, pin)

    override suspend fun webSocket(
        url: String,
        headers: Map<String, String>,
        pin: String?,
        opened: ((String) -> Boolean) -> Unit,
        onText: (String) -> Unit,
        onBinary: () -> Unit,
    ) = webSocketImpl(url, headers, pin, opened, onText, onBinary)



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

    override suspend fun remoteFile(url: String): File? = remoteFileImpl(url)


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
    ) = soundImpl(owner, file, bytes, failed)


}
