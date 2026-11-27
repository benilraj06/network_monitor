package com.netsentinel.app.util

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs

object Fmt {
    fun bytes(b: Long): String {
        val v = abs(b).toDouble()
        return when {
            v < 1024 -> "$b B"
            v < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", v / 1024)
            v < 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1f MB", v / (1024 * 1024))
            else -> String.format(Locale.US, "%.2f GB", v / (1024.0 * 1024 * 1024))
        }
    }

    fun speed(bytesPerSec: Long): String {
        val v = bytesPerSec.toDouble()
        return when {
            v < 1024 -> "${bytesPerSec} B/s"
            v < 1024 * 1024 -> String.format(Locale.US, "%.0f KB/s", v / 1024)
            else -> String.format(Locale.US, "%.1f MB/s", v / (1024 * 1024))
        }
    }

    /** Compact speed for a status-bar icon: number and unit on two lines. */
    fun speedParts(bytesPerSec: Long): Pair<String, String> {
        val v = bytesPerSec.toDouble()
        return when {
            v < 1024 -> "${bytesPerSec}" to "B/s"
            v < 1024 * 1024 -> String.format(Locale.US, "%.0f", v / 1024) to "KB/s"
            v < 10 * 1024 * 1024 -> String.format(Locale.US, "%.1f", v / (1024 * 1024)) to "MB/s"
            else -> String.format(Locale.US, "%.0f", v / (1024 * 1024)) to "MB/s"
        }
    }

    fun mbps(bitsPerSec: Double) = String.format(Locale.US, "%.1f Mbps", bitsPerSec / 1_000_000)

    fun time(t: Long): String = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(t))
    fun timeShort(t: Long): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(t))
    fun date(t: Long): String = SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(t))
    fun dateTime(t: Long): String = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(t))
    fun dayName(t: Long): String = SimpleDateFormat("EEE", Locale.getDefault()).format(Date(t))

    fun ago(t: Long): String {
        val d = (System.currentTimeMillis() - t) / 1000
        return when {
            d < 5 -> "now"
            d < 60 -> "${d}s ago"
            d < 3600 -> "${d / 60}m ago"
            d < 86400 -> "${d / 3600}h ago"
            else -> "${d / 86400}d ago"
        }
    }

    fun duration(ms: Long): String {
        val s = ms / 1000
        return when {
            s < 60 -> "${s}s"
            s < 3600 -> "${s / 60}m ${s % 60}s"
            else -> "${s / 3600}h ${(s % 3600) / 60}m"
        }
    }

    fun proto(p: Int) = when (p) { 6 -> "TCP"; 17 -> "UDP"; 1 -> "ICMP"; 58 -> "ICMPv6"; else -> "IP/$p" }

    fun service(port: Int) = when (port) {
        20, 21 -> "FTP"; 22 -> "SSH"; 23 -> "Telnet"; 25, 465, 587 -> "SMTP"; 53 -> "DNS"; 80 -> "HTTP"
        110, 995 -> "POP3"; 123 -> "NTP"; 143, 993 -> "IMAP"; 443 -> "HTTPS"; 853 -> "DNS-over-TLS"
        1883, 8883 -> "MQTT"; 3478, 19302 -> "STUN"; 5222, 5223 -> "XMPP/Push"; 5228 -> "Google Push"
        8080 -> "HTTP-alt"; 8443 -> "HTTPS-alt"; 3389 -> "RDP"; 5353 -> "mDNS"; 1900 -> "SSDP"
        else -> null
    }

    fun flag(cc: String?): String {
        if (cc == null || cc.length != 2) return "🌐"
        val up = cc.uppercase()
        return String(Character.toChars(0x1F1E6 + (up[0] - 'A'))) + String(Character.toChars(0x1F1E6 + (up[1] - 'A')))
    }
}

object Time {
    fun minute(t: Long = System.currentTimeMillis()) = t / 60_000 * 60_000

    fun startOfDay(t: Long = System.currentTimeMillis()): Long = Calendar.getInstance().apply {
        timeInMillis = t
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    fun daysAgo(n: Int): Long = startOfDay() - n * 86_400_000L

    fun startOfWeek(): Long = Calendar.getInstance().apply {
        timeInMillis = startOfDay()
        set(Calendar.DAY_OF_WEEK, firstDayOfWeek)
    }.timeInMillis

    fun startOfMonth(): Long = Calendar.getInstance().apply {
        timeInMillis = startOfDay()
        set(Calendar.DAY_OF_MONTH, 1)
    }.timeInMillis

    /** Start of the current billing cycle given the day of month it resets on. */
    fun cycleStart(day: Int): Long {
        val c = Calendar.getInstance().apply { timeInMillis = startOfDay() }
        val today = c.get(Calendar.DAY_OF_MONTH)
        if (today < day) c.add(Calendar.MONTH, -1)
        c.set(Calendar.DAY_OF_MONTH, day.coerceAtMost(c.getActualMaximum(Calendar.DAY_OF_MONTH)))
        return c.timeInMillis
    }

    fun cycleEnd(day: Int): Long {
        val c = Calendar.getInstance().apply { timeInMillis = cycleStart(day) }
        c.add(Calendar.MONTH, 1)
        return c.timeInMillis
    }

    fun hourOfDay(): Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
}
