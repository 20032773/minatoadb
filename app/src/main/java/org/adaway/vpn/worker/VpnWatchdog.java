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
package org.adaway.vpn.worker;

import androidx.annotation.NonNull;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketException;

import timber.log.Timber;

/**
 * Ensures that the connection is alive and sets various timeouts and delays in response.
 * <p>
 * When poll() times out while DNS queries are pending, a check-alive packet is sent to the
 * upstream DNS server and the poll() time out grows. Failing to send it means the network is gone
 * and the VPN reconnects (with a growing initial penalty). The lack of received packets is not a
 * failure: an idle tunnel does not receive anything.
 */
class VpnWatchdog {
    // Polling is quadrupled on every success, and values range from 4s to 1h8m.
    private static final int POLL_TIMEOUT_START = 1000;
    private static final int POLL_TIMEOUT_END = 4096000;
    private static final int POLL_TIMEOUT_GROW = 4;

    // Reconnect penalty ranges from 0s to 5s, in increments of 200 ms.
    private static final int INIT_PENALTY_START = 0;
    private static final int INIT_PENALTY_END = 5000;
    private static final int INIT_PENALTY_INC = 200;

    private int initPenalty = INIT_PENALTY_START;
    private int pollTimeout = POLL_TIMEOUT_START;

    // Information about when packets where received.
    private long lastPacketSent;
    private long lastPacketReceived;

    private boolean enabled;
    private DatagramPacket checkAlivePacket;

    VpnWatchdog() {
        // Set default timestamps
        this.lastPacketSent = 0;
        this.lastPacketReceived = 0;
        // Set disable by default
        this.enabled = false;
    }


    /**
     * Returns the current poll time out.
     */
    int getPollTimeout() {
        if (!this.enabled) {
            return -1;
        }
        return this.pollTimeout;
    }

    /**
     * Sets the target address ping packets should be sent to.
     */
    void setTarget(InetAddress target) {
        this.checkAlivePacket = new DatagramPacket(new byte[0], 0, 0 /* length */, target, 53);
    }

    /**
     * An initialization method. Sleeps the penalty and sends initial packet.
     *
     * @param enabled If the watchdog should be enabled.
     */
    void initialize(boolean enabled) {
        Timber.d("initialize: Initializing watchdog");

        this.pollTimeout = POLL_TIMEOUT_START;
        this.lastPacketSent = 0;
        this.enabled = enabled;

        if (!this.enabled) {
            Timber.d("initialize: Disabled.");
            return;
        }

        if (this.initPenalty > 0) {
            Timber.d("init penalty: Sleeping for %dms…", this.initPenalty);
            try {
                Thread.sleep(this.initPenalty);
            } catch (InterruptedException exception) {
                Timber.d("Failed to wait the initial penalty.");
                Thread.currentThread().interrupt();
            }
        }
    }

    /**
     * Handles a timeout of poll()
     *
     * @throws VpnNetworkException When the watchdog timed out
     */
    void handleTimeout() throws VpnNetworkException {
        if (!this.enabled) {
            return;
        }
        // The check-alive packet response is never read and an idle tunnel receives nothing: a lack
        // of traffic is not a dead tunnel, it used to reconnect the VPN every few minutes while idle.
        // Only a network that cannot send the check-alive packet any more is considered as down.
        this.pollTimeout *= POLL_TIMEOUT_GROW;
        if (this.pollTimeout > POLL_TIMEOUT_END) {
            this.pollTimeout = POLL_TIMEOUT_END;
        }

        sendPacket();
    }

    /**
     * Handles an incoming packet on a device.
     *
     * @param packetData The data of the packet
     */
    void handlePacket(byte[] packetData) {
        if (!this.enabled) {
            return;
        }
        Timber.d("handlePacket: Received packet of length %s", packetData.length);
        this.lastPacketReceived = System.currentTimeMillis();
    }

    /**
     * Sends an empty check-alive packet to the configured target address.
     *
     * @throws VpnNetworkException If sending failed and we should restart
     */
    void sendPacket() throws VpnNetworkException {
        if (!this.enabled || this.checkAlivePacket == null) {
            return;
        }
        Timber.d("sendPacket: Sending packet, poll timeout is %d.", this.pollTimeout);

        try (DatagramSocket socket = newDatagramSocket()) {
            socket.send(this.checkAlivePacket);
            this.lastPacketSent = System.currentTimeMillis();
        } catch (IOException e) {
            this.initPenalty = Math.min(this.initPenalty + INIT_PENALTY_INC, INIT_PENALTY_END);
            throw new VpnNetworkException("Failed to send check-alive packet.", e);
        }
    }

    @NonNull
    DatagramSocket newDatagramSocket() throws SocketException {
        return new DatagramSocket();
    }
}
