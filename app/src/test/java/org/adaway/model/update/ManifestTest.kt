package org.adaway.model.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ManifestTest {
    @Test
    fun computesVersionCodeFromTag() {
        assertEquals(7000000, Manifest.getVersionCode("v7.0.0"))
        assertEquals(7010200, Manifest.getVersionCode("7.1.2"))
        assertEquals(12990000, Manifest.getVersionCode("v12.99.0"))
        assertEquals(0, Manifest.getVersionCode("v7.100.0"))
        assertEquals(0, Manifest.getVersionCode("v6.1.4-a17.10"))
        assertEquals(0, Manifest.getVersionCode("v7.0"))
        assertEquals(0, Manifest.getVersionCode(null))
    }

    @Test
    fun picksLatestStableRelease() {
        val manifest = Manifest.fromGitHubReleases(RELEASES, 7000000L, false)
        assertNotNull(manifest)
        assertEquals("7.0.1", manifest!!.version)
        assertEquals(7000100, manifest.versionCode)
        assertEquals("changes of v7.0.1", manifest.changelog)
        assertTrue(manifest.downloadUrl.endsWith("/v7.0.1/MinatoADB-7.0.1.apk"))
        assertTrue(manifest.updateAvailable)
    }

    @Test
    fun picksPrereleaseWhenIncludedButNeverDrafts() {
        val manifest = Manifest.fromGitHubReleases(RELEASES, 7000000L, true)
        assertNotNull(manifest)
        assertEquals(7010000, manifest!!.versionCode)
    }

    @Test
    fun listsInstallableReleasesNewestFirst() {
        val releases = "[" + release("v7.0.0", false, false, "MinatoADB-7.0.0.apk")
            .replace("{\"tag_name\"", "{\"published_at\":\"2026-12-06T05:37:15Z\",\"tag_name\"") +
            "," + release("v7.0.1", false, false, "MinatoADB-7.0.1.apk") +
            "," + release("v7.1.0", true, false, "MinatoADB-7.1.0.apk") +
            "," + release("v7.0.2", false, false, "notes.txt") + "]"
        val list = Manifest.listGitHubReleases(releases, false)
        assertEquals(2, list.size)
        assertEquals("7.0.1", list[0].version)
        assertEquals("7.0.0", list[1].version)
        assertEquals(1796535435000L, list[1].publishedAt)
        assertEquals(0L, list[0].publishedAt)
        assertEquals(3, Manifest.listGitHubReleases(releases, true).size)
    }

    @Test
    fun reportsNoUpdateForCurrentVersion() {
        val manifest = Manifest.fromGitHubReleases(RELEASES, 7000100L, false)
        assertNotNull(manifest)
        assertFalse(manifest!!.updateAvailable)
        assertNull(Manifest.fromGitHubReleases("[]", 7000000L, false))
    }

    companion object {
        private val RELEASES = "[" +
            release("v7.1.0", true, false, "MinatoADB-7.1.0.apk") +
            "," + release("v7.0.1", false, false, "MinatoADB-7.0.1.apk") +
            "," + release("v7.2.0", false, true, "MinatoADB-7.2.0.apk") +
            "," + release("v6.1.4-a17.10", false, false, "AdAway-6.1.4-a17.10.apk") +
            "," + release("v7.3.0", false, false, "notes.txt") +
            "]"

        private fun release(tag: String, prerelease: Boolean, draft: Boolean, asset: String): String =
            "{\"tag_name\":\"$tag\",\"prerelease\":$prerelease,\"draft\":$draft" +
                ",\"body\":\"changes of $tag\",\"assets\":[{\"name\":\"$asset\"," +
                "\"browser_download_url\":\"https://github.com/20032773/minatoadb/releases/download/" +
                "$tag/$asset\"}]}"
    }
}
