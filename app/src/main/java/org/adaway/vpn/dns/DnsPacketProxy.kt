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
 */
package org.adaway.vpn.dns

import android.content.Context
import android.net.ConnectivityManager
import android.net.VpnService
import android.system.OsConstants
import okhttp3.HttpUrl
import org.adaway.AdAwayApplication
import org.adaway.helper.PreferenceHelper
import org.adaway.model.vpn.VpnModel
import timber.log.Timber
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.util.Locale
import java.util.function.Consumer

/**
 * Handles DNS packets read from the VPN tunnel using the single-call Rust fast path
 * ([NativeDns.handlePacket]) for parsing, in-memory rule matching, and response packet building.
 */
class DnsPacketProxy(
    private val eventLoop: EventLoop,
    private val dnsServerMapper: DnsServerMapper
) {
    private var vpnModel: VpnModel? = null
    private var connectivityManager: ConnectivityManager? = null

    @Volatile
    private var dohClient: DohClient? = null

    fun initialize(context: Context) {
        val model = (context.applicationContext as AdAwayApplication).adBlockModel as VpnModel
        vpnModel = model
        model.ensureRulesLoaded()
        connectivityManager = context.getSystemService(ConnectivityManager::class.java)
        initializeDohClient(context)
    }

    private fun initializeDohClient(context: Context) {
        var dohUrl: HttpUrl? = null
        if ("doh" == PreferenceHelper.getVpnDnsMode(context)) {
            dohUrl = DohClient.parseUrl(PreferenceHelper.getVpnDohUrl(context))
            if (dohUrl == null) {
                Timber.w("Invalid DNS over HTTPS server URL, use network DNS servers instead.")
            }
        }
        val current = dohClient
        if (current != null && current.url == dohUrl) {
            current.resetConnections()
            return
        }
        if (current != null) {
            current.shutdown()
            dohClient = null
        }
        if (dohUrl != null) {
            Timber.i("Use DNS over HTTPS server %s.", dohUrl)
            val vpnService = context as? VpnService
            dohClient = DohClient(vpnService, dnsServerMapper, dohUrl)
        }
    }

    fun shutdown() {
        val doh = dohClient
        dohClient = null
        doh?.shutdown()
    }

    private fun writeAnswer(packet: ByteArray?) {
        if (packet != null) {
            eventLoop.queueDeviceWrite(packet)
        }
    }

    @Throws(IOException::class)
    fun handleDnsRequest(packetData: ByteArray) {
        val model = vpnModel
        val paused = model != null && (model.isPaused || model.isNetworkPaused)
        val decision = NativeDns.handlePacket(packetData, paused) ?: return

        val dnsAddressOptional = dnsServerMapper.getDnsServerFromFakeAddress(decision.destination)
        if (!dnsAddressOptional.isPresent) {
            Timber.w("Cannot find mapped DNS for %s.", decision.destination.hostAddress)
            return
        }
        val dnsAddress = dnsAddressOptional.get()

        if (decision.action == NativeDns.ACTION_EMPTY) {
            Timber.i("handleDnsRequest: Sending UDP packet without payload.")
            val outPacket = DatagramPacket(ByteArray(0), 0, dnsAddress, decision.destinationPort)
            eventLoop.forwardPacket(outPacket)
            return
        }

        val dnsQueryName = decision.name ?: return
        val lowerHost = dnsQueryName.lowercase(Locale.ENGLISH)
        val isBlocked = decision.action == NativeDns.ACTION_BLOCKED
        if (model != null) {
            val uid = findRequestOwner(decision)
            model.recordRequest(lowerHost, uid, isBlocked)
        }

        when (decision.action) {
            NativeDns.ACTION_BLOCKED -> {
                Timber.i("handleDnsRequest: DNS Name %s blocked!", dnsQueryName)
                writeAnswer(decision.responsePacket)
            }
            NativeDns.ACTION_REDIRECTED -> {
                Timber.i("handleDnsRequest: DNS Name %s redirected.", dnsQueryName)
                writeAnswer(decision.responsePacket)
            }
            NativeDns.ACTION_FORWARD -> {
                val payload = decision.payload ?: return
                val doh = dohClient
                if (doh != null) {
                    Timber.i("handleDnsRequest: DNS Name %s allowed, sending to %s.", dnsQueryName, doh.url)
                    doh.query(payload) { data -> writeAnswer(decision.wrap(data)) }
                    return
                }
                Timber.i("handleDnsRequest: DNS Name %s allowed, sending to %s.", dnsQueryName, dnsAddress)
                val outPacket = DatagramPacket(payload, 0, payload.size, dnsAddress, decision.destinationPort)
                eventLoop.forwardPacket(outPacket) { data -> writeAnswer(decision.wrap(data)) }
            }
        }
    }

    private fun findRequestOwner(decision: NativeDns.PacketDecision): Int {
        val manager = connectivityManager ?: return -1
        return try {
            manager.getConnectionOwnerUid(
                OsConstants.IPPROTO_UDP,
                InetSocketAddress(decision.source, decision.sourcePort),
                InetSocketAddress(decision.destination, decision.destinationPort)
            )
        } catch (e: RuntimeException) {
            Timber.d(e, "Failed to find the DNS request owner.")
            -1
        }
    }

    interface EventLoop {
        @Throws(IOException::class)
        fun forwardPacket(packet: DatagramPacket)

        @Throws(IOException::class)
        fun forwardPacket(packet: DatagramPacket, callback: Consumer<ByteArray>)

        fun addQuery(socket: DatagramSocket, callback: Consumer<ByteArray>)

        fun queueDeviceWrite(packet: ByteArray)
    }
}
