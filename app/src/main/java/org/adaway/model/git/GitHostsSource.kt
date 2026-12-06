package org.adaway.model.git

import java.net.MalformedURLException
import java.time.ZonedDateTime

/**
 * This class is a utility class to get information from Git hosted hosts sources.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
abstract class GitHostsSource {
    /**
     * Get last update of the hosts file.
     *
     * @return The last update date, `null` if the date could not be retrieved.
     */
    abstract fun getLastUpdate(): ZonedDateTime?

    companion object {
        /**
         * The GitHub repository URL.
         */
        private const val GITHUB_REPO_URL = "https://raw.githubusercontent.com/"

        /**
         * The GitHub gist URL.
         */
        private const val GITHUB_GIST_URL = "https://gist.githubusercontent.com"

        /**
         * The GitLab URL.
         */
        private const val GITLAB_URL = "https://gitlab.com/"

        /**
         * Check if a hosts file url is hosted on Git hosting.
         *
         * @param url The url to check.
         * @return `true` if the hosts file is hosted on Git hosting, `false` otherwise.
         */
        @JvmStatic
        fun isHostedOnGit(url: String): Boolean =
            url.startsWith(GITHUB_REPO_URL) ||
                url.startsWith(GITHUB_GIST_URL) ||
                url.startsWith(GITLAB_URL)

        /**
         * Get the Git hosts source.
         *
         * @param url The URL to get source from.
         * @return The Git hosts source.
         * @throws MalformedURLException If the URL is not a supported Git hosting URL.
         */
        @JvmStatic
        @Throws(MalformedURLException::class)
        fun getSource(url: String): GitHostsSource = when {
            url.startsWith(GITHUB_REPO_URL) -> GitHubHostsSource(url)
            url.startsWith(GITHUB_GIST_URL) -> GistHostsSource(url)
            url.startsWith(GITLAB_URL) -> GitLabHostsSource(url)
            else -> throw MalformedURLException("URL is not a supported Git hosting URL")
        }
    }
}
