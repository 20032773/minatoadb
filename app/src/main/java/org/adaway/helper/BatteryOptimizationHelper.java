package org.adaway.helper;

import android.annotation.SuppressLint;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.PowerManager;
import android.provider.Settings;

import timber.log.Timber;

/**
 * This class helps the VPN to keep running in background: battery optimizations (and the battery
 * managers of some devices, like ColorOS) can stop it.
 */
public final class BatteryOptimizationHelper {
    private BatteryOptimizationHelper() {
    }

    /**
     * Check whether the application is exempted from battery optimizations.
     *
     * @param context The context.
     * @return {@code true} if the application can run in background without restriction.
     */
    public static boolean isIgnoringBatteryOptimizations(Context context) {
        PowerManager powerManager = context.getSystemService(PowerManager.class);
        return powerManager == null || powerManager.isIgnoringBatteryOptimizations(context.getPackageName());
    }

    /**
     * Ask the user to exempt the application from battery optimizations (the user confirms it in
     * a system dialog), or open the battery optimization settings if the dialog is not available.
     *
     * @param context The context.
     */
    // The VPN needs to run all the time: it is an accepted case to ask for the exemption
    @SuppressLint("BatteryLife")
    public static void requestIgnoreBatteryOptimizations(Context context) {
        Intent request = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                .setData(Uri.parse("package:" + context.getPackageName()));
        try {
            context.startActivity(request);
        } catch (ActivityNotFoundException e) {
            Timber.d(e, "Battery optimization request not available.");
            openSettings(context, new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        }
    }

    /**
     * Open the application details settings, where the battery managers of some devices have their
     * own background restrictions.
     *
     * @param context The context.
     */
    public static void openAppDetails(Context context) {
        openSettings(context, new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                .setData(Uri.parse("package:" + context.getPackageName())));
    }

    private static void openSettings(Context context, Intent intent) {
        try {
            context.startActivity(intent);
        } catch (ActivityNotFoundException e) {
            Timber.w(e, "Failed to open settings.");
        }
    }
}
