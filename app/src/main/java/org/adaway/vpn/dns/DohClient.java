package org.adaway.vpn.dns;

import static java.util.concurrent.TimeUnit.SECONDS;

import android.net.VpnService;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.common.net.InetAddresses;

import org.xbill.DNS.AAAARecord;
import org.xbill.DNS.ARecord;
import org.xbill.DNS.DClass;
import org.xbill.DNS.Flags;
import org.xbill.DNS.Message;
import org.xbill.DNS.Name;
import org.xbill.DNS.Rcode;
import org.xbill.DNS.Record;
import org.xbill.DNS.Section;
import org.xbill.DNS.Type;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.Dispatcher;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;
import timber.log.Timber;

/**
 * This class forwards DNS queries to a DNS over HTTPS server (RFC 8484).
 * <p>
 * Queries are sent asynchronously and each response is delivered to a loopback datagram socket
 * so the VPN worker event loop can poll it like a regular upstream DNS response.
 * <p>
 * The DNS over HTTPS server hostname is resolved using the network DNS servers directly, as the
 * application own DNS queries are captured by the VPN.
 */
public class DohClient {
    private static final MediaType DNS_MESSAGE = MediaType.get("application/dns-message");
    /**
     * The maximum payload of a loopback UDP datagram.
     */
    private static final int MAX_DATAGRAM_PAYLOAD = 65507;
    /**
     * The time to keep the resolved DNS over HTTPS server addresses (in milliseconds).
     */
    private static final long BOOTSTRAP_CACHE_DURATION_MS = 10 * 60 * 1000;
    /**
     * The timeout of a bootstrap DNS query (in milliseconds).
     */
    private static final int BOOTSTRAP_TIMEOUT_MS = 3000;

    @Nullable
    private final VpnService vpnService;
    private final DnsServerMapper dnsServerMapper;
    private final HttpUrl url;
    private final OkHttpClient client;
    private volatile List<InetAddress> bootstrapAddresses;
    private volatile long bootstrapTime;

    /**
     * Constructor.
     *
     * @param vpnService      The VPN service to protect bootstrap sockets with, {@code null} if not available.
     * @param dnsServerMapper The DNS server mapper to get network DNS servers from.
     * @param url             The DNS over HTTPS server URL.
     */
    public DohClient(@Nullable VpnService vpnService, DnsServerMapper dnsServerMapper, HttpUrl url) {
        this.vpnService = vpnService;
        this.dnsServerMapper = dnsServerMapper;
        this.url = url;
        Dispatcher dispatcher = new Dispatcher();
        dispatcher.setMaxRequests(64);
        dispatcher.setMaxRequestsPerHost(64);
        this.client = new OkHttpClient.Builder()
                .dispatcher(dispatcher)
                .dns(this::lookup)
                .connectTimeout(5, SECONDS)
                .readTimeout(5, SECONDS)
                .callTimeout(8, SECONDS)
                .build();
    }

    /**
     * Parse a DNS over HTTPS server URL.
     *
     * @param url The URL to parse.
     * @return The parsed URL, {@code null} if it is not a valid HTTPS URL.
     */
    @Nullable
    public static HttpUrl parseUrl(@Nullable String url) {
        if (url == null) {
            return null;
        }
        HttpUrl httpUrl = HttpUrl.parse(url.trim());
        return httpUrl != null && httpUrl.isHttps() ? httpUrl : null;
    }

    /**
     * Get the DNS over HTTPS server URL.
     *
     * @return The server URL.
     */
    public HttpUrl getUrl() {
        return this.url;
    }

    /**
     * Send a DNS query to the DNS over HTTPS server.
     *
     * @param query       The DNS query in wire format.
     * @param replySocket The loopback socket to send the response to.
     */
    public void query(byte[] query, DatagramSocket replySocket) {
        InetSocketAddress replyAddress = (InetSocketAddress) replySocket.getLocalSocketAddress();
        Request request = new Request.Builder()
                .url(this.url)
                .header("Accept", DNS_MESSAGE.toString())
                .post(RequestBody.create(query, DNS_MESSAGE))
                .build();
        this.client.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(@NonNull Call call, @NonNull IOException e) {
                Timber.i(e, "DNS over HTTPS query failed.");
                reply(replyAddress, serverFailure(query));
            }

            @Override
            public void onResponse(@NonNull Call call, @NonNull Response response) {
                byte[] answer = null;
                try (ResponseBody body = response.body()) {
                    if (response.isSuccessful()) {
                        answer = body.bytes();
                    } else {
                        Timber.i("DNS over HTTPS server replied with HTTP %d.", response.code());
                    }
                } catch (IOException e) {
                    Timber.i(e, "Failed to read DNS over HTTPS response.");
                }
                if (answer == null || answer.length < 12 || answer.length > MAX_DATAGRAM_PAYLOAD) {
                    answer = serverFailure(query);
                }
                reply(replyAddress, answer);
            }
        });
    }

    /**
     * Forget the pooled connections and resolved server addresses, after a network change.
     */
    public void resetConnections() {
        this.bootstrapAddresses = null;
        this.client.connectionPool().evictAll();
    }

    /**
     * Release the client resources.
     */
    public void shutdown() {
        this.client.dispatcher().cancelAll();
        this.client.dispatcher().executorService().shutdown();
        this.client.connectionPool().evictAll();
    }

    private static void reply(InetSocketAddress replyAddress, @Nullable byte[] data) {
        if (data == null) {
            return;
        }
        try (DatagramSocket socket = new DatagramSocket(0, InetAddress.getLoopbackAddress())) {
            socket.send(new DatagramPacket(data, data.length, replyAddress));
        } catch (IOException e) {
            Timber.d(e, "Failed to deliver DNS over HTTPS response.");
        }
    }

    /**
     * Build a server failure response for a query.
     *
     * @param query The DNS query in wire format.
     * @return The server failure response in wire format, {@code null} if the query is invalid.
     */
    @Nullable
    static byte[] serverFailure(byte[] query) {
        try {
            Message message = new Message(query);
            message.getHeader().setFlag(Flags.QR);
            message.getHeader().setFlag(Flags.RA);
            message.getHeader().setRcode(Rcode.SERVFAIL);
            return message.toWire();
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * Resolve the DNS over HTTPS server hostname.
     *
     * @param hostname The hostname to resolve.
     * @return The hostname addresses.
     * @throws UnknownHostException If the hostname could not be resolved.
     */
    private List<InetAddress> lookup(String hostname) throws UnknownHostException {
        if (InetAddresses.isInetAddress(hostname)) {
            return Collections.singletonList(InetAddresses.forString(hostname));
        } else if (InetAddresses.isUriInetAddress(hostname)) {
            return Collections.singletonList(InetAddresses.forUriString(hostname));
        }
        List<InetAddress> cached = this.bootstrapAddresses;
        if (cached != null && System.currentTimeMillis() - this.bootstrapTime < BOOTSTRAP_CACHE_DURATION_MS) {
            return cached;
        }
        for (InetAddress dnsServer : this.dnsServerMapper.getUpstreamDnsServers()) {
            List<InetAddress> addresses = new ArrayList<>();
            addresses.addAll(resolve(dnsServer, hostname, Type.A));
            addresses.addAll(resolve(dnsServer, hostname, Type.AAAA));
            if (!addresses.isEmpty()) {
                Timber.d("Resolved DNS over HTTPS server %s as %s.", hostname, addresses);
                this.bootstrapAddresses = addresses;
                this.bootstrapTime = System.currentTimeMillis();
                return addresses;
            }
        }
        if (cached != null) {
            Timber.w("Failed to resolve DNS over HTTPS server %s, use previous addresses.", hostname);
            return cached;
        }
        throw new UnknownHostException("Failed to resolve DNS over HTTPS server " + hostname);
    }

    private List<InetAddress> resolve(InetAddress dnsServer, String hostname, int type) {
        List<InetAddress> addresses = new ArrayList<>();
        try (DatagramSocket socket = new DatagramSocket()) {
            if (this.vpnService != null) {
                this.vpnService.protect(socket);
            }
            socket.setSoTimeout(BOOTSTRAP_TIMEOUT_MS);
            Name name = Name.fromString(hostname.toLowerCase(Locale.ROOT), Name.root);
            Message query = Message.newQuery(Record.newRecord(name, type, DClass.IN));
            byte[] queryData = query.toWire();
            socket.send(new DatagramPacket(queryData, queryData.length, dnsServer, 53));
            byte[] buffer = new byte[4096];
            while (true) {
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                socket.receive(packet);
                Message response = new Message(Arrays.copyOf(buffer, packet.getLength()));
                if (response.getHeader().getID() != query.getHeader().getID()) {
                    continue;
                }
                for (Record record : response.getSection(Section.ANSWER)) {
                    if (record.getType() == Type.A) {
                        addresses.add(((ARecord) record).getAddress());
                    } else if (record.getType() == Type.AAAA) {
                        addresses.add(((AAAARecord) record).getAddress());
                    }
                }
                return addresses;
            }
        } catch (SocketTimeoutException e) {
            Timber.d("Bootstrap DNS query to %s timed out.", dnsServer);
        } catch (IOException e) {
            Timber.d(e, "Bootstrap DNS query to %s failed.", dnsServer);
        }
        return addresses;
    }
}
