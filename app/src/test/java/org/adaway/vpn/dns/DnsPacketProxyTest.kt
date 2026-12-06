package org.adaway.vpn.dns

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.Optional
import java.util.Random
import java.util.function.Consumer

/**
 * Unit tests for the packet proxy and the Rust DNS packet library it uses
 * (built for the host by the `cargoBuildHost` task).
 *
 * Every byte handed to [DnsPacketProxy.handleDnsRequest] was written into the tunnel device
 * by some app on the phone, so it can be anything. The only exception allowed out is the
 * [IOException] that means the network refused the forward: anything else would stop the
 * VPN thread.
 *
 * The fuzzing tests are adapted from the AdAway Community fork (github.com/Victor-root/AdAway-Community, GPL-3.0).
 */
class DnsPacketProxyTest {
    @Test
    fun unserializableDnsQuery_isDiscarded() {
        val packet = udpOverIpv4(Base64.getDecoder().decode(UNSERIALIZABLE_DNS_PAYLOAD))
        feed(RecordingEventLoop(), packet, "a DNS query pcap4j could not rebuild")
    }

    @Test
    fun randomPackets_neverEscape() {
        val random = Random(20260807)
        val eventLoop = RecordingEventLoop()
        repeat(20_000) {
            val payload = ByteArray(random.nextInt(200))
            random.nextBytes(payload)
            if (payload.size > 11) {
                // Shaped like a DNS header so the parser goes all the way in.
                payload[2] = 0
                payload[3] = 0
                payload[4] = 0
                payload[5] = 1
                payload[6] = 0
                payload[7] = random.nextInt(3).toByte()
                payload[8] = 0
                payload[9] = random.nextInt(3).toByte()
                payload[10] = 0
                payload[11] = random.nextInt(3).toByte()
            }
            feed(eventLoop, udpOverIpv4(payload), "random payload of ${payload.size} bytes")
        }
    }

    @Test
    fun randomBytes_neverEscape() {
        val random = Random(1)
        val eventLoop = RecordingEventLoop()
        repeat(20_000) {
            val packet = ByteArray(random.nextInt(120))
            random.nextBytes(packet)
            if (packet.isNotEmpty()) {
                // Claim to be IPv4 or IPv6 so it gets past the first gate.
                packet[0] = (if (random.nextBoolean()) 0x45 else 0x60).toByte()
            }
            feed(eventLoop, packet, "random bytes, ${packet.size} long")
        }
    }

    @Test
    fun readsQueries() {
        val packet = udpOverIpv4(query("www.example.com"))
        val query = NativeDns.read(packet)
        assertNotNull(query)
        assertEquals("www.example.com", query!!.name)
        assertEquals("192.0.2.1", query.source.hostAddress)
        assertEquals(40000, query.sourcePort)
        assertEquals("192.0.2.2", query.destination.hostAddress)
        assertEquals(53, query.destinationPort)
        assertArrayEquals(query("www.example.com"), query.payload)
        assertNull(NativeDns.read(byteArrayOf(0x45, 0, 0)))
    }

    @Test
    @Throws(IOException::class)
    fun forwardsAllowedQueries() {
        val eventLoop = RecordingEventLoop()
        val dns = query("allowed.example.com")
        proxy(eventLoop).handleDnsRequest(udpOverIpv4(dns))
        assertEquals(1, eventLoop.forwarded.size)
        val forwarded = eventLoop.forwarded[0]
        assertEquals("192.168.1.1", forwarded.address.hostAddress)
        assertEquals(53, forwarded.port)
        assertArrayEquals(dns, forwarded.data.copyOf(forwarded.length))
        // The upstream answer is written back in a packet to the application
        eventLoop.callbacks[0].accept("answer".toByteArray(StandardCharsets.US_ASCII))
        assertEquals(1, eventLoop.written.size)
        val answer = NativeDns.read(eventLoop.written[0])
        // The answer is not a DNS query: only check its UDP payload position from the end
        val written = eventLoop.written[0]
        assertEquals("answer", String(written, written.size - 6, 6, StandardCharsets.US_ASCII))
        assertNull(answer)
    }

    /**
     * Push a packet through the proxy and fail the test on anything but the documented way out.
     */
    private fun feed(eventLoop: RecordingEventLoop, packet: ByteArray, what: String) {
        try {
            proxy(eventLoop).handleDnsRequest(packet)
        } catch (_: IOException) {
            // The one exception the worker knows how to handle: the network refused the packet.
        } catch (e: Exception) {
            fail(
                "handleDnsRequest let a ${e.javaClass.simpleName} escape for $what, which stops the VPN thread: $e"
            )
        }
    }

    private fun proxy(eventLoop: RecordingEventLoop): DnsPacketProxy =
        DnsPacketProxy(eventLoop, AlwaysMappingServerMapper())

    /**
     * Stands in for a configured mapper: configuring a real one needs a live Android context, and
     * all this test needs is for the packet to be recognised as addressed to a mapped resolver.
     */
    private class AlwaysMappingServerMapper : DnsServerMapper() {
        override fun getDnsServerFromFakeAddress(fakeDnsAddress: InetAddress): Optional<InetAddress> =
            try {
                Optional.of(InetAddress.getByName("192.168.1.1"))
            } catch (e: Exception) {
                throw IllegalStateException(e)
            }
    }

    /**
     * Stands in for the worker: records everything, fails nothing.
     */
    private class RecordingEventLoop : DnsPacketProxy.EventLoop {
        val forwarded = ArrayList<DatagramPacket>()
        val callbacks = ArrayList<Consumer<ByteArray>>()
        val written = ArrayList<ByteArray>()

        override fun forwardPacket(packet: DatagramPacket) {
            forwarded.add(packet)
        }

        override fun forwardPacket(packet: DatagramPacket, callback: Consumer<ByteArray>) {
            forwarded.add(packet)
            callbacks.add(callback)
        }

        override fun addQuery(socket: DatagramSocket, callback: Consumer<ByteArray>) {
            socket.close()
            callbacks.add(callback)
        }

        override fun queueDeviceWrite(packet: ByteArray) {
            written.add(packet)
        }
    }

    companion object {
        /**
         * A DNS query pcap4j (the previous packet library) could not re-serialize. Found by fuzzing.
         */
        private const val UNSERIALIZABLE_DNS_PAYLOAD =
            "62EAAAABAAAAAAAAGUNs2c0JaZlLW4PGwAQd63pwnb//bboh8hQQY5RXKk0NALhLBIpApEAEWsOd32eDocYQJDXpAEAfDg=="

        /**
         * Build a DNS query of a name.
         */
        private fun query(name: String): ByteArray {
            val message = ByteArrayOutputStream()
            message.write(byteArrayOf(0x12, 0x34, 0x01, 0x00, 0, 1, 0, 0, 0, 0, 0, 0))
            for (label in name.split('.')) {
                message.write(label.length)
                message.write(label.toByteArray(StandardCharsets.US_ASCII))
            }
            message.write(byteArrayOf(0, 0, 1, 0, 1))
            return message.toByteArray()
        }

        /**
         * Wrap a payload in a UDP/IPv4 packet from 192.0.2.1:40000 to 192.0.2.2:53.
         */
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
