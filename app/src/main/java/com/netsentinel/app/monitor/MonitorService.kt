package com.netsentinel.app.monitor

import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.netsentinel.app.App
import com.netsentinel.app.vpn.FirewallVpnService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Keeps NetSentinel alive in the background and shows the live speed notification. Traffic sampling itself runs
 * in [TrafficMonitor]; this service only presents it and hosts long-running helpers like the web dashboard.
 */
class MonitorService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val web = WebDashboard()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val g = App.graph
        val n = Notifications.monitor(this, 0, 0, g.traffic.today.value, FirewallVpnService.running.value, 0, g.prefs.value.speedInStatusBar)
        ServiceCompat.startForeground(this, Notifications.ID_MONITOR, n,
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0)
        val nm = getSystemService(NotificationManager::class.java)
        scope.launch {
            var tick = 0
            var lastText = ""
            while (isActive) {
                val s = g.prefs.value
                val sp = g.traffic.speed.value
                val today = g.traffic.today.value
                val fw = FirewallVpnService.running.value
                val blocked = g.logger.blockedThisSession.value
                if (s.speedNotification) {
                    val text = "${sp.rx}|${sp.tx}|${today / 100_000}|$fw|$blocked|${s.speedInStatusBar}"
                    if (text != lastText) {
                        nm.notify(Notifications.ID_MONITOR, Notifications.monitor(this@MonitorService, sp.rx, sp.tx, today, fw, blocked, s.speedInStatusBar))
                        lastText = text
                    }
                }
                if (tick % 5 == 0) Widgets.updateAll(this@MonitorService, sp.rx, sp.tx, today, fw)
                if (tick % 10 == 0) {
                    if (s.webDashboard) web.start(s.webDashboardPort) else web.stop()
                }
                tick++
                delay(1000)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        scope.cancel()
        web.stop()
        super.onDestroy()
    }

    companion object {
        fun start(ctx: Context) {
            try { ContextCompat.startForegroundService(ctx, Intent(ctx, MonitorService::class.java)) } catch (_: Exception) {}
        }
        fun stop(ctx: Context) { ctx.stopService(Intent(ctx, MonitorService::class.java)) }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val g = App.graph
        if (!g.prefs.value.onboardingDone) return
        MonitorService.start(context)
        if (g.prefs.value.firewallEnabled && VpnService.prepare(context) == null) FirewallVpnService.start(context)
    }
}
