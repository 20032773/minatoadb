package org.adaway.vpn.dns;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.function.Consumer;

/**
 * Unit tests for the packet proxy and the Rust DNS packet library it uses
 * (built for the host by the {@code cargoBuildHost} task).
 * <p>
 * Every byte handed to {@link DnsPacketProxy#handleDnsRequest} was written into the tunnel device
 * by some app on the phone, so it can be anything. The only exception allowed out is the
 * {@link IOException} that means the network refused the forward: anything else would stop the
 * VPN thread.
 * <p>
 * The fuzzing tests are adapted from the AdAway Community fork (github.com/Victor-root/AdAway-Community, GPL-3.0).
 */
public class DnsPacketProxyTest {
    /**
     * A DNS query pcap4j (the previous packet library) could not re-serialize. Found by fuzzing.
     */
    private static final String UNSERIALIZABLE_DNS_PAYLOAD =
            "62EAAAABAAAAAAAAGUNs2c0JaZlLW4PGwAQd63pwnb//bboh8hQQY5RXKk0NALhLBIpApEAEWsOd32eDocYQJDXpAEAfDg==";

    @Test
    public void unserializableDnsQuery_isDiscarded() {
        byte[] packet = udpOverIpv4(Base64.getDecoder().decode(UNSERIALIZABLE_DNS_PAYLOAD));
        feed(new RecordingEventLoop(), packet, "a DNS query pcap4j could not rebuild");
    }

    @Test
    public void randomPackets_neverEscape() {
        Random random = new Random(20260807);
        RecordingEventLoop eventLoop = new RecordingEventLoop();
        for (int round = 0; round < 20_000; round++) {
            byte[] payload = new byte[random.nextInt(200)];
            random.nextBytes(payload);
            if (payload.length > 11) {
                // Shaped like a DNS header so the parser goes all the way in.
                payload[2] = 0;
                payload[3] = 0;
                payload[4] = 0;
                payload[5] = 1;
                payload[6] = 0;
                payload[7] = (byte) random.nextInt(3);
                payload[8] = 0;
                payload[9] = (byte) random.nextInt(3);
                payload[10] = 0;
                payload[11] = (byte) random.nextInt(3);
            }
            feed(eventLoop, udpOverIpv4(payload), "random payload of " + payload.length + " bytes");
        }
    }

    @Test
    public void randomBytes_neverEscape() {
        Random random = new Random(1);
        RecordingEventLoop eventLoop = new RecordingEventLoop();
        for (int round = 0; round < 20_000; round++) {
            byte[] packet = new byte[random.nextInt(120)];
            random.nextBytes(packet);
            if (packet.length > 0) {
                // Claim to be IPv4 or IPv6 so it gets past the first gate.
                packet[0] = (byte) (random.nextBoolean() ? 0x45 : 0x60);
            }
            feed(eventLoop, packet, "random bytes, " + packet.length + " long");
        }
    }

    @Test
    public void readsQueries() {
        byte[] packet = udpOverIpv4(query("www.example.com"));
        NativeDns.Query query = NativeDns.read(packet);
        assertNotNull(query);
        assertEquals("www.example.com", query.name);
        assertEquals("192.0.2.1", query.source.getHostAddress());
        assertEquals(40000, query.sourcePort);
        assertEquals("192.0.2.2", query.destination.getHostAddress());
        assertEquals(53, query.destinationPort);
        assertArrayEquals(query(("www.example.com")), query.payload);
        assertNull(NativeDns.read(new byte[]{0x45, 0, 0}));
    }

    @Test
    public void forwardsAllowedQueries() throws IOException {
        RecordingEventLoop eventLoop = new RecordingEventLoop();
        byte[] dns = query("allowed.example.com");
        proxy(eventLoop).handleDnsRequest(udpOverIpv4(dns));
        assertEquals(1, eventLoop.forwarded.size());
        DatagramPacket forwarded = eventLoop.forwarded.get(0);
        assertEquals("192.168.1.1", forwarded.getAddress().getHostAddress());
        assertEquals(53, forwarded.getPort());
        assertArrayEquals(dns, java.util.Arrays.copyOf(forwarded.getData(), forwarded.getLength()));
        // The upstream answer is written back in a packet to the application
        eventLoop.callbacks.get(0).accept("answer".getBytes(StandardCharsets.US_ASCII));
        assertEquals(1, eventLoop.written.size());
        NativeDns.Query answer = NativeDns.read(eventLoop.written.get(0));
        // The answer is not a DNS query: only check its UDP payload position from the end
        byte[] written = eventLoop.written.get(0);
        assertEquals("answer", new String(written, written.length - 6, 6, StandardCharsets.US_ASCII));
        assertNull(answer);
    }

    /**
     * Push a packet through the proxy and fail the test on anything but the documented way out.
     */
    private void feed(RecordingEventLoop eventLoop, byte[] packet, String what) {
        try {
            proxy(eventLoop).handleDnsRequest(packet);
        } catch (IOException e) {
            // The one exception the worker knows how to handle: the network refused the packet.
        } catch (Exception e) {
            fail("handleDnsRequest let a " + e.getClass().getSimpleName()
                    + " escape for " + what + ", which stops the VPN thread: " + e);
        }
    }

    private DnsPacketProxy proxy(RecordingEventLoop eventLoop) {
        return new DnsPacketProxy(eventLoop, new AlwaysMappingServerMapper());
    }

    /**
     * Build a DNS query of a name.
     */
    private static byte[] query(String name) {
        ByteArrayOutputStream message = new ByteArrayOutputStream();
        message.writeBytes(new byte[]{0x12, 0x34, 0x01, 0x00, 0, 1, 0, 0, 0, 0, 0, 0});
        for (String label : name.split("\\.")) {
            message.write(label.length());
            message.writeBytes(label.getBytes(StandardCharsets.US_ASCII));
        }
        message.writeBytes(new byte[]{0, 0, 1, 0, 1});
        return message.toByteArray();
    }

    /**
     * Wrap a payload in a UDP/IPv4 packet from 192.0.2.1:40000 to 192.0.2.2:53.
     */
    private static byte[] udpOverIpv4(byte[] payload) {
        int udpLength = 8 + payload.length;
        int totalLength = 20 + udpLength;
        byte[] packet = new byte[totalLength];
        packet[0] = 0x45;
        packet[2] = (byte) (totalLength >> 8);
        packet[3] = (byte) totalLength;
        packet[6] = 0x40;
        packet[8] = 64;
        packet[9] = 17;
        System.arraycopy(new byte[]{(byte) 192, 0, 2, 1, (byte) 192, 0, 2, 2}, 0, packet, 12, 8);
        packet[20] = (byte) (40000 >> 8);
        packet[21] = (byte) 40000;
        packet[23] = 53;
        packet[24] = (byte) (udpLength >> 8);
        packet[25] = (byte) udpLength;
        System.arraycopy(payload, 0, packet, 28, payload.length);
        return packet;
    }

    /**
     * Stands in for a configured mapper: configuring a real one needs a live Android context, and
     * all this test needs is for the packet to be recognised as addressed to a mapped resolver.
     */
    private static final class AlwaysMappingServerMapper extends DnsServerMapper {
        @Override
        Optional<InetAddress> getDnsServerFromFakeAddress(InetAddress fakeDnsAddress) {
            try {
                return Optional.of(InetAddress.getByName("192.168.1.1"));
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }
    }

    /**
     * Stands in for the worker: records everything, fails nothing.
     */
    private static final class RecordingEventLoop implements DnsPacketProxy.EventLoop {
        final List<DatagramPacket> forwarded = new ArrayList<>();
        final List<Consumer<byte[]>> callbacks = new ArrayList<>();
        final List<byte[]> written = new ArrayList<>();

        @Override
        public void forwardPacket(DatagramPacket packet) {
            this.forwarded.add(packet);
        }

        @Override
        public void forwardPacket(DatagramPacket packet, Consumer<byte[]> callback) {
            this.forwarded.add(packet);
            this.callbacks.add(callback);
        }

        @Override
        public void addQuery(DatagramSocket socket, Consumer<byte[]> callback) {
            socket.close();
            this.callbacks.add(callback);
        }

        @Override
        public void queueDeviceWrite(byte[] packet) {
            this.written.add(packet);
        }
    }
}
