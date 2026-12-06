package org.adaway.model.source

import android.content.Context
import android.content.Context.CONNECTIVITY_SERVICE
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.provider.DocumentsContract.Document.COLUMN_LAST_MODIFIED
import androidx.annotation.StringRes
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.Cache
import okhttp3.OkHttpClient
import okhttp3.Request
import org.adaway.R
import org.adaway.db.AppDatabase
import org.adaway.db.converter.ZonedDateTimeConverter
import org.adaway.db.dao.HostEntryDao
import org.adaway.db.dao.HostListItemDao
import org.adaway.db.dao.HostsSourceDao
import org.adaway.db.entity.HostsSource
import org.adaway.db.entity.SourceType
import org.adaway.model.error.HostError.DOWNLOAD_FAILED
import org.adaway.model.error.HostError.NO_CONNECTION
import org.adaway.model.error.HostErrorException
import org.adaway.model.git.GitHostsSource
import timber.log.Timber
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection.HTTP_NOT_MODIFIED
import java.net.MalformedURLException
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME
import java.time.format.DateTimeParseException
import java.time.format.FormatStyle.MEDIUM
import java.time.temporal.ChronoUnit.WEEKS
import java.util.concurrent.TimeUnit.SECONDS

/**
 * This class is the model to represent hosts source management.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
class SourceModel(private val context: Context) {
    private val database: AppDatabase
    private val hostsSourceDao: HostsSourceDao
    private val hostListItemDao: HostListItemDao
    private val hostEntryDao: HostEntryDao
    private val _updateAvailable: MutableStateFlow<Boolean> = MutableStateFlow(false)
    private val _state: MutableStateFlow<String> = MutableStateFlow("")
    @Volatile
    private var cachedHttpClient: OkHttpClient? = null

    init {
        database = AppDatabase.getInstance(context)
        hostsSourceDao = database.hostsSourceDao()
        hostListItemDao = database.hostsListItemDao()
        hostEntryDao = database.hostEntryDao()
        SourceUpdateService.syncPreferences(context)
    }

    /**
     * Get the model state.
     *
     * @return The model state.
     */
    val state: StateFlow<String> = _state.asStateFlow()

    /**
     * Get the update available status.
     *
     * @return `true` if source update is available, `false` otherwise.
     */
    val isUpdateAvailable: StateFlow<Boolean> = _updateAvailable.asStateFlow()

    /**
     * Check if there is update available for hosts sources.
     *
     * @throws HostErrorException If the hosts sources could not be checked.
     */
    @Throws(HostErrorException::class)
    fun checkForUpdate(): Boolean {
        if (isDeviceOffline()) {
            throw HostErrorException(NO_CONNECTION)
        }
        var updateAvailable = false
        val sources = hostsSourceDao.getEnabled()
        if (sources.isEmpty()) {
            _updateAvailable.value = false
            return false
        }
        setState(R.string.status_check)
        for (source in sources) {
            val lastModifiedLocal = source.localModificationDate
            setState(R.string.status_check_source, source.label)
            val lastModifiedOnline = getHostsSourceLastUpdate(source)
            Timber.d("lastModifiedLocal: %s", dateToString(lastModifiedLocal))
            Timber.d("lastModifiedOnline: %s", dateToString(lastModifiedOnline))
            hostsSourceDao.updateOnlineModificationDate(source.id, lastModifiedOnline)
            if (lastModifiedOnline == null) {
                val lastWeek = ZonedDateTime.now().minus(1, WEEKS)
                if (lastModifiedLocal != null && lastModifiedLocal.isBefore(lastWeek)) {
                    updateAvailable = true
                }
            } else {
                if (lastModifiedLocal == null || lastModifiedOnline.isAfter(lastModifiedLocal)) {
                    updateAvailable = true
                }
            }
        }
        Timber.d("Update check result: %s.", updateAvailable)
        if (updateAvailable) {
            setState(R.string.status_update_available)
        } else {
            setState(R.string.status_no_update_found)
        }
        _updateAvailable.value = updateAvailable
        return updateAvailable
    }

    private fun dateToString(zonedDateTime: ZonedDateTime?): String {
        if (zonedDateTime == null) {
            return "not defined"
        }
        val dateTimeFormatter = DateTimeFormatter.ofLocalizedDateTime(MEDIUM)
        return "$zonedDateTime (${zonedDateTime.format(dateTimeFormatter)})"
    }

    private fun isDeviceOffline(): Boolean {
        val connectivityManager = context.getSystemService(CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val capabilities = connectivityManager.getNetworkCapabilities(connectivityManager.activeNetwork)
        return capabilities == null || !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun getHostsSourceLastUpdate(source: HostsSource): ZonedDateTime? = when (source.type) {
        SourceType.URL -> getUrlLastUpdate(source)
        SourceType.FILE -> getFileLastUpdate(Uri.parse(source.url))
        else -> null
    }

    private fun getUrlLastUpdate(source: HostsSource): ZonedDateTime? {
        val url = source.url
        Timber.v("Checking url last update for source: %s.", url)
        if (GitHostsSource.isHostedOnGit(url)) {
            return try {
                GitHostsSource.getSource(url).getLastUpdate()
            } catch (e: MalformedURLException) {
                Timber.w(e, "Failed to get Git last commit for url %s.", url)
                null
            }
        }
        val request = getRequestFor(source).head().build()
        return try {
            getHttpClient().newCall(request).execute().use { response ->
                val lastModified = response.header(LAST_MODIFIED_HEADER)
                if (lastModified == null) {
                    if (response.code == HTTP_NOT_MODIFIED) source.onlineModificationDate else null
                } else {
                    ZonedDateTime.parse(lastModified, RFC_1123_DATE_TIME)
                }
            }
        } catch (e: IOException) {
            Timber.e(e, "Exception while fetching last modified date of source %s.", url)
            null
        } catch (e: DateTimeParseException) {
            Timber.e(e, "Exception while fetching last modified date of source %s.", url)
            null
        }
    }

    private fun getFileLastUpdate(fileUri: Uri): ZonedDateTime? {
        val contentResolver = context.contentResolver
        return try {
            contentResolver.query(fileUri, null, null, null, null).use { cursor ->
                if (cursor == null || !cursor.moveToFirst()) {
                    Timber.w("The content resolver could not find %s.", fileUri)
                    return null
                }
                val columnIndex = cursor.getColumnIndex(COLUMN_LAST_MODIFIED)
                if (columnIndex == -1) {
                    Timber.w("The content resolver does not support last modified column %s.", fileUri)
                    return null
                }
                ZonedDateTimeConverter.fromTimestamp(cursor.getLong(columnIndex))
            }
        } catch (e: SecurityException) {
            Timber.i(e, "The SAF permission was removed.")
            null
        }
    }

    /**
     * Retrieve all hosts sources files to copy into a private local file.
     *
     * @throws HostErrorException If the hosts sources could not be downloaded.
     */
    @Throws(HostErrorException::class)
    fun retrieveHostsSources() {
        if (isDeviceOffline()) {
            throw HostErrorException(NO_CONNECTION)
        }
        setState(R.string.status_retrieve)
        var numberOfCopies = 0
        var numberOfFailedCopies = 0
        val now = ZonedDateTime.now()
        for (source in hostsSourceDao.getAll()) {
            val sourceId = source.id
            if (!source.isEnabled) {
                hostListItemDao.clearSourceHosts(sourceId)
                hostsSourceDao.clearProperties(sourceId)
                continue
            }
            val onlineModificationDate = getHostsSourceLastUpdate(source) ?: now
            var localModificationDate = source.localModificationDate
            if (localModificationDate != null && localModificationDate.isAfter(onlineModificationDate)) {
                Timber.i("Skip source %s: no update.", source.label)
                continue
            }
            numberOfCopies++
            try {
                when (source.type) {
                    SourceType.URL -> downloadHostSource(source)
                    SourceType.FILE -> readSourceFile(source)
                    else -> Timber.w("Hosts source type is not supported.")
                }
                localModificationDate = if (onlineModificationDate.isAfter(now)) onlineModificationDate else now
                hostsSourceDao.updateModificationDates(sourceId, localModificationDate, onlineModificationDate)
                hostsSourceDao.updateSize(sourceId)
            } catch (e: IOException) {
                Timber.w(e, "Failed to retrieve host source %s.", source.url)
                numberOfFailedCopies++
            }
        }
        if (numberOfCopies == numberOfFailedCopies && numberOfCopies != 0) {
            throw HostErrorException(DOWNLOAD_FAILED)
        }
        syncHostEntries()
        _updateAvailable.value = false
    }

    /**
     * Synchronize hosts entries from current source states.
     */
    fun syncHostEntries() {
        setState(R.string.status_sync_database)
        hostEntryDao.sync()
    }

    @Synchronized
    private fun getHttpClient(): OkHttpClient {
        var client = cachedHttpClient
        if (client == null) {
            val cacheDir = File(context.cacheDir, HTTP_CACHE_DIR).apply { mkdirs() }
            client = OkHttpClient.Builder()
                .cache(Cache(cacheDir, CACHE_SIZE))
                .connectTimeout(15, SECONDS)
                .readTimeout(30, SECONDS)
                .build()
            cachedHttpClient = client
        }
        return client
    }

    private fun getRequestFor(source: HostsSource): Request.Builder {
        var request = Request.Builder().url(source.url)
        // Only make the request conditional if the source content was already downloaded
        val localModificationDate = source.localModificationDate ?: return request
        val entityTag = source.entityTag
        if (entityTag != null) {
            request = request.header(IF_NONE_MATCH_HEADER, entityTag)
        }
        // Compare to the time of the last download: the online modification date is refreshed by
        // update checks, so servers would answer "not modified" to an update not downloaded yet
        val lastDownload = localModificationDate.withZoneSameInstant(ZoneOffset.UTC).format(RFC_1123_DATE_TIME)
        return request.header(IF_MODIFIED_SINCE_HEADER, lastDownload)
    }

    @Throws(IOException::class)
    private fun downloadHostSource(source: HostsSource) {
        val hostsFileUrl = source.url
        Timber.v("Downloading hosts file: %s.", hostsFileUrl)
        setState(R.string.status_download_source, hostsFileUrl)
        val request = getRequestFor(source).build()
        try {
            getHttpClient().newCall(request).execute().use { response ->
                if (response.code == HTTP_NOT_MODIFIED) {
                    Timber.d("Source %s was not updated since last fetch.", source.url)
                    return
                }
                var entityTag = response.header(ENTITY_TAG_HEADER)
                if (entityTag != null) {
                    if (entityTag.startsWith(WEAK_ENTITY_TAG_PREFIX)) {
                        entityTag = entityTag.substring(WEAK_ENTITY_TAG_PREFIX.length)
                    }
                    hostsSourceDao.updateEntityTag(source.id, entityTag)
                }
                response.body.byteStream().use { inputStream ->
                    parseSourceInputStream(source, inputStream)
                }
            }
        } catch (e: IOException) {
            throw IOException("Exception while downloading hosts file from $hostsFileUrl.", e)
        }
    }

    @Throws(IOException::class)
    private fun readSourceFile(hostsSource: HostsSource) {
        val hostsFileUrl = hostsSource.url
        val fileUri = Uri.parse(hostsFileUrl)
        Timber.v("Reading hosts source file: %s.", hostsFileUrl)
        setState(R.string.status_read_source, hostsFileUrl)
        try {
            val inputStream = context.contentResolver.openInputStream(fileUri)
                ?: throw IOException("Could not open input stream for $hostsFileUrl.")
            inputStream.use { stream ->
                parseSourceInputStream(hostsSource, stream)
            }
        } catch (e: IOException) {
            throw IOException("Error while reading hosts file from $hostsFileUrl.", e)
        }
    }

    @Throws(IOException::class)
    private fun parseSourceInputStream(hostsSource: HostsSource, inputStream: InputStream) {
        setState(R.string.status_parse_source, hostsSource.label)
        val startTime = System.currentTimeMillis()
        // Wrap clear + streaming insert in a single transaction so mid-download I/O errors
        // automatically roll back and preserve the previous valid rules for this source.
        var streamError: IOException? = null
        try {
            database.runInTransaction {
                try {
                    SourceLoader(hostsSource).parse(inputStream, hostListItemDao)
                } catch (e: IOException) {
                    streamError = e
                    throw RollbackForIoException()
                }
            }
        } catch (_: RollbackForIoException) {
            throw streamError!!
        }
        val endTime = System.currentTimeMillis()
        Timber.i("Parsed %s in %ds", hostsSource.url, (endTime - startTime) / 1000)
    }

    private class RollbackForIoException : RuntimeException()

    /**
     * Enable all hosts sources, except the optional built-in ones the user has to pick.
     *
     * @return `true` if at least one source was updated, `false` otherwise.
     */
    fun enableAllSources(): Boolean {
        var updated = false
        for (source in hostsSourceDao.getAll()) {
            if (!source.isEnabled && !AppDatabase.isOptionalBuiltinSource(source.url)) {
                hostsSourceDao.toggleEnabled(source)
                updated = true
            }
        }
        return updated
    }

    private fun setState(@StringRes stateResId: Int, vararg details: Any) {
        val state = context.getString(stateResId, *details)
        Timber.d("Source model state: %s.", state)
        _state.value = state
    }

    companion object {
        /**
         * The HTTP client cache size (100Mo).
         */
        private const val CACHE_SIZE = 100L * 1024L * 1024L
        private const val HTTP_CACHE_DIR = "hosts_http_cache"
        private const val LAST_MODIFIED_HEADER = "Last-Modified"
        private const val IF_NONE_MATCH_HEADER = "If-None-Match"
        private const val IF_MODIFIED_SINCE_HEADER = "If-Modified-Since"
        private const val ENTITY_TAG_HEADER = "ETag"
        private const val WEAK_ENTITY_TAG_PREFIX = "W/"
    }
}
