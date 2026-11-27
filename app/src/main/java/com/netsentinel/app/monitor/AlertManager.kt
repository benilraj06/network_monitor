package com.netsentinel.app.monitor

import android.app.NotificationManager
import androidx.core.app.NotificationCompat
import com.netsentinel.app.Graph
import com.netsentinel.app.R
import com.netsentinel.app.data.db.AlertEntity
import com.netsentinel.app.data.db.AlertType
import com.netsentinel.app.util.Time

class AlertManager(private val g: Graph) {

    fun inQuietHours(): Boolean {
        val s = g.prefs.value
        if (!s.quietHoursEnabled) return false
        val h = Time.hourOfDay()
        return if (s.quietStartHour <= s.quietEndHour) h in s.quietStartHour until s.quietEndHour
        else h >= s.quietStartHour || h < s.quietEndHour
    }

    /**
     * Records an alert and shows a notification. [dedupeMs] suppresses the same type/package pair within the window.
     */
    suspend fun raise(type: String, title: String, message: String, pkg: String? = null, dedupeMs: Long = 0, notify: Boolean = true): Boolean {
        if (dedupeMs > 0 && g.db.alerts().countRecent(type, pkg, System.currentTimeMillis() - dedupeMs) > 0) return false
        val id = g.db.alerts().insert(AlertEntity(type = type, title = title, message = message, packageName = pkg))
        if (notify && !inQuietHours()) {
            val route = if (pkg != null && g.apps.forPackage(pkg) != null) "app/$pkg" else "alerts"
            val n = NotificationCompat.Builder(g.context, Notifications.CH_ALERTS)
                .setSmallIcon(R.drawable.ic_shield)
                .setContentTitle(title)
                .setContentText(message)
                .setStyle(NotificationCompat.BigTextStyle().bigText(message))
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(Notifications.openApp(g.context, route, id.toInt()))
                .build()
            g.context.getSystemService(NotificationManager::class.java).notify(1000 + (type + pkg).hashCode().and(0xFFFFF), n)
        }
        return true
    }

    suspend fun newApp(pkg: String) {
        if (!g.prefs.value.alertNewApp) return
        val label = g.apps.label(pkg)
        raise(AlertType.NEW_APP, "$label is online", "$label connected to the internet for the first time.", pkg, dedupeMs = 86_400_000)
    }

    suspend fun newHost(pkg: String, host: String) {
        if (!g.prefs.value.alertNewHost) return
        val label = g.apps.label(pkg)
        raise(AlertType.NEW_HOST, "$label contacted a new server", host, pkg, dedupeMs = 60_000)
    }

    suspend fun unencrypted(pkg: String, host: String) {
        if (!g.prefs.value.alertUnencrypted) return
        val label = g.apps.label(pkg)
        raise(AlertType.UNENCRYPTED, "Unencrypted traffic from $label", "$label sent data without encryption (HTTP) to $host.", pkg, dedupeMs = 3_600_000)
    }
}
