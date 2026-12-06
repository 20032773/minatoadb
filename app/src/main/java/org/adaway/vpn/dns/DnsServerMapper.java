package org.adaway.vpn.dns;

import static android.content.Context.CONNECTIVITY_SERVICE;
import static android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET;
import static android.net.NetworkCapabilities.TRANSPORT_CELLULAR;
import static android.net.NetworkCapabilities.TRANSPORT_VPN;
import static android.net.NetworkCapabilities.TRANSPORT_WIFI;
import static java.util.Collections.emptyList;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.VpnService;

import androidx.annotation.Nullable;

import com.google.common.net.InetAddresses;

import org.adaway.helper.PreferenceHelper;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;

import timber.log.Timber;

/**
 * This class is in charge of mapping DNS server addresses between network DNS and fake DNS.
 * <p>
 * Fake DNS addresses are registered as VPN interface DNS to capture DNS traffic.
 * Each original DNS server is directly mapped to one fake address.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
public class DnsServerMapper {
    /**
     * The TEST NET addresses blocks, defined in RFC5735.
     */
    private static final String[] TEST_NET_ADDRESS_BLOCKS = {
            "192.0.2.0/24", // TEST-NET-1
            "198.51.100.0/24", // TEST-NET-2
            "203.0.113.0/24" // TEST-NET-3
    };
    /**
     * This IPv6 address prefix for documentation, defined in RFC3849.
     */
    private static final String IPV6_ADDRESS_PREFIX_RESERVED_FOR_DOCUMENTATION = "2001:db8::/32";
    /**
     * VPN network IPv6 interface prefix length.
     */
    private static final int IPV6_PREFIX_LENGTH = 120;
    /**
     * The public DNS servers to use if the network does not have any.
     */
    private static final String FALLBACK_DNS_SERVER_IPV4 = "1.1.1.1";
    private static final String FALLBACK_DNS_SERVER_IPV6 = "2606:4700:4700::1111";
    /**
     * The original DNS servers.
     */
    private final List<InetAddress> dnsServers;
    /**
     * The fingerprint of the upstream the tunnel was configured with, {@code null} if not configured.
     */
    private volatile String fingerprint;

    /**
     * Constructor.
     */
    public DnsServerMapper() {
        // Read by the DNS over HTTPS client threads to bootstrap its server address
        this.dnsServers = new CopyOnWriteArrayList<>();
    }

    /**
     * Parse a custom DNS server list.
     *
     * @param servers The DNS server IP addresses, separated by commas, semicolons or whitespaces
     *                (full width CJK punctuation included, as typed by CJK input methods).
     * @return The DNS server addresses.
     * @throws IllegalArgumentException If an item is not an IP address (the message is the item).
     */
    public static List<InetAddress> parseDnsServers(String servers) {
        List<InetAddress> addresses = new ArrayList<>();
        if (servers == null) {
            return addresses;
        }
        for (String server : servers.split("[,;\\s\\uFF0C\\u3001\\uFF1B\\u3000]+")) {
            if (server.isEmpty()) {
                continue;
            }
            if (!InetAddresses.isInetAddress(server)) {
                throw new IllegalArgumentException(server);
            }
            addresses.add(InetAddresses.forString(server));
        }
        return addresses;
    }

    /**
     * Get the DNS servers used for allowed queries.
     *
     * @return A copy of the DNS server addresses.
     */
    public List<InetAddress> getUpstreamDnsServers() {
        return new ArrayList<>(this.dnsServers);
    }

    /**
     * Configure the VPN.
     * <p>
     * Add interface address per IP family and fake DNS server per system DNS server.
     *
     * @param context The application context.
     * @param builder The builder of the VPN to configure.
     */
    public void configureVpn(Context context, VpnService.Builder builder) {
        Upstream upstream = selectUpstream(context);
        List<InetAddress> dnsServers = upstream.servers;
        // Configure tunnel network address
        Subnet ipv4Subnet = addIpv4Address(builder);
        boolean hasIpv6Server = dnsServers.stream().anyMatch(server -> server instanceof Inet6Address);
        Subnet ipv6Subnet = hasIpv6Server ? addIpv6Address(builder) : null;
        // Configure DNS mapping
        this.dnsServers.clear();
        for (InetAddress dnsServer : dnsServers) {
            Subnet subnetForDnsServer = dnsServer instanceof Inet4Address ? ipv4Subnet : ipv6Subnet;
            if (subnetForDnsServer == null) {
                continue;
            }
            this.dnsServers.add(dnsServer);
            int serverIndex = this.dnsServers.size();
            InetAddress dnsAddressAlias = subnetForDnsServer.getAddress(serverIndex);
            Timber.i("Mapping DNS server %s as %s.", dnsServer, dnsAddressAlias);
            builder.addDnsServer(dnsAddressAlias);
            if (dnsServer instanceof Inet4Address) {
                builder.addRoute(dnsAddressAlias, 32);
            }
        }
        this.fingerprint = upstream.getFingerprint();
    }

    /**
     * Get the upstream the VPN was configured with.
     *
     * @return The upstream fingerprint (see {@link Upstream#getFingerprint()}), {@code null} if not configured.
     */
    @Nullable
    public String getFingerprint() {
        return this.fingerprint;
    }

    /**
     * Forget the configured upstream (the tunnel is down).
     */
    public void reset() {
        this.fingerprint = null;
    }

    /**
     * Select the upstream DNS servers to use for the tunnel: the custom ones if enabled, the ones
     * of the network the device uses otherwise, or a public resolver of a reachable IP family if
     * the network does not have any yet (right after a network switch).
     *
     * @param context The application context.
     * @return The upstream DNS servers.
     */
    public static Upstream selectUpstream(Context context) {
        ConnectivityManager connectivityManager = (ConnectivityManager) context.getSystemService(CONNECTIVITY_SERVICE);
        Network network = findUnderlyingNetwork(connectivityManager);
        List<InetAddress> servers = getCustomDnsServers(context);
        if (servers.isEmpty() && network != null) {
            LinkProperties linkProperties = connectivityManager.getLinkProperties(network);
            if (linkProperties != null) {
                servers = linkProperties.getDnsServers();
            }
        }
        // Only keep IPv6 servers if IPv6 is enabled (or if it is the only server)
        boolean ipv6Allowed = PreferenceHelper.getEnableIpv6(context) || servers.size() == 1;
        List<InetAddress> effective = new ArrayList<>();
        for (InetAddress server : servers) {
            if (server instanceof Inet4Address || ipv6Allowed) {
                effective.add(server);
            }
        }
        boolean fallback = false;
        if (effective.isEmpty()) {
            // Never establish the tunnel without a DNS server: the queries would not go through it
            effective.add(getFallbackDnsServer(connectivityManager));
            fallback = true;
            Timber.i("No DNS server found, using %s until the network has one.", effective.get(0));
        }
        return new Upstream(network, effective, fallback);
    }

    /**
     * Get a public DNS server from an IP family a network can reach: on an IPv6 only cellular
     * network, an IPv4 resolver cannot be reached at all.
     */
    // getAllNetworks() is deprecated without a direct replacement (it would need a network callback
    // tracking every network): it still works and lists the networks to get the addresses from
    @SuppressWarnings("deprecation")
    private static InetAddress getFallbackDnsServer(ConnectivityManager connectivityManager) {
        boolean hasIpv4 = false;
        boolean hasIpv6 = false;
        for (Network network : connectivityManager.getAllNetworks()) {
            if (!isNotVpnNetwork(connectivityManager, network)) {
                continue;
            }
            LinkProperties linkProperties = connectivityManager.getLinkProperties(network);
            if (linkProperties == null) {
                continue;
            }
            for (LinkAddress linkAddress : linkProperties.getLinkAddresses()) {
                InetAddress address = linkAddress.getAddress();
                if (address.isLoopbackAddress() || address.isLinkLocalAddress()) {
                    continue;
                }
                if (address instanceof Inet4Address) {
                    hasIpv4 = true;
                } else {
                    hasIpv6 = true;
                }
            }
        }
        String fallback = !hasIpv4 && hasIpv6 ? FALLBACK_DNS_SERVER_IPV6 : FALLBACK_DNS_SERVER_IPV4;
        return InetAddresses.forString(fallback);
    }

    public InetAddress getDefaultDnsServerAddress() {
        if (this.dnsServers.isEmpty()) {
            return InetAddresses.forString(FALLBACK_DNS_SERVER_IPV4);
        }
        // Return last DNS server added
        return this.dnsServers.get(this.dnsServers.size() - 1);
    }

    /**
     * Get the original DNS server address from fake DNS server address.
     *
     * @param fakeDnsAddress The fake DNS address to get the original DNS server address.
     * @return The original DNS server address, wrapped into an {@link Optional} or {@link Optional#empty()} if it does not exists.
     */
    Optional<InetAddress> getDnsServerFromFakeAddress(InetAddress fakeDnsAddress) {
        byte[] address = fakeDnsAddress.getAddress();
        int index = address[address.length - 1] - 2;
        if (index < 0 || index >= this.dnsServers.size()) {
            return Optional.empty();
        }
        InetAddress dnsAddress = this.dnsServers.get(index);
        Timber.d("handleDnsRequest: Incoming packet to %s AKA %d AKA %s", fakeDnsAddress.getHostAddress(), index, dnsAddress.getHostAddress());
        return Optional.of(dnsAddress);
    }

    /**
     * Get the user defined DNS server addresses, if custom DNS mode is enabled.
     *
     * @param context The application context.
     * @return The custom DNS server addresses, an empty collection if not enabled or invalid.
     */
    private static List<InetAddress> getCustomDnsServers(Context context) {
        if (!"custom".equals(PreferenceHelper.getVpnDnsMode(context))) {
            return emptyList();
        }
        try {
            List<InetAddress> servers = parseDnsServers(PreferenceHelper.getVpnCustomDnsServers(context));
            Timber.d("Use custom DNS servers %s.", servers);
            return servers;
        } catch (IllegalArgumentException e) {
            Timber.w("Invalid custom DNS server %s, use network DNS servers instead.", e.getMessage());
            return emptyList();
        }
    }

    /**
     * Find the network the device uses, under the VPN.
     *
     * @param connectivityManager The connectivity manager.
     * @return The network the device uses, {@code null} if no network.
     */
    @Nullable
    private static Network findUnderlyingNetwork(ConnectivityManager connectivityManager) {
        dumpNetworkInfo(connectivityManager);
        Network activeNetwork = connectivityManager.getActiveNetwork();
        if (activeNetwork == null) {
            return getAnyNonVpnNetwork(connectivityManager);
        } else if (isNotVpnNetwork(connectivityManager, activeNetwork)) {
            Timber.d("Use active network %s", activeNetwork);
            return activeNetwork;
        } else {
            return getNonVpnNetworkWithMatchingTransportType(connectivityManager, activeNetwork);
        }
    }

    /**
     * Dump all network properties to logs.
     *
     * @param connectivityManager The connectivity manager.
     */
    // getAllNetworks() is deprecated without a direct replacement (it would need a network callback
    // tracking every network): it still works and lists the networks to get DNS servers from
    @SuppressWarnings("deprecation")
    private static void dumpNetworkInfo(ConnectivityManager connectivityManager) {
        Network activeNetwork = connectivityManager.getActiveNetwork();
        Timber.d("Dumping network and dns configuration:");
        for (Network network : connectivityManager.getAllNetworks()) {
            NetworkCapabilities networkCapabilities = connectivityManager.getNetworkCapabilities(network);
            boolean cellular = networkCapabilities != null && networkCapabilities.hasTransport(TRANSPORT_CELLULAR);
            boolean wifi = networkCapabilities != null && networkCapabilities.hasTransport(TRANSPORT_WIFI);
            boolean vpn = networkCapabilities != null && networkCapabilities.hasTransport(TRANSPORT_VPN);
            LinkProperties linkProperties = connectivityManager.getLinkProperties(network);
            String dnsList = linkProperties == null ? "none" : linkProperties.getDnsServers()
                    .stream()
                    .map(InetAddress::toString)
                    .collect(Collectors.joining(", "));
            Timber.d(
                    "Network %s %s: %s%s%s with dns %s",
                    network,
                    network.equals(activeNetwork) ? "[default]" : "[other]",
                    cellular ? "cellular" : "",
                    wifi ? "WiFi" : "",
                    vpn ? " VPN" : "",
                    dnsList);
        }
    }

    /**
     * Get any network without VPN capability, preferring one with DNS servers.
     *
     * @param connectivityManager The connectivity manager.
     * @return The network, {@code null} if none.
     */
    // getAllNetworks() is deprecated without a direct replacement (it would need a network callback
    // tracking every network): it still works and lists the networks to get DNS servers from
    @SuppressWarnings("deprecation")
    @Nullable
    private static Network getAnyNonVpnNetwork(ConnectivityManager connectivityManager) {
        Network candidate = null;
        for (Network network : connectivityManager.getAllNetworks()) {
            if (isNotVpnNetwork(connectivityManager, network)) {
                if (hasDnsServers(connectivityManager, network)) {
                    Timber.d("Use non VPN network %s", network);
                    return network;
                }
                if (candidate == null) {
                    candidate = network;
                }
            }
        }
        return candidate;
    }

    /**
     * Get a network with the same transport type as the active network except VPN, preferring one
     * with DNS servers.
     *
     * @param connectivityManager The connectivity manager.
     * @param activeNetwork       The active network to filter similar transport type.
     * @return The network, {@code null} if none.
     */
    // getAllNetworks() is deprecated without a direct replacement (it would need a network callback
    // tracking every network): it still works and lists the networks to get DNS servers from
    @SuppressWarnings("deprecation")
    @Nullable
    private static Network getNonVpnNetworkWithMatchingTransportType(
            ConnectivityManager connectivityManager,
            Network activeNetwork
    ) {
        // Get active network transport
        NetworkCapabilities activeNetworkCapabilities = connectivityManager.getNetworkCapabilities(activeNetwork);
        if (activeNetworkCapabilities == null) {
            return getAnyNonVpnNetwork(connectivityManager);
        }
        int activeNetworkTransport = -1;
        if (activeNetworkCapabilities.hasTransport(TRANSPORT_CELLULAR)) {
            activeNetworkTransport = TRANSPORT_CELLULAR;
        } else if (activeNetworkCapabilities.hasTransport(TRANSPORT_WIFI)) {
            activeNetworkTransport = TRANSPORT_WIFI;
        }
        // Check all network to find one without VPN and matching transport
        Network candidate = null;
        for (Network network : connectivityManager.getAllNetworks()) {
            NetworkCapabilities networkCapabilities = connectivityManager.getNetworkCapabilities(network);
            if (networkCapabilities == null) {
                continue;
            }
            // Never use a network without internet access (e.g. the IMS-only cellular network for calls)
            if (networkCapabilities.hasTransport(activeNetworkTransport)
                    && !networkCapabilities.hasTransport(TRANSPORT_VPN)
                    && networkCapabilities.hasCapability(NET_CAPABILITY_INTERNET)) {
                if (hasDnsServers(connectivityManager, network)) {
                    Timber.d("Use non VPN matching type network %s", network);
                    return network;
                }
                if (candidate == null) {
                    candidate = network;
                }
            }
        }
        return candidate != null ? candidate : getAnyNonVpnNetwork(connectivityManager);
    }

    private static boolean hasDnsServers(ConnectivityManager connectivityManager, Network network) {
        LinkProperties linkProperties = connectivityManager.getLinkProperties(network);
        return linkProperties != null && !linkProperties.getDnsServers().isEmpty();
    }

    /**
     * Check a network does not have VPN transport and provides internet access.<br>
     * Networks without internet access, like the IMS-only cellular network used for calls, have
     * DNS servers that are not reachable for regular queries.
     *
     * @param connectivityManager The connectivity manager.
     * @param network             The network to check.
     * @return <code>true</code> if a network is not a VPN and has internet, <code>false</code> otherwise.
     */
    static boolean isNotVpnNetwork(ConnectivityManager connectivityManager, Network network) {
        if (network == null) {
            return false;
        }
        NetworkCapabilities networkCapabilities = connectivityManager.getNetworkCapabilities(network);
        return networkCapabilities != null
                && !networkCapabilities.hasTransport(TRANSPORT_VPN)
                && networkCapabilities.hasCapability(NET_CAPABILITY_INTERNET);
    }

    /**
     * Add IPv4 network address to the VPN.
     *
     * @param builder The build of the VPN to configure.
     * @return The IPv4 address of the VPN network.
     */
    private Subnet addIpv4Address(VpnService.Builder builder) {
        for (String addressBlock : TEST_NET_ADDRESS_BLOCKS) {
            try {
                Subnet subnet = Subnet.parse(addressBlock);
                InetAddress address = subnet.getAddress(0);
                builder.addAddress(address, subnet.prefixLength);
                Timber.d("Set %s as IPv4 network address to tunnel interface.", address);
                return subnet;
            } catch (IllegalArgumentException e) {
                Timber.w(e, "Failed to add %s network address to tunnel interface.", addressBlock);
            }
        }
        throw new IllegalStateException("Failed to add any IPv4 address for TEST-NET to tunnel interface.");
    }

    /**
     * Add IPv6 network address to the VPN.
     *
     * @param builder The build of the VPN to configure.
     * @return The IPv4 address of the VPN network.
     */
    private Subnet addIpv6Address(VpnService.Builder builder) {
        Subnet subnet = Subnet.parse(IPV6_ADDRESS_PREFIX_RESERVED_FOR_DOCUMENTATION);
        builder.addAddress(subnet.address, IPV6_PREFIX_LENGTH);
        Timber.d("Set %s as IPv6 network address to tunnel interface.", subnet.address);
        return subnet;
    }



    /**
     * The upstream DNS servers of the tunnel.
     */
    public static final class Upstream {
        /**
         * The network the device uses, {@code null} if none.
         */
        @Nullable
        public final Network network;
        /**
         * The DNS servers to forward the queries to.
         */
        public final List<InetAddress> servers;
        /**
         * Whether the servers are the public fallback, as the network has none.
         */
        public final boolean fallback;

        Upstream(@Nullable Network network, List<InetAddress> servers, boolean fallback) {
            this.network = network;
            this.servers = servers;
            this.fallback = fallback;
        }

        /**
         * Get a fingerprint of this upstream: the tunnel needs to be rebuilt when it changes.
         *
         * @return The network and DNS servers fingerprint.
         */
        public String getFingerprint() {
            return (this.network == null ? "none" : this.network.toString()) + "|" + this.servers.stream()
                    .map(InetAddress::getHostAddress)
                    .collect(Collectors.joining(","));
        }
    }
}
