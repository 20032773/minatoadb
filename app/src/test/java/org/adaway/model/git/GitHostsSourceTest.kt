package org.adaway.model.git

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.net.MalformedURLException

/**
 * This class tests the git hosted source behavior.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
@RunWith(Parameterized::class)
class GitHostsSourceTest(
    private val label: String,
    private val url: String,
    private val expectedClass: Class<*>
) {
    /**
     * Check the source is well detected as git hosted.
     */
    @Test
    fun testIsHostedOnGit() {
        assertTrue(
            "Git hosting for $label was not detected",
            GitHostsSource.isHostedOnGit(url)
        )
    }

    /**
     * Check to retrieve the last update date.
     * Requires a network connection to the source.
     */
    @Test
    fun testLastUpdateFetch() {
        try {
            val source = GitHostsSource.getSource(url)
            assertTrue(
                "Invalid git hosting strategy for $label",
                expectedClass.isInstance(source)
            )
            val lastUpdate = source.getLastUpdate()
            assertNotNull(
                "Failed to get last modified date of $label host file",
                lastUpdate
            )
        } catch (e: MalformedURLException) {
            fail(e.message)
        }
    }

    companion object {
        private const val GITHUB_HOST =
            "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts"
        private const val GIST_HOST =
            "https://gist.githubusercontent.com/PerfectSlayer/a552900539d10271542063d67424b467/raw/56aabad791fbd085f4b9c5051a1dfa76b9a9d748/hosts"
        private const val GITLAB_HOST =
            "https://gitlab.com/quidsup/notrack-blocklists/raw/master/notrack-blocklist.txt"

        @JvmStatic
        @Parameterized.Parameters
        fun data(): Collection<Array<Any>> = listOf(
            arrayOf("GitHub", GITHUB_HOST, GitHubHostsSource::class.java),
            arrayOf("Gist", GIST_HOST, GistHostsSource::class.java),
            arrayOf("GitLab", GITLAB_HOST, GitLabHostsSource::class.java)
        )
    }
}
