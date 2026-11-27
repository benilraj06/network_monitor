package com.netsentinel.app.vpn

import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.ParcelFileDescriptor
import com.netsentinel.app.App
import com.netsentinel.app.data.db.AlertType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch
import java.net.InetAddress

class FirewallVpnService : VpnService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var pfd: ParcelFileDescriptor? = null
    private var forwarder: Forwarder? = null
    private var configSignature = ""

    override fun onCreate() {
        super.onCreate()
        instance = this
        val g = App.graph
        scope.launch {
            g.network.info.distinctUntilChangedBy { it.network to it.hasIpv6 }.collect { info ->
                try { setUnderlyingNetworks(info.network?.let { arrayOf(it) }) } catch (_: Exception) {}
                if (pfd != null) startVpn(force = false) // re-establish if IPv6 availability changed
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopVpn()
                App.graph.prefs.update { it.copy(firewallEnabled = false) }
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_RELOAD -> if (pfd != null) startVpn(force = false)
            else -> startVpn(force = true) // includes always-on VPN starts (null action)
        }
        return START_STICKY
    }

    @Synchronized
    private fun startVpn(force: Boolean) {
        val g = App.graph
        if (prepare(this) != null) {
            g.scope.launch { g.alerts.raise(AlertType.SYSTEM, "Firewall needs permission", "Open NetSentinel to allow the VPN connection the firewall uses.") }
            stopSelf()
            return
        }
        val s = g.prefs.value
        val bypass = g.rules.bypassPackages().sorted()
        val ipv6 = g.network.info.value.hasIpv6
        val sig = "${bypass.joinToString()}|${s.allowLan}|${s.pcapEnabled}|${s.socksEnabled}${s.socksHost}${s.socksPort}|$ipv6"
        if (!force && sig == configSignature && pfd != null) return
        stopVpn()
        try {
            val b = Builder()
                .setSession("NetSentinel Firewall")
                .setMtu(1500)
                .setBlocking(false)
                .addAddress(TUN_V4, 32)
                .addDnsServer(DNS_V4)
            // Only capture IPv6 when the real network has it; otherwise apps would try (and fail) IPv6 first.
            if (ipv6) b.addAddress(TUN_V6, 128).addDnsServer(DNS_V6).addRoute("::", 0)
            if (s.allowLan) addRoutesExcludingLan(b) else b.addRoute("0.0.0.0", 0)
            b.addRoute(DNS_V4, 32)
            b.addDisallowedApplication(packageName)
            for (p in bypass) try { b.addDisallowedApplication(p) } catch (_: Exception) {}
            g.network.info.value.network?.let { b.setUnderlyingNetworks(arrayOf(it)) }
            b.setConfigureIntent(android.app.PendingIntent.getActivity(this, 0,
                Intent(this, com.netsentinel.app.ui.MainActivity::class.java), android.app.PendingIntent.FLAG_IMMUTABLE))
            val fd = b.establish() ?: run { stopSelf(); return }
            pfd = fd
            configSignature = sig
            forwarder = Forwarder(g, this, fd, InetAddress.getByName(DNS_V4).address, InetAddress.getByName(DNS_V6).address).also { it.start() }
            _running.value = true
            if (!s.firewallEnabled) g.prefs.update { it.copy(firewallEnabled = true) }
        } catch (e: Exception) {
            android.util.Log.e("VPN", "establish failed", e)
            stopVpn()
            stopSelf()
        }
    }

    /** Routes everything except private LAN ranges, so local devices stay reachable directly. */
    private fun addRoutesExcludingLan(b: Builder) {
        val excluded = listOf("10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16", "169.254.0.0/16", "224.0.0.0/3").map { cidr ->
            val (ip, pre) = cidr.split('/')
            val a = InetAddress.getByName(ip).address
            val v = ((a[0].toLong() and 0xFF) shl 24) or ((a[1].toLong() and 0xFF) shl 16) or ((a[2].toLong() and 0xFF) shl 8) or (a[3].toLong() and 0xFF)
            v to pre.toInt()
        }
        fun add(start: Long, prefix: Int) {
            val size = 1L shl (32 - prefix)
            val end = start + size - 1
            var overlap = false
            for ((es, ep) in excluded) {
                val eEnd = es + (1L shl (32 - ep)) - 1
                if (start >= es && end <= eEnd) return // fully excluded
                if (start <= eEnd && end >= es) overlap = true
            }
            if (!overlap) {
                val ip = "${(start shr 24) and 0xFF}.${(start shr 16) and 0xFF}.${(start shr 8) and 0xFF}.${start and 0xFF}"
                b.addRoute(ip, prefix)
            } else {
                add(start, prefix + 1)
                add(start + size / 2, prefix + 1)
            }
        }
        add(0, 0)
    }

    @Synchronized
    private fun stopVpn() {
        forwarder?.stop()
        forwarder = null
        try { pfd?.close() } catch (_: Exception) {}
        pfd = null
        _running.value = false
    }

    fun reevaluate() { forwarder?.reevaluate() }

    override fun onRevoke() {
        val g = App.graph
        stopVpn()
        g.prefs.update { it.copy(firewallEnabled = false) }
        g.scope.launch { g.alerts.raise(AlertType.SYSTEM, "Firewall stopped", "Another VPN app took over, so the NetSentinel firewall was turned off.") }
        super.onRevoke()
    }

    override fun onDestroy() {
        stopVpn()
        scope.cancel()
        instance = null
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.netsentinel.START"
        const val ACTION_STOP = "com.netsentinel.STOP"
        const val ACTION_RELOAD = "com.netsentinel.RELOAD"
        const val TUN_V4 = "198.18.0.1"
        const val DNS_V4 = "198.18.0.2"
        const val TUN_V6 = "fd66:6e73:656e::1"
        const val DNS_V6 = "fd66:6e73:656e::2"

        private val _running = MutableStateFlow(false)
        val running: StateFlow<Boolean> = _running
        @Volatile var instance: FirewallVpnService? = null; private set

        @androidx.annotation.VisibleForTesting
        internal fun setRunningForTest(v: Boolean) { _running.value = v }

        fun start(ctx: Context) = send(ctx, ACTION_START)
        fun stop(ctx: Context) = send(ctx, ACTION_STOP)
        fun reload(ctx: Context) { if (_running.value) send(ctx, ACTION_RELOAD) }

        private fun send(ctx: Context, action: String) {
            try { ctx.startService(Intent(ctx, FirewallVpnService::class.java).setAction(action)) } catch (_: Exception) {}
        }
    }
}
