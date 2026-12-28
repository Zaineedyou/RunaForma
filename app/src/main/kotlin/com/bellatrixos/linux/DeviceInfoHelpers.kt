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
// Helpers
// -------------------------------------------------------------------------

internal fun readText(path: String): String? = runCatching { File(path).readText() }.getOrNull()

internal fun readLines(path: String): List<String> = runCatching { File(path).readLines() }.getOrDefault(emptyList())

internal fun decodeArmCore(
    implementer: String?,
    part: String?,
): String? {
    val impl = implementer?.lowercase(Locale.ROOT) ?: return null
    val p = part?.lowercase(Locale.ROOT) ?: return null
    return when (impl) {
        "0x41" ->
            when (p) {
                "0xd03" -> "Cortex-A53"
                "0xd04" -> "Cortex-A35"
                "0xd05" -> "Cortex-A55"
                "0xd07" -> "Cortex-A57"
                "0xd08" -> "Cortex-A72"
                "0xd09" -> "Cortex-A73"
                "0xd0a" -> "Cortex-A75"
                "0xd0b" -> "Cortex-A76"
                "0xd0c" -> "Neoverse N1"
                "0xd0d" -> "Cortex-A77"
                "0xd41" -> "Cortex-A78"
                "0xd44" -> "Cortex-X1"
                "0xd46" -> "Cortex-A510"
                "0xd47" -> "Cortex-A710"
                "0xd48" -> "Cortex-X2"
                "0xd4d" -> "Cortex-A715"
                "0xd4e" -> "Cortex-X3"
                "0xd80" -> "Cortex-A520"
                "0xd81" -> "Cortex-A720"
                "0xd82" -> "Cortex-X4"
                else -> null
            }
        "0x51" ->
            when (p) {
                "0x201" -> "Kryo Silver"
                "0x205" -> "Kryo Gold"
                "0x800" -> "Kryo 260/280 Gold"
                "0x801" -> "Kryo 260/280 Silver"
                "0x802" -> "Kryo 385 Gold"
                "0x803" -> "Kryo 385 Silver"
                "0x804" -> "Kryo 485 Gold"
                "0x805" -> "Kryo 485 Silver"
                else -> null
            }
        else -> null
    }
}

internal fun wifiChannel(freqMHz: Int): Int? =
    when {
        freqMHz in 2412..2472 -> (freqMHz - 2407) / 5
        freqMHz == 2484 -> 14
        freqMHz in 5170..5835 -> (freqMHz - 5000) / 5
        freqMHz in 5955..7115 -> (freqMHz - 5950) / 5
        else -> null
    }

internal fun telephonyNetworkName(type: Int): String =
    when (type) {
        TelephonyManager.NETWORK_TYPE_GPRS -> "GPRS (2G)"
        TelephonyManager.NETWORK_TYPE_EDGE -> "EDGE (2G)"
        TelephonyManager.NETWORK_TYPE_UMTS -> "UMTS (3G)"
        TelephonyManager.NETWORK_TYPE_HSDPA -> "HSDPA (3G)"
        TelephonyManager.NETWORK_TYPE_HSUPA -> "HSUPA (3G)"
        TelephonyManager.NETWORK_TYPE_HSPA -> "HSPA (3G)"
        TelephonyManager.NETWORK_TYPE_HSPAP -> "HSPA+ (3G)"
        TelephonyManager.NETWORK_TYPE_LTE -> "LTE (4G)"
        TelephonyManager.NETWORK_TYPE_NR -> "NR (5G)"
        TelephonyManager.NETWORK_TYPE_IWLAN -> "IWLAN"
        else -> "unknown"
    }

internal fun audioDeviceType(type: Int): String =
    when (type) {
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "earpiece"
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "speaker"
        AudioDeviceInfo.TYPE_BUILTIN_MIC -> "mic"
        AudioDeviceInfo.TYPE_WIRED_HEADSET -> "wired_headset"
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "wired_headphones"
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "bluetooth_a2dp"
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "bluetooth_sco"
        AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET -> "usb"
        AudioDeviceInfo.TYPE_HDMI -> "hdmi"
        AudioDeviceInfo.TYPE_TELEPHONY -> "telephony"
        else -> "type_$type"
    }

internal fun str(v: String) = Str(v)
internal fun optStr(v: String?) = v?.let(::Str) ?: Null
internal fun num(v: Number) = Num(v.toDouble())
internal fun optNum(v: Number?) = v?.let { Num(it.toDouble()) } ?: Null
internal fun round1(v: Double) = Math.round(v * 10.0) / 10.0
internal fun round2(v: Double) = Math.round(v * 100.0) / 100.0
