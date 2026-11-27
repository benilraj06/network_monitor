package com.netsentinel.app.data

import android.app.AppOpsManager
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.net.ConnectivityManager
import android.os.Process
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class AppUsage(
    val uid: Int,
    var wifiRx: Long = 0, var wifiTx: Long = 0,
    var mobileRx: Long = 0, var mobileTx: Long = 0,
    var foreground: Long = 0, var background: Long = 0,
) {
    val wifi get() = wifiRx + wifiTx
    val mobile get() = mobileRx + mobileTx
    val total get() = wifi + mobile
    val rx get() = wifiRx + mobileRx
    val tx get() = wifiTx + mobileTx
}

data class DayUsage(val day: Long, val wifi: Long, val mobile: Long) { val total get() = wifi + mobile }
data class UsageBucket(val start: Long, val wifi: Long, val mobile: Long)

/** Per-app usage history from the system's NetworkStatsManager (requires Usage Access). */
class UsageRepository(private val context: Context) {
    private val nsm = context.getSystemService(NetworkStatsManager::class.java)

    fun hasAccess(): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java)
        val mode = ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    suspend fun appUsage(start: Long, end: Long): Map<Int, AppUsage> = withContext(Dispatchers.IO) {
        val out = HashMap<Int, AppUsage>()
        if (!hasAccess()) return@withContext out
        for (type in intArrayOf(ConnectivityManager.TYPE_WIFI, ConnectivityManager.TYPE_MOBILE)) {
            try {
                val stats = nsm.querySummary(type, null, start, end)
                val b = NetworkStats.Bucket()
                while (stats.hasNextBucket()) {
                    stats.getNextBucket(b)
                    val u = out.getOrPut(b.uid) { AppUsage(b.uid) }
                    if (type == ConnectivityManager.TYPE_WIFI) { u.wifiRx += b.rxBytes; u.wifiTx += b.txBytes }
                    else { u.mobileRx += b.rxBytes; u.mobileTx += b.txBytes }
                    when (b.state) {
                        NetworkStats.Bucket.STATE_FOREGROUND -> u.foreground += b.rxBytes + b.txBytes
                        else -> u.background += b.rxBytes + b.txBytes
                    }
                }
                stats.close()
            } catch (_: Exception) {}
        }
        out
    }

    suspend fun device(start: Long, end: Long, type: Int): Pair<Long, Long> = withContext(Dispatchers.IO) {
        if (!hasAccess()) return@withContext 0L to 0L
        try {
            val b = nsm.querySummaryForDevice(type, null, start, end)
            b.rxBytes to b.txBytes
        } catch (_: Exception) { 0L to 0L }
    }

    suspend fun daily(days: Int, dayStart: (Int) -> Long): List<DayUsage> = withContext(Dispatchers.IO) {
        if (!hasAccess()) return@withContext emptyList()
        (days - 1 downTo 0).map { n ->
            val s = dayStart(n); val e = s + 86_400_000L
            val w = device(s, e, ConnectivityManager.TYPE_WIFI)
            val m = device(s, e, ConnectivityManager.TYPE_MOBILE)
            DayUsage(s, w.first + w.second, m.first + m.second)
        }
    }

    suspend fun appTimeline(uid: Int, start: Long, end: Long): List<UsageBucket> = withContext(Dispatchers.IO) {
        if (!hasAccess()) return@withContext emptyList()
        val map = sortedMapOf<Long, LongArray>()
        for (type in intArrayOf(ConnectivityManager.TYPE_WIFI, ConnectivityManager.TYPE_MOBILE)) {
            try {
                val stats = nsm.queryDetailsForUid(type, null, start, end, uid)
                val b = NetworkStats.Bucket()
                while (stats.hasNextBucket()) {
                    stats.getNextBucket(b)
                    val day = b.startTimeStamp / 3_600_000 * 3_600_000
                    val a = map.getOrPut(day) { LongArray(2) }
                    a[if (type == ConnectivityManager.TYPE_WIFI) 0 else 1] += b.rxBytes + b.txBytes
                }
                stats.close()
            } catch (_: Exception) {}
        }
        map.map { (k, v) -> UsageBucket(k, v[0], v[1]) }
    }
}
