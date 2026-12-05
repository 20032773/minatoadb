package org.adaway.model.adblocking;

import static java.util.concurrent.TimeUnit.MILLISECONDS;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.work.ExistingWorkPolicy;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import org.adaway.AdAwayApplication;
import org.adaway.model.error.HostErrorException;

import timber.log.Timber;

/**
 * This class is a {@link Worker} to resume the ad blocking at the end of a pause.
 */
public class PauseResumeWorker extends Worker {
    private static final String WORK_NAME = "pauseResume";

    public PauseResumeWorker(@NonNull Context context, @NonNull WorkerParameters workerParams) {
        super(context, workerParams);
    }

    /**
     * Schedule the end of the pause.
     *
     * @param context The application context.
     * @param delayMs The pause duration (in milliseconds).
     */
    static void schedule(Context context, long delayMs) {
        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(PauseResumeWorker.class)
                .setInitialDelay(delayMs, MILLISECONDS)
                .build();
        WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, request);
    }

    /**
     * Cancel the scheduled end of the pause.
     *
     * @param context The application context.
     */
    static void cancel(Context context) {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME);
    }

    @NonNull
    @Override
    public Result doWork() {
        AdBlockModel model = ((AdAwayApplication) getApplicationContext()).getAdBlockModel();
        try {
            model.resumeFromJob();
            return Result.success();
        } catch (HostErrorException e) {
            Timber.w(e, "Failed to resume ad blocking.");
            return Result.retry();
        }
    }
}
