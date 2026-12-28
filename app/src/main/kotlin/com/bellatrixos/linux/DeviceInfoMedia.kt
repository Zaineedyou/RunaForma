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
// Sensors, Cameras, Audio, Codecs
// -------------------------------------------------------------------------

internal fun DeviceInfo.sensorsLst(): Lst {
    val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return Lst(emptyList())
    val list =
        sm.getSensorList(Sensor.TYPE_ALL).map { s ->
            Obj(
                mapOf(
                    "name" to str(s.name),
                    "vendor" to str(s.vendor),
                    "type" to num(s.type),
                    "stringType" to optStr(s.stringType),
                    "version" to num(s.version),
                    "maxRange" to num(round2(s.maximumRange.toDouble())),
                    "resolution" to num(s.resolution.toDouble()),
                    "powerMa" to num(round2(s.power.toDouble())),
                    "minDelayUs" to num(s.minDelay),
                    "maxDelayUs" to num(s.maxDelay),
                    "wakeUp" to bool(s.isWakeUpSensor),
                    "dynamic" to bool(s.isDynamicSensor),
                ),
            )
        }
    return Lst(list)
}

internal fun DeviceInfo.camerasLst(): Lst {
    val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return Lst(emptyList())
    val list =
        runCatching {
            cm.cameraIdList.map { id ->
                val cc = cm.getCameraCharacteristics(id)
                val facing =
                    when (cc.get(CameraCharacteristics.LENS_FACING)) {
                        CameraCharacteristics.LENS_FACING_BACK -> "back"
                        CameraCharacteristics.LENS_FACING_FRONT -> "front"
                        CameraCharacteristics.LENS_FACING_EXTERNAL -> "external"
                        else -> "unknown"
                    }
                val level =
                    when (cc.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)) {
                        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
                        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
                        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
                        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
                        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "EXTERNAL"
                        else -> "UNKNOWN"
                    }
                val px = cc.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
                val mp = px?.let { round1((it.width.toLong() * it.height.toLong()) / 1_000_000.0) }
                val sz = cc.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
                val focals = cc.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.map { num(round2(it.toDouble())) }.orEmpty()
                val apertures = cc.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)?.map { num(round2(it.toDouble())) }.orEmpty()
                Obj(
                    mapOf(
                        "id" to str(id),
                        "facing" to str(facing),
                        "hardwareLevel" to str(level),
                        "megapixels" to optNum(mp),
                        "pixelArray" to optStr(px?.let { "${it.width}x${it.height}" }),
                        "sensorSizeMm" to optStr(sz?.let { String.format(Locale.ROOT, "%.2fx%.2f", it.width, it.height) }),
                        "focalLengths" to Lst(focals),
                        "apertures" to Lst(apertures),
                        "flash" to bool(cc.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true),
                    ),
                )
            }
        }.getOrDefault(emptyList())
    return Lst(list)
}

internal fun DeviceInfo.audioObj(): Obj {
    val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    val devices =
        runCatching {
            am?.getDevices(AudioManager.GET_DEVICES_ALL)?.map { d ->
                Obj(
                    mapOf(
                        "name" to optStr(d.productName?.toString()?.takeIf { it.isNotBlank() }),
                        "type" to str(audioDeviceType(d.type)),
                        "isSource" to bool(d.isSource),
                        "isSink" to bool(d.isSink),
                        "sampleRates" to Lst(d.sampleRates.map(::num)),
                        "channelCounts" to Lst(d.channelCounts.map(::num)),
                    ),
                )
            }.orEmpty()
        }.getOrDefault(emptyList())
    return Obj(
        mapOf(
            "outputSampleRate" to optNum(am?.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull()),
            "framesPerBuffer" to optNum(am?.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)?.toIntOrNull()),
            "musicActive" to bool(am?.isMusicActive == true),
            "speakerphoneOn" to bool(am?.isSpeakerphoneOn == true),
            "devices" to Lst(devices),
        ),
    )
}

internal fun DeviceInfo.codecsObj(): Obj {
    val decoders = ArrayList<Value>()
    val encoders = ArrayList<Value>()
    runCatching {
        for (info in MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos) {
            val isHw =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    info.isHardwareAccelerated
                } else {
                    !info.name.startsWith("OMX.google.", ignoreCase = true) && !info.name.startsWith("c2.android.", ignoreCase = true)
                }
            val entry =
                Obj(
                    mapOf(
                        "name" to str(info.name),
                        "hardware" to bool(isHw),
                        "types" to Lst(info.supportedTypes.map(::str)),
                    ),
                )
            if (info.isEncoder) encoders += entry else decoders += entry
        }
    }
    return Obj(
        mapOf(
            "decodersCount" to num(decoders.size),
            "encodersCount" to num(encoders.size),
            "decoders" to Lst(decoders),
            "encoders" to Lst(encoders),
        ),
    )
}
