package org.adaway.model.update

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.time.Instant
import java.util.regex.Pattern

/**
 * This class represents an application manifest: the latest release of the application.
 *
 * Releases are read from the GitHub releases of MinatoADB. Their tag is the version name prefixed
 * by `v`, like `v7.0.0`, from which the version code is computed (see [getVersionCode]).
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
class Manifest private constructor(
    @JvmField val version: String,
    @JvmField val versionCode: Int,
    @JvmField val changelog: String,
    /**
     * The APK download URL.
     */
    @JvmField val downloadUrl: String,
    currentVersionCode: Long
) {
    @JvmField
    val updateAvailable: Boolean = versionCode > currentVersionCode

    /**
     * A release of the application on GitHub.
     */
    class Release internal constructor(
        @JvmField val version: String,
        @JvmField val versionCode: Int,
        @JvmField val changelog: String,
        @JvmField val downloadUrl: String,
        /**
         * The publication date (in milliseconds since the epoch), `0` if unknown.
         */
        @JvmField val publishedAt: Long
    )

    companion object {
        /**
         * The release tag pattern: `v<major>.<minor>.<patch>`.
         */
        private val TAG_PATTERN = Pattern.compile("^v?(\\d+)\\.(\\d+)\\.(\\d+)$")

        /**
         * Get the latest release from the GitHub releases API response.
         *
         * @param releases            The GitHub releases API response (JSON array, newest first).
         * @param currentVersionCode  The current application version code.
         * @param includePrereleases `true` to consider pre-releases, `false` otherwise.
         * @return The latest release manifest, `null` if there is no release with an APK.
         * @throws JSONException If the response could not be parsed.
         */
        @JvmStatic
        @Throws(JSONException::class)
        fun fromGitHubReleases(
            releases: String,
            currentVersionCode: Long,
            includePrereleases: Boolean
        ): Manifest? {
            val list = listGitHubReleases(releases, includePrereleases)
            val latest = list.firstOrNull() ?: return null
            return Manifest(
                latest.version,
                latest.versionCode,
                latest.changelog,
                latest.downloadUrl,
                currentVersionCode
            )
        }

        /**
         * List the installable releases from the GitHub releases API response.
         *
         * @param releases           The GitHub releases API response (JSON array).
         * @param includePrereleases `true` to include pre-releases, `false` otherwise.
         * @return The releases with an APK, newest version first.
         * @throws JSONException If the response could not be parsed.
         */
        @JvmStatic
        @Throws(JSONException::class)
        fun listGitHubReleases(releases: String, includePrereleases: Boolean): List<Release> {
            val releaseArray = JSONArray(releases)
            val list = mutableListOf<Release>()
            for (i in 0 until releaseArray.length()) {
                val release = releaseArray.getJSONObject(i)
                if (release.optBoolean("draft") || (!includePrereleases && release.optBoolean("prerelease"))) {
                    continue
                }
                val tag = release.optString("tag_name")
                val versionCode = getVersionCode(tag)
                val downloadUrl = getApkUrl(release)
                if (versionCode <= 0 || downloadUrl == null) {
                    continue
                }
                val version = tag.removePrefix("v")
                val changelog = release.optString("body", "")
                list.add(
                    Release(
                        version,
                        versionCode,
                        changelog,
                        downloadUrl,
                        parseDate(release.optString("published_at"))
                    )
                )
            }
            list.sortByDescending { it.versionCode }
            return list
        }

        private fun parseDate(date: String): Long = try {
            Instant.parse(date).toEpochMilli()
        } catch (_: RuntimeException) {
            0L
        }

        /**
         * Compute the version code of a release tag: `v7.1.2` gives `7010200`
         * (major × 1000000 + minor × 10000 + patch × 100).
         *
         * @param tag The release tag.
         * @return The version code, `0` if the tag does not follow the release tag format.
         */
        @JvmStatic
        fun getVersionCode(tag: String?): Int {
            val matcher = TAG_PATTERN.matcher(tag ?: "")
            if (!matcher.matches()) {
                return 0
            }
            val major = matcher.group(1)!!.toInt()
            val minor = matcher.group(2)!!.toInt()
            val patch = matcher.group(3)!!.toInt()
            if (minor > 99 || patch > 99) {
                return 0
            }
            return major * 1_000_000 + minor * 10_000 + patch * 100
        }

        @Throws(JSONException::class)
        private fun getApkUrl(release: JSONObject): String? {
            val assets = release.optJSONArray("assets") ?: return null
            for (i in 0 until assets.length()) {
                val asset = assets.getJSONObject(i)
                val url = asset.optString("browser_download_url")
                if (asset.optString("name").endsWith(".apk") && url.startsWith("https://github.com/")) {
                    return url
                }
            }
            return null
        }
    }
}
