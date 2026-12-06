package org.adaway.ui.log

import org.adaway.db.entity.ListType.ALLOWED
import org.adaway.ui.log.LogEntrySort.ALPHABETICAL
import org.adaway.ui.log.LogEntrySort.TOP_LEVEL_DOMAIN
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LogEntrySortTest {
    @Test
    fun testTopLevelDomainComparator() {
        val comparator = TOP_LEVEL_DOMAIN.comparator()
        val entry1 = LogEntry("google.com", null)
        val entry1Copy = LogEntry("google.com", ALLOWED)
        val entry2 = LogEntry("beta.google.com", null)
        val entry3 = LogEntry("www.google.com", null)

        // Check equality
        assertEquals(0, comparator.compare(entry1, entry1))
        assertEquals(0, comparator.compare(entry2, entry2))
        assertEquals(0, comparator.compare(entry3, entry3))

        // Check transitivity
        assertTrue(comparator.compare(entry1, entry2) < 0)
        assertTrue(comparator.compare(entry2, entry3) < 0)
        assertTrue(comparator.compare(entry1, entry3) < 0)

        // Check sign opposite
        assertTrue(comparator.compare(entry2, entry1) > 0)
        assertTrue(comparator.compare(entry3, entry2) > 0)
        assertTrue(comparator.compare(entry3, entry1) > 0)

        // Check equals elements have the same order
        assertEquals(0, comparator.compare(entry1, entry1Copy))
        assertTrue(comparator.compare(entry1, entry2) * comparator.compare(entry1Copy, entry2) > 0)
    }

    @Test
    fun testAlphabeticalComparator() {
        val comparator = ALPHABETICAL.comparator()
        val entry1 = LogEntry("google.com", null)
        val entry1Copy = LogEntry("google.com", ALLOWED)
        val entry2 = LogEntry("beta.google.com", null)
        val entry3 = LogEntry("www.google.com", null)

        // Check equality
        assertEquals(0, comparator.compare(entry1, entry1))
        assertEquals(0, comparator.compare(entry2, entry2))
        assertEquals(0, comparator.compare(entry3, entry3))

        // Check transitivity
        assertTrue(comparator.compare(entry2, entry1) < 0)
        assertTrue(comparator.compare(entry1, entry3) < 0)
        assertTrue(comparator.compare(entry2, entry3) < 0)

        // Check sign opposite
        assertTrue(comparator.compare(entry1, entry2) > 0)
        assertTrue(comparator.compare(entry3, entry1) > 0)
        assertTrue(comparator.compare(entry3, entry2) > 0)

        // Check equals elements have the same order
        assertEquals(0, comparator.compare(entry1, entry1Copy))
        assertTrue(comparator.compare(entry1, entry2) * comparator.compare(entry1Copy, entry2) > 0)
    }
}
