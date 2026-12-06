package org.adaway.model.adblocking;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.StringRes;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import org.adaway.model.error.HostErrorException;
import org.adaway.model.root.RootModel;
import org.adaway.model.vpn.VpnModel;
import org.adaway.util.Constants;

import java.util.List;

import timber.log.Timber;

/**
 * This class is the base model for all ad block model.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
public abstract class AdBlockModel {
    /**
     * The application context.
     */
    protected final Context context;
    /**
     * The hosts installation status:
     * <ul>
     * <li>{@code null} if not defined,</li>
     * <li>{@code true} if hosts list is installed,</li>
     * <li>{@code false} if default hosts file.</li>
     * </ul>
     */
    protected final MutableLiveData<Boolean> applied;
    /**
     * The model state.
     */
    private final MutableLiveData<String> state;
    /**
     * The duration of a pause of the ad blocking (in milliseconds).
     */
    public static final long PAUSE_DURATION_MS = 5 * 60 * 1000;
    private static final String PAUSED_UNTIL_KEY = "pausedUntil";
    /**
     * The end of the current pause (timestamp in milliseconds), {@code 0} if not paused.
     */
    private final MutableLiveData<Long> pausedUntilData;
    private volatile long pausedUntil;
    /**
     * Resumes on time while the process is alive (the scheduled job may run minutes late).
     */
    private final android.os.Handler resumeHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable resumeTask = () -> org.adaway.util.AppExecutors.getInstance().diskIO().execute(() -> {
        try {
            resume();
        } catch (HostErrorException e) {
            Timber.w(e, "Failed to resume ad blocking.");
        }
    });

    /**
     * Constructor.
     *
     * @param context The application context.
     */
    protected AdBlockModel(Context context) {
        this.context = context;
        this.state = new MutableLiveData<>();
        this.applied = new MutableLiveData<>();
        long storedPause = getPreferences().getLong(PAUSED_UNTIL_KEY, 0);
        this.pausedUntil = storedPause > System.currentTimeMillis() ? storedPause : 0;
        this.pausedUntilData = new MutableLiveData<>(this.pausedUntil);
    }

    /**
     * Get the end of the current pause.
     *
     * @return The end of the pause (timestamp in milliseconds), {@code 0} if not paused.
     */
    public LiveData<Long> getPausedUntil() {
        return this.pausedUntilData;
    }

    /**
     * Check whether the ad blocking is paused.
     *
     * @return {@code true} if the ad blocking is paused, {@code false} otherwise.
     */
    public boolean isPaused() {
        return this.pausedUntil > System.currentTimeMillis();
    }

    /**
     * Get the end of the current pause, readable from any thread.
     *
     * @return The end of the pause (timestamp in milliseconds), {@code 0} if not paused.
     */
    public long getPauseEnd() {
        return this.pausedUntil;
    }

    /**
     * Pause the ad blocking for {@link #PAUSE_DURATION_MS}. It is resumed automatically.
     *
     * @throws HostErrorException If the ad blocking could not be paused.
     */
    public synchronized void pause() throws HostErrorException {
        long until = System.currentTimeMillis() + PAUSE_DURATION_MS;
        boolean alreadyPaused = isPaused();
        setPausedUntil(until);
        // Precise in-process timer, with a background job as fallback if the process is killed
        this.resumeHandler.removeCallbacks(this.resumeTask);
        this.resumeHandler.postDelayed(this.resumeTask, PAUSE_DURATION_MS);
        PauseResumeWorker.schedule(this.context, PAUSE_DURATION_MS);
        if (!alreadyPaused) {
            onPause();
        }
    }

    /**
     * Resume the ad blocking if paused.
     *
     * @throws HostErrorException If the ad blocking could not be resumed.
     */
    public synchronized void resume() throws HostErrorException {
        resume(true);
    }

    /**
     * Resume the ad blocking from the scheduled job, without cancelling the running job itself.
     *
     * @throws HostErrorException If the ad blocking could not be resumed.
     */
    synchronized void resumeFromJob() throws HostErrorException {
        resume(false);
    }

    private void resume(boolean cancelJob) throws HostErrorException {
        if (this.pausedUntil == 0) {
            return;
        }
        setPausedUntil(0);
        this.resumeHandler.removeCallbacks(this.resumeTask);
        if (cancelJob) {
            PauseResumeWorker.cancel(this.context);
        }
        onResume();
    }

    /**
     * Stop blocking for the pause. Nothing to do by default: blocking checks {@link #isPaused()}.
     *
     * @throws HostErrorException If the ad blocking could not be paused.
     */
    protected void onPause() throws HostErrorException {
        // Nothing to do by default
    }

    /**
     * Restore the blocking at the end of a pause.
     *
     * @throws HostErrorException If the ad blocking could not be resumed.
     */
    protected void onResume() throws HostErrorException {
        // Nothing to do by default
    }

    private void setPausedUntil(long until) {
        this.pausedUntil = until;
        this.pausedUntilData.postValue(until);
        getPreferences().edit().putLong(PAUSED_UNTIL_KEY, until).apply();
    }

    private SharedPreferences getPreferences() {
        return this.context.getSharedPreferences(Constants.PREFS_NAME, Context.MODE_PRIVATE);
    }

    /**
     * Instantiate ad block model.
     *
     * @param context The application context.
     * @param method  The ad block method to get model.
     * @return The instantiated model.
     */
    public static AdBlockModel build(Context context, AdBlockMethod method) {
        switch (method) {
            case ROOT:
                return new RootModel(context);
            case VPN:
                return new VpnModel(context);
            default:
                return new UndefinedBlockModel(context);
        }
    }

    /**
     * Get ad block method.
     *
     * @return The ad block method of this model.
     */
    public abstract AdBlockMethod getMethod();

    /**
     * Checks if hosts list is applied.
     *
     * @return {@code true} if applied, {@code false} if default.
     */
    public LiveData<Boolean> isApplied() {
        return this.applied;
    }

    /**
     * Checks the actual state of the ad blocking, not the cached {@link #isApplied()} value.<br>
     * Must be called from a background thread.
     *
     * @return {@code true} if the ad blocking is currently applied, {@code false} otherwise.
     */
    public boolean isAppliedNow() {
        return Boolean.TRUE.equals(this.applied.getValue());
    }

    /**
     * Apply hosts list.
     *
     * @throws HostErrorException If the model configuration could not be applied.
     */
    public abstract void apply() throws HostErrorException;

    /**
     * Revert the hosts list to the default one.
     *
     * @throws HostErrorException If the model configuration could not be revert.
     */
    public abstract void revert() throws HostErrorException;

    /**
     * Get the model state.
     *
     * @return The model state.
     */
    public LiveData<String> getState() {
        return this.state;
    }

    protected void setState(@StringRes int stateResId, Object... details) {
        String state = this.context.getString(stateResId, details);
        Timber.d(state);
        this.state.postValue(state);
    }

    /**
     * Get whether log are recoding or not.
     *
     * @return {@code true} if logs are recoding, {@code false} otherwise.
     */
    public abstract boolean isRecordingLogs();

    /**
     * Set log recoding.
     *
     * @param recording {@code true} to record logs, {@code false} otherwise.
     */
    public abstract void setRecordingLogs(boolean recording);

    /**
     * Get logs.
     *
     * @return The logs unique and sorted by date, older first.
     */
    public abstract List<String> getLogs();

    /**
     * Clear logs.
     */
    public abstract void clearLogs();

    /**
     * Get the applications which requested a logged host.
     *
     * @param host The logged host.
     * @return The application keys (see {@link org.adaway.model.vpn.AppKeys}), empty if unknown.
     */
    public java.util.List<String> getLogApps(String host) {
        return java.util.Collections.emptyList();
    }

    /**
     * Get the DNS request statistics.
     *
     * @return The statistics, {@code null} if the ad block method does not count requests.
     */
    @androidx.annotation.Nullable
    public org.adaway.model.vpn.DnsStats getStats() {
        return null;
    }
}
