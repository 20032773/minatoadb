package org.adaway.vpn

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy.KEEP
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequest
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import timber.log.Timber
import java.util.concurrent.TimeUnit.MINUTES

/**
 * This class is a worker to monitor the [VpnService] is still running.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
class VpnServiceHeartbeat(
    context: Context,
    workerParams: WorkerParameters
) : Worker(context, workerParams) {

    override fun doWork(): Result {
        val context = applicationContext
        if (VpnServiceControls.isStarted(context) && !VpnServiceControls.isRunning(context)) {
            Timber.i("VPN service is not running. Starting VPN service…")
            VpnServiceControls.start(context)
            Timber.i("VPN service started.")
        }
        return Result.success()
    }

    companion object {
        /**
         * The VPN service heartbeat unique worker name.
         */
        private const val WORK_NAME = "vpnHeartbeat"

        @JvmStatic
        fun start(context: Context) {
            val workRequest = PeriodicWorkRequest.Builder(VpnServiceHeartbeat::class.java, 15, MINUTES)
                .addTag("VPN-heartbeat")
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK_NAME, KEEP, workRequest)
        }

        /**
         * Stop the VPN service monitor.
         *
         * @param context The application context.
         */
        @JvmStatic
        fun stop(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
        }
    }
}
