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
// System / OS / Security / Widevine
// -------------------------------------------------------------------------

internal fun DeviceInfo.systemObj(): Obj {
    val uptimeS = SystemClock.elapsedRealtime() / 1000.0
    val awakeS = SystemClock.uptimeMillis() / 1000.0
    val pm = context.packageManager
    val features = featureFlags(pm)
    val selinux =
        readText("/sys/fs/selinux/enforce")?.trim()?.let { if (it == "1") "Enforcing" else if (it == "0") "Permissive" else it }
            ?: runCatching {
                val cls = Class.forName("android.os.SELinux")
                val enforced = cls.getMethod("isSELinuxEnforced").invoke(null) as? Boolean
                if (enforced == true) "Enforcing" else if (enforced == false) "Permissive" else null
            }.getOrNull()
    val kernelFull = readText("/proc/version")?.trim() ?: System.getProperty("os.version")
    return Obj(
        mapOf(
            "manufacturer" to str(Build.MANUFACTURER),
            "brand" to str(Build.BRAND),
            "model" to str(Build.MODEL),
            "device" to str(Build.DEVICE),
            "product" to str(Build.PRODUCT),
            "hardware" to str(Build.HARDWARE),
            "board" to str(Build.BOARD),
            "bootloader" to str(Build.BOOTLOADER),
            "fingerprint" to str(Build.FINGERPRINT),
            "display" to str(Build.DISPLAY),
            "buildId" to str(Build.ID),
            "tags" to str(Build.TAGS),
            "type" to str(Build.TYPE),
            "androidVersion" to str(Build.VERSION.RELEASE),
            "sdkInt" to num(Build.VERSION.SDK_INT),
            "codename" to str(Build.VERSION.CODENAME),
            "incremental" to str(Build.VERSION.INCREMENTAL),
            "securityPatch" to str(Build.VERSION.SECURITY_PATCH),
            "kernelVersion" to str(System.getProperty("os.version") ?: "unknown"),
            "kernelFull" to optStr(kernelFull),
            "uptimeSeconds" to num(round2(uptimeS)),
            "awakeSeconds" to num(round2(awakeS)),
            "deepSleepSeconds" to num(round2((uptimeS - awakeS).coerceAtLeast(0.0))),
            "selinux" to optStr(selinux),
            "trebleEnabled" to optStr(cachedSystemProps["ro.treble.enabled"]),
            "vndkVersion" to optStr(cachedSystemProps["ro.vndk.version"]),
            "verifiedBootState" to optStr(cachedSystemProps["ro.boot.verifiedbootstate"]),
            "flashLocked" to optStr(cachedSystemProps["ro.boot.flash.locked"]),
            "vbmetaState" to optStr(cachedSystemProps["ro.boot.vbmeta.device_state"]),
            "widevine" to Obj(cachedWidevine),
            "features" to Obj(features.mapValues { (_, v) -> bool(v) }),
            "javaVm" to optStr(System.getProperty("java.vm.version")),
        ),
    )
}

private fun featureFlags(pm: PackageManager): Map<String, Boolean> =
        mapOf(
            "vulkan" to pm.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_VERSION),
            "nfc" to pm.hasSystemFeature(PackageManager.FEATURE_NFC),
            "bluetooth" to pm.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH),
            "ble" to pm.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE),
            "fingerprint" to pm.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT),
            "usbHost" to pm.hasSystemFeature(PackageManager.FEATURE_USB_HOST),
            "wifiDirect" to pm.hasSystemFeature(PackageManager.FEATURE_WIFI_DIRECT),
            "cameraAny" to pm.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY),
            "gps" to pm.hasSystemFeature(PackageManager.FEATURE_LOCATION_GPS),
            "telephony" to pm.hasSystemFeature(PackageManager.FEATURE_TELEPHONY),
            "audioLowLatency" to pm.hasSystemFeature(PackageManager.FEATURE_AUDIO_LOW_LATENCY),
            "audioPro" to pm.hasSystemFeature(PackageManager.FEATURE_AUDIO_PRO),
        )

internal fun DeviceInfo.probeWidevine(): Map<String, Value> =
    runCatching {
        val uuid = UUID(-0x121074568629b532L, -0x5c37d8232ae2de13L)
        if (!MediaDrm.isCryptoSchemeSupported(uuid)) return emptyMap()
        val drm = MediaDrm(uuid)
        try {
            mapOf<String, Value>(
                "securityLevel" to optStr(runCatching { drm.getPropertyString("securityLevel") }.getOrNull()),
                "vendor" to optStr(runCatching { drm.getPropertyString(MediaDrm.PROPERTY_VENDOR) }.getOrNull()),
                "version" to optStr(runCatching { drm.getPropertyString(MediaDrm.PROPERTY_VERSION) }.getOrNull()),
                "description" to optStr(runCatching { drm.getPropertyString(MediaDrm.PROPERTY_DESCRIPTION) }.getOrNull()),
                "systemId" to optStr(runCatching { drm.getPropertyString("systemId") }.getOrNull()),
                "algorithms" to optStr(runCatching { drm.getPropertyString(MediaDrm.PROPERTY_ALGORITHMS) }.getOrNull()),
            )
        } finally {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                runCatching { drm.close() }
            } else {
                @Suppress("DEPRECATION")
                runCatching { drm.release() }
            }
        }
    }.getOrDefault(emptyMap())

internal fun DeviceInfo.probeSystemProps(): Map<String, String> {
    val keys =
        listOf(
            "ro.soc.manufacturer",
            "ro.soc.model",
            "ro.board.platform",
            "ro.hardware.chipname",
            "ro.treble.enabled",
            "ro.vndk.version",
            "ro.boot.verifiedbootstate",
            "ro.boot.flash.locked",
            "ro.boot.vbmeta.device_state",
        )
    val out = LinkedHashMap<String, String>()
    runCatching {
        val cls = Class.forName("android.os.SystemProperties")
        val get = cls.getMethod("get", String::class.java, String::class.java)
        for (k in keys) {
            val v = (get.invoke(null, k, "") as? String)?.trim().orEmpty()
            if (v.isNotEmpty()) out[k] = v
        }
    }
    return out
}
