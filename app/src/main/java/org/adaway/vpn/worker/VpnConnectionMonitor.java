package org.adaway.vpn.worker;

import static java.lang.Integer.parseInt;
import static java.util.Objects.requireNonNull;

import android.content.Context;

import org.adaway.vpn.VpnServiceControls;

import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.Enumeration;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import timber.log.Timber;

/**
 * This class monitors the VPN network interface is still up while the VPN is running.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
public class VpnConnectionMonitor {
    private static final int CONNECTION_CHECK_DELAY_MS = 10_000;
    private static final Pattern TUNNEL_PATTERN = Pattern.compile("tun([0-9]+)");
    /**
     * The application context.
     */
    private final Context context;
    /**
     * Whether the monitor is running (<code>true</code> if running, <code>false</code> if stopped).
     */
    private final AtomicBoolean running;
    /**
     * The network interface to monitor (<code>null</code> if not initialized).
     */
    private NetworkInterface networkInterface;

    /**
     * Constructor.
     *
     * @param context The application context.
     */
    VpnConnectionMonitor(Context context) {
        this.context = context;
        this.running = new AtomicBoolean(true);
        this.networkInterface = null;
    }

    private static NetworkInterface findVpnNetworkInterface() {
        try {
            NetworkInterface vpnNetworkInterface = null;
            Enumeration<NetworkInterface> networkInterfaces = NetworkInterface.getNetworkInterfaces();
            while (networkInterfaces.hasMoreElements()) {
                NetworkInterface networkInterface = networkInterfaces.nextElement();
                vpnNetworkInterface = pickLastVpnNetworkInterface(vpnNetworkInterface, networkInterface);
            }
            if (vpnNetworkInterface == null) {
                throw new IllegalStateException("Failed to find a network interface.");
            }
            return vpnNetworkInterface;
        } catch (SocketException e) {
            throw new IllegalStateException("Failed to find VPN network interface.", e);
        }
    }

    private static NetworkInterface pickLastVpnNetworkInterface(NetworkInterface current, NetworkInterface other) {
        // Ensure other is a tunnel interface, otherwise picks current
        Matcher otherMatcher = TUNNEL_PATTERN.matcher(other.getName());
        if (!otherMatcher.matches()) {
            return current;
        }
        // If other is a tunnel interface and no current interface, picks other.
        if (current == null) {
            return other;
        }
        // Ensure current is still a tunnel interface (it happens to change), otherwise picks other
        Matcher currentMatcher = TUNNEL_PATTERN.matcher(current.getName());
        if (!currentMatcher.matches()) {
            Timber.e("Current interface %s is no more a tunnel interface.", current.getName());
            return other;
        }
        // Compare current and ot then pick the last one
        int currentTunnelNumber = parseInt(requireNonNull(currentMatcher.group(1)));
        int otherTunnelNumber = parseInt(requireNonNull(otherMatcher.group(1)));
        return otherTunnelNumber > currentTunnelNumber ? other : current;
    }

    /**
     * Initialize the monitor once the VPN connection is up.
     */
    void initialize() {
        Timber.d("Initializing connection monitor…");
        try {
            this.networkInterface = findVpnNetworkInterface();
            Timber.d("Connection monitor initialized to watch interface %s.", this.networkInterface.getName());
        } catch (IllegalStateException e) {
            // Do not fail the tunnel for the monitor: it will not check anything until the next one
            Timber.w(e, "Failed to find the VPN network interface to monitor.");
            this.networkInterface = null;
        }
    }

    /**
     * Monitor the VPN network interface is still there while the VPN is running.
     * <p>
     * The interface presence is checked by listing the interfaces again: the
     * {@link NetworkInterface#isUp()} check of a cached interface fails with {@code ENODEV} on some
     * devices (ColorOS) while the tunnel is fine, which restarted the VPN every 10 seconds. Any
     * failure to check is considered as up, only a tunnel interface really gone restarts the VPN.
     */
    void monitor() {
        // Each worker starts a new monitoring loop, so re-arm the monitor after a previous stop
        this.running.set(true);
        while (this.running.get()) {
            try {
                Thread.sleep(CONNECTION_CHECK_DELAY_MS);
            } catch (InterruptedException e) {
                Timber.d("Stop monitoring.");
                Thread.currentThread().interrupt();
                return;
            }
            NetworkInterface monitored = this.networkInterface;
            if (this.running.get() && monitored != null && !isAnyTunnelInterfacePresent()) {
                stop();
                Timber.i("VPN network interface %s is gone. Reconnecting VPN…", monitored.getName());
                VpnServiceControls.reconnect(this.context);
                // The restarted worker will run its own monitor
                return;
            }
        }
    }

    private static boolean isAnyTunnelInterfacePresent() {
        try {
            Enumeration<NetworkInterface> networkInterfaces = NetworkInterface.getNetworkInterfaces();
            if (networkInterfaces == null) {
                return true;
            }
            while (networkInterfaces.hasMoreElements()) {
                if (TUNNEL_PATTERN.matcher(networkInterfaces.nextElement().getName()).matches()) {
                    return true;
                }
            }
            return false;
        } catch (SocketException | RuntimeException e) {
            Timber.d(e, "Failed to list network interfaces, assume the tunnel is up.");
            return true;
        }
    }

    /**
     * Reset the connection monitor if the VPN connection changed.
     */
    void reset() {
        this.networkInterface = null;
    }

    /**
     * Stop the monitor.
     */
    void stop() {
        this.running.set(false);
    }
}
