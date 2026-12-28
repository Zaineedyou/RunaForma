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
// Memory & ZRAM
// -------------------------------------------------------------------------

internal fun DeviceInfo.readMemInfoKb(): Map<String, Long> {
    val out = LinkedHashMap<String, Long>()
    for (line in readLines("/proc/meminfo")) {
        val idx = line.indexOf(':')
        if (idx < 0) continue
        val key = line.substring(0, idx).trim()
        val value = line.substring(idx + 1).trim().substringBefore(' ').toLongOrNull() ?: continue
        out[key] = value
    }
    return out
}

internal fun DeviceInfo.memoryObj(): Obj {
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    val mi = ActivityManager.MemoryInfo()
    am?.getMemoryInfo(mi)
    val raw = readMemInfoKb()
    val totalKb = raw["MemTotal"] ?: (mi.totalMem / 1024L)
    val availKb = raw["MemAvailable"] ?: (mi.availMem / 1024L)
    val swapTotalKb = raw["SwapTotal"] ?: 0L
    val swapFreeKb = raw["SwapFree"] ?: 0L
    val zram =
        run {
            val base = "/sys/block/zram0"
            val disk = readText("$base/disksize")?.trim()?.toLongOrNull()
            val mm = readText("$base/mm_stat")?.trim()?.split(Regex("\\s+"))?.mapNotNull { it.toLongOrNull() }
            val algo = readText("$base/comp_algorithm")?.trim()
            if (disk == null && mm == null && algo == null) {
                Null
            } else {
                Obj(
                    mapOf(
                        "diskSizeBytes" to optNum(disk),
                        "origDataBytes" to optNum(mm?.getOrNull(0) ?: readText("$base/orig_data_size")?.trim()?.toLongOrNull()),
                        "comprDataBytes" to optNum(mm?.getOrNull(1) ?: readText("$base/compr_data_size")?.trim()?.toLongOrNull()),
                        "memUsedBytes" to optNum(mm?.getOrNull(2) ?: readText("$base/mem_used_total")?.trim()?.toLongOrNull()),
                        "algorithm" to optStr(algo),
                    ),
                )
            }
        }
    val rt = Runtime.getRuntime()
    return Obj(
        mapOf(
            "totalBytes" to num(mi.totalMem.takeIf { it > 0 } ?: (totalKb * 1024L)),
            "availBytes" to num(mi.availMem.takeIf { it > 0 } ?: (availKb * 1024L)),
            "usedBytes" to num(((mi.totalMem - mi.availMem).takeIf { it >= 0 } ?: ((totalKb - availKb).coerceAtLeast(0L) * 1024L))),
            "thresholdBytes" to num(mi.threshold),
            "lowMemory" to bool(mi.lowMemory),
            "swapTotalBytes" to num(swapTotalKb * 1024L),
            "swapFreeBytes" to num(swapFreeKb * 1024L),
            "swapUsedBytes" to num((swapTotalKb - swapFreeKb).coerceAtLeast(0L) * 1024L),
            "buffersBytes" to num((raw["Buffers"] ?: 0L) * 1024L),
            "cachedBytes" to num((raw["Cached"] ?: 0L) * 1024L),
            "slabBytes" to num((raw["Slab"] ?: 0L) * 1024L),
            "sReclaimableBytes" to num((raw["SReclaimable"] ?: 0L) * 1024L),
            "sUnreclaimBytes" to num((raw["SUnreclaim"] ?: 0L) * 1024L),
            "shmemBytes" to num((raw["Shmem"] ?: 0L) * 1024L),
            "dirtyBytes" to num((raw["Dirty"] ?: 0L) * 1024L),
            "nativeHeapAllocatedBytes" to num(Debug.getNativeHeapAllocatedSize()),
            "jvmMaxBytes" to num(rt.maxMemory()),
            "jvmTotalBytes" to num(rt.totalMemory()),
            "jvmFreeBytes" to num(rt.freeMemory()),
            "zram" to zram,
            "meminfoKb" to Obj(raw.mapValues { (_, v) -> num(v) }),
        ),
    )
}
