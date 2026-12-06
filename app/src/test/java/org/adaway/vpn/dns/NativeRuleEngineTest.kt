package org.adaway.vpn.dns

import org.adaway.db.entity.ListType.ALLOWED
import org.adaway.db.entity.ListType.BLOCKED
import org.adaway.db.entity.ListType.REDIRECTED
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.nio.charset.StandardCharsets

/**
 * End-to-end JNI tests for the Rust compact-arena `RuleEngine` exposed via [NativeDns].
 */
class NativeRuleEngineTest {

    @After
    fun tearDown() {
        NativeDns.clearRules()
    }

    @Test
    fun loadRulesAndMatchHost_exactWildcardAllowAndRedirects() {
        val ipv4Bytes = InetAddress.getByName("192.0.2.42").address
        val ipv6Bytes = InetAddress.getByName("2001:db8::42").address

        val loaded = NativeDns.loadRules(
            encodeRules(
                Rule(BLOCKED.value, "exact.ads.example"),
                Rule(BLOCKED.value, "*.tracker.example"),
                Rule(ALLOWED.value, "ok.tracker.example"),
                Rule(ALLOWED.value, "safe-*.tracker.example"),
                Rule(REDIRECTED.value, "ipv4.local.test", ipv4Bytes),
                Rule(REDIRECTED.value, "ipv6.local.test", ipv6Bytes)
            )
        )
        assertEquals(4, loaded)

        // Exact blocked (case-insensitive)
        assertArrayEquals(ByteArray(0), NativeDns.matchHost("exact.ads.example"))
        assertArrayEquals(ByteArray(0), NativeDns.matchHost("EXACT.ADS.EXAMPLE"))

        // Subdomain wildcard blocked
        assertArrayEquals(ByteArray(0), NativeDns.matchHost("ads.tracker.example"))
        assertArrayEquals(ByteArray(0), NativeDns.matchHost("deep.sub.tracker.example"))

        // Allowlist override (exact and glob) over wildcard block
        assertNull(NativeDns.matchHost("ok.tracker.example"))
        assertNull(NativeDns.matchHost("safe-api.tracker.example"))

        // IPv4 and IPv6 redirect rules
        assertArrayEquals(ipv4Bytes, NativeDns.matchHost("ipv4.local.test"))
        assertArrayEquals(ipv6Bytes, NativeDns.matchHost("ipv6.local.test"))

        // Unknown host is allowed
        assertNull(NativeDns.matchHost("unknown.example.org"))
    }

    @Test
    fun handlePacket_returnsBlockedRedirectedForwardAndRespectsPaused() {
        val ipv4Bytes = InetAddress.getByName("192.0.2.42").address
        val ipv6Bytes = InetAddress.getByName("2001:db8::42").address

        assertEquals(
            4,
            NativeDns.loadRules(
                encodeRules(
                    Rule(BLOCKED.value, "exact.ads.example"),
                    Rule(BLOCKED.value, "*.tracker.example"),
                    Rule(ALLOWED.value, "ok.tracker.example"),
                    Rule(REDIRECTED.value, "ipv4.local.test", ipv4Bytes),
                    Rule(REDIRECTED.value, "ipv6.local.test", ipv6Bytes)
                )
            )
        )

        // Exact blocked -> ACTION_BLOCKED with valid response packet
        val blockedPacket = udpOverIpv4(
            requireNotNull(NativeDns.buildDnsQuery(0x1001, "exact.ads.example", NativeDns.TYPE_A))
        )
        val blockedDecision = NativeDns.handlePacket(blockedPacket, paused = false)
        assertNotNull(blockedDecision)
        assertEquals(NativeDns.ACTION_BLOCKED, blockedDecision!!.action)
        assertEquals("exact.ads.example", blockedDecision.name)
        assertNotNull(blockedDecision.responsePacket)
        assertTrue(blockedDecision.responsePacket!!.size > 28)
        assertNull(blockedDecision.payload)

        // Wildcard blocked -> ACTION_BLOCKED with valid response packet
        val wildcardPacket = udpOverIpv4(
            requireNotNull(NativeDns.buildDnsQuery(0x1002, "ads.tracker.example", NativeDns.TYPE_A))
        )
        val wildcardDecision = NativeDns.handlePacket(wildcardPacket, paused = false)
        assertNotNull(wildcardDecision)
        assertEquals(NativeDns.ACTION_BLOCKED, wildcardDecision!!.action)
        assertNotNull(wildcardDecision.responsePacket)
        assertTrue(wildcardDecision.responsePacket!!.size > 28)

        // Allowlist override -> ACTION_FORWARD
        val allowedOverridePacket = udpOverIpv4(
            requireNotNull(NativeDns.buildDnsQuery(0x1003, "ok.tracker.example", NativeDns.TYPE_A))
        )
        val allowedOverrideDecision = NativeDns.handlePacket(allowedOverridePacket, paused = false)
        assertNotNull(allowedOverrideDecision)
        assertEquals(NativeDns.ACTION_FORWARD, allowedOverrideDecision!!.action)
        assertNotNull(allowedOverrideDecision.payload)
        assertNull(allowedOverrideDecision.responsePacket)

        // IPv4 redirect -> ACTION_REDIRECTED with valid response packet
        val ipv4Packet = udpOverIpv4(
            requireNotNull(NativeDns.buildDnsQuery(0x1004, "ipv4.local.test", NativeDns.TYPE_A))
        )
        val ipv4Decision = NativeDns.handlePacket(ipv4Packet, paused = false)
        assertNotNull(ipv4Decision)
        assertEquals(NativeDns.ACTION_REDIRECTED, ipv4Decision!!.action)
        assertEquals("ipv4.local.test", ipv4Decision.name)
        assertNotNull(ipv4Decision.responsePacket)
        assertTrue(ipv4Decision.responsePacket!!.size > 28)
        assertNull(ipv4Decision.payload)

        // IPv6 redirect -> ACTION_REDIRECTED with valid response packet
        val ipv6Packet = udpOverIpv4(
            requireNotNull(NativeDns.buildDnsQuery(0x1005, "ipv6.local.test", NativeDns.TYPE_AAAA))
        )
        val ipv6Decision = NativeDns.handlePacket(ipv6Packet, paused = false)
        assertNotNull(ipv6Decision)
        assertEquals(NativeDns.ACTION_REDIRECTED, ipv6Decision!!.action)
        assertEquals("ipv6.local.test", ipv6Decision.name)
        assertNotNull(ipv6Decision.responsePacket)
        assertTrue(ipv6Decision.responsePacket!!.size > 28)

        // Unknown host -> ACTION_FORWARD
        val unknownPacket = udpOverIpv4(
            requireNotNull(NativeDns.buildDnsQuery(0x1006, "unknown.example.org", NativeDns.TYPE_A))
        )
        val unknownDecision = NativeDns.handlePacket(unknownPacket, paused = false)
        assertNotNull(unknownDecision)
        assertEquals(NativeDns.ACTION_FORWARD, unknownDecision!!.action)
        assertNotNull(unknownDecision.payload)
        assertNull(unknownDecision.responsePacket)

        // Paused mode bypasses blocking -> ACTION_FORWARD
        val pausedDecision = NativeDns.handlePacket(blockedPacket, paused = true)
        assertNotNull(pausedDecision)
        assertEquals(NativeDns.ACTION_FORWARD, pausedDecision!!.action)
        assertEquals("exact.ads.example", pausedDecision.name)
        assertNotNull(pausedDecision.payload)
        assertNull(pausedDecision.responsePacket)
    }

    @Test
    fun clearRules_clearsAllLoadedRules() {
        val ipv4Bytes = InetAddress.getByName("192.0.2.42").address
        assertEquals(
            3,
            NativeDns.loadRules(
                encodeRules(
                    Rule(BLOCKED.value, "exact.ads.example"),
                    Rule(BLOCKED.value, "*.tracker.example"),
                    Rule(REDIRECTED.value, "ipv4.local.test", ipv4Bytes)
                )
            )
        )
        assertArrayEquals(ByteArray(0), NativeDns.matchHost("exact.ads.example"))
        assertArrayEquals(ByteArray(0), NativeDns.matchHost("sub.tracker.example"))
        assertArrayEquals(ipv4Bytes, NativeDns.matchHost("ipv4.local.test"))

        NativeDns.clearRules()

        assertNull(NativeDns.matchHost("exact.ads.example"))
        assertNull(NativeDns.matchHost("sub.tracker.example"))
        assertNull(NativeDns.matchHost("ipv4.local.test"))

        val packet = udpOverIpv4(
            requireNotNull(NativeDns.buildDnsQuery(0x2001, "exact.ads.example", NativeDns.TYPE_A))
        )
        val decision = NativeDns.handlePacket(packet, paused = false)
        assertNotNull(decision)
        assertEquals(NativeDns.ACTION_FORWARD, decision!!.action)
    }

    private data class Rule(
        val typeCode: Int,
        val host: String,
        val ipBytes: ByteArray = ByteArray(0)
    )

    companion object {
        private fun encodeRules(vararg rules: Rule): ByteArray {
            val out = ByteArrayOutputStream()
            for (rule in rules) {
                val hostBytes = rule.host.toByteArray(StandardCharsets.UTF_8)
                out.write(rule.typeCode)
                out.write((hostBytes.size shr 8) and 0xFF)
                out.write(hostBytes.size and 0xFF)
                out.write(hostBytes)
                out.write(rule.ipBytes.size and 0xFF)
                out.write(rule.ipBytes)
            }
            return out.toByteArray()
        }

        private fun udpOverIpv4(payload: ByteArray): ByteArray {
            val udpLength = 8 + payload.size
            val totalLength = 20 + udpLength
            val packet = ByteArray(totalLength)
            packet[0] = 0x45
            packet[2] = (totalLength shr 8).toByte()
            packet[3] = totalLength.toByte()
            packet[6] = 0x40
            packet[8] = 64
            packet[9] = 17
            System.arraycopy(
                byteArrayOf(192.toByte(), 0, 2, 1, 192.toByte(), 0, 2, 2),
                0,
                packet,
                12,
                8
            )
            packet[20] = (40000 shr 8).toByte()
            packet[21] = 40000.toByte()
            packet[23] = 53
            packet[24] = (udpLength shr 8).toByte()
            packet[25] = udpLength.toByte()
            System.arraycopy(payload, 0, packet, 28, payload.size)
            return packet
        }
    }
}
