package org.adaway.db

import org.adaway.db.entity.HostsSource.Companion.USER_SOURCE_ID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

/**
 * This class tests [org.adaway.db.entity.HostListItem] database manipulations.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
class HostDbTest : DbTest() {
    @Test
    fun testEmptyByDefault() {
        assertEquals(0, awaitFirst(blockedHostCount))
        assertEquals(0, awaitFirst(allowedHostCount))
        assertEquals(0, awaitFirst(redirectedHostCount))
        assertEquals(0, hostEntryDao.getAll().size)
    }

    @Test
    fun testInsertThenDeleteHosts() {
        // Insert blocked hosts
        insertBlockedHost("advertising.apple.com", USER_SOURCE_ID)
        insertBlockedHost("an.facebook.com", USER_SOURCE_ID)
        hostEntryDao.sync()
        // Check inserting
        assertEquals(2, awaitFirst(blockedHostCount))
        assertEquals(0, awaitFirst(allowedHostCount))
        assertEquals(0, awaitFirst(redirectedHostCount))
        assertEquals(2, hostEntryDao.getAll().size)
        // Remove block hosts
        hostListItemDao.deleteUserFromHost("advertising.apple.com")
        hostEntryDao.sync()
        // Check deletion
        assertEquals(1, awaitFirst(blockedHostCount))
        assertEquals(0, awaitFirst(allowedHostCount))
        assertEquals(0, awaitFirst(redirectedHostCount))
        assertEquals(1, hostEntryDao.getAll().size)
    }

    @Test
    fun testDuplicateBlockedHosts() {
        insertBlockedHost("advertising.apple.com", USER_SOURCE_ID)
        insertBlockedHost("advertising.apple.com", EXTERNAL_SOURCE_ID)
        hostEntryDao.sync()
        assertEquals(1, awaitFirst(blockedHostCount))
        assertEquals(1, hostEntryDao.getAll().size)
    }

    @Test
    fun testDuplicateAllowedHosts() {
        insertAllowedHost("adaway.org", USER_SOURCE_ID)
        insertAllowedHost("adaway.org", EXTERNAL_SOURCE_ID)
        hostEntryDao.sync()
        assertEquals(1, awaitFirst(allowedHostCount))
        assertEquals(0, hostEntryDao.getAll().size)
    }

    @Test
    fun testDuplicateRedirectedHosts() {
        insertRedirectedHost("github.com", "1.1.1.1", USER_SOURCE_ID)
        insertRedirectedHost("github.com", "2.2.2.2", EXTERNAL_SOURCE_ID)
        hostEntryDao.sync()
        assertEquals(1, awaitFirst(redirectedHostCount))
        assertEquals(1, hostEntryDao.getAll().size)
    }

    @Test
    fun testRedirectionPriority() {
        // Insert two redirects for the same host
        insertRedirectedHost("adaway.org", "1.1.1.1", USER_SOURCE_ID)
        insertRedirectedHost("adaway.org", "2.2.2.2", EXTERNAL_SOURCE_ID)
        hostEntryDao.sync()
        // Test inserted redirected hosts
        assertEquals(1, awaitFirst(redirectedHostCount))
        // Test inserted redirect
        val entries = hostEntryDao.getAll()
        assertEquals(1, entries.size)
        // Test user redirect is applied in priority
        val entry = hostEntryDao.getEntry("adaway.org")
        assertNotNull(entry)
        assertEquals("1.1.1.1", entry!!.redirection)
    }
}
