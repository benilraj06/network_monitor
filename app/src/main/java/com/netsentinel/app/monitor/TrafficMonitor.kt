package com.netsentinel.app.monitor

import android.net.TrafficStats
import com.netsentinel.app.Graph
import com.netsentinel.app.data.db.AppTraffic
import com.netsentinel.app.data.db.DailyUsage
import com.netsentinel.app.data.db.TrafficMinute
import com.netsentinel.app.data.db.WifiUsage
import com.netsentinel.app.net.NetType
import com.netsentinel.app.vpn.Accounting
import com.netsentinel.app.util.Time
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class SpeedSample(val time: Long, val rx: Long, val tx: Long) { val total get() = rx + tx }

/**
 * Samples device traffic once per second. TrafficStats counts VPN traffic twice (once on the tun interface and once
 * on the physical one), so bytes moved through the tun device by the firewall are subtracted.
 */
class TrafficMonitor(private val g: Graph) {
    private val _speed = MutableStateFlow(SpeedSample(0, 0, 0))
    val speed: StateFlow<SpeedSample> = _speed
    private val _history = MutableStateFlow<List<SpeedSample>>(emptyList())
    val history: StateFlow<List<SpeedSample>> = _history
    private val _appSpeeds = MutableStateFlow<Map<String, SpeedSample>>(emptyMap())
    val appSpeeds: StateFlow<Map<String, SpeedSample>> = _appSpeeds
    private val _today = MutableStateFlow(0L)
    val today: StateFlow<Long> = _today

    private var lastRx = -1L; private var lastTx = 0L
    private var lastMobRx = 0L; private var lastMobTx = 0L
    private var lastTunW = 0L; private var lastTunR = 0L
    private var minute = Time.minute()
    private var minRx = 0L; private var minTx = 0L; private var minMobRx = 0L; private var minMobTx = 0L
    private val minApps = HashMap<String, LongArray>()
    private var lastPrune = 0L

    /** Seeds the live flows; used by screenshot tests. */
    @androidx.annotation.VisibleForTesting
    internal fun inject(history: List<SpeedSample>, apps: Map<String, SpeedSample>, today: Long) {
        _history.value = history; _speed.value = history.lastOrNull() ?: _speed.value
        _appSpeeds.value = apps; _today.value = today
        lastRx = Long.MAX_VALUE // freeze sampling so injected values stay visible
    }

    fun start() {
        g.scope.launch(Dispatchers.IO) {
            val day = Time.startOfDay()
            _today.value = g.db.traffic().dailySince(day).sumOf { it.rx + it.tx }
            while (isActive) {
                try { tick() } catch (_: Exception) {}
                delay(1000)
            }
        }
    }

    private suspend fun tick() {
        val now = System.currentTimeMillis()
        val rx = TrafficStats.getTotalRxBytes(); val tx = TrafficStats.getTotalTxBytes()
        val mrx = TrafficStats.getMobileRxBytes().coerceAtLeast(0); val mtx = TrafficStats.getMobileTxBytes().coerceAtLeast(0)
        val tw = Accounting.tunWritten.get(); val tr = Accounting.tunRead.get()
        if (lastRx == Long.MAX_VALUE) return
        if (lastRx < 0) {
            lastRx = rx; lastTx = tx; lastMobRx = mrx; lastMobTx = mtx; lastTunW = tw; lastTunR = tr
            return
        }
        var dRx = (rx - lastRx) - (tw - lastTunW)
        var dTx = (tx - lastTx) - (tr - lastTunR)
        val dMrx = (mrx - lastMobRx).coerceAtLeast(0); val dMtx = (mtx - lastMobTx).coerceAtLeast(0)
        if (dRx < 0 || dRx > 1L shl 34) dRx = 0
        if (dTx < 0 || dTx > 1L shl 34) dTx = 0
        lastRx = rx; lastTx = tx; lastMobRx = mrx; lastMobTx = mtx; lastTunW = tw; lastTunR = tr

        val sample = SpeedSample(now, dRx, dTx)
        _speed.value = sample
        val h = _history.value
        _history.value = (if (h.size >= 300) h.drop(h.size - 299) else h) + sample
        _today.value += dRx + dTx

        val apps = Accounting.drain()
        _appSpeeds.value = apps.mapValues { SpeedSample(now, it.value.first, it.value.second) }
        for ((pkg, v) in apps) {
            val a = minApps.getOrPut(pkg) { LongArray(2) }
            a[0] += v.first; a[1] += v.second
        }
        minRx += dRx; minTx += dTx; minMobRx += dMrx; minMobTx += dMtx

        val m = Time.minute(now)
        if (m != minute) flush(m)
        if (now - lastPrune > 3_600_000) prune(now)
    }

    private suspend fun flush(newMinute: Long) {
        val info = g.network.info.value
        val net = when (info.type) { NetType.WIFI -> 1; NetType.MOBILE -> 2; else -> 0 }
        val dao = g.db.traffic()
        if (minRx + minTx > 0) dao.upsertMinute(TrafficMinute(minute, minRx, minTx, net))
        for ((pkg, a) in minApps) {
            val prev = dao.appMinute(minute, pkg)
            dao.upsertApp(AppTraffic(minute, pkg, a[0] + (prev?.rx ?: 0), a[1] + (prev?.tx ?: 0)))
        }
        val day = Time.startOfDay(minute)
        if (_today.value > 0 && day != Time.startOfDay(newMinute)) _today.value = 0
        val mob = minMobRx + minMobTx
        val wifiRx = (minRx - minMobRx).coerceAtLeast(0); val wifiTx = (minTx - minMobTx).coerceAtLeast(0)
        if (mob > 0) {
            val d = dao.daily(day, 1)
            dao.upsertDaily(DailyUsage(day, 1, (d?.rx ?: 0) + minMobRx, (d?.tx ?: 0) + minMobTx))
        }
        if (wifiRx + wifiTx > 0) {
            val d = dao.daily(day, 0)
            dao.upsertDaily(DailyUsage(day, 0, (d?.rx ?: 0) + wifiRx, (d?.tx ?: 0) + wifiTx))
            val ssid = info.ssid
            if (info.type == NetType.WIFI && ssid != null) {
                val w = dao.wifiDay(day, ssid)
                dao.upsertWifi(WifiUsage(day, ssid, (w?.rx ?: 0) + wifiRx, (w?.tx ?: 0) + wifiTx))
            }
        }
        minute = newMinute
        minRx = 0; minTx = 0; minMobRx = 0; minMobTx = 0
        minApps.clear()
    }

    private suspend fun prune(now: Long) {
        lastPrune = now
        val keep = g.prefs.value.logRetentionDays.coerceAtLeast(1) * 86_400_000L
        g.db.traffic().pruneMinutes(now - 7 * 86_400_000L)
        g.db.traffic().pruneApp(now - 30 * 86_400_000L)
        g.db.connections().prune(now - keep)
        g.db.dns().prune(now - keep)
        g.db.domainRules().deleteExpired(now)
    }
}
