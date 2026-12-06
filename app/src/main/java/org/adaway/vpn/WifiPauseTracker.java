package org.adaway.vpn;

import static android.Manifest.permission.ACCESS_FINE_LOCATION;
import static android.content.pm.PackageManager.PERMISSION_GRANTED;
import static android.net.NetworkCapabilities.TRANSPORT_WIFI;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.TransportInfo;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import org.adaway.helper.PreferenceHelper;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

import timber.log.Timber;

/**
 * This class follows the connected Wi-Fi network to pause the blocking on the networks chosen by
 * the user (like a home network that already blocks ads).
 * <p>
 * Reading the Wi-Fi network name needs the location permission (all the time, as the VPN runs in
 * background) and the location to be enabled.
 */
public class WifiPauseTracker {
    /**
     * The listener of the pause changes.
     */
    public interface Listener {
        /**
         * Notify the blocking pause changed.
         *
         * @param pausedOn The Wi-Fi network name where the blocking is paused, {@code null} if not paused.
         */
        void onWifiPauseChanged(@Nullable String pausedOn);
    }

    private final Context context;
    private final Handler handler;
    private final Listener listener;
    @Nullable
    private ConnectivityManager.NetworkCallback callback;
    /**
     * The connected Wi-Fi network name, {@code null} if unknown or not connected.
     */
    @Nullable
    private String ssid;
    /**
     * The Wi-Fi network name where the blocking is paused, {@code null} if not paused.
     */
    @Nullable
    private String pausedOn;

    WifiPauseTracker(Context context, Handler handler, Listener listener) {
        this.context = context;
        this.handler = handler;
        this.listener = listener;
    }

    /**
     * Parse the Wi-Fi network names typed by the user.
     *
     * @param ssids The network names, one per line (or separated by commas).
     * @return The network names.
     */
    public static Set<String> parseSsids(@Nullable String ssids) {
        Set<String> names = new LinkedHashSet<>();
        if (ssids == null) {
            return names;
        }
        for (String name : ssids.split("[\\n,]")) {
            String trimmed = name.trim();
            if (!trimmed.isEmpty()) {
                names.add(trimmed);
            }
        }
        return names;
    }

    /**
     * Clean a Wi-Fi network name read from the system.
     *
     * @param ssid The network name, quoted if it is UTF-8.
     * @return The network name, {@code null} if unknown.
     */
    @Nullable
    public static String cleanSsid(@Nullable String ssid) {
        if (ssid == null || ssid.isEmpty() || WifiManager.UNKNOWN_SSID.equals(ssid)) {
            return null;
        }
        if (ssid.length() >= 2 && ssid.startsWith("\"") && ssid.endsWith("\"")) {
            return ssid.substring(1, ssid.length() - 1);
        }
        return ssid;
    }

    /**
     * Get the name of the connected Wi-Fi network (needs the location permission).
     *
     * @param context The context.
     * @return The network name, {@code null} if unknown or not connected.
     */
    // getConnectionInfo() is deprecated for network callbacks, which are used when available
    @SuppressWarnings("deprecation")
    @Nullable
    public static String getCurrentSsid(Context context) {
        WifiManager wifiManager = context.getApplicationContext().getSystemService(WifiManager.class);
        if (wifiManager == null) {
            return null;
        }
        try {
            WifiInfo info = wifiManager.getConnectionInfo();
            return info == null ? null : cleanSsid(info.getSSID());
        } catch (RuntimeException e) {
            Timber.w(e, "Failed to read the Wi-Fi network name.");
            return null;
        }
    }

    /**
     * Check whether the location permission needed to read the Wi-Fi network names is granted.
     *
     * @param context The context.
     * @return {@code true} if the permission is granted.
     */
    public static boolean hasPermission(Context context) {
        return context.checkSelfPermission(ACCESS_FINE_LOCATION) == PERMISSION_GRANTED;
    }

    /**
     * Start following the Wi-Fi network, if the pause is enabled.
     */
    void start() {
        stop();
        if (!PreferenceHelper.getVpnWifiPauseEnabled(this.context)) {
            update();
            return;
        }
        ConnectivityManager connectivityManager = this.context.getSystemService(ConnectivityManager.class);
        NetworkRequest request = new NetworkRequest.Builder().addTransportType(TRANSPORT_WIFI).build();
        this.callback = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ? new LocationCallback() : new LegacyCallback();
        try {
            connectivityManager.registerNetworkCallback(request, this.callback, this.handler);
        } catch (RuntimeException e) {
            Timber.w(e, "Failed to follow the Wi-Fi network.");
            this.callback = null;
        }
    }

    /**
     * Stop following the Wi-Fi network.
     */
    void stop() {
        if (this.callback != null) {
            try {
                this.context.getSystemService(ConnectivityManager.class).unregisterNetworkCallback(this.callback);
            } catch (RuntimeException e) {
                Timber.d(e, "Wi-Fi network callback was not registered.");
            }
            this.callback = null;
        }
        this.ssid = null;
    }

    /**
     * Get the Wi-Fi network name where the blocking is paused.
     *
     * @return The network name, {@code null} if not paused.
     */
    @Nullable
    String getPausedOn() {
        return this.pausedOn;
    }

    private void setSsid(@Nullable String ssid) {
        this.ssid = ssid;
        update();
    }

    private void update() {
        String paused = null;
        if (this.ssid != null && PreferenceHelper.getVpnWifiPauseEnabled(this.context)) {
            for (String name : parseSsids(PreferenceHelper.getVpnWifiPauseSsids(this.context))) {
                if (name.toLowerCase(Locale.ROOT).equals(this.ssid.toLowerCase(Locale.ROOT))) {
                    paused = this.ssid;
                    break;
                }
            }
        }
        if (paused == null ? this.pausedOn != null : !paused.equals(this.pausedOn)) {
            Timber.i("Blocking %s on Wi-Fi network.", paused == null ? "resumed" : "paused");
            this.pausedOn = paused;
            this.listener.onWifiPauseChanged(paused);
        }
    }

    /**
     * The Wi-Fi callback including the network name (Android 12 and later).
     */
    @RequiresApi(Build.VERSION_CODES.S)
    private class LocationCallback extends ConnectivityManager.NetworkCallback {
        LocationCallback() {
            super(FLAG_INCLUDE_LOCATION_INFO);
        }

        @Override
        public void onCapabilitiesChanged(@NonNull Network network, @NonNull NetworkCapabilities capabilities) {
            TransportInfo info = capabilities.getTransportInfo();
            setSsid(info instanceof WifiInfo ? cleanSsid(((WifiInfo) info).getSSID()) : null);
        }

        @Override
        public void onLost(@NonNull Network network) {
            setSsid(null);
        }
    }

    /**
     * The Wi-Fi callback reading the network name from the Wi-Fi manager (before Android 12).
     */
    private class LegacyCallback extends ConnectivityManager.NetworkCallback {
        @Override
        public void onCapabilitiesChanged(@NonNull Network network, @NonNull NetworkCapabilities capabilities) {
            setSsid(getCurrentSsid(context));
        }

        @Override
        public void onLost(@NonNull Network network) {
            setSsid(null);
        }
    }
}
