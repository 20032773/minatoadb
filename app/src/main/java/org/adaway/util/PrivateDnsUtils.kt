package org.adaway.util

import android.content.Context
import android.net.ConnectivityManager

/**
 * Detects Android "Private DNS" strict mode, which bypasses local VPN DNS filtering.
 */
object PrivateDnsUtils {
    @JvmStatic
    @Suppress("DEPRECATION")
    fun getStrictModeServer(context: Context): String? {
        val connectivityManager = context.getSystemService(ConnectivityManager::class.java) ?: return null
        for (network in connectivityManager.allNetworks) {
            val serverName = connectivityManager.getLinkProperties(network)?.privateDnsServerName
            if (!serverName.isNullOrEmpty()) {
                return serverName
            }
        }
        return null
    }
}
