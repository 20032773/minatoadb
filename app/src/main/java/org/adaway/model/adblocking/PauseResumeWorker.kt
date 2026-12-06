package org.adaway.model.adblocking

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.adaway.AdAwayApplication
import org.adaway.model.error.HostErrorException
import timber.log.Timber
import java.util.concurrent.TimeUnit

/**
 * This class is a [Worker] to resume the ad blocking at the end of a pause.
 */
class PauseResumeWorker(
    context: Context,
    workerParams: WorkerParameters
) : Worker(context, workerParams) {

    override fun doWork(): Result {
        val model = (applicationContext as AdAwayApplication).adBlockModel
        return try {
            model.resumeFromJob()
            Result.success()
        } catch (e: HostErrorException) {
            Timber.w(e, "Failed to resume ad blocking.")
            Result.retry()
        }
    }

    companion object {
        private const val WORK_NAME = "pauseResume"

        /**
         * Schedule the end of the pause.
         *
         * @param context The application context.
         * @param delayMs The pause duration (in milliseconds).
         */
        internal fun schedule(context: Context, delayMs: Long) {
            val request = OneTimeWorkRequest.Builder(PauseResumeWorker::class.java)
                .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, request)
        }

        /**
         * Cancel the scheduled end of the pause.
         *
         * @param context The application context.
         */
        internal fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
        }
    }
}
