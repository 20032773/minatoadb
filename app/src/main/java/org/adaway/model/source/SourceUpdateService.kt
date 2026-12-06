package org.adaway.model.source

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingPeriodicWorkPolicy.KEEP
import androidx.work.ExistingPeriodicWorkPolicy.UPDATE
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequest
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.adaway.AdAwayApplication
import org.adaway.helper.NotificationHelper
import org.adaway.helper.PreferenceHelper
import org.adaway.model.error.HostErrorException
import timber.log.Timber
import java.util.concurrent.TimeUnit

/**
 * This object is a service to check for hosts sources update.
 * It can be enabled or disabled for periodic checks.
 * The implementation is based on WorkManager from AndroidX.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
object SourceUpdateService {
    /**
     * The name of the periodic work.
     */
    private const val WORK_NAME = "HostsUpdateWork"

    /**
     * Enable update service.
     *
     * @param context              The application context.
     * @param unmeteredNetworkOnly `true` if the update should be done on unmetered network only, `false` otherwise.
     */
    @JvmStatic
    fun enable(context: Context, unmeteredNetworkOnly: Boolean) {
        enqueueWork(context, UPDATE, unmeteredNetworkOnly)
    }

    /**
     * Disable update service.
     *
     * @param context The application context.
     */
    @JvmStatic
    fun disable(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
    }

    /**
     * Sync service on user preferences.
     *
     * @param context The application context.
     */
    internal fun syncPreferences(context: Context) {
        if (PreferenceHelper.getUpdateCheckHostsDaily(context)) {
            enqueueWork(context, KEEP, PreferenceHelper.getUpdateOnlyOnWifi(context))
        } else {
            disable(context)
        }
    }

    private fun enqueueWork(
        context: Context,
        workPolicy: ExistingPeriodicWorkPolicy,
        unmeteredNetworkOnly: Boolean
    ) {
        val workRequest = getWorkRequest(unmeteredNetworkOnly)
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK_NAME, workPolicy, workRequest)
    }

    /**
     * Create source update work request.
     *
     * @param unmeteredNetworkOnly `true` if the update should be done on unmetered network only, `false` otherwise.
     * @return The source update work request to queue.
     */
    private fun getWorkRequest(unmeteredNetworkOnly: Boolean): PeriodicWorkRequest {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (unmeteredNetworkOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .setRequiresStorageNotLow(true)
            .build()
        return PeriodicWorkRequest.Builder(HostsSourcesUpdateWorker::class.java, 6, TimeUnit.HOURS)
            .setConstraints(constraints)
            .setInitialDelay(3, TimeUnit.HOURS)
            .build()
    }

    /**
     * This class is a [Worker] to fetch hosts sources updates and install them if needed.
     *
     * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
     */
    class HostsSourcesUpdateWorker(
        context: Context,
        workerParams: WorkerParameters
    ) : Worker(context, workerParams) {

        override fun doWork(): Result {
            Timber.i("Starting update worker")
            val application = applicationContext as AdAwayApplication
            val model = application.sourceModel
            val hasUpdate = try {
                model.checkForUpdate()
            } catch (exception: HostErrorException) {
                Timber.e(exception, "Failed to check for update. Will retry later.")
                return Result.retry()
            }
            if (hasUpdate) {
                try {
                    doUpdate(application)
                } catch (exception: HostErrorException) {
                    Timber.e(exception, "Failed to apply hosts file during background update.")
                    return Result.failure()
                }
            }
            return Result.success()
        }

        /**
         * Handle update according to user preferences.
         *
         * @param application The application.
         * @throws HostErrorException If the update could not be handled.
         */
        @Throws(HostErrorException::class)
        private fun doUpdate(application: AdAwayApplication) {
            if (PreferenceHelper.getAutomaticUpdateDaily(application)) {
                val sourceModel = application.sourceModel
                sourceModel.retrieveHostsSources()
                // Apply source updates, only if ad blocking is enabled: never enable it in background
                val adBlockModel = application.adBlockModel
                if (adBlockModel.isAppliedNow) {
                    adBlockModel.apply()
                } else {
                    Timber.i("Ad blocking is disabled, skip applying updated sources.")
                }
            } else {
                NotificationHelper.showUpdateHostsNotification(application)
            }
        }
    }
}
