package org.adaway.ui.update;


import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import org.adaway.AdAwayApplication;
import org.adaway.model.update.Manifest;
import org.adaway.model.update.UpdateModel;
import org.adaway.ui.adware.AdwareViewModel;
import org.adaway.util.AppExecutors;

import java.util.concurrent.Executor;

import timber.log.Timber;

/**
 * This class is an {@link AndroidViewModel} for the {@link UpdateActivity} cards.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
public class UpdateViewModel extends AdwareViewModel {
    private static final Executor NETWORK_IO = AppExecutors.getInstance().networkIO();
    private final UpdateModel updateModel;
    private final MutableLiveData<DownloadStatus> downloadProgress;
    private final MutableLiveData<Boolean> checking;
    private final MutableLiveData<Boolean> checkFailed;
    private final MutableLiveData<java.util.List<org.adaway.model.update.ApkDownloads.Download>> downloads;

    public UpdateViewModel(@NonNull Application application) {
        super(application);
        this.updateModel = ((AdAwayApplication) application).getUpdateModel();
        this.downloadProgress = new MutableLiveData<>();
        this.checking = new MutableLiveData<>(false);
        this.checkFailed = new MutableLiveData<>(false);
        this.downloads = new MutableLiveData<>(java.util.Collections.emptyList());
    }

    /**
     * Get the releases of the application found at the last check.
     *
     * @return The releases, newest version first.
     */
    public LiveData<java.util.List<Manifest.Release>> getReleases() {
        return this.updateModel.getReleases();
    }

    /**
     * Get the update installers left on the device (see {@link #refreshDownloads()}).
     *
     * @return The update installers.
     */
    public LiveData<java.util.List<org.adaway.model.update.ApkDownloads.Download>> getDownloads() {
        return this.downloads;
    }

    /**
     * Read again the update installers left on the device.
     */
    public void refreshDownloads() {
        AppExecutors.getInstance().diskIO().execute(() ->
                this.downloads.postValue(org.adaway.model.update.ApkDownloads.list(getApplication())));
    }

    /**
     * Delete update installers.
     *
     * @param files The installers to delete, all of them if empty.
     */
    public void deleteDownloads(java.io.File... files) {
        AppExecutors.getInstance().diskIO().execute(() -> {
            if (files.length == 0) {
                org.adaway.model.update.ApkDownloads.removeAll(getApplication());
            } else {
                org.adaway.model.update.ApkDownloads.remove(files);
            }
            this.downloads.postValue(org.adaway.model.update.ApkDownloads.list(getApplication()));
        });
    }

    /**
     * Whether the releases are being checked.
     *
     * @return {@code true} while checking for an update.
     */
    public LiveData<Boolean> isChecking() {
        return this.checking;
    }

    /**
     * Whether the last check failed (no network, GitHub unreachable or rate limited).
     *
     * @return {@code true} if the last check failed.
     */
    public LiveData<Boolean> hasCheckFailed() {
        return this.checkFailed;
    }

    /**
     * Check the releases again for an application update.
     */
    public void checkForUpdate() {
        if (Boolean.TRUE.equals(this.checking.getValue())) {
            return;
        }
        this.checking.setValue(true);
        this.checkFailed.setValue(false);
        NETWORK_IO.execute(() -> {
            boolean checked = this.updateModel.checkForUpdate();
            this.checkFailed.postValue(!checked);
            this.checking.postValue(false);
        });
    }

    public LiveData<Manifest> getAppManifest() {
        return this.updateModel.getManifest();
    }

    /**
     * Download the latest version and open it with the package installer.
     */
    public void update() {
        Manifest manifest = this.updateModel.getManifest().getValue();
        if (manifest == null || !manifest.updateAvailable) {
            this.downloadProgress.setValue(null);
            return;
        }
        this.downloadProgress.setValue(new PendingDownloadStatus(0, 0));
        NETWORK_IO.execute(() -> {
            try {
                java.io.File installer = this.updateModel.download(manifest, (downloaded, total) ->
                        this.downloadProgress.postValue(new PendingDownloadStatus(downloaded, total)));
                this.downloadProgress.postValue(new CompleteDownloadStatus());
                this.downloads.postValue(org.adaway.model.update.ApkDownloads.list(getApplication()));
                AppExecutors.getInstance().mainThread().execute(() -> installDownload(installer));
            } catch (java.io.IOException exception) {
                Timber.w(exception, "Failed to download the update.");
                this.downloadProgress.postValue(null);
            }
        });
    }

    /**
     * Open a downloaded installer with the package installer.
     *
     * @param installer The installer to install.
     */
    public void installDownload(java.io.File installer) {
        try {
            org.adaway.model.update.ApkDownloads.install(getApplication(), installer);
        } catch (RuntimeException exception) {
            Timber.w(exception, "Failed to open the package installer.");
        }
    }

    public LiveData<DownloadStatus> getDownloadProgress() {
        return this.downloadProgress;
    }
}
