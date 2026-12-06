package org.adaway.ui.check

import java.net.IDN
import java.text.Normalizer
import java.util.Locale

/**
 * This object reads the domains typed in the domain check.
 */
object DomainNames {
    private val VALID_HOST = Regex("[a-z0-9_.-]+")

    /**
     * Normalize a typed domain: lower case, without scheme, path, port or wildcard, with the full
     * width characters of CJK input methods turned to ASCII and internationalized names to punycode
     * (as in the hosts sources).
     *
     * @param input The typed domain or URL.
     * @return The domain, an empty string if it is not a valid domain.
     */
    @JvmStatic
    fun normalize(input: String): String {
        var host = Normalizer.normalize(input, Normalizer.Form.NFKC)
            .replace('。', '.')
            .trim()
            .lowercase(Locale.ROOT)
            .substringAfter("://")
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
            .substringAfterLast('@')
        // Remove the port, but not from an IPv6 address
        if (host.count { it == ':' } == 1) {
            host = host.substringBefore(':')
        }
        host = host.removePrefix("*.").trimEnd('.')
        host = try {
            IDN.toASCII(host, IDN.ALLOW_UNASSIGNED).lowercase(Locale.ROOT)
        } catch (_: IllegalArgumentException) {
            return ""
        }
        // Only keep host names made of letters, digits, hyphens, underscores and dots
        return if (VALID_HOST.matches(host)) host else ""
    }

    /**
     * Get the list item hosts that can match a domain: itself and its parent subdomain wildcards.
     *
     * @param host The domain.
     * @return The list item hosts to look for.
     */
    @JvmStatic
    fun candidates(host: String): List<String> {
        val parents = generateSequence(host) { name ->
            name.substringAfter('.', "").ifEmpty { null }
        }.drop(1)
            // Never match a whole top level domain
            .takeWhile { it.contains('.') }
            .map { "*.$it" }
        return listOf(host) + parents
    }
}
