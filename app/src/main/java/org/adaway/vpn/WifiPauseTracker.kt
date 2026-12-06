package org.adaway.vpn

import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkCapabilities.TRANSPORT_WIFI
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Handler
import org.adaway.helper.PreferenceHelper
import timber.log.Timber
import java.util.LinkedHashSet
import java.util.Locale

/**
 * This class follows the connected Wi-Fi network to pause the blocking on the networks chosen by
 * the user (like a home network that already blocks ads).
 *
 * Reading the Wi-Fi network name needs the location permission (all the time, as the VPN runs in
 * background) and the location to be enabled.
 */
class WifiPauseTracker internal constructor(
    private val context: Context,
    private val handler: Handler,
    private val listener: Listener
) {
    /**
     * The listener of the pause changes.
     */
    fun interface Listener {
        /**
         * Notify the blocking pause changed.
         *
         * @param pausedOn The Wi-Fi network name where the blocking is paused, `null` if not paused.
         */
        fun onWifiPauseChanged(pausedOn: String?)
    }

    private var callback: ConnectivityManager.NetworkCallback? = null

    /**
     * The connected Wi-Fi network name, `null` if unknown or not connected.
     */
    private var ssid: String? = null

    /**
     * The Wi-Fi network name where the blocking is paused, `null` if not paused.
     */
    internal var pausedOn: String? = null
        private set

    /**
     * Start following the Wi-Fi network, if the pause is enabled.
     */
    internal fun start() {
        stop()
        if (!PreferenceHelper.getVpnWifiPauseEnabled(context)) {
            update()
            return
        }
        val connectivityManager = context.getSystemService(ConnectivityManager::class.java)
        val request = NetworkRequest.Builder().addTransportType(TRANSPORT_WIFI).build()
        val locationCallback = LocationCallback()
        callback = locationCallback
        try {
            connectivityManager.registerNetworkCallback(request, locationCallback, handler)
        } catch (e: RuntimeException) {
            Timber.w(e, "Failed to follow the Wi-Fi network.")
            callback = null
        }
    }

    /**
     * Stop following the Wi-Fi network.
     */
    internal fun stop() {
        callback?.let { cb ->
            try {
                context.getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(cb)
            } catch (e: RuntimeException) {
                Timber.d(e, "Wi-Fi network callback was not registered.")
            }
            callback = null
        }
        ssid = null
    }

    private fun setSsid(ssid: String?) {
        this.ssid = ssid
        update()
    }

    private fun update() {
        var paused: String? = null
        val currentSsid = ssid
        if (currentSsid != null && PreferenceHelper.getVpnWifiPauseEnabled(context)) {
            val lowerCurrent = currentSsid.lowercase(Locale.ROOT)
            for (name in parseSsids(PreferenceHelper.getVpnWifiPauseSsids(context))) {
                if (name.lowercase(Locale.ROOT) == lowerCurrent) {
                    paused = currentSsid
                    break
                }
            }
        }
        if (paused != pausedOn) {
            Timber.i("Blocking %s on Wi-Fi network.", if (paused == null) "resumed" else "paused")
            pausedOn = paused
            listener.onWifiPauseChanged(paused)
        }
    }

    /**
     * The Wi-Fi callback including the network name.
     */
    private inner class LocationCallback :
        ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {

        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            val info = capabilities.transportInfo
            setSsid(if (info is WifiInfo) cleanSsid(info.ssid) else null)
        }

        override fun onLost(network: Network) {
            setSsid(null)
        }
    }

    companion object {
        private val SSID_SPLIT_REGEX = Regex("[\\n,]")

        /**
         * Parse the Wi-Fi network names typed by the user.
         *
         * @param ssids The network names, one per line (or separated by commas).
         * @return The network names.
         */
        @JvmStatic
        fun parseSsids(ssids: String?): Set<String> {
            val names = LinkedHashSet<String>()
            if (ssids == null) {
                return names
            }
            for (name in ssids.split(SSID_SPLIT_REGEX)) {
                val trimmed = name.trim()
                if (trimmed.isNotEmpty()) {
                    names.add(trimmed)
                }
            }
            return names
        }

        /**
         * Clean a Wi-Fi network name read from the system.
         *
         * @param ssid The network name, quoted if it is UTF-8.
         * @return The network name, `null` if unknown.
         */
        @JvmStatic
        fun cleanSsid(ssid: String?): String? {
            if (ssid.isNullOrEmpty() || WifiManager.UNKNOWN_SSID == ssid) {
                return null
            }
            if (ssid.length >= 2 && ssid.startsWith("\"") && ssid.endsWith("\"")) {
                return ssid.substring(1, ssid.length - 1)
            }
            return ssid
        }

        /**
         * Get the name of the connected Wi-Fi network (needs the location permission).
         *
         * @param context The context.
         * @return The network name, `null` if unknown or not connected.
         */
        // getConnectionInfo() is deprecated for network callbacks, which are used when available
        @Suppress("DEPRECATION")
        @JvmStatic
        fun getCurrentSsid(context: Context): String? {
            val wifiManager = context.applicationContext.getSystemService(WifiManager::class.java)
                ?: return null
            return try {
                val info = wifiManager.connectionInfo
                if (info == null) null else cleanSsid(info.ssid)
            } catch (e: RuntimeException) {
                Timber.w(e, "Failed to read the Wi-Fi network name.")
                null
            }
        }

        /**
         * Check whether the location permission needed to read the Wi-Fi network names is granted.
         *
         * @param context The context.
         * @return `true` if the permission is granted.
         */
        @JvmStatic
        fun hasPermission(context: Context): Boolean =
            context.checkSelfPermission(ACCESS_FINE_LOCATION) == PERMISSION_GRANTED
    }
}
