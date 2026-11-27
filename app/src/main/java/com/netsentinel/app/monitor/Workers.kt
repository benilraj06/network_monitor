package com.netsentinel.app.monitor

import android.app.NotificationManager
import android.content.Context
import android.net.ConnectivityManager
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.netsentinel.app.App
import com.netsentinel.app.R
import com.netsentinel.app.util.Fmt
import com.netsentinel.app.util.Time
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

class WeeklyReportWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val g = App.graph
        if (!g.prefs.value.weeklyReport) return Result.success()
        val since = Time.daysAgo(7)
        val now = System.currentTimeMillis()
        val daily = g.db.traffic().dailySince(since)
        val wifi = daily.filter { it.network == 0 }.sumOf { it.rx + it.tx }
        val mobile = daily.filter { it.network == 1 }.sumOf { it.rx + it.tx }
        val top = if (g.usage.hasAccess()) {
            g.usage.appUsage(since, now).values.sortedByDescending { it.total }.take(3).map { "${g.apps.forUid(it.uid).label} ${Fmt.bytes(it.total)}" }
        } else {
            g.db.traffic().appsBetween(since, now).take(3).map { "${g.apps.label(it.packageName)} ${Fmt.bytes(it.rx + it.tx)}" }
        }
        val blocked = g.db.connections().blockedCountNow(since)
        val alerts = g.db.alerts().countSince(since)
        val text = buildString {
            appendLine("Wi-Fi ${Fmt.bytes(wifi)} · Mobile ${Fmt.bytes(mobile)}")
            if (top.isNotEmpty()) appendLine("Top apps: ${top.joinToString(", ")}")
            append("$blocked connections blocked · $alerts alerts")
        }
        val n = NotificationCompat.Builder(applicationContext, Notifications.CH_REPORTS)
            .setSmallIcon(R.drawable.ic_shield)
            .setContentTitle("Your weekly network report")
            .setContentText("Wi-Fi ${Fmt.bytes(wifi)} · Mobile ${Fmt.bytes(mobile)} · $blocked blocked")
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(Notifications.openApp(applicationContext, "usage"))
            .setAutoCancel(true)
            .build()
        applicationContext.getSystemService(NotificationManager::class.java).notify(Notifications.ID_REPORT, n)
        return Result.success()
    }
}

class BlocklistUpdateWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val g = App.graph
        if (g.prefs.value.autoUpdateBlocklists) g.blocklists.updateAll()
        return Result.success()
    }
}

/**
 * Tiny HTTP server so the phone's stats can be viewed from a computer on the same Wi-Fi.
 * Protected by a random token that must be passed as ?t=TOKEN.
 */
class WebDashboard {
    @Volatile private var server: ServerSocket? = null
    private var port = 0

    fun start(p: Int) {
        if (server != null && port == p) return
        stop()
        port = p
        try {
            val ss = ServerSocket(p)
            server = ss
            thread(name = "web-dashboard", isDaemon = true) {
                while (!ss.isClosed) {
                    try {
                        val c = ss.accept()
                        thread(isDaemon = true) { handle(c) }
                    } catch (_: Exception) { break }
                }
            }
        } catch (_: Exception) { server = null }
    }

    fun stop() {
        try { server?.close() } catch (_: Exception) {}
        server = null
    }

    private fun handle(c: Socket) {
        c.use { sock ->
            sock.soTimeout = 5000
            val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
            val line = reader.readLine() ?: return
            val path = line.split(' ').getOrNull(1) ?: "/"
            val token = App.graph.prefs.value.webDashboardToken
            val query = path.substringAfter('?', "")
            val ok = token.isNotBlank() && query.split('&').any { it == "t=$token" }
            val (status, type, body) = when {
                !ok -> Triple("403 Forbidden", "text/plain", "Forbidden: open the link shown in the NetSentinel app.")
                path.startsWith("/api/stats") -> Triple("200 OK", "application/json", kotlinx.coroutines.runBlocking { stats() })
                else -> Triple("200 OK", "text/html; charset=utf-8", PAGE)
            }
            val bytes = body.toByteArray()
            val out = sock.getOutputStream()
            out.write("HTTP/1.1 $status\r\nContent-Type: $type\r\nContent-Length: ${bytes.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n".toByteArray())
            out.write(bytes)
            out.flush()
        }
    }

    private suspend fun stats(): String = withContext(Dispatchers.IO) {
        val g = App.graph
        val now = System.currentTimeMillis()
        val day = Time.startOfDay()
        val j = JSONObject()
        j.put("device", android.os.Build.MODEL)
        j.put("rx", g.traffic.speed.value.rx)
        j.put("tx", g.traffic.speed.value.tx)
        j.put("today", g.traffic.today.value)
        j.put("firewall", com.netsentinel.app.vpn.FirewallVpnService.running.value)
        j.put("network", g.network.info.value.label)
        j.put("history", JSONArray(g.traffic.history.value.takeLast(120).map { it.rx + it.tx }))
        val apps = JSONArray()
        val list = if (g.usage.hasAccess()) g.usage.appUsage(day, now).values.sortedByDescending { it.total }.take(10).map { g.apps.forUid(it.uid).label to it.total }
        else g.db.traffic().appsBetween(day, now).take(10).map { g.apps.label(it.packageName) to it.rx + it.tx }
        list.forEach { (n, b) -> apps.put(JSONObject().put("name", n).put("bytes", b)) }
        j.put("apps", apps)
        val alerts = JSONArray()
        g.db.alerts().recent(now - 7 * 86_400_000L, 10).forEach { alerts.put(JSONObject().put("title", it.title).put("time", it.time)) }
        j.put("alerts", alerts)
        j.put("blockedToday", g.db.connections().blockedCountNow(day))
        j.toString()
    }

    companion object {
        fun localAddress(): String? = try {
            NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback && !it.name.startsWith("tun") }
                .flatMap { it.inetAddresses.toList() }.firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
        } catch (_: Exception) { null }

        private val PAGE = """<!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>NetSentinel</title><style>
:root{--bg:#0b1220;--card:#131c2e;--fg:#e6edf7;--mut:#8a97ad;--acc:#2dd4bf;--up:#a78bfa}
@media (prefers-color-scheme: light){:root{--bg:#f3f6fb;--card:#fff;--fg:#0b1220;--mut:#5b667a}}
body{margin:0;font-family:system-ui,sans-serif;background:var(--bg);color:var(--fg)}main{max-width:900px;margin:auto;padding:16px}
.grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(200px,1fr));gap:12px}.card{background:var(--card);border-radius:18px;padding:16px}
.big{font-size:28px;font-weight:700}.mut{color:var(--mut);font-size:13px}canvas{width:100%;height:140px}li{display:flex;justify-content:space-between;padding:6px 0;border-bottom:1px solid #8882}
ul{list-style:none;padding:0;margin:0}h2{font-size:15px;margin:0 0 8px}</style></head><body><main>
<h1>NetSentinel <span class="mut" id="dev"></span></h1><div class="grid">
<div class="card"><div class="mut">Download</div><div class="big" id="rx">–</div></div>
<div class="card"><div class="mut">Upload</div><div class="big" id="tx">–</div></div>
<div class="card"><div class="mut">Today</div><div class="big" id="today">–</div></div>
<div class="card"><div class="mut">Firewall</div><div class="big" id="fw">–</div><div class="mut" id="net"></div></div></div>
<div class="card" style="margin-top:12px"><h2>Last 2 minutes</h2><canvas id="c" width="800" height="140"></canvas></div>
<div class="grid" style="margin-top:12px"><div class="card"><h2>Top apps today</h2><ul id="apps"></ul></div><div class="card"><h2>Recent alerts</h2><ul id="alerts"></ul></div></div>
</main><script>
const f=b=>b<1024?b+' B':b<1048576?(b/1024).toFixed(1)+' KB':b<1073741824?(b/1048576).toFixed(1)+' MB':(b/1073741824).toFixed(2)+' GB';
async function tick(){const r=await fetch('/api/stats'+location.search);const j=await r.json();
dev.textContent=j.device;rx.textContent=f(j.rx)+'/s';tx.textContent=f(j.tx)+'/s';today.textContent=f(j.today);
fw.textContent=j.firewall?'On · '+j.blockedToday+' blocked':'Off';net.textContent=j.network;
apps.innerHTML=j.apps.map(a=>'<li><span>'+a.name+'</span><span>'+f(a.bytes)+'</span></li>').join('');
alerts.innerHTML=j.alerts.map(a=>'<li><span>'+a.title+'</span><span class="mut">'+new Date(a.time).toLocaleString()+'</span></li>').join('')||'<li class="mut">No alerts</li>';
const x=c.getContext('2d'),h=j.history,m=Math.max(1,...h);x.clearRect(0,0,800,140);x.beginPath();
h.forEach((v,i)=>{const px=i*(800/Math.max(1,h.length-1)),py=135-v/m*125;i?x.lineTo(px,py):x.moveTo(px,py)});
x.strokeStyle='#2dd4bf';x.lineWidth=3;x.stroke();}
tick();setInterval(tick,2000);</script></body></html>"""
    }
}
