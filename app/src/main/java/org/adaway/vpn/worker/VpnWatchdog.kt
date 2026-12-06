/*
 * Derived from dns66:
 * Copyright (C) 2016-2019 Julian Andres Klode <jak@jak-linux.org>
 *
 * Parsing code derived from AdBuster:
 * Copyright (C) 2016 Daniel Brodie <dbrodie@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, version 3.
 *
 * Contributions shall also be provided under any later versions of the
 * GPL.
 */
package org.adaway.vpn.worker

import timber.log.Timber
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketException
import kotlin.math.min

/**
 * Ensures that the connection is alive and sets various timeouts and delays in response.
 *
 * When poll() times out while DNS queries are pending, a check-alive packet is sent to the
 * upstream DNS server and the poll() time out grows. Failing to send it means the network is gone
 * and the VPN reconnects (with a growing initial penalty). The lack of received packets is not a
 * failure: an idle tunnel does not receive anything.
 */
internal open class VpnWatchdog {
    private var initPenalty = INIT_PENALTY_START
    private var pollTimeout = POLL_TIMEOUT_START

    // Information about when packets were received.
    private var lastPacketSent: Long = 0
    private var lastPacketReceived: Long = 0

    private var enabled: Boolean = false
    private var checkAlivePacket: DatagramPacket? = null

    /**
     * Returns the current poll time out.
     */
    fun getPollTimeout(): Int = if (!enabled) -1 else pollTimeout

    /**
     * Sets the target address ping packets should be sent to.
     */
    fun setTarget(target: InetAddress) {
        checkAlivePacket = DatagramPacket(ByteArray(0), 0, 0 /* length */, target, 53)
    }

    /**
     * An initialization method. Sleeps the penalty and sends initial packet.
     *
     * @param enabled If the watchdog should be enabled.
     */
    fun initialize(enabled: Boolean) {
        Timber.d("initialize: Initializing watchdog")

        pollTimeout = POLL_TIMEOUT_START
        lastPacketSent = 0
        this.enabled = enabled

        if (!this.enabled) {
            Timber.d("initialize: Disabled.")
            return
        }

        if (initPenalty > 0) {
            Timber.d("init penalty: Sleeping for %dms…", initPenalty)
            try {
                Thread.sleep(initPenalty.toLong())
            } catch (_: InterruptedException) {
                Timber.d("Failed to wait the initial penalty.")
                Thread.currentThread().interrupt()
            }
        }
    }

    /**
     * Handles a timeout of poll()
     *
     * @throws VpnNetworkException When the watchdog timed out
     */
    @Throws(VpnNetworkException::class)
    fun handleTimeout() {
        if (!enabled) {
            return
        }
        // The check-alive packet response is never read and an idle tunnel receives nothing: a lack
        // of traffic is not a dead tunnel, it used to reconnect the VPN every few minutes while idle.
        // Only a network that cannot send the check-alive packet any more is considered as down.
        pollTimeout = min(pollTimeout * POLL_TIMEOUT_GROW, POLL_TIMEOUT_END)
        sendPacket()
    }

    /**
     * Handles an incoming packet on a device.
     *
     * @param packetData The data of the packet
     */
    fun handlePacket(packetData: ByteArray) {
        if (!enabled) {
            return
        }
        Timber.d("handlePacket: Received packet of length %s", packetData.size)
        lastPacketReceived = System.currentTimeMillis()
    }

    /**
     * Sends an empty check-alive packet to the configured target address.
     *
     * @throws VpnNetworkException If sending failed and we should restart
     */
    @Throws(VpnNetworkException::class)
    fun sendPacket() {
        val packet = checkAlivePacket
        if (!enabled || packet == null) {
            return
        }
        Timber.d("sendPacket: Sending packet, poll timeout is %d.", pollTimeout)

        try {
            newDatagramSocket().use { socket ->
                socket.send(packet)
                lastPacketSent = System.currentTimeMillis()
            }
        } catch (e: IOException) {
            initPenalty = min(initPenalty + INIT_PENALTY_INC, INIT_PENALTY_END)
            throw VpnNetworkException("Failed to send check-alive packet.", e)
        }
    }

    @Throws(SocketException::class)
    open fun newDatagramSocket(): DatagramSocket = DatagramSocket()

    companion object {
        // Polling is quadrupled on every success, and values range from 4s to 1h8m.
        private const val POLL_TIMEOUT_START = 1000
        private const val POLL_TIMEOUT_END = 4096000
        private const val POLL_TIMEOUT_GROW = 4

        // Reconnect penalty ranges from 0s to 5s, in increments of 200 ms.
        private const val INIT_PENALTY_START = 0
        private const val INIT_PENALTY_END = 5000
        private const val INIT_PENALTY_INC = 200
    }
}
