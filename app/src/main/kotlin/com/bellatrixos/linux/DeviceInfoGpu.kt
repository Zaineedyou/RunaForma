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
// GPU & Graphics
// -------------------------------------------------------------------------

internal fun DeviceInfo.collectLiveGpu(): LiveGpu {
    val kgsl = "/sys/class/kgsl/kgsl-3d0"
    val model = readText("$kgsl/gpu_model")?.trim()?.takeIf { it.isNotBlank() }
    val busyPct =
        readText("$kgsl/gpu_busy_percentage")?.trim()?.removeSuffix("%")?.trim()?.toDoubleOrNull()
            ?: readText("$kgsl/gpubusy")?.trim()?.split(Regex("\\s+"))?.let { parts ->
                val busy = parts.getOrNull(0)?.toDoubleOrNull()
                val total = parts.getOrNull(1)?.toDoubleOrNull()
                if (busy != null && total != null && total > 0) ((busy / total) * 100.0).coerceIn(0.0, 100.0) else null
            }
    val curFreqHz =
        readText("$kgsl/devfreq/cur_freq")?.trim()?.toLongOrNull()
            ?: readText("$kgsl/gpuclk")?.trim()?.toLongOrNull()
    val maxFreqHz =
        readText("$kgsl/max_gpuclk")?.trim()?.toLongOrNull()
            ?: readText("$kgsl/devfreq/max_freq")?.trim()?.toLongOrNull()
    val tempC = readText("$kgsl/temp")?.trim()?.toDoubleOrNull()?.let { if (it > 1000) it / 1000.0 else it }
    return LiveGpu(model, busyPct, curFreqHz, maxFreqHz, tempC)
}

internal fun DeviceInfo.gpuObj(): Obj {
    val live = collectLiveGpu()
    val kgsl = "/sys/class/kgsl/kgsl-3d0"
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    val glEs = am?.deviceConfigurationInfo?.glEsVersion
    val pm = context.packageManager
    val vulkanVersion =
        pm.systemAvailableFeatures
            .firstOrNull { it.name == PackageManager.FEATURE_VULKAN_HARDWARE_VERSION }
            ?.version
            ?.let { v -> "${(v shr 22) and 0x3FF}.${(v shr 12) and 0x3FF}.${v and 0xFFF}" }
    val vulkanLevel =
        pm.systemAvailableFeatures
            .firstOrNull { it.name == PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL }
            ?.version
    val vulkanCompute =
        pm.systemAvailableFeatures
            .firstOrNull { it.name == PackageManager.FEATURE_VULKAN_HARDWARE_COMPUTE }
            ?.version

    val fields =
        mutableMapOf<String, Value>(
            "sysfsModel" to optStr(live.model),
            "busyPct" to optNum(live.busyPct?.let(::round1)),
            "curFreqMHz" to optNum(live.curFreqHz?.let { it / 1_000_000L }),
            "maxFreqMHz" to optNum(live.maxFreqHz?.let { it / 1_000_000L }),
            "minFreqMHz" to optNum(readText("$kgsl/min_gpuclk")?.trim()?.toLongOrNull()?.let { it / 1_000_000L }),
            "governor" to optStr(readText("$kgsl/devfreq/governor")?.trim()),
            "temp" to optNum(live.tempC?.let(::round1)),
            "glEsFeatureVersion" to optStr(glEs),
            "vulkanVersion" to optStr(vulkanVersion),
            "vulkanLevel" to optNum(vulkanLevel),
            "vulkanCompute" to optNum(vulkanCompute),
            "devKgslPresent" to bool(File("/dev/kgsl-3d0").exists()),
            "devMaliPresent" to bool(File("/dev/mali0").exists()),
        )
    fields.putAll(cachedEglGpu)
    gpuState?.invoke()?.let { fields["bellatrixGpu"] = Obj(it) }
    return Obj(fields)
}

internal fun DeviceInfo.probeEglGpu(): Map<String, Value> =
    runCatching {
        val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        if (display == EGL14.EGL_NO_DISPLAY) return emptyMap()
        val version = IntArray(2)
        if (!EGL14.eglInitialize(display, version, 0, version, 1)) return emptyMap()
        val attribs =
            intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_NONE,
            )
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        if (!EGL14.eglChooseConfig(display, attribs, 0, configs, 0, 1, numConfigs, 0) || numConfigs[0] <= 0) {
            EGL14.eglTerminate(display)
            return emptyMap()
        }
        val cfg = configs[0] ?: return emptyMap()
        val pbuffer = EGL14.eglCreatePbufferSurface(display, cfg, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        val ctx = EGL14.eglCreateContext(display, cfg, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        if (ctx == EGL14.EGL_NO_CONTEXT || pbuffer == EGL14.EGL_NO_SURFACE) {
            EGL14.eglTerminate(display)
            return emptyMap()
        }
        val prevDisplay = EGL14.eglGetCurrentDisplay()
        val prevDraw = EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW)
        val prevRead = EGL14.eglGetCurrentSurface(EGL14.EGL_READ)
        val prevCtx = EGL14.eglGetCurrentContext()
        try {
            if (!EGL14.eglMakeCurrent(display, pbuffer, pbuffer, ctx)) return emptyMap()
            val renderer = GLES20.glGetString(GLES20.GL_RENDERER).orEmpty()
            val vendor = GLES20.glGetString(GLES20.GL_VENDOR).orEmpty()
            val glVersion = GLES20.glGetString(GLES20.GL_VERSION).orEmpty()
            val glsl = GLES20.glGetString(GLES20.GL_SHADING_LANGUAGE_VERSION).orEmpty()
            val extCount = GLES20.glGetString(GLES20.GL_EXTENSIONS).orEmpty().split(' ').count { it.isNotBlank() }
            mapOf<String, Value>(
                "renderer" to optStr(renderer.ifBlank { null }),
                "vendor" to optStr(vendor.ifBlank { null }),
                "openGlVersion" to optStr(glVersion.ifBlank { null }),
                "glslVersion" to optStr(glsl.ifBlank { null }),
                "extensionsCount" to num(extCount),
            )
        } finally {
            if (prevDisplay != EGL14.EGL_NO_DISPLAY && prevCtx != EGL14.EGL_NO_CONTEXT) {
                EGL14.eglMakeCurrent(prevDisplay, prevDraw, prevRead, prevCtx)
            } else {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            }
            EGL14.eglDestroySurface(display, pbuffer)
            EGL14.eglDestroyContext(display, ctx)
            EGL14.eglTerminate(display)
        }
    }.getOrDefault(emptyMap())
