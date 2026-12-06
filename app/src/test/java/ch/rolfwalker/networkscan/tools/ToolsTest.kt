package ch.rolfwalker.networkscan.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SubnetTest {
    @Test fun slash24() {
        val r = Subnet.parse("192.168.5.77/24")!!
        assertEquals("192.168.5.0", r.network); assertEquals("192.168.5.255", r.broadcast)
        assertEquals("192.168.5.1", r.first); assertEquals("192.168.5.254", r.last); assertEquals(254L, r.hosts)
        assertEquals("255.255.255.0", r.mask); assertEquals("0.0.0.255", r.wildcard); assertEquals("Privat (RFC 1918)", r.kind)
    }
    @Test fun maskNotation() { assertEquals(22, Subnet.parse("10.1.2.3 255.255.252.0")!!.prefix) }
    @Test fun edgeSizes() {
        assertEquals(2L, Subnet.parse("10.0.0.0/31")!!.hosts); assertEquals(1L, Subnet.parse("10.0.0.5/32")!!.hosts)
        assertEquals(4294967294L, Subnet.parse("1.2.3.4/0")!!.hosts)
    }
    @Test fun invalid() { assertNull(Subnet.parse("300.1.1.1/24")); assertNull(Subnet.parse("10.0.0.1 255.0.255.0")); assertNull(Subnet.parse("abc")); assertNull(Subnet.parse("10.0.0.1/33")) }
    @Test fun kinds() { assertEquals("CGNAT (Provider-intern)", Subnet.parse("100.70.1.1/10")!!.kind); assertEquals("Öffentlich", Subnet.parse("8.8.8.8/24")!!.kind) }
}

class DnsWireTest {
    private fun hex(s: String) = s.replace(" ", "").chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    @Test fun parsesARecordWithCompressedName() {
        // header: id, flags (response), 1 question, 1 answer; question example.com A IN; answer points back to the name
        val b = hex("1234 8180 0001 0001 0000 0000 07 6578616d706c65 03 636f6d 00 0001 0001 c00c 0001 0001 0000012c 0004 5db8d822")
        val r = DnsWire.parse(b)
        assertEquals(0, r.rcode); assertEquals(1, r.answers.size)
        assertEquals("example.com", r.answers[0].name); assertEquals("A", r.answers[0].type)
        assertEquals(300L, r.answers[0].ttl); assertEquals("93.184.216.34", r.answers[0].data)
    }
    @Test fun parsesMxAndTxt() {
        val b = hex("0001 8180 0001 0002 0000 0000 01 61 00 000f 0001 c00c 000f 0001 00000010 0009 000a 04 6d61696c c00c c00c 0010 0001 00000010 0006 05 68656c6c6f")
        val r = DnsWire.parse(b)
        assertEquals("10 mail.a", r.answers[0].data); assertEquals("hello", r.answers[1].data)
    }
    @Test fun nxdomain() { assertEquals("Name existiert nicht (NXDOMAIN)", DnsWire.parse(hex("0001 8183 0001 0000 0000 0000 01 61 00 0001 0001")).reply().rcodeText) }
    @Test fun reverse() { assertEquals("1.1.168.192.in-addr.arpa", DnsWire.reverseName("192.168.1.1")) }
    private fun DnsWire.Reply.reply() = this
}

class GeoTest {
    @Test fun flagOfBuildsRegionalIndicators() {
        assertEquals("🇨🇭", Geo.flagOf("ch"))
        assertEquals("🇩🇪", Geo.flagOf("DE"))
    }
    @Test fun flagOfRejectsInvalidCodes() {
        assertEquals("", Geo.flagOf(""))
        assertEquals("", Geo.flagOf("X"))
        assertEquals("", Geo.flagOf("1A"))
    }
}
