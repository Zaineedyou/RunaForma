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

/**
 * Launchable Android apps for `source a = android.apps`, updated as apps come and go and are opened, each `{key, name, package, component, profile, system, icon, score, last}`.
 * `key` is [com.bellatrixos.apps.AndroidApp.key], unique across profiles, for `androidApp(a.key)`; `profile` is `work` or
 * `clone` as on notifications, else null; `icon` is the `app:` src for that copy. `score` and `last` are what the
 * search ranks by ([com.bellatrixos.apps.AppUsage]), so a widget can rank apps the same way.
 */
internal fun WidgetServices.apps(): Value =
    Lst(
        runtime.androidApps.apps.take(Builtins.MAX_LIST).map { app ->
            val kind = profileKind(app.profile)
            val usage = "a:" + app.key
            Obj(
                mapOf(
                    "key" to Str(app.key),
                    "name" to Str(app.label),
                    "package" to Str(app.component.packageName),
                    "component" to Str(app.component.flattenToShortString()),
                    "profile" to (kind?.let(::Str) ?: Null),
                    "system" to bool(app.system),
                    "icon" to Str("app:${app.component.packageName}${kind?.let { "@$it" } ?: ""}"),
                    "score" to Num(Math.round(runtime.usage.score(usage) * 10.0) / 10.0),
                    "last" to (runtime.usage.last(usage)?.let { Num((it / 1000).toDouble()) } ?: Null),
                ),
            )
        },
    )

/**
 * The coding agents installed in Linux, for `source ag = android.agents`: `{default, installed}`, each agent
 * `{bin, name, description, command, key, icon}`. `default` is the one the prompt bar asks (null with none
 * installed) and the one `ask(text)` asks. `key` is its drawer entry's, for `open(...)`, and `icon` its logo.
 */
internal fun WidgetServices.agents(): Value {
    fun agent(a: Agent): Value {
        // The drawer entry AgentStore.managed() writes for it.
        val key = "l:agent-${a.bin}"
        return Obj(
            mapOf(
                "bin" to Str(a.bin),
                "name" to Str(a.name),
                "description" to Str(context.getString(a.description)),
                "command" to Str(a.command),
                "key" to Str(key),
                "icon" to Str("icon:$key"),
            ),
        )
    }
    val store = runtime.agents
    return Obj(mapOf("default" to (store.default?.let(::agent) ?: Null), "installed" to Lst(store.installed.map(::agent))))
}

/**
 * The recent apps strip's apps for `source r = android.recent`, last opened first: Android and Linux apps, owl
 * apps and shortcuts, each `{key, kind, name, icon, score, last}`. `kind` is `android`, `linux`, `owl` or
 * `shortcut`; `open(r.key)` opens one and `icon` is its `icon:` src. Like the strip it reorders only once
 * home is out of sight, so a tap doesn't move what's under the finger.
 */
internal fun WidgetServices.recent(): Value =
    Lst(
        recentApps(runtime, Builtins.MAX_LIST).map { hit ->
            Obj(
                mapOf(
                    "key" to Str(hit.key),
                    "kind" to Str(hit.kind),
                    "name" to Str(hit.label),
                    "icon" to Str("icon:" + hit.key),
                    "score" to Num(Math.round(runtime.usage.score(hit.key) * 10.0) / 10.0),
                    "last" to (runtime.usage.last(hit.key)?.let { Num((it / 1000).toDouble()) } ?: Null),
                ),
            )
        },
    )

/**
 * The drawer for `source d = android.drawer`: `{apps, linux, monochrome, work, updates}`. `apps` is every app in the drawer's
 * order (owl apps, Linux apps, shortcuts, Android apps, then the work profile's shortcuts and apps), each
 * `{key, kind, name, label, icon, hasIcon, initials, profile, alias, paused, dot, actions, score, last}`:
 * - `label` what screen readers say for it ("WhatsApp work"), for an Image's `label`; `profile` as in `android.apps`; `alias` what search matches besides the name ("WhatsApp work");
 * - `dot` whether it has a notification dot;
 * - `paused` for an app in a paused work profile; `actions` the words its long-press menu offers, for appAction(...);
 * - `hasIcon` whether `icon` draws anything yet; without, the drawer shows `initials` on a badge, as it does a
 *   silhouette when `monochrome`.
 * `linux` is "installed", "installing" or "missing"; `work` is `{paused}` while there's a work profile, else null;
 * `updates` counts the system updates waiting.
 */
internal fun WidgetServices.drawer(): Value {
    val apps = runtime.androidApps
    // Alphabetical, so every section the drawer groups them into reads A-Z whatever order each source lists in.
    val hits =
        (runtime.widgets.apps().map { AppHit.Owl(it) } + runtime.linuxApps.apps.filter { !it.id.startsWith("agent-") }.map { AppHit.Linux(it) } +
            apps.shortcuts.filter { !it.work }.map { AppHit.Shortcut(it) } + apps.apps.filter { !it.work }.map { AppHit.Android(it) } +
            apps.shortcuts.filter { it.work }.map { AppHit.Shortcut(it) } + apps.apps.filter { it.work }.map { AppHit.Android(it) })
            .sortedBy { it.label.lowercase() }
    val list =
        hits.take(Builtins.MAX_LIST).map { hit ->
            val dot = hit.hasDot
            Obj(
                mapOf(
                    "key" to Str(hit.key),
                    "kind" to Str(hit.kind),
                    "name" to Str(hit.label),
                    "label" to Str(if (dot) context.getString(R.string.home_app_has_notifications, hit.spoken) else hit.spoken),
                    "dot" to bool(dot),
                    "icon" to Str("icon:" + hit.key),
                    "profile" to (hit.profileKind?.let(::Str) ?: Null),
                    "alias" to (hit.alias?.let(::Str) ?: Null),
                    "paused" to bool(hit.paused(runtime)),
                    // Whether `icon` draws anything: its silhouette, with monochrome icons. Without one, the drawer shows the initials.
                    "hasIcon" to bool(appIconOf(runtime, hit.key, LauncherStyle.monochromeIcons) != null),
                    "initials" to Str(initials(hit.label)),
                    "actions" to Lst(hit.actionWords().map(::Str)),
                    "score" to Num(Math.round(runtime.usage.score(hit.key) * 10.0) / 10.0),
                    "last" to (runtime.usage.last(hit.key)?.let { Num((it / 1000).toDouble()) } ?: Null),
                ),
            )
        }
    val work = if (apps.workProfiles.isEmpty()) Null else Obj(mapOf("paused" to bool(apps.workProfiles.any { apps.paused(it) })))
    // The line around the list, as drawer.border and drawer.border-width in style.toml have it; the list is the file's.
    val line = LauncherStyle.drawerBorder
    return Obj(
        mapOf(
            "apps" to Lst(list),
            "linux" to Str(linuxWord(runtime.bootstrap.state.value)),
            "monochrome" to bool(LauncherStyle.monochromeIcons),
            "work" to work,
            "updates" to Num((runtime.updates.pending?.count ?: 0).toDouble()),
            "border" to Col(null, (line ?: androidx.compose.ui.graphics.Color.Transparent).toArgb()),
            "borderWidth" to Num(LauncherStyle.drawerBorderWidth.value.toDouble()),
        ),
    )
}

/**
 * `source p = android.power every 2s`: the battery's current, charge and the charger, polled, as Android sends no
 * broadcast when the current changes. Phones disagree on units and sign, so they're made the same here.
 */
internal fun WidgetServices.power(): Value {
    val manager = context.getSystemService(BatteryManager::class.java)
    val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
    val charging = status == BatteryManager.BATTERY_STATUS_CHARGING
    val onBattery = (intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) == 0
    // Integer.MIN_VALUE where the phone doesn't say.
    fun property(id: Int) = manager?.getIntProperty(id)?.takeIf { it != Int.MIN_VALUE }
    // Most phones report µA and µAh, some (OnePlus) mA and mAh: with the screen on a phone draws over 20 mA, and a
    // battery holds more than 20 mAh until it's all but empty, so a smaller number is already in milli.
    fun milli(v: Int) = if (abs(v) < 20_000) v.toDouble() else v / 1000.0
    // Into the battery is positive. Some phones say it the other way round, which the direction it must flow shows.
    fun current(id: Int) =
        property(id)?.let(::milli)?.let { if ((charging && it < 0) || (onBattery && it > 0)) -it else it }?.roundToInt()
    val now = current(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
    val voltage = intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)?.takeIf { it > 0 }?.let { it / 1000.0 }
    // Hidden extras most phones fill in while plugged in, in µA and µV, and 0 otherwise.
    fun charger(name: String) = intent?.getIntExtra(name, 0)?.takeIf { it > 0 && !onBattery }
    val chargeTime = if (Build.VERSION.SDK_INT >= 28) manager?.computeChargeTimeRemaining()?.takeIf { it >= 0 } else null
    fun num(v: Number?) = v?.let { Num(it.toDouble()) } ?: Null
    return Obj(
        mapOf(
            "current" to num(now),
            "currentAvg" to num(current(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE)),
            "watts" to num(if (now != null && voltage != null) Math.round(now * voltage / 10.0) / 100.0 else null),
            "charge" to num(property(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)?.takeIf { it > 0 }?.let(::milli)?.roundToInt()),
            "chargeTime" to num(chargeTime?.let { it / 1000 }),
            "maxCurrent" to num(charger("max_charging_current")?.let { (it / 1000.0).roundToInt() }),
            "maxVoltage" to num(charger("max_charging_voltage")?.let { Math.round(it / 100_000.0) / 10.0 }),
        ),
    )
}

/** `source m = android.modifiers`: how the extra keys hold each modifier, `{ctrl, alt, shift}`, each "off", "once" or "locked". */
internal fun WidgetServices.modifiers(): Value = Obj(runtime.keyboard.latches.mapValues { (_, m) -> Str(m.latch.name.lowercase()) })
