package com.netsentinel.app.vpn

import android.content.Context
import com.netsentinel.app.Graph
import com.netsentinel.app.data.db.ConnectionLog
import com.netsentinel.app.data.db.DnsLog
import com.netsentinel.app.data.db.KnownHost
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.BufferedOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/** A connection currently open through the firewall. */
data class LiveConnection(
    val key: String,
    val uid: Int,
    val packageName: String,
    val protocol: Int,
    val dstIp: String,
    val dstPort: Int,
    val host: String?,
    val started: Long,
    val bytesIn: Long,
    val bytesOut: Long,
    val encrypted: Boolean?,
    val category: String?,
    val state: String,
)

/** Byte counters shared between the forwarder and the traffic monitor. */
object Accounting {
    /** Bytes written to / read from the tun interface, used to remove VPN double counting from TrafficStats. */
    val tunWritten = AtomicLong()
    val tunRead = AtomicLong()
    private val perApp = ConcurrentHashMap<String, LongArray>()

    fun add(pkg: String, rx: Long, tx: Long) {
        val a = perApp.getOrPut(pkg) { LongArray(2) }
        synchronized(a) { a[0] += rx; a[1] += tx }
    }

    /** Returns and resets the per-app counters accumulated since the last call. */
    fun drain(): Map<String, Pair<Long, Long>> {
        val out = HashMap<String, Pair<Long, Long>>()
        for ((k, a) in perApp) synchronized(a) {
            if (a[0] != 0L || a[1] != 0L) out[k] = a[0] to a[1]
            a[0] = 0; a[1] = 0
        }
        return out
    }

    val live = MutableStateFlow<List<LiveConnection>>(emptyList())
}

/** IP -> host name cache filled from DNS responses seen by the firewall. */
class DnsCache {
    private val map = ConcurrentHashMap<String, String>()
    fun put(ip: String, host: String) {
        if (map.size > 50_000) map.clear()
        map[ip] = host
    }
    fun get(ip: String): String? = map[ip]
}

/** DNS-over-HTTPS (RFC 8484) client. NetSentinel is excluded from its own VPN, so these requests go out directly. */
object DohClient {
    fun resolve(url: String, query: ByteArray): ByteArray? = try {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.connectTimeout = 4000
        c.readTimeout = 4000
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/dns-message")
        c.setRequestProperty("Accept", "application/dns-message")
        c.outputStream.use { it.write(query) }
        if (c.responseCode == 200) c.inputStream.use { it.readBytes() } else null
    } catch (e: Exception) {
        null
    }
}

/** Writes raw IP packets as a pcap file (LINKTYPE_RAW) that opens in Wireshark. */
class PcapWriter(file: File) {
    private val out = DataOutputStream(BufferedOutputStream(FileOutputStream(file), 64 * 1024))
    private var bytes = 0L
    private val max = 200L * 1024 * 1024

    init {
        out.writeInt(0xa1b2c3d4.toInt()); out.writeShort(2); out.writeShort(4)
        out.writeInt(0); out.writeInt(0); out.writeInt(65535); out.writeInt(101)
    }

    @Synchronized
    fun write(data: ByteArray, len: Int) {
        if (bytes > max) return
        val now = System.currentTimeMillis()
        out.writeInt((now / 1000).toInt()); out.writeInt(((now % 1000) * 1000).toInt())
        out.writeInt(len); out.writeInt(len)
        out.write(data, 0, len)
        bytes += len + 16
    }

    @Synchronized
    fun close() = try { out.close() } catch (_: Exception) {}

    companion object {
        fun file(context: Context) = File(context.filesDir, "capture.pcap")
    }
}

/**
 * Serialises database writes from the forwarder thread onto a coroutine, keeping the packet path free of I/O.
 */
class ConnectionLogger(private val g: Graph) {
    sealed class Op {
        class Open(val holder: LogHolder, val log: ConnectionLog) : Op()
        class Update(val holder: LogHolder, val pkg: String, val bytesIn: Long, val bytesOut: Long, val host: String?, val encrypted: Boolean?) : Op()
        class Dns(val log: DnsLog) : Op()
    }

    class LogHolder { @Volatile var id: Long = 0 }

    private val ch = Channel<Op>(capacity = 10_000)
    private val recentBlocked = ConcurrentHashMap<String, Long>()
    private val _blockedSession = MutableStateFlow(0)
    val blockedThisSession: StateFlow<Int> = _blockedSession

    fun start() {
        g.scope.launch(Dispatchers.IO) {
            for (op in ch) {
                try { handle(op) } catch (_: Exception) {}
            }
        }
    }

    private suspend fun handle(op: Op) {
        val s = g.prefs.value
        when (op) {
            is Op.Open -> {
                if (s.logConnections) op.holder.id = g.db.connections().insert(op.log)
                val host = op.log.host ?: op.log.dstIp
                if (op.log.allowed) {
                    val inserted = g.db.knownHosts().insert(KnownHost(op.log.packageName, host))
                    if (inserted > 0 && g.db.knownHosts().countForApp(op.log.packageName) > 1) g.alerts.newHost(op.log.packageName, host)
                    g.db.appRules().touch(op.log.packageName, op.log.time)
                }
                g.geo.enqueue(op.log.dstIp)
            }
            is Op.Update -> if (op.holder.id != 0L) {
                g.db.connections().update(op.holder.id, System.currentTimeMillis(), op.bytesIn, op.bytesOut, op.host, op.encrypted)
                if (op.encrypted == false && op.host != null) g.alerts.unencrypted(op.pkg, op.host)
            }
            is Op.Dns -> if (s.logDns) g.db.dns().insert(op.log)
        }
    }

    fun open(log: ConnectionLog): LogHolder {
        val h = LogHolder()
        if (!log.allowed) {
            _blockedSession.value++
            // Collapse repeated blocked attempts to the same destination.
            val k = "${log.packageName}|${log.dstIp}|${log.dstPort}"
            val last = recentBlocked[k]
            if (last != null && log.time - last < 30_000) return h
            recentBlocked[k] = log.time
            if (recentBlocked.size > 5000) recentBlocked.clear()
        }
        ch.trySend(Op.Open(h, log))
        return h
    }

    fun update(h: LogHolder, pkg: String, bytesIn: Long, bytesOut: Long, host: String?, encrypted: Boolean?) {
        ch.trySend(Op.Update(h, pkg, bytesIn, bytesOut, host, encrypted))
    }

    fun dns(log: DnsLog) { ch.trySend(Op.Dns(log)) }
}
