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
// Network & Connectivity
// -------------------------------------------------------------------------

internal fun DeviceInfo.activeTransportName(): String {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return "none"
    val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return "none"
    return when {
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) -> "bluetooth"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "vpn"
        else -> "other"
    }
}

internal fun DeviceInfo.readLiveNetIfaces(): List<LiveNetIface> {
    val totRxB = TrafficStats.getTotalRxBytes().takeIf { it != TrafficStats.UNSUPPORTED.toLong() } ?: 0L
    val totTxB = TrafficStats.getTotalTxBytes().takeIf { it != TrafficStats.UNSUPPORTED.toLong() } ?: 0L
    val totRxP = TrafficStats.getTotalRxPackets().takeIf { it != TrafficStats.UNSUPPORTED.toLong() } ?: 0L
    val totTxP = TrafficStats.getTotalTxPackets().takeIf { it != TrafficStats.UNSUPPORTED.toLong() } ?: 0L
    val mobRxB = TrafficStats.getMobileRxBytes().takeIf { it != TrafficStats.UNSUPPORTED.toLong() } ?: 0L
    val mobTxB = TrafficStats.getMobileTxBytes().takeIf { it != TrafficStats.UNSUPPORTED.toLong() } ?: 0L
    val mobRxP = TrafficStats.getMobileRxPackets().takeIf { it != TrafficStats.UNSUPPORTED.toLong() } ?: 0L
    val mobTxP = TrafficStats.getMobileTxPackets().takeIf { it != TrafficStats.UNSUPPORTED.toLong() } ?: 0L

    val wifiRxB = (totRxB - mobRxB).coerceAtLeast(0L)
    val wifiTxB = (totTxB - mobTxB).coerceAtLeast(0L)
    val wifiRxP = (totRxP - mobRxP).coerceAtLeast(0L)
    val wifiTxP = (totTxP - mobTxP).coerceAtLeast(0L)

    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    val activeNet = cm?.activeNetwork
    val caps = activeNet?.let { cm.getNetworkCapabilities(it) }
    val lp = activeNet?.let { cm.getLinkProperties(it) }
    val activeIface = lp?.interfaceName?.takeIf { it.isNotBlank() }
    val isWifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
    val isCell = caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
    val mtu = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) (lp?.mtu?.takeIf { it > 0 } ?: 1500) else 1500
    val downMbps = caps?.linkDownstreamBandwidthKbps?.let { (it / 1000).coerceAtLeast(0) } ?: 0

    val wifiName = if (isWifi && activeIface != null) activeIface else "wlan0"
    val cellName = if (isCell && activeIface != null) activeIface else "rmnet0"

    val out = ArrayList<LiveNetIface>()
    out += LiveNetIface(
        name = wifiName,
        rxBytes = wifiRxB,
        txBytes = wifiTxB,
        rxPackets = wifiRxP,
        txPackets = wifiTxP,
        operState = if (isWifi || wifiRxB > 0 || wifiTxB > 0) "up" else "down",
        mtu = mtu,
        linkMbps = if (isWifi) downMbps else 0,
        isWireless = true,
    )
    if (cellName != wifiName && (isCell || mobRxB > 0 || mobTxB > 0)) {
        out += LiveNetIface(
            name = cellName,
            rxBytes = mobRxB,
            txBytes = mobTxB,
            rxPackets = mobRxP,
            txPackets = mobTxP,
            operState = if (isCell) "up" else "down",
            mtu = mtu,
            linkMbps = if (isCell) downMbps else 0,
            isWireless = true,
        )
    }
    out += loopbackIface()
    return out
}

private fun loopbackIface(): LiveNetIface =
    LiveNetIface(
        name = "lo",
        rxBytes = 0L,
        txBytes = 0L,
        rxPackets = 0L,
        txPackets = 0L,
        operState = "unknown",
        mtu = 65536,
        linkMbps = 0,
        isWireless = false,
    )

@Suppress("DEPRECATION")
internal fun DeviceInfo.networkObj(): Obj {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    val activeNet = cm?.activeNetwork
    val caps = activeNet?.let { cm.getNetworkCapabilities(it) }
    val lp = activeNet?.let { cm.getLinkProperties(it) }

    val transports = ArrayList<String>()
    if (caps != null) {
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) transports += "wifi"
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) transports += "cellular"
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) transports += "ethernet"
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH)) transports += "bluetooth"
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) transports += "vpn"
    }

    val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    val wifiObj =
        runCatching {
            val info: WifiInfo? = wm?.connectionInfo
            if (info == null || info.networkId == -1 && info.rssi <= -127) {
                Null
            } else {
                val freq = info.frequency
                val standard =
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        when (info.wifiStandard) {
                            1 -> "802.11a/b/g"
                            4 -> "Wi-Fi 4 (802.11n)"
                            5 -> "Wi-Fi 5 (802.11ac)"
                            6 -> "Wi-Fi 6 (802.11ax)"
                            7 -> "Wi-Fi 6E"
                            8 -> "Wi-Fi 7 (802.11be)"
                            else -> null
                        }
                    } else {
                        null
                    }
                Obj(
                    mapOf(
                        "ssid" to optStr(info.ssid?.trim('"')?.takeIf { it.isNotBlank() && it != "<unknown ssid>" }),
                        "bssid" to optStr(info.bssid?.takeIf { it != "02:00:00:00:00:00" }),
                        "rssiDbm" to num(info.rssi),
                        "linkSpeedMbps" to num(info.linkSpeed),
                        "txLinkSpeedMbps" to (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) optNum(info.txLinkSpeedMbps.takeIf { it > 0 }) else Null),
                        "rxLinkSpeedMbps" to (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) optNum(info.rxLinkSpeedMbps.takeIf { it > 0 }) else Null),
                        "frequencyMHz" to optNum(freq.takeIf { it > 0 }),
                        "channel" to optNum(wifiChannel(freq)),
                        "standard" to optStr(standard),
                    ),
                )
            }
        }.getOrDefault(Null)

    val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
    val cellObj =
        runCatching {
            if (tm == null) {
                Null
            } else {
                val netType =
                    runCatching {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) tm.dataNetworkType else tm.networkType
                    }.getOrNull()
                Obj(
                    mapOf(
                        "operator" to optStr(tm.networkOperatorName?.takeIf { it.isNotBlank() }),
                        "simOperator" to optStr(tm.simOperatorName?.takeIf { it.isNotBlank() }),
                        "simCountry" to optStr(tm.simCountryIso?.takeIf { it.isNotBlank() }),
                        "networkType" to optStr(netType?.let(::telephonyNetworkName)),
                        "phoneType" to
                            str(
                                when (tm.phoneType) {
                                    TelephonyManager.PHONE_TYPE_GSM -> "gsm"
                                    TelephonyManager.PHONE_TYPE_CDMA -> "cdma"
                                    TelephonyManager.PHONE_TYPE_SIP -> "sip"
                                    else -> "none"
                                },
                            ),
                        "simState" to
                            str(
                                when (tm.simState) {
                                    TelephonyManager.SIM_STATE_READY -> "ready"
                                    TelephonyManager.SIM_STATE_ABSENT -> "absent"
                                    TelephonyManager.SIM_STATE_PIN_REQUIRED -> "pin_required"
                                    TelephonyManager.SIM_STATE_PUK_REQUIRED -> "puk_required"
                                    TelephonyManager.SIM_STATE_NETWORK_LOCKED -> "network_locked"
                                    else -> "unknown"
                                },
                            ),
                    ),
                )
            }
        }.getOrDefault(Null)

    val addrs = lp?.linkAddresses?.map { it.address?.hostAddress.orEmpty() }?.filter { it.isNotBlank() }.orEmpty()
    val dns = lp?.dnsServers?.mapNotNull { it.hostAddress }.orEmpty()
    val sysIfaces =
        runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().map { nif ->
                Obj(
                    mapOf(
                        "name" to str(nif.name),
                        "up" to bool(runCatching { nif.isUp }.getOrDefault(false)),
                        "loopback" to bool(runCatching { nif.isLoopback }.getOrDefault(false)),
                        "mtu" to optNum(runCatching { nif.mtu }.getOrNull()),
                        "addresses" to Lst(nif.inetAddresses.toList().mapNotNull { it.hostAddress?.let(::str) }),
                    ),
                )
            }
        }.getOrDefault(emptyList())

    val liveIfaces = readLiveNetIfaces()
    return Obj(
        mapOf(
            "connected" to bool(caps != null),
            "transport" to str(activeTransportName()),
            "transports" to Lst(transports.map(::str)),
            "interface" to optStr(lp?.interfaceName),
            "mtu" to (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) optNum(lp?.mtu?.takeIf { it > 0 }) else Null),
            "downstreamKbps" to optNum(caps?.linkDownstreamBandwidthKbps),
            "upstreamKbps" to optNum(caps?.linkUpstreamBandwidthKbps),
            "metered" to bool(caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == false),
            "validated" to bool(caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true),
            "addresses" to Lst(addrs.map(::str)),
            "dns" to Lst(dns.map(::str)),
            "wifi" to wifiObj,
            "cellular" to cellObj,
            "traffic" to
                Lst(
                    liveIfaces.map { i ->
                        Obj(
                            mapOf(
                                "name" to str(i.name),
                                "rxBytes" to num(i.rxBytes),
                                "txBytes" to num(i.txBytes),
                                "rxPackets" to num(i.rxPackets),
                                "txPackets" to num(i.txPackets),
                                "state" to str(i.operState),
                                "mtu" to num(i.mtu),
                                "speedMbps" to num(i.linkMbps),
                            ),
                        )
                    },
                ),
            "systemInterfaces" to Lst(sysIfaces),
        ),
    )
}
