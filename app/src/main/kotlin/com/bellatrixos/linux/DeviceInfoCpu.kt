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
import com.bellatrixos.linux.DeviceInfo.LiveBattery
import com.bellatrixos.linux.DeviceInfo.LiveCpu
import com.bellatrixos.linux.DeviceInfo.LiveGpu
import com.bellatrixos.linux.DeviceInfo.LiveNetIface
import com.bellatrixos.linux.DeviceInfo.LiveSnapshot
import com.bellatrixos.linux.DeviceInfo.LiveThermalZone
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

// -------------------------------------------------------------------------
// CPU / SoC
// -------------------------------------------------------------------------

internal data class CpuStatic(
    val socManufacturer: String?,
    val socModel: String?,
    val socName: String,
    val hardware: String?,
    val board: String?,
    val bogomips: String?,
    val features: List<String>,
    val coreParts: Map<Int, String>,
    val coreImpls: Map<Int, String>,
    val coreArchs: Map<Int, String>,
)

internal fun DeviceInfo.probeCpuStatic(): CpuStatic {
    val lines = readLines("/proc/cpuinfo")
    var currentCpu = -1
    var hardware: String? = null
    var bogomips: String? = null
    var features: List<String> = emptyList()
    val coreParts = HashMap<Int, String>()
    val coreImpls = HashMap<Int, String>()
    val coreArchs = HashMap<Int, String>()
    var modelName: String? = null

    for (raw in lines) {
        val idx = raw.indexOf(':')
        if (idx < 0) continue
        val k = raw.substring(0, idx).trim().lowercase(Locale.ROOT)
        val v = raw.substring(idx + 1).trim()
        when (k) {
            "processor" -> currentCpu = v.toIntOrNull() ?: currentCpu
            "hardware" -> if (hardware.isNullOrBlank() && v.isNotBlank()) hardware = v
            "model name" -> if (modelName.isNullOrBlank() && v.isNotBlank()) modelName = v
            "bogomips" -> if (bogomips == null && v.isNotBlank()) bogomips = v
            "features", "flags" -> if (features.isEmpty() && v.isNotBlank()) features = v.split(Regex("\\s+")).filter { it.isNotBlank() }
            "cpu part" -> if (currentCpu >= 0) coreParts[currentCpu] = v
            "cpu implementer" -> if (currentCpu >= 0) coreImpls[currentCpu] = v
            "cpu architecture" -> if (currentCpu >= 0) coreArchs[currentCpu] = v
        }
    }

    val socMfg =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Build.SOC_MANUFACTURER.takeIf { it.isNotBlank() && it != Build.UNKNOWN }
        } else {
            null
        } ?: cachedSystemProps["ro.soc.manufacturer"]?.takeIf { it.isNotBlank() }

    val socModel =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Build.SOC_MODEL.takeIf { it.isNotBlank() && it != Build.UNKNOWN }
        } else {
            null
        } ?: cachedSystemProps["ro.soc.model"]?.takeIf { it.isNotBlank() }
            ?: cachedSystemProps["ro.hardware.chipname"]?.takeIf { it.isNotBlank() }
            ?: cachedSystemProps["ro.board.platform"]?.takeIf { it.isNotBlank() }

    val hw = hardware ?: Build.HARDWARE.takeIf { it.isNotBlank() && it != Build.UNKNOWN }
    val board = Build.BOARD.takeIf { it.isNotBlank() && it != Build.UNKNOWN }
    val socName = socDisplayName(socMfg, socModel, hw, modelName)
    return CpuStatic(
        socManufacturer = socMfg,
        socModel = socModel,
        socName = socName,
        hardware = hw,
        board = board,
        bogomips = bogomips,
        features = features,
        coreParts = coreParts,
        coreImpls = coreImpls,
        coreArchs = coreArchs,
    )
}

private fun socDisplayName(socMfg: String?, socModel: String?, hw: String?, modelName: String?): String =
        buildString {
            if (!socMfg.isNullOrBlank()) append(socMfg).append(' ')
            when {
                !socModel.isNullOrBlank() -> append(socModel)
                !hw.isNullOrBlank() -> append(hw)
                !modelName.isNullOrBlank() -> append(modelName)
                else -> append("ARM64 SoC")
            }
        }.trim()

internal fun DeviceInfo.collectLiveCpu(): LiveCpu {
    val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
    val curFreqs = HashMap<Int, Long>()
    val maxFreqs = HashMap<Int, Long>()
    var online = 0

    for (c in 0 until cores) {
        val base = "/sys/devices/system/cpu/cpu$c"
        val isOnline = readText("$base/online")?.trim()?.let { it == "1" } ?: true
        if (isOnline) online++
        readText("$base/cpufreq/scaling_cur_freq")?.trim()?.toLongOrNull()?.let { curFreqs[c] = it }
        readText("$base/cpufreq/cpuinfo_max_freq")?.trim()?.toLongOrNull()?.let { maxFreqs[c] = it }
            ?: readText("$base/cpufreq/scaling_max_freq")?.trim()?.toLongOrNull()?.let { maxFreqs[c] = it }
    }

    // Compute frequency-weighted policy utilization from /sys/devices/system/cpu/cpufreq/policy*/stats/time_in_state
    val policyUsages = ArrayList<Pair<List<Int>, Double>>()
    val policyDir = File("/sys/devices/system/cpu/cpufreq")
    val policies = runCatching { policyDir.listFiles { f -> f.isDirectory && f.name.startsWith("policy") } }.getOrNull().orEmpty().sortedBy { it.name }

    var weightedSum = 0.0
    var coreWeight = 0

    for (p in policies) {
        val affected =
            readText("${p.path}/affected_cpus")
                ?.trim()
                ?.split(Regex("\\s+"))
                ?.mapNotNull { it.toIntOrNull() }
                ?.takeIf { it.isNotEmpty() }
                ?: continue
        val maxF =
            readText("${p.path}/cpuinfo_max_freq")?.trim()?.toLongOrNull()
                ?: affected.mapNotNull { maxFreqs[it] }.maxOrNull()
                ?: 1L
        val minF = readText("${p.path}/cpuinfo_min_freq")?.trim()?.toLongOrNull() ?: 0L
        val stateLines = readLines("${p.path}/stats/time_in_state")
        var activeWeighted = 0L
        var totalTicks = 0L
        for (line in stateLines) {
            val parts = line.trim().split(Regex("\\s+"))
            if (parts.size < 2) continue
            val freq = parts[0].toLongOrNull() ?: continue
            val ticks = parts[1].toLongOrNull() ?: continue
            totalTicks += ticks
            // Estimate proportional load from residency above min idle frequency
            val ratio =
                if (maxF > minF) ((freq - minF).toDouble() / (maxF - minF)).coerceIn(0.05, 1.0)
                else 0.5
            activeWeighted += (ticks * ratio * 100.0).toLong()
        }

        val usagePct =
            if (totalTicks > 0L) {
                val prev = synchronized(timeStateLock) { lastPolicyTicks.put(p.name, activeWeighted to totalTicks) }
                if (prev != null && totalTicks > prev.second) {
                    val dAct = (activeWeighted - prev.first).coerceAtLeast(0L)
                    val dTot = (totalTicks - prev.second).coerceAtLeast(1L)
                    (dAct.toDouble() / dTot.toDouble()).coerceIn(0.0, 100.0)
                } else {
                    // First sample fallback: instantaneous frequency ratio
                    val cur = affected.mapNotNull { curFreqs[it] }.average().takeIf { !it.isNaN() } ?: minF.toDouble()
                    if (maxF > minF) (((cur - minF) / (maxF - minF)) * 100.0).coerceIn(0.0, 100.0) else 0.0
                }
            } else {
                val cur = affected.mapNotNull { curFreqs[it] }.average().takeIf { !it.isNaN() } ?: minF.toDouble()
                if (maxF > minF) (((cur - minF) / (maxF - minF)) * 100.0).coerceIn(0.0, 100.0) else 0.0
            }

        policyUsages += affected to usagePct
        weightedSum += usagePct * affected.size
        coreWeight += affected.size
    }

    val totalUsage =
        if (coreWeight > 0) {
            (weightedSum / coreWeight).coerceIn(0.0, 100.0)
        } else {
            // Fallback when cpufreq stats are unavailable: average freq ratio across cores
            val ratios =
                (0 until cores).mapNotNull { c ->
                    val cur = curFreqs[c] ?: return@mapNotNull null
                    val mx = maxFreqs[c]?.takeIf { it > 0 } ?: return@mapNotNull null
                    (cur.toDouble() / mx.toDouble()) * 100.0
                }
            if (ratios.isNotEmpty()) ratios.average().coerceIn(0.0, 100.0) else 0.0
        }

    return LiveCpu(
        cores = cores,
        onlineCores = online.coerceAtLeast(1),
        totalUsagePct = totalUsage,
        policyUsages = policyUsages,
        curFreqsKHz = curFreqs,
        maxFreqsKHz = maxFreqs,
        modelName = cachedCpuStatic.socName,
    )
}

internal fun DeviceInfo.cpuObj(): Obj {
    val st = cachedCpuStatic
    val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
    val coreList = ArrayList<Value>(cores)
    for (c in 0 until cores) {
        val base = "/sys/devices/system/cpu/cpu$c"
        val cpufreq = "$base/cpufreq"
        val impl = st.coreImpls[c]
        val part = st.coreParts[c]
        val archName = decodeArmCore(impl, part)
        coreList +=
            Obj(
                mapOf(
                    "id" to num(c),
                    "online" to bool(readText("$base/online")?.trim()?.let { it == "1" } ?: true),
                    "implementer" to optStr(impl),
                    "part" to optStr(part),
                    "architecture" to optStr(st.coreArchs[c]),
                    "microarch" to optStr(archName),
                    "clusterId" to optNum(readText("$base/topology/physical_package_id")?.trim()?.toIntOrNull()),
                    "coreId" to optNum(readText("$base/topology/core_id")?.trim()?.toIntOrNull()),
                    "siblings" to optStr(readText("$base/topology/core_siblings_list")?.trim()),
                    "curFreqKHz" to optNum(readText("$cpufreq/scaling_cur_freq")?.trim()?.toLongOrNull()),
                    "minFreqKHz" to optNum(readText("$cpufreq/cpuinfo_min_freq")?.trim()?.toLongOrNull()),
                    "maxFreqKHz" to optNum(readText("$cpufreq/cpuinfo_max_freq")?.trim()?.toLongOrNull()),
                    "scalingMinKHz" to optNum(readText("$cpufreq/scaling_min_freq")?.trim()?.toLongOrNull()),
                    "scalingMaxKHz" to optNum(readText("$cpufreq/scaling_max_freq")?.trim()?.toLongOrNull()),
                    "governor" to optStr(readText("$cpufreq/scaling_governor")?.trim()),
                    "driver" to optStr(readText("$cpufreq/scaling_driver")?.trim()),
                ),
            )
    }

    val policies =
        runCatching {
            File("/sys/devices/system/cpu/cpufreq").listFiles { f -> f.isDirectory && f.name.startsWith("policy") }
        }.getOrNull().orEmpty().sortedBy { it.name }.map { p ->
            val affected = readText("${p.path}/affected_cpus")?.trim()?.split(Regex("\\s+"))?.mapNotNull { it.toIntOrNull() }.orEmpty()
            val availFreqs = readText("${p.path}/scaling_available_frequencies")?.trim()?.split(Regex("\\s+"))?.mapNotNull { it.toLongOrNull() }.orEmpty()
            val availGovs = readText("${p.path}/scaling_available_governors")?.trim()?.split(Regex("\\s+"))?.filter { it.isNotBlank() }.orEmpty()
            val timeInState =
                readLines("${p.path}/stats/time_in_state").mapNotNull { line ->
                    val parts = line.trim().split(Regex("\\s+"))
                    val f = parts.getOrNull(0)?.toLongOrNull() ?: return@mapNotNull null
                    val t = parts.getOrNull(1)?.toLongOrNull() ?: return@mapNotNull null
                    Obj(mapOf("freqKHz" to num(f), "ticks" to num(t)))
                }
            Obj(
                mapOf(
                    "name" to str(p.name),
                    "cpus" to Lst(affected.map(::num)),
                    "curFreqKHz" to optNum(readText("${p.path}/scaling_cur_freq")?.trim()?.toLongOrNull()),
                    "minFreqKHz" to optNum(readText("${p.path}/cpuinfo_min_freq")?.trim()?.toLongOrNull()),
                    "maxFreqKHz" to optNum(readText("${p.path}/cpuinfo_max_freq")?.trim()?.toLongOrNull()),
                    "governor" to optStr(readText("${p.path}/scaling_governor")?.trim()),
                    "driver" to optStr(readText("${p.path}/scaling_driver")?.trim()),
                    "availableGovernors" to Lst(availGovs.map(::str)),
                    "availableFreqsKHz" to Lst(availFreqs.map(::num)),
                    "totalTransitions" to optNum(readText("${p.path}/stats/total_trans")?.trim()?.toLongOrNull()),
                    "timeInState" to Lst(timeInState),
                ),
            )
        }

    return Obj(
        mapOf(
            "socName" to str(st.socName),
            "socManufacturer" to optStr(st.socManufacturer),
            "socModel" to optStr(st.socModel),
            "hardware" to optStr(st.hardware),
            "board" to optStr(st.board),
            "platform" to optStr(cachedSystemProps["ro.board.platform"]),
            "abis" to Lst(Build.SUPPORTED_ABIS.map(::str)),
            "is64Bit" to bool(Build.SUPPORTED_64_BIT_ABIS.isNotEmpty()),
            "cores" to num(cores),
            "bogomips" to optStr(st.bogomips),
            "features" to Lst(st.features.map(::str)),
            "clusterList" to Lst(policies),
            "coreDetails" to Lst(coreList),
        ),
    )
}
