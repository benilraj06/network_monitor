package com.netsentinel.app.monitor

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.RemoteViews
import android.os.Build
import com.netsentinel.app.App
import com.netsentinel.app.R
import com.netsentinel.app.ui.MainActivity
import com.netsentinel.app.util.Fmt
import com.netsentinel.app.vpn.FirewallVpnService

object Widgets {
    fun updateAll(ctx: Context, rx: Long, tx: Long, today: Long, firewallOn: Boolean) {
        val awm = AppWidgetManager.getInstance(ctx)
        val speedIds = awm.getAppWidgetIds(ComponentName(ctx, SpeedWidget::class.java))
        if (speedIds.isNotEmpty()) {
            val v = RemoteViews(ctx.packageName, R.layout.widget_speed)
            v.setTextViewText(R.id.w_down, Fmt.speed(rx))
            v.setTextViewText(R.id.w_up, Fmt.speed(tx))
            v.setTextViewText(R.id.w_today, "Today ${Fmt.bytes(today)}")
            v.setTextViewText(R.id.w_status, if (firewallOn) "● Firewall on" else "○ Firewall off")
            v.setOnClickPendingIntent(R.id.w_root, Notifications.openApp(ctx))
            awm.updateAppWidget(speedIds, v)
        }
        val fwIds = awm.getAppWidgetIds(ComponentName(ctx, FirewallWidget::class.java))
        if (fwIds.isNotEmpty()) {
            val v = RemoteViews(ctx.packageName, R.layout.widget_firewall)
            v.setTextViewText(R.id.w_fw_state, if (firewallOn) "ON" else "OFF")
            v.setTextViewText(R.id.w_fw_label, if (firewallOn) "Protected" else "Tap to enable")
            v.setInt(R.id.w_fw_root, "setBackgroundResource", if (firewallOn) R.drawable.widget_bg_on else R.drawable.widget_bg)
            val toggle = PendingIntent.getBroadcast(ctx, 7, Intent(ctx, FirewallWidget::class.java).setAction(FirewallWidget.ACTION_TOGGLE),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            v.setOnClickPendingIntent(R.id.w_fw_root, toggle)
            awm.updateAppWidget(fwIds, v)
        }
    }

    fun refresh(ctx: Context) {
        val g = App.graph
        updateAll(ctx, g.traffic.speed.value.rx, g.traffic.speed.value.tx, g.traffic.today.value, FirewallVpnService.running.value)
    }

    /** Turns the firewall on or off; opens the app when the VPN permission hasn't been granted yet. */
    fun toggleFirewall(ctx: Context): Boolean {
        if (FirewallVpnService.running.value) {
            FirewallVpnService.stop(ctx)
            return true
        }
        if (VpnService.prepare(ctx) != null) return false
        FirewallVpnService.start(ctx)
        return true
    }
}

class SpeedWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        MonitorService.start(context)
        Widgets.refresh(context)
    }
}

class FirewallWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) = Widgets.refresh(context)

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_TOGGLE) {
            if (!Widgets.toggleFirewall(context)) {
                context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            Widgets.refresh(context)
        }
    }

    companion object { const val ACTION_TOGGLE = "com.netsentinel.WIDGET_TOGGLE" }
}

class FirewallTile : TileService() {
    override fun onStartListening() = refresh()

    private fun refresh() {
        val t = qsTile ?: return
        val on = FirewallVpnService.running.value
        t.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.label = "Firewall"
        if (Build.VERSION.SDK_INT >= 29) t.subtitle = if (on) "On" else "Off"
        t.updateTile()
    }

    override fun onClick() {
        if (!Widgets.toggleFirewall(this)) openApp() else {
            qsTile?.let { it.state = if (it.state == Tile.STATE_ACTIVE) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE; it.updateTile() }
        }
    }

    @Suppress("DEPRECATION")
    private fun openApp() {
        val i = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE))
        else startActivityAndCollapse(i)
    }
}

class LockdownTile : TileService() {
    override fun onStartListening() = refresh()

    private fun refresh() {
        val t = qsTile ?: return
        val on = App.graph.prefs.value.lockdown
        t.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.label = "Lockdown"
        if (Build.VERSION.SDK_INT >= 29) t.subtitle = if (on) "Only allowed apps" else "Off"
        t.updateTile()
    }

    override fun onClick() {
        App.graph.prefs.update { it.copy(lockdown = !it.lockdown) }
        refresh()
    }
}
