package org.adaway.model.git

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException
import timber.log.Timber
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.ZonedDateTime

/**
 * This class is a utility class to get information from Git hosted hosts sources from JSON API.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
abstract class GitHostsJsonApiSource : GitHostsSource() {
    override fun getLastUpdate(): ZonedDateTime? = getLastUpdateFromApi(getCommitApiUrl())

    protected abstract fun getCommitApiUrl(): String

    protected fun getLastUpdateFromApi(commitApiUrl: String): ZonedDateTime? {
        val client = OkHttpClient()
        val request = Request.Builder().url(commitApiUrl).build()
        try {
            client.newCall(request).execute().use { response ->
                val body = response.body
                if (response.isSuccessful) {
                    return parseJsonBody(body.string())
                }
            }
        } catch (exception: UnknownHostException) {
            Timber.i(exception, "Unable to reach API backend.")
        } catch (exception: SocketTimeoutException) {
            Timber.i(exception, "Unable to reach API backend.")
        } catch (exception: IOException) {
            Timber.e(exception, "Unable to get commits from API.")
        } catch (exception: JSONException) {
            Timber.e(exception, "Unable to get commits from API.")
        }
        return null
    }

    @Throws(JSONException::class)
    protected abstract fun parseJsonBody(body: String): ZonedDateTime?
}
