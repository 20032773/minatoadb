package org.adaway.model.update;

import static android.app.DownloadManager.COLUMN_ID;
import static android.app.DownloadManager.COLUMN_LAST_MODIFIED_TIMESTAMP;
import static android.app.DownloadManager.COLUMN_STATUS;
import static android.app.DownloadManager.COLUMN_TITLE;
import static android.app.DownloadManager.STATUS_PENDING;
import static android.app.DownloadManager.STATUS_RUNNING;
import static android.app.DownloadManager.STATUS_SUCCESSFUL;

import android.app.DownloadManager;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import androidx.annotation.Nullable;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import timber.log.Timber;

/**
 * This class manages the application update installers (APK) downloaded with the system download
 * manager. The download manager keeps them in its cache after installation, so they are listed
 * to be deleted by hand and are cleaned up after each update.
 */
public final class ApkDownloads {
    /**
     * The title prefix of the update downloads (see {@link UpdateModel}).
     */
    static final String TITLE_PREFIX = "AdAway ";

    private ApkDownloads() {
    }

    /**
     * List the update installers left on the device.
     *
     * @param context The application context.
     * @return The successfully downloaded installers whose file still exists.
     */
    public static List<Download> list(Context context) {
        List<Download> downloads = new ArrayList<>();
        DownloadManager downloadManager = context.getSystemService(DownloadManager.class);
        if (downloadManager == null) {
            return downloads;
        }
        // The download manager only returns the downloads of this application
        DownloadManager.Query query = new DownloadManager.Query().setFilterByStatus(STATUS_SUCCESSFUL);
        try (Cursor cursor = downloadManager.query(query)) {
            if (cursor == null) {
                return downloads;
            }
            int idColumn = cursor.getColumnIndex(COLUMN_ID);
            int titleColumn = cursor.getColumnIndex(COLUMN_TITLE);
            int dateColumn = cursor.getColumnIndex(COLUMN_LAST_MODIFIED_TIMESTAMP);
            while (cursor.moveToNext()) {
                String title = cursor.getString(titleColumn);
                if (title == null || !title.startsWith(TITLE_PREFIX)) {
                    continue;
                }
                long id = cursor.getLong(idColumn);
                long size = getFileSize(downloadManager, id);
                if (size < 0) {
                    continue;
                }
                String version = title.substring(TITLE_PREFIX.length()).trim();
                downloads.add(new Download(id, version, Manifest.getVersionCode(version), size, cursor.getLong(dateColumn)));
            }
        } catch (RuntimeException exception) {
            Timber.w(exception, "Failed to list the update downloads.");
        }
        return downloads;
    }

    /**
     * Delete the given update installers (the download entries and their files).
     *
     * @param context The application context.
     * @param ids     The download identifiers.
     * @return The number of deleted downloads.
     */
    public static int remove(Context context, long... ids) {
        DownloadManager downloadManager = context.getSystemService(DownloadManager.class);
        if (downloadManager == null || ids.length == 0) {
            return 0;
        }
        return downloadManager.remove(ids);
    }

    /**
     * Delete all the update downloads that are not in progress: installed, left or failed ones.
     *
     * @param context The application context.
     * @return The number of deleted downloads.
     */
    public static int removeAll(Context context) {
        DownloadManager downloadManager = context.getSystemService(DownloadManager.class);
        if (downloadManager == null) {
            return 0;
        }
        List<Long> ids = new ArrayList<>();
        try (Cursor cursor = downloadManager.query(new DownloadManager.Query())) {
            if (cursor == null) {
                return 0;
            }
            int idColumn = cursor.getColumnIndex(COLUMN_ID);
            int titleColumn = cursor.getColumnIndex(COLUMN_TITLE);
            int statusColumn = cursor.getColumnIndex(COLUMN_STATUS);
            while (cursor.moveToNext()) {
                String title = cursor.getString(titleColumn);
                int status = cursor.getInt(statusColumn);
                if (title != null && title.startsWith(TITLE_PREFIX)
                        && status != STATUS_RUNNING && status != STATUS_PENDING) {
                    ids.add(cursor.getLong(idColumn));
                }
            }
        } catch (RuntimeException exception) {
            Timber.w(exception, "Failed to list the update downloads to remove.");
            return 0;
        }
        long[] idArray = new long[ids.size()];
        for (int i = 0; i < idArray.length; i++) {
            idArray[i] = ids.get(i);
        }
        int removed = remove(context, idArray);
        Timber.i("Removed %d update download(s).", removed);
        return removed;
    }

    /**
     * Get the content URI of a downloaded installer, to install it.
     *
     * @param context The application context.
     * @param id      The download identifier.
     * @return The installer URI, {@code null} if not available.
     */
    @Nullable
    public static Uri getUri(Context context, long id) {
        DownloadManager downloadManager = context.getSystemService(DownloadManager.class);
        return downloadManager == null ? null : downloadManager.getUriForDownloadedFile(id);
    }

    private static long getFileSize(DownloadManager downloadManager, long id) {
        try (ParcelFileDescriptor descriptor = downloadManager.openDownloadedFile(id)) {
            return descriptor.getStatSize();
        } catch (FileNotFoundException exception) {
            // The system already purged the file from its cache
            return -1;
        } catch (IOException | RuntimeException exception) {
            Timber.d(exception, "Failed to read the size of download %d.", id);
            return -1;
        }
    }

    /**
     * An update installer left on the device.
     */
    public static class Download {
        public final long id;
        /**
         * The version name, like {@code 6.1.4-a17.7}.
         */
        public final String version;
        /**
         * The version code, {@code 0} if unknown.
         */
        public final int versionCode;
        /**
         * The file size (in bytes).
         */
        public final long size;
        /**
         * The download date (in milliseconds since the epoch).
         */
        public final long date;

        Download(long id, String version, int versionCode, long size, long date) {
            this.id = id;
            this.version = version;
            this.versionCode = versionCode;
            this.size = size;
            this.date = date;
        }
    }
}
