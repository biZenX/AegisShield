package org.aegisshield.core

import org.aegisshield.service.DnsPackets
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class DnsPacketsTest {
    private fun query(): ByteArray {
        val dns = byteArrayOf(0x12, 0x34, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0,
            3, 'w'.code.toByte(), 'w'.code.toByte(), 'w'.code.toByte(),
            7, 'e'.code.toByte(), 'x'.code.toByte(), 'a'.code.toByte(), 'm'.code.toByte(), 'p'.code.toByte(), 'l'.code.toByte(), 'e'.code.toByte(),
            3, 'c'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(), 0, 0, 1, 0, 1)
        val packet = ByteArray(28 + dns.size)
        packet[0] = 0x45
        packet[2] = (packet.size ushr 8).toByte(); packet[3] = packet.size.toByte()
        packet[9] = 17
        packet[12] = 10; packet[15] = 1; packet[16] = 10; packet[19] = 2
        packet[20] = 0x23; packet[21] = 0x45; packet[23] = 53
        packet[24] = ((dns.size + 8) ushr 8).toByte(); packet[25] = (dns.size + 8).toByte()
        dns.copyInto(packet, 28)
        return packet
    }

    @Test fun `blocked response retains query and sets nxdomain`() {
        val parsed = DnsPackets.parse(query())
        assertNotNull(parsed)
        val valid = parsed!!
        assertEquals("www.example.com", valid.domain)
        val dns = DnsPackets.blocked(valid)
        assertEquals(3, dns[3].toInt() and 15)
        val reply = DnsPackets.response(valid, dns)!!
        assertEquals(2, reply[15].toInt())
        assertEquals(1, reply[19].toInt())
        assertEquals(53, reply[21].toInt())
    }

    @Test fun `invalid and fragmented packets are rejected`() {
        assertNull(DnsPackets.parse(byteArrayOf(1, 2, 3)))
        val fragmented = query().also { it[6] = 0x20 }
        assertNull(DnsPackets.parse(fragmented))
        val compressed = query().also { it[40] = 0xc0.toByte() }
        assertNull(DnsPackets.parse(compressed))
    }
}
