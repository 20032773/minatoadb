package org.adaway.ui.update;

import static android.app.DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR;
import static android.app.DownloadManager.COLUMN_STATUS;
import static android.app.DownloadManager.COLUMN_TOTAL_SIZE_BYTES;
import static android.app.DownloadManager.STATUS_FAILED;
import static android.app.DownloadManager.STATUS_RUNNING;
import static android.app.DownloadManager.STATUS_SUCCESSFUL;

import android.app.Application;
import android.app.DownloadManager;
import android.database.Cursor;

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
     * @param ids The download identifiers of the installers to delete, all of them if empty.
     */
    public void deleteDownloads(long... ids) {
        AppExecutors.getInstance().diskIO().execute(() -> {
            if (ids.length == 0) {
                org.adaway.model.update.ApkDownloads.removeAll(getApplication());
            } else {
                org.adaway.model.update.ApkDownloads.remove(getApplication(), ids);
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

    public void update() {
        long downloadId = this.updateModel.update();
        if (downloadId == -1) {
            // No release to download: report a failed download instead of polling forever
            this.downloadProgress.setValue(null);
            return;
        }
        NETWORK_IO.execute(() -> trackProgress(downloadId));
    }

    public MutableLiveData<DownloadStatus> getDownloadProgress() {
        return this.downloadProgress;
    }

    private void trackProgress(long downloadId) {
        DownloadManager downloadManager = getApplication().getSystemService(DownloadManager.class);
        DownloadManager.Query query = new DownloadManager.Query().setFilterById(downloadId);
        boolean finishDownload = false;
        while (!finishDownload) {
            // Add wait before querying download manager
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Timber.d(e, "Failed to wait before querying download manager.");
                Thread.currentThread().interrupt();
                this.downloadProgress.postValue(null);
                return;
            }
            // Query download manager
            try (Cursor cursor = downloadManager.query(query)) {
                if (!cursor.moveToFirst()) {
                    Timber.d("Download item was not found");
                    continue;
                }
                // Check download status
                int statusColumnIndex = cursor.getColumnIndex(COLUMN_STATUS);
                int status = cursor.getInt(statusColumnIndex);
                switch (status) {
                    case STATUS_FAILED:
                        finishDownload = true;
                        this.downloadProgress.postValue(null);
                        break;
                    case STATUS_RUNNING:
                        int totalSizeColumnIndex = cursor.getColumnIndex(COLUMN_TOTAL_SIZE_BYTES);
                        long total = cursor.getLong(totalSizeColumnIndex);
                        if (total > 0) {
                            int bytesDownloadedColumnIndex = cursor.getColumnIndex(COLUMN_BYTES_DOWNLOADED_SO_FAR);
                            long downloaded = cursor.getLong(bytesDownloadedColumnIndex);
                            this.downloadProgress.postValue(new PendingDownloadStatus(downloaded, total));
                        }
                        break;
                    case STATUS_SUCCESSFUL:
                        this.downloadProgress.postValue(new CompleteDownloadStatus());
                        finishDownload = true;
                        break;
                    default:
                        break;
                }
            }
        }
    }
}
