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

internal fun WidgetServices.updatesOf(name: String): Flow<Value>? =
    when (name) {
        "media" -> media.updates()
        "notifications" -> notifications.updates()
        "volume" -> volume.updates()
        "alarm" -> alarm.updates()
        "audio" -> audio.updates()
        "modes" -> modes.updates()
        "sim" -> sim.updates()
        "motion" -> motion.updates()
        "location" -> runtime.location.updates()
        "calendar" -> runtime.calendar.updates()
        "airpods" -> airpods.updates()
        // Both read Compose state: the app list and its usage, the installed agents and the one picked.
        // The apps are up to a thousand values made on each change, as the drawer's are: not on the main thread.
        "apps" -> snapshotFlow { apps() }.flowOn(Dispatchers.Default)
        "agents" -> snapshotFlow { agents() }
        "recent" -> snapshotFlow { recent() }
        "modifiers" -> snapshotFlow { modifiers() }
        // Linux's state is a flow of its own, not Compose state: a change of its word starts the drawer's anew.
        "drawer" -> runtime.bootstrap.state.map(this@updatesOf::linuxWord).distinctUntilChanged().flatMapLatest { snapshotFlow { drawer() } }
            // The first at once, then the latest at most every DRAWER_EVERY_MS.
            .conflate()
            .transform {
                emit(it)
                delay(DRAWER_EVERY_MS)
            }
            // Hundreds of apps, made into values on each change: not on the main thread. All it reads is Compose state.
            .flowOn(Dispatchers.Default)
        "battery" ->
            callbackFlow {
                // The broadcast is sticky: registering delivers the current state at once.
                val receiver = context.registerNotExported(IntentFilter(Intent.ACTION_BATTERY_CHANGED)) { trySend(battery(context)) }
                awaitClose { context.unregisterReceiver(receiver) }
            }.distinctUntilChanged()
        else -> null
    }

/** "work" or "clone" for an app in a profile beside the launcher's own, as the drawer marks it; null for its own. */
internal fun WidgetServices.profileKind(user: UserHandle): String? =
    if (user == Process.myUserHandle()) null else profileKind(context.getSystemService(UserManager::class.java).getSerialNumberForUser(user))

/** As above, by [profile]'s serial number (see [com.bellatrixos.apps.AndroidApp.profile]): no binder call. */
internal fun WidgetServices.profileKind(profile: Long?): String? = profile?.let { if (runtime.androidApps.cloned(it)) "clone" else "work" }

/** The phone itself, which the guest can't identify: it has no DMI tables, and /system isn't mounted. */
internal fun WidgetServices.device(): Value =
    Obj(
        mapOf(
            "model" to Str(Build.MODEL),
            "maker" to Str(Build.MANUFACTURER.replaceFirstChar { it.uppercase() }),
            "android" to Str(Build.VERSION.RELEASE),
            "sdk" to Num(Build.VERSION.SDK_INT.toDouble()),
            "soc" to Str(if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL.takeUnless { it == Build.UNKNOWN }.orEmpty() else ""),
        ),
    )

/**
 * Bytes sent and received since boot, as Android counts them for every app (no permission needed), with when they
 * were read: a widget's rate is the change in bytes over the change in [SystemClock.elapsedRealtime], whatever the
 * gap. A phone that doesn't keep a counter answers -1 for it, null here.
 */
internal fun WidgetServices.network(): Value {
    fun bytes(v: Long) = if (v == TrafficStats.UNSUPPORTED.toLong()) Null else Num(v.toDouble())
    return Obj(
        mapOf(
            "rx" to bytes(TrafficStats.getTotalRxBytes()),
            "tx" to bytes(TrafficStats.getTotalTxBytes()),
            "mobileRx" to bytes(TrafficStats.getMobileRxBytes()),
            "mobileTx" to bytes(TrafficStats.getMobileTxBytes()),
            "uptime" to Num(SystemClock.elapsedRealtime() / 1000.0),
        ),
    )
}

internal fun WidgetServices.system(): Value {
    val memory = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
    val data = StatFs(Environment.getDataDirectory().path)
    val display = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
    val mode = display?.mode
    fun num(v: Long) = Num(v.toDouble())
    return Obj(
        mapOf(
            "kernel" to Str(System.getProperty("os.version").orEmpty()),
            "uptime" to num(SystemClock.elapsedRealtime() / 1000),
            "memory" to Obj(mapOf("total" to num(memory.totalMem), "used" to num(memory.totalMem - memory.availMem), "available" to num(memory.availMem))),
            "storage" to Obj(mapOf("total" to num(data.totalBytes), "used" to num(data.totalBytes - data.availableBytes), "free" to num(data.availableBytes))),
            "cpu" to
                Obj(
                    mapOf(
                        "soc" to Str(if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL.takeUnless { it == Build.UNKNOWN }.orEmpty() else ""),
                        "maker" to Str(if (Build.VERSION.SDK_INT >= 31) Build.SOC_MANUFACTURER.takeUnless { it == Build.UNKNOWN }.orEmpty() else ""),
                        "hardware" to Str(Build.HARDWARE),
                        "cores" to num(java.lang.Runtime.getRuntime().availableProcessors().toLong()),
                        "abi" to Str(Build.SUPPORTED_ABIS.firstOrNull().orEmpty()),
                        "maxMhz" to (maxFreq?.let { num(it / 1000) } ?: Null),
                    ),
                ),
            "display" to
                Obj(
                    mapOf(
                        "width" to (mode?.let { num(it.physicalWidth.toLong()) } ?: Null),
                        "height" to (mode?.let { num(it.physicalHeight.toLong()) } ?: Null),
                        "hz" to (mode?.let { Num(Math.round(it.refreshRate).toDouble()) } ?: Null),
                        "dpi" to num(context.resources.displayMetrics.densityDpi.toLong()),
                    ),
                ),
            "build" to Str(Build.DISPLAY),
            "codename" to Str(Build.DEVICE),
            "patch" to Str(Build.VERSION.SECURITY_PATCH),
            "locale" to Str(java.util.Locale.getDefault().toLanguageTag()),
            "timezone" to Str(java.util.TimeZone.getDefault().id),
            "launcher" to Str(BuildConfig.VERSION_NAME),
            "theme" to (runtime.themes.current?.title?.let(::Str) ?: Null),
            "apps" to num(runtime.androidApps.apps.size.toLong()),
        ),
    )
}

internal fun WidgetServices.soundImpl(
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
