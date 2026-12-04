package org.adaway.util;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.os.Build;

import androidx.annotation.Nullable;

/**
 * Detects the Android "Private DNS" strict mode (Android 9+).
 * <p>
 * In strict mode (a provider hostname is set), the system sends every DNS query over TLS to that
 * provider and bypasses the DNS server of the VPN, so the VPN based ad blocker cannot see nor
 * block anything. The "automatic" mode falls back to the VPN DNS server and keeps working.
 */
public final class PrivateDnsUtils {
    private PrivateDnsUtils() {
    }

    /**
     * Get the Private DNS provider hostname if strict mode is enabled.
     *
     * @param context The application context.
     * @return The provider hostname, {@code null} if strict Private DNS is not enabled.
     */
    @Nullable
    @SuppressWarnings("deprecation") // getAllNetworks() is the only way to list networks without callbacks
    public static String getStrictModeServer(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            return null;
        }
        ConnectivityManager connectivityManager = context.getSystemService(ConnectivityManager.class);
        if (connectivityManager == null) {
            return null;
        }
        for (Network network : connectivityManager.getAllNetworks()) {
            LinkProperties linkProperties = connectivityManager.getLinkProperties(network);
            if (linkProperties == null) {
                continue;
            }
            String serverName = linkProperties.getPrivateDnsServerName();
            if (serverName != null && !serverName.isEmpty()) {
                return serverName;
            }
        }
        return null;
    }
}
