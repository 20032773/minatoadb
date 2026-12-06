package org.adaway.model.update;

import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * This class is represent an application manifest: the latest release of the application.
 * <p>
 * Releases are read from the GitHub releases of this fork. Their tag is the version name prefixed
 * by {@code v}, like {@code v6.1.4-a17.2}, from which the version code is computed
 * (see {@link #getVersionCode(String)}).
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
public class Manifest {
    /**
     * The release tag pattern: {@code v<major>.<minor>.<patch>-a17.<build>}.
     */
    private static final Pattern TAG_PATTERN = Pattern.compile("^v?(\\d+)\\.(\\d+)\\.(\\d+)-a17\\.(\\d+)$");
    public final String version;
    public final int versionCode;
    public final String changelog;
    /**
     * The APK download URL.
     */
    public final String downloadUrl;
    public final boolean updateAvailable;

    private Manifest(String version, int versionCode, String changelog, String downloadUrl, long currentVersionCode) {
        this.version = version;
        this.versionCode = versionCode;
        this.changelog = changelog;
        this.downloadUrl = downloadUrl;
        this.updateAvailable = versionCode > currentVersionCode;
    }

    /**
     * Get the latest release from the GitHub releases API response.
     *
     * @param releases            The GitHub releases API response (JSON array, newest first).
     * @param currentVersionCode  The current application version code.
     * @param includePrereleases {@code true} to consider pre-releases, {@code false} otherwise.
     * @return The latest release manifest, {@code null} if there is no release with an APK.
     * @throws JSONException If the response could not be parsed.
     */
    @Nullable
    public static Manifest fromGitHubReleases(String releases, long currentVersionCode, boolean includePrereleases)
            throws JSONException {
        List<Release> list = listGitHubReleases(releases, includePrereleases);
        if (list.isEmpty()) {
            return null;
        }
        Release latest = list.get(0);
        return new Manifest(latest.version, latest.versionCode, latest.changelog, latest.downloadUrl, currentVersionCode);
    }

    /**
     * List the installable releases from the GitHub releases API response.
     *
     * @param releases           The GitHub releases API response (JSON array).
     * @param includePrereleases {@code true} to include pre-releases, {@code false} otherwise.
     * @return The releases with an APK, newest version first.
     * @throws JSONException If the response could not be parsed.
     */
    public static List<Release> listGitHubReleases(String releases, boolean includePrereleases) throws JSONException {
        JSONArray releaseArray = new JSONArray(releases);
        List<Release> list = new ArrayList<>();
        for (int i = 0; i < releaseArray.length(); i++) {
            JSONObject release = releaseArray.getJSONObject(i);
            if (release.optBoolean("draft") || (!includePrereleases && release.optBoolean("prerelease"))) {
                continue;
            }
            String tag = release.optString("tag_name");
            int versionCode = getVersionCode(tag);
            String downloadUrl = getApkUrl(release);
            if (versionCode <= 0 || downloadUrl == null) {
                continue;
            }
            String version = tag.startsWith("v") ? tag.substring(1) : tag;
            String changelog = release.optString("body", "");
            list.add(new Release(version, versionCode, changelog, downloadUrl, parseDate(release.optString("published_at"))));
        }
        Collections.sort(list, (first, second) -> Integer.compare(second.versionCode, first.versionCode));
        return list;
    }

    private static long parseDate(String date) {
        try {
            return java.time.Instant.parse(date).toEpochMilli();
        } catch (RuntimeException exception) {
            return 0;
        }
    }

    /**
     * Compute the version code of a release tag: {@code v6.1.4-a17.2} gives {@code 6010402}
     * (major × 1000000 + minor × 10000 + patch × 100 + build).
     *
     * @param tag The release tag.
     * @return The version code, {@code 0} if the tag does not follow the release tag format.
     */
    public static int getVersionCode(String tag) {
        Matcher matcher = TAG_PATTERN.matcher(tag == null ? "" : tag);
        if (!matcher.matches()) {
            return 0;
        }
        int major = Integer.parseInt(matcher.group(1));
        int minor = Integer.parseInt(matcher.group(2));
        int patch = Integer.parseInt(matcher.group(3));
        int build = Integer.parseInt(matcher.group(4));
        if (minor > 99 || patch > 99 || build > 99) {
            return 0;
        }
        return major * 1_000_000 + minor * 10_000 + patch * 100 + build;
    }

    @Nullable
    private static String getApkUrl(JSONObject release) throws JSONException {
        JSONArray assets = release.optJSONArray("assets");
        if (assets == null) {
            return null;
        }
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.getJSONObject(i);
            String url = asset.optString("browser_download_url");
            if (asset.optString("name").endsWith(".apk") && url.startsWith("https://github.com/")) {
                return url;
            }
        }
        return null;
    }

    /**
     * A release of the application on GitHub.
     */
    public static class Release {
        public final String version;
        public final int versionCode;
        public final String changelog;
        public final String downloadUrl;
        /**
         * The publication date (in milliseconds since the epoch), {@code 0} if unknown.
         */
        public final long publishedAt;

        Release(String version, int versionCode, String changelog, String downloadUrl, long publishedAt) {
            this.version = version;
            this.versionCode = versionCode;
            this.changelog = changelog;
            this.downloadUrl = downloadUrl;
            this.publishedAt = publishedAt;
        }
    }
}
