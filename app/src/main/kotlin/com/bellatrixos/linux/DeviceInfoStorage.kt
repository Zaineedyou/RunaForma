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
// Storage
// -------------------------------------------------------------------------

internal fun DeviceInfo.storageObj(): Obj {
    fun statObj(path: File): Value =
        runCatching {
            val sf = StatFs(path.path)
            val total = sf.totalBytes
            val avail = sf.availableBytes
            val free = sf.freeBytes
            Obj(
                mapOf(
                    "path" to str(path.path),
                    "totalBytes" to num(total),
                    "availBytes" to num(avail),
                    "freeBytes" to num(free),
                    "usedBytes" to num((total - avail).coerceAtLeast(0L)),
                    "blockSize" to num(sf.blockSizeLong),
                ),
            )
        }.getOrDefault(Null)

    val statsManager =
        runCatching {
            val ssm = context.getSystemService(Context.STORAGE_STATS_SERVICE) as? StorageStatsManager
            if (ssm != null) {
                val total = ssm.getTotalBytes(StorageManager.UUID_DEFAULT)
                val free = ssm.getFreeBytes(StorageManager.UUID_DEFAULT)
                Obj(
                    mapOf(
                        "totalBytes" to num(total),
                        "freeBytes" to num(free),
                        "usedBytes" to num((total - free).coerceAtLeast(0L)),
                    ),
                )
            } else {
                Null
            }
        }.getOrDefault(Null)

    val sm = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
    val volumes =
        runCatching {
            sm?.storageVolumes?.map { v ->
                Obj(
                    mapOf(
                        "description" to optStr(v.getDescription(context)),
                        "state" to str(v.state),
                        "primary" to bool(v.isPrimary),
                        "removable" to bool(v.isRemovable),
                        "emulated" to bool(v.isEmulated),
                        "uuid" to optStr(v.uuid),
                    ),
                )
            }.orEmpty()
        }.getOrDefault(emptyList())

    return Obj(
        mapOf(
            "primary" to statsManager,
            "data" to statObj(Environment.getDataDirectory()),
            "system" to statObj(Environment.getRootDirectory()),
            "external" to statObj(Environment.getExternalStorageDirectory()),
            "cache" to statObj(context.cacheDir),
            "volumes" to Lst(volumes),
        ),
    )
}
