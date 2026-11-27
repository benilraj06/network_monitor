package com.netsentinel.app.vpn

import java.net.InetAddress

data class DnsQuestion(val id: Int, val name: String, val type: Int, val questionEnd: Int)
data class DnsRecord(val name: String, val type: Int, val ttl: Long, val data: String)
data class DnsMessage(val id: Int, val rcode: Int, val questions: List<DnsQuestion>, val answers: List<DnsRecord>)

object DnsType {
    const val A = 1; const val NS = 2; const val CNAME = 5; const val SOA = 6; const val PTR = 12
    const val MX = 15; const val TXT = 16; const val AAAA = 28; const val SRV = 33; const val HTTPS = 65; const val ANY = 255
    fun name(t: Int) = when (t) {
        A -> "A"; NS -> "NS"; CNAME -> "CNAME"; SOA -> "SOA"; PTR -> "PTR"; MX -> "MX"; TXT -> "TXT"
        AAAA -> "AAAA"; SRV -> "SRV"; HTTPS -> "HTTPS"; 64 -> "SVCB"; ANY -> "ANY"; else -> "TYPE$t"
    }
    fun fromName(s: String) = when (s.uppercase()) {
        "A" -> A; "NS" -> NS; "CNAME" -> CNAME; "SOA" -> SOA; "PTR" -> PTR; "MX" -> MX; "TXT" -> TXT
        "AAAA" -> AAAA; "SRV" -> SRV; "HTTPS" -> HTTPS; else -> A
    }
}

object Dns {
    private fun u16(b: ByteArray, o: Int) = ((b[o].toInt() and 0xFF) shl 8) or (b[o + 1].toInt() and 0xFF)

    /** Reads a (possibly compressed) name. Returns name and the offset after it in the original position. */
    private fun readName(b: ByteArray, start: Int, base: Int, end: Int): Pair<String, Int> {
        val sb = StringBuilder()
        var o = start
        var jumped = false
        var next = -1
        var guard = 0
        while (o < end && guard++ < 128) {
            val l = b[o].toInt() and 0xFF
            if (l == 0) { o++; break }
            if (l and 0xC0 == 0xC0) {
                if (o + 1 >= end) break
                val ptr = ((l and 0x3F) shl 8) or (b[o + 1].toInt() and 0xFF)
                if (!jumped) next = o + 2
                jumped = true
                o = base + ptr
                continue
            }
            o++
            if (o + l > end) break
            if (sb.isNotEmpty()) sb.append('.')
            for (i in 0 until l) sb.append((b[o + i].toInt() and 0xFF).toChar())
            o += l
        }
        return sb.toString().lowercase() to (if (jumped) next else o)
    }

    fun parseQuery(b: ByteArray, off: Int, len: Int): DnsQuestion? {
        if (len < 17) return null
        val end = off + len
        val flags = u16(b, off + 2)
        if (flags and 0x8000 != 0) return null // a response
        if (u16(b, off + 4) < 1) return null
        val (name, after) = readName(b, off + 12, off, end)
        if (after + 4 > end) return null
        return DnsQuestion(u16(b, off), name, u16(b, after), after + 4 - off)
    }

    fun parse(b: ByteArray, off: Int = 0, len: Int = b.size): DnsMessage? {
        try {
            if (len < 12) return null
            val end = off + len
            val id = u16(b, off)
            val rcode = u16(b, off + 2) and 0xF
            val qd = u16(b, off + 4)
            val an = u16(b, off + 6) + u16(b, off + 8) // answers + authority
            var o = off + 12
            val qs = ArrayList<DnsQuestion>()
            repeat(qd) {
                val (name, after) = readName(b, o, off, end)
                qs += DnsQuestion(id, name, u16(b, after), after + 4 - off)
                o = after + 4
            }
            val rs = ArrayList<DnsRecord>()
            repeat(an) {
                if (o >= end) return@repeat
                val (name, after) = readName(b, o, off, end)
                val type = u16(b, after)
                val ttl = ((b[after + 4].toLong() and 0xFF) shl 24) or ((b[after + 5].toLong() and 0xFF) shl 16) or
                    ((b[after + 6].toLong() and 0xFF) shl 8) or (b[after + 7].toLong() and 0xFF)
                val rdLen = u16(b, after + 8)
                val rd = after + 10
                if (rd + rdLen > end) return@repeat
                val data = when (type) {
                    DnsType.A -> if (rdLen == 4) InetAddress.getByAddress(b.copyOfRange(rd, rd + 4)).hostAddress ?: "" else ""
                    DnsType.AAAA -> if (rdLen == 16) InetAddress.getByAddress(b.copyOfRange(rd, rd + 16)).hostAddress ?: "" else ""
                    DnsType.CNAME, DnsType.NS, DnsType.PTR -> readName(b, rd, off, end).first
                    DnsType.MX -> "${u16(b, rd)} ${readName(b, rd + 2, off, end).first}"
                    DnsType.TXT -> {
                        val sb = StringBuilder(); var p = rd
                        while (p < rd + rdLen) {
                            val l = b[p].toInt() and 0xFF
                            sb.append(String(b, p + 1, minOf(l, rd + rdLen - p - 1), Charsets.UTF_8)); p += l + 1
                        }
                        sb.toString()
                    }
                    DnsType.SOA -> {
                        val (mname, a1) = readName(b, rd, off, end)
                        val (rname, _) = readName(b, a1, off, end)
                        "$mname $rname"
                    }
                    DnsType.SRV -> "${u16(b, rd)} ${u16(b, rd + 2)} ${u16(b, rd + 4)} ${readName(b, rd + 6, off, end).first}"
                    else -> "($rdLen bytes)"
                }
                rs += DnsRecord(name, type, ttl, data)
                o = rd + rdLen
            }
            return DnsMessage(id, rcode, qs, rs)
        } catch (e: Exception) {
            return null
        }
    }

    /** Builds a response that sinkholes the query: 0.0.0.0 / :: for A/AAAA, NXDOMAIN otherwise. */
    fun blockedResponse(query: ByteArray, off: Int, q: DnsQuestion): ByteArray {
        val answer = when (q.type) {
            DnsType.A -> ByteArray(4)
            DnsType.AAAA -> ByteArray(16)
            else -> null
        }
        val qLen = q.questionEnd
        val out = ByteArray(qLen + if (answer != null) 12 + answer.size else 0)
        System.arraycopy(query, off, out, 0, qLen)
        out[2] = (0x80 or (query[off + 2].toInt() and 0x01)).toByte() // QR + keep RD
        out[3] = if (answer != null) 0x80.toByte() else 0x83.toByte() // RA, rcode 0 / NXDOMAIN
        out[4] = 0; out[5] = 1
        out[6] = 0; out[7] = if (answer != null) 1 else 0
        out[8] = 0; out[9] = 0; out[10] = 0; out[11] = 0
        if (answer != null) {
            var o = qLen
            out[o++] = 0xC0.toByte(); out[o++] = 12
            out[o++] = 0; out[o++] = q.type.toByte()
            out[o++] = 0; out[o++] = 1
            out[o++] = 0; out[o++] = 0; out[o++] = 0; out[o++] = 60
            out[o++] = 0; out[o++] = answer.size.toByte()
            System.arraycopy(answer, 0, out, o, answer.size)
        }
        return out
    }

    fun buildQuery(name: String, type: Int, id: Int = (Math.random() * 65535).toInt()): ByteArray {
        val labels = name.trim('.').split('.').filter { it.isNotEmpty() }
        val size = 12 + labels.sumOf { it.length + 1 } + 1 + 4
        val b = ByteArray(size)
        b[0] = (id shr 8).toByte(); b[1] = id.toByte()
        b[2] = 0x01 // RD
        b[5] = 1
        var o = 12
        for (l in labels) {
            b[o++] = l.length.toByte()
            for (c in l) b[o++] = c.code.toByte()
        }
        b[o++] = 0
        b[o++] = (type shr 8).toByte(); b[o++] = type.toByte()
        b[o++] = 0; b[o] = 1
        return b
    }
}

object Sni {
    /** Extracts the server name from a TLS ClientHello or the Host header from an HTTP request. */
    fun extract(b: ByteArray, off: Int, len: Int): Pair<String?, Boolean?> {
        if (len < 5) return null to null
        val first = b[off].toInt() and 0xFF
        if (first == 0x16) return tlsSni(b, off, len) to true
        val head = String(b, off, minOf(len, 8), Charsets.ISO_8859_1)
        if (HTTP_METHODS.any { head.startsWith(it) }) return httpHost(b, off, len) to false
        return null to null
    }

    private val HTTP_METHODS = listOf("GET ", "POST ", "PUT ", "HEAD ", "DELETE ", "OPTIONS ", "PATCH ", "CONNECT ")

    private fun httpHost(b: ByteArray, off: Int, len: Int): String? {
        val s = String(b, off, minOf(len, 4096), Charsets.ISO_8859_1)
        for (line in s.split("\r\n")) {
            if (line.startsWith("Host:", ignoreCase = true)) return line.substring(5).trim().substringBefore(':').lowercase()
        }
        return null
    }

    private fun tlsSni(b: ByteArray, off: Int, len: Int): String? {
        try {
            val end = off + len
            var o = off + 5
            if (b[o].toInt() != 0x01) return null // ClientHello
            o += 4 // type + length
            o += 2 + 32 // version + random
            o += 1 + (b[o].toInt() and 0xFF) // session id
            o += 2 + u16(b, o) // cipher suites
            o += 1 + (b[o].toInt() and 0xFF) // compression
            val extEnd = minOf(o + 2 + u16(b, o), end)
            o += 2
            while (o + 4 <= extEnd) {
                val type = u16(b, o)
                val l = u16(b, o + 2)
                o += 4
                if (type == 0 && o + 5 <= extEnd) {
                    val nameLen = u16(b, o + 3)
                    if (o + 5 + nameLen <= end) return String(b, o + 5, nameLen, Charsets.US_ASCII).lowercase()
                }
                o += l
            }
        } catch (_: Exception) {}
        return null
    }

    private fun u16(b: ByteArray, o: Int) = ((b[o].toInt() and 0xFF) shl 8) or (b[o + 1].toInt() and 0xFF)
}
