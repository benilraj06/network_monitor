package com.netsentinel.app.monitor

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import androidx.core.app.NotificationCompat
import androidx.core.graphics.drawable.IconCompat
import com.netsentinel.app.R
import com.netsentinel.app.ui.MainActivity
import com.netsentinel.app.util.Fmt

object Notifications {
    const val CH_MONITOR = "monitor"
    const val CH_ALERTS = "alerts"
    const val CH_PROMPTS = "prompts"
    const val CH_REPORTS = "reports"
    const val ID_MONITOR = 1
    const val ID_REPORT = 2

    fun createChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_MONITOR, "Live speed & firewall status", NotificationManager.IMPORTANCE_LOW).apply {
            setShowBadge(false)
            description = "Persistent notification with live network speed"
        })
        nm.createNotificationChannel(NotificationChannel(CH_ALERTS, "Security & usage alerts", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "New apps, data limits, unsafe Wi-Fi and more"
        })
        nm.createNotificationChannel(NotificationChannel(CH_PROMPTS, "Connection prompts", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Ask before new apps connect to the internet"
        })
        nm.createNotificationChannel(NotificationChannel(CH_REPORTS, "Weekly reports", NotificationManager.IMPORTANCE_DEFAULT))
    }

    fun openApp(ctx: Context, route: String? = null, request: Int = 0): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            route?.let { putExtra(MainActivity.EXTRA_ROUTE, it) }
        }
        return PendingIntent.getActivity(ctx, request, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    /** Renders the current download speed as a status-bar icon (number on top, unit below). */
    fun speedIcon(bytesPerSec: Long): IconCompat {
        val size = 96
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val (num, unit) = Fmt.speedParts(bytesPerSec)
        paint.textSize = if (num.length >= 4) 44f else 56f
        c.drawText(num, size / 2f, 52f, paint)
        paint.textSize = 34f
        c.drawText(unit, size / 2f, 90f, paint)
        return IconCompat.createWithBitmap(bmp)
    }

    fun monitor(
        ctx: Context, rx: Long, tx: Long, today: Long, firewallOn: Boolean, blocked: Int, showSpeedIcon: Boolean,
    ) = NotificationCompat.Builder(ctx, CH_MONITOR)
        .apply { if (showSpeedIcon) setSmallIcon(speedIcon(rx + tx)) else setSmallIcon(R.drawable.ic_shield) }
        .setContentTitle("↓ ${Fmt.speed(rx)}   ↑ ${Fmt.speed(tx)}")
        .setContentText(buildString {
            append("Today ${Fmt.bytes(today)}")
            append(if (firewallOn) " · Firewall on · $blocked blocked" else " · Firewall off")
        })
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setShowWhen(false)
        .setSilent(true)
        .setCategory(NotificationCompat.CATEGORY_STATUS)
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .setContentIntent(openApp(ctx))
        .build()
}
