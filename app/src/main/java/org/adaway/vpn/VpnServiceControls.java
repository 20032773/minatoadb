package org.adaway.vpn;

import static org.adaway.broadcast.Command.START;
import static org.adaway.broadcast.Command.STOP;
import static org.adaway.vpn.VpnStatus.STOPPED;

import android.content.Context;
import android.content.Intent;

import org.adaway.helper.PreferenceHelper;

import timber.log.Timber;

/**
 * This utility class allows controlling (start and stop) the AdAway VPN service.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
public final class VpnServiceControls {
    /**
     * Private constructor.
     */
    private VpnServiceControls() {

    }

    /**
     * Check if the VPN service is currently running.
     *
     * @param context The application context.
     * @return {@code true} if the VPN service is currently running, {@code false} otherwise.
     */
    public static boolean isRunning(Context context) {
        // Do not reset the stored status if the VPN is down: it records the user wants the VPN,
        // so it can be restarted after the process was killed (application update, low memory,
        // battery manager…). Any VPN network is not enough: it may be another VPN application.
        return isStarted(context) && VpnService.isAlive();
    }

    /**
     * Restart the VPN service if the user wants it but it is not running any more (its process
     * was killed by the system without any callback, like by some battery managers).
     *
     * @param context The application context.
     */
    public static void restartIfKilled(Context context) {
        if (isStarted(context) && !VpnService.isAlive()) {
            Timber.i("VPN service was killed, restarting it…");
            start(context);
        }
    }

    /**
     * Check if the VPN service is started.
     *
     * @param context The application context.
     * @return {@code true} if the VPN service is started, {@code false} otherwise.
     */
    public static boolean isStarted(Context context) {
        return PreferenceHelper.getVpnServiceStatus(context).isStarted();
    }

    /**
     * Start the VPN service.
     *
     * @param context The application context.
     * @return {@code true} if the service is started, {@code false} otherwise.
     */
    public static boolean start(Context context) {
        // Check if VPN is already running
        if (isRunning(context)) {
            return true;
        }
        // Start the VPN service
        Intent intent = new Intent(context, VpnService.class);
        START.appendToIntent(intent);
        boolean started;
        try {
            started = context.startForegroundService(intent) != null;
        } catch (IllegalStateException e) {
            // Background foreground service start not allowed (ForegroundServiceStartNotAllowedException)
            Timber.w(e, "Failed to start VPN foreground service.");
            return false;
        }
        if (started) {
            // Start the heartbeat
            VpnServiceHeartbeat.start(context);
        }
        return started;
    }

    /**
     * Refresh the VPN service notification, if running (e.g. to show a pause).
     *
     * @param context The application context.
     */
    public static void refreshNotification(Context context) {
        if (!isRunning(context)) {
            return;
        }
        Intent intent = new Intent(context, VpnService.class);
        intent.setAction(VpnService.ACTION_REFRESH_NOTIFICATION);
        try {
            context.startService(intent);
        } catch (IllegalStateException e) {
            Timber.w(e, "Failed to refresh VPN notification.");
        }
    }

    /**
     * Restart the VPN service, if running, to apply changed settings.
     *
     * @param context The application context.
     */
    public static void restart(Context context) {
        if (!isRunning(context)) {
            return;
        }
        Intent intent = new Intent(context, VpnService.class);
        intent.setAction(VpnService.ACTION_RESTART);
        context.startService(intent);
    }

    /**
     * Rebuild the VPN tunnel (the tunnel interface is gone), if the VPN service is wanted.
     *
     * @param context The application context.
     */
    public static void reconnect(Context context) {
        if (!isStarted(context)) {
            return;
        }
        Intent intent = new Intent(context, VpnService.class);
        intent.setAction(VpnService.ACTION_RESTART);
        try {
            context.startService(intent);
        } catch (IllegalStateException e) {
            Timber.w(e, "Failed to reconnect VPN.");
        }
    }

    /**
     * Stop the VPN service.
     *
     * @param context The application context.
     */
    public static void stop(Context context) {
        // Stop the heartbeat
        VpnServiceHeartbeat.stop(context);
        // Forget the VPN was wanted, even if the service is not running any more
        PreferenceHelper.setVpnServiceStatus(context, STOPPED);
        PreferenceHelper.setVpnStartedAt(context, 0);
        // Stop the service
        Intent intent = new Intent(context, VpnService.class);
        STOP.appendToIntent(intent);
        context.startService(intent);
    }
}
