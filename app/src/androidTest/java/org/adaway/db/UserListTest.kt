package org.adaway.db

import org.adaway.db.entity.HostsSource.Companion.USER_SOURCE_ID
import org.adaway.db.entity.ListType.ALLOWED
import org.adaway.db.entity.ListType.BLOCKED
import org.adaway.db.entity.ListType.REDIRECTED
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * This class tests the user lists use case where user can freely add blocked, allowed and redirected hosts.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
class UserListTest : DbTest() {
    @Test
    fun testUserList() {
        testUserBlockedHosts()
        testUserAllowedHosts()
        testUserRedirectedHosts()
    }

    protected fun testUserBlockedHosts() {
        // Insert blocked hosts
        insertBlockedHost("advertising.apple.com", USER_SOURCE_ID)
        insertBlockedHost("an.facebook.com", USER_SOURCE_ID)
        insertBlockedHost("ads.google.com", USER_SOURCE_ID)
        insertBlockedHost("bingads.microsoft.com", USER_SOURCE_ID)
        insertBlockedHost("ads.yahoo.com", USER_SOURCE_ID)
        hostEntryDao.sync()
        // Test inserted blocked hosts
        assertEquals(5, awaitFirst(blockedHostCount))
        assertEquals(5, hostEntryDao.getAll().size)
        // Test each host type
        assertEquals(BLOCKED, hostEntryDao.getTypeForHost("advertising.apple.com"))
        var entry = hostEntryDao.getEntry("advertising.apple.com")
        assertNotNull(entry)
        assertEquals("advertising.apple.com", entry!!.host)
        assertEquals(BLOCKED, entry.type)
        assertEquals(BLOCKED, hostEntryDao.getTypeForHost("an.facebook.com"))
        entry = hostEntryDao.getEntry("an.facebook.com")
        assertNotNull(entry)
        assertEquals("an.facebook.com", entry!!.host)
        assertEquals(BLOCKED, entry.type)
        assertEquals(BLOCKED, hostEntryDao.getTypeForHost("ads.google.com"))
        entry = hostEntryDao.getEntry("ads.google.com")
        assertNotNull(entry)
        assertEquals("ads.google.com", entry!!.host)
        assertEquals(BLOCKED, entry.type)
        assertEquals(BLOCKED, hostEntryDao.getTypeForHost("bingads.microsoft.com"))
        entry = hostEntryDao.getEntry("bingads.microsoft.com")
        assertNotNull(entry)
        assertEquals("bingads.microsoft.com", entry!!.host)
        assertEquals(BLOCKED, entry.type)
        assertEquals(BLOCKED, hostEntryDao.getTypeForHost("ads.yahoo.com"))
        entry = hostEntryDao.getEntry("ads.yahoo.com")
        assertNotNull(entry)
        assertEquals("ads.yahoo.com", entry!!.host)
        assertEquals(BLOCKED, entry.type)
    }

    protected fun testUserAllowedHosts() {
        // Insert allowed hosts
        insertAllowedHost("*.google.com", USER_SOURCE_ID)
        insertAllowedHost("ads.yahoo.com", USER_SOURCE_ID)
        insertAllowedHost("adaway.org", USER_SOURCE_ID)
        hostEntryDao.sync()
        // Test inserted allowed hosts
        assertEquals(3, awaitFirst(allowedHostCount))
        // Test overall list
        assertEquals(5, awaitFirst(blockedHostCount))
        assertEquals(3, hostEntryDao.getAll().size)
        // Test each host type
        assertEquals(ALLOWED, hostEntryDao.getTypeForHost("adaway.org"))
        var entry = hostEntryDao.getEntry("adaway.org")
        assertNull(entry)
        assertEquals(BLOCKED, hostEntryDao.getTypeForHost("advertising.apple.com"))
        entry = hostEntryDao.getEntry("advertising.apple.com")
        assertNotNull(entry)
        assertEquals("advertising.apple.com", entry!!.host)
        assertEquals(BLOCKED, entry.type)
        assertEquals(BLOCKED, hostEntryDao.getTypeForHost("an.facebook.com"))
        entry = hostEntryDao.getEntry("an.facebook.com")
        assertNotNull(entry)
        assertEquals("an.facebook.com", entry!!.host)
        assertEquals(BLOCKED, entry.type)
        assertEquals(ALLOWED, hostEntryDao.getTypeForHost("ads.google.com"))
        entry = hostEntryDao.getEntry("ads.google.com")
        assertNull(entry)
        assertEquals(BLOCKED, hostEntryDao.getTypeForHost("bingads.microsoft.com"))
        entry = hostEntryDao.getEntry("bingads.microsoft.com")
        assertNotNull(entry)
        assertEquals("bingads.microsoft.com", entry!!.host)
        assertEquals(BLOCKED, entry.type)
        assertEquals(ALLOWED, hostEntryDao.getTypeForHost("ads.yahoo.com"))
        entry = hostEntryDao.getEntry("ads.yahoo.com")
        assertNull(entry)
    }

    protected fun testUserRedirectedHosts() {
        // Insert redirected hosts
        insertRedirectedHost("ads.yahoo.com", "1.2.3.4", USER_SOURCE_ID)
        insertRedirectedHost("github.com", "1.2.3.4", USER_SOURCE_ID)
        hostEntryDao.sync()
        // Test inserted redirected hosts
        assertEquals(2, awaitFirst(redirectedHostCount))
        // Test overall list
        assertEquals(5, awaitFirst(blockedHostCount))
        assertEquals(3, awaitFirst(allowedHostCount))
        assertEquals(5, hostEntryDao.getAll().size) // 3 blocked, 2 redirected
        // Test each host type
        assertEquals(ALLOWED, hostEntryDao.getTypeForHost("adaway.org"))
        var entry = hostEntryDao.getEntry("adaway.org")
        assertNull(entry)

        assertEquals(BLOCKED, hostEntryDao.getTypeForHost("advertising.apple.com"))
        entry = hostEntryDao.getEntry("advertising.apple.com")
        assertNotNull(entry)
        assertEquals("advertising.apple.com", entry!!.host)
        assertEquals(BLOCKED, entry.type)

        assertEquals(BLOCKED, hostEntryDao.getTypeForHost("an.facebook.com"))
        entry = hostEntryDao.getEntry("an.facebook.com")
        assertNotNull(entry)
        assertEquals("an.facebook.com", entry!!.host)
        assertEquals(BLOCKED, entry.type)

        assertEquals(REDIRECTED, hostEntryDao.getTypeForHost("github.com"))
        entry = hostEntryDao.getEntry("github.com")
        assertNotNull(entry)
        assertEquals("github.com", entry!!.host)
        assertEquals(REDIRECTED, entry.type)
        assertEquals("1.2.3.4", entry.redirection)

        assertEquals(ALLOWED, hostEntryDao.getTypeForHost("ads.google.com"))
        entry = hostEntryDao.getEntry("ads.google.com")
        assertNull(entry)

        assertEquals(BLOCKED, hostEntryDao.getTypeForHost("bingads.microsoft.com"))
        entry = hostEntryDao.getEntry("bingads.microsoft.com")
        assertNotNull(entry)
        assertEquals("bingads.microsoft.com", entry!!.host)
        assertEquals(BLOCKED, entry.type)

        assertEquals(REDIRECTED, hostEntryDao.getTypeForHost("ads.yahoo.com"))
        entry = hostEntryDao.getEntry("ads.yahoo.com")
        assertNotNull(entry)
        assertEquals("ads.yahoo.com", entry!!.host)
        assertEquals(REDIRECTED, entry.type)
        assertEquals("1.2.3.4", entry.redirection)
    }
}
