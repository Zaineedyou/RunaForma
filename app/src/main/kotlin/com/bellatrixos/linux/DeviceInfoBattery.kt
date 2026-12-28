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
// Battery & Power
// -------------------------------------------------------------------------

internal fun DeviceInfo.collectLiveBattery(): LiveBattery {
    val manager = context.getSystemService(BatteryManager::class.java)
    val pm = context.getSystemService(PowerManager::class.java)
    val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    val levelRaw = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    val scale = (intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100).takeIf { it > 0 } ?: 100
    val level = if (levelRaw >= 0) ((levelRaw * 100) / scale).coerceIn(0, 100) else 0
    val statusCode = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
    val isCharging = statusCode == BatteryManager.BATTERY_STATUS_CHARGING
    val isFull = statusCode == BatteryManager.BATTERY_STATUS_FULL
    val pluggedCode = intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
    val onBattery = pluggedCode == 0

    fun extra(name: String) = intent?.getIntExtra(name, -1)?.takeIf { it >= 0 }
    val healthCode = extra(BatteryManager.EXTRA_HEALTH)
    val health =
        when (healthCode) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "good"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "overheating"
            BatteryManager.BATTERY_HEALTH_DEAD -> "dead"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "over voltage"
            BatteryManager.BATTERY_HEALTH_COLD -> "cold"
            BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "failing"
            else -> null
        }
    val sysfsHealth =
        when (healthCode) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "Good"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Overheat"
            BatteryManager.BATTERY_HEALTH_DEAD -> "Dead"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Over voltage"
            BatteryManager.BATTERY_HEALTH_COLD -> "Cold"
            BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "Unspecified failure"
            else -> "Unknown"
        }
    val plugged =
        when (pluggedCode) {
            BatteryManager.BATTERY_PLUGGED_AC -> "ac"
            BatteryManager.BATTERY_PLUGGED_USB -> "usb"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "wireless"
            BatteryManager.BATTERY_PLUGGED_DOCK -> "dock"
            else -> null
        }
    val statusWord = if (isCharging || isFull) "charging" else if (plugged != null) "plugged in" else "on battery"
    val sysfsStatus =
        when (statusCode) {
            BatteryManager.BATTERY_STATUS_CHARGING -> "Charging"
            BatteryManager.BATTERY_STATUS_FULL -> "Full"
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Not charging"
            else -> "Discharging"
        }

    fun property(id: Int) = manager?.getIntProperty(id)?.takeIf { it != Int.MIN_VALUE }
    fun milli(v: Int) = if (abs(v) < 20_000) v.toDouble() else v / 1000.0
    fun current(id: Int) =
        property(id)?.let(::milli)?.let { if ((isCharging && it < 0) || (onBattery && it > 0)) -it else it }?.roundToInt()

    val currentNow = current(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
    val currentAvg = current(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE)
    val voltageV = extra(BatteryManager.EXTRA_VOLTAGE)?.takeIf { it > 0 }?.let { it / 1000.0 }
    val watts = if (currentNow != null && voltageV != null) round2((currentNow * voltageV) / 1000.0) else null
    val chargeCounterMah = property(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)?.takeIf { it > 0 }?.let(::milli)?.roundToInt()
    val energyCounterNwh = manager?.getLongProperty(BatteryManager.BATTERY_PROPERTY_ENERGY_COUNTER)?.takeIf { it > 0 && it != Long.MIN_VALUE }
    val chargeTimeS =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            manager?.computeChargeTimeRemaining()?.takeIf { it >= 0 }?.let { it / 1000L }
        } else {
            null
        }
    val maxCurrentMa = intent?.getIntExtra("max_charging_current", 0)?.takeIf { it > 0 && !onBattery }?.let { (it / 1000.0).roundToInt() }
    val maxVoltageV = intent?.getIntExtra("max_charging_voltage", 0)?.takeIf { it > 0 && !onBattery }?.let { Math.round(it / 100_000.0) / 10.0 }
    val tempC = extra(BatteryManager.EXTRA_TEMPERATURE)?.let { it / 10.0 }
    val cycles = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) extra(BatteryManager.EXTRA_CYCLE_COUNT) else null
    val present = intent?.getBooleanExtra(BatteryManager.EXTRA_PRESENT, true) ?: true

    return LiveBattery(
        level = level,
        scale = scale,
        charging = isCharging || isFull,
        statusWord = statusWord,
        sysfsStatus = sysfsStatus,
        plugged = plugged,
        health = health,
        sysfsHealth = sysfsHealth,
        technology = intent?.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY)?.takeIf { it.isNotBlank() },
        tempC = tempC,
        voltageV = voltageV,
        currentMa = currentNow,
        currentAvgMa = currentAvg,
        watts = watts,
        chargeCounterMah = chargeCounterMah,
        energyCounterNwh = energyCounterNwh,
        designCapacityMah = cachedDesignCapacityMah,
        cycles = cycles,
        chargeTimeS = chargeTimeS,
        maxCurrentMa = maxCurrentMa,
        maxVoltageV = maxVoltageV,
        present = present,
        powerSaveMode = pm?.isPowerSaveMode == true,
        doze = pm?.isDeviceIdleMode == true,
        interactive = pm?.isInteractive == true,
    )
}

internal fun DeviceInfo.probeDesignCapacityMah(): Int? =
    runCatching {
        val cls = Class.forName("com.android.internal.os.PowerProfile")
        val inst = cls.getConstructor(Context::class.java).newInstance(context)
        val cap = cls.getMethod("getBatteryCapacity").invoke(inst) as? Double
        cap?.roundToInt()?.takeIf { it in 500..30_000 }
    }.getOrNull()
