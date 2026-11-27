package com.netsentinel.app.tools

import com.netsentinel.app.vpn.Dns
import com.netsentinel.app.vpn.DnsMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.ConnectException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.util.concurrent.atomic.AtomicLong

data class Hop(val ttl: Int, val ip: String?, val host: String?, val ms: Long?, val reached: Boolean)
data class PortResult(val port: Int, val open: Boolean, val service: String?)
data class SpeedProgress(val phase: String, val mbps: Double, val pingMs: Long? = null, val jitterMs: Long? = null, val done: Boolean = false, val download: Double? = null, val upload: Double? = null)
data class IpInfo(val ip: String, val city: String?, val region: String?, val country: String?, val countryCode: String?, val org: String?, val isp: String?, val lat: Double, val lon: Double, val timezone: String?)
data class DnsResult(val message: DnsMessage?, val ms: Long, val server: String, val error: String? = null)

object NetTools {
    val COMMON_PORTS = listOf(
        21, 22, 23, 25, 53, 80, 110, 111, 135, 139, 143, 443, 445, 465, 548, 554, 587, 631, 993, 995,
        1080, 1433, 1723, 1883, 1900, 2049, 3000, 3306, 3389, 5000, 5060, 5222, 5353, 5432, 5900, 6379,
        7000, 8000, 8008, 8009, 8080, 8443, 8888, 9000, 9100, 9200, 27017, 32400, 62078,
    )

    fun ping(host: String, count: Int = 5): Flow<String> = flow {
        val p = ProcessBuilder("/system/bin/ping", "-c", "$count", "-W", "2", host).redirectErrorStream(true).start()
        BufferedReader(InputStreamReader(p.inputStream)).use { r ->
            while (true) emit(r.readLine() ?: break)
        }
        p.waitFor()
    }.flowOn(Dispatchers.IO)

    fun traceroute(host: String, maxHops: Int = 30): Flow<Hop> = flow {
        val target = InetAddress.getByName(host).hostAddress
        for (ttl in 1..maxHops) {
            val start = System.currentTimeMillis()
            val p = ProcessBuilder("/system/bin/ping", "-c", "1", "-W", "1", "-t", "$ttl", target).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText()
            p.waitFor()
            val ms = System.currentTimeMillis() - start
            val from = Regex("[Ff]rom ([0-9a-fA-F.:]+)").find(out)?.groupValues?.get(1)?.trimEnd(':')
            val reached = out.contains("bytes from")
            val ip = if (reached) target else from
            val name = ip?.let { try { InetAddress.getByName(it).canonicalHostName.takeIf { h -> h != it } } catch (_: Exception) { null } }
            val time = Regex("time=([0-9.]+)").find(out)?.groupValues?.get(1)?.toDoubleOrNull()?.toLong()
            emit(Hop(ttl, ip, name, if (ip != null) time ?: ms else null, reached))
            if (reached) break
        }
    }.flowOn(Dispatchers.IO)

    suspend fun dns(name: String, type: Int, server: String): DnsResult = withContext(Dispatchers.IO) {
        try {
            val q = Dns.buildQuery(name, type)
            DatagramSocket().use { s ->
                s.soTimeout = 4000
                val addr = InetAddress.getByName(server)
                val start = System.currentTimeMillis()
                s.send(DatagramPacket(q, q.size, addr, 53))
                val buf = ByteArray(4096)
                val p = DatagramPacket(buf, buf.size)
                s.receive(p)
                DnsResult(Dns.parse(buf, 0, p.length), System.currentTimeMillis() - start, server)
            }
        } catch (e: Exception) {
            DnsResult(null, 0, server, e.message ?: e.javaClass.simpleName)
        }
    }

    suspend fun whois(query: String): String = withContext(Dispatchers.IO) {
        fun ask(server: String, q: String): String = Socket().use { s ->
            s.connect(InetSocketAddress(server, 43), 6000)
            s.soTimeout = 8000
            s.getOutputStream().write("$q\r\n".toByteArray())
            s.getInputStream().bufferedReader().readText()
        }
        try {
            val iana = ask("whois.iana.org", query)
            val refer = Regex("(?m)^(refer|whois):\\s*(\\S+)").find(iana)?.groupValues?.get(2)
            if (refer != null) {
                val r = ask(refer, query)
                val next = Regex("(?mi)^\\s*Registrar WHOIS Server:\\s*(\\S+)").find(r)?.groupValues?.get(1)
                if (next != null && next != refer) try { return@withContext ask(next, query) } catch (_: Exception) {}
                r
            } else iana
        } catch (e: Exception) {
            "WHOIS failed: ${e.message}"
        }
    }

    fun portScan(host: String, ports: List<Int>, timeoutMs: Int = 700): Flow<PortResult> = channelFlow {
        val addr = withContext(Dispatchers.IO) { InetAddress.getByName(host) }
        val sem = Semaphore(64)
        ports.forEach { port ->
            launch(Dispatchers.IO) {
                sem.withPermit {
                    val open = try {
                        Socket().use { it.connect(InetSocketAddress(addr, port), timeoutMs) }; true
                    } catch (_: Exception) { false }
                    send(PortResult(port, open, com.netsentinel.app.util.Fmt.service(port)))
                }
            }
        }
    }

    /** Download/upload test against Cloudflare's speed test endpoints. */
    fun speedTest(): Flow<SpeedProgress> = channelFlow {
        // Latency
        val pings = ArrayList<Long>()
        repeat(6) {
            val t = System.nanoTime()
            try {
                val c = URL("https://speed.cloudflare.com/__down?bytes=0").openConnection() as HttpURLConnection
                c.connectTimeout = 5000; c.readTimeout = 5000
                c.inputStream.use { it.readBytes() }
                if (it > 0) pings += (System.nanoTime() - t) / 1_000_000
            } catch (_: Exception) {}
        }
        val ping = pings.minOrNull()
        val jitter = if (pings.size > 1) pings.zipWithNext { a, b -> kotlin.math.abs(a - b) }.average().toLong() else null
        send(SpeedProgress("Latency", 0.0, ping, jitter))

        // Download: 4 parallel streams for ~8 seconds
        val down = measure(8_000) { counter, deadline ->
            while (System.currentTimeMillis() < deadline && isActive) {
                val c = URL("https://speed.cloudflare.com/__down?bytes=25000000").openConnection() as HttpURLConnection
                c.connectTimeout = 5000; c.readTimeout = 5000
                c.inputStream.use { ins ->
                    val buf = ByteArray(64 * 1024)
                    while (System.currentTimeMillis() < deadline) {
                        val n = ins.read(buf); if (n < 0) break
                        counter.addAndGet(n.toLong())
                    }
                }
                c.disconnect()
            }
        }.let { (flowRes, total) -> flowRes.forEach { send(SpeedProgress("Download", it, ping, jitter)) }; total }

        // Upload
        val payload = ByteArray(2_000_000) { (it % 251).toByte() }
        val up = measure(8_000) { counter, deadline ->
            while (System.currentTimeMillis() < deadline && isActive) {
                val c = URL("https://speed.cloudflare.com/__up").openConnection() as HttpURLConnection
                c.connectTimeout = 5000; c.readTimeout = 10_000
                c.doOutput = true; c.requestMethod = "POST"
                c.setFixedLengthStreamingMode(payload.size)
                c.outputStream.use { out ->
                    var off = 0
                    while (off < payload.size && System.currentTimeMillis() < deadline) {
                        val n = minOf(64 * 1024, payload.size - off)
                        out.write(payload, off, n); off += n
                        counter.addAndGet(n.toLong())
                    }
                }
                try { c.inputStream.use { it.readBytes() } } catch (_: Exception) {}
                c.disconnect()
            }
        }.let { (flowRes, total) -> flowRes.forEach { send(SpeedProgress("Upload", it, ping, jitter, download = down)) }; total }

        send(SpeedProgress("Done", up, ping, jitter, done = true, download = down, upload = up))
    }.flowOn(Dispatchers.IO)

    private suspend fun measure(durationMs: Long, worker: suspend (AtomicLong, Long) -> Unit): Pair<List<Double>, Double> = coroutineScope {
        val counter = AtomicLong()
        val start = System.currentTimeMillis()
        val deadline = start + durationMs
        val jobs = (1..4).map { async(Dispatchers.IO) { try { worker(counter, deadline) } catch (_: Exception) {} } }
        val samples = ArrayList<Double>()
        var last = 0L
        while (System.currentTimeMillis() < deadline) {
            kotlinx.coroutines.delay(500)
            val now = counter.get()
            samples += (now - last) * 8 / 0.5
            last = now
        }
        jobs.awaitAll()
        val elapsed = (System.currentTimeMillis() - start) / 1000.0
        // Ignore the first second (TCP slow start) for the final result.
        val steady = samples.drop(2)
        samples to (if (steady.isNotEmpty()) steady.average() else counter.get() * 8 / elapsed)
    }

    suspend fun publicIp(ip: String? = null): IpInfo? = withContext(Dispatchers.IO) {
        try {
            val c = URL("https://ipwho.is/${ip ?: ""}").openConnection() as HttpURLConnection
            c.connectTimeout = 6000; c.readTimeout = 6000
            c.setRequestProperty("User-Agent", "NetSentinel/1.0")
            val j = JSONObject(c.inputStream.bufferedReader().readText())
            if (!j.optBoolean("success", false)) return@withContext null
            val conn = j.optJSONObject("connection")
            IpInfo(
                j.optString("ip"), j.optString("city").ifEmpty { null }, j.optString("region").ifEmpty { null },
                j.optString("country").ifEmpty { null }, j.optString("country_code").ifEmpty { null },
                conn?.optString("org")?.ifEmpty { null }, conn?.optString("isp")?.ifEmpty { null },
                j.optDouble("latitude", 0.0), j.optDouble("longitude", 0.0), j.optJSONObject("timezone")?.optString("id"),
            )
        } catch (e: Exception) { null }
    }

    /** True if TCP connect succeeds or is actively refused (the host exists). */
    fun probe(ip: String, port: Int, timeout: Int): Boolean? = try {
        Socket().use { it.connect(InetSocketAddress(ip, port), timeout) }; true
    } catch (e: ConnectException) {
        if (e.message?.contains("ECONNREFUSED") == true || e.message?.contains("refused", true) == true) false else null
    } catch (_: Exception) { null }

    /** Runs [block] for each item with bounded parallelism. */
    suspend fun <T, R> parallel(items: List<T>, concurrency: Int, block: suspend (T) -> R): List<R> = coroutineScope {
        val sem = Semaphore(concurrency)
        items.map { async(Dispatchers.IO) { sem.withPermit { block(it) } } }.awaitAll()
    }
}
