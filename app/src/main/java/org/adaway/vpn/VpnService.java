/*
 * Derived from dns66:
 * Copyright (C) 2016-2019 Julian Andres Klode <jak@jak-linux.org>
 *
 * Derived from AdBuster:
 * Copyright (C) 2016 Daniel Brodie <dbrodie@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, version 3.
 *
 * Contributions shall also be provided under any later versions of the
 * GPL.
 */
package org.adaway.vpn;

import static android.Manifest.permission.POST_NOTIFICATIONS;
import static android.app.NotificationManager.IMPORTANCE_LOW;
import static android.app.PendingIntent.FLAG_IMMUTABLE;
import static android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE;
import static android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK;
import static android.content.Intent.FLAG_ACTIVITY_NEW_TASK;
import static android.content.pm.PackageManager.PERMISSION_GRANTED;
import static android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET;
import static android.net.NetworkCapabilities.NET_CAPABILITY_NOT_VPN;
import static android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED;
import static android.os.Build.VERSION.SDK_INT;
import static android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE;
import static org.adaway.broadcast.Command.START;
import static org.adaway.broadcast.Command.STOP;
import static org.adaway.broadcast.CommandReceiver.SEND_COMMAND_ACTION;
import static org.adaway.helper.NotificationHelper.VPN_RESUME_SERVICE_NOTIFICATION_ID;
import static org.adaway.helper.NotificationHelper.VPN_RUNNING_SERVICE_NOTIFICATION_ID;
import static org.adaway.helper.NotificationHelper.VPN_SERVICE_NOTIFICATION_CHANNEL;
import static org.adaway.vpn.VpnStatus.RECONNECTING;
import static org.adaway.vpn.VpnStatus.RUNNING;
import static org.adaway.vpn.VpnStatus.STARTING;
import static org.adaway.vpn.VpnStatus.STOPPED;
import static org.adaway.vpn.VpnStatus.WAITING_FOR_NETWORK;
import static java.util.Objects.requireNonNull;

import android.app.Notification;
import android.app.PendingIntent;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.ConnectivityManager.NetworkCallback;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.app.ServiceCompat;

import org.adaway.R;
import org.adaway.broadcast.Command;
import org.adaway.broadcast.CommandReceiver;
import org.adaway.helper.PreferenceHelper;
import org.adaway.ui.home.HomeActivity;
import org.adaway.vpn.dns.DnsServerMapper;
import org.adaway.vpn.worker.VpnWorker;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Map;

import timber.log.Timber;

/**
 * This class is the VPN platform service implementation.
 * <p>
 * it is in charge of:
 * <ul>
 * <li>Accepting service commands,</li>
 * <li>Starting / stopping the {@link VpnWorker} thread,</li>
 * <li>Publishing notifications and intent about the VPN state,</li>
 * <li>Reacting to network connectivity changes.</li>
 * </ul>
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
public class VpnService extends android.net.VpnService implements Handler.Callback {
    /**
     * The intent action to rebuild the running VPN tunnel and apply changed settings.
     */
    /**
     * Get the VPN service status.
     *
     * @return The VPN service status, updated on the main thread.
     */
    public static androidx.lifecycle.LiveData<VpnStatus> getStatus() {
        return STATUS;
    }

    static final String ACTION_RESTART = "org.adaway.vpn.action.RESTART";

    /**
     * Check if the VPN service is alive in this process.
     *
     * @return {@code true} if the service is created, {@code false} if not or the process was killed.
     */
    static boolean isAlive() {
        return alive;
    }
    /**
     * The intent action to refresh the notification (e.g. when the ad blocking is paused).
     */
    static final String ACTION_REFRESH_NOTIFICATION = "org.adaway.vpn.action.REFRESH_NOTIFICATION";
    /**
     * The VPN service status, observed in the application process (replaces a local broadcast).
     */
    private static final androidx.lifecycle.MutableLiveData<VpnStatus> STATUS = new androidx.lifecycle.MutableLiveData<>();
    /**
     * Whether the service is alive in this process: it is not after the process was killed, even
     * if the stored status still records the user wants the VPN.
     */
    private static volatile boolean alive = false;
    /*
     * Notification intent related.
     */
    private static final int REQUEST_CODE_START = 43;
    private static final int REQUEST_CODE_PAUSE = 42;
    private static final int REQUEST_CODE_PAUSE_BRIEFLY = 44;
    /*
     * Handler related.
     */
    private static final int VPN_STATUS_UPDATE_MESSAGE_TYPE = 0;

    private final MyHandler handler;
    /**
     * The last notified status, to refresh the notification.
     */
    private VpnStatus lastStatus = STARTING;
    private final NetworkCallback networkCallback;
    /**
     * The available networks (without VPN, with internet access) and whether they are validated.
     */
    private final Map<Network, Boolean> availableNetworks;
    /**
     * Whether the tunnel is down, waiting for a network.
     */
    private boolean waitingForNetwork;
    /**
     * The number of checks left to wait for the tunnel to be established before reconciling.
     */
    private int reconcileRetries;
    private final VpnWorker vpnWorker;
    /**
     * The tracker of the Wi-Fi networks where the blocking is paused.
     */
    private WifiPauseTracker wifiPauseTracker;
    /**
     * Delay to coalesce network change events before reconciling the tunnel (in milliseconds).
     */
    private static final long RECONCILE_DEBOUNCE_DELAY_MS = 1500;
    private static final int RECONCILE_MAX_RETRIES = 10;
    private final Runnable reconcileTask = this::reconcile;

    /**
     * Constructor.
     */
    public VpnService() {
        this.handler = new MyHandler(this);
        this.networkCallback = new UnderlyingNetworkCallback();
        this.availableNetworks = new HashMap<>();
        this.waitingForNetwork = false;
        this.vpnWorker = new VpnWorker(this);
    }

    /*
     * VPN Service.
     */

    @Override
    public void onCreate() {
        Timber.d("Creating VPN service…");
        alive = true;
        registerNetworkCallback();
        this.wifiPauseTracker = new WifiPauseTracker(this, this.handler, this::onWifiPauseChanged);
        this.wifiPauseTracker.start();
    }

    @Override
    public int onStartCommand(@Nullable Intent intent, int flags, int startId) {
        Timber.d("onStartCommand %s", intent == null ? "null intent" : intent);
        if (intent != null && ACTION_REFRESH_NOTIFICATION.equals(intent.getAction())) {
            if (PreferenceHelper.getVpnServiceStatus(this).isStarted()) {
                updateVpnStatus(this.lastStatus);
                return START_STICKY;
            }
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        if (intent != null && ACTION_RESTART.equals(intent.getAction())) {
            if (PreferenceHelper.getVpnServiceStatus(this).isStarted()) {
                Timber.i("Restarting VPN to apply new settings.");
                cancelReconcile();
                this.wifiPauseTracker.start();
                if (this.waitingForNetwork) {
                    updateVpnStatus(this.lastStatus);
                } else {
                    reconnect();
                }
                return START_STICKY;
            }
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        // Check null intent that happens when system restart the service
        // https://developer.android.com/reference/android/app/Service#START_STICKY
        Command command = intent == null ?
                START :
                Command.readFromIntent(intent);
        switch (command) {
            case START:
                startVpn();
                return START_STICKY;
            case STOP:
                stopVpn();
                return START_NOT_STICKY;
            default:
                Timber.w("Unknown command: %s", command);
                return START_NOT_STICKY;
        }
    }

    @Override
    public void onRevoke() {
        // Another VPN application took the VPN: the user does not want this one any more.
        // Otherwise the system revoked it while the application is still allowed (battery
        // manager of some devices): keep the user choice so it can be restarted.
        boolean stillAllowed = android.net.VpnService.prepare(this) == null;
        Timber.i("VPN service revoked by system (%s).", stillAllowed ? "still allowed" : "another VPN");
        if (stillAllowed) {
            VpnStatus wanted = PreferenceHelper.getVpnServiceStatus(this);
            long startedAt = PreferenceHelper.getVpnStartedAt(this);
            stopVpn();
            PreferenceHelper.setVpnServiceStatus(this, wanted);
            PreferenceHelper.setVpnStartedAt(this, startedAt);
        } else {
            stopVpn();
        }
        super.onRevoke();
    }

    @Override
    public void onDestroy() {
        Timber.d("Destroying VPN service…");
        alive = false;
        if (this.wifiPauseTracker != null) {
            this.wifiPauseTracker.stop();
            onWifiPauseChanged(null);
        }
        org.adaway.model.vpn.DnsStats stats = ((org.adaway.AdAwayApplication) getApplication()).getAdBlockModel().getStats();
        if (stats != null) {
            stats.saveLater();
        }
        cancelReconcile();
        unregisterNetworkCallback();
        this.vpnWorker.stop();
        Timber.d("Destroyed VPN service.");
    }

    /*
     * Handler callback.
     */

    @Override
    public boolean handleMessage(@NonNull Message message) {
        if (message.what == VPN_STATUS_UPDATE_MESSAGE_TYPE) {
            updateVpnStatus(VpnStatus.fromCode(message.arg1));
        }
        return true;
    }

    /**
     * Notify a of the new VPN status.
     *
     * @param status The new VPN status.
     */
    public void notifyVpnStatus(VpnStatus status) {
        Message statusMessage = this.handler.obtainMessage(VPN_STATUS_UPDATE_MESSAGE_TYPE, status.toCode(), 0);
        this.handler.sendMessage(statusMessage);
    }

    private void startVpn() {
        Timber.d("Starting VPN service…");
        // Keep the start time when the system restarts the service, reset it when the user (or the boot) starts it
        long startedAt = PreferenceHelper.getVpnStartedAt(this);
        long bootTime = System.currentTimeMillis() - android.os.SystemClock.elapsedRealtime();
        if (!PreferenceHelper.getVpnServiceStatus(this).isStarted() || startedAt < bootTime) {
            PreferenceHelper.setVpnStartedAt(this, System.currentTimeMillis());
        }
        PreferenceHelper.setVpnServiceStatus(this, RUNNING);
        // Applications may have been installed or removed since the last start
        org.adaway.model.vpn.AppKeys.clearCache();
        if (this.availableNetworks.isEmpty()) {
            waitForNetVpn();
            return;
        }
        this.waitingForNetwork = false;
        updateVpnStatus(STARTING);
        this.vpnWorker.resetThrottling();
        this.vpnWorker.start();
        Timber.i("VPN service started.");
    }

    private void stopVpn() {
        Timber.d("Stopping VPN service…");
        cancelReconcile();
        PreferenceHelper.setVpnServiceStatus(this, STOPPED);
        PreferenceHelper.setVpnStartedAt(this, 0);
        this.vpnWorker.stop();
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE);
        stopSelf();
        updateVpnStatus(STOPPED);
        Timber.i("VPN service stopped.");
    }

    private void onWifiPauseChanged(@Nullable String pausedOn) {
        org.adaway.model.adblocking.AdBlockModel model = ((org.adaway.AdAwayApplication) getApplication()).getAdBlockModel();
        if (model instanceof org.adaway.model.vpn.VpnModel) {
            ((org.adaway.model.vpn.VpnModel) model).setNetworkPaused(pausedOn != null);
        }
        if (alive && PreferenceHelper.getVpnServiceStatus(this).isStarted()) {
            updateVpnStatus(this.lastStatus);
        }
    }

    private void waitForNetVpn() {
        cancelReconcile();
        this.waitingForNetwork = true;
        this.vpnWorker.stop();
        updateVpnStatus(WAITING_FOR_NETWORK);
    }

    private void reconnect() {
        this.waitingForNetwork = false;
        updateVpnStatus(RECONNECTING);
        this.vpnWorker.start();
    }

    private void scheduleReconcile() {
        this.reconcileRetries = RECONCILE_MAX_RETRIES;
        this.handler.removeCallbacks(this.reconcileTask);
        this.handler.postDelayed(this.reconcileTask, RECONCILE_DEBOUNCE_DELAY_MS);
    }

    private void cancelReconcile() {
        this.handler.removeCallbacks(this.reconcileTask);
    }

    /**
     * Reconcile the tunnel with the networks: wait if there is no network any more, connect when
     * a network is back, and rebuild the tunnel only if the network the device uses or its DNS
     * servers changed. A secondary network appearing or disappearing (like the cellular network
     * flickering while on Wi-Fi on some devices) does not rebuild the tunnel.
     */
    private void reconcile() {
        // Do not do anything if the VPN was stopped (callbacks may still be queued)
        if (!alive || !PreferenceHelper.getVpnServiceStatus(this).isStarted()) {
            return;
        }
        if (this.availableNetworks.isEmpty()) {
            if (!this.waitingForNetwork) {
                Timber.i("No network available, waiting for network…");
                waitForNetVpn();
            }
            return;
        }
        if (this.waitingForNetwork) {
            Timber.i("Network available, connecting VPN.");
            this.vpnWorker.resetThrottling();
            reconnect();
            return;
        }
        String current = this.vpnWorker.getUpstreamFingerprint();
        if (current == null) {
            // The tunnel is being established: check again once it is
            if (this.reconcileRetries-- > 0) {
                this.handler.removeCallbacks(this.reconcileTask);
                this.handler.postDelayed(this.reconcileTask, RECONCILE_DEBOUNCE_DELAY_MS);
            }
            return;
        }
        String wanted = DnsServerMapper.selectUpstream(this).getFingerprint();
        if (!wanted.equals(current)) {
            Timber.i("Network or DNS servers changed (%s to %s), reconnecting VPN.", current, wanted);
            reconnect();
        }
    }

    private void updateVpnStatus(VpnStatus status) {
        this.lastStatus = status;
        Notification notification = getNotification(status);
        NotificationManagerCompat notificationManager = NotificationManagerCompat.from(this);
        switch (status) {
            case STARTING:
            case RUNNING:
            // Stay in foreground while transiently disconnected so the system does not kill the service
            case WAITING_FOR_NETWORK:
            case RECONNECTING:
            case RECONNECTING_NETWORK_ERROR:
                notificationManager.cancel(VPN_RESUME_SERVICE_NOTIFICATION_ID);
                ServiceCompat.startForeground(this, VPN_RUNNING_SERVICE_NOTIFICATION_ID, notification,
                        SDK_INT >= UPSIDE_DOWN_CAKE ? FOREGROUND_SERVICE_TYPE_SPECIAL_USE : 0);
                break;
            default:
                if (checkSelfPermission(POST_NOTIFICATIONS) == PERMISSION_GRANTED) {
                    notificationManager.notify(VPN_RESUME_SERVICE_NOTIFICATION_ID, notification);
                }
        }

        // Observed by VpnModel to keep the ad blocking state up to date
        STATUS.setValue(status);
    }

    private Notification getNotification(VpnStatus status) {
        String title = getString(R.string.vpn_notification_title, getString(status.getTextResource()));

        Intent intent = new Intent(getApplicationContext(), HomeActivity.class);
        intent.setFlags(FLAG_ACTIVITY_NEW_TASK | FLAG_ACTIVITY_CLEAR_TASK);
        PendingIntent contentIntent = PendingIntent.getActivity(getApplicationContext(), 0, intent, FLAG_IMMUTABLE);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, VPN_SERVICE_NOTIFICATION_CHANNEL)
                .setPriority(IMPORTANCE_LOW)
                .setContentIntent(contentIntent)
                .setSmallIcon(R.drawable.logo)
                .setColorized(true)
                .setColor(getColor(R.color.notification))
                .setContentTitle(title);
        // Paused: show a countdown to the end of the pause
        org.adaway.model.adblocking.AdBlockModel model =
                ((org.adaway.AdAwayApplication) getApplication()).getAdBlockModel();
        boolean paused = status == RUNNING && model.isPaused();
        if (paused) {
            long pausedUntil = model.getPauseEnd();
            builder.setContentTitle(getString(R.string.vpn_notification_title, getString(R.string.vpn_notification_paused)))
                    .setUsesChronometer(true)
                    .setChronometerCountDown(true)
                    .setShowWhen(true)
                    .setWhen(pausedUntil);
        } else if (status == RUNNING && this.wifiPauseTracker != null && this.wifiPauseTracker.getPausedOn() != null) {
            // Paused on a Wi-Fi network chosen by the user
            builder.setContentTitle(getString(R.string.vpn_notification_title,
                    getString(R.string.vpn_notification_wifi_paused, this.wifiPauseTracker.getPausedOn())));
        } else if (status == RUNNING) {
            // Running: show for how long, drawn by the system (no work for the app)
            long startedAt = PreferenceHelper.getVpnStartedAt(this);
            if (startedAt > 0) {
                builder.setUsesChronometer(true)
                        .setShowWhen(true)
                        .setWhen(startedAt);
            }
        }
        switch (status) {
            case RUNNING:
                Intent stopIntent = new Intent(this, CommandReceiver.class)
                        .setAction(SEND_COMMAND_ACTION);
                STOP.appendToIntent(stopIntent);
                PendingIntent stopActionIntent = PendingIntent.getBroadcast(this, REQUEST_CODE_PAUSE, stopIntent, FLAG_IMMUTABLE);
                builder.addAction(
                        R.drawable.ic_pause_24dp,
                        getString(R.string.vpn_notification_action_pause),
                        stopActionIntent
                ).setOngoing(true);
                Intent pauseIntent = new Intent(this, CommandReceiver.class)
                        .setAction(SEND_COMMAND_ACTION);
                (paused ? org.adaway.broadcast.Command.RESUME : org.adaway.broadcast.Command.PAUSE).appendToIntent(pauseIntent);
                PendingIntent pauseActionIntent = PendingIntent.getBroadcast(this, REQUEST_CODE_PAUSE_BRIEFLY, pauseIntent,
                        FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
                builder.addAction(
                        R.drawable.ic_pause_24dp,
                        getString(paused ? R.string.home_button_resume : R.string.vpn_notification_action_pause_briefly),
                        pauseActionIntent
                );
                break;
            case STOPPED:
                Intent startIntent = new Intent(this, CommandReceiver.class)
                        .setAction(SEND_COMMAND_ACTION);
                START.appendToIntent(startIntent);
                PendingIntent startActionIntent = PendingIntent.getBroadcast(this, REQUEST_CODE_START, startIntent, FLAG_IMMUTABLE);
                builder.addAction(
                        0,
                        getString(R.string.vpn_notification_action_resume),
                        startActionIntent
                );
                break;
        }
        return builder.build();
    }

    private void registerNetworkCallback() {
        ConnectivityManager connectivityManager = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        NetworkRequest networkRequest = new NetworkRequest.Builder()
                .addCapability(NET_CAPABILITY_INTERNET)
                .addCapability(NET_CAPABILITY_NOT_VPN)
                .build();
        initializeNetworks(connectivityManager);
        connectivityManager.registerNetworkCallback(networkRequest, this.networkCallback, this.handler);
    }

    private void unregisterNetworkCallback() {
        ConnectivityManager connectivityManager = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        try {
            connectivityManager.unregisterNetworkCallback(this.networkCallback);
        } catch (IllegalArgumentException e) {
            Timber.d(e, "Network callback was not registered.");
        }
    }

    // getAllNetworks() is deprecated without a direct replacement here: the callback is not
    // registered yet and the VPN may start before its first events
    @SuppressWarnings("deprecation")
    private void initializeNetworks(ConnectivityManager connectivityManager) {
        this.availableNetworks.clear();
        for (Network network : connectivityManager.getAllNetworks()) {
            NetworkCapabilities capabilities = connectivityManager.getNetworkCapabilities(network);
            if (capabilities != null && capabilities.hasCapability(NET_CAPABILITY_INTERNET)
                    && capabilities.hasCapability(NET_CAPABILITY_NOT_VPN)) {
                this.availableNetworks.put(network, capabilities.hasCapability(NET_CAPABILITY_VALIDATED));
            }
        }
        Timber.d("Initial networks: %s", this.availableNetworks);
    }

    /**
     * This class receives the changes of the networks the VPN runs on.
     *
     * @see <a href="https://developer.android.com/training/basics/network-ops/reading-network-state#listening-events">Android Developer Documentation</a>
     */
    private class UnderlyingNetworkCallback extends NetworkCallback {
        @Override
        public void onAvailable(@NonNull Network network) {
            Timber.d("Network available: %s", network);
            if (!availableNetworks.containsKey(network)) {
                availableNetworks.put(network, false);
                scheduleReconcile();
            }
        }

        @Override
        public void onLost(@NonNull Network network) {
            Timber.d("Network lost: %s", network);
            if (availableNetworks.remove(network) != null) {
                scheduleReconcile();
            }
        }

        @Override
        public void onCapabilitiesChanged(@NonNull Network network, @NonNull NetworkCapabilities capabilities) {
            // A network validating can become the default network (Wi-Fi is used once validated):
            // ignore the other capability changes, like the signal strength
            boolean validated = capabilities.hasCapability(NET_CAPABILITY_VALIDATED);
            Boolean previous = availableNetworks.put(network, validated);
            if (previous == null || previous != validated) {
                Timber.d("Network %s validated: %s", network, validated);
                scheduleReconcile();
            }
        }

        @Override
        public void onLinkPropertiesChanged(@NonNull Network network, @NonNull LinkProperties linkProperties) {
            // The DNS servers may have changed (DHCP lease renewal, roaming, captive portal login)
            scheduleReconcile();
        }
    }

    /* The handler may only keep a weak reference around, otherwise it leaks */
    private static class MyHandler extends Handler {

        private final WeakReference<Callback> callback;

        MyHandler(Callback callback) {
            super(requireNonNull(Looper.myLooper()));
            this.callback = new WeakReference<>(callback);
        }

        @Override
        public void handleMessage(@NonNull Message msg) {
            Callback callback = this.callback.get();
            if (callback != null) {
                callback.handleMessage(msg);
            }
            super.handleMessage(msg);
        }
    }
}
