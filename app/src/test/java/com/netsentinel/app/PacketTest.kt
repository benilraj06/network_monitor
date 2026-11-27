package com.netsentinel.app

import com.netsentinel.app.vpn.BlocklistManager
import com.netsentinel.app.vpn.Dns
import com.netsentinel.app.vpn.DnsType
import com.netsentinel.app.vpn.IpPacket
import com.netsentinel.app.vpn.PROTO_TCP
import com.netsentinel.app.vpn.PROTO_UDP
import com.netsentinel.app.vpn.PacketBuilder
import com.netsentinel.app.vpn.Sni
import com.netsentinel.app.vpn.Tcp
import com.netsentinel.app.vpn.seqDiff
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class PacketTest {
    private val a4 = InetAddress.getByName("10.0.0.2").address
    private val b4 = InetAddress.getByName("93.184.216.34").address
    private val a6 = InetAddress.getByName("fd66:6e73:656e::1").address
    private val b6 = InetAddress.getByName("2606:4700::1111").address

    /** Verifies the one's-complement checksum over a byte range sums to 0xFFFF. */
    private fun sumsToOnes(data: ByteArray, off: Int, len: Int, initial: Long = 0): Boolean {
        var sum = initial
        var i = off
        while (i + 1 < off + len) { sum += ((data[i].toInt() and 0xFF) shl 8) or (data[i + 1].toInt() and 0xFF); i += 2 }
        if (i < off + len) sum += (data[i].toInt() and 0xFF) shl 8
        while (sum shr 16 != 0L) sum = (sum and 0xFFFF) + (sum shr 16)
        return sum == 0xFFFFL
    }

    private fun pseudo(src: ByteArray, dst: ByteArray, proto: Int, len: Int): Long {
        var s = 0L
        for (x in listOf(src, dst)) { var i = 0; while (i < x.size) { s += ((x[i].toInt() and 0xFF) shl 8) or (x[i + 1].toInt() and 0xFF); i += 2 } }
        return s + proto + (len ushr 16) + (len and 0xFFFF)
    }

    @Test fun tcpRoundTripIpv4() {
        val payload = "hello world".toByteArray()
        val p = PacketBuilder.tcp(false, a4, b4, 40000, 443, 0xFFFFFFF0L, 12345, Tcp.ACK or Tcp.PSH, 65535, payload, 0, payload.size)
        val ip = IpPacket(p, p.size)
        assertTrue(ip.valid)
        assertEquals(PROTO_TCP, ip.protocol)
        assertEquals(40000, ip.srcPort); assertEquals(443, ip.dstPort)
        assertEquals(0xFFFFFFF0L, ip.seq); assertEquals(12345L, ip.ack)
        assertEquals(Tcp.ACK or Tcp.PSH, ip.flags)
        assertEquals(payload.size, ip.payloadLen)
        assertEquals("hello world", String(p, ip.payloadOffset, ip.payloadLen))
        assertTrue("IPv4 header checksum", sumsToOnes(p, 0, 20))
        val tcpLen = p.size - 20
        assertTrue("TCP checksum", sumsToOnes(p, 20, tcpLen, pseudo(a4, b4, 6, tcpLen)))
    }

    @Test fun synAckCarriesMss() {
        val p = PacketBuilder.tcp(false, b4, a4, 443, 40000, 1, 2, Tcp.SYN or Tcp.ACK, 65535, mss = 1460)
        val ip = IpPacket(p, p.size)
        assertEquals(1460, ip.tcpMss())
        assertEquals(24, ip.tcpHeaderLen)
    }

    @Test fun tcpRoundTripIpv6() {
        val p = PacketBuilder.tcp(true, a6, b6, 5555, 80, 1, 0, Tcp.SYN, 65535, mss = 1440)
        val ip = IpPacket(p, p.size)
        assertTrue(ip.valid); assertTrue(ip.ipv6)
        assertEquals(1440, ip.tcpMss())
        val tcpLen = p.size - 40
        assertTrue(sumsToOnes(p, 40, tcpLen, pseudo(a6, b6, 6, tcpLen)))
    }

    @Test fun udpRoundTrip() {
        val q = Dns.buildQuery("example.com", DnsType.A, id = 0x1234)
        val p = PacketBuilder.udp(false, a4, b4, 3333, 53, q, 0, q.size)
        val ip = IpPacket(p, p.size)
        assertEquals(PROTO_UDP, ip.protocol)
        assertEquals(q.size, ip.payloadLen)
        val udpLen = p.size - 20
        assertTrue(sumsToOnes(p, 20, udpLen, pseudo(a4, b4, 17, udpLen)))
        val parsed = Dns.parseQuery(p, ip.payloadOffset, ip.payloadLen)
        assertNotNull(parsed)
        assertEquals("example.com", parsed!!.name)
        assertEquals(DnsType.A, parsed.type)
        assertEquals(0x1234, parsed.id)
    }

    @Test fun blockedDnsResponse() {
        val q = Dns.buildQuery("ads.tracker.net", DnsType.A, id = 7)
        val question = Dns.parseQuery(q, 0, q.size)!!
        val r = Dns.blockedResponse(q, 0, question)
        val msg = Dns.parse(r)!!
        assertEquals(7, msg.id)
        assertEquals(0, msg.rcode)
        assertEquals("0.0.0.0", msg.answers.single().data)
        val q2 = Dns.buildQuery("ads.tracker.net", DnsType.TXT)
        val nx = Dns.parse(Dns.blockedResponse(q2, 0, Dns.parseQuery(q2, 0, q2.size)!!))!!
        assertEquals(3, nx.rcode)
    }

    @Test fun parsesCompressedAnswers() {
        // Response for example.com A with a CNAME and a compressed pointer.
        val hex = "abcd81800001000200000000076578616d706c6503636f6d0000010001" +
            "c00c000500010000012c000603637075c00c" +  // CNAME -> cpu.example.com (compressed)
            "c02900010001000000780004c0000201"
        val b = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val m = Dns.parse(b)!!
        assertEquals("example.com", m.questions.single().name)
        assertEquals(DnsType.CNAME, m.answers[0].type)
        assertEquals("cpu.example.com", m.answers[0].data)
        assertEquals("cpu.example.com", m.answers[1].name)
        assertEquals("192.0.2.1", m.answers[1].data)
    }

    @Test fun extractsTlsSni() {
        val host = "www.example.org"
        val sniExt = byteArrayOf(0, 0) + u16(host.length + 5) + u16(host.length + 3) + byteArrayOf(0) + u16(host.length) + host.toByteArray()
        val exts = sniExt
        val body = byteArrayOf(3, 3) + ByteArray(32) + byteArrayOf(0) + u16(2) + byteArrayOf(0x13, 0x01) + byteArrayOf(1, 0) + u16(exts.size) + exts
        val hs = byteArrayOf(1) + byteArrayOf(0) + u16(body.size) + body
        val rec = byteArrayOf(0x16, 3, 1) + u16(hs.size) + hs
        val (h, enc) = Sni.extract(rec, 0, rec.size)
        assertEquals(host, h)
        assertEquals(true, enc)
    }

    @Test fun extractsHttpHost() {
        val req = "GET / HTTP/1.1\r\nHost: Example.COM:8080\r\nUser-Agent: x\r\n\r\n".toByteArray()
        val (h, enc) = Sni.extract(req, 0, req.size)
        assertEquals("example.com", h)
        assertEquals(false, enc)
        assertNull(Sni.extract(byteArrayOf(1, 2, 3, 4, 5, 6), 0, 6).first)
    }

    @Test fun blocklistLineParsing() {
        assertEquals("ads.example.com", BlocklistManager.parseLine("0.0.0.0 ads.example.com # comment"))
        assertEquals("tracker.io", BlocklistManager.parseLine("||tracker.io^"))
        assertEquals("plain.net", BlocklistManager.parseLine("plain.net"))
        assertNull(BlocklistManager.parseLine("127.0.0.1 localhost"))
        assertNull(BlocklistManager.parseLine("! adblock comment"))
        assertNull(BlocklistManager.parseLine("# hosts comment"))
    }

    @Test fun sequenceWraparound() {
        assertEquals(16, seqDiff(0x00000010L, 0x00000000L))
        assertEquals(32, seqDiff(0x00000010L, 0xFFFFFFF0L))
        assertTrue(seqDiff(0xFFFFFFF0L, 0x00000010L) < 0)
    }

    private fun u16(v: Int) = byteArrayOf((v shr 8).toByte(), v.toByte())
}
