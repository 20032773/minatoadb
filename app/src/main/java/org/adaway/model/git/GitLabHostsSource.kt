package org.adaway.model.git

import org.json.JSONArray
import org.json.JSONException
import timber.log.Timber
import java.net.MalformedURLException
import java.net.URL
import java.time.ZonedDateTime
import java.time.format.DateTimeParseException

/**
 * This class is a utility class to get information from GitLab hosts source hosting.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
class GitLabHostsSource @Throws(MalformedURLException::class) internal constructor(url: String) :
    GitHostsJsonApiSource() {
    /**
     * The GitLab owner name.
     */
    private val owner: String

    /**
     * The GitLab repository name.
     */
    private val repo: String

    /**
     * The GitLab reference name.
     */
    private val ref: String

    /**
     * The GitLab (hosts) file path.
     */
    private val path: String

    init {
        val parsedUrl = URL(url)
        val urlPath = parsedUrl.path
        val pathParts = urlPath.split("/")
        if (pathParts.size < 5) {
            throw MalformedURLException("The GitLab user content URL $url is not valid.")
        }
        owner = pathParts[1]
        repo = pathParts[2]
        ref = pathParts[4]
        path = pathParts.drop(5).joinToString("/")
    }

    override fun getCommitApiUrl(): String =
        "https://gitlab.com/api/v4/projects/$owner%2F$repo/repository/commits?path=$path&ref_name=$ref"

    @Throws(JSONException::class)
    override fun parseJsonBody(body: String): ZonedDateTime? {
        val commitArray = JSONArray(body)
        var date: ZonedDateTime? = null
        var i = 0
        while (i < commitArray.length() && date == null) {
            val commitItemObject = commitArray.getJSONObject(i)
            val dateString = commitItemObject.getString("committed_date")
            try {
                date = ZonedDateTime.parse(dateString)
            } catch (exception: DateTimeParseException) {
                Timber.w(exception, "Failed to parse commit date: $dateString.")
            }
            i++
        }
        return date
    }
}
