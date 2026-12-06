package org.adaway.model.update

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingPeriodicWorkPolicy.KEEP
import androidx.work.ExistingPeriodicWorkPolicy.UPDATE
import androidx.work.PeriodicWorkRequest
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.adaway.AdAwayApplication
import org.adaway.helper.NotificationHelper
import org.adaway.helper.PreferenceHelper
import timber.log.Timber
import java.util.concurrent.TimeUnit

/**
 * This object is a service to check for application update.
 * It can be enabled or disabled for periodic checks.
 * The implementation is based on WorkManager from AndroidX.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
object ApkUpdateService {
    /**
     * The name of the periodic work.
     */
    private const val WORK_NAME = "ApkUpdateWork"

    /**
     * Enable update service.
     *
     * @param context The application context.
     */
    @JvmStatic
    fun enable(context: Context) {
        enqueueWork(context, UPDATE)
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

    internal fun syncPreferences(context: Context) {
        if (PreferenceHelper.getUpdateCheckAppDaily(context)) {
            enqueueWork(context, KEEP)
        } else {
            disable(context)
        }
    }

    private fun enqueueWork(context: Context, workPolicy: ExistingPeriodicWorkPolicy) {
        val workRequest = PeriodicWorkRequest.Builder(ApkUpdateWorker::class.java, 1, TimeUnit.DAYS).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK_NAME, workPolicy, workRequest)
    }

    /**
     * This class is a [Worker] to check for application update and notify if needed.
     *
     * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
     */
    class ApkUpdateWorker(
        context: Context,
        workerParams: WorkerParameters
    ) : Worker(context, workerParams) {

        override fun doWork(): Result {
            Timber.i("Starting update worker")
            val application = applicationContext as AdAwayApplication
            val model = application.updateModel
            model.checkForUpdate()
            val manifest = model.manifest.value
            if (manifest != null && manifest.updateAvailable) {
                NotificationHelper.showUpdateApplicationNotification(application)
            }
            return Result.success()
        }
    }
}
