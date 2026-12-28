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
// Thermal
// -------------------------------------------------------------------------

internal fun DeviceInfo.readThermalStatus(): String {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return "unknown"
    val pm = context.getSystemService(PowerManager::class.java) ?: return "unknown"
    return when (pm.currentThermalStatus) {
        PowerManager.THERMAL_STATUS_NONE -> "none"
        PowerManager.THERMAL_STATUS_LIGHT -> "light"
        PowerManager.THERMAL_STATUS_MODERATE -> "moderate"
        PowerManager.THERMAL_STATUS_SEVERE -> "severe"
        PowerManager.THERMAL_STATUS_CRITICAL -> "critical"
        PowerManager.THERMAL_STATUS_EMERGENCY -> "emergency"
        PowerManager.THERMAL_STATUS_SHUTDOWN -> "shutdown"
        else -> "unknown"
    }
}

internal fun DeviceInfo.readThermalHeadroom(forecastSeconds: Int): Double? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
    val pm = context.getSystemService(PowerManager::class.java) ?: return null
    return runCatching { pm.getThermalHeadroom(forecastSeconds).toDouble().takeIf { !it.isNaN() && it >= 0.0 } }.getOrNull()
}

internal fun DeviceInfo.readThermalZones(): List<LiveThermalZone> {
    val zones = ArrayList<LiveThermalZone>()
    val root = File("/sys/class/thermal")
    val dirs = runCatching { root.listFiles { f -> f.isDirectory && f.name.startsWith("thermal_zone") } }.getOrNull().orEmpty()
    for (dir in dirs.sortedBy { it.name.removePrefix("thermal_zone").toIntOrNull() ?: Int.MAX_VALUE }) {
        val type = readText("${dir.path}/type")?.trim()?.takeIf { it.isNotBlank() } ?: continue
        val rawTemp = readText("${dir.path}/temp")?.trim()?.toDoubleOrNull() ?: continue
        val tempC =
            when {
                abs(rawTemp) > 1000.0 -> rawTemp / 1000.0
                abs(rawTemp) > 150.0 -> rawTemp / 10.0
                else -> rawTemp
            }
        if (tempC in -40.0..150.0) {
            zones += LiveThermalZone(dir.name.removePrefix("thermal_zone").toIntOrNull() ?: zones.size, type, tempC)
        }
    }
    // Always include battery temperature if host thermal_zone list was blocked by SELinux or lacked it
    if (zones.none { it.type.contains("batt", ignoreCase = true) }) {
        val batTemp =
            context
                .registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                ?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1)
                ?.takeIf { it > 0 }
                ?.let { it / 10.0 }
        if (batTemp != null) zones += LiveThermalZone(zones.size, "battery", batTemp)
    }
    return zones
}

internal fun DeviceInfo.thermalObj(): Obj {
    val zones = readThermalZones()
    val pm = context.getSystemService(PowerManager::class.java)
    val rawStatus = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) pm?.currentThermalStatus else null
    return Obj(
        mapOf(
            "status" to str(readThermalStatus()),
            "statusCode" to optNum(rawStatus),
            "headroom1s" to optNum(readThermalHeadroom(1)?.let(::round2)),
            "headroom5s" to optNum(readThermalHeadroom(5)?.let(::round2)),
            "headroom10s" to optNum(readThermalHeadroom(10)?.let(::round2)),
            "zones" to
                Lst(
                    zones.map { z ->
                        Obj(mapOf("id" to num(z.index), "type" to str(z.type), "temp" to num(round1(z.tempC))))
                    },
                ),
        ),
    )
}
