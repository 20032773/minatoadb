package org.adaway.vpn.dns;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * This class reads and writes the DNS packets of the VPN tunnel with the Rust library
 * {@code minato_dns} (see the {@code dnscore} folder).
 * <p>
 * The library parses everything the applications write into the tunnel without ever throwing:
 * anything that is not a UDP packet with a DNS query is ignored.
 */
public final class NativeDns {
    private static final int KIND_QUERY = 1;
    private static final int KIND_EMPTY = 2;

    static {
        System.loadLibrary("minato_dns");
    }

    private NativeDns() {
    }

    private static native byte[] parseQuery(byte[] packet);

    private static native byte[] blockedResponse(byte[] request);

    private static native byte[] redirectedResponse(byte[] request, byte[] address);

    private static native byte[] wrapResponse(byte[] request, byte[] answer);

    /**
     * Read a DNS query from a packet written into the tunnel.
     *
     * @param packet The IP packet.
     * @return The query, {@code null} if the packet is not a UDP packet with a DNS query or without payload.
     */
    @Nullable
    public static Query read(@NonNull byte[] packet) {
        byte[] info = parseQuery(packet);
        if (info == null) {
            return null;
        }
        try {
            ByteBuffer buffer = ByteBuffer.wrap(info);
            int kind = buffer.get();
            int addressLength = buffer.get() == 6 ? 16 : 4;
            InetAddress source = readAddress(buffer, addressLength);
            int sourcePort = buffer.getShort() & 0xFFFF;
            InetAddress destination = readAddress(buffer, addressLength);
            int destinationPort = buffer.getShort() & 0xFFFF;
            if (kind == KIND_EMPTY) {
                return new Query(packet, source, sourcePort, destination, destinationPort, null, null);
            }
            if (kind != KIND_QUERY) {
                return null;
            }
            int payloadOffset = buffer.getShort() & 0xFFFF;
            int payloadLength = buffer.getShort() & 0xFFFF;
            byte[] name = new byte[buffer.getShort() & 0xFFFF];
            buffer.get(name);
            byte[] payload = Arrays.copyOfRange(packet, payloadOffset, payloadOffset + payloadLength);
            return new Query(packet, source, sourcePort, destination, destinationPort, payload,
                    new String(name, StandardCharsets.US_ASCII));
        } catch (BufferUnderflowException | UnknownHostException | IndexOutOfBoundsException e) {
            return null;
        }
    }

    private static InetAddress readAddress(ByteBuffer buffer, int length) throws UnknownHostException {
        byte[] address = new byte[length];
        buffer.get(address);
        return InetAddress.getByAddress(address);
    }

    /**
     * A DNS query read from the tunnel.
     */
    public static final class Query {
        /**
         * The IP packet of the query.
         */
        @NonNull
        public final byte[] packet;
        @NonNull
        public final InetAddress source;
        public final int sourcePort;
        @NonNull
        public final InetAddress destination;
        public final int destinationPort;
        /**
         * The DNS message, {@code null} for a UDP packet without payload.
         */
        @Nullable
        public final byte[] payload;
        /**
         * The queried name, {@code null} for a UDP packet without payload.
         */
        @Nullable
        public final String name;

        Query(@NonNull byte[] packet, @NonNull InetAddress source, int sourcePort,
              @NonNull InetAddress destination, int destinationPort,
              @Nullable byte[] payload, @Nullable String name) {
            this.packet = packet;
            this.source = source;
            this.sourcePort = sourcePort;
            this.destination = destination;
            this.destinationPort = destinationPort;
            this.payload = payload;
            this.name = name;
        }

        /**
         * Build the packet answering this query as blocked.
         *
         * @return The answer packet, {@code null} if it could not be built.
         */
        @Nullable
        public byte[] blocked() {
            return blockedResponse(this.packet);
        }

        /**
         * Build the packet answering this query with an address.
         *
         * @param address The address to answer.
         * @return The answer packet, {@code null} if it could not be built.
         */
        @Nullable
        public byte[] redirected(@NonNull InetAddress address) {
            return redirectedResponse(this.packet, address.getAddress());
        }

        /**
         * Build the packet carrying an upstream DNS answer back to the application.
         *
         * @param answer The upstream DNS answer.
         * @return The answer packet, {@code null} if it could not be built.
         */
        @Nullable
        public byte[] wrap(@NonNull byte[] answer) {
            return wrapResponse(this.packet, answer);
        }
    }
}
