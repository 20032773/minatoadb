package org.adaway.db

import org.adaway.db.entity.HostsSource.Companion.USER_SOURCE_ID
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * This class tests [org.adaway.db.entity.HostsSource] database manipulations.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
class SourceDbTest : DbTest() {
    @Test
    fun testSourceCount() {
        // Test only external source is found
        val sources = hostsSourceDao.getAll()
        assertEquals(1, sources.size)
        assertEquals("https://adaway.org/hosts.txt", sources[0].url)
        assertEquals(1, awaitFirst(hostsSourceDao.observeAll()).size)
        assertEquals(0, awaitFirst(hostsSourceDao.observeOutdatedCount()))
        assertEquals(0, awaitFirst(hostsSourceDao.observeUpToDateCount()))
    }

    @Test
    fun testSourceDeletion() {
        // Insert blocked hosts
        insertBlockedHost("bingads.microsoft.com", EXTERNAL_SOURCE_ID)
        insertBlockedHost("ads.yahoo.com", EXTERNAL_SOURCE_ID)
        hostEntryDao.sync()
        // Test inserted blocked hosts
        assertEquals(2, awaitFirst(blockedHostCount))
        assertEquals(2, hostEntryDao.getAll().size)
        // Delete source
        hostsSourceDao.delete(externalHostSource)
        hostEntryDao.sync()
        val sources = hostsSourceDao.getAll()
        assertEquals(0, sources.size)
        // Check related hosts cleaning
        assertEquals(0, awaitFirst(blockedHostCount))
        assertEquals(0, hostEntryDao.getAll().size)
    }

    @Test
    fun testBlockedHostsFromDisabledSource() {
        // Insert blocked hosts
        insertBlockedHost("advertising.apple.com", USER_SOURCE_ID)
        insertBlockedHost("an.facebook.com", USER_SOURCE_ID)
        insertBlockedHost("ads.google.com", USER_SOURCE_ID)
        insertBlockedHost("bingads.microsoft.com", EXTERNAL_SOURCE_ID)
        insertBlockedHost("ads.yahoo.com", EXTERNAL_SOURCE_ID)
        hostEntryDao.sync()
        // Test inserted blocked hosts
        assertEquals(5, awaitFirst(blockedHostCount))
        assertEquals(5, hostEntryDao.getAll().size)
        // Disabled external source
        hostsSourceDao.toggleEnabled(externalHostSource)
        hostEntryDao.sync()
        assertEquals(3, awaitFirst(blockedHostCount))
        assertEquals(3, hostEntryDao.getAll().size)
        // Re-enable external source
        hostsSourceDao.toggleEnabled(externalHostSource)
        hostEntryDao.sync()
        assertEquals(5, awaitFirst(blockedHostCount))
        assertEquals(5, hostEntryDao.getAll().size)
    }

    @Test
    fun testAllowedHostsFromDisabledSource() {
        // Insert blocked and allowed host
        insertBlockedHost("adaway.org", USER_SOURCE_ID)
        insertAllowedHost("adaway.org", EXTERNAL_SOURCE_ID)
        hostEntryDao.sync()
        // Test inserted blocked hosts
        assertEquals(1, awaitFirst(blockedHostCount))
        assertEquals(1, awaitFirst(allowedHostCount))
        assertEquals(0, hostEntryDao.getAll().size)
        // Disabled a source
        hostsSourceDao.toggleEnabled(externalHostSource)
        hostEntryDao.sync()
        assertEquals(1, awaitFirst(blockedHostCount))
        assertEquals(0, awaitFirst(allowedHostCount))
        assertEquals(1, hostEntryDao.getAll().size)
        // Re-enable a source
        hostsSourceDao.toggleEnabled(externalHostSource)
        hostEntryDao.sync()
        assertEquals(1, awaitFirst(blockedHostCount))
        assertEquals(1, awaitFirst(allowedHostCount))
        assertEquals(0, hostEntryDao.getAll().size)
    }

    @Test
    fun testRedirectedHostsFromDisabledSource() {
        // Insert redirected hosts
        insertRedirectedHost("github.com", "1.1.1.1", USER_SOURCE_ID)
        insertRedirectedHost("github.com", "2.2.2.2", EXTERNAL_SOURCE_ID)
        hostEntryDao.sync()
        // Test inserted blocked hosts
        assertEquals(1, awaitFirst(redirectedHostCount))
        assertEquals(1, hostEntryDao.getAll().size)
        // Disabled a source
        hostsSourceDao.toggleEnabled(externalHostSource)
        hostEntryDao.sync()
        assertEquals(1, awaitFirst(redirectedHostCount))
        assertEquals(1, hostEntryDao.getAll().size)
        // Re-enable a source
        hostsSourceDao.toggleEnabled(externalHostSource)
        hostEntryDao.sync()
        assertEquals(1, awaitFirst(redirectedHostCount))
        assertEquals(1, hostEntryDao.getAll().size)
    }
}
