package com.netsentinel.app.vpn

import java.net.InetAddress

object Tcp {
    const val FIN = 0x01
    const val SYN = 0x02
    const val RST = 0x04
    const val PSH = 0x08
    const val ACK = 0x10
}

const val PROTO_TCP = 6
const val PROTO_UDP = 17

/** Parsed view over a raw IPv4/IPv6 packet read from the tun interface. */
class IpPacket(val data: ByteArray, val length: Int) {
    var valid = false; private set
    var ipv6 = false; private set
    var protocol = 0; private set
    var ipHeaderLen = 0; private set
    lateinit var src: ByteArray; private set
    lateinit var dst: ByteArray; private set
    var srcPort = 0; private set
    var dstPort = 0; private set

    // TCP
    var seq = 0L; private set
    var ack = 0L; private set
    var flags = 0; private set
    var window = 0; private set
    var tcpHeaderLen = 0; private set

    var payloadOffset = 0; private set
    var payloadLen = 0; private set

    init {
        try { parse() } catch (_: Exception) { valid = false }
    }

    private fun parse() {
        if (length < 20) return
        val version = (data[0].toInt() ushr 4) and 0xF
        var end: Int
        if (version == 4) {
            ipHeaderLen = (data[0].toInt() and 0xF) * 4
            val total = u16(2)
            end = minOf(total, length)
            val fragOff = u16(6) and 0x1FFF
            if (fragOff != 0) return // non-first fragment: not handled
            protocol = data[9].toInt() and 0xFF
            src = data.copyOfRange(12, 16)
            dst = data.copyOfRange(16, 20)
        } else if (version == 6) {
            if (length < 40) return
            ipv6 = true
            end = minOf(40 + u16(4), length)
            var next = data[6].toInt() and 0xFF
            var off = 40
            // Skip extension headers we can safely ignore.
            while (next == 0 || next == 43 || next == 60) {
                if (off + 2 > end) return
                val n = data[off].toInt() and 0xFF
                off += ((data[off + 1].toInt() and 0xFF) + 1) * 8
                next = n
            }
            if (next == 44) return // fragment header
            protocol = next
            ipHeaderLen = off
            src = data.copyOfRange(8, 24)
            dst = data.copyOfRange(24, 40)
        } else return

        val t = ipHeaderLen
        when (protocol) {
            PROTO_TCP -> {
                if (end < t + 20) return
                srcPort = u16(t); dstPort = u16(t + 2)
                seq = u32(t + 4); ack = u32(t + 8)
                tcpHeaderLen = ((data[t + 12].toInt() ushr 4) and 0xF) * 4
                flags = data[t + 13].toInt() and 0x3F
                window = u16(t + 14)
                payloadOffset = t + tcpHeaderLen
                payloadLen = (end - payloadOffset).coerceAtLeast(0)
            }
            PROTO_UDP -> {
                if (end < t + 8) return
                srcPort = u16(t); dstPort = u16(t + 2)
                payloadOffset = t + 8
                payloadLen = (minOf(u16(t + 4), end - t) - 8).coerceAtLeast(0)
            }
            else -> { payloadOffset = t; payloadLen = end - t }
        }
        valid = true
    }

    /** MSS option from a SYN segment, or 0. */
    fun tcpMss(): Int {
        var o = ipHeaderLen + 20
        val end = ipHeaderLen + tcpHeaderLen
        while (o < end) {
            when (data[o].toInt() and 0xFF) {
                0 -> return 0
                1 -> o++
                2 -> return if (o + 3 < end) u16(o + 2) else 0
                else -> {
                    val l = data[o + 1].toInt() and 0xFF
                    if (l < 2) return 0
                    o += l
                }
            }
        }
        return 0
    }

    fun dstAddress(): InetAddress = InetAddress.getByAddress(dst)
    fun srcAddress(): InetAddress = InetAddress.getByAddress(src)

    private fun u16(o: Int) = ((data[o].toInt() and 0xFF) shl 8) or (data[o + 1].toInt() and 0xFF)
    private fun u32(o: Int) = ((data[o].toLong() and 0xFF) shl 24) or ((data[o + 1].toLong() and 0xFF) shl 16) or
        ((data[o + 2].toLong() and 0xFF) shl 8) or (data[o + 3].toLong() and 0xFF)
}

object PacketBuilder {
    private var ipId = 1

    private fun checksum(data: ByteArray, off: Int, len: Int, initial: Long = 0): Int {
        var sum = initial
        var i = off
        val end = off + len
        while (i + 1 < end) {
            sum += ((data[i].toInt() and 0xFF) shl 8) or (data[i + 1].toInt() and 0xFF)
            i += 2
        }
        if (i < end) sum += (data[i].toInt() and 0xFF) shl 8
        while (sum shr 16 != 0L) sum = (sum and 0xFFFF) + (sum shr 16)
        return (sum.inv() and 0xFFFF).toInt()
    }

    private fun pseudoSum(src: ByteArray, dst: ByteArray, proto: Int, len: Int): Long {
        var sum = 0L
        for (a in arrayOf(src, dst)) {
            var i = 0
            while (i < a.size) {
                sum += ((a[i].toInt() and 0xFF) shl 8) or (a[i + 1].toInt() and 0xFF); i += 2
            }
        }
        sum += proto
        sum += (len ushr 16) and 0xFFFF
        sum += len and 0xFFFF
        return sum
    }

    private fun put16(b: ByteArray, o: Int, v: Int) { b[o] = (v ushr 8).toByte(); b[o + 1] = v.toByte() }
    private fun put32(b: ByteArray, o: Int, v: Long) {
        b[o] = (v ushr 24).toByte(); b[o + 1] = (v ushr 16).toByte(); b[o + 2] = (v ushr 8).toByte(); b[o + 3] = v.toByte()
    }

    private fun writeIpHeader(b: ByteArray, ipv6: Boolean, src: ByteArray, dst: ByteArray, proto: Int, transportLen: Int): Int {
        if (ipv6) {
            b[0] = 0x60
            put16(b, 4, transportLen)
            b[6] = proto.toByte()
            b[7] = 64
            System.arraycopy(src, 0, b, 8, 16)
            System.arraycopy(dst, 0, b, 24, 16)
            return 40
        }
        b[0] = 0x45
        put16(b, 2, 20 + transportLen)
        synchronized(this) { put16(b, 4, ipId); ipId = (ipId + 1) and 0xFFFF }
        b[6] = 0x40 // DF
        b[8] = 64
        b[9] = proto.toByte()
        System.arraycopy(src, 0, b, 12, 4)
        System.arraycopy(dst, 0, b, 16, 4)
        put16(b, 10, checksum(b, 0, 20))
        return 20
    }

    fun tcp(
        ipv6: Boolean, src: ByteArray, dst: ByteArray, srcPort: Int, dstPort: Int,
        seq: Long, ack: Long, flags: Int, window: Int,
        payload: ByteArray? = null, off: Int = 0, len: Int = 0, mss: Int = 0,
    ): ByteArray {
        val optLen = if (mss > 0) 4 else 0
        val tcpLen = 20 + optLen + len
        val ipLen = if (ipv6) 40 else 20
        val b = ByteArray(ipLen + tcpLen)
        writeIpHeader(b, ipv6, src, dst, PROTO_TCP, tcpLen)
        val t = ipLen
        put16(b, t, srcPort); put16(b, t + 2, dstPort)
        put32(b, t + 4, seq and 0xFFFFFFFFL); put32(b, t + 8, ack and 0xFFFFFFFFL)
        b[t + 12] = (((20 + optLen) / 4) shl 4).toByte()
        b[t + 13] = flags.toByte()
        put16(b, t + 14, window.coerceIn(0, 65535))
        if (mss > 0) { b[t + 20] = 2; b[t + 21] = 4; put16(b, t + 22, mss) }
        if (payload != null && len > 0) System.arraycopy(payload, off, b, t + 20 + optLen, len)
        put16(b, t + 16, checksum(b, t, tcpLen, pseudoSum(src, dst, PROTO_TCP, tcpLen)))
        return b
    }

    fun udp(ipv6: Boolean, src: ByteArray, dst: ByteArray, srcPort: Int, dstPort: Int, payload: ByteArray, off: Int, len: Int): ByteArray {
        val udpLen = 8 + len
        val ipLen = if (ipv6) 40 else 20
        val b = ByteArray(ipLen + udpLen)
        writeIpHeader(b, ipv6, src, dst, PROTO_UDP, udpLen)
        val t = ipLen
        put16(b, t, srcPort); put16(b, t + 2, dstPort); put16(b, t + 4, udpLen)
        System.arraycopy(payload, off, b, t + 8, len)
        var c = checksum(b, t, udpLen, pseudoSum(src, dst, PROTO_UDP, udpLen))
        if (c == 0) c = 0xFFFF
        put16(b, t + 6, c)
        return b
    }
}

/** Signed difference between two 32-bit sequence numbers. */
fun seqDiff(a: Long, b: Long): Int = (a - b).toInt()

fun isPublicAddress(addr: InetAddress): Boolean =
    !(addr.isAnyLocalAddress || addr.isLoopbackAddress || addr.isLinkLocalAddress || addr.isSiteLocalAddress || addr.isMulticastAddress ||
        (addr.address.size == 16 && (addr.address[0].toInt() and 0xFE) == 0xFC) ||
        (addr.address.size == 4 && (addr.address[0].toInt() and 0xFF) == 100 && (addr.address[1].toInt() and 0xC0) == 64) ||
        (addr.address.size == 4 && (addr.address[0].toInt() and 0xFF) == 198 && (addr.address[1].toInt() and 0xFE) == 18))
