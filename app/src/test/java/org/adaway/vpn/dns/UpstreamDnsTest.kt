package org.adaway.vpn.dns

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.InetAddress

class UpstreamDnsTest {
    @Test
    fun parsesCustomDnsServers() {
        val servers = DnsServerMapper.parseDnsServers(" 1.1.1.1, 9.9.9.9;2606:4700:4700::1111 ")
        assertEquals(3, servers.size)
        assertEquals(InetAddress.getByName("1.1.1.1"), servers[0])
        assertEquals(InetAddress.getByName("9.9.9.9"), servers[1])
        assertEquals(InetAddress.getByName("2606:4700:4700::1111"), servers[2])
        assertTrue(DnsServerMapper.parseDnsServers("").isEmpty())
        // Full width separators typed by CJK input methods
        assertEquals(3, DnsServerMapper.parseDnsServers("1.1.1.1，9.9.9.9、8.8.8.8").size)
        assertEquals(2, DnsServerMapper.parseDnsServers("1.1.1.1；　9.9.9.9").size)
    }

    @Test
    fun rejectsHostnamesAsCustomDnsServers() {
        try {
            DnsServerMapper.parseDnsServers("1.1.1.1, dns.google")
            fail("Hostname should be rejected")
        } catch (e: IllegalArgumentException) {
            assertEquals("dns.google", e.message)
        }
    }

    @Test
    fun acceptsOnlyHttpsDohUrls() {
        assertNotNull(DohClient.parseUrl("https://cloudflare-dns.com/dns-query"))
        assertNotNull(DohClient.parseUrl(" https://1.1.1.1/dns-query "))
        assertNull(DohClient.parseUrl("http://cloudflare-dns.com/dns-query"))
        assertNull(DohClient.parseUrl("cloudflare-dns.com"))
        assertNull(DohClient.parseUrl(null))
    }

    @Test
    fun buildsServerFailureResponse() {
        val query = NativeDns.buildDnsQuery(0x1234, "example.com", NativeDns.TYPE_A)
        assertNotNull(query)
        val response = DohClient.serverFailure(query!!)
        assertNotNull(response)
        assertEquals(0x12, response!![0].toInt() and 0xFF)
        assertEquals(0x34, response[1].toInt() and 0xFF)
        assertTrue((response[2].toInt() and 0x80) != 0) // QR=1
        assertEquals(2, response[3].toInt() and 0x0F)   // RCODE=SERVFAIL
        assertNull(DohClient.serverFailure(byteArrayOf(1, 2, 3)))
    }
}
