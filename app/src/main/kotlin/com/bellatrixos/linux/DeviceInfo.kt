package com.bellatrixos.linux

import android.app.ActivityManager
import android.app.usage.StorageStatsManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaCodecList
import android.media.MediaDrm
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES20
import android.os.BatteryManager
import android.os.Build
import android.os.Debug
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock
import android.os.storage.StorageManager
import android.telephony.TelephonyManager
import android.util.DisplayMetrics
import android.view.Display
import android.view.Surface
import android.view.WindowManager
import com.bellatrixos.widgets.lang.Lst
import com.bellatrixos.widgets.lang.Null
import com.bellatrixos.widgets.lang.Num
import com.bellatrixos.widgets.lang.Obj
import com.bellatrixos.widgets.lang.Str
import com.bellatrixos.widgets.lang.Value
import com.bellatrixos.widgets.lang.bool
import java.io.File
import java.net.NetworkInterface
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Deep Android hardware, telemetry and system collector (DevCheck-level) built strictly on public Android APIs,
 * read-only system properties and whatever /proc and /sys files the app process is allowed to read.
 *
 * Used by both [PhoneBridge] (`bellatrix sysinfo [section]`, enriched `bellatrix battery`) and [ProcShim]
 * (live `/proc/stat`, `/proc/loadavg`, `/proc/net/dev`, `/proc/vmstat`, `/sys/class/{power_supply,thermal,hwmon,net,kgsl}`
 * and `/run/user/0/bellatrix/sysinfo.json`).
 */
class DeviceInfo(
    internal val context: Context,
    internal val gpuState: (() -> Map<String, Value>)? = null,
) {
    /** Fast live telemetry snapshot fed into [ProcShim] and `/run/user/0/bellatrix/sysinfo.json` every ~1s. */
    data class LiveCpu(
        val cores: Int,
        val onlineCores: Int,
        val totalUsagePct: Double,
        val policyUsages: List<Pair<List<Int>, Double>>,
        val curFreqsKHz: Map<Int, Long>,
        val maxFreqsKHz: Map<Int, Long>,
        val modelName: String,
    )

    data class LiveNetIface(
        val name: String,
        val rxBytes: Long,
        val txBytes: Long,
        val rxPackets: Long,
        val txPackets: Long,
        val operState: String,
        val mtu: Int,
        val linkMbps: Int,
        val isWireless: Boolean,
    )

    data class LiveBattery(
        val level: Int,
        val scale: Int,
        val charging: Boolean,
        val statusWord: String,
        val sysfsStatus: String,
        val plugged: String?,
        val health: String?,
        val sysfsHealth: String,
        val technology: String?,
        val tempC: Double?,
        val voltageV: Double?,
        val currentMa: Int?,
        val currentAvgMa: Int?,
        val watts: Double?,
        val chargeCounterMah: Int?,
        val energyCounterNwh: Long?,
        val designCapacityMah: Int?,
        val cycles: Int?,
        val chargeTimeS: Long?,
        val maxCurrentMa: Int?,
        val maxVoltageV: Double?,
        val present: Boolean,
        val powerSaveMode: Boolean,
        val doze: Boolean,
        val interactive: Boolean,
    )

    data class LiveThermalZone(
        val index: Int,
        val type: String,
        val tempC: Double,
    )

    data class LiveGpu(
        val model: String?,
        val busyPct: Double?,
        val curFreqHz: Long?,
        val maxFreqHz: Long?,
        val tempC: Double?,
    )

    data class LiveSnapshot(
        val timestampMs: Long,
        val cpu: LiveCpu,
        val memInfoKb: Map<String, Long>,
        val battery: LiveBattery,
        val thermalStatus: String,
        val thermalHeadroom: Double?,
        val thermalZones: List<LiveThermalZone>,
        val netIfaces: List<LiveNetIface>,
        val activeTransport: String,
        val gpu: LiveGpu,
        val uptimeS: Double,
        val deepSleepS: Double,
    )

    // --- Cached time_in_state state for delta-based real CPU utilization ---
    internal val timeStateLock = Any()
    internal val lastPolicyTicks = HashMap<String, Pair<Long, Long>>() // policyName -> (weightedActive, total)

    // --- Cached slow/static probes ---
    internal val cachedEglGpu: Map<String, Value> by lazy { probeEglGpu() }
    internal val cachedWidevine: Map<String, Value> by lazy { probeWidevine() }
    internal val cachedDesignCapacityMah: Int? by lazy { probeDesignCapacityMah() }
    internal val cachedCpuStatic: CpuStatic by lazy { probeCpuStatic() }
    internal val cachedSystemProps: Map<String, String> by lazy { probeSystemProps() }

    /** Reads a live snapshot cheaply (no Camera/Codec/Sensor/EGL enumeration). */
    fun liveSnapshot(): LiveSnapshot {
        val now = System.currentTimeMillis()
        val uptimeS = SystemClock.elapsedRealtime() / 1000.0
        val awakeS = SystemClock.uptimeMillis() / 1000.0
        val deepSleepS = (uptimeS - awakeS).coerceAtLeast(0.0)
        return LiveSnapshot(
            timestampMs = now,
            cpu = collectLiveCpu(),
            memInfoKb = readMemInfoKb(),
            battery = collectLiveBattery(),
            thermalStatus = readThermalStatus(),
            thermalHeadroom = readThermalHeadroom(1),
            thermalZones = readThermalZones(),
            netIfaces = readLiveNetIfaces(),
            activeTransport = activeTransportName(),
            gpu = collectLiveGpu(),
            uptimeS = uptimeS,
            deepSleepS = deepSleepS,
        )
    }

    /** Full or sectioned JSON object for `bellatrix sysinfo [section]`. */
    fun query(section: String?): Value {
        val key = section?.lowercase(Locale.ROOT)?.trim().orEmpty().ifEmpty { "all" }
        return when (key) {
            "all" ->
                Obj(
                    mapOf(
                        "system" to systemObj(),
                        "cpu" to cpuObj(),
                        "gpu" to gpuObj(),
                        "memory" to memoryObj(),
                        "storage" to storageObj(),
                        "battery" to batteryObj(),
                        "thermal" to thermalObj(),
                        "network" to networkObj(),
                        "display" to displayObj(),
                        "sensors" to sensorsLst(),
                        "cameras" to camerasLst(),
                        "audio" to audioObj(),
                        "codecs" to codecsObj(),
                    ),
                )
            "system" -> systemObj()
            "cpu" -> cpuObj()
            "gpu" -> gpuObj()
            "memory", "mem", "ram" -> memoryObj()
            "storage", "disk" -> storageObj()
            "battery", "bat", "power" -> batteryObj()
            "thermal", "temps", "temp" -> thermalObj()
            "network", "net" -> networkObj()
            "display", "screen" -> displayObj()
            "sensors" -> sensorsLst()
            "cameras", "camera" -> camerasLst()
            "audio" -> audioObj()
            "codecs", "codec" -> codecsObj()
            else -> throw IllegalArgumentException(
                "unknown section '$section' (use: all, system, cpu, gpu, memory, storage, battery, thermal, network, display, sensors, cameras, audio, codecs)",
            )
        }
    }

    /** Compact live JSON snapshot for `/run/user/0/bellatrix/sysinfo.json` (read by btop / fastfetch / scripts). */
    fun liveJson(
        snap: LiveSnapshot,
        load1: Double,
        load5: Double,
        load15: Double,
    ): String {
        val obj =
            Obj(
                mapOf(
                    "ts" to num(snap.timestampMs / 1000.0),
                    "uptime" to num(round2(snap.uptimeS)),
                    "deepSleep" to num(round2(snap.deepSleepS)),
                    "loadavg" to Lst(listOf(num(round2(load1)), num(round2(load5)), num(round2(load15)))),
                    "soc" to str(cachedCpuStatic.socName),
                    "model" to str(Build.MODEL),
                    "manufacturer" to str(Build.MANUFACTURER),
                    "androidVersion" to str(Build.VERSION.RELEASE),
                    "sdkInt" to num(Build.VERSION.SDK_INT),
                    "cpu" to
                        Obj(
                            mapOf(
                                "name" to str(snap.cpu.modelName),
                                "cores" to num(snap.cpu.cores),
                                "online" to num(snap.cpu.onlineCores),
                                "usage" to num(round1(snap.cpu.totalUsagePct)),
                                "freqsMHz" to Lst((0 until snap.cpu.cores).map { c -> snap.cpu.curFreqsKHz[c]?.let { num(it / 1000) } ?: Null }),
                                "maxFreqsMHz" to Lst((0 until snap.cpu.cores).map { c -> snap.cpu.maxFreqsKHz[c]?.let { num(it / 1000) } ?: Null }),
                            ),
                        ),
                    "gpu" to
                        Obj(
                            mapOf(
                                "model" to optStr(snap.gpu.model ?: cachedEglGpu["renderer"]?.toString()?.takeIf { it != "null" }),
                                "busy" to optNum(snap.gpu.busyPct?.let(::round1)),
                                "freqMHz" to optNum(snap.gpu.curFreqHz?.let { it / 1_000_000L }),
                                "maxFreqMHz" to optNum(snap.gpu.maxFreqHz?.let { it / 1_000_000L }),
                                "temp" to optNum(snap.gpu.tempC?.let(::round1)),
                            ),
                        ),
                    "battery" to batteryToObj(snap.battery),
                    "thermal" to
                        Obj(
                            mapOf(
                                "status" to str(snap.thermalStatus),
                                "headroom" to optNum(snap.thermalHeadroom?.let(::round2)),
                                "zones" to
                                    Lst(
                                        snap.thermalZones.map { z ->
                                            Obj(mapOf("id" to num(z.index), "type" to str(z.type), "temp" to num(round1(z.tempC))))
                                        },
                                    ),
                            ),
                        ),
                    "network" to
                        Obj(
                            mapOf(
                                "transport" to str(snap.activeTransport),
                                "interfaces" to
                                    Lst(
                                        snap.netIfaces.map { i ->
                                            Obj(
                                                mapOf(
                                                    "name" to str(i.name),
                                                    "rxBytes" to num(i.rxBytes),
                                                    "txBytes" to num(i.txBytes),
                                                    "rxPackets" to num(i.rxPackets),
                                                    "txPackets" to num(i.txPackets),
                                                    "state" to str(i.operState),
                                                    "mtu" to num(i.mtu),
                                                    "speedMbps" to num(i.linkMbps),
                                                ),
                                            )
                                        },
                                    ),
                            ),
                        ),
                ),
            )
        return com.bellatrixos.widgets.lang.Json.write(obj) ?: "{}"
    }

    /** Enriched `bellatrix battery` payload (preserves all legacy fields and adds power/capacity telemetry). */
    fun batteryObj(): Obj = batteryToObj(collectLiveBattery())

    private fun batteryToObj(b: LiveBattery): Obj =
        Obj(
            mapOf(
                // Legacy fields kept 100% compatible with existing scripts/widgets
                "level" to num(b.level),
                "charging" to bool(b.charging),
                "status" to str(b.statusWord),
                "plugged" to optStr(b.plugged),
                "saver" to bool(b.powerSaveMode),
                "temp" to optNum(b.tempC),
                "voltage" to optNum(b.voltageV),
                "health" to optStr(b.health),
                "technology" to optStr(b.technology),
                "cycles" to optNum(b.cycles),
                // DevCheck-level fields
                "scale" to num(b.scale),
                "present" to bool(b.present),
                "current" to optNum(b.currentMa),
                "currentAvg" to optNum(b.currentAvgMa),
                "watts" to optNum(b.watts),
                "chargeCounter" to optNum(b.chargeCounterMah),
                "energyCounter" to optNum(b.energyCounterNwh),
                "designCapacity" to optNum(b.designCapacityMah),
                "chargeTime" to optNum(b.chargeTimeS),
                "maxCurrent" to optNum(b.maxCurrentMa),
                "maxVoltage" to optNum(b.maxVoltageV),
                "doze" to bool(b.doze),
                "interactive" to bool(b.interactive),
            ),
        )
}
