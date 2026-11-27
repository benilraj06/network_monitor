package com.netsentinel.app.vpn

import android.net.ConnectivityManager
import android.os.ParcelFileDescriptor
import android.system.OsConstants
import com.netsentinel.app.Graph
import com.netsentinel.app.data.db.ConnectionLog
import com.netsentinel.app.data.db.DnsLog
import com.netsentinel.app.net.NetType
import java.io.FileOutputStream
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.StandardProtocolFamily
import java.nio.ByteBuffer
import java.nio.channels.DatagramChannel
import java.nio.channels.SelectionKey
import java.nio.channels.Selector
import java.nio.channels.SocketChannel
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import kotlin.random.Random

/**
 * Userspace TCP/UDP forwarder. Packets from apps arrive on the tun interface; each flow is terminated here
 * and re-originated through a protected socket. Every flow passes the [RuleEngine] first, which is what makes
 * per-app, per-domain firewalling possible without root.
 *
 * Threading: one reader thread pulls packets from the tun device; everything else (session state, sockets,
 * writes back to tun) is owned by the single selector thread.
 */
class Forwarder(
    private val g: Graph,
    private val vpn: FirewallVpnService,
    private val pfd: ParcelFileDescriptor,
    private val dnsV4: ByteArray,
    private val dnsV6: ByteArray,
) {
    @Volatile private var running = false
    private val selector = Selector.open()
    private val tunOut = FileOutputStream(pfd.fileDescriptor)
    private val inbound = ConcurrentLinkedQueue<ByteArray>()
    private val tasks = ConcurrentLinkedQueue<Runnable>()
    private val tcp = HashMap<String, TcpSession>()
    private val udp = HashMap<String, UdpSession>()
    private val blockedUdp = HashMap<String, Long>()
    private val pendingSyn = HashMap<String, Long>()
    private val cm = g.context.getSystemService(ConnectivityManager::class.java)
    private val worker = Executors.newFixedThreadPool(4)
    private val readBuf = ByteBuffer.allocate(65536)
    private var pcap: PcapWriter? = null
    private var socksAddr: InetSocketAddress? = null
    private var lastHousekeeping = 0L
    private var lastLivePublish = 0L
    private var rulesVersion = -1L
    private val rateBuckets = HashMap<String, LongArray>() // pkg -> [tokens, lastRefill]

    fun start() {
        running = true
        val s = g.prefs.value
        if (s.pcapEnabled) pcap = PcapWriter(PcapWriter.file(g.context))
        Thread({ readLoop() }, "tun-reader").start()
        Thread({
            if (s.socksEnabled && s.socksHost.isNotBlank()) {
                socksAddr = try { InetSocketAddress(InetAddress.getByName(s.socksHost), s.socksPort) } catch (_: Exception) { null }
            }
            loop()
        }, "forwarder").start()
    }

    fun stop() {
        running = false
        selector.wakeup()
    }

    /** Called when rules change: re-evaluate open connections so new blocks take effect immediately. */
    fun reevaluate() {
        tasks.add(Runnable {
            for (s in tcp.values.toList()) {
                if (s.state == TcpState.CLOSED) continue
                val d = decide(s.uid, s.pkg, PROTO_TCP, s.dstInet, s.dstPort, s.host)
                if (!d.allowed) { resetSession(s); }
            }
            for (u in udp.values.toList()) {
                if (u.isDns) continue
                val d = decide(u.uid, u.pkg, PROTO_UDP, u.dstInet, u.dstPort, null)
                if (!d.allowed) closeUdp(u)
            }
            blockedUdp.clear()
        })
        selector.wakeup()
    }

    private fun readLoop() {
        val buf = ByteArray(32767)
        val fd = pfd.fileDescriptor
        val pollFd = android.system.StructPollfd().apply { this.fd = fd; events = OsConstants.POLLIN.toShort() }
        while (running) {
            try {
                // Poll with a timeout so the thread notices shutdown instead of blocking forever in read().
                if (android.system.Os.poll(arrayOf(pollFd), 500) <= 0) continue
                while (running) {
                    val n = try { android.system.Os.read(fd, buf, 0, buf.size) } catch (e: android.system.ErrnoException) {
                        if (e.errno == OsConstants.EAGAIN) 0 else throw e
                    }
                    if (n <= 0) break
                    Accounting.tunRead.addAndGet(n.toLong())
                    inbound.add(buf.copyOf(n))
                    selector.wakeup()
                }
            } catch (e: android.system.ErrnoException) {
                if (e.errno != OsConstants.EINTR) break
            } catch (e: IOException) {
                break
            }
        }
    }

    private fun loop() {
        try {
            while (running) {
                selector.select(100)
                while (true) handlePacket(inbound.poll() ?: break)
                while (true) (tasks.poll() ?: break).run()
                val it = selector.selectedKeys().iterator()
                while (it.hasNext()) {
                    val key = it.next(); it.remove()
                    if (!key.isValid) continue
                    when (val a = key.attachment()) {
                        is TcpSession -> handleTcpKey(a, key)
                        is UdpSession -> handleUdpKey(a, key)
                    }
                }
                val now = System.currentTimeMillis()
                if (now - lastHousekeeping > 250) { housekeeping(now); lastHousekeeping = now }
                if (now - lastLivePublish > 1000) { publishLive(now); lastLivePublish = now }
            }
        } catch (e: Exception) {
            android.util.Log.e("Forwarder", "loop crashed", e)
        } finally {
            tcp.values.toList().forEach { closeTcp(it) }
            udp.values.toList().forEach { closeUdp(it) }
            try { selector.close() } catch (_: Exception) {}
            pcap?.close()
            worker.shutdownNow()
            Accounting.live.value = emptyList()
        }
    }

    private fun writeTun(p: ByteArray) {
        try {
            tunOut.write(p)
            Accounting.tunWritten.addAndGet(p.size.toLong())
            pcap?.write(p, p.size)
        } catch (_: IOException) {}
    }

    private fun decide(uid: Int, pkg: String, proto: Int, ip: InetAddress, port: Int, host: String?): Decision =
        try { g.rules.decide(uid, pkg, proto, ip, port, host) } catch (e: Exception) { Decision(Verdict.ALLOW, "Error: ${e.message}") }

    private fun lookupUid(proto: Int, p: IpPacket): Int = try {
        cm.getConnectionOwnerUid(
            if (proto == PROTO_TCP) OsConstants.IPPROTO_TCP else OsConstants.IPPROTO_UDP,
            InetSocketAddress(p.srcAddress(), p.srcPort),
            InetSocketAddress(p.dstAddress(), p.dstPort),
        )
    } catch (_: Exception) { -1 }

    private fun networkCode() = when (g.network.info.value.type) { NetType.WIFI -> 1; NetType.MOBILE -> 2; else -> 0 }

    // ---------------------------------------------------------------- packets

    private fun handlePacket(data: ByteArray) {
        val p = IpPacket(data, data.size)
        if (!p.valid) return
        pcap?.write(data, data.size)
        when (p.protocol) {
            PROTO_TCP -> handleTcp(p)
            PROTO_UDP -> handleUdp(p)
            else -> {} // ICMP etc. cannot be forwarded without raw sockets; dropped.
        }
    }

    // ---------------------------------------------------------------- TCP

    private fun tcpKey(p: IpPacket) = "T${p.srcPort}|${p.dstAddress().hostAddress}|${p.dstPort}"

    private fun handleTcp(p: IpPacket) {
        val key = tcpKey(p)
        val s = tcp[key]
        val f = p.flags
        if (f and Tcp.RST != 0) { s?.let { closeTcp(it) }; return }
        if (f and Tcp.SYN != 0 && f and Tcp.ACK == 0) {
            if (s != null) {
                if (s.state == TcpState.SYN_RECEIVED) sendSynAck(s) // retransmitted SYN
                if (s.state == TcpState.CONNECTING || s.state == TcpState.SYN_RECEIVED) return
                closeTcp(s)
            }
            openTcp(p, key)
            return
        }
        if (s == null) {
            if (f and Tcp.FIN == 0 || p.payloadLen > 0) {
                writeTun(PacketBuilder.tcp(p.ipv6, p.dst, p.src, p.dstPort, p.srcPort, p.ack, p.seq + p.payloadLen, Tcp.RST, 0))
            }
            return
        }
        s.lastActivity = System.currentTimeMillis()
        if (f and Tcp.ACK != 0) onClientAck(s, p.ack, p.window)
        if (s.state == TcpState.CLOSED) return
        if (p.payloadLen > 0) onClientData(s, p)
        if (s.state == TcpState.CLOSED) return
        if (f and Tcp.FIN != 0) onClientFin(s, p)
    }

    private fun openTcp(p: IpPacket, key: String) {
        val toVirtualDns = p.dst.contentEquals(dnsV4) || p.dst.contentEquals(dnsV6)
        if (toVirtualDns && p.dstPort != 53) {
            // e.g. DNS-over-TLS probes to our resolver address: refuse so Android falls back to plain DNS we can filter.
            writeTun(PacketBuilder.tcp(p.ipv6, p.dst, p.src, p.dstPort, p.srcPort, 0, p.seq + 1, Tcp.RST or Tcp.ACK, 0))
            return
        }
        val uid = lookupUid(PROTO_TCP, p)
        val app = g.apps.forUid(uid)
        val dst = p.dstAddress()
        val ipStr = dst.hostAddress ?: ""
        val host = g.dnsCache.get(ipStr)
        val d = decide(uid, app.packageName, PROTO_TCP, dst, p.dstPort, host)
        if (d.verdict == Verdict.PENDING) {
            // Drop silently; the app will retransmit the SYN and pick up the user's decision.
            pendingSyn[key] = System.currentTimeMillis()
            return
        }
        val cat = d.category ?: host?.let { g.blocklists.classify(it) }
        val log = ConnectionLog(
            time = System.currentTimeMillis(), uid = uid, packageName = app.packageName, protocol = PROTO_TCP,
            dstIp = ipStr, dstPort = p.dstPort, host = host, allowed = d.allowed, reason = d.reason, category = cat,
            encrypted = if (p.dstPort == 80) false else null, network = networkCode(),
            country = g.geo.cachedCountry(ipStr),
        )
        val holder = g.logger.open(log)
        if (!d.allowed) {
            writeTun(PacketBuilder.tcp(p.ipv6, p.dst, p.src, p.dstPort, p.srcPort, 0, p.seq + 1, Tcp.RST or Tcp.ACK, 0))
            return
        }
        val s = TcpSession(key, p.ipv6, p.src, p.srcPort, p.dst, p.dstPort, dst, uid, app.packageName)
        s.logHolder = holder
        s.host = host
        s.category = cat
        s.clientNext = (p.seq + 1) and 0xFFFFFFFFL
        s.ourIsn = Random.nextLong(0, 0xFFFFFFFFL)
        s.ourNext = s.ourIsn
        s.clientAcked = s.ourIsn
        s.clientWindow = p.window
        val maxMss = if (p.ipv6) 1500 - 60 else 1500 - 40
        s.mss = (p.tcpMss().takeIf { it > 0 } ?: 536).coerceAtMost(maxMss)
        s.speedLimit = g.rules.ruleFor(app.packageName)?.speedLimitKbps ?: 0
        try {
            val ch = SocketChannel.open()
            ch.configureBlocking(false)
            vpn.protect(ch.socket())
            ch.socket().tcpNoDelay = true
            s.channel = ch
            val proxy = socksAddr
            val target = when {
                toVirtualDns -> InetSocketAddress(upstreamDns(), 53) // DNS over TCP
                proxy != null -> proxy
                else -> InetSocketAddress(dst, p.dstPort)
            }
            s.viaSocks = proxy != null && !toVirtualDns
            val connected = ch.connect(target)
            s.key = ch.register(selector, if (connected) 0 else SelectionKey.OP_CONNECT, s)
            tcp[key] = s
            if (connected) onConnected(s)
        } catch (e: Exception) {
            writeTun(PacketBuilder.tcp(p.ipv6, p.dst, p.src, p.dstPort, p.srcPort, 0, p.seq + 1, Tcp.RST or Tcp.ACK, 0))
            s.channel?.let { try { it.close() } catch (_: Exception) {} }
        }
    }

    private fun onConnected(s: TcpSession) {
        if (s.viaSocks) {
            val g = if (this.g.prefs.value.socksUser.isNotBlank()) byteArrayOf(5, 2, 0, 2) else byteArrayOf(5, 1, 0)
            s.socksStage = 1
            s.channel?.write(ByteBuffer.wrap(g))
            s.key?.interestOps(SelectionKey.OP_READ)
            return
        }
        sendSynAck(s)
    }

    private fun sendSynAck(s: TcpSession) {
        s.state = TcpState.SYN_RECEIVED
        writeTun(PacketBuilder.tcp(s.ipv6, s.dstAddr, s.srcAddr, s.dstPort, s.srcPort, s.ourIsn, s.clientNext, Tcp.SYN or Tcp.ACK, advertisedWindow(s), mss = s.mss))
        s.ourNext = (s.ourIsn + 1) and 0xFFFFFFFFL
        s.clientAcked = s.ourIsn
        s.key?.interestOps(0)
    }

    private fun advertisedWindow(s: TcpSession): Int = (MAX_BUFFER - s.toRemoteBytes).coerceIn(0, 65535)

    private fun sendAck(s: TcpSession) {
        val w = advertisedWindow(s)
        s.lastAdvertised = w
        writeTun(PacketBuilder.tcp(s.ipv6, s.dstAddr, s.srcAddr, s.dstPort, s.srcPort, s.ourNext, s.clientNext, Tcp.ACK, w))
    }

    private fun onClientAck(s: TcpSession, ack: Long, window: Int) {
        if (s.state == TcpState.SYN_RECEIVED && seqDiff(ack, s.ourNext) >= 0) {
            s.state = TcpState.ESTABLISHED
            s.clientAcked = ack
            s.lastAckProgress = System.currentTimeMillis()
        }
        if (seqDiff(ack, s.clientAcked) > 0 && seqDiff(ack, s.ourNext) <= 0) {
            s.clientAcked = ack
            s.lastAckProgress = System.currentTimeMillis()
            s.retransmits = 0
            while (true) {
                val seg = s.unacked.peekFirst() ?: break
                val end = seg.seq + seg.data.size + (if (seg.fin) 1 else 0)
                if (seqDiff(end, ack) <= 0) s.unacked.removeFirst() else break
            }
        }
        s.clientWindow = window
        if (s.finSent && seqDiff(ack, s.ourNext) >= 0) s.finAcked = true
        if (s.clientFin && s.finAcked) { closeTcp(s); return }
        updateInterest(s)
    }

    private fun onClientData(s: TcpSession, p: IpPacket) {
        if (s.state != TcpState.ESTABLISHED && s.state != TcpState.SYN_RECEIVED) return
        if (s.clientFin) return
        val diff = seqDiff(p.seq, s.clientNext)
        if (diff > 0) { sendAck(s); return } // gap: ask for retransmission
        val skip = -diff
        if (skip >= p.payloadLen) { sendAck(s); return } // duplicate
        if (s.toRemoteBytes >= MAX_BUFFER) { sendAck(s); return } // buffer full: don't accept
        val n = p.payloadLen - skip
        val chunk = p.data.copyOfRange(p.payloadOffset + skip, p.payloadOffset + skip + n)
        if (!s.inspected) {
            s.inspected = true
            val (h, enc) = Sni.extract(chunk, 0, chunk.size)
            if (enc != null) s.encrypted = enc
            if (h != null && h != s.host) {
                s.host = h
                g.dnsCache.put(s.dstInet.hostAddress ?: "", h)
                val d = decide(s.uid, s.pkg, PROTO_TCP, s.dstInet, s.dstPort, h)
                if (!d.allowed) {
                    s.category = d.category
                    g.logger.open(ConnectionLog(time = System.currentTimeMillis(), uid = s.uid, packageName = s.pkg, protocol = PROTO_TCP,
                        dstIp = s.dstInet.hostAddress ?: "", dstPort = s.dstPort, host = h, allowed = false, reason = d.reason,
                        category = d.category, encrypted = s.encrypted, network = networkCode()))
                    resetSession(s)
                    return
                }
                if (s.category == null) s.category = g.blocklists.classify(h)
            }
            if (s.encrypted != null || s.host != null) g.logger.update(s.logHolder, s.pkg, 0, 0, s.host, s.encrypted)
        }
        s.toRemote.addLast(ByteBuffer.wrap(chunk))
        s.toRemoteBytes += n
        s.clientNext = (s.clientNext + n) and 0xFFFFFFFFL
        s.bytesOut += n
        Accounting.add(s.pkg, 0, n.toLong())
        sendAck(s)
        updateInterest(s)
    }

    private fun onClientFin(s: TcpSession, p: IpPacket) {
        if (seqDiff((p.seq + p.payloadLen) and 0xFFFFFFFFL, s.clientNext) != 0) { sendAck(s); return }
        if (!s.clientFin) {
            s.clientFin = true
            s.clientNext = (s.clientNext + 1) and 0xFFFFFFFFL
        }
        sendAck(s)
        if (s.toRemote.isEmpty()) shutdownOutput(s)
        if (s.finSent && s.finAcked) closeTcp(s) else updateInterest(s)
    }

    private fun shutdownOutput(s: TcpSession) {
        if (s.outputShutdown) return
        s.outputShutdown = true
        try { s.channel?.shutdownOutput() } catch (_: Exception) {}
    }

    private fun updateInterest(s: TcpSession) {
        val key = s.key ?: return
        if (!key.isValid || s.state == TcpState.CONNECTING || s.socksStage in 1..3) return
        var ops = 0
        if (s.toRemote.isNotEmpty()) ops = ops or SelectionKey.OP_WRITE
        val inflight = seqDiff(s.ourNext, s.clientAcked)
        if (s.state == TcpState.ESTABLISHED && !s.remoteEof && inflight < s.clientWindow && s.unacked.size < 64 && !s.ratePaused) ops = ops or SelectionKey.OP_READ
        try { key.interestOps(ops) } catch (_: Exception) {}
    }

    private fun handleTcpKey(s: TcpSession, key: SelectionKey) {
        val ch = s.channel ?: return
        try {
            if (key.isConnectable) {
                if (ch.finishConnect()) onConnected(s)
                return
            }
            if (s.socksStage in 1..3 && key.isReadable) { socksStep(s); return }
            if (key.isWritable) {
                while (s.toRemote.isNotEmpty()) {
                    val b = s.toRemote.peekFirst()
                    val w = ch.write(b)
                    s.toRemoteBytes -= w
                    if (b.hasRemaining()) break
                    s.toRemote.removeFirst()
                }
                if (s.toRemote.isEmpty() && s.clientFin) shutdownOutput(s)
                if (s.lastAdvertised < 16384 && advertisedWindow(s) >= 16384) sendAck(s) // window update
            }
            if (key.isValid && key.isReadable) readRemote(s, ch)
            if (s.state != TcpState.CLOSED) updateInterest(s)
        } catch (e: IOException) {
            resetSession(s)
        } catch (e: Exception) {
            resetSession(s)
        }
    }

    private fun readRemote(s: TcpSession, ch: SocketChannel) {
        val inflight = seqDiff(s.ourNext, s.clientAcked)
        var space = minOf(s.clientWindow - inflight, readBuf.capacity())
        if (s.speedLimit > 0) {
            val b = bucket(s.pkg, s.speedLimit)
            space = minOf(space, b[0].toInt())
            if (space <= 0) { s.ratePaused = true; return }
        }
        if (space <= 0) return
        readBuf.clear()
        readBuf.limit(space)
        val n = ch.read(readBuf)
        if (n < 0) {
            s.remoteEof = true
            if (!s.finSent) {
                writeTun(PacketBuilder.tcp(s.ipv6, s.dstAddr, s.srcAddr, s.dstPort, s.srcPort, s.ourNext, s.clientNext, Tcp.FIN or Tcp.ACK, advertisedWindow(s)))
                s.unacked.addLast(Segment(s.ourNext, ByteArray(0), true))
                s.ourNext = (s.ourNext + 1) and 0xFFFFFFFFL
                s.finSent = true
            }
            if (s.clientFin && s.finAcked) closeTcp(s)
            return
        }
        if (n == 0) return
        if (s.speedLimit > 0) bucket(s.pkg, s.speedLimit)[0] -= n.toLong()
        s.bytesIn += n
        Accounting.add(s.pkg, n.toLong(), 0)
        val arr = readBuf.array()
        if (s.unacked.isEmpty()) s.lastAckProgress = System.currentTimeMillis()
        var off = 0
        while (off < n) {
            val len = minOf(s.mss, n - off)
            val data = arr.copyOfRange(off, off + len)
            writeTun(PacketBuilder.tcp(s.ipv6, s.dstAddr, s.srcAddr, s.dstPort, s.srcPort, s.ourNext, s.clientNext, Tcp.ACK or Tcp.PSH, advertisedWindow(s), data, 0, len))
            s.unacked.addLast(Segment(s.ourNext, data, false))
            s.ourNext = (s.ourNext + len) and 0xFFFFFFFFL
            off += len
        }
    }

    private fun socksStep(s: TcpSession) {
        val ch = s.channel ?: return
        val buf = ByteBuffer.allocate(512)
        val n = ch.read(buf)
        if (n <= 0) { resetSession(s); return }
        val r = buf.array()
        val settings = g.prefs.value
        when (s.socksStage) {
            1 -> { // method selection
                if (r[0].toInt() != 5) { resetSession(s); return }
                if (r[1].toInt() == 2) {
                    val u = settings.socksUser.toByteArray(); val pw = settings.socksPass.toByteArray()
                    val auth = ByteBuffer.allocate(3 + u.size + pw.size)
                    auth.put(1).put(u.size.toByte()).put(u).put(pw.size.toByte()).put(pw).flip()
                    ch.write(auth); s.socksStage = 2
                } else if (r[1].toInt() == 0) { socksConnect(s); } else resetSession(s)
            }
            2 -> if (r[1].toInt() == 0) socksConnect(s) else resetSession(s)
            3 -> if (r[1].toInt() == 0) { s.socksStage = 4; sendSynAck(s) } else resetSession(s)
        }
    }

    private fun socksConnect(s: TcpSession) {
        val addr = s.dstInet.address
        val req = ByteBuffer.allocate(6 + addr.size)
        req.put(5).put(1).put(0).put(if (addr.size == 4) 1 else 4).put(addr).putShort(s.dstPort.toShort()).flip()
        s.channel?.write(req)
        s.socksStage = 3
    }

    private fun bucket(pkg: String, kbps: Int): LongArray {
        val now = System.currentTimeMillis()
        val b = rateBuckets.getOrPut(pkg) { longArrayOf(kbps * 1024L, now) }
        val elapsed = now - b[1]
        if (elapsed > 0) {
            b[0] = minOf(kbps * 1024L, b[0] + kbps * 1024L * elapsed / 1000)
            b[1] = now
        }
        return b
    }

    private fun resetSession(s: TcpSession) {
        if (s.state != TcpState.CLOSED) {
            writeTun(PacketBuilder.tcp(s.ipv6, s.dstAddr, s.srcAddr, s.dstPort, s.srcPort, s.ourNext, s.clientNext, Tcp.RST or Tcp.ACK, 0))
        }
        closeTcp(s)
    }

    private fun closeTcp(s: TcpSession) {
        if (s.state == TcpState.CLOSED) return
        s.state = TcpState.CLOSED
        s.key?.cancel()
        try { s.channel?.close() } catch (_: Exception) {}
        tcp.remove(s.keyStr)
        g.logger.update(s.logHolder, s.pkg, s.bytesIn, s.bytesOut, s.host, s.encrypted)
    }

    // ---------------------------------------------------------------- UDP

    private fun handleUdp(p: IpPacket) {
        val dstIsVirtualDns = p.dst.contentEquals(dnsV4) || p.dst.contentEquals(dnsV6)
        if (p.dstPort == 53) { handleDns(p, dstIsVirtualDns); return }
        val dst = p.dstAddress()
        val key = "U${p.srcPort}|${dst.hostAddress}|${p.dstPort}"
        var s = udp[key]
        if (s == null) {
            val now = System.currentTimeMillis()
            blockedUdp[key]?.let { if (now - it < 30_000) return }
            val uid = lookupUid(PROTO_UDP, p)
            val app = g.apps.forUid(uid)
            val ipStr = dst.hostAddress ?: ""
            val host = g.dnsCache.get(ipStr)
            val d = decide(uid, app.packageName, PROTO_UDP, dst, p.dstPort, host)
            if (d.verdict == Verdict.PENDING) return
            val holder = g.logger.open(ConnectionLog(time = now, uid = uid, packageName = app.packageName, protocol = PROTO_UDP,
                dstIp = ipStr, dstPort = p.dstPort, host = host, allowed = d.allowed, reason = d.reason,
                category = d.category ?: host?.let { g.blocklists.classify(it) },
                encrypted = if (p.dstPort == 443) true else null, network = networkCode(), country = g.geo.cachedCountry(ipStr)))
            if (!d.allowed) { blockedUdp[key] = now; return }
            s = openUdp(key, p, dst, uid, app.packageName, InetSocketAddress(dst, p.dstPort), false) ?: return
            s.logHolder = holder
            s.host = host
        }
        sendUdp(s, p)
    }

    private fun openUdp(key: String, p: IpPacket, dstInet: InetAddress, uid: Int, pkg: String, target: InetSocketAddress, isDns: Boolean): UdpSession? {
        return try {
            val ch = DatagramChannel.open(if (target.address is Inet6Address) StandardProtocolFamily.INET6 else StandardProtocolFamily.INET)
            ch.configureBlocking(false)
            vpn.protect(ch.socket())
            ch.connect(target)
            val s = UdpSession(key, p.ipv6, p.src, p.srcPort, p.dst, p.dstPort, dstInet, uid, pkg, isDns, ch)
            s.key = ch.register(selector, SelectionKey.OP_READ, s)
            udp[key] = s
            s
        } catch (e: Exception) {
            null
        }
    }

    private fun sendUdp(s: UdpSession, p: IpPacket) {
        try {
            s.channel.write(ByteBuffer.wrap(p.data, p.payloadOffset, p.payloadLen))
            s.lastActivity = System.currentTimeMillis()
            s.bytesOut += p.payloadLen
            Accounting.add(s.pkg, 0, p.payloadLen.toLong())
        } catch (_: Exception) {
            closeUdp(s)
        }
    }

    private fun handleUdpKey(s: UdpSession, key: SelectionKey) {
        if (!key.isReadable) return
        try {
            while (true) {
                readBuf.clear()
                val n = s.channel.read(readBuf)
                if (n <= 0) break
                val data = readBuf.array()
                s.lastActivity = System.currentTimeMillis()
                s.bytesIn += n
                Accounting.add(s.pkg, n.toLong(), 0)
                if (s.isDns) onDnsResponse(s.pkg, s.uid, data.copyOf(n), s.ipv6, s.srcAddr, s.srcPort, s.dstAddr, false)
                else writeTun(PacketBuilder.udp(s.ipv6, s.dstAddr, s.srcAddr, s.dstPort, s.srcPort, data, 0, n))
            }
        } catch (_: Exception) {
            closeUdp(s)
        }
    }

    private fun closeUdp(s: UdpSession) {
        s.key?.cancel()
        try { s.channel.close() } catch (_: Exception) {}
        udp.remove(s.keyStr)
        s.logHolder?.let { g.logger.update(it, s.pkg, s.bytesIn, s.bytesOut, s.host, null) }
    }

    // ---------------------------------------------------------------- DNS

    private val pendingDns = HashMap<String, Triple<String, Int, Long>>() // "port|id" -> (qname, qtype, time)

    private fun handleDns(p: IpPacket, virtual: Boolean) {
        val uid = lookupUid(PROTO_UDP, p)
        val app = g.apps.forUid(uid)
        val q = Dns.parseQuery(p.data, p.payloadOffset, p.payloadLen)
        if (q != null) {
            val d = try { g.rules.decideDns(uid, app.packageName, q.name) } catch (_: Exception) { Decision(Verdict.ALLOW, "") }
            if (!d.allowed) {
                val resp = Dns.blockedResponse(p.data, p.payloadOffset, q)
                writeTun(PacketBuilder.udp(p.ipv6, p.dst, p.src, p.dstPort, p.srcPort, resp, 0, resp.size))
                g.logger.dns(DnsLog(time = System.currentTimeMillis(), uid = uid, packageName = app.packageName, qname = q.name,
                    qtype = q.type, blocked = true, category = d.category))
                return
            }
            pendingDns["${p.srcPort}|${q.id}"] = Triple(q.name, q.type, System.currentTimeMillis())
        }
        val s = g.prefs.value
        val query = p.data.copyOfRange(p.payloadOffset, p.payloadOffset + p.payloadLen)
        if (s.dohEnabled) {
            val url = if (s.dohProvider == com.netsentinel.app.data.DohProvider.CUSTOM) s.dohCustomUrl else s.dohProvider.url
            val ipv6 = p.ipv6; val src = p.src; val srcPort = p.srcPort; val dstA = p.dst
            worker.execute {
                val resp = DohClient.resolve(url, query)
                tasks.add(Runnable {
                    if (resp != null) onDnsResponse(app.packageName, uid, resp, ipv6, src, srcPort, dstA, true)
                    else forwardDnsPlain(p, virtual, uid, app.packageName)
                })
                selector.wakeup()
            }
            return
        }
        forwardDnsPlain(p, virtual, uid, app.packageName)
    }

    private fun forwardDnsPlain(p: IpPacket, virtual: Boolean, uid: Int, pkg: String) {
        val key = "D${p.srcPort}|${p.dstAddress().hostAddress}"
        var s = udp[key]
        if (s == null) {
            val upstream = if (virtual) upstreamDns() else p.dstAddress()
            s = openUdp(key, p, p.dstAddress(), uid, pkg, InetSocketAddress(upstream, 53), true) ?: return
        }
        sendUdp(s, p)
    }

    private fun upstreamDns(): InetAddress {
        val servers = g.network.info.value.dns.mapNotNull { try { InetAddress.getByName(it) } catch (_: Exception) { null } }
            .filter { !it.address.contentEquals(dnsV4) && !it.address.contentEquals(dnsV6) }
        return servers.firstOrNull { it is Inet4Address } ?: servers.firstOrNull() ?: InetAddress.getByName("1.1.1.1")
    }

    private fun onDnsResponse(pkg: String, uid: Int, resp: ByteArray, ipv6: Boolean, appAddr: ByteArray, appPort: Int, dnsAddr: ByteArray, viaDoh: Boolean) {
        writeTun(PacketBuilder.udp(ipv6, dnsAddr, appAddr, 53, appPort, resp, 0, resp.size))
        val msg = Dns.parse(resp) ?: return
        val q = msg.questions.firstOrNull()
        val pend = pendingDns.remove("$appPort|${msg.id}")
        val qname = q?.name ?: pend?.first ?: return
        val addrs = msg.answers.filter { it.type == DnsType.A || it.type == DnsType.AAAA }
        addrs.forEach { g.dnsCache.put(it.data, qname) }
        g.logger.dns(DnsLog(time = System.currentTimeMillis(), uid = uid, packageName = pkg, qname = qname, qtype = q?.type ?: pend?.second ?: 1,
            answers = addrs.joinToString(", ") { it.data }.ifEmpty { if (msg.rcode == 3) "NXDOMAIN" else "" },
            category = g.blocklists.classify(qname), viaDoh = viaDoh))
    }

    // ---------------------------------------------------------------- housekeeping

    private fun housekeeping(now: Long) {
        // Retransmit unacknowledged data to apps
        for (s in tcp.values.toList()) {
            when {
                s.state == TcpState.CONNECTING && now - s.created > 20_000 -> resetSession(s)
                s.state == TcpState.SYN_RECEIVED && now - s.created > 30_000 -> resetSession(s)
                now - s.lastActivity > 15 * 60_000 -> resetSession(s)
                s.unacked.isNotEmpty() && now - s.lastAckProgress > 1000 -> {
                    s.retransmits++
                    if (s.retransmits > 12) { resetSession(s); continue }
                    var budget = s.clientWindow
                    for (seg in s.unacked) {
                        if (budget <= 0) break
                        val flags = if (seg.fin) Tcp.FIN or Tcp.ACK else Tcp.ACK or Tcp.PSH
                        writeTun(PacketBuilder.tcp(s.ipv6, s.dstAddr, s.srcAddr, s.dstPort, s.srcPort, seg.seq, s.clientNext, flags, advertisedWindow(s), seg.data, 0, seg.data.size))
                        budget -= seg.data.size
                    }
                    s.lastAckProgress = now
                }
            }
            if (s.ratePaused) { s.ratePaused = false; updateInterest(s) }
        }
        for (u in udp.values.toList()) {
            val idle = if (u.isDns) 20_000 else 120_000
            if (now - u.lastActivity > idle) closeUdp(u)
        }
        if (blockedUdp.size > 2000) blockedUdp.clear()
        pendingSyn.entries.removeAll { now - it.value > 60_000 }
        pendingDns.entries.removeAll { now - it.value.third > 30_000 }
    }

    private fun publishLive(now: Long) {
        val list = ArrayList<LiveConnection>(tcp.size + udp.size)
        for (s in tcp.values) {
            if (s.state == TcpState.CLOSED) continue
            list += LiveConnection(s.keyStr, s.uid, s.pkg, PROTO_TCP, s.dstInet.hostAddress ?: "", s.dstPort, s.host, s.created,
                s.bytesIn, s.bytesOut, s.encrypted, s.category, s.state.name)
            if (now - s.lastLogUpdate > 10_000 && s.bytesIn + s.bytesOut > 0) {
                s.lastLogUpdate = now
                g.logger.update(s.logHolder, s.pkg, s.bytesIn, s.bytesOut, s.host, s.encrypted)
            }
        }
        for (u in udp.values) {
            if (u.isDns) continue
            list += LiveConnection(u.keyStr, u.uid, u.pkg, PROTO_UDP, u.dstInet.hostAddress ?: "", u.dstPort, u.host, u.created,
                u.bytesIn, u.bytesOut, if (u.dstPort == 443) true else null, null, "ACTIVE")
        }
        Accounting.live.value = list
        val v = g.rules.version
        if (v != rulesVersion) {
            if (rulesVersion != -1L) {
                tcp.values.forEach { it.speedLimit = g.rules.ruleFor(it.pkg)?.speedLimitKbps ?: 0 }
            }
            rulesVersion = v
        }
    }

    companion object {
        const val MAX_BUFFER = 256 * 1024
    }
}

enum class TcpState { CONNECTING, SYN_RECEIVED, ESTABLISHED, CLOSED }

class Segment(val seq: Long, val data: ByteArray, val fin: Boolean)

class TcpSession(
    val keyStr: String,
    val ipv6: Boolean,
    val srcAddr: ByteArray,
    val srcPort: Int,
    val dstAddr: ByteArray,
    val dstPort: Int,
    val dstInet: InetAddress,
    val uid: Int,
    val pkg: String,
) {
    var channel: SocketChannel? = null
    var key: SelectionKey? = null
    var state = TcpState.CONNECTING
    var clientNext = 0L
    var ourIsn = 0L
    var ourNext = 0L
    var clientAcked = 0L
    var clientWindow = 65535
    var mss = 1400
    val toRemote = ArrayDeque<ByteBuffer>()
    var toRemoteBytes = 0
    val unacked = ArrayDeque<Segment>()
    var lastAckProgress = System.currentTimeMillis()
    var retransmits = 0
    var lastAdvertised = 65535
    var clientFin = false
    var remoteEof = false
    var finSent = false
    var finAcked = false
    var outputShutdown = false
    var inspected = false
    var host: String? = null
    var encrypted: Boolean? = null
    var category: String? = null
    var bytesIn = 0L
    var bytesOut = 0L
    val created = System.currentTimeMillis()
    var lastActivity = created
    var lastLogUpdate = created
    var logHolder = ConnectionLogger.LogHolder()
    var viaSocks = false
    var socksStage = 0
    var speedLimit = 0
    var ratePaused = false
}

class UdpSession(
    val keyStr: String,
    val ipv6: Boolean,
    val srcAddr: ByteArray,
    val srcPort: Int,
    val dstAddr: ByteArray,
    val dstPort: Int,
    val dstInet: InetAddress,
    val uid: Int,
    val pkg: String,
    val isDns: Boolean,
    val channel: DatagramChannel,
) {
    var key: SelectionKey? = null
    val created = System.currentTimeMillis()
    var lastActivity = created
    var bytesIn = 0L
    var bytesOut = 0L
    var host: String? = null
    var logHolder: ConnectionLogger.LogHolder? = null
}
