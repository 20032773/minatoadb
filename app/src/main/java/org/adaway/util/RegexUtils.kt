package org.adaway.util

import org.adaway.vpn.dns.NativeDns

/**
 * Hostname, wildcard hostname, and IP address validation backed by the Rust core (`minato_dns`).
 */
object RegexUtils {
    @JvmStatic
    fun isValidHostname(hostname: String?): Boolean {
        if (hostname.isNullOrEmpty()) return false
        return NativeDns.isValidHostname(hostname)
    }

    @JvmStatic
    fun isValidWildcardHostname(hostname: String?): Boolean {
        if (hostname.isNullOrEmpty()) return false
        return NativeDns.isValidWildcardHostname(hostname)
    }

    @JvmStatic
    fun isValidIP(ip: String?): Boolean {
        if (ip.isNullOrEmpty()) return false
        return NativeDns.parseIpAddress(ip) != null
    }

    @JvmStatic
    fun wildcardToRegex(wildcard: String): String {
        val regex = StringBuilder(wildcard.length + 2)
        regex.append('^')
        for (c in wildcard) {
            when (c) {
                '*' -> regex.append(".*")
                '?' -> regex.append('.')
                '(', ')', '[', ']', '$', '^', '.', '{', '}', '|', '\\' -> {
                    regex.append('\\').append(c)
                }
                else -> regex.append(c)
            }
        }
        regex.append('$')
        return regex.toString()
    }
}
