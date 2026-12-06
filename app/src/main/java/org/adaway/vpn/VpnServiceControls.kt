package org.adaway.vpn

import android.content.Context
import android.content.Intent
import org.adaway.broadcast.Command.START
import org.adaway.broadcast.Command.STOP
import org.adaway.helper.PreferenceHelper
import org.adaway.vpn.VpnStatus.STOPPED
import timber.log.Timber

/**
 * This utility class allows controlling (start and stop) the AdAway VPN service.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
object VpnServiceControls {
    /**
     * Check if the VPN service is currently running.
     *
     * @param context The application context.
     * @return `true` if the VPN service is currently running, `false` otherwise.
     */
    @JvmStatic
    fun isRunning(context: Context): Boolean {
        // Do not reset the stored status if the VPN is down: it records the user wants the VPN,
        // so it can be restarted after the process was killed (application update, low memory,
        // battery manager…). Any VPN network is not enough: it may be another VPN application.
        return isStarted(context) && VpnService.isAlive()
    }

    /**
     * Restart the VPN service if the user wants it but it is not running any more (its process
     * was killed by the system without any callback, like by some battery managers).
     *
     * @param context The application context.
     */
    @JvmStatic
    fun restartIfKilled(context: Context) {
        if (isStarted(context) && !VpnService.isAlive()) {
            Timber.i("VPN service was killed, restarting it…")
            start(context)
        }
    }

    /**
     * Check if the VPN service is started.
     *
     * @param context The application context.
     * @return `true` if the VPN service is started, `false` otherwise.
     */
    @JvmStatic
    fun isStarted(context: Context): Boolean =
        PreferenceHelper.getVpnServiceStatus(context).isStarted()

    /**
     * Start the VPN service.
     *
     * @param context The application context.
     * @return `true` if the service is started, `false` otherwise.
     */
    @JvmStatic
    fun start(context: Context): Boolean {
        // Check if VPN is already running
        if (isRunning(context)) {
            return true
        }
        // Start the VPN service
        val intent = Intent(context, VpnService::class.java)
        START.appendToIntent(intent)
        val started = try {
            context.startForegroundService(intent) != null
        } catch (e: IllegalStateException) {
            // Background foreground service start not allowed (ForegroundServiceStartNotAllowedException)
            Timber.w(e, "Failed to start VPN foreground service.")
            return false
        }
        if (started) {
            // Start the heartbeat
            VpnServiceHeartbeat.start(context)
        }
        return started
    }

    /**
     * Refresh the VPN service notification, if running (e.g. to show a pause).
     *
     * @param context The application context.
     */
    @JvmStatic
    fun refreshNotification(context: Context) {
        if (!isRunning(context)) {
            return
        }
        val intent = Intent(context, VpnService::class.java).apply {
            action = VpnService.ACTION_REFRESH_NOTIFICATION
        }
        try {
            context.startService(intent)
        } catch (e: IllegalStateException) {
            Timber.w(e, "Failed to refresh VPN notification.")
        }
    }

    /**
     * Restart the VPN service, if running, to apply changed settings.
     *
     * @param context The application context.
     */
    @JvmStatic
    fun restart(context: Context) {
        if (!isRunning(context)) {
            return
        }
        val intent = Intent(context, VpnService::class.java).apply {
            action = VpnService.ACTION_RESTART
        }
        context.startService(intent)
    }

    /**
     * Rebuild the VPN tunnel (the tunnel interface is gone), if the VPN service is wanted.
     *
     * @param context The application context.
     */
    @JvmStatic
    fun reconnect(context: Context) {
        if (!isStarted(context)) {
            return
        }
        val intent = Intent(context, VpnService::class.java).apply {
            action = VpnService.ACTION_RESTART
        }
        try {
            context.startService(intent)
        } catch (e: IllegalStateException) {
            Timber.w(e, "Failed to reconnect VPN.")
        }
    }

    /**
     * Stop the VPN service.
     *
     * @param context The application context.
     */
    @JvmStatic
    fun stop(context: Context) {
        // Stop the heartbeat
        VpnServiceHeartbeat.stop(context)
        // Forget the VPN was wanted, even if the service is not running any more
        PreferenceHelper.setVpnServiceStatus(context, STOPPED)
        PreferenceHelper.setVpnStartedAt(context, 0)
        // Stop the service
        val intent = Intent(context, VpnService::class.java)
        STOP.appendToIntent(intent)
        context.startService(intent)
    }
}
