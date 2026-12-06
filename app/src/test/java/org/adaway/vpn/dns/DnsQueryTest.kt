package org.adaway.vpn.dns

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

class DnsQueryTest {
    @Test
    fun shortResponseHasNoBufferPadding() {
        assertDatagramPreserved(47)
    }

    @Test
    fun ednsResponseLargerThan1024BytesIsNotTruncated() {
        val payload = ByteArray(3900) { i -> (i * 17 + 3).toByte() }
        assertTrue(payload.size > 1024)
        assertTrue(payload.size <= 4096)
        assertDatagramPreserved(payload)
    }

    @Test
    fun largeUdpResponseIsNotTruncated() {
        assertDatagramPreserved(32768)
    }

    private fun assertDatagramPreserved(size: Int) {
        val response = ByteArray(size) { i -> (i * 31 + 7).toByte() }
        assertDatagramPreserved(response)
    }

    private fun assertDatagramPreserved(response: ByteArray) {
        val loopback = InetAddress.getLoopbackAddress()
        DatagramSocket(0, loopback).use { receiver ->
            DatagramSocket(0, loopback).use { sender ->
                receiver.soTimeout = 2000
                sender.send(
                    DatagramPacket(response, response.size, loopback, receiver.localPort)
                )
                assertArrayEquals(response, DnsQuery.receiveResponse(receiver))
            }
        }
    }
}
