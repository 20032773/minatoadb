package org.adaway.vpn.worker

import android.content.Context
import org.adaway.vpn.VpnServiceControls
import timber.log.Timber
import java.net.NetworkInterface
import java.net.SocketException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * This class monitors the VPN network interface is still up while the VPN is running.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
class VpnConnectionMonitor internal constructor(
    /**
     * The application context.
     */
    private val context: Context
) {
    /**
     * Whether the monitor is running (`true` if running, `false` if stopped).
     */
    private val running = AtomicBoolean(true)

    /**
     * The network interface to monitor (`null` if not initialized).
     */
    @Volatile
    private var networkInterface: NetworkInterface? = null

    /**
     * Initialize the monitor once the VPN connection is up.
     */
    internal fun initialize() {
        Timber.d("Initializing connection monitor…")
        try {
            val found = findVpnNetworkInterface()
            networkInterface = found
            Timber.d("Connection monitor initialized to watch interface %s.", found.name)
        } catch (e: IllegalStateException) {
            // Do not fail the tunnel for the monitor: it will not check anything until the next one
            Timber.w(e, "Failed to find the VPN network interface to monitor.")
            networkInterface = null
        }
    }

    /**
     * Monitor the VPN network interface is still there while the VPN is running.
     *
     * The interface presence is checked by listing the interfaces again: the
     * [NetworkInterface.isUp] check of a cached interface fails with `ENODEV` on some
     * devices (ColorOS) while the tunnel is fine, which restarted the VPN every 10 seconds. Any
     * failure to check is considered as up, only a tunnel interface really gone restarts the VPN.
     */
    internal fun monitor() {
        // Each worker starts a new monitoring loop, so re-arm the monitor after a previous stop
        running.set(true)
        while (running.get()) {
            try {
                Thread.sleep(CONNECTION_CHECK_DELAY_MS)
            } catch (_: InterruptedException) {
                Timber.d("Stop monitoring.")
                Thread.currentThread().interrupt()
                return
            }
            val monitored = networkInterface
            if (running.get() && monitored != null && !isAnyTunnelInterfacePresent()) {
                stop()
                Timber.i("VPN network interface %s is gone. Reconnecting VPN…", monitored.name)
                VpnServiceControls.reconnect(context)
                // The restarted worker will run its own monitor
                return
            }
        }
    }

    /**
     * Reset the connection monitor if the VPN connection changed.
     */
    internal fun reset() {
        networkInterface = null
    }

    /**
     * Stop the monitor.
     */
    internal fun stop() {
        running.set(false)
    }

    companion object {
        private const val CONNECTION_CHECK_DELAY_MS = 10_000L
        private val TUNNEL_PATTERN = Regex("tun([0-9]+)")

        private fun findVpnNetworkInterface(): NetworkInterface {
            return try {
                var vpnNetworkInterface: NetworkInterface? = null
                val networkInterfaces = NetworkInterface.getNetworkInterfaces()
                while (networkInterfaces != null && networkInterfaces.hasMoreElements()) {
                    val networkInterface = networkInterfaces.nextElement()
                    vpnNetworkInterface = pickLastVpnNetworkInterface(vpnNetworkInterface, networkInterface)
                }
                vpnNetworkInterface ?: throw IllegalStateException("Failed to find a network interface.")
            } catch (e: SocketException) {
                throw IllegalStateException("Failed to find VPN network interface.", e)
            }
        }

        private fun pickLastVpnNetworkInterface(
            current: NetworkInterface?,
            other: NetworkInterface
        ): NetworkInterface? {
            // Ensure other is a tunnel interface, otherwise picks current
            val otherMatch = TUNNEL_PATTERN.matchEntire(other.name) ?: return current
            // If other is a tunnel interface and no current interface, picks other.
            if (current == null) {
                return other
            }
            // Ensure current is still a tunnel interface (it happens to change), otherwise picks other
            val currentMatch = TUNNEL_PATTERN.matchEntire(current.name)
            if (currentMatch == null) {
                Timber.e("Current interface %s is no more a tunnel interface.", current.name)
                return other
            }
            // Compare current and other then pick the last one
            val currentTunnelNumber = currentMatch.groupValues[1].toInt()
            val otherTunnelNumber = otherMatch.groupValues[1].toInt()
            return if (otherTunnelNumber > currentTunnelNumber) other else current
        }

        private fun isAnyTunnelInterfacePresent(): Boolean {
            return try {
                val networkInterfaces = NetworkInterface.getNetworkInterfaces() ?: return true
                while (networkInterfaces.hasMoreElements()) {
                    if (TUNNEL_PATTERN.matches(networkInterfaces.nextElement().name)) {
                        return true
                    }
                }
                false
            } catch (e: SocketException) {
                Timber.d(e, "Failed to list network interfaces, assume the tunnel is up.")
                true
            } catch (e: RuntimeException) {
                Timber.d(e, "Failed to list network interfaces, assume the tunnel is up.")
                true
            }
        }
    }
}
