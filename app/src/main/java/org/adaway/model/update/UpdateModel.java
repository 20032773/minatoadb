package org.adaway.model.update;

import static android.app.DownloadManager.ACTION_DOWNLOAD_COMPLETE;
import static org.adaway.model.update.UpdateStore.getApkStore;

import android.app.DownloadManager;
import android.content.Context;
import android.content.IntentFilter;

import androidx.core.content.ContextCompat;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import org.adaway.R;
import org.adaway.helper.PreferenceHelper;
import org.json.JSONException;

import java.io.IOException;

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
    private ApkDownloadReceiver receiver;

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
     * Update the application to the latest version.
     *
     * @return The download identifier ({@code -1} if download was not started).
     */
    public long update() {
        // Check manifest
        Manifest manifest = this.manifest.getValue();
        if (manifest == null) {
            return -1;
        }
        // Check previous broadcast receiver
        if (this.receiver != null) {
            this.context.unregisterReceiver(this.receiver);
        }
        // Delete the installers of previous updates or attempts, then queue download
        ApkDownloads.removeAll(this.context);
        long downloadId = download(manifest);
        // Register new broadcast receiver
        this.receiver = new ApkDownloadReceiver(downloadId);
        // Download complete broadcast is sent by the system download provider, another app
        ContextCompat.registerReceiver(this.context, this.receiver,
                new IntentFilter(ACTION_DOWNLOAD_COMPLETE), ContextCompat.RECEIVER_EXPORTED);
        // Return download identifier
        return downloadId;
    }

    private long download(Manifest manifest) {
        Timber.i("Downloading " + manifest.version + ".");
        Uri uri = Uri.parse(manifest.downloadUrl);
        DownloadManager.Request request = new DownloadManager.Request(uri)
                .setTitle(ApkDownloads.TITLE_PREFIX + manifest.version)
                .setDescription(this.context.getString(R.string.update_notification_description));
        DownloadManager downloadManager = this.context.getSystemService(DownloadManager.class);
        return downloadManager.enqueue(request);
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
