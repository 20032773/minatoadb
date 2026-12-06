package org.adaway.model.update;

import static org.adaway.model.update.UpdateStore.getApkStore;

import android.content.Context;

import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import org.adaway.helper.PreferenceHelper;
import org.json.JSONException;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import timber.log.Timber;

/**
 * This class is the model in charge of updating the application.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
public class UpdateModel {
    /**
     * The releases of this fork (the official update server would offer APKs signed with another key).
     */
    private static final String RELEASES_URL = "https://api.github.com/repos/20032773/adaway-a17/releases?per_page=20";
    private final Context context;
    private final VersionInfo versionInfo;
    private final OkHttpClient client;
    private final MutableLiveData<Manifest> manifest;
    private final MutableLiveData<java.util.List<Manifest.Release>> releases;

    /**
     * Constructor.
     *
     * @param context The application context.
     */
    public UpdateModel(Context context) {
        this.context = context;
        this.versionInfo = VersionInfo.get(context);
        this.manifest = new MutableLiveData<>();
        this.releases = new MutableLiveData<>();
        this.client = buildHttpClient();
        ApkUpdateService.syncPreferences(context);
    }

    /**
     * Get the current version code.
     *
     * @return The current version code.
     */
    public int getVersionCode() {
        return this.versionInfo.code;
    }

    /**
     * Get the current version name.
     *
     * @return The current version name.
     */
    public String getVersionName() {
        return this.versionInfo.name;
    }

    /**
     * Get the last version manifest.
     *
     * @return The last version manifest.
     */
    public LiveData<Manifest> getManifest() {
        return this.manifest;
    }

    /**
     * Get the releases of the application found at the last check.
     *
     * @return The releases with an APK, newest version first.
     */
    public LiveData<java.util.List<Manifest.Release>> getReleases() {
        return this.releases;
    }

    /**
     * Get the application update store.
     *
     * @return The application update store.
     */
    public UpdateStore getStore() {
        return getApkStore(this.context);
    }

    /**
     * Get the application update channel.
     *
     * @return The application update channel.
     */
    public String getChannel() {
        return PreferenceHelper.getIncludeBetaReleases(this.context) ? "beta" : "stable";
    }

    /**
     * Check if there is an update available.
     *
     * @return {@code true} if the releases could be checked, {@code false} otherwise (network error).
     */
    public boolean checkForUpdate() {
        Manifest manifest = downloadManifest();
        // Notify update
        if (manifest != null) {
            this.manifest.postValue(manifest);
        }
        return manifest != null;
    }

    private OkHttpClient buildHttpClient() {
        return new OkHttpClient.Builder().build();
    }

    private Manifest downloadManifest() {
        if (!this.versionInfo.isValid()) {
            return null;
        }
        Request request = new Request.Builder()
                .url(RELEASES_URL)
                .header("Accept", "application/vnd.github+json")
                .build();
        try (Response execute = this.client.newCall(request).execute();
             ResponseBody body = execute.body()) {
            if (execute.isSuccessful() && body != null) {
                boolean includePrereleases = PreferenceHelper.getIncludeBetaReleases(this.context);
                String json = body.string();
                this.releases.postValue(Manifest.listGitHubReleases(json, includePrereleases));
                return Manifest.fromGitHubReleases(json, this.versionInfo.code, includePrereleases);
            } else {
                return null;
            }
        } catch (IOException | JSONException exception) {
            Timber.e(exception, "Unable to download manifest.");
            // Return failed
            return null;
        }
    }

    /**
     * The listener of the update download progress.
     */
    public interface DownloadListener {
        /**
         * Notify the download progress.
         *
         * @param downloaded The downloaded bytes.
         * @param total      The total bytes, {@code -1} if unknown.
         */
        void onProgress(long downloaded, long total);
    }

    /**
     * Download the installer of the latest version, in the application cache.
     * <p>
     * The installer is downloaded by the application itself instead of the system download manager
     * which could not resolve any host name while the VPN ad blocking was running on some devices.
     *
     * @param manifest The version to download.
     * @param listener The download progress listener.
     * @return The downloaded installer.
     * @throws IOException If the installer could not be downloaded or is not a valid update.
     */
    public File download(Manifest manifest, DownloadListener listener) throws IOException {
        Timber.i("Downloading %s.", manifest.version);
        // Delete the installers of previous updates or attempts
        ApkDownloads.removeAll(this.context);
        File target = ApkDownloads.getFile(this.context, manifest.version);
        File partial = new File(target.getPath() + ApkDownloads.PARTIAL_SUFFIX);
        Request request = new Request.Builder().url(manifest.downloadUrl).build();
        try (Response response = this.client.newCall(request).execute();
             ResponseBody body = response.body()) {
            if (!response.isSuccessful() || body == null) {
                throw new IOException("Failed to download " + manifest.downloadUrl + ": HTTP " + response.code());
            }
            long total = body.contentLength();
            try (InputStream input = body.byteStream();
                 OutputStream output = new FileOutputStream(partial)) {
                byte[] buffer = new byte[64 * 1024];
                long downloaded = 0;
                long notified = 0;
                int read;
                while ((read = input.read(buffer)) != -1) {
                    output.write(buffer, 0, read);
                    downloaded += read;
                    if (downloaded - notified >= 256 * 1024) {
                        listener.onProgress(downloaded, total);
                        notified = downloaded;
                    }
                }
                listener.onProgress(downloaded, total);
            }
        } catch (IOException exception) {
            ApkDownloads.remove(partial);
            throw exception;
        }
        // Check this is an update of this application before installing it
        android.content.pm.PackageInfo archiveInfo = this.context.getPackageManager()
                .getPackageArchiveInfo(partial.getPath(), 0);
        if (archiveInfo == null || !this.context.getPackageName().equals(archiveInfo.packageName)
                || androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(archiveInfo) != manifest.versionCode) {
            ApkDownloads.remove(partial);
            throw new IOException("The downloaded file is not the expected AdAway version.");
        }
        if (!partial.renameTo(target)) {
            ApkDownloads.remove(partial);
            throw new IOException("Failed to save the installer " + target);
        }
        Timber.i("Downloaded %s.", target);
        return target;
    }

    private static class VersionInfo {
        private final int code;
        private final String name;

        private VersionInfo(int code, String name) {
            this.code = code;
            this.name = name;
        }

        public static VersionInfo get(Context context) {
            try {
                PackageInfo packageInfo = context.getPackageManager()
                        .getPackageInfo(context.getPackageName(), 0);
                return new VersionInfo((int) androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(packageInfo),
                        packageInfo.versionName);
            } catch (PackageManager.NameNotFoundException e) {
                return new VersionInfo(0, "development");
            }
        }

        public boolean isValid() {
            return this.code > 0;
        }
    }
}
