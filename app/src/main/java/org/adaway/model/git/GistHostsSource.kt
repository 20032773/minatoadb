package org.adaway.model.git

import org.json.JSONException
import org.json.JSONObject
import timber.log.Timber
import java.net.MalformedURLException
import java.net.URL
import java.time.ZonedDateTime
import java.time.format.DateTimeParseException

/**
 * This class is a utility class to get information from GitHub gist hosting.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
class GistHostsSource @Throws(MalformedURLException::class) internal constructor(url: String) :
    GitHostsJsonApiSource() {
    /**
     * The gist identifier.
     */
    private val gistIdentifier: String

    init {
        val parsedUrl = URL(url)
        val path = parsedUrl.path
        val pathParts = path.split("/")
        if (pathParts.size < 3) {
            throw MalformedURLException("The GitHub gist URL $url is not valid.")
        }
        gistIdentifier = pathParts[2]
    }

    override fun getCommitApiUrl(): String =
        "https://api.github.com/gists/$gistIdentifier"

    @Throws(JSONException::class)
    override fun parseJsonBody(body: String): ZonedDateTime? {
        val gistObject = JSONObject(body)
        val dateString = gistObject.getString("updated_at")
        return try {
            ZonedDateTime.parse(dateString)
        } catch (exception: DateTimeParseException) {
            Timber.w(exception, "Failed to parse commit date: $dateString.")
            null
        }
    }
}
