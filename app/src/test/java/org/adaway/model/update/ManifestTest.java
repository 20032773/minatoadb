package org.adaway.model.update;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ManifestTest {
    private static final String RELEASES = "["
            + release("v6.1.4-a17.4", true, false, "AdAway-6.1.4-a17.4.apk")
            + "," + release("v6.1.4-a17.3", false, false, "AdAway-6.1.4-a17.3.apk")
            + "," + release("v6.1.4-a17.5", false, true, "AdAway-6.1.4-a17.5.apk")
            + "," + release("a17-2026.12.05", false, false, "AdAway-6.1.4-a17-2026.12.05.apk")
            + "," + release("v6.1.4-a17.9", false, false, "notes.txt")
            + "]";

    private static String release(String tag, boolean prerelease, boolean draft, String asset) {
        return "{\"tag_name\":\"" + tag + "\",\"prerelease\":" + prerelease + ",\"draft\":" + draft
                + ",\"body\":\"changes of " + tag + "\",\"assets\":[{\"name\":\"" + asset + "\","
                + "\"browser_download_url\":\"https://github.com/20032773/adaway-a17/releases/download/"
                + tag + "/" + asset + "\"}]}";
    }

    @Test
    public void computesVersionCodeFromTag() {
        assertEquals(6010402, Manifest.getVersionCode("v6.1.4-a17.2"));
        assertEquals(7000001, Manifest.getVersionCode("7.0.0-a17.1"));
        assertEquals(0, Manifest.getVersionCode("a17-2026.12.05"));
        assertEquals(0, Manifest.getVersionCode("v6.1.4"));
        assertEquals(0, Manifest.getVersionCode(null));
    }

    @Test
    public void picksLatestStableRelease() throws Exception {
        Manifest manifest = Manifest.fromGitHubReleases(RELEASES, 6010402, false);
        assertNotNull(manifest);
        assertEquals("6.1.4-a17.3", manifest.version);
        assertEquals(6010403, manifest.versionCode);
        assertEquals("changes of v6.1.4-a17.3", manifest.changelog);
        assertTrue(manifest.downloadUrl.endsWith("/v6.1.4-a17.3/AdAway-6.1.4-a17.3.apk"));
        assertTrue(manifest.updateAvailable);
    }

    @Test
    public void picksPrereleaseWhenIncludedButNeverDrafts() throws Exception {
        Manifest manifest = Manifest.fromGitHubReleases(RELEASES, 6010402, true);
        assertNotNull(manifest);
        assertEquals(6010404, manifest.versionCode);
    }

    @Test
    public void listsInstallableReleasesNewestFirst() throws Exception {
        String releases = "[" + release("v6.1.4-a17.7", false, false, "AdAway-6.1.4-a17.7.apk")
                .replace("{\"tag_name\"", "{\"published_at\":\"2026-12-06T05:37:15Z\",\"tag_name\"")
                + "," + release("v6.1.4-a17.8", false, false, "AdAway-6.1.4-a17.8.apk")
                + "," + release("v6.1.4-a17.9", true, false, "AdAway-6.1.4-a17.9.apk")
                + "," + release("v6.1.4-a17.6", false, false, "notes.txt") + "]";
        java.util.List<Manifest.Release> list = Manifest.listGitHubReleases(releases, false);
        assertEquals(2, list.size());
        assertEquals("6.1.4-a17.8", list.get(0).version);
        assertEquals("6.1.4-a17.7", list.get(1).version);
        assertEquals(1796535435000L, list.get(1).publishedAt);
        assertEquals(0, list.get(0).publishedAt);
        assertEquals(3, Manifest.listGitHubReleases(releases, true).size());
    }

    @Test
    public void reportsNoUpdateForCurrentVersion() throws Exception {
        Manifest manifest = Manifest.fromGitHubReleases(RELEASES, 6010403, false);
        assertNotNull(manifest);
        assertFalse(manifest.updateAvailable);
        assertNull(Manifest.fromGitHubReleases("[]", 6010402, false));
    }
}
