package com.netsentinel.app.tools

import com.netsentinel.app.Graph
import com.netsentinel.app.data.db.AlertType
import com.netsentinel.app.data.db.LanDevice
import com.netsentinel.app.net.NetType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicInteger

data class ScanState(val running: Boolean = false, val progress: Float = 0f, val found: Int = 0, val subnet: String? = null, val lastScan: Long = 0)

/** Finds devices on the local Wi-Fi network (GlassWire "Things"-style) and alerts when a new one appears. */
class LanScanner(private val g: Graph) {
    private val _state = MutableStateFlow(ScanState())
    val state: StateFlow<ScanState> = _state
    private var job: Job? = null

    private val probePorts = listOf(80, 443, 22, 445, 139, 62078, 8008, 8009, 554, 9100, 631, 7000, 5000, 8080, 53, 1900, 3689, 548)

    init {
        g.scope.launch(Dispatchers.IO) {
            delay(120_000)
            while (isActive) {
                val s = g.prefs.value
                if (s.alertNewDevice && s.onboardingDone && g.network.info.value.type == NetType.WIFI && !_state.value.running) scan(quiet = true)
                delay(30 * 60_000L)
            }
        }
    }

    fun scan(quiet: Boolean = false) {
        if (job?.isActive == true) return
        job = g.scope.launch(Dispatchers.IO) { runScan(quiet) }
    }

    private suspend fun runScan(quiet: Boolean) {
        val info = g.network.info.value
        val ip = info.ipv4 ?: return
        if (info.type != NetType.WIFI && info.type != NetType.ETHERNET) return
        val prefix = info.prefix.coerceIn(24, 30)
        val base = ip.split('.').map { it.toInt() }
        val ipInt = (base[0] shl 24) or (base[1] shl 16) or (base[2] shl 8) or base[3]
        val mask = -1 shl (32 - prefix)
        val net = ipInt and mask
        val count = (1 shl (32 - prefix)) - 2
        val hosts = (1..count).map { net + it }.map { "${(it ushr 24) and 0xFF}.${(it ushr 16) and 0xFF}.${(it ushr 8) and 0xFF}.${it and 0xFF}" }
        val subnet = "${hosts.first().substringBeforeLast('.')}.0/$prefix"
        _state.value = ScanState(true, 0f, 0, subnet, _state.value.lastScan)
        val hadDevices = g.db.lanDevices().get(info.gateway ?: "") != null
        g.db.lanDevices().markAllOffline()
        val done = AtomicInteger()
        val found = AtomicInteger()
        NetTools.parallel(hosts, 48) { host ->
            val open = ArrayList<Int>()
            var alive = host == ip
            if (!alive) alive = try { InetAddress.getByName(host).isReachable(350) } catch (_: Exception) { false }
            for (p in probePorts.take(if (alive) probePorts.size else 6)) {
                when (NetTools.probe(host, p, if (alive) 250 else 180)) {
                    true -> { open += p; alive = true }
                    false -> alive = true
                    null -> {}
                }
            }
            if (alive) {
                found.incrementAndGet()
                val name = try { InetAddress.getByName(host).canonicalHostName.takeIf { it != host } } catch (_: Exception) { null }
                val existing = g.db.lanDevices().get(host)
                val kind = guessKind(host, ip, info.gateway, open, name)
                g.db.lanDevices().upsert(
                    (existing ?: LanDevice(ip = host)).copy(hostname = name ?: existing?.hostname, kind = kind, openPorts = open.sorted().joinToString(","),
                        ssid = info.ssid, lastSeen = System.currentTimeMillis(), online = true)
                )
                if (existing == null && hadDevices && host != ip && g.prefs.value.alertNewDevice) {
                    g.alerts.raise(AlertType.NEW_DEVICE, "New device on your network", "${name ?: host} ($kind) joined ${info.ssid ?: "your network"}.", dedupeMs = 0)
                }
            }
            val d = done.incrementAndGet()
            _state.value = _state.value.copy(progress = d.toFloat() / hosts.size, found = found.get())
        }
        _state.value = _state.value.copy(running = false, progress = 1f, lastScan = System.currentTimeMillis())
    }

    companion object {
        fun guessKind(ip: String, self: String, gateway: String?, ports: List<Int>, name: String?): String {
            val n = name?.lowercase() ?: ""
            return when {
                ip == self -> "This phone"
                ip == gateway -> "Router / gateway"
                62078 in ports || n.contains("iphone") || n.contains("ipad") -> "Apple device"
                8008 in ports || 8009 in ports || n.contains("chromecast") -> "Chromecast / Google TV"
                7000 in ports || 3689 in ports -> "AirPlay / Apple TV"
                554 in ports || n.contains("cam") -> "IP camera"
                9100 in ports || 631 in ports || n.contains("print") -> "Printer"
                548 in ports || n.contains("nas") || n.contains("synology") -> "NAS / file server"
                445 in ports || 139 in ports -> "Computer (Windows/SMB)"
                22 in ports -> "Computer / server (SSH)"
                n.contains("android") || n.contains("galaxy") || n.contains("pixel") -> "Android device"
                1900 in ports -> "Smart home / media device"
                80 in ports || 443 in ports || 8080 in ports -> "Web-managed device"
                else -> "Unknown device"
            }
        }
    }
}
