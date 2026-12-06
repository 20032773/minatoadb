package org.adaway.model.vpn;

import static org.junit.Assert.assertEquals;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.time.LocalDate;

public class DnsStatsTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void countsPerDayAppAndHost() {
        DnsStats stats = new DnsStats(new File(folder.getRoot(), "stats.json"));
        LocalDate today = LocalDate.of(2026, 12, 6);
        stats.record(today.minusDays(1), "ads.example.com", "com.example.app", true);
        stats.record(today, "ads.example.com", "com.example.app", true);
        stats.record(today, "www.example.com", "com.example.app", false);
        stats.record(today, "tracker.example.net", "com.other", true);

        DnsStats.Snapshot snapshot = stats.snapshot(today, 7, 10);
        assertEquals(7, snapshot.days.size());
        assertEquals(today, snapshot.getToday().date);
        assertEquals(3, snapshot.getToday().total);
        assertEquals(2, snapshot.getToday().blocked);
        assertEquals(1, snapshot.days.get(5).total);
        assertEquals(4, snapshot.total);
        assertEquals(3, snapshot.blocked);
        assertEquals("ads.example.com", snapshot.topBlockedHosts.get(0).name);
        assertEquals(2, snapshot.topBlockedHosts.get(0).blocked);
        assertEquals("com.example.app", snapshot.topApps.get(0).name);
        assertEquals(3, snapshot.topApps.get(0).total);
        assertEquals(2, snapshot.topApps.get(0).blocked);
    }

    @Test
    public void keepsOnlyTheLastDays() {
        DnsStats stats = new DnsStats(new File(folder.getRoot(), "stats.json"));
        LocalDate today = LocalDate.of(2026, 12, 6);
        for (int i = 0; i < DnsStats.DAYS_KEPT + 10; i++) {
            stats.record(today.minusDays(i), "a.example.com", "app", false);
        }
        assertEquals(DnsStats.DAYS_KEPT, stats.snapshot(today, 7, 10).total);
    }

    @Test
    public void capsTheBlockedHosts() {
        DnsStats stats = new DnsStats(new File(folder.getRoot(), "stats.json"));
        LocalDate today = LocalDate.of(2026, 12, 6);
        stats.record(today, "most.example.com", "app", true);
        stats.record(today, "most.example.com", "app", true);
        for (int i = 0; i < DnsStats.MAX_BLOCKED_HOSTS + 5; i++) {
            stats.record(today, "host" + i + ".example.com", "app", true);
        }
        DnsStats.Snapshot snapshot = stats.snapshot(today, 1, DnsStats.MAX_BLOCKED_HOSTS * 2);
        assertEquals("most.example.com", snapshot.topBlockedHosts.get(0).name);
        assertEquals(true, snapshot.topBlockedHosts.size() <= DnsStats.MAX_BLOCKED_HOSTS);
    }

    @Test
    public void savesAndLoads() {
        File file = new File(folder.getRoot(), "stats.json");
        DnsStats stats = new DnsStats(file);
        LocalDate today = LocalDate.now();
        stats.record(today, "ads.example.com", "app", true);
        stats.record(today, "www.example.com", "app", false);
        stats.save();

        DnsStats loaded = new DnsStats(file);
        loaded.record(today, "ads.example.com", "app", true);
        loaded.load();
        DnsStats.Snapshot snapshot = loaded.snapshot(today, 1, 10);
        assertEquals(3, snapshot.getToday().total);
        assertEquals(2, snapshot.getToday().blocked);
        assertEquals(2, snapshot.topBlockedHosts.get(0).blocked);
    }
}
