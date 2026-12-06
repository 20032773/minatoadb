package org.adaway.model.git

import org.json.JSONArray
import org.json.JSONException
import timber.log.Timber
import java.net.MalformedURLException
import java.net.URL
import java.time.ZonedDateTime
import java.time.format.DateTimeParseException

/**
 * This class is a utility class to get information from GitHub repository hosting.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
class GitHubHostsSource @Throws(MalformedURLException::class) internal constructor(url: String) :
    GitHostsJsonApiSource() {
    /**
     * The GitHub owner name.
     */
    private val owner: String

    /**
     * The GitHub repository name.
     */
    private val repo: String

    /**
     * The GitHub blob (hosts file) path.
     */
    private val blobPath: String

    init {
        val parsedUrl = URL(url)
        val path = parsedUrl.path
        val pathParts = path.split("/")
        if (pathParts.size < 5) {
            throw MalformedURLException("The GitHub user content URL $url is not valid.")
        }
        owner = pathParts[1]
        repo = pathParts[2]
        blobPath = pathParts.drop(4).joinToString("/")
    }

    override fun getCommitApiUrl(): String =
        "https://api.github.com/repos/$owner/$repo/commits?per_page=1&path=$blobPath"

    @Throws(JSONException::class)
    override fun parseJsonBody(body: String): ZonedDateTime? {
        val commitArray = JSONArray(body)
        var date: ZonedDateTime? = null
        var i = 0
        while (i < commitArray.length() && date == null) {
            val commitItemObject = commitArray.getJSONObject(i)
            val commitObject = commitItemObject.getJSONObject("commit")
            val committerObject = commitObject.getJSONObject("committer")
            val dateString = committerObject.getString("date")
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
