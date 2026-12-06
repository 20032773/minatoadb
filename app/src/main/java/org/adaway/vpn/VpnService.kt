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
package org.adaway.vpn

import android.Manifest.permission.POST_NOTIFICATIONS
import android.app.Notification
import android.app.NotificationManager.IMPORTANCE_LOW
import android.app.PendingIntent
import android.app.PendingIntent.FLAG_IMMUTABLE
import android.app.PendingIntent.FLAG_UPDATE_CURRENT
import android.content.Intent
import android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK
import android.content.Intent.FLAG_ACTIVITY_NEW_TASK
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
import android.net.ConnectivityManager
import android.net.ConnectivityManager.NetworkCallback
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET
import android.net.NetworkCapabilities.NET_CAPABILITY_NOT_VPN
import android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED
import android.net.NetworkRequest
import android.os.Build.VERSION.SDK_INT
import android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.adaway.AdAwayApplication
import org.adaway.R
import org.adaway.broadcast.Command
import org.adaway.broadcast.Command.PAUSE
import org.adaway.broadcast.Command.RESUME
import org.adaway.broadcast.Command.START
import org.adaway.broadcast.Command.STOP
import org.adaway.broadcast.CommandReceiver
import org.adaway.broadcast.CommandReceiver.Companion.SEND_COMMAND_ACTION
import org.adaway.helper.NotificationHelper.VPN_RESUME_SERVICE_NOTIFICATION_ID
import org.adaway.helper.NotificationHelper.VPN_RUNNING_SERVICE_NOTIFICATION_ID
import org.adaway.helper.NotificationHelper.VPN_SERVICE_NOTIFICATION_CHANNEL
import org.adaway.helper.PreferenceHelper
import org.adaway.model.vpn.AppKeys
import org.adaway.model.vpn.VpnModel
import org.adaway.ui.home.HomeActivity
import org.adaway.vpn.VpnStatus.RECONNECTING
import org.adaway.vpn.VpnStatus.RECONNECTING_NETWORK_ERROR
import org.adaway.vpn.VpnStatus.RUNNING
import org.adaway.vpn.VpnStatus.STARTING
import org.adaway.vpn.VpnStatus.STOPPED
import org.adaway.vpn.VpnStatus.WAITING_FOR_NETWORK
import org.adaway.vpn.dns.DnsServerMapper
import org.adaway.vpn.worker.VpnWorker
import timber.log.Timber
import java.lang.ref.WeakReference

/**
 * This class is the VPN platform service implementation.
 *
 * It is in charge of:
 * - Accepting service commands,
 * - Starting / stopping the [VpnWorker] thread,
 * - Publishing notifications and intent about the VPN state,
 * - Reacting to network connectivity changes.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
class VpnService : android.net.VpnService(), Handler.Callback {
    private val handler: MyHandler = MyHandler(this)

    /**
     * The last notified status, to refresh the notification.
     */
    private var lastStatus: VpnStatus = STARTING

    private val networkCallback: NetworkCallback = UnderlyingNetworkCallback()

    /**
     * The available networks (without VPN, with internet access) and whether they are validated.
     */
    private val availableNetworks: MutableMap<Network, Boolean> = HashMap()

    /**
     * Whether the tunnel is down, waiting for a network.
     */
    private var waitingForNetwork: Boolean = false

    /**
     * The number of checks left to wait for the tunnel to be established before reconciling.
     */
    private var reconcileRetries: Int = 0

    private val vpnWorker: VpnWorker = VpnWorker(this)

    /**
     * The tracker of the Wi-Fi networks where the blocking is paused.
     */
    private var wifiPauseTracker: WifiPauseTracker? = null

    private val reconcileTask = Runnable { reconcile() }

    /*
     * VPN Service.
     */

    override fun onCreate() {
        Timber.d("Creating VPN service…")
        alive = true
        registerNetworkCallback()
        wifiPauseTracker = WifiPauseTracker(this, handler, ::onWifiPauseChanged).also {
            it.start()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Timber.d("onStartCommand %s", intent ?: "null intent")
        if (intent != null && ACTION_REFRESH_NOTIFICATION == intent.action) {
            if (PreferenceHelper.getVpnServiceStatus(this).isStarted()) {
                updateVpnStatus(lastStatus)
                return START_STICKY
            }
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (intent != null && ACTION_RESTART == intent.action) {
            if (PreferenceHelper.getVpnServiceStatus(this).isStarted()) {
                Timber.i("Restarting VPN to apply new settings.")
                cancelReconcile()
                wifiPauseTracker?.start()
                if (waitingForNetwork) {
                    updateVpnStatus(lastStatus)
                } else {
                    reconnect()
                }
                return START_STICKY
            }
            stopSelf(startId)
            return START_NOT_STICKY
        }
        // Check null intent that happens when system restart the service
        // https://developer.android.com/reference/android/app/Service#START_STICKY
        val command = if (intent == null) START else Command.readFromIntent(intent)
        return when (command) {
            START -> {
                startVpn()
                START_STICKY
            }
            STOP -> {
                stopVpn()
                START_NOT_STICKY
            }
            else -> {
                Timber.w("Unknown command: %s", command)
                START_NOT_STICKY
            }
        }
    }

    override fun onRevoke() {
        // Another VPN application took the VPN: the user does not want this one any more.
        // Otherwise the system revoked it while the application is still allowed (battery
        // manager of some devices): keep the user choice so it can be restarted.
        val stillAllowed = prepare(this) == null
        Timber.i("VPN service revoked by system (%s).", if (stillAllowed) "still allowed" else "another VPN")
        if (stillAllowed) {
            val wanted = PreferenceHelper.getVpnServiceStatus(this)
            val startedAt = PreferenceHelper.getVpnStartedAt(this)
            stopVpn()
            PreferenceHelper.setVpnServiceStatus(this, wanted)
            PreferenceHelper.setVpnStartedAt(this, startedAt)
        } else {
            stopVpn()
        }
        super.onRevoke()
    }

    override fun onDestroy() {
        Timber.d("Destroying VPN service…")
        alive = false
        wifiPauseTracker?.let { tracker ->
            tracker.stop()
            onWifiPauseChanged(null)
        }
        (application as AdAwayApplication).adBlockModel.stats?.saveLater()
        cancelReconcile()
        unregisterNetworkCallback()
        vpnWorker.stop()
        Timber.d("Destroyed VPN service.")
    }

    /*
     * Handler callback.
     */

    override fun handleMessage(message: Message): Boolean {
        if (message.what == VPN_STATUS_UPDATE_MESSAGE_TYPE) {
            updateVpnStatus(VpnStatus.fromCode(message.arg1))
        }
        return true
    }

    /**
     * Notify of the new VPN status.
     *
     * @param status The new VPN status.
     */
    fun notifyVpnStatus(status: VpnStatus) {
        val statusMessage = handler.obtainMessage(VPN_STATUS_UPDATE_MESSAGE_TYPE, status.toCode(), 0)
        handler.sendMessage(statusMessage)
    }

    private fun startVpn() {
        Timber.d("Starting VPN service…")
        // Keep the start time when the system restarts the service, reset it when the user (or the boot) starts it
        val startedAt = PreferenceHelper.getVpnStartedAt(this)
        val bootTime = System.currentTimeMillis() - SystemClock.elapsedRealtime()
        if (!PreferenceHelper.getVpnServiceStatus(this).isStarted() || startedAt < bootTime) {
            PreferenceHelper.setVpnStartedAt(this, System.currentTimeMillis())
        }
        PreferenceHelper.setVpnServiceStatus(this, RUNNING)
        // Applications may have been installed or removed since the last start
        AppKeys.clearCache()
        if (availableNetworks.isEmpty()) {
            waitForNetVpn()
            return
        }
        waitingForNetwork = false
        updateVpnStatus(STARTING)
        vpnWorker.resetThrottling()
        vpnWorker.start()
        Timber.i("VPN service started.")
    }

    private fun stopVpn() {
        Timber.d("Stopping VPN service…")
        cancelReconcile()
        PreferenceHelper.setVpnServiceStatus(this, STOPPED)
        PreferenceHelper.setVpnStartedAt(this, 0)
        vpnWorker.stop()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
        updateVpnStatus(STOPPED)
        Timber.i("VPN service stopped.")
    }

    private fun onWifiPauseChanged(pausedOn: String?) {
        val model = (application as AdAwayApplication).adBlockModel
        if (model is VpnModel) {
            model.isNetworkPaused = pausedOn != null
        }
        if (alive && PreferenceHelper.getVpnServiceStatus(this).isStarted()) {
            updateVpnStatus(lastStatus)
        }
    }

    private fun waitForNetVpn() {
        cancelReconcile()
        waitingForNetwork = true
        vpnWorker.stop()
        updateVpnStatus(WAITING_FOR_NETWORK)
    }

    private fun reconnect() {
        waitingForNetwork = false
        updateVpnStatus(RECONNECTING)
        vpnWorker.start()
    }

    private fun scheduleReconcile() {
        reconcileRetries = RECONCILE_MAX_RETRIES
        handler.removeCallbacks(reconcileTask)
        handler.postDelayed(reconcileTask, RECONCILE_DEBOUNCE_DELAY_MS)
    }

    private fun cancelReconcile() {
        handler.removeCallbacks(reconcileTask)
    }

    /**
     * Reconcile the tunnel with the networks: wait if there is no network any more, connect when
     * a network is back, and rebuild the tunnel only if the network the device uses or its DNS
     * servers changed. A secondary network appearing or disappearing (like the cellular network
     * flickering while on Wi-Fi on some devices) does not rebuild the tunnel.
     */
    private fun reconcile() {
        // Do not do anything if the VPN was stopped (callbacks may still be queued)
        if (!alive || !PreferenceHelper.getVpnServiceStatus(this).isStarted()) {
            return
        }
        if (availableNetworks.isEmpty()) {
            if (!waitingForNetwork) {
                Timber.i("No network available, waiting for network…")
                waitForNetVpn()
            }
            return
        }
        if (waitingForNetwork) {
            Timber.i("Network available, connecting VPN.")
            vpnWorker.resetThrottling()
            reconnect()
            return
        }
        val current = vpnWorker.getUpstreamFingerprint()
        if (current == null) {
            // The tunnel is being established: check again once it is
            if (reconcileRetries-- > 0) {
                handler.removeCallbacks(reconcileTask)
                handler.postDelayed(reconcileTask, RECONCILE_DEBOUNCE_DELAY_MS)
            }
            return
        }
        val wanted = DnsServerMapper.selectUpstream(this).getFingerprint()
        if (wanted != current) {
            Timber.i("Network or DNS servers changed (%s to %s), reconnecting VPN.", current, wanted)
            reconnect()
        }
    }

    private fun updateVpnStatus(status: VpnStatus) {
        lastStatus = status
        val notification = getNotification(status)
        val notificationManager = NotificationManagerCompat.from(this)
        when (status) {
            STARTING,
            RUNNING,
            // Stay in foreground while transiently disconnected so the system does not kill the service
            WAITING_FOR_NETWORK,
            RECONNECTING,
            RECONNECTING_NETWORK_ERROR -> {
                notificationManager.cancel(VPN_RESUME_SERVICE_NOTIFICATION_ID)
                ServiceCompat.startForeground(
                    this,
                    VPN_RUNNING_SERVICE_NOTIFICATION_ID,
                    notification,
                    if (SDK_INT >= UPSIDE_DOWN_CAKE) FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
                )
            }
            else -> {
                if (checkSelfPermission(POST_NOTIFICATIONS) == PERMISSION_GRANTED) {
                    notificationManager.notify(VPN_RESUME_SERVICE_NOTIFICATION_ID, notification)
                }
            }
        }

        // Observed by VpnModel to keep the ad blocking state up to date
        STATUS.value = status
    }

    private fun getNotification(status: VpnStatus): Notification {
        val title = getString(R.string.vpn_notification_title, getString(status.textResource))

        val intent = Intent(applicationContext, HomeActivity::class.java).apply {
            flags = FLAG_ACTIVITY_NEW_TASK or FLAG_ACTIVITY_CLEAR_TASK
        }
        val contentIntent = PendingIntent.getActivity(applicationContext, 0, intent, FLAG_IMMUTABLE)

        val builder = NotificationCompat.Builder(this, VPN_SERVICE_NOTIFICATION_CHANNEL)
            .setPriority(IMPORTANCE_LOW)
            .setContentIntent(contentIntent)
            .setSmallIcon(R.drawable.logo)
            .setColorized(true)
            .setColor(getColor(R.color.notification))
            .setContentTitle(title)
        // Paused: show a countdown to the end of the pause
        val model = (application as AdAwayApplication).adBlockModel
        val paused = status == RUNNING && model.isPaused
        val wifiPausedOn = wifiPauseTracker?.pausedOn
        if (paused) {
            val pausedUntil = model.pauseEnd
            builder.setContentTitle(
                getString(R.string.vpn_notification_title, getString(R.string.vpn_notification_paused))
            )
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
                .setShowWhen(true)
                .setWhen(pausedUntil)
        } else if (status == RUNNING && wifiPausedOn != null) {
            // Paused on a Wi-Fi network chosen by the user
            builder.setContentTitle(
                getString(
                    R.string.vpn_notification_title,
                    getString(R.string.vpn_notification_wifi_paused, wifiPausedOn)
                )
            )
        } else if (status == RUNNING) {
            // Running: show for how long, drawn by the system (no work for the app)
            val startedAt = PreferenceHelper.getVpnStartedAt(this)
            if (startedAt > 0) {
                builder.setUsesChronometer(true)
                    .setShowWhen(true)
                    .setWhen(startedAt)
            }
        }
        when (status) {
            RUNNING -> {
                val stopIntent = Intent(this, CommandReceiver::class.java).apply {
                    action = SEND_COMMAND_ACTION
                }
                STOP.appendToIntent(stopIntent)
                val stopActionIntent = PendingIntent.getBroadcast(
                    this,
                    REQUEST_CODE_PAUSE,
                    stopIntent,
                    FLAG_IMMUTABLE
                )
                builder.addAction(
                    R.drawable.ic_pause_24dp,
                    getString(R.string.vpn_notification_action_pause),
                    stopActionIntent
                ).setOngoing(true)
                val pauseIntent = Intent(this, CommandReceiver::class.java).apply {
                    action = SEND_COMMAND_ACTION
                }
                (if (paused) RESUME else PAUSE).appendToIntent(pauseIntent)
                val pauseActionIntent = PendingIntent.getBroadcast(
                    this,
                    REQUEST_CODE_PAUSE_BRIEFLY,
                    pauseIntent,
                    FLAG_IMMUTABLE or FLAG_UPDATE_CURRENT
                )
                builder.addAction(
                    R.drawable.ic_pause_24dp,
                    getString(if (paused) R.string.home_button_resume else R.string.vpn_notification_action_pause_briefly),
                    pauseActionIntent
                )
            }
            STOPPED -> {
                val startIntent = Intent(this, CommandReceiver::class.java).apply {
                    action = SEND_COMMAND_ACTION
                }
                START.appendToIntent(startIntent)
                val startActionIntent = PendingIntent.getBroadcast(
                    this,
                    REQUEST_CODE_START,
                    startIntent,
                    FLAG_IMMUTABLE
                )
                builder.addAction(
                    0,
                    getString(R.string.vpn_notification_action_resume),
                    startActionIntent
                )
            }
            else -> Unit
        }
        return builder.build()
    }

    private fun registerNetworkCallback() {
        val connectivityManager = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
        val networkRequest = NetworkRequest.Builder()
            .addCapability(NET_CAPABILITY_INTERNET)
            .addCapability(NET_CAPABILITY_NOT_VPN)
            .build()
        initializeNetworks(connectivityManager)
        connectivityManager.registerNetworkCallback(networkRequest, networkCallback, handler)
    }

    private fun unregisterNetworkCallback() {
        val connectivityManager = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
        try {
            connectivityManager.unregisterNetworkCallback(networkCallback)
        } catch (e: IllegalArgumentException) {
            Timber.d(e, "Network callback was not registered.")
        }
    }

    // getAllNetworks() is deprecated without a direct replacement here: the callback is not
    // registered yet and the VPN may start before its first events
    @Suppress("DEPRECATION")
    private fun initializeNetworks(connectivityManager: ConnectivityManager) {
        availableNetworks.clear()
        for (network in connectivityManager.allNetworks) {
            val capabilities = connectivityManager.getNetworkCapabilities(network)
            if (capabilities != null &&
                capabilities.hasCapability(NET_CAPABILITY_INTERNET) &&
                capabilities.hasCapability(NET_CAPABILITY_NOT_VPN)
            ) {
                availableNetworks[network] = capabilities.hasCapability(NET_CAPABILITY_VALIDATED)
            }
        }
        Timber.d("Initial networks: %s", availableNetworks)
    }

    /**
     * This class receives the changes of the networks the VPN runs on.
     *
     * @see <a href="https://developer.android.com/training/basics/network-ops/reading-network-state#listening-events">Android Developer Documentation</a>
     */
    private inner class UnderlyingNetworkCallback : NetworkCallback() {
        override fun onAvailable(network: Network) {
            Timber.d("Network available: %s", network)
            if (!availableNetworks.containsKey(network)) {
                availableNetworks[network] = false
                scheduleReconcile()
            }
        }

        override fun onLost(network: Network) {
            Timber.d("Network lost: %s", network)
            if (availableNetworks.remove(network) != null) {
                scheduleReconcile()
            }
        }

        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            // A network validating can become the default network (Wi-Fi is used once validated):
            // ignore the other capability changes, like the signal strength
            val validated = capabilities.hasCapability(NET_CAPABILITY_VALIDATED)
            val previous = availableNetworks.put(network, validated)
            if (previous == null || previous != validated) {
                Timber.d("Network %s validated: %s", network, validated)
                scheduleReconcile()
            }
        }

        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
            // The DNS servers may have changed (DHCP lease renewal, roaming, captive portal login)
            scheduleReconcile()
        }
    }

    /* The handler may only keep a weak reference around, otherwise it leaks */
    private class MyHandler(callback: Callback) : Handler(requireNotNull(Looper.myLooper())) {
        private val callback: WeakReference<Callback> = WeakReference(callback)

        override fun handleMessage(msg: Message) {
            callback.get()?.handleMessage(msg)
            super.handleMessage(msg)
        }
    }

    companion object {
        /**
         * The intent action to rebuild the running VPN tunnel and apply changed settings.
         */
        internal const val ACTION_RESTART = "org.adaway.vpn.action.RESTART"

        /**
         * The intent action to refresh the notification (e.g. when the ad blocking is paused).
         */
        internal const val ACTION_REFRESH_NOTIFICATION = "org.adaway.vpn.action.REFRESH_NOTIFICATION"

        /**
         * The VPN service status, observed in the application process (replaces a local broadcast).
         */
        private val STATUS = MutableStateFlow(STOPPED)

        /**
         * The observable VPN service status.
         */
        val status: StateFlow<VpnStatus> = STATUS.asStateFlow()

        /**
         * Whether the service is alive in this process: it is not after the process was killed, even
         * if the stored status still records the user wants the VPN.
         */
        @Volatile
        private var alive = false

        /*
         * Notification intent related.
         */
        private const val REQUEST_CODE_START = 43
        private const val REQUEST_CODE_PAUSE = 42
        private const val REQUEST_CODE_PAUSE_BRIEFLY = 44

        /*
         * Handler related.
         */
        private const val VPN_STATUS_UPDATE_MESSAGE_TYPE = 0

        /**
         * Delay to coalesce network change events before reconciling the tunnel (in milliseconds).
         */
        private const val RECONCILE_DEBOUNCE_DELAY_MS = 1500L
        private const val RECONCILE_MAX_RETRIES = 10

        /**
         * Check if the VPN service is alive in this process.
         *
         * @return `true` if the service is created, `false` if not or the process was killed.
         */
        @JvmStatic
        internal fun isAlive(): Boolean = alive
    }
}
