package org.aegisshield.service

import java.net.InetAddress

/** Decodes unfragmented IPv4 UDP DNS packets addressed to the local VPN DNS server. */
object DnsPackets {
    data class Query(val packet: ByteArray, val ipHeader: Int, val dns: ByteArray, val domain: String)

    private fun u16(data: ByteArray, pos: Int): Int = ((data[pos].toInt() and 255) shl 8) or (data[pos + 1].toInt() and 255)
    private fun put16(data: ByteArray, pos: Int, value: Int) {
        data[pos] = (value ushr 8).toByte()
        data[pos + 1] = value.toByte()
    }
    fun parse(packet: ByteArray): Query? {
        if (packet.size < 40 || (packet[0].toInt() ushr 4 and 15) != 4) return null
        val header = (packet[0].toInt() and 15) * 4
        if (header < 20 || packet.size < header + 20 || packet[9].toInt() != 17) return null
        if (u16(packet, 6) and 0x3fff != 0 || u16(packet, 2) != packet.size) return null
        if (u16(packet, header + 2) != 53 || u16(packet, header + 4) != packet.size - header) return null
        val dns = packet.copyOfRange(header + 8, packet.size)
        if (dns.size < 17 || dns[2].toInt() and 0x80 != 0 || u16(dns, 4) != 1) return null
        val labels = mutableListOf<String>()
        var pos = 12
        while (pos < dns.size) {
            val length = dns[pos++].toInt() and 255
            if (length == 0) break
            if (length > 63 || pos + length >= dns.size) return null
            val label = dns.copyOfRange(pos, pos + length)
            if (label.any { (it.toInt() and 255) !in 33..126 }) return null
            labels += label.toString(Charsets.US_ASCII)
            pos += length
        }
        if (labels.isEmpty() || pos + 4 > dns.size) return null
        return Query(packet, header, dns, labels.joinToString("."))
    }
    fun blocked(query: Query): ByteArray {
        var end = 12
        while (end < query.dns.size && query.dns[end].toInt() != 0) end += 1 + (query.dns[end].toInt() and 255)
        val answer = query.dns.copyOfRange(0, end + 5)
        answer[2] = ((answer[2].toInt() and 0x79) or 0x80).toByte()
        answer[3] = ((answer[3].toInt() and 0x10) or 0x83).toByte()
        for (i in 6..11) answer[i] = 0
        return answer
    }
    fun response(query: Query, dns: ByteArray): ByteArray? {
        val h = query.ipHeader
        val size = h + 8 + dns.size
        if (size > 65535) return null
        val out = ByteArray(size)
        query.packet.copyInto(out, 0, 0, h + 8)
        query.packet.copyInto(out, 12, 16, 20)
        query.packet.copyInto(out, 16, 12, 16)
        out[h] = query.packet[h + 2]; out[h + 1] = query.packet[h + 3]
        out[h + 2] = query.packet[h]; out[h + 3] = query.packet[h + 1]
        put16(out, 2, size); put16(out, h + 4, 8 + dns.size)
        put16(out, 10, 0); put16(out, h + 6, 0)
        var sum = 0
        for (i in 0 until h step 2) sum += u16(out, i)
        while (sum ushr 16 != 0) sum = (sum and 65535) + (sum ushr 16)
        put16(out, 10, sum.inv() and 65535)
        dns.copyInto(out, h + 8)
        return out
    }
    fun ipv4(address: InetAddress): Boolean = address.address.size == 4
}
