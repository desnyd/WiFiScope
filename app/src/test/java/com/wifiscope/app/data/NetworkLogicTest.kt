package com.wifiscope.app.data

import com.wifiscope.app.data.tools.PingParser
import com.wifiscope.app.data.tools.SpeedTest
import com.wifiscope.app.data.tools.WakeOnLan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubnetTest {

    @Test
    fun slash24() {
        val range = Subnet.hostRange("192.168.1.23", 24)!!
        assertEquals("192.168.1.0/24", range.cidr)
        assertEquals(254, range.hosts.size)
        assertEquals("192.168.1.1", range.hosts.first())
        assertEquals("192.168.1.254", range.hosts.last())
        assertFalse(range.capped)
    }

    @Test
    fun narrowAndOddPrefixes() {
        val slash25 = Subnet.hostRange("192.168.1.200", 25)!!
        assertEquals("192.168.1.128/25", slash25.cidr)
        assertEquals("192.168.1.129", slash25.hosts.first())
        assertEquals(126, slash25.hosts.size)

        val slash23 = Subnet.hostRange("10.0.5.7", 23)!!
        assertEquals("10.0.4.0/23", slash23.cidr)
        assertEquals(510, slash23.hosts.size)
        assertTrue("10.0.4.255" in slash23.hosts)

        assertEquals(listOf("10.0.0.2", "10.0.0.3"), Subnet.hostRange("10.0.0.2", 31)!!.hosts)
    }

    @Test
    fun largeSubnetsAreCappedAroundOwnAddress() {
        val range = Subnet.hostRange("10.20.30.40", 16)!!
        assertTrue(range.capped)
        assertEquals("10.20.28.0/22", range.cidr)
        assertEquals(1024, range.hosts.size)
        assertTrue("10.20.30.40" in range.hosts)
    }

    @Test
    fun invalidInput() {
        assertNull(Subnet.hostRange("fe80::1", 64))
        assertNull(Subnet.hostRange("192.168.1.1", 32))
        assertNull(Subnet.hostRange("300.1.1.1", 24))
        assertEquals("192.168.3.255", Subnet.broadcastAddress("192.168.1.5", 22))
    }
}

class PortListTest {

    @Test
    fun parsesSeparatorsRangesAndDuplicates() {
        val result = PortList.parse("80, 22;443 8000 - 8002，80")
        assertTrue(result.isValid)
        assertEquals("22,80,443,8000,8001,8002", result.normalized())
    }

    @Test
    fun reportsInvalidEntries() {
        assertEquals(listOf("0", "70000", "http", "9-1"), PortList.parse("0 70000 http 9-1 80").invalid)
        assertFalse(PortList.parse("").isValid)
        assertTrue(PortList.parse("1-65535").tooMany)
    }

    @Test
    fun defaultListHas29Ports() {
        assertEquals(29, PortList.parse(Settings.DEFAULT_PORTS).ports.size)
        assertEquals(29, Settings().portList().size)
    }
}

class NetworkToolsTest {

    @Test
    fun parsesPingOutput() {
        assertEquals(12.3, PingParser.replyTimeMs("64 bytes from 8.8.8.8: icmp_seq=1 ttl=117 time=12.3 ms")!!, 0.001)
        assertEquals(4, PingParser.transmittedCount("4 packets transmitted, 3 received, 25% packet loss"))
        assertEquals("192.168.1.1", PingParser.timeExceededFrom("From 192.168.1.1 icmp_seq=1 Time to live exceeded"))
        assertEquals(
            "10.0.0.1",
            PingParser.timeExceededFrom("From gw (10.0.0.1): icmp_seq=1 Time to live exceeded"),
        )
        assertNull(PingParser.timeExceededFrom("From 10.0.0.2 icmp_seq=1 Destination Host Unreachable"))
        val summary = PingParser.summarize(4, listOf(10.0, 20.0, 30.0))
        assertEquals(25, summary.lossPercent)
        assertEquals(20.0, summary.avgMs!!, 0.001)
    }

    @Test
    fun rejectsOptionLikeHosts() {
        assertTrue(PingParser.isValidHost("example.com"))
        assertTrue(PingParser.isValidHost("192.168.1.1"))
        assertFalse(PingParser.isValidHost("-f"))
        assertFalse(PingParser.isValidHost("a b"))
        assertFalse(PingParser.isValidHost(""))
    }

    @Test
    fun buildsMagicPacket() {
        val mac = WakeOnLan.parseMac("aa:BB:cc:00:11:22")
        assertNotNull(mac)
        val packet = WakeOnLan.magicPacket(mac!!)
        assertEquals(102, packet.size)
        assertTrue(packet.take(6).all { it == 0xFF.toByte() })
        assertEquals(mac.toList(), packet.copyOfRange(96, 102).toList())
        assertNotNull(WakeOnLan.parseMac("AABBCC001122"))
        assertNotNull(WakeOnLan.parseMac("aabb.cc00.1122"))
        assertNull(WakeOnLan.parseMac("aa:bb-cc:00:11:22"))
        assertNull(WakeOnLan.parseMac("ff:ff:ff:ff:ff:ff"))
        assertNull(WakeOnLan.parseMac("aa:bb:cc"))
    }

    @Test
    fun speedMathAndSsdpHeaders() {
        assertEquals(8.0, SpeedTest.megabitsPerSecond(1_000_000, 1_000_000_000), 0.001)
        assertEquals(2.5, SpeedTest.median(listOf(4.0, 1.0, 2.0, 3.0))!!, 0.001)
        assertEquals("x", SsdpScanner.parseHttpHeaders("HTTP/1.1 200 OK\r\nSERVER: x\r\n")["server"])
    }
}
