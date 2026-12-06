package org.adaway.vpn.dns

import java.net.InetAddress
import java.net.UnknownHostException
import java.nio.BufferUnderflowException
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets

/**
 * Bridge to the Rust core library `minato_dns` (`dnscore/`).
 *
 * Handles IP/UDP/DNS packet parsing and response building, DNS bootstrap queries,
 * hosts/AdBlock streaming parsing, hostname/IP validation, and in-memory rule matching.
 */
object NativeDns {
    private const val KIND_QUERY = 1
    private const val KIND_EMPTY = 2

    const val ACTION_EMPTY = 0
    const val ACTION_FORWARD = 1
    const val ACTION_BLOCKED = 2
    const val ACTION_REDIRECTED = 3

    const val TYPE_A = 1
    const val TYPE_AAAA = 28

    init {
        System.loadLibrary("minato_dns")
    }

    @JvmStatic
    private external fun parseQuery(packet: ByteArray): ByteArray?

    @JvmStatic
    private external fun blockedResponse(request: ByteArray): ByteArray?

    @JvmStatic
    private external fun redirectedResponse(request: ByteArray, address: ByteArray): ByteArray?

    @JvmStatic
    private external fun wrapResponse(request: ByteArray, answer: ByteArray): ByteArray?

    @JvmStatic
    external fun servfailAnswer(query: ByteArray): ByteArray?

    @JvmStatic
    external fun buildDnsQuery(id: Int, name: String, recordType: Int): ByteArray?

    @JvmStatic
    private external fun parseIpAnswers(response: ByteArray, expectedId: Int): ByteArray?

    @JvmStatic
    external fun isValidHostname(hostname: String): Boolean

    @JvmStatic
    external fun isValidWildcardHostname(hostname: String): Boolean

    @JvmStatic
    external fun parseIpAddress(ip: String): ByteArray?

    @JvmStatic
    external fun parseHostsChunk(
        chunk: ByteArray,
        allowEnabled: Boolean,
        redirectEnabled: Boolean
    ): ByteArray?

    @JvmStatic
    external fun loadRules(encodedRules: ByteArray): Int

    @JvmStatic
    external fun clearRules()

    /**
     * Match a host against the in-memory Rust rule engine.
     *
     * @return `null` if allowed (or engine not loaded), empty `ByteArray(0)` if blocked,
     * or 4/16-byte raw IP address if redirected.
     */
    @JvmStatic
    external fun matchHost(host: String): ByteArray?

    @JvmStatic
    private external fun processPacket(packet: ByteArray, paused: Boolean): ByteArray?

    /**
     * Single-call VPN hot path: parses the packet, matches against the Rust in-memory rule engine,
     * and constructs the blocked/redirected response packet in one native call.
     */
    @JvmStatic
    fun handlePacket(packet: ByteArray, paused: Boolean): PacketDecision? {
        val raw = processPacket(packet, paused) ?: return null
        return try {
            val buffer = ByteBuffer.wrap(raw)
            val action = buffer.get().toInt()
            val addressLength = if (buffer.get().toInt() == 6) 16 else 4
            val source = readAddress(buffer, addressLength)
            val sourcePort = buffer.short.toInt() and 0xFFFF
            val destination = readAddress(buffer, addressLength)
            val destinationPort = buffer.short.toInt() and 0xFFFF
            when (action) {
                ACTION_EMPTY -> PacketDecision(
                    action = action,
                    packet = packet,
                    source = source,
                    sourcePort = sourcePort,
                    destination = destination,
                    destinationPort = destinationPort,
                    name = null,
                    payload = null,
                    responsePacket = null
                )
                ACTION_FORWARD -> {
                    val payloadOffset = buffer.short.toInt() and 0xFFFF
                    val payloadLength = buffer.short.toInt() and 0xFFFF
                    val nameBytes = ByteArray(buffer.short.toInt() and 0xFFFF)
                    buffer.get(nameBytes)
                    val payload = packet.copyOfRange(payloadOffset, payloadOffset + payloadLength)
                    PacketDecision(
                        action = action,
                        packet = packet,
                        source = source,
                        sourcePort = sourcePort,
                        destination = destination,
                        destinationPort = destinationPort,
                        name = String(nameBytes, StandardCharsets.US_ASCII),
                        payload = payload,
                        responsePacket = null
                    )
                }
                ACTION_BLOCKED, ACTION_REDIRECTED -> {
                    val nameBytes = ByteArray(buffer.short.toInt() and 0xFFFF)
                    buffer.get(nameBytes)
                    val respBytes = ByteArray(buffer.short.toInt() and 0xFFFF)
                    buffer.get(respBytes)
                    PacketDecision(
                        action = action,
                        packet = packet,
                        source = source,
                        sourcePort = sourcePort,
                        destination = destination,
                        destinationPort = destinationPort,
                        name = String(nameBytes, StandardCharsets.US_ASCII),
                        payload = null,
                        responsePacket = respBytes
                    )
                }
                else -> null
            }
        } catch (_: BufferUnderflowException) {
            null
        } catch (_: UnknownHostException) {
            null
        } catch (_: IndexOutOfBoundsException) {
            null
        }
    }

    class PacketDecision(
        val action: Int,
        val packet: ByteArray,
        val source: InetAddress,
        val sourcePort: Int,
        val destination: InetAddress,
        val destinationPort: Int,
        val name: String?,
        val payload: ByteArray?,
        val responsePacket: ByteArray?
    ) {
        fun wrap(answer: ByteArray): ByteArray? = wrapResponse(packet, answer)
    }

    /**
     * Parse an IPv4 or IPv6 address literal (optionally bracketed for URIs) without triggering DNS.
     */
    @JvmStatic
    fun parseInetAddress(ip: String?): InetAddress? {
        if (ip.isNullOrBlank()) return null
        val cleaned = ip.trim().let {
            if (it.startsWith('[') && it.endsWith(']')) it.substring(1, it.length - 1) else it
        }
        val bytes = parseIpAddress(cleaned) ?: return null
        return try {
            InetAddress.getByAddress(bytes)
        } catch (_: UnknownHostException) {
            null
        }
    }

    /**
     * Parse A / AAAA answer records from a DNS response wire packet.
     */
    @JvmStatic
    fun readIpAnswers(response: ByteArray, expectedId: Int): List<InetAddress>? {
        val raw = parseIpAnswers(response, expectedId) ?: return null
        val addresses = ArrayList<InetAddress>()
        var i = 0
        while (i < raw.size) {
            val len = raw[i].toInt() and 0xFF
            i++
            if (i + len > raw.size) break
            try {
                addresses.add(InetAddress.getByAddress(raw.copyOfRange(i, i + len)))
            } catch (_: UnknownHostException) {
                // Ignore invalid length
            }
            i += len
        }
        return addresses
    }

    /**
     * Read a DNS query from an IP packet written into the VPN tunnel.
     */
    @JvmStatic
    fun read(packet: ByteArray): Query? {
        val info = parseQuery(packet) ?: return null
        return try {
            val buffer = ByteBuffer.wrap(info)
            val kind = buffer.get().toInt()
            val addressLength = if (buffer.get().toInt() == 6) 16 else 4
            val source = readAddress(buffer, addressLength)
            val sourcePort = buffer.short.toInt() and 0xFFFF
            val destination = readAddress(buffer, addressLength)
            val destinationPort = buffer.short.toInt() and 0xFFFF
            if (kind == KIND_EMPTY) {
                return Query(packet, source, sourcePort, destination, destinationPort, null, null)
            }
            if (kind != KIND_QUERY) {
                return null
            }
            val payloadOffset = buffer.short.toInt() and 0xFFFF
            val payloadLength = buffer.short.toInt() and 0xFFFF
            val nameBytes = ByteArray(buffer.short.toInt() and 0xFFFF)
            buffer.get(nameBytes)
            val payload = packet.copyOfRange(payloadOffset, payloadOffset + payloadLength)
            Query(
                packet,
                source,
                sourcePort,
                destination,
                destinationPort,
                payload,
                String(nameBytes, StandardCharsets.US_ASCII)
            )
        } catch (_: BufferUnderflowException) {
            null
        } catch (_: UnknownHostException) {
            null
        } catch (_: IndexOutOfBoundsException) {
            null
        }
    }

    private fun readAddress(buffer: ByteBuffer, length: Int): InetAddress {
        val address = ByteArray(length)
        buffer.get(address)
        return InetAddress.getByAddress(address)
    }

    /**
     * A DNS query read from the tunnel.
     */
    class Query internal constructor(
        @JvmField val packet: ByteArray,
        @JvmField val source: InetAddress,
        @JvmField val sourcePort: Int,
        @JvmField val destination: InetAddress,
        @JvmField val destinationPort: Int,
        @JvmField val payload: ByteArray?,
        @JvmField val name: String?
    ) {
        fun blocked(): ByteArray? = blockedResponse(packet)

        fun redirected(address: InetAddress): ByteArray? =
            redirectedResponse(packet, address.address)

        fun wrap(answer: ByteArray): ByteArray? = wrapResponse(packet, answer)
    }
}
