package org.adaway.vpn.dns;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;
import org.xbill.DNS.DClass;
import org.xbill.DNS.Flags;
import org.xbill.DNS.Message;
import org.xbill.DNS.Name;
import org.xbill.DNS.Rcode;
import org.xbill.DNS.Record;
import org.xbill.DNS.Type;

import java.net.InetAddress;
import java.util.List;

public class UpstreamDnsTest {
    @Test
    public void parsesCustomDnsServers() throws Exception {
        List<InetAddress> servers = DnsServerMapper.parseDnsServers(" 1.1.1.1, 9.9.9.9;2606:4700:4700::1111 ");
        assertEquals(3, servers.size());
        assertEquals(InetAddress.getByName("1.1.1.1"), servers.get(0));
        assertEquals(InetAddress.getByName("9.9.9.9"), servers.get(1));
        assertEquals(InetAddress.getByName("2606:4700:4700::1111"), servers.get(2));
        assertTrue(DnsServerMapper.parseDnsServers("").isEmpty());
        // Full width separators typed by CJK input methods
        assertEquals(3, DnsServerMapper.parseDnsServers("1.1.1.1，9.9.9.9、8.8.8.8").size());
        assertEquals(2, DnsServerMapper.parseDnsServers("1.1.1.1；　9.9.9.9").size());
    }

    @Test
    public void rejectsHostnamesAsCustomDnsServers() {
        try {
            DnsServerMapper.parseDnsServers("1.1.1.1, dns.google");
            fail("Hostname should be rejected");
        } catch (IllegalArgumentException e) {
            assertEquals("dns.google", e.getMessage());
        }
    }

    @Test
    public void acceptsOnlyHttpsDohUrls() {
        assertNotNull(DohClient.parseUrl("https://cloudflare-dns.com/dns-query"));
        assertNotNull(DohClient.parseUrl(" https://1.1.1.1/dns-query "));
        assertNull(DohClient.parseUrl("http://cloudflare-dns.com/dns-query"));
        assertNull(DohClient.parseUrl("cloudflare-dns.com"));
        assertNull(DohClient.parseUrl(null));
    }

    @Test
    public void buildsServerFailureResponse() throws Exception {
        Message query = Message.newQuery(Record.newRecord(Name.fromString("example.com."), Type.A, DClass.IN));
        byte[] response = DohClient.serverFailure(query.toWire());
        assertNotNull(response);
        Message message = new Message(response);
        assertEquals(query.getHeader().getID(), message.getHeader().getID());
        assertTrue(message.getHeader().getFlag(Flags.QR));
        assertEquals(Rcode.SERVFAIL, message.getRcode());
        assertEquals(query.getQuestion(), message.getQuestion());
        assertNull(DohClient.serverFailure(new byte[]{1, 2, 3}));
    }
}
