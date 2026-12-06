package org.adaway.model.update

import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.OkHttpClient
import okhttp3.Request
import org.adaway.helper.PreferenceHelper
import org.adaway.model.update.UpdateStore.Companion.getApkStore
import org.json.JSONException
import timber.log.Timber
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * This class is the model in charge of updating the application.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
class UpdateModel(private val context: Context) {
    private val versionInfo: VersionInfo = VersionInfo.get(context)
    private val client: OkHttpClient = buildHttpClient()
    private val _manifest: MutableStateFlow<Manifest?> = MutableStateFlow(null)
    private val _releases: MutableStateFlow<List<Manifest.Release>> = MutableStateFlow(emptyList())

    init {
        ApkUpdateService.syncPreferences(context)
    }

    /**
     * The current version code.
     */
    val versionCode: Int
        get() = versionInfo.code

    /**
     * The current version name.
     */
    val versionName: String
        get() = versionInfo.name

    /**
     * The last version manifest.
     */
    val manifest: StateFlow<Manifest?> = _manifest.asStateFlow()

    /**
     * The releases of the application found at the last check, newest version first.
     */
    val releases: StateFlow<List<Manifest.Release>> = _releases.asStateFlow()

    /**
     * The application update store.
     */
    val store: UpdateStore
        get() = getApkStore(context)

    /**
     * The application update channel.
     */
    val channel: String
        get() = if (PreferenceHelper.getIncludeBetaReleases(context)) "beta" else "stable"

    /**
     * Check if there is an update available.
     *
     * @return `true` if the releases could be checked, `false` otherwise (network error).
     */
    fun checkForUpdate(): Boolean {
        val manifest = downloadManifest()
        if (manifest != null) {
            _manifest.value = manifest
        }
        return manifest != null
    }

    private fun buildHttpClient(): OkHttpClient = OkHttpClient.Builder().build()

    private fun downloadManifest(): Manifest? {
        if (!versionInfo.isValid) {
            return null
        }
        val request = Request.Builder()
            .url(RELEASES_URL)
            .header("Accept", "application/vnd.github+json")
            .build()
        return try {
            client.newCall(request).execute().use { response ->
                val body = response.body
                if (response.isSuccessful) {
                    val includePrereleases = PreferenceHelper.getIncludeBetaReleases(context)
                    val json = body.string()
                    _releases.value = Manifest.listGitHubReleases(json, includePrereleases)
                    Manifest.fromGitHubReleases(json, versionInfo.code.toLong(), includePrereleases)
                } else {
                    null
                }
            }
        } catch (exception: IOException) {
            Timber.e(exception, "Unable to download manifest.")
            null
        } catch (exception: JSONException) {
            Timber.e(exception, "Unable to download manifest.")
            null
        }
    }

    /**
     * The listener of the update download progress.
     */
    fun interface DownloadListener {
        /**
         * Notify the download progress.
         *
         * @param downloaded The downloaded bytes.
         * @param total      The total bytes, `-1` if unknown.
         */
        fun onProgress(downloaded: Long, total: Long)
    }

    /**
     * Download the installer of the latest version, in the application cache.
     *
     * The installer is downloaded by the application itself instead of the system download manager
     * which could not resolve any host name while the VPN ad blocking was running on some devices.
     *
     * @param manifest The version to download.
     * @param listener The download progress listener.
     * @return The downloaded installer.
     * @throws IOException If the installer could not be downloaded or is not a valid update.
     */
    @Throws(IOException::class)
    fun download(manifest: Manifest, listener: DownloadListener): File {
        Timber.i("Downloading %s.", manifest.version)
        // Delete the installers of previous updates or attempts
        ApkDownloads.removeAll(context)
        val target = ApkDownloads.getFile(context, manifest.version)
        val partial = File("${target.path}${ApkDownloads.PARTIAL_SUFFIX}")
        val request = Request.Builder().url(manifest.downloadUrl).build()
        try {
            client.newCall(request).execute().use { response ->
                val body = response.body
                if (!response.isSuccessful) {
                    throw IOException("Failed to download ${manifest.downloadUrl}: HTTP ${response.code}")
                }
                val total = body.contentLength()
                body.byteStream().use { input ->
                    FileOutputStream(partial).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var downloaded = 0L
                        var notified = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            if (downloaded - notified >= 256 * 1024) {
                                listener.onProgress(downloaded, total)
                                notified = downloaded
                            }
                        }
                        listener.onProgress(downloaded, total)
                    }
                }
            }
        } catch (exception: IOException) {
            ApkDownloads.remove(partial)
            throw exception
        }
        // Check this is an update of this application before installing it
        val archiveInfo = context.packageManager.getPackageArchiveInfo(partial.path, 0)
        if (archiveInfo == null ||
            context.packageName != archiveInfo.packageName ||
            PackageInfoCompat.getLongVersionCode(archiveInfo) != manifest.versionCode.toLong()
        ) {
            ApkDownloads.remove(partial)
            throw IOException("The downloaded file is not the expected MinatoADB version.")
        }
        if (!partial.renameTo(target)) {
            ApkDownloads.remove(partial)
            throw IOException("Failed to save the installer $target")
        }
        Timber.i("Downloaded %s.", target)
        return target
    }

    private class VersionInfo(val code: Int, val name: String) {
        val isValid: Boolean
            get() = code > 0

        companion object {
            fun get(context: Context): VersionInfo = try {
                val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
                VersionInfo(
                    PackageInfoCompat.getLongVersionCode(packageInfo).toInt(),
                    packageInfo.versionName ?: ""
                )
            } catch (_: PackageManager.NameNotFoundException) {
                VersionInfo(0, "development")
            }
        }
    }

    companion object {
        /**
         * The releases of MinatoADB (the official AdAway update server offers another application).
         */
        private const val RELEASES_URL = "https://api.github.com/repos/20032773/minatoadb/releases?per_page=20"
    }
}
