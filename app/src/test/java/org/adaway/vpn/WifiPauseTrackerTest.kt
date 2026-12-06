package org.adaway.vpn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WifiPauseTrackerTest {
    @Test
    fun parsesNetworkNames() {
        assertEquals(
            linkedSetOf("Home", "Home 5G", "Office"),
            WifiPauseTracker.parseSsids(" Home, Home 5G ,,Office,Home")
        )
        assertEquals(0, WifiPauseTracker.parseSsids(null).size)
    }

    @Test
    fun cleansSystemNetworkNames() {
        assertEquals("Home", WifiPauseTracker.cleanSsid("\"Home\""))
        assertEquals("0a1b2c", WifiPauseTracker.cleanSsid("0a1b2c"))
        assertNull(WifiPauseTracker.cleanSsid("<unknown ssid>"))
        assertNull(WifiPauseTracker.cleanSsid(null))
    }
}
