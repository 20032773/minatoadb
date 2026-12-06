package org.adaway.vpn;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.Arrays;
import java.util.LinkedHashSet;

public class WifiPauseTrackerTest {
    @Test
    public void parsesNetworkNames() {
        assertEquals(new LinkedHashSet<>(Arrays.asList("Home", "Home 5G", "Office")),
                WifiPauseTracker.parseSsids(" Home, Home 5G ,,Office,Home"));
        assertEquals(0, WifiPauseTracker.parseSsids(null).size());
    }

    @Test
    public void cleansSystemNetworkNames() {
        assertEquals("Home", WifiPauseTracker.cleanSsid("\"Home\""));
        assertEquals("0a1b2c", WifiPauseTracker.cleanSsid("0a1b2c"));
        assertNull(WifiPauseTracker.cleanSsid("<unknown ssid>"));
        assertNull(WifiPauseTracker.cleanSsid(null));
    }
}
