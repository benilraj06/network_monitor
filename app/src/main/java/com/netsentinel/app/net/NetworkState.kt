package com.netsentinel.app.net

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.net.Inet4Address

enum class NetType(val label: String) { NONE("Offline"), WIFI("Wi-Fi"), MOBILE("Mobile data"), ETHERNET("Ethernet"), OTHER("Other") }

data class NetInfo(
    val type: NetType = NetType.NONE,
    val roaming: Boolean = false,
    val metered: Boolean = false,
    val ssid: String? = null,
    val bssid: String? = null,
    val rssi: Int = 0,
    val linkSpeedMbps: Int = 0,
    val frequencyMhz: Int = 0,
    /** WifiInfo security type constant or -1 if unknown. */
    val security: Int = -1,
    val ipv4: String? = null,
    val prefix: Int = 0,
    val gateway: String? = null,
    val dns: List<String> = emptyList(),
    val privateDns: String? = null,
    val iface: String? = null,
    val hasIpv6: Boolean = false,
    val network: Network? = null,
) {
    val label: String
        get() = when (type) {
            NetType.WIFI -> ssid ?: "Wi-Fi"
            NetType.MOBILE -> if (roaming) "Mobile (roaming)" else "Mobile data"
            else -> type.label
        }

    val securityLabel: String
        get() = when (security) {
            0 -> "Open (unsecured)"
            1 -> "WEP (weak)"
            2 -> "WPA/WPA2-Personal"
            3 -> "WPA2/3-Enterprise"
            4 -> "WPA3-Personal"
            5 -> "WPA3-Enterprise 192-bit"
            6 -> "Enhanced Open (OWE)"
            7, 8 -> "WAPI"
            9 -> "WPA3-Enterprise"
            -1 -> "Unknown"
            else -> "Secured"
        }

    val unsecured: Boolean get() = type == NetType.WIFI && (security == 0 || security == 1)

    val channel: Int
        get() = when {
            frequencyMhz in 2412..2484 -> if (frequencyMhz == 2484) 14 else (frequencyMhz - 2407) / 5
            frequencyMhz in 5170..5895 -> (frequencyMhz - 5000) / 5
            frequencyMhz in 5955..7115 -> (frequencyMhz - 5950) / 5
            else -> 0
        }

    val band: String
        get() = when {
            frequencyMhz in 2400..2500 -> "2.4 GHz"
            frequencyMhz in 4900..5900 -> "5 GHz"
            frequencyMhz in 5925..7125 -> "6 GHz"
            else -> "—"
        }
}

/**
 * Tracks the device's real (underlying) network. Because NetSentinel excludes itself from its own VPN,
 * the default network seen by this process is always the physical one.
 */
class NetworkState(private val context: Context) {
    private val cm = context.getSystemService(ConnectivityManager::class.java)
    private val wm = context.applicationContext.getSystemService(WifiManager::class.java)
    private val pm = context.getSystemService(PowerManager::class.java)

    private val _info = MutableStateFlow(NetInfo())
    val info: StateFlow<NetInfo> = _info
    private val _screenOn = MutableStateFlow(pm.isInteractive)
    val screenOn: StateFlow<Boolean> = _screenOn

    private var caps: NetworkCapabilities? = null
    private var link: LinkProperties? = null
    private var current: Network? = null

    private val callback = if (Build.VERSION.SDK_INT >= 31) {
        object : ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {
            override fun onAvailable(network: Network) { current = network; publish() }
            override fun onCapabilitiesChanged(network: Network, c: NetworkCapabilities) { current = network; caps = c; publish() }
            override fun onLinkPropertiesChanged(network: Network, lp: LinkProperties) { current = network; link = lp; publish() }
            override fun onLost(network: Network) { if (network == current) { current = null; caps = null; link = null; publish() } }
        }
    } else {
        object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { current = network; publish() }
            override fun onCapabilitiesChanged(network: Network, c: NetworkCapabilities) { current = network; caps = c; publish() }
            override fun onLinkPropertiesChanged(network: Network, lp: LinkProperties) { current = network; link = lp; publish() }
            override fun onLost(network: Network) { if (network == current) { current = null; caps = null; link = null; publish() } }
        }
    }

    fun start() {
        try { cm.registerDefaultNetworkCallback(callback) } catch (_: Exception) {}
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF)
        }
        androidx.core.content.ContextCompat.registerReceiver(context, object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                _screenOn.value = i.action == Intent.ACTION_SCREEN_ON
            }
        }, filter, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    fun refresh() = publish()

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun publish() {
        val c = caps
        val lp = link
        if (current == null || c == null) {
            _info.value = NetInfo()
            return
        }
        val type = when {
            c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetType.WIFI
            c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetType.MOBILE
            c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> NetType.ETHERNET
            else -> NetType.OTHER
        }
        var wifi: WifiInfo? = null
        if (type == NetType.WIFI) {
            wifi = if (Build.VERSION.SDK_INT >= 31) c.transportInfo as? WifiInfo else null
            if (wifi == null) wifi = try { wm.connectionInfo } catch (_: Exception) { null }
        }
        val ssid = wifi?.ssid?.trim('"')?.takeIf { it.isNotBlank() && it != WifiManager.UNKNOWN_SSID && it != "<unknown ssid>" }
        val v4 = lp?.linkAddresses?.firstOrNull { it.address is Inet4Address }
        val gw = lp?.routes?.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }?.gateway?.hostAddress
        val security = if (Build.VERSION.SDK_INT >= 31 && wifi != null) {
            try { wifi.currentSecurityType } catch (_: Exception) { -1 }
        } else -1
        _info.value = NetInfo(
            type = type,
            roaming = !c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING),
            metered = !c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED),
            ssid = ssid,
            bssid = wifi?.bssid?.takeIf { it != "02:00:00:00:00:00" },
            rssi = wifi?.rssi ?: 0,
            linkSpeedMbps = wifi?.linkSpeed ?: 0,
            frequencyMhz = wifi?.frequency ?: 0,
            security = security,
            ipv4 = v4?.address?.hostAddress,
            prefix = v4?.prefixLength ?: 0,
            gateway = gw,
            dns = lp?.dnsServers?.mapNotNull { it.hostAddress } ?: emptyList(),
            privateDns = lp?.privateDnsServerName ?: if (lp?.isPrivateDnsActive == true) "automatic" else null,
            iface = lp?.interfaceName,
            hasIpv6 = lp?.linkAddresses?.any { it.address is java.net.Inet6Address && !it.address.isLinkLocalAddress } == true,
            network = current,
        )
    }
}
