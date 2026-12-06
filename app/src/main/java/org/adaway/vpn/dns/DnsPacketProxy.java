/*
 * Derived from dns66:
 * Copyright (C) 2016-2019 Julian Andres Klode <jak@jak-linux.org>
 *
 * Derived from AdBuster:
 * Copyright (C) 2016 Daniel Brodie <dbrodie@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, version 3.
 *
 * Contributions shall also be provided under any later versions of the
 * GPL.
 */
package org.adaway.vpn.dns;

import android.content.Context;

import org.adaway.AdAwayApplication;
import org.adaway.helper.PreferenceHelper;
import org.adaway.db.entity.HostEntry;
import org.adaway.db.entity.ListType;
import org.adaway.model.vpn.VpnModel;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Consumer;

import okhttp3.HttpUrl;
import timber.log.Timber;

/**
 * Creates and parses packets, and sends packets to a remote socket or the device using VpnWorker.
 */
public class DnsPacketProxy {
    private final EventLoop eventLoop;
    private final DnsServerMapper dnsServerMapper;
    private VpnModel vpnModel;
    /**
     * The connectivity manager to find the applications making the requests, {@code null} if not available.
     */
    private android.net.ConnectivityManager connectivityManager;
    /**
     * The DNS over HTTPS client, {@code null} if DNS over HTTPS is not enabled.
     */
    private volatile DohClient dohClient;

    public DnsPacketProxy(EventLoop eventLoop, DnsServerMapper dnsServerMapper) {
        this.eventLoop = eventLoop;
        this.dnsServerMapper = dnsServerMapper;
    }

    /**
     * Initializes the rules database and the list of upstream servers.
     *
     * @param context The context we are operating in (for the database).
     */
    public void initialize(Context context) {
        this.vpnModel = (VpnModel) ((AdAwayApplication) context.getApplicationContext()).getAdBlockModel();
        this.connectivityManager = context.getSystemService(android.net.ConnectivityManager.class);
        initializeDohClient(context);
    }

    private void initializeDohClient(Context context) {
        HttpUrl dohUrl = null;
        if ("doh".equals(PreferenceHelper.getVpnDnsMode(context))) {
            dohUrl = DohClient.parseUrl(PreferenceHelper.getVpnDohUrl(context));
            if (dohUrl == null) {
                Timber.w("Invalid DNS over HTTPS server URL, use network DNS servers instead.");
            }
        }
        if (this.dohClient != null && this.dohClient.getUrl().equals(dohUrl)) {
            // The network may have changed: drop connections and addresses from the previous one
            this.dohClient.resetConnections();
            return;
        }
        if (this.dohClient != null) {
            this.dohClient.shutdown();
            this.dohClient = null;
        }
        if (dohUrl != null) {
            Timber.i("Use DNS over HTTPS server %s.", dohUrl);
            android.net.VpnService vpnService = context instanceof android.net.VpnService ?
                    (android.net.VpnService) context : null;
            this.dohClient = new DohClient(vpnService, this.dnsServerMapper, dohUrl);
        }
    }

    /**
     * Release the proxy resources.
     */
    public void shutdown() {
        DohClient doh = this.dohClient;
        this.dohClient = null;
        if (doh != null) {
            doh.shutdown();
        }
    }

    /**
     * Write an answer packet to the tunnel.
     *
     * @param packet The answer packet, {@code null} if it could not be built (nothing is written).
     */
    private void writeAnswer(byte[] packet) {
        if (packet != null) {
            this.eventLoop.queueDeviceWrite(packet);
        }
    }

    /**
     * Handles a DNS request, by either blocking it or forwarding it to the remote location.
     * <p>
     * The packet is read by the Rust library: anything that is not a UDP packet with a DNS query
     * (any application can write anything into the tunnel) is discarded.
     *
     * @param packetData The packet data to read
     * @throws IOException If some network error occurred
     */
    public void handleDnsRequest(byte[] packetData) throws IOException {
        NativeDns.Query query = NativeDns.read(packetData);
        if (query == null) {
            return;
        }
        Optional<InetAddress> dnsAddressOptional = this.dnsServerMapper.getDnsServerFromFakeAddress(query.destination);
        if (!dnsAddressOptional.isPresent()) {
            Timber.w("Cannot find mapped DNS for %s.", query.destination.getHostAddress());
            return;
        }
        InetAddress dnsAddress = dnsAddressOptional.get();

        if (query.payload == null || query.name == null) {
            Timber.i("handleDnsRequest: Sending UDP packet without payload.");
            // Let's be nice to Firefox. Firefox uses an empty UDP packet to
            // the gateway to reduce the RTT. For further details, please see
            // https://bugzilla.mozilla.org/show_bug.cgi?id=888268
            DatagramPacket outPacket = new DatagramPacket(new byte[0], 0, dnsAddress, query.destinationPort);
            this.eventLoop.forwardPacket(outPacket);
            return;
        }

        String dnsQueryName = query.name;
        HostEntry entry = getHostEntry(dnsQueryName);
        if (this.vpnModel != null) {
            int uid = findRequestOwner(query);
            this.vpnModel.recordRequest(entry.getHost(), uid, entry.getType() == ListType.BLOCKED);
        }
        switch (entry.getType()) {
            case BLOCKED:
                Timber.i("handleDnsRequest: DNS Name %s blocked!", dnsQueryName);
                writeAnswer(query.blocked());
                break;
            case ALLOWED:
                byte[] payload = query.payload;
                DohClient doh = this.dohClient;
                if (doh != null) {
                    Timber.i("handleDnsRequest: DNS Name %s allowed, sending to %s.", dnsQueryName, doh.getUrl());
                    DatagramSocket replySocket = new DatagramSocket(0, InetAddress.getLoopbackAddress());
                    this.eventLoop.addQuery(replySocket, data -> writeAnswer(query.wrap(data)));
                    doh.query(payload, replySocket);
                    break;
                }
                Timber.i("handleDnsRequest: DNS Name %s allowed, sending to %s.", dnsQueryName, dnsAddress);
                DatagramPacket outPacket = new DatagramPacket(payload, 0, payload.length, dnsAddress, query.destinationPort);
                this.eventLoop.forwardPacket(outPacket, data -> writeAnswer(query.wrap(data)));
                break;
            case REDIRECTED:
                Timber.i("handleDnsRequest: DNS Name %s redirected to %s.", dnsQueryName, entry.getRedirection());
                byte[] answer;
                try {
                    answer = query.redirected(InetAddress.getByName(entry.getRedirection()));
                } catch (UnknownHostException e) {
                    Timber.w(e, "Failed to get inet address for host %s.", dnsQueryName);
                    answer = query.blocked();
                }
                writeAnswer(answer);
                break;
        }
    }

    /**
     * Find the application which sent a DNS request (the system resolver sends the requests from
     * sockets owned by the requesting application).
     *
     * @return The user ID of the application, {@code -1} if unknown.
     */
    private int findRequestOwner(NativeDns.Query query) {
        android.net.ConnectivityManager manager = this.connectivityManager;
        if (manager == null) {
            return -1;
        }
        try {
            return manager.getConnectionOwnerUid(
                    android.system.OsConstants.IPPROTO_UDP,
                    new java.net.InetSocketAddress(query.source, query.sourcePort),
                    new java.net.InetSocketAddress(query.destination, query.destinationPort)
            );
        } catch (RuntimeException e) {
            // Not the active VPN any more, or the socket is already closed
            Timber.d(e, "Failed to find the DNS request owner.");
            return -1;
        }
    }

    private HostEntry getHostEntry(String dnsQueryName) {
        String hostname = dnsQueryName.toLowerCase(Locale.ENGLISH);
        HostEntry entry = null;
        if (this.vpnModel != null) {
            entry = this.vpnModel.getEntry(hostname);
        }
        if (entry == null) {
            entry = new HostEntry();
            entry.setHost(hostname);
            entry.setType(ListType.ALLOWED);
        }
        return entry;
    }

    /**
     * Interface abstracting away VpnWorker.
     */
    public interface EventLoop {
        /**
         * Forward a packet to the VPN underlying network.
         *
         * @param packet The packet to forward.
         * @throws IOException If the packet could not be forwarded.
         */
        void forwardPacket(DatagramPacket packet) throws IOException;

        /**
         * Forward a packet to the VPN underlying network.
         *
         * @param packet   The packet to forward.
         * @param callback The callback to call with the packet response data.
         * @throws IOException If the packet could not be forwarded.
         */
        void forwardPacket(DatagramPacket packet, Consumer<byte[]> callback) throws IOException;

        /**
         * Wait for a response on a socket, the same way as forwarded packets.
         *
         * @param socket   The socket to wait for a response on.
         * @param callback The callback to call with the response data.
         */
        void addQuery(DatagramSocket socket, Consumer<byte[]> callback);

        /**
         * Write an IP packet to the local TUN device
         *
         * @param packet The packet to write (a response to a DNS request)
         */
        void queueDeviceWrite(byte[] packet);
    }
}
