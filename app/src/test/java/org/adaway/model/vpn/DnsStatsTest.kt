package org.adaway.model.vpn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate

class DnsStatsTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun countsPerDayAppAndHost() {
        val stats = DnsStats(File(folder.root, "stats.json"))
        val today = LocalDate.of(2026, 12, 6)
        stats.record(today.minusDays(1), "ads.example.com", "com.example.app", true)
        stats.record(today, "ads.example.com", "com.example.app", true)
        stats.record(today, "www.example.com", "com.example.app", false)
        stats.record(today, "tracker.example.net", "com.other", true)

        val snapshot = stats.snapshot(today, 7, 10)
        assertEquals(7, snapshot.days.size)
        assertEquals(today, snapshot.today.date)
        assertEquals(3L, snapshot.today.total)
        assertEquals(2L, snapshot.today.blocked)
        assertEquals(1L, snapshot.days[5].total)
        assertEquals(4L, snapshot.total)
        assertEquals(3L, snapshot.blocked)
        assertEquals("ads.example.com", snapshot.topBlockedHosts[0].name)
        assertEquals(2L, snapshot.topBlockedHosts[0].blocked)
        assertEquals("com.example.app", snapshot.topApps[0].name)
        assertEquals(3L, snapshot.topApps[0].total)
        assertEquals(2L, snapshot.topApps[0].blocked)
    }

    @Test
    fun keepsOnlyTheLastDays() {
        val stats = DnsStats(File(folder.root, "stats.json"))
        val today = LocalDate.of(2026, 12, 6)
        for (i in 0 until DnsStats.DAYS_KEPT + 10) {
            stats.record(today.minusDays(i.toLong()), "a.example.com", "app", false)
        }
        assertEquals(DnsStats.DAYS_KEPT.toLong(), stats.snapshot(today, 7, 10).total)
    }

    @Test
    fun capsTheBlockedHosts() {
        val stats = DnsStats(File(folder.root, "stats.json"))
        val today = LocalDate.of(2026, 12, 6)
        stats.record(today, "most.example.com", "app", true)
        stats.record(today, "most.example.com", "app", true)
        for (i in 0 until DnsStats.MAX_BLOCKED_HOSTS + 5) {
            stats.record(today, "host$i.example.com", "app", true)
        }
        val snapshot = stats.snapshot(today, 1, DnsStats.MAX_BLOCKED_HOSTS * 2)
        assertEquals("most.example.com", snapshot.topBlockedHosts[0].name)
        assertTrue(snapshot.topBlockedHosts.size <= DnsStats.MAX_BLOCKED_HOSTS)
    }

    @Test
    fun savesAndLoads() {
        val file = File(folder.root, "stats.json")
        val stats = DnsStats(file)
        val today = LocalDate.now()
        stats.record(today, "ads.example.com", "app", true)
        stats.record(today, "www.example.com", "app", false)
        stats.save()

        val loaded = DnsStats(file)
        loaded.record(today, "ads.example.com", "app", true)
        loaded.load()
        val snapshot = loaded.snapshot(today, 1, 10)
        assertEquals(3L, snapshot.today.total)
        assertEquals(2L, snapshot.today.blocked)
        assertEquals(2L, snapshot.topBlockedHosts[0].blocked)
    }
}
