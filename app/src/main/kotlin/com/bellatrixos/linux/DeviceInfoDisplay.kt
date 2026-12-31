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
// Display
// -------------------------------------------------------------------------

@Suppress("DEPRECATION")
internal fun DeviceInfo.displayObj(): Obj {
    val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
    val display = wm?.defaultDisplay
    val real = DisplayMetrics()
    display?.getRealMetrics(real)
    val diagIn =
        if (real.xdpi > 0f && real.ydpi > 0f) {
            round2(hypot(real.widthPixels / real.xdpi.toDouble(), real.heightPixels / real.ydpi.toDouble()))
        } else {
            null
        }
    val ppi =
        if (diagIn != null && diagIn > 0.0) {
            round1(hypot(real.widthPixels.toDouble(), real.heightPixels.toDouble()) / diagIn)
        } else {
            real.densityDpi.toDouble()
        }
    val hdr = display?.hdrCapabilities
    val hdrTypes =
        hdr?.supportedHdrTypes?.map {
            hdrTypeName(it)
        }.orEmpty()
    val modes =
        display?.supportedModes?.map { m ->
            Obj(
                mapOf(
                    "id" to num(m.modeId),
                    "width" to num(m.physicalWidth),
                    "height" to num(m.physicalHeight),
                    "refreshRate" to num(round1(m.refreshRate.toDouble())),
                ),
            )
        }.orEmpty()
    val rotationDeg = rotationDegrees(display?.rotation)
    return Obj(
        mapOf(
            "widthPx" to num(real.widthPixels),
            "heightPx" to num(real.heightPixels),
            "density" to num(round2(real.density.toDouble())),
            "densityDpi" to num(real.densityDpi),
            "xdpi" to num(round1(real.xdpi.toDouble())),
            "ydpi" to num(round1(real.ydpi.toDouble())),
            "diagonalInches" to optNum(diagIn),
            "ppi" to optNum(ppi),
            "refreshRateHz" to optNum(display?.refreshRate?.let { round1(it.toDouble()) }),
            "rotationDeg" to num(rotationDeg),
            "wideColorGamut" to bool(display?.isWideColorGamut == true),
            "hdrTypes" to Lst(hdrTypes.map(::str)),
            "hdrMaxLuminance" to optNum(hdr?.desiredMaxLuminance?.takeIf { it > 0f }?.let { round1(it.toDouble()) }),
            "hdrMaxAvgLuminance" to optNum(hdr?.desiredMaxAverageLuminance?.takeIf { it > 0f }?.let { round1(it.toDouble()) }),
            "hdrMinLuminance" to optNum(hdr?.desiredMinLuminance?.takeIf { it >= 0f }?.let { round2(it.toDouble()) }),
            "supportedModes" to Lst(modes),
        ),
    )
}

private fun rotationDegrees(rotation: Int?): Int {
    return when (rotation) {
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
}

private fun hdrTypeName(type: Int): String =
    when (type) {
        Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION -> "Dolby Vision"
        Display.HdrCapabilities.HDR_TYPE_HDR10 -> "HDR10"
        Display.HdrCapabilities.HDR_TYPE_HLG -> "HLG"
        Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS -> "HDR10+"
        else -> "HDR($type)"
    }
