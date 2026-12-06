package org.adaway.helper

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import org.adaway.R
import org.adaway.ui.compose.Routes
import org.adaway.ui.home.HomeActivity

object NotificationHelper {
    const val UPDATE_NOTIFICATION_CHANNEL = "UpdateChannel"
    const val VPN_SERVICE_NOTIFICATION_CHANNEL = "VpnServiceChannel"

    private const val UPDATE_HOSTS_NOTIFICATION_ID = 10
    private const val UPDATE_APP_NOTIFICATION_ID = 11
    const val VPN_RUNNING_SERVICE_NOTIFICATION_ID = 20
    const val VPN_RESUME_SERVICE_NOTIFICATION_ID = 21

    @JvmStatic
    fun createNotificationChannels(context: Context) {
        val updateChannel = NotificationChannel(
            UPDATE_NOTIFICATION_CHANNEL,
            context.getString(R.string.notification_update_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.notification_update_channel_description)
        }
        val vpnServiceChannel = NotificationChannel(
            VPN_SERVICE_NOTIFICATION_CHANNEL,
            context.getString(R.string.notification_vpn_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.notification_vpn_channel_description)
        }
        val notificationManager = context.getSystemService(NotificationManager::class.java)
        notificationManager?.createNotificationChannel(updateChannel)
        notificationManager?.createNotificationChannel(vpnServiceChannel)
    }

    @JvmStatic
    fun showUpdateHostsNotification(context: Context) {
        val notificationManager = context.getSystemService(NotificationManager::class.java)
        if (notificationManager == null || !notificationManager.areNotificationsEnabled()) return

        val intent = Intent(context, HomeActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        val pendingIntent = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(context, UPDATE_NOTIFICATION_CHANNEL)
            .setSmallIcon(R.drawable.logo)
            .setColorized(true)
            .setColor(context.getColor(R.color.notification))
            .setShowWhen(false)
            .setContentTitle(context.getString(R.string.notification_update_host_available_title))
            .setContentText(context.getString(R.string.notification_update_host_available_text))
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setAutoCancel(true)
            .build()
        notificationManager.notify(UPDATE_HOSTS_NOTIFICATION_ID, notification)
    }

    @JvmStatic
    fun showUpdateApplicationNotification(context: Context) {
        val notificationManager = context.getSystemService(NotificationManager::class.java)
        if (notificationManager == null || !notificationManager.areNotificationsEnabled()) return

        val intent = Intent(context, HomeActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            putExtra(HomeActivity.EXTRA_ROUTE, Routes.UPDATE)
        }
        val pendingIntent = PendingIntent.getActivity(context, 1, intent, PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(context, UPDATE_NOTIFICATION_CHANNEL)
            .setSmallIcon(R.drawable.logo)
            .setColorized(true)
            .setColor(context.getColor(R.color.notification))
            .setShowWhen(false)
            .setContentTitle(context.getString(R.string.notification_update_app_available_title))
            .setContentText(context.getString(R.string.notification_update_app_available_text))
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setAutoCancel(true)
            .build()
        notificationManager.notify(UPDATE_APP_NOTIFICATION_ID, notification)
    }

    @JvmStatic
    fun clearUpdateNotifications(context: Context) {
        val notificationManager = context.getSystemService(NotificationManager::class.java) ?: return
        notificationManager.cancel(UPDATE_HOSTS_NOTIFICATION_ID)
        notificationManager.cancel(UPDATE_APP_NOTIFICATION_ID)
    }
}
