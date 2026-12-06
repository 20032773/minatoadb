package org.adaway.model.update

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import timber.log.Timber
import java.io.File

/**
 * This object manages the application update installers (APK).
 *
 * The installers are downloaded by the application itself in its cache, in an `updates`
 * folder: the system download manager could not resolve any host name while the VPN ad blocking
 * was running on some devices. They are listed to be deleted by hand and are cleaned up after each
 * update.
 */
object ApkDownloads {
    /**
     * The installers folder, in the application cache (see `res/xml/update_paths.xml`).
     */
    private const val DIRECTORY = "updates"
    private const val FILE_PREFIX = "MinatoADB-"
    private const val FILE_SUFFIX = ".apk"

    /**
     * The suffix of an installer being downloaded.
     */
    internal const val PARTIAL_SUFFIX = ".part"

    /**
     * Get the installer file of a version.
     *
     * @param context The application context.
     * @param version The version name, like `6.1.4-a17.9`.
     * @return The installer file (it may not exist).
     */
    internal fun getFile(context: Context, version: String): File {
        val directory = File(context.cacheDir, DIRECTORY)
        if (!directory.isDirectory && !directory.mkdirs()) {
            Timber.w("Failed to create the update folder %s.", directory)
        }
        val sanitized = version.replace(Regex("[^0-9A-Za-z._-]"), "_")
        return File(directory, "$FILE_PREFIX$sanitized$FILE_SUFFIX")
    }

    /**
     * List the update installers left on the device.
     *
     * @param context The application context.
     * @return The complete installers, newest version first.
     */
    @JvmStatic
    fun list(context: Context): List<Download> {
        val downloads = mutableListOf<Download>()
        val files = File(context.cacheDir, DIRECTORY).listFiles() ?: return downloads
        for (file in files) {
            val name = file.name
            if (!file.isFile || !name.startsWith(FILE_PREFIX) || !name.endsWith(FILE_SUFFIX)) {
                continue
            }
            val version = name.substring(FILE_PREFIX.length, name.length - FILE_SUFFIX.length)
            downloads.add(
                Download(file, version, Manifest.getVersionCode(version), file.length(), file.lastModified())
            )
        }
        downloads.sortByDescending { it.versionCode }
        return downloads
    }

    /**
     * Delete update installers.
     *
     * @param files The installers to delete.
     * @return The number of deleted installers.
     */
    @JvmStatic
    fun remove(vararg files: File): Int {
        var removed = 0
        for (file in files) {
            if (file.delete()) {
                removed++
            }
        }
        return removed
    }

    /**
     * Delete all the update installers: the downloaded ones and the partial ones.
     *
     * @param context The application context.
     * @return The number of deleted installers.
     */
    @JvmStatic
    fun removeAll(context: Context): Int {
        var removed = 0
        val files = File(context.cacheDir, DIRECTORY).listFiles()
        if (files != null) {
            removed += remove(*files)
        }
        Timber.i("Removed %d update installer(s).", removed)
        return removed
    }

    /**
     * Open an installer with the package installer.
     *
     * @param context The context.
     * @param file    The installer to install.
     */
    @JvmStatic
    fun install(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", file)
        val install = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(install)
    }

    /**
     * An update installer left on the device.
     */
    class Download internal constructor(
        @JvmField val file: File,
        /**
         * The version name, like `6.1.4-a17.9`.
         */
        @JvmField val version: String,
        /**
         * The version code, `0` if unknown.
         */
        @JvmField val versionCode: Int,
        /**
         * The file size (in bytes).
         */
        @JvmField val size: Long,
        /**
         * The download date (in milliseconds since the epoch).
         */
        @JvmField val date: Long
    )
}
