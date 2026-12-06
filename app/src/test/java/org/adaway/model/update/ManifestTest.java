package org.adaway.model.update;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ManifestTest {
    private static final String RELEASES = "["
            + release("v7.1.0", true, false, "MinatoADB-7.1.0.apk")
            + "," + release("v7.0.1", false, false, "MinatoADB-7.0.1.apk")
            + "," + release("v7.2.0", false, true, "MinatoADB-7.2.0.apk")
            + "," + release("v6.1.4-a17.10", false, false, "AdAway-6.1.4-a17.10.apk")
            + "," + release("v7.3.0", false, false, "notes.txt")
            + "]";

    private static String release(String tag, boolean prerelease, boolean draft, String asset) {
        return "{\"tag_name\":\"" + tag + "\",\"prerelease\":" + prerelease + ",\"draft\":" + draft
                + ",\"body\":\"changes of " + tag + "\",\"assets\":[{\"name\":\"" + asset + "\","
                + "\"browser_download_url\":\"https://github.com/20032773/minatoadb/releases/download/"
                + tag + "/" + asset + "\"}]}";
    }

    @Test
    public void computesVersionCodeFromTag() {
        assertEquals(7000000, Manifest.getVersionCode("v7.0.0"));
        assertEquals(7010200, Manifest.getVersionCode("7.1.2"));
        assertEquals(12990000, Manifest.getVersionCode("v12.99.0"));
        assertEquals(0, Manifest.getVersionCode("v7.100.0"));
        assertEquals(0, Manifest.getVersionCode("v6.1.4-a17.10"));
        assertEquals(0, Manifest.getVersionCode("v7.0"));
        assertEquals(0, Manifest.getVersionCode(null));
    }

    @Test
    public void picksLatestStableRelease() throws Exception {
        Manifest manifest = Manifest.fromGitHubReleases(RELEASES, 7000000, false);
        assertNotNull(manifest);
        assertEquals("7.0.1", manifest.version);
        assertEquals(7000100, manifest.versionCode);
        assertEquals("changes of v7.0.1", manifest.changelog);
        assertTrue(manifest.downloadUrl.endsWith("/v7.0.1/MinatoADB-7.0.1.apk"));
        assertTrue(manifest.updateAvailable);
    }

    @Test
    public void picksPrereleaseWhenIncludedButNeverDrafts() throws Exception {
        Manifest manifest = Manifest.fromGitHubReleases(RELEASES, 7000000, true);
        assertNotNull(manifest);
        assertEquals(7010000, manifest.versionCode);
    }

    @Test
    public void listsInstallableReleasesNewestFirst() throws Exception {
        String releases = "[" + release("v7.0.0", false, false, "MinatoADB-7.0.0.apk")
                .replace("{\"tag_name\"", "{\"published_at\":\"2026-12-06T05:37:15Z\",\"tag_name\"")
                + "," + release("v7.0.1", false, false, "MinatoADB-7.0.1.apk")
                + "," + release("v7.1.0", true, false, "MinatoADB-7.1.0.apk")
                + "," + release("v7.0.2", false, false, "notes.txt") + "]";
        java.util.List<Manifest.Release> list = Manifest.listGitHubReleases(releases, false);
        assertEquals(2, list.size());
        assertEquals("7.0.1", list.get(0).version);
        assertEquals("7.0.0", list.get(1).version);
        assertEquals(1796535435000L, list.get(1).publishedAt);
        assertEquals(0, list.get(0).publishedAt);
        assertEquals(3, Manifest.listGitHubReleases(releases, true).size());
    }

    @Test
    public void reportsNoUpdateForCurrentVersion() throws Exception {
        Manifest manifest = Manifest.fromGitHubReleases(RELEASES, 7000100, false);
        assertNotNull(manifest);
        assertFalse(manifest.updateAvailable);
        assertNull(Manifest.fromGitHubReleases("[]", 7000000, false));
    }
}
