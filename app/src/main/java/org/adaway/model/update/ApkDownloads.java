package org.adaway.model.update;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import androidx.core.content.FileProvider;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import timber.log.Timber;

/**
 * This class manages the application update installers (APK).
 * <p>
 * The installers are downloaded by the application itself in its cache, in an {@code updates}
 * folder: the system download manager could not resolve any host name while the VPN ad blocking
 * was running on some devices. They are listed to be deleted by hand and are cleaned up after each
 * update.
 */
public final class ApkDownloads {
    /**
     * The installers folder, in the application cache (see {@code res/xml/update_paths.xml}).
     */
    private static final String DIRECTORY = "updates";
    private static final String FILE_PREFIX = "MinatoADB-";
    private static final String FILE_SUFFIX = ".apk";
    /**
     * The suffix of an installer being downloaded.
     */
    static final String PARTIAL_SUFFIX = ".part";

    private ApkDownloads() {
    }

    /**
     * Get the installer file of a version.
     *
     * @param context The application context.
     * @param version The version name, like {@code 6.1.4-a17.9}.
     * @return The installer file (it may not exist).
     */
    static File getFile(Context context, String version) {
        File directory = new File(context.getCacheDir(), DIRECTORY);
        if (!directory.isDirectory() && !directory.mkdirs()) {
            Timber.w("Failed to create the update folder %s.", directory);
        }
        return new File(directory, FILE_PREFIX + version.replaceAll("[^0-9A-Za-z._-]", "_") + FILE_SUFFIX);
    }

    /**
     * List the update installers left on the device.
     *
     * @param context The application context.
     * @return The complete installers, newest version first.
     */
    public static List<Download> list(Context context) {
        List<Download> downloads = new ArrayList<>();
        File[] files = new File(context.getCacheDir(), DIRECTORY).listFiles();
        if (files == null) {
            return downloads;
        }
        for (File file : files) {
            String name = file.getName();
            if (!file.isFile() || !name.startsWith(FILE_PREFIX) || !name.endsWith(FILE_SUFFIX)) {
                continue;
            }
            String version = name.substring(FILE_PREFIX.length(), name.length() - FILE_SUFFIX.length());
            downloads.add(new Download(file, version, Manifest.getVersionCode(version), file.length(), file.lastModified()));
        }
        Collections.sort(downloads, (first, second) -> Integer.compare(second.versionCode, first.versionCode));
        return downloads;
    }

    /**
     * Delete update installers.
     *
     * @param files The installers to delete.
     * @return The number of deleted installers.
     */
    public static int remove(File... files) {
        int removed = 0;
        for (File file : files) {
            if (file.delete()) {
                removed++;
            }
        }
        return removed;
    }

    /**
     * Delete all the update installers: the downloaded ones and the partial ones.
     *
     * @param context The application context.
     * @return The number of deleted installers.
     */
    public static int removeAll(Context context) {
        int removed = 0;
        File[] files = new File(context.getCacheDir(), DIRECTORY).listFiles();
        if (files != null) {
            removed += remove(files);
        }
        Timber.i("Removed %d update installer(s).", removed);
        return removed;
    }

    /**
     * Open an installer with the package installer.
     *
     * @param context The context.
     * @param file    The installer to install.
     */
    public static void install(Context context, File file) {
        Uri uri = FileProvider.getUriForFile(context, context.getPackageName() + ".updates", file);
        Intent install = new Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(install);
    }

    /**
     * An update installer left on the device.
     */
    public static class Download {
        public final File file;
        /**
         * The version name, like {@code 6.1.4-a17.9}.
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

        Download(File file, String version, int versionCode, long size, long date) {
            this.file = file;
            this.version = version;
            this.versionCode = versionCode;
            this.size = size;
            this.date = date;
        }
    }
}
