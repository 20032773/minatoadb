package org.adaway.vpn.dns

import android.content.Context
import android.content.Context.CONNECTIVITY_SERVICE
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET
import android.net.NetworkCapabilities.TRANSPORT_CELLULAR
import android.net.NetworkCapabilities.TRANSPORT_VPN
import android.net.NetworkCapabilities.TRANSPORT_WIFI
import android.net.VpnService
import org.adaway.helper.PreferenceHelper
import timber.log.Timber
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.util.Optional
import java.util.concurrent.CopyOnWriteArrayList

/**
 * This class is in charge of mapping DNS server addresses between network DNS and fake DNS.
 *
 * Fake DNS addresses are registered as VPN interface DNS to capture DNS traffic.
 * Each original DNS server is directly mapped to one fake address.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
open class DnsServerMapper {
    /**
     * The original DNS servers.
     * Read by the DNS over HTTPS client threads to bootstrap its server address.
     */
    private val dnsServers: MutableList<InetAddress> = CopyOnWriteArrayList()

    /**
     * The fingerprint of the upstream the tunnel was configured with, `null` if not configured.
     */
    @Volatile
    private var fingerprint: String? = null

    /**
     * Get the DNS servers used for allowed queries.
     *
     * @return A copy of the DNS server addresses.
     */
    val upstreamDnsServers: List<InetAddress>
        get() = ArrayList(dnsServers)

    /**
     * Configure the VPN.
     *
     * Add interface address per IP family and fake DNS server per system DNS server.
     *
     * @param context The application context.
     * @param builder The builder of the VPN to configure.
     */
    fun configureVpn(context: Context, builder: VpnService.Builder) {
        val upstream = selectUpstream(context)
        val servers = upstream.servers
        // Configure tunnel network address
        val ipv4Subnet = addIpv4Address(builder)
        val hasIpv6Server = servers.any { it is Inet6Address }
        val ipv6Subnet = if (hasIpv6Server) addIpv6Address(builder) else null
        // Configure DNS mapping
        dnsServers.clear()
        for (dnsServer in servers) {
            val subnetForDnsServer = if (dnsServer is Inet4Address) ipv4Subnet else ipv6Subnet
            if (subnetForDnsServer == null) {
                continue
            }
            dnsServers.add(dnsServer)
            val serverIndex = dnsServers.size
            val dnsAddressAlias = subnetForDnsServer.getAddress(serverIndex)
            Timber.i("Mapping DNS server %s as %s.", dnsServer, dnsAddressAlias)
            builder.addDnsServer(dnsAddressAlias)
            if (dnsServer is Inet4Address) {
                builder.addRoute(dnsAddressAlias, 32)
            }
        }
        fingerprint = upstream.getFingerprint()
    }

    /**
     * Get the upstream the VPN was configured with.
     *
     * @return The upstream fingerprint (see [Upstream.getFingerprint]), `null` if not configured.
     */
    fun getFingerprint(): String? = fingerprint

    /**
     * Forget the configured upstream (the tunnel is down).
     */
    fun reset() {
        fingerprint = null
    }

    fun getDefaultDnsServerAddress(): InetAddress {
        if (dnsServers.isEmpty()) {
            return requireNotNull(NativeDns.parseInetAddress(FALLBACK_DNS_SERVER_IPV4))
        }
        // Return last DNS server added
        return dnsServers[dnsServers.size - 1]
    }

    /**
     * Get the original DNS server address from fake DNS server address.
     *
     * @param fakeDnsAddress The fake DNS address to get the original DNS server address.
     * @return The original DNS server address, wrapped into an [Optional] or [Optional.empty] if it does not exist.
     */
    open fun getDnsServerFromFakeAddress(fakeDnsAddress: InetAddress): Optional<InetAddress> {
        val address = fakeDnsAddress.address
        val index = address[address.size - 1].toInt() - 2
        if (index < 0 || index >= dnsServers.size) {
            return Optional.empty()
        }
        val dnsAddress = dnsServers[index]
        Timber.d(
            "handleDnsRequest: Incoming packet to %s AKA %d AKA %s",
            fakeDnsAddress.hostAddress,
            index,
            dnsAddress.hostAddress
        )
        return Optional.of(dnsAddress)
    }

    /**
     * Add IPv4 network address to the VPN.
     *
     * @param builder The builder of the VPN to configure.
     * @return The IPv4 subnet of the VPN network.
     */
    private fun addIpv4Address(builder: VpnService.Builder): Subnet {
        for (addressBlock in TEST_NET_ADDRESS_BLOCKS) {
            try {
                val subnet = Subnet.parse(addressBlock)
                val address = subnet.getAddress(0)
                builder.addAddress(address, subnet.prefixLength)
                Timber.d("Set %s as IPv4 network address to tunnel interface.", address)
                return subnet
            } catch (e: IllegalArgumentException) {
                Timber.w(e, "Failed to add %s network address to tunnel interface.", addressBlock)
            }
        }
        throw IllegalStateException("Failed to add any IPv4 address for TEST-NET to tunnel interface.")
    }

    /**
     * Add IPv6 network address to the VPN.
     *
     * @param builder The builder of the VPN to configure.
     * @return The IPv6 subnet of the VPN network.
     */
    private fun addIpv6Address(builder: VpnService.Builder): Subnet {
        val subnet = Subnet.parse(IPV6_ADDRESS_PREFIX_RESERVED_FOR_DOCUMENTATION)
        builder.addAddress(subnet.address, IPV6_PREFIX_LENGTH)
        Timber.d("Set %s as IPv6 network address to tunnel interface.", subnet.address)
        return subnet
    }

    /**
     * The upstream DNS servers of the tunnel.
     */
    class Upstream internal constructor(
        /**
         * The network the device uses, `null` if none.
         */
        @JvmField val network: Network?,
        /**
         * The DNS servers to forward the queries to.
         */
        @JvmField val servers: List<InetAddress>,
        /**
         * Whether the servers are the public fallback, as the network has none.
         */
        @JvmField val fallback: Boolean
    ) {
        /**
         * Get a fingerprint of this upstream: the tunnel needs to be rebuilt when it changes.
         *
         * @return The network and DNS servers fingerprint.
         */
        fun getFingerprint(): String =
            (network?.toString() ?: "none") + "|" + servers.joinToString(",") { it.hostAddress ?: "" }
    }

    companion object {
        /**
         * The TEST NET addresses blocks, defined in RFC5735.
         */
        private val TEST_NET_ADDRESS_BLOCKS = arrayOf(
            "192.0.2.0/24", // TEST-NET-1
            "198.51.100.0/24", // TEST-NET-2
            "203.0.113.0/24" // TEST-NET-3
        )

        /**
         * This IPv6 address prefix for documentation, defined in RFC3849.
         */
        private const val IPV6_ADDRESS_PREFIX_RESERVED_FOR_DOCUMENTATION = "2001:db8::/32"

        /**
         * VPN network IPv6 interface prefix length.
         */
        private const val IPV6_PREFIX_LENGTH = 120

        /**
         * The public DNS servers to use if the network does not have any.
         */
        private const val FALLBACK_DNS_SERVER_IPV4 = "1.1.1.1"
        private const val FALLBACK_DNS_SERVER_IPV6 = "2606:4700:4700::1111"

        private val DNS_SPLIT_REGEX = Regex("[,;\\s\\uFF0C\\u3001\\uFF1B\\u3000]+")

        /**
         * Parse a custom DNS server list.
         *
         * @param servers The DNS server IP addresses, separated by commas, semicolons or whitespaces
         *                (full width CJK punctuation included, as typed by CJK input methods).
         * @return The DNS server addresses.
         * @throws IllegalArgumentException If an item is not an IP address (the message is the item).
         */
        @JvmStatic
        fun parseDnsServers(servers: String?): List<InetAddress> {
            val addresses = ArrayList<InetAddress>()
            if (servers == null) {
                return addresses
            }
            for (server in servers.split(DNS_SPLIT_REGEX)) {
                if (server.isEmpty()) {
                    continue
                }
                val parsed = NativeDns.parseInetAddress(server)
                    ?: throw IllegalArgumentException(server)
                addresses.add(parsed)
            }
            return addresses
        }

        /**
         * Select the upstream DNS servers to use for the tunnel: the custom ones if enabled, the ones
         * of the network the device uses otherwise, or a public resolver of a reachable IP family if
         * the network does not have any yet (right after a network switch).
         *
         * @param context The application context.
         * @return The upstream DNS servers.
         */
        @JvmStatic
        fun selectUpstream(context: Context): Upstream {
            val connectivityManager = context.getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = findUnderlyingNetwork(connectivityManager)
            var servers = getCustomDnsServers(context)
            if (servers.isEmpty() && network != null) {
                val linkProperties = connectivityManager.getLinkProperties(network)
                if (linkProperties != null) {
                    servers = linkProperties.dnsServers
                }
            }
            // Only keep IPv6 servers if IPv6 is enabled (or if it is the only server)
            val ipv6Allowed = PreferenceHelper.getEnableIpv6(context) || servers.size == 1
            val effective = ArrayList<InetAddress>()
            for (server in servers) {
                if (server is Inet4Address || ipv6Allowed) {
                    effective.add(server)
                }
            }
            var fallback = false
            if (effective.isEmpty()) {
                // Never establish the tunnel without a DNS server: the queries would not go through it
                effective.add(getFallbackDnsServer(connectivityManager))
                fallback = true
                Timber.i("No DNS server found, using %s until the network has one.", effective[0])
            }
            return Upstream(network, effective, fallback)
        }

        /**
         * Get a public DNS server from an IP family a network can reach: on an IPv6 only cellular
         * network, an IPv4 resolver cannot be reached at all.
         */
        // getAllNetworks() is deprecated without a direct replacement (it would need a network callback
        // tracking every network): it still works and lists the networks to get the addresses from
        @Suppress("DEPRECATION")
        private fun getFallbackDnsServer(connectivityManager: ConnectivityManager): InetAddress {
            var hasIpv4 = false
            var hasIpv6 = false
            for (network in connectivityManager.allNetworks) {
                if (!isNotVpnNetwork(connectivityManager, network)) {
                    continue
                }
                val linkProperties = connectivityManager.getLinkProperties(network) ?: continue
                for (linkAddress in linkProperties.linkAddresses) {
                    val address = linkAddress.address
                    if (address.isLoopbackAddress || address.isLinkLocalAddress) {
                        continue
                    }
                    if (address is Inet4Address) {
                        hasIpv4 = true
                    } else {
                        hasIpv6 = true
                    }
                }
            }
            val fallback = if (!hasIpv4 && hasIpv6) FALLBACK_DNS_SERVER_IPV6 else FALLBACK_DNS_SERVER_IPV4
            return requireNotNull(NativeDns.parseInetAddress(fallback))
        }

        /**
         * Get the user defined DNS server addresses, if custom DNS mode is enabled.
         *
         * @param context The application context.
         * @return The custom DNS server addresses, an empty collection if not enabled or invalid.
         */
        private fun getCustomDnsServers(context: Context): List<InetAddress> {
            if ("custom" != PreferenceHelper.getVpnDnsMode(context)) {
                return emptyList()
            }
            return try {
                val servers = parseDnsServers(PreferenceHelper.getVpnCustomDnsServers(context))
                Timber.d("Use custom DNS servers %s.", servers)
                servers
            } catch (e: IllegalArgumentException) {
                Timber.w("Invalid custom DNS server %s, use network DNS servers instead.", e.message)
                emptyList()
            }
        }

        /**
         * Find the network the device uses, under the VPN.
         *
         * @param connectivityManager The connectivity manager.
         * @return The network the device uses, `null` if no network.
         */
        private fun findUnderlyingNetwork(connectivityManager: ConnectivityManager): Network? {
            dumpNetworkInfo(connectivityManager)
            val activeNetwork = connectivityManager.activeNetwork
            return when {
                activeNetwork == null -> getAnyNonVpnNetwork(connectivityManager)
                isNotVpnNetwork(connectivityManager, activeNetwork) -> {
                    Timber.d("Use active network %s", activeNetwork)
                    activeNetwork
                }
                else -> getNonVpnNetworkWithMatchingTransportType(connectivityManager, activeNetwork)
            }
        }

        /**
         * Dump all network properties to logs.
         *
         * @param connectivityManager The connectivity manager.
         */
        // getAllNetworks() is deprecated without a direct replacement (it would need a network callback
        // tracking every network): it still works and lists the networks to get DNS servers from
        @Suppress("DEPRECATION")
        private fun dumpNetworkInfo(connectivityManager: ConnectivityManager) {
            val activeNetwork = connectivityManager.activeNetwork
            Timber.d("Dumping network and dns configuration:")
            for (network in connectivityManager.allNetworks) {
                val networkCapabilities = connectivityManager.getNetworkCapabilities(network)
                val cellular = networkCapabilities != null && networkCapabilities.hasTransport(TRANSPORT_CELLULAR)
                val wifi = networkCapabilities != null && networkCapabilities.hasTransport(TRANSPORT_WIFI)
                val vpn = networkCapabilities != null && networkCapabilities.hasTransport(TRANSPORT_VPN)
                val linkProperties = connectivityManager.getLinkProperties(network)
                val dnsList = linkProperties?.dnsServers?.joinToString(", ") { it.toString() } ?: "none"
                Timber.d(
                    "Network %s %s: %s%s%s with dns %s",
                    network,
                    if (network == activeNetwork) "[default]" else "[other]",
                    if (cellular) "cellular" else "",
                    if (wifi) "WiFi" else "",
                    if (vpn) " VPN" else "",
                    dnsList
                )
            }
        }

        /**
         * Get any network without VPN capability, preferring one with DNS servers.
         *
         * @param connectivityManager The connectivity manager.
         * @return The network, `null` if none.
         */
        // getAllNetworks() is deprecated without a direct replacement (it would need a network callback
        // tracking every network): it still works and lists the networks to get DNS servers from
        @Suppress("DEPRECATION")
        private fun getAnyNonVpnNetwork(connectivityManager: ConnectivityManager): Network? {
            var candidate: Network? = null
            for (network in connectivityManager.allNetworks) {
                if (isNotVpnNetwork(connectivityManager, network)) {
                    if (hasDnsServers(connectivityManager, network)) {
                        Timber.d("Use non VPN network %s", network)
                        return network
                    }
                    if (candidate == null) {
                        candidate = network
                    }
                }
            }
            return candidate
        }

        /**
         * Get a network with the same transport type as the active network except VPN, preferring one
         * with DNS servers.
         *
         * @param connectivityManager The connectivity manager.
         * @param activeNetwork       The active network to filter similar transport type.
         * @return The network, `null` if none.
         */
        // getAllNetworks() is deprecated without a direct replacement (it would need a network callback
        // tracking every network): it still works and lists the networks to get DNS servers from
        @Suppress("DEPRECATION")
        private fun getNonVpnNetworkWithMatchingTransportType(
            connectivityManager: ConnectivityManager,
            activeNetwork: Network
        ): Network? {
            // Get active network transport
            val activeNetworkCapabilities = connectivityManager.getNetworkCapabilities(activeNetwork)
                ?: return getAnyNonVpnNetwork(connectivityManager)
            val activeNetworkTransport = when {
                activeNetworkCapabilities.hasTransport(TRANSPORT_CELLULAR) -> TRANSPORT_CELLULAR
                activeNetworkCapabilities.hasTransport(TRANSPORT_WIFI) -> TRANSPORT_WIFI
                else -> -1
            }
            // Check all network to find one without VPN and matching transport
            var candidate: Network? = null
            for (network in connectivityManager.allNetworks) {
                val networkCapabilities = connectivityManager.getNetworkCapabilities(network) ?: continue
                // Never use a network without internet access (e.g. the IMS-only cellular network for calls)
                if (networkCapabilities.hasTransport(activeNetworkTransport) &&
                    !networkCapabilities.hasTransport(TRANSPORT_VPN) &&
                    networkCapabilities.hasCapability(NET_CAPABILITY_INTERNET)
                ) {
                    if (hasDnsServers(connectivityManager, network)) {
                        Timber.d("Use non VPN matching type network %s", network)
                        return network
                    }
                    if (candidate == null) {
                        candidate = network
                    }
                }
            }
            return candidate ?: getAnyNonVpnNetwork(connectivityManager)
        }

        private fun hasDnsServers(connectivityManager: ConnectivityManager, network: Network): Boolean {
            val linkProperties = connectivityManager.getLinkProperties(network)
            return linkProperties != null && linkProperties.dnsServers.isNotEmpty()
        }

        /**
         * Check a network does not have VPN transport and provides internet access.
         * Networks without internet access, like the IMS-only cellular network used for calls, have
         * DNS servers that are not reachable for regular queries.
         *
         * @param connectivityManager The connectivity manager.
         * @param network             The network to check.
         * @return `true` if a network is not a VPN and has internet, `false` otherwise.
         */
        @JvmStatic
        internal fun isNotVpnNetwork(connectivityManager: ConnectivityManager, network: Network?): Boolean {
            if (network == null) {
                return false
            }
            val networkCapabilities = connectivityManager.getNetworkCapabilities(network)
            return networkCapabilities != null &&
                !networkCapabilities.hasTransport(TRANSPORT_VPN) &&
                networkCapabilities.hasCapability(NET_CAPABILITY_INTERNET)
        }
    }
}
